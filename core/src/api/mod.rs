//! Client de l'API Fluxer : webhooks, envoi direct par le bot, compte utilisateur, connexion.

pub mod account;
pub mod endpoints;
pub mod http;
pub mod messages;
pub mod types;

pub use endpoints::{EndpointResolver, Endpoints};
pub use http::{Auth, Body, FluxerApi, Req, UploadFile};

use percent_encoding::{NON_ALPHANUMERIC, utf8_percent_encode};

use crate::error::{CoreError, Result};
use crate::parse::is_snowflake;

/// Identifiant Fluxer vérifié avant d'entrer dans un chemin d'URL.
pub(crate) fn id(s: &str) -> Result<&str> {
    let s = s.trim();
    if is_snowflake(s) { Ok(s) } else { Err(CoreError::Invalid("bad_id")) }
}

/// Segment d'URL encodé (émoji de réaction…).
pub(crate) fn seg(s: &str) -> String {
    utf8_percent_encode(s, NON_ALPHANUMERIC).to_string()
}

/* ---------- Médias ---------- */

fn ext(hash: &str) -> &'static str {
    if hash.starts_with("a_") { "gif" } else { "png" }
}

pub fn avatar_url(ep: &Endpoints, user_id: &str, hash: Option<&str>, size: u32) -> Option<String> {
    hash.filter(|h| !h.is_empty()).map(|h| format!("{}/avatars/{user_id}/{h}.{}?size={size}", ep.media, ext(h)))
}

pub fn banner_url(ep: &Endpoints, user_id: &str, hash: Option<&str>, size: u32) -> Option<String> {
    hash.filter(|h| !h.is_empty()).map(|h| format!("{}/banners/{user_id}/{h}.{}?size={size}", ep.media, ext(h)))
}

pub fn guild_icon_url(ep: &Endpoints, guild_id: &str, hash: Option<&str>, size: u32) -> Option<String> {
    hash.filter(|h| !h.is_empty()).map(|h| format!("{}/icons/{guild_id}/{h}.{}?size={size}", ep.media, ext(h)))
}

pub fn emoji_url(ep: &Endpoints, emoji_id: &str, animated: bool, size: u32) -> String {
    format!("{}/emojis/{emoji_id}.webp?size={size}{}", ep.media, if animated { "&animated=true" } else { "" })
}

pub fn message_link(ep: &Endpoints, guild_id: &str, channel_id: &str, message_id: &str) -> String {
    format!("{}/channels/{guild_id}/{channel_id}/{message_id}", ep.webapp)
}

pub fn webhook_url_of(ep: &Endpoints, webhook_id: &str, token: &str) -> String {
    format!("{}/webhooks/{webhook_id}/{token}", ep.api)
}
