//! Sauvegardes de l'éditeur (`fluxerhooks:backups:v1`, même format que l'ancienne app : dossiers,
//! étiquettes et épingles sont gardés tels quels).

use serde::Serialize;
use serde_json::Value;

use crate::app::{App, BACKUPS_KEY, DocSnapshot};
use crate::error::{CoreError, Result};
use crate::model::{Backup, EditorState};

/// Résumé d'une sauvegarde pour la liste.
#[derive(Debug, Clone, PartialEq, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct BackupSummary {
    pub id: String,
    pub name: String,
    pub message_count: u32,
    pub updated_ms: i64,
    pub preview: String,
    pub pinned: bool,
    /// Dossier de la sauvegarde (absent : sans dossier).
    #[serde(skip_serializing_if = "Option::is_none")]
    pub folder: Option<String>,
}

fn ms(iso: &str) -> i64 {
    chrono::DateTime::parse_from_rfc3339(iso).map(|d| d.timestamp_millis()).unwrap_or(0)
}

fn preview(state: &EditorState) -> String {
    for m in &state.messages {
        if let Some(line) = m.content.lines().map(str::trim).find(|l| !l.is_empty()) {
            return line.chars().take(120).collect();
        }
        if let Some(e) = m.embeds.first() {
            let t = if e.title.trim().is_empty() { &e.description } else { &e.title };
            if !t.trim().is_empty() {
                return t.lines().next().unwrap_or_default().chars().take(120).collect();
            }
        }
    }
    String::new()
}

impl App {
    fn backups(&self) -> Vec<Backup> {
        self.store.get(BACKUPS_KEY).ok().flatten().and_then(|s| serde_json::from_str(&s).ok()).unwrap_or_default()
    }

    fn save_backups(&self, list: &[Backup]) -> Result<()> {
        self.store.set(BACKUPS_KEY, &serde_json::to_string(list)?)
    }

    /// Sauvegardes, épinglées d'abord puis les plus récentes.
    pub fn backup_summaries(&self) -> Vec<BackupSummary> {
        let mut out: Vec<BackupSummary> = self
            .backups()
            .iter()
            .map(|b| BackupSummary {
                id: b.id.clone(),
                name: b.name.clone(),
                message_count: b.state.messages.len() as u32,
                updated_ms: ms(b.updated_at.as_deref().unwrap_or(&b.created_at)),
                preview: preview(&b.state),
                pinned: b.pinned,
                folder: b.folder.clone(),
            })
            .collect();
        out.sort_by_key(|b| (!b.pinned, -b.updated_ms));
        out
    }

    fn editor_state(&self) -> Result<EditorState> {
        let json = self.doc_snapshot().doc_json;
        Ok(serde_json::from_str(&json)?)
    }

    /// Sauvegarde l'éditeur actuel : nouvelle sauvegarde, ou écrase `id`.
    pub fn save_backup(&self, name: &str, id: Option<&str>) -> Result<String> {
        let state = self.editor_state()?;
        let now = crate::automation::iso(chrono::Utc::now());
        let mut list = self.backups();
        let name = if name.trim().is_empty() { "Sauvegarde".to_string() } else { name.trim().to_string() };
        let id = match id.and_then(|id| list.iter_mut().find(|b| b.id == id)) {
            Some(b) => {
                b.state = state;
                b.updated_at = Some(now);
                b.id.clone()
            }
            None => {
                let b = Backup { id: crate::ids::uid(), name, created_at: now, state, ..Default::default() };
                let id = b.id.clone();
                list.insert(0, b);
                id
            }
        };
        self.save_backups(&list)?;
        Ok(id)
    }

    pub fn rename_backup(&self, id: &str, name: &str) -> Result<()> {
        let mut list = self.backups();
        let b = list.iter_mut().find(|b| b.id == id).ok_or(CoreError::Invalid("unknown_backup"))?;
        b.name = name.trim().to_string();
        self.save_backups(&list)
    }

    pub fn delete_backup(&self, id: &str) -> Result<()> {
        let mut list = self.backups();
        list.retain(|b| b.id != id);
        self.save_backups(&list)
    }

    pub fn pin_backup(&self, id: &str, pinned: bool) -> Result<()> {
        let mut list = self.backups();
        let b = list.iter_mut().find(|b| b.id == id).ok_or(CoreError::Invalid("unknown_backup"))?;
        b.pinned = pinned;
        self.save_backups(&list)
    }

    /// Charge une sauvegarde dans l'éditeur (annulable).
    pub fn load_backup(&self, id: &str) -> Result<DocSnapshot> {
        let b = self.backups().into_iter().find(|b| b.id == id).ok_or(CoreError::Invalid("unknown_backup"))?;
        let mut value: Value = serde_json::to_value(b.state)?;
        crate::document::assign_ids(&mut value);
        self.doc_edit(|d| {
            d.replace(value);
            Ok(())
        })
    }

    /// Une sauvegarde en JSON (format FluxerHooks, lisible par Discohook), sans les webhooks.
    pub fn export_backup_json(&self, id: &str) -> Result<String> {
        let b = self.backups().into_iter().find(|b| b.id == id).ok_or(CoreError::Invalid("unknown_backup"))?;
        Ok(crate::payload::export_state(&b.state, false))
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::app::AppConfig;
    use crate::secrets::MemorySecrets;
    use std::sync::Arc;

    #[test]
    fn save_list_load_rename_delete() {
        let dir = std::env::temp_dir().join(format!("fh-lib-{}", crate::ids::uid()));
        let cfg = AppConfig { data_dir: dir.join("data"), cache_dir: dir.join("cache"), platform: "linux".into(), device_name: "t".into(), can_host: false };
        let app = App::open(cfg, Arc::new(MemorySecrets::default())).unwrap();
        app.doc_edit(|d| d.set("/messages/0/content", "Bonjour tout le monde".into())).unwrap();
        let id = app.save_backup("Annonce", None).unwrap();
        let list = app.backup_summaries();
        assert_eq!(list.len(), 1);
        assert_eq!(list[0].name, "Annonce");
        assert_eq!(list[0].preview, "Bonjour tout le monde");
        app.doc_edit(|d| d.set("/messages/0/content", "autre".into())).unwrap();
        let snap = app.load_backup(&id).unwrap();
        assert!(snap.doc_json.contains("Bonjour tout le monde"));
        app.rename_backup(&id, "Nouveau nom").unwrap();
        assert_eq!(app.backup_summaries()[0].name, "Nouveau nom");
        assert!(app.export_backup_json(&id).unwrap().contains("Bonjour"));
        app.delete_backup(&id).unwrap();
        assert!(app.backup_summaries().is_empty());
    }
}
