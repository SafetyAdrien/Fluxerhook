//! Stockage des secrets (tokens) : fourni par chaque plateforme, jamais dans la base SQLite.
//! Android : Keystore ; Linux : Secret Service (trousseau du bureau). Les clés sont celles de
//! l'ancienne app, pour le transfert des comptes.

use std::collections::HashMap;
use std::sync::Mutex;

use crate::error::Result;

pub const USER_TOKEN: &str = "fluxerhooks_user_token";
pub const BOT_TOKEN: &str = "fluxerhooks_bot_token";

/// Token d'un compte enregistré (changement rapide de compte).
pub fn account_token_key(user_id: &str) -> String {
    format!("fluxerhooks_acct_{user_id}")
}

pub trait SecretStore: Send + Sync {
    fn get(&self, key: &str) -> Result<Option<String>>;
    fn set(&self, key: &str, value: &str) -> Result<()>;
    fn delete(&self, key: &str) -> Result<()>;
}

/// Secrets en mémoire : tests, ou plateforme sans trousseau (rien n'est alors écrit sur le disque,
/// contrairement à l'ancienne app de bureau qui gardait les tokens en simple base64).
#[derive(Debug, Default)]
pub struct MemorySecrets(Mutex<HashMap<String, String>>);

impl SecretStore for MemorySecrets {
    fn get(&self, key: &str) -> Result<Option<String>> {
        Ok(self.0.lock().unwrap_or_else(|e| e.into_inner()).get(key).cloned())
    }
    fn set(&self, key: &str, value: &str) -> Result<()> {
        self.0.lock().unwrap_or_else(|e| e.into_inner()).insert(key.to_string(), value.to_string());
        Ok(())
    }
    fn delete(&self, key: &str) -> Result<()> {
        self.0.lock().unwrap_or_else(|e| e.into_inner()).remove(key);
        Ok(())
    }
}
