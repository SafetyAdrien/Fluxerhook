//! Images d'embed données par un lien.
//!
//! Fluxer n'affiche l'image d'un embed que s'il en connaît les dimensions, qu'il obtient en allant
//! lui-même chercher le lien. Quand le site refuse ses serveurs (anti-hotlink, page au lieu d'une
//! image, lien expiré…), l'image n'apparaît pas et un embed qui ne contenait qu'elle donne un message
//! vide. Avant l'envoi, l'appareil télécharge donc l'image et la joint au message (`attachment://`).
//! Si le téléchargement échoue, le lien part tel quel.
//!
//! Sécurité : l'adresse vient d'un contenu (modèle importé, appareil lié…), donc seules les adresses
//! publiques sont acceptées, redirections et DNS compris (l'ancienne app allait aussi sur le réseau local).

use std::collections::HashMap;
use std::path::{Path, PathBuf};
use std::sync::Mutex;
use std::time::{Duration, Instant, SystemTime};

use futures_util::future::join_all;
use tokio::io::AsyncWriteExt;

use crate::crypto::random_bytes;
use crate::error::{CoreError, Result};
use crate::ids::uid;
use crate::limits;
use crate::model::{DraftMessage, EmbedRef, EmbedSlot, LocalAttachment};
use crate::net::check_public_url;

pub const MAX_IMAGE: u64 = 8 * 1024 * 1024;
pub const MAX_TOTAL: u64 = 20 * 1024 * 1024;
const CACHE_TTL: Duration = Duration::from_secs(5 * 60);
const DOWNLOAD_TIMEOUT: Duration = Duration::from_secs(20);
const KEEP_FILES: Duration = Duration::from_secs(24 * 3600);
const SUFFIX: &str = "-link.";

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct LinkedFile {
    pub path: PathBuf,
    pub mime: String,
    pub size: u64,
}

/// Extension d'un type d'image accepté par Fluxer.
pub fn image_extension(mime: &str) -> Option<&'static str> {
    match mime.split(';').next().unwrap_or_default().trim().to_ascii_lowercase().as_str() {
        "image/png" => Some("png"),
        "image/jpeg" | "image/jpg" => Some("jpg"),
        "image/gif" => Some("gif"),
        "image/webp" => Some("webp"),
        _ => None,
    }
}

fn is_link(u: &str) -> bool {
    let u = u.trim().to_ascii_lowercase();
    u.starts_with("http://") || u.starts_with("https://")
}

/// Téléchargeur d'images, avec un cache de 5 minutes (plusieurs destinations, envois rapprochés).
#[derive(Debug)]
pub struct LinkedImages {
    http: reqwest::Client,
    dir: PathBuf,
    cache: Mutex<HashMap<String, (Instant, Option<LinkedFile>)>>,
    /// Tests seulement : accepte le serveur local de test.
    allow_private: bool,
}

impl LinkedImages {
    /// `http` doit être [`crate::net::public_client`] ; `dir` : dossier de cache de l'app.
    pub fn new(http: reqwest::Client, dir: impl Into<PathBuf>) -> Self {
        Self { http, dir: dir.into(), cache: Mutex::new(HashMap::new()), allow_private: false }
    }

    #[cfg(test)]
    pub(crate) fn unrestricted(http: reqwest::Client, dir: impl Into<PathBuf>) -> Self {
        Self { allow_private: true, ..Self::new(http, dir) }
    }

    /// Télécharge l'image du lien dans le dossier de cache. Erreur si ce n'est pas une image
    /// accessible, si l'adresse n'est pas publique ou si elle dépasse `max_bytes`.
    pub async fn download(&self, url: &str, max_bytes: u64) -> Result<LinkedFile> {
        let u = if self.allow_private { url::Url::parse(url.trim()).map_err(|_| CoreError::Invalid("bad_url"))? } else { check_public_url(url)? };
        let mut res = self.http.get(u).header("Accept", "image/*").timeout(DOWNLOAD_TIMEOUT).send().await?;
        let mime = res.headers().get("content-type").and_then(|h| h.to_str().ok()).unwrap_or_default().split(';').next().unwrap_or_default().trim().to_ascii_lowercase();
        let ext = image_extension(&mime).ok_or(CoreError::Invalid("not_an_image"))?;
        if !res.status().is_success() {
            return Err(CoreError::Invalid("not_an_image"));
        }
        if res.content_length().is_some_and(|n| n > max_bytes) {
            return Err(CoreError::Invalid("too_large"));
        }
        tokio::fs::create_dir_all(&self.dir).await?;
        self.cleanup().await;
        let path = self.dir.join(format!("{}{SUFFIX}{ext}", hex::encode(random_bytes::<6>()?)));
        let mut file = tokio::fs::File::create(&path).await?;
        let mut size = 0u64;
        let written: Result<()> = async {
            while let Some(chunk) = res.chunk().await? {
                size += chunk.len() as u64;
                if size > max_bytes {
                    return Err(CoreError::Invalid("too_large"));
                }
                file.write_all(&chunk).await?;
            }
            file.flush().await?;
            if size == 0 {
                return Err(CoreError::Invalid("not_an_image"));
            }
            Ok(())
        }
        .await;
        if let Err(e) = written {
            drop(file);
            let _ = tokio::fs::remove_file(&path).await;
            return Err(e);
        }
        let mime = if mime == "image/jpg" { "image/jpeg".to_string() } else { mime };
        Ok(LinkedFile { path, mime, size })
    }

    async fn cached(&self, url: &str) -> Option<LinkedFile> {
        if let Some((at, file)) = self.cache.lock().unwrap_or_else(|e| e.into_inner()).get(url)
            && at.elapsed() < CACHE_TTL
            && file.as_ref().is_none_or(|f| f.path.is_file())
        {
            return file.clone();
        }
        let file = self.download(url, MAX_IMAGE).await.ok();
        self.cache.lock().unwrap_or_else(|e| e.into_inner()).insert(url.to_string(), (Instant::now(), file.clone()));
        file
    }

    /// Supprime les images téléchargées il y a plus d'un jour.
    pub async fn cleanup(&self) {
        let Ok(mut dir) = tokio::fs::read_dir(&self.dir).await else { return };
        while let Ok(Some(e)) = dir.next_entry().await {
            let old = e.metadata().await.ok().and_then(|m| m.modified().ok()).and_then(|t| SystemTime::now().duration_since(t).ok()).is_some_and(|age| age > KEEP_FILES);
            if old && e.file_name().to_string_lossy().contains(SUFFIX) {
                let _ = tokio::fs::remove_file(e.path()).await;
            }
        }
    }

    pub fn dir(&self) -> &Path {
        &self.dir
    }

    /// Message prêt à l'envoi : liens d'images d'embed remplacés par des fichiers joints quand
    /// c'est possible. `skip_hosts` : hôtes déjà connus de Fluxer (son serveur de médias).
    pub async fn inline(&self, m: &DraftMessage, skip_hosts: &[String]) -> DraftMessage {
        let mut slots = Vec::new();
        for (ei, e) in m.embeds.iter().enumerate() {
            for (slot, url) in [(EmbedSlot::Image, &e.image.url), (EmbedSlot::Thumbnail, &e.thumbnail.url)] {
                let url = url.trim();
                if !is_link(url) {
                    continue;
                }
                let Some(host) = url::Url::parse(url).ok().and_then(|u| u.host_str().map(str::to_string)) else { continue };
                if !skip_hosts.contains(&host) {
                    slots.push((ei, slot, url.to_string()));
                }
            }
        }
        if slots.is_empty() {
            return m.clone();
        }
        let files = join_all(slots.iter().map(|(_, _, url)| self.cached(url))).await;
        let mut out = m.clone();
        let mut total: u64 = out.attachments.iter().map(|a| a.size).sum();
        for (i, ((ei, slot, _), file)) in slots.iter().zip(files).enumerate() {
            let Some(f) = file else { continue };
            let Some(ext) = image_extension(&f.mime) else { continue };
            if out.attachments.len() >= limits::ATTACHMENTS || total + f.size > MAX_TOTAL {
                continue;
            }
            let e = &mut out.embeds[*ei];
            let short: String = e.id.chars().rev().take(6).collect::<Vec<_>>().into_iter().rev().collect();
            let kind = if *slot == EmbedSlot::Image { "image" } else { "thumbnail" };
            let name = format!("link-{kind}-{short}-{i}.{ext}");
            out.attachments.push(LocalAttachment {
                id: uid(),
                uri: f.path.to_string_lossy().into_owned(),
                name: name.clone(),
                mime_type: f.mime.clone(),
                size: f.size,
                spoiler: false,
                description: String::new(),
                embed_ref: Some(EmbedRef { embed_id: e.id.clone(), slot: *slot }),
            });
            total += f.size;
            match slot {
                EmbedSlot::Image => e.image.url = format!("attachment://{name}"),
                EmbedSlot::Thumbnail => e.thumbnail.url = format!("attachment://{name}"),
            }
        }
        out
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::factory::{new_embed, new_message};
    use wiremock::matchers::{method, path};
    use wiremock::{Mock, MockServer, ResponseTemplate};

    fn tmp_dir() -> PathBuf {
        std::env::temp_dir().join(format!("fh-links-{}", uid()))
    }

    async fn server() -> MockServer {
        let s = MockServer::start().await;
        Mock::given(method("GET")).and(path("/ok.png")).respond_with(ResponseTemplate::new(200).set_body_raw(vec![1u8; 64], "image/png")).mount(&s).await;
        Mock::given(method("GET")).and(path("/page")).respond_with(ResponseTemplate::new(200).set_body_raw("<html>", "text/html")).mount(&s).await;
        Mock::given(method("GET")).and(path("/big.jpg")).respond_with(ResponseTemplate::new(200).set_body_raw(vec![0u8; 4096], "image/jpeg")).mount(&s).await;
        s
    }

    #[tokio::test]
    async fn inlines_reachable_images_only() {
        let s = server().await;
        let dir = tmp_dir();
        let images = LinkedImages::unrestricted(crate::net::api_client("Linux").unwrap(), &dir);
        let mut m = new_message();
        let mut e = new_embed();
        e.image.url = format!("{}/ok.png", s.uri());
        e.thumbnail.url = format!("{}/page", s.uri());
        m.embeds.push(e);
        let mut skipped = new_embed();
        skipped.image.url = "https://media.example/x.png".into();
        m.embeds.push(skipped);

        let out = images.inline(&m, &["media.example".to_string()]).await;
        assert_eq!(out.attachments.len(), 1);
        let a = &out.attachments[0];
        assert_eq!(a.mime_type, "image/png");
        assert_eq!(a.size, 64);
        assert!(std::path::Path::new(&a.uri).is_file());
        assert_eq!(out.embeds[0].image.url, format!("attachment://{}", a.name));
        assert_eq!(out.embeds[0].thumbnail.url, m.embeds[0].thumbnail.url, "une page n'est pas une image : lien gardé");
        assert_eq!(out.embeds[1].image.url, "https://media.example/x.png", "serveur de médias de Fluxer : inutile");
        std::fs::remove_dir_all(dir).unwrap();
    }

    #[tokio::test]
    async fn size_limit_is_enforced_while_streaming() {
        let s = server().await;
        let dir = tmp_dir();
        let images = LinkedImages::unrestricted(crate::net::api_client("Linux").unwrap(), &dir);
        let r = images.download(&format!("{}/big.jpg", s.uri()), 1024).await;
        assert!(matches!(r, Err(CoreError::Invalid("too_large"))));
        let f = images.download(&format!("{}/big.jpg", s.uri()), 8192).await.unwrap();
        assert_eq!((f.mime.as_str(), f.size), ("image/jpeg", 4096));
        let _ = std::fs::remove_dir_all(dir);
    }

    #[tokio::test]
    async fn local_network_is_refused_in_production() {
        let s = server().await;
        let images = LinkedImages::new(crate::net::public_client("Linux").unwrap(), tmp_dir());
        // Le faux serveur écoute sur 127.0.0.1 : refusé avant toute requête.
        assert!(matches!(images.download(&format!("{}/ok.png", s.uri()), MAX_IMAGE).await, Err(CoreError::BlockedAddress(_))));
        assert!(s.received_requests().await.unwrap().is_empty());
    }
}
