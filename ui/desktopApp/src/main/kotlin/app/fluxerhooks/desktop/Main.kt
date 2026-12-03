package app.fluxerhooks.desktop

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import app.fluxerhooks.core.RustCore
import app.fluxerhooks.ui.AppLifecycle
import app.fluxerhooks.ui.FluxerHooksApp
import java.net.InetAddress

/**
 * FluxerHooks pour Linux : données dans XDG_DATA_HOME, cache dans XDG_CACHE_HOME.
 * FluxerHooks Dev (future Canary, `FLUXERHOOKS_CHANNEL=dev`, posé par le lanceur de son AppImage) est
 * une app à part, comme sur Android : dossiers `fluxerhooks-dev`, fenêtre « FluxerHooks Dev ».
 */
fun main() {
    setWindowClass(desktopId(System.getenv("FLUXERHOOKS_CHANNEL") == "dev"))
    app()
}

/**
 * Classe des fenêtres (WM_CLASS) : par défaut le nom de la classe Java (« app-fluxerhooks-desktop-
 * MainKt ») ; ici le nom de l'entrée du menu, que KDE et GNOME utilisent pour l'icône de la barre
 * des tâches. Il faut `--add-opens java.desktop/sun.awt.X11` (build.gradle.kts) ; sans, la classe
 * Java reste.
 */
private fun setWindowClass(name: String) {
    runCatching {
        val toolkit = java.awt.Toolkit.getDefaultToolkit()
        toolkit.javaClass.getDeclaredField("awtAppClassName").apply { isAccessible = true }.set(null, name)
    }
}

private fun app() = application {
    val dev = System.getenv("FLUXERHOOKS_CHANNEL") == "dev"
    val dirName = if (dev) "fluxerhooks-dev" else "fluxerhooks"
    val home = System.getProperty("user.home")
    val cache = (System.getenv("XDG_CACHE_HOME") ?: "$home/.cache") + "/$dirName"
    val data = (System.getenv("XDG_DATA_HOME") ?: "$home/.local/share") + "/$dirName"
    val core = remember {
        val name = runCatching { InetAddress.getLocalHost().hostName }.getOrDefault("Linux")
        RustCore(data, cache, "linux", name, secrets = null).also { it.startBackground() }
    }
    // Mise à jour installée : la base est fermée avant que la nouvelle version ne se lance.
    val host = remember { DesktopHost(cache, data, dev) { runCatching { core.close() } } }
    // Icône de la fenêtre et de la barre des tâches : celle choisie dans Paramètres › Icône de l'app.
    val icon = remember(host.iconKey) { host.appIconImage(host.iconKey)?.let { androidx.compose.ui.graphics.painter.BitmapPainter(it) } }
    // Fenêtre de bureau : 1440 × 900 au départ, jamais plus petite que 960 × 640.
    val windowState = rememberWindowState(size = androidx.compose.ui.unit.DpSize(1440.dp, 900.dp))
    // Mises à jour recherchées tant que la fenêtre n'est pas réduite (DiscoAppHooks : onStart / onStop).
    LaunchedEffect(windowState) { snapshotFlow { windowState.isMinimized }.collect { AppLifecycle.foreground = !it } }
    Window(onCloseRequest = { core.close(); exitApplication() }, state = windowState, title = if (dev) "FluxerHooks Dev" else "FluxerHooks", icon = icon,
        // raccourcis clavier de l'app (palette, envoi, annuler…), même sans champ sélectionné
        onPreviewKeyEvent = { app.fluxerhooks.ui.DesktopKeys.handle(it) },
    ) {
        LaunchedEffect(Unit) { window.minimumSize = java.awt.Dimension(960, 640) }
        FluxerHooksApp(core, host)
    }
}
