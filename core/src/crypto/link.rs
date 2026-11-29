//! Messages chiffrés entre appareils liés : AES-256-GCM, lié à son usage par les données
//! associées (AAD : la route ou le type de message), pour qu'il ne puisse pas être rejoué ailleurs.
//!
//! Format (protocole de liaison v1, identique à l'ancienne app) : `<iv>.<chiffré+tag>`,
//! chacun en base64 URL sans `=`, le clair étant le JSON de l'objet.

use aes_gcm::aead::{Aead, Payload};
use aes_gcm::{Aes256Gcm, KeyInit, Nonce};
use serde::Serialize;
use serde::de::DeserializeOwned;

use super::{from_b64url, random_bytes, to_b64url};
use crate::error::{CoreError, Result};

/// Clé de liaison (32 octets).
pub type LinkKey = [u8; 32];

pub fn random_key() -> Result<LinkKey> {
    random_bytes()
}

/// Clé lue depuis son encodage base64 URL ; refusée si elle ne fait pas 32 octets.
pub fn key_from_b64url(s: &str) -> Result<LinkKey> {
    from_b64url(s)?.try_into().map_err(|_| CoreError::BadCiphertext)
}

fn cipher(key: &LinkKey) -> Aes256Gcm {
    Aes256Gcm::new(key.into())
}

/// Chiffre la valeur (sérialisée en JSON) pour l'usage `aad`.
pub fn seal<T: Serialize + ?Sized>(key: &LinkKey, obj: &T, aad: &str) -> Result<String> {
    let iv: [u8; 12] = random_bytes()?;
    let plain = serde_json::to_vec(obj)?;
    let data = cipher(key)
        .encrypt(Nonce::from_slice(&iv), Payload { msg: &plain, aad: aad.as_bytes() })
        .map_err(|_| CoreError::BadCiphertext)?;
    Ok(format!("{}.{}", to_b64url(&iv), to_b64url(&data)))
}

/// Déchiffre un message de [`seal`] ; échoue si la clé, l'usage ou le contenu ne correspondent pas.
pub fn open<T: DeserializeOwned>(key: &LinkKey, text: &str, aad: &str) -> Result<T> {
    let (iv, data) = text.split_once('.').ok_or(CoreError::BadCiphertext)?;
    let iv = from_b64url(iv)?;
    if iv.len() != 12 {
        return Err(CoreError::BadCiphertext);
    }
    let data = from_b64url(data)?;
    let plain = cipher(key)
        .decrypt(Nonce::from_slice(&iv), Payload { msg: &data, aad: aad.as_bytes() })
        .map_err(|_| CoreError::BadCiphertext)?;
    Ok(serde_json::from_slice(&plain)?)
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::{Value, json};

    #[test]
    fn seal_open_roundtrip() {
        let key = random_key().unwrap();
        let msg = json!({ "d": "device", "ts": 1, "texte": "é🎮" });
        let sealed = seal(&key, &msg, "/fluxerhooks/sync/index").unwrap();
        let back: Value = open(&key, &sealed, "/fluxerhooks/sync/index").unwrap();
        assert_eq!(back, msg);
    }

    #[test]
    fn wrong_aad_or_key_is_rejected() {
        let key = random_key().unwrap();
        let sealed = seal(&key, &json!(1), "pair").unwrap();
        assert!(matches!(open::<Value>(&key, &sealed, "pair-ok"), Err(CoreError::BadCiphertext)));
        let other = random_key().unwrap();
        assert!(matches!(open::<Value>(&other, &sealed, "pair"), Err(CoreError::BadCiphertext)));
        assert!(open::<Value>(&key, "garbage", "pair").is_err());
    }
}
