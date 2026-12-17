// Porté de DiscoAppHooks (ui/RichSheets.kt) : feuilles mentions et émojis des outils d'écriture,
// avec les données de Fluxer (émojis Twemoji de Fluxer, rôles / salons / émojis du serveur).
@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)

package app.fluxerhooks.ui.editor

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.fluxerhooks.ui.*
import app.fluxerhooks.ui.theme.Dc
import app.fluxerhooks.ui.theme.Shapes
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch

@Composable
private fun SheetFrame(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    DSheet(onDismiss) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.92f).padding(horizontal = 16.dp), content = content)
    }
}

/* ══ mentions ════════════════════════════════════════════════════════════ */

@Composable
private fun Collapsible(title: String, count: Int?, icon: ImageVector, initiallyOpen: Boolean, content: @Composable ColumnScope.() -> Unit) {
    val dc = Dc.c
    var open by remember(title) { mutableStateOf(initiallyOpen) }
    val rot by animateFloatAsState(if (open) 0f else -90f, label = "rot")
    Column(Modifier.fillMaxWidth().clip(Shapes.md).background(dc.bgSecondary).border(app.fluxerhooks.ui.theme.BorderWidth, dc.divider, Shapes.md)) {
        Row(
            Modifier.fillMaxWidth().hand().clickable { open = !open }.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, null, tint = dc.interactive, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Text(tr(title), color = dc.header, fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.weight(1f))
            if (count != null) Text("$count", color = dc.muted, fontSize = 13.sp)
            Icon(Ic.Expand, null, tint = dc.interactive, modifier = Modifier.padding(start = 6.dp).size(18.dp).rotate(rot))
        }
        AnimatedVisibility(open, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Column(Modifier.fillMaxWidth().padding(bottom = 6.dp), content = content)
        }
    }
}

@Composable
private fun MentionRow(label: String, sub: String?, color: Color?, leading: @Composable () -> Unit, onClick: () -> Unit) {
    val dc = Dc.c
    Row(
        Modifier.fillMaxWidth().hand().clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading()
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(label, color = color ?: dc.header, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (sub != null) Text(sub, color = dc.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun MentionIcon(icon: ImageVector, tint: Color = Dc.c.interactive) {
    Box(Modifier.size(32.dp).clip(CircleShape).background(Dc.c.bgTertiary), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp))
    }
}

private fun roleColor(c: Long): Color? = if (c == 0L) null else Color(0xFF000000 or c)

/** Types de salon de Fluxer (mêmes valeurs que l'API). */
private const val CATEGORY = 4

fun channelIcon(kind: Int): ImageVector = when (kind) {
    2, 13 -> Ic.Voice
    5 -> Ic.Announcement
    15, 16 -> Ic.Forum
    else -> Ic.Channel
}

/** Mentionner : générales, rôles, salons du serveur, ou saisie par ID. */
@Composable
fun MentionSheet(model: EditorModel, field: ActiveField, onDismiss: () -> Unit) {
    val dc = Dc.c
    var query by remember { mutableStateOf("") }
    val q = query.trim().lowercase()
    fun pick(text: String) {
        field.insert(text)
        onDismiss()
        field.focus()
    }
    LaunchedEffect(Unit) { model.loadGuild() }
    val g = model.guild
    SheetFrame(onDismiss) {
        Text(tr("Mentionner"), style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(10.dp))
        DField(
            query, { query = it }, null, placeholder = "Rechercher un rôle, un salon…",
            leading = { Icon(Ic.Search, null, tint = dc.muted, modifier = Modifier.size(20.dp)) },
        )
        Spacer(Modifier.height(12.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Collapsible("Mentions générales", null, Ic.Announcement, true) {
                    for ((t, sub) in listOf("@everyone" to "Notifie tout le monde dans le salon", "@here" to "Notifie les membres en ligne")) {
                        if (q.isEmpty() || t.contains(q)) MentionRow(t, sub, null, { MentionIcon(Ic.Users) }) { pick(t) }
                    }
                }
            }
            when {
                model.guildLoading && g == null -> item {
                    Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.Center) { CircularProgressIndicator(color = dc.brand) }
                }
                g == null -> item {
                    Column(Modifier.fillMaxWidth().clip(Shapes.md).background(dc.bgSecondary).border(app.fluxerhooks.ui.theme.BorderWidth, dc.divider, Shapes.md).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            ThingIcon(Ic.Bot, 36.dp)
                            Spacer(Modifier.width(10.dp))
                            Text(tr("Rôles et salons"), color = dc.header, fontWeight = FontWeight.Bold)
                        }
                        Hint(model.guildError ?: tr("Serveur non chargé."))
                        DButton("Réessayer", { model.loadGuild(refresh = true) }, kind = BtnKind.SECONDARY, small = true, icon = Ic.Redo)
                    }
                }
                else -> {
                    val roles = g.roles.filter { q.isEmpty() || it.name.lowercase().contains(q) }
                    item {
                        Collapsible("Rôles", roles.size, Ic.Shield, true) {
                            if (roles.isEmpty()) Hint("Aucun rôle", Modifier.padding(horizontal = 14.dp, vertical = 6.dp))
                            for (r in roles) {
                                val c = roleColor(r.color)
                                MentionRow("@${r.name}", null, c, { MentionIcon(Ic.Shield, c ?: dc.interactive) }) { pick("<@&${r.id}>") }
                            }
                        }
                    }
                    item {
                        val byCategory = g.channels.filter { it.kind != CATEGORY && (q.isEmpty() || it.name.lowercase().contains(q)) }.groupBy { it.parentId }
                        Collapsible("Salons", byCategory.values.sumOf { it.size }, Ic.Channel, q.isNotEmpty()) {
                            val categories = listOf<Pair<String?, String>>(null to "Sans catégorie") +
                                g.channels.filter { it.kind == CATEGORY }.map { it.id to it.name }
                            for ((cid, cname) in categories) {
                                val list = byCategory[cid] ?: continue
                                Text(tr(cname).uppercase(), color = dc.muted, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 14.dp, top = 8.dp, bottom = 2.dp))
                                for (c in list) MentionRow(c.name, null, null, { MentionIcon(channelIcon(c.kind)) }) { pick("<#${c.id}>") }
                            }
                        }
                    }
                }
            }
            item { ManualMention(::pick) }
        }
    }
}

@Composable
private fun ManualMention(pick: (String) -> Unit) {
    var kind by remember { mutableIntStateOf(0) }
    var id by remember { mutableStateOf("") }
    Collapsible("Saisie manuelle par ID", null, Ic.Hash, false) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Segmented(listOf(0 to "Membre", 1 to "Rôle", 2 to "Salon"), kind, { kind = it })
            DField(
                id, { id = it.filter(Char::isDigit) }, null, placeholder = "123456789012345678",
                keyboardType = androidx.compose.ui.text.input.KeyboardType.Number,
            )
            DButton("Insérer", { pick(when (kind) { 0 -> "<@$id>"; 1 -> "<@&$id>"; else -> "<#$id>" }) }, small = true, enabled = id.length >= 15)
        }
    }
}

/* ══ émojis ══════════════════════════════════════════════════════════════ */

/** Onglets du sélecteur : icônes pleines ; ceux du serveur ont le symbole de Fluxer, en bleu. */
private val categoryIcons = mapOf(
    "server" to Ic.Fluxer, "used" to Ic.EmojiUsed, "people" to Ic.EmojiPeople, "nature" to Ic.EmojiNature,
    "food" to Ic.EmojiFood, "activity" to Ic.EmojiActivity, "travel" to Ic.EmojiTravel,
    "objects" to Ic.EmojiObjects, "symbols" to Ic.EmojiSymbols, "flags" to Ic.EmojiFlags,
)

private val catalog: List<EmojiCategoryInfo> by lazy { Native.text?.emojiCatalog().orEmpty() }

/** Émoji choisi : standard (sans [id]) ou du serveur. */
data class PickedEmoji(val name: String, val id: String? = null, val animated: Boolean = false) {
    /** Tel qu'écrit dans un message. */
    val text: String get() = if (id != null) "<${if (animated) "a" else ""}:$name:$id>" else name
}

/** Feuille émojis des outils d'écriture : insère au curseur. */
@Composable
fun EmojiSheet(model: EditorModel, field: ActiveField, onDismiss: () -> Unit) {
    EmojiPickerSheet(model, onDismiss) { e ->
        field.insert(e.text)
        onDismiss()
        field.focus()
    }
}

/**
 * Sélecteur d'émojis : ceux du serveur (lus avec le bot ou le compte : Fluxer ne les donne pas aux
 * webhooks), ceux déjà présents dans les messages, puis tous les émojis de Fluxer par catégorie.
 */
@Composable
fun EmojiPickerSheet(model: EditorModel, onDismiss: () -> Unit, onPick: (PickedEmoji) -> Unit) {
    SheetFrame(onDismiss) { EmojiPicker(model, onPick) }
}

@Composable
fun EmojiPicker(model: EditorModel, onPick: (PickedEmoji) -> Unit) {
    LaunchedEffect(Unit) { model.loadGuild() }
    val guildEmojis = model.guild?.emojis.orEmpty()
    val used = remember(model.state, guildEmojis) { model.documentEmojis().filter { u -> guildEmojis.none { it.id == u.id } } }
    EmojiPickerContent(
        guildEmojis, used,
        serverHint = if (model.guild == null) (model.guildError ?: tr("Fluxer ne donne pas la liste des émojis d'un serveur aux webhooks : connecte ton bot ou ton compte pour les voir ici. Ceux déjà présents dans tes messages restent disponibles.")) else null,
        loading = model.guildLoading, onPick = onPick,
    )
}

/** Sélecteur d'émojis : ceux d'un serveur, ceux déjà utilisés, puis tous ceux de Fluxer. */
@Composable
fun EmojiPickerContent(
    guildEmojis: List<NamedItem>,
    used: List<NamedItem>,
    serverHint: String?,
    loading: Boolean,
    onPick: (PickedEmoji) -> Unit,
) {
    val dc = Dc.c
    var query by remember { mutableStateOf("") }
    val grid = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    val sections = remember(guildEmojis, used) {
        val out = mutableListOf<Pair<String, String>>()
        if (guildEmojis.isNotEmpty()) out += "server" to "Serveur"
        if (used.isNotEmpty()) out += "used" to "Dans tes messages"
        catalog.forEach { out += it.id to it.name }
        out
    }
    val serverCard = serverHint != null
    val headerIndex = remember(sections, serverCard) {
        var idx = if (serverCard) 1 else 0
        val map = mutableMapOf<String, Int>()
        if (guildEmojis.isNotEmpty()) { map["server"] = idx; idx += 1 + guildEmojis.size }
        if (used.isNotEmpty()) { map["used"] = idx; idx += 1 + used.size }
        catalog.forEach { map[it.id] = idx; idx += 1 + it.emojis.size }
        map
    }
    DField(
        query, { query = it }, null, placeholder = "Rechercher un émoji (:smile:)",
        leading = { Icon(Ic.Search, null, tint = dc.muted, modifier = Modifier.size(20.dp)) },
    )
    Spacer(Modifier.height(10.dp))
    if (query.isBlank()) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for ((id, name) in sections) {
                IconAction(
                    categoryIcons[id] ?: Ic.EmojiPeople, tr(name), { scope.launch { grid.animateScrollToItem(headerIndex[id] ?: 0) } },
                    tint = if (id == "server") app.fluxerhooks.ui.FluxerLogoBlue else dc.interactive, size = 40.dp,
                )
            }
        }
        Spacer(Modifier.height(6.dp))
    }
    val q = query.trim(':', ' ').lowercase()
    val results = remember(query) { if (query.isBlank()) emptyList() else Native.text?.searchEmojis(query, 120).orEmpty() }
    val customResults = (guildEmojis + used).filter { q.isNotEmpty() && it.name.lowercase().contains(q) }
    LazyVerticalGrid(GridCells.Adaptive(48.dp), state = grid, contentPadding = PaddingValues(bottom = 24.dp)) {
        if (query.isNotBlank()) {
            items(customResults, key = { "c" + it.id }) { e -> CustomEmojiCell(e) { onPick(PickedEmoji(e.name, e.id, e.animated)) } }
            items(results, key = { "s" + it.codepoints }) { e -> EmojiCell(e) { onPick(PickedEmoji(e.surrogates)) } }
            if (results.isEmpty() && customResults.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) { Hint("Aucun émoji trouvé.", Modifier.padding(12.dp)) }
            }
        } else {
            if (serverCard) item(span = { GridItemSpan(maxLineSpan) }, key = "server-card") {
                Column(
                    Modifier.padding(bottom = 6.dp).fillMaxWidth().clip(Shapes.md).background(dc.bgSecondary).border(app.fluxerhooks.ui.theme.BorderWidth, dc.divider, Shapes.md).padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(tr("Émojis de ton serveur"), color = dc.header, fontWeight = FontWeight.Bold)
                    Hint(serverHint.orEmpty())
                    if (loading) CircularProgressIndicator(Modifier.size(20.dp), color = dc.brand, strokeWidth = 2.dp)
                }
            }
            if (guildEmojis.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "h-server") { EmojiHeader("Serveur") }
                items(guildEmojis, key = { "g" + it.id }) { e -> CustomEmojiCell(e) { onPick(PickedEmoji(e.name, e.id, e.animated)) } }
            }
            if (used.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "h-used") { EmojiHeader("Dans tes messages") }
                items(used, key = { "u" + it.id }) { e -> CustomEmojiCell(e) { onPick(PickedEmoji(e.name, e.id, e.animated)) } }
            }
            for (cat in catalog) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "h-" + cat.id) { EmojiHeader(cat.name) }
                items(cat.emojis, key = { "e" + cat.id + it.codepoints }) { e -> EmojiCell(e) { onPick(PickedEmoji(e.surrogates)) } }
            }
        }
    }
}

@Composable
private fun EmojiHeader(name: String) {
    Text(tr(name).uppercase(), color = Dc.c.muted, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 4.dp, top = 12.dp, bottom = 4.dp))
}

/** Émoji standard : l'image Twemoji de Fluxer (comme son sélecteur). */
@Composable
private fun EmojiCell(e: EmojiInfo, onClick: () -> Unit) {
    val host = LocalStaticHost.current
    Box(Modifier.size(48.dp).clip(Shapes.sm).hand().clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        AsyncImage("$host/emoji/${e.codepoints}.svg?v=2", ":${e.name}:", modifier = Modifier.size(32.dp))
    }
}

@Composable
private fun CustomEmojiCell(e: NamedItem, onClick: () -> Unit) {
    val media = LocalMediaHost.current
    Box(Modifier.size(48.dp).clip(Shapes.sm).hand().clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        AsyncImage("$media/emojis/${e.id}.webp?size=64&quality=lossless${if (e.animated) "&animated=true" else ""}", e.name, modifier = Modifier.size(32.dp))
    }
}

/* ══ fichiers ════════════════════════════════════════════════════════════ */

private data class FileKind(val label: String, val icon: ImageVector, val pick: String, val matches: (String) -> Boolean)

private val fileKinds = listOf(
    FileKind("Tous", Ic.Files, "*/*") { true },
    FileKind("Images", Ic.Image, "image/*") { it.startsWith("image/") && it != "image/gif" },
    FileKind("GIF", Ic.Gif, "image/gif") { it == "image/gif" },
    FileKind("Vidéos", Ic.Video, "video/*") { it.startsWith("video/") },
    FileKind("Audio", Ic.Audio, "audio/*") { it.startsWith("audio/") },
    FileKind("Documents", Ic.File, "*/*") {
        it == "application/pdf" || it.startsWith("text/") || it.contains("document") || it.contains("sheet") ||
            it.contains("presentation") || it.contains("zip") || it.contains("rar") || it.contains("7z") || it == "application/json"
    },
)

private sealed class DropState {
    data object Idle : DropState()
    data class Loading(val name: String) : DropState()
    data class Success(val name: String, val detail: String) : DropState()
    data class Failed(val name: String, val detail: String) : DropState()
}

/** Fichiers joints au message du champ : liste, spoiler, retrait, et zone d'import. */
@Composable
fun FilesSheet(model: EditorModel, field: ActiveField, onDismiss: () -> Unit) {
    val dc = Dc.c
    val target = field.rich ?: return
    val i = target.messageIndex
    val files = model.messagesJson.getOrNull(i)?.arr("attachments").orEmpty()
    var tab by remember { mutableIntStateOf(0) }
    var state by remember { mutableStateOf<DropState>(DropState.Idle) }
    val scope = rememberCoroutineScope()
    val picker = rememberFilePicker { picked ->
        scope.launch {
            for (f in picked) {
                state = DropState.Loading(f.name)
                kotlinx.coroutines.delay(300)
                val error = model.attachFile(i, f)
                state = if (error == null) DropState.Success(f.name, "Joint au message") else DropState.Failed(f.name, error)
                kotlinx.coroutines.delay(if (error == null) 900 else 2600)
            }
            state = DropState.Idle
        }
    }
    SheetFrame(onDismiss) {
        Text(tr("Fichiers de {0}", "0" to (model.messageLabel(i))), style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(12.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            fileKinds.forEachIndexed { k, kind ->
                val sel = k == tab
                Row(
                    Modifier.clip(CircleShape).background(if (sel) dc.brand else dc.btnSecondary).hand().clickable { tab = k }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(kind.icon, null, tint = if (sel) dc.brandText else dc.header, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(tr(kind.label), color = if (sel) dc.brandText else dc.header, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        val kind = fileKinds[tab]
        val shown = files.withIndex().filter { kind.matches(it.value.str("mimeType").orEmpty()) }
        LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(shown.size, key = { shown[it].value.str("id") ?: it.toString() }) { k ->
                val (idx, f) = shown[k]
                val p = "/messages/$i/attachments/$idx"
                FileItem(f, onSpoiler = { model.setBool("$p/spoiler", it) }, onRemove = { model.remove(p) })
            }
            if (shown.isEmpty()) {
                item { Hint(if (tab == 0) "Aucun fichier dans ce message." else "Aucun fichier de ce type.", Modifier.padding(vertical = 4.dp)) }
            }
        }
        Spacer(Modifier.height(14.dp))
        DropZone(state, enabled = state is DropState.Idle && files.size < 10) { picker(kind.pick) }
        Spacer(Modifier.height(20.dp))
    }
}

@Composable
private fun DropZone(state: DropState, enabled: Boolean, onClick: () -> Unit) {
    val dc = Dc.c
    val color by androidx.compose.animation.animateColorAsState(
        when (state) {
            is DropState.Success -> dc.positive
            is DropState.Failed -> dc.danger
            else -> dc.brand
        },
        label = "border",
    )
    Box(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 168.dp)
            .clip(Shapes.lg)
            .background(color.copy(alpha = 0.06f))
            .drawBehind {
                val w = 1.5.dp.toPx()
                drawRoundRect(
                    color,
                    topLeft = androidx.compose.ui.geometry.Offset(w / 2, w / 2),
                    size = androidx.compose.ui.geometry.Size(size.width - w, size.height - w),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(12.dp.toPx()),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(
                        width = w,
                        pathEffect = if (state is DropState.Success) null else androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())),
                    ),
                )
            }
            .hand(enabled).clickable(enabled = enabled, onClick = onClick)
            .padding(20.dp),
        contentAlignment = Alignment.Center,
    ) {
        androidx.compose.animation.AnimatedContent(state, label = "drop") { st ->
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                when (st) {
                    DropState.Idle -> {
                        Icon(Ic.Upload, null, tint = dc.brand, modifier = Modifier.size(40.dp))
                        Spacer(Modifier.height(8.dp))
                        Text(tr("Importer un fichier"), color = dc.header, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
                        Spacer(Modifier.height(4.dp))
                        RotatingHint(
                            listOf(
                                "Images PNG, JPG, WEBP et GIF animés",
                                "Vidéos MP4, MOV, WEBM · Audio MP3, OGG, WAV",
                                "Documents PDF, TXT, ZIP… tous les types sont acceptés",
                                "Jusqu'à 10 fichiers par message",
                                "Images et vidéos s'affichent directement dans Fluxer",
                            ),
                        )
                    }
                    is DropState.Loading -> {
                        CircularProgressIndicator(color = dc.brand, strokeWidth = 3.dp, modifier = Modifier.size(36.dp))
                        Spacer(Modifier.height(10.dp))
                        Text(st.name, color = dc.header, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Hint("Copie dans l'app…")
                    }
                    is DropState.Success -> {
                        Icon(Ic.CheckCircle, null, tint = dc.positive, modifier = Modifier.size(40.dp))
                        Spacer(Modifier.height(8.dp))
                        Text(st.name, color = dc.header, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Hint(st.detail, color = dc.positive)
                    }
                    is DropState.Failed -> {
                        Icon(Ic.Error, null, tint = dc.danger, modifier = Modifier.size(40.dp))
                        Spacer(Modifier.height(8.dp))
                        Text(st.name, color = dc.header, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Hint(st.detail, color = dc.danger)
                    }
                }
            }
        }
    }
}

/** Sous-titre qui fait défiler ses lignes. */
@Composable
private fun RotatingHint(lines: List<String>) {
    var index by remember { mutableIntStateOf(0) }
    LaunchedEffect(lines) {
        while (true) {
            kotlinx.coroutines.delay(2600)
            index = (index + 1) % lines.size
        }
    }
    androidx.compose.animation.AnimatedContent(index, label = "hint") { i ->
        Text(tr(lines[i]), color = Dc.c.muted, fontSize = 14.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun FileItem(f: kotlinx.serialization.json.JsonObject, onSpoiler: (Boolean) -> Unit, onRemove: () -> Unit) {
    val dc = Dc.c
    val mime = f.str("mimeType").orEmpty()
    Row(
        Modifier.fillMaxWidth().clip(Shapes.md).background(dc.bgSecondary).padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(48.dp).clip(Shapes.sm).background(dc.bgTertiary), contentAlignment = Alignment.Center) {
            if (mime.startsWith("image/")) {
                val uri = f.str("uri").orEmpty()
                AsyncImage(if (uri.startsWith("/")) "file://$uri" else uri, null, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                Icon(
                    when {
                        mime.startsWith("video/") -> Ic.Video
                        mime.startsWith("audio/") -> Ic.Audio
                        else -> Ic.File
                    },
                    null, tint = dc.brand,
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(f.str("name") ?: "fichier", color = dc.header, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(f.long("size")?.let(::humanSize), if (f.bool("spoiler") == true) "Spoiler" else null).joinToString(" · "),
                color = dc.muted, fontSize = 12.sp, maxLines = 1,
            )
        }
        val on = f.bool("spoiler") == true
        IconAction(
            if (on) Ic.EyeSlash else Ic.Preview, if (on) "Retirer le spoiler" else "Mettre en spoiler", { onSpoiler(!on) },
            tint = if (on) dc.brand else dc.interactive, size = 36.dp,
        )
        IconAction(Ic.Close, "Retirer", onRemove, tint = dc.danger, size = 36.dp)
    }
}
