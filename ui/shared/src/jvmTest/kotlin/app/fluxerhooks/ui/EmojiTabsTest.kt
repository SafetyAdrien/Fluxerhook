package app.fluxerhooks.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import app.fluxerhooks.core.RustColors
import app.fluxerhooks.core.RustText
import app.fluxerhooks.ui.editor.EmojiPickerContent
import app.fluxerhooks.ui.theme.Dc
import app.fluxerhooks.ui.theme.FluxerTheme
import app.fluxerhooks.ui.theme.fluxerDark
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image

/** Onglets du sélecteur d'émojis : le premier (serveur) porte le symbole de Fluxer, en bleu. */
class EmojiTabsTest {
    @Test
    fun serverTabIsFluxerBlue() {
        Native.text = RustText
        Native.colors = RustColors
        val out = File("build/previews").apply { mkdirs() }.resolve("emoji-tabs.png")
        ImageComposeScene(width = 1080, height = 420, density = Density(2.75f)) {
            FluxerTheme(fluxerDark()) {
                Column(Modifier.background(Dc.c.bgSecondaryAlt).padding(16.dp)) {
                    EmojiPickerContent(listOf(NamedItem("111111111111111111", "pepe")), emptyList(), serverHint = null, loading = false) {}
                }
            }
        }.use { scene ->
            out.writeBytes(scene.render().encodeToData(EncodedImageFormat.PNG)!!.bytes)
        }
        // pixels bleu Fluxer (#4641D9) dans le premier onglet, sous le champ de recherche
        val bmp = org.jetbrains.skia.Bitmap.makeFromImage(Image.makeFromEncoded(out.readBytes()))
        var blue = 0
        for (x in 40 until 200) for (y in 150 until 300) {
            val c = bmp.getColor(x, y)
            val r = (c shr 16) and 0xFF; val g = (c shr 8) and 0xFF; val b = c and 0xFF
            if (b > 180 && r in 50..90 && g in 45..85) blue++
        }
        assertTrue(blue > 200, "symbole de Fluxer en bleu dans l'onglet serveur ($blue px)")
    }
}
