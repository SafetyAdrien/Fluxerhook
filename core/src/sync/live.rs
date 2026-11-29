//! Connexion en direct (WebSocket) entre appareils liés : à l'ouverture, chacun envoie l'index de
//! ses données et reçoit ce qui est plus récent chez l'autre ; ensuite, chaque modification locale
//! part dans l'instant. Tout est chiffré avec la clé de la liaison (protocole v1 : messages
//! `{ d, t, c }`, usage `live:<t>`).
//!
//! Corrige l'ancienne app : une connexion entrante n'est associée à un appareil lié — et ne remplace
//! sa connexion actuelle — qu'**après** avoir déchiffré son `hello`, qui ne peut pas être rejoué.
//! Avant, un simple `hello` portant l'identifiant d'un appareil coupait sa vraie connexion.

use std::collections::HashMap;
use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::{Arc, Mutex};
use std::time::Duration;

use futures_util::{SinkExt, StreamExt};
use serde_json::{Map, Value, json};
use tokio::io::{AsyncRead, AsyncWrite};
use tokio::sync::{Notify, mpsc};
use tokio::time::timeout;
use tokio_tungstenite::WebSocketStream;
use tokio_tungstenite::tungstenite::Message;

use super::config::is_synced_key;
use super::engine::{Index, IndexEntry, LanTransport, Link, LinkStatus, SyncCore, WireEntry, is_lan_addr, newer};
use super::transport::Locator;
use crate::crypto::link::{LinkKey, open, seal};
use crate::error::{CoreError, Result};
use crate::ids::now_ms;
use crate::storage::ChangeOrigin;

pub const LIVE_PATH: &str = "/fluxerhooks/live";
/// Délai pour s'authentifier (premier message) sur une connexion entrante.
const AUTH_DEADLINE: Duration = Duration::from_secs(10);
/// Sans aucun message pendant ce temps, la connexion est considérée comme coupée.
const SILENCE: Duration = Duration::from_secs(45);
pub const PING_EVERY: Duration = Duration::from_secs(15);
/// Regroupement des modifications locales rapprochées avant envoi.
const DEBOUNCE: Duration = Duration::from_millis(120);

struct Conn {
    id: u64,
    link: Link,
    key: LinkKey,
    tx: mpsc::UnboundedSender<String>,
    /// Signal d'arrêt de la tâche de la connexion.
    stop: Arc<Notify>,
    peer_idx: Index,
    ready: bool,
}

impl Drop for Conn {
    fn drop(&mut self) {
        self.stop.notify_one();
    }
}

/// Connexions en direct de cet appareil.
pub struct LiveHub {
    core: Arc<SyncCore>,
    conns: Mutex<HashMap<String, Conn>>,
    next_id: AtomicU64,
}

impl LiveHub {
    pub fn new(core: Arc<SyncCore>) -> Arc<Self> {
        Arc::new(Self { core, conns: Mutex::new(HashMap::new()), next_id: AtomicU64::new(1) })
    }

    fn conns(&self) -> std::sync::MutexGuard<'_, HashMap<String, Conn>> {
        self.conns.lock().unwrap_or_else(|e| e.into_inner())
    }

    pub fn is_live(&self, peer: &str) -> bool {
        self.conns().get(peer).is_some_and(|c| c.ready)
    }

    pub fn connected_peers(&self) -> Vec<String> {
        self.conns().keys().cloned().collect()
    }

    /// Ferme toutes les connexions (téléphone en arrière-plan, compte changé).
    pub fn close_all(&self) {
        self.conns().clear();
    }

    /// Ferme la connexion d'un appareil (liaison supprimée).
    pub fn close(&self, peer: &str) {
        self.conns().remove(peer);
    }

    fn frame(&self, key: &LinkKey, link: &Link, t: &str, mut payload: Map<String, Value>) -> Result<String> {
        payload.insert("a".into(), link.account_id.clone().into());
        payload.insert("ts".into(), now_ms().into());
        let c = seal(key, &Value::Object(payload), &format!("live:{t}"))?;
        Ok(json!({ "d": self.core.device_id(), "t": t, "c": c }).to_string())
    }

    fn send(&self, peer: &str, t: &str, payload: Map<String, Value>) {
        let conns = self.conns();
        let Some(c) = conns.get(peer) else { return };
        if let Ok(f) = self.frame(&c.key, &c.link, t, payload) {
            let _ = c.tx.send(f);
        }
    }

    async fn hello_payload(&self) -> Result<Map<String, Value>> {
        let (idx, _) = self.core.index_snapshot().await?;
        let mut p = Map::new();
        p.insert("idx".into(), serde_json::to_value(idx)?);
        p.insert("s".into(), json!(self.core.session_id()));
        Ok(p)
    }

    /// Envoie à l'appareil tout ce qui est plus récent ici que ce qu'il a.
    async fn send_newer(&self, peer: &str) -> Result<()> {
        let (idx, values) = self.core.index_snapshot().await?;
        let out: Vec<WireEntry> = {
            let mut conns = self.conns();
            let Some(c) = conns.get_mut(peer).filter(|c| c.ready) else { return Ok(()) };
            let mut out = Vec::new();
            for (k, e) in &idx {
                if newer(Some(e), c.peer_idx.get(k)) {
                    out.push(WireEntry { key: k.clone(), h: e.h.clone(), t: e.t, del: e.del, value: if e.del { None } else { values.get(k).cloned() } });
                    c.peer_idx.insert(k.clone(), e.clone());
                }
            }
            out
        };
        if !out.is_empty() {
            let mut p = Map::new();
            p.insert("entries".into(), serde_json::to_value(out)?);
            self.send(peer, "entries", p);
        }
        let now = now_ms() as i64;
        self.core.patch_link(peer, |l| l.last_sync = Some(now))?;
        self.core.set_status(peer, LinkStatus::Live);
        Ok(())
    }

    /// Envoie les modifications locales à tous les appareils connectés.
    pub async fn push_all(&self) {
        let peers: Vec<String> = self.conns().iter().filter(|(_, c)| c.ready).map(|(p, _)| p.clone()).collect();
        for p in peers {
            let _ = self.send_newer(&p).await;
        }
    }

    /// Battement de cœur : à appeler toutes les [`PING_EVERY`].
    pub fn ping_all(&self) {
        let peers: Vec<String> = self.conns().iter().filter(|(_, c)| c.ready).map(|(p, _)| p.clone()).collect();
        for p in peers {
            self.send(&p, "ping", Map::new());
        }
    }

    /// Enregistre la connexion d'un appareil (remplace la précédente, qui se ferme).
    /// La connexion précédente du même appareil est fermée (son `Conn` libéré la prévient).
    fn attach(&self, link: Link, key: LinkKey, tx: mpsc::UnboundedSender<String>, stop: Arc<Notify>) -> u64 {
        let id = self.next_id.fetch_add(1, Ordering::Relaxed);
        self.conns().insert(link.peer_id.clone(), Conn { id, link, key, tx, stop, peer_idx: Index::new(), ready: false });
        id
    }

    fn detach(&self, peer: &str, id: u64) {
        let mut conns = self.conns();
        if conns.get(peer).is_some_and(|c| c.id == id) {
            conns.remove(peer);
            drop(conns);
            if self.core.status_of(peer) == LinkStatus::Live {
                self.core.set_status(peer, LinkStatus::Idle);
            }
        }
    }

    /// Ouvre la connexion vers un appareil lié qui héberge (`addr` : `http://ip:port`).
    pub async fn connect(self: &Arc<Self>, link: Link, addr: &str) -> Result<()> {
        if !is_lan_addr(addr) {
            return Err(CoreError::BlockedAddress(addr.to_string()));
        }
        let url = format!("{}{LIVE_PATH}", addr.replacen("http://", "ws://", 1));
        let (ws, _) = timeout(Duration::from_secs(5), tokio_tungstenite::connect_async(url))
            .await
            .map_err(|_| CoreError::Timeout)?
            .map_err(|e| CoreError::Network(e.to_string()))?;
        let hub = self.clone();
        tokio::spawn(async move { hub.run(ws, Some(link)).await });
        Ok(())
    }

    /// Ouvre les connexions manquantes vers les appareils liés que cet appareil doit joindre.
    pub async fn maintain(self: &Arc<Self>, lan: &dyn LanTransport, locator: &Locator, can_host: bool) {
        let account = self.core.account();
        let Ok(links) = self.core.links() else { return };
        for link in links.into_iter().filter(|l| Some(&l.account_id) == account.as_ref()) {
            if self.conns().contains_key(&link.peer_id) || !self.core.initiates(&link, can_host) {
                continue;
            }
            match locator.locate(lan, &link).await {
                Some(addr) => {
                    if self.connect(link.clone(), &addr).await.is_err() {
                        self.core.set_status(&link.peer_id, LinkStatus::Offline);
                    }
                }
                None => self.core.set_status(&link.peer_id, LinkStatus::Offline),
            }
        }
    }

    /// Envoie aussitôt les modifications locales des données synchronisées (à lancer une fois).
    pub fn watch_local_changes(self: &Arc<Self>) -> tokio::task::JoinHandle<()> {
        let hub = self.clone();
        let mut rx = self.core.store().subscribe();
        tokio::spawn(async move {
            loop {
                match rx.recv().await {
                    Ok(ch) if ch.origin == ChangeOrigin::Local && ch.keys.iter().any(|k| is_synced_key(k)) => {
                        tokio::time::sleep(DEBOUNCE).await;
                        while rx.try_recv().is_ok() {}
                        hub.push_all().await;
                    }
                    Ok(_) => {}
                    Err(tokio::sync::broadcast::error::RecvError::Lagged(_)) => hub.push_all().await,
                    Err(tokio::sync::broadcast::error::RecvError::Closed) => return,
                }
            }
        })
    }

    /// Fait vivre une connexion (entrante si `link` est None) jusqu'à sa fermeture.
    pub async fn run<S>(self: Arc<Self>, ws: WebSocketStream<S>, link: Option<Link>)
    where
        S: AsyncRead + AsyncWrite + Unpin + Send + 'static,
    {
        let (mut sink, mut stream) = ws.split();
        let (tx, mut rx) = mpsc::unbounded_channel::<String>();
        let writer = tokio::spawn(async move {
            while let Some(t) = rx.recv().await {
                if sink.send(Message::text(t)).await.is_err() {
                    break;
                }
            }
            let _ = sink.close().await;
        });
        let incoming = link.is_none();
        let stop = Arc::new(Notify::new());
        let mut me: Option<(String, u64)> = None;
        if let Some(link) = link
            && let Ok(key) = link.link_key()
        {
            let peer = link.peer_id.clone();
            me = Some((peer.clone(), self.attach(link, key, tx.clone(), stop.clone())));
            if let Ok(p) = self.hello_payload().await {
                self.send(&peer, "hello", p);
            }
        }
        loop {
            let wait = if me.is_none() { AUTH_DEADLINE } else { SILENCE };
            let next = tokio::select! {
                r = timeout(wait, stream.next()) => r,
                _ = stop.notified() => break,
            };
            let text = match next {
                Ok(Some(Ok(Message::Text(t)))) => t.as_str().to_string(),
                Ok(Some(Ok(Message::Close(_)))) | Ok(None) | Ok(Some(Err(_))) | Err(_) => break,
                Ok(Some(Ok(_))) => continue,
            };
            if !self.on_message(&mut me, &tx, &stop, &text, incoming).await {
                break;
            }
            // Connexion remplacée par une plus récente du même appareil : on s'arrête.
            if let Some((peer, id)) = &me
                && !self.conns().get(peer).is_some_and(|c| c.id == *id)
            {
                break;
            }
        }
        if let Some((peer, id)) = me {
            self.detach(&peer, id);
        }
        drop(tx);
        let _ = writer.await;
    }

    /// Traite un message ; false : fermer la connexion.
    async fn on_message(&self, me: &mut Option<(String, u64)>, tx: &mpsc::UnboundedSender<String>, stop: &Arc<Notify>, text: &str, incoming: bool) -> bool {
        let Ok(m) = serde_json::from_str::<Value>(text) else { return true };
        let t = m.get("t").and_then(Value::as_str).unwrap_or_default().to_string();
        let sealed = m.get("c").and_then(Value::as_str).unwrap_or_default();

        let (peer, key, link) = match me {
            Some((peer, _)) => {
                let conns = self.conns();
                let Some(c) = conns.get(peer.as_str()) else { return false };
                (peer.clone(), c.key, c.link.clone())
            }
            None => {
                // Connexion entrante : rien n'est associé tant que le hello n'est pas déchiffré.
                if t != "hello" {
                    return false;
                }
                let d = m.get("d").and_then(Value::as_str).unwrap_or_default();
                let Some(link) = self.core.links().ok().and_then(|l| l.into_iter().find(|l| l.peer_id == d)) else { return false };
                let Ok(key) = link.link_key() else { return false };
                (link.peer_id.clone(), key, link)
            }
        };
        let Ok(p) = open::<Value>(&key, sealed, &format!("live:{t}")) else { return false };
        if !SyncCore::fresh(&p["ts"]) {
            return true;
        }
        let account = self.core.account();
        if account.as_deref() != Some(&link.account_id) || p.get("a").and_then(Value::as_str) != Some(&link.account_id) {
            self.core.set_status(&peer, LinkStatus::OtherAccount);
            return false;
        }
        if me.is_none() {
            if !self.core.first_time(sealed) {
                return false;
            }
            *me = Some((peer.clone(), self.attach(link.clone(), key, tx.clone(), stop.clone())));
        }

        match t.as_str() {
            "hello" => {
                let theirs: Index = p.get("idx").cloned().and_then(|v| serde_json::from_value(v).ok()).unwrap_or_default();
                if let Some(s) = p.get("s").and_then(Value::as_str).filter(|s| link.session_id.as_deref() != Some(*s)) {
                    let _ = self.core.patch_link(&peer, |l| l.session_id = Some(s.to_string()));
                }
                if incoming && let Ok(h) = self.hello_payload().await {
                    self.send(&peer, "hello", h);
                }
                if let Some(c) = self.conns().get_mut(&peer) {
                    c.peer_idx = theirs;
                    c.ready = true;
                }
                let _ = self.send_newer(&peer).await;
            }
            "entries" => {
                let entries: Vec<WireEntry> = p.get("entries").cloned().and_then(|v| serde_json::from_value(v).ok()).unwrap_or_default();
                if self.core.receive(&entries).await.is_ok() {
                    if let Some(c) = self.conns().get_mut(&peer) {
                        for e in &entries {
                            c.peer_idx.insert(e.key.clone(), IndexEntry { h: if e.del { String::new() } else { e.value.as_ref().map(super::model::hash_of).unwrap_or_default() }, t: e.t, del: e.del });
                        }
                    }
                    let now = now_ms() as i64;
                    let _ = self.core.patch_link(&peer, |l| l.last_sync = Some(now));
                    self.core.set_status(&peer, LinkStatus::Live);
                }
            }
            "ping" => self.send(&peer, "pong", Map::new()),
            _ => {}
        }
        true
    }
}
