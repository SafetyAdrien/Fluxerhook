//! Limites documentées par Fluxer (rich embed input, corps des messages de webhook).
//!
//! Les longueurs se comptent en unités UTF-16, comme `String.length` en JavaScript et comme
//! les compteurs de l'ancienne app.

use crate::model::Embed;

pub const CONTENT: usize = 4000;
pub const USERNAME: usize = 80;
pub const AVATAR_URL: usize = 2048;
pub const EMBEDS: usize = 10;
pub const EMBED_TITLE: usize = 256;
pub const EMBED_DESCRIPTION: usize = 4096;
pub const FIELDS: usize = 25;
pub const FIELD_NAME: usize = 256;
pub const FIELD_VALUE: usize = 1024;
pub const FOOTER: usize = 2048;
pub const AUTHOR_NAME: usize = 256;
pub const URL: usize = 2048;
pub const ATTACHMENTS: usize = 10;
pub const THREAD_NAME: usize = 100;
pub const APPLIED_TAGS: usize = 5;
/// Total conseillé pour un embed (pas une limite stricte de Fluxer, utile à l'affichage).
pub const EMBED_TOTAL: usize = 6000;

/// Longueur d'un texte au sens de JavaScript (unités UTF-16).
pub fn js_len(s: &str) -> usize {
    s.encode_utf16().count()
}

/// Longueur totale du texte d'un embed.
pub fn embed_length(e: &Embed) -> usize {
    js_len(&e.title)
        + js_len(&e.description)
        + js_len(&e.footer.text)
        + js_len(&e.author.name)
        + e.fields.iter().map(|f| js_len(&f.name) + js_len(&f.value)).sum::<usize>()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn utf16_length_like_js() {
        assert_eq!(js_len("abc"), 3);
        assert_eq!(js_len("é"), 1);
        assert_eq!(js_len("🎮"), 2);
    }
}
