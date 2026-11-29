//! Client de l'API contre un faux serveur Fluxer local (wiremock).

use serde_json::{Value, json};
use wiremock::matchers::{body_json, header, method, path, query_param};
use wiremock::{Mock, MockServer, Request, ResponseTemplate};

use fluxerhooks_core::CoreError;
use fluxerhooks_core::api::account::{Credential, LoginResult};
use fluxerhooks_core::api::{EndpointResolver, Endpoints, FluxerApi};
use fluxerhooks_core::factory::{new_embed, new_message};
use fluxerhooks_core::model::{LocalAttachment, ThreadMode};
use fluxerhooks_core::net::api_client;
use fluxerhooks_core::payload::message_to_payload;

const HOOK: &str = "https://api.fluxer.app/webhooks/123456/abcdefghijkl";

async fn setup() -> (MockServer, FluxerApi) {
    let server = MockServer::start().await;
    let ep = Endpoints { api: server.uri(), media: "https://media.example".into(), webapp: "https://web.example".into(), gateway: "wss://gw.example".into() };
    (server, FluxerApi::new(api_client("Linux").unwrap(), ep))
}

fn sent(id: &str) -> ResponseTemplate {
    ResponseTemplate::new(200).set_body_json(json!({ "id": id, "channel_id": "888888" }))
}

async fn requests(server: &MockServer) -> Vec<Request> {
    server.received_requests().await.unwrap_or_default()
}

#[tokio::test]
async fn sends_json_through_webhook() {
    let (server, api) = setup().await;
    let mut m = new_message();
    m.content = "Salut".into();
    m.embeds.push(new_embed());
    let expected = Value::Object(message_to_payload(&m, false));
    Mock::given(method("POST"))
        .and(path("/v1/webhooks/123456/abcdefghijkl"))
        .and(query_param("wait", "true"))
        .and(body_json(&expected))
        .respond_with(sent("999999"))
        .expect(1)
        .mount(&server)
        .await;
    let out = api.send_to_target(HOOK, &m, None, None, None).await.unwrap();
    assert_eq!(out.message.id, "999999");
    assert!(!out.edited);
}

#[tokio::test]
async fn edits_in_thread_when_reference_is_set() {
    let (server, api) = setup().await;
    let mut m = new_message();
    m.content = String::new();
    m.reference = "https://web.fluxer.app/channels/1/2/777777".into();
    m.thread_mode = ThreadMode::Thread;
    m.thread_id = "555555".into();
    Mock::given(method("PATCH"))
        .and(path("/v1/webhooks/123456/abcdefghijkl/messages/777777"))
        .and(query_param("thread_id", "555555"))
        .respond_with(sent("777777"))
        .expect(1)
        .mount(&server)
        .await;
    let out = api.send_to_target(HOOK, &m, None, None, None).await.unwrap();
    assert!(out.edited);
}

#[tokio::test]
async fn uploads_files_as_multipart_and_drops_missing_ones() {
    let (server, api) = setup().await;
    let dir = std::env::temp_dir().join(format!("fh-api-{}", fluxerhooks_core::ids::uid()));
    std::fs::create_dir_all(&dir).unwrap();
    let file = dir.join("photo.png");
    std::fs::write(&file, b"\x89PNG fake").unwrap();
    let mut m = new_message();
    m.content = "Avec fichier".into();
    m.attachments.push(LocalAttachment { id: "a".into(), uri: file.to_string_lossy().into(), name: "photo.png".into(), mime_type: "image/png".into(), size: 9, spoiler: true, ..Default::default() });
    m.attachments.push(LocalAttachment { id: "b".into(), uri: "/nulle/part/absent.png".into(), name: "absent.png".into(), mime_type: "image/png".into(), ..Default::default() });
    Mock::given(method("POST")).and(path("/v1/webhooks/123456/abcdefghijkl")).respond_with(sent("1")).mount(&server).await;

    api.send_to_target(HOOK, &m, None, None, None).await.unwrap();
    let req = &requests(&server).await[0];
    let ct = req.headers.get("content-type").unwrap().to_str().unwrap();
    assert!(ct.starts_with("multipart/form-data"), "{ct}");
    let body = String::from_utf8_lossy(&req.body);
    assert!(body.contains(r#"name="payload_json""#));
    assert!(body.contains(r#"name="files[0]"; filename="SPOILER_photo.png""#));
    assert!(body.contains("PNG fake"));
    assert!(!body.contains("absent.png"), "fichier absent retiré du message");
    assert!(!body.contains("files[1]"));
    std::fs::remove_dir_all(dir).unwrap();
}

#[tokio::test]
async fn waits_on_rate_limit_then_succeeds() {
    let (server, api) = setup().await;
    Mock::given(method("POST"))
        .and(path("/v1/webhooks/123456/abcdefghijkl"))
        .respond_with(ResponseTemplate::new(429).set_body_json(json!({ "retry_after": 0.05, "global": false })))
        .up_to_n_times(1)
        .with_priority(1)
        .mount(&server)
        .await;
    Mock::given(method("POST")).and(path("/v1/webhooks/123456/abcdefghijkl")).respond_with(sent("2")).mount(&server).await;
    let mut m = new_message();
    m.content = "x".into();
    assert_eq!(api.send_to_target(HOOK, &m, None, None, None).await.unwrap().message.id, "2");
    assert_eq!(requests(&server).await.len(), 2);
}

#[tokio::test]
async fn api_errors_keep_the_fluxer_code() {
    let (server, api) = setup().await;
    Mock::given(method("POST"))
        .respond_with(ResponseTemplate::new(404).set_body_json(json!({ "code": "UNKNOWN_WEBHOOK", "message": "Unknown Webhook" })))
        .mount(&server)
        .await;
    let mut m = new_message();
    m.content = "x".into();
    let err = api.send_to_target(HOOK, &m, None, None, None).await.unwrap_err();
    assert_eq!(err.api_code(), Some("UNKNOWN_WEBHOOK"));
    assert_eq!(err.status(), Some(404));
    assert!(matches!(api.send_to_target("pas une url", &m, None, None, None).await, Err(CoreError::Invalid("bad_webhook_url"))));
    assert!(matches!(api.send_to_target("bot:123456", &m, None, None, None).await, Err(CoreError::Invalid("bot_token_missing"))));
}

#[tokio::test]
async fn bot_creates_forum_posts() {
    let (server, api) = setup().await;
    Mock::given(method("POST"))
        .and(path("/v1/channels/555555/threads"))
        .and(header("Authorization", "Bot tok"))
        .respond_with(ResponseTemplate::new(201).set_body_json(json!({ "id": "666666", "message": { "id": "777777", "channel_id": "666666" } })))
        .expect(1)
        .mount(&server)
        .await;
    let mut m = new_message();
    m.content = "Premier message".into();
    m.username = "ignoré pour un bot".into();
    m.thread_name = " Mon post ".into();
    m.applied_tags = vec!["111111".into()];
    let out = api.send_to_target("bot:555555", &m, Some("tok"), Some(15), None).await.unwrap();
    assert_eq!((out.message.id.as_str(), out.message.channel_id.as_str()), ("777777", "666666"));
    let body: Value = serde_json::from_slice(&requests(&server).await[0].body).unwrap();
    assert_eq!(body["name"], "Mon post");
    assert_eq!(body["applied_tags"], json!(["111111"]));
    assert_eq!(body["message"]["content"], "Premier message");
    assert!(body["message"].get("username").is_none());
}

#[tokio::test]
async fn login_solves_the_captcha_then_retries() {
    let (server, api) = setup().await;
    let challenge = json!({ "parameters": { "algorithm": "PBKDF2/SHA-256", "nonce": "00", "salt": "00", "cost": 1, "keyPrefix": "0" }, "signature": "s" });
    Mock::given(method("POST"))
        .and(path("/v1/auth/login"))
        .and(header("X-Captcha-Token", "jeton"))
        .and(body_json(json!({ "email": "moi@example.org", "password": "secret" })))
        .respond_with(ResponseTemplate::new(200).set_body_json(json!({ "token": "session", "user": { "id": "42", "username": "moi" } })))
        .with_priority(1)
        .mount(&server)
        .await;
    Mock::given(method("POST"))
        .and(path("/v1/auth/login"))
        .respond_with(ResponseTemplate::new(400).set_body_json(json!({ "code": "CAPTCHA_REQUIRED", "message": "Captcha required", "altcha_challenge": challenge })))
        .mount(&server)
        .await;
    let mut asked = None;
    let r = api
        .login_with_password(" moi@example.org ", "secret", |ch| {
            asked = Some(ch);
            async { Ok("jeton".to_string()) }
        }, None)
        .await
        .unwrap();
    assert_eq!(asked.unwrap()["signature"], "s");
    match r {
        LoginResult::Token { token, user } => {
            assert_eq!(token, "session");
            assert_eq!(user.unwrap().username, "moi");
        }
        other => panic!("{other:?}"),
    }
}

#[tokio::test]
async fn login_reports_mfa_and_wrong_password() {
    let (server, api) = setup().await;
    Mock::given(method("POST"))
        .and(path("/v1/auth/login"))
        .and(body_json(json!({ "login": "moi", "password": "bon" })))
        .respond_with(ResponseTemplate::new(200).set_body_json(json!({ "mfa": true, "ticket": "t1", "allowed_methods": ["totp"] })))
        .with_priority(1)
        .mount(&server)
        .await;
    Mock::given(method("POST"))
        .and(path("/v1/auth/login"))
        .respond_with(ResponseTemplate::new(400).set_body_json(json!({ "code": "INVALID_FORM_BODY", "message": "Invalid", "errors": { "password": { "_errors": [{ "code": "INVALID_EMAIL_OR_PASSWORD" }] } } })))
        .mount(&server)
        .await;
    let never = |_: Value| async { Err::<String, _>(CoreError::Cancelled) };
    assert_eq!(api.login_with_password("moi", "bon", never, None).await.unwrap(), LoginResult::Mfa { ticket: "t1".into(), methods: vec!["totp".into()] });
    match api.login_with_password("moi", "faux", never, None).await.unwrap_err() {
        CoreError::Api(e) => assert!(e.has_detail("INVALID_EMAIL_OR_PASSWORD")),
        other => panic!("{other:?}"),
    }
}

#[tokio::test]
async fn user_credential_sends_raw_token_and_threads_feature() {
    let (server, api) = setup().await;
    Mock::given(method("GET"))
        .and(path("/v1/users/@me"))
        .and(header("Authorization", "user-token"))
        .and(header("X-Fluxer-Features", "channel_threads"))
        .respond_with(ResponseTemplate::new(200).set_body_json(json!({ "id": "1", "username": "moi", "global_name": "Moi", "nouveau_champ": 3 })))
        .expect(1)
        .mount(&server)
        .await;
    let me = api.me(&Credential::User("user-token".into())).await.unwrap();
    assert_eq!(me.display_name(), "Moi");
    assert_eq!(me.extra["nouveau_champ"], 3);
    assert!(matches!(api.channels(&Credential::Bot("t".into()), "../etc").await, Err(CoreError::Invalid("bad_id"))));
}

#[tokio::test]
async fn self_hosted_instance_is_never_replaced_by_the_official_one() {
    let server = MockServer::start().await;
    Mock::given(method("GET"))
        .and(path("/.well-known/fluxer"))
        .respond_with(ResponseTemplate::new(200).set_body_json(json!({ "endpoints": { "api_public": format!("{}/api", server.uri()), "gateway": "ws://gw.local" } })))
        .expect(1)
        .mount(&server)
        .await;
    let resolver = EndpointResolver::new(api_client("Linux").unwrap());
    let ep = resolver.resolve(&server.uri()).await.unwrap();
    assert_eq!(ep.api, format!("{}/api", server.uri()));
    // Deuxième appel : depuis le cache (le faux serveur n'attend qu'une requête).
    assert_eq!(resolver.resolve(&format!("{}/", server.uri())).await.unwrap(), ep);
    // Instance injoignable : erreur explicite, pas de repli sur fluxer.app.
    assert!(matches!(resolver.resolve("http://127.0.0.1:9").await, Err(CoreError::InstanceUnreachable(_))));
}
