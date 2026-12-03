// Rendu du markdown de Fluxer, à l'identique : l'arbre vient de l'analyseur de Fluxer (cœur Rust,
// fluxer_md.rs) et l'affichage reprend ses moteurs de rendu
// (fluxer_app/src/features/messaging/components/markdown/renderers/) et leur feuille de style
// (features/theme/styles/Markup.module.css). Les mesures en « rem » valent 16 px × l'échelle de l'aperçu.

package app.fluxerhooks.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.fluxerhooks.ui.theme.DColors
import app.fluxerhooks.ui.theme.Dc
import app.fluxerhooks.ui.theme.LocalPreviewScale
import coil3.compose.AsyncImage
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

class MdParsed(val nodes: List<JsonObject>, val jumbo: Boolean)

private val mdCache = Lru<String, MdParsed>(400)

/** Analyse (analyseur de Fluxer, dans le cœur Rust) et garde en cache les arbres markdown. */
fun parseMd(text: String, place: MdPlace): MdParsed {
    val key = place.ordinal.toString() + text
    mdCache.get(key)?.let { return it }
    val parsed = runCatching {
        val (nodes, jumbo) = Native.text!!.parseMarkdown(text, place)
        MdParsed((Lenient.parseToJsonElement(nodes) as JsonArray).mapNotNull { it as? JsonObject }, jumbo)
    }.getOrElse {
        MdParsed(listOf(JsonObject(mapOf("type" to JsonPrimitive("Text"), "content" to JsonPrimitive(text)))), false)
    }
    mdCache.put(key, parsed)
    return parsed
}

/** Contexte de rendu (les `MarkdownRenderOptions` de Fluxer). */
private class Md(
    val dc: DColors,
    val place: MdPlace,
    val jumbo: Boolean,
    val guild: GuildInfo?,
    val media: String,
    val static: String,
    /** 1 rem. */
    val rem: Dp,
    val remSp: TextUnit,
    val revealed: SnapshotStateList<JsonObject>,
    /** Profondeur des listes à puces / numérotées (styles des puces imbriquées). */
    val ulDepth: Int = 0,
    val olDepth: Int = 0,
    /** Dans une citation (barre plus pâle pour les citations imbriquées). */
    val inQuote: Boolean = false,
) {
    /** Contexte « en ligne » de Fluxer (`isRestrictedInlineContext`). */
    val inline get() = place == MdPlace.INLINE
    fun isRevealed(n: JsonObject) = revealed.any { it === n }
    fun reveal(n: JsonObject) { if (!isRevealed(n)) revealed.add(n) }
    fun copy(ulDepth: Int = this.ulDepth, olDepth: Int = this.olDepth, inQuote: Boolean = this.inQuote) =
        Md(dc, place, jumbo, guild, media, static, rem, remSp, revealed, ulDepth, olDepth, inQuote)
}

/**
 * Affiche du markdown comme Fluxer à cet emplacement ([place] : contenu, titre / nom, description / valeur).
 * [maxLines] : tout sur une seule zone de texte, coupée (listes, sous-titres).
 */
@Composable
fun Markdown(
    text: String,
    modifier: Modifier = Modifier,
    place: MdPlace = MdPlace.CONTENT,
    style: TextStyle = TextStyle(fontSize = 16.sp, lineHeight = 22.sp),
    color: Color = Dc.c.text,
    maxLines: Int = Int.MAX_VALUE,
) {
    val parsed = remember(text, place) { parseMd(text, place) }
    val revealed = remember(text) { mutableStateListOf<JsonObject>() }
    val scale = LocalPreviewScale.current
    // Style fusionné avec celui du thème : garde la police de Fluxer (Radio Canada Big).
    val base = androidx.compose.material3.LocalTextStyle.current.merge(style).copy(color = color)
    val md = Md(
        Dc.c, place, place == MdPlace.CONTENT && parsed.jumbo, LocalGuild.current, LocalMediaHost.current,
        LocalStaticHost.current, (16 * scale).dp, (16 * scale).sp, revealed,
    )
    if (maxLines != Int.MAX_VALUE) {
        InlineRun(parsed.nodes, md, base, maxLines = maxLines, modifier = modifier)
        return
    }
    Column(modifier) { Flow(parsed.nodes, md, base) }
}

/* ---------- Blocs et texte ---------- */

private sealed class Part {
    class Run(val nodes: List<JsonObject>) : Part()
    class Block(val node: JsonObject) : Part()
}

private fun JsonObject.type() = str("type") ?: ""
private fun JsonObject.kids(key: String = "children"): List<JsonObject> = arr(key)

private fun isBlock(n: JsonObject, md: Md): Boolean = when (n.type()) {
    "Heading", "Blockquote", "List", "Alert", "Table", "CodeBlock" -> true
    "Subtext" -> !md.inline
    "Spoiler" -> n.bool("isBlock") == true && !md.inline
    else -> false
}

private fun parts(nodes: List<JsonObject>, md: Md): List<Part> {
    val out = mutableListOf<Part>()
    val run = mutableListOf<JsonObject>()
    for (n in nodes) {
        if (isBlock(n, md)) {
            if (run.isNotEmpty()) out += Part.Run(run.toList())
            run.clear()
            out += Part.Block(n)
        } else run += n
    }
    if (run.isNotEmpty()) out += Part.Run(run.toList())
    return out
}

/** Marges haute et basse d'un bloc, en rem (Markup.module.css). */
private fun margins(n: JsonObject, first: Boolean, next: JsonObject?): Pair<Float, Float> = when (n.type()) {
    "Heading" -> (if (first) 0.25f else 1.25f) to 0.75f
    "Blockquote", "Alert", "Spoiler" -> 0.25f to 0.25f
    "List" -> 0.25f to 0f
    "CodeBlock" -> 0f to if (next == null || next.type() in setOf("Heading", "Blockquote", "Alert", "Table", "List")) 0f else 0.75f
    "Table" -> 0f to if (next == null) 0f else 0.75f
    else -> 0f to 0f
}

/** Une suite de nœuds : texte en ligne et blocs, avec les marges de Fluxer (fusionnées comme en CSS). */
@Composable
private fun Flow(nodes: List<JsonObject>, md: Md, style: TextStyle, align: TextAlign? = null) {
    val list = remember(nodes, md.place) { parts(nodes, md) }
    var pending = 0f
    list.forEachIndexed { i, p ->
        when (p) {
            is Part.Run -> {
                if (pending > 0f) Spacer(Modifier.height(md.rem * pending))
                pending = 0f
                InlineRun(p.nodes, md, if (align != null) style.copy(textAlign = align) else style, fill = align != null)
            }
            is Part.Block -> {
                val nextBlock = (list.getOrNull(i + 1) as? Part.Block)?.node
                val (top, bottom) = margins(p.node, i == 0, if (i == list.lastIndex) null else nextBlock ?: JsonObject(emptyMap()))
                val gap = maxOf(pending, top)
                if (gap > 0f) Spacer(Modifier.height(md.rem * gap))
                BlockNode(p.node, md, style)
                pending = if (i == list.lastIndex) 0f else bottom
            }
        }
    }
}

@Composable
private fun InlineRun(
    nodes: List<JsonObject>,
    md: Md,
    style: TextStyle,
    maxLines: Int = Int.MAX_VALUE,
    modifier: Modifier = Modifier,
    fill: Boolean = false,
) {
    val inline = remember { mutableMapOf<String, InlineTextContent>() }
    val annotated = remember(nodes, md.revealed.size, md.dc, style, md.guild, md.jumbo) {
        inline.clear()
        var s = buildAnnotatedString { Inlines(md, style, inline).append(this, nodes, Fmt()) }
        // Comme en CSS (white-space: break-spaces), un dernier saut de ligne n'ouvre pas de ligne vide.
        if (s.text.endsWith("\n")) s = s.subSequence(0, s.length - 1)
        s
    }
    if (annotated.isEmpty()) return
    Text(
        annotated, style = style, inlineContent = inline, maxLines = maxLines,
        overflow = if (maxLines == Int.MAX_VALUE) TextOverflow.Clip else TextOverflow.Ellipsis,
        modifier = if (fill) modifier.fillMaxWidth() else modifier,
    )
}

/** Mise en forme en cours (décorations cumulées, divulgâchage caché, dans un lien). */
private data class Fmt(
    val underline: Boolean = false,
    val strike: Boolean = false,
    val hidden: Boolean = false,
    val inLink: Boolean = false,
) {
    fun decoration(): TextDecoration? = when {
        underline && strike -> TextDecoration.combine(listOf(TextDecoration.Underline, TextDecoration.LineThrough))
        underline -> TextDecoration.Underline
        strike -> TextDecoration.LineThrough
        else -> null
    }
}

private class Inlines(val md: Md, val style: TextStyle, val inline: MutableMap<String, InlineTextContent>) {
    private val dc = md.dc
    private val textColor = style.color

    fun append(b: AnnotatedString.Builder, nodes: List<JsonObject>, f: Fmt) {
        for (n in nodes) node(b, n, f)
    }

    /** Fond visible seulement hors d'un divulgâchage caché. */
    private fun bg(f: Fmt, c: Color) = if (f.hidden) Color.Unspecified else c
    private fun fg(f: Fmt, c: Color) = if (f.hidden) Color.Unspecified else c

    private fun node(b: AnnotatedString.Builder, n: JsonObject, f: Fmt) {
        when (n.type()) {
            "Text" -> {
                var c = n.str("content") ?: ""
                // TextRenderer : en ligne, sauts de ligne et espaces multiples deviennent une espace.
                if (md.inline) c = c.replace('\n', ' ').replace(Regex("\\s+"), " ")
                b.append(c)
            }
            "Sequence" -> append(b, n.kids(), f)
            "Strong" -> b.withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(b, n.kids(), f) }
            "Emphasis" -> b.withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(b, n.kids(), f) }
            "Underline" -> f.copy(underline = true).let { g -> b.withStyle(SpanStyle(textDecoration = g.decoration())) { append(b, n.kids(), g) } }
            "Strikethrough" -> f.copy(strike = true).let { g -> b.withStyle(SpanStyle(textDecoration = g.decoration())) { append(b, n.kids(), g) } }
            "Spoiler" -> spoiler(b, n, f)
            "InlineCode" -> b.withStyle(
                SpanStyle(
                    fontFamily = FontFamily.Monospace, fontSize = 0.85.em,
                    color = if (f.inLink) Color.Unspecified else fg(f, dc.md.codeText),
                    background = bg(f, dc.md.codeInlineBg),
                ),
            ) { b.append(" "); b.append(n.str("content") ?: ""); b.append(" ") }
            "Link" -> link(b, n, f)
            "Mention" -> mention(b, n, f)
            "Timestamp" -> b.withStyle(SpanStyle(background = bg(f, dc.md.timestampBg))) {
                b.append(" ")
                b.append(formatFluxerTimestamp(n.long("timestamp") ?: 0L, timestampLetter(n.str("style"))))
                b.append(" ")
            }
            "Emoji" -> emoji(b, n, f)
            // Blocs rendus en ligne (contexte restreint de Fluxer : `.inlineFormat`).
            "Heading" -> b.withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(b, n.kids(), f); b.append("  ") }
            "Subtext", "Blockquote", "Alert" -> append(b, n.kids(), f)
            "List" -> for (item in n.kids("items")) { b.append("• "); append(b, item.kids(), f); b.append("  ") }
            "CodeBlock" -> b.withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = bg(f, dc.md.codeBlockBg))) { b.append(n.str("content") ?: "") }
        }
    }

    private fun spoiler(b: AnnotatedString.Builder, n: JsonObject, f: Fmt) {
        if (f.hidden || md.isRevealed(n)) {
            b.withStyle(SpanStyle(background = bg(f, dc.md.spoilerRevealed))) { append(b, n.kids(), f) }
            return
        }
        // Caché : fond de la couleur du texte à 16 %, contenu invisible ; un clic le révèle.
        b.withLink(LinkAnnotation.Clickable("spoiler") { md.reveal(n) }) {
            b.withStyle(SpanStyle(color = Color.Transparent, background = textColor.copy(alpha = textColor.alpha * 0.16f))) {
                b.append(" "); append(b, n.kids(), f.copy(hidden = true)); b.append(" ")
            }
        }
    }

    private fun link(b: AnnotatedString.Builder, n: JsonObject, f: Fmt) {
        val url = n.str("url") ?: ""
        val text = n["text"] as? JsonObject
        val body: () -> Unit = { if (text != null) node(b, text, f.copy(inLink = true)) else b.append(decodeNonAsciiForDisplay(url)) }
        if (f.hidden) {
            body()
            return
        }
        b.withLink(LinkAnnotation.Url(url, TextLinkStyles(SpanStyle(color = dc.link)))) { body() }
    }

    private fun mention(b: AnnotatedString.Builder, n: JsonObject, f: Fmt) {
        val kind = n["kind"] as? JsonObject ?: return
        val g = md.guild
        val id = kind.str("id")
        var fgColor = dc.link
        var fill = dc.md.mentionFill
        var channelIcon = false
        val label = when (kind.str("kind")) {
            "User" -> "@" + (g?.members?.firstOrNull { it.id == id }?.name ?: id ?: "")
            "Role" -> {
                val role = g?.roles?.firstOrNull { it.id == id }
                val c = role?.color?.takeIf { it != 0L }?.let { Color(0xFF000000 or it) }
                if (c != null) { fgColor = c; fill = c.copy(alpha = 0.1f) }
                "@" + (role?.name ?: "Rôle inconnu")
            }
            "Channel" -> { channelIcon = true; g?.channels?.firstOrNull { it.id == id }?.name ?: "salon-inconnu" }
            "Everyone" -> "@everyone"
            "Here" -> "@here"
            "Command" -> listOfNotNull("/" + (kind.str("name") ?: ""), kind.str("subcommandGroup"), kind.str("subcommand")).joinToString(" ")
            "GuildNavigation" -> when (val t = kind.str("navigationType")) {
                "Customize" -> "<id:customize>"
                "Browse" -> "<id:browse>"
                "Guide" -> "<id:guide>"
                "LinkedRoles" -> kind.str("id")?.let { "<id:linked-roles:$it>" } ?: "<id:linked-roles>"
                else -> "<id:$t>"
            }
            else -> "<mention-inconnue>"
        }
        b.withStyle(SpanStyle(color = fg(f, fgColor), background = bg(f, fill), fontWeight = FontWeight.Medium)) {
            b.append(" ")
            if (channelIcon) {
                val key = "chan:${fgColor.value}:${f.hidden}"
                if (key !in inline) {
                    val tint = fgColor
                    val hidden = f.hidden
                    inline[key] = InlineTextContent(Placeholder(1.1.em, 1.em, PlaceholderVerticalAlign.TextCenter)) {
                        Box(Modifier.fillMaxSize().background(if (hidden) Color.Transparent else fill)) {
                            if (!hidden) Icon(Ic.Channel, null, tint = tint, modifier = Modifier.fillMaxHeight().aspectRatio(1f))
                        }
                    }
                }
                b.appendInlineContent(key, "#")
            }
            b.append(label)
            b.append(" ")
        }
    }

    private fun emoji(b: AnnotatedString.Builder, n: JsonObject, f: Fmt) {
        val kind = n["kind"] as? JsonObject ?: return
        val custom = kind.str("kind") == "Custom"
        val animated = kind.bool("animated") == true
        val url = if (custom) {
            "${md.media}/emojis/${kind.str("id")}.webp?size=${if (md.jumbo) 128 else 96}&quality=lossless${if (animated) "&animated=true" else ""}"
        } else {
            "${md.static}/emoji/${kind.str("codepoints")}.svg?v=2"
        }
        val alt = if (custom) ":${kind.str("name")}:" else kind.str("raw") ?: ""
        // Tailles de Fluxer : 1,5 em ; 1,25 em en ligne ; 3 rem en grand.
        val size = when {
            md.jumbo -> TextUnit(md.remSp.value * 3f, md.remSp.type)
            md.inline -> 1.25.em
            else -> 1.5.em
        }
        val key = "emoji:$url:$size:${f.hidden}"
        if (key !in inline) {
            val hidden = f.hidden
            inline[key] = InlineTextContent(Placeholder(size, size, PlaceholderVerticalAlign.Center)) {
                if (!hidden) AsyncImage(model = url, contentDescription = alt, modifier = Modifier.fillMaxSize())
            }
        }
        b.appendInlineContent(key, alt)
    }
}

/** Lettre du format d'horodatage (`<t:…:R>`) d'après le style de Fluxer. */
private fun timestampLetter(style: String?) = when (style) {
    "ShortTime" -> "t"
    "LongTime" -> "T"
    "ShortDate" -> "d"
    "LongDate" -> "D"
    "LongDateTime" -> "F"
    "RelativeTime" -> "R"
    else -> "f"
}

/** `decodeNonAsciiForDisplay` : les caractères non ASCII encodés (%C3%A9) s'affichent décodés. */
internal fun decodeNonAsciiForDisplay(url: String): String {
    if ('%' !in url) return url
    val out = StringBuilder()
    var i = 0
    while (i < url.length) {
        if (url[i] == '%') {
            val bytes = mutableListOf<Byte>()
            var j = i
            while (j + 2 < url.length && url[j] == '%') {
                val v = url.substring(j + 1, j + 3).toIntOrNull(16) ?: break
                if (v < 0x80) break
                bytes += v.toByte()
                j += 3
            }
            val decoded = if (bytes.isNotEmpty()) runCatching { bytes.toByteArray().decodeToString(throwOnInvalidSequence = true) }.getOrNull() else null
            if (decoded != null) {
                out.append(decoded)
                i = j
                continue
            }
        }
        out.append(url[i])
        i++
    }
    return out.toString()
}

/* ---------- Blocs ---------- */

@Composable
private fun BlockNode(n: JsonObject, md: Md, style: TextStyle) {
    val dc = md.dc
    val em = style.fontSize
    when (n.type()) {
        "Heading" -> {
            val level = n.int("level") ?: 1
            val factor = when (level) { 1 -> 1.375f; 2 -> 1.25f; 3 -> 1.125f; 4 -> 1f; 5 -> 0.9375f; else -> 0.875f }
            val size = (em.value * factor).sp
            val st = style.copy(
                fontSize = size, lineHeight = (size.value * 1.2f).sp, fontWeight = FontWeight.SemiBold,
                color = if (level == 6) dc.headerSecondary else dc.header,
            )
            if (level == 6) {
                val upper = remember(n) { upperCased(n) }
                Flow(upper.kids(), md, st)
            } else Flow(n.kids(), md, st)
        }
        "Subtext" -> Flow(
            n.kids(), md,
            style.copy(fontSize = (em.value * 0.8125f).sp, lineHeight = (em.value * 0.8125f * 1.375f).sp, color = dc.md.chatMuted),
        )
        "CodeBlock" -> Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(dc.md.codeBlockBg)
                .border(1.dp, dc.md.codeBorder, RoundedCornerShape(8.dp))
                .padding(md.rem * 0.875f),
        ) {
            // pre : police à chasse fixe, 0,75 em, interligne 1,333, retour à la ligne (pre-wrap).
            val size = em.value * 0.75f
            Text(
                (n.str("content") ?: "").removeSuffix("\n"),
                style = style.copy(fontFamily = FontFamily.Monospace, fontSize = size.sp, lineHeight = (size * 1.333333f).sp, color = dc.header),
            )
        }
        "Blockquote" -> Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
            Box(
                Modifier.width(4.dp).fillMaxHeight().clip(RoundedCornerShape(4.dp))
                    .background(if (md.inQuote) dc.md.quoteBar.copy(alpha = 0.7f) else dc.md.quoteBar),
            )
            Spacer(Modifier.width(md.rem * 0.75f))
            Column(Modifier.weight(1f).padding(vertical = md.rem * 0.25f)) {
                val kids = n.kids()
                if (kids.isEmpty()) {
                    val lines = (n.int("blankLines") ?: 1).coerceIn(1, 100)
                    Spacer(Modifier.height(with(androidx.compose.ui.platform.LocalDensity.current) { (em * 1.5f * lines).toDp() }))
                } else Flow(kids, md.copy(inQuote = true), style.copy(color = dc.md.chatMuted))
            }
        }
        "List" -> ListBlock(n, md, style)
        "Alert" -> AlertBlock(n, md, style)
        "Table" -> TableBlock(n, md, style)
        "Spoiler" -> BlockSpoiler(n, md, style)
    }
}

/** h6 : texte en capitales (text-transform: uppercase). */
private fun upperCased(n: JsonObject): JsonObject {
    fun up(o: JsonObject): JsonObject = JsonObject(
        o.mapValues { (k, v) ->
            when {
                k == "content" && o.str("type") == "Text" -> JsonPrimitive((v as JsonPrimitive).content.uppercase())
                v is JsonArray -> JsonArray(v.map { (it as? JsonObject)?.let(::up) ?: it })
                v is JsonObject && k == "text" -> up(v)
                else -> v
            }
        },
    )
    return up(n)
}

@Composable
private fun ListBlock(n: JsonObject, md: Md, style: TextStyle) {
    val ordered = n.bool("ordered") == true
    val items = n.kids("items")
    val em = style.fontSize.value
    val density = androidx.compose.ui.platform.LocalDensity.current
    val start = items.firstOrNull()?.long("ordinal") ?: 1L
    // ul : 1,25 rem ; ol : 0,65 em + 0,6 em par chiffre du plus grand numéro.
    val indent: Dp = if (ordered) {
        val digits = maxOf(start, start + items.size - 1).toString().length
        with(density) { (em * (0.65f + digits * 0.6f)).sp.toDp() }
    } else md.rem * 1.25f
    val child = if (ordered) md.copy(olDepth = md.olDepth + 1) else md.copy(ulDepth = md.ulDepth + 1)
    Column(Modifier.fillMaxWidth()) {
        items.forEachIndexed { i, item ->
            if (i > 0) Spacer(Modifier.height(md.rem * 0.25f))
            Row(Modifier.fillMaxWidth()) {
                val marker = if (ordered) listOrdinal(start + i, md.olDepth) + "." else when (md.ulDepth) { 0 -> "•"; 1 -> "◦"; else -> "▪" }
                // Puce « extérieure » : alignée à droite dans le retrait, suivie d'une espace.
                Box(Modifier.width(indent), contentAlignment = Alignment.TopEnd) {
                    Text(
                        marker, style = style, maxLines = 1, softWrap = false,
                        modifier = Modifier.wrapContentWidth(Alignment.End, unbounded = true)
                            .padding(end = with(density) { (em * 0.3f).sp.toDp() }),
                    )
                }
                Column(Modifier.weight(1f)) { Flow(item.kids(), child, style) }
            }
        }
    }
}

/** decimal, puis lower-alpha, puis lower-roman (ol ol, ol ol ol). */
private fun listOrdinal(n: Long, depth: Int): String = when {
    depth == 0 || n <= 0 -> n.toString()
    depth == 1 -> {
        var x = n
        val sb = StringBuilder()
        while (x > 0) { x--; sb.insert(0, 'a' + (x % 26).toInt()); x /= 26 }
        sb.toString()
    }
    else -> {
        val vals = listOf(1000 to "m", 900 to "cm", 500 to "d", 400 to "cd", 100 to "c", 90 to "xc", 50 to "l", 40 to "xl", 10 to "x", 9 to "ix", 5 to "v", 4 to "iv", 1 to "i")
        var x = n.toInt()
        buildString { for ((v, s) in vals) while (x >= v) { append(s); x -= v } }
    }
}

@Composable
private fun AlertBlock(n: JsonObject, md: Md, style: TextStyle) {
    val dc = md.dc
    val (color, icon, title) = when (n.str("alertType")) {
        "Tip" -> Triple(dc.md.tip, Ic.AlertTip, "Astuce")
        "Important" -> Triple(dc.md.important, Ic.AlertImportant, "Important")
        "Warning" -> Triple(dc.md.warning, Ic.AlertWarning, "Avertissement")
        "Caution" -> Triple(dc.md.caution, Ic.AlertCaution, "Attention")
        else -> Triple(dc.md.note, Ic.AlertNote, "Remarque")
    }
    val em = style.fontSize.value
    val density = androidx.compose.ui.platform.LocalDensity.current
    Column(
        Modifier
            .fillMaxWidth()
            .drawBehind {
                drawRoundRect(color, size = Size(4.dp.toPx(), size.height), cornerRadius = CornerRadius(4.dp.toPx()))
            }
            .padding(start = md.rem, end = md.rem * 0.75f, top = md.rem * 0.375f, bottom = md.rem * 0.375f),
    ) {
        val titleSize = (em * 0.9375f).sp
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = color, modifier = Modifier.size(with(density) { titleSize.toDp() }))
            Spacer(Modifier.width(md.rem * 0.25f))
            Text(tr(title), style = style.copy(fontSize = titleSize, fontWeight = FontWeight.SemiBold, color = color))
        }
        // titre : marge basse 0,25 rem ; contenu : marge haute 0,25 rem.
        Spacer(Modifier.height(md.rem * 0.5f))
        Flow(n.kids(), md, style.copy(color = dc.text))
    }
}

@Composable
private fun BlockSpoiler(n: JsonObject, md: Md, style: TextStyle) {
    val dc = md.dc
    val shown = md.isRevealed(n)
    val textColor = style.color
    Box(
        Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (shown) dc.md.spoilerRevealed else textColor.copy(alpha = textColor.alpha * 0.16f))
            .then(if (shown) Modifier else Modifier.border(1.dp, textColor.copy(alpha = textColor.alpha * 0.1f), RoundedCornerShape(6.dp)).hand().clickable { md.reveal(n) })
            .padding(md.rem * 0.5f),
    ) {
        Column(Modifier.alpha(if (shown) 1f else 0f)) { Flow(n.kids(), md, style) }
    }
}

@Composable
private fun TableBlock(n: JsonObject, md: Md, style: TextStyle) {
    val dc = md.dc
    val header = (n["header"] as? JsonObject)?.kids("cells").orEmpty()
    val rows = n.kids("rows").map { it.kids("cells") }
    val cols = maxOf(header.size, rows.maxOfOrNull { it.size } ?: 0)
    if (cols == 0) return
    val aligns = (n["alignments"] as? JsonArray)?.map { (it as? JsonPrimitive)?.content }.orEmpty()
    val em = style.fontSize.value
    val cellStyle = style.copy(fontSize = (em * 0.875f).sp, lineHeight = (em * 0.875f * 1.4f).sp)
    val shape = RoundedCornerShape(8.dp)
    val border = dc.md.tableBorder
    Box(Modifier.horizontalScroll(rememberScrollState())) {
        TableGrid(
            cols, rows.size + 1, md.rem * 5f,
            Modifier.clip(shape).border(1.dp, border, shape),
        ) {
            val all = listOf(header) + rows
            all.forEachIndexed { r, cells ->
                val isHeader = r == 0
                val bg = when {
                    isHeader -> dc.md.tableHeader
                    r % 2 == 1 -> dc.md.tableOdd
                    else -> dc.md.tableEven
                }
                for (c in 0 until cols) {
                    val align = when (aligns.getOrNull(c)) { "Center" -> TextAlign.Center; "Right" -> TextAlign.End; else -> TextAlign.Start }
                    val last = r == all.lastIndex
                    Box(
                        Modifier
                            .background(bg)
                            .drawBehind {
                                if (!last) drawLine(border, Offset(0f, size.height - 0.5.dp.toPx()), Offset(size.width, size.height - 0.5.dp.toPx()), 1.dp.toPx())
                            }
                            .padding(horizontal = md.rem * 0.75f, vertical = md.rem * 0.5f),
                    ) {
                        val kids = cells.getOrNull(c)?.kids().orEmpty()
                        Column {
                            Flow(
                                kids, md,
                                if (isHeader) cellStyle.copy(fontWeight = FontWeight.SemiBold, color = dc.header, lineHeight = style.lineHeight) else cellStyle,
                                align,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Tableau à colonnes alignées (`width: max-content`) : largeur de colonne = cellule la plus large. */
@Composable
private fun TableGrid(cols: Int, rows: Int, minCell: Dp, modifier: Modifier, content: @Composable () -> Unit) {
    Layout(content, modifier) { measurables, _ ->
        val minPx = minCell.roundToPx()
        val widths = IntArray(cols) { minPx }
        measurables.forEachIndexed { i, m -> val c = i % cols; widths[c] = maxOf(widths[c], m.maxIntrinsicWidth(Constraints.Infinity)) }
        val heights = IntArray(rows)
        measurables.forEachIndexed { i, m -> val r = i / cols; heights[r] = maxOf(heights[r], m.minIntrinsicHeight(widths[i % cols])) }
        val placeables = measurables.mapIndexed { i, m -> m.measure(Constraints.fixed(widths[i % cols], heights[i / cols])) }
        layout(widths.sum(), heights.sum()) {
            var y = 0
            for (r in 0 until rows) {
                var x = 0
                for (c in 0 until cols) {
                    placeables.getOrNull(r * cols + c)?.place(x, y)
                    x += widths[c]
                }
                y += heights[r]
            }
        }
    }
}
