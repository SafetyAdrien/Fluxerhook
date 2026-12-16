//! Pont UniFFI : expose le cœur de FluxerHooks à Kotlin (Android et Linux).
//!
//! Le pont ne contient pas de logique : il convertit les types et confie le travail à
//! [`fluxerhooks_core::app::App`]. Il possède le runtime tokio où tournent les tâches de fond
//! (synchro, connexions en direct, automatisations, bot). Les données riches (messages, sauvegardes,
//! paramètres) traversent en JSON, au format de l'app : l'interface les lit avec ses propres types.

use std::sync::Arc;
use std::sync::atomic::{AtomicBool, Ordering};

use fluxerhooks_core::CoreError;
use fluxerhooks_core::api::account::LoginResult;
use fluxerhooks_core::app::{App, AppConfig};
use fluxerhooks_core::model::{DraftMessage, EditorState};
use fluxerhooks_core::secrets::{MemorySecrets, SecretStore};
use fluxerhooks_core::storage::ChangeOrigin;
use fluxerhooks_core::sync::engine::{LinkEvent, LinkStatus, StartMode};

uniffi::setup_scaffolding!();

#[cfg(target_os = "linux")]
mod linux_keyring;

/* ---------- Erreurs ---------- */

// Pas de champ « message » : les exceptions Kotlin en ont déjà un (Throwable.message).

/// Erreur renvoyée à Kotlin. L'interface affiche un texte traduit d'après la variante et le code.
#[derive(Debug, thiserror::Error, uniffi::Error)]
pub enum FfiError {
    #[error("Fluxer {status} : {server_message}")]
    Api { status: u16, code: Option<String>, server_message: String, details: Vec<String>, body_json: String },
    #[error("entrée invalide : {code}")]
    Invalid { code: String },
    #[error("connexion impossible : {reason}")]
    Network { reason: String },
    #[error("délai dépassé")]
    Timeout,
    #[error("instance injoignable : {instance}")]
    InstanceUnreachable { instance: String },
    #[error("adresse refusée : {address}")]
    BlockedAddress { address: String },
    #[error("mot de passe incorrect")]
    WrongPassword,
    #[error("annulé")]
    Cancelled,
    #[error("{reason}")]
    Other { reason: String },
}

impl From<CoreError> for FfiError {
    fn from(e: CoreError) -> Self {
        match e {
            CoreError::Api(a) => Self::Api {
                status: a.status,
                code: a.code.clone(),
                server_message: a.message.clone(),
                details: a.details.iter().map(|d| if d.path.is_empty() { d.code.clone() } else { format!("{}: {}", d.path, d.code) }).collect(),
                body_json: a.body.to_string(),
            },
            CoreError::Invalid(code) => Self::Invalid { code: code.into() },
            CoreError::Network(reason) => Self::Network { reason },
            CoreError::Timeout => Self::Timeout,
            CoreError::InstanceUnreachable(instance) => Self::InstanceUnreachable { instance },
            CoreError::BlockedAddress(address) => Self::BlockedAddress { address },
            CoreError::WrongPassword => Self::WrongPassword,
            CoreError::Cancelled => Self::Cancelled,
            other => Self::Other { reason: other.to_string() },
        }
    }
}

impl From<serde_json::Error> for FfiError {
    fn from(e: serde_json::Error) -> Self {
        Self::Invalid { code: format!("json: {e}") }
    }
}

type R<T> = Result<T, FfiError>;

/* ---------- Interfaces fournies par Kotlin ---------- */

/// Stockage sécurisé de la plateforme (Keystore Android, Secret Service sous Linux).
#[uniffi::export(foreign)]
pub trait SecretStorage: Send + Sync {
    fn get(&self, key: String) -> Option<String>;
    fn set(&self, key: String, value: String);
    fn delete(&self, key: String);
}

struct Secrets(Arc<dyn SecretStorage>);

impl SecretStore for Secrets {
    fn get(&self, key: &str) -> fluxerhooks_core::Result<Option<String>> {
        Ok(self.0.get(key.to_string()))
    }
    fn set(&self, key: &str, value: &str) -> fluxerhooks_core::Result<()> {
        self.0.set(key.to_string(), value.to_string());
        Ok(())
    }
    fn delete(&self, key: &str) -> fluxerhooks_core::Result<()> {
        self.0.delete(key.to_string());
        Ok(())
    }
}

/// Données modifiées : l'écran concerné relit ses données.
#[uniffi::export(foreign)]
pub trait ChangeListener: Send + Sync {
    fn on_change(&self, keys: Vec<String>, from_linked_device: bool);
}

/// Événements des appareils liés.
#[uniffi::export(foreign)]
pub trait LinkListener: Send + Sync {
    fn on_event(&self, event: LinkEventInfo);
}

/// État et activité du bot (écran des systèmes du bot, notification Android).
#[uniffi::export(foreign)]
pub trait BotListener: Send + Sync {
    fn on_state(&self, state: BotStateInfo);
    fn on_activity(&self, activity: BotActivityInfo);
}

struct BotRelay(Arc<dyn BotListener>);

fn bot_state_info(s: &fluxerhooks_core::gateway::GatewayState) -> BotStateInfo {
    use fluxerhooks_core::gateway::GatewayStatus as G;
    let status = match s.status {
        G::Offline => "offline",
        G::Connecting => "connecting",
        G::Online => "online",
        G::Reconnecting => "reconnecting",
        G::Error => "error",
    };
    BotStateInfo {
        status: status.into(),
        username: s.username.clone(),
        user_id: s.user_id.clone(),
        guilds: s.guilds,
        since_ms: s.since_ms,
        error: s.error.clone(),
        close_code: s.close_code,
    }
}

impl fluxerhooks_core::bot_runtime::BotListener for BotRelay {
    fn on_state(&self, s: &fluxerhooks_core::gateway::GatewayState) {
        self.0.on_state(bot_state_info(s));
    }

    fn on_activity(&self, a: &fluxerhooks_core::bot_runtime::BotActivity) {
        use fluxerhooks_core::bot_runtime::ActivityKind as K;
        let (kind, role_name, user_id, channel_id) = match &a.kind {
            K::MessageSent { channel_id } => ("message", None, None, Some(channel_id.clone())),
            K::RoleAdded { role_name, user_id } => ("role-added", Some(role_name.clone()), Some(user_id.clone()), None),
            K::RoleRemoved { role_name, user_id } => ("role-removed", Some(role_name.clone()), Some(user_id.clone()), None),
        };
        self.0.on_activity(BotActivityInfo { at_ms: a.at_ms, system: a.system.clone(), kind: kind.into(), role_name, user_id, channel_id, error: a.error.clone() });
    }
}

/* ---------- Types échangés ---------- */

/// État de l'éditeur après une opération.
#[derive(uniffi::Record)]
pub struct DocSnapshot {
    pub doc_json: String,
    pub revision: u64,
    pub can_undo: bool,
    pub can_redo: bool,
    pub issues: Vec<IssueInfo>,
}

/// Problème du brouillon ; `code` est traduit par l'interface.
#[derive(uniffi::Record)]
pub struct IssueInfo {
    pub path: String,
    pub code: String,
    pub error: bool,
    pub len: Option<u32>,
    pub max: Option<u32>,
}

impl From<fluxerhooks_core::app::DocSnapshot> for DocSnapshot {
    fn from(s: fluxerhooks_core::app::DocSnapshot) -> Self {
        use fluxerhooks_core::document::Severity;
        Self {
            doc_json: s.doc_json,
            revision: s.revision,
            can_undo: s.can_undo,
            can_redo: s.can_redo,
            issues: s.issues.into_iter().map(|i| IssueInfo { path: i.path, code: i.code.into(), error: i.severity == Severity::Error, len: i.len, max: i.max }).collect(),
        }
    }
}

/// Plage mise en forme du texte source (mise en forme en direct d'un champ). Positions en unités UTF-16.
#[derive(uniffi::Record)]
pub struct MdSpan {
    pub start: u32,
    pub end: u32,
    pub kind: String,
}

/// Markdown de Fluxer analysé : arbre JSON (nœuds) et affichage « jumbo » (émojis seuls).
#[derive(uniffi::Record)]
pub struct MdDoc {
    pub nodes_json: String,
    pub jumbo: bool,
}

fn md_features(full: bool) -> fluxerhooks_core::markdown::Features {
    if full { fluxerhooks_core::markdown::Features::Full } else { fluxerhooks_core::markdown::Features::Title }
}

/// Emplacement d'un texte, qui fixe la syntaxe permise (comme `MarkdownContext` de Fluxer).
#[derive(uniffi::Enum, Clone, Copy)]
pub enum MdPlace {
    /// Contenu d'un message (émojis seuls en grand).
    Content,
    /// Titre d'embed, nom de champ, auteur, pied de page : en ligne seulement.
    InlineReply,
    /// Description d'embed, valeur de champ : tout sauf les tableaux.
    EmbedDescription,
    /// Comme le contenu, sans grands émojis.
    Standard,
}

/// Analyse le markdown exactement comme Fluxer (son propre analyseur et son traitement).
#[uniffi::export]
pub fn markdown_parse(text: String, place: MdPlace) -> MdDoc {
    use fluxerhooks_core::fluxer_md::{MdContext, parse};
    let ctx = match place {
        MdPlace::Content => MdContext::StandardWithJumbo,
        MdPlace::InlineReply => MdContext::RestrictedInlineReply,
        MdPlace::EmbedDescription => MdContext::RestrictedEmbedDescription,
        MdPlace::Standard => MdContext::StandardWithoutJumbo,
    };
    let p = parse(&text, ctx);
    MdDoc { jumbo: p.jumbo, nodes_json: serde_json::Value::Array(p.nodes).to_string() }
}

/// Une couleur sous toutes ses notations (sélecteur de couleur).
#[derive(uniffi::Record)]
pub struct ColorInfo {
    pub argb: u32,
    pub hex: String,
    pub red: u8,
    pub green: u8,
    pub blue: u8,
    pub alpha: u8,
    pub hsl_h: f32,
    pub hsl_s: f32,
    pub hsl_l: f32,
    pub hsb_h: f32,
    pub hsb_s: f32,
    pub hsb_b: f32,
    pub css_rgb: String,
    pub css_hsl: String,
    pub int_value: u32,
    pub css_name: Option<String>,
}

impl From<fluxerhooks_core::color::ColorInfo> for ColorInfo {
    fn from(c: fluxerhooks_core::color::ColorInfo) -> Self {
        Self {
            argb: c.argb, hex: c.hex, red: c.red, green: c.green, blue: c.blue, alpha: c.alpha,
            hsl_h: c.hsl_h, hsl_s: c.hsl_s, hsl_l: c.hsl_l, hsb_h: c.hsb_h, hsb_s: c.hsb_s, hsb_b: c.hsb_b,
            css_rgb: c.css_rgb, css_hsl: c.css_hsl, int_value: c.int_value, css_name: c.css_name,
        }
    }
}

/// Lit une couleur écrite dans n'importe quelle notation (`#hex`, `rgb()`, `hsl()`, nom CSS, entier…), en ARGB.
#[uniffi::export]
pub fn parse_color_text(text: String) -> Option<u32> {
    fluxerhooks_core::color::parse_color(&text)
}

#[uniffi::export]
pub fn describe_color(argb: u32) -> ColorInfo {
    fluxerhooks_core::color::color_info(argb).into()
}

/// HSB (teinte 0–360, saturation / luminosité 0–100) et opacité 0–255 → ARGB.
#[uniffi::export]
pub fn hsb_color(h: f32, s: f32, b: f32, alpha: u8) -> u32 {
    fluxerhooks_core::color::hsb_color(h, s, b, alpha)
}

/// HSL (teinte 0–360, saturation / luminosité 0–100) et opacité → ARGB.
#[uniffi::export]
pub fn hsl_color(h: f32, s: f32, l: f32, alpha: u8) -> u32 {
    fluxerhooks_core::color::hsl_color(h, s, l, alpha)
}

/// Émoji standard du sélecteur (données de Fluxer).
#[derive(uniffi::Record)]
pub struct EmojiItem {
    pub surrogates: String,
    /// Premier nom (code court sans deux-points).
    pub name: String,
    /// Nom du fichier Twemoji (`{codepoints}.svg`).
    pub codepoints: String,
}

#[derive(uniffi::Record)]
pub struct EmojiCategory {
    pub id: String,
    pub name: String,
    pub emojis: Vec<EmojiItem>,
}

fn emoji_item(e: &fluxerhooks_core::fluxer_md::EmojiEntry) -> EmojiItem {
    EmojiItem {
        surrogates: e.surrogates.clone(),
        name: e.names.first().cloned().unwrap_or_default(),
        codepoints: fluxerhooks_core::fluxer_md::to_codepoints(&e.surrogates),
    }
}

/// Tous les émojis standard, par catégorie, comme le sélecteur de Fluxer.
#[uniffi::export]
pub fn emoji_catalog() -> Vec<EmojiCategory> {
    use fluxerhooks_core::fluxer_md::{CATEGORIES, category_emojis};
    CATEGORIES
        .iter()
        .map(|(id, name)| EmojiCategory { id: id.to_string(), name: name.to_string(), emojis: category_emojis(id).into_iter().map(emoji_item).collect() })
        .collect()
}

#[uniffi::export]
pub fn search_emojis(query: String, limit: u32) -> Vec<EmojiItem> {
    fluxerhooks_core::fluxer_md::search_emojis(&query, limit as usize).into_iter().map(emoji_item).collect()
}

/// Dictionnaire de traduction d'une langue (JSON : texte français → texte traduit).
#[uniffi::export]
pub fn i18n_dictionary(lang: String) -> String {
    fluxerhooks_core::i18n::dictionary(&lang).to_string()
}

/// Plages à mettre en forme dans un champ (les marqueurs restent visibles).
#[uniffi::export]
pub fn markdown_highlight(text: String, full: bool) -> Vec<MdSpan> {
    fluxerhooks_core::markdown::highlight(&text, md_features(full)).into_iter().map(|s| MdSpan { start: s.start, end: s.end, kind: s.kind }).collect()
}

/* ---------- Mises à jour et journal des modifications ---------- */

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum ChangeKind {
    Feature,
    Visual,
    Change,
    Fix,
    Technical,
}

#[derive(uniffi::Record)]
pub struct ChangeItem {
    pub kind: ChangeKind,
    pub text: String,
}

#[derive(uniffi::Record)]
pub struct ChangelogEntry {
    pub version: String,
    pub date: String,
    pub title: String,
    /// Comptes GitHub crédités pour cette version.
    pub authors: Vec<String>,
    pub changes: Vec<ChangeItem>,
}

/// Fichier de mise à jour que la plateforme sait installer.
#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum UpdateAsset {
    Apk,
    /// App FluxerHooks Dev : `FluxerHooks-Dev-<version>.apk`.
    ApkDev,
    AppImage,
    /// FluxerHooks Dev pour Linux : `FluxerHooks-Dev-<version>-x86_64.AppImage`.
    AppImageDev,
    Deb,
    /// Pas d'installation possible : page de la version seulement.
    None,
}

#[derive(uniffi::Record)]
pub struct UpdateInfo {
    pub version: String,
    pub title: String,
    pub date: String,
    /// Notes de version (markdown).
    pub notes: String,
    pub asset_url: Option<String>,
    pub asset_name: Option<String>,
    pub asset_size: u64,
    pub checksums_url: Option<String>,
    pub page_url: Option<String>,
    pub prerelease: bool,
}

impl From<fluxerhooks_core::update::UpdateInfo> for UpdateInfo {
    fn from(u: fluxerhooks_core::update::UpdateInfo) -> Self {
        Self {
            version: u.version, title: u.title, date: u.date, notes: u.notes, asset_url: u.asset_url, asset_name: u.asset_name,
            asset_size: u.asset_size, checksums_url: u.checksums_url, page_url: u.page_url, prerelease: u.prerelease,
        }
    }
}

fn asset_kind(a: UpdateAsset) -> fluxerhooks_core::update::AssetKind {
    use fluxerhooks_core::update::AssetKind;
    match a {
        UpdateAsset::Apk => AssetKind::Apk,
        UpdateAsset::ApkDev => AssetKind::ApkDev,
        UpdateAsset::AppImage => AssetKind::AppImage,
        UpdateAsset::AppImageDev => AssetKind::AppImageDev,
        UpdateAsset::Deb => AssetKind::Deb,
        UpdateAsset::None => AssetKind::None,
    }
}

/// Journal complet embarqué, version la plus récente en tête.
#[uniffi::export]
pub fn changelog() -> Vec<ChangelogEntry> {
    use fluxerhooks_core::update::ChangeKind as K;
    fluxerhooks_core::update::changelog()
        .into_iter()
        .map(|e| ChangelogEntry {
            version: e.version,
            date: e.date,
            title: e.title,
            authors: e.authors,
            changes: e
                .changes
                .into_iter()
                .map(|c| ChangeItem {
                    kind: match c.kind {
                        K::Feature => ChangeKind::Feature,
                        K::Visual => ChangeKind::Visual,
                        K::Change => ChangeKind::Change,
                        K::Fix => ChangeKind::Fix,
                        K::Technical => ChangeKind::Technical,
                    },
                    text: c.text,
                })
                .collect(),
        })
        .collect()
}

/// Version de l'app (la plus récente du journal, la même que Gradle).
#[uniffi::export]
pub fn app_version() -> String {
    fluxerhooks_core::update::app_version()
}

#[uniffi::export]
pub fn app_version_code(version: String) -> u64 {
    fluxerhooks_core::update::version_code(&version)
}

#[uniffi::export]
pub fn version_is_newer(candidate: String, current: String) -> bool {
    fluxerhooks_core::update::is_newer(&candidate, &current)
}

/// Modèle JSON d'un nouveau composant (`button`, `container`…), avec ses clés ; None : type inconnu.
#[uniffi::export]
pub fn component_template(kind: String) -> Option<String> {
    fluxerhooks_core::components::template(&kind).map(|v| v.to_string())
}

/// Nombre de composants d'une liste (limite des 40 de Components V2).
#[uniffi::export]
pub fn count_components(components_json: String) -> u32 {
    let list: Vec<serde_json::Value> = serde_json::from_str(&components_json).unwrap_or_default();
    fluxerhooks_core::components::count(&list) as u32
}

/// Remplace l'AppImage en cours d'exécution par celui téléchargé (même chemin, exécutable).
#[uniffi::export]
pub fn install_appimage(downloaded_path: String, appimage_path: String) -> R<()> {
    Ok(fluxerhooks_core::update::install_appimage(std::path::Path::new(&downloaded_path), std::path::Path::new(&appimage_path))?)
}

/// Thème saisonnier d'une date locale (mois 1 à 12) : `winter` du 1er décembre au 15 janvier.
#[uniffi::export]
pub fn seasonal_theme(month: u32, day: u32) -> Option<String> {
    fluxerhooks_core::season::seasonal_theme(month, day).map(String::from)
}

#[derive(uniffi::Record)]
pub struct BotStateInfo {
    /// offline, connecting, online, reconnecting ou error.
    pub status: String,
    pub username: String,
    pub user_id: String,
    pub guilds: u32,
    pub since_ms: Option<u64>,
    pub error: Option<String>,
    pub close_code: Option<u16>,
}

#[derive(uniffi::Record)]
pub struct BotActivityInfo {
    pub at_ms: u64,
    pub system: String,
    /// message, role-added ou role-removed.
    pub kind: String,
    pub role_name: Option<String>,
    pub user_id: Option<String>,
    pub channel_id: Option<String>,
    pub error: Option<String>,
}

#[derive(uniffi::Record)]
pub struct CoreConfig {
    pub data_dir: String,
    pub cache_dir: String,
    /// `android` ou `linux`.
    pub platform: String,
    pub device_name: String,
}

#[derive(uniffi::Record)]
pub struct VersionedValue {
    pub value: String,
    pub rev: i64,
}

#[derive(uniffi::Record)]
pub struct EndpointsInfo {
    pub api: String,
    pub media: String,
    pub webapp: String,
    pub gateway: String,
}

#[derive(uniffi::Record)]
pub struct SendResult {
    pub message_id: String,
    pub channel_id: String,
    pub edited: bool,
    /// Fil ouvert sous le message : `thread_created:<nom>`, `thread_needs_bot`, `thread_failed:<erreur>`…
    pub note: Option<String>,
}

#[derive(uniffi::Enum)]
pub enum LoginOutcome {
    /// Connecté : le token est enregistré et devient le compte actif.
    Signed { user_id: String, user_json: String },
    /// Double authentification demandée.
    Mfa { ticket: String, methods: Vec<String> },
}

#[derive(uniffi::Record)]
pub struct ImportResult {
    pub items: u32,
    pub accounts: u32,
}

#[derive(uniffi::Record)]
pub struct PairingCode {
    pub code: String,
    pub expires_at_ms: i64,
}

#[derive(uniffi::Enum)]
pub enum PairingMode {
    Merge,
    Mine,
    Theirs,
}

#[derive(uniffi::Record)]
pub struct LinkedDevice {
    pub peer_id: String,
    pub name: String,
    pub platform: String,
    pub last_sync_ms: Option<i64>,
    pub status: String,
    pub live: bool,
}

#[derive(uniffi::Record)]
pub struct LinkEventInfo {
    /// `paired`, `status` ou `links`.
    pub kind: String,
    pub peer_id: Option<String>,
    pub status: Option<String>,
}

fn status_text(s: &LinkStatus) -> String {
    match s {
        LinkStatus::Idle => "idle".into(),
        LinkStatus::Syncing => "syncing".into(),
        LinkStatus::Ok { .. } => "ok".into(),
        LinkStatus::Live => "live".into(),
        LinkStatus::Offline => "offline".into(),
        LinkStatus::OtherAccount => "other-account".into(),
        LinkStatus::Error(e) => format!("error: {e}"),
    }
}

/* ---------- Le cœur ---------- */

#[derive(uniffi::Object)]
pub struct FluxerCore {
    app: Arc<App>,
    secure_storage: bool,
    rt: tokio::runtime::Runtime,
    login_cancel: Arc<AtomicBool>,
    updater: fluxerhooks_core::update::Updater,
}

impl FluxerCore {
    /// Exécute une tâche dans le runtime de l'app et attend son résultat (depuis n'importe quel exécuteur).
    async fn run<T: Send + 'static>(&self, f: impl std::future::Future<Output = T> + Send + 'static) -> R<T> {
        self.rt.spawn(f).await.map_err(|e| FfiError::Other { reason: e.to_string() })
    }
}

#[uniffi::export]
impl FluxerCore {
    /// `secrets` : stockage sécurisé de la plateforme (Android : Keystore). None : sous Linux, le
    /// trousseau du bureau (Secret Service) ; s'il ne répond pas, mémoire seulement ([`Self::secure_storage`]).
    #[uniffi::constructor]
    pub fn new(config: CoreConfig, secrets: Option<Arc<dyn SecretStorage>>) -> R<Arc<Self>> {
        let rt = tokio::runtime::Builder::new_multi_thread().worker_threads(2).thread_name("fluxerhooks").enable_all().build().map_err(|e| FfiError::Other { reason: e.to_string() })?;
        let can_host = config.platform != "android";
        let updater = fluxerhooks_core::update::Updater::new(if config.platform == "android" { "Android" } else { "Linux" })?;
        let cfg = AppConfig { data_dir: config.data_dir.into(), cache_dir: config.cache_dir.into(), platform: config.platform, device_name: config.device_name, can_host };
        let (store, secure_storage): (Arc<dyn SecretStore>, bool) = match secrets {
            Some(s) => (Arc::new(Secrets(s)), true),
            None => platform_secrets(),
        };
        let app = App::open(cfg, store)?;
        Ok(Arc::new(Self { app, secure_storage, rt, login_cancel: Arc::new(AtomicBool::new(false)), updater }))
    }

    /* ---------- Mises à jour de l'app ---------- */

    /// Version plus récente que `current_version` publiée par `source`, avec le fichier `asset`
    /// de cette plateforme ; None : à jour.
    pub async fn check_for_update(&self, source: String, current_version: String, asset: UpdateAsset) -> R<Option<UpdateInfo>> {
        let up = self.updater.clone();
        let info = self.run(async move { up.check(&source, &current_version, asset_kind(asset)).await }).await??;
        Ok(info.map(Into::into))
    }

    /// Étiquette de la release la plus récente (sources GitHub ; None sinon) : assez léger pour
    /// être consulté toutes les 30 secondes pendant que l'app est ouverte.
    pub async fn latest_release_tag(&self, source: String) -> R<Option<String>> {
        let up = self.updater.clone();
        Ok(self.run(async move { up.latest_tag(&source).await }).await??)
    }

    /// Télécharge la mise à jour vers `dest_path` (progression : taille de `dest_path.part`),
    /// vérifie sa taille et son empreinte SHA-256 publiée. Renvoie la taille téléchargée.
    pub async fn download_update(&self, url: String, dest_path: String, expected_size: u64, checksums_url: Option<String>, asset_name: Option<String>) -> R<u64> {
        let up = self.updater.clone();
        Ok(self
            .run(async move { up.download(&url, std::path::Path::new(&dest_path), expected_size, checksums_url.as_deref(), asset_name.as_deref()).await })
            .await??)
    }

    /// false : aucun trousseau disponible, les tokens ne survivent pas à la fermeture de l'app.
    pub fn secure_storage(&self) -> bool {
        self.secure_storage
    }

    pub fn version(&self) -> String {
        env!("CARGO_PKG_VERSION").into()
    }

    pub fn device_id(&self) -> String {
        self.app.sync.device_id().into()
    }

    /// Lance les tâches de fond (synchro, connexions en direct, automatisations). Une seule fois.
    pub fn start_background(&self) {
        let _g = self.rt.enter();
        self.app.start_background();
    }

    /// Compte Fluxer actif (None : déconnecté) ; la synchro ne se fait qu'entre appareils du même compte.
    pub fn set_account(&self, user_id: Option<String>, session_id: Option<String>) {
        self.app.sync.set_account(user_id);
        self.app.sync.set_session_id(session_id);
        if self.app.sync.account().is_none() {
            self.app.live.close_all();
        }
    }

    /* ---------- Stockage ---------- */

    pub fn get(&self, key: String) -> R<Option<String>> {
        Ok(self.app.store.get(&key)?)
    }

    pub fn get_versioned(&self, key: String) -> R<Option<VersionedValue>> {
        Ok(self.app.store.get_versioned(&key)?.map(|v| VersionedValue { value: v.value, rev: v.rev }))
    }

    pub fn set(&self, key: String, value: String) -> R<()> {
        Ok(self.app.store.set(&key, &value)?)
    }

    /// Écrit seulement si la valeur n'a pas changé depuis sa lecture (`rev`) ; false : relire.
    pub fn set_if_rev(&self, key: String, value: String, rev: Option<i64>) -> R<bool> {
        Ok(self.app.store.set_if_rev(&key, &value, rev)?)
    }

    pub fn remove(&self, key: String) -> R<()> {
        Ok(self.app.store.remove(&key)?)
    }

    /// Prévient `listener` à chaque modification des données.
    pub fn subscribe(&self, listener: Arc<dyn ChangeListener>) {
        let mut rx = self.app.store.subscribe();
        self.rt.spawn(async move {
            loop {
                match rx.recv().await {
                    Ok(ch) => listener.on_change(ch.keys, ch.origin == ChangeOrigin::Remote),
                    Err(tokio::sync::broadcast::error::RecvError::Lagged(_)) => listener.on_change(vec![], true),
                    Err(tokio::sync::broadcast::error::RecvError::Closed) => return,
                }
            }
        });
    }

    /* ---------- Secrets ---------- */

    pub fn set_bot_token(&self, token: Option<String>) -> R<()> {
        Ok(self.app.set_bot_token(token.as_deref())?)
    }

    pub fn has_bot_token(&self) -> bool {
        self.app.secret(fluxerhooks_core::secrets::BOT_TOKEN).is_some()
    }

    /* ---------- Messages ---------- */

    /// Corps JSON envoyé à Fluxer pour un message (aperçu « JSON », débogage).
    pub fn message_payload(&self, message_json: String, for_edit: bool) -> R<String> {
        let m: DraftMessage = serde_json::from_str(&message_json)?;
        Ok(serde_json::Value::Object(fluxerhooks_core::payload::message_to_payload(&m, for_edit)).to_string())
    }

    pub fn export_state(&self, state_json: String, include_targets: bool) -> R<String> {
        let s: EditorState = serde_json::from_str(&state_json)?;
        Ok(fluxerhooks_core::payload::export_state(&s, include_targets))
    }

    pub fn import_state(&self, text: String, current_json: String) -> R<String> {
        let cur: EditorState = serde_json::from_str(&current_json).unwrap_or_default();
        Ok(serde_json::to_string(&fluxerhooks_core::payload::import_state(&text, &cur)?)?)
    }

    /* ---------- Réseau ---------- */

    pub async fn endpoints(&self) -> R<EndpointsInfo> {
        let app = self.app.clone();
        let ep = self.run(async move { app.endpoints().await }).await??;
        Ok(EndpointsInfo { api: ep.api, media: ep.media, webapp: ep.webapp, gateway: ep.gateway })
    }

    /// Envoie (ou modifie si `reference` est rempli) un message vers un webhook ou `bot:<salon>`.
    pub async fn send(&self, url: String, message_json: String, channel_type: Option<u32>) -> R<SendResult> {
        let m: DraftMessage = serde_json::from_str(&message_json)?;
        let app = self.app.clone();
        let out = self.run(async move { app.send(&url, &m, channel_type).await }).await??;
        Ok(SendResult { message_id: out.message.id, channel_id: out.message.channel_id, edited: out.edited, note: out.note })
    }

    /* ---------- Sondages envoyés ---------- */

    /// Sondages envoyés par l'app (JSON : id, draftId, targetUrl, channelId, messageId, question, anonymous, at).
    pub fn sent_polls_json(&self) -> String {
        serde_json::to_string(&self.app.sent_polls()).unwrap_or_else(|_| "[]".into())
    }

    pub fn forget_sent_poll(&self, id: String) {
        self.app.forget_sent_poll(&id);
    }

    /// Sondage tel que Fluxer le montre maintenant (JSON de l'API : question, answers, results, expiry…).
    pub async fn poll_live(&self, id: String) -> R<String> {
        let app = self.app.clone();
        Ok(self.run(async move { app.poll_live(&id).await }).await??.to_string())
    }

    /// Votants d'une réponse (JSON : id, name, username, avatarUrl).
    pub async fn poll_voters(&self, id: String, answer_id: u32) -> R<String> {
        let app = self.app.clone();
        Ok(self.run(async move { app.poll_voters(&id, answer_id).await }).await??.to_string())
    }

    /// Termine le sondage tout de suite ; renvoie son nouvel état (JSON).
    pub async fn poll_end(&self, id: String) -> R<String> {
        let app = self.app.clone();
        Ok(self.run(async move { app.poll_end(&id).await }).await??.to_string())
    }

    /// Informations d'un webhook (nom, avatar, salon), en JSON.
    pub async fn webhook_info(&self, url: String) -> R<String> {
        let app = self.app.clone();
        let info = self.run(async move { app.api().await?.get_webhook(&url).await }).await??;
        Ok(serde_json::to_string(&info)?)
    }

    /// Connexion par mot de passe (CAPTCHA résolu automatiquement). Annulable par [`Self::cancel_login`].
    pub async fn login(&self, login: String, password: String) -> R<LoginOutcome> {
        self.login_cancel.store(false, Ordering::Relaxed);
        let app = self.app.clone();
        let cancel = self.login_cancel.clone();
        let r = self.run(async move { app.login_password(&login, &password, cancel).await }).await??;
        self.signed(r)
    }

    pub async fn login_mfa(&self, ticket: String, code: String) -> R<LoginOutcome> {
        let app = self.app.clone();
        let r = self.run(async move { app.login_mfa(&ticket, &code).await }).await??;
        self.signed(r)
    }

    pub fn cancel_login(&self) {
        self.login_cancel.store(true, Ordering::Relaxed);
    }

    /* ---------- Backup ---------- */

    pub fn export_backup(&self, password: Option<String>) -> R<String> {
        Ok(self.app.export_backup(password.as_deref())?)
    }

    pub fn import_backup(&self, text: String, password: Option<String>) -> R<ImportResult> {
        let (items, accounts) = self.app.import_backup(&text, password.as_deref())?;
        Ok(ImportResult { items: items as u32, accounts: accounts as u32 })
    }

    /* ---------- Appareils liés ---------- */

    pub async fn start_pairing(&self) -> R<PairingCode> {
        let app = self.app.clone();
        let (code, expires_at_ms) = self.run(async move { app.start_pairing().await }).await??;
        Ok(PairingCode { code, expires_at_ms })
    }

    pub fn stop_pairing(&self) {
        self.app.sync.stop_pairing();
    }

    pub async fn pair_with_code(&self, code: String, mode: PairingMode) -> R<LinkedDevice> {
        let mode = match mode {
            PairingMode::Merge => StartMode::Merge,
            PairingMode::Mine => StartMode::Mine,
            PairingMode::Theirs => StartMode::Theirs,
        };
        let app = self.app.clone();
        let link = self.run(async move { app.pair_with_code(&code, mode).await }).await??;
        Ok(self.device(&link))
    }

    pub fn linked_devices(&self) -> R<Vec<LinkedDevice>> {
        Ok(self.app.sync.links()?.iter().map(|l| self.device(l)).collect())
    }

    pub fn unlink(&self, peer_id: String) -> R<()> {
        self.app.live.close(&peer_id);
        Ok(self.app.sync.remove_link(&peer_id)?)
    }

    pub async fn sync_now(&self) -> R<()> {
        let app = self.app.clone();
        self.run(async move { app.sync_all().await }).await
    }

    pub fn subscribe_links(&self, listener: Arc<dyn LinkListener>) {
        let mut rx = self.app.sync.subscribe();
        self.rt.spawn(async move {
            while let Ok(ev) = rx.recv().await {
                let info = match ev {
                    LinkEvent::Paired(l) => LinkEventInfo { kind: "paired".into(), peer_id: Some(l.peer_id), status: None },
                    LinkEvent::Status { peer_id, status } => LinkEventInfo { kind: "status".into(), peer_id: Some(peer_id), status: Some(status_text(&status)) },
                    LinkEvent::LinksChanged => LinkEventInfo { kind: "links".into(), peer_id: None, status: None },
                };
                listener.on_event(info);
            }
        });
    }

    /* ---------- Paramètres (JSON de l'ancienne app, camelCase) ---------- */

    /// Copie une image comme fond d'écran ; renvoie son chemin (à mettre dans `wallpaper.uri`).
    pub fn import_wallpaper(&self, source_path: String) -> R<String> {
        Ok(self.app.import_wallpaper(&source_path)?)
    }

    pub fn settings_json(&self) -> String {
        serde_json::to_string(&self.app.settings()).unwrap_or_else(|_| "{}".into())
    }

    /// Fusionne un objet JSON partiel dans les paramètres ; renvoie les paramètres complets.
    pub fn patch_settings(&self, patch_json: String) -> R<String> {
        Ok(serde_json::to_string(&self.app.patch_settings(&patch_json)?).map_err(fluxerhooks_core::CoreError::from)?)
    }

    pub fn push_recent_color(&self, argb: u32) -> R<String> {
        Ok(serde_json::to_string(&self.app.push_recent_color(argb)?).map_err(fluxerhooks_core::CoreError::from)?)
    }

    pub fn toggle_favorite_color(&self, argb: u32) -> R<String> {
        Ok(serde_json::to_string(&self.app.toggle_favorite_color(argb)?).map_err(fluxerhooks_core::CoreError::from)?)
    }

    /* ---------- Éditeur (document par chemins JSON Pointer, annuler / rétablir) ---------- */

    pub fn doc_snapshot(&self) -> DocSnapshot {
        self.app.doc_snapshot().into()
    }

    pub fn doc_set_text(&self, path: String, text: String) -> R<DocSnapshot> {
        Ok(self.app.doc_edit(|d| d.set_text(&path, text))?.into())
    }

    /// Valeur JSON quelconque (nombre, booléen, objet, `null`).
    pub fn doc_set_json(&self, path: String, value_json: String) -> R<DocSnapshot> {
        let v: serde_json::Value = serde_json::from_str(&value_json)?;
        Ok(self.app.doc_edit(|d| d.set(&path, v))?.into())
    }

    pub fn doc_remove(&self, path: String) -> R<DocSnapshot> {
        Ok(self.app.doc_edit(|d| d.remove(&path))?.into())
    }

    /// Insère un élément neuf (`target`, `message`, `embed`, `field`) ; index négatif = à la fin.
    pub fn doc_insert_template(&self, array_path: String, kind: String, index: i64) -> R<DocSnapshot> {
        let v = fluxerhooks_core::document::template(&kind)?;
        Ok(self.app.doc_edit(|d| d.insert(&array_path, index, v))?.into())
    }

    pub fn doc_insert_json(&self, array_path: String, value_json: String, index: i64) -> R<DocSnapshot> {
        let v: serde_json::Value = serde_json::from_str(&value_json)?;
        Ok(self.app.doc_edit(|d| d.insert(&array_path, index, v))?.into())
    }

    pub fn doc_move(&self, array_path: String, from: u32, to: u32) -> R<DocSnapshot> {
        Ok(self.app.doc_edit(|d| d.move_item(&array_path, from as usize, to as usize))?.into())
    }

    pub fn doc_duplicate(&self, item_path: String) -> R<DocSnapshot> {
        Ok(self.app.doc_edit(|d| d.duplicate(&item_path))?.into())
    }

    /// Nouvel ordre d'une liste après un glisser-déposer (une étape d'annulation).
    pub fn doc_reorder(&self, array_path: String, ids: Vec<String>) -> R<DocSnapshot> {
        Ok(self.app.doc_edit(|d| d.reorder(&array_path, &ids))?.into())
    }

    pub fn doc_undo(&self) -> R<DocSnapshot> {
        Ok(self.app.doc_edit(|d| {
            d.undo();
            Ok(())
        })?.into())
    }

    pub fn doc_redo(&self) -> R<DocSnapshot> {
        Ok(self.app.doc_edit(|d| {
            d.redo();
            Ok(())
        })?.into())
    }

    /// Brouillon vide (annulable).
    pub fn doc_reset(&self) -> R<DocSnapshot> {
        Ok(self.app.doc_edit(|d| {
            d.replace(fluxerhooks_core::document::blank_doc());
            Ok(())
        })?.into())
    }

    /// Nom (`username`) ou avatar (`avatar_url`) communs à tous les messages.
    pub fn doc_set_profile(&self, key: String, text: String) -> R<DocSnapshot> {
        Ok(self.app.doc_set_profile(&key, &text)?.into())
    }

    pub fn doc_import(&self, text: String) -> R<DocSnapshot> {
        Ok(self.app.doc_import(&text)?.into())
    }

    /// Ajoute un message standard ou Components V2, avec le profil commun.
    pub fn doc_add_message(&self, components_v2: bool) -> R<DocSnapshot> {
        Ok(self.app.doc_add_message(components_v2)?.into())
    }

    /// Convertit le message en Components V2 (contenu et embeds deviennent des composants).
    pub fn doc_convert_to_v2(&self, index: u32) -> R<DocSnapshot> {
        Ok(self.app.doc_convert_to_v2(index as usize)?.into())
    }

    /// Enveloppe un composant dans un nouveau conteneur, à sa place.
    pub fn doc_wrap_in_container(&self, path: String) -> R<DocSnapshot> {
        Ok(self.app.doc_wrap_in_container(&path)?.into())
    }

    /// Déplace un composant dans une autre liste (entrer dans un conteneur, en sortir).
    pub fn doc_relocate(&self, from: String, to_array: String, index: i64) -> R<DocSnapshot> {
        Ok(self.app.doc_relocate(&from, &to_array, index)?.into())
    }

    pub fn doc_export(&self, include_targets: bool) -> String {
        self.app.doc_export(include_targets)
    }

    /// Historique d'édition (JSON : offset, atMs, messages, embeds, chars), du plus ancien au plus récent.
    pub fn doc_history_json(&self) -> String {
        serde_json::to_string(&self.app.doc_history()).unwrap_or_else(|_| "[]".into())
    }

    /// Revient à une étape de l'historique (`offset` négatif : en arrière).
    pub fn doc_go_to(&self, offset: i64) -> R<DocSnapshot> {
        Ok(self.app.doc_go_to(offset)?.into())
    }

    /// Écrit tout de suite le brouillon en attente (sinon écrit après 300 ms sans frappe).
    pub fn flush_draft(&self) {
        self.app.flush_draft();
    }

    /// Vide l'historique d'édition (le brouillon devient le point de départ).
    pub fn doc_clear_history(&self) -> R<DocSnapshot> {
        Ok(self.app.doc_clear_history()?.into())
    }

    /// Titre du post ou fil existant (`thread_name` / `thread_id`) : le mode d'envoi suit les champs.
    pub fn doc_set_thread_text(&self, index: u32, key: String, text: String) -> R<DocSnapshot> {
        Ok(self.app.doc_set_thread_text(index as usize, &key, &text)?.into())
    }

    /// Joint un fichier (copié dans les données de l'app) au message `index`.
    pub fn doc_attach_file(&self, index: u32, source_path: String, name: String, mime: String) -> R<DocSnapshot> {
        Ok(self.app.doc_attach_file(index as usize, &source_path, &name, &mime)?.into())
    }

    /// Ajoute à la suite les messages lus dans un texte (10 messages au plus).
    pub fn doc_append(&self, text: String) -> R<DocSnapshot> {
        Ok(self.app.doc_append(&text)?.into())
    }

    /// Recharge un message envoyé (lien ou ID) dans le message `index` ; le prochain envoi le modifiera.
    pub async fn doc_restore_message(&self, index: u32, target_url: String, message_ref: String) -> R<DocSnapshot> {
        let app = self.app.clone();
        Ok(self.run(async move { app.doc_restore_message(index as usize, &target_url, &message_ref).await }).await??.into())
    }

    /// Serveur des destinations (JSON : id, roles, channels, emojis), lu avec le bot ou le compte.
    pub async fn editor_guild(&self) -> R<String> {
        let app = self.app.clone();
        let v = self.run(async move { app.editor_guild().await }).await??;
        Ok(v.to_string())
    }

    /// Dernier serveur connu des destinations, sans réseau (affichage immédiat).
    pub fn cached_editor_guild(&self) -> Option<String> {
        self.app.cached_editor_guild()
    }

    /// Supprime sur Fluxer un message envoyé.
    pub async fn delete_remote_message(&self, index: u32, target_url: String, message_ref: String) -> R<()> {
        let app = self.app.clone();
        Ok(self.run(async move { app.delete_remote_message(index as usize, &target_url, &message_ref).await }).await??)
    }

    /* ---------- Bot ---------- */

    pub fn set_bot_listener(&self, listener: Option<Arc<dyn BotListener>>) {
        self.app.set_bot_listener(listener.map(|l| Arc::new(BotRelay(l)) as Arc<dyn fluxerhooks_core::bot_runtime::BotListener>));
    }

    /// Met le bot en ligne (token enregistré par [`Self::set_bot_token`]).
    pub async fn start_bot(&self) -> R<()> {
        let app = self.app.clone();
        Ok(self.run(async move { app.start_bot().await }).await??)
    }

    pub async fn stop_bot(&self) -> R<()> {
        let app = self.app.clone();
        self.run(async move { app.stop_bot().await }).await
    }

    /// Dernier état connu du bot (null : jamais démarré depuis le lancement).
    pub fn bot_state(&self) -> Option<BotStateInfo> {
        self.app.bot_state().as_ref().map(bot_state_info)
    }

    /* ---------- Sauvegardes de l'éditeur ---------- */

    /// Sauvegardes (JSON : id, name, messageCount, updatedMs, preview, pinned).
    pub fn backups_json(&self) -> String {
        serde_json::to_string(&self.app.backup_summaries()).unwrap_or_else(|_| "[]".into())
    }

    /// Sauvegarde l'éditeur (nouvelle, ou écrase `id`) ; renvoie son id.
    pub fn save_backup(&self, name: String, id: Option<String>) -> R<String> {
        Ok(self.app.save_backup(&name, id.as_deref())?)
    }

    pub fn rename_backup(&self, id: String, name: String) -> R<()> {
        Ok(self.app.rename_backup(&id, &name)?)
    }

    pub fn delete_backup(&self, id: String) -> R<()> {
        Ok(self.app.delete_backup(&id)?)
    }

    pub fn pin_backup(&self, id: String, pinned: bool) -> R<()> {
        Ok(self.app.pin_backup(&id, pinned)?)
    }

    pub fn load_backup(&self, id: String) -> R<DocSnapshot> {
        Ok(self.app.load_backup(&id)?.into())
    }

    pub fn export_backup_json(&self, id: String) -> R<String> {
        Ok(self.app.export_backup_json(&id)?)
    }

    /* ---------- Parcourir ses serveurs (compte ou bot) ---------- */

    /// Serveurs (JSON : id, name, iconUrl, role).
    pub async fn browse_guilds(&self, bot: bool) -> R<String> {
        let app = self.app.clone();
        Ok(self.run(async move { app.browse_guilds(bot).await }).await??.to_string())
    }

    /// Salons, fils actifs et webhooks d'un serveur (JSON).
    pub async fn browse_guild(&self, bot: bool, guild_id: String) -> R<String> {
        let app = self.app.clone();
        Ok(self.run(async move { app.browse_guild(bot, &guild_id).await }).await??.to_string())
    }

    /// Webhooks d'un salon et posts archivés d'un forum (JSON).
    pub async fn browse_channel(&self, bot: bool, channel_id: String) -> R<String> {
        let app = self.app.clone();
        Ok(self.run(async move { app.browse_channel(bot, &channel_id).await }).await??.to_string())
    }

    /// Crée un webhook dans un salon ; renvoie le webhook (JSON : id, name, channelId, avatarUrl, url).
    pub async fn create_channel_webhook(&self, bot: bool, channel_id: String, name: String) -> R<String> {
        let app = self.app.clone();
        Ok(self.run(async move { app.create_channel_webhook(bot, &channel_id, &name).await }).await??.to_string())
    }

    /* ---------- Dossiers de la bibliothèque ---------- */

    /// Dossiers (JSON : id, name, color, createdAt).
    pub fn folders_json(&self) -> String {
        serde_json::to_string(&self.app.folders()).unwrap_or_else(|_| "[]".into())
    }

    pub fn create_folder(&self, name: String, color: String) -> R<String> {
        Ok(self.app.create_folder(&name, &color)?)
    }

    pub fn rename_folder(&self, id: String, name: String, color: Option<String>) -> R<()> {
        Ok(self.app.rename_folder(&id, &name, color.as_deref())?)
    }

    pub fn delete_folder(&self, id: String) -> R<()> {
        Ok(self.app.delete_folder(&id)?)
    }

    /// Range une sauvegarde (`kind` = "backup") ou un modèle ("template") ; `folder` absent : sans dossier.
    pub fn set_item_folder(&self, kind: String, id: String, folder: Option<String>) -> R<()> {
        Ok(self.app.set_item_folder(&kind, &id, folder.as_deref())?)
    }

    pub fn pin_template(&self, id: String, pinned: bool) -> R<()> {
        Ok(self.app.pin_template(&id, pinned)?)
    }

    /* ---------- Systèmes du bot ---------- */

    /// Systèmes du bot (JSON de l'ancienne app).
    pub fn bot_systems_json(&self) -> String {
        serde_json::to_string(&self.app.bot_systems()).unwrap_or_else(|_| "[]".into())
    }

    /// Salons textuels, rôles et émojis d'un serveur du bot (JSON).
    pub async fn bot_guild_data(&self, guild_id: String) -> R<String> {
        let app = self.app.clone();
        Ok(self.run(async move { app.bot_guild_data(&guild_id).await }).await??.to_string())
    }

    /// Enregistre (et publie si besoin) un système ; renvoie la version enregistrée.
    pub async fn save_bot_system(&self, json: String, existing_ref: Option<String>) -> R<String> {
        let sys: fluxerhooks_core::model::BotSystem = serde_json::from_str(&json)?;
        let app = self.app.clone();
        let saved = self.run(async move { app.save_bot_system(sys, existing_ref.as_deref()).await }).await??;
        Ok(serde_json::to_string(&saved)?)
    }

    pub async fn toggle_bot_system(&self, id: String, enabled: bool) -> R<()> {
        let app = self.app.clone();
        Ok(self.run(async move { app.toggle_bot_system(&id, enabled).await }).await??)
    }

    pub async fn delete_bot_system(&self, id: String) -> R<()> {
        let app = self.app.clone();
        Ok(self.run(async move { app.delete_bot_system(&id).await }).await??)
    }

    /* ---------- Modèles ---------- */

    /// Modèles (JSON : id, name, icon, description, builtin, messageCount).
    pub fn templates_json(&self) -> String {
        serde_json::to_string(&self.app.template_summaries()).unwrap_or_else(|_| "[]".into())
    }

    pub fn save_template(&self, name: String, description: String) -> R<String> {
        Ok(self.app.save_template(&name, &description)?)
    }

    pub fn delete_template(&self, id: String) -> R<()> {
        Ok(self.app.delete_template(&id)?)
    }

    /// Ouvre un modèle dans l'éditeur (`append` : à la suite des messages).
    pub fn load_template(&self, id: String, append: bool) -> R<DocSnapshot> {
        Ok(self.app.load_template(&id, append)?.into())
    }

    /* ---------- Automatisations ---------- */

    /// Automatisations (JSON de l'ancienne app).
    pub fn automations_json(&self) -> String {
        serde_json::to_string(&self.app.automations()).unwrap_or_else(|_| "[]".into())
    }

    /// Enregistre une automatisation (JSON) ; renvoie la version enregistrée (prochain envoi calculé).
    pub fn save_automation(&self, json: String) -> R<String> {
        let a: fluxerhooks_core::model::Automation = serde_json::from_str(&json)?;
        Ok(serde_json::to_string(&self.app.save_automation(a)?)?)
    }

    pub fn delete_automation(&self, id: String) -> R<()> {
        Ok(self.app.delete_automation(&id)?)
    }

    pub fn toggle_automation(&self, id: String, enabled: bool) -> R<()> {
        Ok(self.app.toggle_automation(&id, enabled)?)
    }

    /// Lance une automatisation maintenant ; renvoie le résultat lisible.
    pub async fn run_automation_now(&self, id: String) -> R<String> {
        let app = self.app.clone();
        Ok(self.run(async move { app.run_automation_now(&id).await }).await??)
    }

    /// Historique des exécutions (JSON : at, name, result).
    pub fn automation_log_json(&self) -> String {
        serde_json::Value::Array(self.app.automation_log()).to_string()
    }

    /* ---------- Session : comptes, profils, serveurs ---------- */

    pub fn has_user(&self) -> bool {
        self.app.has_user()
    }

    /// Profil du compte (`bot` : du bot), JSON : id, username, name, avatarUrl, bannerUrl, accentColor, bio…
    pub async fn profile_json(&self, bot: bool) -> R<String> {
        let app = self.app.clone();
        let src = if bot { fluxerhooks_core::session::Source::Bot } else { fluxerhooks_core::session::Source::User };
        Ok(self.run(async move { app.profile_view(src).await }).await??.to_string())
    }

    /// Serveurs du compte ou du bot (JSON : id, name, iconUrl, owner).
    pub async fn guilds_json(&self, bot: bool) -> R<String> {
        let app = self.app.clone();
        let src = if bot { fluxerhooks_core::session::Source::Bot } else { fluxerhooks_core::session::Source::User };
        let list = self.run(async move { app.guilds_view(src).await }).await??;
        Ok(serde_json::Value::Array(list).to_string())
    }

    /// Dernier profil (`kind` = "profile") ou derniers serveurs ("guilds") connus, sans réseau.
    pub fn cached_view_json(&self, kind: String, bot: bool) -> Option<String> {
        let src = if bot { fluxerhooks_core::session::Source::Bot } else { fluxerhooks_core::session::Source::User };
        self.app.cached_view(&kind, src)
    }

    /// Comptes enregistrés (JSON de l'ancienne app).
    pub fn saved_accounts_json(&self) -> String {
        // dans le runtime : les avatars manquants se téléchargent en arrière-plan
        let _g = self.rt.enter();
        self.app.saved_accounts_view().to_string()
    }

    /// Passe tout de suite sur un compte enregistré, sans réseau ; false : pas de token gardé.
    pub fn switch_account_local(&self, id: String) -> R<bool> {
        Ok(self.app.switch_account_local(&id)?)
    }

    /// Passe sur un compte enregistré ; false : il faut se reconnecter.
    pub async fn switch_account(&self, id: String) -> R<bool> {
        let app = self.app.clone();
        Ok(self.run(async move { app.switch_account(&id).await }).await??)
    }

    pub fn forget_account(&self, id: String) -> R<()> {
        Ok(self.app.forget_account(&id)?)
    }

    pub async fn sign_out(&self) -> R<()> {
        let app = self.app.clone();
        Ok(self.run(async move { app.sign_out().await }).await??)
    }

    pub async fn bot_running(&self) -> R<bool> {
        let app = self.app.clone();
        self.run(async move { app.bot_running().await }).await
    }

    pub async fn set_bot_presence(&self, status: String, text: String) -> R<()> {
        let app = self.app.clone();
        self.run(async move { app.set_bot_presence(&status, &text).await }).await
    }

    /* ---------- Migration ---------- */

    /// Reprend une seule fois les données de l'ancienne app Android (base `RKStorage`).
    pub fn import_legacy_data(&self, async_storage_db: String) -> R<u32> {
        Ok(self.app.import_legacy_async_storage(std::path::Path::new(&async_storage_db))? as u32)
    }

    /* ---------- Automatisations ---------- */

    /// Lance les automatisations échues (tâche de fond Android, retour au premier plan).
    pub async fn run_due_automations(&self) -> R<u32> {
        let app = self.app.clone();
        Ok(self.run(async move { app.run_due_automations().await }).await?? as u32)
    }
}

#[cfg(target_os = "linux")]
fn platform_secrets() -> (Arc<dyn SecretStore>, bool) {
    match linux_keyring::LinuxKeyring::open() {
        Ok(k) => (Arc::new(k), true),
        Err(_) => (Arc::new(MemorySecrets::default()), false),
    }
}

#[cfg(not(target_os = "linux"))]
fn platform_secrets() -> (Arc<dyn SecretStore>, bool) {
    (Arc::new(MemorySecrets::default()), false)
}

impl FluxerCore {
    fn signed(&self, r: LoginResult) -> R<LoginOutcome> {
        match r {
            LoginResult::Mfa { ticket, methods } => Ok(LoginOutcome::Mfa { ticket, methods }),
            LoginResult::Token { token, user } => {
                let user = user.ok_or(FfiError::Invalid { code: "login_without_user".into() })?;
                self.app.sign_in(&user.id, &token)?;
                Ok(LoginOutcome::Signed { user_id: user.id.clone(), user_json: serde_json::to_string(&user)? })
            }
        }
    }

    fn device(&self, l: &fluxerhooks_core::sync::engine::Link) -> LinkedDevice {
        LinkedDevice {
            peer_id: l.peer_id.clone(),
            name: l.name.clone(),
            platform: l.platform.clone(),
            last_sync_ms: l.last_sync,
            status: status_text(&self.app.sync.status_of(&l.peer_id)),
            live: self.app.live.is_live(&l.peer_id),
        }
    }
}
