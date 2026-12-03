package app.fluxerhooks.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import app.fluxerhooks.core.RustColors
import app.fluxerhooks.core.RustText
import app.fluxerhooks.ui.settings.APP_ICONS
import app.fluxerhooks.ui.settings.AppIconCountdown
import app.fluxerhooks.ui.settings.AppIconModel
import app.fluxerhooks.ui.settings.AppIconRow
import app.fluxerhooks.ui.settings.AppIconScreen
import app.fluxerhooks.ui.settings.appIcon
import app.fluxerhooks.ui.theme.Dc
import app.fluxerhooks.ui.theme.FluxerTheme
import app.fluxerhooks.ui.theme.fluxerDark
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.jetbrains.skia.EncodedImageFormat

/** Paramètres › Icône de l'app : le choix survit à la page, comme demandé (pas comme DiscoAppHooks). */
class AppIconTest {
    private class Host(override val appIconNeedsRestart: Boolean) : AppHost {
        @Volatile var icon = "default"
        val applied = mutableListOf<String>()
        @Volatile var restarts = 0
        override val updateAsset = UpdateAsset.NONE
        override val updateDir = ""
        override fun installUpdate(path: String): String? = null
        override fun openUrl(url: String) {}
        override fun currentAppIcon() = icon
        override fun setAppIcon(key: String) { icon = key; applied += key }
        override fun restartApp() { restarts++ }
        override fun appIconImage(key: String): ImageBitmap? {
            val f = File("../desktopApp/src/main/resources/appicons/$key.png")
            return if (f.isFile) org.jetbrains.skia.Image.makeFromEncoded(f.readBytes()).toComposeImageBitmap() else null
        }
    }

    private fun model(host: Host, countdown: Int = 1) = AppIconModel(host, CoroutineScope(Dispatchers.Default), countdown)

    @Test
    fun androidChoiceSurvivesLeavingThePage() {
        Native.text = RustText
        Native.colors = RustColors
        AppLifecycle.foreground = true
        val host = Host(appIconNeedsRestart = true)
        val icons = model(host)
        var pageOpen by mutableStateOf(true)
        ImageComposeScene(width = 420, height = 820, density = Density(1.5f)) {
            FluxerTheme(fluxerDark()) {
                Box(Modifier.fillMaxSize()) {
                    if (pageOpen) AppIconScreen(icons) { pageOpen = false }
                }
            }
        }.use { scene ->
            scene.render()
            icons.choose(appIcon("menthe"))
            scene.render()
            assertEquals("menthe", icons.pending?.key)
            // on quitte la page (et les paramètres) pendant le compte à rebours
            pageOpen = false
            scene.render()
            runBlocking { withTimeout(5000) { while (host.applied.isEmpty() || icons.pending != null) delay(20) } }
        }
        assertEquals(listOf("menthe"), host.applied, "le changement n'est pas annulé")
        assertEquals("menthe", icons.current)
        assertEquals(1, host.restarts)
    }

    @Test
    fun cancelAndSwitchDuringCountdown() = runBlocking {
        val host = Host(appIconNeedsRestart = true)
        val icons = model(host, countdown = 2)
        icons.choose(appIcon("rose"))
        delay(300)
        // autre choix pendant le compte à rebours : il repart avec la nouvelle icône
        icons.choose(appIcon("verre"))
        assertEquals("verre", icons.pending?.key)
        assertEquals(2, icons.seconds)
        icons.cancel()
        delay(2600)
        assertTrue(host.applied.isEmpty(), "« Annuler » arrête tout")
        assertNull(icons.pending)
        // choisir l'icône déjà en place ne fait rien
        icons.choose(appIcon("default"))
        assertNull(icons.pending)
    }

    @Test
    fun linuxAppliesAtOnce() {
        val host = Host(appIconNeedsRestart = false)
        val icons = model(host)
        icons.choose(appIcon("envoi"))
        assertEquals(listOf("envoi"), host.applied)
        assertEquals("envoi", icons.current)
        assertNull(icons.pending)
        assertEquals(0, host.restarts)
    }

    @Test
    fun render() {
        Native.text = RustText
        Native.colors = RustColors
        val host = Host(appIconNeedsRestart = true)
        val icons = AppIconModel(host, CoroutineScope(Dispatchers.Default), countdown = 3)
        assertTrue(APP_ICONS.all { icons.image(it.key) != null }, "une image par icône (resources/appicons)")
        icons.choose(appIcon("violet"))
        val out = File("build/previews").apply { mkdirs() }.resolve("app-icons.png")
        ImageComposeScene(width = 420, height = 980, density = Density(1.5f)) {
            FluxerTheme(fluxerDark()) {
                Box(Modifier.fillMaxSize().background(Dc.c.bgPrimary)) {
                    Column {
                        AppIconRow(icons) {}
                        AppIconScreen(icons) {}
                    }
                    AppIconCountdown(icons, Modifier.align(androidx.compose.ui.Alignment.BottomCenter))
                }
            }
        }.use { scene ->
            scene.render()
            out.writeBytes(scene.render(500_000_000).encodeToData(EncodedImageFormat.PNG)!!.bytes)
        }
        icons.cancel()
        assertTrue(out.length() > 5_000)
    }
}
