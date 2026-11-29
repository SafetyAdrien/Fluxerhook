package app.fluxerhooks.desktop

import androidx.compose.runtime.remember
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import app.fluxerhooks.core.RustCore
import app.fluxerhooks.ui.FluxerHooksApp
import java.net.InetAddress

/** FluxerHooks pour Linux : données dans XDG_DATA_HOME, cache dans XDG_CACHE_HOME. */
fun main() = application {
    val core = remember {
        val home = System.getProperty("user.home")
        val data = System.getenv("XDG_DATA_HOME") ?: "$home/.local/share"
        val cache = System.getenv("XDG_CACHE_HOME") ?: "$home/.cache"
        val name = runCatching { InetAddress.getLocalHost().hostName }.getOrDefault("Linux")
        RustCore("$data/fluxerhooks", "$cache/fluxerhooks", "linux", name, secrets = null).also { it.startBackground() }
    }
    Window(onCloseRequest = { core.close(); exitApplication() }, title = "FluxerHooks") {
        FluxerHooksApp(core)
    }
}
