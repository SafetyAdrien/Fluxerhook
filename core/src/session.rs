//! Session : compte Fluxer actif, comptes enregistrés (changement rapide), profil du compte et du
//! bot, et leurs serveurs. Reprend `state/session.tsx` de l'ancienne app, au même format de stockage
//! (`fluxerhooks:accounts:v1`, tokens `fluxerhooks_acct_<id>` dans le trousseau).

use serde::{Deserialize, Serialize};
use serde_json::{Value, json};

use crate::api::Endpoints;
use crate::api::account::Credential;
use crate::api::types::FluxerUser;
use crate::app::{ACCOUNTS_KEY, App};
use crate::error::{CoreError, Result};
use crate::secrets::{BOT_TOKEN, USER_TOKEN, account_token_key};

/// Compte enregistré (même JSON que l'ancienne app).
#[derive(Debug, Clone, PartialEq, Eq, Default, Serialize, Deserialize)]
#[serde(default, rename_all = "camelCase")]
pub struct SavedAccount {
    pub id: String,
    pub username: String,
    #[serde(rename = "global_name")]
    pub global_name: Option<String>,
    pub avatar: Option<String>,
    pub last_used: i64,
}

/// Compte utilisateur ou bot.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Source {
    User,
    Bot,
}

fn media(ep: &Endpoints, kind: &str, id: &str, hash: Option<&str>, size: u32) -> Option<String> {
    let h = hash.filter(|h| !h.is_empty())?;
    let ext = if h.starts_with("a_") { "gif" } else { "png" };
    Some(format!("{}/{kind}/{id}/{h}.{ext}?size={size}", ep.media))
}

/// Préfixe du cache local d'affichage (profil, serveurs) : ni synchronisé ni sauvegardé.
pub const CACHE_PREFIX: &str = "fh-cache:";

impl App {
    /// Clé de cache liée au token (empreinte, jamais le token) : changer de compte ou de bot
    /// change de clé, sans risque d'afficher le profil d'un autre.
    fn cache_key(&self, kind: &str, source: Source) -> Option<String> {
        use sha2::{Digest, Sha256};
        let token = match source {
            Source::User => self.secret(USER_TOKEN)?,
            Source::Bot => self.secret(BOT_TOKEN)?,
        };
        let digest = Sha256::digest(token.as_bytes());
        Some(format!("{CACHE_PREFIX}{kind}:{}", hex::encode(&digest[..12])))
    }

    pub(crate) fn put_cache(&self, kind: &str, source: Source, value: &Value) {
        if let Some(k) = self.cache_key(kind, source) {
            let _ = self.store.set(&k, &value.to_string());
        }
    }

    /// Dernier profil (`kind` = "profile") ou dernière liste de serveurs ("guilds") connus, pour un
    /// affichage immédiat avant l'actualisation réseau.
    pub fn cached_view(&self, kind: &str, source: Source) -> Option<String> {
        let raw = self.store.get(&self.cache_key(kind, source)?).ok().flatten()?;
        // image gardée effacée entre-temps (cache vidé par le système) : adresse distante
        let Ok(mut v) = serde_json::from_str::<Value>(&raw) else { return Some(raw) };
        fn fix(o: &mut Value) {
            for (shown, remote) in [("avatarUrl", "avatarRemote"), ("bannerUrl", "bannerRemote"), ("iconUrl", "iconRemote")] {
                let gone = o.get(shown).and_then(Value::as_str).and_then(|u| u.strip_prefix("file://")).is_some_and(|p| !std::path::Path::new(p).is_file());
                if gone {
                    let r = o.get(remote).cloned().unwrap_or(Value::Null);
                    o[shown] = r;
                }
            }
        }
        match &mut v {
            Value::Array(list) => list.iter_mut().for_each(fix),
            o @ Value::Object(_) => fix(o),
            _ => {}
        }
        Some(v.to_string())
    }

    /// Oublie le profil et les serveurs mis en cache pour le token actuel (bot retiré, compte oublié).
    pub(crate) fn forget_view_cache(&self, source: Source) {
        for kind in ["profile", "guilds"] {
            if let Some(k) = self.cache_key(kind, source) {
                let _ = self.store.remove(&k);
            }
        }
    }

    /// Vide le cache d'affichage (déconnexion).
    pub fn clear_view_cache(&self) {
        if let Ok(list) = self.store.entries_with_prefix(CACHE_PREFIX) {
            for (k, _) in list {
                let _ = self.store.remove(&k);
            }
        }
    }

    pub(crate) fn credential_of(&self, source: Source) -> Option<Credential> {
        match source {
            Source::User => self.secret(USER_TOKEN).map(Credential::User),
            Source::Bot => self.secret(BOT_TOKEN).map(Credential::Bot),
        }
    }

    pub fn has_user(&self) -> bool {
        self.secret(USER_TOKEN).is_some()
    }

    /// Profil affichable (nom, avatar, bannière, couleur, bio…), avec les URL de médias.
    pub async fn profile_view(&self, source: Source) -> Result<Value> {
        let cred = self.credential_of(source).ok_or(CoreError::Invalid("no_credential"))?;
        let api = self.api().await?;
        let ep = self.endpoints().await?;
        // Compte et profil complet en même temps quand l'identifiant du compte est déjà connu
        // (un aller-retour au lieu de deux) ; sinon, le profil attend le compte.
        let known = if source == Source::User { self.sync.account() } else { None };
        let (me, profile) = match known {
            Some(id) => {
                let (me, profile) = tokio::join!(api.me(&cred), api.profile(&cred, &id));
                let me = me?;
                // compte changé entre-temps : le profil lu n'est pas le sien
                let profile = if me.id == id { profile.ok() } else { api.profile(&cred, &me.id).await.ok() };
                (me, profile)
            }
            None => {
                let me = api.me(&cred).await?;
                // Le profil complet (bio, bannière) : au mieux, il peut être refusé.
                let profile = api.profile(&cred, &me.id).await.ok();
                (me, profile)
            }
        };
        if source == Source::User {
            self.register_account(&me);
        }
        let p = profile.as_ref().map(|p| &p.user_profile);
        let banner = me.banner.clone().or_else(|| p.and_then(|p| p.banner.clone()));
        // avatar et bannière gardés sur l'appareil : affichés sans réseau aux prochains lancements
        let avatar_url = media(&ep, "avatars", &me.id, me.avatar.as_deref(), 256);
        let banner_url = media(&ep, "banners", &me.id, banner.as_deref(), 600);
        let fetch = |u: Option<String>| async move {
            match u {
                Some(u) => self.fetch_media(&u).await.or(Some(u)),
                None => None,
            }
        };
        let (avatar_shown, banner_shown) = tokio::join!(fetch(avatar_url.clone()), fetch(banner_url.clone()));
        let view = json!({
            "id": me.id,
            "username": me.username,
            "name": me.global_name.clone().filter(|n| !n.is_empty()).unwrap_or_else(|| me.username.clone()),
            "avatarUrl": avatar_shown,
            "bannerUrl": banner_shown,
            "avatarRemote": avatar_url,
            "bannerRemote": banner_url,
            "accentColor": me.accent_color.or_else(|| p.and_then(|p| p.accent_color.or(p.banner_color))),
            "bio": me.bio.clone().or_else(|| p.and_then(|p| p.bio.clone())).filter(|b| !b.trim().is_empty()),
            "pronouns": me.pronouns.clone().or_else(|| p.and_then(|p| p.pronouns.clone())).filter(|b| !b.trim().is_empty()),
            "premium": profile.as_ref().and_then(|p| p.premium_type).unwrap_or(0) > 0,
            "bot": source == Source::Bot,
        });
        self.put_cache("profile", source, &view);
        Ok(view)
    }

    /// Serveurs du compte ou du bot, avec leur icône.
    pub async fn guilds_view(self: &std::sync::Arc<Self>, source: Source) -> Result<Vec<Value>> {
        let cred = self.credential_of(source).ok_or(CoreError::Invalid("no_credential"))?;
        let api = self.api().await?;
        let ep = self.endpoints().await?;
        let list = api.guilds(&cred).await?;
        self.store_browse_guilds(&ep, source == Source::Bot, &list);
        let me = self.sync.account();
        let icons: Vec<Option<String>> = list.iter().map(|g| media(&ep, "icons", &g.id, g.icon.as_deref(), 96)).collect();
        // icônes gardées sur l'appareil ; celles qui manquent arrivent en arrière-plan
        let local = self.localize_later(icons.iter().flatten().cloned().collect());
        let mut local = local.into_iter();
        let views: Vec<Value> = list
            .into_iter()
            .zip(icons)
            .map(|(g, icon)| {
                let owner = g.owner_id.as_deref().is_some_and(|o| Some(o) == me.as_deref());
                let shown = icon.as_ref().map(|remote| local.next().flatten().unwrap_or_else(|| remote.clone()));
                json!({ "id": g.id, "name": g.name, "iconUrl": shown, "iconRemote": icon, "owner": owner })
            })
            .collect();
        self.put_cache("guilds", source, &Value::Array(views.clone()));
        Ok(views)
    }

    /* ---------- Comptes enregistrés ---------- */

    /// Comptes enregistrés pour l'affichage : JSON de l'ancienne app plus `avatarUrl`, l'avatar
    /// gardé sur l'appareil (le même fichier que celui du profil) ou, à défaut, son adresse — il est
    /// alors téléchargé en arrière-plan pour la prochaine fois.
    pub fn saved_accounts_view(self: &std::sync::Arc<Self>) -> Value {
        let list = self.saved_accounts();
        let ep = self.endpoints_now();
        let remote: Vec<Option<String>> = list.iter().map(|a| ep.as_ref().and_then(|ep| media(ep, "avatars", &a.id, a.avatar.as_deref(), 256))).collect();
        let mut local = self.localize_later(remote.iter().flatten().cloned().collect()).into_iter();
        Value::Array(
            list.iter()
                .zip(remote)
                .map(|(a, r)| {
                    let mut v = serde_json::to_value(a).unwrap_or(Value::Null);
                    let shown = r.map(|r| local.next().flatten().unwrap_or(r));
                    if let Value::Object(o) = &mut v {
                        o.insert("avatarUrl".into(), shown.map(Value::String).unwrap_or(Value::Null));
                    }
                    v
                })
                .collect(),
        )
    }

    pub fn saved_accounts(&self) -> Vec<SavedAccount> {
        self.store.get(ACCOUNTS_KEY).ok().flatten().and_then(|s| serde_json::from_str(&s).ok()).unwrap_or_default()
    }

    fn save_accounts(&self, list: &[SavedAccount]) {
        if let Ok(s) = serde_json::to_string(list) {
            let _ = self.store.set(ACCOUNTS_KEY, &s);
        }
    }

    /// Mémorise le compte actif (en tête de liste), après une réponse du serveur pour son token.
    fn register_account(&self, me: &FluxerUser) {
        // le token n'est réécrit (chiffrement du trousseau) que s'il a changé
        if let Some(token) = self.secret(USER_TOKEN)
            && self.secret(&account_token_key(&me.id)).as_deref() != Some(token.as_str())
        {
            let _ = self.set_secret(&account_token_key(&me.id), Some(&token));
        }
        let entry = SavedAccount {
            id: me.id.clone(),
            username: me.username.clone(),
            global_name: me.global_name.clone(),
            avatar: me.avatar.clone(),
            last_used: chrono::Utc::now().timestamp_millis(),
        };
        let mut list = self.saved_accounts();
        list.retain(|a| a.id != me.id);
        list.insert(0, entry);
        self.save_accounts(&list);
        self.sync.set_account(Some(me.id.clone()));
    }

    /// Passe sur un compte enregistré. `false` : il faut se reconnecter (token absent ou refusé).
    pub async fn switch_account(&self, id: &str) -> Result<bool> {
        let Some(token) = self.secret(&account_token_key(id)) else { return Ok(false) };
        let api = self.api().await?;
        let refused = match api.me(&Credential::User(token.clone())).await {
            Ok(me) => me.id != id,
            Err(CoreError::Api(e)) => matches!(e.status, 401 | 403),
            Err(_) => false,
        };
        match refused {
            true => {
                let _ = self.set_secret(&account_token_key(id), None);
                // déjà basculé par [`Self::switch_account_local`] : la session refusée est fermée
                if self.secret(USER_TOKEN).as_deref() == Some(token.as_str()) {
                    self.set_secret(USER_TOKEN, None)?;
                    self.sync.set_account(None);
                }
                Ok(false)
            }
            // réponse correcte, ou erreur réseau : on bascule quand même
            false => self.switch_account_local(id),
        }
    }

    /// Bascule tout de suite sur un compte enregistré, sans réseau (false : pas de token gardé).
    /// L'interface affiche son profil en cache et vérifie le token ensuite ([`Self::switch_account`]).
    pub fn switch_account_local(&self, id: &str) -> Result<bool> {
        let Some(token) = self.secret(&account_token_key(id)) else { return Ok(false) };
        self.set_secret(USER_TOKEN, Some(&token))?;
        self.sync.set_account(Some(id.to_string()));
        let mut list = self.saved_accounts();
        if let Some(a) = list.iter_mut().find(|a| a.id == id) {
            a.last_used = chrono::Utc::now().timestamp_millis();
        }
        list.sort_by_key(|a| -a.last_used);
        self.save_accounts(&list);
        Ok(true)
    }

    /// Oublie un compte enregistré (sans fermer sa session côté serveur).
    pub fn forget_account(&self, id: &str) -> Result<()> {
        self.set_secret(&account_token_key(id), None)?;
        let mut list = self.saved_accounts();
        list.retain(|a| a.id != id);
        self.save_accounts(&list);
        Ok(())
    }

    /// Ferme la session du compte actif (sur le serveur aussi) et l'oublie.
    pub async fn sign_out(&self) -> Result<()> {
        if let Some(token) = self.secret(USER_TOKEN) {
            if let Ok(api) = self.api().await {
                api.logout(&token).await;
            }
            if let Some(id) = self.sync.account() {
                self.forget_account(&id)?;
            }
        }
        self.set_secret(USER_TOKEN, None)?;
        self.sync.set_account(None);
        self.clear_view_cache();
        self.clear_profile_media();
        Ok(())
    }
}

#[cfg(test)]
mod cache_tests {
    use super::*;

    #[test]
    fn view_cache_is_bound_to_the_token_and_cleared_on_sign_out() {
        let dir = std::env::temp_dir().join(format!("fh-cache-{}", crate::ids::uid()));
        let cfg = crate::app::AppConfig { data_dir: dir.join("data"), cache_dir: dir.join("cache"), platform: "linux".into(), device_name: "t".into(), can_host: false };
        let app = App::open(cfg, std::sync::Arc::new(crate::secrets::MemorySecrets::default())).unwrap();
        assert!(app.cached_view("profile", Source::User).is_none());
        app.set_secret(USER_TOKEN, Some("tok-a")).unwrap();
        app.put_cache("profile", Source::User, &json!({ "name": "A" }));
        assert!(app.cached_view("profile", Source::User).unwrap().contains("\"A\""));
        // autre compte : pas le profil du précédent
        app.set_secret(USER_TOKEN, Some("tok-b")).unwrap();
        assert!(app.cached_view("profile", Source::User).is_none());
        // jamais le token en clair dans la clé
        assert!(app.store.entries_with_prefix(CACHE_PREFIX).unwrap().iter().all(|(k, _)| !k.contains("tok-")));
        app.set_bot_token(Some("bot-1")).unwrap();
        app.put_cache("guilds", Source::Bot, &json!([]));
        app.set_bot_token(None).unwrap();
        app.set_bot_token(Some("bot-1")).unwrap();
        assert!(app.cached_view("guilds", Source::Bot).is_none());
        app.clear_view_cache();
        assert!(app.store.entries_with_prefix(CACHE_PREFIX).unwrap().is_empty());
    }

    #[test]
    fn local_switch_needs_a_saved_token_and_shows_that_account() {
        let dir = std::env::temp_dir().join(format!("fh-switch-{}", crate::ids::uid()));
        let cfg = crate::app::AppConfig { data_dir: dir.join("data"), cache_dir: dir.join("cache"), platform: "linux".into(), device_name: "t".into(), can_host: false };
        let app = App::open(cfg, std::sync::Arc::new(crate::secrets::MemorySecrets::default())).unwrap();
        assert!(!app.switch_account_local("42").unwrap());
        app.set_secret(&account_token_key("42"), Some("tok-42")).unwrap();
        app.set_secret(USER_TOKEN, Some("tok-42")).unwrap();
        app.put_cache("profile", Source::User, &json!({ "name": "Quarante-deux" }));
        app.set_secret(USER_TOKEN, Some("tok-other")).unwrap();
        assert!(app.switch_account_local("42").unwrap());
        assert_eq!(app.secret(USER_TOKEN).as_deref(), Some("tok-42"));
        assert_eq!(app.sync.account().as_deref(), Some("42"));
        assert!(app.cached_view("profile", Source::User).unwrap().contains("Quarante-deux"));
    }
}
