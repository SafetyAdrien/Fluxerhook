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

impl App {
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
        let me = api.me(&cred).await?;
        if source == Source::User {
            self.register_account(&me);
        }
        // Le profil complet (bio, bannière) : au mieux, il peut être refusé.
        let profile = api.profile(&cred, &me.id).await.ok();
        let p = profile.as_ref().map(|p| &p.user_profile);
        let banner = me.banner.clone().or_else(|| p.and_then(|p| p.banner.clone()));
        Ok(json!({
            "id": me.id,
            "username": me.username,
            "name": me.global_name.clone().filter(|n| !n.is_empty()).unwrap_or_else(|| me.username.clone()),
            "avatarUrl": media(&ep, "avatars", &me.id, me.avatar.as_deref(), 256),
            "bannerUrl": media(&ep, "banners", &me.id, banner.as_deref(), 600),
            "accentColor": me.accent_color.or_else(|| p.and_then(|p| p.accent_color.or(p.banner_color))),
            "bio": me.bio.clone().or_else(|| p.and_then(|p| p.bio.clone())).filter(|b| !b.trim().is_empty()),
            "pronouns": me.pronouns.clone().or_else(|| p.and_then(|p| p.pronouns.clone())).filter(|b| !b.trim().is_empty()),
            "premium": profile.as_ref().and_then(|p| p.premium_type).unwrap_or(0) > 0,
            "bot": source == Source::Bot,
        }))
    }

    /// Serveurs du compte ou du bot, avec leur icône.
    pub async fn guilds_view(&self, source: Source) -> Result<Vec<Value>> {
        let cred = self.credential_of(source).ok_or(CoreError::Invalid("no_credential"))?;
        let api = self.api().await?;
        let ep = self.endpoints().await?;
        let list = api.guilds(&cred).await?;
        Ok(list
            .into_iter()
            .map(|g| {
                let owner = g.owner_id.as_deref().is_some_and(|o| Some(o) == self.sync.account().as_deref());
                json!({ "id": g.id, "name": g.name, "iconUrl": media(&ep, "icons", &g.id, g.icon.as_deref(), 96), "owner": owner })
            })
            .collect())
    }

    /* ---------- Comptes enregistrés ---------- */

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
        if let Some(token) = self.secret(USER_TOKEN) {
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
        match api.me(&Credential::User(token.clone())).await {
            Ok(me) if me.id != id => {
                let _ = self.set_secret(&account_token_key(id), None);
                Ok(false)
            }
            Err(CoreError::Api(e)) if matches!(e.status, 401 | 403) => {
                let _ = self.set_secret(&account_token_key(id), None);
                Ok(false)
            }
            // réponse correcte, ou erreur réseau : on bascule quand même
            _ => {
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
        }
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
        Ok(())
    }
}
