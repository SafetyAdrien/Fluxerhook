package app.fluxerhooks.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.use
import app.fluxerhooks.core.RustColors
import app.fluxerhooks.core.RustText
import app.fluxerhooks.ui.theme.FluxerTheme
import app.fluxerhooks.ui.theme.fluxerDark
import java.io.File
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertTrue
import org.jetbrains.skia.EncodedImageFormat

/** Dessine des écrans hors écran dans build/previews/, pour les vérifier à l'œil. */
class RenderScreensTest {
    private fun render(name: String, height: Int = 1400, content: @Composable () -> Unit) {
        Native.text = RustText
        Native.colors = RustColors
        val out = File("build/previews").apply { mkdirs() }.resolve("$name.png")
        ImageComposeScene(width = 600, height = height, density = androidx.compose.ui.unit.Density(1.5f)) {
            FluxerTheme(fluxerDark()) { content() }
        }.use { scene ->
            scene.render()
            repeat(4) { Thread.sleep(1500); scene.render(200_000_000) } // images (émojis Twemoji)
            val image = scene.render(1_000_000_000)
            out.writeBytes(image.encodeToData(EncodedImageFormat.PNG)!!.bytes)
        }
        assertTrue(out.length() > 5_000)
    }

    @Test
    fun colorPicker() = render("color-picker") {
        androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.background(app.fluxerhooks.ui.theme.Dc.c.bgSecondaryAlt).padding(top = 16.dp)) {
            ColorPickerContent(0x4641D9L, {}, {})
        }
    }

    @Test
    fun dateTimePicker() = render("date-time", 1500) {
        androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.background(app.fluxerhooks.ui.theme.Dc.c.bgSecondaryAlt).padding(top = 16.dp)) {
            DateTimePickerContent(1_764_410_400_000L, {}, {})
        }
    }

    private fun newCore(): app.fluxerhooks.core.RustCore {
        val dir = kotlin.io.path.createTempDirectory("fh-render").toFile()
        return app.fluxerhooks.core.RustCore(dir.resolve("data").path, dir.resolve("cache").path, "linux", "test", app.fluxerhooks.core.MemorySecretStorage())
    }

    @Test
    fun profileAndSettings() {
        val core = newCore()
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default)
        val editor = app.fluxerhooks.ui.editor.EditorModel(core, scope)
        core.saveBackup("Annonce du serveur", null)
        val profile = app.fluxerhooks.ui.profile.ProfileModel(core, scope)
        val settings = SettingsModel(core)
        render("profile", 1500) {
            androidx.compose.runtime.CompositionLocalProvider(LocalSettings provides settings) {
                app.fluxerhooks.ui.profile.ProfileScreen(profile, editor, {}, {})
            }
        }
        render("settings", 3600) {
            androidx.compose.runtime.CompositionLocalProvider(LocalSettings provides settings) {
                app.fluxerhooks.ui.settings.SettingsScreen(core) {}
            }
        }
    }

    private fun model(): app.fluxerhooks.ui.editor.EditorModel {
        val core = newCore()
        core.docImport("""{"targets":[{"url":"https://fluxer.app/api/webhooks/123456789012345678/abcdefghijklmnopqrstuvwxyz"}],"messages":[{"content":"Bonjour <:pepe:111111111111111111>"},{"content":"Deux"}]}""")
        return app.fluxerhooks.ui.editor.EditorModel(core, kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default))
    }

    @Test
    fun emojiPicker() {
        val m = model()
        render("emoji-picker", 1500) {
            androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.background(app.fluxerhooks.ui.theme.Dc.c.bgSecondaryAlt).padding(16.dp)) {
                app.fluxerhooks.ui.editor.EmojiPicker(m) {}
            }
        }
    }

    @Test
    fun sendSheet() {
        val m = model()
        render("send-sheet", 1100) {
            androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.background(app.fluxerhooks.ui.theme.Dc.c.bgSecondaryAlt).padding(top = 16.dp)) {
                app.fluxerhooks.ui.editor.SendSheetContent(m)
            }
        }
    }

    @Test
    fun translated() {
        val core = newCore()
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default)
        val editor = app.fluxerhooks.ui.editor.EditorModel(core, scope)
        val profile = app.fluxerhooks.ui.profile.ProfileModel(core, scope)
        val settings = SettingsModel(core)
        Native.text = app.fluxerhooks.core.RustText
        for (lang in listOf("en", "ja")) {
            I18n.setLanguage(lang)
            render("profile-$lang", 1300) {
                androidx.compose.runtime.CompositionLocalProvider(LocalSettings provides settings) {
                    app.fluxerhooks.ui.profile.ProfileScreen(profile, editor, {}, {})
                }
            }
            render("editor-$lang", 1500) {
                androidx.compose.runtime.CompositionLocalProvider(LocalSettings provides settings) {
                    app.fluxerhooks.ui.editor.EditorPane(editor)
                }
            }
        }
        I18n.setLanguage("fr")
    }
}
