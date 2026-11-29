//! Gateway Fluxer d'un bot (WebSocket JSON v1) : le bot apparaît « en ligne » et reçoit les
//! événements dont ont besoin ses systèmes (réactions, arrivées, départs).
//!
//! Une seule implémentation pour Android (dans le service au premier plan) et Linux. Elle reprend
//! ce que faisait le service Kotlin, et corrige le gateway JavaScript de l'ancienne app de bureau :
//! - reprise de session (Resume), y compris sur l'URL de reprise donnée par Fluxer ;
//! - connexion « zombie » détectée (battement de cœur sans accusé de réception) ;
//! - op 7 (reconnexion demandée) et op 9 (session invalide) gérés ;
//! - codes de fermeture définitifs (token refusé, intents…) : arrêt au lieu de boucler ;
//! - attente croissante entre deux tentatives.

use std::sync::Arc;
use std::time::Duration;

use futures_util::{SinkExt, StreamExt};
use serde_json::{Value, json};
use tokio::sync::mpsc;
use tokio::task::JoinHandle;
use tokio::time::{Instant, Interval, interval_at, timeout};
use tokio_tungstenite::tungstenite::client::IntoClientRequest;
use tokio_tungstenite::tungstenite::http::HeaderValue;
use tokio_tungstenite::tungstenite::protocol::CloseFrame;
use tokio_tungstenite::tungstenite::protocol::frame::coding::CloseCode;
use tokio_tungstenite::tungstenite::Message;
use tokio_tungstenite::{Connector, MaybeTlsStream, WebSocketStream};

use crate::ids::now_ms;
use crate::net::ws_tls;

/// Fermetures définitives (token refusé, version, sharding, intents) : pas de nouvelle tentative.
pub const FATAL_CLOSE_CODES: [u16; 6] = [4004, 4010, 4011, 4012, 4013, 4014];
/// Session à recommencer (séquence invalide, session expirée).
pub const NEW_SESSION_CLOSE_CODES: [u16; 2] = [4007, 4009];
/// Fermeture volontaire avant une reconnexion : la session reste reprenable.
const RECONNECT_CLOSE: u16 = 4900;
const BACKOFF_SECS: [u64; 6] = [1, 2, 5, 10, 30, 60];
const CONNECT_TIMEOUT: Duration = Duration::from_secs(20);

/// Événements lourds ignorés côté serveur (batterie, données) ; ceux dont les systèmes du bot ont
/// besoin en sont retirés.
pub const HEAVY_EVENTS: [&str; 35] = [
    "TYPING_START", "MESSAGE_CREATE", "MESSAGE_UPDATE", "MESSAGE_DELETE", "MESSAGE_DELETE_BULK", "MESSAGE_ACK",
    "MESSAGE_REACTION_ADD", "MESSAGE_REACTION_ADD_MANY", "MESSAGE_REACTION_REMOVE", "MESSAGE_REACTION_REMOVE_ALL",
    "MESSAGE_REACTION_REMOVE_EMOJI", "PRESENCE_UPDATE", "PRESENCE_UPDATE_BULK", "PASSIVE_UPDATES",
    "GUILD_MEMBER_ADD", "GUILD_MEMBER_UPDATE", "GUILD_MEMBER_REMOVE", "GUILD_MEMBERS_CHUNK", "GUILD_MEMBER_LIST_UPDATE",
    "VOICE_STATE_UPDATE", "VOICE_SERVER_UPDATE", "VOICE_SIGNAL", "ENTRANCE_SOUND_PLAY", "CALL_CREATE", "CALL_UPDATE",
    "CALL_DELETE", "CHANNEL_PINS_UPDATE", "CHANNEL_PINS_ACK", "GUILD_AUDIT_LOG_ENTRY_CREATE", "GUILD_COUNTS_UPDATE",
    "CHANNEL_MEMBER_COUNTS_UPDATE", "INVITE_CREATE", "INVITE_DELETE", "GUILD_BAN_ADD", "GUILD_BAN_REMOVE",
];

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct GatewayConfig {
    pub token: String,
    /// URL du gateway (`GET /gateway/bot`, sinon celle de `.well-known`).
    pub url: String,
    /// online, idle, dnd ou invisible.
    pub status: String,
    /// Statut personnalisé (vide : aucun).
    pub text: String,
    pub os: String,
    pub app_name: String,
    pub mobile: bool,
    /// Événements à recevoir parmi [`HEAVY_EVENTS`].
    pub events: Vec<String>,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
pub enum GatewayStatus {
    #[default]
    Offline,
    Connecting,
    Online,
    Reconnecting,
    Error,
}

#[derive(Debug, Clone, PartialEq, Eq, Default)]
pub struct GatewayState {
    pub status: GatewayStatus,
    pub username: String,
    pub user_id: String,
    pub guilds: u32,
    /// En ligne depuis (ms).
    pub since_ms: Option<u64>,
    pub error: Option<String>,
    pub close_code: Option<u16>,
}

/// Reçoit l'état et les événements. Appelé depuis la tâche du gateway : rester bref
/// (lancer une tâche pour un travail long).
pub trait GatewayHandler: Send + Sync + 'static {
    fn on_state(&self, state: &GatewayState);
    fn on_dispatch(&self, t: &str, d: &Value);
}

#[derive(Debug)]
enum Command {
    Presence { status: String, text: String },
    Events(Vec<String>),
    Stop,
}

/// Commande d'un gateway lancé par [`spawn`].
#[derive(Debug)]
pub struct GatewayHandle {
    tx: mpsc::UnboundedSender<Command>,
    task: JoinHandle<()>,
}

impl GatewayHandle {
    pub fn set_presence(&self, status: &str, text: &str) {
        let _ = self.tx.send(Command::Presence { status: status.into(), text: text.into() });
    }

    /// Nouveaux événements à recevoir : nouvelle identification si la liste change.
    pub fn set_events(&self, events: Vec<String>) {
        let _ = self.tx.send(Command::Events(events));
    }

    /// Ferme la connexion (le bot passe hors ligne) et attend la fin de la tâche.
    pub async fn stop(self) {
        let _ = self.tx.send(Command::Stop);
        let _ = self.task.await;
    }

    pub fn is_finished(&self) -> bool {
        self.task.is_finished()
    }
}

/// Lance le gateway dans le runtime tokio courant.
pub fn spawn(cfg: GatewayConfig, handler: Arc<dyn GatewayHandler>) -> GatewayHandle {
    let (tx, rx) = mpsc::unbounded_channel();
    let task = tokio::spawn(run(cfg, handler, rx));
    GatewayHandle { tx, task }
}

#[derive(Debug, Clone)]
struct Session {
    id: String,
    resume_url: Option<String>,
}

enum Outcome {
    Stop,
    Fatal(u16, String),
    Reconnect { resume: bool, delay: Option<Duration> },
}

type Ws = WebSocketStream<MaybeTlsStream<tokio::net::TcpStream>>;

fn jitter() -> f64 {
    let mut b = [0u8; 2];
    let _ = getrandom::fill(&mut b);
    u16::from_le_bytes(b) as f64 / u16::MAX as f64
}

/// URL de connexion avec la version du protocole. `Url` ajoute le chemin `/` manquant
/// (`wss://gateway.fluxer.app?v=1` donnerait une requête HTTP invalide).
fn with_query(url: &str) -> String {
    match url::Url::parse(url.trim()) {
        Ok(mut u) => {
            u.query_pairs_mut().append_pair("v", "1").append_pair("encoding", "json");
            u.to_string()
        }
        Err(_) => url.to_string(),
    }
}

async fn connect(url: &str, cfg: &GatewayConfig) -> Result<Ws, String> {
    let mut req = with_query(url).into_client_request().map_err(|e| e.to_string())?;
    if let Ok(ua) = HeaderValue::from_str(&format!("{} ({})", cfg.app_name, cfg.os)) {
        req.headers_mut().insert("User-Agent", ua);
    }
    let fut = tokio_tungstenite::connect_async_tls_with_config(req, None, true, Some(Connector::Rustls(ws_tls())));
    match timeout(CONNECT_TIMEOUT, fut).await {
        Ok(Ok((ws, _))) => Ok(ws),
        Ok(Err(e)) => Err(e.to_string()),
        Err(_) => Err("délai de connexion dépassé".into()),
    }
}

fn presence(cfg: &GatewayConfig) -> Value {
    let custom = if cfg.text.is_empty() { Value::Null } else { json!({ "text": cfg.text }) };
    json!({ "status": cfg.status, "afk": false, "mobile": cfg.mobile, "custom_status": custom })
}

fn identify(cfg: &GatewayConfig) -> Value {
    let mut p = presence(cfg);
    if cfg.text.is_empty()
        && let Some(o) = p.as_object_mut()
    {
        o.remove("custom_status");
    }
    let ignored: Vec<&str> = HEAVY_EVENTS.iter().copied().filter(|e| !cfg.events.iter().any(|x| x == e)).collect();
    json!({
        "op": 2,
        "d": {
            "token": cfg.token,
            "properties": { "os": cfg.os, "browser": cfg.app_name, "device": cfg.app_name, "mobile": cfg.mobile },
            "presence": p,
            "ignored_events": ignored,
        }
    })
}

async fn tick(hb: &mut Option<Interval>) {
    match hb {
        Some(i) => {
            i.tick().await;
        }
        None => std::future::pending().await,
    }
}

struct Runner {
    cfg: GatewayConfig,
    handler: Arc<dyn GatewayHandler>,
    rx: mpsc::UnboundedReceiver<Command>,
    session: Option<Session>,
    seq: Option<u64>,
    state: GatewayState,
    guild_ids: std::collections::HashSet<String>,
}

impl Runner {
    fn emit(&mut self, status: GatewayStatus) {
        self.state.status = status;
        if status != GatewayStatus::Error {
            self.state.error = None;
            self.state.close_code = None;
        }
        self.handler.on_state(&self.state);
    }

    /// Une connexion, jusqu'à sa fin.
    async fn drive(&mut self, ws: Ws) -> Outcome {
        let (mut write, mut read) = ws.split();
        let mut hb: Option<Interval> = None;
        let mut acked = true;
        macro_rules! send {
            ($v:expr) => {
                if write.send(Message::text($v.to_string())).await.is_err() {
                    return Outcome::Reconnect { resume: true, delay: None };
                }
            };
        }
        loop {
            tokio::select! {
                msg = read.next() => {
                    let text = match msg {
                        Some(Ok(Message::Text(t))) => t,
                        Some(Ok(Message::Close(frame))) => {
                            let (code, reason) = frame.map(|f| (u16::from(f.code), f.reason.as_str().to_string())).unwrap_or((1000, String::new()));
                            if FATAL_CLOSE_CODES.contains(&code) {
                                return Outcome::Fatal(code, reason);
                            }
                            return Outcome::Reconnect { resume: !NEW_SESSION_CLOSE_CODES.contains(&code), delay: None };
                        }
                        Some(Ok(_)) => continue,
                        Some(Err(_)) | None => return Outcome::Reconnect { resume: true, delay: None },
                    };
                    let Ok(p) = serde_json::from_str::<Value>(text.as_str()) else { continue };
                    let d = p.get("d").cloned().unwrap_or(Value::Null);
                    match p.get("op").and_then(Value::as_u64) {
                        Some(10) => {
                            let every = Duration::from_millis(d.get("heartbeat_interval").and_then(Value::as_u64).unwrap_or(41_250).max(1_000));
                            hb = Some(interval_at(Instant::now() + every.mul_f64(jitter()), every));
                            acked = true;
                            match (&self.session, self.seq) {
                                (Some(s), Some(seq)) => send!(json!({ "op": 6, "d": { "token": self.cfg.token, "session_id": s.id, "seq": seq } })),
                                _ => send!(identify(&self.cfg)),
                            }
                        }
                        Some(0) => {
                            if let Some(s) = p.get("s").and_then(Value::as_u64) {
                                self.seq = Some(s);
                            }
                            let t = p.get("t").and_then(Value::as_str).unwrap_or_default();
                            match t {
                                "READY" => {
                                    self.session = d.get("session_id").and_then(Value::as_str).map(|id| Session {
                                        id: id.to_string(),
                                        resume_url: d.get("resume_gateway_url").and_then(Value::as_str).map(str::to_string),
                                    });
                                    self.state.username = d.pointer("/user/username").and_then(Value::as_str).unwrap_or_default().to_string();
                                    self.state.user_id = d.pointer("/user/id").and_then(Value::as_str).unwrap_or_default().to_string();
                                    self.guild_ids = d
                                        .get("guilds")
                                        .and_then(Value::as_array)
                                        .map(|g| g.iter().enumerate().map(|(i, x)| x.get("id").and_then(Value::as_str).map_or_else(|| format!("#{i}"), str::to_string)).collect())
                                        .unwrap_or_default();
                                    self.state.guilds = self.guild_ids.len() as u32;
                                    self.state.since_ms = Some(now_ms());
                                    self.emit(GatewayStatus::Online);
                                }
                                "RESUMED" => self.emit(GatewayStatus::Online),
                                // Un ensemble plutôt qu'un compteur : un serveur déjà annoncé dans READY n'est pas compté deux fois.
                                "GUILD_CREATE" | "GUILD_DELETE" => {
                                    if let Some(gid) = d.get("id").and_then(Value::as_str) {
                                        let changed = if t == "GUILD_CREATE" {
                                            self.guild_ids.insert(gid.to_string())
                                        } else {
                                            d.get("unavailable").and_then(Value::as_bool) != Some(true) && self.guild_ids.remove(gid)
                                        };
                                        if changed {
                                            self.state.guilds = self.guild_ids.len() as u32;
                                            self.emit(GatewayStatus::Online);
                                        }
                                    }
                                }
                                _ => {}
                            }
                            if !t.is_empty() {
                                self.handler.on_dispatch(t, &d);
                            }
                        }
                        Some(1) => send!(json!({ "op": 1, "d": self.seq })),
                        Some(7) => return Outcome::Reconnect { resume: true, delay: Some(Duration::ZERO) },
                        Some(9) => {
                            // Session invalide : reprise si Fluxer l'autorise (d = true), sinon nouvelle session.
                            let resumable = d.as_bool() == Some(true);
                            return Outcome::Reconnect { resume: resumable, delay: Some(Duration::from_millis(1_000 + (jitter() * 4_000.0) as u64)) };
                        }
                        Some(11) => acked = true,
                        _ => {}
                    }
                }
                _ = tick(&mut hb) => {
                    if !acked {
                        // Pas d'accusé depuis le dernier battement : connexion morte, on la reprend.
                        let _ = write.send(Message::Close(Some(CloseFrame { code: CloseCode::from(RECONNECT_CLOSE), reason: "zombie".into() }))).await;
                        return Outcome::Reconnect { resume: true, delay: Some(Duration::ZERO) };
                    }
                    acked = false;
                    send!(json!({ "op": 1, "d": self.seq }));
                }
                cmd = self.rx.recv() => match cmd {
                    None | Some(Command::Stop) => {
                        // Fermeture normale : Fluxer passe le bot hors ligne tout de suite.
                        let _ = write.send(Message::Close(Some(CloseFrame { code: CloseCode::Normal, reason: "stop".into() }))).await;
                        return Outcome::Stop;
                    }
                    Some(Command::Presence { status, text }) => {
                        self.cfg.status = status;
                        self.cfg.text = text;
                        if self.session.is_some() {
                            send!(json!({ "op": 3, "d": presence(&self.cfg) }));
                        }
                    }
                    Some(Command::Events(ev)) => {
                        let same = ev.len() == self.cfg.events.len() && ev.iter().all(|e| self.cfg.events.contains(e));
                        self.cfg.events = ev;
                        if !same {
                            // Les événements ignorés se choisissent à l'identification : nouvelle session.
                            let _ = write.send(Message::Close(Some(CloseFrame { code: CloseCode::from(RECONNECT_CLOSE), reason: "events".into() }))).await;
                            return Outcome::Reconnect { resume: false, delay: Some(Duration::ZERO) };
                        }
                    }
                }
            }
        }
    }

    /// Attend avant la prochaine tentative ; renvoie false si l'arrêt est demandé entre-temps.
    async fn wait(&mut self, delay: Duration) -> bool {
        let deadline = Instant::now() + delay;
        loop {
            tokio::select! {
                _ = tokio::time::sleep_until(deadline) => return true,
                cmd = self.rx.recv() => match cmd {
                    None | Some(Command::Stop) => return false,
                    Some(Command::Presence { status, text }) => { self.cfg.status = status; self.cfg.text = text; }
                    Some(Command::Events(ev)) => self.cfg.events = ev,
                }
            }
        }
    }
}

async fn run(cfg: GatewayConfig, handler: Arc<dyn GatewayHandler>, rx: mpsc::UnboundedReceiver<Command>) {
    let mut r = Runner { cfg, handler, rx, session: None, seq: None, state: GatewayState::default(), guild_ids: Default::default() };
    let mut failures = 0usize;
    loop {
        r.emit(if failures == 0 { GatewayStatus::Connecting } else { GatewayStatus::Reconnecting });
        let url = r.session.as_ref().and_then(|s| s.resume_url.clone()).unwrap_or_else(|| r.cfg.url.clone());
        let mut delay = None;
        match connect(&url, &r.cfg).await {
            Err(e) => {
                r.state.error = Some(e);
                // L'URL de reprise ne répond pas : la prochaine tentative repart de l'URL principale.
                if let Some(s) = &mut r.session {
                    s.resume_url = None;
                }
            }
            Ok(ws) => match r.drive(ws).await {
                Outcome::Stop => {
                    r.session = None;
                    r.state = GatewayState::default();
                    r.emit(GatewayStatus::Offline);
                    return;
                }
                Outcome::Fatal(code, reason) => {
                    r.state.close_code = Some(code);
                    r.state.error = Some(if reason.is_empty() { format!("fermé par Fluxer ({code})") } else { reason });
                    r.state.status = GatewayStatus::Error;
                    r.handler.on_state(&r.state);
                    return;
                }
                Outcome::Reconnect { resume, delay: d } => {
                    if !resume {
                        r.session = None;
                        r.seq = None;
                    }
                    if r.state.status == GatewayStatus::Online {
                        failures = 0;
                    }
                    delay = d;
                }
            },
        }
        failures += 1;
        let wait = delay.unwrap_or_else(|| Duration::from_secs(BACKOFF_SECS[(failures - 1).min(BACKOFF_SECS.len() - 1)]).mul_f64(0.8 + jitter() * 0.4));
        if !r.wait(wait).await {
            r.state = GatewayState::default();
            r.emit(GatewayStatus::Offline);
            return;
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::sync::Mutex;
    use tokio::net::TcpListener;
    use tokio::time::sleep;

    #[derive(Default)]
    struct Recorder {
        states: Mutex<Vec<GatewayStatus>>,
        last: Mutex<GatewayState>,
        events: Mutex<Vec<(String, Value)>>,
    }

    impl GatewayHandler for Recorder {
        fn on_state(&self, s: &GatewayState) {
            self.states.lock().unwrap().push(s.status);
            *self.last.lock().unwrap() = s.clone();
        }
        fn on_dispatch(&self, t: &str, d: &Value) {
            self.events.lock().unwrap().push((t.to_string(), d.clone()));
        }
    }

    async fn next_json(ws: &mut WebSocketStream<tokio::net::TcpStream>) -> Value {
        loop {
            match ws.next().await.unwrap().unwrap() {
                Message::Text(t) => return serde_json::from_str(t.as_str()).unwrap(),
                _ => continue,
            }
        }
    }

    async fn send(ws: &mut WebSocketStream<tokio::net::TcpStream>, v: Value) {
        ws.send(Message::text(v.to_string())).await.unwrap();
    }

    fn cfg(url: String) -> GatewayConfig {
        GatewayConfig {
            token: "tok".into(),
            url,
            status: "online".into(),
            text: String::new(),
            os: "Linux".into(),
            app_name: "FluxerHooks".into(),
            mobile: false,
            events: vec!["MESSAGE_REACTION_ADD".into()],
        }
    }

    async fn wait_for(rec: &Recorder, f: impl Fn(&Recorder) -> bool) {
        for _ in 0..200 {
            if f(rec) {
                return;
            }
            sleep(Duration::from_millis(20)).await;
        }
        panic!("état attendu non atteint : {:?}", rec.states.lock().unwrap());
    }

    #[test]
    fn connection_url_always_has_a_path() {
        assert_eq!(with_query("wss://gateway.fluxer.app"), "wss://gateway.fluxer.app/?v=1&encoding=json");
        assert_eq!(with_query("wss://gw.example/ws?x=1"), "wss://gw.example/ws?x=1&v=1&encoding=json");
    }

    #[tokio::test]
    async fn identify_dispatch_resume_and_fatal_stop() {
        let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
        let url = format!("ws://{}", listener.local_addr().unwrap());
        let server = tokio::spawn(async move {
            // 1re connexion : hello → identify → READY → événement, puis coupure « retry ».
            let (tcp, _) = listener.accept().await.unwrap();
            let mut ws = tokio_tungstenite::accept_async(tcp).await.unwrap();
            send(&mut ws, json!({ "op": 10, "d": { "heartbeat_interval": 60_000 } })).await;
            let id = next_json(&mut ws).await;
            assert_eq!(id["op"], 2);
            assert_eq!(id["d"]["token"], "tok");
            let ignored = id["d"]["ignored_events"].as_array().unwrap();
            assert!(!ignored.contains(&json!("MESSAGE_REACTION_ADD")), "événement demandé non ignoré");
            assert!(ignored.contains(&json!("MESSAGE_CREATE")));
            send(&mut ws, json!({ "op": 0, "s": 1, "t": "READY", "d": { "session_id": "sess", "user": { "id": "42", "username": "bot" }, "guilds": [{}, {}] } })).await;
            send(&mut ws, json!({ "op": 0, "s": 2, "t": "MESSAGE_REACTION_ADD", "d": { "message_id": "m" } })).await;
            ws.close(Some(CloseFrame { code: CloseCode::from(4000), reason: "retry".into() })).await.unwrap();

            // 2e connexion : reprise de la session, puis token refusé (4004) → arrêt définitif.
            let (tcp, _) = listener.accept().await.unwrap();
            let mut ws = tokio_tungstenite::accept_async(tcp).await.unwrap();
            send(&mut ws, json!({ "op": 10, "d": { "heartbeat_interval": 60_000 } })).await;
            let resume = next_json(&mut ws).await;
            assert_eq!(resume["op"], 6);
            assert_eq!(resume["d"]["session_id"], "sess");
            assert_eq!(resume["d"]["seq"], 2);
            ws.close(Some(CloseFrame { code: CloseCode::from(4004), reason: "Authentication failed".into() })).await.unwrap();
        });

        let rec = Arc::new(Recorder::default());
        let handle = spawn(cfg(url), rec.clone());
        wait_for(&rec, |r| r.last.lock().unwrap().close_code == Some(4004)).await;
        server.await.unwrap();

        let events = rec.events.lock().unwrap();
        assert!(events.iter().any(|(t, d)| t == "MESSAGE_REACTION_ADD" && d["message_id"] == "m"));
        let states = rec.states.lock().unwrap().clone();
        assert!(states.contains(&GatewayStatus::Online));
        assert!(states.contains(&GatewayStatus::Reconnecting));
        assert_eq!(states.last(), Some(&GatewayStatus::Error));
        assert_eq!(rec.last.lock().unwrap().guilds, 2);
        assert_eq!(rec.last.lock().unwrap().user_id, "42");
        drop(events);
        // Code fatal : la tâche s'arrête d'elle-même, sans nouvelle tentative.
        for _ in 0..100 {
            if handle.is_finished() {
                break;
            }
            sleep(Duration::from_millis(10)).await;
        }
        assert!(handle.is_finished());
    }

    #[tokio::test]
    async fn zombie_connection_is_resumed() {
        let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
        let url = format!("ws://{}", listener.local_addr().unwrap());
        let server = tokio::spawn(async move {
            let (tcp, _) = listener.accept().await.unwrap();
            let mut ws = tokio_tungstenite::accept_async(tcp).await.unwrap();
            send(&mut ws, json!({ "op": 10, "d": { "heartbeat_interval": 1_000 } })).await;
            assert_eq!(next_json(&mut ws).await["op"], 2);
            send(&mut ws, json!({ "op": 0, "s": 5, "t": "READY", "d": { "session_id": "z", "user": { "id": "1", "username": "b" }, "guilds": [] } })).await;
            // Le serveur ne répond plus aux battements de cœur : le client doit se reconnecter et reprendre.
            loop {
                if next_json(&mut ws).await["op"] == 1 {
                    break;
                }
            }
            let (tcp, _) = listener.accept().await.unwrap();
            let mut ws = tokio_tungstenite::accept_async(tcp).await.unwrap();
            send(&mut ws, json!({ "op": 10, "d": { "heartbeat_interval": 60_000 } })).await;
            let resume = next_json(&mut ws).await;
            assert_eq!(resume["op"], 6);
            assert_eq!(resume["d"]["seq"], 5);
            send(&mut ws, json!({ "op": 0, "s": 6, "t": "RESUMED", "d": {} })).await;
            // Garde la connexion ouverte jusqu'à l'arrêt demandé par le client.
            while let Some(Ok(m)) = ws.next().await {
                if let Message::Close(f) = m {
                    return f.map(|f| u16::from(f.code));
                }
            }
            None
        });

        let rec = Arc::new(Recorder::default());
        let handle = spawn(cfg(url), rec.clone());
        wait_for(&rec, |r| r.states.lock().unwrap().iter().filter(|s| **s == GatewayStatus::Online).count() >= 2).await;
        handle.stop().await;
        assert_eq!(server.await.unwrap(), Some(1000), "arrêt : fermeture normale");
        assert_eq!(rec.states.lock().unwrap().last(), Some(&GatewayStatus::Offline));
    }
}
