//! Objets renvoyés par l'API Fluxer. Lecture tolérante : champs absents → valeur par défaut,
//! champs inconnus conservés (`extra`) quand l'objet est réaffiché ou réenregistré.

use serde::{Deserialize, Serialize};
use serde_json::{Map, Value};

use crate::model::ApiForumTag;

#[derive(Debug, Clone, PartialEq, Default, Serialize, Deserialize)]
#[serde(default)]
pub struct FluxerUser {
    pub id: String,
    pub username: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub discriminator: Option<String>,
    pub global_name: Option<String>,
    pub avatar: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub banner: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub bio: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub pronouns: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub accent_color: Option<u32>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub email: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub verified: Option<bool>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub mfa_enabled: Option<bool>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub premium_type: Option<u32>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub bot: Option<bool>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub flags: Option<u64>,
    #[serde(flatten)]
    pub extra: Map<String, Value>,
}

impl FluxerUser {
    /// Nom affiché : nom global, sinon nom d'utilisateur.
    pub fn display_name(&self) -> &str {
        self.global_name.as_deref().filter(|n| !n.is_empty()).unwrap_or(&self.username)
    }
}

#[derive(Debug, Clone, PartialEq, Default, Serialize, Deserialize)]
#[serde(default)]
pub struct UserProfileData {
    pub bio: Option<String>,
    pub pronouns: Option<String>,
    pub banner: Option<String>,
    pub banner_color: Option<u32>,
    pub accent_color: Option<u32>,
}

#[derive(Debug, Clone, PartialEq, Default, Serialize, Deserialize)]
#[serde(default)]
pub struct ConnectedAccount {
    pub id: String,
    #[serde(rename = "type")]
    pub kind: String,
    pub name: String,
    pub verified: bool,
}

/// Réponse de `GET /users/{id}/profile`.
#[derive(Debug, Clone, PartialEq, Default, Serialize, Deserialize)]
#[serde(default)]
pub struct FluxerProfile {
    pub user: FluxerUser,
    pub user_profile: UserProfileData,
    pub premium_type: Option<u32>,
    pub premium_since: Option<String>,
    pub connected_accounts: Vec<ConnectedAccount>,
    pub timezone_offset: Option<i32>,
    #[serde(flatten)]
    pub extra: Map<String, Value>,
}

#[derive(Debug, Clone, PartialEq, Eq, Default, Serialize, Deserialize)]
#[serde(default)]
pub struct ApiGuild {
    pub id: String,
    pub name: String,
    pub icon: Option<String>,
    pub owner_id: Option<String>,
    /// Permissions de l'utilisateur dans ce serveur (chaîne décimale).
    pub permissions: Option<String>,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Default, Serialize, Deserialize)]
#[serde(default)]
pub struct ThreadMetadata {
    pub archived: bool,
    pub locked: bool,
}

#[derive(Debug, Clone, PartialEq, Eq, Default, Serialize, Deserialize)]
#[serde(default)]
pub struct ApiChannel {
    pub id: String,
    #[serde(rename = "type")]
    pub kind: u32,
    pub name: Option<String>,
    pub parent_id: Option<String>,
    pub guild_id: Option<String>,
    pub position: Option<i64>,
    pub available_tags: Option<Vec<ApiForumTag>>,
    pub applied_tags: Option<Vec<String>>,
    pub thread_metadata: Option<ThreadMetadata>,
}

#[derive(Debug, Clone, PartialEq, Eq, Default, Serialize, Deserialize)]
#[serde(default)]
pub struct ApiRole {
    pub id: String,
    pub name: String,
    pub color: u32,
    pub position: i64,
}

#[derive(Debug, Clone, PartialEq, Eq, Default, Serialize, Deserialize)]
#[serde(default)]
pub struct ApiEmoji {
    pub id: String,
    pub name: String,
    pub animated: bool,
}

#[derive(Debug, Clone, PartialEq, Eq, Default, Serialize, Deserialize)]
#[serde(default)]
pub struct ApiWebhook {
    pub id: String,
    pub name: String,
    pub avatar: Option<String>,
    pub channel_id: String,
    pub guild_id: String,
    pub token: Option<String>,
    #[serde(rename = "type")]
    pub kind: u32,
}

/// Message envoyé ou modifié.
#[derive(Debug, Clone, PartialEq, Eq, Default, Serialize, Deserialize)]
#[serde(default)]
pub struct SentMessage {
    pub id: String,
    pub channel_id: String,
}

#[derive(Debug, Clone, PartialEq, Eq, Default, Serialize, Deserialize)]
#[serde(default)]
pub struct SessionLocation {
    pub city: Option<String>,
    pub region: Option<String>,
    pub country: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, Default, Serialize, Deserialize)]
#[serde(default)]
pub struct SessionClientInfo {
    pub platform: Option<String>,
    pub os: Option<String>,
    pub browser: Option<String>,
    pub device: Option<String>,
    pub location: Option<SessionLocation>,
}

/// Session du compte (appareil connecté), `GET /auth/sessions`.
#[derive(Debug, Clone, PartialEq, Eq, Default, Serialize, Deserialize)]
#[serde(default)]
pub struct AuthSession {
    pub id_hash: String,
    pub current: bool,
    pub client_info: Option<SessionClientInfo>,
    pub masked_ip: Option<String>,
    pub approx_last_used_at: Option<String>,
}

/// Types de salons Fluxer.
pub mod channel_type {
    pub const TEXT: u32 = 0;
    pub const VOICE: u32 = 2;
    pub const CATEGORY: u32 = 4;
    pub const ANNOUNCEMENT: u32 = 5;
    pub const ANNOUNCEMENT_THREAD: u32 = 10;
    pub const PUBLIC_THREAD: u32 = 11;
    pub const PRIVATE_THREAD: u32 = 12;
    pub const FORUM: u32 = 15;
    pub const MEDIA: u32 = 16;

    /// Salons qui acceptent un webhook.
    pub const WEBHOOK: [u32; 5] = [TEXT, VOICE, ANNOUNCEMENT, FORUM, MEDIA];

    pub fn is_forum(t: u32) -> bool {
        t == FORUM || t == MEDIA
    }

    pub fn is_thread(t: u32) -> bool {
        matches!(t, ANNOUNCEMENT_THREAD | PUBLIC_THREAD | PRIVATE_THREAD)
    }
}
