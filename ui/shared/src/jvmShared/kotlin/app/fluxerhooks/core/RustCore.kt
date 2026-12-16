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

/**
 * Appel au cœur : ses erreurs deviennent des [CoreException] (traduites par l'interface). Une
 * panique du cœur (`InternalException`) aussi : les écrans l'affichent comme une erreur au lieu de
 * fermer l'app.
 */
private inline fun <T> core(block: () -> T): T = try {
    block()
} catch (e: FfiException) {
    throw e.toCore()
} catch (e: uniffi.fluxerhooks.InternalException) {
    throw CoreException("other", null, e.message ?: "internal error")
}

/** Lecture sans erreur prévue : une panique du cœur rend [fallback] au lieu de fermer l'app. */
private inline fun <T> safe(fallback: T, block: () -> T): T = try {
    block()
} catch (e: uniffi.fluxerhooks.InternalException) {
    fallback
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
    "components_v2_coming_soon" -> "Components V2 : bientôt sur Fluxer, ce message ne peut pas encore être envoyé."
    "components_coming_soon" -> "Boutons et menus : bientôt sur Fluxer, ils ne sont pas envoyés pour l'instant."
    "components_text_total" -> "Texte total : $len caractères pour $max au plus."
    "component_needs_v2" -> "Ce composant nécessite Components V2."
    "component_unknown" -> "Composant inconnu."
    "component_empty" -> "Composant vide."
    "select_alone" -> "Un menu déroulant doit être seul dans sa rangée."
    "component_not_allowed" -> "Composant non autorisé ici."
    "component_invalid" -> "Valeur invalide."
    "bad_url" -> "URL invalide (https://… ou attachment://…)."
    "button_label_or_emoji" -> "Un bouton doit avoir un libellé ou un emoji."
    "select_min_max" -> "Minimum et maximum invalides (0 à 25, min ≤ max, pas plus que d'options)."
    "duplicate_value" -> "Valeur en double."
    "poll_question_required" -> "Le sondage a besoin d'une question."
    "poll_answers_required" -> "Ajoute au moins une réponse."
    "poll_answer_required" -> "Réponse vide."
    "poll_duration" -> "Durée : de 1 heure à 32 jours."
    "poll_not_v2" -> "Un sondage n'est pas compatible avec Components V2."
    "poll_not_editable" -> "Un sondage ne s'ajoute pas à un message existant : Fluxer ne permet pas de le modifier."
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

/** Version, journal et saisons calculés par le cœur Rust. */
object RustApp : app.fluxerhooks.ui.NativeApp {
    override fun changelog() = uniffi.fluxerhooks.changelog().map { e ->
        app.fluxerhooks.ui.ChangelogEntry(
            e.version, e.date, e.title, e.authors,
            e.changes.map {
                app.fluxerhooks.ui.ChangeItem(
                    when (it.kind) {
                        uniffi.fluxerhooks.ChangeKind.FEATURE -> app.fluxerhooks.ui.ChangeKind.FEATURE
                        uniffi.fluxerhooks.ChangeKind.VISUAL -> app.fluxerhooks.ui.ChangeKind.VISUAL
                        uniffi.fluxerhooks.ChangeKind.CHANGE -> app.fluxerhooks.ui.ChangeKind.CHANGE
                        uniffi.fluxerhooks.ChangeKind.FIX -> app.fluxerhooks.ui.ChangeKind.FIX
                        uniffi.fluxerhooks.ChangeKind.TECHNICAL -> app.fluxerhooks.ui.ChangeKind.TECHNICAL
                    },
                    it.text,
                )
            },
        )
    }

    override fun versionIsNewer(candidate: String, current: String) = uniffi.fluxerhooks.versionIsNewer(candidate, current)
    override fun seasonalTheme(month: Int, day: Int): String? = uniffi.fluxerhooks.seasonalTheme(month.toUInt(), day.toUInt())
    override fun installAppImage(downloadedPath: String, appImagePath: String) = core { uniffi.fluxerhooks.installAppimage(downloadedPath, appImagePath) }
    override fun componentTemplate(kind: String): String? = uniffi.fluxerhooks.componentTemplate(kind)
    override fun countComponents(componentsJson: String): Int = uniffi.fluxerhooks.countComponents(componentsJson).toInt()
}

private fun uniffi.fluxerhooks.UpdateInfo.toInfo() = app.fluxerhooks.ui.UpdateInfo(
    version, title, date, notes, assetUrl, assetName, assetSize.toLong(), checksumsUrl, pageUrl, prerelease,
)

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
        app.fluxerhooks.ui.Native.app = RustApp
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

    override fun doc() = core { raw.docSnapshot().toState() }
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
    override fun docExport(includeTargets: Boolean) = core { raw.docExport(includeTargets) }
    override suspend fun editorGuild(): String = core { raw.editorGuild() }
    override fun docSetThreadText(index: Int, key: String, text: String) = core { raw.docSetThreadText(index.toUInt(), key, text).toState() }
    override fun docInsertJson(arrayPath: String, json: String, index: Long) = core { raw.docInsertJson(arrayPath, json, index).toState() }
    override fun docHistoryJson(): String = safe("[]") { raw.docHistoryJson() }
    override fun docGoTo(offset: Long) = core { raw.docGoTo(offset).toState() }
    override fun docClearHistory() = core { raw.docClearHistory().toState() }
    override fun flushDraft() = safe(Unit) { raw.flushDraft() }
    override fun docAttachFile(index: Int, sourcePath: String, name: String, mime: String) =
        core { raw.docAttachFile(index.toUInt(), sourcePath, name, mime).toState() }
    override fun docAppend(text: String) = core { raw.docAppend(text).toState() }
    override fun docAddMessage(componentsV2: Boolean) = core { raw.docAddMessage(componentsV2).toState() }
    override fun docConvertToV2(index: Int) = core { raw.docConvertToV2(index.toUInt()).toState() }
    override fun docWrapInContainer(path: String) = core { raw.docWrapInContainer(path).toState() }
    override fun docRelocate(from: String, toArray: String, index: Long) = core { raw.docRelocate(from, toArray, index).toState() }
    override suspend fun docRestoreMessage(index: Int, targetUrl: String, messageRef: String) =
        core { raw.docRestoreMessage(index.toUInt(), targetUrl, messageRef).toState() }
    override suspend fun deleteRemoteMessage(index: Int, targetUrl: String, messageRef: String) =
        core { raw.deleteRemoteMessage(index.toUInt(), targetUrl, messageRef) }

    override fun settingsJson(): String = safe("{}") { raw.settingsJson() }
    override fun patchSettings(patchJson: String): String = core { raw.patchSettings(patchJson) }
    override fun importWallpaper(sourcePath: String): String = core { raw.importWallpaper(sourcePath) }
    override fun pushRecentColor(argb: Long): String = core { raw.pushRecentColor((argb and 0xFFFFFFFFL).toUInt()) }
    override fun toggleFavoriteColor(argb: Long): String = core { raw.toggleFavoriteColor((argb and 0xFFFFFFFFL).toUInt()) }

    override fun hasUser(): Boolean = safe(false) { raw.hasUser() }
    override suspend fun profileJson(bot: Boolean): String = core { raw.profileJson(bot) }
    override suspend fun guildsJson(bot: Boolean): String = core { raw.guildsJson(bot) }
    override fun cachedEditorGuild(): String? = safe(null) { raw.cachedEditorGuild() }
    override fun sentPollsJson(): String = safe("[]") { raw.sentPollsJson() }
    override fun forgetSentPoll(id: String) = safe(Unit) { raw.forgetSentPoll(id) }
    override suspend fun pollLive(id: String): String = core { raw.pollLive(id) }
    override suspend fun pollVoters(id: String, answerId: Int): String = core { raw.pollVoters(id, answerId.toUInt()) }
    override suspend fun pollEnd(id: String): String = core { raw.pollEnd(id) }
    override fun cachedViewJson(kind: String, bot: Boolean): String? = safe(null) { raw.cachedViewJson(kind, bot) }
    override fun savedAccountsJson(): String = safe("[]") { raw.savedAccountsJson() }
    override suspend fun switchAccount(id: String): Boolean = core { raw.switchAccount(id) }
    override fun switchAccountLocal(id: String): Boolean = safe(false) { raw.switchAccountLocal(id) }
    override fun forgetAccount(id: String) = core { raw.forgetAccount(id) }
    override suspend fun signOut() = core { raw.signOut() }
    override suspend fun login(login: String, password: String) = core { raw.login(login, password).toResult() }
    override suspend fun loginMfa(ticket: String, code: String) = core { raw.loginMfa(ticket, code).toResult() }
    override fun cancelLogin() = raw.cancelLogin()

    override fun backupsJson(): String = safe("[]") { raw.backupsJson() }
    override fun saveBackup(name: String, id: String?): String = core { raw.saveBackup(name, id) }
    override fun renameBackup(id: String, name: String) = core { raw.renameBackup(id, name) }
    override fun deleteBackup(id: String) = core { raw.deleteBackup(id) }
    override fun pinBackup(id: String, pinned: Boolean) = core { raw.pinBackup(id, pinned) }
    override fun loadBackup(id: String) = core { raw.loadBackup(id).toState() }
    override fun exportBackupJson(id: String): String = core { raw.exportBackupJson(id) }

    override suspend fun browseGuilds(bot: Boolean): String = core { raw.browseGuilds(bot) }
    override suspend fun browseGuild(bot: Boolean, guildId: String): String = core { raw.browseGuild(bot, guildId) }
    override suspend fun browseChannel(bot: Boolean, channelId: String): String = core { raw.browseChannel(bot, channelId) }
    override suspend fun createChannelWebhook(bot: Boolean, channelId: String, name: String): String = core { raw.createChannelWebhook(bot, channelId, name) }

    override fun foldersJson(): String = safe("[]") { raw.foldersJson() }
    override fun createFolder(name: String, color: String): String = core { raw.createFolder(name, color) }
    override fun renameFolder(id: String, name: String, color: String?) = core { raw.renameFolder(id, name, color) }
    override fun deleteFolder(id: String) = core { raw.deleteFolder(id) }
    override fun setItemFolder(kind: String, id: String, folder: String?) = core { raw.setItemFolder(kind, id, folder) }
    override fun pinTemplate(id: String, pinned: Boolean) = core { raw.pinTemplate(id, pinned) }

    override fun botSystemsJson(): String = safe("[]") { raw.botSystemsJson() }
    override suspend fun botGuildData(guildId: String): String = core { raw.botGuildData(guildId) }
    override suspend fun saveBotSystem(json: String, existingRef: String?): String = core { raw.saveBotSystem(json, existingRef) }
    override suspend fun toggleBotSystem(id: String, enabled: Boolean) = core { raw.toggleBotSystem(id, enabled) }
    override suspend fun deleteBotSystem(id: String) = core { raw.deleteBotSystem(id) }

    override fun templatesJson(): String = safe("[]") { raw.templatesJson() }
    override fun saveTemplate(name: String, description: String): String = core { raw.saveTemplate(name, description) }
    override fun deleteTemplate(id: String) = core { raw.deleteTemplate(id) }
    override fun loadTemplate(id: String, append: Boolean) = core { raw.loadTemplate(id, append).toState() }

    override fun automationsJson(): String = safe("[]") { raw.automationsJson() }
    override fun saveAutomation(json: String): String = core { raw.saveAutomation(json) }
    override fun deleteAutomation(id: String) = core { raw.deleteAutomation(id) }
    override fun toggleAutomation(id: String, enabled: Boolean) = core { raw.toggleAutomation(id, enabled) }
    override suspend fun runAutomationNow(id: String): String = core { raw.runAutomationNow(id) }
    override fun automationLogJson(): String = safe("[]") { raw.automationLogJson() }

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

    override fun botState(): BotState? = safe(null) { raw.botState() }?.let { BotState(it.status, it.username, it.guilds.toInt(), it.error) }
    override suspend fun setBotPresence(status: String, text: String) = core { raw.setBotPresence(status, text) }

    override fun setBotToken(token: String?) = core { raw.setBotToken(token) }
    override fun hasBotToken(): Boolean = safe(false) { raw.hasBotToken() }
    override suspend fun startBot() = core { raw.startBot() }
    override suspend fun stopBot() = core { raw.stopBot() }

    override suspend fun checkForUpdate(source: String, currentVersion: String, asset: app.fluxerhooks.ui.UpdateAsset) = core {
        raw.checkForUpdate(
            source, currentVersion,
            when (asset) {
                app.fluxerhooks.ui.UpdateAsset.APK -> uniffi.fluxerhooks.UpdateAsset.APK
                app.fluxerhooks.ui.UpdateAsset.APK_DEV -> uniffi.fluxerhooks.UpdateAsset.APK_DEV
                app.fluxerhooks.ui.UpdateAsset.APP_IMAGE -> uniffi.fluxerhooks.UpdateAsset.APP_IMAGE
                app.fluxerhooks.ui.UpdateAsset.APP_IMAGE_DEV -> uniffi.fluxerhooks.UpdateAsset.APP_IMAGE_DEV
                app.fluxerhooks.ui.UpdateAsset.DEB -> uniffi.fluxerhooks.UpdateAsset.DEB
                app.fluxerhooks.ui.UpdateAsset.NONE -> uniffi.fluxerhooks.UpdateAsset.NONE
            },
        )?.toInfo()
    }
    override suspend fun latestReleaseTag(source: String): String? = core { raw.latestReleaseTag(source) }
    override suspend fun downloadUpdate(url: String, destPath: String, expectedSize: Long, checksumsUrl: String?, assetName: String?): Long =
        core { raw.downloadUpdate(url, destPath, expectedSize.coerceAtLeast(0).toULong(), checksumsUrl, assetName).toLong() }

    fun startBackground() = raw.startBackground()

    override fun close() = raw.close()
}
