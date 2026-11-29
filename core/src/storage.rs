//! Stockage local : clés / valeurs JSON dans SQLite (remplace AsyncStorage de l'ancienne app).
//!
//! Les clés restent celles de l'ancienne app (`fluxerhooks:backups:v1`…) : la synchro et les backups
//! les échangent telles quelles. Différences :
//! - chaque valeur a une **révision** : une écriture faite à partir d'un état périmé (l'écran avait
//!   lu la valeur avant qu'un appareil lié la modifie) est refusée au lieu d'écraser
//!   ([`Store::set_if_rev`]). L'ancienne app « gelait » les clés quelques millisecondes à la place ;
//! - l'heure de la dernière modification **locale** des clés synchronisées est tenue ici (c'est
//!   elle qui départage deux appareils : « la plus récente gagne ») ;
//! - chaque changement est annoncé ([`Store::subscribe`]), avec son origine (cet appareil ou un appareil lié).

use std::collections::HashMap;
use std::path::Path;
use std::sync::{Arc, Mutex, MutexGuard};

use rusqlite::{Connection, OptionalExtension, params};
use tokio::sync::broadcast;

use crate::error::Result;
use crate::ids::now_ms;
use crate::sync::config::is_synced_key;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum ChangeOrigin {
    /// Modification faite sur cet appareil.
    Local,
    /// Données reçues d'un appareil lié (ou d'un import).
    Remote,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct StoreChange {
    pub keys: Vec<String>,
    pub origin: ChangeOrigin,
}

/// Valeur et révision.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Versioned {
    pub value: String,
    pub rev: i64,
}

#[derive(Clone)]
pub struct Store {
    conn: Arc<Mutex<Connection>>,
    changes: broadcast::Sender<StoreChange>,
}

impl std::fmt::Debug for Store {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.write_str("Store")
    }
}

const SCHEMA: &str = "
    CREATE TABLE IF NOT EXISTS kv (key TEXT PRIMARY KEY NOT NULL, value TEXT NOT NULL, rev INTEGER NOT NULL);
    CREATE TABLE IF NOT EXISTS edits (key TEXT PRIMARY KEY NOT NULL, at INTEGER NOT NULL);
";

impl Store {
    pub fn open(path: impl AsRef<Path>) -> Result<Self> {
        let conn = Connection::open(path)?;
        conn.pragma_update(None, "journal_mode", "WAL")?;
        conn.pragma_update(None, "synchronous", "NORMAL")?;
        Self::init(conn)
    }

    pub fn open_in_memory() -> Result<Self> {
        Self::init(Connection::open_in_memory()?)
    }

    fn init(conn: Connection) -> Result<Self> {
        conn.execute_batch(SCHEMA)?;
        let (changes, _) = broadcast::channel(256);
        Ok(Self { conn: Arc::new(Mutex::new(conn)), changes })
    }

    fn db(&self) -> MutexGuard<'_, Connection> {
        self.conn.lock().unwrap_or_else(|e| e.into_inner())
    }

    fn notify(&self, keys: Vec<String>, origin: ChangeOrigin) {
        if !keys.is_empty() {
            let _ = self.changes.send(StoreChange { keys, origin });
        }
    }

    /// Changements à venir (un écran relit ses données quand une de ses clés change).
    pub fn subscribe(&self) -> broadcast::Receiver<StoreChange> {
        self.changes.subscribe()
    }

    pub fn get(&self, key: &str) -> Result<Option<String>> {
        Ok(self.db().query_row("SELECT value FROM kv WHERE key = ?1", [key], |r| r.get(0)).optional()?)
    }

    pub fn get_versioned(&self, key: &str) -> Result<Option<Versioned>> {
        Ok(self.db().query_row("SELECT value, rev FROM kv WHERE key = ?1", [key], |r| Ok(Versioned { value: r.get(0)?, rev: r.get(1)? })).optional()?)
    }

    pub fn multi_get(&self, keys: &[&str]) -> Result<Vec<(String, Option<String>)>> {
        let db = self.db();
        let mut stmt = db.prepare_cached("SELECT value FROM kv WHERE key = ?1")?;
        keys.iter().map(|k| Ok((k.to_string(), stmt.query_row([k], |r| r.get(0)).optional()?))).collect()
    }

    fn write(db: &Connection, key: &str, value: Option<&str>, local: bool) -> Result<()> {
        match value {
            Some(v) => db.execute(
                "INSERT INTO kv (key, value, rev) VALUES (?1, ?2, 1) ON CONFLICT(key) DO UPDATE SET value = excluded.value, rev = kv.rev + 1",
                params![key, v],
            )?,
            None => db.execute("DELETE FROM kv WHERE key = ?1", [key])?,
        };
        if local && is_synced_key(key) {
            db.execute("INSERT INTO edits (key, at) VALUES (?1, ?2) ON CONFLICT(key) DO UPDATE SET at = excluded.at", params![key, now_ms() as i64])?;
        }
        Ok(())
    }

    /// Écriture locale (modification de l'utilisateur).
    pub fn set(&self, key: &str, value: &str) -> Result<()> {
        Self::write(&self.db(), key, Some(value), true)?;
        self.notify(vec![key.to_string()], ChangeOrigin::Local);
        Ok(())
    }

    /// Écriture locale seulement si la valeur n'a pas changé depuis la lecture (`rev` lue, ou None si
    /// la clé n'existait pas). Renvoie false si elle a changé entre-temps : relire puis réappliquer.
    pub fn set_if_rev(&self, key: &str, value: &str, rev: Option<i64>) -> Result<bool> {
        {
            let mut db = self.db();
            let tx = db.transaction()?;
            let current: Option<i64> = tx.query_row("SELECT rev FROM kv WHERE key = ?1", [key], |r| r.get(0)).optional()?;
            if current != rev {
                return Ok(false);
            }
            Self::write(&tx, key, Some(value), true)?;
            tx.commit()?;
        }
        self.notify(vec![key.to_string()], ChangeOrigin::Local);
        Ok(true)
    }

    pub fn remove(&self, key: &str) -> Result<()> {
        Self::write(&self.db(), key, None, true)?;
        self.notify(vec![key.to_string()], ChangeOrigin::Local);
        Ok(())
    }

    /// Plusieurs écritures en une transaction. `None` supprime la clé. `origin` : `Remote` pour des
    /// données reçues d'un appareil lié ou importées (les heures de modification locales ne bougent pas).
    pub fn apply(&self, pairs: &[(String, Option<String>)], origin: ChangeOrigin) -> Result<()> {
        {
            let mut db = self.db();
            let tx = db.transaction()?;
            for (k, v) in pairs {
                Self::write(&tx, k, v.as_deref(), origin == ChangeOrigin::Local)?;
            }
            tx.commit()?;
        }
        self.notify(pairs.iter().map(|(k, _)| k.clone()).collect(), origin);
        Ok(())
    }

    /// Heure (ms) de la dernière modification locale de chaque clé synchronisée.
    pub fn edit_times(&self) -> Result<HashMap<String, i64>> {
        let db = self.db();
        let mut stmt = db.prepare_cached("SELECT key, at FROM edits")?;
        let rows = stmt.query_map([], |r| Ok((r.get(0)?, r.get(1)?)))?;
        Ok(rows.collect::<rusqlite::Result<_>>()?)
    }

    /// Reprend les heures de modification d'une autre installation (migration de l'ancienne app).
    pub fn import_edit_times(&self, times: &HashMap<String, i64>) -> Result<()> {
        let mut db = self.db();
        let tx = db.transaction()?;
        for (k, at) in times.iter().filter(|(k, _)| is_synced_key(k)) {
            tx.execute("INSERT INTO edits (key, at) VALUES (?1, ?2) ON CONFLICT(key) DO UPDATE SET at = max(at, excluded.at)", params![k, at])?;
        }
        tx.commit()?;
        Ok(())
    }

    /// Toutes les entrées dont la clé commence par `prefix` (backup complet).
    pub fn entries_with_prefix(&self, prefix: &str) -> Result<Vec<(String, String)>> {
        let db = self.db();
        let mut stmt = db.prepare_cached("SELECT key, value FROM kv WHERE substr(key, 1, length(?1)) = ?1 ORDER BY key")?;
        let rows = stmt.query_map([prefix], |r| Ok((r.get(0)?, r.get(1)?)))?;
        Ok(rows.collect::<rusqlite::Result<_>>()?)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const BACKUPS: &str = "fluxerhooks:backups:v1";

    #[test]
    fn set_get_remove() {
        let s = Store::open_in_memory().unwrap();
        assert_eq!(s.get(BACKUPS).unwrap(), None);
        s.set(BACKUPS, "[]").unwrap();
        s.set("fluxerhooks:draft:v1", "{}").unwrap();
        assert_eq!(s.get(BACKUPS).unwrap().as_deref(), Some("[]"));
        assert_eq!(s.multi_get(&[BACKUPS, "absent"]).unwrap(), vec![(BACKUPS.into(), Some("[]".into())), ("absent".into(), None)]);
        assert_eq!(s.entries_with_prefix("fluxerhooks:").unwrap().len(), 2);
        assert_eq!(s.entries_with_prefix("fluxerhooks:b").unwrap().len(), 1);
        s.remove(BACKUPS).unwrap();
        assert_eq!(s.get(BACKUPS).unwrap(), None);
    }

    #[test]
    fn stale_writes_are_refused() {
        let s = Store::open_in_memory().unwrap();
        assert!(s.set_if_rev(BACKUPS, "[1]", None).unwrap());
        let seen = s.get_versioned(BACKUPS).unwrap().unwrap();
        // Un appareil lié modifie la valeur pendant que l'écran garde l'ancienne.
        s.apply(&[(BACKUPS.into(), Some("[1,2]".into()))], ChangeOrigin::Remote).unwrap();
        assert!(!s.set_if_rev(BACKUPS, "[1,3]", Some(seen.rev)).unwrap());
        assert_eq!(s.get(BACKUPS).unwrap().as_deref(), Some("[1,2]"));
        let fresh = s.get_versioned(BACKUPS).unwrap().unwrap();
        assert!(s.set_if_rev(BACKUPS, "[1,2,3]", Some(fresh.rev)).unwrap());
    }

    #[test]
    fn only_local_edits_of_synced_keys_are_dated() {
        let s = Store::open_in_memory().unwrap();
        s.apply(&[(BACKUPS.into(), Some("[]".into()))], ChangeOrigin::Remote).unwrap();
        assert!(s.edit_times().unwrap().is_empty());
        s.set("fluxerhooks:draft:v1", "{}").unwrap();
        assert!(s.edit_times().unwrap().is_empty(), "le brouillon n'est pas synchronisé");
        s.set(BACKUPS, "[1]").unwrap();
        assert!(s.edit_times().unwrap()[BACKUPS] > 0);
    }

    #[test]
    fn changes_are_announced_with_origin() {
        let s = Store::open_in_memory().unwrap();
        let mut rx = s.subscribe();
        s.set(BACKUPS, "[]").unwrap();
        s.apply(&[("fluxerhooks:folders:v1".into(), Some("[]".into()))], ChangeOrigin::Remote).unwrap();
        assert_eq!(rx.try_recv().unwrap(), StoreChange { keys: vec![BACKUPS.into()], origin: ChangeOrigin::Local });
        assert_eq!(rx.try_recv().unwrap().origin, ChangeOrigin::Remote);
    }

    #[test]
    fn persists_on_disk() {
        let dir = std::env::temp_dir().join(format!("fh-store-{}", crate::ids::uid()));
        std::fs::create_dir_all(&dir).unwrap();
        let path = dir.join("data.db");
        Store::open(&path).unwrap().set(BACKUPS, "[42]").unwrap();
        assert_eq!(Store::open(&path).unwrap().get(BACKUPS).unwrap().as_deref(), Some("[42]"));
        std::fs::remove_dir_all(dir).unwrap();
    }
}
