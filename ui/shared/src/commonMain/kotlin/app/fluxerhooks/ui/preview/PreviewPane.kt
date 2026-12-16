@file:OptIn(ExperimentalLayoutApi::class)

// Porté de DiscoAppHooks (ui/Preview.kt) : aperçu des messages, à l'apparence de Fluxer.
// Retirés : sondages, boutons, menus et composants V2 (absents de Fluxer).

package app.fluxerhooks.ui.preview

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import app.fluxerhooks.ui.theme.headerSecondaryBg
import app.fluxerhooks.ui.theme.brandLight
import app.fluxerhooks.ui.theme.chat
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.fluxerhooks.ui.*
import app.fluxerhooks.ui.theme.Dc
import app.fluxerhooks.ui.theme.Shapes
import app.fluxerhooks.ui.theme.LocalPreviewScale
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import coil3.compose.rememberAsyncImagePainter
import kotlinx.serialization.json.JsonObject

/** Résout `attachment://nom` avec les fichiers du message (chemin local). */
class MediaResolver(private val data: JsonObject) {
    private val local = data.arr("attachments")
    private fun matches(f: JsonObject, name: String) = f.str("name").let { it == name || "SPOILER_$it" == name }

    fun model(url: String?): Any? {
        if (url.isNullOrBlank()) return null
        if (!url.startsWith("attachment://")) return url
        val name = url.removePrefix("attachment://")
        return local.firstOrNull { matches(it, name) }?.str("uri")
    }

    fun file(url: String?): JsonObject? {
        val name = url?.removePrefix("attachment://") ?: return null
        return local.firstOrNull { matches(it, name) }
    }
}

/** Texte non vide d'un champ (le brouillon garde les champs vides). */
private fun JsonObject.s(k: String): String? = str(k)?.takeIf { it.isNotBlank() }

/** Affichage des messages (paramètre de l'app). */
enum class MessageDisplay { COZY, COMPACT }

/**
 * Nom et avatar affichés quand le message n'en précise pas (profil du webhook ou du bot) ; sans
 * avatar, celui par défaut de Fluxer ([defaultAvatar]). [fixed] : un bot publie toujours avec son
 * propre profil (le nom et l'avatar du message sont ignorés).
 */
data class PreviewProfile(val name: String, val avatarUrl: String?, val defaultAvatar: Int = 0, val fixed: Boolean = false)

/** Les messages partent dans un salon forum / média (en-tête de post au-dessus du message). */
val LocalIsForum = staticCompositionLocalOf { false }

/** Tags du forum de destination (ceux du post sont affichés sous son titre). */
val LocalForumTags = staticCompositionLocalOf<List<app.fluxerhooks.ui.ForumTag>> { emptyList() }

/** Full-screen image viewer state shared by the preview. */
val LocalOpenImage = staticCompositionLocalOf<(Any?) -> Unit> { {} }

@Composable
fun PreviewPane(
    messages: List<JsonObject>,
    modifier: Modifier = Modifier,
    profile: PreviewProfile = PreviewProfile("Webhook", null),
    display: MessageDisplay = MessageDisplay.COZY,
    compactAvatars: Boolean = false,
    /** Destination forum / média : un titre crée un post (sinon, un fil sous le message). */
    isForum: Boolean = false,
    forumTags: List<app.fluxerhooks.ui.ForumTag> = emptyList(),
) {
    val dc = Dc.c
    var viewing by remember { mutableStateOf<Any?>(null) }
    CompositionLocalProvider(LocalOpenImage provides { viewing = it }, LocalIsForum provides isForum, LocalForumTags provides forumTags) {
        LazyColumn(
            // fond de la liste des messages de Fluxer (--background-secondary-lighter)
            modifier.fillMaxSize().background(dc.chat),
            contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp),
        ) {
            itemsIndexed(messages, key = { i, m -> m.str("id") ?: "m$i" }) { i, m ->
                MessagePreview(m, messages.getOrNull(i - 1), profile, display, compactAvatars)
            }
            if (messages.isEmpty()) {
                item {
                    Text(tr("Aucun message"), color = dc.muted, modifier = Modifier.padding(24.dp))
                }
            }
        }
    }
    viewing?.let { model ->
        Dialog(onDismissRequest = { viewing = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Box(
                Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.92f)).hand().clickable { viewing = null },
                contentAlignment = Alignment.Center,
            ) {
                AsyncImage(model, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth().padding(8.dp))
            }
        }
    }
}

private val renderTime = nowMs()

@Composable
fun MessagePreview(
    m: JsonObject,
    previous: JsonObject?,
    /** Profile Discord shows without overrides (webhook, or the bot). */
    fallback: PreviewProfile?,
    display: MessageDisplay,
    compactAvatars: Boolean,
) {
    val dc = Dc.c
    val scale = LocalPreviewScale.current
    // Le brouillon FluxerHooks n'a pas d'objet « data » : le message porte ses champs.
    val data = m
    val threadName = data.s("thread_name")
    // un titre de post n'est un post de forum que dans un salon forum / média ; ailleurs, c'est un
    // fil, dessiné sous le message
    val isForum = LocalIsForum.current
    val fixed = fallback?.fixed == true
    val username = (if (fixed) null else data.s("username")) ?: fallback?.name ?: tr("FluxerHooks")
    val avatar = (if (fixed) null else data.s("avatar_url")) ?: fallback?.avatarUrl
    val defaultAvatar = fallback?.defaultAvatar ?: 0
    // Chaque message de l'éditeur est un nouveau message : il a toujours son avatar et son nom,
    // même s'il suit un message au même profil (pas de regroupement).
    val showHeader = true
    // Components V2 : les composants remplacent le contenu et les embeds
    val v2 = data.bool("componentsV2") == true
    val resolver = remember(data) { MediaResolver(data) }
    val edited = m.s("reference") != null
    val bodyStyle = TextStyle(fontSize = (16 * scale).sp, lineHeight = (22 * scale).sp)

    Column(Modifier.fillMaxWidth()) {
        if (threadName != null && isForum) {
            val known = LocalForumTags.current
            val ids = (data["applied_tags"] as? kotlinx.serialization.json.JsonArray)
                ?.mapNotNull { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }.orEmpty()
            ForumPostHeader(threadName, ids.mapNotNull { id -> known.firstOrNull { it.id == id } }, scale)
        }
        val compact = display == MessageDisplay.COMPACT
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = if (showHeader && !compact) 14.dp else 2.dp),
        ) {
            if (!compact) {
                if (showHeader) Avatar(avatar, 40.dp, fallbackIndex = defaultAvatar) else Spacer(Modifier.width(40.dp))
                Spacer(Modifier.width(14.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (showHeader || compact) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (compact) {
                            Text(
                                previewTimeLabel(renderTime).substringAfterLast(' '),
                                color = dc.muted, fontSize = (11 * scale).sp,
                            )
                            Spacer(Modifier.width(6.dp))
                            if (compactAvatars) {
                                Avatar(avatar, 16.dp, fallbackIndex = defaultAvatar); Spacer(Modifier.width(4.dp))
                            }
                        }
                        Text(
                            username, color = dc.header, fontWeight = FontWeight.Medium, fontSize = (16 * scale).sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                        )
                        Spacer(Modifier.width(4.dp))
                        AppBadge()
                        if (!compact) {
                            Spacer(Modifier.width(6.dp))
                            Text(previewTimeLabel(renderTime), color = dc.muted, fontSize = (12 * scale).sp, maxLines = 1)
                        }
                    }
                }
                val content = data.s("content")?.trim()
                if (!v2 && !content.isNullOrEmpty()) {
                    Markdown(content, style = bodyStyle)
                }
                if (edited) Text(tr("(modifié)"), color = dc.muted, fontSize = (10 * scale).sp)
                MessageAttachments(data, resolver, v2)
                if (!v2) {
                    // le sondage est au-dessus des embeds
                    data.child("poll")?.let { app.fluxerhooks.ui.editor.PollPreview(it, scale) }
                    EmbedList(data.arr("embeds"), resolver, scale)
                    // rangées de boutons et menus déroulants, sous les embeds
                    for (row in data.arr("components")) ActionRowPreview(row, scale)
                } else {
                    for (c in data.arr("components")) V2Component(c, resolver, scale)
                }
                // Fil public ouvert depuis ce message : sa pastille est dessous
                val threadOf = (if (!isForum) threadName else null)
                    ?: data.child("_thread")?.str("name")?.trim()?.takeIf { it.isNotEmpty() && threadName == null }
                if (threadOf != null && !edited && data.s("thread_id") == null) {
                    MessageThreadChip(threadOf, scale)
                }
            }
        }
    }
}

@Composable
private fun AppBadge() {
    val dc = Dc.c
    Row(
        Modifier.clip(RoundedCornerShape(4.dp)).background(dc.brand).padding(horizontal = 4.dp, vertical = 1.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(tr("BOT"), color = dc.brandText, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, lineHeight = 13.sp)
    }
}

@Composable
private fun ForumPostHeader(name: String, tags: List<app.fluxerhooks.ui.ForumTag>, scale: Float) {
    val dc = Dc.c
    Row(
        Modifier
            .padding(start = 16.dp, end = 16.dp, top = 12.dp)
            .fillMaxWidth()
            .clip(Shapes.md)
            .background(dc.bgSecondary)
            .border(app.fluxerhooks.ui.theme.BorderWidth, dc.divider, Shapes.md)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Ic.Forum, null, tint = dc.interactive, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(10.dp))
        Column {
            Text(name, color = dc.header, fontWeight = FontWeight.Bold, fontSize = (18 * scale).sp)
            Text(tr("Nouveau post de forum"), color = dc.muted, fontSize = 12.sp)
            // les tags du post, sous son titre comme dans Fluxer
            if (tags.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                androidx.compose.foundation.layout.FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
                ) { for (t in tags) app.fluxerhooks.ui.ForumTagPill(t, selected = false, small = true) }
            }
        }
    }
}

/**
 * Pastille d'un fil ouvert depuis le message, comme MessageThreadChip de Fluxer : fond
 * `--background-header-secondary`, coins de 8 px, marges 8 / 12 ; nom du fil (600, 14 px), nombre
 * de messages et chevron en `--brand-primary-light` ; dessous, le dernier message, ou « Il n’y a pas
 * de messages récents dans ce fil. » pour un fil neuf (celui que crée le bot).
 */
@Composable
private fun MessageThreadChip(name: String, scale: Float) {
    val dc = Dc.c
    Column(
        Modifier
            // margin-top 0,25rem, et l'espace des accessoires du message sous la pastille
            .padding(top = 4.dp, bottom = 6.dp)
            .widthIn(max = 480.dp)
            .clip(Shapes.md)
            .background(dc.headerSecondaryBg)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                name, color = dc.text, fontWeight = FontWeight.SemiBold, fontSize = (14 * scale).sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
            )
            Spacer(Modifier.width(8.dp))
            Text(tr("0 message"), color = dc.brandLight, fontWeight = FontWeight.SemiBold, fontSize = (14 * scale).sp, maxLines = 1)
            Spacer(Modifier.width(2.dp))
            Icon(Ic.CaretBold, null, tint = dc.brandLight, modifier = Modifier.size((12 * scale).dp))
        }
        Text(
            tr("Il n’y a pas de messages récents dans ce fil."), color = dc.headerSecondary, fontSize = (13 * scale).sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

// ── attachments ────────────────────────────────────────────────────────

@Composable
private fun MessageAttachments(data: JsonObject, resolver: MediaResolver, v2: Boolean) {
    // Les fichiers cités par attachment:// s'affichent là où ils sont utilisés.
    if (v2) return
    val raw = remember(data) { data.toString() }
    val shown = data.arr("attachments").filter { f -> !raw.contains("attachment://${f.str("name")}") }
    if (shown.isEmpty()) return
    val images = shown.filter { f -> f.str("mimeType")?.startsWith("image/") == true }
    val others = shown - images.toSet()
    if (images.isNotEmpty()) {
        MediaMosaic(images.map { f -> MosaicItem(f.str("uri"), f.bool("spoiler") == true || f.str("name")?.startsWith("SPOILER_") == true) })
    }
    for (f in others) FileCard(f.str("name") ?: "fichier", f.long("size"), f.bool("spoiler") == true)
}

@Composable
fun FileCard(name: String, size: Long?, spoiler: Boolean = false) {
    val dc = Dc.c
    Row(
        Modifier
            .widthIn(max = 432.dp)
            .fillMaxWidth()
            .clip(Shapes.md)
            .background(dc.bgSecondary)
            .border(app.fluxerhooks.ui.theme.BorderWidth, dc.divider, Shapes.md)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Ic.File, null, tint = dc.brand, modifier = Modifier.size(36.dp))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(if (spoiler) "SPOILER · $name" else name, color = dc.link, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (size != null) Text(humanSize(size), color = dc.muted, fontSize = 12.sp)
        }
        Icon(Ic.Import, null, tint = dc.interactive)
    }
}

// ── media ──────────────────────────────────────────────────────────────

data class MosaicItem(val model: Any?, val spoiler: Boolean = false, val description: String? = null)

@Composable
internal fun Spoilerable(spoiler: Boolean, modifier: Modifier = Modifier, content: @Composable (Modifier) -> Unit) {
    var revealed by remember { mutableStateOf(!spoiler) }
    Box(modifier) {
        content(if (!revealed && supportsBlur) Modifier.blur(32.dp) else Modifier)
        if (!revealed) {
            Box(
                Modifier
                    .matchParentSize()
                    .background(if (supportsBlur) Color.Black.copy(alpha = 0.35f) else Dc.c.spoilerBg)
                    .hand().clickable { revealed = true },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "SPOILER", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp,
                    modifier = Modifier.clip(RoundedCornerShape(16.dp)).background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }
    }
}

@Composable
private fun Tile(item: MosaicItem, modifier: Modifier) {
    val open = LocalOpenImage.current
    Spoilerable(item.spoiler, modifier.clip(RoundedCornerShape(4.dp)).background(Dc.c.bgTertiary)) { extra ->
        AsyncImage(
            item.model, item.description, contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().then(extra).hand().clickable { open(item.model) },
        )
    }
}

/** Image shown with its natural aspect ratio (single image, embed image). */
@Composable
fun NaturalImage(model: Any?, modifier: Modifier = Modifier, maxHeight: Int = 350, spoiler: Boolean = false, description: String? = null) {
    val painter = rememberAsyncImagePainter(model)
    val state by painter.state.collectAsState()
    val ratio = (state as? AsyncImagePainter.State.Success)?.painter?.intrinsicSize?.let {
        if (it.width > 0 && it.height > 0) it.width / it.height else null
    } ?: (16f / 9f)
    val open = LocalOpenImage.current
    Spoilerable(
        spoiler,
        modifier
            .widthIn(max = 400.dp)
            .heightIn(max = maxHeight.dp)
            .aspectRatio(ratio.coerceIn(0.3f, 4f), matchHeightConstraintsFirst = false)
            .clip(Shapes.sm)
            .background(Dc.c.bgTertiary),
    ) { extra ->
        androidx.compose.foundation.Image(
            painter, description, contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize().then(extra).hand().clickable { open(model) },
        )
    }
}

/** Discord's media mosaic for 1–10 items. */
@Composable
fun MediaMosaic(items: List<MosaicItem>, modifier: Modifier = Modifier) {
    val gap = 4.dp
    val list = items.take(10)
    if (list.isEmpty()) return
    if (list.size == 1) {
        NaturalImage(list[0].model, modifier, spoiler = list[0].spoiler, description = list[0].description)
        return
    }
    @Composable
    fun row(slice: List<MosaicItem>, ratio: Float) {
        Row(Modifier.fillMaxWidth().aspectRatio(ratio), horizontalArrangement = Arrangement.spacedBy(gap)) {
            for (it in slice) Tile(it, Modifier.weight(1f).fillMaxHeight())
        }
    }
    Column(
        modifier.widthIn(max = 520.dp).fillMaxWidth().clip(Shapes.sm),
        verticalArrangement = Arrangement.spacedBy(gap),
    ) {
        when (list.size) {
            2 -> row(list, 2f)
            3 -> Row(Modifier.fillMaxWidth().aspectRatio(1.5f), horizontalArrangement = Arrangement.spacedBy(gap)) {
                Tile(list[0], Modifier.weight(2f).fillMaxHeight())
                Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(gap)) {
                    Tile(list[1], Modifier.weight(1f).fillMaxWidth())
                    Tile(list[2], Modifier.weight(1f).fillMaxWidth())
                }
            }
            4 -> { row(list.subList(0, 2), 2f); row(list.subList(2, 4), 2f) }
            5 -> { row(list.subList(0, 2), 2f); row(list.subList(2, 5), 3f) }
            6 -> { row(list.subList(0, 3), 3f); row(list.subList(3, 6), 3f) }
            7 -> { row(list.subList(0, 1), 16f / 9f); row(list.subList(1, 4), 3f); row(list.subList(4, 7), 3f) }
            8 -> { row(list.subList(0, 2), 2f); row(list.subList(2, 5), 3f); row(list.subList(5, 8), 3f) }
            9 -> { row(list.subList(0, 3), 3f); row(list.subList(3, 6), 3f); row(list.subList(6, 9), 3f) }
            else -> { row(list.subList(0, 1), 16f / 9f); row(list.subList(1, 4), 3f); row(list.subList(4, 7), 3f); row(list.subList(7, 10), 3f) }
        }
    }
}

// ── embeds ─────────────────────────────────────────────────────────────

@Composable
private fun EmbedList(embeds: List<JsonObject>, resolver: MediaResolver, scale: Float) {
    // Like Discord: consecutive embeds sharing the first embed's URL merge
    // their images into a 4-image gallery.
    var i = 0
    while (i < embeds.size) {
        val e = embeds[i]
        val extra = mutableListOf<String>()
        val url = e.s("url")
        var j = i + 1
        if (url != null) {
            while (j < embeds.size && embeds[j].s("url") == url && extra.size < 3) {
                embeds[j].child("image")?.s("url")?.let { extra += it }
                j++
            }
        }
        EmbedPreview(e, resolver, extra, scale)
        i = if (url != null) j else i + 1
    }
}

@Composable
fun EmbedPreview(e: JsonObject, resolver: MediaResolver, extraImages: List<String>, scale: Float) {
    val dc = Dc.c
    val uri = LocalUriHandler.current
    val bar = e.long("color")?.let { Color(0xFF000000 or it) } ?: dc.embedBorder
    val s = { v: Float -> (v * scale).sp }
    Column(
        Modifier
            .widthIn(max = 520.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(dc.embedBg)
            .border(1.dp, dc.embedBorder, RoundedCornerShape(8.dp))
            .drawBehind { drawRect(bar, size = Size(4.dp.toPx(), size.height)) }
            .padding(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 16.dp),
    ) {
        val thumb = e.child("thumbnail")?.s("url")
        Row {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(0.dp)) {
                e.child("author")?.takeIf { it.s("name") != null }?.let { a ->
                    Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        a.s("icon_url")?.let { Avatar(resolver.model(it)?.toString(), 24.dp); Spacer(Modifier.width(8.dp)) }
                        Text(
                            a.str("name") ?: "", color = dc.header, fontWeight = FontWeight.SemiBold, fontSize = s(14f),
                            modifier = a.s("url")?.let { u -> Modifier.hand().clickable { runCatching { uri.openUri(u) } } } ?: Modifier,
                        )
                    }
                }
                e.s("title")?.let { t ->
                    val link = e.s("url")
                    Markdown(
                        t, place = MdPlace.INLINE,
                        style = TextStyle(fontSize = s(16f), lineHeight = s(22f), fontWeight = FontWeight.SemiBold),
                        color = if (link != null) dc.link else dc.header,
                        modifier = Modifier.padding(top = 8.dp).then(
                            if (link != null) Modifier.hand().clickable { runCatching { uri.openUri(link) } } else Modifier,
                        ),
                    )
                }
                e.s("description")?.let { d ->
                    Markdown(d, place = MdPlace.DESCRIPTION, style = TextStyle(fontSize = s(14f), lineHeight = s(18f)), modifier = Modifier.padding(top = 8.dp))
                }
                val fields = e.arr("fields")
                if (fields.isNotEmpty()) EmbedFields(fields, scale)
            }
            if (thumb != null) {
                Spacer(Modifier.width(16.dp))
                AsyncImage(
                    resolver.model(thumb), null, contentScale = ContentScale.Crop,
                    modifier = Modifier.padding(top = 8.dp).size(80.dp).clip(RoundedCornerShape(4.dp)),
                )
            }
        }
        val image = e.child("image")?.s("url")
        val images = listOfNotNull(image) + extraImages
        if (images.isNotEmpty()) {
            Spacer(Modifier.height(16.dp))
            MediaMosaic(images.map { MosaicItem(resolver.model(it)) })
        }
        val footer = e.child("footer")?.takeIf { it.s("text") != null }
        val ts = e.s("timestamp")?.let { runCatching { kotlin.time.Instant.parse(it).toEpochMilliseconds() }.getOrNull() }
        if (footer != null || ts != null) {
            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                footer?.s("icon_url")?.let { Avatar(resolver.model(it)?.toString(), 20.dp); Spacer(Modifier.width(8.dp)) }
                val parts = listOfNotNull(footer?.s("text"), ts?.let(::previewTimeLabel))
                Text(parts.joinToString(" • "), color = dc.text.copy(alpha = 0.85f), fontSize = s(12f), fontWeight = FontWeight.Medium)
            }
        }
    }
}

@Composable
private fun EmbedFields(fields: List<JsonObject>, scale: Float) {
    val lines = remember(fields) {
        val out = mutableListOf<MutableList<JsonObject>>()
        for (f in fields) {
            val cur = out.lastOrNull()
            if (cur != null && f.bool("inline") == true && cur.last().bool("inline") == true && cur.size < 3) cur += f
            else out += mutableListOf(f)
        }
        out
    }
    Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (line in lines) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (f in line) {
                    Column(Modifier.weight(1f)) {
                        Markdown(
                            f.str("name") ?: "", place = MdPlace.INLINE,
                            style = TextStyle(fontSize = (14 * scale).sp, lineHeight = (18 * scale).sp, fontWeight = FontWeight.SemiBold),
                            color = Dc.c.header,
                        )
                        Markdown(f.str("value") ?: "", place = MdPlace.DESCRIPTION, style = TextStyle(fontSize = (14 * scale).sp, lineHeight = (18 * scale).sp))
                    }
                }
                if (line.size in 1..2 && line.all { it.bool("inline") == true }) {
                    repeat(3 - line.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

