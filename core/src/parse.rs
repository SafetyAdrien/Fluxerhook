//! Lecture des URL de webhook, liens de messages, identifiants et couleurs.

use regex::Regex;
use std::sync::LazyLock;

macro_rules! re {
    ($name:ident, $pat:expr) => {
        static $name: LazyLock<Regex> = LazyLock::new(|| Regex::new($pat).expect("regex valide"));
    };
}

re!(WEBHOOK, r"webhooks/([0-9]{5,25})/([A-Za-z0-9_\-]{10,})");
re!(BOT_TARGET, r"^bot:([0-9]{5,25})$");
re!(SNOWFLAKE, r"^[0-9]{5,25}$");
re!(MESSAGE_LINK, r"channels/(?:[0-9]+|@me)/([0-9]+)/([0-9]+)");
re!(HTTP_URL, r"(?i)^https?://[^\s/$.?#].[^\s]*$");
re!(ATTACHMENT_REF, r"(?i)^attachment://[^\s]+\.(png|jpe?g|webp|gif)$");

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct WebhookRef {
    pub id: String,
    pub token: String,
}

/// Extrait l'ID et le token d'une URL de webhook Fluxer (quel que soit l'hôte).
pub fn parse_webhook_url(url: &str) -> Option<WebhookRef> {
    let c = WEBHOOK.captures(url.trim())?;
    Some(WebhookRef { id: c[1].to_string(), token: c[2].to_string() })
}

/// Destination « bot » : le bot écrit lui-même dans le salon, sans webhook.
/// Encodée en `bot:<salon>` pour rester compatible avec les sauvegardes et automatisations existantes.
pub const BOT_PREFIX: &str = "bot:";

pub fn bot_target_url(channel_id: &str) -> String {
    format!("{BOT_PREFIX}{channel_id}")
}

/// Salon visé par une destination `bot:<salon>`.
pub fn parse_bot_target(url: &str) -> Option<String> {
    BOT_TARGET.captures(url.trim()).map(|c| c[1].to_string())
}

/// Webhook valide ou salon du bot.
pub fn is_sendable_url(url: &str) -> bool {
    parse_webhook_url(url).is_some() || parse_bot_target(url).is_some()
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct MessageRef {
    pub message_id: String,
    pub channel_id: Option<String>,
}

/// Accepte un ID de message brut ou un lien Fluxer (…/channels/{serveur}/{salon}/{message}).
pub fn parse_message_ref(input: &str) -> Option<MessageRef> {
    let s = input.trim();
    if s.is_empty() {
        return None;
    }
    if SNOWFLAKE.is_match(s) {
        return Some(MessageRef { message_id: s.to_string(), channel_id: None });
    }
    let c = MESSAGE_LINK.captures(s)?;
    Some(MessageRef { message_id: c[2].to_string(), channel_id: Some(c[1].to_string()) })
}

pub fn is_snowflake(s: &str) -> bool {
    SNOWFLAKE.is_match(s.trim())
}

pub fn is_http_url(s: &str) -> bool {
    HTTP_URL.is_match(s.trim())
}

pub fn is_attachment_ref(s: &str) -> bool {
    ATTACHMENT_REF.is_match(s.trim())
}

/* ---------- Couleurs ---------- */

/// `0x4641D9` → `#4641D9`.
pub fn int_to_hex(n: Option<u32>) -> String {
    n.map(|n| format!("#{n:06X}")).unwrap_or_default()
}

/// `#4641D9`, `4641d9` ou `#46D` → entier ; None si la valeur n'est pas une couleur.
pub fn hex_to_int(hex: &str) -> Option<u32> {
    let h = hex.trim().trim_start_matches('#');
    if !h.bytes().all(|b| b.is_ascii_hexdigit()) {
        return None;
    }
    match h.len() {
        3 => u32::from_str_radix(&h.chars().flat_map(|c| [c, c]).collect::<String>(), 16).ok(),
        6 => u32::from_str_radix(h, 16).ok(),
        _ => None,
    }
}

fn rgb(n: u32) -> (f64, f64, f64) {
    (((n >> 16) & 255) as f64, ((n >> 8) & 255) as f64, (n & 255) as f64)
}

/// Mélange une couleur avec du blanc (amount > 0) ou du noir (amount < 0), amount entre -1 et 1.
pub fn shade(hex: &str, amount: f64) -> String {
    let (r, g, b) = rgb(hex_to_int(hex).unwrap_or(0));
    let t = if amount < 0.0 { 0.0 } else { 255.0 };
    let p = amount.abs().min(1.0);
    let mix = |c: f64| ((t - c) * p + c).round() as u32;
    format!("#{:02x}{:02x}{:02x}", mix(r), mix(g), mix(b))
}

pub fn with_alpha(hex: &str, alpha: f64) -> String {
    let (r, g, b) = rgb(hex_to_int(hex).unwrap_or(0));
    format!("rgba({r},{g},{b},{alpha})")
}

/// Texte lisible (noir ou blanc) sur un fond donné.
pub fn readable_on(hex: &str) -> &'static str {
    let (r, g, b) = rgb(hex_to_int(hex).unwrap_or(0));
    if (r * 299.0 + g * 587.0 + b * 114.0) / 1000.0 > 150.0 { "#111214" } else { "#FFFFFF" }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn webhook_urls() {
        let r = parse_webhook_url(" https://api.fluxer.app/v1/webhooks/123456789/AbC_def-0123456 ").unwrap();
        assert_eq!(r.id, "123456789");
        assert_eq!(r.token, "AbC_def-0123456");
        assert!(parse_webhook_url("https://x/webhooks/12/short").is_none());
        assert!(is_sendable_url("bot:1234567"));
        assert!(!is_sendable_url("bot:12"));
    }

    #[test]
    fn message_refs() {
        assert_eq!(parse_message_ref("123456").unwrap().message_id, "123456");
        let r = parse_message_ref("https://web.fluxer.app/channels/111111/222222/333333").unwrap();
        assert_eq!(r.channel_id.as_deref(), Some("222222"));
        assert_eq!(r.message_id, "333333");
        assert!(parse_message_ref("https://web.fluxer.app/channels/@me/222222/333333").is_some());
        assert!(parse_message_ref("nope").is_none());
        // \d en Unicode accepterait ces chiffres arabes-indiens : pas ici.
        assert!(parse_message_ref("١٢٣٤٥٦").is_none());
    }

    #[test]
    fn urls() {
        assert!(is_http_url("https://fluxer.app/x"));
        assert!(!is_http_url("javascript:alert(1)"));
        assert!(is_attachment_ref("attachment://image.PNG"));
        assert!(!is_attachment_ref("attachment://image.svg"));
    }

    #[test]
    fn colors() {
        assert_eq!(int_to_hex(Some(0x4641d9)), "#4641D9");
        assert_eq!(int_to_hex(Some(0xff)), "#0000FF");
        assert_eq!(hex_to_int("#46d"), Some(0x4466dd));
        assert_eq!(hex_to_int("zzzzzz"), None);
        assert_eq!(shade("#4641D9", -0.15), "#3c37b8");
        assert_eq!(with_alpha("#4641D9", 0.22), "rgba(70,65,217,0.22)");
        assert_eq!(readable_on("#FFFFFF"), "#111214");
        assert_eq!(readable_on("#4641D9"), "#FFFFFF");
    }
}
