//! Moteur de synchro entre appareils liés (protocole v1, compatible avec l'ancienne app).
//!
//! 1. **Liaison** : un appareil qui héberge (bureau) affiche un code (QR) contenant ses adresses
//!    locales et une clé à usage unique. L'autre le lit et s'annonce ; les deux vérifient qu'ils
//!    sont connectés au même compte Fluxer, puis échangent une clé de liaison permanente.
//! 2. **Synchro** : les deux appareils comparent l'index de leurs données (empreinte + date de
//!    modification de chaque entrée) ; pour chaque entrée, la plus récente gagne et seule elle circule.
//!    Tout est chiffré (AES-256-GCM) avec la clé de liaison.
//!
//! Corrige l'ancienne app :
//! - à la réception, une entrée n'est appliquée que si elle est **plus récente** que la donnée
//!   locale (l'index est d'abord remis à jour d'après les données actuelles) : deux modifications
//!   simultanées ne s'écrasent plus à l'envers ;
//! - un message déjà reçu (même chiffré) est refusé : pas de rejeu dans la fenêtre de 5 minutes.

use std::collections::{BTreeMap, HashMap, HashSet};
use std::future::Future;
use std::pin::Pin;
use std::sync::Mutex;

use serde::{Deserialize, Serialize};
use serde_json::{Map, Value, json};
use tokio::sync::broadcast;

use super::config::{WHOLE_KEYS, synced_keys};
use super::model::{entries_of, hash_of, storage_key_of, value_of};
use crate::crypto::link::{LinkKey, key_from_b64url, open, random_key, seal};
use crate::crypto::{from_b64url, to_b64url};
use crate::error::{CoreError, Result};
use crate::ids::now_ms;
use crate::storage::{ChangeOrigin, Store};

/// Fenêtre de validité d'un message (et d'un code de liaison).
pub const FRESH_MS: i64 = 5 * 60_000;
const CODE_PREFIX: &str = "FHLINK1.";

/// Clés internes (préfixe distinct : jamais synchronisées ni incluses dans les backups).
pub mod meta {
    pub const DEVICE: &str = "fluxerhooks-link:device";
    pub const LINKS: &str = "fluxerhooks-link:links";
    pub const INDEX: &str = "fluxerhooks-link:index";
}

fn is_false(b: &bool) -> bool {
    !*b
}

/// Appareil lié (même JSON que l'ancienne app).
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Link {
    pub peer_id: String,
    pub name: String,
    pub platform: String,
    pub account_id: String,
    /// Clé de liaison, base64 URL.
    pub key: String,
    /// Adresses connues (`http://ip:port`).
    pub addrs: Vec<String>,
    pub created_at: i64,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub last_sync: Option<i64>,
    /// Session Fluxer de l'appareil lié (id_hash), pour le reconnaître dans les sessions du compte.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub session_id: Option<String>,
}

impl Link {
    pub(crate) fn link_key(&self) -> Result<LinkKey> {
        key_from_b64url(&self.key)
    }

    /// Plateforme qui ne peut pas héberger : elle lance toujours la synchro.
    pub fn is_mobile(&self) -> bool {
        matches!(self.platform.as_str(), "android" | "ios" | "web")
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct IndexEntry {
    pub h: String,
    pub t: i64,
    #[serde(default, skip_serializing_if = "is_false")]
    pub del: bool,
}

pub type Index = BTreeMap<String, IndexEntry>;

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct WireEntry {
    pub key: String,
    pub h: String,
    pub t: i64,
    #[serde(default, skip_serializing_if = "is_false")]
    pub del: bool,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub value: Option<Value>,
}

impl WireEntry {
    fn index_entry(&self) -> IndexEntry {
        IndexEntry { h: if self.del { String::new() } else { self.h.clone() }, t: self.t, del: self.del }
    }
}

/// `a` est-elle plus récente que `b` ? (dernière modification, puis empreinte pour départager)
pub fn newer(a: Option<&IndexEntry>, b: Option<&IndexEntry>) -> bool {
    let Some(a) = a else { return false };
    let Some(b) = b else { return true };
    if a.h == b.h && a.del == b.del {
        return false;
    }
    if a.t != b.t {
        return a.t > b.t;
    }
    a.h > b.h
}

/// Données de départ choisies à la liaison.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum StartMode {
    /// Fusion : la plus récente gagne, entrée par entrée.
    Merge,
    /// Les données de cet appareil l'emportent.
    Mine,
    /// Celles de l'autre appareil l'emportent.
    Theirs,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum LinkStatus {
    Idle,
    Syncing,
    Ok { at: i64 },
    /// Connexion en direct ouverte : chaque modification part dans l'instant.
    Live,
    Offline,
    OtherAccount,
    Error(String),
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum LinkEvent {
    Paired(Link),
    Status { peer_id: String, status: LinkStatus },
    LinksChanged,
}

/// Cet appareil.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct DeviceInfo {
    pub name: String,
    /// `linux`, `android`… (le bureau de l'ancienne app envoie `linux`).
    pub platform: String,
}

struct Pairing {
    secret: LinkKey,
    expires_at: i64,
}

#[derive(Default)]
struct State {
    account: Option<String>,
    session_id: Option<String>,
    pairing: Option<Pairing>,
    /// Messages déjà reçus (texte chiffré → heure), oubliés après FRESH_MS.
    seen: HashMap<String, i64>,
    statuses: HashMap<String, LinkStatus>,
}

/// Réponse HTTP du serveur de liaison.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct HttpReply {
    pub status: u16,
    pub body: String,
}

fn reply(status: u16, body: Value) -> HttpReply {
    HttpReply { status, body: body.to_string() }
}

pub struct SyncCore {
    store: Store,
    device: String,
    info: DeviceInfo,
    state: Mutex<State>,
    /// Une opération de synchro à la fois (index, application), comme la file de l'ancienne app.
    ops: tokio::sync::Mutex<()>,
    events: broadcast::Sender<LinkEvent>,
}

impl SyncCore {
    pub fn new(store: Store, info: DeviceInfo) -> Result<Self> {
        let device = match store.get(meta::DEVICE)? {
            Some(d) if !d.is_empty() => d,
            _ => {
                let d = uuid_v4()?;
                store.apply(&[(meta::DEVICE.into(), Some(d.clone()))], ChangeOrigin::Remote)?;
                d
            }
        };
        let (events, _) = broadcast::channel(64);
        Ok(Self { store, device, info, state: Mutex::new(State::default()), ops: tokio::sync::Mutex::new(()), events })
    }

    fn st(&self) -> std::sync::MutexGuard<'_, State> {
        self.state.lock().unwrap_or_else(|e| e.into_inner())
    }

    pub fn device_id(&self) -> &str {
        &self.device
    }

    pub fn store(&self) -> &Store {
        &self.store
    }

    pub(crate) fn session_id(&self) -> Option<String> {
        self.st().session_id.clone()
    }

    /// Index à jour, sous le verrou des opérations (pour la connexion en direct).
    pub async fn index_snapshot(&self) -> Result<(Index, Map<String, Value>)> {
        let _op = self.ops.lock().await;
        self.build_index()
    }

    /// Applique des entrées reçues, sous le verrou des opérations.
    pub async fn receive(&self, entries: &[WireEntry]) -> Result<Vec<String>> {
        let _op = self.ops.lock().await;
        self.apply_remote(entries)
    }

    pub fn subscribe(&self) -> broadcast::Receiver<LinkEvent> {
        self.events.subscribe()
    }

    /// Compte Fluxer connecté sur cet appareil (None : aucun).
    pub fn set_account(&self, id: Option<String>) {
        self.st().account = id;
    }

    pub fn account(&self) -> Option<String> {
        self.st().account.clone()
    }

    pub fn set_session_id(&self, id: Option<String>) {
        self.st().session_id = id;
    }

    pub fn status_of(&self, peer: &str) -> LinkStatus {
        self.st().statuses.get(peer).cloned().unwrap_or(LinkStatus::Idle)
    }

    pub(crate) fn set_status(&self, peer: &str, status: LinkStatus) {
        self.st().statuses.insert(peer.to_string(), status.clone());
        let _ = self.events.send(LinkEvent::Status { peer_id: peer.to_string(), status });
    }

    /* ---------- Appareils liés ---------- */

    pub fn links(&self) -> Result<Vec<Link>> {
        Ok(self.store.get(meta::LINKS)?.and_then(|s| serde_json::from_str(&s).ok()).unwrap_or_default())
    }

    fn save_links(&self, list: &[Link]) -> Result<()> {
        self.store.apply(&[(meta::LINKS.into(), Some(serde_json::to_string(list)?))], ChangeOrigin::Remote)?;
        let _ = self.events.send(LinkEvent::LinksChanged);
        Ok(())
    }

    fn upsert_link(&self, link: Link) -> Result<()> {
        let mut list: Vec<Link> = self.links()?.into_iter().filter(|l| l.peer_id != link.peer_id).collect();
        list.push(link);
        self.save_links(&list)
    }

    pub(crate) fn patch_link(&self, peer: &str, f: impl FnOnce(&mut Link)) -> Result<()> {
        let mut list = self.links()?;
        if let Some(l) = list.iter_mut().find(|l| l.peer_id == peer) {
            f(l);
            self.save_links(&list)?;
        }
        Ok(())
    }

    pub fn remove_link(&self, peer: &str) -> Result<()> {
        let list: Vec<Link> = self.links()?.into_iter().filter(|l| l.peer_id != peer).collect();
        self.st().statuses.remove(peer);
        self.save_links(&list)
    }

    /// Appareils liés au compte actuel.
    pub fn linked_peers(&self) -> Result<Vec<String>> {
        let acct = self.account();
        Ok(self.links()?.into_iter().filter(|l| Some(&l.account_id) == acct.as_ref()).map(|l| l.peer_id).collect())
    }

    /* ---------- Index ---------- */

    fn read_index(&self) -> Result<Index> {
        Ok(self.store.get(meta::INDEX)?.and_then(|s| serde_json::from_str(&s).ok()).unwrap_or_default())
    }

    fn save_index(&self, idx: &Index) -> Result<()> {
        self.store.apply(&[(meta::INDEX.into(), Some(serde_json::to_string(idx)?))], ChangeOrigin::Remote)
    }

    fn read_local(&self) -> Result<HashMap<String, Option<String>>> {
        let keys: Vec<&str> = synced_keys().collect();
        Ok(self.store.multi_get(&keys)?.into_iter().collect())
    }

    /// Met l'index à jour d'après les données locales ; renvoie l'index et les valeurs actuelles.
    pub fn build_index(&self) -> Result<(Index, Map<String, Value>)> {
        let local = self.read_local()?;
        let times = self.store.edit_times()?;
        let now = now_ms() as i64;
        let mut idx = self.read_index()?;
        let mut values = Map::new();
        for sk in synced_keys() {
            let t = times.get(sk).copied().unwrap_or(now);
            for (ek, v) in entries_of(sk, local.get(sk).cloned().flatten().as_deref()) {
                let h = hash_of(&v);
                if idx.get(&ek).is_none_or(|e| e.del || e.h != h) {
                    idx.insert(ek.clone(), IndexEntry { h, t, del: false });
                }
                values.insert(ek, v);
            }
        }
        let stale: Vec<String> = idx.keys().filter(|k| !values.contains_key(*k)).cloned().collect();
        for ek in stale {
            let Some(sk) = storage_key_of(&ek) else {
                // Entrée d'une donnée qui n'est plus synchronisée.
                idx.remove(&ek);
                continue;
            };
            if idx[&ek].del || WHOLE_KEYS.iter().any(|(k, _)| *k == sk) || ek.ends_with("#order") || local.get(sk).cloned().flatten().is_none() {
                continue;
            }
            // Élément de liste supprimé ici (seulement si la liste existe sur cet appareil).
            idx.insert(ek, IndexEntry { h: String::new(), t: times.get(sk).copied().unwrap_or(now), del: true });
        }
        self.save_index(&idx)?;
        Ok((idx, values))
    }

    /// Ce que l'autre a de plus ancien (à envoyer) et ce qu'il a de plus récent (à demander).
    fn diff(idx: &Index, values: &Map<String, Value>, theirs: &Index) -> (Vec<WireEntry>, Vec<String>) {
        let keys: HashSet<&String> = idx.keys().chain(theirs.keys()).collect();
        let mut send = Vec::new();
        let mut want = Vec::new();
        for k in keys {
            if newer(idx.get(k), theirs.get(k)) {
                let e = &idx[k];
                send.push(WireEntry { key: k.clone(), h: e.h.clone(), t: e.t, del: e.del, value: if e.del { None } else { values.get(k).cloned() } });
            } else if newer(theirs.get(k), idx.get(k)) {
                want.push(k.clone());
            }
        }
        (send, want)
    }

    fn entries_for(idx: &Index, values: &Map<String, Value>, keys: &[String]) -> Vec<WireEntry> {
        keys.iter()
            .filter_map(|k| idx.get(k).map(|e| WireEntry { key: k.clone(), h: e.h.clone(), t: e.t, del: e.del, value: if e.del { None } else { values.get(k).cloned() } }))
            .collect()
    }

    /// Applique les entrées reçues **plus récentes** que les données locales. Renvoie les clés
    /// de stockage modifiées.
    pub fn apply_remote(&self, entries: &[WireEntry]) -> Result<Vec<String>> {
        if entries.is_empty() {
            return Ok(Vec::new());
        }
        let (mut idx, _) = self.build_index()?;
        let mut by_sk: BTreeMap<&'static str, Vec<&WireEntry>> = BTreeMap::new();
        for e in entries {
            let Some(sk) = storage_key_of(&e.key) else { continue };
            if (e.del || e.value.is_some()) && newer(Some(&e.index_entry()), idx.get(&e.key)) {
                by_sk.entry(sk).or_default().push(e);
            }
        }
        let local = self.read_local()?;
        let mut pairs = Vec::new();
        for (sk, list) in &by_sk {
            let raw = local.get(*sk).cloned().flatten();
            let mut cur = entries_of(sk, raw.as_deref());
            for e in list {
                match (&e.value, e.del) {
                    (_, true) => {
                        cur.shift_remove(&e.key);
                    }
                    (Some(v), false) => {
                        cur.insert(e.key.clone(), v.clone());
                    }
                    (None, false) => {}
                }
            }
            if let Some(next) = value_of(sk, &cur, raw.as_deref())
                && Some(&next) != raw.as_ref()
            {
                pairs.push((sk.to_string(), Some(next)));
            }
        }
        for list in by_sk.values() {
            for e in list {
                idx.insert(e.key.clone(), IndexEntry { h: if e.del { String::new() } else { e.value.as_ref().map(hash_of).unwrap_or_default() }, t: e.t, del: e.del });
            }
        }
        if !pairs.is_empty() {
            self.store.apply(&pairs, ChangeOrigin::Remote)?;
        }
        self.save_index(&idx)?;
        Ok(pairs.into_iter().map(|(k, _)| k).collect())
    }

    /// Données de départ à la liaison : on « vieillit » ou « rajeunit » l'index local.
    pub fn prepare_start(&self, mode: StartMode) -> Result<()> {
        let t = match mode {
            StartMode::Merge => return Ok(()),
            StartMode::Mine => now_ms() as i64,
            StartMode::Theirs => 0,
        };
        let (mut idx, _) = self.build_index()?;
        for e in idx.values_mut() {
            e.t = t;
        }
        self.save_index(&idx)
    }

    /* ---------- Côté serveur ---------- */

    /// Démarre une liaison et renvoie le code à afficher (QR), valable 5 minutes.
    /// `addrs` : adresses du serveur local (`http://ip:port`).
    pub fn start_pairing(&self, addrs: &[String]) -> Result<(String, i64)> {
        let account = self.account().ok_or(CoreError::Invalid("not_signed_in"))?;
        let secret = random_key()?;
        let expires_at = now_ms() as i64 + FRESH_MS;
        let payload = json!({ "v": 1, "h": addrs, "d": self.device, "n": self.info.name, "p": self.info.platform, "a": account, "k": to_b64url(&secret), "x": expires_at });
        self.st().pairing = Some(Pairing { secret, expires_at });
        Ok((format!("{CODE_PREFIX}{}", to_b64url(payload.to_string().as_bytes())), expires_at))
    }

    pub fn stop_pairing(&self) {
        self.st().pairing = None;
    }

    pub fn is_pairing(&self) -> bool {
        self.st().pairing.as_ref().is_some_and(|p| p.expires_at >= now_ms() as i64)
    }

    /// Refuse un message déjà reçu (rejeu) ; oublie ceux sortis de la fenêtre de validité.
    pub(crate) fn first_time(&self, sealed: &str) -> bool {
        let now = now_ms() as i64;
        let mut st = self.st();
        st.seen.retain(|_, at| now - *at <= FRESH_MS);
        st.seen.insert(sealed.to_string(), now).is_none()
    }

    pub(crate) fn fresh(ts: &Value) -> bool {
        ts.as_f64().is_some_and(|t| (now_ms() as f64 - t).abs() <= FRESH_MS as f64)
    }

    /// Traite une requête reçue par le serveur local.
    pub async fn handle_http(&self, method: &str, path: &str, body: &str) -> HttpReply {
        let path = path.split('?').next().unwrap_or_default();
        if path == "/fluxerhooks/hello" {
            return reply(200, json!({ "app": "fluxerhooks", "v": 1, "d": self.device }));
        }
        let Ok(body) = (if body.is_empty() { Ok(Value::Object(Map::new())) } else { serde_json::from_str::<Value>(body) }) else {
            return reply(400, json!({ "error": "bad_json" }));
        };
        let sealed = body.get("c").and_then(Value::as_str).unwrap_or_default().to_string();
        match (method, path) {
            ("POST", "/fluxerhooks/pair") => self.handle_pair(&sealed).await,
            ("POST", "/fluxerhooks/sync/index" | "/fluxerhooks/sync/push") => {
                let peer = body.get("d").and_then(Value::as_str).unwrap_or_default();
                // le détail de l'erreur reste sur cet appareil
                self.handle_sync(path, peer, &sealed).await.unwrap_or_else(|_| reply(500, json!({ "error": "internal" })))
            }
            _ => reply(404, json!({ "error": "not_found" })),
        }
    }

    async fn handle_pair(&self, sealed: &str) -> HttpReply {
        let secret = match &self.st().pairing {
            Some(p) if p.expires_at >= now_ms() as i64 => p.secret,
            _ => return reply(410, json!({ "error": "no_pairing" })),
        };
        let Ok(hi) = open::<Value>(&secret, sealed, "pair") else { return reply(403, json!({ "error": "bad_secret" })) };
        if !Self::fresh(&hi["ts"]) || !self.first_time(sealed) {
            return reply(403, json!({ "error": "stale" }));
        }
        let Some(account) = self.account().filter(|a| hi.get("a").and_then(Value::as_str) == Some(a)) else {
            return reply(409, json!({ "error": "other_account" }));
        };
        let Some(peer_id) = hi.get("d").and_then(Value::as_str).filter(|d| !d.is_empty() && *d != self.device) else {
            return reply(400, json!({ "error": "bad_device" }));
        };
        let Ok(key) = random_key() else { return reply(500, json!({ "error": "random" })) };
        let addrs = hi
            .get("h")
            .and_then(Value::as_array)
            .map(|a| a.iter().filter_map(Value::as_str).filter(|s| is_lan_addr(s)).take(4).map(str::to_string).collect())
            .unwrap_or_default();
        let link = Link {
            peer_id: peer_id.to_string(),
            name: hi.get("n").and_then(Value::as_str).filter(|n| !n.is_empty()).unwrap_or("Appareil").to_string(),
            platform: hi.get("p").and_then(Value::as_str).unwrap_or_default().to_string(),
            account_id: account.clone(),
            key: to_b64url(&key),
            addrs,
            created_at: now_ms() as i64,
            last_sync: None,
            session_id: hi.get("s").and_then(Value::as_str).map(str::to_string),
        };
        if self.upsert_link(link.clone()).is_err() {
            return reply(500, json!({ "error": "storage" }));
        }
        self.st().pairing = None;
        let _ = self.events.send(LinkEvent::Paired(link.clone()));
        let session = self.st().session_id.clone();
        let ok = json!({ "d": self.device, "n": self.info.name, "p": self.info.platform, "a": account, "s": session, "key": link.key, "ts": now_ms() });
        match seal(&secret, &ok, "pair-ok") {
            Ok(c) => reply(200, json!({ "c": c })),
            Err(_) => reply(500, json!({ "error": "crypto" })),
        }
    }

    async fn handle_sync(&self, path: &str, peer: &str, sealed: &str) -> Result<HttpReply> {
        let Some(link) = self.links()?.into_iter().find(|l| l.peer_id == peer) else { return Ok(reply(401, json!({ "error": "unknown_device" }))) };
        let key = link.link_key()?;
        let Ok(msg) = open::<Value>(&key, sealed, path) else { return Ok(reply(403, json!({ "error": "bad_key" }))) };
        if !Self::fresh(&msg["ts"]) || !self.first_time(sealed) {
            return Ok(reply(403, json!({ "error": "stale" })));
        }
        let account = self.account();
        if account.as_deref() != Some(&link.account_id) || msg.get("a").and_then(Value::as_str) != Some(&link.account_id) {
            return Ok(reply(409, json!({ "error": "other_account" })));
        }
        let _op = self.ops.lock().await;
        if path == "/fluxerhooks/sync/index" {
            // (le serveur ne fait aucun appel réseau sous le verrou)
            if let Some(s) = msg.get("s").and_then(Value::as_str).filter(|s| link.session_id.as_deref() != Some(*s)) {
                self.patch_link(&link.peer_id, |l| l.session_id = Some(s.to_string()))?;
            }
            let (idx, values) = self.build_index()?;
            let theirs: Index = msg.get("idx").cloned().and_then(|v| serde_json::from_value(v).ok()).unwrap_or_default();
            let (send, want) = Self::diff(&idx, &values, &theirs);
            let session = self.st().session_id.clone();
            let c = seal(&key, &json!({ "entries": send, "want": want, "s": session, "ts": now_ms() }), &format!("{path}:reply"))?;
            return Ok(reply(200, json!({ "c": c })));
        }
        let entries: Vec<WireEntry> = msg.get("entries").cloned().and_then(|v| serde_json::from_value(v).ok()).unwrap_or_default();
        self.apply_remote(&entries)?;
        let now = now_ms() as i64;
        self.patch_link(&link.peer_id, |l| l.last_sync = Some(now))?;
        self.set_status(&link.peer_id, LinkStatus::Ok { at: now });
        let c = seal(&key, &json!({ "ok": true, "ts": now }), &format!("{path}:reply"))?;
        Ok(reply(200, json!({ "c": c })))
    }

    /* ---------- Côté client ---------- */

    /// Qui lance la synchro : un téléphone toujours ; entre deux bureaux, le plus petit identifiant.
    pub fn initiates(&self, link: &Link, can_host: bool) -> bool {
        !can_host || (!link.is_mobile() && self.device.as_str() < link.peer_id.as_str())
    }

    async fn post(&self, lan: &dyn LanTransport, addr: &str, link: &Link, path: &str, mut payload: Map<String, Value>) -> Result<Value> {
        let key = link.link_key()?;
        payload.insert("a".into(), link.account_id.clone().into());
        payload.insert("ts".into(), now_ms().into());
        let body = json!({ "d": self.device, "c": seal(&key, &Value::Object(payload), path)? });
        let (status, text) = lan.post(&format!("{addr}{path}"), &body.to_string(), 60_000).await;
        match status {
            200 => {}
            409 => return Err(CoreError::Invalid("other_account")),
            401 => return Err(CoreError::Invalid("link_unknown")),
            0 => return Err(CoreError::Network("appareil injoignable".into())),
            s => return Err(CoreError::Network(format!("synchro HTTP {s}"))),
        }
        let v: Value = serde_json::from_str(&text)?;
        open(&key, v.get("c").and_then(Value::as_str).unwrap_or_default(), &format!("{path}:reply"))
    }

    /// Synchronise avec un appareil lié joignable à `addr`.
    pub async fn sync_with(&self, lan: &dyn LanTransport, link: &Link, addr: &str) -> Result<()> {
        if self.account().as_deref() != Some(&link.account_id) {
            self.set_status(&link.peer_id, LinkStatus::OtherAccount);
            return Err(CoreError::Invalid("other_account"));
        }
        self.set_status(&link.peer_id, LinkStatus::Syncing);
        // Le verrou ne couvre que les opérations locales, jamais l'attente du réseau : deux bureaux
        // qui se synchronisent l'un vers l'autre ne peuvent pas se bloquer mutuellement.
        let result = async {
            let (idx, _) = {
                let _op = self.ops.lock().await;
                self.build_index()?
            };
            let session = self.st().session_id.clone();
            let mut p = Map::new();
            p.insert("idx".into(), serde_json::to_value(&idx)?);
            p.insert("from".into(), self.device.clone().into());
            p.insert("s".into(), json!(session));
            let r1 = self.post(lan, addr, link, "/fluxerhooks/sync/index", p).await?;
            if let Some(s) = r1.get("s").and_then(Value::as_str).filter(|s| link.session_id.as_deref() != Some(*s)) {
                self.patch_link(&link.peer_id, |l| l.session_id = Some(s.to_string()))?;
            }
            let entries: Vec<WireEntry> = r1.get("entries").cloned().and_then(|v| serde_json::from_value(v).ok()).unwrap_or_default();
            let want: Vec<String> = r1.get("want").cloned().and_then(|v| serde_json::from_value(v).ok()).unwrap_or_default();
            let (idx, values) = {
                let _op = self.ops.lock().await;
                self.apply_remote(&entries)?;
                self.build_index()?
            };
            let mut p = Map::new();
            p.insert("entries".into(), serde_json::to_value(Self::entries_for(&idx, &values, &want))?);
            p.insert("from".into(), self.device.clone().into());
            self.post(lan, addr, link, "/fluxerhooks/sync/push", p).await?;
            Ok::<_, CoreError>(())
        }
        .await;
        match &result {
            Ok(()) => {
                let now = now_ms() as i64;
                self.patch_link(&link.peer_id, |l| {
                    l.last_sync = Some(now);
                    if !l.addrs.iter().any(|a| a == addr) {
                        l.addrs.insert(0, addr.to_string());
                        l.addrs.truncate(4);
                    }
                })?;
                self.set_status(&link.peer_id, LinkStatus::Ok { at: now });
            }
            Err(CoreError::Invalid("other_account")) => self.set_status(&link.peer_id, LinkStatus::OtherAccount),
            Err(e) => self.set_status(&link.peer_id, LinkStatus::Error(e.to_string())),
        }
        result
    }

    /// Lit un code de liaison et lie cet appareil à celui qui l'affiche.
    /// `mine` : adresses de notre serveur local si cet appareil peut aussi héberger.
    pub async fn pair_with_code(&self, lan: &dyn LanTransport, code: &str, mode: StartMode, mine: &[String]) -> Result<Link> {
        let p = parse_code(code)?;
        let account = self.account().ok_or(CoreError::Invalid("not_signed_in"))?;
        if p.get("a").and_then(Value::as_str) != Some(&account) {
            return Err(CoreError::Invalid("other_account"));
        }
        if p.get("x").and_then(Value::as_f64).is_none_or(|x| x < now_ms() as f64) {
            return Err(CoreError::Invalid("code_expired"));
        }
        if p.get("d").and_then(Value::as_str) == Some(&self.device) {
            return Err(CoreError::Invalid("own_code"));
        }
        let secret: LinkKey = key_from_b64url(p.get("k").and_then(Value::as_str).unwrap_or_default())?;
        let session = self.st().session_id.clone();
        let hello = seal(&secret, &json!({ "d": self.device, "n": self.info.name, "p": self.info.platform, "a": account, "h": mine, "s": session, "ts": now_ms() }), "pair")?;
        let mut last = CoreError::Network("appareil introuvable sur le réseau".into());
        for addr in p.get("h").and_then(Value::as_array).into_iter().flatten().filter_map(Value::as_str).filter(|a| is_lan_addr(a)) {
            let (status, text) = lan.post(&format!("{addr}/fluxerhooks/pair"), &json!({ "c": hello }).to_string(), 8_000).await;
            match status {
                0 => continue,
                409 => return Err(CoreError::Invalid("other_account")),
                410 => return Err(CoreError::Invalid("code_expired")),
                200 => {}
                _ => {
                    last = CoreError::Invalid("pairing_refused");
                    continue;
                }
            }
            let v: Value = serde_json::from_str(&text)?;
            let ok: Value = open(&secret, v.get("c").and_then(Value::as_str).unwrap_or_default(), "pair-ok")?;
            if ok.get("a").and_then(Value::as_str) != Some(&account) {
                return Err(CoreError::Invalid("other_account"));
            }
            let key = ok.get("key").and_then(Value::as_str).ok_or(CoreError::BadCiphertext)?;
            key_from_b64url(key)?;
            let link = Link {
                peer_id: ok.get("d").and_then(Value::as_str).unwrap_or_default().to_string(),
                name: ok.get("n").and_then(Value::as_str).filter(|n| !n.is_empty()).unwrap_or("FluxerHooks").to_string(),
                platform: ok.get("p").and_then(Value::as_str).unwrap_or_default().to_string(),
                account_id: account.clone(),
                key: key.to_string(),
                addrs: vec![addr.to_string()],
                created_at: now_ms() as i64,
                last_sync: None,
                session_id: ok.get("s").and_then(Value::as_str).map(str::to_string),
            };
            self.upsert_link(link.clone())?;
            {
                let _op = self.ops.lock().await;
                self.prepare_start(mode)?;
            }
            let _ = self.events.send(LinkEvent::Paired(link.clone()));
            return Ok(link);
        }
        Err(last)
    }
}

/// Adresse d'un appareil lié : `http://ip:port` sur une adresse privée (jamais un nom de domaine).
pub fn is_lan_addr(addr: &str) -> bool {
    let Ok(u) = url::Url::parse(addr) else { return false };
    let ip = match u.host() {
        Some(url::Host::Ipv4(ip)) => std::net::IpAddr::V4(ip),
        Some(url::Host::Ipv6(ip)) => std::net::IpAddr::V6(ip),
        _ => return false,
    };
    u.scheme() == "http" && u.port().is_some() && !crate::net::is_public_ip(ip)
}

/// Contenu d'un code de liaison (`FHLINK1.<base64 URL du JSON>`).
pub fn parse_code(code: &str) -> Result<Value> {
    let s = code.trim();
    let start = s.find(CODE_PREFIX).ok_or(CoreError::Invalid("bad_code"))? + CODE_PREFIX.len();
    let b64: String = s[start..].chars().take_while(|c| c.is_ascii_alphanumeric() || *c == '-' || *c == '_').collect();
    let bytes = from_b64url(&b64).map_err(|_| CoreError::Invalid("bad_code"))?;
    serde_json::from_slice(&bytes).map_err(|_| CoreError::Invalid("bad_code"))
}

fn uuid_v4() -> Result<String> {
    let mut b: [u8; 16] = crate::crypto::random_bytes()?;
    b[6] = (b[6] & 0x0f) | 0x40;
    b[8] = (b[8] & 0x3f) | 0x80;
    let h = hex::encode(b);
    Ok(format!("{}-{}-{}-{}-{}", &h[0..8], &h[8..12], &h[12..16], &h[16..20], &h[20..32]))
}

/// Réponse d'une requête vers un appareil lié : (statut, corps) ; statut 0 : injoignable.
pub type LanFuture<'a> = Pin<Box<dyn Future<Output = (u16, String)> + Send + 'a>>;

/// Requêtes vers un appareil lié (réseau local). Futures explicites : le trait reste utilisable en `dyn`.
pub trait LanTransport: Send + Sync {
    fn post<'a>(&'a self, url: &'a str, body: &'a str, timeout_ms: u64) -> LanFuture<'a>;
    fn get<'a>(&'a self, url: &'a str, timeout_ms: u64) -> LanFuture<'a>;
}
