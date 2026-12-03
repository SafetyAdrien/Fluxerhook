package app.fluxerhooks.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import app.fluxerhooks.ui.AppHost
import app.fluxerhooks.ui.Native
import app.fluxerhooks.ui.UpdateAsset
import app.fluxerhooks.ui.settings.APP_ICONS
import java.io.File

/**
 * Linux : mises à jour selon la façon dont l'app a été installée.
 * - AppImage (variable `APPIMAGE`) : le fichier est remplacé sur place par la nouvelle version
 *   (cœur Rust, `install_appimage`), puis l'app se relance d'elle-même ;
 * - paquet .deb (lanceur jpackage dans /opt) : installé par apt après authentification
 *   (pkexec), puis l'app se relance ; sans pkexec, le paquet s'ouvre dans l'installateur du bureau ;
 * - lancée depuis les sources (`gradlew run`) : page de la version seulement.
 * FluxerHooks Dev ([dev]) prend l'AppImage Dev de chaque release, FluxerHooks l'AppImage normal.
 *
 * Icône de l'app : celle de la fenêtre (barre des tâches) change tout de suite ; le choix est gardé
 * dans [dataDir], et l'entrée du menu des applications qui lance cet AppImage prend la même icône.
 */
/** Identifiant de l'app sur le bureau : nom de l'entrée du menu et classe des fenêtres (WM_CLASS). */
fun desktopId(dev: Boolean) = if (dev) "fluxerhooks-dev" else "fluxerhooks"

class DesktopHost(
    cacheDir: String,
    private val dataDir: String,
    private val dev: Boolean,
    private val beforeRelaunch: () -> Unit,
) : AppHost {
    private val appImage: String? = System.getenv("APPIMAGE")?.takeIf { File(it).isFile }
    private val launcher: String? = System.getProperty("jpackage.app-path")?.takeIf { File(it).isFile }

    override val updateAsset: UpdateAsset = when {
        appImage != null -> if (dev) UpdateAsset.APP_IMAGE_DEV else UpdateAsset.APP_IMAGE
        launcher != null && launcher.startsWith("/opt/") && which("dpkg") != null -> UpdateAsset.DEB
        else -> UpdateAsset.NONE
    }

    override val updateDir: String = File(cacheDir, "updates").apply { mkdirs() }.path

    override fun installUpdate(path: String): String? {
        val file = File(path)
        if (!file.isFile) return "Le fichier téléchargé a disparu : télécharge-le à nouveau."
        return when (updateAsset) {
            UpdateAsset.APP_IMAGE, UpdateAsset.APP_IMAGE_DEV -> {
                val target = appImage ?: return "Emplacement de l'AppImage introuvable."
                if (!File(target).parentFile.canWrite()) {
                    return "Le dossier de l'AppImage est en lecture seule : remplace-le à la main par le fichier téléchargé."
                }
                Native.app?.installAppImage(path, target) ?: return "Erreur"
                relaunch(target)
                null
            }
            UpdateAsset.DEB -> {
                val apt = which("apt-get")
                val pkexec = which("pkexec")
                if (apt != null && pkexec != null) {
                    val p = ProcessBuilder(pkexec, apt, "install", "-y", "--allow-downgrades", file.absolutePath)
                        .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
                    when (p.waitFor()) {
                        0 -> { launcher?.let(::relaunch); null }
                        // pkexec : authentification refusée ou fenêtre fermée
                        126, 127 -> "Installation annulée."
                        // échec d'apt : l'installateur du bureau prend le relais
                        else -> { openFile(file); "Le paquet s'ouvre dans l'installateur du système." }
                    }
                } else {
                    openFile(file)
                    null
                }
            }
            else -> null
        }
    }

    /* ---------- Icône de l'app ---------- */

    private val iconChoice = File(dataDir, "app-icon.txt")

    /** Icône en place (clé de APP_ICONS), observée par la fenêtre. */
    var iconKey by mutableStateOf(
        runCatching { iconChoice.readText().trim() }.getOrNull()?.takeIf { k -> APP_ICONS.any { it.key == k } } ?: "default",
    )
        private set

    override val desktopLayout: Boolean get() = true

    override fun currentAppIcon(): String = iconKey

    override fun setAppIcon(key: String) {
        iconKey = key
        runCatching { iconChoice.parentFile.mkdirs(); iconChoice.writeText(key) }
        runCatching { syncDesktopEntry() }
    }

    /** « Défaut » de FluxerHooks Dev : la version orange. */
    private fun iconResource(key: String) = "/appicons/" + (if (key == "default" && dev) "default-dev" else key) + ".png"

    private fun iconBytes(key: String): ByteArray? = javaClass.getResourceAsStream(iconResource(key))?.use { it.readBytes() }

    override fun appIconImage(key: String): ImageBitmap? =
        iconBytes(key)?.let { org.jetbrains.skia.Image.makeFromEncoded(it).toComposeImageBitmap() }

    /**
     * Intégration au bureau d'un AppImage (comme Fluxer le fait pour le sien) : l'entrée
     * `~/.local/share/applications/<id>.desktop` lance cet AppImage, porte la classe de la fenêtre
     * ([DESKTOP_ID], que KDE et GNOME rattachent à l'entrée) et l'icône choisie par chemin absolu
     * (une image par icône : aucun cache d'icônes du thème ne garde l'ancienne). D'autres entrées
     * qui lancent cet AppImage prennent la même icône. Faite au démarrage et à chaque changement
     * d'icône ; rien n'est réécrit quand l'entrée est déjà à jour.
     */
    fun syncDesktopEntry() {
        val exe = appImage ?: return
        val home = System.getProperty("user.home")
        val apps = File(System.getenv("XDG_DATA_HOME") ?: "$home/.local/share", "applications").apply { mkdirs() }
        val bytes = iconBytes(iconKey) ?: return
        val png = File(dataDir, "icons/app-${iconResource(iconKey).substringAfterLast('/')}")
        if (!png.isFile || !png.readBytes().contentEquals(bytes)) png.apply { parentFile.mkdirs(); writeBytes(bytes) }
        var changed = false
        val own = File(apps, "${desktopId(dev)}.desktop")
        val name = if (dev) "FluxerHooks Dev" else "FluxerHooks"
        val entry = listOf(
            "[Desktop Entry]",
            "Type=Application",
            "Name=$name",
            "GenericName=Webhook editor for Fluxer",
            "GenericName[fr]=Éditeur de webhooks pour Fluxer",
            "Comment=Create, preview and send rich messages on Fluxer" + if (dev) " (Dev channel)" else "",
            "Comment[fr]=Crée, prévisualise et envoie des messages riches sur Fluxer" + if (dev) " (canal Dev)" else "",
            "Exec=\"$exe\" %U",
            "TryExec=$exe",
            "Icon=${png.path}",
            "Terminal=false",
            "Categories=Development;",
            "Keywords=fluxer;webhook;discohook;",
            "StartupWMClass=${desktopId(dev)}",
            "StartupNotify=true",
            "SingleMainWindow=true",
            "X-Generated-By=fluxerhooks",
        ).joinToString("\n", postfix = "\n")
        if (runCatching { own.readText() }.getOrNull() != entry) { own.writeText(entry); changed = true }
        // autres entrées qui lancent cet AppImage (créées à la main) : même icône
        val others = apps.listFiles { f -> f.name.endsWith(".desktop") && f.name != own.name }.orEmpty()
            .filter { f -> runCatching { f.readLines() }.getOrDefault(emptyList()).any { it.startsWith("Exec=") && it.contains(exe) } }
        for (other in others) {
            val lines = other.readLines()
            val next = lines.map { if (it.startsWith("Icon=")) "Icon=${png.path}" else it }
            if (next != lines) { other.writeText(next.joinToString("\n", postfix = "\n")); changed = true }
        }
        // KDE relit ses entrées de menu ; ailleurs, le menu les relit tout seul.
        if (changed) which("kbuildsycoca6")?.let { runCatching { ProcessBuilder(it).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start() } }
    }

    override fun openUrl(url: String) {
        runCatching {
            if (java.awt.Desktop.isDesktopSupported() && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.BROWSE)) {
                java.awt.Desktop.getDesktop().browse(java.net.URI(url))
            } else {
                ProcessBuilder("xdg-open", url).start()
            }
        }
    }

    private fun openFile(file: File) {
        runCatching { ProcessBuilder("xdg-open", file.absolutePath).start() }
    }

    /**
     * Relance l'app depuis [executable] une fois ce processus terminé (une seconde d'attente : la
     * base de données est fermée proprement avant), puis quitte.
     */
    private fun relaunch(executable: String) {
        beforeRelaunch()
        ProcessBuilder("/bin/sh", "-c", "sleep 1; exec \"\$0\"", executable)
            .redirectOutput(ProcessBuilder.Redirect.DISCARD)
            .redirectError(ProcessBuilder.Redirect.DISCARD)
            .start()
        kotlin.system.exitProcess(0)
    }

    private fun which(cmd: String): String? =
        System.getenv("PATH").orEmpty().split(':').map { File(it, cmd) }.firstOrNull { it.canExecute() }?.path

    init {
        // Entrée du menu et icône à jour dès le lancement (après une mise à jour aussi). En dernier :
        // les propriétés de la classe (icône choisie…) sont alors toutes initialisées.
        Thread { runCatching { syncDesktopEntry() } }.apply { isDaemon = true }.start()
    }
}
