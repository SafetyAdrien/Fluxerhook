//! Systèmes du bot vus par l'interface : liste, données d'un serveur du bot, publication du message
//! des rôles par réaction (ou reprise d'un message existant), activation, suppression. Reprend
//! `screens/BotSystemsPanel.tsx` de l'ancienne app ; le fonctionnement en direct est dans
//! `bot_engine` / `bot_runtime`.

use chrono::Utc;
use serde_json::{Value, json};

use crate::api::account::Credential;
use crate::api::http::Auth;
use crate::app::App;
use crate::bot_engine::{BOT_SYSTEMS_KEY, emoji_param};
use crate::error::{CoreError, Result};
use crate::model::{BotSystem, BotSystemKind};
use crate::secrets::BOT_TOKEN;

/// Salons où le bot peut écrire (texte, annonces) : types de Fluxer.
const TEXT_TYPES: [u32; 2] = [0, 5];

impl App {
    pub fn bot_systems(&self) -> Vec<BotSystem> {
        self.store.get(BOT_SYSTEMS_KEY).ok().flatten().and_then(|s| serde_json::from_str(&s).ok()).unwrap_or_default()
    }

    async fn save_bot_systems(&self, list: &[BotSystem]) -> Result<()> {
        self.store.set(BOT_SYSTEMS_KEY, &serde_json::to_string(list)?)?;
        self.refresh_bot_systems().await;
        Ok(())
    }

    fn bot_token(&self) -> Result<String> {
        self.secret(BOT_TOKEN).ok_or(CoreError::Invalid("bot_token_missing"))
    }

    /// Salons textuels, rôles et émojis d'un serveur du bot (JSON).
    pub async fn bot_guild_data(&self, guild_id: &str) -> Result<Value> {
        let cred = Credential::Bot(self.bot_token()?);
        let api = self.api().await?;
        let (channels, roles, emojis) = tokio::join!(api.channels(&cred, guild_id), api.roles(&cred, guild_id), api.emojis(&cred, guild_id));
        let mut channels: Vec<_> = channels?.into_iter().filter(|c| TEXT_TYPES.contains(&c.kind)).collect();
        channels.sort_by_key(|c| c.position.unwrap_or(0));
        let mut roles: Vec<_> = roles.unwrap_or_default().into_iter().filter(|r| r.name != "@everyone" && r.id != guild_id).collect();
        roles.sort_by_key(|r| -r.position);
        Ok(json!({ "channels": channels, "roles": roles, "emojis": emojis.unwrap_or_default() }))
    }

    /// Enregistre un système. Rôles par réaction : publie son message (ou reprend `existing_ref`,
    /// lien ou ID d'un message du salon), met à jour le texte d'un message déjà publié, ajoute les
    /// réactions. Bienvenue / départ : cet appareil les envoie.
    pub async fn save_bot_system(&self, mut sys: BotSystem, existing_ref: Option<&str>) -> Result<BotSystem> {
        if sys.guild_id.is_empty() || sys.channel_id.is_empty() {
            return Err(CoreError::Invalid("bot_system_incomplete"));
        }
        let now = crate::automation::iso(Utc::now());
        if sys.id.is_empty() {
            sys.id = crate::ids::uid();
            sys.created_at = now.clone();
        } else {
            sys.updated_at = Some(now);
        }
        sys.content = sys.content.trim().to_string();
        let mut list = self.bot_systems();
        let previous = list.iter().find(|s| s.id == sys.id).cloned();
        if sys.kind == BotSystemKind::ReactionRoles {
            sys.pairs.retain(|p| !p.role_id.is_empty() && !p.emoji.name.is_empty());
            if sys.pairs.is_empty() {
                return Err(CoreError::Invalid("bot_system_incomplete"));
            }
            let mut keys: Vec<String> = sys.pairs.iter().map(|p| emoji_param(&p.emoji)).collect();
            keys.sort();
            keys.dedup();
            if keys.len() != sys.pairs.len() {
                return Err(CoreError::Invalid("duplicate_emoji"));
            }
            let token = self.bot_token()?;
            let api = self.api().await?;
            let auth = || Auth::Bot(&token);
            let mut channel = sys.channel_id.clone();
            let message_id = match previous.as_ref().and_then(|p| p.message_id.clone()).or(sys.message_id.clone()) {
                Some(id) => {
                    if previous.as_ref().is_some_and(|p| p.content != sys.content) && !sys.content.is_empty() {
                        let _ = api.edit_text(auth(), &channel, &id, &sys.content).await;
                    }
                    id
                }
                None => match existing_ref.map(str::trim).filter(|r| !r.is_empty()) {
                    Some(r) => {
                        let mref = crate::parse::parse_message_ref(r).ok_or(CoreError::Invalid("bad_message_ref"))?;
                        if let Some(c) = mref.channel_id {
                            channel = c;
                        }
                        api.message(&Credential::Bot(token.clone()), &channel, &mref.message_id).await?;
                        mref.message_id
                    }
                    None => {
                        if sys.content.is_empty() {
                            return Err(CoreError::Invalid("bot_system_incomplete"));
                        }
                        api.send_text(auth(), &channel, &sys.content, false).await?.id
                    }
                },
            };
            for p in &sys.pairs {
                api.add_reaction(auth(), &channel, &message_id, &emoji_param(&p.emoji)).await?;
                tokio::time::sleep(std::time::Duration::from_millis(300)).await;
            }
            sys.channel_id = channel;
            sys.message_id = Some(message_id);
        } else {
            if sys.content.is_empty() {
                return Err(CoreError::Invalid("bot_system_incomplete"));
            }
            sys.device = previous.as_ref().and_then(|p| p.device.clone()).or_else(|| Some(self.sync.device_id().to_string()));
        }
        sys.enabled = true;
        match list.iter_mut().find(|s| s.id == sys.id) {
            Some(s) => *s = sys.clone(),
            None => list.insert(0, sys.clone()),
        }
        self.save_bot_systems(&list).await?;
        Ok(sys)
    }

    pub async fn toggle_bot_system(&self, id: &str, enabled: bool) -> Result<()> {
        let mut list = self.bot_systems();
        if let Some(s) = list.iter_mut().find(|s| s.id == id) {
            s.enabled = enabled;
        }
        self.save_bot_systems(&list).await
    }

    pub async fn delete_bot_system(&self, id: &str) -> Result<()> {
        let mut list = self.bot_systems();
        list.retain(|s| s.id != id);
        self.save_bot_systems(&list).await
    }
}
