//! Compatibilité avec l'ancienne app JavaScript : `tests/fixtures/compat.json` est produit en
//! exécutant son code d'origine (`node tools/compat/gen-vectors.mjs`). Le cœur Rust doit donner
//! exactement les mêmes résultats, ordre des clés compris, et relire ses données chiffrées.

use serde_json::{Map, Value};

use fluxerhooks_core::crypto::link::{key_from_b64url, open};
use fluxerhooks_core::crypto::secrets::{SealedSecrets, open_secrets};
use fluxerhooks_core::model::{DraftMessage, EditorState};
use fluxerhooks_core::payload::{export_state, message_to_payload};
use fluxerhooks_core::sync::model::{entries_of, hash_of, value_of};

fn fixture() -> Value {
    serde_json::from_str(include_str!("fixtures/compat.json")).expect("fixture lisible")
}

fn list<'a>(v: &'a Value, key: &str) -> &'a Vec<Value> {
    v[key].as_array().unwrap_or_else(|| panic!("{key} absent"))
}

#[test]
fn sync_hashes_match_js() {
    for case in list(&fixture(), "hashes") {
        assert_eq!(hash_of(&case["value"]), case["hash"].as_str().unwrap(), "valeur {}", case["value"]);
    }
}

#[test]
fn sync_entries_match_js() {
    for case in list(&fixture(), "entries") {
        let key = case["key"].as_str().unwrap();
        let got = entries_of(key, case["raw"].as_str());
        // Comparaison du JSON texte : vérifie aussi l'ordre des entrées.
        assert_eq!(Value::Object(got).to_string(), case["entries"].to_string(), "clé {key}");
    }
}

#[test]
fn sync_rebuilt_values_match_js() {
    for case in list(&fixture(), "rebuilt") {
        let key = case["key"].as_str().unwrap();
        let entries: Map<String, Value> = case["entries"].as_object().unwrap().clone();
        let got = value_of(key, &entries, case["local"].as_str());
        assert_eq!(got.as_deref(), case["value"].as_str(), "clé {key}");
    }
}

#[test]
fn message_payloads_match_js() {
    for case in list(&fixture(), "payloads") {
        let m: DraftMessage = serde_json::from_value(case["message"].clone()).unwrap();
        assert_eq!(Value::Object(message_to_payload(&m, false)).to_string(), case["create"].to_string(), "création, message {}", m.id);
        assert_eq!(Value::Object(message_to_payload(&m, true)).to_string(), case["edit"].to_string(), "modification, message {}", m.id);
    }
}

#[test]
fn exports_match_js() {
    let f = fixture();
    let state: EditorState = serde_json::from_value(f["exports"]["state"].clone()).unwrap();
    assert_eq!(export_state(&state, true), f["exports"]["withTargets"].as_str().unwrap());
    assert_eq!(export_state(&state, false), f["exports"]["withoutTargets"].as_str().unwrap());
}

#[test]
fn opens_js_link_messages() {
    let f = fixture();
    let l = &f["link"];
    let key = key_from_b64url(l["key"].as_str().unwrap()).unwrap();
    let got: Value = open(&key, l["sealed"].as_str().unwrap(), l["aad"].as_str().unwrap()).unwrap();
    assert_eq!(got, l["obj"]);
    assert!(open::<Value>(&key, l["sealed"].as_str().unwrap(), "/fluxerhooks/sync/push").is_err(), "autre usage refusé");
}

#[test]
fn opens_js_sealed_accounts() {
    let f = fixture();
    let s = &f["secrets"];
    let sealed: SealedSecrets = serde_json::from_value(s["sealed"].clone()).unwrap();
    let got = open_secrets(&sealed, s["password"].as_str().unwrap()).unwrap();
    // Seules les clés de FluxerHooks sont restaurées (« autre_cle » est ignorée).
    let expected: std::collections::BTreeMap<String, String> = s["values"]
        .as_object()
        .unwrap()
        .iter()
        .filter(|(k, _)| k.starts_with("fluxerhooks_"))
        .map(|(k, v)| (k.clone(), v.as_str().unwrap().to_string()))
        .collect();
    assert_eq!(got, expected);
}
