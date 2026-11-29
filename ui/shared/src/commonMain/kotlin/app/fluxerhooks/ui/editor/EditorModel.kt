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

/** Nom d'une destination : celui du webhook s'il est connu, sinon l'adresse raccourcie. */
fun targetName(t: WebhookTarget): String {
    (t.info as? kotlinx.serialization.json.JsonObject)?.str("name")?.takeIf { it.isNotBlank() }?.let { return it }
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
class EditorModel(private val core: CoreApi, private val scope: CoroutineScope) : DocumentOps {
    private var doc by mutableStateOf(core.doc())

    /** Document décodé (relu seulement quand la révision change). */
    var state by mutableStateOf(decode(doc))
        private set

    /** Messages du document en JSON (aperçu). */
    var messagesJson by mutableStateOf(messagesOf(doc))
        private set

    private fun messagesOf(d: DocState): List<kotlinx.serialization.json.JsonObject> = runCatching {
        (app.fluxerhooks.ui.Lenient.parseToJsonElement(d.json) as kotlinx.serialization.json.JsonObject).arr("messages")
    }.getOrDefault(emptyList())

    val canUndo get() = doc.canUndo
    val canRedo get() = doc.canRedo

    /** Problèmes par chemin (`/messages/0/embeds/1/title`). */
    var issues by mutableStateOf(group(doc.issues))
        private set
    val errorCount get() = doc.issues.count { it.severity == Severity.ERROR }
    val warningCount get() = doc.issues.count { it.severity == Severity.WARNING }

    /** Message en cours d'envoi (« all » : tous). */
    var busy by mutableStateOf<String?>(null)
        private set

    /** Dernier envoi de chaque message (par id), pour cette session. */
    var sent by mutableStateOf<Map<String, SendOutcome>>(emptyMap())
        private set

    var notice by mutableStateOf<Notice?>(null)

    private fun decode(d: DocState): EditorState =
        runCatching { EditorJson.decodeFromString(EditorState.serializer(), d.json) }.getOrDefault(EditorState())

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
        if (next.revision != doc.revision) {
            state = decode(next)
            messagesJson = messagesOf(next)
            issues = group(next.issues)
        }
        doc = next
    }

    /* ---------- Opérations par chemin (DocumentOps) ---------- */

    override fun setText(path: String, text: String) = apply { core.docSetText(path, text) }
    override fun move(arrayPath: String, from: Int, to: Int) = apply { core.docMove(arrayPath, from, to) }

    fun setBool(path: String, value: Boolean) = apply { core.docSetJson(path, value.toString()) }
    fun setNumber(path: String, value: Long?) = apply { core.docSetJson(path, value?.toString() ?: "null") }
    fun setJson(path: String, json: String) = apply { core.docSetJson(path, json) }
    fun remove(path: String) = apply { core.docRemove(path) }
    fun insert(arrayPath: String, kind: String, index: Long = -1) = apply { core.docInsert(arrayPath, kind, index) }
    fun duplicate(path: String) = apply { core.docDuplicate(path) }
    fun reorder(arrayPath: String, ids: List<String>) = apply { core.docReorder(arrayPath, ids) }
    fun undo() = apply { core.docUndo() }
    /** Étapes de l'historique (JSON du cœur). */
    fun historyJson(): String = core.docHistoryJson()
    fun goTo(offset: Long) = apply { core.docGoTo(offset) }
    fun redo() = apply { core.docRedo() }
    fun reset() = apply { core.docReset() }
    fun setProfile(key: String, text: String) = apply { core.docSetProfile(key, text) }
    fun import(text: String) = apply { core.docImport(text) }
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
    fun messageName(index: Int): String = messagesJson.getOrNull(index)?.str("_name").orEmpty()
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
                    val r = core.send(t.url, EditorJson.encodeToString(DraftMessage.serializer(), m))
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
            outer@ for (m in messages) {
                for (t in targets) {
                    try {
                        val r = core.send(t.url, EditorJson.encodeToString(DraftMessage.serializer(), m))
                        ok++
                        sent = sent + (m.id to r)
                    } catch (e: CoreException) {
                        errors += describe(e)
                        if (e.kind == "network" || e.kind == "timeout" || e.kind == "instance") break@outer
                    }
                }
            }
            busy = null
            notice = when {
                errors.isEmpty() -> Notice(true, if (ok == 1) "Message envoyé" else tr("{0} messages envoyés", "0" to (ok)))
                else -> Notice(false, tr("{0} échec(s) : {1}", "0" to (errors.size), "1" to (errors.first())))
            }
        }
    }
}

/** Texte d'une erreur du cœur, dans la langue de l'app. */
fun describe(e: CoreException): String = tr(describeFr(e))

private fun describeFr(e: CoreException): String = when (e.code) {
    "UNKNOWN_WEBHOOK" -> "Webhook introuvable (supprimé ou URL incorrecte)."
    "CANNOT_SEND_EMPTY_MESSAGE" -> "Le message est vide : ajoute du texte ou un embed."
    "bad_webhook_url" -> "URL de webhook invalide."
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
    else -> when (e.kind) {
        "network" -> "Connexion impossible au serveur Fluxer."
        "timeout" -> "Le serveur Fluxer ne répond pas."
        "instance" -> tr("Instance injoignable : {0}", "0" to (e.message))
        else -> e.message ?: e.kind
    }
}
