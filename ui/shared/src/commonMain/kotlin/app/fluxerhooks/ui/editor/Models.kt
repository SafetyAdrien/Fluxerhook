package app.fluxerhooks.ui.editor

import kotlin.random.Random
import kotlin.time.Clock
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement

/*
 * Modèles de l'éditeur, au même JSON que le cœur et l'ancienne app (brouillon `fluxerhooks:editor:v1`).
 * Les parties que l'éditeur ne modifie pas encore (fichiers joints, infos des webhooks…) sont gardées
 * telles quelles (JsonElement).
 */

val EditorJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    explicitNulls = false
}

private var counter = 0

/** Identifiant court, même forme que dans le cœur : horodatage, compteur, aléatoire (base 36). */
fun newId(): String {
    val t = Clock.System.now().toEpochMilliseconds().toString(36)
    val c = (counter++).toString(36)
    val r = (0 until 4).map { "0123456789abcdefghijklmnopqrstuvwxyz"[Random.nextInt(36)] }.joinToString("")
    return t + c + r
}

@Serializable
data class EmbedField(
    val id: String = newId(),
    val name: String = "",
    val value: String = "",
    val inline: Boolean = false,
)

@Serializable
data class EmbedAuthor(val name: String = "", val url: String = "", @SerialName("icon_url") val iconUrl: String = "")

@Serializable
data class EmbedMedia(val url: String = "")

@Serializable
data class EmbedFooter(val text: String = "", @SerialName("icon_url") val iconUrl: String = "")

@Serializable
data class Embed(
    val id: String = newId(),
    val title: String = "",
    val url: String = "",
    val description: String = "",
    val color: Long? = null,
    val timestamp: String? = null,
    val author: EmbedAuthor = EmbedAuthor(),
    val thumbnail: EmbedMedia = EmbedMedia(),
    val image: EmbedMedia = EmbedMedia(),
    val footer: EmbedFooter = EmbedFooter(),
    val fields: List<EmbedField> = emptyList(),
)

@Serializable
data class LastSent(val messageId: String = "", val channelId: String = "", val at: String = "")

@Serializable
data class DraftMessage(
    val id: String = newId(),
    val collapsed: Boolean = true,
    val content: String = "",
    val username: String = "",
    @SerialName("avatar_url") val avatarUrl: String = "",
    val embeds: List<Embed> = emptyList(),
    val attachments: List<JsonElement> = emptyList(),
    val suppressEmbeds: Boolean = false,
    val suppressNotifications: Boolean = false,
    val mentions: String = "none",
    val threadMode: String = "channel",
    @SerialName("thread_id") val threadId: String = "",
    @SerialName("thread_name") val threadName: String = "",
    @SerialName("applied_tags") val appliedTags: List<String> = emptyList(),
    /** Fil public à ouvrir sous le message après l'envoi (avec le bot). */
    @SerialName("_thread") val newThread: NewThread? = null,
    val reference: String = "",
    @SerialName("reply_to") val replyTo: String = "",
    val lastSent: LastSent? = null,
    /** Composants (format de l'API) : rangées de boutons et menus, ou arbre Components V2. */
    val components: List<JsonElement> = emptyList(),
    /** Message Components V2 : ses composants remplacent le contenu et les embeds. */
    val componentsV2: Boolean = false,
    /** Sondage natif de Fluxer (JSON de l'API, lu par [pollData]). */
    val poll: JsonElement? = null,
)

/** Fil à créer sous le message envoyé : nom, archivage après inactivité (minutes). */
@Serializable
data class NewThread(
    val name: String = "",
    @SerialName("auto_archive_duration") val autoArchiveDuration: Long = 1440,
)

@Serializable
data class WebhookTarget(
    val id: String = newId(),
    val url: String = "",
    val enabled: Boolean = true,
    val info: JsonElement? = null,
    val error: String? = null,
)

@Serializable
data class EditorState(
    val targets: List<WebhookTarget> = listOf(WebhookTarget()),
    val messages: List<DraftMessage> = listOf(DraftMessage(collapsed = false)),
)

/** Limites de Fluxer (longueurs en unités UTF-16, comme le cœur). */
object Limits {
    const val CONTENT = 4000
    const val USERNAME = 80
    const val EMBEDS = 10
    const val TITLE = 256
    const val DESCRIPTION = 4096
    const val FIELDS = 25
    const val FIELD_NAME = 256
    const val FIELD_VALUE = 1024
    const val FOOTER = 2048
    const val AUTHOR = 256
    const val THREAD_NAME = 100
}

private val webhookRe = Regex("""webhooks/(\d{5,25})/([A-Za-z0-9_\-]{10,})""")
private val botRe = Regex("""^bot:(\d{5,25})$""")

/** Adresse d'un webhook de Fluxer (`…/webhooks/<id>/<token>`). */
fun isWebhookUrl(url: String) = webhookRe.containsMatchIn(url.trim())

/** Webhook valide ou salon du bot (même règle que le cœur). */
fun isSendableUrl(url: String) = webhookRe.containsMatchIn(url.trim()) || botRe.matches(url.trim())

fun colorToHex(c: Long?): String = c?.let { "#" + it.toString(16).padStart(6, '0').uppercase() } ?: ""

fun hexToColor(hex: String): Long? {
    val h = hex.trim().removePrefix("#")
    return when {
        h.length == 3 && h.all { it.isLetterOrDigit() } -> h.map { "$it$it" }.joinToString("").toLongOrNull(16)
        h.length == 6 -> h.toLongOrNull(16)
        else -> null
    }
}
