//! Modèles : les modèles intégrés de l'ancienne app (`state/templates.ts`), ceux de l'utilisateur
//! (`fluxerhooks:templates:v1`), et les automatisations (`fluxerhooks:automations:v1`) qui envoient
//! une sauvegarde ou un modèle.

use chrono::{Local, Utc};
use serde::Serialize;
use serde_json::Value;

use crate::app::{AUTOMATIONS_KEY, App, DocSnapshot, RUNLOG_KEY, TEMPLATES_KEY};
use crate::automation::{compute_next_run, iso};
use crate::error::{CoreError, Result};
use crate::factory::{new_embed, new_message};
use crate::model::{Automation, DraftMessage, EmbedField, Template};

fn field(name: &str, value: &str, inline: bool) -> EmbedField {
    EmbedField { id: crate::ids::uid(), name: name.into(), value: value.into(), inline }
}

fn tpl(id: &str, name: &str, icon: &str, description: &str, build: impl FnOnce(&mut DraftMessage)) -> Template {
    let mut m = new_message();
    build(&mut m);
    Template { id: id.into(), name: name.into(), icon: icon.into(), description: description.into(), builtin: true, messages: vec![m], ..Default::default() }
}

/// Modèles intégrés, prêts à personnaliser (mêmes identifiants que l'ancienne app).
pub fn builtin_templates() -> Vec<Template> {
    let now = Utc::now();
    let in_a_week = now.timestamp() + 7 * 86_400;
    vec![
        tpl("tpl-rules", "Règlement du serveur", "shield-checkmark-outline", "Règles numérotées avec sanctions", |m| {
            let mut e = new_embed();
            e.title = "📜 Règlement du serveur".into();
            e.color = Some(0x4641d9);
            e.description = "Bienvenue ! Merci de lire et respecter ces règles.\n\n**1.** Respect envers tous les membres.\n**2.** Pas de spam ni de publicité.\n**3.** Contenus adaptés à chaque salon.\n**4.** Pas de contenu NSFW hors salons prévus.\n**5.** Suivez les consignes des modérateurs.".into();
            e.fields = vec![field("⚠️ Sanctions", "Avertissement → Mute → Exclusion → Bannissement", false)];
            e.footer.text = "En restant sur le serveur, vous acceptez ce règlement.".into();
            m.embeds = vec![e];
        }),
        tpl("tpl-announce", "Annonce", "megaphone-outline", "Annonce avec mention et image", |m| {
            m.content = "@everyone".into();
            m.mentions = crate::model::MentionPolicy::All;
            let mut e = new_embed();
            e.title = "📢 Nouvelle annonce".into();
            e.description = "Écris ici le contenu de ton annonce.\n\n> Ajoute une citation pour mettre une info en valeur.".into();
            e.color = Some(0xfee75c);
            e.timestamp = Some(iso(now));
            m.embeds = vec![e];
        }),
        tpl("tpl-welcome", "Bienvenue", "hand-left-outline", "Message d’accueil et salons utiles", |m| {
            let mut e = new_embed();
            e.title = "👋 Bienvenue sur le serveur !".into();
            e.description = "Nous sommes ravis de t’accueillir. Voici par où commencer :".into();
            e.color = Some(0x57f287);
            e.fields = vec![field("📜 Règles", "Lis le salon règlement", true), field("🎭 Rôles", "Choisis tes rôles", true), field("💬 Discussion", "Présente-toi !", true)];
            m.embeds = vec![e];
        }),
        tpl("tpl-roles", "Rôles", "people-outline", "Liste des rôles et de leur description", |m| {
            let mut e = new_embed();
            e.title = "🎭 Rôles du serveur".into();
            e.color = Some(0xeb459e);
            e.fields = vec![field("🛡️ Modération", "Veille au respect des règles", false), field("🎨 Créatif", "Partage tes créations", false), field("🎮 Joueur", "Accès aux salons de jeu", false)];
            m.embeds = vec![e];
        }),
        tpl("tpl-changelog", "Changelog", "git-commit-outline", "Notes de mise à jour par catégorie", |m| {
            let mut e = new_embed();
            e.title = "🚀 Mise à jour v1.0.0".into();
            e.color = Some(0x5865f2);
            e.fields = vec![
                field("✨ Nouveautés", "- Fonctionnalité A\n- Fonctionnalité B", false),
                field("🐛 Corrections", "- Correction X\n- Correction Y", false),
                field("🔧 Améliorations", "- Performance\n- Interface", false),
            ];
            e.timestamp = Some(iso(now));
            m.embeds = vec![e];
        }),
        tpl("tpl-event", "Événement", "calendar-outline", "Date, lieu et inscription", |m| {
            let mut e = new_embed();
            e.title = "🎉 Soirée communautaire".into();
            e.description = "Rejoins-nous pour une soirée jeux et discussions !".into();
            e.color = Some(0xf47b67);
            e.fields = vec![
                field("📅 Date", &format!("<t:{in_a_week}:F>"), true),
                field("⏳ Dans", &format!("<t:{in_a_week}:R>"), true),
                field("📍 Lieu", "Salon vocal Événements", true),
            ];
            m.embeds = vec![e];
        }),
        tpl("tpl-poll", "Sondage", "stats-chart-outline", "Sondage natif de Fluxer, votes dans le salon", |m| {
            use crate::model::{Poll, PollAnswer, PollEmoji, PollMedia, PollQuestion};
            let answer = |emoji: &str, text: &str| PollAnswer {
                id: crate::ids::uid(),
                poll_media: PollMedia { text: text.into(), emoji: Some(PollEmoji { id: None, name: emoji.into(), animated: false }) },
            };
            m.poll = Some(Poll {
                question: PollQuestion { text: "Quelle est ta question ?".into() },
                answers: vec![answer("🅰️", "Premier choix"), answer("🅱️", "Deuxième choix"), answer("🇨", "Troisième choix")],
                ..Default::default()
            });
        }),
        tpl("tpl-maintenance", "Maintenance", "construct-outline", "Statut d’un service", |m| {
            let mut e = new_embed();
            e.title = "🛠️ Maintenance programmée".into();
            e.description = "Le service sera indisponible pendant la maintenance.".into();
            e.color = Some(0xed4245);
            e.fields = vec![field("Début", "<t:0:f>", true), field("Durée estimée", "1 h", true)];
            m.embeds = vec![e];
        }),
    ]
}

/// Résumé d'un modèle pour les listes.
#[derive(Debug, Clone, PartialEq, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct TemplateSummary {
    pub id: String,
    pub name: String,
    pub icon: String,
    pub description: String,
    pub builtin: bool,
    pub message_count: u32,
    pub pinned: bool,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub folder: Option<String>,
}

impl App {
    fn user_templates(&self) -> Vec<Template> {
        self.store.get(TEMPLATES_KEY).ok().flatten().and_then(|s| serde_json::from_str(&s).ok()).unwrap_or_default()
    }

    /// Modèles de l'utilisateur puis modèles intégrés (comme l'ancienne app).
    pub fn all_templates(&self) -> Vec<Template> {
        let mut out = self.user_templates();
        out.extend(builtin_templates());
        out
    }

    pub fn template_summaries(&self) -> Vec<TemplateSummary> {
        self.all_templates()
            .into_iter()
            .map(|t| TemplateSummary {
                message_count: t.messages.len() as u32,
                id: t.id,
                name: t.name,
                icon: t.icon,
                description: t.description,
                builtin: t.builtin,
                pinned: t.pinned,
                folder: t.folder,
            })
            .collect()
    }

    /// Enregistre les messages de l'éditeur comme modèle (sans fichiers joints ni destinations).
    pub fn save_template(&self, name: &str, description: &str) -> Result<String> {
        let state: crate::model::EditorState = serde_json::from_str(&self.doc_snapshot().doc_json)?;
        let now = iso(Utc::now());
        let messages = state.messages.iter().map(|m| DraftMessage { attachments: vec![], ..crate::factory::clone_message(m) }).collect();
        let t = Template {
            id: crate::ids::uid(),
            name: if name.trim().is_empty() { "Mon modèle".into() } else { name.trim().into() },
            icon: "document-text-outline".into(),
            description: description.trim().into(),
            created_at: Some(now.clone()),
            updated_at: Some(now),
            messages,
            ..Default::default()
        };
        let id = t.id.clone();
        let mut list = self.user_templates();
        list.insert(0, t);
        self.store.set(TEMPLATES_KEY, &serde_json::to_string(&list)?)?;
        Ok(id)
    }

    pub fn delete_template(&self, id: &str) -> Result<()> {
        let mut list = self.user_templates();
        list.retain(|t| t.id != id);
        self.store.set(TEMPLATES_KEY, &serde_json::to_string(&list)?)
    }

    /// Ouvre un modèle dans l'éditeur (ses messages remplacent ceux de l'éditeur ; destinations
    /// gardées), annulable.
    pub fn load_template(&self, id: &str, append: bool) -> Result<DocSnapshot> {
        let t = self.all_templates().into_iter().find(|t| t.id == id).ok_or(CoreError::Invalid("unknown_template"))?;
        let messages: Vec<Value> = t.messages.iter().map(crate::factory::clone_message).map(serde_json::to_value).collect::<std::result::Result<_, _>>()?;
        self.doc_edit(|d| {
            d.transform(|doc| {
                let list = doc.get_mut("messages").and_then(Value::as_array_mut).ok_or(CoreError::Invalid("no_messages"))?;
                if !append {
                    list.clear();
                }
                let room = 10usize.saturating_sub(list.len());
                list.extend(messages.into_iter().take(room));
                crate::document::assign_ids(doc);
                Ok(())
            })
        })
    }

    /* ---------- Automatisations ---------- */

    pub fn automations(&self) -> Vec<Automation> {
        self.store.get(AUTOMATIONS_KEY).ok().flatten().and_then(|s| serde_json::from_str(&s).ok()).unwrap_or_default()
    }

    fn save_automations(&self, list: &[Automation]) -> Result<()> {
        self.store.set(AUTOMATIONS_KEY, &serde_json::to_string(list)?)
    }

    /// Ajoute ou modifie une automatisation : prochain envoi recalculé, exécutée par cet appareil.
    pub fn save_automation(&self, mut a: Automation) -> Result<Automation> {
        if a.id.is_empty() {
            a.id = crate::ids::uid();
        }
        if a.name.trim().is_empty() {
            a.name = "Automatisation".into();
        }
        if let Some(m) = a.schedule.every_minutes {
            a.schedule.every_minutes = Some(m.max(15));
        }
        crate::automation::parse_iso(&a.schedule.at).ok_or(CoreError::Invalid("bad_date"))?;
        let mut list = self.automations();
        let existing = list.iter().find(|x| x.id == a.id).cloned();
        if let Some(old) = &existing {
            a.runs = old.runs;
            a.last_run = old.last_run.clone();
            a.last_result = old.last_result.clone();
            a.device = old.device.clone();
        }
        if a.device.is_none() {
            a.device = Some(self.sync.device_id().to_string());
        }
        a.next_run = if a.enabled { compute_next_run(&a, Utc::now() - chrono::Duration::seconds(1), &Local).map(iso) } else { a.next_run.clone() };
        match list.iter_mut().find(|x| x.id == a.id) {
            Some(x) => *x = a.clone(),
            None => list.insert(0, a.clone()),
        }
        self.save_automations(&list)?;
        Ok(a)
    }

    pub fn delete_automation(&self, id: &str) -> Result<()> {
        let mut list = self.automations();
        list.retain(|a| a.id != id);
        self.save_automations(&list)
    }

    pub fn toggle_automation(&self, id: &str, enabled: bool) -> Result<()> {
        let mut list = self.automations();
        if let Some(a) = list.iter_mut().find(|a| a.id == id) {
            a.enabled = enabled;
            if enabled {
                a.next_run = compute_next_run(a, Utc::now(), &Local).map(iso);
            }
        }
        self.save_automations(&list)
    }

    /// Lance une automatisation tout de suite ; renvoie le résultat (gardé dans l'historique).
    pub async fn run_automation_now(&self, id: &str) -> Result<String> {
        let a = self.automations().into_iter().find(|a| a.id == id).ok_or(CoreError::Invalid("unknown_automation"))?;
        let result = self.run_one_automation(&a).await;
        let mut list = self.automations();
        if let Some(x) = list.iter_mut().find(|x| x.id == id) {
            x.last_run = Some(iso(Utc::now()));
            x.last_result = Some(result.clone());
            x.runs += 1;
        }
        self.save_automations(&list)?;
        self.log_run(&a.name, &result)?;
        Ok(result)
    }

    /// Historique des exécutions (le plus récent d'abord).
    pub fn automation_log(&self) -> Vec<Value> {
        self.store.get(RUNLOG_KEY).ok().flatten().and_then(|s| serde_json::from_str(&s).ok()).unwrap_or_default()
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::app::AppConfig;
    use crate::model::{AutomationSource, Schedule, ScheduleKind, SourceKind};
    use crate::secrets::MemorySecrets;
    use std::sync::Arc;

    fn app() -> Arc<App> {
        let dir = std::env::temp_dir().join(format!("fh-tpl-{}", crate::ids::uid()));
        let cfg = AppConfig { data_dir: dir.join("data"), cache_dir: dir.join("cache"), platform: "linux".into(), device_name: "t".into(), can_host: false };
        App::open(cfg, Arc::new(MemorySecrets::default())).unwrap()
    }

    #[test]
    fn templates_builtin_user_and_load() {
        let app = app();
        assert_eq!(app.template_summaries().iter().filter(|t| t.builtin).count(), 8);
        app.doc_edit(|d| d.set("/messages/0/content", "Mon texte".into())).unwrap();
        let id = app.save_template("Perso", "desc").unwrap();
        assert_eq!(app.template_summaries()[0].name, "Perso");
        let snap = app.load_template("tpl-rules", false).unwrap();
        assert!(snap.doc_json.contains("Règlement"));
        assert!(!snap.doc_json.contains("Mon texte"));
        let snap = app.load_template(&id, true).unwrap();
        assert!(snap.doc_json.contains("Mon texte") && snap.doc_json.contains("Règlement"));
        app.delete_template(&id).unwrap();
        assert!(app.template_summaries().iter().all(|t| t.builtin));
    }

    #[test]
    fn automation_save_computes_next_run_and_owner() {
        let app = app();
        let at = iso(Utc::now() + chrono::Duration::hours(2));
        let a = Automation {
            name: "Rappel".into(),
            enabled: true,
            source: AutomationSource { kind: SourceKind::Template, id: "tpl-rules".into() },
            schedule: Schedule { kind: ScheduleKind::Daily, at: at.clone(), ..Default::default() },
            ..Default::default()
        };
        let saved = app.save_automation(a).unwrap();
        assert!(!saved.id.is_empty());
        assert!(saved.next_run.is_some());
        assert_eq!(saved.device.as_deref(), Some(app.sync.device_id()));
        app.toggle_automation(&saved.id, false).unwrap();
        assert!(!app.automations()[0].enabled);
        app.delete_automation(&saved.id).unwrap();
        assert!(app.automations().is_empty());
    }
}
