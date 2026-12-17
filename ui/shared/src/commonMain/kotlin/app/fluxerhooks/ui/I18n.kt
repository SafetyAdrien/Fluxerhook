package app.fluxerhooks.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/*
 * Traductions, comme l'ancienne app (src/i18n) : les textes français servent de clés, un texte
 * absent du dictionnaire reste en français. Les widgets de base traduisent leurs libellés, ce qui
 * couvre l'essentiel de l'interface ; les autres textes passent par `tr`.
 */

/** Langues proposées : code, nom natif, drapeau. */
val LANGUAGES = listOf(
    "fr" to ("Français" to "🇫🇷"), "en" to ("English" to "🇬🇧"), "es" to ("Español" to "🇪🇸"), "de" to ("Deutsch" to "🇩🇪"),
    "it" to ("Italiano" to "🇮🇹"), "pt" to ("Português (Brasil)" to "🇧🇷"), "nl" to ("Nederlands" to "🇳🇱"), "pl" to ("Polski" to "🇵🇱"),
    "ru" to ("Русский" to "🇷🇺"), "ja" to ("日本語" to "🇯🇵"),
)

/** Langue de l'appareil, si elle est proposée (sinon l'anglais). */
expect fun systemLanguage(): String

object I18n {
    /** Langue active (état observé : changer de langue redessine l'interface). */
    var lang by mutableStateOf("fr")
        private set
    private var dict: Map<String, String> = emptyMap()

    /** Apostrophes typographiques et droites confondues (l'ancienne app utilisait ’). */
    private fun norm(s: String) = s.replace('’', '\'')

    fun setLanguage(code: String) {
        val resolved = if (code == "system" || code.isBlank()) systemLanguage() else code
        if (resolved == lang && dict.isNotEmpty()) return
        dict = if (resolved == "fr") emptyMap() else runCatching {
            (Lenient.parseToJsonElement(Native.text?.i18nDictionary(resolved) ?: "{}") as JsonObject)
                .mapNotNull { (k, v) -> (v as? JsonPrimitive)?.content?.let { norm(k) to it } }.toMap()
        }.getOrDefault(emptyMap())
        lang = resolved
    }

    /** Langue des réglages de l'app (JSON des paramètres) : services lancés sans l'interface. */
    fun useSettings(settingsJson: String) {
        val code = runCatching { (Lenient.parseToJsonElement(settingsJson) as JsonObject)["language"] as? JsonPrimitive }.getOrNull()?.content
        setLanguage(code ?: "en")
    }

    fun translate(s: String): String {
        if (lang == "fr" || s.isEmpty()) return s
        return dict[s] ?: dict[norm(s)] ?: s
    }
}

/** Traduit un texte français ; `{nom}` est remplacé par la valeur donnée (`"nom" to 3`). */
fun tr(s: String, vararg vars: Pair<String, Any?>): String {
    @Suppress("UNUSED_VARIABLE") val observe = I18n.lang
    var out = I18n.translate(s)
    for ((k, v) in vars) out = out.replace("{$k}", v.toString())
    return out
}
