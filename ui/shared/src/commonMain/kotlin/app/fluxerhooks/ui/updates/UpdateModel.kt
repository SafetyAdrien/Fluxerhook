package app.fluxerhooks.ui.updates

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import app.fluxerhooks.ui.AppHost
import app.fluxerhooks.ui.AppLifecycle
import app.fluxerhooks.ui.BuildInfo
import app.fluxerhooks.ui.ChangelogEntry
import app.fluxerhooks.ui.CoreApi
import app.fluxerhooks.ui.CoreException
import app.fluxerhooks.ui.EmptyObj
import app.fluxerhooks.ui.Lenient
import app.fluxerhooks.ui.Native
import app.fluxerhooks.ui.UpdateAsset
import app.fluxerhooks.ui.UpdateInfo
import app.fluxerhooks.ui.bool
import app.fluxerhooks.ui.deleteUpdateFiles
import app.fluxerhooks.ui.fileLength
import app.fluxerhooks.ui.nowMs
import app.fluxerhooks.ui.str
import app.fluxerhooks.ui.tr
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Mises à jour de l'app, reprises de DiscoAppHooks (AppViewModel › « app updates » et « live update
 * checks ») : vérification au démarrage puis toutes les 10 secondes tant que l'app est à l'écran
 * (flux Atom de GitHub, sans limite d'appels), popup annoncée une fois par version, téléchargement
 * avec progression, installation, notes de version affichées une fois après chaque mise à jour.
 *
 * L'état propre à l'appareil (dernière version vue, popup fermée, vérification automatique) est
 * gardé hors des paramètres synchronisés : deux appareils liés ne sont pas à la même version.
 */
class UpdateModel(
    private val core: CoreApi,
    val host: AppHost,
    private val scope: CoroutineScope,
    private val toast: (String) -> Unit = {},
) {
    sealed interface Banner {
        data class Available(val info: UpdateInfo) : Banner
    }

    val currentVersion: String = BuildInfo.VERSION_NAME
    val updateSource: String = BuildInfo.UPDATE_SOURCE
    val githubRepo: String = BuildInfo.GITHUB_REPO
    val gitSha: String = BuildInfo.GIT_SHA

    var update by mutableStateOf<UpdateInfo?>(null); private set
    var updateChecking by mutableStateOf(false); private set
    var updateMessage by mutableStateOf<String?>(null); private set
    /** null : rien en cours ; 0..1 : téléchargement (-1 : taille inconnue). */
    var downloadProgress by mutableStateOf<Float?>(null); private set
    var downloaded by mutableStateOf<String?>(null); private set
    var installing by mutableStateOf(false); private set
    var banner by mutableStateOf<Banner?>(null)
    val changelog: List<ChangelogEntry> by lazy { Native.app?.changelog().orEmpty() }
    /** Versions montrées par « Nouveautés » (une fois après une mise à jour). */
    var whatsNew by mutableStateOf<List<ChangelogEntry>?>(null)

    private var state: JsonObject = readState()
    var autoCheck by mutableStateOf(state.bool("autoUpdateCheck") ?: true); private set

    private var lastUpdateCheck = 0L
    /** Installation interrompue pour demander l'autorisation d'installer : reprise au retour dans l'app. */
    private var resumeInstall = false
    private var announced: String? = null
    private var knownTag: String? = null

    init {
        startupUpdateLogic()
    }

    private fun readState(): JsonObject =
        runCatching { core.get(STATE_KEY)?.let { Lenient.parseToJsonElement(it) as JsonObject } }.getOrNull() ?: EmptyObj

    private fun saveState(vararg values: Pair<String, Any?>) {
        val next = state.toMutableMap()
        for ((k, v) in values) {
            next[k] = when (v) {
                null -> kotlinx.serialization.json.JsonNull
                is Boolean -> JsonPrimitive(v)
                else -> JsonPrimitive(v.toString())
            }
        }
        state = JsonObject(next)
        runCatching { core.set(STATE_KEY, state.toString()) }
    }

    fun showWhatsNew() {
        whatsNew = changelog.take(1)
    }

    private fun startupUpdateLogic() {
        val lastSeen = state.str("lastSeenVersion")
        if (lastSeen != currentVersion) {
            if (lastSeen != null) {
                // Mise à jour depuis le dernier lancement : ce qui a changé, une fois.
                val fresh = changelog.filter { Native.app?.versionIsNewer(it.version, lastSeen) == true }
                whatsNew = fresh.ifEmpty { changelog.take(1) }
                // Le fichier qui vient d'être installé (APK, AppImage, .deb) ne sert plus.
                val dir = host.updateDir
                if (dir.isNotBlank()) scope.launch(Dispatchers.Default) { runCatching { deleteUpdateFiles(dir) } }
            }
            saveState("lastSeenVersion" to currentVersion)
        }
        // La première vérification automatique part de [run], dès que l'app est à l'écran.
    }

    fun toggleAutoCheck(on: Boolean) {
        autoCheck = on
        saveState("autoUpdateCheck" to on)
    }

    fun checkForUpdates(manual: Boolean) {
        if (updateSource.isBlank()) {
            updateMessage = tr("Aucune source de mises à jour n'est configurée dans cette version.")
            return
        }
        scope.launch { fetchUpdate(manual) }
    }

    /** Vérification complète (notes et fichier). true : réponse définitive pour cette version. */
    private suspend fun fetchUpdate(manual: Boolean): Boolean {
        if (updateChecking) return false
        updateChecking = true
        val r = runCatching { core.checkForUpdate(updateSource, currentVersion, host.updateAsset) }
        updateChecking = false
        lastUpdateCheck = nowMs()
        val info = r.getOrElse { updateMessage = describeUpdateError(it); return false }
        update = info
        updateMessage = if (info == null) tr("FluxerHooks est à jour.") else null
        if (info == null) return true
        // Release dont le fichier de cette plateforme est encore en cours d'envoi : redemander au
        // prochain sondage (sans popup qui ne proposerait que la page de la version).
        if (info.assetUrl == null && (host.updateAsset != UpdateAsset.NONE || info.pageUrl == null)) return false
        // La popup s'affiche une fois par nouvelle version (pas à chaque vérification).
        if (!manual && banner == null && state.str("dismissedUpdate") != info.version && announced != info.version) {
            announced = info.version
            banner = Banner.Available(info)
        }
        return true
    }

    /**
     * Vérification automatique pendant que l'app est ouverte : sonde le flux des versions (sans
     * cache ni limite) et ne demande la release complète qu'à l'apparition d'une nouvelle étiquette.
     */
    private suspend fun pollUpdate() {
        val latest = runCatching { core.latestReleaseTag(updateSource) }.getOrNull()
        when {
            // source qui n'est pas un dépôt GitHub (ou flux injoignable) : vérification complète, moins souvent
            latest == null -> if (nowMs() - lastUpdateCheck >= UPDATE_FALLBACK_MS) fetchUpdate(manual = false)
            latest == knownTag -> {}
            Native.app?.versionIsNewer(latest, currentVersion) != true -> knownTag = latest
            fetchUpdate(manual = false) -> knownTag = latest
        }
    }

    /**
     * Boucle des vérifications : toutes les [UPDATE_POLL_MS] tant que l'app est à l'écran (et tout
     * de suite quand on y revient), arrêtée en arrière-plan.
     */
    suspend fun run() {
        snapshotFlow { AppLifecycle.foreground }.collectLatest { foreground ->
            if (!foreground) return@collectLatest
            // Retour du réglage « Installer des applis inconnues » : l'installation continue d'elle-même.
            if (resumeInstall && downloaded != null && host.canInstall) {
                resumeInstall = false
                installUpdate()
            }
            while (true) {
                if (autoCheck && updateSource.isNotBlank() && downloadProgress == null && banner == null) pollUpdate()
                delay(UPDATE_POLL_MS)
            }
        }
    }

    fun dismissBanner() {
        val b = banner
        if (b is Banner.Available) saveState("dismissedUpdate" to b.info.version)
        banner = null
    }

    fun downloadUpdate() {
        val info = update ?: return
        val url = info.assetUrl ?: run { info.pageUrl?.let { host.openUrl(it) }; return }
        if (downloadProgress != null) return
        val name = info.assetName?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "FluxerHooks-${info.version}"
        val dest = "${host.updateDir.trimEnd('/')}/$name"
        scope.launch {
            downloadProgress = 0f
            downloaded = null
            val poll = launch {
                while (true) {
                    val total = info.assetSize
                    downloadProgress = if (total > 0) (fileLength("$dest.part").toFloat() / total).coerceIn(0f, 1f) else -1f
                    delay(150)
                }
            }
            val r = runCatching { core.downloadUpdate(url, dest, info.assetSize, info.checksumsUrl, info.assetName) }
            poll.cancel()
            downloadProgress = null
            r.onSuccess { downloaded = dest; installUpdate() }.onFailure { toast(describeUpdateError(it)) }
        }
    }

    fun installUpdate() {
        val file = downloaded ?: return
        if (installing) return
        installing = true
        scope.launch {
            val message = withContext(Dispatchers.Default) { runCatching { host.installUpdate(file) }.getOrElse { describeUpdateError(it) } }
            resumeInstall = message != null && !host.canInstall
            installing = false
            // messages de la plateforme écrits en français : traduits ici
            message?.let { toast(tr(it)) }
        }
    }

    fun openUrl(url: String) = host.openUrl(url)

    private companion object {
        /** Clé de stockage locale (jamais synchronisée). */
        const val STATE_KEY = "fluxerhooks:updates:v1"
        /** Flux des versions de GitHub (Atom) : léger et sans limite d'appels, sondé souvent. */
        const val UPDATE_POLL_MS = 10 * 1000L
        const val UPDATE_FALLBACK_MS = 10 * 60 * 1000L
    }
}

/** Texte d'une erreur de mise à jour, dans la langue de l'app. */
fun describeUpdateError(e: Throwable): String {
    val c = e as? CoreException
    return tr(
        when (c?.code) {
            "update_source_missing" -> "Aucune source de mises à jour n'est configurée dans cette version."
            "update_too_large" -> "Fichier de mise à jour trop volumineux."
            "update_incomplete" -> "Téléchargement incomplet : réessaie."
            "update_checksum_mismatch" -> "Fichier de mise à jour abîmé (empreinte différente) : réessaie."
            "update_unsigned" -> "Cette version n'est pas signée par FluxerHooks : elle n'a pas été installée."
            "update_bad_signature" -> "Signature de la mise à jour invalide : elle n'a pas été installée."
            "bad_appimage_path" -> "Emplacement de l'AppImage introuvable."
            else -> when (c?.kind) {
                "network" -> "Connexion impossible au serveur des mises à jour."
                "timeout" -> "Le serveur des mises à jour ne répond pas."
                else -> return e.message ?: tr("Erreur")
            }
        },
    )
}

/** Mises à jour de l'app, pour les écrans qui les affichent (À propos, pied de page). */
val LocalUpdates = staticCompositionLocalOf<UpdateModel?> { null }
