// Rendu des composants dans l'aperçu, repris de DiscoAppHooks (ui/Preview.kt › components) dans
// l'apparence de Fluxer : rangées de boutons et menus déroulants, et Components V2 (conteneurs à
// barre d'accent, sections avec miniature ou bouton, textes en markdown de Fluxer, galeries,
// séparateurs, fichiers).
@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.fluxerhooks.ui.preview

import app.fluxerhooks.ui.hand

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.fluxerhooks.ui.Ic
import app.fluxerhooks.ui.LocalMediaHost
import app.fluxerhooks.ui.Markdown
import app.fluxerhooks.ui.MdPlace
import app.fluxerhooks.ui.arr
import app.fluxerhooks.ui.bool
import app.fluxerhooks.ui.child
import app.fluxerhooks.ui.editor.BS
import app.fluxerhooks.ui.editor.CT
import app.fluxerhooks.ui.editor.ComponentShape
import app.fluxerhooks.ui.int
import app.fluxerhooks.ui.long
import app.fluxerhooks.ui.str
import app.fluxerhooks.ui.theme.BorderWidth
import app.fluxerhooks.ui.theme.Dc
import app.fluxerhooks.ui.theme.Shapes
import app.fluxerhooks.ui.tr
import coil3.compose.AsyncImage
import kotlinx.serialization.json.JsonObject

/** Rangée de boutons ou menu déroulant. */
@Composable
fun ActionRowPreview(row: JsonObject, scale: Float) {
    FlowRow(
        Modifier.padding(top = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (c in row.arr("components")) {
            if (c.int("type") == CT.BUTTON) ButtonPreview(c, scale) else SelectPreview(c, scale)
        }
    }
}

/**
 * Bouton : couleurs des boutons de Fluxer (marque, secondaire, succès, danger), coins de 8 dp, 32 dp
 * de haut. Un bouton lien s'ouvre ; un bouton interactif ne fait rien dans l'aperçu.
 */
@Composable
fun ButtonPreview(b: JsonObject, scale: Float) {
    val dc = Dc.c
    val uri = LocalUriHandler.current
    val style = b.int("style") ?: BS.SECONDARY
    val bg = when (style) {
        BS.PRIMARY, BS.PREMIUM -> dc.brand
        BS.SUCCESS -> dc.btnSuccess
        BS.DANGER -> dc.btnDanger
        else -> dc.btnSecondary
    }
    val disabled = b.bool("disabled") == true
    // boutons gris (secondaire, lien) : texte du thème, lisible en clair ; colorés : texte blanc
    val fg = if (style == BS.SECONDARY || style == BS.LINK || style !in BS.PRIMARY..BS.PREMIUM) dc.header else Color.White
    val label = b.str("label")?.takeIf { it.isNotEmpty() }
    Row(
        Modifier
            .heightIn(min = 32.dp)
            .clip(ComponentShape)
            .background(if (disabled) bg.copy(alpha = 0.5f) else bg)
            .border(BorderWidth, Color.White.copy(alpha = 0.08f), ComponentShape)
            .hand(!disabled && style == BS.LINK).clickable(enabled = !disabled && style == BS.LINK) { b.str("url")?.let { runCatching { uri.openUri(it) } } }
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        b.child("emoji")?.let { e ->
            ComponentEmoji(e, 18.dp)
            if (label != null) Spacer(Modifier.width(6.dp))
        }
        if (label != null) {
            Text(label, color = fg.copy(alpha = if (disabled) 0.6f else 1f), fontSize = (14 * scale).sp, fontWeight = FontWeight.Medium, maxLines = 1)
        }
        if (style == BS.LINK) {
            Spacer(Modifier.width(6.dp))
            Icon(Ic.OpenPage, null, tint = fg, modifier = Modifier.size(14.dp))
        }
        if (style == BS.PREMIUM) Text("💎 Premium", color = Color.White, fontSize = (14 * scale).sp)
    }
}

/** Émoji d'un composant : du serveur (médias de l'instance) ou standard. */
@Composable
fun ComponentEmoji(e: JsonObject, size: Dp) {
    val id = e.str("id")
    if (id != null) {
        AsyncImage(
            "${LocalMediaHost.current}/emojis/$id.webp?size=48&quality=lossless${if (e.bool("animated") == true) "&animated=true" else ""}",
            e.str("name"), modifier = Modifier.size(size),
        )
    } else {
        Text(e.str("name") ?: "", fontSize = (size.value * 0.8f).sp)
    }
}

@Composable
private fun SelectPreview(s: JsonObject, scale: Float) {
    val dc = Dc.c
    val default = s.arr("options").filter { it.bool("default") == true }.joinToString { it.str("label") ?: "" }
    val placeholder = s.str("placeholder")?.takeIf { it.isNotBlank() } ?: tr(
        when (s.int("type")) {
            CT.USER_SELECT -> "Sélectionne un utilisateur"
            CT.ROLE_SELECT -> "Sélectionne un rôle"
            CT.MENTIONABLE_SELECT -> "Sélectionne un utilisateur ou un rôle"
            CT.CHANNEL_SELECT -> "Sélectionne un salon"
            else -> "Fais un choix"
        },
    )
    val disabled = s.bool("disabled") == true
    Row(
        Modifier
            .widthIn(max = 400.dp)
            .fillMaxWidth()
            .heightIn(min = 40.dp)
            .clip(ComponentShape)
            .background(if (disabled) dc.bgTertiary.copy(alpha = 0.5f) else dc.bgTertiary)
            .border(BorderWidth, dc.divider, ComponentShape)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            default.ifEmpty { placeholder }, color = if (default.isEmpty()) dc.muted else dc.text,
            fontSize = (15 * scale).sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        Icon(Ic.Expand, null, tint = dc.interactive, modifier = Modifier.size(20.dp))
    }
}

/** Un composant Components V2, et ses enfants. */
@Composable
fun V2Component(c: JsonObject, resolver: MediaResolver, scale: Float) {
    val dc = Dc.c
    val text = TextStyle(fontSize = (16 * scale).sp, lineHeight = (22 * scale).sp)
    when (c.int("type")) {
        CT.TEXT_DISPLAY -> c.str("content")?.takeIf { it.isNotBlank() }?.let { Markdown(it, place = MdPlace.STANDARD, style = text) }
        CT.ACTION_ROW -> ActionRowPreview(c, scale)
        CT.SEPARATOR -> {
            val big = c.int("spacing") == 2
            Box(Modifier.fillMaxWidth().padding(vertical = if (big) 12.dp else 4.dp)) {
                if (c.bool("divider") != false) Box(Modifier.fillMaxWidth().height(1.dp).background(dc.divider))
            }
        }
        CT.MEDIA_GALLERY -> {
            val items = c.arr("items").filter { !it.child("media")?.str("url").isNullOrBlank() }
            if (items.isNotEmpty()) {
                MediaMosaic(items.map { MosaicItem(resolver.model(it.child("media")?.str("url")), it.bool("spoiler") == true, it.str("description")) })
            }
        }
        CT.FILE -> {
            val url = c.child("file")?.str("url")
            val f = resolver.file(url)
            FileCard(f?.str("name") ?: url?.removePrefix("attachment://")?.takeIf { it.isNotBlank() } ?: tr("fichier"), f?.long("size"), c.bool("spoiler") == true)
        }
        CT.SECTION -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                for (t in c.arr("components")) t.str("content")?.takeIf { it.isNotBlank() }?.let { Markdown(it, place = MdPlace.STANDARD, style = text) }
            }
            val acc = c.child("accessory")
            when (acc?.int("type")) {
                CT.THUMBNAIL -> acc.child("media")?.str("url")?.takeIf { it.isNotBlank() }?.let { url ->
                    Spoilerable(acc.bool("spoiler") == true, Modifier.size(85.dp).clip(Shapes.sm).background(dc.bgTertiary)) { extra ->
                        AsyncImage(resolver.model(url), acc.str("description"), contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().then(extra))
                    }
                }
                CT.BUTTON -> Box(Modifier.align(Alignment.CenterVertically)) { ButtonPreview(acc, scale) }
            }
        }
        CT.CONTAINER -> {
            val accent = c.long("accent_color")?.let { Color(0xFF000000 or it) }
            Spoilerable(c.bool("spoiler") == true, Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(vertical = 2.dp)) { extra ->
                // comme un embed de Fluxer : fond et bordure de l'embed, coins de 8 dp, barre d'accent
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(Shapes.md)
                        .background(dc.embedBg)
                        .border(BorderWidth, dc.embedBorder, Shapes.md)
                        .then(
                            if (accent != null) Modifier.drawBehind {
                                drawRoundRect(accent, size = Size(4.dp.toPx(), size.height), cornerRadius = CornerRadius(4.dp.toPx()))
                            } else Modifier,
                        )
                        .then(extra)
                        .padding(start = if (accent != null) 18.dp else 16.dp, end = 16.dp, top = 16.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    for (child in c.arr("components")) V2Component(child, resolver, scale)
                }
            }
        }
        else -> Text(tr("Composant non pris en charge ({0})", "0" to c.int("type")), color = dc.muted, fontSize = 12.sp)
    }
}
