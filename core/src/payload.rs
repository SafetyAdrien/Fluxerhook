//! Construction du corps des messages envoyés à Fluxer, et import / export JSON
//! (format FluxerHooks, compatible dans les deux sens avec le format de partage de Discohook).

use std::collections::HashSet;

use serde_json::{Map, Value, json};

use crate::error::{CoreError, Result};
use crate::factory::{new_embed, new_message, new_target};
use crate::ids::uid;
use crate::model::{DraftMessage, EditorState, Embed, EmbedField, LocalAttachment, MentionPolicy, Poll, PollAnswer, PollEmoji, PollMedia, PollQuestion, ThreadMode};
use crate::parse::hex_to_int;

pub const FLAG_SUPPRESS_EMBEDS: u64 = 1 << 2;
pub const FLAG_SUPPRESS_NOTIFICATIONS: u64 = 1 << 12;
const ATTACHMENT_FLAG_SPOILER: u64 = 1 << 3;
/// Fluxer refuse un champ d'embed vide : espace de largeur nulle à la place.
const ZWSP: &str = "\u{200b}";
const ATTACHMENT_SCHEME: &str = "attachment://";

fn filled(s: &str) -> bool {
    !s.trim().is_empty()
}

/// Embed de l'éditeur → « rich embed input » de Fluxer (champs vides retirés).
pub fn embed_to_api(e: &Embed) -> Map<String, Value> {
    let mut out = Map::new();
    if filled(&e.title) {
        out.insert("title".into(), e.title.clone().into());
    }
    if filled(&e.url) {
        out.insert("url".into(), e.url.trim().into());
    }
    if filled(&e.description) {
        out.insert("description".into(), e.description.clone().into());
    }
    if let Some(c) = e.color {
        out.insert("color".into(), c.into());
    }
    if let Some(ts) = e.timestamp.as_deref().filter(|t| !t.is_empty()) {
        out.insert("timestamp".into(), ts.into());
    }
    if filled(&e.author.name) {
        let mut a = Map::new();
        a.insert("name".into(), e.author.name.clone().into());
        if filled(&e.author.url) {
            a.insert("url".into(), e.author.url.trim().into());
        }
        if filled(&e.author.icon_url) {
            a.insert("icon_url".into(), e.author.icon_url.trim().into());
        }
        out.insert("author".into(), a.into());
    }
    if filled(&e.thumbnail.url) {
        out.insert("thumbnail".into(), json!({ "url": e.thumbnail.url.trim() }));
    }
    if filled(&e.image.url) {
        out.insert("image".into(), json!({ "url": e.image.url.trim() }));
    }
    if filled(&e.footer.text) {
        let mut f = Map::new();
        f.insert("text".into(), e.footer.text.clone().into());
        if filled(&e.footer.icon_url) {
            f.insert("icon_url".into(), e.footer.icon_url.trim().into());
        }
        out.insert("footer".into(), f.into());
    }
    let or_zwsp = |s: &str| if s.is_empty() { ZWSP.to_string() } else { s.to_string() };
    let fields: Vec<Value> = e
        .fields
        .iter()
        .filter(|f| filled(&f.name) || filled(&f.value))
        .map(|f| json!({ "name": or_zwsp(&f.name), "value": or_zwsp(&f.value), "inline": f.inline }))
        .collect();
    if !fields.is_empty() {
        out.insert("fields".into(), fields.into());
    }
    out
}

/// Un embed qui n'a qu'une couleur ne s'affiche pas : il est considéré vide.
pub fn is_embed_empty(e: &Embed) -> bool {
    embed_to_api(e).keys().all(|k| k == "color")
}

pub fn allowed_mentions(policy: MentionPolicy) -> Value {
    let parse: &[&str] = match policy {
        MentionPolicy::All => &["users", "roles", "everyone"],
        MentionPolicy::Users => &["users"],
        MentionPolicy::UsersRoles => &["users", "roles"],
        MentionPolicy::Nobody => &[],
    };
    json!({ "parse": parse })
}

/// Noms de fichiers cités en `attachment://` par les embeds du message.
pub fn referenced_names(m: &DraftMessage) -> HashSet<String> {
    m.embeds
        .iter()
        .flat_map(|e| [e.image.url.trim(), e.thumbnail.url.trim()])
        .filter_map(|u| u.strip_prefix(ATTACHMENT_SCHEME))
        .map(str::to_string)
        .collect()
}

/// Fichiers réellement envoyés : ceux importés pour un embed et plus utilisés sont retirés.
pub fn effective_attachments(m: &DraftMessage) -> Vec<&LocalAttachment> {
    let refs = referenced_names(m);
    m.attachments.iter().filter(|a| a.embed_ref.is_none() || refs.contains(&a.name)).collect()
}

/// Fichiers affichés dans la liste « Fichiers » (hors images d'embed).
pub fn standalone_attachments(m: &DraftMessage) -> Vec<&LocalAttachment> {
    let refs = referenced_names(m);
    m.attachments.iter().filter(|a| a.embed_ref.is_none() && !refs.contains(&a.name)).collect()
}

/// Nom envoyé à Fluxer (préfixe `SPOILER_` pour un fichier masqué).
pub fn upload_name(a: &LocalAttachment) -> String {
    if a.spoiler && !a.name.starts_with("SPOILER_") { format!("SPOILER_{}", a.name) } else { a.name.clone() }
}

/// Corps JSON de « Execute webhook » (les fichiers sont ajoutés en multipart à côté).
/// `for_edit` : corps d'une modification, sans les champs réservés à la création.
pub fn message_to_payload(m: &DraftMessage, for_edit: bool) -> Map<String, Value> {
    let mut p = Map::new();
    if for_edit || filled(&m.content) {
        p.insert("content".into(), m.content.clone().into());
    }
    let embeds: Vec<Value> = m.embeds.iter().filter(|e| !is_embed_empty(e)).map(|e| embed_to_api(e).into()).collect();
    p.insert("embeds".into(), embeds.into());
    let mut flags = 0;
    if m.suppress_embeds {
        flags |= FLAG_SUPPRESS_EMBEDS;
    }
    if m.suppress_notifications {
        flags |= FLAG_SUPPRESS_NOTIFICATIONS;
    }
    p.insert("flags".into(), flags.into());
    p.insert("allowed_mentions".into(), allowed_mentions(m.mentions));
    if for_edit {
        return p;
    }
    // sondage : nouveaux messages seulement (Fluxer refuse de modifier un sondage), pas en V2
    if let Some(poll) = m.poll.as_ref().filter(|_| !m.components_v2) {
        p.insert("poll".into(), poll_to_api(poll));
    }
    if filled(&m.username) {
        p.insert("username".into(), m.username.trim().into());
    }
    if filled(&m.avatar_url) {
        p.insert("avatar_url".into(), m.avatar_url.trim().into());
    }
    if m.thread_mode == ThreadMode::ForumPost {
        if filled(&m.thread_name) {
            p.insert("thread_name".into(), m.thread_name.trim().into());
        }
        if !m.applied_tags.is_empty() {
            p.insert("applied_tags".into(), m.applied_tags.clone().into());
        }
    }
    if filled(&m.reply_to) {
        p.insert("message_reference".into(), json!({ "message_id": m.reply_to.trim(), "type": 0 }));
    }
    let files = effective_attachments(m);
    if !files.is_empty() {
        let list: Vec<Value> = files
            .iter()
            .enumerate()
            .map(|(i, a)| {
                let mut o = Map::new();
                o.insert("id".into(), i.into());
                o.insert("filename".into(), upload_name(a).into());
                if !a.description.is_empty() {
                    o.insert("description".into(), a.description.clone().into());
                }
                if a.spoiler {
                    o.insert("flags".into(), ATTACHMENT_FLAG_SPOILER.into());
                }
                o.into()
            })
            .collect();
        p.insert("attachments".into(), list.into());
    }
    p
}

/// Sondage au format « poll create object » de Fluxer (sans les clés d'édition).
pub fn poll_to_api(poll: &Poll) -> Value {
    let answers: Vec<Value> = poll
        .answers
        .iter()
        .map(|a| {
            let mut media = Map::new();
            media.insert("text".into(), a.poll_media.text.trim().into());
            if let Some(e) = a.poll_media.emoji.as_ref().filter(|e| !e.name.is_empty() || e.id.is_some()) {
                let mut o = Map::new();
                // émoji personnalisé : Fluxer n'a besoin que de son id
                match e.id.as_deref().filter(|i| !i.is_empty()) {
                    Some(id) => {
                        o.insert("id".into(), id.into());
                        if !e.name.is_empty() {
                            o.insert("name".into(), e.name.clone().into());
                        }
                        if e.animated {
                            o.insert("animated".into(), true.into());
                        }
                    }
                    None => {
                        o.insert("name".into(), e.name.clone().into());
                    }
                }
                media.insert("emoji".into(), o.into());
            }
            json!({ "poll_media": media })
        })
        .collect();
    let mut o = Map::new();
    o.insert("question".into(), json!({ "text": poll.question.text.trim() }));
    o.insert("answers".into(), answers.into());
    o.insert("duration".into(), poll.duration.clamp(1, crate::model::poll_limits::MAX_HOURS).into());
    o.insert("allow_multiselect".into(), poll.allow_multiselect.into());
    o.insert("anonymous_voting".into(), poll.anonymous_voting.into());
    if let Some(v) = poll.results_visibility {
        o.insert("results_visibility".into(), v.into());
    }
    o.insert("layout_type".into(), 1.into());
    Value::Object(o)
}

/// Sondage d'un message de l'API ou d'un export (création ou message reçu) → sondage de l'éditeur.
pub fn poll_from_api(raw: &Value) -> Option<Poll> {
    let raw = raw.as_object()?;
    let answers = raw
        .get("answers")
        .and_then(Value::as_array)
        .map(|list| {
            list.iter()
                .map(|a| {
                    let media = a.get("poll_media").cloned().unwrap_or(Value::Null);
                    let emoji = media.get("emoji").filter(|e| e.is_object()).map(|e| PollEmoji {
                        id: e.get("id").and_then(stringish).filter(|s| !s.is_empty()),
                        name: text(e, "name"),
                        animated: e.get("animated").and_then(Value::as_bool).unwrap_or(false),
                    });
                    PollAnswer { id: uid(), poll_media: PollMedia { text: text(&media, "text"), emoji } }
                })
                .collect()
        })
        .unwrap_or_default();
    Some(Poll {
        question: PollQuestion { text: raw.get("question").map(|q| text(q, "text")).unwrap_or_default() },
        answers,
        duration: raw.get("duration").and_then(Value::as_u64).map(|d| d as u32).unwrap_or(24),
        allow_multiselect: raw.get("allow_multiselect").and_then(Value::as_bool).unwrap_or(false),
        anonymous_voting: raw.get("anonymous_voting").and_then(Value::as_bool).unwrap_or(false),
        results_visibility: raw.get("results_visibility").and_then(Value::as_u64).map(|v| v.min(2) as u8),
    })
}

/* ---------- Import / export JSON ---------- */

fn text(v: &Value, key: &str) -> String {
    v.get(key).and_then(Value::as_str).unwrap_or_default().to_string()
}

/// Valeur convertie en texte comme `String(x)` en JavaScript (nombre ou texte).
fn stringish(v: &Value) -> Option<String> {
    match v {
        Value::String(s) => Some(s.clone()),
        Value::Number(n) => Some(n.to_string()),
        Value::Bool(b) => Some(b.to_string()),
        _ => None,
    }
}

fn embed_from_api(raw: &Value) -> Embed {
    let mut e = new_embed();
    if !raw.is_object() {
        return e;
    }
    e.title = text(raw, "title");
    e.url = text(raw, "url");
    e.description = text(raw, "description");
    e.color = match raw.get("color") {
        Some(Value::Number(n)) => n.as_u64().or_else(|| n.as_f64().map(|f| f as u64)).map(|n| n as u32),
        Some(Value::String(s)) => hex_to_int(s),
        _ => None,
    };
    e.timestamp = raw.get("timestamp").and_then(Value::as_str).map(str::to_string);
    let sub = |k: &str| raw.get(k).cloned().unwrap_or(Value::Null);
    let (author, footer) = (sub("author"), sub("footer"));
    e.author.name = text(&author, "name");
    e.author.url = text(&author, "url");
    e.author.icon_url = text(&author, "icon_url");
    e.thumbnail.url = text(&sub("thumbnail"), "url");
    e.image.url = text(&sub("image"), "url");
    e.footer.text = text(&footer, "text");
    e.footer.icon_url = text(&footer, "icon_url");
    e.fields = raw
        .get("fields")
        .and_then(Value::as_array)
        .map(|list| {
            list.iter()
                .map(|f| EmbedField {
                    id: uid(),
                    name: text(f, "name"),
                    value: text(f, "value"),
                    inline: f.get("inline").and_then(Value::as_bool).unwrap_or(false),
                })
                .collect()
        })
        .unwrap_or_default();
    e
}

/// Message de l'API (ou d'un export) → message de l'éditeur.
pub fn message_from_api(raw: &Value) -> DraftMessage {
    let mut m = new_message();
    if !raw.is_object() {
        return m;
    }
    m.content = text(raw, "content");
    m.username = raw
        .get("username")
        .and_then(Value::as_str)
        .or_else(|| raw.pointer("/author/username").and_then(Value::as_str))
        .unwrap_or_default()
        .to_string();
    m.avatar_url = text(raw, "avatar_url");
    let embeds: Vec<&Value> = match (raw.get("embeds"), raw.get("embed")) {
        (Some(Value::Array(list)), _) => list.iter().collect(),
        (_, Some(e)) if !e.is_null() => vec![e],
        _ => vec![],
    };
    m.embeds = embeds
        .into_iter()
        .filter(|e| matches!(e.get("type"), None | Some(Value::Null)) || e.get("type").and_then(Value::as_str) == Some("rich"))
        .map(embed_from_api)
        .collect();
    let flags = raw.get("flags").and_then(Value::as_u64).unwrap_or(0);
    m.suppress_embeds = flags & FLAG_SUPPRESS_EMBEDS != 0;
    m.suppress_notifications = flags & FLAG_SUPPRESS_NOTIFICATIONS != 0;
    if let Some(name) = raw.get("thread_name").and_then(Value::as_str).filter(|s| !s.is_empty()) {
        m.thread_mode = ThreadMode::ForumPost;
        m.thread_name = name.to_string();
        m.applied_tags = raw
            .get("applied_tags")
            .and_then(Value::as_array)
            .map(|l| l.iter().filter_map(stringish).collect())
            .unwrap_or_default();
    }
    if let Some(id) = raw.get("thread_id").and_then(stringish).filter(|s| !s.is_empty()) {
        m.thread_mode = ThreadMode::Thread;
        m.thread_id = id;
    }
    // composants (rangées de boutons et menus, ou Components V2)
    let (components, v2) = crate::components::from_api(raw);
    m.components = components;
    m.components_v2 = v2;
    if v2 {
        m.content.clear();
        m.embeds.clear();
    }
    if !v2 {
        m.poll = raw.get("poll").and_then(poll_from_api);
    }
    // fil à ouvrir sous le message à l'envoi (export FluxerHooks / DiscoAppHooks)
    if let Some(t) = raw.get("_thread").filter(|t| t.is_object()) {
        let minutes = t.get("auto_archive_duration").and_then(Value::as_u64).map(|v| v as u32);
        m.new_thread = Some(crate::model::NewThread {
            name: text(t, "name"),
            auto_archive_duration: minutes.filter(|v| crate::model::THREAD_ARCHIVE.contains(v)).unwrap_or(1440),
        });
    }
    m
}

/// Export au format FluxerHooks (lisible par Discohook).
pub fn export_state(state: &EditorState, include_targets: bool) -> String {
    let mut root = Map::new();
    root.insert("version".into(), "fluxerhooks-1".into());
    if include_targets {
        let targets: Vec<Value> = state.targets.iter().map(|t| json!({ "url": t.url })).collect();
        root.insert("targets".into(), targets.into());
    }
    let messages: Vec<Value> = state
        .messages
        .iter()
        .map(|m| {
            let mut data = message_to_payload(m, false);
            data.shift_remove("attachments");
            data.shift_remove("allowed_mentions");
            if m.thread_mode == ThreadMode::Thread && !m.thread_id.is_empty() {
                data.insert("thread_id".into(), m.thread_id.clone().into());
            }
            if let Some(t) = &m.new_thread {
                data.insert("_thread".into(), json!({ "name": t.name, "auto_archive_duration": t.auto_archive_duration }));
            }
            if !m.components.is_empty() || m.components_v2 {
                data.insert("components".into(), crate::components::strip_keys(&Value::Array(m.components.clone())));
            }
            if m.components_v2 {
                let flags = data.get("flags").and_then(Value::as_u64).unwrap_or(0) | crate::components::FLAG_IS_COMPONENTS_V2;
                data.insert("flags".into(), flags.into());
                data.shift_remove("content");
                data.shift_remove("embeds");
            }
            let mut item = Map::new();
            item.insert("data".into(), data.into());
            if !m.reference.is_empty() {
                item.insert("reference".into(), m.reference.clone().into());
            }
            item.into()
        })
        .collect();
    root.insert("messages".into(), messages.into());
    serde_json::to_string_pretty(&Value::Object(root)).unwrap_or_default()
}

/// Import tolérant : format FluxerHooks / Discohook, message brut, ou tableau de messages.
/// Les destinations de l'export remplacent celles de l'éditeur ; sinon on garde les actuelles.
pub fn import_state(json_text: &str, current: &EditorState) -> Result<EditorState> {
    let raw: Value = serde_json::from_str(json_text)?;
    let mut targets = current.targets.clone();
    let list: Vec<(Value, Option<String>)> = match &raw {
        Value::Array(items) => items.iter().map(|d| (d.clone(), None)).collect(),
        Value::Object(o) if o.get("messages").is_some_and(Value::is_array) => {
            if let Some(ts) = o.get("targets").and_then(Value::as_array).filter(|t| !t.is_empty()) {
                targets = ts.iter().filter_map(|t| t.get("url").and_then(stringish)).filter(|u| !u.is_empty()).map(new_target).collect();
            }
            o["messages"]
                .as_array()
                .into_iter()
                .flatten()
                .map(|x| match x.get("data") {
                    Some(d) if !d.is_null() => (d.clone(), x.get("reference").and_then(stringish).filter(|r| !r.is_empty())),
                    _ => (x.clone(), None),
                })
                .collect()
        }
        Value::Object(_) => vec![(raw.clone(), None)],
        _ => vec![],
    };
    if list.is_empty() {
        return Err(CoreError::Invalid("no_messages"));
    }
    if targets.is_empty() {
        targets.push(new_target(""));
    }
    let messages = list
        .into_iter()
        .map(|(data, reference)| {
            let mut m = message_from_api(&data);
            if let Some(r) = reference {
                m.reference = r;
            }
            m
        })
        .collect();
    Ok(EditorState { targets, messages })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn new_thread_survives_export_and_import() {
        let mut m = new_message();
        m.content = "Annonce".into();
        m.new_thread = Some(crate::model::NewThread { name: "Discussion".into(), auto_archive_duration: 4320 });
        let state = EditorState { targets: vec![], messages: vec![m] };
        let back = import_state(&export_state(&state, false), &EditorState::default()).unwrap();
        let t = back.messages[0].new_thread.clone().expect("_thread gardé");
        assert_eq!((t.name.as_str(), t.auto_archive_duration), ("Discussion", 4320));
        // durée inconnue de Fluxer : 24 h
        let odd = message_from_api(&json!({ "content": "x", "_thread": { "name": "Fil", "auto_archive_duration": 5 } }));
        assert_eq!(odd.new_thread.unwrap().auto_archive_duration, 1440);
    }
    use crate::model::{EmbedRef, EmbedSlot};

    fn sample() -> DraftMessage {
        let mut m = new_message();
        m.content = "Salut".into();
        m.username = "  Bot  ".into();
        m.mentions = MentionPolicy::Users;
        m.suppress_notifications = true;
        let mut e = new_embed();
        e.title = "Titre".into();
        e.color = Some(0x4641d9);
        e.image.url = "attachment://img.png".into();
        e.fields.push(EmbedField { id: "f".into(), name: String::new(), value: "v".into(), inline: true });
        m.embeds.push(e);
        let color_only = Embed { color: Some(1), ..new_embed() };
        m.embeds.push(color_only);
        m.attachments.push(LocalAttachment { name: "img.png".into(), embed_ref: Some(EmbedRef { embed_id: "x".into(), slot: EmbedSlot::Image }), ..Default::default() });
        m.attachments.push(LocalAttachment { name: "old.png".into(), embed_ref: Some(EmbedRef { embed_id: "x".into(), slot: EmbedSlot::Image }), ..Default::default() });
        m.attachments.push(LocalAttachment { name: "doc.pdf".into(), spoiler: true, ..Default::default() });
        m
    }

    #[test]
    fn payload_matches_old_app() {
        let p = Value::Object(message_to_payload(&sample(), false));
        let keys: Vec<&str> = p.as_object().unwrap().keys().map(String::as_str).collect();
        assert_eq!(keys, ["content", "embeds", "flags", "allowed_mentions", "username", "attachments"]);
        assert_eq!(p["embeds"].as_array().unwrap().len(), 1, "l'embed avec seulement une couleur est retiré");
        assert_eq!(p["embeds"][0]["fields"][0]["name"], "\u{200b}");
        assert_eq!(p["flags"], 4096);
        assert_eq!(p["username"], "Bot");
        assert_eq!(p["allowed_mentions"]["parse"], json!(["users"]));
        assert_eq!(p["attachments"], json!([{ "id": 0, "filename": "img.png" }, { "id": 1, "filename": "SPOILER_doc.pdf", "flags": 8 }]));
    }

    #[test]
    fn edit_payload_keeps_empty_content() {
        let m = new_message();
        let p = message_to_payload(&m, true);
        assert_eq!(p["content"], "");
        assert!(!p.contains_key("username"));
    }

    #[test]
    fn export_import_roundtrip() {
        let mut state = EditorState { targets: vec![new_target("https://api.fluxer.app/webhooks/123456/abcdefghijkl")], messages: vec![sample()] };
        state.messages[0].thread_mode = ThreadMode::Thread;
        state.messages[0].thread_id = "999999".into();
        state.messages[0].reference = "777777".into();
        let text = export_state(&state, true);
        let back = import_state(&text, &EditorState::default()).unwrap();
        assert_eq!(back.targets[0].url, state.targets[0].url);
        let m = &back.messages[0];
        assert_eq!(m.content, "Salut");
        assert_eq!(m.thread_mode, ThreadMode::Thread);
        assert_eq!(m.thread_id, "999999");
        assert_eq!(m.reference, "777777");
        assert!(m.suppress_notifications);
        assert_eq!(m.embeds[0].color, Some(0x4641d9));
    }

    #[test]
    fn import_discohook_shapes() {
        let cur = EditorState { targets: vec![new_target("keep")], messages: vec![] };
        let one = import_state(r##"{"content":"a","embeds":[{"title":"t","color":"#FF0000"},{"type":"image"}]}"##, &cur).unwrap();
        assert_eq!(one.targets[0].url, "keep");
        assert_eq!(one.messages[0].embeds.len(), 1);
        assert_eq!(one.messages[0].embeds[0].color, Some(0xff0000));
        let many = import_state(r#"[{"content":"a"},{"content":"b","thread_name":"Post"}]"#, &cur).unwrap();
        assert_eq!(many.messages[1].thread_mode, ThreadMode::ForumPost);
        assert!(matches!(import_state("[]", &cur), Err(CoreError::Invalid("no_messages"))));
    }

    #[test]
    fn polls_are_sent_like_fluxer_expects_and_never_on_edits() {
        let mut m = new_message();
        m.poll = Some(Poll {
            question: PollQuestion { text: " Pizza ? ".into() },
            answers: vec![
                PollAnswer { id: "k1".into(), poll_media: PollMedia { text: "Oui".into(), emoji: Some(PollEmoji { id: None, name: "🍕".into(), animated: false }) } },
                PollAnswer { id: "k2".into(), poll_media: PollMedia { text: "Non".into(), emoji: Some(PollEmoji { id: Some("42".into()), name: "nope".into(), animated: true }) } },
            ],
            duration: 72,
            allow_multiselect: true,
            anonymous_voting: true,
            results_visibility: Some(1),
        });
        let p = message_to_payload(&m, false);
        assert_eq!(
            p["poll"],
            json!({
                "question": { "text": "Pizza ?" },
                "answers": [
                    { "poll_media": { "text": "Oui", "emoji": { "name": "🍕" } } },
                    { "poll_media": { "text": "Non", "emoji": { "id": "42", "name": "nope", "animated": true } } },
                ],
                "duration": 72, "allow_multiselect": true, "anonymous_voting": true, "results_visibility": 1, "layout_type": 1,
            })
        );
        assert!(message_to_payload(&m, true).get("poll").is_none());
        // aller-retour par l'export
        let back = message_from_api(&Value::Object(p));
        let poll = back.poll.unwrap();
        assert_eq!(poll.answers.len(), 2);
        assert_eq!(poll.answers[1].poll_media.emoji.as_ref().unwrap().id.as_deref(), Some("42"));
        assert_eq!((poll.duration, poll.anonymous_voting, poll.results_visibility), (72, true, Some(1)));
        // visibilité par défaut de Fluxer
        assert_eq!(Poll { anonymous_voting: true, ..Default::default() }.effective_visibility(), 2);
        assert_eq!(Poll::default().effective_visibility(), 0);
    }
}
