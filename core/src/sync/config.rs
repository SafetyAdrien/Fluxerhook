//! Données partagées entre appareils liés.
//!
//! Le brouillon en cours de l'éditeur reste propre à chaque appareil : seules les données créées
//! depuis « Données » (sauvegardes, modèles, dossiers, automatisations, systèmes du bot),
//! les paramètres et l'historique sont partagés.

/// Port du serveur local de liaison (puis les suivants s'il est pris).
pub const LINK_PORT: u16 = 47321;
pub const LINK_PORTS: [u16; 5] = [47321, 47322, 47323, 47324, 47325];

/// Clés synchronisées en un seul bloc : (clé de stockage, nom de l'entrée).
pub const WHOLE_KEYS: [(&str, &str); 2] = [("fluxerhooks:settings:v1", "settings"), ("fluxerhooks:automation-log:v1", "automation-log")];

/// Listes fusionnées élément par élément (par `id`) : (clé de stockage, nom de l'entrée).
pub const LIST_KEYS: [(&str, &str); 6] = [
    ("fluxerhooks:backups:v1", "backups"),
    ("fluxerhooks:templates:v1", "templates"),
    ("fluxerhooks:automations:v1", "automations"),
    ("fluxerhooks:folders:v1", "folders"),
    ("fluxerhooks:botsystems:v1", "botsystems"),
    ("fluxerhooks:history:v1", "history"),
];

/// Historique : fusionné étape par étape ; la position (Annuler / Rétablir) reste celle de l'appareil.
pub const HISTORY_STORAGE_KEY: &str = "fluxerhooks:history:v1";
pub const HISTORY_SYNC_MAX: usize = 150;

pub fn synced_keys() -> impl Iterator<Item = &'static str> {
    WHOLE_KEYS.iter().chain(LIST_KEYS.iter()).map(|(k, _)| *k)
}

pub fn is_synced_key(k: &str) -> bool {
    synced_keys().any(|x| x == k)
}

pub fn whole_name(storage_key: &str) -> Option<&'static str> {
    WHOLE_KEYS.iter().find(|(k, _)| *k == storage_key).map(|(_, n)| *n)
}

pub fn list_name(storage_key: &str) -> Option<&'static str> {
    LIST_KEYS.iter().find(|(k, _)| *k == storage_key).map(|(_, n)| *n)
}
