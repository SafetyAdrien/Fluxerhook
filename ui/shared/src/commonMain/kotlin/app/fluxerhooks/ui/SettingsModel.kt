package app.fluxerhooks.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * Paramètres de l'app (même JSON que l'ancienne FluxerHooks, gardé et corrigé par le cœur Rust).
 * L'interface lit l'objet complet et n'envoie que les clés modifiées.
 */
class SettingsModel(private val core: CoreApi) {
    var json by mutableStateOf(read(core.settingsJson()))
        private set

    private fun read(text: String): JsonObject =
        runCatching { Lenient.parseToJsonElement(text) as JsonObject }.getOrDefault(EmptyObj)

    private fun adopt(op: () -> String) {
        runCatching(op).onSuccess { json = read(it) }
    }

    /** Modifie quelques clés (`patch("theme" to JsonPrimitive("light"))`). */
    fun patch(vararg values: Pair<String, JsonElement>) = adopt { core.patchSettings(JsonObject(values.toMap()).toString()) }

    fun str(key: String, default: String = "") = json.str(key) ?: default
    fun bool(key: String, default: Boolean = false) = json.bool(key) ?: default
    fun num(key: String, default: Double) = (json[key] as? JsonPrimitive)?.content?.toDoubleOrNull() ?: default

    private fun colors(key: String) = (json[key] as? kotlinx.serialization.json.JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.longOrNull }

    /** Couleurs ARGB. */
    val favoriteColors: List<Long> get() = colors("favoriteColors")
    val recentColors: List<Long> get() = colors("recentColors")

    fun pushRecentColor(argb: Long) = adopt { core.pushRecentColor(argb) }
    fun toggleFavoriteColor(argb: Long) = adopt { core.toggleFavoriteColor(argb) }

    /** Favoris dans un ordre choisi (bureau : remplacer, déplacer, retirer depuis le clic droit). */
    fun setFavoriteColors(list: List<Long>) =
        patch("favoriteColors" to kotlinx.serialization.json.JsonArray(list.distinct().map { JsonPrimitive(it and 0xFFFFFFFFL) }))
}

/** Paramètres, pour les widgets au fond de l'arbre (couleurs favorites…). */
val LocalSettings = staticCompositionLocalOf<SettingsModel?> { null }

/** Petit message en bas de l'écran. */
val LocalToast = staticCompositionLocalOf<(String) -> Unit> { {} }
