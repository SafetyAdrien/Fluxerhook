//! Images de profil (avatar, bannière) et icônes des serveurs gardées sur l'appareil.
//!
//! Leur adresse contient l'empreinte de l'image (`/avatars/<id>/<hash>.png`) : une image changée
//! change d'adresse, un fichier gardé n'est donc jamais périmé. L'interface reçoit `file://…` et
//! affiche l'image sans réseau ; le serveur de médias peut interdire la mise en cache HTTP
//! (`no-store`), ce qui obligeait à tout retélécharger à chaque lancement.

use std::path::PathBuf;
use std::time::Duration;

use crate::app::App;

/// Taille maximale d'une image gardée (une bannière animée peut peser quelques Mo).
const MAX_BYTES: usize = 8 * 1024 * 1024;

impl App {
    fn media_dir(&self) -> PathBuf {
        self.cfg.cache_dir.join("profile-media")
    }

    fn media_file(&self, url: &str) -> PathBuf {
        use sha2::{Digest, Sha256};
        let ext = url.split('?').next().and_then(|p| p.rsplit('.').next()).filter(|e| e.len() <= 4).unwrap_or("img");
        let d = Sha256::digest(url.as_bytes());
        self.media_dir().join(format!("{}.{ext}", hex::encode(&d[..16])))
    }

    /// Fichier local déjà gardé pour cette image, en `file://`.
    pub(crate) fn local_media(&self, url: &str) -> Option<String> {
        let f = self.media_file(url);
        f.is_file().then(|| format!("file://{}", f.display()))
    }

    /// Télécharge et garde l'image (rien si elle l'est déjà) ; renvoie son `file://`.
    pub(crate) async fn fetch_media(&self, url: &str) -> Option<String> {
        if let Some(local) = self.local_media(url) {
            return Some(local);
        }
        let res = tokio::time::timeout(Duration::from_secs(15), self.http.get(url).send()).await.ok()?.ok()?;
        if !res.status().is_success() {
            return None;
        }
        let bytes = tokio::time::timeout(Duration::from_secs(30), res.bytes()).await.ok()?.ok()?;
        if bytes.is_empty() || bytes.len() > MAX_BYTES {
            return None;
        }
        let f = self.media_file(url);
        std::fs::create_dir_all(self.media_dir()).ok()?;
        // écrit à côté puis renomme : jamais de fichier à moitié écrit affiché
        let tmp = f.with_extension(format!("part{}", crate::ids::uid()));
        std::fs::write(&tmp, &bytes).ok()?;
        std::fs::rename(&tmp, &f).ok()?;
        Some(format!("file://{}", f.display()))
    }

    /// Images à afficher : le fichier local quand il est là ; sinon l'adresse distante, et le
    /// fichier est téléchargé en arrière-plan pour la prochaine fois.
    pub(crate) fn localize_later(self: &std::sync::Arc<Self>, urls: Vec<String>) -> Vec<Option<String>> {
        let mut missing = vec![];
        let out = urls
            .iter()
            .map(|u| {
                let l = self.local_media(u);
                if l.is_none() {
                    missing.push(u.clone());
                }
                l
            })
            .collect();
        if !missing.is_empty()
            && let Ok(rt) = tokio::runtime::Handle::try_current()
        {
            let app = self.clone();
            rt.spawn(async move {
                use futures_util::StreamExt;
                futures_util::stream::iter(missing).for_each_concurrent(6, |u| { let app = app.clone(); async move { let _ = app.fetch_media(&u).await; } }).await;
            });
        }
        out
    }

    /// Vide les images gardées (déconnexion).
    pub(crate) fn clear_profile_media(&self) {
        let _ = std::fs::remove_dir_all(self.media_dir());
    }
}
