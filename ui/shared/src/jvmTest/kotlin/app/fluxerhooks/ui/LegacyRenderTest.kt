package app.fluxerhooks.ui

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import app.fluxerhooks.core.RustColors
import app.fluxerhooks.core.RustText
import app.fluxerhooks.ui.legacy.LegacySheet
import app.fluxerhooks.ui.legacy.LegacyStart
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue
import org.jetbrains.skia.EncodedImageFormat

/** Ancienne interface (Paramètres › Apparence › Ancienne) : accueil, éditeur, paramètres, au format du téléphone. */
class LegacyRenderTest {
    private fun newCore(): app.fluxerhooks.core.RustCore {
        val dir = kotlin.io.path.createTempDirectory("fh-legacy").toFile()
        return app.fluxerhooks.core.RustCore(dir.resolve("data").path, dir.resolve("cache").path, "linux", "test", app.fluxerhooks.core.MemorySecretStorage())
    }

    private fun shot(name: String, page: String, tab: String = "editor", sheet: LegacySheet? = null, doc: String? = null, height: Int = 2400) {
        Native.text = RustText
        Native.colors = RustColors
        val core = newCore()
        core.patchSettings("""{"uiStyle":"legacy","language":"${System.getProperty("legacy.lang") ?: "fr"}"}""")
        doc?.let { core.docImport(it) }
        LegacyStart.page = page; LegacyStart.tab = tab; LegacyStart.sheet = sheet
        val out = File("build/previews/legacy").apply { mkdirs() }.resolve("$name.png")
        try {
            ImageComposeScene(width = 1080, height = height, density = Density(3f)) { FluxerHooksApp(core) }.use { scene ->
                repeat(6) { scene.render(); Thread.sleep(150) }
                out.writeBytes(scene.render(System.nanoTime()).encodeToData(EncodedImageFormat.PNG)!!.bytes)
            }
        } finally {
            LegacyStart.page = "home"; LegacyStart.tab = "editor"; LegacyStart.sheet = null
        }
        assertTrue(out.length() > 10_000)
    }

    private val sample = """{"targets":[{"url":""}],"messages":[{"content":"Choisis ton rôle ci-dessous : un clic suffit.","embeds":[{"title":"Rôles","description":"Réagis pour obtenir un rôle.","color":4604377}]}]}"""

    @Test fun home() = shot("01-home", "home")
    @Test fun editor() = shot("02-editor", "editor", doc = sample)
    @Test fun preview() = shot("03-preview", "editor", tab = "preview", doc = sample)
    @Test fun settings() = shot("04-settings", "home", sheet = LegacySheet.SETTINGS, height = 4800)
    @Test fun data() = shot("05-data", "home", sheet = LegacySheet.DATA)
    @Test fun account() = shot("06-account", "home", sheet = LegacySheet.ACCOUNT)
    @Test fun servers() = shot("07-servers", "home", sheet = LegacySheet.BOT)
    @Test fun history() = shot("08-history", "editor", sheet = LegacySheet.HISTORY, doc = sample)
    @Test fun styles() = shot("09-styles", "home", sheet = LegacySheet.CSS, height = 4000)
}
