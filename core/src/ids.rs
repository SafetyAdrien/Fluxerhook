use std::sync::atomic::{AtomicU64, Ordering};
use std::time::{SystemTime, UNIX_EPOCH};

static COUNTER: AtomicU64 = AtomicU64::new(0);

/// Millisecondes depuis l'époque Unix (0 si l'horloge est avant 1970).
pub fn now_ms() -> u64 {
    SystemTime::now().duration_since(UNIX_EPOCH).map(|d| d.as_millis() as u64).unwrap_or(0)
}

fn base36_digit(d: u8) -> char {
    (if d < 10 { b'0' + d } else { b'a' + d - 10 }) as char
}

pub fn to_base36(mut n: u64) -> String {
    if n == 0 {
        return "0".into();
    }
    let mut out = Vec::new();
    while n > 0 {
        out.push(base36_digit((n % 36) as u8));
        n /= 36;
    }
    out.iter().rev().collect()
}

/// Identifiant court, de la même forme que dans l'ancienne app :
/// horodatage + compteur + 4 caractères aléatoires, en base 36.
pub fn uid() -> String {
    let c = COUNTER.fetch_add(1, Ordering::Relaxed);
    let mut r = [0u8; 4];
    // Sans source aléatoire, le compteur suffit à garantir l'unicité sur cet appareil.
    let _ = getrandom::fill(&mut r);
    let tail: String = r.iter().map(|b| base36_digit(b % 36)).collect();
    format!("{}{}{}", to_base36(now_ms()), to_base36(c), tail)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn base36_matches_js() {
        assert_eq!(to_base36(0), "0");
        assert_eq!(to_base36(35), "z");
        assert_eq!(to_base36(36), "10");
        // (1700000000000).toString(36) en JavaScript
        assert_eq!(to_base36(1_700_000_000_000), "loyw3v28");
    }

    #[test]
    fn uids_are_unique() {
        let ids: std::collections::HashSet<_> = (0..1000).map(|_| uid()).collect();
        assert_eq!(ids.len(), 1000);
    }
}
