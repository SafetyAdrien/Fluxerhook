//! Exécution des systèmes du bot : relie le gateway ([`crate::gateway`]), le moteur
//! ([`crate::bot_engine`]) et l'API. Les actions d'un événement partent dans l'ordre, dans une
//! tâche à part (le gateway n'attend pas l'API).

use std::sync::{Arc, RwLock};

use serde_json::Value;

use crate::api::{Auth, FluxerApi};
use crate::bot_engine::{BotAction, EngineContext, actions_for};
use crate::gateway::{GatewayHandler, GatewayState};
use crate::ids::now_ms;
use crate::model::BotSystem;

/// Ce qu'a fait un système (journal d'activité de l'écran « Systèmes du bot »).
#[derive(Debug, Clone, PartialEq, Eq)]
pub enum ActivityKind {
    MessageSent { channel_id: String },
    RoleAdded { role_name: String, user_id: String },
    RoleRemoved { role_name: String, user_id: String },
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct BotActivity {
    pub at_ms: u64,
    pub system: String,
    pub kind: ActivityKind,
    /// None : réussi ; sinon le message d'erreur.
    pub error: Option<String>,
}

pub trait BotListener: Send + Sync + 'static {
    fn on_state(&self, state: &GatewayState);
    fn on_activity(&self, activity: &BotActivity);
}

pub struct BotRuntime {
    api: FluxerApi,
    token: String,
    device: String,
    systems: RwLock<Vec<BotSystem>>,
    bot_id: RwLock<Option<String>>,
    listener: Arc<dyn BotListener>,
    rt: tokio::runtime::Handle,
}

impl BotRuntime {
    /// À créer dans le runtime tokio qui exécutera les actions.
    pub fn new(api: FluxerApi, token: String, device: String, systems: Vec<BotSystem>, listener: Arc<dyn BotListener>) -> Arc<Self> {
        Arc::new(Self { api, token, device, systems: RwLock::new(systems), bot_id: RwLock::new(None), listener, rt: tokio::runtime::Handle::current() })
    }

    /// Systèmes modifiés (écran, ou appareil lié) : pris en compte dès l'événement suivant.
    pub fn set_systems(&self, systems: Vec<BotSystem>) {
        *self.systems.write().unwrap_or_else(|e| e.into_inner()) = systems;
    }

    async fn run(self: Arc<Self>, actions: Vec<BotAction>) {
        let auth = Auth::Bot(&self.token);
        for a in actions {
            let (system, kind, result) = match a {
                BotAction::Send { system, channel_id, content } => {
                    let r = self.api.send_text(auth, &channel_id, &content, true).await.map(|_| ());
                    (system, ActivityKind::MessageSent { channel_id }, r)
                }
                BotAction::RoleAdd { system, guild_id, user_id, role_id, role_name } => {
                    let r = self.api.add_role(auth, &guild_id, &user_id, &role_id).await;
                    (system, ActivityKind::RoleAdded { role_name, user_id }, r)
                }
                BotAction::RoleRemove { system, guild_id, user_id, role_id, role_name } => {
                    let r = self.api.remove_role(auth, &guild_id, &user_id, &role_id).await;
                    (system, ActivityKind::RoleRemoved { role_name, user_id }, r)
                }
            };
            self.listener.on_activity(&BotActivity { at_ms: now_ms(), system, kind, error: result.err().map(|e| e.to_string()) });
        }
    }
}

/// Le runtime reçoit le gateway en direct ; à passer à [`crate::gateway::spawn`].
pub struct RuntimeHandler(pub Arc<BotRuntime>);

impl GatewayHandler for RuntimeHandler {
    fn on_state(&self, state: &GatewayState) {
        if !state.user_id.is_empty() {
            *self.0.bot_id.write().unwrap_or_else(|e| e.into_inner()) = Some(state.user_id.clone());
        }
        self.0.listener.on_state(state);
    }

    fn on_dispatch(&self, t: &str, d: &Value) {
        let actions = {
            let systems = self.0.systems.read().unwrap_or_else(|e| e.into_inner());
            let bot_id = self.0.bot_id.read().unwrap_or_else(|e| e.into_inner());
            actions_for(t, d, &systems, &EngineContext { bot_id: bot_id.as_deref(), device: &self.0.device })
        };
        if !actions.is_empty() {
            self.0.rt.spawn(self.0.clone().run(actions));
        }
    }
}
