//! Synchronisation entre appareils liés (protocole de liaison v1, compatible avec l'ancienne app).
//!
//! - [`config`] : clés de stockage synchronisées ;
//! - [`model`] : découpage des données en entrées, reconstruction et empreintes ;
//! - [`engine`] : liaison, index, synchro (la plus récente gagne, anti-rejeu) ;
//! - [`live`] : connexion en direct (WebSocket) entre appareils liés ;
//! - [`transport`] : client et serveur du réseau local, recherche des appareils.

pub mod config;
pub mod engine;
pub mod live;
pub mod model;
pub mod transport;
