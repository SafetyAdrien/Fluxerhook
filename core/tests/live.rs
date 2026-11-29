//! Connexion en direct entre un « bureau » et un « téléphone » liés, sur 127.0.0.1.

use std::net::{IpAddr, Ipv4Addr};
use std::sync::Arc;
use std::time::Duration;

use futures_util::{SinkExt, StreamExt};
use serde_json::{Value, json};
use tokio_tungstenite::tungstenite::Message;

use fluxerhooks_core::storage::Store;
use fluxerhooks_core::sync::engine::{DeviceInfo, StartMode, SyncCore};
use fluxerhooks_core::sync::live::LiveHub;
use fluxerhooks_core::sync::transport::{LanClient, LinkServer};

const BACKUPS: &str = "fluxerhooks:backups:v1";

fn core(platform: &str) -> (Store, Arc<SyncCore>) {
    let store = Store::open_in_memory().unwrap();
    let core = SyncCore::new(store.clone(), DeviceInfo { name: platform.into(), platform: platform.into() }).unwrap();
    core.set_account(Some("acct".into()));
    (store, Arc::new(core))
}

fn names(store: &Store) -> Vec<String> {
    let v: Value = serde_json::from_str(&store.get(BACKUPS).unwrap().unwrap_or_else(|| "[]".into())).unwrap();
    let mut n: Vec<String> = v.as_array().unwrap().iter().map(|b| b["name"].as_str().unwrap().to_string()).collect();
    n.sort();
    n
}

async fn until(what: &str, f: impl Fn() -> bool) {
    for _ in 0..150 {
        if f() {
            return;
        }
        tokio::time::sleep(Duration::from_millis(20)).await;
    }
    panic!("jamais atteint : {what}");
}

#[tokio::test]
async fn changes_flow_instantly_and_intruders_cannot_cut_the_link() {
    let (desk_store, desk) = core("linux");
    let (phone_store, phone) = core("android");
    let desk_hub = LiveHub::new(desk.clone());
    let phone_hub = LiveHub::new(phone.clone());
    let _w1 = desk_hub.watch_local_changes();
    let _w2 = phone_hub.watch_local_changes();
    let server = LinkServer::start(desk.clone(), Some(desk_hub.clone()), &[0], IpAddr::V4(Ipv4Addr::LOCALHOST)).await.unwrap();
    let addr = format!("http://127.0.0.1:{}", server.port);
    let lan = LanClient::new().unwrap();

    desk_store.set(BACKUPS, &json!([{ "id": "d", "name": "Bureau" }]).to_string()).unwrap();
    let (code, _) = desk.start_pairing(std::slice::from_ref(&addr)).unwrap();
    let link = phone.pair_with_code(&lan, &code, StartMode::Merge, &[]).await.unwrap();

    // Ouverture : rattrapage dans les deux sens.
    phone_store.set(BACKUPS, &json!([{ "id": "p", "name": "Téléphone" }]).to_string()).unwrap();
    phone_hub.connect(link.clone(), &addr).await.unwrap();
    until("rattrapage", || names(&desk_store) == ["Bureau", "Téléphone"] && names(&phone_store) == ["Bureau", "Téléphone"]).await;
    assert!(desk_hub.is_live(phone.device_id()) && phone_hub.is_live(desk.device_id()));

    // Modification sur le bureau : arrive tout de suite sur le téléphone.
    let mut list: Vec<Value> = serde_json::from_str(&desk_store.get(BACKUPS).unwrap().unwrap()).unwrap();
    list.push(json!({ "id": "n", "name": "Nouvelle" }));
    desk_store.set(BACKUPS, &Value::Array(list).to_string()).unwrap();
    until("envoi en direct", || names(&phone_store).contains(&"Nouvelle".to_string())).await;

    // Un intrus se présente avec l'identifiant du téléphone, sans la clé : rejeté, la vraie connexion reste.
    let ws_url = format!("ws://127.0.0.1:{}/fluxerhooks/live", server.port);
    let (mut intruder, _) = tokio_tungstenite::connect_async(ws_url.as_str()).await.unwrap();
    intruder.send(Message::text(json!({ "d": phone.device_id(), "t": "hello", "c": "AAAA.BBBB" }).to_string())).await.unwrap();
    let closed = tokio::time::timeout(Duration::from_secs(2), intruder.next()).await.unwrap();
    assert!(matches!(closed, None | Some(Ok(Message::Close(_))) | Some(Err(_))), "{closed:?}");
    tokio::time::sleep(Duration::from_millis(100)).await;
    assert!(desk_hub.is_live(phone.device_id()), "la vraie connexion n'a pas été coupée");

    // Toujours opérationnelle après la tentative.
    let mut list: Vec<Value> = serde_json::from_str(&phone_store.get(BACKUPS).unwrap().unwrap()).unwrap();
    list.retain(|b| b["id"] != "d");
    phone_store.set(BACKUPS, &Value::Array(list).to_string()).unwrap();
    until("suppression en direct", || !names(&desk_store).contains(&"Bureau".to_string())).await;

    // Liaison supprimée : connexion fermée.
    desk_hub.close(phone.device_id());
    until("fermeture", || !phone_hub.is_live(desk.device_id())).await;
}
