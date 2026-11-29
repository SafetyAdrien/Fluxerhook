use serde_json::Value;
use thiserror::Error;

/// Erreurs du cœur.
///
/// Le texte (`Display`) sert aux journaux. L'interface affiche un message traduit à partir de la
/// variante (et du code Fluxer pour [`CoreError::Api`]), pour que les erreurs suivent la langue de
/// l'app (l'ancienne app ne les avait qu'en français).
#[derive(Debug, Error)]
pub enum CoreError {
    #[error("JSON invalide : {0}")]
    Json(#[from] serde_json::Error),

    /// Donnée fournie incorrecte. Le code (`no_messages`, `bad_webhook_url`…) identifie le cas.
    #[error("entrée invalide : {0}")]
    Invalid(&'static str),

    /// Message chiffré illisible : mauvaise clé, mauvais usage (AAD) ou contenu altéré.
    #[error("message chiffré illisible")]
    BadCiphertext,

    #[error("mot de passe incorrect")]
    WrongPassword,

    #[error("non pris en charge : {0}")]
    Unsupported(String),

    #[error("annulé")]
    Cancelled,

    #[error("délai dépassé")]
    Timeout,

    /// Réponse d'erreur de l'API Fluxer.
    #[error("{0}")]
    Api(Box<ApiError>),

    /// Serveur injoignable (pas de réseau, DNS, connexion refusée…).
    #[error("connexion impossible : {0}")]
    Network(String),

    /// Instance auto-hébergée injoignable : on ne bascule jamais en silence sur l'instance
    /// officielle (l'ancienne app y envoyait alors les identifiants de l'instance privée).
    #[error("instance injoignable : {0}")]
    InstanceUnreachable(String),

    /// Adresse refusée : réseau local ou réservé, pour un téléchargement demandé par un contenu.
    #[error("adresse refusée : {0}")]
    BlockedAddress(String),

    #[error("fichier : {0}")]
    Io(#[from] std::io::Error),

    #[error("stockage : {0}")]
    Storage(String),
}

pub type Result<T> = std::result::Result<T, CoreError>;

/// Détail d'une erreur de validation (`INVALID_FORM_BODY`) : champ concerné et code.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct ApiErrorDetail {
    pub path: String,
    pub code: String,
}

/// Erreur renvoyée par l'API Fluxer.
#[derive(Debug, Clone, PartialEq)]
pub struct ApiError {
    /// Statut HTTP.
    pub status: u16,
    /// Code Fluxer (`UNKNOWN_WEBHOOK`, `CAPTCHA_REQUIRED`…), à traduire par l'interface.
    pub code: Option<String>,
    /// Message du serveur (en anglais), affiché si le code n'est pas connu.
    pub message: String,
    pub details: Vec<ApiErrorDetail>,
    /// Corps complet (défi ALTCHA, e-mail de validation d'IP…).
    pub body: Value,
}

impl std::fmt::Display for ApiError {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        write!(f, "Fluxer {} : {}", self.status, self.message)?;
        if let Some(c) = &self.code {
            write!(f, " ({c})")?;
        }
        Ok(())
    }
}

impl ApiError {
    /// Lit le corps d'une réponse d'erreur.
    pub fn from_response(status: u16, body: Value) -> Self {
        let code = body.get("code").and_then(Value::as_str).map(str::to_string);
        let message = body.get("message").and_then(Value::as_str).map(str::to_string).unwrap_or_else(|| format!("HTTP {status}"));
        let mut details = Vec::new();
        if let Some(errors) = body.get("errors") {
            walk_errors(errors, String::new(), &mut details);
        }
        Self { status, code, message, details, body }
    }

    /// Un code de validation est-il présent (ex. `INVALID_EMAIL_OR_PASSWORD`) ?
    pub fn has_detail(&self, code: &str) -> bool {
        self.details.iter().any(|d| d.code == code)
    }
}

fn walk_errors(v: &Value, path: String, out: &mut Vec<ApiErrorDetail>) {
    let Some(o) = v.as_object() else { return };
    if let Some(list) = o.get("_errors").and_then(Value::as_array) {
        for e in list {
            let code = e.get("code").or_else(|| e.get("message")).and_then(Value::as_str).unwrap_or_default();
            out.push(ApiErrorDetail { path: path.clone(), code: code.to_string() });
        }
    }
    if !path.is_empty()
        && let (Some(code), Some(_)) = (o.get("code").and_then(Value::as_str), o.get("message"))
    {
        out.push(ApiErrorDetail { path: path.clone(), code: code.to_string() });
    }
    for (k, x) in o {
        if k != "_errors" {
            walk_errors(x, if path.is_empty() { k.clone() } else { format!("{path}.{k}") }, out);
        }
    }
}

impl CoreError {
    /// Code Fluxer d'une erreur d'API.
    pub fn api_code(&self) -> Option<&str> {
        match self {
            Self::Api(e) => e.code.as_deref(),
            _ => None,
        }
    }

    pub fn status(&self) -> Option<u16> {
        match self {
            Self::Api(e) => Some(e.status),
            _ => None,
        }
    }

    /// Pas de réseau : inutile de continuer une série d'envois.
    pub fn is_offline(&self) -> bool {
        matches!(self, Self::Network(_) | Self::Timeout | Self::InstanceUnreachable(_))
    }
}

impl From<rusqlite::Error> for CoreError {
    fn from(e: rusqlite::Error) -> Self {
        Self::Storage(e.to_string())
    }
}

impl From<reqwest::Error> for CoreError {
    fn from(e: reqwest::Error) -> Self {
        if e.is_timeout() { Self::Timeout } else { Self::Network(e.to_string()) }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    #[test]
    fn nested_validation_codes() {
        let e = ApiError::from_response(
            400,
            json!({ "code": "INVALID_FORM_BODY", "message": "Invalid Form Body",
                    "errors": { "password": { "_errors": [{ "code": "INVALID_EMAIL_OR_PASSWORD", "message": "x" }] },
                                "embeds": { "0": { "title": { "code": "BASE_TYPE_MAX_LENGTH", "message": "trop long" } } } } }),
        );
        assert_eq!(e.code.as_deref(), Some("INVALID_FORM_BODY"));
        assert!(e.has_detail("INVALID_EMAIL_OR_PASSWORD"));
        assert!(e.details.iter().any(|d| d.path == "embeds.0.title" && d.code == "BASE_TYPE_MAX_LENGTH"));
        assert_eq!(ApiError::from_response(502, Value::Null).message, "HTTP 502");
    }
}
