//! Points d'accès d'une instance, découverts via `GET {instance}/.well-known/fluxer`.

use std::collections::HashMap;
use std::sync::Mutex;
use std::time::Duration;

use serde::{Deserialize, Serialize};
use serde_json::Value;

use crate::error::{CoreError, Result};

pub const OFFICIAL_INSTANCE: &str = "https://fluxer.app";

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct Endpoints {
    /// API publique, sans `/v1`.
    pub api: String,
    pub media: String,
    pub webapp: String,
    /// WebSocket du gateway principal.
    pub gateway: String,
}

impl Endpoints {
    /// Adresses de l'instance officielle (`.well-known/fluxer` relevé le 28/11/2026), utilisées
    /// seulement si la découverte échoue.
    pub fn official() -> Self {
        Self {
            api: "https://fluxer.com/api".into(),
            media: "https://fluxerusercontent.com".into(),
            webapp: "https://fluxer.com".into(),
            gateway: "wss://gateway.fluxer.com".into(),
        }
    }

    /// Hôte du serveur de médias (ses images d'embed n'ont pas besoin d'être téléchargées).
    pub fn media_host(&self) -> Option<String> {
        url::Url::parse(&self.media).ok().and_then(|u| u.host_str().map(str::to_string))
    }
}

/// Adresse d'instance normalisée (`https://hôte[:port]`), ou l'instance officielle si vide.
pub fn normalize_instance(instance: &str) -> Result<String> {
    let s = instance.trim().trim_end_matches('/');
    if s.is_empty() {
        return Ok(OFFICIAL_INSTANCE.into());
    }
    let u = url::Url::parse(s).map_err(|_| CoreError::Invalid("bad_instance"))?;
    if !matches!(u.scheme(), "http" | "https") || u.host_str().is_none() {
        return Err(CoreError::Invalid("bad_instance"));
    }
    // en clair, les tokens seraient lisibles en chemin : http seulement sur le réseau local
    if u.scheme() == "http" && !is_local_url(&u) {
        return Err(CoreError::Invalid("insecure_instance"));
    }
    Ok(s.to_string())
}

/// Adresse de cet appareil ou du réseau local (localhost, `.local`, adresse privée).
fn is_local_url(u: &url::Url) -> bool {
    match u.host() {
        Some(url::Host::Domain(d)) => {
            let d = d.to_ascii_lowercase();
            d == "localhost" || d.ends_with(".localhost") || d.ends_with(".local") || d.ends_with(".lan") || d.ends_with(".home.arpa")
        }
        Some(url::Host::Ipv4(ip)) => !crate::net::is_public_ip(ip.into()),
        Some(url::Host::Ipv6(ip)) => !crate::net::is_public_ip(ip.into()),
        None => false,
    }
}

pub fn is_official(origin: &str) -> bool {
    url::Url::parse(origin).ok().and_then(|u| u.host_str().map(|h| matches!(h, "fluxer.app" | "www.fluxer.app" | "fluxer.com" | "www.fluxer.com"))).unwrap_or(false)
}

fn endpoint(v: &Value, key: &str, schemes: &[&str]) -> Option<String> {
    let s = v.pointer(&format!("/endpoints/{key}")).and_then(Value::as_str)?.trim().trim_end_matches('/');
    let u = url::Url::parse(s).ok()?;
    // points d'accès en clair (http, ws) : seulement sur le réseau local
    let plain = matches!(u.scheme(), "http" | "ws");
    (schemes.contains(&u.scheme()) && (!plain || is_local_url(&u))).then(|| s.to_string())
}

/// Lit la réponse de `.well-known/fluxer`. Pour une instance auto-hébergée, l'API et le gateway
/// sont obligatoires : sans eux, les tokens partiraient vers l'instance officielle.
pub fn parse_well_known(v: &Value, official: bool) -> Result<Endpoints> {
    let def = Endpoints::official();
    let api = endpoint(v, "api_public", &["https", "http"]);
    let gateway = endpoint(v, "gateway", &["wss", "ws"]);
    if !official && (api.is_none() || gateway.is_none()) {
        return Err(CoreError::Invalid("bad_well_known"));
    }
    Ok(Endpoints {
        api: api.unwrap_or(def.api),
        media: endpoint(v, "media", &["https", "http"]).unwrap_or(def.media),
        webapp: endpoint(v, "webapp", &["https", "http"]).unwrap_or(def.webapp),
        gateway: gateway.unwrap_or(def.gateway),
    })
}

/// Résolution avec cache (par instance).
#[derive(Debug)]
pub struct EndpointResolver {
    http: reqwest::Client,
    cache: std::sync::Arc<Mutex<HashMap<String, Endpoints>>>,
}

impl EndpointResolver {
    pub fn new(http: reqwest::Client) -> Self {
        Self { http, cache: std::sync::Arc::new(Mutex::new(HashMap::new())) }
    }

    /// Points d'accès déjà connus, sans réseau (instance officielle : ses adresses connues).
    pub fn peek(&self, instance: &str) -> Option<Endpoints> {
        let origin = normalize_instance(instance).ok()?;
        if let Some(hit) = self.cache.lock().unwrap_or_else(|e| e.into_inner()).get(&origin) {
            return Some(hit.clone());
        }
        is_official(&origin).then(Endpoints::official)
    }

    /// Points d'accès de l'instance. Si l'instance officielle ne répond pas, ses adresses connues
    /// sont utilisées ; une instance auto-hébergée injoignable donne une erreur (jamais de repli).
    pub async fn resolve(&self, instance: &str) -> Result<Endpoints> {
        let origin = normalize_instance(instance)?;
        if let Some(hit) = self.cache.lock().unwrap_or_else(|e| e.into_inner()).get(&origin) {
            return Ok(hit.clone());
        }
        let official = is_official(&origin);
        // Instance officielle : ses adresses sont connues, on s'en sert tout de suite et on lit
        // `.well-known` en arrière-plan (pas d'aller-retour réseau avant le premier appel).
        if official && let Ok(handle) = tokio::runtime::Handle::try_current() {
            let ep = Endpoints::official();
            self.cache.lock().unwrap_or_else(|e| e.into_inner()).insert(origin.clone(), ep.clone());
            let (http, cache) = (self.http.clone(), self.cache.clone());
            handle.spawn(async move {
                if let Ok(fresh) = (EndpointResolver { http, cache: cache.clone() }).fetch(&origin, true).await {
                    cache.lock().unwrap_or_else(|e| e.into_inner()).insert(origin, fresh);
                }
            });
            return Ok(ep);
        }
        match self.fetch(&origin, official).await {
            Ok(ep) => {
                self.cache.lock().unwrap_or_else(|e| e.into_inner()).insert(origin, ep.clone());
                Ok(ep)
            }
            Err(_) if official => Ok(Endpoints::official()),
            Err(CoreError::Invalid(code)) => Err(CoreError::Invalid(code)),
            Err(_) => Err(CoreError::InstanceUnreachable(origin)),
        }
    }

    async fn fetch(&self, origin: &str, official: bool) -> Result<Endpoints> {
        let res = self
            .http
            .get(format!("{origin}/.well-known/fluxer"))
            .header("Accept", "application/json")
            .timeout(Duration::from_secs(8))
            .send()
            .await?;
        if !res.status().is_success() {
            return Err(CoreError::Network(format!("HTTP {}", res.status())));
        }
        let v: Value = serde_json::from_str(&res.text().await?)?;
        parse_well_known(&v, official)
    }

    pub fn clear(&self) {
        self.cache.lock().unwrap_or_else(|e| e.into_inner()).clear();
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    #[test]
    fn instances() {
        assert_eq!(normalize_instance("  ").unwrap(), OFFICIAL_INSTANCE);
        assert_eq!(normalize_instance("https://chat.example.org/").unwrap(), "https://chat.example.org");
        assert!(normalize_instance("ftp://x").is_err());
        assert!(matches!(normalize_instance("http://chat.example.org"), Err(CoreError::Invalid("insecure_instance"))), "token en clair refusé");
        assert!(normalize_instance("http://localhost:8080").is_ok());
        assert!(normalize_instance("http://192.168.1.20:8080").is_ok());
        assert!(normalize_instance("http://fluxer.local").is_ok());
        assert!(is_official("https://fluxer.app"));
        assert!(is_official("https://fluxer.com"));
        assert!(!is_official("https://fluxer.app.evil.example"));
    }

    #[test]
    fn self_hosted_well_known_must_be_complete() {
        let partial = json!({ "endpoints": { "media": "https://m.example" } });
        assert!(parse_well_known(&partial, false).is_err());
        assert_eq!(parse_well_known(&partial, true).unwrap().api, "https://fluxer.com/api");
        let full = json!({ "endpoints": { "api_public": "https://api.example/", "gateway": "wss://gw.example", "media": "javascript:x" } });
        let ep = parse_well_known(&full, false).unwrap();
        assert_eq!(ep.api, "https://api.example");
        assert_eq!(ep.media, "https://fluxerusercontent.com", "adresse non http(s) ignorée");
    }
}
