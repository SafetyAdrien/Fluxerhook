package app.fluxerhooks.ui.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.fluxerhooks.ui.BtnKind
import app.fluxerhooks.ui.CoreApi
import app.fluxerhooks.ui.CoreException
import app.fluxerhooks.ui.DButton
import app.fluxerhooks.ui.DField
import app.fluxerhooks.ui.DSheet
import app.fluxerhooks.ui.ErrorBox
import app.fluxerhooks.ui.FieldLabel
import app.fluxerhooks.ui.Hint
import app.fluxerhooks.ui.Ic
import app.fluxerhooks.ui.Lenient
import app.fluxerhooks.ui.RemoteImage
import app.fluxerhooks.ui.Segmented
import app.fluxerhooks.ui.SectionTitle
import app.fluxerhooks.ui.arr
import app.fluxerhooks.ui.bool
import app.fluxerhooks.ui.hand
import app.fluxerhooks.ui.legacy.AppIcon
import app.fluxerhooks.ui.legacy.LocalLegacy
import app.fluxerhooks.ui.long
import app.fluxerhooks.ui.profile.ProfileModel
import app.fluxerhooks.ui.str
import app.fluxerhooks.ui.theme.Dc
import app.fluxerhooks.ui.theme.Shapes
import app.fluxerhooks.ui.tr
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

/*
 * « Mes serveurs » (ancienne app : BotBrowser) : choisir un webhook d'un salon de ses serveurs, avec
 * le compte Fluxer ou le bot. Logique commune aux deux interfaces.
 */

data class BrowseGuild(val id: String, val name: String, val iconUrl: String?, val role: String?)
data class BrowseChannel(val id: String, val name: String, val kind: Int, val parentId: String?, val archived: Boolean, val locked: Boolean, val group: String?, val indent: Boolean) {
    val isThread get() = kind in 10..12
    val isForum get() = kind == 15 || kind == 16
}
data class BrowseHook(val id: String, val name: String, val channelId: String, val avatarUrl: String?, val url: String)

val ROLE_LABELS = mapOf("owner" to "Propriétaire", "admin" to "Administrateur", "webhooks" to "Gère les webhooks", "member" to "Membre")

/** Icône d'un salon selon son type (fils compris). */
fun browseChannelIcon(kind: Int): ImageVector = when (kind) {
    5 -> Ic.Announcement
    15 -> Ic.Forum
    16 -> Ic.MediaChannel
    10, 11, 12 -> Ic.Thread
    else -> Ic.Channel
}

fun channelTypeLabel(kind: Int): String = when (kind) {
    5 -> "Annonces"
    15 -> "Forum"
    16 -> "Médias"
    10 -> "Fil d'annonces"
    11 -> "Fil public"
    12 -> "Fil privé"
    else -> "Salon textuel"
}

private fun objects(json: String, key: String? = null): List<JsonObject> = runCatching {
    val e = Lenient.parseToJsonElement(json)
    val arr = if (key == null) e as kotlinx.serialization.json.JsonArray else (e as JsonObject)[key] as? kotlinx.serialization.json.JsonArray
    arr.orEmpty().mapNotNull { it as? JsonObject }
}.getOrDefault(emptyList())

private fun hooks(o: List<JsonObject>) = o.map { BrowseHook(it.str("id").orEmpty(), it.str("name").orEmpty(), it.str("channelId").orEmpty(), it.str("avatarUrl"), it.str("url").orEmpty()) }

/** Salons rangés comme dans Fluxer : sans catégorie d'abord, puis par catégorie ; les fils sous leur salon. */
private fun orderChannels(channels: List<JsonObject>, threads: List<JsonObject>): List<BrowseChannel> {
    fun pos(o: JsonObject) = o.long("position") ?: 0
    val categories = channels.filter { (it.long("type") ?: 0) == 4L }.sortedBy(::pos)
    val usable = channels.filter { (it.long("type") ?: 0) in listOf(0L, 5L, 15L, 16L) }.sortedBy(::pos)
    val out = mutableListOf<BrowseChannel>()
    fun add(c: JsonObject, group: String?) {
        val id = c.str("id").orEmpty()
        out += BrowseChannel(id, c.str("name") ?: id, (c.long("type") ?: 0).toInt(), c.str("parent_id"), false, false, group, false)
        for (t in threads.filter { it.str("parent_id") == id }) {
            val meta = t["thread_metadata"] as? JsonObject
            out += BrowseChannel(
                t.str("id").orEmpty(), t.str("name") ?: t.str("id").orEmpty(), (t.long("type") ?: 11).toInt(), id,
                meta?.bool("archived") == true, meta?.bool("locked") == true, group, true,
            )
        }
    }
    usable.filter { c -> categories.none { it.str("id") == c.str("parent_id") } }.forEach { add(it, null) }
    for (cat in categories) usable.filter { it.str("parent_id") == cat.str("id") }.forEach { add(it, cat.str("name")) }
    return out
}

class ServerBrowserModel(private val core: CoreApi, private val editor: EditorModel, private val profile: ProfileModel, private val scope: CoroutineScope) {
    /** Source : le compte (false) ou le bot (true). */
    var bot by mutableStateOf(!profile.hasUser && profile.hasBot)
    var guilds by mutableStateOf<List<BrowseGuild>?>(null)
    var allGuilds by mutableStateOf(false)
    var guildId by mutableStateOf<String?>(null)
    var channels by mutableStateOf<List<BrowseChannel>?>(null)
    private var rawChannels = emptyList<JsonObject>()
    private var rawThreads = emptyList<JsonObject>()
    var guildHooks by mutableStateOf<List<BrowseHook>?>(null)
    var hooksError by mutableStateOf<String?>(null)
    var channelId by mutableStateOf<String?>(null)
    var channelHooks by mutableStateOf<List<BrowseHook>>(emptyList())
    var loading by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)

    val hasSource get() = profile.hasUser || profile.hasBot
    val managed get() = guilds.orEmpty().filter { it.role != "member" }
    val shownGuilds get() = if (allGuilds || bot) guilds.orEmpty() else managed
    val selected get() = channels?.firstOrNull { it.id == channelId }

    private fun run(block: suspend () -> Unit) {
        loading = true
        error = null
        scope.launch {
            try { block() } catch (e: CoreException) { error = e.message } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                error = tr("Réponse inattendue du serveur.")
            } finally { loading = false }
        }
    }

    fun load() {
        guildId = null; channelId = null; channels = null; guildHooks = null; channelHooks = emptyList()
        if (!hasSource) return
        allGuilds = bot
        // dernière liste connue tout de suite (remplie aussi par le chargement du profil), puis le réseau
        core.cachedViewJson("browse-guilds", bot)?.let { guilds = parseGuilds(it) }
        run { guilds = parseGuilds(core.browseGuilds(bot)) }
    }

    private fun parseGuilds(json: String) = objects(json).map { BrowseGuild(it.str("id").orEmpty(), it.str("name").orEmpty(), it.str("iconUrl"), it.str("role")) }

    private fun applyGuild(json: String) {
        val o = Lenient.parseToJsonElement(json) as JsonObject
        rawChannels = objects(o.toString(), "channels")
        rawThreads = objects(o.toString(), "threads")
        channels = orderChannels(rawChannels, rawThreads)
        guildHooks = (o["webhooks"] as? kotlinx.serialization.json.JsonArray)?.let { hooks(it.mapNotNull { e -> e as? JsonObject }) }
        hooksError = o.str("webhooksError")
    }

    fun switchSource(toBot: Boolean) {
        if (bot == toBot) return
        bot = toBot
        load()
    }

    fun pickGuild(id: String) {
        guildId = id; channelId = null; channels = null; guildHooks = null; hooksError = null; channelHooks = emptyList()
        core.cachedViewJson("browse-guild:$id", bot)?.let { runCatching { applyGuild(it) } }
        run {
            val json = core.browseGuild(bot, id)
            if (guildId == id) applyGuild(json)
        }
    }

    fun pickChannel(id: String) {
        channelId = id
        val ch = channels?.firstOrNull { it.id == id } ?: return
        val hookChannel = if (ch.isThread) ch.parentId ?: id else id
        val known = guildHooks
        fun apply(json: String) {
            val o = Lenient.parseToJsonElement(json) as JsonObject
            channelHooks = known?.filter { it.channelId == hookChannel } ?: hooks(objects(o.toString(), "webhooks"))
            val archived = objects(o.toString(), "archived").filter { a -> rawThreads.none { it.str("id") == a.str("id") } }
            if (archived.isNotEmpty()) {
                rawThreads = rawThreads + archived
                channels = orderChannels(rawChannels, rawThreads)
            }
        }
        core.cachedViewJson("browse-channel:$hookChannel", bot)?.let { runCatching { apply(it) } }
        run {
            val json = core.browseChannel(bot, hookChannel)
            if (channelId == id) apply(json)
        }
    }

    fun hookCount(channelId: String) = guildHooks?.count { it.channelId == channelId } ?: 0

    /** Crée un webhook dans le salon choisi et l'ajoute à la liste. */
    fun create(name: String) {
        val ch = selected ?: return
        val target = if (ch.isThread) ch.parentId ?: ch.id else ch.id
        run {
            val o = Lenient.parseToJsonElement(core.createChannelWebhook(bot, target, name)) as JsonObject
            val h = hooks(listOf(o)).first()
            channelHooks = channelHooks + h
            guildHooks = guildHooks?.plus(h)
        }
    }

    /**
     * Utilise un webhook : à la place des webhooks de l'éditeur ([replace]), ou en plus. Un fil
     * choisi devient la destination de chaque message.
     */
    fun use(h: BrowseHook, replace: Boolean, onDone: (String) -> Unit) {
        val thread = selected?.takeIf { it.isThread }
        val done = {
            thread?.let { t -> editor.state.messages.indices.forEach { editor.setThreadText(it, "thread_id", t.id) } }
            onDone(
                tr("Webhook « {0} » sélectionné", "0" to h.name) + (thread?.let { " · " + tr("fil « {0} »", "0" to it.name) } ?: "") + ".",
            )
        }
        if (replace) {
            val bots = editor.state.targets.filter { it.url.trim().startsWith("bot:") }
            val list = listOf(WebhookTarget(url = h.url)) + bots
            editor.setJson("/targets", list.joinToString(",", "[", "]") { EditorJson.encodeToString(WebhookTarget.serializer(), it) })
            editor.ensureTargetInfo()
            done()
        } else {
            editor.addTarget(h.url, onOk = { done() }, onError = { error = it })
        }
    }
}

/* ── champ de choix avec liste (icônes, sous-titres, catégories) ─────────── */

data class PickOption(val value: String, val label: String, val subtitle: String? = null, val group: String? = null, val indent: Boolean = false, val icon: ImageVector? = null, val imageUrl: String? = null)

/** Champ qui ouvre une liste de choix (serveurs, salons) ; même rôle dans les deux interfaces. */
@Composable
fun PickField(label: String?, placeholder: String, value: String?, options: List<PickOption>, onChange: (String) -> Unit, loading: Boolean = false, emptyText: String = "Aucun élément") {
    val dc = Dc.c
    val legacy = LocalLegacy.current
    var open by remember { mutableStateOf(false) }
    val current = options.firstOrNull { it.value == value }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(if (legacy != null) 5.dp else 8.dp)) {
        if (label != null) FieldLabel(label)
        val shape = if (legacy != null) RoundedCornerShape(legacy.radiusSm) else Shapes.md
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = if (legacy != null) 48.dp else 46.dp)
                .clip(shape)
                .background(if (legacy != null) (if (app.fluxerhooks.ui.legacy.LocalLegacySurface2.current) legacy.surface else legacy.surface2) else dc.input)
                .then(if (legacy == null) Modifier.border(app.fluxerhooks.ui.theme.BorderWidth, dc.divider, Shapes.md) else Modifier)
                .hand().clickable { open = true }
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (current != null) OptionLead(current)
            Column(Modifier.weight(1f)) {
                Text(current?.label ?: tr(placeholder), color = if (current == null) legacy?.textFaint ?: dc.muted else legacy?.text ?: dc.text, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                current?.subtitle?.let { Text(tr(it), color = legacy?.textMuted ?: dc.muted, fontSize = 12.sp, maxLines = 1) }
            }
            if (loading) CircularProgressIndicator(Modifier.size(18.dp), color = legacy?.accent ?: dc.brand, strokeWidth = 2.dp)
            else AppIcon(Ic.Select, null, legacy?.textMuted ?: dc.interactive, 20.dp)
        }
    }
    if (open) {
        DSheet({ open = false }) {
            Text(tr(label ?: placeholder), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            if (options.isEmpty()) Hint(emptyText, Modifier.padding(16.dp))
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 560.dp).padding(bottom = 16.dp)) {
                var lastGroup: String? = null
                val rows = options.map { o -> val header = o.group != lastGroup && o.group != null; lastGroup = o.group; o to header }
                items(rows, key = { it.first.value }) { (o, header) ->
                    Column {
                        if (header) SectionTitle(o.group!!, Modifier.padding(start = 16.dp, top = 10.dp, bottom = 4.dp))
                        Row(
                            Modifier.fillMaxWidth().hand().clickable { open = false; onChange(o.value) }
                                .background(if (o.value == value) (legacy?.accentSoft ?: dc.selected) else androidx.compose.ui.graphics.Color.Transparent)
                                .padding(start = if (o.indent) 40.dp else 16.dp, end = 16.dp, top = 10.dp, bottom = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            OptionLead(o)
                            Column(Modifier.weight(1f)) {
                                Text(o.label, color = legacy?.text ?: dc.header, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                o.subtitle?.let { Text(tr(it), color = legacy?.textMuted ?: dc.muted, fontSize = 12.sp, maxLines = 1) }
                            }
                            if (o.value == value) AppIcon(Ic.Check, null, legacy?.accent ?: dc.brand, 20.dp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OptionLead(o: PickOption) {
    val dc = Dc.c
    val legacy = LocalLegacy.current
    when {
        o.imageUrl != null || (o.icon == null) -> {
            Box(Modifier.size(32.dp).clip(RoundedCornerShape(9.dp)).background(legacy?.accent ?: dc.brand), contentAlignment = Alignment.Center) {
                Text(o.label.firstOrNull()?.uppercase() ?: "?", color = androidx.compose.ui.graphics.Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                if (o.imageUrl != null) RemoteImage(o.imageUrl, Modifier.size(32.dp), androidx.compose.ui.layout.ContentScale.Crop)
            }
        }
        else -> AppIcon(o.icon, null, legacy?.textMuted ?: dc.interactive, 20.dp)
    }
}

/* ── interface actuelle : feuille « Parcourir mes serveurs » ─────────────── */

/** Choisir un webhook d'un de ses serveurs (interface actuelle). */
@Composable
fun ServerBrowserSheet(core: CoreApi, editor: EditorModel, profile: ProfileModel, onDismiss: () -> Unit) {
    val scope = app.fluxerhooks.ui.rememberSafeScope()
    val m = remember { ServerBrowserModel(core, editor, profile, scope) }
    LaunchedEffect(Unit) { m.load() }
    DSheet(onDismiss) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(tr("Mes serveurs"), style = MaterialTheme.typography.titleLarge)
            ServerBrowserBody(m, editor, onOpenAccount = null, onDone = { editor.notice = Notice(true, it); onDismiss() })
        }
    }
}

/** Contenu commun : source, serveur, salon, webhooks. */
@Composable
fun ServerBrowserBody(m: ServerBrowserModel, editor: EditorModel, onOpenAccount: (() -> Unit)?, onDone: (String) -> Unit) {
    val dc = Dc.c
    val legacy = LocalLegacy.current
    if (!m.hasSource) {
        Hint("Pour parcourir tes serveurs et salons, connecte ton compte Fluxer ou le token d’un bot.")
        if (onOpenAccount != null) DButton("Se connecter à mon compte Fluxer", onOpenAccount, icon = Ic.Account, modifier = Modifier.fillMaxWidth())
        Hint("Pour utiliser un bot, colle son token dans la carte « Bot Fluxer » de l’éditeur.")
        return
    }
    if (m.hasSource && editor.core.hasUser() && editor.core.hasBotToken()) {
        Segmented(listOf(false to "Mon compte", true to "Bot"), m.bot, { m.switchSource(it) })
    }
    ErrorBox(m.error)
    PickField(
        if (m.allGuilds || m.bot) "Serveur" else "Serveur que tu administres", "Choisir un serveur", m.guildId,
        m.shownGuilds.map { PickOption(it.id, it.name, it.role?.let { r -> ROLE_LABELS[r] }, imageUrl = it.iconUrl) },
        { m.pickGuild(it) }, loading = m.loading && m.guilds == null,
        emptyText = if (m.allGuilds) "Aucun serveur" else "Aucun serveur administré : affiche tous tes serveurs.",
    )
    if (!m.bot && m.guilds.orEmpty().size > m.managed.size) {
        Segmented(
            listOf(false to tr("Ceux que j’administre ({0})", "0" to m.managed.size), true to tr("Tous mes serveurs ({0})", "0" to m.guilds.orEmpty().size)),
            m.allGuilds, { m.allGuilds = it },
        )
    }
    if (m.guildId != null) {
        PickField(
            "Salon, thread ou post", "Choisir un salon", m.channelId,
            m.channels.orEmpty().map { c ->
                PickOption(
                    c.id, c.name,
                    when {
                        c.isThread && c.archived -> "Archivé · sera désarchivé à l’envoi"
                        c.isThread && c.locked -> "Verrouillé"
                        c.isThread -> channelTypeLabel(c.kind)
                        else -> tr(channelTypeLabel(c.kind)) + (m.hookCount(c.id).takeIf { it > 0 }?.let { n -> " · " + tr(if (n > 1) "{0} webhooks" else "{0} webhook", "0" to n) } ?: "")
                    },
                    group = c.group, indent = c.indent, icon = browseChannelIcon(c.kind),
                )
            },
            { m.pickChannel(it) }, loading = m.loading && m.channels == null,
            emptyText = "Aucun salon accessible (permissions « Voir le salon » et « Gérer les webhooks » requises).",
        )
    }
    val sel = m.selected
    val list = if (sel == null) m.guildHooks.orEmpty() else m.channelHooks
    if (m.guildId != null && (sel != null || m.guildHooks != null || m.hooksError != null)) {
        SectionTitle(if (sel == null) "Webhooks du serveur" else "Webhooks du salon")
        if (sel == null && m.hooksError != null) Hint("Webhooks du serveur inaccessibles : choisis un salon pour voir les siens.")
        if (list.isEmpty() && !m.loading) Hint(if (sel == null) "Aucun webhook dans ce serveur." else "Aucun webhook dans ce salon : crée-en un ci-dessous.")
        for (h in list) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                app.fluxerhooks.ui.Avatar(h.avatarUrl, 34.dp)
                Column(Modifier.weight(1f)) {
                    Text(h.name, color = legacy?.text ?: dc.header, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (sel == null) m.channels?.firstOrNull { it.id == h.channelId }?.let { Text("#" + it.name, color = legacy?.textMuted ?: dc.muted, fontSize = 12.sp, maxLines = 1) }
                }
                DButton("Utiliser", { m.use(h, replace = true, onDone) }, small = true)
                DButton("", { m.use(h, replace = false, onDone) }, icon = Ic.Add, kind = BtnKind.SECONDARY, small = true)
            }
        }
        if (sel != null) {
            var name by remember(sel.id) { mutableStateOf("FluxerHooks") }
            Spacer(Modifier.width(1.dp))
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f)) { DField(name, { name = it.take(80) }, "Nouveau webhook", placeholder = "FluxerHooks") }
                DButton("Créer", { m.create(name) }, icon = Ic.Add, loading = m.loading, enabled = name.isNotBlank())
            }
        }
    }
}
