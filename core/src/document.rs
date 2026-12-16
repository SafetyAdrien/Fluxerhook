//! Document de l'éditeur et historique (annuler / rétablir), repris du moteur de DiscoAppHooks
//! (`core/src/editor.rs`) : le brouillon est un arbre JSON, chaque modification est adressée par
//! un chemin JSON Pointer (RFC 6901) — `/messages/0/embeds/1/title` — et les frappes successives
//! dans un même champ ne font qu'une étape d'annulation.
//!
//! Différences avec DiscoAppHooks : le document garde le format du brouillon de FluxerHooks
//! (`{ targets, messages }`, éléments identifiés par `id`), celui des sauvegardes synchronisées avec
//! l'ancienne app ; un texte vidé reste `""` (l'ancienne app suppose tous les champs présents) ;
//! la validation suit les limites de Fluxer.

use std::time::{Duration, Instant};

use serde_json::{Map, Value, json};

use crate::error::{CoreError, Result};
use crate::ids::uid;
use crate::limits;

const MAX_UNDO: usize = 150;
const COALESCE_WINDOW: Duration = Duration::from_millis(900);

fn invalid(msg: String) -> CoreError {
    CoreError::Unsupported(msg)
}

pub fn parse_pointer(path: &str) -> Result<Vec<String>> {
    if path.is_empty() {
        return Ok(vec![]);
    }
    if !path.starts_with('/') {
        return Err(invalid(format!("chemin invalide : {path}")));
    }
    Ok(path[1..].split('/').map(|t| t.replace("~1", "/").replace("~0", "~")).collect())
}

fn index_of(token: &str, len: usize, allow_end: bool) -> Result<usize> {
    let i: usize = token.parse().map_err(|_| invalid(format!("index invalide : {token}")))?;
    if i < len || (allow_end && i == len) { Ok(i) } else { Err(invalid(format!("index hors limites : {i}"))) }
}

/// Descend jusqu'à `tokens` en créant les objets intermédiaires manquants.
fn walk_create<'a>(mut cur: &'a mut Value, tokens: &[String]) -> Result<&'a mut Value> {
    for t in tokens {
        if !cur.is_object() && !cur.is_array() {
            // Un scalaire ou `null` en chemin (ex. `footer: null`) devient un objet.
            *cur = Value::Object(Map::new());
        }
        cur = match cur {
            Value::Object(map) => map.entry(t.clone()).or_insert_with(|| Value::Object(Map::new())),
            Value::Array(items) => {
                let i = index_of(t, items.len(), false)?;
                &mut items[i]
            }
            _ => unreachable!(),
        };
    }
    Ok(cur)
}

fn walk<'a>(mut cur: &'a mut Value, tokens: &[String]) -> Result<&'a mut Value> {
    for t in tokens {
        cur = match cur {
            Value::Object(map) => map.get_mut(t).ok_or_else(|| invalid(format!("clé introuvable : {t}")))?,
            Value::Array(items) => {
                let i = index_of(t, items.len(), false)?;
                &mut items[i]
            }
            _ => return Err(invalid(format!("chemin invalide à « {t} »"))),
        };
    }
    Ok(cur)
}

/* ---------- Identifiants et modèles ---------- */

/// Donne un `id` à chaque élément de liste qui n'en a pas (destinations, messages, embeds, champs) :
/// c'est la clé stable de l'interface (glisser-déposer, boîtes repliées).
pub fn assign_ids(doc: &mut Value) {
    fn ensure(v: &mut Value) {
        if let Value::Object(o) = v
            && !o.get("id").is_some_and(|i| i.as_str().is_some_and(|s| !s.is_empty()))
        {
            o.insert("id".into(), uid().into());
        }
    }
    let Some(root) = doc.as_object_mut() else { return };
    for t in root.get_mut("targets").and_then(Value::as_array_mut).into_iter().flatten() {
        ensure(t);
    }
    for m in root.get_mut("messages").and_then(Value::as_array_mut).into_iter().flatten() {
        ensure(m);
        if let Some(c) = m.get_mut("components") {
            crate::components::assign_keys(c);
        }
        for e in m.get_mut("embeds").and_then(Value::as_array_mut).into_iter().flatten() {
            ensure(e);
            for f in e.get_mut("fields").and_then(Value::as_array_mut).into_iter().flatten() {
                ensure(f);
            }
        }
        for a in m.pointer_mut("/poll/answers").and_then(Value::as_array_mut).into_iter().flatten() {
            ensure(a);
        }
    }
}

/// Nouveaux identifiants pour une copie (« Dupliquer »).
fn regenerate_ids(v: &mut Value) {
    match v {
        Value::Object(map) => {
            if map.contains_key("id") {
                map.insert("id".into(), uid().into());
            }
            // clés des composants (`_key`), leur `id` numérique de l'API n'existant pas toujours
            if map.contains_key("_key") {
                map.insert("_key".into(), uid().into());
            }
            // l'`id` d'un émoji personnalisé est celui de Fluxer : il ne doit pas changer
            for (k, child) in map.iter_mut() {
                if k != "emoji" {
                    regenerate_ids(child);
                }
            }
        }
        Value::Array(items) => items.iter_mut().for_each(regenerate_ids),
        _ => {}
    }
}

/// Éléments neufs, complets (l'ancienne app suppose tous les champs présents).
pub fn template(kind: &str) -> Result<Value> {
    Ok(match kind {
        "target" => json!({ "id": uid(), "url": "", "enabled": true }),
        "field" => json!({ "id": uid(), "name": "", "value": "", "inline": false }),
        "embed" => json!({
            "id": uid(), "title": "", "url": "", "description": "", "color": null, "timestamp": null,
            "author": { "name": "", "url": "", "icon_url": "" }, "thumbnail": { "url": "" }, "image": { "url": "" },
            "footer": { "text": "", "icon_url": "" }, "fields": [],
        }),
        "message" => json!({
            "id": uid(), "collapsed": false, "content": "", "username": "", "avatar_url": "", "embeds": [], "attachments": [],
            "suppressEmbeds": false, "suppressNotifications": false, "mentions": "none", "threadMode": "channel",
            "thread_id": "", "thread_name": "", "applied_tags": [], "reference": "", "reply_to": "",
        }),
        // sondage neuf : une question, deux réponses, 24 h
        "poll" => json!({
            "question": { "text": "" },
            "answers": [template("poll_answer")?, template("poll_answer")?],
            "duration": 24, "allow_multiselect": false, "anonymous_voting": false,
        }),
        "poll_answer" => json!({ "id": uid(), "poll_media": { "text": "" } }),
        other => return crate::components::template(other).ok_or_else(|| invalid(format!("modèle inconnu : {other}"))),
    })
}

/// Brouillon vide : une destination et un message.
pub fn blank_doc() -> Value {
    json!({ "targets": [template("target").unwrap()], "messages": [template("message").unwrap()] })
}

/* ---------- Document et historique ---------- */

pub struct Document {
    pub doc: Value,
    undo: Vec<Value>,
    redo: Vec<Value>,
    /// Dernier champ texte modifié : les frappes rapprochées font une seule étape.
    last_text_edit: Option<(String, Instant)>,
    pub revision: u64,
    /// Heures (ms) des états des piles et de l'état actuel, pour l'historique.
    undo_at: Vec<i64>,
    redo_at: Vec<i64>,
    doc_at: i64,
    /// Ce qui a mené à chaque état (piles et état actuel), pour l'historique.
    undo_why: Vec<StepLabel>,
    redo_why: Vec<StepLabel>,
    doc_why: StepLabel,
}

/// Ce qu'a fait une étape : genre (edit, add, remove, move, restore, initial), texte français
/// à traduire (avec {0}, {1}) et ses valeurs.
#[derive(Debug, Clone, PartialEq, Eq, Default, serde::Serialize)]
pub struct StepLabel {
    pub kind: String,
    pub label: String,
    pub args: Vec<String>,
}

fn why(kind: &str, label: &str, args: &[usize]) -> StepLabel {
    StepLabel { kind: kind.into(), label: label.into(), args: args.iter().map(|n| n.to_string()).collect() }
}

fn ids(v: Option<&Value>) -> Vec<String> {
    v.and_then(Value::as_array).into_iter().flatten().map(|x| x.get("id").and_then(Value::as_str).unwrap_or_default().to_string()).collect()
}

fn count(v: Option<&Value>) -> usize {
    v.and_then(Value::as_array).map_or(0, Vec::len)
}

/// Décrit le passage de `a` à `b` (première différence trouvée).
fn describe(a: &Value, b: &Value) -> StepLabel {
    let (ma, mb) = (a.get("messages"), b.get("messages"));
    let (na, nb) = (count(ma), count(mb));
    if nb > na {
        return why("add", "Message {0} ajouté", &[nb]);
    }
    if nb < na {
        return why("remove", "Message supprimé", &[]);
    }
    if ids(ma) != ids(mb) {
        let (sa, sb) = (ids(ma), ids(mb));
        let mut x = sa.clone();
        x.sort();
        let mut y = sb.clone();
        y.sort();
        if x == y {
            return why("move", "Messages réordonnés", &[]);
        }
    }
    let (ta, tb) = (a.get("targets"), b.get("targets"));
    if ta != tb {
        return match count(tb).cmp(&count(ta)) {
            std::cmp::Ordering::Greater => why("add", "Destination ajoutée", &[]),
            std::cmp::Ordering::Less => why("remove", "Destination retirée", &[]),
            std::cmp::Ordering::Equal => why("edit", "Destinations modifiées", &[]),
        };
    }
    let empty = vec![];
    let la = ma.and_then(Value::as_array).unwrap_or(&empty);
    let lb = mb.and_then(Value::as_array).unwrap_or(&empty);
    for (i, (x, y)) in la.iter().zip(lb).enumerate() {
        if x == y {
            continue;
        }
        let n = i + 1;
        let (ea, eb) = (x.get("embeds"), y.get("embeds"));
        if count(eb) > count(ea) {
            return why("add", "Embed ajouté au message {0}", &[n]);
        }
        if count(eb) < count(ea) {
            return why("remove", "Embed retiré du message {0}", &[n]);
        }
        let (ca, cb) = (x.get("components"), y.get("components"));
        if count(cb) > count(ca) {
            return why("add", "Composant ajouté au message {0}", &[n]);
        }
        if count(cb) < count(ca) {
            return why("remove", "Composant retiré du message {0}", &[n]);
        }
        if count(x.get("attachments")) != count(y.get("attachments")) {
            return why("edit", "Fichiers du message {0} modifiés", &[n]);
        }
        if ea != eb {
            let (lea, leb) = (ea.and_then(Value::as_array).unwrap_or(&empty), eb.and_then(Value::as_array).unwrap_or(&empty));
            if ids(ea) != ids(eb) {
                return why("move", "Embeds du message {0} réordonnés", &[n]);
            }
            for (j, (p, q)) in lea.iter().zip(leb).enumerate() {
                if p == q {
                    continue;
                }
                let (fa, fb) = (count(p.get("fields")), count(q.get("fields")));
                if fb > fa {
                    return why("add", "Champ ajouté à l'embed {1} du message {0}", &[n, j + 1]);
                }
                if fb < fa {
                    return why("remove", "Champ retiré de l'embed {1} du message {0}", &[n, j + 1]);
                }
                return why("edit", "Embed {1} du message {0} modifié", &[n, j + 1]);
            }
        }
        if ca != cb {
            return why("edit", "Composants du message {0} modifiés", &[n]);
        }
        if x.get("content") != y.get("content") {
            return why("edit", "Contenu du message {0} modifié", &[n]);
        }
        if x.get("username") != y.get("username") || x.get("avatar_url") != y.get("avatar_url") {
            return why("edit", "Profil du message {0} modifié", &[n]);
        }
        if ["thread_id", "thread_name", "applied_tags", "_thread", "threadMode"].iter().any(|k| x.get(*k) != y.get(*k)) {
            return why("edit", "Destination du message {0} modifiée", &[n]);
        }
        if x.get("reference") != y.get("reference") {
            return why("edit", "Modification d'un message envoyé ({0})", &[n]);
        }
        if x.get("_name") != y.get("_name") {
            return why("edit", "Message {0} renommé", &[n]);
        }
        return why("edit", "Options du message {0} modifiées", &[n]);
    }
    why("edit", "Brouillon modifié", &[])
}

/// Étape de l'historique : `offset` < 0 pour annuler, > 0 pour rétablir, 0 pour l'état actuel.
#[derive(Debug, Clone, PartialEq, Eq, serde::Serialize)]
#[serde(rename_all = "camelCase")]
pub struct HistoryStep {
    pub offset: i64,
    pub at_ms: i64,
    pub messages: u32,
    pub embeds: u32,
    pub chars: u32,
    /// Ce qu'a fait l'étape qui a mené à cet état.
    #[serde(flatten)]
    pub why: StepLabel,
}

fn step(offset: i64, at_ms: i64, doc: &Value, why: &StepLabel) -> HistoryStep {
    let messages = doc.get("messages").and_then(Value::as_array).map(Vec::as_slice).unwrap_or_default();
    let len = |v: Option<&Value>| v.and_then(Value::as_str).map_or(0, |s| s.chars().count() as u32);
    let embeds: Vec<&Value> = messages.iter().flat_map(|m| m.get("embeds").and_then(Value::as_array).into_iter().flatten()).collect();
    let chars = messages.iter().map(|m| len(m.get("content"))).sum::<u32>() + embeds.iter().map(|e| len(e.get("title")) + len(e.get("description"))).sum::<u32>();
    HistoryStep { offset, at_ms, messages: messages.len() as u32, embeds: embeds.len() as u32, chars, why: why.clone() }
}

fn now_ms() -> i64 {
    crate::ids::now_ms() as i64
}

impl Document {
    pub fn new(mut doc: Value) -> Self {
        if !doc.is_object() {
            doc = blank_doc();
        }
        assign_ids(&mut doc);
        Self {
            doc,
            undo: vec![],
            redo: vec![],
            last_text_edit: None,
            revision: 1,
            undo_at: vec![],
            redo_at: vec![],
            doc_at: now_ms(),
            undo_why: vec![],
            redo_why: vec![],
            doc_why: why("initial", "Début de la session", &[]),
        }
    }

    pub fn can_undo(&self) -> bool {
        !self.undo.is_empty()
    }

    pub fn can_redo(&self) -> bool {
        !self.redo.is_empty()
    }

    fn checkpoint(&mut self, text_path: Option<&str>) {
        if let (Some(path), Some((last, at))) = (text_path, &self.last_text_edit)
            && last == path
            && at.elapsed() < COALESCE_WINDOW
        {
            self.last_text_edit = Some((path.to_string(), Instant::now()));
            self.redo.clear();
            self.redo_at.clear();
            self.redo_why.clear();
            return;
        }
        self.last_text_edit = text_path.map(|p| (p.to_string(), Instant::now()));
        self.undo.push(self.doc.clone());
        self.undo_at.push(self.doc_at);
        self.undo_why.push(self.doc_why.clone());
        if self.undo.len() > MAX_UNDO {
            self.undo.remove(0);
            self.undo_at.remove(0);
            self.undo_why.remove(0);
        }
        self.redo.clear();
        self.redo_at.clear();
        self.redo_why.clear();
    }

    /// Toutes les étapes, de la plus ancienne à la plus récente (annulables, actuelle, rétablissables).
    pub fn history(&self) -> Vec<HistoryStep> {
        let n = self.undo.len() as i64;
        let blank = StepLabel::default();
        let mut out: Vec<HistoryStep> = self
            .undo
            .iter()
            .zip(&self.undo_at)
            .enumerate()
            .map(|(i, (d, at))| step(i as i64 - n, *at, d, self.undo_why.get(i).unwrap_or(&blank)))
            .collect();
        out.push(step(0, self.doc_at, &self.doc, &self.doc_why));
        let r = self.redo.len();
        out.extend(self.redo.iter().zip(&self.redo_at).rev().enumerate().map(|(i, (d, at))| step(i as i64 + 1, *at, d, self.redo_why.get(r - 1 - i).unwrap_or(&blank))));
        out
    }

    /// Vide l'historique : l'état actuel devient le point de départ.
    pub fn clear_history(&mut self) {
        self.undo.clear();
        self.undo_at.clear();
        self.undo_why.clear();
        self.redo.clear();
        self.redo_at.clear();
        self.redo_why.clear();
        self.last_text_edit = None;
        self.doc_why = why("initial", "Nouveau point de départ", &[]);
        self.revision += 1;
    }

    /// Va à l'étape `offset` (négatif : annuler autant de fois ; positif : rétablir).
    pub fn go_to(&mut self, offset: i64) {
        for _ in 0..offset.unsigned_abs() {
            let moved = if offset < 0 { self.undo() } else { self.redo() };
            if !moved {
                break;
            }
        }
    }

    /// Applique la modification sur une copie : document et historique ne changent que si elle réussit.
    fn mutate(&mut self, text_path: Option<&str>, f: impl FnOnce(&mut Value) -> Result<()>) -> Result<()> {
        let mut next = self.doc.clone();
        f(&mut next)?;
        assign_ids(&mut next);
        if next == self.doc {
            return Ok(());
        }
        let label = describe(&self.doc, &next);
        self.checkpoint(text_path);
        self.doc_why = label;
        self.doc = next;
        self.doc_at = now_ms();
        self.revision += 1;
        Ok(())
    }

    pub fn set(&mut self, path: &str, value: Value) -> Result<()> {
        let tokens = parse_pointer(path)?;
        let is_text = value.is_string();
        self.mutate(is_text.then_some(path), |doc| {
            let Some((last, parent)) = tokens.split_last() else {
                *doc = value;
                return Ok(());
            };
            match walk_create(doc, parent)? {
                Value::Object(map) => {
                    map.insert(last.clone(), value);
                }
                Value::Array(items) => {
                    let i = index_of(last, items.len(), false)?;
                    items[i] = value;
                }
                _ => return Err(invalid(format!("impossible d'écrire {path}"))),
            }
            Ok(())
        })
    }

    /// Texte d'un champ (vide compris : le champ reste présent).
    pub fn set_text(&mut self, path: &str, text: String) -> Result<()> {
        self.set(path, Value::String(text))
    }

    pub fn remove(&mut self, path: &str) -> Result<()> {
        let tokens = parse_pointer(path)?;
        let Some((last, parent)) = tokens.split_last() else {
            return Err(invalid("impossible de supprimer la racine".into()));
        };
        self.mutate(None, |doc| {
            match walk(doc, parent)? {
                Value::Object(map) => {
                    map.shift_remove(last);
                }
                Value::Array(items) => {
                    let i = index_of(last, items.len(), false)?;
                    items.remove(i);
                }
                _ => return Err(invalid(format!("impossible de supprimer {path}"))),
            }
            Ok(())
        })
    }

    /// Insère dans la liste `array_path` (créée au besoin) ; index négatif = à la fin.
    pub fn insert(&mut self, array_path: &str, index: i64, value: Value) -> Result<()> {
        let tokens = parse_pointer(array_path)?;
        self.mutate(None, |doc| {
            let target = walk_create(doc, &tokens)?;
            if !target.is_array() {
                if target.as_object().is_none_or(Map::is_empty) {
                    *target = Value::Array(vec![]);
                } else {
                    return Err(invalid(format!("{array_path} n'est pas une liste")));
                }
            }
            let items = target.as_array_mut().expect("liste");
            let i = if index < 0 { items.len() } else { (index as usize).min(items.len()) };
            items.insert(i, value);
            Ok(())
        })
    }

    pub fn move_item(&mut self, array_path: &str, from: usize, to: usize) -> Result<()> {
        let tokens = parse_pointer(array_path)?;
        self.mutate(None, |doc| {
            let items = walk(doc, &tokens)?.as_array_mut().ok_or_else(|| invalid(format!("{array_path} n'est pas une liste")))?;
            if from >= items.len() || to >= items.len() {
                return Err(invalid("déplacement hors limites".into()));
            }
            let item = items.remove(from);
            items.insert(to, item);
            Ok(())
        })
    }

    /// Duplique l'élément juste après lui, avec de nouveaux identifiants.
    pub fn duplicate(&mut self, item_path: &str) -> Result<()> {
        let tokens = parse_pointer(item_path)?;
        let (last, parent) = tokens.split_last().ok_or_else(|| invalid("chemin vide".into()))?;
        self.mutate(None, |doc| {
            let items = walk(doc, parent)?.as_array_mut().ok_or_else(|| invalid(format!("{item_path} n'est pas un élément de liste")))?;
            let i = index_of(last, items.len(), false)?;
            let mut copy = items[i].clone();
            regenerate_ids(&mut copy);
            // Une copie n'édite pas le message envoyé de l'original.
            if let Some(o) = copy.as_object_mut()
                && o.contains_key("reference")
            {
                o.insert("reference".into(), "".into());
                o.shift_remove("lastSent");
            }
            items.insert(i + 1, copy);
            Ok(())
        })
    }

    /// Réordonne la liste selon les `id` donnés (résultat d'un glisser-déposer), en une étape.
    /// Les éléments non cités gardent leur ordre, à la fin.
    pub fn reorder(&mut self, array_path: &str, ids: &[String]) -> Result<()> {
        let tokens = parse_pointer(array_path)?;
        self.mutate(None, |doc| {
            let items = walk(doc, &tokens)?.as_array_mut().ok_or_else(|| invalid(format!("{array_path} n'est pas une liste")))?;
            let id_of = |v: &Value| v.get("id").and_then(Value::as_str).map(String::from);
            let mut rest = std::mem::take(items);
            let mut ordered = Vec::with_capacity(rest.len());
            for k in ids {
                if let Some(pos) = rest.iter().position(|v| id_of(v).as_deref() == Some(k.as_str())) {
                    ordered.push(rest.remove(pos));
                }
            }
            ordered.extend(rest);
            *items = ordered;
            Ok(())
        })
    }

    /// Modification quelconque, en une étape d'annulation.
    pub fn transform(&mut self, f: impl FnOnce(&mut Value) -> Result<()>) -> Result<()> {
        self.mutate(None, f)
    }

    /// Comme [`Self::transform`], mais les appels rapprochés avec la même `key` font une seule étape.
    pub fn transform_typing(&mut self, key: &str, f: impl FnOnce(&mut Value) -> Result<()>) -> Result<()> {
        self.mutate(Some(key), f)
    }

    /// Remplace tout le document (import, sauvegarde chargée…), annulable.
    pub fn replace(&mut self, mut doc: Value) {
        assign_ids(&mut doc);
        self.checkpoint(None);
        self.doc_why = why("restore", "Brouillon remplacé", &[]);
        self.doc = doc;
        self.doc_at = now_ms();
        self.revision += 1;
    }

    pub fn undo(&mut self) -> bool {
        let Some(prev) = self.undo.pop() else { return false };
        self.redo.push(std::mem::replace(&mut self.doc, prev));
        self.redo_at.push(std::mem::replace(&mut self.doc_at, self.undo_at.pop().unwrap_or_default()));
        self.redo_why.push(std::mem::replace(&mut self.doc_why, self.undo_why.pop().unwrap_or_default()));
        self.last_text_edit = None;
        self.revision += 1;
        true
    }

    pub fn redo(&mut self) -> bool {
        let Some(next) = self.redo.pop() else { return false };
        self.undo.push(std::mem::replace(&mut self.doc, next));
        self.undo_at.push(std::mem::replace(&mut self.doc_at, self.redo_at.pop().unwrap_or_default()));
        self.undo_why.push(std::mem::replace(&mut self.doc_why, self.redo_why.pop().unwrap_or_default()));
        self.last_text_edit = None;
        self.revision += 1;
        true
    }
}

/* ---------- Validation (limites de Fluxer) ---------- */

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Severity {
    Error,
    Warning,
}

/// Problème signalé à un chemin du document. `code` est traduit par l'interface ; `max` et
/// `len` précisent un dépassement de longueur.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Issue {
    pub path: String,
    pub code: &'static str,
    pub severity: Severity,
    pub len: Option<u32>,
    pub max: Option<u32>,
}

fn s<'a>(v: &'a Value, k: &str) -> &'a str {
    v.get(k).and_then(Value::as_str).unwrap_or_default()
}

/// Problèmes du brouillon : longueurs, champs requis, messages ou embeds vides.
pub fn validate(doc: &Value) -> Vec<Issue> {
    let mut out = Vec::new();
    let mut max = |path: String, text: &str, limit: usize| {
        let len = limits::js_len(text);
        if len > limit {
            out.push(Issue { path, code: "too_long", severity: Severity::Error, len: Some(len as u32), max: Some(limit as u32) });
        }
    };
    let messages = doc.get("messages").and_then(Value::as_array).cloned().unwrap_or_default();
    let mut issues = Vec::new();
    for (i, m) in messages.iter().enumerate() {
        let p = format!("/messages/{i}");
        max(format!("{p}/content"), s(m, "content"), limits::CONTENT);
        max(format!("{p}/username"), s(m, "username"), limits::USERNAME);
        max(format!("{p}/thread_name"), s(m, "thread_name"), limits::THREAD_NAME);
        let embeds = m.get("embeds").and_then(Value::as_array).cloned().unwrap_or_default();
        let files = m.get("attachments").and_then(Value::as_array).is_some_and(|a| !a.is_empty());
        let v2 = m.get("componentsV2").and_then(Value::as_bool) == Some(true);
        let has_components = m.get("components").and_then(Value::as_array).is_some_and(|a| !a.is_empty());
        if v2 {
            // Components V2 : bientôt sur Fluxer, le message ne peut pas encore partir
            issues.push(Issue { path: p.clone(), code: "components_v2_coming_soon", severity: Severity::Error, len: None, max: None });
        } else if s(m, "content").trim().is_empty() && embeds.is_empty() && !files && !m.get("poll").is_some_and(Value::is_object) {
            issues.push(Issue { path: p.clone(), code: "empty_message", severity: Severity::Error, len: None, max: None });
        }
        if let Some(poll) = m.get("poll").filter(|v| v.is_object()) {
            validate_poll(&format!("{p}/poll"), poll, &mut issues);
            if v2 {
                issues.push(Issue { path: format!("{p}/poll"), code: "poll_not_v2", severity: Severity::Error, len: None, max: None });
            }
            if !s(m, "reference").trim().is_empty() {
                issues.push(Issue { path: format!("{p}/poll"), code: "poll_not_editable", severity: Severity::Error, len: None, max: None });
            }
        }
        if has_components {
            if !v2 {
                // boutons et menus : gardés pour plus tard, le reste du message part
                issues.push(Issue { path: format!("{p}/components"), code: "components_coming_soon", severity: Severity::Warning, len: None, max: None });
            }
            crate::components::validate(&p, m, &mut issues);
        }
        if let Some(t) = m.get("_thread").filter(|t| t.is_object()) {
            max(format!("{p}/_thread/name"), s(t, "name"), limits::THREAD_NAME);
            let applies = s(m, "thread_name").trim().is_empty() && s(m, "thread_id").trim().is_empty() && s(m, "reference").trim().is_empty();
            if applies && s(t, "name").trim().is_empty() {
                issues.push(Issue { path: format!("{p}/_thread/name"), code: "required", severity: Severity::Error, len: None, max: None });
            }
        }
        if s(m, "threadMode") == "forum_post" && s(m, "thread_name").trim().is_empty() {
            issues.push(Issue { path: format!("{p}/thread_name"), code: "forum_title_required", severity: Severity::Error, len: None, max: None });
        }
        if embeds.len() > limits::EMBEDS {
            issues.push(Issue { path: format!("{p}/embeds"), code: "too_many", severity: Severity::Error, len: Some(embeds.len() as u32), max: Some(limits::EMBEDS as u32) });
        }
        let mut total = 0;
        for (j, e) in embeds.iter().enumerate() {
            let ep = format!("{p}/embeds/{j}");
            let sub = |k: &str, f: &str| e.get(k).map(|o| s(o, f)).unwrap_or_default().to_string();
            max(format!("{ep}/title"), s(e, "title"), limits::EMBED_TITLE);
            max(format!("{ep}/description"), s(e, "description"), limits::EMBED_DESCRIPTION);
            max(format!("{ep}/author/name"), &sub("author", "name"), limits::AUTHOR_NAME);
            max(format!("{ep}/footer/text"), &sub("footer", "text"), limits::FOOTER);
            let fields = e.get("fields").and_then(Value::as_array).cloned().unwrap_or_default();
            let visible = !s(e, "title").trim().is_empty()
                || !s(e, "description").trim().is_empty()
                || !sub("author", "name").trim().is_empty()
                || !sub("footer", "text").trim().is_empty()
                || !sub("image", "url").trim().is_empty()
                || !sub("thumbnail", "url").trim().is_empty()
                || !fields.is_empty();
            if !visible {
                issues.push(Issue { path: ep.clone(), code: "empty_embed", severity: Severity::Warning, len: None, max: None });
            }
            if fields.len() > limits::FIELDS {
                issues.push(Issue { path: format!("{ep}/fields"), code: "too_many", severity: Severity::Error, len: Some(fields.len() as u32), max: Some(limits::FIELDS as u32) });
            }
            for (k, f) in fields.iter().enumerate() {
                let fp = format!("{ep}/fields/{k}");
                for (key, limit) in [("name", limits::FIELD_NAME), ("value", limits::FIELD_VALUE)] {
                    if s(f, key).trim().is_empty() {
                        issues.push(Issue { path: format!("{fp}/{key}"), code: "required", severity: Severity::Error, len: None, max: None });
                    }
                    max(format!("{fp}/{key}"), s(f, key), limit);
                }
            }
            if let Ok(em) = serde_json::from_value::<crate::model::Embed>(e.clone()) {
                total += limits::embed_length(&em);
            }
        }
        if total > limits::EMBED_TOTAL {
            issues.push(Issue { path: format!("{p}/embeds"), code: "embeds_total", severity: Severity::Warning, len: Some(total as u32), max: Some(limits::EMBED_TOTAL as u32) });
        }
    }
    out.extend(issues);
    out
}

/// Sondage : question, 1 à 10 réponses non vides, durée de 1 h à 32 jours (limites de Fluxer).
fn validate_poll(p: &str, poll: &Value, out: &mut Vec<Issue>) {
    use crate::model::poll_limits as L;
    let mut push = |path: String, code: &'static str, len: Option<usize>, max: Option<usize>| {
        out.push(Issue { path, code, severity: Severity::Error, len: len.map(|v| v as u32), max: max.map(|v| v as u32) });
    };
    let question = poll.get("question").map(|q| s(q, "text")).unwrap_or_default();
    if question.trim().is_empty() {
        push(format!("{p}/question/text"), "poll_question_required", None, None);
    }
    let len = limits::js_len(question);
    if len > L::QUESTION {
        push(format!("{p}/question/text"), "too_long", Some(len), Some(L::QUESTION));
    }
    let answers = poll.get("answers").and_then(Value::as_array).cloned().unwrap_or_default();
    if answers.is_empty() {
        push(format!("{p}/answers"), "poll_answers_required", None, None);
    }
    if answers.len() > L::ANSWERS {
        push(format!("{p}/answers"), "too_many", Some(answers.len()), Some(L::ANSWERS));
    }
    for (i, a) in answers.iter().enumerate() {
        let path = format!("{p}/answers/{i}/poll_media/text");
        let text = a.get("poll_media").map(|m| s(m, "text")).unwrap_or_default();
        if text.trim().is_empty() {
            push(path.clone(), "poll_answer_required", None, None);
        }
        let len = limits::js_len(text);
        if len > L::ANSWER {
            push(path, "too_long", Some(len), Some(L::ANSWER));
        }
    }
    let hours = poll.get("duration").and_then(Value::as_u64).unwrap_or(24);
    if hours == 0 || hours > L::MAX_HOURS as u64 {
        push(format!("{p}/duration"), "poll_duration", None, None);
    }
}

#[cfg(test)]
mod poll_tests {
    use super::*;

    fn codes(doc: Value) -> Vec<(String, &'static str)> {
        validate(&doc).into_iter().map(|i| (i.path, i.code)).collect()
    }

    #[test]
    fn a_poll_is_content_and_is_checked_like_fluxer() {
        let ok = codes(json!({ "messages": [{ "poll": { "question": { "text": "Pizza ?" }, "answers": [{ "poll_media": { "text": "Oui" } }], "duration": 24 } }] }));
        assert!(ok.is_empty(), "{ok:?}");
        let bad = codes(json!({ "messages": [{ "reference": "123", "poll": { "question": { "text": " " }, "answers": [{ "poll_media": { "text": "" } }], "duration": 999 } }] }));
        for want in [
            ("/messages/0/poll/question/text", "poll_question_required"),
            ("/messages/0/poll/answers/0/poll_media/text", "poll_answer_required"),
            ("/messages/0/poll/duration", "poll_duration"),
            ("/messages/0/poll", "poll_not_editable"),
        ] {
            assert!(bad.iter().any(|(p, c)| p == want.0 && *c == want.1), "{want:?} dans {bad:?}");
        }
        let many: Vec<Value> = (0..11).map(|i| json!({ "poll_media": { "text": format!("R{i}") } })).collect();
        let too_many = codes(json!({ "messages": [{ "poll": { "question": { "text": "Q" }, "answers": many } }] }));
        assert!(too_many.iter().any(|(p, c)| p == "/messages/0/poll/answers" && *c == "too_many"));
    }

    #[test]
    fn duplicating_keeps_custom_emoji_ids() {
        let mut v = json!({ "id": "a", "poll": { "answers": [{ "id": "k", "poll_media": { "emoji": { "id": "999", "name": "fx" } } }] } });
        regenerate_ids(&mut v);
        assert_ne!(v["id"], "a");
        assert_ne!(v["poll"]["answers"][0]["id"], "k");
        assert_eq!(v["poll"]["answers"][0]["poll_media"]["emoji"]["id"], "999");
    }
}

#[cfg(test)]
mod history_tests {
    use super::*;

    #[test]
    fn history_lists_steps_and_goes_back_and_forth() {
        let mut d = Document::new(blank_doc());
        d.set("/messages/0/content", "a".into()).unwrap();
        d.last_text_edit = None;
        d.set("/messages/0/content", "ab".into()).unwrap();
        d.last_text_edit = None;
        d.set("/messages/0/content", "abc".into()).unwrap();
        let h = d.history();
        assert_eq!(h.iter().map(|s| s.offset).collect::<Vec<_>>(), vec![-3, -2, -1, 0]);
        assert_eq!(h.last().unwrap().chars, 3);
        d.go_to(-2);
        assert_eq!(d.doc["messages"][0]["content"], "a");
        let h = d.history();
        assert_eq!(h.iter().map(|s| s.offset).collect::<Vec<_>>(), vec![-1, 0, 1, 2]);
        assert_eq!(h[3].chars, 3);
        d.go_to(2);
        assert_eq!(d.doc["messages"][0]["content"], "abc");
    }

    #[test]
    fn history_steps_say_what_changed() {
        let mut d = Document::new(blank_doc());
        d.set("/messages/0/content", "a".into()).unwrap();
        d.insert("/messages/0/embeds", -1, template("embed").unwrap()).unwrap();
        d.insert("/messages", -1, template("message").unwrap()).unwrap();
        let h = d.history();
        let labels: Vec<_> = h.iter().map(|s| (s.why.kind.as_str(), s.why.label.as_str(), s.why.args.clone())).collect();
        assert_eq!(labels[0], ("initial", "Début de la session", vec![]));
        assert_eq!(labels[1], ("edit", "Contenu du message {0} modifié", vec!["1".to_string()]));
        assert_eq!(labels[2], ("add", "Embed ajouté au message {0}", vec!["1".to_string()]));
        assert_eq!(labels[3], ("add", "Message {0} ajouté", vec!["2".to_string()]));
        // annuler garde l'étiquette de l'étape rétablissable
        d.undo();
        let h = d.history();
        assert_eq!(h.last().unwrap().why.label, "Message {0} ajouté");
        assert_eq!(h.last().unwrap().offset, 1);
        d.clear_history();
        let h = d.history();
        assert_eq!(h.len(), 1);
        assert_eq!(h[0].why.kind, "initial");
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn doc() -> Document {
        Document::new(blank_doc())
    }

    #[test]
    fn templates_are_complete_and_keyed() {
        let d = doc();
        let m = &d.doc["messages"][0];
        assert!(m["id"].as_str().is_some_and(|s| !s.is_empty()));
        assert_eq!(m["content"], "");
        assert!(m["embeds"].as_array().unwrap().is_empty());
        // Le document se relit avec les types du cœur (et donc de l'ancienne app).
        let _: crate::model::EditorState = serde_json::from_value(d.doc.clone()).unwrap();
    }

    #[test]
    fn edit_undo_redo_and_typing_coalesces() {
        let mut d = doc();
        d.insert("/messages/0/embeds", -1, template("embed").unwrap()).unwrap();
        d.set_text("/messages/0/embeds/0/footer/text", "pied".into()).unwrap();
        d.set_text("/messages/0/content", "a".into()).unwrap();
        d.set_text("/messages/0/content", "ab".into()).unwrap();
        d.set_text("/messages/0/content", "".into()).unwrap();
        assert_eq!(d.doc["messages"][0]["content"], "", "un texte vidé reste présent");
        assert!(d.undo());
        assert_eq!(d.doc["messages"][0]["content"], "", "les frappes ne font qu'une étape");
        assert_eq!(d.doc["messages"][0]["embeds"][0]["footer"]["text"], "pied");
        assert!(d.undo());
        assert_eq!(d.doc["messages"][0]["embeds"][0]["footer"]["text"], "");
        assert!(d.redo());
        assert_eq!(d.doc["messages"][0]["embeds"][0]["footer"]["text"], "pied");
        assert!(d.set("/messages/9/content", json!("x")).is_err());
    }

    #[test]
    fn move_duplicate_reorder() {
        let mut d = doc();
        for t in ["A", "B", "C"] {
            let mut e = template("embed").unwrap();
            e["title"] = t.into();
            d.insert("/messages/0/embeds", -1, e).unwrap();
        }
        d.move_item("/messages/0/embeds", 2, 0).unwrap();
        assert_eq!(d.doc["messages"][0]["embeds"][0]["title"], "C");
        d.duplicate("/messages/0/embeds/0").unwrap();
        let em = d.doc["messages"][0]["embeds"].as_array().unwrap().clone();
        assert_eq!(em.len(), 4);
        assert_ne!(em[0]["id"], em[1]["id"]);
        let ids: Vec<String> = em.iter().rev().map(|e| e["id"].as_str().unwrap().to_string()).collect();
        d.reorder("/messages/0/embeds", &ids[..2]).unwrap();
        assert_eq!(d.doc["messages"][0]["embeds"][0]["title"], "B");
        d.set_text("/messages/0/reference", "123456".into()).unwrap();
        d.duplicate("/messages/0").unwrap();
        assert_eq!(d.doc["messages"][1]["reference"], "", "une copie n'édite pas l'envoi de l'original");
    }

    #[test]
    fn validation_codes_and_paths() {
        let mut d = doc();
        let issues = validate(&d.doc);
        assert_eq!(issues[0].code, "empty_message");
        d.insert("/messages/0/embeds", -1, template("embed").unwrap()).unwrap();
        d.insert("/messages/0/embeds/0/fields", -1, template("field").unwrap()).unwrap();
        d.set_text("/messages/0/embeds/0/title", "x".repeat(300)).unwrap();
        let issues = validate(&d.doc);
        assert!(issues.iter().any(|i| i.path == "/messages/0/embeds/0/title" && i.code == "too_long" && i.max == Some(256)));
        assert!(issues.iter().any(|i| i.path == "/messages/0/embeds/0/fields/0/name" && i.code == "required"));
        assert!(!issues.iter().any(|i| i.code == "empty_message"));
    }
}
