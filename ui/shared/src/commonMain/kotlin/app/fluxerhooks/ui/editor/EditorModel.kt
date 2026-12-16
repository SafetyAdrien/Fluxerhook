package app.fluxerhooks.ui.editor

import app.fluxerhooks.ui.tr
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.fluxerhooks.ui.CoreApi
import app.fluxerhooks.ui.CoreException
import app.fluxerhooks.ui.DocState
import app.fluxerhooks.ui.DocumentOps
import app.fluxerhooks.ui.Issue
import app.fluxerhooks.ui.SendOutcome
import app.fluxerhooks.ui.Severity
import app.fluxerhooks.ui.arr
import app.fluxerhooks.ui.str
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Résultat d'une action, affiché en notification. */
data class Notice(val ok: Boolean, val text: String)

enum class SendStatus { PENDING, RUNNING, OK, ERROR }

/** Un envoi (message → destination) de la feuille d'envoi. */
data class SendRow(
    val messageId: String,
    val messageIndex: Int,
    val targetId: String,
    val targetName: String,
    val status: SendStatus = SendStatus.PENDING,
    val detail: String? = null,
    val edited: Boolean = false,
    val result: SendOutcome? = null,
)

val PrettyJson = kotlinx.serialization.json.Json { prettyPrint = true; prettyPrintIndent = "  " }

private val EmptyRoot = kotlinx.serialization.json.JsonObject(emptyMap())

/**
 * Nouvel état dont les éléments égaux à ceux de [old] (même id) sont les objets de [old] : Compose
 * compare les paramètres par identité, il saute ainsi les messages, embeds et destinations inchangés.
 */
internal fun share(old: EditorState, new: EditorState): EditorState {
    if (old == new) return old
    val oldMessages = old.messages.associateBy { it.id }
    val messages = new.messages.map { m ->
        val o = oldMessages[m.id]
        when {
            o == null -> m
            o == m -> o
            else -> {
                val oldEmbeds = o.embeds.associateBy { it.id }
                m.copy(embeds = m.embeds.map { e -> oldEmbeds[e.id]?.takeIf { it == e } ?: e })
            }
        }
    }
    val oldTargets = old.targets.associateBy { it.id }
    val targets = new.targets.map { t -> oldTargets[t.id]?.takeIf { it == t } ?: t }
    fun <T> same(a: List<T>, b: List<T>) = a.size == b.size && a.indices.all { a[it] === b[it] }
    return EditorState(
        targets = if (same(targets, old.targets)) old.targets else targets,
        messages = if (same(messages, old.messages)) old.messages else messages,
    )
}

/**
 * Profils de webhooks lus en arrière-plan, par adresse : ceux des destinations ajoutées sans profil
 * (anciennes versions, import), sans toucher au document ni à l'historique.
 */
val fetchedWebhookInfo = androidx.compose.runtime.mutableStateMapOf<String, kotlinx.serialization.json.JsonObject>()

/** Profil d'une destination : lu à l'ajout, sinon en arrière-plan. */
fun infoOf(t: WebhookTarget): kotlinx.serialization.json.JsonObject? =
    (t.info as? kotlinx.serialization.json.JsonObject) ?: fetchedWebhookInfo[t.url.trim()]

/** ID du webhook (profil, ou adresse), pour son avatar par défaut. */
fun webhookId(t: WebhookTarget): String? = infoOf(t)?.str("id") ?: Regex("""webhooks/(\d+)""").find(t.url)?.groupValues?.get(1)

/** Nom d'une destination : celui du webhook s'il est connu, sinon l'adresse raccourcie. */
fun targetName(t: WebhookTarget): String {
    infoOf(t)?.str("name")?.takeIf { it.isNotBlank() }?.let { return it }
    val u = t.url.trim()
    if (u.startsWith("bot:")) return tr("Bot · salon {0}", "0" to (u.removePrefix("bot:")))
    val m = Regex("""webhooks/(\d+)""").find(u)
    return m?.let { tr("Webhook {0}", "0" to (it.groupValues[1].takeLast(6))) } ?: u.take(40)
}

/**
 * Éditeur, côté interface : relit l'état produit par le cœur Rust après chaque opération
 * (document, annuler / rétablir, problèmes), comme l'AppViewModel de DiscoAppHooks.
 * Toute la logique d'édition (chemins JSON Pointer, historique, validation) est dans le cœur.
 */
class EditorModel(val core: CoreApi, private val scope: CoroutineScope) : DocumentOps {
    /*
     * Performances : chaque frappe renvoie tout le document. Il n'est lu qu'une fois (un seul
     * analyse JSON), et ce qui n'a pas changé garde le même objet (messages, embeds, destinations,
     * noms, problèmes) : Compose ne redessine que la partie modifiée, au lieu de tout l'éditeur.
     */
    private var doc: DocState = core.doc()

    /** Document décodé ; les éléments inchangés restent les mêmes objets d'une frappe à l'autre. */
    var state by mutableStateOf(EditorState())
        private set

    /** JSON du document (relu seulement quand la révision change). */
    private var root by mutableStateOf(EmptyRoot)

    /** Noms donnés aux messages (`_name`) : ne change pas quand on tape dans un message. */
    private var names by mutableStateOf<List<String>>(emptyList())

    private var sharedMessages: List<kotlinx.serialization.json.JsonObject> = emptyList()
    private var sharedFrom: kotlinx.serialization.json.JsonObject? = null

    /** Messages du document en JSON (aperçu) ; ceux qui n'ont pas changé gardent le même objet. */
    val messagesJson: List<kotlinx.serialization.json.JsonObject>
        get() {
            val r = root
            if (r !== sharedFrom) {
                val next = r.arr("messages")
                val old = sharedMessages
                sharedMessages = next.mapIndexed { i, m -> old.getOrNull(i)?.takeIf { it == m } ?: m }
                sharedFrom = r
            }
            return sharedMessages
        }

    var canUndo by mutableStateOf(doc.canUndo)
        private set
    var canRedo by mutableStateOf(doc.canRedo)
        private set

    /** Problèmes par chemin (`/messages/0/embeds/1/title`). */
    var issues by mutableStateOf(group(doc.issues))
        private set
    val errorCount get() = issues.values.sumOf { l -> l.count { it.severity == Severity.ERROR } }
    val warningCount get() = issues.values.sumOf { l -> l.count { it.severity == Severity.WARNING } }

    /** Message en cours d'envoi (« all » : tous). */
    var busy by mutableStateOf<String?>(null)
        private set

    /** Dernier envoi de chaque message (par id), pour cette session. */
    var sent by mutableStateOf<Map<String, SendOutcome>>(emptyMap())
        private set

    var notice by mutableStateOf<Notice?>(null)

    /** Lit le document (une seule analyse JSON) et garde les éléments inchangés. */
    private fun read(d: DocState) {
        val r = runCatching { app.fluxerhooks.ui.Lenient.parseToJsonElement(d.json) as kotlinx.serialization.json.JsonObject }.getOrNull()
        val decoded = r?.let { runCatching { EditorJson.decodeFromJsonElement(EditorState.serializer(), it) }.getOrNull() } ?: EditorState()
        state = share(state, decoded)
        root = r ?: EmptyRoot
        names = r?.arr("messages").orEmpty().map { it.str("_name").orEmpty() }
        setIssues(d.issues)
    }

    /*
     * Éléments tout juste ajoutés (message, embed, champ, composant…), comme DiscoAppHooks : ils
     * arrivent vides, leurs erreurs n'apparaissent qu'une fois qu'on y touche. Message : par id ;
     * élément : par chemin, tant que son JSON n'a pas changé. L'envoi, lui, voit tous les problèmes.
     */
    private val freshMessages = mutableMapOf<String, kotlinx.serialization.json.JsonObject>()
    private val freshItems = mutableMapOf<String, kotlinx.serialization.json.JsonElement>()
    private var rawIssues: List<Issue> = doc.issues

    /** Tous les problèmes, éléments neufs compris (feuille d'envoi). */
    var allIssues by mutableStateOf(group(doc.issues))
        private set

    // après toutes les propriétés que la lecture du document remplit
    init {
        read(doc)
    }

    private fun setIssues(list: List<Issue>) {
        rawIssues = list
        allIssues = group(list)
        refilter()
    }

    /** Élément du document à un chemin JSON Pointer. */
    private fun at(path: String): kotlinx.serialization.json.JsonElement? {
        var e: kotlinx.serialization.json.JsonElement = root
        for (t in path.trim('/').split('/').filter { it.isNotEmpty() }) {
            val k = t.replace("~1", "/").replace("~0", "~")
            e = when (e) {
                is kotlinx.serialization.json.JsonObject -> e[k] ?: return null
                is kotlinx.serialization.json.JsonArray -> e.getOrNull(k.toIntOrNull() ?: return null) ?: return null
                else -> return null
            }
        }
        return e
    }

    private fun refilter() {
        val msgs = root.arr("messages")
        freshMessages.entries.removeAll { (id, json) -> msgs.firstOrNull { it.str("id") == id } != json }
        freshItems.entries.removeAll { (path, json) -> at(path) != json }
        val hidden = msgs.mapIndexedNotNull { i, m -> if (m.str("id") in freshMessages) "/messages/$i" else null } + freshItems.keys
        val shown = if (hidden.isEmpty()) rawIssues else rawIssues.filter { iss -> hidden.none { iss.path == it || iss.path.startsWith("$it/") } }
        issues = group(shown)
    }

    private fun group(list: List<Issue>) = list.groupBy { it.path }

    /** Exécute une opération du cœur et adopte l'état qu'elle renvoie. */
    private fun apply(op: () -> DocState) {
        tryApply(op)?.let { notice = Notice(false, it) }
    }

    /** Comme [apply], mais rend l'erreur (texte) au lieu de l'afficher : pour les dialogues. */
    fun tryApply(op: () -> DocState): String? {
        val next = try {
            op()
        } catch (e: CoreException) {
            return describe(e)
        }
        adopt(next)
        return null
    }

    private fun adopt(next: DocState) {
        if (next.revision != doc.revision) read(next) else setIssues(next.issues)
        doc = next
        canUndo = next.canUndo
        canRedo = next.canRedo
    }

    /* ---------- Opérations par chemin (DocumentOps) ---------- */

    override fun setText(path: String, text: String) = apply { core.docSetText(path, text) }
    override fun move(arrayPath: String, from: Int, to: Int) = apply { core.docMove(arrayPath, from, to) }

    fun setBool(path: String, value: Boolean) = apply { core.docSetJson(path, value.toString()) }
    fun setNumber(path: String, value: Long?) = apply { core.docSetJson(path, value?.toString() ?: "null") }
    fun setJson(path: String, json: String) = apply { core.docSetJson(path, json) }
    fun remove(path: String) = apply { core.docRemove(path) }
    fun insert(arrayPath: String, kind: String, index: Long = -1) {
        apply { core.docInsert(arrayPath, kind, index) }
        // élément neuf : ses erreurs attendent qu'on y touche
        val list = at(arrayPath) as? kotlinx.serialization.json.JsonArray ?: return
        val i = if (index < 0) list.size - 1 else index.toInt().coerceAtMost(list.size - 1)
        list.getOrNull(i)?.let { freshItems["$arrayPath/$i"] = it; refilter() }
    }

    /** « Ajouter un message » : standard ou Components V2 (DiscoAppHooks), avec le profil commun. */
    fun addMessage(componentsV2: Boolean) {
        val before = state.messages.map { it.id }.toSet()
        apply { core.docAddMessage(componentsV2) }
        for (m in root.arr("messages")) {
            val id = m.str("id") ?: continue
            if (id !in before) freshMessages[id] = m
        }
        refilter()
    }
    /** Nouveau message classique, sondage déjà prêt (question et deux réponses à remplir). */
    fun addPollMessage() {
        addMessage(false)
        val i = state.messages.lastIndex
        if (i >= 0) setJson("/messages/$i/poll", newPollJson())
    }
    fun duplicate(path: String) = apply { core.docDuplicate(path) }
    fun reorder(arrayPath: String, ids: List<String>) = apply { core.docReorder(arrayPath, ids) }
    fun undo() = apply { core.docUndo() }
    /** Étapes de l'historique (JSON du cœur). */
    fun historyJson(): String = core.docHistoryJson()
    fun goTo(offset: Long) = apply { core.docGoTo(offset) }
    fun clearHistory() = apply { core.docClearHistory() }
    fun redo() = apply { core.docRedo() }
    fun reset() = apply { core.docReset() }
    fun setProfile(key: String, text: String) = apply { core.docSetProfile(key, text) }
    /** Titre du post (`thread_name`) ou fil existant (`thread_id`) : le mode d'envoi suit les champs. */
    fun setThreadText(index: Int, key: String, text: String) = apply { core.docSetThreadText(index, key, text) }
    fun import(text: String) = apply { core.docImport(text) }

    /* ---------- Composants (Components V2, boutons et menus) ---------- */

    /** Convertit le message en Components V2 (annulable). */
    fun convertToV2(index: Int) = apply { core.docConvertToV2(index) }
    fun wrapInContainer(path: String) = apply { core.docWrapInContainer(path) }
    /** Déplace un composant dans une autre liste (-1 : à la fin). */
    fun relocate(from: String, toArray: String, index: Long) = apply { core.docRelocate(from, toArray, index) }
    /** Remplace l'élément par un composant neuf (`thumbnail`, `button_link`…). */
    fun setTemplate(path: String, kind: String) {
        val json = app.fluxerhooks.ui.Native.app?.componentTemplate(kind) ?: return
        apply { core.docSetJson(path, json) }
    }
    fun setObject(path: String, o: kotlinx.serialization.json.JsonObject) = apply { core.docSetJson(path, o.toString()) }
    fun export(includeTargets: Boolean) = core.docExport(includeTargets)

    /* ---------- Dialogues (import, JSON, nom, message envoyé) ---------- */

    fun importText(text: String): String? = tryApply { core.docImport(text) }
    /** Charge une sauvegarde dans l'éditeur (annulable). */
    fun loadBackup(id: String): String? = tryApply { core.loadBackup(id) }
    fun appendText(text: String): String? = tryApply { core.docAppend(text) }

    /** JSON (indenté) d'un élément du document. */
    fun elementJson(path: String): String = runCatching {
        var e: kotlinx.serialization.json.JsonElement = app.fluxerhooks.ui.Lenient.parseToJsonElement(doc.json)
        for (t in path.trim('/').split('/').filter { it.isNotEmpty() }) {
            val k = t.replace("~1", "/").replace("~0", "~")
            e = when (e) {
                is kotlinx.serialization.json.JsonObject -> e[k] ?: return@runCatching ""
                is kotlinx.serialization.json.JsonArray -> e.getOrNull(k.toInt()) ?: return@runCatching ""
                else -> return@runCatching ""
            }
        }
        PrettyJson.encodeToString(kotlinx.serialization.json.JsonElement.serializer(), e)
    }.getOrDefault("")

    fun replaceJson(path: String, text: String): String? = tryApply { core.docSetJson(path, text) }

    /** Nom d'un message dans l'éditeur (jamais envoyé). */
    fun messageName(index: Int): String = names.getOrNull(index).orEmpty()
    fun messageLabel(index: Int): String = messageName(index).ifBlank { tr("Message {0}", "0" to (index + 1)) }

    /** Opération réseau d'un dialogue en cours. */
    var working by mutableStateOf(false)
        private set

    private fun network(op: suspend () -> Unit, onError: (String) -> Unit) {
        working = true
        scope.launch {
            try {
                op()
            } catch (e: CoreException) {
                onError(describe(e))
            } finally {
                working = false
            }
        }
    }

    /** Recharge un message envoyé par `targetUrl` dans le message `index`. */
    fun restoreMessage(index: Int, targetUrl: String, link: String, onError: (String) -> Unit, onDone: () -> Unit) =
        network({ adopt(core.docRestoreMessage(index, targetUrl, link)); notice = Notice(true, "Message chargé : le prochain envoi le modifiera"); onDone() }, onError)

    fun deleteRemote(index: Int, targetUrl: String, link: String, onError: (String) -> Unit, onDone: () -> Unit) =
        network({ core.deleteRemoteMessage(index, targetUrl, link); notice = Notice(true, "Message supprimé sur Fluxer"); onDone() }, onError)

    /** Joint un fichier choisi au message `index` ; rend l'erreur éventuelle. */
    fun attachFile(index: Int, file: app.fluxerhooks.ui.PickedFile): String? =
        tryApply { core.docAttachFile(index, file.path, file.name, file.mime) }

    /* ---------- Serveur (mentions, émojis, noms dans l'aperçu) ---------- */

    var guild by mutableStateOf<app.fluxerhooks.ui.GuildInfo?>(null)
        private set
    var guildError by mutableStateOf<String?>(null)
        private set
    var guildLoading by mutableStateOf(false)
        private set

    /** Charge le serveur des destinations (une fois, ou de nouveau avec [refresh]). */
    fun loadGuild(refresh: Boolean = false) {
        if (guildLoading || (guild != null && !refresh)) return
        // dernier serveur connu tout de suite (mentions, émojis, noms), le réseau actualise
        if (guild == null) core.cachedEditorGuild()?.let { c -> runCatching { app.fluxerhooks.ui.parseGuild(c) }.getOrNull()?.let { guild = it } }
        guildLoading = true
        guildError = null
        scope.launch {
            try {
                guild = app.fluxerhooks.ui.parseGuild(core.editorGuild())
            } catch (e: CoreException) {
                guildError = describe(e)
            } catch (e: Exception) {
                guildError = e.message
            } finally {
                guildLoading = false
            }
        }
    }

    /** Émojis du serveur déjà présents dans les messages (`<:nom:id>`). */
    fun documentEmojis(): List<app.fluxerhooks.ui.NamedItem> {
        val re = Regex("""<(a?):([A-Za-z0-9_]{2,32}):(\d{5,25})>""")
        return re.findAll(doc.json).map { app.fluxerhooks.ui.NamedItem(it.groupValues[3], it.groupValues[2], animated = it.groupValues[1] == "a") }
            .distinctBy { it.id }.toList()
    }

    /* ---------- Destinations : webhooks, salon du bot, forums ---------- */

    private fun q(text: String) = kotlinx.serialization.json.JsonPrimitive(text).toString()

    /** Serveur choisi pour le bot (Intégrations › Bot › Serveur), gardé dans les paramètres. */
    var botGuildId by mutableStateOf(readSetting("botGuildId"))
        private set
    /** Serveur du bot, avec ses salons (et leurs tags de forum) et ses rôles. */
    var botGuild by mutableStateOf<app.fluxerhooks.ui.BotGuild?>(null)
        private set
    var botGuildLoading by mutableStateOf(false)
        private set
    var botGuildError by mutableStateOf<String?>(null)
        private set

    private fun readSetting(key: String): String? = runCatching {
        (app.fluxerhooks.ui.Lenient.parseToJsonElement(core.settingsJson()) as kotlinx.serialization.json.JsonObject).str(key)
    }.getOrNull()

    /** Charge le serveur du bot : celui choisi s'il en est toujours membre, sinon le premier. */
    fun loadBotGuild(guilds: List<Pair<String, String>>, refresh: Boolean = false) {
        val chosen = guilds.firstOrNull { it.first == botGuildId } ?: guilds.firstOrNull()
        if (chosen == null) { botGuild = null; return }
        if (botGuildLoading || (!refresh && botGuild?.id == chosen.first)) return
        botGuildLoading = true
        botGuildError = null
        scope.launch {
            try {
                val data = app.fluxerhooks.ui.parseGuild(core.botGuildData(chosen.first))
                botGuild = app.fluxerhooks.ui.BotGuild(chosen.first, chosen.second, data.copy(id = chosen.first))
            } catch (e: CoreException) {
                botGuildError = describe(e)
            } catch (e: Exception) {
                botGuildError = e.message
            } finally {
                botGuildLoading = false
            }
        }
    }

    fun selectBotGuild(id: String, guilds: List<Pair<String, String>>) {
        botGuildId = id
        runCatching { core.patchSettings(kotlinx.serialization.json.JsonObject(mapOf("botGuildId" to kotlinx.serialization.json.JsonPrimitive(id))).toString()) }
        botGuild = null
        loadBotGuild(guilds)
    }

    /** Bot déconnecté : oublie son serveur. */
    fun clearBot() {
        botGuild = null
        botGuildError = null
    }

    /** Salon où publie le bot : la première destination `bot:<salon>` du document. */
    val botChannelId: String?
        get() = state.targets.firstOrNull { it.url.trim().startsWith("bot:") }?.url?.trim()?.removePrefix("bot:")

    /** Choisit le salon du bot : remplace la destination du bot (ou une vide), sinon l'ajoute. */
    fun selectBotChannel(channelId: String) {
        val i = state.targets.indexOfFirst { it.url.trim().startsWith("bot:") }.takeIf { it >= 0 }
            ?: state.targets.indexOfFirst { it.url.isBlank() }.takeIf { it >= 0 }
        val json = """{"id":${q(i?.let { state.targets[it].id } ?: newId())},"url":${q("bot:$channelId")},"enabled":true}"""
        if (i != null) setJson("/targets/$i", json) else apply { core.docInsertJson("/targets", json) }
    }

    /** Webhooks du document (sans la destination du bot ni les lignes vides). */
    val webhookTargets: List<IndexedValue<WebhookTarget>>
        get() = state.targets.withIndex().filter { it.value.url.isNotBlank() && !it.value.url.trim().startsWith("bot:") }

    /** Ajoute un webhook après avoir lu son profil (nom, avatar, salon). */
    fun addTarget(url: String, onOk: (WebhookTarget) -> Unit, onError: (String) -> Unit) {
        val u = url.trim()
        if (state.targets.any { it.url.trim() == u }) { onError(tr("Ce webhook est déjà ajouté.")); return }
        scope.launch {
            try {
                val info = core.webhookInfo(u)
                val blank = state.targets.indexOfFirst { it.url.isBlank() }
                val id = if (blank >= 0) state.targets[blank].id else newId()
                val json = """{"id":${q(id)},"url":${q(u)},"enabled":true,"info":$info}"""
                val err = tryApply { if (blank >= 0) core.docSetJson("/targets/$blank", json) else core.docInsertJson("/targets", json) }
                if (err != null) onError(err) else {
                    state.targets.firstOrNull { it.id == id }?.let(onOk)
                    loadGuild(refresh = true)
                }
            } catch (e: CoreException) {
                onError(describe(e))
            }
        }
    }

    private val infoRequested = mutableSetOf<String>()

    /** Lit en arrière-plan le profil des webhooks qui n'en ont pas (nom, avatar, salon). */
    fun ensureTargetInfo() {
        for (t in state.targets) {
            val u = t.url.trim()
            if (!isWebhookUrl(u) || t.info is kotlinx.serialization.json.JsonObject || !infoRequested.add(u)) continue
            scope.launch {
                runCatching { app.fluxerhooks.ui.Lenient.parseToJsonElement(core.webhookInfo(u)) as kotlinx.serialization.json.JsonObject }
                    .onSuccess { fetchedWebhookInfo[u] = it }
                    .onFailure { infoRequested.remove(u) }
            }
        }
    }

    /** Relit le profil d'un webhook (renommé, nouvel avatar, déplacé). */
    fun refreshTarget(id: String) {
        val t = state.targets.firstOrNull { it.id == id } ?: return
        scope.launch {
            try {
                val info = core.webhookInfo(t.url.trim())
                val i = state.targets.indexOfFirst { it.id == id }
                if (i >= 0) setJson("/targets/$i/info", info)
                notice = Notice(true, tr("Webhook actualisé"))
            } catch (e: CoreException) {
                notice = Notice(false, describe(e))
            }
        }
    }

    fun removeTarget(id: String) {
        val i = state.targets.indexOfFirst { it.id == id }
        if (i >= 0) remove("/targets/$i")
    }

    fun setTargetEnabled(id: String, enabled: Boolean) {
        val i = state.targets.indexOfFirst { it.id == id }
        if (i >= 0) setBool("/targets/$i/enabled", enabled)
    }

    /** Salon d'une destination : celui du bot, ou celui du webhook (lu à l'ajout). */
    fun targetChannelId(t: WebhookTarget): String? {
        val u = t.url.trim()
        if (u.startsWith("bot:")) return u.removePrefix("bot:")
        return infoOf(t)?.str("channel_id")
    }

    /** Salon connu par son ID (serveur du bot, puis serveur de l'éditeur). */
    fun channel(id: String?): app.fluxerhooks.ui.NamedItem? = id?.let { cid ->
        botGuild?.data?.channels?.firstOrNull { it.id == cid } ?: guild?.channels?.firstOrNull { it.id == cid }
    }

    /** Salon d'une destination, avec son type (forum…) quand il est connu. */
    fun channelOf(t: WebhookTarget): app.fluxerhooks.ui.NamedItem? {
        val id = targetChannelId(t) ?: return null
        channel(id)?.let { return it }
        val info = infoOf(t) ?: return null
        val kind = (info["channel_type"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toIntOrNull() ?: return null
        return app.fluxerhooks.ui.NamedItem(id, info.str("channel_name").orEmpty(), kind = kind, tags = app.fluxerhooks.ui.parseForumTags(info))
    }

    /** Premier salon forum / média parmi les destinations actives : un message y crée un post. */
    val forumDestination: app.fluxerhooks.ui.NamedItem?
        get() = activeTargets().firstNotNullOfOrNull { t -> channelOf(t)?.takeIf { it.isForum } }

    /** Le type du salon de chaque destination active est connu (forum ou non). */
    val destinationKnown: Boolean
        get() = activeTargets().let { ts -> ts.isNotEmpty() && ts.all { channelOf(it) != null } }

    /* ---------- Envoi détaillé (feuille d'envoi) ---------- */

    var sendRows by mutableStateOf<List<SendRow>>(emptyList())
        private set
    val sending get() = sendRows.any { it.status == SendStatus.PENDING || it.status == SendStatus.RUNNING }

    fun clearSendRows() { if (!sending) sendRows = emptyList() }

    /** Envoie les messages choisis vers les destinations choisies, dans l'ordre, ligne par ligne. */
    fun sendBatch(messageIds: List<String>, targetIds: List<String>) {
        val messages = state.messages.withIndex().filter { it.value.id in messageIds }
        val targets = state.targets.filter { it.id in targetIds && isSendableUrl(it.url) }
        sendRows = messages.flatMap { (i, m) -> targets.map { t -> SendRow(m.id, i, t.id, targetName(t)) } }
        scope.launch {
            for (k in sendRows.indices) {
                val row = sendRows[k]
                fun update(r: SendRow) { sendRows = sendRows.toMutableList().also { it[k] = r } }
                val m = state.messages.firstOrNull { it.id == row.messageId }
                val t = state.targets.firstOrNull { it.id == row.targetId }
                if (m == null || t == null) { update(row.copy(status = SendStatus.ERROR, detail = "Supprimé de l'éditeur")); continue }
                update(row.copy(status = SendStatus.RUNNING))
                try {
                    val r = core.send(t.url, EditorJson.encodeToString(DraftMessage.serializer(), m), channelOf(t)?.kind)
                    sent = sent + (m.id to r)
                    update(row.copy(status = SendStatus.OK, edited = r.edited, result = r))
                } catch (e: CoreException) {
                    update(row.copy(status = SendStatus.ERROR, detail = describe(e)))
                }
            }
        }
    }

    /** Lie un message à son envoi : le prochain envoi le modifiera. */
    fun linkMessage(messageId: String, ref: String) {
        val i = state.messages.indexOfFirst { it.id == messageId }
        if (i >= 0) setText("/messages/$i/reference", ref)
    }

    /* ---------- Envoi ---------- */

    fun activeTargets() = state.targets.filter { it.enabled && isSendableUrl(it.url) }

    /** Envoie un message (ou tous si `messageId` est null) vers chaque destination active. */
    fun send(messageId: String? = null) {
        val targets = activeTargets()
        if (targets.isEmpty()) {
            notice = Notice(false, "Ajoute un webhook ou un salon pour le bot.")
            return
        }
        val messages = state.messages.filter { messageId == null || it.id == messageId }
        busy = messageId ?: "all"
        scope.launch {
            var ok = 0
            val errors = mutableListOf<String>()
            var note: Pair<Boolean, String>? = null
            outer@ for (m in messages) {
                for (t in targets) {
                    try {
                        val r = core.send(t.url, EditorJson.encodeToString(DraftMessage.serializer(), m), channelOf(t)?.kind)
                        ok++
                        sent = sent + (m.id to r)
                        threadNote(r.note)?.let { n -> if (note == null || !n.first) note = n }
                    } catch (e: CoreException) {
                        errors += describe(e)
                        if (e.kind == "network" || e.kind == "timeout" || e.kind == "instance") break@outer
                    }
                }
            }
            busy = null
            notice = when {
                errors.isEmpty() && note != null -> Notice(note!!.first, (if (ok == 1) tr("Message envoyé") else tr("{0} messages envoyés", "0" to (ok))) + " · " + note!!.second)
                errors.isEmpty() -> Notice(true, if (ok == 1) "Message envoyé" else tr("{0} messages envoyés", "0" to (ok)))
                else -> Notice(false, tr("{0} échec(s) : {1}", "0" to (errors.size), "1" to (errors.first())))
            }
        }
    }
}

/** Avatar d'un webhook (`info` : profil lu à l'ajout), sur le serveur de médias de l'instance. */
fun webhookAvatarUrl(info: kotlinx.serialization.json.JsonElement?, media: String): String? {
    val o = info as? kotlinx.serialization.json.JsonObject ?: return null
    val id = o.str("id") ?: return null
    val h = o.str("avatar")?.takeIf { it.isNotBlank() } ?: return null
    if (h.startsWith("http")) return h
    return "$media/avatars/$id/$h.${if (h.startsWith("a_")) "gif" else "webp"}?size=80"
}

/** Note d'un envoi (fil ouvert sous le message) : réussite, et texte traduit. */
fun threadNote(note: String?): Pair<Boolean, String>? = when {
    note == null -> null
    note == "thread_needs_bot" -> false to tr("Fil non créé : connecte un bot (Intégrations › Bot Fluxer).")
    note == "thread_no_message" -> false to tr("Fil non créé : Fluxer n'a pas renvoyé le message envoyé.")
    note.startsWith("thread_created:") -> true to tr("Fil « {0} » créé sous le message", "0" to note.removePrefix("thread_created:"))
    note.startsWith("thread_failed:") -> false to tr("Fil non créé : {0}", "0" to note.removePrefix("thread_failed:"))
    else -> null
}

/** Texte d'une erreur du cœur, dans la langue de l'app. */
fun describe(e: CoreException): String = tr(describeFr(e))

private fun describeFr(e: CoreException): String = when (e.code) {
    "UNKNOWN_WEBHOOK" -> "Webhook introuvable (supprimé ou URL incorrecte)."
    "CANNOT_SEND_EMPTY_MESSAGE" -> "Le message est vide : ajoute du texte ou un embed."
    "bad_webhook_url" -> "URL de webhook invalide."
    "bad_instance" -> "Adresse d'instance invalide (https://…)."
    "insecure_instance" -> "Une instance en http:// n'est acceptée que sur le réseau local : utilise https://."
    "bad_well_known" -> "Cette instance n'annonce pas son API et son gateway (.well-known/fluxer)."
    "bot_token_missing" -> "Aucun token de bot enregistré."
    "forum_title_required" -> "Donne un titre au nouveau post de forum."
    "bad_message_ref" -> "Lien ou ID du message à modifier invalide."
    "no_messages" -> "Aucun message trouvé dans ce JSON."
    "too_many_messages" -> "L'éditeur contient déjà 10 messages."
    "bad_message_index" -> "Ce message n'existe plus dans l'éditeur."
    "bad_json" -> "JSON invalide."
    "bot_system_incomplete" -> "Choisis un serveur, un salon et au moins un émoji avec son rôle."
    "duplicate_emoji" -> "Chaque émoji ne peut servir qu'à un seul rôle."
    "bad_date" -> "Date invalide."
    "unknown_template" -> "Ce modèle n'existe plus."
    "unknown_backup" -> "Cette sauvegarde n'existe plus."
    "too_many_files" -> "10 fichiers au plus par message."
    "no_credential" -> "Connecte un bot ou un compte Fluxer pour lister les rôles, salons et émojis."
    "no_guild" -> "Ajoute un webhook pour savoir de quel serveur charger les rôles et salons."
    // sondages (docs.fluxer.com/http-api/polls)
    "unknown_poll" -> "Ce sondage n'est plus suivi par l'app."
    "not_a_poll", "NOT_A_POLL_MESSAGE" -> "Ce message n'a pas de sondage."
    "POLLS_UNAVAILABLE" -> "Les sondages ne sont pas encore ouverts pour ce compte ou ce serveur sur Fluxer."
    "POLL_EXPIRED" -> "Ce sondage est déjà terminé."
    "CANNOT_END_OTHER_USERS_POLL" -> "Seul l'auteur du sondage peut le terminer (le bot pour ses messages, ton compte pour les tiens)."
    "MISSING_PERMISSIONS" -> "Permission manquante (envoyer des sondages, voir les votes…)."
    "ANONYMOUS_POLL_IN_DM_NOT_ALLOWED" -> "Un sondage anonyme n'est pas possible en message privé à deux."
    "UNKNOWN_MESSAGE" -> "Message introuvable (supprimé ?)."
    "UNKNOWN_POLL_ANSWER" -> "Cette réponse n'existe pas."
    else -> when (e.kind) {
        "network" -> "Connexion impossible au serveur Fluxer."
        "timeout" -> "Le serveur Fluxer ne répond pas."
        "instance" -> tr("Instance injoignable : {0}", "0" to (e.message))
        else -> e.message ?: e.kind
    }
}
