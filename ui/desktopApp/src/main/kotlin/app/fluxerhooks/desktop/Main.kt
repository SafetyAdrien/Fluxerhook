package app.fluxerhooks.desktop

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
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
fun main() = application {
    val dev = System.getenv("FLUXERHOOKS_CHANNEL") == "dev"
    val dirName = if (dev) "fluxerhooks-dev" else "fluxerhooks"
    val home = System.getProperty("user.home")
    val cache = (System.getenv("XDG_CACHE_HOME") ?: "$home/.cache") + "/$dirName"
    val core = remember {
        val data = System.getenv("XDG_DATA_HOME") ?: "$home/.local/share"
        val name = runCatching { InetAddress.getLocalHost().hostName }.getOrDefault("Linux")
        RustCore("$data/$dirName", cache, "linux", name, secrets = null).also { it.startBackground() }
    }
    // Mise à jour installée : la base est fermée avant que la nouvelle version ne se lance.
    val host = remember { DesktopHost(cache, dev) { runCatching { core.close() } } }
    val windowState = rememberWindowState()
    // Mises à jour recherchées tant que la fenêtre n'est pas réduite (DiscoAppHooks : onStart / onStop).
    LaunchedEffect(windowState) { snapshotFlow { windowState.isMinimized }.collect { AppLifecycle.foreground = !it } }
    Window(onCloseRequest = { core.close(); exitApplication() }, state = windowState, title = if (dev) "FluxerHooks Dev" else "FluxerHooks") {
        FluxerHooksApp(core, host)
    }
}
