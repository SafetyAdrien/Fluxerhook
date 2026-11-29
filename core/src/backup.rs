//! Backup complet de l'app (fichier « Transfert vers une autre plateforme ») :
//! toutes les données `fluxerhooks:*`, et sur demande les comptes chiffrés par un mot de passe.
//!
//! Même format que l'ancienne app : c'est aussi le chemin de migration de l'ancienne app vers celle-ci.

use serde::{Deserialize, Serialize};
use serde_json::{Map, Value};

use crate::crypto::secrets::SealedSecrets;
use crate::error::{CoreError, Result};

pub const BACKUP_APP: &str = "fluxerhooks";
pub const BACKUP_VERSION: u32 = 1;
/// Préfixe des clés de données incluses dans un backup.
pub const STORAGE_PREFIX: &str = "fluxerhooks:";

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct FullBackup {
    pub app: String,
    pub version: u32,
    #[serde(rename = "createdAt")]
    pub created_at: String,
    /// Clé de stockage → valeur (JSON déjà décodé, ou texte brut).
    pub data: Map<String, Value>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub secrets: Option<SealedSecrets>,
}

impl FullBackup {
    pub fn new(created_at: String, data: Map<String, Value>, secrets: Option<SealedSecrets>) -> Self {
        let data = data.into_iter().filter(|(k, _)| k.starts_with(STORAGE_PREFIX)).collect();
        Self { app: BACKUP_APP.into(), version: BACKUP_VERSION, created_at, data, secrets }
    }

    pub fn to_json(&self) -> Result<String> {
        Ok(serde_json::to_string_pretty(self)?)
    }

    /// Lit un backup. Les clés étrangères à FluxerHooks sont ignorées.
    pub fn parse(text: &str) -> Result<Self> {
        let v: Value = serde_json::from_str(text)?;
        if v.get("app").and_then(Value::as_str) != Some(BACKUP_APP) || !v.get("data").is_some_and(Value::is_object) {
            return Err(CoreError::Invalid("not_a_backup"));
        }
        let mut b: Self = serde_json::from_value(v)?;
        b.data.retain(|k, _| k.starts_with(STORAGE_PREFIX));
        Ok(b)
    }

    pub fn has_accounts(&self) -> bool {
        self.secrets.is_some()
    }
}

fn is_remote(uri: &str) -> bool {
    let u = uri.trim_start();
    u.starts_with("http://") || u.starts_with("https://")
}

/// Retire les fichiers locaux d'un autre appareil (pièces jointes, fond d'écran) : ils n'existent
/// pas ici. `exists` dit si un fichier local est présent sur cet appareil ; les liens http(s) restent.
pub fn drop_foreign_files(v: &Value, exists: &dyn Fn(&str) -> bool) -> Value {
    let foreign = |x: &Value| x.get("uri").and_then(Value::as_str).is_some_and(|u| !u.is_empty() && !is_remote(u) && !exists(u));
    match v {
        Value::Array(list) => Value::Array(list.iter().map(|x| drop_foreign_files(x, exists)).collect()),
        Value::Object(o) => Value::Object(
            o.iter()
                .map(|(k, x)| {
                    let out = match (k.as_str(), x) {
                        ("attachments", Value::Array(list)) => {
                            Value::Array(list.iter().filter(|a| !foreign(a)).map(|a| drop_foreign_files(a, exists)).collect())
                        }
                        ("wallpaper", Value::Object(w)) if foreign(x) => {
                            let mut w = w.clone();
                            w.insert("uri".into(), Value::Null);
                            Value::Object(w)
                        }
                        _ => drop_foreign_files(x, exists),
                    };
                    (k.clone(), out)
                })
                .collect(),
        ),
        _ => v.clone(),
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    #[test]
    fn parse_filters_and_validates() {
        let text = r#"{"app":"fluxerhooks","version":1,"createdAt":"2026-11-28T10:00:00.000Z",
            "data":{"fluxerhooks:backups:v1":[],"other:key":1}}"#;
        let b = FullBackup::parse(text).unwrap();
        assert!(b.data.contains_key("fluxerhooks:backups:v1"));
        assert!(!b.data.contains_key("other:key"));
        assert!(!b.has_accounts());
        assert!(matches!(FullBackup::parse(r#"{"app":"x","data":{}}"#), Err(CoreError::Invalid("not_a_backup"))));
    }

    #[test]
    fn foreign_files_are_dropped() {
        let v = json!({
            "wallpaper": { "uri": "app://fluxerhooks/userfiles/a.jpg", "dim": 0.5 },
            "messages": [{ "attachments": [
                { "uri": "file:///data/x.png" },
                { "uri": "/home/me/here.png" },
                { "uri": "https://cdn/y.png" }
            ]}]
        });
        let out = drop_foreign_files(&v, &|u| u == "/home/me/here.png");
        assert_eq!(out["wallpaper"]["uri"], Value::Null);
        assert_eq!(out["wallpaper"]["dim"], 0.5);
        let att = out["messages"][0]["attachments"].as_array().unwrap();
        assert_eq!(att.len(), 2);
        assert_eq!(att[0]["uri"], "/home/me/here.png");
    }
}
