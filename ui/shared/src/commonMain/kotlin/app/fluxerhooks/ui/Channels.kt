package app.fluxerhooks.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.fluxerhooks.ui.theme.BorderWidth
import app.fluxerhooks.ui.theme.Dc
import app.fluxerhooks.ui.theme.Shapes
import app.fluxerhooks.ui.theme.accent

/*
 * Choix d'un salon (repris de DiscoAppHooks, ui/Channels.kt) : champ qui montre le salon choisi avec
 * son icône, et feuille listant les salons par catégorie, avec recherche.
 */

/** Serveur du bot : nom et données (salons avec leurs tags de forum, rôles, émojis). */
data class BotGuild(val id: String, val name: String, val data: GuildInfo)

/** Icône d'un type de salon de Fluxer. */
fun channelIcon(kind: Int): ImageVector = when (kind) {
    2, 13 -> Ic.Voice
    5 -> Ic.Announcement
    15 -> Ic.Forum
    16 -> Ic.MediaChannel
    else -> Ic.Channel
}

/** Types de salons où un bot peut publier : texte, annonces, forum, média. */
fun isSendableChannel(kind: Int) = kind == 0 || kind == 5 || kind == 15 || kind == 16

@Composable
fun ChannelIcon(kind: Int, size: Dp = 20.dp, tint: Color = Dc.c.interactive) {
    Icon(channelIcon(kind), null, tint = tint, modifier = Modifier.size(size))
}

/** Salons où l'on peut publier, dans l'ordre de Fluxer (par catégorie). */
fun sendableChannels(channels: List<NamedItem>): List<Pair<String?, List<NamedItem>>> {
    val byParent = channels.filter { isSendableChannel(it.kind) }.groupBy { it.parentId }
    val categories = listOf<Pair<String?, String?>>(null to null) +
        channels.filter { it.kind == 4 }.sortedBy { it.position }.map { it.id to it.name }
    return categories.mapNotNull { (id, name) -> byParent[id]?.sortedBy { it.position }?.let { name to it } }
}

@Composable
fun ChannelPicker(
    label: String?,
    guild: BotGuild,
    selected: String?,
    onSelect: (NamedItem) -> Unit,
    placeholder: String = "Choisir un salon",
) {
    val dc = Dc.c
    var open by remember { mutableStateOf(false) }
    val current = guild.data.channels.firstOrNull { it.id == selected }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (label != null) FieldLabel(label)
        Row(
            Modifier.fillMaxWidth().clip(Shapes.md).background(dc.input).border(BorderWidth, dc.accent, Shapes.md)
                .hand().clickable { open = true }.padding(horizontal = 16.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (current != null) {
                ChannelIcon(current.kind, tint = dc.headerSecondary)
                Spacer(Modifier.width(10.dp))
            }
            Text(
                current?.name ?: tr(placeholder), color = if (current == null) dc.muted else dc.text, fontSize = 16.sp,
                modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Icon(Ic.Select, null, tint = dc.interactive)
        }
    }
    if (open) ChannelSheet(guild, selected, { open = false }) { onSelect(it); open = false }
}

@Composable
private fun ChannelSheet(guild: BotGuild, selected: String?, onDismiss: () -> Unit, onPick: (NamedItem) -> Unit) {
    val dc = Dc.c
    var query by remember { mutableStateOf("") }
    val q = query.trim().lowercase()
    val groups = remember(guild, q) {
        sendableChannels(guild.data.channels).mapNotNull { (cat, list) ->
            list.filter { q.isEmpty() || it.name.lowercase().contains(q) }.takeIf { it.isNotEmpty() }?.let { cat to it }
        }
    }
    DSheet(onDismiss) {
        Column(Modifier.fillMaxWidth().heightIn(max = 640.dp).padding(horizontal = 16.dp)) {
            Text(guild.name, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = 4.dp, bottom = 12.dp))
            DField(
                query, { query = it }, null, placeholder = "Rechercher un salon",
                leading = { Icon(Ic.Search, null, tint = dc.muted, modifier = Modifier.size(20.dp)) },
            )
            LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false), contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp)) {
                if (groups.isEmpty()) item { Hint("Aucun salon ne correspond.", Modifier.padding(12.dp)) }
                for ((cat, list) in groups) {
                    if (cat != null) item(key = "cat-$cat") {
                        Text(
                            cat.uppercase(), color = dc.muted, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(start = 8.dp, top = 14.dp, bottom = 4.dp),
                        )
                    }
                    items(list, key = { it.id }) { c ->
                        val sel = c.id == selected
                        Row(
                            Modifier.fillMaxWidth().clip(Shapes.sm)
                                .background(if (sel) dc.selected else Color.Transparent)
                                .hand().clickable { onPick(c) }.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ChannelIcon(c.kind, tint = if (sel) dc.header else dc.interactive)
                            Spacer(Modifier.width(12.dp))
                            Text(
                                c.name, color = if (sel) dc.header else dc.text, fontSize = 16.sp,
                                fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Medium,
                                modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                            if (sel) Icon(Ic.Check, null, tint = dc.brand, modifier = Modifier.size(20.dp))
                        }
                    }
                }
            }
        }
    }
}

/** Fichier Twemoji d'un émoji standard (sans le sélecteur de variante hors séquences ZWJ). */
fun twemojiCodepoints(emoji: String): String {
    val cps = buildList {
        var i = 0
        while (i < emoji.length) {
            val c = emoji[i]
            if (c.isHighSurrogate() && i + 1 < emoji.length) {
                add(((c.code - 0xD800) shl 10) + (emoji[i + 1].code - 0xDC00) + 0x10000); i += 2
            } else { add(c.code); i++ }
        }
    }
    val keep = if (0x200D in cps) cps else cps.filter { it != 0xFE0F }
    return keep.joinToString("-") { it.toString(16) }
}

/**
 * Tag de forum comme Fluxer le dessine (ForumTagPill) : pastille arrondie avec son émoji, texte
 * secondaire sur fond tertiaire ; choisi (sélecteur), aux couleurs de la marque. [small] : la liste
 * des tags d'un post.
 */
@Composable
fun ForumTagPill(tag: ForumTag, selected: Boolean, small: Boolean = false, modifier: Modifier = Modifier) {
    val dc = Dc.c
    val emoji = if (small) 14.dp else 16.dp
    Row(
        modifier
            .clip(Shapes.md)
            .background(if (selected) dc.brand else dc.bgTertiary)
            .padding(horizontal = if (small) 8.dp else 10.dp, vertical = if (small) 2.dp else 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val url = when {
            tag.emojiId != null -> "${LocalMediaHost.current}/emojis/${tag.emojiId}.webp?size=32&quality=lossless"
            !tag.emojiName.isNullOrEmpty() -> "${LocalStaticHost.current}/emoji/${twemojiCodepoints(tag.emojiName)}.svg?v=2"
            else -> null
        }
        if (url != null) {
            coil3.compose.AsyncImage(url, tag.emojiName, Modifier.size(emoji))
            Spacer(Modifier.width(4.dp))
        }
        Text(
            tag.name, color = if (selected) dc.brandText else dc.muted, maxLines = 1,
            fontSize = if (small) 12.sp else 13.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold,
        )
    }
}
