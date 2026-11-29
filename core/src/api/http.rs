//! Requêtes vers l'API Fluxer : authentification, attente sur 429, corps JSON ou multipart.

use std::path::{Path, PathBuf};
use std::time::Duration;

use reqwest::{Method, StatusCode, multipart};
use serde::de::DeserializeOwned;
use serde_json::Value;

use super::endpoints::Endpoints;
use crate::error::{ApiError, CoreError, Result};

pub const DEFAULT_TIMEOUT: Duration = Duration::from_secs(30);
const RATE_LIMIT_RETRIES: u32 = 3;
const MAX_RETRY_WAIT_SECS: f64 = 10.0;

/// Identité utilisée pour une requête.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Auth<'a> {
    None,
    /// Token de bot (`Authorization: Bot …`).
    Bot(&'a str),
    /// Token de session d'un compte (envoyé sans préfixe ; active les threads et forums).
    User(&'a str),
}

/// Fichier joint à un envoi multipart.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct UploadFile {
    pub path: PathBuf,
    /// Nom envoyé à Fluxer (préfixe `SPOILER_` compris).
    pub name: String,
    pub mime: String,
}

#[derive(Debug, Clone)]
pub enum Body {
    Json(Value),
    /// `payload_json` + `files[n]`. Les fichiers sont relus à chaque tentative (attente sur 429).
    Multipart { payload: Value, files: Vec<UploadFile> },
}

/// Requête à construire, puis à passer à [`FluxerApi::send`].
#[derive(Debug, Clone)]
pub struct Req<'a> {
    method: Method,
    path: String,
    auth: Auth<'a>,
    query: Vec<(&'static str, String)>,
    headers: Vec<(&'static str, String)>,
    body: Option<Body>,
    timeout: Duration,
}

impl<'a> Req<'a> {
    pub fn new(method: Method, path: impl Into<String>) -> Self {
        Self { method, path: path.into(), auth: Auth::None, query: Vec::new(), headers: Vec::new(), body: None, timeout: DEFAULT_TIMEOUT }
    }
    pub fn get(path: impl Into<String>) -> Self {
        Self::new(Method::GET, path)
    }
    pub fn post(path: impl Into<String>) -> Self {
        Self::new(Method::POST, path)
    }
    pub fn patch(path: impl Into<String>) -> Self {
        Self::new(Method::PATCH, path)
    }
    pub fn put(path: impl Into<String>) -> Self {
        Self::new(Method::PUT, path)
    }
    pub fn delete(path: impl Into<String>) -> Self {
        Self::new(Method::DELETE, path)
    }
    pub fn auth(mut self, auth: Auth<'a>) -> Self {
        self.auth = auth;
        self
    }
    /// Paramètre d'URL ; ignoré s'il est vide.
    pub fn query(mut self, k: &'static str, v: impl Into<String>) -> Self {
        let v = v.into();
        if !v.is_empty() {
            self.query.push((k, v));
        }
        self
    }
    pub fn header(mut self, k: &'static str, v: impl Into<String>) -> Self {
        self.headers.push((k, v.into()));
        self
    }
    pub fn json(mut self, v: Value) -> Self {
        self.body = Some(Body::Json(v));
        self
    }
    pub fn body(mut self, b: Body) -> Self {
        self.body = Some(b);
        self
    }
    pub fn timeout(mut self, t: Duration) -> Self {
        self.timeout = t;
        self
    }
}

/// Chemin local d'un fichier (chemin absolu, ou URI `file://` de l'ancienne app).
pub fn local_path(uri: &str) -> PathBuf {
    if uri.starts_with("file://")
        && let Ok(p) = url::Url::parse(uri).and_then(|u| u.to_file_path().map_err(|_| url::ParseError::EmptyHost))
    {
        return p;
    }
    PathBuf::from(uri)
}

pub fn file_exists(uri: &str) -> bool {
    Path::new(&local_path(uri)).is_file()
}

async fn build_form(payload: &Value, files: &[UploadFile]) -> Result<multipart::Form> {
    let mut form = multipart::Form::new().text("payload_json", payload.to_string());
    for (i, f) in files.iter().enumerate() {
        let part = multipart::Part::file(&f.path).await?.file_name(f.name.clone());
        let part = match part.mime_str(&f.mime) {
            Ok(p) => p,
            Err(_) => multipart::Part::file(&f.path).await?.file_name(f.name.clone()),
        };
        form = form.part(format!("files[{i}]"), part);
    }
    Ok(form)
}

/// Client de l'API d'une instance Fluxer. Peu coûteux à cloner (pool de connexions partagé).
#[derive(Debug, Clone)]
pub struct FluxerApi {
    pub(crate) http: reqwest::Client,
    pub ep: Endpoints,
}

impl FluxerApi {
    pub fn new(http: reqwest::Client, ep: Endpoints) -> Self {
        Self { http, ep }
    }

    /// Envoie la requête ; renvoie le JSON de la réponse (`Null` si elle est vide).
    pub async fn send(&self, req: Req<'_>) -> Result<Value> {
        let mut url = url::Url::parse(&format!("{}/v1{}", self.ep.api, req.path)).map_err(|_| CoreError::Invalid("bad_url"))?;
        if !req.query.is_empty() {
            let mut qp = url.query_pairs_mut();
            for (k, v) in &req.query {
                qp.append_pair(k, v);
            }
        }
        let mut attempt = 0;
        loop {
            let mut r = self.http.request(req.method.clone(), url.clone()).timeout(req.timeout).header("Accept", "application/json");
            match req.auth {
                Auth::Bot(t) => r = r.header("Authorization", format!("Bot {t}")),
                Auth::User(t) => r = r.header("Authorization", t).header("X-Fluxer-Features", "channel_threads"),
                Auth::None => {}
            }
            for (k, v) in &req.headers {
                r = r.header(*k, v);
            }
            match &req.body {
                Some(Body::Json(v)) => r = r.header("Content-Type", "application/json").body(v.to_string()),
                Some(Body::Multipart { payload, files }) => r = r.multipart(build_form(payload, files).await?),
                None => {}
            }
            let res = r.send().await?;
            let status = res.status();
            if status == StatusCode::NO_CONTENT {
                return Ok(Value::Null);
            }
            let retry_header = res.headers().get("retry-after").and_then(|h| h.to_str().ok()).and_then(|s| s.trim().parse::<f64>().ok());
            let text = res.text().await?;
            let json: Value = if text.is_empty() { Value::Null } else { serde_json::from_str(&text).unwrap_or(Value::Null) };
            if status == StatusCode::TOO_MANY_REQUESTS && attempt < RATE_LIMIT_RETRIES {
                attempt += 1;
                let wait = json.get("retry_after").and_then(Value::as_f64).or(retry_header).unwrap_or(1.0).clamp(0.0, MAX_RETRY_WAIT_SECS);
                tokio::time::sleep(Duration::from_secs_f64(wait) + Duration::from_millis(100)).await;
                continue;
            }
            if !status.is_success() {
                return Err(CoreError::Api(Box::new(ApiError::from_response(status.as_u16(), json))));
            }
            return Ok(json);
        }
    }

    /// Envoie la requête et lit la réponse dans le type attendu.
    pub async fn send_as<T: DeserializeOwned>(&self, req: Req<'_>) -> Result<T> {
        Ok(serde_json::from_value(self.send(req).await?)?)
    }
}
