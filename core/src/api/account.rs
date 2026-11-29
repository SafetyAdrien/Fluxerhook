//! Compte bot ou utilisateur : profil, serveurs, salons, threads, rôles, webhooks,
//! connexion (mot de passe, CAPTCHA ALTCHA, double authentification) et sessions.

use std::future::Future;

use futures_util::future::join_all;
use serde_json::{Value, json};

use super::http::{Auth, FluxerApi, Req};
use super::id;
use super::types::{ApiChannel, ApiEmoji, ApiGuild, ApiRole, ApiWebhook, AuthSession, FluxerProfile, FluxerUser};
use crate::error::{ApiError, CoreError, Result};

/// Identité d'un compte : bot ou utilisateur.
#[derive(Debug, Clone, PartialEq, Eq)]
pub enum Credential {
    Bot(String),
    User(String),
}

impl Credential {
    pub fn auth(&self) -> Auth<'_> {
        match self {
            Self::Bot(t) => Auth::Bot(t),
            Self::User(t) => Auth::User(t),
        }
    }

    pub fn is_bot(&self) -> bool {
        matches!(self, Self::Bot(_))
    }
}

/// Résultat d'une connexion par mot de passe.
#[derive(Debug, Clone, PartialEq)]
pub enum LoginResult {
    Token { token: String, user: Option<FluxerUser> },
    /// Double authentification demandée : continuer avec [`FluxerApi::login_mfa_totp`].
    Mfa { ticket: String, methods: Vec<String> },
}

fn login_result(r: Value) -> Result<LoginResult> {
    if r.get("mfa").is_some_and(crate::sync::model::js_truthy) {
        let methods = r.get("allowed_methods").and_then(Value::as_array).map(|a| a.iter().filter_map(|m| m.as_str().map(str::to_string)).collect()).unwrap_or_default();
        let ticket = r.get("ticket").and_then(Value::as_str).unwrap_or_default().to_string();
        return Ok(LoginResult::Mfa { ticket, methods });
    }
    let token = r.get("token").and_then(Value::as_str).filter(|t| !t.is_empty()).ok_or(CoreError::Invalid("login_without_token"))?.to_string();
    let user = r.get("user").cloned().and_then(|u| serde_json::from_value(u).ok());
    Ok(LoginResult::Token { token, user })
}

fn captcha_challenge(e: &CoreError) -> Option<Value> {
    let CoreError::Api(a) = e else { return None };
    matches!(a.code.as_deref(), Some("CAPTCHA_REQUIRED" | "INVALID_CAPTCHA")).then(|| a.body.get("altcha_challenge").cloned()).flatten()
}

impl FluxerApi {
    pub async fn me(&self, c: &Credential) -> Result<FluxerUser> {
        self.send_as(Req::get("/users/@me").auth(c.auth())).await
    }

    /// URL du gateway pour un bot (`GET /gateway/bot`).
    pub async fn gateway_bot(&self, token: &str) -> Result<String> {
        let v = self.send(Req::get("/gateway/bot").auth(Auth::Bot(token))).await?;
        Ok(v.get("url").and_then(Value::as_str).map(str::to_string).unwrap_or_else(|| self.ep.gateway.clone()))
    }

    pub async fn profile(&self, c: &Credential, user_id: &str) -> Result<FluxerProfile> {
        self.send_as(Req::get(format!("/users/{}/profile", id(user_id)?)).auth(c.auth())).await
    }

    pub async fn guilds(&self, c: &Credential) -> Result<Vec<ApiGuild>> {
        let mut req = Req::get("/users/@me/guilds").auth(c.auth()).query("limit", "200");
        if !c.is_bot() {
            req = req.query("with_counts", "true");
        }
        self.send_as(req).await
    }

    pub async fn channels(&self, c: &Credential, guild_id: &str) -> Result<Vec<ApiChannel>> {
        self.send_as(Req::get(format!("/guilds/{}/channels", id(guild_id)?)).auth(c.auth())).await
    }

    pub async fn channel(&self, c: &Credential, channel_id: &str) -> Result<ApiChannel> {
        self.send_as(Req::get(format!("/channels/{}", id(channel_id)?)).auth(c.auth())).await
    }

    pub async fn roles(&self, c: &Credential, guild_id: &str) -> Result<Vec<ApiRole>> {
        self.send_as(Req::get(format!("/guilds/{}/roles", id(guild_id)?)).auth(c.auth())).await
    }

    pub async fn emojis(&self, c: &Credential, guild_id: &str) -> Result<Vec<ApiEmoji>> {
        self.send_as(Req::get(format!("/guilds/{}/emojis", id(guild_id)?)).auth(c.auth())).await
    }

    /// Threads actifs du serveur. Pour un compte utilisateur, l'API ne les liste pas en une fois :
    /// on interroge la recherche de threads des salons texte et forum (25 au plus, en parallèle).
    pub async fn active_threads(&self, c: &Credential, guild_id: &str, channels: &[ApiChannel]) -> Vec<ApiChannel> {
        let threads = |v: Value| -> Vec<ApiChannel> { v.get("threads").cloned().and_then(|t| serde_json::from_value(t).ok()).unwrap_or_default() };
        if c.is_bot() {
            let Ok(g) = id(guild_id) else { return vec![] };
            return self.send(Req::get(format!("/guilds/{g}/threads/active")).auth(c.auth())).await.map(threads).unwrap_or_default();
        }
        let parents = channels.iter().filter(|x| [0, 5, 15, 16].contains(&x.kind)).take(25);
        let calls = parents.map(|p| async move {
            let Ok(pid) = id(&p.id) else { return vec![] };
            self.send(Req::get(format!("/channels/{pid}/threads/search")).auth(c.auth()).query("archived", "false").query("limit", "25"))
                .await
                .map(threads)
                .unwrap_or_default()
        });
        join_all(calls).await.into_iter().flatten().collect()
    }

    pub async fn archived_threads(&self, c: &Credential, channel_id: &str) -> Result<Vec<ApiChannel>> {
        let v = self.send(Req::get(format!("/channels/{}/threads/archived/public", id(channel_id)?)).auth(c.auth()).query("limit", "50")).await?;
        Ok(v.get("threads").cloned().map(serde_json::from_value).transpose()?.unwrap_or_default())
    }

    /// Webhooks d'un salon (permission « Gérer les webhooks »).
    pub async fn webhooks(&self, c: &Credential, channel_id: &str) -> Result<Vec<ApiWebhook>> {
        self.send_as(Req::get(format!("/channels/{}/webhooks", id(channel_id)?)).auth(c.auth())).await
    }

    /// Tous les webhooks du serveur.
    pub async fn guild_webhooks(&self, c: &Credential, guild_id: &str) -> Result<Vec<ApiWebhook>> {
        self.send_as(Req::get(format!("/guilds/{}/webhooks", id(guild_id)?)).auth(c.auth())).await
    }

    pub async fn create_webhook(&self, c: &Credential, channel_id: &str, name: &str) -> Result<ApiWebhook> {
        self.send_as(Req::post(format!("/channels/{}/webhooks", id(channel_id)?)).auth(c.auth()).json(json!({ "name": name }))).await
    }

    /// Message d'un salon (vérifier qu'un message de rôles par réaction existe).
    pub async fn message(&self, c: &Credential, channel_id: &str, message_id: &str) -> Result<Value> {
        self.send(Req::get(format!("/channels/{}/messages/{}", id(channel_id)?, id(message_id)?)).auth(c.auth())).await
    }

    /* ---------- Connexion ---------- */

    /// `POST /auth/login`. Quand Fluxer demande un CAPTCHA, `solve` reçoit le défi ALTCHA et
    /// renvoie le jeton (calcul natif sur tous les cœurs : [`crate::altcha::solve_challenge`]).
    pub async fn login_with_password<F, Fut>(&self, login: &str, password: &str, mut solve: F, presolved: Option<String>) -> Result<LoginResult>
    where
        F: FnMut(Value) -> Fut,
        Fut: Future<Output = Result<String>>,
    {
        let login = login.trim();
        let body = if login.contains('@') { json!({ "email": login, "password": password }) } else { json!({ "login": login, "password": password }) };
        let mut captcha = presolved;
        for _ in 0..3 {
            let mut req = Req::post("/auth/login").json(body.clone());
            if let Some(c) = &captcha {
                req = req.header("X-Captcha-Token", c.clone());
            }
            match self.send(req).await {
                Ok(r) => return login_result(r),
                Err(e) => match captcha_challenge(&e) {
                    Some(ch) => captcha = Some(solve(ch).await?),
                    None => return Err(e),
                },
            }
        }
        Err(CoreError::Api(Box::new(ApiError::from_response(400, json!({ "code": "INVALID_CAPTCHA", "message": "CAPTCHA refusé" })))))
    }

    /// Défi ALTCHA de connexion, obtenu sans envoyer d'identifiants (le contrôle du CAPTCHA passe
    /// avant celui du corps) : permet de le résoudre pendant que l'utilisateur tape. None si
    /// l'instance n'en demande pas.
    pub async fn fetch_login_challenge(&self) -> Result<Option<Value>> {
        match self.send(Req::post("/auth/login").json(json!({}))).await {
            Ok(_) => Ok(None),
            Err(CoreError::Api(a)) => match a.body.get("altcha_challenge") {
                Some(ch) if !ch.is_null() => Ok(Some(ch.clone())),
                _ if a.status == 400 && !matches!(a.code.as_deref(), Some("CAPTCHA_REQUIRED" | "INVALID_CAPTCHA")) => Ok(None),
                _ => Err(CoreError::Api(a)),
            },
            Err(e) => Err(e),
        }
    }

    pub async fn login_mfa_totp(&self, ticket: &str, code: &str) -> Result<LoginResult> {
        let code: String = code.chars().filter(|c| !c.is_whitespace()).collect();
        login_result(self.send(Req::post("/auth/login/mfa/totp").json(json!({ "ticket": ticket, "code": code }))).await?)
    }

    /// Déconnexion côté serveur ; une erreur (réseau, session déjà fermée) est ignorée.
    pub async fn logout(&self, token: &str) {
        let _ = self.send(Req::post("/auth/logout").auth(Auth::User(token))).await;
    }

    /// Appareils connectés au compte, du plus récemment actif au plus ancien.
    pub async fn auth_sessions(&self, token: &str) -> Result<Vec<AuthSession>> {
        self.send_as(Req::get("/auth/sessions").auth(Auth::User(token))).await
    }
}
