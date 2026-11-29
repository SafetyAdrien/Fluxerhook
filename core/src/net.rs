//! Clients HTTP : TLS commun (rustls + ring, racines Mozilla), et protection contre les requêtes
//! vers le réseau local quand l'adresse vient d'un contenu (image d'embed d'un modèle importé…).

use std::net::{IpAddr, Ipv4Addr, Ipv6Addr, SocketAddr};
use std::sync::{Arc, OnceLock};
use std::time::Duration;

use reqwest::dns::{Addrs, Name, Resolve, Resolving};
use reqwest::redirect;
use rustls::ClientConfig;

use crate::error::{CoreError, Result};

fn base_tls(alpn: &[&[u8]]) -> ClientConfig {
    let roots = rustls::RootCertStore { roots: webpki_roots::TLS_SERVER_ROOTS.to_vec() };
    let mut cfg = ClientConfig::builder_with_provider(Arc::new(rustls::crypto::ring::default_provider()))
        .with_safe_default_protocol_versions()
        .expect("versions TLS par défaut")
        .with_root_certificates(roots)
        .with_no_client_auth();
    cfg.alpn_protocols = alpn.iter().map(|p| p.to_vec()).collect();
    cfg
}

/// TLS des requêtes HTTP (HTTP/2 négocié quand le serveur le propose).
pub fn http_tls() -> ClientConfig {
    static CFG: OnceLock<ClientConfig> = OnceLock::new();
    CFG.get_or_init(|| base_tls(&[b"h2", b"http/1.1"])).clone()
}

/// TLS des WebSockets (gateway) : HTTP/1.1 seulement, la mise à niveau WebSocket l'exige.
pub fn ws_tls() -> Arc<ClientConfig> {
    static CFG: OnceLock<Arc<ClientConfig>> = OnceLock::new();
    CFG.get_or_init(|| Arc::new(base_tls(&[b"http/1.1"]))).clone()
}

pub fn user_agent(platform: &str) -> String {
    format!("FluxerHooks/{} ({platform})", env!("CARGO_PKG_VERSION"))
}

/// Client de l'API Fluxer. Une instance auto-hébergée peut être sur le réseau local : pas de filtre.
pub fn api_client(platform: &str) -> Result<reqwest::Client> {
    Ok(reqwest::Client::builder()
        .user_agent(user_agent(platform))
        .connect_timeout(Duration::from_secs(15))
        .pool_idle_timeout(Duration::from_secs(90))
        .tls_backend_preconfigured(http_tls())
        .build()?)
}

/// Client des téléchargements demandés par un contenu : adresses publiques seulement,
/// y compris après une redirection ou un changement de DNS.
pub fn public_client(platform: &str) -> Result<reqwest::Client> {
    Ok(reqwest::Client::builder()
        .user_agent(user_agent(platform))
        .connect_timeout(Duration::from_secs(10))
        .dns_resolver(Arc::new(PublicOnlyResolver))
        .redirect(redirect::Policy::custom(|attempt| {
            if attempt.previous().len() >= 5 {
                attempt.error("trop de redirections")
            } else if !matches!(attempt.url().scheme(), "http" | "https") || literal_ip_blocked(attempt.url()) {
                attempt.error("redirection refusée")
            } else {
                attempt.follow()
            }
        }))
        .tls_backend_preconfigured(http_tls())
        .build()?)
}

/// Adresse joignable sur Internet (ni locale, ni privée, ni réservée).
pub fn is_public_ip(ip: IpAddr) -> bool {
    match ip {
        IpAddr::V4(v4) => is_public_v4(v4),
        IpAddr::V6(v6) => match v6.to_ipv4_mapped() {
            Some(v4) => is_public_v4(v4),
            None => is_public_v6(v6),
        },
    }
}

fn is_public_v4(ip: Ipv4Addr) -> bool {
    let [a, b, c, _] = ip.octets();
    !(ip.is_unspecified()
        || ip.is_loopback()
        || ip.is_private()
        || ip.is_link_local()
        || ip.is_broadcast()
        || ip.is_multicast()
        || ip.is_documentation()
        || a == 0
        || (a == 100 && (64..128).contains(&b)) // CGNAT
        || (a == 192 && b == 0 && c == 0)
        || (a == 198 && (b == 18 || b == 19)) // tests de performance
        || a >= 240)
}

fn is_public_v6(ip: Ipv6Addr) -> bool {
    let s = ip.segments();
    !(ip.is_unspecified()
        || ip.is_loopback()
        || ip.is_multicast()
        || (s[0] & 0xfe00) == 0xfc00 // adresses uniques locales
        || (s[0] & 0xffc0) == 0xfe80 // lien local
        || (s[0] == 0x2001 && s[1] == 0x0db8) // documentation
        || (s[0] == 0x0064 && s[1] == 0xff9b)) // NAT64 vers une IPv4 quelconque
}

fn literal_ip_blocked(url: &url::Url) -> bool {
    match url.host() {
        Some(url::Host::Ipv4(ip)) => !is_public_v4(ip),
        Some(url::Host::Ipv6(ip)) => !is_public_ip(IpAddr::V6(ip)),
        Some(url::Host::Domain(d)) => d.eq_ignore_ascii_case("localhost") || d.ends_with(".localhost"),
        None => true,
    }
}

/// Vérifie une adresse demandée par un contenu avant tout téléchargement.
pub fn check_public_url(url: &str) -> Result<url::Url> {
    let u = url::Url::parse(url.trim()).map_err(|_| CoreError::Invalid("bad_url"))?;
    if !matches!(u.scheme(), "http" | "https") {
        return Err(CoreError::BlockedAddress(u.scheme().to_string()));
    }
    if literal_ip_blocked(&u) {
        return Err(CoreError::BlockedAddress(u.host_str().unwrap_or_default().to_string()));
    }
    Ok(u)
}

/// Résolveur DNS qui écarte les adresses non publiques : un nom qui pointe vers le réseau
/// local (ou qui y bascule entre deux requêtes) est refusé.
struct PublicOnlyResolver;

impl Resolve for PublicOnlyResolver {
    fn resolve(&self, name: Name) -> Resolving {
        let host = name.as_str().to_string();
        Box::pin(async move {
            let addrs: Vec<SocketAddr> = tokio::net::lookup_host((host.as_str(), 0)).await?.filter(|a| is_public_ip(a.ip())).collect();
            if addrs.is_empty() {
                return Err(format!("{host} : aucune adresse publique").into());
            }
            Ok(Box::new(addrs.into_iter()) as Addrs)
        })
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn private_addresses_are_blocked() {
        for ip in ["127.0.0.1", "10.1.2.3", "172.20.0.1", "192.168.1.1", "169.254.169.254", "100.64.0.1", "0.0.0.0", "::1", "fe80::1", "fd00::1", "::ffff:192.168.0.1"] {
            assert!(!is_public_ip(ip.parse().unwrap()), "{ip}");
        }
        for ip in ["1.1.1.1", "8.8.8.8", "2606:4700::1111"] {
            assert!(is_public_ip(ip.parse().unwrap()), "{ip}");
        }
    }

    #[test]
    fn content_urls_are_checked() {
        assert!(check_public_url("https://cdn.example/a.png").is_ok());
        assert!(matches!(check_public_url("http://192.168.1.1/admin.png"), Err(CoreError::BlockedAddress(_))));
        assert!(matches!(check_public_url("http://[::1]:8080/x"), Err(CoreError::BlockedAddress(_))));
        assert!(matches!(check_public_url("http://localhost/x"), Err(CoreError::BlockedAddress(_))));
        assert!(matches!(check_public_url("file:///etc/passwd"), Err(CoreError::BlockedAddress(_))));
        // Le défaut de l'ancienne app : un nom commençant par « 10. » n'est pas une adresse locale.
        assert!(check_public_url("http://10.example.com/x").is_ok());
    }
}
