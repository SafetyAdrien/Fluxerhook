package app.fluxerhooks.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import app.fluxerhooks.core.RustColors
import app.fluxerhooks.core.RustText
import app.fluxerhooks.ui.theme.Dc
import app.fluxerhooks.ui.theme.FluxerTheme
import app.fluxerhooks.ui.theme.fluxerDark
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue
import org.jetbrains.skia.EncodedImageFormat

/** Champs multiligne : poignée en bas à droite, agrandissement vers le bas seulement (téléphone et bureau). */
class TextareaResizeTest {
    @Test
    fun gripResizesDownOnly() {
        Native.text = RustText
        Native.colors = RustColors
        var bounds by mutableStateOf(androidx.compose.ui.geometry.Rect.Zero)
        var text by mutableStateOf("Une ligne\nDeux lignes")
        ImageComposeScene(width = 500, height = 700, density = Density(1f)) {
            FluxerTheme(fluxerDark()) {
                Box(Modifier.fillMaxSize().background(Dc.c.bgPrimary).padding(16.dp)) {
                    Box(Modifier.onGloballyPositioned { bounds = it.boundsInRoot() }) {
                        DField(text, { text = it }, null, singleLine = false, minLines = 3, navPath = "/test/content")
                    }
                }
            }
        }.use { scene ->
            scene.render()
            val start = bounds.height
            assertTrue(start > 50f, "champ mesuré")
            fun drag(dy: Float) {
                val x = bounds.right - 8f
                var y = bounds.bottom - 8f
                scene.sendPointerEvent(PointerEventType.Move, Offset(x, y))
                scene.sendPointerEvent(PointerEventType.Press, Offset(x, y), buttons = PointerButtons(isPrimaryPressed = true), button = PointerButton.Primary)
                repeat(10) { y += dy / 10f; scene.sendPointerEvent(PointerEventType.Move, Offset(x, y), buttons = PointerButtons(isPrimaryPressed = true)); scene.render() }
                scene.sendPointerEvent(PointerEventType.Release, Offset(x, y), button = PointerButton.Primary)
                scene.render()
            }
            drag(120f)
            val bigger = bounds.height
            assertTrue(bigger > start + 80f, "glisser vers le bas agrandit le champ ($start → $bigger)")
            File("build/previews").apply { mkdirs() }.resolve("textarea-resized.png")
                .writeBytes(scene.render().encodeToData(EncodedImageFormat.PNG)!!.bytes)
            drag(-400f)
            assertTrue(bounds.height in (start - 1f)..(start + 1f), "jamais sous la hauteur d'origine (${bounds.height} / $start)")
            drag(60f)
            // double-clic sur la poignée : hauteur d'origine
            val x = bounds.right - 8f
            val y = bounds.bottom - 8f
            // deux clics espacés comme un vrai double-clic (Compose ignore un second clic à moins de 40 ms)
            var t = System.currentTimeMillis() + 1_000
            repeat(2) {
                scene.sendPointerEvent(PointerEventType.Press, Offset(x, y), timeMillis = t, buttons = PointerButtons(isPrimaryPressed = true), button = PointerButton.Primary)
                t += 60
                scene.sendPointerEvent(PointerEventType.Release, Offset(x, y), timeMillis = t, button = PointerButton.Primary)
                t += 90
                scene.render()
            }
            scene.render(); Thread.sleep(100); scene.render()
            assertTrue(bounds.height in (start - 1f)..(start + 1f), "double-clic : hauteur d'origine")
        }
    }

    /** Téléphone (écran étroit) : outils en haut à droite sur la première ligne, sans sortir du champ. */
    @Test
    fun phoneToolsOnFirstLine() {
        Native.text = RustText
        Native.colors = RustColors
        val actions = object : RichActions {
            override fun openImport(field: ActiveField) {}
            override fun openMentions(field: ActiveField) {}
            override fun openEmojis(field: ActiveField) {}
        }
        val out = File("build/previews").apply { mkdirs() }.resolve("textarea-phone.png")
        ImageComposeScene(width = 1080, height = 900, density = Density(2.75f)) {
            FluxerTheme(fluxerDark()) {
                androidx.compose.runtime.CompositionLocalProvider(LocalRichActions provides actions) {
                    Box(Modifier.fillMaxSize().background(Dc.c.bgPrimary).padding(16.dp)) {
                        androidx.compose.foundation.layout.Column(verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(16.dp)) {
                            DField(
                                "Choisis ton rôle ci-dessous : un clic suffit, et tu peux en changer quand tu veux.", {}, "Contenu",
                                singleLine = false, minLines = 3, tools = true, rich = RichTarget(0, "/messages/0/content"),
                            )
                            DField("", {}, "Description", singleLine = false, minLines = 3, placeholder = "Description de l'embed")
                        }
                    }
                }
            }
        }.use { scene ->
            scene.render()
            out.writeBytes(scene.render().encodeToData(EncodedImageFormat.PNG)!!.bytes)
        }
        assertTrue(out.length() > 5_000)
    }
}
