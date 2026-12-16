package app.fluxerhooks.ui

/**
 * Ce que l'interface demande au cœur Rust. Défini ici (code commun) pour que les écrans ne
 * dépendent pas des bindings générés ; chaque plateforme fournit l'implémentation.
 */
interface CoreApi {
    val version: String
    val deviceId: String

    fun get(key: String): String?
    fun set(key: String, value: String)

    /** Points d'accès de l'instance configurée. */
    suspend fun endpoints(): Endpoints

    /** Envoie (ou modifie si `reference` est rempli) un message JSON vers un webhook ou `bot:<salon>`. */
    suspend fun send(url: String, messageJson: String, channelType: Int? = null): SendOutcome

    /** Informations d'un webhook (JSON : nom, avatar, salon). */
    suspend fun webhookInfo(url: String): String

    /* Éditeur : document modifié par chemins JSON Pointer, annuler / rétablir (cœur Rust). */
    fun doc(): DocState
    fun docSetText(path: String, text: String): DocState
    fun docSetJson(path: String, json: String): DocState
    fun docRemove(path: String): DocState
    fun docInsert(arrayPath: String, kind: String, index: Long = -1): DocState
    fun docMove(arrayPath: String, from: Int, to: Int): DocState
    fun docDuplicate(path: String): DocState
    fun docReorder(arrayPath: String, ids: List<String>): DocState
    fun docUndo(): DocState
    fun docRedo(): DocState
    fun docReset(): DocState
    /** `username` ou `avatar_url`, appliqués à tous les messages. */
    fun docSetProfile(key: String, text: String): DocState
    fun docImport(text: String): DocState
    fun docExport(includeTargets: Boolean): String
    /** Serveur des destinations (JSON : id, roles, channels, emojis), lu avec le bot ou le compte. */
    suspend fun editorGuild(): String
    /** Historique d'édition (JSON : offset, atMs, messages, embeds, chars). */
    fun docHistoryJson(): String
    fun docGoTo(offset: Long): DocState
    /** Vide l'historique d'édition (le brouillon devient le point de départ). */
    fun docClearHistory(): DocState
    /** Écrit tout de suite le brouillon en attente (app en arrière-plan, fermeture). */
    fun flushDraft()
    /** Titre du post ou fil existant (`thread_name` / `thread_id`) : le mode d'envoi suit les champs. */
    fun docSetThreadText(index: Int, key: String, text: String): DocState
    /** Insère un élément JSON dans une liste du document (-1 : à la fin). */
    fun docInsertJson(arrayPath: String, json: String, index: Long = -1): DocState
    /** Joint un fichier local (copié par le cœur) au message `index`. */
    fun docAttachFile(index: Int, sourcePath: String, name: String, mime: String): DocState
    /** Ajoute à la suite les messages lus dans un texte. */
    fun docAppend(text: String): DocState
    /** Ajoute un message standard ou Components V2, avec le profil commun. */
    fun docAddMessage(componentsV2: Boolean): DocState
    /** Convertit le message en Components V2 (contenu et embeds deviennent des composants). */
    fun docConvertToV2(index: Int): DocState
    /** Enveloppe un composant dans un nouveau conteneur, à sa place. */
    fun docWrapInContainer(path: String): DocState
    /** Déplace un composant dans une autre liste (entrer dans un conteneur, en sortir ; -1 : à la fin). */
    fun docRelocate(from: String, toArray: String, index: Long): DocState
    /** Recharge un message envoyé (lien ou ID) dans le message `index`. */
    suspend fun docRestoreMessage(index: Int, targetUrl: String, messageRef: String): DocState
    /** Supprime sur Fluxer un message envoyé. */
    suspend fun deleteRemoteMessage(index: Int, targetUrl: String, messageRef: String)

    /* Paramètres : JSON complet (format de l'ancienne app), modifiés par fusion. */
    fun settingsJson(): String
    fun patchSettings(patchJson: String): String
    fun pushRecentColor(argb: Long): String
    /** Copie une image comme fond d'écran ; renvoie son chemin. */
    fun importWallpaper(sourcePath: String): String
    fun toggleFavoriteColor(argb: Long): String

    /* Session : compte Fluxer, comptes enregistrés, profils et serveurs (JSON). */
    fun hasUser(): Boolean
    suspend fun profileJson(bot: Boolean): String
    suspend fun guildsJson(bot: Boolean): String
    /** Dernier profil (`kind` = "profile") ou derniers serveurs ("guilds") connus, sans réseau. */
    fun cachedEditorGuild(): String? = null

    /* Sondages envoyés : suivi des résultats, votants, fin anticipée. */
    fun sentPollsJson(): String = "[]"
    fun forgetSentPoll(id: String) {}
    suspend fun pollLive(id: String): String = throw CoreException("invalid", "unknown_poll", "unknown_poll")
    suspend fun pollVoters(id: String, answerId: Int): String = throw CoreException("invalid", "unknown_poll", "unknown_poll")
    suspend fun pollEnd(id: String): String = throw CoreException("invalid", "unknown_poll", "unknown_poll")
    fun cachedViewJson(kind: String, bot: Boolean): String? = null
    fun savedAccountsJson(): String
    /** false : il faut se reconnecter à ce compte. */
    suspend fun switchAccount(id: String): Boolean
    /** Bascule sans réseau (profil en cache), à vérifier ensuite avec [switchAccount]. */
    fun switchAccountLocal(id: String): Boolean = false
    fun forgetAccount(id: String)
    suspend fun signOut()
    suspend fun login(login: String, password: String): LoginResult
    suspend fun loginMfa(ticket: String, code: String): LoginResult
    fun cancelLogin()

    /* Sauvegardes de l'éditeur (JSON : id, name, messageCount, updatedMs, preview, pinned). */
    fun backupsJson(): String
    fun saveBackup(name: String, id: String?): String
    fun renameBackup(id: String, name: String)
    fun deleteBackup(id: String)
    fun pinBackup(id: String, pinned: Boolean)
    fun loadBackup(id: String): DocState
    fun exportBackupJson(id: String): String

    /* Parcourir ses serveurs, avec le compte (bot = false) ou le bot. */
    /** Serveurs (JSON : id, name, iconUrl, role : owner, admin, webhooks, member). */
    suspend fun browseGuilds(bot: Boolean): String
    /** Salons, fils actifs et webhooks d'un serveur (JSON : channels, threads, webhooks, webhooksError). */
    suspend fun browseGuild(bot: Boolean, guildId: String): String
    /** Webhooks d'un salon et posts archivés d'un forum (JSON : webhooks, archived). */
    suspend fun browseChannel(bot: Boolean, channelId: String): String
    /** Crée un webhook ; renvoie le webhook (JSON : id, name, channelId, avatarUrl, url). */
    suspend fun createChannelWebhook(bot: Boolean, channelId: String, name: String): String

    /* Dossiers de la bibliothèque (JSON : id, name, color, createdAt). */
    fun foldersJson(): String
    fun createFolder(name: String, color: String): String
    fun renameFolder(id: String, name: String, color: String?)
    fun deleteFolder(id: String)
    /** Range une sauvegarde (`kind` = "backup") ou un modèle ("template") ; `folder` null : sans dossier. */
    fun setItemFolder(kind: String, id: String, folder: String?)
    fun pinTemplate(id: String, pinned: Boolean)

    /* Systèmes du bot (JSON de l'ancienne app). */
    fun botSystemsJson(): String
    /** Salons textuels, rôles et émojis d'un serveur du bot (JSON). */
    suspend fun botGuildData(guildId: String): String
    suspend fun saveBotSystem(json: String, existingRef: String?): String
    suspend fun toggleBotSystem(id: String, enabled: Boolean)
    suspend fun deleteBotSystem(id: String)

    /* Modèles (JSON : id, name, icon, description, builtin, messageCount). */
    fun templatesJson(): String
    fun saveTemplate(name: String, description: String): String
    fun deleteTemplate(id: String)
    fun loadTemplate(id: String, append: Boolean): DocState

    /* Automatisations (JSON de l'ancienne app). */
    fun automationsJson(): String
    /** Renvoie l'automatisation enregistrée (prochain envoi calculé). */
    fun saveAutomation(json: String): String
    fun deleteAutomation(id: String)
    fun toggleAutomation(id: String, enabled: Boolean)
    suspend fun runAutomationNow(id: String): String
    fun automationLogJson(): String

    /* Sauvegarde complète de l'app (comptes chiffrés si un mot de passe est donné). */
    fun exportFullBackup(password: String?): String
    /** Renvoie (données, comptes) restaurés. */
    fun importFullBackup(text: String, password: String?): Pair<Int, Int>

    /* Appareils liés (synchronisation chiffrée de bout en bout). */
    /** Code à saisir sur l'autre appareil, et son expiration (ms). */
    suspend fun startPairing(): Pair<String, Long>
    fun stopPairing()
    /** `mode` : merge (fusionner), mine (garder les miennes), theirs (prendre les siennes). */
    suspend fun pairWithCode(code: String, mode: String): LinkedDeviceInfo
    fun linkedDevices(): List<LinkedDeviceInfo>
    fun unlink(peerId: String)
    suspend fun syncNow()

    /** Dernier état connu du bot. */
    fun botState(): BotState?
    suspend fun setBotPresence(status: String, text: String)

    fun setBotToken(token: String?)
    fun hasBotToken(): Boolean
    suspend fun startBot()
    suspend fun stopBot()

    /* Mises à jour de l'app (source : BuildInfo.UPDATE_SOURCE, voir core/src/update.rs). */
    /** Version plus récente que [currentVersion], avec le fichier [asset] de cette plateforme ; null : à jour. */
    suspend fun checkForUpdate(source: String, currentVersion: String, asset: UpdateAsset): UpdateInfo?
    /** Étiquette de la release la plus récente (sources GitHub ; null sinon) : sondage léger. */
    suspend fun latestReleaseTag(source: String): String?
    /** Télécharge vers [destPath] (progression : taille de `destPath.part`), taille et empreinte vérifiées. */
    suspend fun downloadUpdate(url: String, destPath: String, expectedSize: Long, checksumsUrl: String?, assetName: String?): Long
}

/** Fichier de mise à jour que la plateforme sait installer. */
/** Fichier de mise à jour : APK et AppImage de FluxerHooks ou de FluxerHooks Dev (`_DEV`), .deb ou aucun. */
enum class UpdateAsset { APK, APK_DEV, APP_IMAGE, APP_IMAGE_DEV, DEB, NONE }

/** Version publiée plus récente que celle de l'app. */
data class UpdateInfo(
    val version: String,
    val title: String,
    val date: String,
    /** Notes de version (markdown). */
    val notes: String,
    val assetUrl: String?,
    val assetName: String?,
    val assetSize: Long,
    val checksumsUrl: String?,
    val pageUrl: String?,
    val prerelease: Boolean,
)

enum class ChangeKind { FEATURE, VISUAL, CHANGE, FIX, TECHNICAL }

data class ChangeItem(val kind: ChangeKind, val text: String)

/** Version du journal des modifications embarqué (core/data/changelog.json). */
data class ChangelogEntry(val version: String, val date: String, val title: String, val authors: List<String>, val changes: List<ChangeItem>)

data class Endpoints(val api: String, val media: String, val webapp: String, val gateway: String)

/** État de l'éditeur renvoyé par le cœur après chaque opération. */
data class DocState(
    val json: String,
    val revision: Long,
    val canUndo: Boolean,
    val canRedo: Boolean,
    val issues: List<Issue>,
)

/** Appareil lié : nom, plateforme, dernière synchronisation, état. */
data class LinkedDeviceInfo(val peerId: String, val name: String, val platform: String, val lastSyncMs: Long?, val status: String, val live: Boolean)

/** Connexion : réussie, ou double authentification demandée. */
sealed interface LoginResult {
    data class Signed(val userId: String) : LoginResult
    data class Mfa(val ticket: String, val methods: List<String>) : LoginResult
}

/** État du bot : offline, connecting, online, reconnecting ou error. */
data class BotState(val status: String, val username: String, val guilds: Int, val error: String?)

/** Envoi réussi ; `note` : fil ouvert sous le message (`thread_created:<nom>`…), à traduire. */
data class SendOutcome(val messageId: String, val channelId: String, val edited: Boolean, val note: String? = null)

/**
 * Erreur du cœur. `code` : code Fluxer (`UNKNOWN_WEBHOOK`…) ou code du cœur (`bad_webhook_url`…),
 * à traduire par l'interface ; `kind` : api, invalid, network, timeout, instance, cancelled…
 */
class CoreException(val kind: String, val code: String?, message: String) : Exception(message)
