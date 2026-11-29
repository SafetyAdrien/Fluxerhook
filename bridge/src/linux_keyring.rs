//! Trousseau du bureau Linux (Secret Service : GNOME Keyring, KWallet…) pour les tokens.
//!
//! Les secrets de FluxerHooks sont lus une fois à l'ouverture, puis chaque écriture est répercutée
//! dans le trousseau par un fil dédié (D-Bus asynchrone, runtime à lui) : l'interface SecretStore est
//! synchrone et appelée depuis les tâches de l'app. Si aucun trousseau ne répond, l'app garde les
//! tokens en mémoire seulement — jamais en clair sur le disque.

use std::collections::HashMap;
use std::sync::Mutex;
use std::time::Duration;

use fluxerhooks_core::Result;
use fluxerhooks_core::secrets::SecretStore;
use secret_service::{EncryptionType, SecretService};
use tokio::sync::mpsc;

const APP: &str = "fluxerhooks";

enum Cmd {
    Set(String, String),
    Delete(String),
}

pub struct LinuxKeyring {
    cache: Mutex<HashMap<String, String>>,
    tx: mpsc::UnboundedSender<Cmd>,
}

impl LinuxKeyring {
    /// Ouvre le trousseau (il peut demander son déverrouillage) ; erreur s'il ne répond pas.
    pub fn open() -> std::result::Result<Self, String> {
        let (tx, mut rx) = mpsc::unbounded_channel::<Cmd>();
        let (ready_tx, ready_rx) = std::sync::mpsc::channel::<std::result::Result<HashMap<String, String>, String>>();
        std::thread::Builder::new()
            .name("fluxerhooks-keyring".into())
            .spawn(move || {
                let rt = match tokio::runtime::Builder::new_current_thread().enable_all().build() {
                    Ok(rt) => rt,
                    Err(e) => return drop(ready_tx.send(Err(e.to_string()))),
                };
                rt.block_on(async move {
                    let ss = match SecretService::connect(EncryptionType::Dh).await {
                        Ok(s) => s,
                        Err(e) => return drop(ready_tx.send(Err(e.to_string()))),
                    };
                    let coll = match ss.get_default_collection().await {
                        Ok(c) => c,
                        Err(e) => return drop(ready_tx.send(Err(e.to_string()))),
                    };
                    if let Err(e) = coll.ensure_unlocked().await {
                        return drop(ready_tx.send(Err(e.to_string())));
                    }
                    let mut found = HashMap::new();
                    if let Ok(items) = coll.search_items(HashMap::from([("application", APP)])).await {
                        for it in items {
                            if let (Ok(attrs), Ok(secret)) = (it.get_attributes().await, it.get_secret().await)
                                && let Some(k) = attrs.get("key")
                            {
                                found.insert(k.clone(), String::from_utf8_lossy(&secret).into_owned());
                            }
                        }
                    }
                    let _ = ready_tx.send(Ok(found));
                    while let Some(cmd) = rx.recv().await {
                        match cmd {
                            Cmd::Set(k, v) => {
                                let attrs = HashMap::from([("application", APP), ("key", k.as_str())]);
                                let _ = coll.create_item(&format!("FluxerHooks ({k})"), attrs, v.as_bytes(), true, "text/plain").await;
                            }
                            Cmd::Delete(k) => {
                                let attrs = HashMap::from([("application", APP), ("key", k.as_str())]);
                                if let Ok(items) = coll.search_items(attrs).await {
                                    for it in items {
                                        let _ = it.delete().await;
                                    }
                                }
                            }
                        }
                    }
                });
            })
            .map_err(|e| e.to_string())?;
        let cache = ready_rx.recv_timeout(Duration::from_secs(20)).map_err(|_| "le trousseau ne répond pas".to_string())??;
        Ok(Self { cache: Mutex::new(cache), tx })
    }
}

impl SecretStore for LinuxKeyring {
    fn get(&self, key: &str) -> Result<Option<String>> {
        Ok(self.cache.lock().unwrap_or_else(|e| e.into_inner()).get(key).cloned())
    }

    fn set(&self, key: &str, value: &str) -> Result<()> {
        self.cache.lock().unwrap_or_else(|e| e.into_inner()).insert(key.to_string(), value.to_string());
        let _ = self.tx.send(Cmd::Set(key.to_string(), value.to_string()));
        Ok(())
    }

    fn delete(&self, key: &str) -> Result<()> {
        self.cache.lock().unwrap_or_else(|e| e.into_inner()).remove(key);
        let _ = self.tx.send(Cmd::Delete(key.to_string()));
        Ok(())
    }
}
