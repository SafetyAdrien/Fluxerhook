//! Réseau local des appareils liés : client HTTP, serveur local (hyper), adresses de l'appareil,
//! et recherche d'un appareil lié sur le Wi-Fi. Le contenu est chiffré par [`super::engine`] ;
//! ce module ne fait que transporter.

use std::collections::HashMap;
use std::convert::Infallible;
use std::net::{IpAddr, SocketAddr};
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};

use bytes::Bytes;
use futures_util::future::join_all;
use http_body_util::{BodyExt, Full, Limited};
use hyper::body::Incoming;
use hyper::server::conn::http1;
use hyper::service::service_fn;
use hyper::{Request, Response};
use hyper_util::rt::TokioIo;
use serde_json::Value;
use tokio::net::TcpListener;
use tokio::sync::Semaphore;
use tokio::task::JoinHandle;

use super::config::LINK_PORT;
use super::engine::{LanFuture, LanTransport, Link, SyncCore, is_lan_addr};
use super::live::{LIVE_PATH, LiveHub};
use crate::error::{CoreError, Result};
use crate::net::http_tls;

/// Taille maximale d'une requête ou d'une réponse (backups volumineux compris).
pub const MAX_BODY: usize = 64 * 1024 * 1024;
/// Connexions traitées en même temps par le serveur local : un appareil du réseau ne peut pas l'épuiser.
const MAX_CONNECTIONS: usize = 32;
/// Connexions en direct (WebSocket) ouvertes en même temps, authentifiées ou non.
const MAX_LIVE: usize = 8;
/// Corps de requête lus en même temps : la mémoire reste bornée (MAX_BODY chacun).
const MAX_BODIES: usize = 4;

/// Places du serveur : connexions en direct et corps de requête en cours de lecture.
#[derive(Clone)]
struct Slots {
    live: Arc<Semaphore>,
    bodies: Arc<Semaphore>,
}
const SCAN_BATCH: usize = 48;
const SCAN_EVERY: Duration = Duration::from_secs(120);

/* ---------- Client ---------- */

/// Requêtes HTTP vers un appareil lié : adresses privées seulement, sans proxy.
#[derive(Debug, Clone)]
pub struct LanClient {
    http: reqwest::Client,
}

impl LanClient {
    pub fn new() -> Result<Self> {
        let http = reqwest::Client::builder().no_proxy().connect_timeout(Duration::from_secs(3)).tls_backend_preconfigured(http_tls()).build()?;
        Ok(Self { http })
    }

    async fn call(&self, method: reqwest::Method, url: &str, body: Option<&str>, timeout_ms: u64) -> (u16, String) {
        let origin = url::Url::parse(url).ok().map(|u| u.origin().ascii_serialization());
        if !origin.as_deref().is_some_and(is_lan_addr) {
            return (0, String::new());
        }
        let mut r = self.http.request(method, url).timeout(Duration::from_millis(timeout_ms));
        if let Some(b) = body {
            r = r.header("content-type", "application/json").body(b.to_string());
        }
        let Ok(mut res) = r.send().await else { return (0, String::new()) };
        let status = res.status().as_u16();
        let mut buf = Vec::new();
        while let Ok(Some(chunk)) = res.chunk().await {
            if buf.len() + chunk.len() > MAX_BODY {
                return (0, String::new());
            }
            buf.extend_from_slice(&chunk);
        }
        (status, String::from_utf8_lossy(&buf).into_owned())
    }
}

impl LanTransport for LanClient {
    fn post<'a>(&'a self, url: &'a str, body: &'a str, timeout_ms: u64) -> LanFuture<'a> {
        Box::pin(self.call(reqwest::Method::POST, url, Some(body), timeout_ms))
    }

    fn get<'a>(&'a self, url: &'a str, timeout_ms: u64) -> LanFuture<'a> {
        Box::pin(self.call(reqwest::Method::GET, url, None, timeout_ms))
    }
}

/* ---------- Serveur local ---------- */

/// Serveur de liaison (bureau). S'arrête quand il est abandonné.
#[derive(Debug)]
pub struct LinkServer {
    pub port: u16,
    task: JoinHandle<()>,
}

impl Drop for LinkServer {
    fn drop(&mut self) {
        self.task.abort();
    }
}

fn response(status: u16, body: String) -> Response<Full<Bytes>> {
    let mut r = Response::new(Full::new(Bytes::from(body)));
    *r.status_mut() = hyper::StatusCode::from_u16(status).unwrap_or(hyper::StatusCode::INTERNAL_SERVER_ERROR);
    r.headers_mut().insert("content-type", hyper::header::HeaderValue::from_static("application/json"));
    r.headers_mut().insert("cache-control", hyper::header::HeaderValue::from_static("no-store"));
    r
}

/// Passage en WebSocket (`/fluxerhooks/live`) : réponse 101, puis la connexion est confiée au hub.
fn upgrade(hub: Arc<LiveHub>, req: Request<Incoming>, slot: tokio::sync::OwnedSemaphorePermit) -> Response<Full<Bytes>> {
    use tokio_tungstenite::tungstenite::handshake::derive_accept_key;
    use tokio_tungstenite::tungstenite::protocol::Role;
    let header = |k: &str| req.headers().get(k).and_then(|v| v.to_str().ok()).unwrap_or_default().to_ascii_lowercase();
    let Some(key) = req.headers().get("sec-websocket-key").map(|k| derive_accept_key(k.as_bytes())) else {
        return response(400, r#"{"error":"not_websocket"}"#.into());
    };
    if header("upgrade") != "websocket" || !header("connection").contains("upgrade") {
        return response(400, r#"{"error":"not_websocket"}"#.into());
    }
    tokio::spawn(async move {
        if let Ok(io) = hyper::upgrade::on(req).await {
            let ws = tokio_tungstenite::WebSocketStream::from_raw_socket(TokioIo::new(io), Role::Server, None).await;
            hub.run(ws, None).await;
        }
        // la place se libère à la fermeture de la connexion en direct
        drop(slot);
    });
    let mut r = Response::new(Full::new(Bytes::new()));
    *r.status_mut() = hyper::StatusCode::SWITCHING_PROTOCOLS;
    let h = r.headers_mut();
    h.insert("upgrade", hyper::header::HeaderValue::from_static("websocket"));
    h.insert("connection", hyper::header::HeaderValue::from_static("Upgrade"));
    if let Ok(v) = hyper::header::HeaderValue::from_str(&key) {
        h.insert("sec-websocket-accept", v);
    }
    r
}

async fn handle(core: Arc<SyncCore>, live: Option<Arc<LiveHub>>, slots: Slots, req: Request<Incoming>) -> std::result::Result<Response<Full<Bytes>>, Infallible> {
    let method = req.method().as_str().to_string();
    let path = req.uri().path_and_query().map(|p| p.as_str().to_string()).unwrap_or_default();
    if !path.starts_with("/fluxerhooks/") {
        return Ok(response(404, r#"{"error":"not_found"}"#.into()));
    }
    if path.starts_with(LIVE_PATH) {
        return Ok(match live {
            Some(hub) => match slots.live.clone().try_acquire_owned() {
                Ok(slot) => upgrade(hub, req, slot),
                Err(_) => response(503, r#"{"error":"busy"}"#.into()),
            },
            None => response(404, r#"{"error":"not_found"}"#.into()),
        });
    }
    let Ok(_reading) = slots.bodies.clone().acquire_owned().await else {
        return Ok(response(503, r#"{"error":"busy"}"#.into()));
    };
    let body = match Limited::new(req.into_body(), MAX_BODY).collect().await {
        Ok(c) => c.to_bytes(),
        Err(_) => return Ok(response(413, r#"{"error":"too_large"}"#.into())),
    };
    let r = core.handle_http(&method, &path, &String::from_utf8_lossy(&body)).await;
    Ok(response(r.status, r.body))
}

impl LinkServer {
    /// Écoute sur le premier port libre de `ports` (toutes les interfaces). `0` : port choisi par le système.
    /// `live` : connexions en direct acceptées sur `/fluxerhooks/live`.
    pub async fn start(core: Arc<SyncCore>, live: Option<Arc<LiveHub>>, ports: &[u16], bind_ip: IpAddr) -> Result<Self> {
        let mut listener = None;
        for &p in ports {
            if let Ok(l) = TcpListener::bind(SocketAddr::new(bind_ip, p)).await {
                listener = Some(l);
                break;
            }
        }
        let listener = listener.ok_or_else(|| CoreError::Network("aucun port libre pour la liaison".into()))?;
        let port = listener.local_addr()?.port();
        let slots = Arc::new(Semaphore::new(MAX_CONNECTIONS));
        let shared = Slots { live: Arc::new(Semaphore::new(MAX_LIVE)), bodies: Arc::new(Semaphore::new(MAX_BODIES)) };
        let task = tokio::spawn(async move {
            loop {
                let tcp = match listener.accept().await {
                    Ok((tcp, _)) => tcp,
                    // erreur durable (trop de fichiers ouverts…) : on souffle au lieu de tourner à vide
                    Err(_) => {
                        tokio::time::sleep(Duration::from_millis(250)).await;
                        continue;
                    }
                };
                let Ok(permit) = slots.clone().try_acquire_owned() else { continue };
                let core = core.clone();
                let live = live.clone();
                let shared = shared.clone();
                tokio::spawn(async move {
                    let svc = service_fn(move |req| handle(core.clone(), live.clone(), shared.clone(), req));
                    let conn = http1::Builder::new().serve_connection(TokioIo::new(tcp), svc).with_upgrades();
                    let _ = tokio::time::timeout(Duration::from_secs(120), conn).await;
                    drop(permit);
                });
            }
        });
        Ok(Self { port, task })
    }
}

/* ---------- Adresses et recherche ---------- */

/// Adresses IPv4 de cet appareil sur le réseau local (hors boucle locale, conteneurs et VPN).
pub fn local_addresses() -> Vec<std::net::Ipv4Addr> {
    const SKIP: [&str; 9] = ["lo", "docker", "br-", "veth", "virbr", "tun", "tap", "zt", "tailscale"];
    if_addrs::get_if_addrs()
        .unwrap_or_default()
        .into_iter()
        .filter(|i| !SKIP.iter().any(|p| i.name.starts_with(p)))
        .filter_map(|i| match i.ip() {
            IpAddr::V4(v4) if !v4.is_loopback() && !v4.is_unspecified() => Some(v4),
            _ => None,
        })
        .collect()
}

/// Adresses du serveur local à mettre dans un code de liaison.
pub fn server_addresses(port: u16) -> Vec<String> {
    local_addresses().into_iter().map(|ip| format!("http://{ip}:{port}")).collect()
}

/// Retrouve un appareil lié sur le réseau : dernières adresses connues, sinon le sous-réseau
/// (au plus une recherche complète toutes les 2 minutes par appareil).
#[derive(Debug, Default)]
pub struct Locator {
    last_scan: Mutex<HashMap<String, Instant>>,
}

impl Locator {
    async fn hello(lan: &dyn LanTransport, addr: &str, peer: &str, timeout_ms: u64) -> bool {
        let (status, body) = lan.get(&format!("{addr}/fluxerhooks/hello"), timeout_ms).await;
        status == 200 && serde_json::from_str::<Value>(&body).ok().and_then(|v| v.get("d").and_then(Value::as_str).map(|d| d == peer)).unwrap_or(false)
    }

    pub async fn locate(&self, lan: &dyn LanTransport, link: &Link) -> Option<String> {
        for a in &link.addrs {
            if Self::hello(lan, a, &link.peer_id, 2_500).await {
                return Some(a.clone());
            }
        }
        {
            let mut scans = self.last_scan.lock().unwrap_or_else(|e| e.into_inner());
            if scans.get(&link.peer_id).is_some_and(|t| t.elapsed() < SCAN_EVERY) {
                return None;
            }
            scans.insert(link.peer_id.clone(), Instant::now());
        }
        for ip in local_addresses() {
            let [a, b, c, me] = ip.octets();
            let hosts: Vec<String> = (1..=254u8).filter(|h| *h != me).map(|h| format!("http://{a}.{b}.{c}.{h}:{LINK_PORT}")).collect();
            for batch in hosts.chunks(SCAN_BATCH) {
                let found = join_all(batch.iter().map(|h| async move { Self::hello(lan, h, &link.peer_id, 900).await.then(|| h.clone()) })).await;
                if let Some(hit) = found.into_iter().flatten().next() {
                    return Some(hit);
                }
            }
        }
        None
    }
}
