package app.fluxerhooks.ui.profile

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.fluxerhooks.ui.BotState
import app.fluxerhooks.ui.CoreApi
import app.fluxerhooks.ui.CoreException
import app.fluxerhooks.ui.Lenient
import app.fluxerhooks.ui.LoginResult
import app.fluxerhooks.ui.bool
import app.fluxerhooks.ui.editor.describe
import app.fluxerhooks.ui.long
import app.fluxerhooks.ui.str
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlin.time.TimeSource
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/** Profil affiché (compte ou bot). */
data class ProfileInfo(
    val id: String,
    val name: String,
    val username: String,
    val avatarUrl: String?,
    val bannerUrl: String?,
    val accentColor: Long?,
    val bio: String?,
    val pronouns: String?,
    val premium: Boolean,
)

data class GuildRow(val id: String, val name: String, val iconUrl: String?, val owner: Boolean)
/** [avatar] : adresse affichable (fichier gardé sur l'appareil, sinon distante). */
data class SavedAccountRow(val id: String, val name: String, val username: String, val avatar: String?)
data class BackupRow(val id: String, val name: String, val messageCount: Int, val updatedMs: Long, val preview: String, val pinned: Boolean, val folder: String? = null)

/** Dossier de la bibliothèque (sauvegardes et modèles). */
data class FolderRow(val id: String, val name: String, val color: String)

private fun parseProfile(json: String): ProfileInfo {
    // profil inattendu (champ manquant, autre forme) : profil vide plutôt qu'un plantage
    val o = runCatching { Lenient.parseToJsonElement(json) as? JsonObject }.getOrNull() ?: JsonObject(emptyMap())
    return ProfileInfo(
        o.str("id").orEmpty(), o.str("name").orEmpty(), o.str("username").orEmpty(), o.str("avatarUrl"), o.str("bannerUrl"),
        o.long("accentColor"), o.str("bio"), o.str("pronouns"), o.bool("premium") == true,
    )
}

private fun objects(json: String): List<JsonObject> =
    runCatching { (Lenient.parseToJsonElement(json) as JsonArray).mapNotNull { it as? JsonObject } }.getOrDefault(emptyList())

/**
 * Onglet « Vous » : compte Fluxer (profil, comptes enregistrés, serveurs), bot (profil, présence,
 * serveurs) et sauvegardes de l'éditeur. Tout passe par le cœur Rust.
 */
class ProfileModel(val core: CoreApi, private val scope: CoroutineScope) {
    var hasUser by mutableStateOf(core.hasUser())
        private set
    var account by mutableStateOf<ProfileInfo?>(null)
        private set
    var accountGuilds by mutableStateOf<List<GuildRow>?>(null)
        private set
    var accountError by mutableStateOf<String?>(null)
        private set
    var accountLoading by mutableStateOf(false)
        private set
    var accounts by mutableStateOf(readAccounts())
        private set
    /** Application web de l'instance (« Modifier le profil »). */
    var webapp by mutableStateOf<String?>(null)
        private set

    var hasBot by mutableStateOf(core.hasBotToken())
        private set
    var bot by mutableStateOf<ProfileInfo?>(null)
        private set
    var botGuilds by mutableStateOf<List<GuildRow>?>(null)
        private set
    var botError by mutableStateOf<String?>(null)
        private set
    var botState by mutableStateOf<BotState?>(core.botState())
        private set

    var backups by mutableStateOf(readBackups())
        private set

    /** Action réseau en cours (boutons « Enregistrer », connexion…). */
    var busy by mutableStateOf(false)
        private set

    init {
        // dès la première image : dernières données connues (lecture locale, sans réseau)
        if (hasUser) {
            account = core.cachedViewJson("profile", false)?.let(::parseProfile)
            accountGuilds = core.cachedViewJson("guilds", false)?.let(::guilds)
        }
        if (hasBot) {
            bot = core.cachedViewJson("profile", true)?.let(::parseProfile)
            botGuilds = core.cachedViewJson("guilds", true)?.let(::guilds)
        }
    }

    private fun readAccounts() = objects(core.savedAccountsJson()).map {
        SavedAccountRow(it.str("id").orEmpty(), it.str("global_name") ?: it.str("username").orEmpty(), it.str("username").orEmpty(), it.str("avatarUrl"))
    }

    private fun readBackups() = objects(core.backupsJson()).map {
        BackupRow(it.str("id").orEmpty(), it.str("name").orEmpty(), (it.long("messageCount") ?: 0).toInt(), it.long("updatedMs") ?: 0, it.str("preview").orEmpty(), it.bool("pinned") == true, it.str("folder"))
    }

    private fun guilds(json: String) = objects(json).map { GuildRow(it.str("id").orEmpty(), it.str("name").orEmpty(), it.str("iconUrl"), it.bool("owner") == true) }

    /* ---------- compte ---------- */

    /** Dernier chargement réussi (compte, bot) : pas de rechargement réseau à chaque visite. */
    private var accountAt: TimeSource.Monotonic.ValueTimeMark? = null
    private var botAt: TimeSource.Monotonic.ValueTimeMark? = null
    private fun fresh(at: TimeSource.Monotonic.ValueTimeMark?) = at != null && at.elapsedNow() < FRESH_FOR

    /** Profil et serveurs du compte : le cache s'affiche tout de suite, le réseau actualise en parallèle.
     *  `force` = false (ouverture d'un écran) : rien n'est rechargé si les données ont moins de 2 min. */
    fun loadAccount(force: Boolean = true) {
        hasUser = core.hasUser()
        accounts = readAccounts()
        if (!hasUser) { account = null; accountGuilds = null; accountAt = null; return }
        if (!force && account != null && fresh(accountAt)) return
        if (account == null) core.cachedViewJson("profile", false)?.let { account = parseProfile(it) }
        if (accountGuilds == null) core.cachedViewJson("guilds", false)?.let { accountGuilds = guilds(it) }
        accountLoading = true
        accountError = null
        scope.launch {
            if (webapp == null) webapp = runCatching { core.endpoints().webapp }.getOrNull()
            try {
                val g = async { runCatching { core.guildsJson(false) } }
                account = parseProfile(core.profileJson(false))
                accounts = readAccounts()
                accountGuilds = guilds(g.await().getOrThrow())
                accountAt = TimeSource.Monotonic.markNow()
            } catch (e: CoreException) {
                accountError = describe(e)
            } finally {
                accountLoading = false
            }
        }
    }

    fun login(login: String, password: String, onError: (String) -> Unit, onMfa: (String) -> Unit, onDone: () -> Unit) {
        busy = true
        scope.launch {
            try {
                when (val r = core.login(login.trim(), password)) {
                    is LoginResult.Mfa -> onMfa(r.ticket)
                    is LoginResult.Signed -> { loadAccount(); onDone() }
                }
            } catch (e: CoreException) {
                onError(describe(e))
            } finally {
                busy = false
            }
        }
    }

    fun loginMfa(ticket: String, code: String, onError: (String) -> Unit, onDone: () -> Unit) {
        busy = true
        scope.launch {
            try {
                core.loginMfa(ticket, code.filter(Char::isDigit))
                loadAccount()
                onDone()
            } catch (e: CoreException) {
                onError(describe(e))
            } finally {
                busy = false
            }
        }
    }

    fun cancelLogin() = core.cancelLogin()

    /** `onReauth` : il faut se reconnecter à ce compte. */
    /** Changement de compte immédiat : profil et serveurs du compte en cache tout de suite, token
     *  vérifié ensuite ; refusé, on revient au compte d'avant et on propose de se reconnecter. */
    fun switchAccount(id: String, onReauth: (SavedAccountRow) -> Unit) {
        val row = accounts.firstOrNull { it.id == id }
        val previous = account?.id?.takeIf { it != id }
        if (!core.switchAccountLocal(id)) { row?.let(onReauth); return }
        account = null; accountGuilds = null; accountAt = null
        loadAccount()
        scope.launch {
            val ok = runCatching { core.switchAccount(id) }.getOrDefault(true)
            if (!ok) {
                previous?.let { core.switchAccountLocal(it) }
                account = null; accountGuilds = null; accountAt = null
                loadAccount()
                row?.let(onReauth)
            }
        }
    }

    fun forgetAccount(id: String) {
        runCatching { core.forgetAccount(id) }
        accounts = readAccounts()
    }

    fun signOut() {
        scope.launch {
            runCatching { core.signOut() }
            loadAccount()
        }
    }

    /* ---------- bot ---------- */

    fun loadBot(force: Boolean = true) {
        hasBot = core.hasBotToken()
        botState = core.botState()
        if (!hasBot) { bot = null; botGuilds = null; botAt = null; return }
        if (!force && bot != null && fresh(botAt)) return
        if (bot == null) core.cachedViewJson("profile", true)?.let { bot = parseProfile(it) }
        if (botGuilds == null) core.cachedViewJson("guilds", true)?.let { botGuilds = guilds(it) }
        botError = null
        scope.launch {
            try {
                val g = async { runCatching { core.guildsJson(true) } }
                bot = parseProfile(core.profileJson(true))
                botGuilds = guilds(g.await().getOrThrow())
                botAt = TimeSource.Monotonic.markNow()
            } catch (e: CoreException) {
                botError = describe(e)
            }
        }
    }

    fun connectBot(token: String, onError: (String) -> Unit, onDone: () -> Unit) {
        busy = true
        scope.launch {
            try {
                core.setBotToken(token)
                val g = async { runCatching { core.guildsJson(true) } }
                bot = parseProfile(core.profileJson(true))
                hasBot = true
                botGuilds = g.await().getOrNull()?.let(::guilds) ?: emptyList()
                botAt = TimeSource.Monotonic.markNow()
                onDone()
            } catch (e: CoreException) {
                runCatching { core.setBotToken(null) }
                hasBot = false
                onError(describe(e))
            } finally {
                busy = false
            }
        }
    }

    fun disconnectBot() {
        scope.launch {
            runCatching { core.stopBot() }
            runCatching { core.setBotToken(null) }
            loadBot()
        }
    }

    /** Met le bot en ligne ou hors ligne, puis suit son état quelques secondes. */
    fun setBotOnline(on: Boolean) {
        scope.launch {
            try {
                if (on) core.startBot() else core.stopBot()
            } catch (e: CoreException) {
                botError = describe(e)
            }
            repeat(12) {
                botState = core.botState()
                if (botState?.status == "online" || botState?.status == "error" || (!on && botState?.status != "connecting")) return@launch
                delay(500)
            }
        }
    }

    fun refreshBotState() { botState = core.botState() }

    fun setPresence(status: String, text: String, settings: app.fluxerhooks.ui.SettingsModel?) {
        settings?.patch(
            "botPresence" to JsonObject(
                mapOf(
                    "autoStart" to kotlinx.serialization.json.JsonPrimitive(settings.json.child("botPresence")?.bool("autoStart") ?: true),
                    "status" to kotlinx.serialization.json.JsonPrimitive(status),
                    "text" to kotlinx.serialization.json.JsonPrimitive(text),
                ),
            ),
        )
        scope.launch { runCatching { core.setBotPresence(status, text) } }
    }

    /* ---------- sauvegardes ---------- */

    fun refreshBackups() { backups = readBackups() }

    /* ---------- dossiers ---------- */

    var folders by mutableStateOf(readFolders())
        private set

    private fun readFolders() = objects(core.foldersJson()).map { FolderRow(it.str("id").orEmpty(), it.str("name").orEmpty(), it.str("color").orEmpty()) }

    fun refreshFolders() { folders = readFolders() }
    fun createFolder(name: String, color: String): String? = runCatching { core.createFolder(name, color) }.getOrNull().also { refreshFolders() }
    fun renameFolder(id: String, name: String, color: String?) { runCatching { core.renameFolder(id, name, color) }; refreshFolders() }
    fun deleteFolder(id: String) { runCatching { core.deleteFolder(id) }; refreshFolders(); refreshBackups() }
    fun moveBackup(id: String, folder: String?) { runCatching { core.setItemFolder("backup", id, folder) }; refreshBackups() }
    fun moveTemplate(id: String, folder: String?) { runCatching { core.setItemFolder("template", id, folder) } }
    fun pinTemplate(id: String, pinned: Boolean) { runCatching { core.pinTemplate(id, pinned) } }
    /** Renvoie l'id de la sauvegarde (null en cas d'échec). */
    fun saveBackup(name: String, id: String? = null): String? = runCatching { core.saveBackup(name, id) }.getOrNull().also { refreshBackups() }
    fun renameBackup(id: String, name: String) { runCatching { core.renameBackup(id, name) }; refreshBackups() }
    fun deleteBackup(id: String) { runCatching { core.deleteBackup(id) }; refreshBackups() }
    fun pinBackup(id: String, pinned: Boolean) { runCatching { core.pinBackup(id, pinned) }; refreshBackups() }
    fun exportBackup(id: String): String? = runCatching { core.exportBackupJson(id) }.getOrNull()
}

private val FRESH_FOR = kotlin.time.Duration.parse("2m")

private fun JsonObject.child(k: String) = this[k] as? JsonObject

/**
 * Avatar et bannière (compte, bot) décodés en mémoire dès le lancement : à l'ouverture du profil,
 * ils sont déjà prêts à dessiner (fichiers gardés par le cœur, voir `profile_media.rs`).
 */
@androidx.compose.runtime.Composable
fun PrefetchProfileImages(profile: ProfileModel) {
    val context = coil3.compose.LocalPlatformContext.current
    // bureau : la page Comptes montre aussi l'avatar de chaque compte enregistré
    val saved = if (app.fluxerhooks.ui.LocalDesktop.current) profile.accounts.mapNotNull { it.avatar } else emptyList()
    val urls = listOfNotNull(profile.account?.avatarUrl, profile.account?.bannerUrl, profile.bot?.avatarUrl, profile.bot?.bannerUrl) + saved
    androidx.compose.runtime.LaunchedEffect(urls) {
        val loader = coil3.SingletonImageLoader.get(context)
        urls.forEach { loader.enqueue(coil3.request.ImageRequest.Builder(context).data(it).build()) }
    }
}
