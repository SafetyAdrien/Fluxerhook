//! Services de l'app, assemblés une fois au démarrage : stockage, secrets, API, images, synchro
//! entre appareils, automatisations. Les interfaces (via le pont UniFFI) n'appellent que ceci.

use std::net::{IpAddr, Ipv4Addr};
use std::path::PathBuf;
use std::sync::Arc;
use std::sync::atomic::AtomicBool;
use std::time::Duration;

use chrono::{Local, Utc};
use serde_json::Value;

use crate::altcha::{SolveOptions, solve_challenge};
use crate::api::account::{Credential, LoginResult};
use crate::api::messages::SendOutcome;
use crate::api::{EndpointResolver, Endpoints, FluxerApi};
use crate::automation::{VarFormat, apply_run, should_run, with_vars};
use crate::bot_engine::{BOT_SYSTEMS_KEY, needed_events};
use crate::bot_runtime::{BotActivity, BotListener, BotRuntime, RuntimeHandler};
use crate::gateway::{GatewayConfig, GatewayHandle, GatewayState};
use crate::backup::{FullBackup, STORAGE_PREFIX, drop_foreign_files};
use crate::crypto::secrets::{DEFAULT_ITERATIONS, open_secrets, seal_secrets};
use crate::error::{CoreError, Result};
use crate::linked_images::LinkedImages;
use crate::model::{AppSettings, Automation, Backup, DraftMessage, SourceKind};
use crate::parse::{is_sendable_url, parse_bot_target};
use crate::secrets::{BOT_TOKEN, SecretStore, USER_TOKEN, account_token_key};
use crate::storage::{ChangeOrigin, Store};
use crate::sync::config::LINK_PORTS;
use crate::sync::engine::{DeviceInfo, Link, StartMode, SyncCore};
use crate::sync::live::{LiveHub, PING_EVERY};
use crate::sync::transport::{LanClient, LinkServer, Locator, server_addresses};

pub const SETTINGS_KEY: &str = "fluxerhooks:settings:v1";
pub const BACKUPS_KEY: &str = "fluxerhooks:backups:v1";
pub const TEMPLATES_KEY: &str = "fluxerhooks:templates:v1";
pub const AUTOMATIONS_KEY: &str = "fluxerhooks:automations:v1";
pub const RUNLOG_KEY: &str = "fluxerhooks:automation-log:v1";
pub const ACCOUNTS_KEY: &str = "fluxerhooks:accounts:v1";
/// Brouillon de l'éditeur (propre à l'appareil, jamais synchronisé).
pub const EDITOR_KEY: &str = "fluxerhooks:editor:v1";

/// État de l'éditeur après une opération : l'interface se redessine à partir de lui.
#[derive(Debug, Clone)]
pub struct DocSnapshot {
    pub doc_json: String,
    pub revision: u64,
    pub can_undo: bool,
    pub can_redo: bool,
    pub issues: Vec<crate::document::Issue>,
}
const RUNLOG_MAX: usize = 50;
/// Données de l'ancienne app déjà reprises (voir [`App::import_legacy_async_storage`]).
pub const LEGACY_MARKER: &str = "fluxerhooks-app:legacy-imported";
const LEGACY_DIRTY: &str = "fluxerhooks-link:dirty";

/// Relaie l'état du bot et son activité vers l'écran abonné (il peut changer ou être absent).
#[derive(Default)]
struct BotRelay(std::sync::Mutex<Option<Arc<dyn BotListener>>>, std::sync::Mutex<Option<GatewayState>>);

impl BotListener for BotRelay {
    fn on_state(&self, state: &GatewayState) {
        *self.1.lock().unwrap_or_else(|e| e.into_inner()) = Some(state.clone());
        if let Some(l) = self.0.lock().unwrap_or_else(|e| e.into_inner()).as_ref() {
            l.on_state(state);
        }
    }
    fn on_activity(&self, activity: &BotActivity) {
        if let Some(l) = self.0.lock().unwrap_or_else(|e| e.into_inner()).as_ref() {
            l.on_activity(activity);
        }
    }
}

struct BotRun {
    handle: GatewayHandle,
    runtime: Arc<BotRuntime>,
}

#[derive(Debug, Clone)]
pub struct AppConfig {
    /// Données durables (base SQLite).
    pub data_dir: PathBuf,
    /// Cache (images d'embed téléchargées).
    pub cache_dir: PathBuf,
    /// `android` ou `linux` (en-têtes, liaison).
    pub platform: String,
    pub device_name: String,
    /// Héberge le serveur de liaison (bureau) ; un téléphone est toujours client.
    pub can_host: bool,
}

pub struct App {
    pub store: Store,
    secrets: Arc<dyn SecretStore>,
    resolver: EndpointResolver,
    pub(crate) http: reqwest::Client,
    images: LinkedImages,
    pub sync: Arc<SyncCore>,
    pub live: Arc<LiveHub>,
    lan: LanClient,
    locator: Locator,
    server: tokio::sync::Mutex<Option<LinkServer>>,
    automations: tokio::sync::Mutex<()>,
    bot: tokio::sync::Mutex<Option<BotRun>>,
    bot_relay: Arc<BotRelay>,
    editor: std::sync::Mutex<Option<crate::document::Document>>,
    /// Écriture différée du brouillon (pas une écriture SQLite par frappe).
    draft: DraftWriter,
    pub(crate) cfg: AppConfig,
}

/// Dossier réservé à son propriétaire (Unix) : dossiers en 700, fichiers en 600, existants compris.
/// Sans effet ailleurs ; une erreur de droits n'empêche pas l'app de démarrer.
/// Écrit le brouillon en arrière-plan : garde la dernière version et l'enregistre après
/// [DRAFT_QUIET] sans modification (les frappes rapprochées ne font qu'une écriture).
struct DraftWriter {
    state: Arc<(std::sync::Mutex<(Option<String>, u64)>, std::sync::Condvar)>,
    store: Store,
}

const DRAFT_QUIET: Duration = Duration::from_millis(300);

impl DraftWriter {
    fn new(store: Store) -> Self {
        let state = Arc::new((std::sync::Mutex::new((None::<String>, 0u64)), std::sync::Condvar::new()));
        let (st, db) = (state.clone(), store.clone());
        let _ = std::thread::Builder::new().name("fh-draft".into()).spawn(move || {
            let (lock, cv) = &*st;
            loop {
                let mut g = lock.lock().unwrap_or_else(|e| e.into_inner());
                while g.0.is_none() {
                    g = cv.wait(g).unwrap_or_else(|e| e.into_inner());
                }
                // attendre un moment calme : chaque nouvelle version relance l'attente
                loop {
                    let seen = g.1;
                    let (next, _) = cv.wait_timeout(g, DRAFT_QUIET).unwrap_or_else(|e| e.into_inner());
                    g = next;
                    if g.1 == seen || g.0.is_none() {
                        break;
                    }
                }
                let Some(json) = g.0.take() else { continue };
                drop(g);
                let _ = db.set(EDITOR_KEY, &json);
            }
        });
        Self { state, store }
    }

    fn write(&self, json: String) {
        let (lock, cv) = &*self.state;
        let mut g = lock.lock().unwrap_or_else(|e| e.into_inner());
        g.0 = Some(json);
        g.1 = g.1.wrapping_add(1);
        cv.notify_all();
    }

    fn flush(&self) {
        let pending = self.state.0.lock().unwrap_or_else(|e| e.into_inner()).0.take();
        if let Some(json) = pending {
            let _ = self.store.set(EDITOR_KEY, &json);
        }
    }
}

impl Drop for App {
    fn drop(&mut self) {
        self.draft.flush();
    }
}

pub fn restrict_to_owner(dir: &std::path::Path) {
    #[cfg(unix)]
    {
        use std::os::unix::fs::PermissionsExt;
        fn walk(p: &std::path::Path, depth: u32) {
            let Ok(meta) = std::fs::symlink_metadata(p) else { return };
            if meta.file_type().is_symlink() {
                return;
            }
            let mode = if meta.is_dir() { 0o700 } else { 0o600 };
            if meta.permissions().mode() & 0o777 != mode {
                let _ = std::fs::set_permissions(p, std::fs::Permissions::from_mode(mode));
            }
            if meta.is_dir() && depth < 4
                && let Ok(entries) = std::fs::read_dir(p)
            {
                for e in entries.flatten() {
                    walk(&e.path(), depth + 1);
                }
            }
        }
        walk(dir, 0);
    }
    #[cfg(not(unix))]
    let _ = dir;
}

impl App {
    pub fn open(cfg: AppConfig, secrets: Arc<dyn SecretStore>) -> Result<Arc<Self>> {
        std::fs::create_dir_all(&cfg.data_dir)?;
        std::fs::create_dir_all(&cfg.cache_dir)?;
        // Les données (webhooks, clés des appareils liés, sauvegardes) ne regardent que cet utilisateur.
        restrict_to_owner(&cfg.data_dir);
        restrict_to_owner(&cfg.cache_dir);
        let store = Store::open(cfg.data_dir.join("fluxerhooks.db"))?;
        let platform = if cfg.platform == "android" { "Android" } else { "Linux" };
        let http = crate::net::api_client(platform)?;
        let images = LinkedImages::new(crate::net::public_client(platform)?, cfg.cache_dir.join("links"));
        let sync = Arc::new(SyncCore::new(store.clone(), DeviceInfo { name: cfg.device_name.clone(), platform: cfg.platform.clone() })?);
        let draft = DraftWriter::new(store.clone());
        Ok(Arc::new(Self {
            resolver: EndpointResolver::new(http.clone()),
            live: LiveHub::new(sync.clone()),
            sync,
            store,
            secrets,
            http,
            images,
            lan: LanClient::new()?,
            locator: Locator::default(),
            server: tokio::sync::Mutex::new(None),
            automations: tokio::sync::Mutex::new(()),
            bot: tokio::sync::Mutex::new(None),
            bot_relay: Arc::new(BotRelay::default()),
            editor: std::sync::Mutex::new(None),
            draft,
            cfg,
        }))
    }

    pub fn config(&self) -> &AppConfig {
        &self.cfg
    }

    pub fn settings(&self) -> AppSettings {
        self.store.get(SETTINGS_KEY).ok().flatten().map(|s| AppSettings::from_saved(&s)).unwrap_or_default()
    }

    /// Enregistre les paramètres et renvoie ceux relus (valeurs hors limites corrigées).
    pub fn save_settings(&self, mut s: AppSettings) -> Result<AppSettings> {
        s.font_scale = s.font_scale.clamp(0.85, 1.3);
        s.radius = s.radius.clamp(4.0, 20.0);
        s.zoom = s.zoom.clamp(0.8, 1.4);
        self.store.set(SETTINGS_KEY, &serde_json::to_string(&s)?)?;
        Ok(self.settings())
    }

    /// Fusionne un objet JSON partiel dans les paramètres (`{"theme":"light"}`).
    pub fn patch_settings(&self, patch_json: &str) -> Result<AppSettings> {
        let patch: serde_json::Value = serde_json::from_str(patch_json)?;
        let mut current = serde_json::to_value(self.settings())?;
        if let (Some(cur), Some(p)) = (current.as_object_mut(), patch.as_object()) {
            for (k, v) in p {
                cur.insert(k.clone(), v.clone());
            }
        }
        // Un choix de langue vaut choix explicite.
        if patch.get("language").is_some()
            && let Some(cur) = current.as_object_mut()
        {
            cur.insert("languageChosen".into(), true.into());
        }
        self.save_settings(serde_json::from_value(current)?)
    }

    /// Couleur appliquée : en tête des récentes (16 au plus).
    pub fn push_recent_color(&self, argb: u32) -> Result<AppSettings> {
        let mut s = self.settings();
        s.recent_colors.retain(|c| *c != argb);
        s.recent_colors.insert(0, argb);
        s.recent_colors.truncate(16);
        self.save_settings(s)
    }

    pub fn toggle_favorite_color(&self, argb: u32) -> Result<AppSettings> {
        let mut s = self.settings();
        if s.favorite_colors.contains(&argb) {
            s.favorite_colors.retain(|c| *c != argb);
        } else {
            s.favorite_colors.push(argb);
        }
        self.save_settings(s)
    }

    /* ---------- Secrets ---------- */

    pub fn secret(&self, key: &str) -> Option<String> {
        self.secrets.get(key).ok().flatten().filter(|s| !s.is_empty())
    }

    pub fn set_secret(&self, key: &str, value: Option<&str>) -> Result<()> {
        match value.map(str::trim).filter(|v| !v.is_empty()) {
            Some(v) => self.secrets.set(key, v),
            None => self.secrets.delete(key),
        }
    }

    /// Token du bot (le préfixe « Bot » collé par erreur est retiré).
    pub fn set_bot_token(&self, token: Option<&str>) -> Result<()> {
        let t = token.map(|t| t.trim().trim_start_matches("Bot ").trim_start_matches("bot ").trim().to_string());
        self.forget_view_cache(crate::session::Source::Bot);
        self.set_secret(BOT_TOKEN, t.as_deref())
    }

    pub fn user_credential(&self) -> Option<Credential> {
        self.secret(USER_TOKEN).map(Credential::User)
    }

    /* ---------- API ---------- */

    /// Points d'accès déjà connus, sans réseau.
    pub fn endpoints_now(&self) -> Option<Endpoints> {
        self.resolver.peek(&self.settings().instance)
    }

    pub async fn endpoints(&self) -> Result<Endpoints> {
        self.resolver.resolve(&self.settings().instance).await
    }

    pub async fn api(&self) -> Result<FluxerApi> {
        Ok(FluxerApi::new(self.http.clone(), self.endpoints().await?))
    }

    /// Envoie (ou modifie) un message vers une destination : webhook ou `bot:<salon>`.
    ///
    /// Comme DiscoAppHooks : un fil demandé sur le message (`_thread`) est ouvert par le bot après
    /// l'envoi ; dans un salon connu qui n'est pas un forum, un titre de post devient le nom d'un
    /// fil ouvert sous le message. La note du résultat dit si le fil a été créé.
    pub async fn send(&self, url: &str, m: &DraftMessage, channel_kind: Option<u32>) -> Result<SendOutcome> {
        use crate::api::types::channel_type;
        use crate::model::{THREAD_ARCHIVE, ThreadMode};
        let api = self.api().await?;
        let bot = self.secret(BOT_TOKEN);
        let mut m = m.clone();
        let mut thread: Option<(String, u32)> = None;
        if m.reference.trim().is_empty() {
            let regular = channel_kind.is_some_and(|k| !channel_type::is_forum(k));
            if m.thread_mode == ThreadMode::ForumPost && regular && !m.thread_name.trim().is_empty() {
                thread = Some((m.thread_name.trim().to_string(), 1440));
                m.thread_mode = ThreadMode::Channel;
                m.thread_name.clear();
                m.applied_tags.clear();
            } else if m.thread_mode == ThreadMode::Channel
                && let Some(t) = m.new_thread.as_ref().filter(|t| !t.name.trim().is_empty())
            {
                let minutes = if THREAD_ARCHIVE.contains(&t.auto_archive_duration) { t.auto_archive_duration } else { 1440 };
                thread = Some((t.name.trim().to_string(), minutes));
            }
        }
        // seuls les fichiers copiés dans l'app partent : un document importé (JSON, sauvegarde,
        // appareil lié) ne peut pas faire envoyer un autre fichier de l'appareil
        m.attachments.retain(|a| self.is_app_file(&a.uri));
        let mut out = api.send_to_target(url, &m, bot.as_deref(), channel_kind, Some(&self.images)).await?;
        // sondage parti : gardé pour suivre ses résultats depuis l'éditeur
        if !out.edited && m.poll.is_some() && !m.components_v2 {
            self.remember_sent_poll(url, &m, &out.message.channel_id, &out.message.id);
        }
        if let Some((name, minutes)) = thread.filter(|_| !out.edited) {
            out.note = Some(match bot.as_deref() {
                None => "thread_needs_bot".to_string(),
                Some(_) if out.message.id.is_empty() || out.message.channel_id.is_empty() => "thread_no_message".to_string(),
                Some(token) => match api.start_thread_from_message(token, &out.message.channel_id, &out.message.id, &name, minutes).await {
                    Ok(()) => format!("thread_created:{name}"),
                    Err(e) => format!("thread_failed:{e}"),
                },
            });
        }
        Ok(out)
    }

    /// Titre du post ou fil existant : le mode d'envoi suit les champs remplis (post, sinon fil
    /// existant, sinon salon), en une seule étape d'annulation.
    pub fn doc_set_thread_text(&self, index: usize, key: &str, text: &str) -> Result<DocSnapshot> {
        if !matches!(key, "thread_name" | "thread_id") {
            return Err(CoreError::Invalid("bad_thread_key"));
        }
        let (key, text) = (key.to_string(), text.to_string());
        self.doc_edit(|d| {
            d.transform_typing(&format!("/messages/{index}/{key}"), |doc| {
                let m = doc.pointer_mut(&format!("/messages/{index}")).and_then(Value::as_object_mut).ok_or(CoreError::Invalid("bad_message_index"))?;
                m.insert(key.clone(), text.clone().into());
                let filled = |k: &str| m.get(k).and_then(Value::as_str).is_some_and(|v| !v.trim().is_empty());
                let mode = if filled("thread_name") { "forum_post" } else if filled("thread_id") { "thread" } else { "channel" };
                m.insert("threadMode".into(), mode.into());
                Ok(())
            })
        })
    }

    /// Connexion par mot de passe ; le CAPTCHA éventuel est résolu ici, sur tous les cœurs.
    pub async fn login_password(&self, login: &str, password: &str, cancel: Arc<AtomicBool>) -> Result<LoginResult> {
        let api = self.api().await?;
        api.login_with_password(
            login,
            password,
            |challenge: Value| {
                let cancel = cancel.clone();
                async move {
                    tokio::task::spawn_blocking(move || solve_challenge(&challenge, &SolveOptions { cancel: Some(cancel), ..Default::default() }))
                        .await
                        .map_err(|_| CoreError::Cancelled)?
                }
            },
            None,
        )
        .await
    }

    pub async fn login_mfa(&self, ticket: &str, code: &str) -> Result<LoginResult> {
        self.api().await?.login_mfa_totp(ticket, code).await
    }

    /// Session ouverte : le token devient le compte actif et est gardé pour le changement rapide.
    pub fn sign_in(&self, user_id: &str, token: &str) -> Result<()> {
        self.set_secret(USER_TOKEN, Some(token))?;
        self.set_secret(&account_token_key(user_id), Some(token))?;
        self.sync.set_account(Some(user_id.to_string()));
        Ok(())
    }

    /* ---------- Backup complet ---------- */

    /// Backup de toutes les données ; avec un mot de passe, les comptes y sont ajoutés chiffrés.
    pub fn export_backup(&self, password: Option<&str>) -> Result<String> {
        let data = self.store.entries_with_prefix(STORAGE_PREFIX)?.into_iter().map(|(k, v)| (k, serde_json::from_str(&v).unwrap_or(Value::String(v)))).collect();
        let secrets = match password.filter(|p| !p.is_empty()) {
            Some(p) => {
                let mut keys = vec![USER_TOKEN.to_string(), BOT_TOKEN.to_string()];
                let accounts: Vec<Value> = self.store.get(ACCOUNTS_KEY)?.and_then(|s| serde_json::from_str(&s).ok()).unwrap_or_default();
                keys.extend(accounts.iter().filter_map(|a| a.get("id").and_then(Value::as_str)).map(account_token_key));
                let values = keys.into_iter().filter_map(|k| self.secret(&k).map(|v| (k, v))).collect();
                Some(seal_secrets(&values, p, DEFAULT_ITERATIONS)?)
            }
            None => None,
        };
        FullBackup::new(crate::automation::iso(Utc::now()), data, secrets).to_json()
    }

    /// Restaure un backup (de cette app ou de l'ancienne). Renvoie (données, comptes) restaurés.
    /// Mot de passe faux : rien n'est modifié.
    pub fn import_backup(&self, text: &str, password: Option<&str>) -> Result<(usize, usize)> {
        let b = FullBackup::parse(text)?;
        let mut accounts = 0;
        if let (Some(p), Some(sealed)) = (password.filter(|p| !p.is_empty()), &b.secrets) {
            let values = open_secrets(sealed, p)?;
            accounts = values.keys().filter(|k| k.starts_with("fluxerhooks_acct_")).count();
            for (k, v) in &values {
                self.secrets.set(k, v)?;
            }
        }
        let exists = |uri: &str| crate::api::http::file_exists(uri);
        let pairs: Vec<(String, Option<String>)> = b
            .data
            .iter()
            .map(|(k, v)| (k.clone(), Some(match v {
                Value::String(s) => s.clone(),
                other => drop_foreign_files(other, &exists).to_string(),
            })))
            .collect();
        self.store.apply(&pairs, ChangeOrigin::Local)?;
        Ok((pairs.len(), accounts))
    }

    /* ---------- Appareils liés ---------- */

    /// Bureau : démarre le serveur local (et les connexions en direct entrantes).
    pub async fn ensure_link_server(&self) -> Result<u16> {
        let mut s = self.server.lock().await;
        if let Some(srv) = s.as_ref() {
            return Ok(srv.port);
        }
        let srv = LinkServer::start(self.sync.clone(), Some(self.live.clone()), &LINK_PORTS, IpAddr::V4(Ipv4Addr::UNSPECIFIED)).await?;
        let port = srv.port;
        *s = Some(srv);
        Ok(port)
    }

    /// Code de liaison à afficher (QR). Bureau seulement.
    pub async fn start_pairing(&self) -> Result<(String, i64)> {
        if !self.cfg.can_host {
            return Err(CoreError::Unsupported("cet appareil n'héberge pas de liaison".into()));
        }
        let port = self.ensure_link_server().await?;
        self.sync.start_pairing(&server_addresses(port))
    }

    /// Lit un code de liaison (QR scanné ou collé).
    pub async fn pair_with_code(&self, code: &str, mode: StartMode) -> Result<Link> {
        let mine = if self.cfg.can_host { server_addresses(self.ensure_link_server().await?) } else { Vec::new() };
        let link = self.sync.pair_with_code(&self.lan, code, mode, &mine).await?;
        if let Some(addr) = link.addrs.first() {
            let _ = self.sync.sync_with(&self.lan, &link, addr).await;
        }
        Ok(link)
    }

    /// Synchro classique avec les appareils liés sans connexion en direct.
    pub async fn sync_all(&self) {
        let account = self.sync.account();
        let Ok(links) = self.sync.links() else { return };
        for link in links.into_iter().filter(|l| Some(&l.account_id) == account.as_ref()) {
            if self.live.is_live(&link.peer_id) || !self.sync.initiates(&link, self.cfg.can_host) {
                continue;
            }
            if let Some(addr) = self.locator.locate(&self.lan, &link).await {
                let _ = self.sync.sync_with(&self.lan, &link, &addr).await;
            }
        }
    }

    /// Tâches de fond : envoi en direct des modifications, battement de cœur, connexions manquantes,
    /// automatisations échues. À lancer une fois, dans le runtime tokio de l'app.
    pub fn start_background(self: &Arc<Self>) {
        // Connexion à l'API ouverte dès le lancement (DNS, TCP, TLS, HTTP/2) : la première vraie
        // requête (profil, serveurs) part sur une connexion prête au lieu d'en payer l'ouverture.
        let app = self.clone();
        tokio::spawn(async move {
            if app.secret(USER_TOKEN).is_none() && app.secret(BOT_TOKEN).is_none() {
                return;
            }
            if let Ok(ep) = app.endpoints().await {
                let _ = tokio::time::timeout(Duration::from_secs(10), app.http.head(format!("{}/v1/gateway", ep.api)).send()).await;
            }
        });
        let _ = self.live.watch_local_changes();
        let app = self.clone();
        let mut changes = self.store.subscribe();
        tokio::spawn(async move {
            while let Ok(ch) = changes.recv().await {
                if ch.keys.iter().any(|k| k == BOT_SYSTEMS_KEY) {
                    app.refresh_bot_systems().await;
                }
            }
        });
        let app = self.clone();
        tokio::spawn(async move {
            if app.cfg.can_host && !app.sync.links().unwrap_or_default().is_empty() {
                let _ = app.ensure_link_server().await;
            }
            let mut tick = tokio::time::interval(PING_EVERY);
            loop {
                tick.tick().await;
                app.live.ping_all();
                app.live.maintain(&app.lan, &app.locator, app.cfg.can_host).await;
                app.sync_all().await;
                let _ = app.run_due_automations().await;
            }
        });
    }

    /* ---------- Éditeur ---------- */

    fn with_doc<T>(&self, f: impl FnOnce(&mut crate::document::Document) -> T) -> T {
        let mut guard = self.editor.lock().unwrap_or_else(|e| e.into_inner());
        let doc = guard.get_or_insert_with(|| {
            let saved = self.store.get(EDITOR_KEY).ok().flatten().and_then(|s| serde_json::from_str(&s).ok());
            crate::document::Document::new(saved.unwrap_or_else(crate::document::blank_doc))
        });
        f(doc)
    }

    fn snapshot_of(d: &crate::document::Document) -> DocSnapshot {
        DocSnapshot { doc_json: d.doc.to_string(), revision: d.revision, can_undo: d.can_undo(), can_redo: d.can_redo(), issues: crate::document::validate(&d.doc) }
    }

    pub fn doc_snapshot(&self) -> DocSnapshot {
        self.with_doc(|d| Self::snapshot_of(d))
    }

    /// Applique une opération au brouillon, l'enregistre si elle l'a modifié, et renvoie l'état.
    pub fn doc_edit(&self, f: impl FnOnce(&mut crate::document::Document) -> Result<()>) -> Result<DocSnapshot> {
        let (snap, changed) = self.with_doc(|d| {
            let before = d.revision;
            let r = f(d);
            (r.map(|_| Self::snapshot_of(d)), d.revision != before)
        });
        // le JSON de l'état sert aussi à l'enregistrement (une seule sérialisation par frappe)
        let json = snap.as_ref().map(|s| s.doc_json.clone()).unwrap_or_default();
        let snap = snap?;
        if changed {
            self.draft.write(json);
        }
        Ok(snap)
    }

    /// Écrit tout de suite le brouillon en attente (app mise en arrière-plan, fermeture).
    pub fn flush_draft(&self) {
        self.draft.flush();
    }

    /// Historique d'édition (étapes annulables, actuelle, rétablissables).
    pub fn doc_history(&self) -> Vec<crate::document::HistoryStep> {
        self.with_doc(|d| d.history())
    }

    /// Vide l'historique d'édition (le brouillon reste, il devient le point de départ).
    pub fn doc_clear_history(&self) -> Result<DocSnapshot> {
        self.doc_edit(|d| {
            d.clear_history();
            Ok(())
        })
    }

    /// Revient à une étape de l'historique.
    pub fn doc_go_to(&self, offset: i64) -> Result<DocSnapshot> {
        self.doc_edit(|d| {
            d.go_to(offset);
            Ok(())
        })
    }

    /// Nom ou avatar communs : appliqués à tous les messages, en une étape (frappe regroupée).
    pub fn doc_set_profile(&self, key: &str, text: &str) -> Result<DocSnapshot> {
        if key != "username" && key != "avatar_url" {
            return Err(CoreError::Invalid("bad_profile_key"));
        }
        let (key, text) = (key.to_string(), text.to_string());
        self.doc_edit(|d| {
            d.transform_typing(&format!("profile/{key}"), |doc| {
                for m in doc.get_mut("messages").and_then(Value::as_array_mut).into_iter().flatten() {
                    if let Some(o) = m.as_object_mut() {
                        o.insert(key.clone(), text.clone().into());
                    }
                }
                Ok(())
            })
        })
    }

    /// Ajoute un message (DiscoAppHooks : « Ajouter un message » › standard ou Components V2), avec
    /// le profil commun (nom et avatar du premier message), en une étape d'annulation.
    pub fn doc_add_message(&self, components_v2: bool) -> Result<DocSnapshot> {
        self.doc_edit(|d| {
            d.transform(|doc| {
                let mut m = crate::document::template("message")?;
                let messages = doc.get_mut("messages").and_then(Value::as_array_mut).ok_or(CoreError::Invalid("no_messages"))?;
                if messages.len() >= 10 {
                    return Err(CoreError::Invalid("too_many_messages"));
                }
                // le profil est commun à tous les messages (Intégrations › Webhooks › Profil)
                if let Some(first) = messages.first() {
                    for key in ["username", "avatar_url"] {
                        if let Some(v) = first.get(key).and_then(Value::as_str).filter(|v| !v.is_empty()) {
                            m[key] = v.into();
                        }
                    }
                }
                if components_v2 {
                    m["componentsV2"] = true.into();
                    m["components"] = Value::Array(vec![]);
                }
                messages.push(m);
                Ok(())
            })
        })
    }

    /// Convertit le message en Components V2 (contenu et embeds deviennent des composants), annulable.
    pub fn doc_convert_to_v2(&self, index: usize) -> Result<DocSnapshot> {
        self.doc_edit(|d| {
            d.transform(|doc| {
                let m = doc.pointer_mut(&format!("/messages/{index}")).ok_or(CoreError::Invalid("bad_message_index"))?;
                *m = crate::components::to_v2(m);
                Ok(())
            })
        })
    }

    /// Enveloppe un composant dans un nouveau conteneur, à sa place.
    pub fn doc_wrap_in_container(&self, path: &str) -> Result<DocSnapshot> {
        let path = path.to_string();
        self.doc_edit(|d| {
            d.transform(|doc| {
                let item = doc.pointer_mut(&path).ok_or(CoreError::Invalid("bad_path"))?;
                *item = crate::components::wrap_in_container(item.take());
                Ok(())
            })
        })
    }

    /// Déplace un composant dans une autre liste (entrer dans un conteneur, en sortir).
    pub fn doc_relocate(&self, from: &str, to_array: &str, index: i64) -> Result<DocSnapshot> {
        let (from, to) = (from.to_string(), to_array.to_string());
        self.doc_edit(|d| d.transform(|doc| crate::components::relocate(doc, &from, &to, index).map_err(CoreError::Invalid)))
    }

    /// Importe un JSON (FluxerHooks, Discohook, message brut) dans le brouillon, annulable.
    pub fn doc_import(&self, text: &str) -> Result<DocSnapshot> {
        let current: crate::model::EditorState = self.with_doc(|d| serde_json::from_value(d.doc.clone()).unwrap_or_default());
        let next = crate::payload::import_state(text, &current)?;
        let value = serde_json::to_value(next)?;
        self.doc_edit(|d| {
            d.replace(value);
            Ok(())
        })
    }

    /// Ajoute à la suite les messages lus dans un texte (même formats que l'import), 10 messages au plus.
    pub fn doc_append(&self, text: &str) -> Result<DocSnapshot> {
        let current: crate::model::EditorState = self.with_doc(|d| serde_json::from_value(d.doc.clone()).unwrap_or_default());
        let imported = crate::payload::import_state(text, &current)?;
        let list = imported.messages.into_iter().map(serde_json::to_value).collect::<std::result::Result<Vec<_>, _>>()?;
        self.doc_edit(|d| {
            d.transform(|doc| {
                let messages = doc.get_mut("messages").and_then(Value::as_array_mut).ok_or(CoreError::Invalid("no_messages"))?;
                let room = 10usize.saturating_sub(messages.len());
                if room == 0 {
                    return Err(CoreError::Invalid("too_many_messages"));
                }
                messages.extend(list.into_iter().take(room));
                crate::document::assign_ids(doc);
                Ok(())
            })
        })
    }

    /// Recharge dans le message `index` un message déjà envoyé (lien ou ID) par une destination ;
    /// le prochain envoi le modifiera.
    pub async fn doc_restore_message(&self, index: usize, target_url: &str, message_ref: &str) -> Result<DocSnapshot> {
        let mut draft: DraftMessage = self.with_doc(|d| d.doc.pointer(&format!("/messages/{index}")).cloned())
            .and_then(|v| serde_json::from_value(v).ok())
            .ok_or(CoreError::Invalid("bad_message_index"))?;
        draft.reference = message_ref.trim().to_string();
        let api = self.api().await?;
        let raw = api.fetch_target_message(target_url, &draft, self.secret(BOT_TOKEN).as_deref()).await?;
        let mut loaded = crate::payload::message_from_api(&raw);
        // garde l'identité et la destination du message de l'éditeur
        loaded.id = draft.id.clone();
        loaded.reference = draft.reference.clone();
        loaded.collapsed = false;
        if loaded.thread_id.is_empty() && !draft.thread_id.is_empty() {
            loaded.thread_mode = draft.thread_mode;
            loaded.thread_id = draft.thread_id.clone();
        }
        let value = serde_json::to_value(loaded)?;
        self.doc_edit(|d| d.set(&format!("/messages/{index}"), value))
    }

    /// Fichier joint gardé par l'app (copié dans `attachments` ou dans le cache) ; liens résolus.
    pub fn is_app_file(&self, uri: &str) -> bool {
        let Ok(path) = std::fs::canonicalize(crate::api::http::local_path(uri)) else { return false };
        [self.cfg.data_dir.join("attachments"), self.cfg.cache_dir.clone()]
            .iter()
            .filter_map(|root| std::fs::canonicalize(root).ok())
            .any(|root| path.starts_with(&root))
    }

    /// Joint un fichier au message `index`. Le fichier est copié dans les données de l'app : l'original
    /// peut être déplacé ou supprimé, l'envoi lira la copie.
    pub fn doc_attach_file(&self, index: usize, source: &str, name: &str, mime: &str) -> Result<DocSnapshot> {
        let count = self.with_doc(|d| {
            d.doc.pointer(&format!("/messages/{index}/attachments")).and_then(Value::as_array).map_or(0, Vec::len)
        });
        if count >= crate::limits::ATTACHMENTS {
            return Err(CoreError::Invalid("too_many_files"));
        }
        let size = std::fs::metadata(source)?.len();
        let clean: String = name
            .chars()
            .map(|c| if c.is_alphanumeric() || matches!(c, '.' | '-' | '_') { c } else { '_' })
            .collect();
        let clean = if clean.trim_matches(['.', '_']).is_empty() { "fichier".to_string() } else { clean };
        let dir = self.cfg.data_dir.join("attachments");
        std::fs::create_dir_all(&dir)?;
        let dest = dir.join(format!("{}_{clean}", hex::encode(crate::crypto::random_bytes::<6>()?)));
        std::fs::copy(source, &dest)?;
        let mime = if mime.trim().is_empty() || mime == "application/octet-stream" { guess_mime(&clean) } else { mime.trim().to_string() };
        let att = crate::model::LocalAttachment {
            id: crate::ids::uid(),
            uri: dest.to_string_lossy().into_owned(),
            name: name.trim().to_string(),
            mime_type: mime,
            size,
            ..Default::default()
        };
        let value = serde_json::to_value(att)?;
        self.doc_edit(|d| d.insert(&format!("/messages/{index}/attachments"), -1, value))
    }

    /// Copie une image comme fond d'écran (l'ancienne est supprimée) ; renvoie son chemin.
    pub fn import_wallpaper(&self, source: &str) -> Result<String> {
        let dir = self.cfg.data_dir.join("wallpaper");
        if dir.exists() {
            let _ = std::fs::remove_dir_all(&dir);
        }
        std::fs::create_dir_all(&dir)?;
        let ext = std::path::Path::new(source).extension().and_then(|e| e.to_str()).unwrap_or("img").to_ascii_lowercase();
        let dest = dir.join(format!("{}.{ext}", hex::encode(crate::crypto::random_bytes::<6>()?)));
        std::fs::copy(source, &dest)?;
        Ok(dest.to_string_lossy().into_owned())
    }

    /// Serveur des destinations de l'éditeur (rôles, salons, émojis), lu avec le bot ou le compte
    /// connecté : Fluxer ne donne pas ces listes aux webhooks.
    pub async fn editor_guild(&self) -> Result<serde_json::Value> {
        let cred = self
            .secret(BOT_TOKEN)
            .map(Credential::Bot)
            .or_else(|| self.user_credential())
            .ok_or(CoreError::Invalid("no_credential"))?;
        let api = self.api().await?;
        let urls: Vec<String> = self.with_doc(|d| {
            d.doc.get("targets").and_then(Value::as_array).into_iter().flatten()
                .filter_map(|t| t.get("url").and_then(Value::as_str))
                .map(str::trim)
                .filter(|u| crate::parse::is_sendable_url(u))
                .map(String::from)
                .collect()
        });
        // le serveur d'un webhook ou d'un salon ne change jamais : identifiant mis en cache,
        // ce qui évite un aller-retour par destination à chaque ouverture
        let mut guild_id = urls.iter().find_map(|u| self.cached_guild_of(u));
        if guild_id.is_none() {
            for u in &urls {
                guild_id = match crate::parse::parse_bot_target(u) {
                    Some(ch) => api.channel(&cred, &ch).await.ok().and_then(|c| c.guild_id),
                    None => api.get_webhook(u).await.ok().map(|w| w.guild_id).filter(|g| !g.is_empty()),
                };
                if let Some(g) = &guild_id {
                    let _ = self.store.set(&guild_of_key(u), g);
                    break;
                }
            }
        }
        let gid = guild_id.ok_or(CoreError::Invalid("no_guild"))?;
        let (roles, channels, emojis) = tokio::join!(api.roles(&cred, &gid), api.channels(&cred, &gid), api.emojis(&cred, &gid));
        let view = serde_json::json!({
            "id": gid,
            "roles": roles.unwrap_or_default(),
            "channels": channels?,
            "emojis": emojis.unwrap_or_default(),
        });
        let _ = self.store.set(&format!("{}guild:{gid}", crate::session::CACHE_PREFIX), &view.to_string());
        Ok(view)
    }

    fn cached_guild_of(&self, url: &str) -> Option<String> {
        self.store.get(&guild_of_key(url)).ok().flatten().filter(|g| !g.is_empty())
    }

    /// Dernier serveur connu des destinations (rôles, salons, émojis), sans réseau.
    pub fn cached_editor_guild(&self) -> Option<String> {
        let urls: Vec<String> = self.with_doc(|d| {
            d.doc.get("targets").and_then(Value::as_array).into_iter().flatten()
                .filter_map(|t| t.get("url").and_then(Value::as_str))
                .map(|u| u.trim().to_string())
                .collect()
        });
        let gid = urls.iter().find_map(|u| self.cached_guild_of(u))?;
        self.store.get(&format!("{}guild:{gid}", crate::session::CACHE_PREFIX)).ok().flatten()
    }

    /// Supprime sur Fluxer un message envoyé par une destination.
    pub async fn delete_remote_message(&self, index: usize, target_url: &str, message_ref: &str) -> Result<()> {
        let draft: DraftMessage = self.with_doc(|d| d.doc.pointer(&format!("/messages/{index}")).cloned())
            .and_then(|v| serde_json::from_value(v).ok())
            .unwrap_or_default();
        let api = self.api().await?;
        api.delete_target_message(target_url, &draft, message_ref.trim(), self.secret(BOT_TOKEN).as_deref()).await
    }

    pub fn doc_export(&self, include_targets: bool) -> String {
        let state: crate::model::EditorState = self.with_doc(|d| serde_json::from_value(d.doc.clone()).unwrap_or_default());
        crate::payload::export_state(&state, include_targets)
    }

    /* ---------- Bot ---------- */

    pub fn set_bot_listener(&self, listener: Option<Arc<dyn BotListener>>) {
        *self.bot_relay.0.lock().unwrap_or_else(|e| e.into_inner()) = listener;
    }

    /// Dernier état connu du bot (pour un écran ouvert après coup).
    pub fn bot_state(&self) -> Option<GatewayState> {
        self.bot_relay.1.lock().unwrap_or_else(|e| e.into_inner()).clone()
    }

    pub async fn bot_running(&self) -> bool {
        self.bot.lock().await.as_ref().is_some_and(|b| !b.handle.is_finished())
    }

    /// Met le bot en ligne (gateway) avec ses systèmes. Remplace une connexion déjà ouverte.
    pub async fn start_bot(&self) -> Result<()> {
        let token = self.secret(BOT_TOKEN).ok_or(CoreError::Invalid("bot_token_missing"))?;
        self.stop_bot().await;
        let api = self.api().await?;
        let url = api.gateway_bot(&token).await.unwrap_or_else(|_| api.ep.gateway.clone());
        let settings = self.settings();
        let systems: Vec<crate::model::BotSystem> = self.read_list(BOT_SYSTEMS_KEY);
        let events = needed_events(&systems).into_iter().map(String::from).collect();
        let runtime = BotRuntime::new(api, token.clone(), self.sync.device_id().to_string(), systems, self.bot_relay.clone());
        let mobile = self.cfg.platform == "android";
        let cfg = GatewayConfig {
            token,
            url,
            status: settings.bot_presence.status.as_str().to_string(),
            text: settings.bot_presence.text.trim().to_string(),
            os: if mobile { "Android" } else { "Linux" }.into(),
            app_name: "FluxerHooks".into(),
            mobile,
            events,
        };
        let handle = crate::gateway::spawn(cfg, Arc::new(RuntimeHandler(runtime.clone())));
        *self.bot.lock().await = Some(BotRun { handle, runtime });
        Ok(())
    }

    /// Met le bot hors ligne.
    pub async fn stop_bot(&self) {
        if let Some(b) = self.bot.lock().await.take() {
            b.handle.stop().await;
        }
    }

    pub async fn set_bot_presence(&self, status: &str, text: &str) {
        if let Some(b) = self.bot.lock().await.as_ref() {
            b.handle.set_presence(status, text.trim());
        }
    }

    /// Systèmes du bot modifiés (écran ou appareil lié) : pris en compte sans reconnexion inutile.
    pub async fn refresh_bot_systems(&self) {
        let systems: Vec<crate::model::BotSystem> = self.read_list(BOT_SYSTEMS_KEY);
        if let Some(b) = self.bot.lock().await.as_ref() {
            b.handle.set_events(needed_events(&systems).into_iter().map(String::from).collect());
            b.runtime.set_systems(systems);
        }
    }

    /* ---------- Migration de l'ancienne app ---------- */

    /// Reprend les données de l'ancienne app Android (AsyncStorage : base SQLite `RKStorage`),
    /// une seule fois, quand l'app a remplacé l'ancienne sur place (même identifiant, même clé de
    /// signature) et hérité de ses fichiers ; sans base `RKStorage`, ne fait que poser le repère.
    /// Les données gardent leurs dates : un appareil lié plus à jour reste prioritaire. Renvoie le
    /// nombre de clés reprises.
    pub fn import_legacy_async_storage(&self, db_path: &std::path::Path) -> Result<usize> {
        if self.store.get(LEGACY_MARKER)?.is_some() {
            return Ok(0);
        }
        let mut pairs = Vec::new();
        if db_path.is_file() {
            let conn = rusqlite::Connection::open_with_flags(db_path, rusqlite::OpenFlags::SQLITE_OPEN_READ_ONLY)?;
            let mut stmt = conn.prepare("SELECT key, value FROM catalystLocalStorage WHERE key LIKE 'fluxerhooks%'")?;
            let rows = stmt.query_map([], |r| Ok((r.get::<_, String>(0)?, r.get::<_, String>(1)?)))?;
            for (k, v) in rows.flatten() {
                if k == LEGACY_DIRTY {
                    if let Ok(times) = serde_json::from_str::<std::collections::HashMap<String, f64>>(&v) {
                        self.store.import_edit_times(&times.into_iter().map(|(k, t)| (k, t as i64)).collect())?;
                    }
                } else if k.starts_with("fluxerhooks:") || k.starts_with("fluxerhooks-link:") {
                    pairs.push((k, Some(v)));
                }
            }
        }
        pairs.push((LEGACY_MARKER.to_string(), Some(crate::automation::iso(Utc::now()))));
        self.store.apply(&pairs, ChangeOrigin::Remote)?;
        Ok(pairs.len() - 1)
    }

    /* ---------- Automatisations ---------- */

    fn read_list<T: serde::de::DeserializeOwned>(&self, key: &str) -> Vec<T> {
        self.store.get(key).ok().flatten().and_then(|s| serde_json::from_str(&s).ok()).unwrap_or_default()
    }

    fn source_of(&self, a: &Automation) -> Option<(Vec<DraftMessage>, Vec<String>)> {
        match a.source.kind {
            SourceKind::Backup => self.read_list::<Backup>(BACKUPS_KEY).into_iter().find(|b| b.id == a.source.id).map(|b| {
                let targets = b.state.targets.iter().filter(|t| t.enabled).map(|t| t.url.clone()).collect();
                (b.state.messages, targets)
            }),
            SourceKind::Template => self.all_templates().into_iter().find(|t| t.id == a.source.id).map(|t| (t.messages, Vec::new())),
        }
    }

    /// Envoie les messages d'une automatisation ; renvoie le résultat lisible.
    pub(crate) async fn run_one_automation(&self, a: &Automation) -> String {
        self.run_one(a).await
    }

    /// Ajoute une ligne à l'historique des exécutions.
    pub(crate) fn log_run(&self, name: &str, result: &str) -> Result<()> {
        let mut log: Vec<Value> = self.read_list(RUNLOG_KEY);
        log.insert(0, serde_json::json!({ "at": crate::automation::iso(Utc::now()), "name": name, "result": result }));
        log.truncate(RUNLOG_MAX);
        self.store.set(RUNLOG_KEY, &Value::Array(log).to_string())
    }

    async fn run_one(&self, a: &Automation) -> String {
        let Some((messages, src_targets)) = self.source_of(a) else { return "Source introuvable (sauvegarde ou modèle supprimé).".into() };
        let targets: Vec<String> = (if a.targets.is_empty() { src_targets } else { a.targets.clone() }).into_iter().filter(|u| is_sendable_url(u)).collect();
        if targets.is_empty() {
            return "Aucune destination valide (webhook ou salon du bot).".into();
        }
        if targets.iter().any(|u| parse_bot_target(u).is_some()) && self.secret(BOT_TOKEN).is_none() {
            return "Token du bot manquant.".into();
        }
        let now = Local::now();
        let fmt = VarFormat::for_language(&self.settings().language);
        let (mut ok, mut errors) = (0, Vec::new());
        'outer: for m in &messages {
            let m = with_vars(m, a.runs, &now, &fmt);
            for url in &targets {
                match self.send(url, &m, None).await {
                    Ok(_) => ok += 1,
                    Err(e) => {
                        let offline = e.is_offline();
                        errors.push(e.to_string());
                        if offline {
                            break 'outer;
                        }
                    }
                }
            }
        }
        if errors.is_empty() { format!("{ok} message(s) envoyé(s)") } else { format!("{ok} envoyé(s), {} échec(s) : {}", errors.len(), errors[0]) }
    }

    /// Lance les automatisations échues dont cet appareil est l'exécutant. Une seule exécution à la
    /// fois dans l'app (interface et tâche de fond Android comprises). Renvoie le nombre lancé.
    pub async fn run_due_automations(&self) -> Result<usize> {
        let _one = self.automations.lock().await;
        let me = self.sync.device_id().to_string();
        let linked = self.sync.linked_peers()?;
        let due: Vec<Automation> = self.read_list::<Automation>(AUTOMATIONS_KEY).into_iter().filter(|a| should_run(a, Utc::now(), &me, &linked)).collect();
        let mut ran = 0;
        for a in due {
            let result = self.run_one(&a).await;
            let at = Utc::now();
            // Résultat appliqué sur la liste actuelle (l'utilisateur a pu la modifier pendant l'envoi).
            for _ in 0..5 {
                let cur = self.store.get_versioned(AUTOMATIONS_KEY)?;
                let mut list: Vec<Automation> = cur.as_ref().and_then(|v| serde_json::from_str(&v.value).ok()).unwrap_or_default();
                if !apply_run(&mut list, &a.id, &me, result.clone(), at, &Local) {
                    break;
                }
                if self.store.set_if_rev(AUTOMATIONS_KEY, &serde_json::to_string(&list)?, cur.map(|v| v.rev))? {
                    break;
                }
                tokio::time::sleep(Duration::from_millis(20)).await;
            }
            let mut log: Vec<Value> = self.read_list(RUNLOG_KEY);
            log.insert(0, serde_json::json!({ "at": crate::automation::iso(at), "name": a.name, "result": result }));
            log.truncate(RUNLOG_MAX);
            self.store.set(RUNLOG_KEY, &Value::Array(log).to_string())?;
            ran += 1;
        }
        Ok(ran)
    }
}

/// Type d'un fichier d'après son extension (quand la plateforme ne le donne pas).
pub fn guess_mime(name: &str) -> String {
    let ext = name.rsplit('.').next().unwrap_or_default().to_ascii_lowercase();
    match ext.as_str() {
        "png" => "image/png",
        "jpg" | "jpeg" => "image/jpeg",
        "gif" => "image/gif",
        "webp" => "image/webp",
        "avif" => "image/avif",
        "svg" => "image/svg+xml",
        "mp4" => "video/mp4",
        "mov" => "video/quicktime",
        "webm" => "video/webm",
        "mp3" => "audio/mpeg",
        "ogg" => "audio/ogg",
        "wav" => "audio/wav",
        "flac" => "audio/flac",
        "pdf" => "application/pdf",
        "txt" | "log" => "text/plain",
        "md" => "text/markdown",
        "json" => "application/json",
        "zip" => "application/zip",
        _ => "application/octet-stream",
    }
    .to_string()
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::secrets::MemorySecrets;

    fn app() -> (Arc<App>, PathBuf) {
        let dir = std::env::temp_dir().join(format!("fh-app-{}", crate::ids::uid()));
        let cfg = AppConfig { data_dir: dir.join("data"), cache_dir: dir.join("cache"), platform: "linux".into(), device_name: "test".into(), can_host: true };
        (App::open(cfg, Arc::new(MemorySecrets::default())).unwrap(), dir)
    }

    #[test]
    fn only_app_files_are_sendable() {
        let dir = std::env::temp_dir().join(format!("fh-sendable-{}", crate::ids::uid()));
        let cfg = AppConfig { data_dir: dir.join("data"), cache_dir: dir.join("cache"), platform: "linux".into(), device_name: "t".into(), can_host: false };
        let app = App::open(cfg, Arc::new(crate::secrets::MemorySecrets::default())).unwrap();
        let outside = dir.join("secret.txt");
        std::fs::write(&outside, "x").unwrap();
        assert!(!app.is_app_file(outside.to_str().unwrap()), "fichier hors de l'app refusé");
        assert!(!app.is_app_file(&format!("file://{}", outside.display())));
        let inside = dir.join("data/attachments/ok.txt");
        std::fs::create_dir_all(inside.parent().unwrap()).unwrap();
        std::fs::write(&inside, "x").unwrap();
        assert!(app.is_app_file(inside.to_str().unwrap()));
        assert!(!app.is_app_file(dir.join("data/attachments/../../secret.txt").to_str().unwrap()), "pas de remontée");
        #[cfg(unix)]
        {
            use std::os::unix::fs::PermissionsExt;
            let mode = std::fs::metadata(dir.join("data")).unwrap().permissions().mode() & 0o777;
            assert_eq!(mode, 0o700, "dossier de données réservé au propriétaire");
        }
    }

    #[test]
    fn attach_file_copies_into_app_data() {
        let (app, dir) = app();
        let src = dir.join("photo de vacances.png");
        std::fs::write(&src, [1u8, 2, 3]).unwrap();
        let snap = app.doc_attach_file(0, src.to_str().unwrap(), "photo de vacances.png", "").unwrap();
        let doc: Value = serde_json::from_str(&snap.doc_json).unwrap();
        let a = &doc["messages"][0]["attachments"][0];
        assert_eq!(a["name"], "photo de vacances.png");
        assert_eq!(a["mimeType"].as_str().or(a["mime_type"].as_str()), Some("image/png"));
        assert_eq!(a["size"], 3);
        let copy = std::path::PathBuf::from(a["uri"].as_str().unwrap());
        assert!(copy.starts_with(dir.join("data")) && copy.is_file());
        std::fs::remove_file(&src).unwrap();
        assert!(copy.is_file(), "la copie survit à l'original");
    }

    #[test]
    fn thread_fields_drive_the_send_mode() {
        let (app, _dir) = app();
        let mode = |a: &App| serde_json::from_str::<Value>(&a.doc_snapshot().doc_json).unwrap()["messages"][0]["threadMode"].clone();
        app.doc_set_thread_text(0, "thread_id", "123456789012345678").unwrap();
        assert_eq!(mode(&app), "thread");
        app.doc_set_thread_text(0, "thread_name", "Annonce").unwrap();
        assert_eq!(mode(&app), "forum_post", "un titre de post l'emporte");
        app.doc_set_thread_text(0, "thread_name", "").unwrap();
        assert_eq!(mode(&app), "thread");
        app.doc_set_thread_text(0, "thread_id", " ").unwrap();
        assert_eq!(mode(&app), "channel");
        assert!(app.doc_set_thread_text(0, "content", "x").is_err());
        // fil à créer : son nom est requis
        app.doc_edit(|d| d.set("/messages/0/_thread", serde_json::json!({"name": "", "auto_archive_duration": 1440}))).unwrap();
        let snap = app.doc_snapshot();
        assert!(snap.issues.iter().any(|i| i.path == "/messages/0/_thread/name" && i.code == "required"));
        let m: crate::model::DraftMessage = serde_json::from_value(serde_json::from_str::<Value>(&snap.doc_json).unwrap()["messages"][0].clone()).unwrap();
        assert_eq!(m.new_thread.map(|t| t.auto_archive_duration), Some(1440));
    }

    #[test]
    fn append_and_settings() {
        let (app, _dir) = app();
        let snap = app.doc_append(r#"{"content":"bonjour","embeds":[{"title":"t"}]}"#).unwrap();
        let doc: Value = serde_json::from_str(&snap.doc_json).unwrap();
        let messages = doc["messages"].as_array().unwrap();
        assert_eq!(messages.len(), 2);
        assert_eq!(messages[1]["content"], "bonjour");
        assert!(messages[1]["id"].as_str().is_some_and(|i| !i.is_empty()));
        assert!(app.doc_edit(|d| { d.undo(); Ok(()) }).is_ok());
        // après l'annulation : 1 message, puis 9 ajouts → 10
        for _ in 0..9 {
            app.doc_append(r#"{"content":"x"}"#).unwrap();
        }
        assert!(app.doc_append(r#"{"content":"x"}"#).is_err(), "10 messages au plus");

        let s = app.patch_settings(r#"{"theme":"light","zoom":9}"#).unwrap();
        assert_eq!(s.theme, crate::model::ThemeName::Light);
        assert_eq!(s.zoom, 1.4);
        app.push_recent_color(0xFF4641D9).unwrap();
        app.push_recent_color(0xFF000000).unwrap();
        let s = app.push_recent_color(0xFF4641D9).unwrap();
        assert_eq!(s.recent_colors, vec![0xFF4641D9, 0xFF000000]);
        assert_eq!(app.toggle_favorite_color(1).unwrap().favorite_colors, vec![1]);
        assert!(app.toggle_favorite_color(1).unwrap().favorite_colors.is_empty());
    }

    #[test]
    fn backup_roundtrip_with_accounts() {
        let (a, dir) = app();
        a.store.set(BACKUPS_KEY, r#"[{"id":"b","name":"x"}]"#).unwrap();
        a.sign_in("42", "tok").unwrap();
        a.set_bot_token(Some("Bot  bottok ")).unwrap();
        assert_eq!(a.secret(BOT_TOKEN).as_deref(), Some("bottok"));
        let text = a.export_backup(Some("pw")).unwrap();

        let (b, dir2) = app();
        assert!(matches!(b.import_backup(&text, Some("faux")), Err(CoreError::WrongPassword)));
        assert_eq!(b.store.get(BACKUPS_KEY).unwrap(), None, "mot de passe faux : rien n'est modifié");
        let (items, _) = b.import_backup(&text, Some("pw")).unwrap();
        assert!(items >= 1);
        assert_eq!(b.store.get(BACKUPS_KEY).unwrap().as_deref(), Some(r#"[{"id":"b","name":"x"}]"#));
        assert_eq!(b.secret(USER_TOKEN).as_deref(), Some("tok"));
        assert_eq!(b.secret(BOT_TOKEN).as_deref(), Some("bottok"));
        let _ = std::fs::remove_dir_all(dir);
        let _ = std::fs::remove_dir_all(dir2);
    }

    #[test]
    fn editor_document_is_saved_and_reloaded() {
        let (a, dir) = app();
        let snap = a.doc_edit(|d| d.set_text("/messages/0/content", "Bonjour".into())).unwrap();
        assert!(snap.can_undo);
        a.doc_set_profile("username", "Annonces").unwrap();
        a.flush_draft();
        assert!(a.store.get(EDITOR_KEY).unwrap().unwrap().contains("Annonces"));
        // Nouvelle ouverture : le brouillon est relu depuis le stockage.
        let cfg = a.config().clone();
        drop(a);
        let b = App::open(cfg, Arc::new(MemorySecrets::default())).unwrap();
        let doc: Value = serde_json::from_str(&b.doc_snapshot().doc_json).unwrap();
        assert_eq!(doc["messages"][0]["content"], "Bonjour");
        assert_eq!(doc["messages"][0]["username"], "Annonces");
        let snap = b.doc_import(r#"{"content":"importé"}"#).unwrap();
        assert!(snap.doc_json.contains("importé"));
        assert!(b.doc_export(false).contains("fluxerhooks-1"));
        let _ = std::fs::remove_dir_all(dir);
    }

    #[test]
    fn imports_the_old_android_app_once() {
        let (a, dir) = app();
        let db = dir.join("RKStorage");
        let c = rusqlite::Connection::open(&db).unwrap();
        c.execute_batch("CREATE TABLE catalystLocalStorage (key TEXT PRIMARY KEY, value TEXT NOT NULL);").unwrap();
        for (k, v) in [
            ("fluxerhooks:backups:v1", r#"[{"id":"b","name":"Ancienne"}]"#),
            ("fluxerhooks:editor:v1", r#"{"targets":[],"messages":[]}"#),
            ("fluxerhooks-link:device", "ancien-appareil"),
            ("fluxerhooks-link:dirty", r#"{"fluxerhooks:backups:v1":1700000000000}"#),
            ("autre:cle", "x"),
        ] {
            c.execute("INSERT INTO catalystLocalStorage VALUES (?1, ?2)", [k, v]).unwrap();
        }
        drop(c);
        assert_eq!(a.import_legacy_async_storage(&db).unwrap(), 3);
        assert_eq!(a.store.get(BACKUPS_KEY).unwrap().as_deref(), Some(r#"[{"id":"b","name":"Ancienne"}]"#));
        assert_eq!(a.store.get("fluxerhooks-link:device").unwrap().as_deref(), Some("ancien-appareil"));
        assert_eq!(a.store.edit_times().unwrap()[BACKUPS_KEY], 1_700_000_000_000);
        assert_eq!(a.import_legacy_async_storage(&db).unwrap(), 0, "une seule fois");
        let _ = std::fs::remove_dir_all(dir);
    }

    #[test]
    fn add_message_shares_profile_and_kind() {
        let dir = std::env::temp_dir().join(format!("fh-add-{}", std::process::id()));
        let cfg = AppConfig { data_dir: dir.join("data"), cache_dir: dir.join("cache"), platform: "linux".into(), device_name: "test".into(), can_host: true };
        let app = App::open(cfg, Arc::new(crate::secrets::MemorySecrets::default())).unwrap();
        app.doc_set_profile("username", "Annonces").unwrap();
        let s = app.doc_add_message(true).unwrap();
        let doc: Value = serde_json::from_str(&s.doc_json).unwrap();
        let m = &doc["messages"][1];
        assert_eq!(m["username"], "Annonces");
        assert_eq!(m["componentsV2"], true);
        assert!(m["components"].as_array().unwrap().is_empty());
        let s = app.doc_add_message(false).unwrap();
        let doc: Value = serde_json::from_str(&s.doc_json).unwrap();
        assert!(doc["messages"][2].get("componentsV2").is_none());
        for _ in 0..7 {
            app.doc_add_message(false).unwrap();
        }
        assert!(matches!(app.doc_add_message(false), Err(CoreError::Invalid("too_many_messages"))));
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[tokio::test]
    async fn due_automation_without_source_is_logged_once() {
        let (a, dir) = app();
        a.store
            .set(AUTOMATIONS_KEY, r#"[{"id":"x","name":"Annonce","enabled":true,"source":{"kind":"backup","id":"absent"},"targets":[],"schedule":{"kind":"once","at":"2020-01-01T00:00:00.000Z"},"nextRun":"2020-01-01T00:00:00.000Z","runs":0}]"#)
            .unwrap();
        assert_eq!(a.run_due_automations().await.unwrap(), 1);
        assert_eq!(a.run_due_automations().await.unwrap(), 0, "exécution unique : désactivée");
        let list: Vec<Automation> = serde_json::from_str(&a.store.get(AUTOMATIONS_KEY).unwrap().unwrap()).unwrap();
        assert!(!list[0].enabled);
        assert_eq!(list[0].device.as_deref(), Some(a.sync.device_id()));
        let log: Vec<Value> = serde_json::from_str(&a.store.get(RUNLOG_KEY).unwrap().unwrap()).unwrap();
        assert_eq!(log.len(), 1);
        let _ = std::fs::remove_dir_all(dir);
    }
}

/// Clé du serveur d'une destination : empreinte de l'URL (le token du webhook n'est pas stocké en clair).
fn guild_of_key(url: &str) -> String {
    use sha2::{Digest, Sha256};
    let d = Sha256::digest(url.trim().as_bytes());
    format!("{}wh-guild:{}", crate::session::CACHE_PREFIX, hex::encode(&d[..12]))
}
