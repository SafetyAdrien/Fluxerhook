// Systèmes du bot (rôles par réaction, bienvenue, départ), repris de l'ancienne app
// (screens/BotSystemsPanel.tsx), dans la disposition et l'apparence des autres écrans.
@file:OptIn(ExperimentalLayoutApi::class)

package app.fluxerhooks.ui.profile

import app.fluxerhooks.ui.tr
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.fluxerhooks.ui.*
import app.fluxerhooks.ui.editor.PickedEmoji
import app.fluxerhooks.ui.editor.describe
import app.fluxerhooks.ui.theme.Dc
import app.fluxerhooks.ui.theme.Shapes
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

private data class KindInfo(val title: String, val text: String, val icon: ImageVector)

private fun kindInfo(kind: String) = when (kind) {
    "welcome" -> KindInfo(tr("Message de bienvenue"), tr("Le bot souhaite la bienvenue à chaque nouveau membre, dans le salon choisi."), Ic.Wave)
    "goodbye" -> KindInfo(tr("Message de départ"), tr("Le bot annonce le départ d'un membre dans le salon choisi."), Ic.Logout)
    else -> KindInfo(tr("Rôles par réaction"), tr("Le bot publie un message ; chaque réaction donne (ou retire) le rôle associé."), Ic.Shield)
}

private val modes = listOf("toggle" to "Ajouter et retirer", "add" to "Ajouter seulement", "unique" to "Un seul rôle")

private fun objects(json: String) = runCatching { (Lenient.parseToJsonElement(json) as JsonArray).mapNotNull { it as? JsonObject } }.getOrDefault(emptyList())

/** Couple émoji → rôle en cours d'édition. */
private data class Pair2(val emoji: PickedEmoji?, val roleId: String?, val roleName: String, val roleColor: Long?)

@Composable
fun BotSystemsContent(core: CoreApi, guilds: List<GuildRow>?) {
    val dc = Dc.c
    val scope = rememberCoroutineScope()
    var list by remember { mutableStateOf(objects(core.botSystemsJson())) }
    var editing by remember { mutableStateOf<Pair<String, JsonObject?>?>(null) }
    var confirmDelete by remember { mutableStateOf<JsonObject?>(null) }
    var newMenu by remember { mutableStateOf(false) }
    fun reload() { list = objects(core.botSystemsJson()) }
    editing?.let { (kind, initial) ->
        SystemEditor(core, guilds, kind, initial) { editing = null; reload() }
        return
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        DButton("Nouveau système", { newMenu = true }, icon = Ic.Add, modifier = Modifier.fillMaxWidth())
        if (list.isEmpty()) {
            Column(Modifier.fillMaxWidth().padding(vertical = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                ThingIcon(Ic.Bot, 64.dp, dc.bgSecondary, dc.interactive)
                Spacer(Modifier.height(12.dp))
                Text(tr("Aucun système"), style = MaterialTheme.typography.titleMedium)
                Hint("Rôles par réaction, message de bienvenue ou de départ : ton bot s'en occupe tant qu'il est en ligne.", Modifier.padding(top = 4.dp))
            }
        }
        for (s in list) key(s.str("id")) {
            val id = s.str("id").orEmpty()
            val enabled = s.bool("enabled") == true
            val info = kindInfo(s.str("kind").orEmpty())
            Column(
                Modifier.fillMaxWidth().clip(Shapes.md).background(dc.bgSecondary).border(app.fluxerhooks.ui.theme.BorderWidth, if (enabled) dc.brand else dc.divider, Shapes.md)
                    .hand().clickable { editing = s.str("kind").orEmpty() to s }.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(info.icon, null, tint = if (enabled) dc.brand else dc.muted, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(s.str("name").orEmpty(), color = dc.header, fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.weight(1f))
                    Switch(
                        enabled, { v -> scope.launch { runCatching { core.toggleBotSystem(id, v) }; reload() } }, modifier = Modifier.hand(),
                        colors = SwitchDefaults.colors(checkedTrackColor = dc.brand, checkedThumbColor = dc.brandText, checkedBorderColor = dc.brand),
                    )
                }
                Text("${info.title} · ${s.str("guildName") ?: "serveur"} › #${s.str("channelName") ?: s.str("channelId")}", color = dc.muted, fontSize = 13.sp)
                val pairs = s.arr("pairs")
                if (pairs.isNotEmpty()) Text(pairs.joinToString("  ") { p -> "${(p["emoji"] as? JsonObject)?.str("name")} ${p.str("roleName")}" }, color = dc.text, fontSize = 13.sp)
                Row {
                    Spacer(Modifier.weight(1f))
                    IconAction(Ic.Delete, "Supprimer", { confirmDelete = s }, tint = dc.danger, size = 36.dp)
                }
            }
        }
    }
    DMenu(newMenu, { newMenu = false }) {
        for (k in listOf("reaction-roles", "welcome", "goodbye")) {
            val info = kindInfo(k)
            DMenuItem(info.title, info.icon, { newMenu = false; editing = k to null })
        }
    }
    confirmDelete?.let { s ->
        ConfirmDialog(
            tr("Supprimer « {0} » ?", "0" to s.str("name")), "Le bot arrête ce système. Un message déjà publié reste dans le salon.", confirm = "Supprimer",
            onConfirm = { scope.launch { runCatching { core.deleteBotSystem(s.str("id").orEmpty()) }; reload() } }, onDismiss = { confirmDelete = null },
        )
    }
}

@Composable
private fun SystemEditor(core: CoreApi, guilds: List<GuildRow>?, kind: String, initial: JsonObject?, onDone: () -> Unit) {
    val dc = Dc.c
    val scope = rememberCoroutineScope()
    val toast = LocalToast.current
    val info = kindInfo(kind)
    val rr = kind == "reaction-roles"
    var name by remember { mutableStateOf(initial?.str("name").orEmpty()) }
    var guildId by remember { mutableStateOf(initial?.str("guildId")) }
    var channelId by remember { mutableStateOf(initial?.str("channelId")) }
    var mode by remember { mutableStateOf(initial?.str("mode") ?: "toggle") }
    var content by remember {
        mutableStateOf(
            initial?.str("content") ?: when (kind) {
                "welcome" -> "Bienvenue {user} sur **{server}** ! 👋"
                "goodbye" -> "{username} a quitté le serveur."
                else -> "**Choisis tes rôles**\nRéagis avec un émoji pour obtenir ou retirer le rôle correspondant."
            },
        )
    }
    var pairs by remember {
        mutableStateOf(
            initial?.arr("pairs")?.map { p ->
                val e = p["emoji"] as? JsonObject
                Pair2(e?.let { PickedEmoji(it.str("name").orEmpty(), it.str("id"), it.bool("animated") == true) }, p.str("roleId"), p.str("roleName").orEmpty(), p.long("roleColor"))
            } ?: listOf(Pair2(null, null, "", null)),
        )
    }
    val published = initial?.str("messageId") != null
    var source by remember { mutableStateOf("new") }
    var ref by remember { mutableStateOf("") }
    var data by remember { mutableStateOf<JsonObject?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var picker by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(guildId) {
        data = null
        val g = guildId ?: return@LaunchedEffect
        data = try { Lenient.parseToJsonElement(core.botGuildData(g)) as JsonObject } catch (e: CoreException) { error = describe(e); null }
    }
    // salons textuels et d'annonces seulement (le cœur renvoie aussi catégories, vocaux et forums)
    val channels = data?.arr("channels").orEmpty().filter { (it.int("type") ?: 0) == 0 || it.int("type") == 5 }
    val roles = data?.arr("roles").orEmpty()
    val emojis = data?.arr("emojis").orEmpty().map { NamedItem(it.str("id").orEmpty(), it.str("name").orEmpty(), animated = it.bool("animated") == true) }
    Column(
        Modifier.fillMaxWidth().clip(Shapes.md).background(dc.bgSecondary).border(app.fluxerhooks.ui.theme.BorderWidth, dc.divider, Shapes.md).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(info.icon, null, tint = dc.brand, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(8.dp))
            Text(if (initial != null) tr("Modifier « {0} »", "0" to (initial.str("name"))) else info.title, style = MaterialTheme.typography.titleMedium)
        }
        Hint(info.text)
        ErrorBox(error)
        DField(name, { name = it.take(60) }, "Nom", placeholder = info.title, maxLength = 60)
        DSelect("Serveur", guilds.orEmpty().map { it.id to it.name }, guildId, { guildId = it; channelId = null; pairs = listOf(Pair2(null, null, "", null)) }, placeholder = if (guilds == null) "Chargement…" else "Choisir un serveur")
        if (guildId != null) {
            DSelect("Salon", channels.map { it.str("id").orEmpty() to "#${it.str("name")}" }, channelId, { channelId = it }, placeholder = if (data == null) "Chargement…" else "Choisir un salon")
        }
        if (rr && guildId != null) {
            FieldLabel("Émojis et rôles")
            pairs.forEachIndexed { i, p ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(48.dp).clip(Shapes.md).background(dc.input).hand().clickable { picker = i },
                        contentAlignment = Alignment.Center,
                    ) {
                        val e = p.emoji
                        when {
                            e == null -> Icon(Ic.Emoji, tr("Choisir l'émoji"), tint = dc.muted)
                            e.id != null -> AsyncImage("${LocalMediaHost.current}/emojis/${e.id}.webp?size=64", e.name, Modifier.size(28.dp))
                            else -> Markdown(e.name, place = MdPlace.STANDARD)
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    DSelect(
                        null, roles.map { it.str("id").orEmpty() to it.str("name").orEmpty() }, p.roleId,
                        { v -> val r = roles.first { it.str("id") == v }; pairs = pairs.toMutableList().also { l -> l[i] = p.copy(roleId = v, roleName = r.str("name").orEmpty(), roleColor = r.long("color")) } },
                        modifier = Modifier.weight(1f), placeholder = "Choisir un rôle…",
                    )
                    IconAction(Ic.Close, "Retirer", { pairs = pairs.filterIndexed { j, _ -> j != i } }, size = 36.dp)
                }
            }
            DButton("Ajouter un rôle", { pairs = pairs + Pair2(null, null, "", null) }, icon = Ic.Add, kind = BtnKind.SECONDARY, small = true, enabled = pairs.size < 20)
            Segmented(modes, mode, { mode = it })
            if (!published) Segmented(listOf("new" to "Nouveau message", "existing" to "Message existant"), source, { source = it })
            if (!published && source == "existing") {
                DField(ref, { ref = it.trim() }, "Lien ou ID du message", placeholder = "Appui long sur le message → Copier le lien")
            } else {
                DField(content, { content = it }, if (published) "Texte du message publié" else "Texte du message", singleLine = false, minLines = 3, markdown = MdLevel.FULL)
            }
        }
        if (!rr) {
            DField(content, { content = it }, "Message", singleLine = false, minLines = 3, markdown = MdLevel.FULL)
            Hint("Variables : {user} (mention), {username} (nom), {server} (nom du serveur).")
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DButton("Annuler", onDone, kind = BtnKind.SECONDARY, modifier = Modifier.weight(1f))
            DButton(if (rr && !published) "Publier" else "Enregistrer", {
                val g = guildId ?: return@DButton
                val c = channelId ?: return@DButton
                busy = true; error = null
                val valid = pairs.filter { it.emoji != null && it.roleId != null }
                val json = JsonObject(
                    buildMap<String, JsonElement> {
                        initial?.let { putAll(it) }
                        put("id", JsonPrimitive(initial?.str("id").orEmpty()))
                        put("kind", JsonPrimitive(kind))
                        put("name", JsonPrimitive(name.trim().ifEmpty { info.title }))
                        put("enabled", JsonPrimitive(true))
                        put("guildId", JsonPrimitive(g))
                        guilds?.firstOrNull { it.id == g }?.let { put("guildName", JsonPrimitive(it.name)) }
                        put("channelId", JsonPrimitive(c))
                        channels.firstOrNull { it.str("id") == c }?.str("name")?.let { put("channelName", JsonPrimitive(it)) }
                        put("content", JsonPrimitive(content))
                        if (rr) {
                            put("mode", JsonPrimitive(mode))
                            put(
                                "pairs",
                                JsonArray(
                                    valid.map { p ->
                                        val e = p.emoji!!
                                        JsonObject(
                                            buildMap {
                                                put("emoji", JsonObject(buildMap {
                                                    put("name", JsonPrimitive(e.name))
                                                    e.id?.let { put("id", JsonPrimitive(it)) }
                                                    if (e.animated) put("animated", JsonPrimitive(true))
                                                }))
                                                put("roleId", JsonPrimitive(p.roleId!!))
                                                put("roleName", JsonPrimitive(p.roleName))
                                                p.roleColor?.let { put("roleColor", JsonPrimitive(it)) }
                                            },
                                        )
                                    },
                                ),
                            )
                        }
                    },
                )
                scope.launch {
                    try {
                        core.saveBotSystem(json.toString(), ref.takeIf { rr && !published && source == "existing" })
                        toast(tr("« {0} » activé", "0" to (name.trim().ifEmpty { info.title })))
                        onDone()
                    } catch (e: CoreException) {
                        error = describe(e)
                    } finally { busy = false }
                }
            }, icon = Ic.Check, loading = busy, enabled = guildId != null && channelId != null, modifier = Modifier.weight(1f))
        }
    }
    picker?.let { i ->
        DSheet({ picker = null }) {
            Column(Modifier.fillMaxWidth().fillMaxHeight(0.92f).padding(horizontal = 16.dp)) {
                app.fluxerhooks.ui.editor.EmojiPickerContent(emojis, emptyList(), serverHint = null, loading = false) { e ->
                    pairs = pairs.toMutableList().also { l -> l[i] = l[i].copy(emoji = e) }
                    picker = null
                }
            }
        }
    }
}
