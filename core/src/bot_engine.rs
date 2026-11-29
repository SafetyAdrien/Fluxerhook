//! Systèmes du bot : à partir d'un événement du gateway Fluxer (réaction ajoutée ou retirée,
//! membre arrivé ou parti), calcule les actions à faire (donner / retirer un rôle, envoyer un message).
//!
//! Un seul moteur pour Android et Linux : avant, la même logique existait en JavaScript et en Kotlin.

use regex::Regex;
use serde_json::Value;
use std::sync::LazyLock;

use crate::model::{BotSystem, BotSystemKind, ReactionEmoji, ReactionRoleMode};

/// Clé de stockage des systèmes du bot (synchronisée entre appareils liés).
pub const BOT_SYSTEMS_KEY: &str = "fluxerhooks:botsystems:v1";

/// Sélecteur de variante émoji (U+FE0F), ignoré dans les comparaisons.
const VS16: char = '\u{fe0f}';

/// Clé de comparaison d'un émoji : id pour un émoji du serveur, sinon le caractère.
pub fn emoji_key(name: Option<&str>, id: Option<&str>) -> String {
    match id.filter(|i| !i.is_empty()) {
        Some(id) => format!("id:{id}"),
        None => format!("u:{}", name.unwrap_or_default().replace(VS16, "")),
    }
}

pub fn reaction_emoji_key(e: &ReactionEmoji) -> String {
    emoji_key(Some(&e.name), e.id.as_deref())
}

/// Émoji dans l'URL d'une réaction (avant encodage) : Unicode, ou `nom:id`.
pub fn emoji_param(e: &ReactionEmoji) -> String {
    match &e.id {
        Some(id) if !id.is_empty() => format!("{}:{id}", e.name),
        _ => e.name.clone(),
    }
}

/// Émoji dans un message : Unicode tel quel, émoji du serveur en `<:nom:id>`.
pub fn emoji_text(e: &ReactionEmoji) -> String {
    match &e.id {
        Some(id) if !id.is_empty() => format!("<{}:{}:{id}>", if e.animated { "a" } else { "" }, e.name),
        _ => e.name.clone(),
    }
}

static CUSTOM_EMOJI: LazyLock<Regex> = LazyLock::new(|| Regex::new(r"^<?(a)?:?([A-Za-z0-9_~-]{1,32}):([0-9]{5,})>?$").unwrap());
static PLAIN_WORDS: LazyLock<Regex> = LazyLock::new(|| Regex::new(r"^[A-Za-z0-9_\s]+$").unwrap());
static MEMBER_VARS: LazyLock<Regex> = LazyLock::new(|| Regex::new(r"\{(user|username|server)\}").unwrap());

/// Lit un émoji saisi : « 🎮 », « <:nom:123456> », « <a:nom:123456> », « nom:123456 ».
pub fn parse_emoji_input(s: &str) -> Option<ReactionEmoji> {
    let v = s.trim();
    if v.is_empty() {
        return None;
    }
    if let Some(c) = CUSTOM_EMOJI.captures(v) {
        return Some(ReactionEmoji { name: c[2].to_string(), id: Some(c[3].to_string()), animated: c.get(1).is_some() });
    }
    if PLAIN_WORDS.is_match(v) {
        return None;
    }
    Some(ReactionEmoji { name: v.to_string(), id: None, animated: false })
}

#[derive(Debug, Clone, Default, PartialEq, Eq)]
pub struct MemberInfo {
    pub id: String,
    pub username: String,
    pub global_name: Option<String>,
}

/// Texte de bienvenue / départ avec ses variables. Remplacement en une seule passe : un pseudo
/// contenant « {server} » reste tel quel (l'ancienne app le remplaçait à son tour).
pub fn fill_member_text(content: &str, guild_name: &str, user: &MemberInfo) -> String {
    MEMBER_VARS
        .replace_all(content, |c: &regex::Captures| match &c[1] {
            "user" if !user.id.is_empty() => format!("<@{}>", user.id),
            "user" => user.username.clone(),
            "username" => user.global_name.clone().filter(|g| !g.is_empty()).unwrap_or_else(|| user.username.clone()),
            _ => guild_name.to_string(),
        })
        .into_owned()
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum BotAction {
    RoleAdd { system: String, guild_id: String, user_id: String, role_id: String, role_name: String },
    RoleRemove { system: String, guild_id: String, user_id: String, role_id: String, role_name: String },
    Send { system: String, channel_id: String, content: String },
}

pub struct EngineContext<'a> {
    /// Id du bot : ses propres réactions sont ignorées.
    pub bot_id: Option<&'a str>,
    /// Appareil courant : la bienvenue et le départ ne partent que de leur appareil.
    pub device: &'a str,
}

fn s<'v>(v: &'v Value, path: &str) -> Option<&'v str> {
    v.pointer(path).and_then(Value::as_str).filter(|x| !x.is_empty())
}

/// Actions déclenchées par un événement du gateway (`t` : type, `d` : données).
pub fn actions_for(t: &str, d: &Value, systems: &[BotSystem], ctx: &EngineContext) -> Vec<BotAction> {
    let mut out = Vec::new();
    match t {
        "MESSAGE_REACTION_ADD" | "MESSAGE_REACTION_REMOVE" => {
            let Some(user_id) = s(d, "/user_id").or_else(|| s(d, "/member/user/id")) else { return out };
            if Some(user_id) == ctx.bot_id || d.pointer("/member/user/bot").and_then(Value::as_bool) == Some(true) {
                return out;
            }
            let key = emoji_key(s(d, "/emoji/name"), s(d, "/emoji/id"));
            let message_id = s(d, "/message_id");
            let add = t == "MESSAGE_REACTION_ADD";
            for sys in systems.iter().filter(|x| x.kind == BotSystemKind::ReactionRoles && x.enabled) {
                if sys.message_id.is_none() || sys.message_id.as_deref() != message_id {
                    continue;
                }
                let Some(pair) = sys.pairs.iter().find(|p| reaction_emoji_key(&p.emoji) == key) else { continue };
                let guild_id = s(d, "/guild_id").unwrap_or(&sys.guild_id).to_string();
                let role = |id: &str, name: &str| (sys.id.clone(), guild_id.clone(), user_id.to_string(), id.to_string(), name.to_string());
                let mode = sys.mode.unwrap_or_default();
                if add {
                    let (system, guild_id, user_id, role_id, role_name) = role(&pair.role_id, &pair.role_name);
                    out.push(BotAction::RoleAdd { system, guild_id, user_id, role_id, role_name });
                    if mode == ReactionRoleMode::Unique {
                        for other in sys.pairs.iter().filter(|o| o.role_id != pair.role_id) {
                            let (system, guild_id, user_id, role_id, role_name) = role(&other.role_id, &other.role_name);
                            out.push(BotAction::RoleRemove { system, guild_id, user_id, role_id, role_name });
                        }
                    }
                } else if mode != ReactionRoleMode::Add {
                    let (system, guild_id, user_id, role_id, role_name) = role(&pair.role_id, &pair.role_name);
                    out.push(BotAction::RoleRemove { system, guild_id, user_id, role_id, role_name });
                }
            }
        }
        "GUILD_MEMBER_ADD" | "GUILD_MEMBER_REMOVE" => {
            let kind = if t == "GUILD_MEMBER_ADD" { BotSystemKind::Welcome } else { BotSystemKind::Goodbye };
            if d.pointer("/user/bot").and_then(Value::as_bool) == Some(true) {
                return out;
            }
            let user = MemberInfo {
                id: s(d, "/user/id").unwrap_or_default().to_string(),
                username: s(d, "/user/username").unwrap_or_default().to_string(),
                global_name: s(d, "/user/global_name").map(str::to_string),
            };
            let guild = s(d, "/guild_id");
            for sys in systems.iter().filter(|x| x.kind == kind && x.enabled && Some(x.guild_id.as_str()) == guild) {
                if sys.device.as_deref().is_some_and(|dev| !dev.is_empty() && dev != ctx.device) {
                    continue;
                }
                let content = fill_member_text(&sys.content, sys.guild_name.as_deref().unwrap_or_default(), &user);
                out.push(BotAction::Send { system: sys.id.clone(), channel_id: sys.channel_id.clone(), content });
            }
        }
        _ => {}
    }
    out
}

/// Événements du gateway nécessaires aux systèmes actifs (les autres restent ignorés par le serveur).
pub fn needed_events(systems: &[BotSystem]) -> Vec<&'static str> {
    let on = |k: BotSystemKind| systems.iter().any(|s| s.enabled && s.kind == k && (k != BotSystemKind::ReactionRoles || s.message_id.is_some()));
    let mut ev = Vec::new();
    if on(BotSystemKind::ReactionRoles) {
        ev.extend(["MESSAGE_REACTION_ADD", "MESSAGE_REACTION_REMOVE"]);
    }
    if on(BotSystemKind::Welcome) {
        ev.push("GUILD_MEMBER_ADD");
    }
    if on(BotSystemKind::Goodbye) {
        ev.push("GUILD_MEMBER_REMOVE");
    }
    ev
}

/// Texte proposé pour un message de rôles par réaction (titre et consigne fournis traduits par l'interface).
pub fn default_reaction_text(pairs: &[(ReactionEmoji, String)], title: &str, hint: &str) -> String {
    let mut lines = vec![title.to_string(), hint.to_string(), String::new()];
    lines.extend(pairs.iter().filter(|(_, role)| !role.is_empty()).map(|(e, role)| format!("{} → <@&{role}>", emoji_text(e))));
    lines.join("\n")
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::model::ReactionRolePair;
    use serde_json::json;

    fn rr(mode: ReactionRoleMode) -> BotSystem {
        let pair = |name: &str, id: Option<&str>, role: &str| ReactionRolePair {
            emoji: ReactionEmoji { name: name.into(), id: id.map(String::from), animated: false },
            role_id: role.into(),
            role_name: format!("r{role}"),
            role_color: None,
        };
        BotSystem {
            id: "s".into(),
            kind: BotSystemKind::ReactionRoles,
            enabled: true,
            guild_id: "g".into(),
            mode: Some(mode),
            message_id: Some("m".into()),
            pairs: vec![pair("\u{2764}\u{fe0f}", None, "1"), pair("pog", Some("555555"), "2")],
            ..Default::default()
        }
    }

    const CTX: EngineContext = EngineContext { bot_id: Some("bot"), device: "pc" };

    #[test]
    fn reaction_roles() {
        let add = json!({ "user_id": "u", "message_id": "m", "guild_id": "g", "emoji": { "name": "\u{2764}" } });
        let acts = actions_for("MESSAGE_REACTION_ADD", &add, &[rr(ReactionRoleMode::Unique)], &CTX);
        assert_eq!(acts.len(), 2, "variante U+FE0F ignorée, et l'autre rôle retiré en mode unique");
        assert!(matches!(&acts[0], BotAction::RoleAdd { role_id, .. } if role_id == "1"));
        assert!(matches!(&acts[1], BotAction::RoleRemove { role_id, .. } if role_id == "2"));

        let custom = json!({ "user_id": "u", "message_id": "m", "emoji": { "name": "pog", "id": "555555" } });
        assert_eq!(actions_for("MESSAGE_REACTION_REMOVE", &custom, &[rr(ReactionRoleMode::Add)], &CTX), vec![]);
        let acts = actions_for("MESSAGE_REACTION_REMOVE", &custom, &[rr(ReactionRoleMode::Toggle)], &CTX);
        assert!(matches!(&acts[0], BotAction::RoleRemove { guild_id, .. } if guild_id == "g"));

        let own = json!({ "user_id": "bot", "message_id": "m", "emoji": { "name": "\u{2764}" } });
        assert!(actions_for("MESSAGE_REACTION_ADD", &own, &[rr(ReactionRoleMode::Toggle)], &CTX).is_empty());
        let other_msg = json!({ "user_id": "u", "message_id": "x", "emoji": { "name": "\u{2764}" } });
        assert!(actions_for("MESSAGE_REACTION_ADD", &other_msg, &[rr(ReactionRoleMode::Toggle)], &CTX).is_empty());
    }

    #[test]
    fn welcome_only_from_its_device() {
        let sys = |device: Option<&str>| BotSystem {
            id: "w".into(),
            kind: BotSystemKind::Welcome,
            enabled: true,
            guild_id: "g".into(),
            guild_name: Some("Serveur".into()),
            channel_id: "c".into(),
            content: "Salut {user} ({username}) sur {server} !".into(),
            device: device.map(String::from),
            ..Default::default()
        };
        let d = json!({ "guild_id": "g", "user": { "id": "42", "username": "bob", "global_name": "{server}" } });
        let acts = actions_for("GUILD_MEMBER_ADD", &d, &[sys(Some("pc"))], &CTX);
        assert_eq!(acts, vec![BotAction::Send { system: "w".into(), channel_id: "c".into(), content: "Salut <@42> ({server}) sur Serveur !".into() }]);
        assert!(actions_for("GUILD_MEMBER_ADD", &d, &[sys(Some("phone"))], &CTX).is_empty());
        let bot = json!({ "guild_id": "g", "user": { "id": "1", "bot": true } });
        assert!(actions_for("GUILD_MEMBER_ADD", &bot, &[sys(None)], &CTX).is_empty());
    }

    #[test]
    fn emoji_inputs() {
        assert_eq!(parse_emoji_input("🎮").unwrap().name, "🎮");
        let c = parse_emoji_input("<a:dance:123456>").unwrap();
        assert_eq!((c.name.as_str(), c.id.as_deref(), c.animated), ("dance", Some("123456"), true));
        assert_eq!(parse_emoji_input("dance:123456").unwrap().id.as_deref(), Some("123456"));
        assert!(parse_emoji_input("hello world").is_none());
        assert_eq!(emoji_text(&c), "<a:dance:123456>");
        assert_eq!(emoji_param(&c), "dance:123456");
    }

    #[test]
    fn events() {
        let mut systems = vec![rr(ReactionRoleMode::Toggle)];
        assert_eq!(needed_events(&systems), ["MESSAGE_REACTION_ADD", "MESSAGE_REACTION_REMOVE"]);
        systems[0].message_id = None;
        assert!(needed_events(&systems).is_empty());
    }
}
