//! Parcourir ses serveurs (ancienne app : BotBrowser) avec le compte Fluxer ou le bot : serveurs
//! (et le rôle qu'on y a), salons et fils, webhooks du serveur ou d'un salon, création d'un webhook.

use serde_json::{Value, json};

use crate::api::types::ApiWebhook;
use crate::api::{Endpoints, webhook_url_of};
use crate::app::App;
use crate::error::{CoreError, Result};
use crate::session::Source;

const ADMINISTRATOR: u64 = 1 << 3;
const MANAGE_WEBHOOKS: u64 = 1 << 29;

fn source(bot: bool) -> Source {
    if bot { Source::Bot } else { Source::User }
}

/// Rôle d'après le propriétaire et les permissions : owner, admin, webhooks, member (absent : inconnu).
pub fn guild_role(owner_id: Option<&str>, me: Option<&str>, permissions: Option<&str>) -> Option<&'static str> {
    if me.is_some() && owner_id == me {
        return Some("owner");
    }
    let p: u64 = permissions?.parse().ok()?;
    Some(if p & ADMINISTRATOR != 0 {
        "admin"
    } else if p & MANAGE_WEBHOOKS != 0 {
        "webhooks"
    } else {
        "member"
    })
}

fn media(ep: &Endpoints, kind: &str, id: &str, hash: Option<&str>) -> Option<String> {
    let h = hash.filter(|h| !h.is_empty())?;
    let ext = if h.starts_with("a_") { "gif" } else { "png" };
    Some(format!("{}/{kind}/{id}/{h}.{ext}?size=96", ep.media))
}

/// Webhook utilisable (avec son token) : adresse complète et avatar.
fn hook_json(ep: &Endpoints, w: &ApiWebhook) -> Option<Value> {
    let token = w.token.as_deref().filter(|t| !t.is_empty())?;
    if w.kind != 1 {
        return None;
    }
    Some(json!({
        "id": w.id,
        "name": w.name,
        "channelId": w.channel_id,
        "avatarUrl": media(ep, "avatars", &w.id, w.avatar.as_deref()),
        "url": webhook_url_of(ep, &w.id, token),
    }))
}

impl App {
    /// Serveurs du compte ou du bot, avec leur icône et le rôle qu'on y a.
    pub async fn browse_guilds(&self, bot: bool) -> Result<Value> {
        let cred = self.credential_of(source(bot)).ok_or(CoreError::Invalid("no_credential"))?;
        let api = self.api().await?;
        let ep = self.endpoints().await?;
        let list = api.guilds(&cred).await?;
        Ok(self.store_browse_guilds(&ep, bot, &list))
    }

    /// Liste de « Mes serveurs » à partir des serveurs lus, mise en cache (aussi remplie par le
    /// chargement du profil : la page s'ouvre alors sans attendre le réseau).
    pub(crate) fn store_browse_guilds(&self, ep: &Endpoints, bot: bool, list: &[crate::api::types::ApiGuild]) -> Value {
        let me = if bot { None } else { self.sync.account() };
        let v = Value::Array(
            list.iter()
                .map(|g| {
                    json!({
                        "id": g.id,
                        "name": g.name,
                        "iconUrl": media(ep, "icons", &g.id, g.icon.as_deref()).map(|u| self.local_media(&u).unwrap_or(u)),
                        "iconRemote": media(ep, "icons", &g.id, g.icon.as_deref()),
                        "role": guild_role(g.owner_id.as_deref(), me.as_deref(), g.permissions.as_deref()),
                    })
                })
                .collect(),
        );
        self.put_cache("browse-guilds", source(bot), &v);
        v
    }

    /// Salons et fils actifs d'un serveur, et ses webhooks (null s'ils sont inaccessibles).
    pub async fn browse_guild(&self, bot: bool, guild_id: &str) -> Result<Value> {
        let cred = self.credential_of(source(bot)).ok_or(CoreError::Invalid("no_credential"))?;
        let api = self.api().await?;
        let ep = self.endpoints().await?;
        let (channels, hooks) = tokio::join!(api.channels(&cred, guild_id), api.guild_webhooks(&cred, guild_id));
        let channels = channels?;
        let threads = api.active_threads(&cred, guild_id, &channels).await;
        let (webhooks, hooks_error) = match hooks {
            Ok(h) => (Value::Array(h.iter().filter_map(|w| hook_json(&ep, w)).collect()), Value::Null),
            Err(e) => (Value::Null, Value::String(e.to_string())),
        };
        let v = json!({ "channels": channels, "threads": threads, "webhooks": webhooks, "webhooksError": hooks_error });
        self.put_cache(&format!("browse-guild:{guild_id}"), source(bot), &v);
        Ok(v)
    }

    /// Webhooks d'un salon, et ses posts archivés si c'est un forum.
    pub async fn browse_channel(&self, bot: bool, channel_id: &str) -> Result<Value> {
        let cred = self.credential_of(source(bot)).ok_or(CoreError::Invalid("no_credential"))?;
        let api = self.api().await?;
        let ep = self.endpoints().await?;
        let (hooks, channel) = tokio::join!(api.webhooks(&cred, channel_id), api.channel(&cred, channel_id));
        let webhooks = match hooks {
            Ok(h) => Value::Array(h.iter().filter_map(|w| hook_json(&ep, w)).collect()),
            // le bot n'a pas toujours le droit de lire les webhooks : il publie alors lui-même
            Err(_) if bot => Value::Array(vec![]),
            Err(e) => return Err(e),
        };
        let archived = match channel {
            Ok(c) if [15, 16].contains(&c.kind) => api.archived_threads(&cred, channel_id).await.unwrap_or_default(),
            _ => vec![],
        };
        let v = json!({ "webhooks": webhooks, "archived": archived });
        self.put_cache(&format!("browse-channel:{channel_id}"), source(bot), &v);
        Ok(v)
    }

    /// Crée un webhook dans un salon (permission « Gérer les webhooks ») ; renvoie le webhook.
    pub async fn create_channel_webhook(&self, bot: bool, channel_id: &str, name: &str) -> Result<Value> {
        let cred = self.credential_of(source(bot)).ok_or(CoreError::Invalid("no_credential"))?;
        let api = self.api().await?;
        let ep = self.endpoints().await?;
        let name = if name.trim().is_empty() { "FluxerHooks" } else { name.trim() };
        let w = api.create_webhook(&cred, channel_id, name).await?;
        hook_json(&ep, &w).ok_or(CoreError::Invalid("webhook_without_token"))
    }
}

#[cfg(test)]
mod tests {
    use super::guild_role;

    #[test]
    fn roles_from_permissions() {
        assert_eq!(guild_role(Some("1"), Some("1"), Some("0")), Some("owner"));
        assert_eq!(guild_role(Some("2"), Some("1"), Some("8")), Some("admin"));
        assert_eq!(guild_role(None, None, Some(&(1u64 << 29).to_string())), Some("webhooks"));
        assert_eq!(guild_role(None, None, Some("1024")), Some("member"));
        assert_eq!(guild_role(None, None, None), None);
    }
}
