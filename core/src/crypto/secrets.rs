//! Transfert des comptes entre appareils : les tokens, normalement gardés dans le stockage
//! sécurisé de l'appareil, sont ajoutés au backup chiffrés en AES-256-GCM avec une clé dérivée
//! du mot de passe choisi (PBKDF2-HMAC-SHA256). Sans le mot de passe, le fichier ne révèle aucun token.
//!
//! Le format est celui de l'ancienne app : elle relit les fichiers créés ici et inversement.

use std::collections::BTreeMap;

use aes_gcm::aead::Aead;
use aes_gcm::{Aes256Gcm, KeyInit, Nonce};
use serde::{Deserialize, Serialize};
use sha2::Sha256;

use super::{from_b64, random_bytes, to_b64};
use crate::error::{CoreError, Result};

/// Itérations pour un nouveau fichier : recommandation OWASP pour PBKDF2-HMAC-SHA256
/// (l'ancienne app en utilisait 120 000 ; le nombre est enregistré dans le fichier).
pub const DEFAULT_ITERATIONS: u32 = 600_000;
/// Au-delà, un fichier (modifié ou corrompu) bloquerait l'appareil pendant de longues minutes.
pub const MAX_ITERATIONS: u32 = 10_000_000;
/// Seules ces clés de stockage sécurisé peuvent être restaurées depuis un fichier.
pub const SECRET_KEY_PREFIX: &str = "fluxerhooks_";

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct SealedSecrets {
    pub v: u32,
    pub kdf: String,
    pub iter: u32,
    pub salt: String,
    pub iv: String,
    pub data: String,
}

fn derive_key(password: &str, salt: &[u8], iter: u32) -> [u8; 32] {
    let mut key = [0u8; 32];
    pbkdf2::pbkdf2_hmac::<Sha256>(password.as_bytes(), salt, iter, &mut key);
    key
}

/// Chiffre les secrets (clé de stockage → valeur) avec le mot de passe.
pub fn seal_secrets(values: &BTreeMap<String, String>, password: &str, iterations: u32) -> Result<SealedSecrets> {
    if iterations == 0 || iterations > MAX_ITERATIONS {
        return Err(CoreError::Invalid("bad_iterations"));
    }
    let salt: [u8; 16] = random_bytes()?;
    let iv: [u8; 12] = random_bytes()?;
    let key = derive_key(password, &salt, iterations);
    let plain = serde_json::to_vec(values)?;
    let data = Aes256Gcm::new(&key.into()).encrypt(Nonce::from_slice(&iv), plain.as_slice()).map_err(|_| CoreError::BadCiphertext)?;
    Ok(SealedSecrets { v: 1, kdf: "pbkdf2-sha256".into(), iter: iterations, salt: to_b64(&salt), iv: to_b64(&iv), data: to_b64(&data) })
}

/// Déchiffre les secrets. Ne garde que les clés de FluxerHooks avec une valeur non vide.
pub fn open_secrets(sealed: &SealedSecrets, password: &str) -> Result<BTreeMap<String, String>> {
    if sealed.v != 1 || sealed.kdf != "pbkdf2-sha256" {
        return Err(CoreError::Unsupported(format!("comptes chiffrés v{} / {}", sealed.v, sealed.kdf)));
    }
    if sealed.iter == 0 || sealed.iter > MAX_ITERATIONS {
        return Err(CoreError::Invalid("bad_iterations"));
    }
    let iv = from_b64(&sealed.iv)?;
    if iv.len() != 12 {
        return Err(CoreError::BadCiphertext);
    }
    let key = derive_key(password, &from_b64(&sealed.salt)?, sealed.iter);
    let plain = Aes256Gcm::new(&key.into())
        .decrypt(Nonce::from_slice(&iv), from_b64(&sealed.data)?.as_slice())
        .map_err(|_| CoreError::WrongPassword)?;
    let values: BTreeMap<String, serde_json::Value> = serde_json::from_slice(&plain)?;
    Ok(values
        .into_iter()
        .filter(|(k, _)| k.starts_with(SECRET_KEY_PREFIX))
        .filter_map(|(k, v)| v.as_str().filter(|s| !s.is_empty()).map(|s| (k, s.to_string())))
        .collect())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn roundtrip_and_wrong_password() {
        let mut v = BTreeMap::new();
        v.insert("fluxerhooks_user_token".to_string(), "tok-é".to_string());
        let sealed = seal_secrets(&v, "mot de passe", 1000).unwrap();
        assert_eq!(sealed.iter, 1000);
        assert_eq!(open_secrets(&sealed, "mot de passe").unwrap(), v);
        assert!(matches!(open_secrets(&sealed, "autre"), Err(CoreError::WrongPassword)));
    }

    #[test]
    fn hostile_files_are_refused() {
        let mut sealed = seal_secrets(&BTreeMap::new(), "p", 1000).unwrap();
        sealed.iter = u32::MAX;
        assert!(matches!(open_secrets(&sealed, "p"), Err(CoreError::Invalid("bad_iterations"))));
        sealed.iter = 1000;
        sealed.kdf = "scrypt".into();
        assert!(matches!(open_secrets(&sealed, "p"), Err(CoreError::Unsupported(_))));
    }
}
