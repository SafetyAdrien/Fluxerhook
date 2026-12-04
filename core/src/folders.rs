//! Dossiers de la bibliothèque (`fluxerhooks:folders:v1`, format de l'ancienne app) : on y range
//! sauvegardes et modèles personnels ; supprimer un dossier remet ses éléments « sans dossier ».

use crate::app::{App, BACKUPS_KEY, TEMPLATES_KEY};
use crate::error::{CoreError, Result};
use crate::model::{Backup, Folder, Template};

pub const FOLDERS_KEY: &str = "fluxerhooks:folders:v1";

impl App {
    /// Dossiers, dans l'ordre de création.
    pub fn folders(&self) -> Vec<Folder> {
        self.store.get(FOLDERS_KEY).ok().flatten().and_then(|s| serde_json::from_str(&s).ok()).unwrap_or_default()
    }

    fn save_folders(&self, list: &[Folder]) -> Result<()> {
        self.store.set(FOLDERS_KEY, &serde_json::to_string(list)?)
    }

    /// Nouveau dossier ; renvoie son id.
    pub fn create_folder(&self, name: &str, color: &str) -> Result<String> {
        let name = name.trim();
        if name.is_empty() {
            return Err(CoreError::Invalid("empty_folder_name"));
        }
        let mut list = self.folders();
        let f = Folder {
            id: crate::ids::uid(),
            name: name.chars().take(60).collect(),
            color: color.trim().to_string(),
            created_at: crate::automation::iso(chrono::Utc::now()),
            ..Default::default()
        };
        let id = f.id.clone();
        list.push(f);
        self.save_folders(&list)?;
        Ok(id)
    }

    /// Renomme un dossier (et change sa couleur si elle est donnée).
    pub fn rename_folder(&self, id: &str, name: &str, color: Option<&str>) -> Result<()> {
        let mut list = self.folders();
        let f = list.iter_mut().find(|f| f.id == id).ok_or(CoreError::Invalid("unknown_folder"))?;
        if !name.trim().is_empty() {
            f.name = name.trim().chars().take(60).collect();
        }
        if let Some(c) = color {
            f.color = c.trim().to_string();
        }
        self.save_folders(&list)
    }

    /// Supprime un dossier : ses sauvegardes et modèles restent, sans dossier.
    pub fn delete_folder(&self, id: &str) -> Result<()> {
        let mut list = self.folders();
        list.retain(|f| f.id != id);
        self.save_folders(&list)?;
        let mut backups: Vec<Backup> = self.read_key(BACKUPS_KEY);
        if backups.iter().any(|b| b.folder.as_deref() == Some(id)) {
            for b in backups.iter_mut().filter(|b| b.folder.as_deref() == Some(id)) {
                b.folder = None;
            }
            self.store.set(BACKUPS_KEY, &serde_json::to_string(&backups)?)?;
        }
        let mut templates: Vec<Template> = self.read_key(TEMPLATES_KEY);
        if templates.iter().any(|t| t.folder.as_deref() == Some(id)) {
            for t in templates.iter_mut().filter(|t| t.folder.as_deref() == Some(id)) {
                t.folder = None;
            }
            self.store.set(TEMPLATES_KEY, &serde_json::to_string(&templates)?)?;
        }
        Ok(())
    }

    /// Range une sauvegarde (`kind` = "backup") ou un modèle personnel ("template") dans un
    /// dossier, ou hors dossier (`folder` absent).
    pub fn set_item_folder(&self, kind: &str, id: &str, folder: Option<&str>) -> Result<()> {
        let folder = folder.filter(|f| !f.is_empty()).map(str::to_string);
        if let Some(f) = &folder
            && !self.folders().iter().any(|x| &x.id == f)
        {
            return Err(CoreError::Invalid("unknown_folder"));
        }
        match kind {
            "backup" => {
                let mut list: Vec<Backup> = self.read_key(BACKUPS_KEY);
                let b = list.iter_mut().find(|b| b.id == id).ok_or(CoreError::Invalid("unknown_backup"))?;
                b.folder = folder;
                self.store.set(BACKUPS_KEY, &serde_json::to_string(&list)?)
            }
            "template" => {
                let mut list: Vec<Template> = self.read_key(TEMPLATES_KEY);
                let t = list.iter_mut().find(|t| t.id == id).ok_or(CoreError::Invalid("unknown_template"))?;
                t.folder = folder;
                self.store.set(TEMPLATES_KEY, &serde_json::to_string(&list)?)
            }
            _ => Err(CoreError::Invalid("unknown_kind")),
        }
    }

    /// Épingle ou désépingle un modèle personnel.
    pub fn pin_template(&self, id: &str, pinned: bool) -> Result<()> {
        let mut list: Vec<Template> = self.read_key(TEMPLATES_KEY);
        let t = list.iter_mut().find(|t| t.id == id).ok_or(CoreError::Invalid("unknown_template"))?;
        t.pinned = pinned;
        self.store.set(TEMPLATES_KEY, &serde_json::to_string(&list)?)
    }

    fn read_key<T: serde::de::DeserializeOwned>(&self, key: &str) -> Vec<T> {
        self.store.get(key).ok().flatten().and_then(|s| serde_json::from_str(&s).ok()).unwrap_or_default()
    }
}

#[cfg(test)]
mod tests {
    use crate::app::{App, AppConfig, BACKUPS_KEY};
    use crate::secrets::MemorySecrets;
    use std::sync::Arc;

    fn app() -> Arc<App> {
        let dir = std::env::temp_dir().join(format!("fh-folders-{}", crate::ids::uid()));
        let cfg = AppConfig { data_dir: dir.join("data"), cache_dir: dir.join("cache"), platform: "linux".into(), device_name: "t".into(), can_host: false };
        App::open(cfg, Arc::new(MemorySecrets::default())).unwrap()
    }

    #[test]
    fn folders_create_move_delete() {
        let a = app();
        let id = a.save_backup("Annonce", None).unwrap();
        let f = a.create_folder("Serveur", "#4641D9").unwrap();
        assert!(a.create_folder("  ", "").is_err(), "nom vide refusé");
        a.set_item_folder("backup", &id, Some(&f)).unwrap();
        assert_eq!(a.backup_summaries()[0].folder.as_deref(), Some(f.as_str()));
        assert!(a.set_item_folder("backup", &id, Some("inconnu")).is_err());
        a.rename_folder(&f, "Mon serveur", Some("#16A34A")).unwrap();
        assert_eq!(a.folders()[0].name, "Mon serveur");
        assert_eq!(a.folders()[0].color, "#16A34A");
        a.delete_folder(&f).unwrap();
        assert!(a.folders().is_empty());
        assert_eq!(a.backup_summaries()[0].folder, None, "élément remis hors dossier");
        assert!(a.store.get(BACKUPS_KEY).unwrap().unwrap().contains("Annonce"));
    }

    #[test]
    fn templates_folder_and_pin() {
        let a = app();
        let t = a.save_template("Règles", "").unwrap();
        let f = a.create_folder("Modèles", "").unwrap();
        a.set_item_folder("template", &t, Some(&f)).unwrap();
        a.pin_template(&t, true).unwrap();
        let s = a.template_summaries().into_iter().find(|x| x.id == t).unwrap();
        assert_eq!(s.folder.as_deref(), Some(f.as_str()));
        assert!(s.pinned);
    }
}
