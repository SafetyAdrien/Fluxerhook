//! Composants de message, repris de DiscoAppHooks (`engine.rs`, `convert.rs`, `validate.rs`) :
//! rangées de boutons et menus déroulants (message classique) et Components V2 (conteneurs,
//! sections, textes, galeries, séparateurs, fichiers), au format de l'API (celui de Discord, que
//! Fluxer reprend).
//!
//! Fluxer prépare ces composants : l'app les garde dans le brouillon, les affiche dans l'aperçu et
//! les exporte, mais ne les envoie pas encore. Leurs problèmes sont donc des avertissements, qui ne
//! bloquent jamais l'envoi du reste du message.
//!
//! Dans le brouillon, chaque composant (et chaque option, média de galerie) porte une clé `_key`,
//! stable pour l'interface (glisser-déposer, boîtes repliées) ; elle est retirée à l'export. Le
//! champ `id` reste celui de l'API (numérique, facultatif).

use serde_json::{Value, json};

use crate::document::{Issue, Severity};
use crate::ids::uid;

/// Types de composants.
pub mod ct {
    pub const ACTION_ROW: u64 = 1;
    pub const BUTTON: u64 = 2;
    pub const STRING_SELECT: u64 = 3;
    pub const USER_SELECT: u64 = 5;
    pub const ROLE_SELECT: u64 = 6;
    pub const MENTIONABLE_SELECT: u64 = 7;
    pub const CHANNEL_SELECT: u64 = 8;
    pub const SECTION: u64 = 9;
    pub const TEXT_DISPLAY: u64 = 10;
    pub const THUMBNAIL: u64 = 11;
    pub const MEDIA_GALLERY: u64 = 12;
    pub const FILE: u64 = 13;
    pub const SEPARATOR: u64 = 14;
    pub const CONTAINER: u64 = 17;

    pub fn is_select(t: u64) -> bool {
        matches!(t, STRING_SELECT | USER_SELECT | ROLE_SELECT | MENTIONABLE_SELECT | CHANNEL_SELECT)
    }
}

/// Styles de boutons.
pub mod bs {
    pub const PRIMARY: u64 = 1;
    pub const SECONDARY: u64 = 2;
    pub const SUCCESS: u64 = 3;
    pub const DANGER: u64 = 4;
    pub const LINK: u64 = 5;
    pub const PREMIUM: u64 = 6;
}

/// Drapeau d'un message Components V2.
pub const FLAG_IS_COMPONENTS_V2: u64 = 1 << 15;

/// Limites des composants (celles de l'API de Discord, reprises par Fluxer).
pub mod limits {
    pub const V1_ROWS: usize = 5;
    pub const ROW_WIDTH: usize = 5;
    pub const BUTTON_LABEL: usize = 80;
    pub const CUSTOM_ID: usize = 100;
    pub const SELECT_OPTIONS: usize = 25;
    pub const SELECT_PLACEHOLDER: usize = 150;
    pub const OPTION_TEXT: usize = 100;
    pub const GALLERY_ITEMS: usize = 10;
    pub const SECTION_TEXTS: usize = 3;
    pub const V2_TOTAL_COMPONENTS: usize = 40;
    pub const V2_TOTAL_TEXT: usize = 4000;
    pub const MEDIA_DESCRIPTION: usize = 1024;
}

fn key() -> String {
    uid()
}

fn new_custom_id() -> String {
    // fin de l'identifiant : compteur et partie aléatoire
    let id = uid();
    format!("fh_{}", &id[id.len().saturating_sub(8)..])
}

fn option_value() -> String {
    let id = uid();
    format!("option_{}", &id[id.len().saturating_sub(4)..])
}

/// Modèle d'un nouveau composant (`None` : type inconnu). Les textes partent vides.
pub fn template(kind: &str) -> Option<Value> {
    let mut v = match kind {
        "action_row" => json!({"type": ct::ACTION_ROW, "components": [template("button_link")?]}),
        "button_link" => json!({"type": ct::BUTTON, "style": bs::LINK, "label": "", "url": ""}),
        "button" => json!({"type": ct::BUTTON, "style": bs::PRIMARY, "label": "", "custom_id": new_custom_id()}),
        "string_select" => json!({"type": ct::STRING_SELECT, "custom_id": new_custom_id(), "options": [{"label": "", "value": "option_1"}]}),
        "select_option" => json!({"label": "", "value": option_value()}),
        "user_select" => json!({"type": ct::USER_SELECT, "custom_id": new_custom_id()}),
        "role_select" => json!({"type": ct::ROLE_SELECT, "custom_id": new_custom_id()}),
        "mentionable_select" => json!({"type": ct::MENTIONABLE_SELECT, "custom_id": new_custom_id()}),
        "channel_select" => json!({"type": ct::CHANNEL_SELECT, "custom_id": new_custom_id()}),
        "select_row" => json!({"type": ct::ACTION_ROW, "components": [template("string_select")?]}),
        "text_display" => json!({"type": ct::TEXT_DISPLAY, "content": ""}),
        // couleur de marque de Fluxer
        "container" => json!({"type": ct::CONTAINER, "accent_color": 0x4641D9, "components": [{"type": ct::TEXT_DISPLAY, "content": ""}]}),
        "section" => json!({"type": ct::SECTION, "components": [{"type": ct::TEXT_DISPLAY, "content": ""}], "accessory": template("thumbnail")?}),
        "thumbnail" => json!({"type": ct::THUMBNAIL, "media": {"url": ""}}),
        "media_gallery" => json!({"type": ct::MEDIA_GALLERY, "items": []}),
        "gallery_item" => json!({"media": {"url": ""}}),
        "separator" => json!({"type": ct::SEPARATOR, "divider": true, "spacing": 1}),
        "file" => json!({"type": ct::FILE, "file": {"url": "attachment://"}}),
        _ => return None,
    };
    assign_keys(&mut v);
    Some(v)
}

/// Donne une clé `_key` à chaque composant, option et média qui n'en a pas.
pub fn assign_keys(v: &mut Value) {
    match v {
        Value::Array(items) => items.iter_mut().for_each(assign_keys),
        Value::Object(o) => {
            let keyed = o.contains_key("type") || o.contains_key("media") || (o.contains_key("label") && o.contains_key("value"));
            if keyed && !o.get("_key").is_some_and(|k| k.as_str().is_some_and(|s| !s.is_empty())) {
                o.insert("_key".into(), key().into());
            }
            for k in ["components", "accessory", "items", "options"] {
                if let Some(child) = o.get_mut(k) {
                    assign_keys(child);
                }
            }
        }
        _ => {}
    }
}

/// Nouvelles clés pour une copie (« Dupliquer »).
pub fn regenerate_keys(v: &mut Value) {
    match v {
        Value::Array(items) => items.iter_mut().for_each(regenerate_keys),
        Value::Object(o) => {
            if o.contains_key("_key") {
                o.insert("_key".into(), key().into());
            }
            o.values_mut().for_each(regenerate_keys);
        }
        _ => {}
    }
}

/// Composants sans les clés du brouillon (export, format de l'API).
pub fn strip_keys(v: &Value) -> Value {
    match v {
        Value::Array(items) => Value::Array(items.iter().map(strip_keys).collect()),
        Value::Object(o) => Value::Object(o.iter().filter(|(k, _)| k.as_str() != "_key").map(|(k, v)| (k.clone(), strip_keys(v))).collect()),
        other => other.clone(),
    }
}

fn get_u64(v: &Value, k: &str) -> Option<u64> {
    v.get(k).and_then(Value::as_u64)
}

fn get_str<'a>(v: &'a Value, k: &str) -> Option<&'a str> {
    v.get(k).and_then(Value::as_str)
}

fn arr<'a>(v: &'a Value, k: &str) -> &'a [Value] {
    v.get(k).and_then(Value::as_array).map(Vec::as_slice).unwrap_or(&[])
}

/// Nombre de composants (sections : textes et accessoire compris), pour la limite des 40.
pub fn count(components: &[Value]) -> usize {
    components
        .iter()
        .map(|c| {
            1 + count(arr(c, "components")) + usize::from(c.get("accessory").is_some_and(Value::is_object))
        })
        .sum()
}

/// Message de l'éditeur → Components V2 (portage de `convertMessageToComponents` de Discohook) :
/// le contenu devient un texte, chaque embed un conteneur (auteur, titre, description, champs,
/// miniature en section, images en galerie, pied de page). Un message déjà en V2 est rendu tel quel.
pub fn to_v2(message: &Value) -> Value {
    if message.get("componentsV2").and_then(Value::as_bool) == Some(true) {
        return message.clone();
    }
    let mut out = message.clone();
    let mut components: Vec<Value> = vec![];
    let nonempty = |s: Option<&str>| s.map(str::trim).filter(|s| !s.is_empty()).map(String::from);
    if let Some(content) = nonempty(get_str(message, "content")) {
        components.push(json!({"type": ct::TEXT_DISPLAY, "content": content}));
    }
    for embed in arr(message, "embeds") {
        let sub = |k: &str, f: &str| nonempty(embed.get(k).and_then(|o| get_str(o, f)));
        let mut children: Vec<Value> = vec![];
        if let Some(name) = sub("author", "name") {
            let content = match sub("author", "url") {
                Some(url) => format!("-# [{name}]({url})"),
                None => format!("-# {name}"),
            };
            children.push(json!({"type": ct::TEXT_DISPLAY, "content": content}));
        }
        let mut body: Vec<Value> = vec![];
        if let Some(title) = nonempty(get_str(embed, "title")) {
            let content = match nonempty(get_str(embed, "url")) {
                Some(url) => format!("### [{title}]({url})"),
                None => format!("### {title}"),
            };
            body.push(json!({"type": ct::TEXT_DISPLAY, "content": content}));
        }
        if let Some(desc) = nonempty(get_str(embed, "description")) {
            body.push(json!({"type": ct::TEXT_DISPLAY, "content": desc}));
        }
        let fields = arr(embed, "fields");
        if !fields.is_empty() {
            let text = fields
                .iter()
                .map(|f| format!("**{}**\n\n{}", get_str(f, "name").unwrap_or(""), get_str(f, "value").unwrap_or("")))
                .collect::<Vec<_>>()
                .join("\n");
            body.push(json!({"type": ct::TEXT_DISPLAY, "content": text}));
        }
        match sub("thumbnail", "url") {
            Some(url) if !body.is_empty() => children.push(json!({
                "type": ct::SECTION,
                "components": body.into_iter().take(limits::SECTION_TEXTS).collect::<Vec<_>>(),
                "accessory": {"type": ct::THUMBNAIL, "media": {"url": url}}
            })),
            _ => children.extend(body),
        }
        if let Some(url) = sub("image", "url") {
            children.push(json!({"type": ct::MEDIA_GALLERY, "items": [{"media": {"url": url}}]}));
        }
        if let Some(text) = sub("footer", "text") {
            children.push(json!({"type": ct::TEXT_DISPLAY, "content": format!("-# {text}")}));
        }
        if children.is_empty() {
            continue;
        }
        let mut container = json!({"type": ct::CONTAINER, "components": children});
        if let Some(color) = embed.get("color").filter(|c| c.is_u64()) {
            container["accent_color"] = color.clone();
        }
        components.push(container);
    }
    components.extend(arr(message, "components").iter().cloned());
    let mut components = Value::Array(components);
    assign_keys(&mut components);
    if let Some(o) = out.as_object_mut() {
        o.insert("content".into(), "".into());
        o.insert("embeds".into(), Value::Array(vec![]));
        o.insert("components".into(), components);
        o.insert("componentsV2".into(), true.into());
    }
    out
}

/* ---------- Validation (avertissements tant que Fluxer ne les prend pas en charge) ---------- */

struct Cx<'a> {
    out: &'a mut Vec<Issue>,
    total: usize,
    text: usize,
}

impl Cx<'_> {
    fn warn(&mut self, path: String, code: &'static str) {
        self.out.push(Issue { path, code, severity: Severity::Warning, len: None, max: None });
    }
    fn count(&mut self, path: String, code: &'static str, len: usize, max: usize) {
        self.out.push(Issue { path, code, severity: Severity::Warning, len: Some(len as u32), max: Some(max as u32) });
    }
    fn max_len(&mut self, path: String, text: Option<&str>, max: usize) {
        let len = text.map(crate::limits::js_len).unwrap_or(0);
        if len > max {
            self.count(path, "too_long", len, max);
        }
    }
    fn required(&mut self, path: String, text: Option<&str>) {
        if text.is_none_or(|t| t.trim().is_empty()) {
            self.warn(path, "required");
        }
    }
}

/// Problèmes des composants du message `base` (`/messages/0`), tous en avertissement.
pub fn validate(base: &str, message: &Value, out: &mut Vec<Issue>) {
    let components = arr(message, "components");
    let v2 = message.get("componentsV2").and_then(Value::as_bool) == Some(true);
    let mut cx = Cx { out, total: 0, text: 0 };
    let p = format!("{base}/components");
    if v2 {
        for (i, c) in components.iter().enumerate() {
            component(&mut cx, &format!("{p}/{i}"), c, true, None);
        }
        if cx.total > limits::V2_TOTAL_COMPONENTS {
            let total = cx.total;
            cx.count(p.clone(), "too_many", total, limits::V2_TOTAL_COMPONENTS);
        }
        if cx.text > limits::V2_TOTAL_TEXT {
            let text = cx.text;
            cx.count(p, "components_text_total", text, limits::V2_TOTAL_TEXT);
        }
    } else {
        if components.len() > limits::V1_ROWS {
            cx.count(p.clone(), "too_many", components.len(), limits::V1_ROWS);
        }
        for (i, c) in components.iter().enumerate() {
            let cp = format!("{p}/{i}");
            if get_u64(c, "type") != Some(ct::ACTION_ROW) {
                cx.warn(cp, "component_needs_v2");
                continue;
            }
            component(&mut cx, &cp, c, false, None);
        }
    }
}

fn component(cx: &mut Cx, p: &str, c: &Value, v2: bool, parent: Option<u64>) {
    cx.total += 1;
    let Some(t) = get_u64(c, "type") else {
        cx.warn(p.into(), "component_unknown");
        return;
    };
    match t {
        ct::ACTION_ROW => {
            let children = arr(c, "components");
            if children.is_empty() {
                cx.warn(p.into(), "component_empty");
            }
            let selects = children.iter().filter(|x| get_u64(x, "type").is_some_and(ct::is_select)).count();
            if selects > 0 && children.len() > 1 {
                cx.warn(p.into(), "select_alone");
            }
            if children.len() > limits::ROW_WIDTH {
                cx.count(p.into(), "too_many", children.len(), limits::ROW_WIDTH);
            }
            for (i, child) in children.iter().enumerate() {
                component(cx, &format!("{p}/components/{i}"), child, v2, Some(t));
            }
        }
        ct::BUTTON => button(cx, p, c),
        t if ct::is_select(t) => select(cx, p, c, t),
        ct::TEXT_DISPLAY => {
            let content = get_str(c, "content").unwrap_or("");
            cx.required(format!("{p}/content"), Some(content));
            cx.text += crate::limits::js_len(content);
            if !v2 {
                cx.warn(p.into(), "component_needs_v2");
            }
        }
        ct::SECTION => {
            let texts = arr(c, "components");
            if texts.is_empty() || texts.len() > limits::SECTION_TEXTS {
                cx.count(p.into(), "too_many", texts.len(), limits::SECTION_TEXTS);
            }
            for (i, child) in texts.iter().enumerate() {
                let cp = format!("{p}/components/{i}");
                if get_u64(child, "type") != Some(ct::TEXT_DISPLAY) {
                    cx.warn(cp.clone(), "component_not_allowed");
                }
                component(cx, &cp, child, v2, Some(t));
            }
            match c.get("accessory").filter(|a| a.is_object()) {
                Some(acc) => {
                    cx.total += 1;
                    match get_u64(acc, "type") {
                        Some(ct::BUTTON) => button(cx, &format!("{p}/accessory"), acc),
                        Some(ct::THUMBNAIL) => media(cx, &format!("{p}/accessory/media/url"), acc.get("media")),
                        _ => cx.warn(format!("{p}/accessory"), "component_not_allowed"),
                    }
                }
                None => cx.warn(format!("{p}/accessory"), "required"),
            }
        }
        ct::THUMBNAIL => media(cx, &format!("{p}/media/url"), c.get("media")),
        ct::MEDIA_GALLERY => {
            let items = arr(c, "items");
            if items.is_empty() || items.len() > limits::GALLERY_ITEMS {
                cx.count(p.into(), "too_many", items.len(), limits::GALLERY_ITEMS);
            }
            for (i, item) in items.iter().enumerate() {
                let ip = format!("{p}/items/{i}");
                media(cx, &format!("{ip}/media/url"), item.get("media"));
                cx.max_len(format!("{ip}/description"), get_str(item, "description"), limits::MEDIA_DESCRIPTION);
            }
        }
        ct::FILE => {
            let url = c.get("file").and_then(|f| get_str(f, "url")).unwrap_or("");
            if !url.starts_with("attachment://") || url.len() <= "attachment://".len() {
                cx.warn(format!("{p}/file/url"), "required");
            }
        }
        ct::SEPARATOR => {
            if get_u64(c, "spacing").is_some_and(|s| !(1..=2).contains(&s)) {
                cx.warn(format!("{p}/spacing"), "component_invalid");
            }
        }
        ct::CONTAINER => {
            if parent.is_some() {
                cx.warn(p.into(), "component_not_allowed");
            }
            let children = arr(c, "components");
            if children.is_empty() {
                cx.warn(p.into(), "component_empty");
            }
            if c.get("accent_color").is_some_and(|v| !v.is_null() && v.as_u64().is_none_or(|n| n > 0xFF_FF_FF)) {
                cx.warn(format!("{p}/accent_color"), "component_invalid");
            }
            for (i, child) in children.iter().enumerate() {
                let cp = format!("{p}/components/{i}");
                let allowed = matches!(
                    get_u64(child, "type"),
                    Some(ct::ACTION_ROW | ct::TEXT_DISPLAY | ct::SECTION | ct::MEDIA_GALLERY | ct::SEPARATOR | ct::FILE)
                );
                if !allowed {
                    cx.warn(cp.clone(), "component_not_allowed");
                }
                component(cx, &cp, child, v2, Some(t));
            }
        }
        _ => cx.warn(p.into(), "component_unknown"),
    }
}

fn button(cx: &mut Cx, p: &str, b: &Value) {
    let style = get_u64(b, "style").unwrap_or(0);
    let label = get_str(b, "label");
    cx.max_len(format!("{p}/label"), label, limits::BUTTON_LABEL);
    let has_emoji = b.get("emoji").is_some_and(|e| e.get("id").is_some() || get_str(e, "name").is_some_and(|n| !n.is_empty()));
    let needs_label = label.is_none_or(str::is_empty) && !has_emoji;
    match style {
        bs::LINK => {
            match get_str(b, "url") {
                Some(u) if u.starts_with("https://") || u.starts_with("http://") => {}
                Some(u) if !u.is_empty() => cx.warn(format!("{p}/url"), "bad_url"),
                _ => cx.warn(format!("{p}/url"), "required"),
            }
            if needs_label {
                cx.warn(format!("{p}/label"), "button_label_or_emoji");
            }
        }
        bs::PREMIUM => {
            if get_str(b, "sku_id").is_none() {
                cx.warn(format!("{p}/sku_id"), "required");
            }
        }
        bs::PRIMARY | bs::SECONDARY | bs::SUCCESS | bs::DANGER => {
            if needs_label {
                cx.warn(format!("{p}/label"), "button_label_or_emoji");
            }
            custom_id(cx, p, b);
        }
        _ => cx.warn(format!("{p}/style"), "component_invalid"),
    }
}

fn custom_id(cx: &mut Cx, p: &str, c: &Value) {
    let id = get_str(c, "custom_id");
    cx.required(format!("{p}/custom_id"), id);
    cx.max_len(format!("{p}/custom_id"), id, limits::CUSTOM_ID);
}

fn select(cx: &mut Cx, p: &str, s: &Value, t: u64) {
    custom_id(cx, p, s);
    cx.max_len(format!("{p}/placeholder"), get_str(s, "placeholder"), limits::SELECT_PLACEHOLDER);
    let min = get_u64(s, "min_values").unwrap_or(1);
    let max = get_u64(s, "max_values").unwrap_or(1);
    if min > 25 || max == 0 || max > 25 || min > max {
        cx.warn(format!("{p}/min_values"), "select_min_max");
    }
    if t == ct::STRING_SELECT {
        let options = arr(s, "options");
        if options.is_empty() || options.len() > limits::SELECT_OPTIONS {
            cx.count(format!("{p}/options"), "too_many", options.len(), limits::SELECT_OPTIONS);
        }
        if max as usize > options.len().max(1) {
            cx.warn(format!("{p}/max_values"), "select_min_max");
        }
        let mut seen = std::collections::HashSet::new();
        for (i, o) in options.iter().enumerate() {
            let op = format!("{p}/options/{i}");
            let value = get_str(o, "value").unwrap_or("");
            cx.required(format!("{op}/label"), get_str(o, "label"));
            if value.is_empty() {
                cx.warn(format!("{op}/value"), "required");
            } else if !seen.insert(value) {
                cx.warn(format!("{op}/value"), "duplicate_value");
            }
            for k in ["label", "value", "description"] {
                cx.max_len(format!("{op}/{k}"), get_str(o, k), limits::OPTION_TEXT);
            }
        }
    }
}

fn media(cx: &mut Cx, p: &str, m: Option<&Value>) {
    match m.and_then(|m| get_str(m, "url")).map(str::trim) {
        Some(u) if u.starts_with("https://") || u.starts_with("http://") || (u.starts_with("attachment://") && u.len() > 13) => {}
        Some(u) if !u.is_empty() => cx.warn(p.into(), "bad_url"),
        _ => cx.warn(p.into(), "required"),
    }
}

/* ---------- Déplacements (menu ⋯ d'un composant) ---------- */

/// Les composants d'un message de l'API (import, message chargé) : clés ajoutées.
pub fn from_api(raw: &Value) -> (Vec<Value>, bool) {
    let mut list = Value::Array(arr(raw, "components").to_vec());
    assign_keys(&mut list);
    let v2 = get_u64(raw, "flags").unwrap_or(0) & FLAG_IS_COMPONENTS_V2 != 0;
    (list.as_array().cloned().unwrap_or_default(), v2)
}

/// Déplace l'élément `from` (chemin JSON Pointer) dans la liste `to_array`, à la position `index`
/// (-1 : à la fin). Les index de `to_array` sont ceux d'avant le déplacement (DiscoAppHooks :
/// « Entrer dans le conteneur en dessous » vise le conteneur suivant, qui remonte d'un cran).
pub fn relocate(doc: &mut Value, from: &str, to_array: &str, index: i64) -> Result<(), &'static str> {
    let split = |p: &str| -> Vec<String> { p.trim_start_matches('/').split('/').map(String::from).collect() };
    let from_t = split(from);
    let (parent, last) = from_t.split_at(from_t.len().saturating_sub(1));
    let i: usize = last.first().and_then(|t| t.parse().ok()).ok_or("bad_path")?;
    let mut to_t = split(to_array);
    if to_t.starts_with(parent) && to_t.len() > parent.len() {
        if let Ok(j) = to_t[parent.len()].parse::<usize>() {
            if j == i {
                return Err("bad_path"); // dans lui-même
            }
            if j > i {
                to_t[parent.len()] = (j - 1).to_string();
            }
        }
    }
    let parent_ptr = if parent.is_empty() { String::new() } else { format!("/{}", parent.join("/")) };
    let item = doc.pointer_mut(&parent_ptr).and_then(Value::as_array_mut).filter(|a| i < a.len()).map(|a| a.remove(i)).ok_or("bad_path")?;
    let target = doc.pointer_mut(&format!("/{}", to_t.join("/"))).and_then(Value::as_array_mut).ok_or("bad_path")?;
    let at = if index < 0 { target.len() } else { (index as usize).min(target.len()) };
    target.insert(at, item);
    Ok(())
}

/// Enveloppe un composant dans un nouveau conteneur, à sa place.
pub fn wrap_in_container(item: Value) -> Value {
    let mut c = json!({"type": ct::CONTAINER, "accent_color": 0x4641D9, "components": [item]});
    assign_keys(&mut c);
    c
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn templates_have_keys_and_types() {
        for kind in [
            "action_row", "button_link", "button", "string_select", "select_option", "user_select", "role_select", "mentionable_select",
            "channel_select", "select_row", "text_display", "container", "section", "thumbnail", "media_gallery", "gallery_item",
            "separator", "file",
        ] {
            let t = template(kind).unwrap_or_else(|| panic!("{kind}"));
            assert!(t.get("_key").and_then(Value::as_str).is_some_and(|k| !k.is_empty()), "{kind}");
        }
        let row = template("select_row").unwrap();
        assert!(row["components"][0]["_key"].is_string(), "clés imbriquées");
        assert!(row["components"][0]["options"][0]["_key"].is_string(), "options");
        assert!(template("nope").is_none());
    }

    #[test]
    fn embed_becomes_container() {
        let m = json!({"id": "m", "content": "Salut", "componentsV2": false, "embeds": [{
            "title": "Titre", "url": "", "description": "Texte", "color": 4604377,
            "author": {"name": "Auteur", "url": "", "icon_url": ""}, "thumbnail": {"url": "https://x/t.png"},
            "image": {"url": "https://x/i.png"}, "footer": {"text": "Pied", "icon_url": ""},
            "fields": [{"name": "A", "value": "1", "inline": false}]
        }], "components": []});
        let v = to_v2(&m);
        assert_eq!(v["componentsV2"], true);
        assert_eq!(v["content"], "");
        assert!(v["embeds"].as_array().unwrap().is_empty());
        let c = v["components"].as_array().unwrap();
        assert_eq!(c[0]["type"], ct::TEXT_DISPLAY);
        assert_eq!(c[0]["content"], "Salut");
        assert_eq!(c[1]["type"], ct::CONTAINER);
        assert_eq!(c[1]["accent_color"], 4604377);
        let kids = c[1]["components"].as_array().unwrap();
        assert_eq!(kids[0]["content"], "-# Auteur");
        assert_eq!(kids[1]["type"], ct::SECTION);
        assert_eq!(kids[1]["components"][0]["content"], "### Titre");
        assert_eq!(kids[1]["accessory"]["media"]["url"], "https://x/t.png");
        assert_eq!(kids[2]["type"], ct::MEDIA_GALLERY);
        assert_eq!(kids[3]["content"], "-# Pied");
        assert!(c[1]["_key"].is_string());
        // déjà en V2 : inchangé
        assert_eq!(to_v2(&v), v);
    }

    #[test]
    fn issues_are_warnings_only() {
        let mut out = vec![];
        let m = json!({"componentsV2": false, "components": [
            {"type": 1, "components": [{"type": 2, "style": 5, "label": "", "url": "pas une url"}, {"type": 3, "custom_id": "s", "options": []}]},
            {"type": 10, "content": "texte hors V2"}
        ]});
        validate("/messages/0", &m, &mut out);
        assert!(!out.is_empty());
        assert!(out.iter().all(|i| i.severity == Severity::Warning));
        let paths: Vec<&str> = out.iter().map(|i| i.path.as_str()).collect();
        assert!(paths.contains(&"/messages/0/components/0"), "{paths:?}"); // menu pas seul
        assert!(paths.contains(&"/messages/0/components/0/components/0/url"));
        assert!(paths.contains(&"/messages/0/components/1"));
    }

    #[test]
    fn relocate_in_and_out_of_containers() {
        let mut doc = json!({"messages": [{"components": [
            {"type": 10, "content": "a"},
            {"type": 17, "components": [{"type": 10, "content": "b"}]},
        ]}]});
        // entrer dans le conteneur en dessous (il remonte d'un cran)
        relocate(&mut doc, "/messages/0/components/0", "/messages/0/components/1/components", 0).unwrap();
        let c = doc["messages"][0]["components"].as_array().unwrap();
        assert_eq!(c.len(), 1);
        assert_eq!(c[0]["components"][0]["content"], "a");
        // sortir du conteneur, juste après lui
        relocate(&mut doc, "/messages/0/components/0/components/1", "/messages/0/components", 1).unwrap();
        let c = doc["messages"][0]["components"].as_array().unwrap();
        assert_eq!(c[1]["content"], "b");
        assert!(relocate(&mut doc, "/messages/0/components/0", "/messages/0/components/0/components", 0).is_err());
    }

    #[test]
    fn counts_and_keys_roundtrip() {
        let mut c = json!([{"type": 17, "components": [{"type": 9, "components": [{"type": 10, "content": "a"}], "accessory": {"type": 11, "media": {"url": "https://x"}}}]}]);
        assign_keys(&mut c);
        assert_eq!(count(c.as_array().unwrap()), 4);
        let clean = strip_keys(&c);
        assert!(!clean.to_string().contains("_key"));
        let (list, v2) = from_api(&json!({"flags": 32768, "components": clean}));
        assert!(v2);
        assert!(list[0]["_key"].is_string());
    }
}
