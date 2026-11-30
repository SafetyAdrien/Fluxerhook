//! Envoi, modification, lecture et suppression des messages : par webhook, ou par le bot lui-même.

use serde_json::{Map, Value, json};

use super::http::{Auth, Body, FluxerApi, Req, UploadFile, file_exists, local_path};
use super::types::{ApiWebhook, SentMessage, channel_type};
use super::{id, seg};
use crate::error::{CoreError, Result};
use crate::linked_images::LinkedImages;
use crate::model::{DraftMessage, ThreadMode, WebhookInfo};
use crate::parse::{MessageRef, WebhookRef, parse_bot_target, parse_message_ref, parse_webhook_url};
use crate::payload::{effective_attachments, message_to_payload, upload_name};

/// Résultat d'un envoi : nouveau message, ou message existant modifié.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct SendOutcome {
    pub message: SentMessage,
    pub edited: bool,
    /// Fil ouvert sous le message (ou pourquoi il ne l'a pas été) : code lu par l'interface.
    pub note: Option<String>,
}

fn webhook(url: &str) -> Result<WebhookRef> {
    parse_webhook_url(url).ok_or(CoreError::Invalid("bad_webhook_url"))
}

/// Référence du message à modifier ; erreur si le champ est rempli mais illisible.
fn reference(m: &DraftMessage) -> Result<Option<MessageRef>> {
    let r = parse_message_ref(&m.reference);
    if !m.reference.trim().is_empty() && r.is_none() {
        return Err(CoreError::Invalid("bad_message_ref"));
    }
    Ok(r)
}

fn thread_id(m: &DraftMessage) -> String {
    if m.thread_mode == ThreadMode::Thread { m.thread_id.trim().to_string() } else { String::new() }
}

/// Fichiers joints présents sur cet appareil. Un fichier disparu (supprimé, ou venu d'un autre
/// appareil) est retiré du message au lieu de faire échouer tout l'envoi.
pub fn without_missing_files(m: &DraftMessage) -> DraftMessage {
    let mut out = m.clone();
    out.attachments.retain(|a| file_exists(&a.uri));
    out
}

fn upload_files(m: &DraftMessage) -> Vec<UploadFile> {
    effective_attachments(m)
        .into_iter()
        .map(|a| UploadFile {
            path: local_path(&a.uri),
            name: upload_name(a),
            mime: if a.mime_type.is_empty() { "application/octet-stream".into() } else { a.mime_type.clone() },
        })
        .collect()
}

/// Corps JSON, ou multipart quand il y a des fichiers (jamais pour une modification).
fn body_for(payload: Map<String, Value>, m: &DraftMessage, for_edit: bool) -> Body {
    let files = if for_edit { Vec::new() } else { upload_files(m) };
    if files.is_empty() { Body::Json(Value::Object(payload)) } else { Body::Multipart { payload: Value::Object(payload), files } }
}

/// Corps d'un message de bot : pas de nom / avatar personnalisés ni de champs propres aux webhooks.
fn bot_payload(m: &DraftMessage, for_edit: bool) -> Map<String, Value> {
    let mut p = message_to_payload(m, for_edit);
    for k in ["username", "avatar_url", "thread_name", "applied_tags"] {
        p.shift_remove(k);
    }
    p
}

/// Salon réellement visé par un message de bot : salon du lien de référence, thread choisi, ou salon.
fn bot_channel(channel_id: &str, m: &DraftMessage, ref_channel: Option<&str>) -> String {
    ref_channel
        .map(str::to_string)
        .or_else(|| (m.thread_mode == ThreadMode::Thread && !m.thread_id.trim().is_empty()).then(|| m.thread_id.trim().to_string()))
        .unwrap_or_else(|| channel_id.to_string())
}

impl FluxerApi {
    /* ---------- Webhooks (authentifiés par l'URL) ---------- */

    pub async fn get_webhook(&self, url: &str) -> Result<WebhookInfo> {
        let w = webhook(url)?;
        let a: ApiWebhook = self.send_as(Req::get(format!("/webhooks/{}/{}", w.id, w.token))).await?;
        Ok(WebhookInfo { id: a.id, token: w.token, name: a.name, avatar: a.avatar, channel_id: a.channel_id, guild_id: a.guild_id, ..Default::default() })
    }

    /// Envoie par le webhook, ou modifie le message indiqué dans `reference`.
    pub async fn send_webhook_message(&self, url: &str, m: &DraftMessage) -> Result<SendOutcome> {
        let w = webhook(url)?;
        let thread = thread_id(m);
        if let Some(r) = reference(m)? {
            let req = Req::patch(format!("/webhooks/{}/{}/messages/{}", w.id, w.token, id(&r.message_id)?))
                .query("thread_id", thread)
                .body(body_for(message_to_payload(m, true), m, true));
            return Ok(SendOutcome { message: self.send_as(req).await?, edited: true, note: None });
        }
        if m.thread_mode == ThreadMode::ForumPost && m.thread_name.trim().is_empty() {
            return Err(CoreError::Invalid("forum_title_required"));
        }
        let req = Req::post(format!("/webhooks/{}/{}", w.id, w.token))
            .query("wait", "true")
            .query("thread_id", thread)
            .body(body_for(message_to_payload(m, false), m, false));
        Ok(SendOutcome { message: self.send_as(req).await?, edited: false, note: None })
    }

    pub async fn fetch_webhook_message(&self, url: &str, message_ref: &str, thread_id: &str) -> Result<Value> {
        let w = webhook(url)?;
        let r = parse_message_ref(message_ref).ok_or(CoreError::Invalid("bad_message_ref"))?;
        self.send(Req::get(format!("/webhooks/{}/{}/messages/{}", w.id, w.token, id(&r.message_id)?)).query("thread_id", thread_id)).await
    }

    pub async fn delete_webhook_message(&self, url: &str, message_ref: &str, thread_id: &str) -> Result<()> {
        let w = webhook(url)?;
        let r = parse_message_ref(message_ref).ok_or(CoreError::Invalid("bad_message_ref"))?;
        self.send(Req::delete(format!("/webhooks/{}/{}/messages/{}", w.id, w.token, id(&r.message_id)?)).query("thread_id", thread_id)).await?;
        Ok(())
    }

    /// Renomme le webhook ou change son avatar (`avatar` : data URI, ou `Null` pour le retirer).
    pub async fn update_webhook(&self, url: &str, name: Option<&str>, avatar: Option<Value>) -> Result<ApiWebhook> {
        let w = webhook(url)?;
        let mut body = Map::new();
        if let Some(n) = name {
            body.insert("name".into(), n.into());
        }
        if let Some(a) = avatar {
            body.insert("avatar".into(), a);
        }
        self.send_as(Req::patch(format!("/webhooks/{}/{}", w.id, w.token)).json(Value::Object(body))).await
    }

    /* ---------- Envoi direct par le bot ---------- */

    /// Le bot envoie lui-même : salon texte, thread, ou nouveau post de forum (avec son premier
    /// message). Modifie le message de `reference` s'il est renseigné.
    pub async fn send_bot_message(&self, token: &str, channel_id: &str, m: &DraftMessage, channel_kind: Option<u32>) -> Result<SendOutcome> {
        let auth = Auth::Bot(token);
        if let Some(r) = reference(m)? {
            let ch = bot_channel(channel_id, m, r.channel_id.as_deref());
            let req = Req::patch(format!("/channels/{}/messages/{}", id(&ch)?, id(&r.message_id)?)).auth(auth).body(body_for(bot_payload(m, true), m, true));
            return Ok(SendOutcome { message: self.send_as(req).await?, edited: true, note: None });
        }
        let forum = m.thread_mode == ThreadMode::ForumPost || (channel_kind.is_some_and(channel_type::is_forum) && m.thread_mode != ThreadMode::Thread);
        if forum {
            if m.thread_name.trim().is_empty() {
                return Err(CoreError::Invalid("forum_title_required"));
            }
            let mut first = bot_payload(m, false);
            first.shift_remove("message_reference");
            let mut wrap = Map::new();
            wrap.insert("name".into(), m.thread_name.trim().into());
            if !m.applied_tags.is_empty() {
                wrap.insert("applied_tags".into(), m.applied_tags.clone().into());
            }
            wrap.insert("message".into(), Value::Object(first));
            let res: Value = self.send(Req::post(format!("/channels/{}/threads", id(channel_id)?)).auth(auth).body(body_for(wrap, m, false))).await?;
            let thread = res.get("id").and_then(Value::as_str).unwrap_or_default().to_string();
            let msg = res.pointer("/message/id").and_then(Value::as_str).map(str::to_string).unwrap_or_else(|| thread.clone());
            return Ok(SendOutcome { message: SentMessage { id: msg, channel_id: thread }, edited: false, note: None });
        }
        let ch = bot_channel(channel_id, m, None);
        let req = Req::post(format!("/channels/{}/messages", id(&ch)?)).auth(auth).body(body_for(bot_payload(m, false), m, false));
        Ok(SendOutcome { message: self.send_as(req).await?, edited: false, note: None })
    }

    /// Envoie vers une destination quelconque : URL de webhook ou `bot:<salon>`.
    /// Pour un nouveau message, les images d'embed données par un lien partent en fichiers joints
    /// (`images`), et les fichiers absents de cet appareil sont retirés.
    pub async fn send_to_target(&self, url: &str, m: &DraftMessage, bot_token: Option<&str>, channel_kind: Option<u32>, images: Option<&LinkedImages>) -> Result<SendOutcome> {
        let mut m = without_missing_files(m);
        if m.reference.trim().is_empty()
            && let Some(images) = images
        {
            let skip: Vec<String> = self.ep.media_host().into_iter().collect();
            m = images.inline(&m, &skip).await;
        }
        match parse_bot_target(url) {
            None => self.send_webhook_message(url, &m).await,
            Some(channel) => {
                let token = bot_token.filter(|t| !t.is_empty()).ok_or(CoreError::Invalid("bot_token_missing"))?;
                self.send_bot_message(token, &channel, &m, channel_kind).await
            }
        }
    }

    /// Message déjà envoyé, pour le recharger dans l'éditeur.
    pub async fn fetch_target_message(&self, url: &str, m: &DraftMessage, bot_token: Option<&str>) -> Result<Value> {
        let Some(channel) = parse_bot_target(url) else {
            return self.fetch_webhook_message(url, &m.reference, &thread_id(m)).await;
        };
        let r = parse_message_ref(&m.reference).ok_or(CoreError::Invalid("bad_message_ref"))?;
        let ch = bot_channel(&channel, m, r.channel_id.as_deref());
        let token = bot_token.ok_or(CoreError::Invalid("bot_token_missing"))?;
        self.send(Req::get(format!("/channels/{}/messages/{}", id(&ch)?, id(&r.message_id)?)).auth(Auth::Bot(token))).await
    }

    pub async fn delete_target_message(&self, url: &str, m: &DraftMessage, message_ref: &str, bot_token: Option<&str>) -> Result<()> {
        let Some(channel) = parse_bot_target(url) else {
            return self.delete_webhook_message(url, message_ref, &thread_id(m)).await;
        };
        let r = parse_message_ref(message_ref).ok_or(CoreError::Invalid("bad_message_ref"))?;
        let ch = bot_channel(&channel, m, r.channel_id.as_deref());
        let token = bot_token.ok_or(CoreError::Invalid("bot_token_missing"))?;
        self.send(Req::delete(format!("/channels/{}/messages/{}", id(&ch)?, id(&r.message_id)?)).auth(Auth::Bot(token))).await?;
        Ok(())
    }

    /// Ouvre un fil public à partir d'un message (`POST /channels/{salon}/messages/{message}/threads`).
    pub async fn start_thread_from_message(&self, token: &str, channel_id: &str, message_id: &str, name: &str, minutes: u32) -> Result<()> {
        let body = json!({ "name": name, "auto_archive_duration": minutes });
        self.send(Req::post(format!("/channels/{}/messages/{}/threads", id(channel_id)?, id(message_id)?)).auth(Auth::Bot(token)).json(body)).await?;
        Ok(())
    }

    /* ---------- Systèmes du bot ---------- */

    pub async fn send_text(&self, auth: Auth<'_>, channel_id: &str, content: &str, mention_users: bool) -> Result<SentMessage> {
        let parse: &[&str] = if mention_users { &["users"] } else { &[] };
        self.send_as(Req::post(format!("/channels/{}/messages", id(channel_id)?)).auth(auth).json(json!({ "content": content, "allowed_mentions": { "parse": parse } })))
            .await
    }

    pub async fn edit_text(&self, auth: Auth<'_>, channel_id: &str, message_id: &str, content: &str) -> Result<Value> {
        self.send(
            Req::patch(format!("/channels/{}/messages/{}", id(channel_id)?, id(message_id)?))
                .auth(auth)
                .json(json!({ "content": content, "allowed_mentions": { "parse": [] } })),
        )
        .await
    }

    /// Réaction du compte : émoji Unicode, ou `nom:id` pour un émoji du serveur.
    pub async fn add_reaction(&self, auth: Auth<'_>, channel_id: &str, message_id: &str, emoji: &str) -> Result<()> {
        self.send(Req::put(format!("/channels/{}/messages/{}/reactions/{}/@me", id(channel_id)?, id(message_id)?, seg(emoji))).auth(auth)).await?;
        Ok(())
    }

    pub async fn add_role(&self, auth: Auth<'_>, guild_id: &str, user_id: &str, role_id: &str) -> Result<()> {
        self.send(Req::put(format!("/guilds/{}/members/{}/roles/{}", id(guild_id)?, id(user_id)?, id(role_id)?)).auth(auth)).await?;
        Ok(())
    }

    pub async fn remove_role(&self, auth: Auth<'_>, guild_id: &str, user_id: &str, role_id: &str) -> Result<()> {
        self.send(Req::delete(format!("/guilds/{}/members/{}/roles/{}", id(guild_id)?, id(user_id)?, id(role_id)?)).auth(auth)).await?;
        Ok(())
    }
}
