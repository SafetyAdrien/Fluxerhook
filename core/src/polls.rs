//! Sondages envoyés : suivi des résultats en direct, votants par réponse, fin anticipée.
//!
//! API Fluxer (docs.fluxer.com/http-api/polls) :
//! - le message (et donc `poll.results`) se relit par le webhook ou avec un compte / le bot ;
//! - `GET /channels/{salon}/polls/{message}/answers/{réponse}` : votants (bot ou compte) ;
//! - `POST /channels/{salon}/polls/{message}/expire` : termine le sondage (son auteur).
//!
//! Chaque sondage envoyé est mémorisé (`fluxerhooks:polls:v1`, 50 au plus) pour le retrouver
//! depuis l'éditeur.

use serde::{Deserialize, Serialize};
use serde_json::{Value, json};

use crate::api::account::Credential;
use crate::api::http::{Auth, Req};
use crate::api::id;
use crate::app::App;
use crate::error::{CoreError, Result};
use crate::model::DraftMessage;
use crate::parse::{parse_bot_target, parse_webhook_url};
use crate::secrets::{BOT_TOKEN, USER_TOKEN};

pub const POLLS_KEY: &str = "fluxerhooks:polls:v1";
const MAX_KEPT: usize = 50;
/// Votants lus au plus par réponse (pages de 100).
const MAX_VOTERS: usize = 1000;

/// Sondage envoyé par l'app.
#[derive(Debug, Clone, PartialEq, Eq, Default, Serialize, Deserialize)]
#[serde(default, rename_all = "camelCase")]
pub struct SentPoll {
    pub id: String,
    /// Message de l'éditeur qui l'a envoyé.
    pub draft_id: String,
    pub target_url: String,
    pub channel_id: String,
    pub message_id: String,
    pub question: String,
    pub anonymous: bool,
    /// Envoi (ms).
    pub at: i64,
}

impl App {
    pub fn sent_polls(&self) -> Vec<SentPoll> {
        self.store.get(POLLS_KEY).ok().flatten().and_then(|s| serde_json::from_str(&s).ok()).unwrap_or_default()
    }

    fn save_sent_polls(&self, list: &[SentPoll]) {
        if let Ok(s) = serde_json::to_string(list) {
            let _ = self.store.set(POLLS_KEY, &s);
        }
    }

    /// Mémorise un sondage qui vient de partir.
    pub(crate) fn remember_sent_poll(&self, url: &str, m: &DraftMessage, channel_id: &str, message_id: &str) {
        let Some(poll) = &m.poll else { return };
        if message_id.is_empty() || channel_id.is_empty() {
            return;
        }
        let mut list = self.sent_polls();
        list.retain(|p| p.message_id != message_id);
        list.insert(
            0,
            SentPoll {
                id: crate::ids::uid(),
                draft_id: m.id.clone(),
                target_url: url.trim().to_string(),
                channel_id: channel_id.to_string(),
                message_id: message_id.to_string(),
                question: poll.question.text.trim().to_string(),
                anonymous: poll.anonymous_voting,
                at: chrono::Utc::now().timestamp_millis(),
            },
        );
        list.truncate(MAX_KEPT);
        self.save_sent_polls(&list);
    }

    pub fn forget_sent_poll(&self, id: &str) {
        let mut list = self.sent_polls();
        list.retain(|p| p.id != id);
        self.save_sent_polls(&list);
    }

    fn sent_poll(&self, id: &str) -> Result<SentPoll> {
        self.sent_polls().into_iter().find(|p| p.id == id).ok_or(CoreError::Invalid("unknown_poll"))
    }

    /// Comptes capables d'agir sur le sondage, dans l'ordre d'essai : le bot pour un salon du bot ;
    /// pour un webhook, le compte (qui a pu créer le webhook) puis le bot.
    fn poll_credentials(&self, p: &SentPoll) -> Vec<Credential> {
        let bot = self.secret(BOT_TOKEN).map(Credential::Bot);
        let user = self.secret(USER_TOKEN).map(Credential::User);
        if parse_bot_target(&p.target_url).is_some() { bot.into_iter().collect() } else { user.into_iter().chain(bot).collect() }
    }

    /// Sondage tel que Fluxer le montre maintenant (question, réponses, `results`, `expiry`…), avec
    /// `channel_id` / `message_id` en plus.
    pub async fn poll_live(&self, id: &str) -> Result<Value> {
        let p = self.sent_poll(id)?;
        let api = self.api().await?;
        let mut last = CoreError::Invalid("no_credential");
        let mut message = None;
        // par le webhook d'abord : aucun compte requis
        if let Some(w) = parse_webhook_url(&p.target_url) {
            let path = format!("/webhooks/{}/{}/messages/{}", w.id, w.token, id_of(&p.message_id)?);
            match api.send(Req::get(path.clone())).await {
                Ok(v) => message = Some(v),
                // message dans un fil : le webhook le retrouve avec `thread_id`
                Err(_) => match api.send(Req::get(path).query("thread_id", p.channel_id.clone())).await {
                    Ok(v) => message = Some(v),
                    Err(e) => last = e,
                },
            }
        }
        if message.is_none() {
            for c in self.poll_credentials(&p) {
                let req = Req::get(format!("/channels/{}/messages/{}", id_of(&p.channel_id)?, id_of(&p.message_id)?)).auth(auth(&c));
                match api.send(req).await {
                    Ok(v) => {
                        message = Some(v);
                        break;
                    }
                    Err(e) => last = e,
                }
            }
        }
        let message = message.ok_or(last)?;
        let mut poll = message.get("poll").cloned().filter(Value::is_object).ok_or(CoreError::Invalid("not_a_poll"))?;
        poll["channel_id"] = json!(p.channel_id);
        poll["message_id"] = json!(p.message_id);
        Ok(poll)
    }

    /// Votants d'une réponse : `[{ id, name, username, avatarUrl }]` (sondage non anonyme, résultats visibles).
    pub async fn poll_voters(&self, id: &str, answer_id: u32) -> Result<Value> {
        let p = self.sent_poll(id)?;
        let api = self.api().await?;
        let ep = self.endpoints().await?;
        let mut last = CoreError::Invalid("no_credential");
        for c in self.poll_credentials(&p) {
            let mut users: Vec<Value> = Vec::new();
            let mut after: Option<String> = None;
            let res: Result<()> = async {
                loop {
                    let mut req = Req::get(format!("/channels/{}/polls/{}/answers/{answer_id}", id_of(&p.channel_id)?, id_of(&p.message_id)?))
                        .auth(auth(&c))
                        .query("limit", "100");
                    if let Some(a) = &after {
                        req = req.query("after", a.clone());
                    }
                    let page = api.send(req).await?;
                    let list = page.get("users").and_then(Value::as_array).cloned().unwrap_or_default();
                    let n = list.len();
                    after = list.last().and_then(|u| u.get("id")).and_then(Value::as_str).map(str::to_string);
                    users.extend(list);
                    if n < 100 || users.len() >= MAX_VOTERS || after.is_none() {
                        return Ok(());
                    }
                }
            }
            .await;
            match res {
                Ok(()) => {
                    let out: Vec<Value> = users
                        .iter()
                        .map(|u| {
                            let uid = u.get("id").and_then(Value::as_str).unwrap_or_default();
                            let username = u.get("username").and_then(Value::as_str).unwrap_or_default();
                            let name = u.get("global_name").and_then(Value::as_str).filter(|n| !n.is_empty()).unwrap_or(username);
                            let avatar = u.get("avatar").and_then(Value::as_str).filter(|h| !h.is_empty()).map(|h| {
                                let ext = if h.starts_with("a_") { "gif" } else { "png" };
                                format!("{}/avatars/{uid}/{h}.{ext}?size=64", ep.media)
                            });
                            json!({ "id": uid, "name": name, "username": username, "avatarUrl": avatar })
                        })
                        .collect();
                    return Ok(Value::Array(out));
                }
                Err(e) => last = e,
            }
        }
        Err(last)
    }

    /// Termine le sondage tout de suite (son auteur seulement) ; renvoie son nouvel état.
    pub async fn poll_end(&self, id: &str) -> Result<Value> {
        let p = self.sent_poll(id)?;
        let api = self.api().await?;
        let mut last = CoreError::Invalid("no_credential");
        for c in self.poll_credentials(&p) {
            let req = Req::post(format!("/channels/{}/polls/{}/expire", id_of(&p.channel_id)?, id_of(&p.message_id)?)).auth(auth(&c)).json(json!({}));
            match api.send(req).await {
                Ok(message) => {
                    let mut poll = message.get("poll").cloned().filter(Value::is_object).unwrap_or_else(|| json!({}));
                    poll["channel_id"] = json!(p.channel_id);
                    poll["message_id"] = json!(p.message_id);
                    return Ok(poll);
                }
                Err(e) => last = e,
            }
        }
        Err(last)
    }
}

fn id_of(s: &str) -> Result<&str> {
    id(s)
}

fn auth(c: &Credential) -> Auth<'_> {
    match c {
        Credential::Bot(t) => Auth::Bot(t),
        Credential::User(t) => Auth::User(t),
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::model::{Poll, PollQuestion};

    #[test]
    fn sent_polls_are_remembered_newest_first_and_capped() {
        let dir = std::env::temp_dir().join(format!("fh-polls-{}", crate::ids::uid()));
        let cfg = crate::app::AppConfig { data_dir: dir.join("data"), cache_dir: dir.join("cache"), platform: "linux".into(), device_name: "t".into(), can_host: false };
        let app = App::open(cfg, std::sync::Arc::new(crate::secrets::MemorySecrets::default())).unwrap();
        let mut m = crate::factory::new_message();
        // sans sondage : rien
        app.remember_sent_poll("bot:1", &m, "10", "20");
        assert!(app.sent_polls().is_empty());
        m.poll = Some(Poll { question: PollQuestion { text: " Pizza ? ".into() }, anonymous_voting: true, ..Default::default() });
        for i in 0..55 {
            app.remember_sent_poll("bot:1", &m, "10", &format!("{}", 1000 + i));
        }
        let list = app.sent_polls();
        assert_eq!(list.len(), MAX_KEPT);
        assert_eq!(list[0].message_id, "1054");
        assert_eq!(list[0].question, "Pizza ?");
        assert!(list[0].anonymous);
        assert_eq!(list[0].draft_id, m.id);
        app.forget_sent_poll(&list[0].id);
        assert_eq!(app.sent_polls().len(), MAX_KEPT - 1);
    }
}
