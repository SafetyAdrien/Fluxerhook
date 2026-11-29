//! Chiffrement : messages entre appareils liés (`link`) et transfert des comptes (`secrets`).

pub mod link;
pub mod secrets;

use base64::Engine;
use base64::alphabet;
use base64::engine::{DecodePaddingMode, GeneralPurpose, GeneralPurposeConfig};

use crate::error::{CoreError, Result};

/// Octets aléatoires du système (CSPRNG). Sans source aléatoire, rien ne doit être chiffré.
pub fn random_bytes<const N: usize>() -> Result<[u8; N]> {
    let mut b = [0u8; N];
    getrandom::fill(&mut b).map_err(|e| CoreError::Unsupported(format!("aléatoire indisponible : {e}")))?;
    Ok(b)
}

const LENIENT: GeneralPurposeConfig = GeneralPurposeConfig::new()
    .with_encode_padding(false)
    .with_decode_padding_mode(DecodePaddingMode::Indifferent)
    .with_decode_allow_trailing_bits(true);
const URL_NO_PAD: GeneralPurpose = GeneralPurpose::new(&alphabet::URL_SAFE, LENIENT);
const STD_PADDED: GeneralPurpose = GeneralPurpose::new(
    &alphabet::STANDARD,
    GeneralPurposeConfig::new()
        .with_encode_padding(true)
        .with_decode_padding_mode(DecodePaddingMode::Indifferent)
        .with_decode_allow_trailing_bits(true),
);

/// Base64 « URL » sans `=` (format des codes de liaison et des messages chiffrés).
pub fn to_b64url(bytes: &[u8]) -> String {
    URL_NO_PAD.encode(bytes)
}

/// Décodage tolérant, comme l'ancienne app : les caractères hors alphabet sont ignorés.
pub fn from_b64url(s: &str) -> Result<Vec<u8>> {
    let clean: String = s.chars().filter(|c| c.is_ascii_alphanumeric() || *c == '-' || *c == '_').collect();
    URL_NO_PAD.decode(clean).map_err(|_| CoreError::BadCiphertext)
}

/// Base64 standard avec `=` (format des comptes chiffrés dans les backups).
pub fn to_b64(bytes: &[u8]) -> String {
    STD_PADDED.encode(bytes)
}

pub fn from_b64(s: &str) -> Result<Vec<u8>> {
    let clean: String = s.chars().filter(|c| c.is_ascii_alphanumeric() || *c == '+' || *c == '/').collect();
    STD_PADDED.decode(clean).map_err(|_| CoreError::BadCiphertext)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn base64_variants() {
        let data = [0xfbu8, 0xff, 0x00, 0x10];
        assert_eq!(to_b64url(&data), "-_8AEA");
        assert_eq!(to_b64(&data), "+/8AEA==");
        assert_eq!(from_b64url("-_8A\nEA").unwrap(), data);
        assert_eq!(from_b64("+/8AEA").unwrap(), data);
    }
}
