package app.fluxerhooks.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Ce que la plateforme fournit à l'interface commune : installation des mises à jour (APK sur
 * Android, AppImage ou paquet .deb sur Linux) et ouverture des liens.
 */
interface AppHost {
    /** Fichier de mise à jour que cette installation sait appliquer. */
    val updateAsset: UpdateAsset
    /** Dossier où les mises à jour sont téléchargées. */
    val updateDir: String
    /**
     * Installe la mise à jour téléchargée (appelé hors du fil de l'interface). Renvoie un message à
     * afficher (permission à accorder, erreur) ou null quand l'installation est lancée.
     */
    fun installUpdate(path: String): String?
    /**
     * L'app a le droit de lancer l'installation (Android 8+ : « Installer des applis inconnues »).
     * Tant que non, [installUpdate] ouvre le réglage, et l'installation reprend au retour dans l'app.
     */
    val canInstall: Boolean get() = true
    fun openUrl(url: String)
}

/** Aperçus et tests : rien à installer. */
object NoHost : AppHost {
    override val updateAsset = UpdateAsset.NONE
    override val updateDir = ""
    override fun installUpdate(path: String): String? = null
    override fun openUrl(url: String) {}
}

/**
 * App visible à l'écran (Android : entre onStart et onStop ; bureau : fenêtre non réduite).
 * Les mises à jour ne sont recherchées que pendant ce temps, comme DiscoAppHooks.
 */
object AppLifecycle {
    var foreground by mutableStateOf(true)
}

/** Taille actuelle d'un fichier (0 s'il n'existe pas) : progression d'un téléchargement. */
expect fun fileLength(path: String): Long

/** Supprime les mises à jour téléchargées (fichiers `FluxerHooks-…`, `fluxerhooks_…`, `.part`) de [dir]. */
expect fun deleteUpdateFiles(dir: String)
