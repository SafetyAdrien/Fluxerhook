//! Solveur ALTCHA v2 (preuve de travail PBKDF2), le CAPTCHA de connexion de Fluxer.
//!
//! Pour counter = 0, 1, 2… on dérive `PBKDF2(nonce ‖ uint32_be(counter), sel, coût, longueur)`
//! jusqu'à ce que la clé (en hexadécimal) commence par `keyPrefix`. Le calcul est réparti sur
//! tous les cœurs. Un seul solveur pour Android et Linux (avant : Kotlin d'un côté, worker Node de l'autre).

use std::sync::Arc;
use std::sync::Mutex;
use std::sync::atomic::{AtomicBool, AtomicU64, AtomicUsize, Ordering};
use std::time::{Duration, Instant};

use base64::Engine;
use serde_json::{Map, Value, json};
use sha2::{Sha256, Sha384, Sha512};

use crate::error::{CoreError, Result};

/// Fluxer tire le compteur dans [max_counter / 2, max_counter] (1000 par défaut) : cette plage
/// est explorée d'abord, puis le début, puis la suite (toujours exhaustif).
pub const HINT_LO: u64 = 500;
pub const HINT_HI: u64 = 1000;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Algorithm {
    Sha256,
    Sha384,
    Sha512,
}

impl Algorithm {
    pub fn parse(s: &str) -> Result<Self> {
        match s {
            "PBKDF2/SHA-256" => Ok(Self::Sha256),
            "PBKDF2/SHA-384" => Ok(Self::Sha384),
            "PBKDF2/SHA-512" => Ok(Self::Sha512),
            other => Err(CoreError::Unsupported(format!("algorithme de CAPTCHA {other}"))),
        }
    }

    fn derive(self, password: &[u8], salt: &[u8], cost: u32, out: &mut [u8]) {
        match self {
            Self::Sha256 => pbkdf2::pbkdf2_hmac::<Sha256>(password, salt, cost, out),
            Self::Sha384 => pbkdf2::pbkdf2_hmac::<Sha384>(password, salt, cost, out),
            Self::Sha512 => pbkdf2::pbkdf2_hmac::<Sha512>(password, salt, cost, out),
        }
    }
}

/// Paramètres d'un défi, lus depuis `challenge.parameters`.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Params {
    pub algorithm: Algorithm,
    pub nonce: Vec<u8>,
    pub salt: Vec<u8>,
    pub cost: u32,
    pub key_length: usize,
    /// Préfixe attendu, en hexadécimal minuscule (longueur paire ou impaire).
    pub key_prefix: String,
}

impl Params {
    pub fn from_challenge(challenge: &Value) -> Result<Self> {
        let p = challenge.get("parameters").ok_or(CoreError::Invalid("altcha_parameters"))?;
        let s = |k: &str| p.get(k).and_then(Value::as_str).ok_or(CoreError::Invalid("altcha_parameters"));
        let cost = p.get("cost").and_then(Value::as_u64).filter(|c| (1..=u32::MAX as u64).contains(c)).ok_or(CoreError::Invalid("altcha_cost"))?;
        let key_length = p.get("keyLength").and_then(Value::as_u64).unwrap_or(32);
        if !(1..=128).contains(&key_length) {
            return Err(CoreError::Invalid("altcha_key_length"));
        }
        let key_prefix = s("keyPrefix")?.to_ascii_lowercase();
        if key_prefix.len() > key_length as usize * 2 || !key_prefix.bytes().all(|b| b.is_ascii_hexdigit()) {
            return Err(CoreError::Invalid("altcha_key_prefix"));
        }
        let hex = |k: &str| s(k).and_then(|v| hex::decode(v).map_err(|_| CoreError::Invalid("altcha_hex")));
        Ok(Self {
            algorithm: Algorithm::parse(s("algorithm")?)?,
            nonce: hex("nonce")?,
            salt: hex("salt")?,
            cost: cost as u32,
            key_length: key_length as usize,
            key_prefix,
        })
    }
}

pub struct SolveOptions<'a> {
    /// 0 : autant de fils que de cœurs (16 au plus).
    pub threads: usize,
    pub timeout: Duration,
    /// Mis à `true` par l'interface (bouton Annuler) pour arrêter le calcul.
    pub cancel: Option<Arc<AtomicBool>>,
    /// Nombre de tentatives, appelé environ toutes les 100 ms depuis le fil appelant.
    pub on_progress: Option<&'a dyn Fn(u64)>,
}

impl Default for SolveOptions<'_> {
    fn default() -> Self {
        Self { threads: 0, timeout: Duration::from_secs(180), cancel: None, on_progress: None }
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Solution {
    pub counter: u32,
    pub derived_key: String,
    pub tries: u64,
    pub elapsed_ms: u64,
}

/// Ordre d'exploration : plage probable [HINT_LO, HINT_HI], puis [0, HINT_LO), puis la suite.
pub fn counter_at(i: u64) -> u64 {
    let span = HINT_HI - HINT_LO + 1;
    if i < span {
        HINT_LO + i
    } else if i < span + HINT_LO {
        i - span
    } else {
        i
    }
}

struct Prefix {
    bytes: Vec<u8>,
    odd_nibble: Option<u8>,
}

impl Prefix {
    fn new(hex_prefix: &str) -> Self {
        let even = hex_prefix.len() - hex_prefix.len() % 2;
        let bytes = hex::decode(&hex_prefix[..even]).unwrap_or_default();
        let odd_nibble = (hex_prefix.len() % 2 == 1).then(|| u8::from_str_radix(&hex_prefix[even..], 16).unwrap_or(0));
        Self { bytes, odd_nibble }
    }

    fn matches(&self, key: &[u8]) -> bool {
        key.starts_with(&self.bytes) && self.odd_nibble.is_none_or(|n| key.get(self.bytes.len()).is_some_and(|b| b >> 4 == n))
    }
}

/// Cherche le compteur du défi. Bloque le fil appelant jusqu'au résultat.
pub fn solve(params: &Params, opts: &SolveOptions) -> Result<Solution> {
    let threads = match opts.threads {
        0 => std::thread::available_parallelism().map(|n| n.get()).unwrap_or(2).min(16),
        n => n.min(64),
    };
    let prefix = Prefix::new(&params.key_prefix);
    let next = AtomicU64::new(0);
    let tries = AtomicU64::new(0);
    let stop = AtomicBool::new(false);
    let active = AtomicUsize::new(threads);
    let found: Mutex<Option<(u32, Vec<u8>)>> = Mutex::new(None);
    let t0 = Instant::now();
    let mut outcome: Option<CoreError> = None;

    std::thread::scope(|scope| {
        for _ in 0..threads {
            scope.spawn(|| {
                let mut pwd = params.nonce.clone();
                pwd.extend_from_slice(&[0; 4]);
                let at = params.nonce.len();
                let mut key = vec![0u8; params.key_length];
                while !stop.load(Ordering::Relaxed) {
                    let counter = counter_at(next.fetch_add(1, Ordering::Relaxed));
                    if counter > u32::MAX as u64 {
                        break;
                    }
                    pwd[at..].copy_from_slice(&(counter as u32).to_be_bytes());
                    params.algorithm.derive(&pwd, &params.salt, params.cost, &mut key);
                    tries.fetch_add(1, Ordering::Relaxed);
                    if prefix.matches(&key) {
                        let mut f = found.lock().unwrap_or_else(|e| e.into_inner());
                        if f.is_none() {
                            *f = Some((counter as u32, key.clone()));
                        }
                        stop.store(true, Ordering::Relaxed);
                        break;
                    }
                }
                active.fetch_sub(1, Ordering::Release);
            });
        }
        // Fil appelant : progression, annulation et délai maximal.
        while active.load(Ordering::Acquire) > 0 {
            std::thread::sleep(Duration::from_millis(100));
            if stop.load(Ordering::Relaxed) {
                continue;
            }
            if opts.cancel.as_ref().is_some_and(|c| c.load(Ordering::Relaxed)) {
                outcome = Some(CoreError::Cancelled);
                stop.store(true, Ordering::Relaxed);
            } else if t0.elapsed() > opts.timeout {
                outcome = Some(CoreError::Timeout);
                stop.store(true, Ordering::Relaxed);
            } else if let Some(cb) = opts.on_progress {
                cb(tries.load(Ordering::Relaxed));
            }
        }
    });

    let found = found.into_inner().unwrap_or_else(|e| e.into_inner());
    match (found, outcome) {
        (Some((counter, key)), _) => Ok(Solution {
            counter,
            derived_key: hex::encode(key),
            tries: tries.load(Ordering::Relaxed),
            elapsed_ms: t0.elapsed().as_millis() as u64,
        }),
        (None, Some(e)) => Err(e),
        (None, None) => Err(CoreError::Unsupported("CAPTCHA insoluble".into())),
    }
}

/// Valeur de l'en-tête `X-Captcha-Token` : base64 du JSON { challenge, solution }.
/// Les paramètres sont renvoyés tels que reçus (même ordre des clés).
pub fn token(challenge: &Value, sol: &Solution) -> String {
    let mut ch = Map::new();
    ch.insert("parameters".into(), challenge.get("parameters").cloned().unwrap_or(Value::Null));
    if let Some(sig) = challenge.get("signature") {
        ch.insert("signature".into(), sig.clone());
    }
    let body = json!({
        "challenge": Value::Object(ch),
        "solution": { "counter": sol.counter, "derivedKey": sol.derived_key, "time": sol.elapsed_ms },
    });
    base64::engine::general_purpose::STANDARD.encode(body.to_string())
}

/// Résout un défi reçu de Fluxer et renvoie le jeton à envoyer.
pub fn solve_challenge(challenge: &Value, opts: &SolveOptions) -> Result<String> {
    let params = Params::from_challenge(challenge)?;
    Ok(token(challenge, &solve(&params, opts)?))
}

#[cfg(test)]
mod tests {
    use super::*;

    fn challenge_for(counter: u32, prefix_len: usize) -> Value {
        let nonce = "00112233445566778899aabbccddeeff";
        let salt = "a1b2c3d4e5f60718";
        let mut pwd = hex::decode(nonce).unwrap();
        pwd.extend_from_slice(&counter.to_be_bytes());
        let mut key = [0u8; 32];
        pbkdf2::pbkdf2_hmac::<Sha256>(&pwd, &hex::decode(salt).unwrap(), 50, &mut key);
        let prefix = &hex::encode(key)[..prefix_len];
        json!({ "parameters": { "algorithm": "PBKDF2/SHA-256", "nonce": nonce, "salt": salt, "cost": 50, "keyLength": 32, "keyPrefix": prefix }, "signature": "sig" })
    }

    #[test]
    fn exploration_order_covers_everything_once() {
        let first: Vec<u64> = (0..1501).map(counter_at).collect();
        let mut sorted = first.clone();
        sorted.sort();
        assert_eq!(sorted, (0..1501).collect::<Vec<_>>());
        assert_eq!(counter_at(0), 500);
        assert_eq!(counter_at(501), 0);
        assert_eq!(counter_at(5000), 5000);
    }

    #[test]
    fn finds_the_counter() {
        let ch = challenge_for(1234, 7);
        let params = Params::from_challenge(&ch).unwrap();
        let sol = solve(&params, &SolveOptions::default()).unwrap();
        assert!(sol.derived_key.starts_with(&params.key_prefix));
        let tok = token(&ch, &sol);
        let decoded: Value = serde_json::from_slice(&base64::engine::general_purpose::STANDARD.decode(tok).unwrap()).unwrap();
        assert_eq!(decoded["challenge"]["signature"], "sig");
        assert_eq!(decoded["solution"]["counter"], sol.counter);
        // Ordre des paramètres conservé (la signature du serveur porte dessus).
        let keys: Vec<&String> = decoded["challenge"]["parameters"].as_object().unwrap().keys().collect();
        assert_eq!(keys, ["algorithm", "nonce", "salt", "cost", "keyLength", "keyPrefix"]);
    }

    #[test]
    fn odd_length_prefix() {
        let p = Prefix::new("abc");
        assert!(p.matches(&[0xab, 0xcd]));
        assert!(!p.matches(&[0xab, 0xdc]));
        assert!(!p.matches(&[0xab]));
    }

    #[test]
    fn cancel_stops_the_search() {
        // Préfixe impossible à trouver rapidement : seule l'annulation arrête le calcul.
        let mut ch = challenge_for(1, 2);
        ch["parameters"]["keyPrefix"] = "0000000000000000".into();
        let params = Params::from_challenge(&ch).unwrap();
        let cancel = Arc::new(AtomicBool::new(false));
        let c2 = cancel.clone();
        let t = std::thread::spawn(move || {
            std::thread::sleep(Duration::from_millis(250));
            c2.store(true, Ordering::Relaxed);
        });
        let r = solve(&params, &SolveOptions { cancel: Some(cancel), ..Default::default() });
        t.join().unwrap();
        assert!(matches!(r, Err(CoreError::Cancelled)));
    }

    #[test]
    fn rejects_bad_parameters() {
        let mut ch = challenge_for(1, 4);
        ch["parameters"]["algorithm"] = "MD5".into();
        assert!(matches!(Params::from_challenge(&ch), Err(CoreError::Unsupported(_))));
        ch["parameters"]["algorithm"] = "PBKDF2/SHA-256".into();
        ch["parameters"]["keyPrefix"] = "xyz".into();
        assert!(Params::from_challenge(&ch).is_err());
    }
}
