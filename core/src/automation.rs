//! Automatisations : envois programmés (une fois, intervalle, quotidien, hebdomadaire).
//!
//! Corrige deux défauts de l'ancienne app :
//! - **envois en double** entre appareils liés : une automatisation a toujours un appareil
//!   exécutant ; sans exécutant connu, un seul appareil est élu (le plus petit identifiant), et un
//!   autre ne reprend la main que si l'exécutant prévu a laissé passer l'heure ([`TAKEOVER_GRACE_MS`]) ;
//! - **modifications perdues** : le résultat d'une exécution est appliqué par identifiant sur la
//!   liste la plus récente ([`apply_run`]), au lieu de réécrire la liste lue avant l'envoi.

use chrono::{DateTime, Datelike, Duration, NaiveTime, SecondsFormat, TimeZone, Timelike, Utc};

use crate::model::{Automation, DraftMessage, ScheduleKind};

/// Intervalle minimal entre deux exécutions (minutes).
pub const MIN_INTERVAL_MINUTES: u32 = 15;
/// Retard au-delà duquel un autre appareil lié reprend une automatisation que son exécutant n'a pas lancée.
pub const TAKEOVER_GRACE_MS: i64 = 15 * 60_000;

/// Date au format de `Date.toISOString()` (UTC, millisecondes).
pub fn iso(dt: DateTime<Utc>) -> String {
    dt.to_rfc3339_opts(SecondsFormat::Millis, true)
}

pub fn parse_iso(s: &str) -> Option<DateTime<Utc>> {
    DateTime::parse_from_rfc3339(s.trim()).ok().map(|d| d.with_timezone(&Utc))
}

/// Instant local `date` à `time`, dans le fuseau `tz` ; une heure inexistante (passage à l'heure
/// d'été) est décalée d'une heure, comme le fait JavaScript.
fn local_at<Tz: TimeZone>(tz: &Tz, date: chrono::NaiveDate, time: NaiveTime) -> Option<DateTime<Utc>> {
    let naive = date.and_time(time);
    tz.from_local_datetime(&naive)
        .earliest()
        .or_else(|| tz.from_local_datetime(&(naive + Duration::hours(1))).earliest())
        .map(|d| d.with_timezone(&Utc))
}

/// Prochaine exécution strictement après `from`, ou None (programmation terminée ou invalide).
/// Les heures quotidiennes et hebdomadaires sont celles du fuseau `tz` (celui de l'appareil).
pub fn compute_next_run<Tz: TimeZone>(a: &Automation, from: DateTime<Utc>, tz: &Tz) -> Option<DateTime<Utc>> {
    let start = parse_iso(&a.schedule.at)?;
    match a.schedule.kind {
        ScheduleKind::Once => (start > from).then_some(start),
        ScheduleKind::Interval => {
            if start > from {
                return Some(start);
            }
            let step = Duration::minutes(a.schedule.every_minutes.unwrap_or(60).max(MIN_INTERVAL_MINUTES) as i64);
            let n = (from - start).num_milliseconds() / step.num_milliseconds() + 1;
            Some(start + step * n as i32)
        }
        ScheduleKind::Daily | ScheduleKind::Weekly => {
            let local_start = start.with_timezone(tz);
            let time = NaiveTime::from_hms_opt(local_start.hour(), local_start.minute(), 0)?;
            let days: Vec<u8> = match (a.schedule.kind, &a.schedule.weekdays) {
                (ScheduleKind::Weekly, Some(w)) if !w.is_empty() => w.clone(),
                (ScheduleKind::Weekly, _) => vec![local_start.weekday().num_days_from_sunday() as u8],
                _ => (0..7).collect(),
            };
            let today = from.with_timezone(tz).date_naive();
            (0..8).find_map(|i| {
                let date = today + Duration::days(i);
                let at = local_at(tz, date, time)?;
                let ok = at > from && at >= start - Duration::seconds(60) && days.contains(&(date.weekday().num_days_from_sunday() as u8));
                ok.then_some(at)
            })
        }
    }
}

pub fn is_due(a: &Automation, now: DateTime<Utc>) -> bool {
    a.enabled && a.next_run.as_deref().and_then(parse_iso).is_some_and(|t| t <= now)
}

/// Cet appareil doit-il lancer cette automatisation échue ?
/// `me` : cet appareil ; `linked` : les appareils liés au même compte.
pub fn should_run(a: &Automation, now: DateTime<Utc>, me: &str, linked: &[String]) -> bool {
    if !is_due(a, now) {
        return false;
    }
    let late = a.next_run.as_deref().and_then(parse_iso).is_some_and(|t| (now - t).num_milliseconds() > TAKEOVER_GRACE_MS);
    match a.device.as_deref() {
        Some(d) if d == me => true,
        // Exécutant lié : on le laisse faire, sauf s'il a manifestement manqué l'heure.
        Some(d) if linked.iter().any(|l| l == d) => late,
        // Exécutant inconnu ou plus lié : cet appareil reprend.
        Some(_) => true,
        // Aucun exécutant (ancienne app) : un seul appareil élu, le même sur chacun.
        None => linked.iter().all(|l| me < l.as_str()) || late,
    }
}

/// Applique le résultat d'une exécution à l'automatisation `id` de la liste actuelle.
/// Renvoie false si elle a été supprimée entre-temps (le résultat est alors ignoré).
pub fn apply_run<Tz: TimeZone>(list: &mut [Automation], id: &str, me: &str, result: String, ran_at: DateTime<Utc>, tz: &Tz) -> bool {
    let Some(a) = list.iter_mut().find(|a| a.id == id) else { return false };
    a.device = Some(me.to_string());
    a.last_result = Some(result);
    a.last_run = Some(iso(ran_at));
    a.runs += 1;
    a.next_run = compute_next_run(a, ran_at, tz).map(iso);
    if a.next_run.is_none() && a.schedule.kind == ScheduleKind::Once {
        a.enabled = false;
    }
    true
}

/* ---------- Variables des messages ---------- */

/// Formats des variables, fournis par l'interface selon la langue de l'app.
#[derive(Debug, Clone)]
pub struct VarFormat {
    /// Noms des jours, dimanche en premier.
    pub weekdays: [String; 7],
    /// Format strftime de `{date}` (ex. `%d/%m/%Y`).
    pub date: String,
    /// Format strftime de `{heure}` (ex. `%H:%M`).
    pub time: String,
}

impl VarFormat {
    /// Jours et formats de date dans la langue de l'app (`system` ou inconnue : anglais).
    pub fn for_language(lang: &str) -> Self {
        let (w, date, time): ([&str; 7], &str, &str) = match lang {
            "fr" => return Self::french(),
            "es" => (["domingo", "lunes", "martes", "miércoles", "jueves", "viernes", "sábado"], "%d/%m/%Y", "%H:%M"),
            "de" => (["Sonntag", "Montag", "Dienstag", "Mittwoch", "Donnerstag", "Freitag", "Samstag"], "%d.%m.%Y", "%H:%M"),
            "it" => (["domenica", "lunedì", "martedì", "mercoledì", "giovedì", "venerdì", "sabato"], "%d/%m/%Y", "%H:%M"),
            "pt" => (["domingo", "segunda-feira", "terça-feira", "quarta-feira", "quinta-feira", "sexta-feira", "sábado"], "%d/%m/%Y", "%H:%M"),
            "nl" => (["zondag", "maandag", "dinsdag", "woensdag", "donderdag", "vrijdag", "zaterdag"], "%d-%m-%Y", "%H:%M"),
            "pl" => (["niedziela", "poniedziałek", "wtorek", "środa", "czwartek", "piątek", "sobota"], "%d.%m.%Y", "%H:%M"),
            "ru" => (["воскресенье", "понедельник", "вторник", "среда", "четверг", "пятница", "суббота"], "%d.%m.%Y", "%H:%M"),
            "ja" => (["日曜日", "月曜日", "火曜日", "水曜日", "木曜日", "金曜日", "土曜日"], "%Y/%m/%d", "%H:%M"),
            _ => (["Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday"], "%m/%d/%Y", "%H:%M"),
        };
        Self { weekdays: w.map(String::from), date: date.into(), time: time.into() }
    }

    pub fn french() -> Self {
        let w = ["dimanche", "lundi", "mardi", "mercredi", "jeudi", "vendredi", "samedi"];
        Self { weekdays: w.map(String::from), date: "%d/%m/%Y".into(), time: "%H:%M".into() }
    }
}

/// Remplace `{date}`, `{heure}`, `{jour}`, `{compteur}` et `{timestamp}`.
pub fn apply_vars<Tz: TimeZone>(text: &str, runs: u32, now: &DateTime<Tz>, fmt: &VarFormat) -> String
where
    Tz::Offset: std::fmt::Display,
{
    if !text.contains('{') {
        return text.to_string();
    }
    text.replace("{date}", &now.format(&fmt.date).to_string())
        .replace("{heure}", &now.format(&fmt.time).to_string())
        .replace("{jour}", &fmt.weekdays[now.weekday().num_days_from_sunday() as usize])
        .replace("{compteur}", &(runs + 1).to_string())
        .replace("{timestamp}", &format!("<t:{}:F>", now.timestamp()))
}

/// Message prêt à l'envoi : variables remplacées, toujours un nouveau message (jamais une modification).
/// Contrairement à l'ancienne app, les fichiers joints sont gardés : le cœur y a accès même en arrière-plan.
pub fn with_vars<Tz: TimeZone>(m: &DraftMessage, runs: u32, now: &DateTime<Tz>, fmt: &VarFormat) -> DraftMessage
where
    Tz::Offset: std::fmt::Display,
{
    let v = |s: &str| apply_vars(s, runs, now, fmt);
    let mut out = m.clone();
    out.reference.clear();
    out.content = v(&m.content);
    out.thread_name = v(&m.thread_name);
    let now_iso = iso(now.with_timezone(&Utc));
    for e in &mut out.embeds {
        e.title = v(&e.title);
        e.description = v(&e.description);
        e.footer.text = v(&e.footer.text);
        e.author.name = v(&e.author.name);
        for f in &mut e.fields {
            f.name = v(&f.name);
            f.value = v(&f.value);
        }
        if e.timestamp.is_some() {
            e.timestamp = Some(now_iso.clone());
        }
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::model::Schedule;
    use chrono_tz::Europe::Paris;

    fn auto(kind: ScheduleKind, at: &str) -> Automation {
        Automation { id: "a".into(), enabled: true, schedule: Schedule { kind, at: at.into(), ..Default::default() }, ..Default::default() }
    }

    fn t(s: &str) -> DateTime<Utc> {
        parse_iso(s).unwrap()
    }

    #[test]
    fn once_and_interval() {
        let a = auto(ScheduleKind::Once, "2026-11-28T10:00:00.000Z");
        assert_eq!(compute_next_run(&a, t("2026-11-28T09:00:00Z"), &Paris), Some(t("2026-11-28T10:00:00Z")));
        assert_eq!(compute_next_run(&a, t("2026-11-28T10:00:00Z"), &Paris), None);

        let mut i = auto(ScheduleKind::Interval, "2026-11-28T10:00:00.000Z");
        i.schedule.every_minutes = Some(5); // ramené à 15 minutes
        assert_eq!(compute_next_run(&i, t("2026-11-28T10:20:00Z"), &Paris), Some(t("2026-11-28T10:30:00Z")));
        assert_eq!(compute_next_run(&i, t("2026-11-28T10:30:00Z"), &Paris), Some(t("2026-11-28T10:45:00Z")));
    }

    #[test]
    fn daily_and_weekly_use_local_time() {
        // 08:30 à Paris = 07:30 UTC en hiver, 06:30 UTC en été.
        let d = auto(ScheduleKind::Daily, "2026-03-20T07:30:00.000Z");
        assert_eq!(compute_next_run(&d, t("2026-03-20T08:00:00Z"), &Paris), Some(t("2026-03-21T07:30:00Z")));
        assert_eq!(compute_next_run(&d, t("2026-03-29T12:00:00Z"), &Paris), Some(t("2026-03-30T06:30:00Z")));

        // Hebdomadaire, lundi et vendredi ; le 2026-11-28 est un samedi.
        let mut w = auto(ScheduleKind::Weekly, "2026-11-02T17:00:00.000Z");
        w.schedule.weekdays = Some(vec![1, 5]);
        assert_eq!(compute_next_run(&w, t("2026-11-28T12:00:00Z"), &Paris), Some(t("2026-11-30T17:00:00Z")));
        assert_eq!(compute_next_run(&w, t("2026-11-30T17:00:00Z"), &Paris), Some(t("2026-12-04T17:00:00Z")));
    }

    #[test]
    fn only_one_linked_device_runs() {
        let now = t("2026-11-28T10:01:00Z");
        let mut a = auto(ScheduleKind::Once, "2026-11-28T10:00:00.000Z");
        a.next_run = Some("2026-11-28T10:00:00.000Z".into());
        let (pc, phone) = ("aaa".to_string(), "bbb".to_string());

        // Aucun exécutant : le même appareil est élu des deux côtés.
        assert!(should_run(&a, now, &pc, std::slice::from_ref(&phone)));
        assert!(!should_run(&a, now, &phone, std::slice::from_ref(&pc)));

        // Exécutant lié : les autres attendent… sauf s'il a manqué l'heure depuis longtemps.
        a.device = Some(phone.clone());
        assert!(!should_run(&a, now, &pc, std::slice::from_ref(&phone)));
        assert!(should_run(&a, t("2026-11-28T10:20:00Z"), &pc, std::slice::from_ref(&phone)));

        // Exécutant qui n'est plus lié : reprise immédiate.
        assert!(should_run(&a, now, &pc, &[]));
        a.enabled = false;
        assert!(!should_run(&a, now, &pc, &[]));
    }

    #[test]
    fn run_result_is_applied_on_the_latest_list() {
        let mut a = auto(ScheduleKind::Once, "2026-11-28T10:00:00.000Z");
        a.next_run = Some(a.schedule.at.clone());
        // Pendant l'envoi, l'utilisateur a renommé l'automatisation et en a ajouté une autre.
        let mut latest = vec![Automation { name: "Renommée".into(), ..a.clone() }, Automation { id: "b".into(), ..Default::default() }];
        assert!(apply_run(&mut latest, "a", "pc", "1 message(s) envoyé(s)".into(), t("2026-11-28T10:00:05Z"), &Paris));
        assert_eq!(latest[0].name, "Renommée");
        assert_eq!(latest[0].runs, 1);
        assert_eq!(latest[0].device.as_deref(), Some("pc"));
        assert!(!latest[0].enabled, "une exécution unique se désactive");
        assert_eq!(latest.len(), 2);
        assert!(!apply_run(&mut latest, "supprimée", "pc", String::new(), t("2026-11-28T10:00:05Z"), &Paris));
    }

    #[test]
    fn variables() {
        let now = Paris.with_ymd_and_hms(2026, 11, 28, 9, 5, 0).unwrap();
        let s = apply_vars("{jour} {date} à {heure}, n°{compteur} {timestamp}", 2, &now, &VarFormat::french());
        assert_eq!(s, format!("samedi 28/11/2026 à 09:05, n°3 <t:{}:F>", now.timestamp()));
        assert_eq!(iso(t("2026-11-28T10:00:00Z")), "2026-11-28T10:00:00.000Z");
    }
}
