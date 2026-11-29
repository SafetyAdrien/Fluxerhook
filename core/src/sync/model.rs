//! Découpage des données locales en « entrées » synchronisées :
//! - une entrée par clé simple (paramètres, journal des automatisations) ;
//! - pour les listes, une entrée par élément (`backups#<id>`) plus l'ordre (`backups#order`) :
//!   deux appareils peuvent ajouter chacun un modèle sans que l'un efface l'autre ;
//! - pour l'historique, une entrée par étape (`history#<id>`), sans la position actuelle.
//!
//! Tout se fait sur le JSON brut (`serde_json::Value`, ordre des clés conservé) et non sur les
//! types de [`crate::model`] : une donnée venue de l'ancienne app repart intacte, et les empreintes
//! ([`hash_of`]) sont identiques des deux côtés.

use serde_json::{Map, Value};

use super::config::{HISTORY_STORAGE_KEY, HISTORY_SYNC_MAX, LIST_KEYS, WHOLE_KEYS, list_name, whole_name};

/// Entrées d'une ou plusieurs clés de stockage (nom d'entrée → valeur), dans l'ordre d'insertion.
pub type Entries = Map<String, Value>;

/// Fichier propre à cet appareil (chemin local ou URI locale de l'ancienne app).
pub fn is_local_file(uri: &str) -> bool {
    ["file:", "app:", "blob:", "content:", "/"].iter().any(|p| uri.starts_with(p))
}

fn local_uri(v: &Value) -> Option<&str> {
    v.pointer("/wallpaper/uri").and_then(Value::as_str).filter(|u| is_local_file(u))
}

/// Vrai au sens de JavaScript.
pub fn js_truthy(v: &Value) -> bool {
    match v {
        Value::Null => false,
        Value::Bool(b) => *b,
        Value::Number(n) => n.as_f64().is_some_and(|f| f != 0.0 && !f.is_nan()),
        Value::String(s) => !s.is_empty(),
        Value::Array(_) | Value::Object(_) => true,
    }
}

/// `String(x)` de JavaScript pour un identifiant.
fn js_string(v: &Value) -> String {
    match v {
        Value::String(s) => s.clone(),
        other => other.to_string(),
    }
}

/// Valeur brute stockée → JSON ; un texte qui n'est pas du JSON reste un texte.
fn parse_raw(raw: Option<&str>) -> Option<Value> {
    raw.map(|r| serde_json::from_str(r).unwrap_or_else(|_| Value::String(r.to_string())))
}

/// Les paramètres propres à l'appareil ne le quittent pas : image de fond locale et instance Fluxer.
fn strip_device_settings(s: Value) -> Value {
    let Value::Object(mut o) = s else { return s };
    o.shift_remove("instance");
    if local_uri(&Value::Object(o.clone())).is_some()
        && let Some(Value::Object(w)) = o.get_mut("wallpaper")
    {
        w.insert("uri".into(), Value::Null);
    }
    Value::Object(o)
}

/// Entrées d'une clé de stockage, à partir de sa valeur brute.
pub fn entries_of(storage_key: &str, raw: Option<&str>) -> Entries {
    let mut out = Entries::new();
    let Some(value) = parse_raw(raw) else { return out };
    if let Some(name) = whole_name(storage_key) {
        let v = if name == "settings" { strip_device_settings(value) } else { value };
        out.insert(name.into(), v);
        return out;
    }
    let Some(name) = list_name(storage_key) else { return out };
    if storage_key == HISTORY_STORAGE_KEY {
        for el in value.get("entries").and_then(Value::as_array).into_iter().flatten() {
            if let Some(id) = el.get("id").filter(|id| el.is_object() && !id.is_null()) {
                out.insert(format!("{name}#{}", js_string(id)), el.clone());
            }
        }
        return out;
    }
    let Value::Array(list) = value else {
        out.insert(format!("{name}#order"), Value::Array(vec![]));
        return out;
    };
    let mut order = Vec::with_capacity(list.len());
    for (i, el) in list.into_iter().enumerate() {
        let id = el.get("id").filter(|id| !id.is_null()).map(js_string).unwrap_or_else(|| format!("idx{i}"));
        order.push(Value::String(id.clone()));
        out.insert(format!("{name}#{id}"), el);
    }
    out.insert(format!("{name}#order"), Value::Array(order));
    out
}

/// Clé de stockage à laquelle appartient une entrée.
pub fn storage_key_of(entry_key: &str) -> Option<&'static str> {
    if let Some((k, _)) = WHOLE_KEYS.iter().find(|(_, n)| *n == entry_key) {
        return Some(k);
    }
    let (base, _) = entry_key.split_once('#')?;
    LIST_KEYS.iter().find(|(_, n)| *n == base).map(|(k, _)| *k)
}

/// Reconstruit la valeur brute d'une clé de stockage à partir de ses entrées.
/// `local_raw` sert à garder ce qui est propre à l'appareil (fond d'écran local, instance, position de l'historique).
pub fn value_of(storage_key: &str, entries: &Entries, local_raw: Option<&str>) -> Option<String> {
    let local = parse_raw(local_raw);
    if let Some(name) = whole_name(storage_key) {
        let mut v = entries.get(name)?.clone();
        if name == "settings"
            && let Value::Object(o) = &mut v
            && let Some(local) = &local
        {
            let theirs = o.get("wallpaper").and_then(|w| w.get("uri")).is_some_and(js_truthy);
            if let (Some(uri), false) = (local_uri(local), theirs) {
                let mut w = o.get("wallpaper").and_then(Value::as_object).cloned().unwrap_or_default();
                w.insert("uri".into(), uri.into());
                o.insert("wallpaper".into(), Value::Object(w));
            }
            if let Some(inst) = local.get("instance").filter(|i| js_truthy(i)) {
                o.insert("instance".into(), inst.clone());
            }
        }
        return Some(v.to_string());
    }
    let name = list_name(storage_key)?;
    let prefix = format!("{name}#");
    let order_key = format!("{name}#order");
    let items: Vec<(&str, &Value)> = entries
        .iter()
        .filter(|(k, _)| **k != order_key)
        .filter_map(|(k, v)| k.strip_prefix(&prefix).map(|id| (id, v)))
        .collect();

    if storage_key == HISTORY_STORAGE_KEY {
        let mut steps: Vec<&Value> = items.iter().map(|(_, v)| *v).filter(|e| e.is_object() && e.get("state").is_some_and(js_truthy)).collect();
        let at = |e: &Value| e.get("at").and_then(Value::as_f64).unwrap_or(0.0);
        steps.sort_by(|a, b| at(a).total_cmp(&at(b)));
        let steps = &steps[steps.len().saturating_sub(HISTORY_SYNC_MAX)..];
        let cursor = local.as_ref().and_then(|l| l.as_object()).and_then(|o| o.get("cursor")).cloned().unwrap_or(Value::Null);
        let mut out = Map::new();
        out.insert("entries".into(), Value::Array(steps.iter().map(|v| (*v).clone()).collect()));
        out.insert("cursor".into(), cursor);
        return Some(Value::Object(out).to_string());
    }

    let order: Vec<&str> = entries.get(&order_key).and_then(Value::as_array).map(|a| a.iter().filter_map(Value::as_str).collect()).unwrap_or_default();
    let mut seen = std::collections::HashSet::new();
    let mut listed = Vec::new();
    for id in order {
        if let Some((_, v)) = items.iter().find(|(i, _)| *i == id)
            && seen.insert(id)
        {
            listed.push((*v).clone());
        }
    }
    // Éléments arrivés d'un autre appareil sans être encore dans l'ordre connu : en tête de liste.
    let mut list: Vec<Value> = items.iter().filter(|(id, _)| !seen.contains(id)).map(|(_, v)| (*v).clone()).collect();
    list.extend(listed);
    Some(Value::Array(list).to_string())
}

/// Empreinte rapide (FNV-1a 53 bits) d'une valeur, identique à l'ancienne app : calculée sur le
/// JSON de la valeur, unité UTF-16 par unité UTF-16, comme en JavaScript.
pub fn hash_of(v: &Value) -> String {
    let s = v.to_string();
    let units: Vec<u16> = s.encode_utf16().collect();
    let len = units.len() as u32;
    let mut h1: u32 = 0xdead_beef ^ len;
    let mut h2: u32 = 0x41c6_ce57 ^ len;
    for &c in &units {
        h1 = (h1 ^ c as u32).wrapping_mul(2_654_435_761);
        h2 = (h2 ^ c as u32).wrapping_mul(1_597_334_677);
    }
    h1 = (h1 ^ (h1 >> 16)).wrapping_mul(2_246_822_507) ^ (h2 ^ (h2 >> 13)).wrapping_mul(3_266_489_909);
    h2 = (h2 ^ (h2 >> 16)).wrapping_mul(2_246_822_507) ^ (h1 ^ (h1 >> 13)).wrapping_mul(3_266_489_909);
    format!("{}{}:{}", crate::ids::to_base36(h2 as u64), crate::ids::to_base36(h1 as u64), len)
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    #[test]
    fn list_roundtrip_and_extras_first() {
        let raw = r#"[{"id":"a","n":1},{"id":"b","n":2},{"n":3}]"#;
        let mut e = entries_of("fluxerhooks:backups:v1", Some(raw));
        assert_eq!(e["backups#order"], json!(["a", "b", "idx2"]));
        assert_eq!(value_of("fluxerhooks:backups:v1", &e, None).unwrap(), raw.replace(' ', ""));
        e.insert("backups#z".into(), json!({ "id": "z" }));
        let v: Value = serde_json::from_str(&value_of("fluxerhooks:backups:v1", &e, None).unwrap()).unwrap();
        assert_eq!(v[0]["id"], "z");
        assert_eq!(v.as_array().unwrap().len(), 4);
    }

    #[test]
    fn settings_stay_device_specific() {
        let mine = r#"{"theme":"dark","instance":"https://moi.example","wallpaper":{"uri":"/home/me/bg.jpg","dim":0.5}}"#;
        let e = entries_of("fluxerhooks:settings:v1", Some(mine));
        assert!(e["settings"].get("instance").is_none());
        assert_eq!(e["settings"]["wallpaper"]["uri"], Value::Null);
        let theirs: Entries = [("settings".to_string(), json!({ "theme": "light", "wallpaper": { "uri": null, "dim": 0.2 } }))].into_iter().collect();
        let v: Value = serde_json::from_str(&value_of("fluxerhooks:settings:v1", &theirs, Some(mine)).unwrap()).unwrap();
        assert_eq!(v["theme"], "light");
        assert_eq!(v["wallpaper"]["uri"], "/home/me/bg.jpg");
        assert_eq!(v["wallpaper"]["dim"], 0.2);
        assert_eq!(v["instance"], "https://moi.example");
    }

    #[test]
    fn history_merges_steps_and_keeps_cursor() {
        let mut e = entries_of("fluxerhooks:history:v1", Some(r#"{"entries":[{"id":1,"at":20,"state":{}},{"id":2,"at":10,"state":{}}],"cursor":1}"#));
        assert!(e.contains_key("history#1"));
        e.insert("history#3".into(), json!({ "id": 3, "at": 15, "state": {} }));
        e.insert("history#4".into(), json!({ "id": 4, "at": 5 }));
        let v: Value = serde_json::from_str(&value_of("fluxerhooks:history:v1", &e, Some(r#"{"entries":[],"cursor":7}"#)).unwrap()).unwrap();
        let ids: Vec<i64> = v["entries"].as_array().unwrap().iter().map(|x| x["id"].as_i64().unwrap()).collect();
        assert_eq!(ids, [2, 3, 1]);
        assert_eq!(v["cursor"], 7);
    }

    #[test]
    fn storage_keys() {
        assert_eq!(storage_key_of("settings"), Some("fluxerhooks:settings:v1"));
        assert_eq!(storage_key_of("backups#abc"), Some("fluxerhooks:backups:v1"));
        assert_eq!(storage_key_of("backups"), None);
        assert_eq!(storage_key_of("draft#x"), None);
    }
}
