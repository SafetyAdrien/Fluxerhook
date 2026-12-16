//! Cœur commun de FluxerHooks, partagé par l'app Android et l'app Linux.
//!
//! Toute la logique vit ici : modèles de données, construction des messages, chiffrement,
//! synchro entre appareils, systèmes du bot et automatisations. Les interfaces (Compose)
//! ne font qu'afficher et appeler ce cœur.
//!
//! Les formats JSON (sauvegardes, modèles, backups, protocole de liaison v1) restent ceux de
//! l'ancienne app JavaScript, pour que les deux puissent cohabiter et migrer sans perte.

pub mod altcha;
pub mod app;
pub mod api;
pub mod automation;
pub mod backup;
pub mod bot_engine;
pub mod bot_runtime;
pub mod bot_systems;
pub mod browser;
pub mod color;
pub mod components;
pub mod crypto;
pub mod document;
pub mod error;
pub mod factory;
pub mod fluxer_md;
pub mod folders;
pub mod gateway;
pub mod i18n;
pub mod ids;
pub mod library;
pub mod limits;
pub mod linked_images;
pub mod markdown;
pub mod model;
pub mod net;
pub mod parse;
pub mod polls;
pub mod profile_media;
pub mod payload;
pub mod season;
pub mod secrets;
pub mod session;
pub mod storage;
pub mod templates;
pub mod sync;
pub mod update;

pub use error::{CoreError, Result};
