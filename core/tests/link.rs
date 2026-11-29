//! Liaison et synchro de bout en bout : un « bureau » (serveur local) et un « téléphone » (client),
//! chacun avec sa propre base, sur 127.0.0.1.

use std::net::{IpAddr, Ipv4Addr};
use std::sync::{Arc, Mutex};
use std::time::Duration;

use serde_json::{Value, json};

use fluxerhooks_core::CoreError;
use fluxerhooks_core::storage::Store;
use fluxerhooks_core::sync::engine::{DeviceInfo, LanFuture, LanTransport, LinkStatus, StartMode, SyncCore, WireEntry};
use fluxerhooks_core::sync::transport::{LanClient, LinkServer};

const BACKUPS: &str = "fluxerhooks:backups:v1";
const SETTINGS: &str = "fluxerhooks:settings:v1";

/// Transport qui garde la dernière requête envoyée (pour tenter un rejeu).
struct Recording {
    inner: LanClient,
    last_post: Mutex<Option<(String, String)>>,
}

impl LanTransport for Recording {
    fn post<'a>(&'a self, url: &'a str, body: &'a str, timeout_ms: u64) -> LanFuture<'a> {
        *self.last_post.lock().unwrap() = Some((url.to_string(), body.to_string()));
        self.inner.post(url, body, timeout_ms)
    }
    fn get<'a>(&'a self, url: &'a str, timeout_ms: u64) -> LanFuture<'a> {
        self.inner.get(url, timeout_ms)
    }
}

fn core(platform: &str) -> (Store, Arc<SyncCore>) {
    let store = Store::open_in_memory().unwrap();
    let core = SyncCore::new(store.clone(), DeviceInfo { name: format!("{platform}-test"), platform: platform.into() }).unwrap();
    core.set_account(Some("acct-1".into()));
    (store, Arc::new(core))
}

fn names(store: &Store) -> Vec<String> {
    let v: Value = serde_json::from_str(&store.get(BACKUPS).unwrap().unwrap_or_else(|| "[]".into())).unwrap();
    v.as_array().unwrap().iter().map(|b| b["name"].as_str().unwrap().to_string()).collect()
}

async fn tick() {
    tokio::time::sleep(Duration::from_millis(5)).await;
}

#[tokio::test]
async fn pair_then_sync_both_ways() {
    let (desk_store, desk) = core("linux");
    let (phone_store, phone) = core("android");
    let server = LinkServer::start(desk.clone(), None, &[0], IpAddr::V4(Ipv4Addr::LOCALHOST)).await.unwrap();
    let addr = format!("http://127.0.0.1:{}", server.port);
    let lan = Recording { inner: LanClient::new().unwrap(), last_post: Mutex::new(None) };

    // Liaison par code (QR).
    let (code, _) = desk.start_pairing(std::slice::from_ref(&addr)).unwrap();
    assert!(code.starts_with("FHLINK1."));
    let link = phone.pair_with_code(&lan, &code, StartMode::Merge, &[]).await.unwrap();
    assert_eq!(link.peer_id, desk.device_id());
    assert_eq!(desk.links().unwrap()[0].peer_id, phone.device_id());
    assert!(!desk.is_pairing(), "un code ne sert qu'une fois");
    assert!(phone.pair_with_code(&lan, &code, StartMode::Merge, &[]).await.is_err());

    // Chacun a ses données ; l'instance (propre à l'appareil) ne doit pas circuler.
    desk_store.set(BACKUPS, &json!([{ "id": "d1", "name": "Bureau" }]).to_string()).unwrap();
    desk_store.set(SETTINGS, &json!({ "theme": "dark", "instance": "https://bureau.example" }).to_string()).unwrap();
    tick().await;
    phone_store.set(BACKUPS, &json!([{ "id": "p1", "name": "Téléphone" }]).to_string()).unwrap();
    phone_store.set(SETTINGS, &json!({ "theme": "light", "instance": "https://phone.example" }).to_string()).unwrap();

    phone.sync_with(&lan, &link, &addr).await.unwrap();
    let mut d = names(&desk_store);
    let mut p = names(&phone_store);
    d.sort();
    p.sort();
    assert_eq!(d, ["Bureau", "Téléphone"]);
    assert_eq!(d, p);
    let desk_settings: Value = serde_json::from_str(&desk_store.get(SETTINGS).unwrap().unwrap()).unwrap();
    assert_eq!(desk_settings["theme"], "light", "réglage le plus récent : celui du téléphone");
    assert_eq!(desk_settings["instance"], "https://bureau.example");
    assert!(matches!(phone.status_of(&link.peer_id), LinkStatus::Ok { .. }));

    // Rejeu de la dernière requête capturée : refusé.
    let (url, body) = lan.last_post.lock().unwrap().clone().unwrap();
    let (status, _) = lan.inner.post(&url, &body, 5_000).await;
    assert_eq!(status, 403);

    // Suppression sur le téléphone : propagée au bureau.
    tick().await;
    let kept: Vec<Value> = serde_json::from_str::<Vec<Value>>(&phone_store.get(BACKUPS).unwrap().unwrap()).unwrap().into_iter().filter(|b| b["id"] != "p1").collect();
    phone_store.set(BACKUPS, &Value::Array(kept).to_string()).unwrap();
    phone.sync_with(&lan, &link, &addr).await.unwrap();
    assert_eq!(names(&desk_store), ["Bureau"]);

    // Compte différent : refus explicite, rien n'est échangé.
    phone.set_account(Some("acct-2".into()));
    assert!(matches!(phone.sync_with(&lan, &link, &addr).await, Err(CoreError::Invalid("other_account"))));
    assert_eq!(phone.status_of(&link.peer_id), LinkStatus::OtherAccount);
}

#[tokio::test]
async fn older_remote_entries_never_overwrite_newer_local_edits() {
    let (store, core) = core("linux");
    store.set(BACKUPS, &json!([{ "id": "b", "name": "v1" }]).to_string()).unwrap();
    core.build_index().unwrap();
    let before_edit = fluxerhooks_core::ids::now_ms() as i64;
    tick().await;
    // Modification locale, pas encore indexée au moment où une ancienne version arrive.
    store.set(BACKUPS, &json!([{ "id": "b", "name": "v2 (locale, récente)" }]).to_string()).unwrap();
    let stale = WireEntry { key: "backups#b".into(), h: "x".into(), t: before_edit, del: false, value: Some(json!({ "id": "b", "name": "ancienne" })) };
    assert!(core.apply_remote(&[stale]).unwrap().is_empty());
    assert_eq!(names(&store), ["v2 (locale, récente)"]);

    // Une version réellement plus récente, elle, est appliquée.
    let fresh = WireEntry { key: "backups#b".into(), h: "y".into(), t: fluxerhooks_core::ids::now_ms() as i64 + 1_000, del: false, value: Some(json!({ "id": "b", "name": "v3" })) };
    assert_eq!(core.apply_remote(&[fresh]).unwrap(), [BACKUPS]);
    assert_eq!(names(&store), ["v3"]);
}

#[tokio::test]
async fn server_rejects_unknown_devices_and_bad_codes() {
    let (_, desk) = core("linux");
    let r = desk.handle_http("POST", "/fluxerhooks/sync/index", r#"{"d":"inconnu","c":"x.y"}"#).await;
    assert_eq!(r.status, 401);
    assert_eq!(desk.handle_http("POST", "/fluxerhooks/pair", r#"{"c":"x"}"#).await.status, 410, "aucune liaison en cours");
    assert_eq!(desk.handle_http("GET", "/fluxerhooks/hello", "").await.status, 200);
    let (_, phone) = core("android");
    let lan = LanClient::new().unwrap();
    assert!(matches!(phone.pair_with_code(&lan, "n'importe quoi", StartMode::Merge, &[]).await, Err(CoreError::Invalid("bad_code"))));
    // Un client ne joint jamais une adresse publique ou un nom de domaine.
    assert_eq!(lan.get("http://example.com:47321/fluxerhooks/hello", 1_000).await.0, 0);
    assert_eq!(lan.get("http://10.example.com:47321/fluxerhooks/hello", 1_000).await.0, 0);
}
