package app.fluxerhooks.core

import app.fluxerhooks.ui.CoreApi
import app.fluxerhooks.ui.CoreException
import app.fluxerhooks.ui.DocState
import app.fluxerhooks.ui.Issue
import app.fluxerhooks.ui.Severity
import app.fluxerhooks.ui.Endpoints
import app.fluxerhooks.ui.SendOutcome
import app.fluxerhooks.ui.LoginResult
import app.fluxerhooks.ui.BotState
import java.util.concurrent.ConcurrentHashMap
import uniffi.fluxerhooks.CoreConfig
import uniffi.fluxerhooks.DocSnapshot
import uniffi.fluxerhooks.FfiException
import uniffi.fluxerhooks.FluxerCore
import uniffi.fluxerhooks.SecretStorage

/** Secrets en mémoire (tests) : rien n'est écrit sur le disque. */
class MemorySecretStorage : SecretStorage {
    private val values = ConcurrentHashMap<String, String>()
    override fun get(key: String): String? = values[key]
    override fun set(key: String, value: String) {
        values[key] = value
    }
    override fun delete(key: String) {
        values.remove(key)
    }
}

/** Erreur du pont → erreur commune, avec un code traduisible. */
fun FfiException.toCore(): CoreException = when (this) {
    is FfiException.Api -> CoreException("api", code, serverMessage)
    is FfiException.Invalid -> CoreException("invalid", code, code)
    is FfiException.Network -> CoreException("network", null, reason)
    is FfiException.Timeout -> CoreException("timeout", null, "timeout")
    is FfiException.InstanceUnreachable -> CoreException("instance", null, instance)
    is FfiException.BlockedAddress -> CoreException("blocked", null, address)
    is FfiException.WrongPassword -> CoreException("password", null, "wrong password")
    is FfiException.Cancelled -> CoreException("cancelled", null, "cancelled")
    is FfiException.Other -> CoreException("other", null, reason)
}

private inline fun <T> core(block: () -> T): T = try {
    block()
} catch (e: FfiException) {
    throw e.toCore()
}

/** Texte d'un problème du brouillon (la traduction dans les 9 langues viendra avec l'i18n). */
fun issueMessage(code: String, len: UInt?, max: UInt?): String = when (code) {
    "too_long" -> "$len caractères pour $max au plus."
    "required" -> "Requis par Fluxer."
    "empty_message" -> "Message vide : ajoute du texte, un embed ou un fichier."
    "empty_embed" -> "Embed vide : il ne s'affichera pas."
    "forum_title_required" -> "Un post de forum a besoin d'un titre."
    "too_many" -> "$len éléments pour $max au plus."
    "embeds_total" -> "Embeds trop longs au total ($len caractères pour $max conseillés)."
    else -> code
}

fun DocSnapshot.toState() = DocState(
    json = docJson,
    revision = revision.toLong(),
    canUndo = canUndo,
    canRedo = canRedo,
    issues = issues.map { Issue(it.path, issueMessage(it.code, it.len, it.max), if (it.error) Severity.ERROR else Severity.WARNING) },
)

/** Markdown analysé par le cœur Rust (fonctions sans état, utilisables avant le cœur). */
object RustText : app.fluxerhooks.ui.NativeText {
    override fun parseMarkdown(text: String, place: app.fluxerhooks.ui.MdPlace): Pair<String, Boolean> =
        uniffi.fluxerhooks.markdownParse(
            text,
            when (place) {
                app.fluxerhooks.ui.MdPlace.CONTENT -> uniffi.fluxerhooks.MdPlace.CONTENT
                app.fluxerhooks.ui.MdPlace.INLINE -> uniffi.fluxerhooks.MdPlace.INLINE_REPLY
                app.fluxerhooks.ui.MdPlace.DESCRIPTION -> uniffi.fluxerhooks.MdPlace.EMBED_DESCRIPTION
                app.fluxerhooks.ui.MdPlace.STANDARD -> uniffi.fluxerhooks.MdPlace.STANDARD
            },
        ).let { it.nodesJson to it.jumbo }

    override fun emojiCatalog() = uniffi.fluxerhooks.emojiCatalog().map { c ->
        app.fluxerhooks.ui.EmojiCategoryInfo(c.id, c.name, c.emojis.map { app.fluxerhooks.ui.EmojiInfo(it.surrogates, it.name, it.codepoints) })
    }

    override fun searchEmojis(query: String, limit: Int) =
        uniffi.fluxerhooks.searchEmojis(query, limit.toUInt()).map { app.fluxerhooks.ui.EmojiInfo(it.surrogates, it.name, it.codepoints) }

    override fun i18nDictionary(lang: String): String = uniffi.fluxerhooks.i18nDictionary(lang)

    override fun highlightMarkdown(text: String, title: Boolean) =
        uniffi.fluxerhooks.markdownHighlight(text, !title).map { app.fluxerhooks.ui.MdSpanInfo(it.start.toInt(), it.end.toInt(), it.kind) }
}

private fun uniffi.fluxerhooks.LinkedDevice.toInfo() =
    app.fluxerhooks.ui.LinkedDeviceInfo(peerId, name, platform, lastSyncMs, status, live)

private fun uniffi.fluxerhooks.LoginOutcome.toResult(): LoginResult = when (this) {
    is uniffi.fluxerhooks.LoginOutcome.Signed -> LoginResult.Signed(userId)
    is uniffi.fluxerhooks.LoginOutcome.Mfa -> LoginResult.Mfa(ticket, methods)
}

/** Couleurs (sélecteur) calculées par le cœur Rust. */
object RustColors : app.fluxerhooks.ui.NativeColors {
    override fun parse(text: String): Long? = uniffi.fluxerhooks.parseColorText(text)?.toLong()
    override fun describe(argb: Long): app.fluxerhooks.ui.ColorInfo =
        uniffi.fluxerhooks.describeColor((argb and 0xFFFFFFFFL).toUInt()).let {
            app.fluxerhooks.ui.ColorInfo(
                it.argb.toLong(), it.hex, it.red.toInt(), it.green.toInt(), it.blue.toInt(), it.alpha.toInt(),
                it.hslH, it.hslS, it.hslL, it.hsbH, it.hsbS, it.hsbB, it.cssRgb, it.cssHsl, it.intValue.toLong(), it.cssName,
            )
        }
    override fun hsb(h: Float, s: Float, b: Float, alpha: Int): Long = uniffi.fluxerhooks.hsbColor(h, s, b, alpha.coerceIn(0, 255).toUByte()).toLong()
    override fun hsl(h: Float, s: Float, l: Float, alpha: Int): Long = uniffi.fluxerhooks.hslColor(h, s, l, alpha.coerceIn(0, 255).toUByte()).toLong()
}

/** Le cœur Rust, chargé depuis libfluxerhooks (JNA). */
open class RustCore(
    dataDir: String,
    cacheDir: String,
    platform: String,
    deviceName: String,
    /** null : le cœur ouvre lui-même le trousseau du bureau (Linux). */
    secrets: SecretStorage?,
) : CoreApi, AutoCloseable {
    /** Accès direct aux bindings, pour ce que [CoreApi] ne couvre pas encore. */
    val raw = FluxerCore(CoreConfig(dataDir, cacheDir, platform, deviceName), secrets)

    init {
        app.fluxerhooks.ui.Native.text = RustText
        app.fluxerhooks.ui.Native.colors = RustColors
    }

    override val version: String get() = raw.version()
    override val deviceId: String get() = raw.deviceId()

    /** false : pas de trousseau, les comptes ne survivront pas à la fermeture de l'app. */
    val secureStorage: Boolean get() = raw.secureStorage()

    override fun get(key: String): String? = core { raw.get(key) }
    override fun set(key: String, value: String) = core { raw.set(key, value) }

    override suspend fun endpoints(): Endpoints = core { raw.endpoints().let { Endpoints(it.api, it.media, it.webapp, it.gateway) } }

    override suspend fun send(url: String, messageJson: String, channelType: Int?): SendOutcome = core {
        raw.send(url, messageJson, channelType?.toUInt()).let { SendOutcome(it.messageId, it.channelId, it.edited, it.note) }
    }

    override suspend fun webhookInfo(url: String): String = core { raw.webhookInfo(url) }

    override fun doc() = raw.docSnapshot().toState()
    override fun docSetText(path: String, text: String) = core { raw.docSetText(path, text).toState() }
    override fun docSetJson(path: String, json: String) = core { raw.docSetJson(path, json).toState() }
    override fun docRemove(path: String) = core { raw.docRemove(path).toState() }
    override fun docInsert(arrayPath: String, kind: String, index: Long) = core { raw.docInsertTemplate(arrayPath, kind, index).toState() }
    override fun docMove(arrayPath: String, from: Int, to: Int) = core { raw.docMove(arrayPath, from.toUInt(), to.toUInt()).toState() }
    override fun docDuplicate(path: String) = core { raw.docDuplicate(path).toState() }
    override fun docReorder(arrayPath: String, ids: List<String>) = core { raw.docReorder(arrayPath, ids).toState() }
    override fun docUndo() = core { raw.docUndo().toState() }
    override fun docRedo() = core { raw.docRedo().toState() }
    override fun docReset() = core { raw.docReset().toState() }
    override fun docSetProfile(key: String, text: String) = core { raw.docSetProfile(key, text).toState() }
    override fun docImport(text: String) = core { raw.docImport(text).toState() }
    override fun docExport(includeTargets: Boolean) = raw.docExport(includeTargets)
    override suspend fun editorGuild(): String = core { raw.editorGuild() }
    override fun docSetThreadText(index: Int, key: String, text: String) = core { raw.docSetThreadText(index.toUInt(), key, text).toState() }
    override fun docInsertJson(arrayPath: String, json: String, index: Long) = core { raw.docInsertJson(arrayPath, json, index).toState() }
    override fun docHistoryJson(): String = raw.docHistoryJson()
    override fun docGoTo(offset: Long) = core { raw.docGoTo(offset).toState() }
    override fun docAttachFile(index: Int, sourcePath: String, name: String, mime: String) =
        core { raw.docAttachFile(index.toUInt(), sourcePath, name, mime).toState() }
    override fun docAppend(text: String) = core { raw.docAppend(text).toState() }
    override suspend fun docRestoreMessage(index: Int, targetUrl: String, messageRef: String) =
        core { raw.docRestoreMessage(index.toUInt(), targetUrl, messageRef).toState() }
    override suspend fun deleteRemoteMessage(index: Int, targetUrl: String, messageRef: String) =
        core { raw.deleteRemoteMessage(index.toUInt(), targetUrl, messageRef) }

    override fun settingsJson(): String = raw.settingsJson()
    override fun patchSettings(patchJson: String): String = core { raw.patchSettings(patchJson) }
    override fun importWallpaper(sourcePath: String): String = core { raw.importWallpaper(sourcePath) }
    override fun pushRecentColor(argb: Long): String = core { raw.pushRecentColor((argb and 0xFFFFFFFFL).toUInt()) }
    override fun toggleFavoriteColor(argb: Long): String = core { raw.toggleFavoriteColor((argb and 0xFFFFFFFFL).toUInt()) }

    override fun hasUser(): Boolean = raw.hasUser()
    override suspend fun profileJson(bot: Boolean): String = core { raw.profileJson(bot) }
    override suspend fun guildsJson(bot: Boolean): String = core { raw.guildsJson(bot) }
    override fun savedAccountsJson(): String = raw.savedAccountsJson()
    override suspend fun switchAccount(id: String): Boolean = core { raw.switchAccount(id) }
    override fun forgetAccount(id: String) = core { raw.forgetAccount(id) }
    override suspend fun signOut() = core { raw.signOut() }
    override suspend fun login(login: String, password: String) = core { raw.login(login, password).toResult() }
    override suspend fun loginMfa(ticket: String, code: String) = core { raw.loginMfa(ticket, code).toResult() }
    override fun cancelLogin() = raw.cancelLogin()

    override fun backupsJson(): String = raw.backupsJson()
    override fun saveBackup(name: String, id: String?): String = core { raw.saveBackup(name, id) }
    override fun renameBackup(id: String, name: String) = core { raw.renameBackup(id, name) }
    override fun deleteBackup(id: String) = core { raw.deleteBackup(id) }
    override fun pinBackup(id: String, pinned: Boolean) = core { raw.pinBackup(id, pinned) }
    override fun loadBackup(id: String) = core { raw.loadBackup(id).toState() }
    override fun exportBackupJson(id: String): String = core { raw.exportBackupJson(id) }

    override fun botSystemsJson(): String = raw.botSystemsJson()
    override suspend fun botGuildData(guildId: String): String = core { raw.botGuildData(guildId) }
    override suspend fun saveBotSystem(json: String, existingRef: String?): String = core { raw.saveBotSystem(json, existingRef) }
    override suspend fun toggleBotSystem(id: String, enabled: Boolean) = core { raw.toggleBotSystem(id, enabled) }
    override suspend fun deleteBotSystem(id: String) = core { raw.deleteBotSystem(id) }

    override fun templatesJson(): String = raw.templatesJson()
    override fun saveTemplate(name: String, description: String): String = core { raw.saveTemplate(name, description) }
    override fun deleteTemplate(id: String) = core { raw.deleteTemplate(id) }
    override fun loadTemplate(id: String, append: Boolean) = core { raw.loadTemplate(id, append).toState() }

    override fun automationsJson(): String = raw.automationsJson()
    override fun saveAutomation(json: String): String = core { raw.saveAutomation(json) }
    override fun deleteAutomation(id: String) = core { raw.deleteAutomation(id) }
    override fun toggleAutomation(id: String, enabled: Boolean) = core { raw.toggleAutomation(id, enabled) }
    override suspend fun runAutomationNow(id: String): String = core { raw.runAutomationNow(id) }
    override fun automationLogJson(): String = raw.automationLogJson()

    override fun exportFullBackup(password: String?): String = core { raw.exportBackup(password) }
    override fun importFullBackup(text: String, password: String?): Pair<Int, Int> =
        core { raw.importBackup(text, password).let { it.items.toInt() to it.accounts.toInt() } }

    override suspend fun startPairing(): Pair<String, Long> = core { raw.startPairing().let { it.code to it.expiresAtMs } }
    override fun stopPairing() = raw.stopPairing()
    override suspend fun pairWithCode(code: String, mode: String) = core {
        raw.pairWithCode(
            code,
            when (mode) { "mine" -> uniffi.fluxerhooks.PairingMode.MINE; "theirs" -> uniffi.fluxerhooks.PairingMode.THEIRS; else -> uniffi.fluxerhooks.PairingMode.MERGE },
        ).toInfo()
    }
    override fun linkedDevices() = core { raw.linkedDevices().map { it.toInfo() } }
    override fun unlink(peerId: String) = core { raw.unlink(peerId) }
    override suspend fun syncNow() = core { raw.syncNow() }

    override fun botState(): BotState? = raw.botState()?.let { BotState(it.status, it.username, it.guilds.toInt(), it.error) }
    override suspend fun setBotPresence(status: String, text: String) = core { raw.setBotPresence(status, text) }

    override fun setBotToken(token: String?) = core { raw.setBotToken(token) }
    override fun hasBotToken(): Boolean = raw.hasBotToken()
    override suspend fun startBot() = core { raw.startBot() }
    override suspend fun stopBot() = core { raw.stopBot() }

    fun startBackground() = raw.startBackground()

    override fun close() = raw.close()
}
