//! Modèles de données, alignés sur l'API webhook de Fluxer et sur le JSON de l'ancienne app.
//!
//! Les noms des champs JSON sont ceux de l'app JavaScript (mélange de camelCase et de snake_case),
//! pour relire sans conversion ses sauvegardes, modèles, automatisations et backups.
//! Les enregistrements principaux gardent les champs inconnus (`extra`) : une donnée venue d'une
//! version plus récente n'est pas perdue en passant par celle-ci.

use serde::de::DeserializeOwned;
use serde::{Deserialize, Deserializer, Serialize};
use serde_json::{Map, Value};

/// Lit un champ et retombe sur sa valeur par défaut s'il a un type ou une valeur inattendus,
/// au lieu de rejeter tout l'enregistrement (un réglage illisible ne doit pas effacer les autres).
fn lenient<'de, D, T>(d: D) -> Result<T, D::Error>
where
    D: Deserializer<'de>,
    T: DeserializeOwned + Default,
{
    let v = Value::deserialize(d)?;
    Ok(T::deserialize(v).unwrap_or_default())
}

fn is_false(b: &bool) -> bool {
    !*b
}

fn default_true() -> bool {
    true
}

/* ---------- Messages ---------- */

#[derive(Debug, Clone, PartialEq, Eq, Default, Serialize, Deserialize)]
#[serde(default)]
pub struct EmbedField {
    pub id: String,
    pub name: String,
    pub value: String,
    pub inline: bool,
}

#[derive(Debug, Clone, PartialEq, Eq, Default, Serialize, Deserialize)]
#[serde(default)]
pub struct EmbedAuthor {
    pub name: String,
    pub url: String,
    pub icon_url: String,
}

#[derive(Debug, Clone, PartialEq, Eq, Default, Serialize, Deserialize)]
#[serde(default)]
pub struct EmbedMedia {
    pub url: String,
}

#[derive(Debug, Clone, PartialEq, Eq, Default, Serialize, Deserialize)]
#[serde(default)]
pub struct EmbedFooter {
    pub text: String,
    pub icon_url: String,
}

#[derive(Debug, Clone, PartialEq, Eq, Default, Serialize, Deserialize)]
#[serde(default)]
pub struct Embed {
    pub id: String,
    pub title: String,
    pub url: String,
    pub description: String,
    #[serde(deserialize_with = "lenient")]
    pub color: Option<u32>,
    /// ISO 8601.
    pub timestamp: Option<String>,
    pub author: EmbedAuthor,
    pub thumbnail: EmbedMedia,
    pub image: EmbedMedia,
    pub footer: EmbedFooter,
    pub fields: Vec<EmbedField>,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum EmbedSlot {
    Image,
    Thumbnail,
}

/// Fichier importé pour une image d'embed : affiché dans l'embed, pas dans les fichiers du message.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct EmbedRef {
    #[serde(rename = "embedId")]
    pub embed_id: String,
    pub slot: EmbedSlot,
}

#[derive(Debug, Clone, PartialEq, Eq, Default, Serialize, Deserialize)]
#[serde(default, rename_all = "camelCase")]
pub struct LocalAttachment {
    pub id: String,
    pub uri: String,
    pub name: String,
    pub mime_type: String,
    pub size: u64,
    pub spoiler: bool,
    pub description: String,
    #[serde(skip_serializing_if = "Option::is_none", deserialize_with = "lenient")]
    pub embed_ref: Option<EmbedRef>,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Default, Serialize, Deserialize)]
pub enum MentionPolicy {
    #[default]
    #[serde(rename = "none")]
    Nobody,
    #[serde(rename = "all")]
    All,
    #[serde(rename = "users")]
    Users,
    #[serde(rename = "users_roles")]
    UsersRoles,
}

/// Où le message est envoyé : salon, thread existant, ou nouveau post de forum.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Default, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum ThreadMode {
    #[default]
    Channel,
    Thread,
    ForumPost,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct LastSent {
    pub message_id: String,
    pub channel_id: String,
    pub at: String,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(default, rename_all = "camelCase")]
pub struct DraftMessage {
    pub id: String,
    pub collapsed: bool,
    pub content: String,
    pub username: String,
    #[serde(rename = "avatar_url")]
    pub avatar_url: String,
    pub embeds: Vec<Embed>,
    pub attachments: Vec<LocalAttachment>,
    pub suppress_embeds: bool,
    pub suppress_notifications: bool,
    #[serde(deserialize_with = "lenient")]
    pub mentions: MentionPolicy,
    #[serde(deserialize_with = "lenient")]
    pub thread_mode: ThreadMode,
    #[serde(rename = "thread_id")]
    pub thread_id: String,
    #[serde(rename = "thread_name")]
    pub thread_name: String,
    #[serde(rename = "applied_tags")]
    pub applied_tags: Vec<String>,
    /// Fil public à ouvrir sous le message après l'envoi (avec le bot), comme « Créer un fil ».
    /// Même JSON que DiscoAppHooks (`_thread`).
    #[serde(rename = "_thread", skip_serializing_if = "Option::is_none", deserialize_with = "lenient")]
    pub new_thread: Option<NewThread>,
    /// Lien ou ID d'un message déjà envoyé par le webhook : on l'édite au lieu d'en créer un.
    pub reference: String,
    /// Réponse à un message existant (ID).
    #[serde(rename = "reply_to")]
    pub reply_to: String,
    /// Résultat du dernier envoi.
    #[serde(skip_serializing_if = "Option::is_none", deserialize_with = "lenient")]
    pub last_sent: Option<LastSent>,
    /// Composants (format de l'API) : rangées de boutons et menus, ou arbre Components V2. Fluxer les
    /// prépare : gardés, affichés dans l'aperçu et exportés, pas encore envoyés (voir `components`).
    #[serde(skip_serializing_if = "Vec::is_empty")]
    pub components: Vec<Value>,
    /// Message Components V2 : ses composants remplacent le contenu et les embeds.
    #[serde(rename = "componentsV2", skip_serializing_if = "std::ops::Not::not")]
    pub components_v2: bool,
    /// Sondage natif de Fluxer (nouveaux messages seulement : un sondage ne se modifie pas).
    #[serde(skip_serializing_if = "Option::is_none", deserialize_with = "lenient")]
    pub poll: Option<Poll>,
}

/* ---------- Sondages (API Fluxer : docs.fluxer.com/http-api/polls) ---------- */

/// Limites par défaut d'une instance Fluxer (`max_poll_*`).
pub mod poll_limits {
    pub const QUESTION: usize = 300;
    pub const ANSWERS: usize = 10;
    pub const ANSWER: usize = 55;
    /// Durée en heures (32 jours au plus).
    pub const MAX_HOURS: u32 = 768;
}

/// Qui voit les résultats (`results_visibility`).
pub mod poll_visibility {
    /// Tout le monde, à tout moment.
    pub const ALWAYS: u8 = 0;
    /// Après avoir voté (ou à la fin du sondage).
    pub const AFTER_VOTING: u8 = 1;
    /// À la fin du sondage seulement.
    pub const AFTER_END: u8 = 2;
}

/// Sondage d'un message, au JSON de l'API (création), plus l'`id` d'édition de chaque réponse.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(default)]
pub struct Poll {
    pub question: PollQuestion,
    pub answers: Vec<PollAnswer>,
    /// Durée en heures (1 à 768).
    pub duration: u32,
    pub allow_multiselect: bool,
    /// Vote anonyme (propre à Fluxer) : les votants ne sont visibles par personne.
    pub anonymous_voting: bool,
    /// Visibilité des résultats ; absente : celle de Fluxer (fin du sondage si anonyme, sinon toujours).
    #[serde(skip_serializing_if = "Option::is_none")]
    pub results_visibility: Option<u8>,
}

impl Default for Poll {
    fn default() -> Self {
        Self { question: PollQuestion::default(), answers: Vec::new(), duration: 24, allow_multiselect: false, anonymous_voting: false, results_visibility: None }
    }
}

impl Poll {
    /// Visibilité réellement appliquée par Fluxer.
    pub fn effective_visibility(&self) -> u8 {
        self.results_visibility.unwrap_or(if self.anonymous_voting { poll_visibility::AFTER_END } else { poll_visibility::ALWAYS })
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Default, Serialize, Deserialize)]
#[serde(default)]
pub struct PollQuestion {
    pub text: String,
}

#[derive(Debug, Clone, PartialEq, Eq, Default, Serialize, Deserialize)]
#[serde(default)]
pub struct PollAnswer {
    /// Clé de l'éditeur (jamais envoyée) : Fluxer numérote lui-même les réponses.
    pub id: String,
    pub poll_media: PollMedia,
}

#[derive(Debug, Clone, PartialEq, Eq, Default, Serialize, Deserialize)]
#[serde(default)]
pub struct PollMedia {
    pub text: String,
    #[serde(skip_serializing_if = "Option::is_none", deserialize_with = "lenient")]
    pub emoji: Option<PollEmoji>,
}

/// Émoji d'une réponse : Unicode (`name`) ou personnalisé (`id`, `name`, `animated`).
#[derive(Debug, Clone, PartialEq, Eq, Default, Serialize, Deserialize)]
#[serde(default)]
pub struct PollEmoji {
    #[serde(skip_serializing_if = "Option::is_none", deserialize_with = "lenient")]
    pub id: Option<String>,
    pub name: String,
    #[serde(skip_serializing_if = "std::ops::Not::not")]
    pub animated: bool,
}

impl Default for DraftMessage {
    fn default() -> Self {
        Self {
            id: String::new(),
            collapsed: true,
            content: String::new(),
            username: String::new(),
            avatar_url: String::new(),
            embeds: Vec::new(),
            attachments: Vec::new(),
            suppress_embeds: false,
            suppress_notifications: false,
            mentions: MentionPolicy::Nobody,
            thread_mode: ThreadMode::Channel,
            thread_id: String::new(),
            thread_name: String::new(),
            applied_tags: Vec::new(),
            new_thread: None,
            reference: String::new(),
            reply_to: String::new(),
            last_sent: None,
            components: Vec::new(),
            components_v2: false,
            poll: None,
        }
    }
}

/// Fil à créer sous un message envoyé : nom et archivage après inactivité (minutes).
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(default)]
pub struct NewThread {
    pub name: String,
    pub auto_archive_duration: u32,
}

impl Default for NewThread {
    fn default() -> Self {
        Self { name: String::new(), auto_archive_duration: 1440 }
    }
}

/// Durées d'archivage acceptées par Fluxer (minutes) : 1 h, 24 h, 3 jours, 1 semaine.
pub const THREAD_ARCHIVE: [u32; 4] = [60, 1440, 4320, 10080];

/* ---------- Destinations ---------- */

#[derive(Debug, Clone, PartialEq, Eq, Default, Serialize, Deserialize)]
#[serde(default)]
pub struct ApiForumTag {
    pub id: String,
    pub name: String,
    pub moderated: bool,
    pub emoji_id: Option<String>,
    pub emoji_name: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, Default, Serialize, Deserialize)]
#[serde(default, rename_all = "camelCase")]
pub struct WebhookInfo {
    pub id: String,
    pub token: String,
    pub name: String,
    pub avatar: Option<String>,
    #[serde(rename = "channel_id")]
    pub channel_id: String,
    #[serde(rename = "guild_id")]
    pub guild_id: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub channel_name: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub channel_type: Option<u32>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub available_tags: Option<Vec<ApiForumTag>>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub guild_name: Option<String>,
    /// Destination « bot » : nom et avatar du bot, non personnalisables.
    #[serde(skip_serializing_if = "is_false")]
    pub bot: bool,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(default)]
pub struct WebhookTarget {
    pub id: String,
    pub url: String,
    pub enabled: bool,
    #[serde(skip_serializing_if = "Option::is_none", deserialize_with = "lenient")]
    pub info: Option<WebhookInfo>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub error: Option<String>,
}

impl Default for WebhookTarget {
    fn default() -> Self {
        Self { id: String::new(), url: String::new(), enabled: true, info: None, error: None }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Default, Serialize, Deserialize)]
#[serde(default)]
pub struct EditorState {
    pub targets: Vec<WebhookTarget>,
    pub messages: Vec<DraftMessage>,
}

/* ---------- Bibliothèque (sauvegardes, modèles, dossiers) ---------- */

#[derive(Debug, Clone, PartialEq, Default, Serialize, Deserialize)]
#[serde(default, rename_all = "camelCase")]
pub struct Backup {
    pub id: String,
    pub name: String,
    pub created_at: String,
    pub state: EditorState,
    /// Dossier (id d'un `Folder`), ou absent : non classé.
    #[serde(skip_serializing_if = "Option::is_none")]
    pub folder: Option<String>,
    #[serde(skip_serializing_if = "Vec::is_empty")]
    pub tags: Vec<String>,
    #[serde(skip_serializing_if = "is_false")]
    pub pinned: bool,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub updated_at: Option<String>,
    #[serde(flatten)]
    pub extra: Map<String, Value>,
}

#[derive(Debug, Clone, PartialEq, Default, Serialize, Deserialize)]
#[serde(default, rename_all = "camelCase")]
pub struct Template {
    pub id: String,
    pub name: String,
    pub icon: String,
    pub description: String,
    #[serde(skip_serializing_if = "is_false")]
    pub builtin: bool,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub created_at: Option<String>,
    pub messages: Vec<DraftMessage>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub folder: Option<String>,
    #[serde(skip_serializing_if = "Vec::is_empty")]
    pub tags: Vec<String>,
    #[serde(skip_serializing_if = "is_false")]
    pub pinned: bool,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub updated_at: Option<String>,
    #[serde(flatten)]
    pub extra: Map<String, Value>,
}

#[derive(Debug, Clone, PartialEq, Default, Serialize, Deserialize)]
#[serde(default, rename_all = "camelCase")]
pub struct Folder {
    pub id: String,
    pub name: String,
    pub color: String,
    pub created_at: String,
    #[serde(flatten)]
    pub extra: Map<String, Value>,
}

/* ---------- Automatisations ---------- */

#[derive(Debug, Clone, Copy, PartialEq, Eq, Default, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum SourceKind {
    #[default]
    Backup,
    Template,
}

#[derive(Debug, Clone, PartialEq, Eq, Default, Serialize, Deserialize)]
#[serde(default)]
pub struct AutomationSource {
    pub kind: SourceKind,
    pub id: String,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Default, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum ScheduleKind {
    #[default]
    Once,
    Interval,
    Daily,
    Weekly,
}

#[derive(Debug, Clone, PartialEq, Eq, Default, Serialize, Deserialize)]
#[serde(default, rename_all = "camelCase")]
pub struct Schedule {
    pub kind: ScheduleKind,
    /// ISO 8601 de la première exécution.
    pub at: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub every_minutes: Option<u32>,
    /// Jours (hebdomadaire) : 0 = dimanche.
    #[serde(skip_serializing_if = "Option::is_none")]
    pub weekdays: Option<Vec<u8>>,
}

#[derive(Debug, Clone, PartialEq, Default, Serialize, Deserialize)]
#[serde(default, rename_all = "camelCase")]
pub struct Automation {
    pub id: String,
    pub name: String,
    pub enabled: bool,
    pub source: AutomationSource,
    /// URL des webhooks visés (les cibles de la source sont utilisées si vide).
    pub targets: Vec<String>,
    pub schedule: Schedule,
    pub next_run: Option<String>,
    /// Appareil qui exécute l'automatisation (appareils liés : un seul l'envoie).
    #[serde(skip_serializing_if = "Option::is_none")]
    pub device: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub last_run: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub last_result: Option<String>,
    pub runs: u32,
    #[serde(flatten)]
    pub extra: Map<String, Value>,
}

/* ---------- Systèmes du bot ---------- */

/// Émoji de réaction : Unicode (`name` seul) ou émoji du serveur (`name` + `id`).
#[derive(Debug, Clone, PartialEq, Eq, Default, Serialize, Deserialize)]
#[serde(default)]
pub struct ReactionEmoji {
    pub name: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub id: Option<String>,
    #[serde(skip_serializing_if = "is_false")]
    pub animated: bool,
}

#[derive(Debug, Clone, PartialEq, Eq, Default, Serialize, Deserialize)]
#[serde(default, rename_all = "camelCase")]
pub struct ReactionRolePair {
    pub emoji: ReactionEmoji,
    pub role_id: String,
    pub role_name: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub role_color: Option<u32>,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Default, Serialize, Deserialize)]
pub enum BotSystemKind {
    #[default]
    #[serde(rename = "reaction-roles")]
    ReactionRoles,
    #[serde(rename = "welcome")]
    Welcome,
    #[serde(rename = "goodbye")]
    Goodbye,
}

/// Comportement des rôles par réaction.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Default, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum ReactionRoleMode {
    /// Ajouter et retirer.
    #[default]
    Toggle,
    /// Ajouter seulement.
    Add,
    /// Un seul rôle du groupe à la fois.
    Unique,
}

/// Système du bot. Une seule structure pour les trois genres (`kind`), comme dans le JSON d'origine :
/// les champs propres aux rôles par réaction sont vides pour la bienvenue et le départ.
#[derive(Debug, Clone, PartialEq, Default, Serialize, Deserialize)]
#[serde(default, rename_all = "camelCase")]
pub struct BotSystem {
    pub id: String,
    pub kind: BotSystemKind,
    pub name: String,
    pub enabled: bool,
    pub created_at: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub updated_at: Option<String>,
    pub guild_id: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub guild_name: Option<String>,
    pub channel_id: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub channel_name: Option<String>,
    /// Rôles par réaction : texte du message publié par le bot ; bienvenue / départ : texte envoyé
    /// (variables {user}, {username}, {server}).
    pub content: String,
    #[serde(skip_serializing_if = "Option::is_none", deserialize_with = "lenient")]
    pub mode: Option<ReactionRoleMode>,
    #[serde(skip_serializing_if = "Vec::is_empty")]
    pub pairs: Vec<ReactionRolePair>,
    /// Message surveillé (rôles par réaction) ; absent tant qu'il n'est pas publié.
    #[serde(skip_serializing_if = "Option::is_none")]
    pub message_id: Option<String>,
    /// Appareil qui envoie la bienvenue / le départ (appareils liés : un seul message).
    #[serde(skip_serializing_if = "Option::is_none")]
    pub device: Option<String>,
    #[serde(flatten)]
    pub extra: Map<String, Value>,
}

/* ---------- Paramètres ---------- */

#[derive(Debug, Clone, Copy, PartialEq, Eq, Default, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum ThemeName {
    #[default]
    Dark,
    Light,
    Amoled,
    Fluxer,
    Midnight,
    System,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Default, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum Density {
    Compact,
    #[default]
    Comfortable,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Default, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum PreviewDisplay {
    #[default]
    Cozy,
    Compact,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Default, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum SplitView {
    #[default]
    Auto,
    Off,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Default, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum WallpaperTint {
    #[default]
    Black,
    Accent,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(default, rename_all = "camelCase")]
pub struct WallpaperSettings {
    pub uri: Option<String>,
    /// Assombrissement 0 – 0.9 (« DIM »).
    pub dim: f64,
    pub blur: f64,
    /// Opacité des conteneurs posés sur le fond (0.55 – 1).
    pub surface_opacity: f64,
    #[serde(deserialize_with = "lenient")]
    pub tint: WallpaperTint,
}

impl Default for WallpaperSettings {
    fn default() -> Self {
        Self { uri: None, dim: 0.55, blur: 0.0, surface_opacity: 0.86, tint: WallpaperTint::Black }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Default, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum AvatarShape {
    #[default]
    Circle,
    Rounded,
    Square,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Default, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum Spacing {
    Tight,
    #[default]
    Normal,
    Airy,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(default, rename_all = "camelCase")]
pub struct MessageStyle {
    #[serde(deserialize_with = "lenient")]
    pub avatar_shape: AvatarShape,
    pub avatar_size: f64,
    pub font_size: f64,
    pub show_timestamps: bool,
    pub show_bot_tag: bool,
    pub bubbles: bool,
    #[serde(deserialize_with = "lenient")]
    pub spacing: Spacing,
    pub embed_max_width: f64,
    pub embed_bar_width: f64,
    pub group_messages: bool,
}

impl Default for MessageStyle {
    fn default() -> Self {
        Self {
            avatar_shape: AvatarShape::Circle,
            avatar_size: 40.0,
            font_size: 15.0,
            show_timestamps: true,
            show_bot_tag: true,
            bubbles: false,
            spacing: Spacing::Normal,
            embed_max_width: 520.0,
            embed_bar_width: 4.0,
            group_messages: true,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Default, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum BotStatus {
    #[default]
    Online,
    Idle,
    Dnd,
    Invisible,
}

impl BotStatus {
    pub fn as_str(self) -> &'static str {
        match self {
            Self::Online => "online",
            Self::Idle => "idle",
            Self::Dnd => "dnd",
            Self::Invisible => "invisible",
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(default, rename_all = "camelCase")]
pub struct BotPresence {
    /// Démarre le bot dès qu'un token est ajouté et le garde en ligne.
    #[serde(default = "default_true")]
    pub auto_start: bool,
    #[serde(deserialize_with = "lenient")]
    pub status: BotStatus,
    pub text: String,
}

impl Default for BotPresence {
    fn default() -> Self {
        Self { auto_start: true, status: BotStatus::Online, text: String::new() }
    }
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(default, rename_all = "camelCase")]
pub struct AppSettings {
    #[serde(deserialize_with = "lenient")]
    pub theme: ThemeName,
    pub accent: String,
    /// 0.85 – 1.3
    pub font_scale: f64,
    /// 4 – 20
    pub radius: f64,
    #[serde(deserialize_with = "lenient")]
    pub density: Density,
    #[serde(deserialize_with = "lenient")]
    pub preview_display: PreviewDisplay,
    #[serde(deserialize_with = "lenient")]
    pub split_view: SplitView,
    pub confirm_before_send: bool,
    pub haptics: bool,
    pub auto_collapse_sent: bool,
    /// Instance Fluxer (ex. https://fluxer.app). Propre à l'appareil : jamais synchronisée.
    pub instance: String,
    pub show_counters: bool,
    /// Zoom global de l'interface : 0.8 – 1.4.
    pub zoom: f64,
    pub wallpaper: WallpaperSettings,
    pub message_style: MessageStyle,
    /// Styles personnalisés façon CSS, une feuille par catégorie.
    pub custom_css: Map<String, Value>,
    /// Variables de thème (--background-primary…).
    pub theme_vars: Map<String, Value>,
    pub custom_css_enabled: bool,
    pub recent_colors: Vec<u32>,
    /// Couleurs favorites du sélecteur (ARGB).
    pub favorite_colors: Vec<u32>,
    /// Langue de l'interface (« system » : celle de l'appareil).
    pub language: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub language_chosen: Option<bool>,
    pub bot_presence: BotPresence,
    #[serde(flatten)]
    pub extra: Map<String, Value>,
}

impl Default for AppSettings {
    fn default() -> Self {
        Self {
            theme: ThemeName::Dark,
            accent: "#4641D9".into(),
            font_scale: 1.0,
            radius: 12.0,
            density: Density::Comfortable,
            preview_display: PreviewDisplay::Cozy,
            split_view: SplitView::Auto,
            confirm_before_send: false,
            haptics: true,
            auto_collapse_sent: false,
            instance: "https://fluxer.app".into(),
            show_counters: true,
            zoom: 1.0,
            wallpaper: WallpaperSettings::default(),
            message_style: MessageStyle::default(),
            custom_css: Map::new(),
            theme_vars: Map::new(),
            custom_css_enabled: true,
            recent_colors: Vec::new(),
            favorite_colors: Vec::new(),
            language: "en".into(),
            language_chosen: None,
            bot_presence: BotPresence::default(),
            extra: Map::new(),
        }
    }
}

impl AppSettings {
    /// Lit les paramètres enregistrés ; un JSON illisible donne les paramètres par défaut.
    /// Comme dans l'ancienne app, la langue reste l'anglais tant que l'utilisateur ne l'a pas choisie.
    pub fn from_saved(json: &str) -> Self {
        let mut s: Self = serde_json::from_str(json).unwrap_or_default();
        if s.language_chosen != Some(true) {
            s.language = "en".into();
        }
        s
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn draft_message_uses_js_field_names() {
        let m = DraftMessage { avatar_url: "a".into(), thread_mode: ThreadMode::ForumPost, ..Default::default() };
        let v = serde_json::to_value(&m).unwrap();
        assert_eq!(v["avatar_url"], "a");
        assert_eq!(v["threadMode"], "forum_post");
        assert_eq!(v["suppressEmbeds"], false);
        assert_eq!(v["mentions"], "none");
        assert!(v.get("lastSent").is_none());
    }

    #[test]
    fn bad_enum_values_fall_back_instead_of_failing() {
        let m: DraftMessage = serde_json::from_str(r#"{"id":"x","mentions":"bogus","threadMode":42}"#).unwrap();
        assert_eq!(m.mentions, MentionPolicy::Nobody);
        assert_eq!(m.thread_mode, ThreadMode::Channel);
        assert!(m.collapsed, "valeur par défaut de l'ancienne app");
    }

    #[test]
    fn settings_keep_unknown_fields_and_defaults() {
        let s = AppSettings::from_saved(r#"{"theme":"amoled","radius":8,"futureOption":{"a":1},"languageChosen":true,"language":"fr"}"#);
        assert_eq!(s.theme, ThemeName::Amoled);
        assert_eq!(s.radius, 8.0);
        assert_eq!(s.accent, "#4641D9");
        assert_eq!(s.language, "fr");
        assert_eq!(s.extra["futureOption"]["a"], 1);
        let back = serde_json::to_value(&s).unwrap();
        assert_eq!(back["futureOption"]["a"], 1);
    }

    #[test]
    fn language_is_english_until_chosen() {
        assert_eq!(AppSettings::from_saved(r#"{"language":"fr"}"#).language, "en");
        assert_eq!(AppSettings::from_saved("not json").theme, ThemeName::Dark);
    }

    #[test]
    fn bot_system_roundtrip() {
        let raw = r#"{"id":"s1","kind":"reaction-roles","name":"Rôles","enabled":true,"createdAt":"2026-10-22T10:00:00.000Z",
            "guildId":"111111","channelId":"222222","mode":"unique","content":"Choisis",
            "pairs":[{"emoji":{"name":"🎮"},"roleId":"333333","roleName":"Joueur"}],"messageId":"444444"}"#;
        let s: BotSystem = serde_json::from_str(raw).unwrap();
        assert_eq!(s.kind, BotSystemKind::ReactionRoles);
        assert_eq!(s.mode, Some(ReactionRoleMode::Unique));
        assert_eq!(s.pairs[0].emoji.name, "🎮");
        let v = serde_json::to_value(&s).unwrap();
        assert_eq!(v["kind"], "reaction-roles");
        assert_eq!(v["messageId"], "444444");
    }
}
