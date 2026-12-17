package app.fluxerhooks.ui

import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

/*
 * Fonctions du cœur Rust utilisées directement par l'affichage (markdown), et petits outils JSON
 * (repris de DiscoAppHooks, Json.kt).
 */

/** Plage mise en forme d'un texte source (positions UTF-16). */
data class MdSpanInfo(val start: Int, val end: Int, val kind: String)

/** Emplacement d'un texte : fixe la syntaxe permise, comme dans Fluxer. */
enum class MdPlace {
    /** Contenu d'un message (émojis seuls en grand). */
    CONTENT,
    /** Titre d'embed, nom de champ, auteur, pied de page : en ligne seulement. */
    INLINE,
    /** Description d'embed, valeur de champ : tout sauf les tableaux. */
    DESCRIPTION,
    /** Comme le contenu, sans grands émojis. */
    STANDARD,
}

/** Markdown de Fluxer, analysé par le cœur Rust (analyseur de Fluxer). */
interface NativeText {
    /** Arbre JSON des nœuds de Fluxer, et « jumbo » (émojis seuls en grand). */
    fun parseMarkdown(text: String, place: MdPlace): Pair<String, Boolean>
    fun highlightMarkdown(text: String, title: Boolean): List<MdSpanInfo>
    /** Émojis standard de Fluxer, par catégorie. */
    fun emojiCatalog(): List<EmojiCategoryInfo>
    fun searchEmojis(query: String, limit: Int): List<EmojiInfo>
    /** Dictionnaire de traduction (JSON : texte français → texte traduit). */
    fun i18nDictionary(lang: String): String
}

/** Émoji standard : caractères, premier nom, fichier Twemoji. */
data class EmojiInfo(val surrogates: String, val name: String, val codepoints: String)
data class EmojiCategoryInfo(val id: String, val name: String, val emojis: List<EmojiInfo>)

/** Une couleur sous toutes ses notations (ARGB). */
data class ColorInfo(
    val argb: Long,
    val hex: String,
    val red: Int,
    val green: Int,
    val blue: Int,
    val alpha: Int,
    val hslH: Float,
    val hslS: Float,
    val hslL: Float,
    val hsbH: Float,
    val hsbS: Float,
    val hsbB: Float,
    val cssRgb: String,
    val cssHsl: String,
    /** Entier du champ `color` des embeds. */
    val intValue: Long,
    val cssName: String?,
)

/** Conversions de couleurs (cœur Rust). */
interface NativeColors {
    /** `#hex`, `rgb()`, `hsl()`, `hsb()`, nom CSS, entier… ; null si illisible. */
    fun parse(text: String): Long?
    fun describe(argb: Long): ColorInfo
    fun hsb(h: Float, s: Float, b: Float, alpha: Int): Long
    fun hsl(h: Float, s: Float, l: Float, alpha: Int): Long
}

/** Version, journal des modifications et saisons (cœur Rust, sans état). */
interface NativeApp {
    /** Journal embarqué, version la plus récente en tête. */
    fun changelog(): List<ChangelogEntry>
    fun versionIsNewer(candidate: String, current: String): Boolean
    /** Thème saisonnier d'une date locale (mois 1 à 12) : `winter` du 1er décembre au 15 janvier. */
    fun seasonalTheme(month: Int, day: Int): String?
    /** Remplace l'AppImage en cours d'exécution par celui téléchargé (même chemin). */
    fun installAppImage(downloadedPath: String, appImagePath: String)
    /** Modèle JSON d'un nouveau composant (`button`, `container`…) ; null : type inconnu. */
    fun componentTemplate(kind: String): String?
    /** Nombre de composants d'une liste JSON (limite des 40 de Components V2). */
    fun countComponents(componentsJson: String): Int
}

/** Fourni par la plateforme au démarrage (voir RustCore). */
object Native {
    var text: NativeText? = null
    var colors: NativeColors? = null
    var app: NativeApp? = null
}

/** Serveur de médias de l'instance (émojis, avatars). */
val LocalMediaHost = staticCompositionLocalOf { "https://fluxerusercontent.com" }

/** Fichiers statiques de l'instance (émojis Twemoji : `{hôte}/emoji/{codepoints}.svg?v=2`). */
val LocalStaticHost = staticCompositionLocalOf { "https://fluxerstatic.com" }

/** Données du serveur (avec un bot ou un compte) : vrais noms des mentions. */
data class GuildInfo(
    val id: String = "",
    val roles: List<NamedItem> = emptyList(),
    val members: List<NamedItem> = emptyList(),
    val channels: List<NamedItem> = emptyList(),
    val emojis: List<NamedItem> = emptyList(),
)

/** Rôle (couleur), salon (type, catégorie parente, tags de forum), membre ou émoji (animé) du serveur. */
data class NamedItem(
    val id: String,
    val name: String,
    val color: Long = 0,
    val kind: Int = 0,
    val parentId: String? = null,
    val animated: Boolean = false,
    val position: Long = 0,
    val tags: List<ForumTag> = emptyList(),
) {
    /** Salon forum ou média : un message y crée un post. */
    val isForum get() = kind == 15 || kind == 16
}

/** Tag d'un salon forum / média (`available_tags`) : nom et émoji. */
data class ForumTag(val id: String, val name: String, val emojiId: String? = null, val emojiName: String? = null)

/** Lit les tags d'un salon forum (JSON de l'API). */
fun parseForumTags(o: JsonObject?): List<ForumTag> = o?.arr("available_tags").orEmpty().map {
    ForumTag(it.str("id").orEmpty(), it.str("name").orEmpty(), it.str("emoji_id"), it.str("emoji_name"))
}

/** Lit le JSON du serveur renvoyé par le cœur (`editor_guild`). */
fun parseGuild(json: String): GuildInfo {
    val o = Lenient.parseToJsonElement(json) as JsonObject
    return GuildInfo(
        id = o.str("id").orEmpty(),
        roles = o.arr("roles").map { NamedItem(it.str("id").orEmpty(), it.str("name").orEmpty(), it.long("color") ?: 0, position = it.long("position") ?: 0) }
            .filter { it.name != "@everyone" }.sortedByDescending { it.position },
        channels = o.arr("channels").map {
            NamedItem(
                it.str("id").orEmpty(), it.str("name").orEmpty(), kind = it.int("type") ?: 0, parentId = it.str("parent_id"),
                position = it.long("position") ?: 0, tags = parseForumTags(it),
            )
        }.sortedBy { it.position },
        emojis = o.arr("emojis").map { NamedItem(it.str("id").orEmpty(), it.str("name").orEmpty(), animated = it.bool("animated") == true) },
    )
}

val LocalGuild = staticCompositionLocalOf<GuildInfo?> { null }

val Lenient = Json { ignoreUnknownKeys = true; isLenient = true }

fun JsonObject.str(k: String): String? = (this[k] as? JsonPrimitive)?.takeIf { it.isString }?.content
fun JsonObject.bool(k: String): Boolean? = (this[k] as? JsonPrimitive)?.booleanOrNull
fun JsonObject.long(k: String): Long? = (this[k] as? JsonPrimitive)?.longOrNull
fun JsonObject.int(k: String): Int? = (this[k] as? JsonPrimitive)?.intOrNull
fun JsonObject.child(k: String): JsonObject? = this[k] as? JsonObject
fun JsonObject.has(k: String): Boolean = containsKey(k)
val EmptyObj = JsonObject(emptyMap())
fun JsonObject.arr(k: String): List<JsonObject> = (this[k] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()

/** Petit cache LRU (les analyses markdown sont réutilisées entre recompositions). */
class Lru<K, V>(private val max: Int) {
    private val map = LinkedHashMap<K, V>()
    fun get(k: K): V? = map.remove(k)?.also { map[k] = it }
    fun put(k: K, v: V) {
        map.remove(k)
        map[k] = v
        if (map.size > max) map.remove(map.keys.first())
    }
}

/** Horodatage `<t:…:style>` de Fluxer, dans la langue et le fuseau de l'appareil. */
expect fun formatFluxerTimestamp(seconds: Long, style: String): String

/** « Aujourd'hui à 14:05 », « Hier à … », ou la date : heure des messages de l'aperçu. */
expect fun previewTimeLabel(ms: Long): String

/** Flou des images masquées (spoiler) : Android 12+ et bureau. */
expect val supportsBlur: Boolean

fun nowMs(): Long = kotlin.time.Clock.System.now().toEpochMilliseconds()

/** Taille lisible d'un fichier. */
fun humanSize(bytes: Long): String {
    fun dec(v: Double, digits: Int): String {
        val f = if (digits == 2) 100.0 else 10.0
        val r = kotlin.math.round(v * f) / f
        return r.toString().replace('.', ',')
    }
    return when {
        bytes >= 1 shl 20 -> tr("{0} Mo", "0" to dec(bytes / 1048576.0, 2))
        bytes >= 1 shl 10 -> tr("{0} Ko", "0" to dec(bytes / 1024.0, 1))
        else -> tr("{0} octets", "0" to bytes)
    }
}

/** Date et heure locales d'un instant : année, mois (0 à 11), jour, heure, minute. */
expect fun localDateParts(ms: Long): IntArray

/** Instant d'une date et heure locales (mois de 0 à 11). */
expect fun localMillis(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long

/** Minuit UTC d'un jour (le calendrier de Material travaille ainsi), et l'inverse. */
expect fun utcDayMillis(year: Int, month: Int, day: Int): Long
expect fun utcDayParts(ms: Long): IntArray

/** Horloge sur 24 h selon la langue de l'appareil. */
expect fun is24HourClock(): Boolean

/** Fichier choisi par l'utilisateur, copié dans un emplacement lisible par le cœur. */
data class PickedFile(val path: String, val name: String, val mime: String)

/**
 * Sélecteur de fichiers du système (plusieurs à la fois). Rend la fonction qui l'ouvre, avec un
 * filtre de type (`image/*`, `*/*`…).
 */
@androidx.compose.runtime.Composable
expect fun rememberFilePicker(onPicked: (List<PickedFile>) -> Unit): (mimeFilter: String) -> Unit

/** Nom d'un modèle : traduit pour les modèles intégrés (écrits en français par le cœur), tel quel sinon. */
fun templateName(t: JsonObject): String = t.str("name").orEmpty().let { if (t.bool("builtin") == true) tr(it) else it }

/** Description d'un modèle (traduite pour les modèles intégrés). */
fun templateDescription(t: JsonObject): String? = t.str("description")?.let { if (t.bool("builtin") == true) tr(it) else it }
