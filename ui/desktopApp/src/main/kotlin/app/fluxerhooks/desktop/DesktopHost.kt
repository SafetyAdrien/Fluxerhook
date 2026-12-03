package app.fluxerhooks.desktop

import app.fluxerhooks.ui.AppHost
import app.fluxerhooks.ui.Native
import app.fluxerhooks.ui.UpdateAsset
import java.io.File

/**
 * Linux : mises à jour selon la façon dont l'app a été installée.
 * - AppImage (variable `APPIMAGE`) : le fichier est remplacé sur place par la nouvelle version
 *   (cœur Rust, `install_appimage`), puis l'app se relance d'elle-même ;
 * - paquet .deb (lanceur jpackage dans /opt) : installé par apt après authentification
 *   (pkexec), puis l'app se relance ; sans pkexec, le paquet s'ouvre dans l'installateur du bureau ;
 * - lancée depuis les sources (`gradlew run`) : page de la version seulement.
 * FluxerHooks Dev ([dev]) prend l'AppImage Dev de chaque release, FluxerHooks l'AppImage normal.
 */
class DesktopHost(cacheDir: String, private val dev: Boolean, private val beforeRelaunch: () -> Unit) : AppHost {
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
}
