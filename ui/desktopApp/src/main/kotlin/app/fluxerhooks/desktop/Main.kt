package app.fluxerhooks.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
    val dev = System.getenv("FLUXERHOOKS_CHANNEL") == "dev"
    setWindowClass(desktopId(dev))
    // Le cœur s'ouvre (base, trousseau — qui peut demander son déverrouillage) pendant que la
    // fenêtre se crée : elle s'affiche tout de suite au lieu d'attendre le trousseau.
    val dirName = if (dev) "fluxerhooks-dev" else "fluxerhooks"
    val home = System.getProperty("user.home")
    val cache = (System.getenv("XDG_CACHE_HOME") ?: "$home/.cache") + "/$dirName"
    val data = (System.getenv("XDG_DATA_HOME") ?: "$home/.local/share") + "/$dirName"
    val core = java.util.concurrent.CompletableFuture.supplyAsync {
        val name = runCatching { InetAddress.getLocalHost().hostName }.getOrDefault("Linux")
        RustCore(data, cache, "linux", name, secrets = null).also { it.startBackground() }
    }
    app(dev, cache, data, core)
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

private fun app(dev: Boolean, cache: String, data: String, pending: java.util.concurrent.CompletableFuture<RustCore>) = application {
    var core by remember { mutableStateOf(pending.getNow(null)) }
    LaunchedEffect(Unit) { if (core == null) core = withContext(Dispatchers.IO) { pending.get() } }
    // Mise à jour installée : la base est fermée avant que la nouvelle version ne se lance.
    val host = remember { DesktopHost(cache, data, dev) { runCatching { pending.getNow(null)?.close() } } }
    // Icône de la fenêtre et de la barre des tâches : celle choisie dans Paramètres › Icône de l'app.
    val icon = remember(host.iconKey) { host.appIconImage(host.iconKey)?.let { androidx.compose.ui.graphics.painter.BitmapPainter(it) } }
    // Fenêtre de bureau : 1440 × 900 au départ, jamais plus petite que 960 × 640.
    val windowState = rememberWindowState(size = androidx.compose.ui.unit.DpSize(1440.dp, 900.dp))
    // Mises à jour recherchées tant que la fenêtre n'est pas réduite (DiscoAppHooks : onStart / onStop).
    LaunchedEffect(windowState) { snapshotFlow { windowState.isMinimized }.collect { AppLifecycle.foreground = !it } }
    val close = {
        // cœur encore en cours d'ouverture : fermé dès qu'il est prêt
        pending.thenAccept { runCatching { it.flushDraft(); it.close() } }
        exitApplication()
    }
    Window(onCloseRequest = close, state = windowState, title = if (dev) "FluxerHooks Dev" else "FluxerHooks", icon = icon,
        // raccourcis clavier de l'app (palette, envoi, annuler…), même sans champ sélectionné
        onPreviewKeyEvent = { app.fluxerhooks.ui.DesktopKeys.handle(it) },
    ) {
        LaunchedEffect(Unit) { window.minimumSize = java.awt.Dimension(960, 640) }
        val c = core
        // fond de l'app le temps que le trousseau réponde (quelques millisecondes d'ordinaire)
        if (c == null) androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color(0xFF0C0B0E)))
        else FluxerHooksApp(c, host)
    }
}
