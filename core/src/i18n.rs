//! Traductions de l'interface : les dictionnaires de l'ancienne app (`src/i18n/*.ts`), complétés.
//! Les textes français servent de clés ; un texte absent reste en français.

/// Langues proposées : code, nom natif, nom anglais, drapeau.
pub const LANGUAGES: [(&str, &str, &str, &str); 10] = [
    ("fr", "Français", "French", "🇫🇷"),
    ("en", "English", "English", "🇬🇧"),
    ("es", "Español", "Spanish", "🇪🇸"),
    ("de", "Deutsch", "German", "🇩🇪"),
    ("it", "Italiano", "Italian", "🇮🇹"),
    ("pt", "Português (Brasil)", "Portuguese", "🇧🇷"),
    ("nl", "Nederlands", "Dutch", "🇳🇱"),
    ("pl", "Polski", "Polish", "🇵🇱"),
    ("ru", "Русский", "Russian", "🇷🇺"),
    ("ja", "日本語", "Japanese", "🇯🇵"),
];

/// Dictionnaire JSON d'une langue (`{}` pour le français ou une langue inconnue).
pub fn dictionary(lang: &str) -> &'static str {
    match lang {
        "en" => include_str!("../i18n/en.json"),
        "es" => include_str!("../i18n/es.json"),
        "de" => include_str!("../i18n/de.json"),
        "it" => include_str!("../i18n/it.json"),
        "pt" => include_str!("../i18n/pt.json"),
        "nl" => include_str!("../i18n/nl.json"),
        "pl" => include_str!("../i18n/pl.json"),
        "ru" => include_str!("../i18n/ru.json"),
        "ja" => include_str!("../i18n/ja.json"),
        _ => "{}",
    }
}

#[cfg(test)]
mod tests {
    /// Chaque note de version (titre et changements) doit être traduite dans toutes les langues :
    /// elles s'affichent dans l'app (Nouveautés, À propos).
    #[test]
    fn every_changelog_entry_is_translated() {
        let cl: serde_json::Value = serde_json::from_str(include_str!("../data/changelog.json")).unwrap();
        let norm = |s: &str| s.replace('’', "'");
        for (code, ..) in super::LANGUAGES.iter().skip(1) {
            let d: serde_json::Map<String, serde_json::Value> = serde_json::from_str(super::dictionary(code)).unwrap();
            let keys: std::collections::HashSet<String> = d.keys().map(|k| norm(k)).collect();
            for v in cl["versions"].as_array().unwrap() {
                let mut texts: Vec<&str> = v["changes"].as_array().unwrap().iter().filter_map(|c| c["text"].as_str()).collect();
                if let Some(t) = v["title"].as_str().filter(|t| !t.is_empty()) {
                    texts.push(t);
                }
                for t in texts {
                    assert!(keys.contains(&norm(t)), "{code} : note de version {} non traduite : {t}", v["version"]);
                }
            }
        }
    }

    #[test]
    fn dictionaries_are_valid_json_with_same_keys() {
        let en: serde_json::Map<String, serde_json::Value> = serde_json::from_str(super::dictionary("en")).unwrap();
        for (code, ..) in super::LANGUAGES.iter().skip(1) {
            let d: serde_json::Map<String, serde_json::Value> = serde_json::from_str(super::dictionary(code)).unwrap();
            let missing: Vec<&String> = en.keys().filter(|k| !d.contains_key(*k)).collect();
            assert!(missing.is_empty(), "{code} : {} texte(s) manquant(s), ex. {:?}", missing.len(), missing.first());
        }
    }
}
