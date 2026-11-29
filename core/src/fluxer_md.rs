//! Markdown de Fluxer, à l'identique : l'analyseur Rust de Fluxer (`vendor/fluxer_markdown_parser`,
//! copie non modifiée) et, autour de lui, le même traitement que l'application web de Fluxer
//! (`fluxer_app/src/features/messaging/utils/markdown/parser/MarkdownParserWasm.ts`), porté ici :
//!
//! 1. contexte émoji (`buildEmojiContext`) : émojis Unicode repérés dans le texte et codes courts
//!    (`:smile:`, tons de peau), d'après les données d'émojis de Fluxer (`UnicodeEmojis.ts`) ;
//! 2. options selon l'emplacement du texte (`MarkdownParserFlags.ts`) ;
//! 3. nettoyage des liens (`cleanNode`, `UrlUtils.ts`), fusion des textes et `flattenAST` (`AstUtils.ts`) ;
//! 4. affichage « jumbo » des émojis seuls (`JumboDetector.ts`).
//!
//! Sortie : l'arbre JSON de Fluxer (`{"type":"Strong","children":[…]}`…), rendu par l'interface.

use std::collections::HashMap;
use std::sync::LazyLock;

use fluxer_markdown_parser::ParserFlags;
use regex::Regex;
use serde::Deserialize;
use serde_json::{Map, Value, json};

/* ---------- Contextes (MarkdownParserFlags.ts) ---------- */

/// Emplacement du texte, comme `MarkdownContext` de Fluxer.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum MdContext {
    /// Contenu d'un message (émojis seuls en grand).
    StandardWithJumbo,
    /// Comme le contenu, sans grands émojis.
    StandardWithoutJumbo,
    /// Titre d'embed, nom de champ, auteur : en ligne seulement.
    RestrictedInlineReply,
    /// Description d'embed, valeur de champ : tout sauf les tableaux.
    RestrictedEmbedDescription,
}

const STANDARD_FLAGS: u32 = ParserFlags::ALLOW_SPOILERS
    | ParserFlags::ALLOW_HEADINGS
    | ParserFlags::ALLOW_LISTS
    | ParserFlags::ALLOW_CODE_BLOCKS
    | ParserFlags::ALLOW_MASKED_LINKS
    | ParserFlags::ALLOW_COMMAND_MENTIONS
    | ParserFlags::ALLOW_GUILD_NAVIGATIONS
    | ParserFlags::ALLOW_USER_MENTIONS
    | ParserFlags::ALLOW_ROLE_MENTIONS
    | ParserFlags::ALLOW_CHANNEL_MENTIONS
    | ParserFlags::ALLOW_EVERYONE_MENTIONS
    | ParserFlags::ALLOW_BLOCKQUOTES
    | ParserFlags::ALLOW_MULTILINE_BLOCKQUOTES
    | ParserFlags::ALLOW_SUBTEXT
    | ParserFlags::ALLOW_TABLES
    | ParserFlags::ALLOW_ALERTS
    | ParserFlags::ALLOW_AUTOLINKS;

pub fn flags_for(ctx: MdContext) -> u32 {
    match ctx {
        MdContext::StandardWithJumbo | MdContext::StandardWithoutJumbo => STANDARD_FLAGS,
        MdContext::RestrictedInlineReply => {
            STANDARD_FLAGS
                & !(ParserFlags::ALLOW_BLOCKQUOTES
                    | ParserFlags::ALLOW_MULTILINE_BLOCKQUOTES
                    | ParserFlags::ALLOW_TABLES
                    | ParserFlags::ALLOW_ALERTS
                    | ParserFlags::ALLOW_HEADINGS
                    | ParserFlags::ALLOW_LISTS)
        }
        MdContext::RestrictedEmbedDescription => STANDARD_FLAGS & !ParserFlags::ALLOW_TABLES,
    }
}

/* ---------- Données d'émojis (UnicodeEmojis.ts) ---------- */

const EMOJI_DATA: &str = include_str!("../../vendor/fluxer_emoji_data/emojis.json");

/// Modificateurs de ton de peau 1 à 5 (🏻 à 🏿).
pub const SKIN_TONE_SURROGATES: [&str; 5] = ["\u{1F3FB}", "\u{1F3FC}", "\u{1F3FD}", "\u{1F3FE}", "\u{1F3FF}"];
const EYE_IN_SPEECH_BUBBLE_FULLY_QUALIFIED: &str = "\u{1F441}\u{FE0F}\u{200D}\u{1F5E8}\u{FE0F}";
const HAIR_COMPONENT_NAMES: [(&str, &str); 4] = [("\u{1F9B0}", "red_hair"), ("\u{1F9B1}", "curly_hair"), ("\u{1F9B3}", "white_hair"), ("\u{1F9B2}", "bald")];
const PLAINTEXT_SYMBOLS: [&str; 6] = ["™", "™\u{FE0F}", "©", "©\u{FE0F}", "®", "®\u{FE0F}"];
const SPECIAL_SHORTCODES: [&str; 3] = ["tm", "copyright", "registered"];

#[derive(Deserialize)]
struct RawSkin {
    #[serde(default)]
    names: Vec<String>,
    surrogates: String,
}

#[derive(Deserialize)]
struct RawEmoji {
    names: Vec<String>,
    surrogates: String,
    #[serde(default)]
    keywords: Vec<String>,
    #[serde(default)]
    skins: Vec<RawSkin>,
    #[serde(default, rename = "hasSkinTones")]
    has_skin_tones: bool,
}

#[derive(Deserialize)]
struct RawData {
    categories: indexmap_like::Categories,
}

/// Catégories dans l'ordre du fichier (le dernier écrit gagne, comme les objets JavaScript).
mod indexmap_like {
    use super::RawEmoji;
    use serde::Deserialize;
    pub type Categories = serde_json::Map<String, serde_json::Value>;
    pub fn emojis(c: &Categories) -> Vec<(String, Vec<RawEmoji>)> {
        c.iter().map(|(k, v)| (k.clone(), Vec::<RawEmoji>::deserialize(v).unwrap_or_default())).collect()
    }
}

fn canonical(s: &str) -> String {
    s.replace('\u{FE0F}', "")
}

/// `convertToCodePoints` (EmojiCodepointUtils.ts) : nom du fichier Twemoji.
pub fn to_codepoints(emoji: &str) -> String {
    let without = emoji.replace('\u{FE0F}', "");
    let keeps = emoji.contains('\u{200D}') && without != "\u{1F441}\u{200D}\u{1F5E8}";
    let processed = if keeps { emoji } else { &without };
    processed.chars().map(|c| format!("{:x}", c as u32)).collect::<Vec<_>>().join("-")
}

pub struct EmojiIndex {
    /// Nom (codes courts et tons) → émoji (surrogates), pour les codes courts.
    shortcode_name_to_surrogates: HashMap<String, String>,
    /// Nom (y compris mots-clés uniques et `nom::skin-tone-N`) → surrogates.
    name_to_surrogates: HashMap<String, String>,
    surrogate_to_name: HashMap<String, String>,
    canonical_surrogate_to_name: HashMap<String, String>,
    /// Séquences reconnues (UTF-16), comme l'alternance de la regex de Fluxer.
    surrogates_u16: HashMap<Vec<u16>, ()>,
    first_units: std::collections::HashSet<u16>,
    max_len: usize,
    /// Toutes les entrées, dans l'ordre (sélecteur d'émojis).
    pub all: Vec<EmojiEntry>,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct EmojiEntry {
    pub category: String,
    pub names: Vec<String>,
    pub surrogates: String,
    pub keywords: Vec<String>,
    pub skins: Vec<String>,
}

fn build_index() -> EmojiIndex {
    let data: RawData = serde_json::from_str(EMOJI_DATA).expect("emojis.json de Fluxer");
    let mut shortcode_name_to_surrogates = HashMap::new();
    let mut name_to_surrogates: HashMap<String, String> = HashMap::new();
    let mut surrogate_to_name: HashMap<String, String> = HashMap::new();
    let mut canonical_surrogate_to_name: HashMap<String, String> = HashMap::new();
    let mut all = Vec::new();
    let categories = indexmap_like::emojis(&data.categories);
    for (category, emojis) in &categories {
        for e in emojis {
            let unique = e.names.first().cloned().unwrap_or_default();
            surrogate_to_name.insert(e.surrogates.clone(), unique.clone());
            canonical_surrogate_to_name.insert(canonical(&e.surrogates), unique.clone());
            for n in &e.names {
                name_to_surrogates.insert(n.clone(), e.surrogates.clone());
                shortcode_name_to_surrogates.insert(n.clone(), e.surrogates.clone());
            }
            let has_skin_tones = e.has_skin_tones || !e.skins.is_empty();
            // skinTonesByName : `nom::skin-tone-N` pour chacun des 5 tons.
            if has_skin_tones {
                for (index, _) in SKIN_TONE_SURROGATES.iter().enumerate() {
                    let Some(skin) = e.skins.get(index) else { continue };
                    for n in &e.names {
                        let skin_name = format!("{n}::skin-tone-{}", index + 1);
                        name_to_surrogates.insert(skin_name.clone(), skin.surrogates.clone());
                        shortcode_name_to_surrogates.insert(skin_name.clone(), skin.surrogates.clone());
                        surrogate_to_name.insert(skin.surrogates.clone(), skin_name.clone());
                        canonical_surrogate_to_name.insert(canonical(&skin.surrogates), skin_name);
                    }
                }
            }
            for (skin_index, skin) in e.skins.iter().enumerate() {
                for n in &skin.names {
                    name_to_surrogates.insert(n.clone(), skin.surrogates.clone());
                    shortcode_name_to_surrogates.insert(n.clone(), skin.surrogates.clone());
                }
                if skin_index >= SKIN_TONE_SURROGATES.len()
                    && let Some(first) = skin.names.first()
                {
                    surrogate_to_name.insert(skin.surrogates.clone(), first.clone());
                    canonical_surrogate_to_name.insert(canonical(&skin.surrogates), first.clone());
                }
            }
            all.push(EmojiEntry {
                category: category.clone(),
                names: e.names.clone(),
                surrogates: e.surrogates.clone(),
                keywords: e.keywords.clone(),
                skins: e.skins.iter().map(|s| s.surrogates.clone()).collect(),
            });
        }
    }
    for (i, s) in SKIN_TONE_SURROGATES.iter().enumerate() {
        let name = format!("skin-tone-{}", i + 1);
        name_to_surrogates.insert(name.clone(), s.to_string());
        surrogate_to_name.insert(s.to_string(), name.clone());
        canonical_surrogate_to_name.insert(canonical(s), name);
    }
    for (s, name) in HAIR_COMPONENT_NAMES {
        surrogate_to_name.insert(s.into(), name.into());
        canonical_surrogate_to_name.insert(s.into(), name.into());
    }
    let mut aliases: Vec<String> = surrogate_to_name.keys().filter(|s| s.contains('\u{20E3}')).map(|s| canonical(s)).collect();
    aliases.push(EYE_IN_SPEECH_BUBBLE_FULLY_QUALIFIED.into());
    for alias in aliases {
        if let Some(name) = canonical_surrogate_to_name.get(&canonical(&alias)).cloned() {
            surrogate_to_name.insert(alias, name);
        }
    }
    // Mots-clés propres à un seul émoji : utilisables comme nom (pas comme code court).
    let mut keyword_owner: HashMap<&str, &str> = HashMap::new();
    let mut keyword_count: HashMap<&str, usize> = HashMap::new();
    for (_, emojis) in &categories {
        for e in emojis {
            let Some(owner) = e.names.first() else { continue };
            for kw in &e.keywords {
                *keyword_count.entry(kw).or_default() += 1;
                keyword_owner.insert(kw, owner);
            }
        }
    }
    for (kw, owner) in keyword_owner {
        if keyword_count.get(kw) != Some(&1) || name_to_surrogates.contains_key(kw) {
            continue;
        }
        if let Some(target) = name_to_surrogates.get(owner).cloned() {
            name_to_surrogates.insert(kw.to_string(), target);
        }
    }
    let mut surrogates_u16 = HashMap::new();
    let mut first_units = std::collections::HashSet::new();
    let mut max_len = 0;
    for s in surrogate_to_name.keys() {
        let u: Vec<u16> = s.encode_utf16().collect();
        if u.is_empty() {
            continue;
        }
        max_len = max_len.max(u.len());
        first_units.insert(u[0]);
        surrogates_u16.insert(u, ());
    }
    EmojiIndex { shortcode_name_to_surrogates, name_to_surrogates, surrogate_to_name, canonical_surrogate_to_name, surrogates_u16, first_units, max_len, all }
}

pub static EMOJIS: LazyLock<EmojiIndex> = LazyLock::new(build_index);

impl EmojiIndex {
    fn lookup_surrogate_name(&self, s: &str) -> Option<&str> {
        self.canonical_surrogate_to_name.get(&canonical(s)).map(String::as_str)
    }

    /// Émoji d'un code court (`smile`, `wave_tone2`, `wave::skin-tone-2`).
    pub fn find_by_shortcode(&self, name: &str) -> Option<&str> {
        self.shortcode_name_to_surrogates.get(name).map(String::as_str)
    }

    /// `findEmojiWithSkinTone` : `nom::skin-tone-N`.
    pub fn find_with_skin_tone(&self, base: &str, tone_surrogate: &str) -> Option<&str> {
        let tone = self.surrogate_to_name.get(tone_surrogate)?;
        self.name_to_surrogates.get(&format!("{base}::{tone}")).map(String::as_str)
    }

    /// Nom d'un émoji Unicode (sans les deux-points).
    pub fn name_for(&self, surrogates: &str) -> Option<&str> {
        self.lookup_surrogate_name(surrogates)
    }
}

/* ---------- Sélecteur d'émojis ---------- */

/// Catégories de Fluxer, dans l'ordre de son sélecteur, avec leur nom en français.
pub const CATEGORIES: [(&str, &str); 8] = [
    ("people", "Personnes"),
    ("nature", "Nature"),
    ("food", "Nourriture et boissons"),
    ("activity", "Activités"),
    ("travel", "Voyages et lieux"),
    ("objects", "Objets"),
    ("symbols", "Symboles"),
    ("flags", "Drapeaux"),
];

/// Émojis d'une catégorie (ordre des données de Fluxer).
pub fn category_emojis(category: &str) -> Vec<&'static EmojiEntry> {
    EMOJIS.all.iter().filter(|e| e.category == category).collect()
}

/// Recherche par nom puis par mot-clé : nom exact, début de nom, nom contenant, mot-clé.
pub fn search_emojis(query: &str, limit: usize) -> Vec<&'static EmojiEntry> {
    let q = query.trim().trim_matches(':').to_lowercase().replace(' ', "_");
    if q.is_empty() {
        return vec![];
    }
    let mut scored: Vec<(u8, usize, &EmojiEntry)> = EMOJIS
        .all
        .iter()
        .enumerate()
        .filter_map(|(i, e)| {
            let score = if e.names.iter().any(|n| *n == q) {
                0
            } else if e.names.iter().any(|n| n.starts_with(&q)) {
                1
            } else if e.names.iter().any(|n| n.contains(&q)) {
                2
            } else if e.keywords.iter().any(|k| k.to_lowercase().replace(' ', "_").contains(&q)) {
                3
            } else {
                return None;
            };
            Some((score, i, e))
        })
        .collect();
    scored.sort_by_key(|(s, i, _)| (*s, *i));
    scored.into_iter().take(limit).map(|(_, _, e)| e).collect()
}

const RI_HIGH: u16 = 0xD83C;

fn is_ri_at(t: &[u16], i: usize) -> bool {
    t.get(i) == Some(&RI_HIGH) && t.get(i + 1).is_some_and(|l| (0xDDE6..=0xDDFF).contains(l))
}

/// Émojis Unicode du texte (`matchEmojiSurrogates`) : positions UTF-16 et nom.
pub fn match_emoji_surrogates(text: &str) -> Vec<(usize, usize, Option<String>)> {
    let idx = &*EMOJIS;
    let t: Vec<u16> = text.encode_utf16().collect();
    let name_of = |a: usize, b: usize| idx.lookup_surrogate_name(&String::from_utf16_lossy(&t[a..b])).map(str::to_string);
    let mut out = Vec::new();
    let mut i = 0;
    while i < t.len() {
        // La regex de Fluxer essaie d'abord une paire d'indicateurs régionaux, puis la plus longue séquence.
        let end = if is_ri_at(&t, i) && is_ri_at(&t, i + 2) {
            Some(i + 4)
        } else if idx.first_units.contains(&t[i]) {
            (1..=idx.max_len.min(t.len() - i)).rev().find(|l| idx.surrogates_u16.contains_key(&t[i..i + l])).map(|l| i + l)
        } else {
            None
        };
        let Some(end) = end else {
            i += 1;
            continue;
        };
        let name = name_of(i, end);
        if name.is_none() && is_ri_at(&t, i) && is_ri_at(&t, i + 2) {
            out.push((i, i + 2, name_of(i, i + 2)));
            out.push((i + 2, end, name_of(i + 2, end)));
        } else {
            out.push((i, end, name));
        }
        i = end;
    }
    out
}

static SHORTCODE_RE: LazyLock<Regex> = LazyLock::new(|| Regex::new(r":([\p{L}\p{N}_-]+):").unwrap());

/// `buildEmojiContext` : lignes `S` (émoji repéré), `C` (code court) et `K` (code court avec ton).
pub fn build_emoji_context(input: &str) -> String {
    let idx = &*EMOJIS;
    let mut ctx = String::new();
    let units: Vec<u16> = input.encode_utf16().collect();
    // décalage UTF-8 de chaque position UTF-16
    let mut byte_at = Vec::with_capacity(units.len() + 1);
    let mut b = 0usize;
    for ch in input.chars() {
        for _ in 0..ch.len_utf16() {
            byte_at.push(b);
        }
        b += ch.len_utf8();
    }
    byte_at.push(b);
    for (start, end, name) in match_emoji_surrogates(input) {
        let candidate = String::from_utf16_lossy(&units[start..end]);
        if PLAINTEXT_SYMBOLS.contains(&candidate.as_str()) {
            continue;
        }
        let Some(name) = name else { continue };
        ctx.push_str(&format!("S\t{}\t{}\t{}\t{}\t{}\n", byte_at[start], candidate.len(), candidate, name, to_codepoints(&candidate)));
    }
    let mut seen = std::collections::HashSet::new();
    for c in SHORTCODE_RE.captures_iter(input) {
        let name = &c[1];
        if SPECIAL_SHORTCODES.contains(&name) {
            continue;
        }
        if seen.insert(format!("C:{name}"))
            && let Some(s) = idx.find_by_shortcode(name)
        {
            ctx.push_str(&format!("C\t{name}\t{s}\t{}\n", to_codepoints(s)));
        }
        for tone in 1..=5 {
            if !seen.insert(format!("K:{name}:{tone}")) {
                continue;
            }
            if let Some(s) = idx.find_with_skin_tone(name, SKIN_TONE_SURROGATES[tone - 1]) {
                ctx.push_str(&format!("K\t{name}\t{tone}\t{s}\t{}\n", to_codepoints(s)));
            }
        }
    }
    ctx
}

/* ---------- Liens (UrlUtils.ts, StringUtils.ts, cleanNode) ---------- */

fn special_protocol(u: &str) -> bool {
    u.starts_with("mailto:") || u.starts_with("tel:") || u.starts_with("sms:")
}

fn url_object(u: &str) -> Option<url::Url> {
    if !u.contains("://") {
        return None;
    }
    url::Url::parse(u).ok()
}

fn normalize_url(u: &str) -> String {
    if special_protocol(u) {
        return u.trim_end_matches('/').to_string();
    }
    url_object(u).map(|x| x.to_string()).unwrap_or_else(|| u.to_string())
}

fn is_valid_url(u: &str) -> bool {
    if special_protocol(u) {
        return true;
    }
    url_object(u).is_some_and(|x| matches!(x.scheme(), "http" | "https" | "mailto" | "tel" | "sms" | "fluxer"))
}

/// Nom d'hôte en ASCII (punycode), sans identifiants.
fn convert_to_ascii_url(u: &str) -> String {
    if special_protocol(u) || u.starts_with("fluxer://") {
        return u.to_string();
    }
    match url_object(u) {
        Some(mut x) => {
            let _ = x.set_username("");
            let _ = x.set_password(None);
            x.to_string()
        }
        None => u.to_string(),
    }
}

fn starts_with_url(text: &str) -> bool {
    if text.chars().count() < "https://".len() {
        return false;
    }
    let safe = |end: usize| !text[..end.min(text.len())].contains('"') && !text[..end.min(text.len())].contains('\'');
    if text.starts_with("http://") {
        return safe(7);
    }
    if text.starts_with("https://") {
        return safe(8);
    }
    if text.starts_with("fluxer://") {
        return safe(9);
    }
    if let Some(rest) = text.strip_prefix("fluxer:") {
        return rest.chars().next().is_some_and(|c| c == '/' || c.is_ascii_alphanumeric() || c == '_' || c == '-');
    }
    false
}

fn should_treat_as_masked_link(text: &str, url: &str) -> bool {
    let (Some(a), Some(b)) = (url::Url::parse(&normalize_url(url)).ok(), url::Url::parse(text.trim()).ok()) else { return true };
    !(a.origin() == b.origin() && a.path() == b.path() && a.query() == b.query() && a.fragment() == b.fragment())
}

fn normalize_phone(p: &str) -> String {
    p.chars().filter(|c| !c.is_whitespace() && !matches!(c, '-' | '(' | ')')).collect()
}

/// `resolveLinkUrl` : adresse affichable, ou None (le lien redevient du texte).
fn resolve_link_url(raw_url: &str, link_text: &str) -> Option<String> {
    let normalized = normalize_url(raw_url);
    if !is_valid_url(&normalized)
        || (raw_url.starts_with('/') && !raw_url.starts_with("//"))
        || (starts_with_url(link_text.trim()) && should_treat_as_masked_link(link_text, raw_url))
    {
        return None;
    }
    if normalized.starts_with("tel:") || normalized.starts_with("sms:") {
        let colon = normalized.find(':').unwrap_or(0) + 1;
        let (protocol, number) = normalized.split_at(colon);
        return Some(if number.starts_with('+') { format!("{protocol}{}", normalize_phone(number)) } else { normalized });
    }
    Some(convert_to_ascii_url(&normalized))
}

fn text_from_node(n: &Value) -> String {
    match n.get("type").and_then(Value::as_str) {
        Some("Text") => n.get("content").and_then(Value::as_str).unwrap_or_default().to_string(),
        _ => n.get("children").and_then(Value::as_array).map(|c| c.iter().map(text_from_node).collect()).unwrap_or_default(),
    }
}

const CLEANED: &str = "__cleanedLinkText";

fn clean_node(mut n: Value) -> Value {
    let ty = n.get("type").and_then(Value::as_str).unwrap_or_default().to_string();
    if ty == "Text" {
        return n;
    }
    if ty == "Link" {
        let raw = n.get("rawUrl").or_else(|| n.get("url")).and_then(Value::as_str).unwrap_or_default().to_string();
        let source = n.get("source").and_then(Value::as_str).map(str::to_string).unwrap_or_else(|| raw.clone());
        let text = n.get("text").cloned();
        let link_text = text.as_ref().map(text_from_node).unwrap_or_default();
        return match resolve_link_url(&raw, &link_text) {
            None => json!({ "type": "Text", "content": source, CLEANED: true }),
            Some(url) => {
                let mut o = Map::new();
                o.insert("type".into(), "Link".into());
                o.insert("url".into(), url.into());
                o.insert("escaped".into(), n.get("escaped").and_then(Value::as_bool).unwrap_or(false).into());
                if let Some(t) = text {
                    o.insert("text".into(), clean_node(t));
                }
                Value::Object(o)
            }
        };
    }
    if let Some(o) = n.as_object_mut() {
        for key in ["children", "cells", "rows"] {
            if let Some(Value::Array(items)) = o.get_mut(key) {
                let taken = std::mem::take(items);
                *items = taken.into_iter().map(clean_node).collect();
            }
        }
        if let Some(h) = o.remove("header") {
            o.insert("header".into(), clean_node(h));
        }
        if let Some(Value::Array(items)) = o.get_mut("items") {
            for item in items.iter_mut() {
                if let Some(Value::Array(c)) = item.get_mut("children") {
                    let taken = std::mem::take(c);
                    *c = taken.into_iter().map(clean_node).collect();
                }
            }
        }
    }
    n
}

fn is_text(n: &Value) -> bool {
    n.get("type").and_then(Value::as_str) == Some("Text")
}

fn content(n: &Value) -> &str {
    n.get("content").and_then(Value::as_str).unwrap_or_default()
}

fn text_node(c: String) -> Value {
    json!({ "type": "Text", "content": c })
}

fn is_malformed_cleaned_block_text(c: &str) -> bool {
    if !(c.starts_with('#') || c.starts_with("-#")) {
        return false;
    }
    let t = c.trim();
    t.starts_with('#') || t.starts_with("-#")
}

fn keep_cleaned_boundary(left: &str, right: &str) -> bool {
    is_malformed_cleaned_block_text(left)
        || is_malformed_cleaned_block_text(right)
        || (left.trim().is_empty() && left.contains('\n'))
        || (right.trim().is_empty() && right.contains('\n'))
        || (left.ends_with('\n') && right.starts_with('\n'))
        || left.ends_with("\n\n")
        || right.starts_with("\n\n")
        || (right.contains("\n\n") && (left.ends_with('\n') || right.starts_with('\n')))
}

fn strip_cleaned(n: &mut Value) {
    if let Some(o) = n.as_object_mut() {
        o.shift_remove(CLEANED);
    }
}

/// `mergeCleanedTextNodes` (racine seulement, comme Fluxer).
fn merge_cleaned_text_nodes(nodes: &mut Vec<Value>) {
    if nodes.len() <= 1 {
        nodes.iter_mut().for_each(strip_cleaned);
        return;
    }
    let mut merged: Vec<Value> = Vec::with_capacity(nodes.len());
    for node in nodes.drain(..) {
        let cleaned = |v: &Value| v.get(CLEANED).is_some();
        let merge = merged.last().is_some_and(|prev| {
            is_text(prev) && is_text(&node) && (cleaned(prev) || cleaned(&node)) && !keep_cleaned_boundary(content(prev), content(&node))
        });
        if merge {
            let prev = merged.last_mut().expect("précédent");
            let joined = format!("{}{}", content(prev), content(&node));
            prev["content"] = joined.into();
            if cleaned(&node) {
                prev[CLEANED] = true.into();
            }
        } else {
            merged.push(node);
        }
    }
    merged.iter_mut().for_each(strip_cleaned);
    *nodes = merged;
}

/* ---------- flattenAST (AstUtils.ts) ---------- */

const FORMATTING: [&str; 6] = ["Strong", "Emphasis", "Underline", "Strikethrough", "Spoiler", "Sequence"];

fn ty(n: &Value) -> &str {
    n.get("type").and_then(Value::as_str).unwrap_or_default()
}

fn children_mut<'a>(n: &'a mut Value, key: &str) -> Option<&'a mut Vec<Value>> {
    n.get_mut(key).and_then(Value::as_array_mut)
}

pub fn flatten_ast(nodes: &mut Vec<Value>) {
    if nodes.len() <= 1 {
        return;
    }
    nodes.iter_mut().for_each(flatten_node);
    flatten_children(nodes, false);
}

fn flatten_list(c: &mut Vec<Value>, in_quote: bool) {
    c.iter_mut().for_each(flatten_node);
    flatten_children(c, in_quote);
}

fn flatten_node(n: &mut Value) {
    let t = ty(n).to_string();
    match t.as_str() {
        "Text" => {}
        _ if FORMATTING.contains(&t.as_str()) => {
            if let Some(c) = children_mut(n, "children")
                && !c.is_empty()
            {
                flatten_list(c, false);
            }
        }
        "Heading" | "Subtext" | "Alert" | "TableCell" => {
            if let Some(c) = children_mut(n, "children") {
                flatten_list(c, false);
            }
        }
        "Blockquote" => {
            if let Some(c) = children_mut(n, "children") {
                flatten_list(c, true);
            }
        }
        "List" => {
            if let Some(items) = children_mut(n, "items") {
                for item in items.iter_mut() {
                    if let Some(c) = children_mut(item, "children") {
                        flatten_list(c, false);
                    }
                }
            }
        }
        "Link" => {
            if let Some(text) = n.get_mut("text") {
                flatten_node(text);
                if ty(text) == "Sequence"
                    && let Some(c) = children_mut(text, "children")
                {
                    flatten_list(c, false);
                }
            }
        }
        "Table" => {
            if let Some(h) = n.get_mut("header") {
                flatten_table_row(h);
            }
            if let Some(rows) = children_mut(n, "rows") {
                rows.iter_mut().for_each(flatten_table_row);
            }
        }
        "TableRow" => flatten_table_row(n),
        _ => {}
    }
}

fn flatten_table_row(row: &mut Value) {
    if let Some(cells) = children_mut(row, "cells") {
        for cell in cells.iter_mut() {
            if let Some(c) = children_mut(cell, "children")
                && !c.is_empty()
            {
                flatten_list(c, false);
            }
        }
    }
}

fn flatten_children(nodes: &mut Vec<Value>, in_quote: bool) {
    if nodes.len() <= 1 {
        return;
    }
    // flattenFormattingNodes : un formatage imbriqué dans le même formatage est déplié.
    for node in nodes.iter_mut() {
        let t = ty(node).to_string();
        if FORMATTING.contains(&t.as_str())
            && let Some(c) = children_mut(node, "children")
            && c.len() > 1
            && c.iter().any(|x| ty(x) == t)
        {
            let taken = std::mem::take(c);
            for x in taken {
                if ty(&x) == t && x.get("children").is_some() {
                    c.extend(x["children"].as_array().cloned().unwrap_or_default());
                } else {
                    c.push(x);
                }
            }
        }
    }
    combine_adjacent_text_nodes(nodes, in_quote);
    remove_empty_text_between_alerts(nodes);
}

fn combine_adjacent_text_nodes(nodes: &mut Vec<Value>, in_quote: bool) {
    if nodes.len() <= 1 {
        return;
    }
    let adjacent = nodes.windows(2).any(|w| is_text(&w[0]) && is_text(&w[1]));
    if !adjacent && !in_quote {
        return;
    }
    let mut result = Vec::with_capacity(nodes.len());
    if in_quote {
        let mut current = String::new();
        let mut non_text_seen = false;
        for node in nodes.drain(..) {
            if is_text(&node) {
                if non_text_seen {
                    if !current.is_empty() {
                        result.push(text_node(std::mem::take(&mut current)));
                    }
                    non_text_seen = false;
                }
                current.push_str(content(&node));
            } else {
                if !current.is_empty() {
                    result.push(text_node(std::mem::take(&mut current)));
                }
                result.push(node);
                non_text_seen = true;
            }
        }
        if !current.is_empty() {
            result.push(text_node(current));
        }
    } else {
        let mut current: Option<String> = None;
        for node in nodes.drain(..) {
            if is_text(&node) {
                let c = content(&node).to_string();
                let malformed = is_malformed_cleaned_block_text(&c);
                if malformed {
                    if let Some(cur) = current.take() {
                        result.push(text_node(cur));
                    }
                    result.push(text_node(c));
                } else if let Some(cur) = current.as_mut() {
                    if c.contains("\n\n") {
                        result.push(text_node(current.take().expect("texte")));
                        result.push(text_node(c));
                    } else {
                        cur.push_str(&c);
                    }
                } else {
                    current = Some(c);
                }
            } else {
                if let Some(cur) = current.take() {
                    result.push(text_node(cur));
                }
                result.push(node);
            }
        }
        if let Some(cur) = current {
            result.push(text_node(cur));
        }
    }
    *nodes = result;
}

fn remove_empty_text_between_alerts(nodes: &mut Vec<Value>) {
    if nodes.len() < 3 {
        return;
    }
    let between = |i: usize, n: &[Value]| i > 0 && i + 1 < n.len() && is_text(&n[i]) && content(&n[i]).trim().is_empty() && ty(&n[i - 1]) == "Alert" && ty(&n[i + 1]) == "Alert";
    let remove: Vec<bool> = (0..nodes.len()).map(|i| between(i, nodes)).collect();
    if !remove.contains(&true) {
        return;
    }
    let mut i = 0;
    nodes.retain(|_| {
        let keep = !remove[i];
        i += 1;
        keep
    });
}

/* ---------- Analyse ---------- */

/// Markdown analysé : nœuds de Fluxer, et émojis affichés en grand.
#[derive(Debug, Clone, PartialEq)]
pub struct Parsed {
    pub nodes: Vec<Value>,
    pub jumbo: bool,
}

static EMOJI_SHORTCODE_RE: LazyLock<Regex> = LazyLock::new(|| Regex::new(r"^:([^\s:]+(?:::skin-tone-[0-9])?):").unwrap());

/// `shouldRenderAsJumboEmojis` (affichage normal, pas compact).
pub fn is_jumbo(nodes: &[Value]) -> bool {
    let mut count = 0;
    for n in nodes {
        match ty(n) {
            "Emoji" => count += 1,
            "Text" if EMOJI_SHORTCODE_RE.is_match(content(n)) => count += 1,
            "Text" if content(n).trim().is_empty() => continue,
            _ => return false,
        }
        if count > 30 {
            return false;
        }
    }
    count > 0
}

/// Analyse un texte comme Fluxer l'affiche à cet emplacement.
pub fn parse(input: &str, ctx: MdContext) -> Parsed {
    if input.is_empty() {
        return Parsed { nodes: vec![], jumbo: false };
    }
    let emoji_ctx = build_emoji_context(input);
    let parsed = fluxer_markdown_parser::parse_markdown_json(input, flags_for(ctx), &emoji_ctx)
        .ok()
        .and_then(|s| serde_json::from_str::<Value>(&s).ok())
        .and_then(|v| v.get("nodes").and_then(Value::as_array).cloned());
    let Some(raw) = parsed else {
        return Parsed { nodes: vec![text_node(input.to_string())], jumbo: false };
    };
    let mut nodes: Vec<Value> = raw.into_iter().map(clean_node).collect();
    merge_cleaned_text_nodes(&mut nodes);
    flatten_ast(&mut nodes);
    let jumbo = ctx == MdContext::StandardWithJumbo && is_jumbo(&nodes);
    Parsed { nodes, jumbo }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn types(p: &Parsed) -> Vec<String> {
        p.nodes.iter().map(|n| ty(n).to_string()).collect()
    }

    #[test]
    fn emojis_are_found_like_fluxer() {
        let m = match_emoji_surrogates("salut 👋🏽 🇫🇷 ❤️ #️⃣ ™");
        let names: Vec<Option<String>> = m.iter().map(|x| x.2.clone()).collect();
        // Comme Fluxer : le dernier nom de l'émoji donne le nom de la variante de ton.
        assert!(names.contains(&Some("waving_hand::skin-tone-3".into())), "{names:?}");
        assert!(names.contains(&Some("flag_fr".into())), "{names:?}");
        assert!(names.contains(&Some("hash".into())), "{names:?}");
        assert!(names.contains(&Some("heart".into())), "{names:?}");
        let ctx = build_emoji_context("👋 :smile: :wave: ™");
        assert!(ctx.contains("S\t0\t4\t👋\twave\t1f44b\n"), "{ctx}");
        assert!(ctx.contains("C\tsmile\t"), "{ctx}");
        assert!(ctx.contains("K\twave\t2\t👋🏼\t1f44b-1f3fc\n"), "{ctx}");
        assert!(!ctx.contains("\t™\t"), "symboles laissés en texte");
        assert_eq!(to_codepoints("❤️"), "2764");
        assert_eq!(to_codepoints("👨‍👩‍👧"), "1f468-200d-1f469-200d-1f467");
    }

    #[test]
    fn standard_and_shortcode_emojis_become_emoji_nodes() {
        let p = parse("😀 :smile:", MdContext::StandardWithJumbo);
        assert_eq!(p.nodes.iter().filter(|n| ty(n) == "Emoji").count(), 2, "{:?}", p.nodes);
        assert!(p.jumbo);
        let e = p.nodes.iter().find(|n| ty(n) == "Emoji").unwrap();
        assert_eq!(e["kind"]["kind"], "Standard");
        assert_eq!(e["kind"]["codepoints"], "1f600");
        assert!(!parse("texte 😀", MdContext::StandardWithJumbo).jumbo);
    }

    #[test]
    fn contexts_restrict_syntax() {
        let full = parse("# Titre\n- a\n> c", MdContext::StandardWithJumbo);
        assert!(types(&full).contains(&"Heading".to_string()));
        let inline = parse("# Titre\n- a\n> c", MdContext::RestrictedInlineReply);
        assert!(!types(&inline).contains(&"Heading".to_string()), "{:?}", inline.nodes);
        let table = "| a | b |\n|---|---|\n| 1 | 2 |";
        assert!(types(&parse(table, MdContext::StandardWithoutJumbo)).contains(&"Table".to_string()));
        assert!(!types(&parse(table, MdContext::RestrictedEmbedDescription)).contains(&"Table".to_string()));
    }

    #[test]
    fn picker_catalog_and_search() {
        assert_eq!(category_emojis("people").len(), 559);
        assert_eq!(CATEGORIES.iter().map(|(c, _)| category_emojis(c).len()).sum::<usize>(), EMOJIS.all.len());
        let r = search_emojis(":smile", 5);
        assert_eq!(r[0].names[0], "smile");
        assert!(search_emojis("drapeau inexistant", 5).is_empty());
    }

    #[test]
    fn links_are_cleaned() {
        let p = parse("[Fluxer](https://fluxer.app) et https://exemple.com/x", MdContext::StandardWithoutJumbo);
        let links: Vec<&Value> = p.nodes.iter().filter(|n| ty(n) == "Link").collect();
        assert_eq!(links.len(), 2, "{:?}", p.nodes);
        assert_eq!(links[0]["url"], "https://fluxer.app/");
        assert!(links[0].get("rawUrl").is_none());
        // Lien masqué dont le texte est une autre adresse : refusé, reste du texte (anti-hameçonnage).
        let p = parse("[https://banque.fr](https://pirate.example)", MdContext::StandardWithoutJumbo);
        assert!(p.nodes.iter().all(|n| ty(n) == "Text"), "{:?}", p.nodes);
        assert!(p.nodes.iter().all(|n| n.get(CLEANED).is_none()));
    }
}
