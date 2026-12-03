package app.fluxerhooks.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.clip
import app.fluxerhooks.ui.theme.icicles
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import app.fluxerhooks.core.MemorySecretStorage
import app.fluxerhooks.core.RustApp
import app.fluxerhooks.core.RustColors
import app.fluxerhooks.core.RustCore
import app.fluxerhooks.core.RustText
import app.fluxerhooks.ui.theme.Dc
import app.fluxerhooks.ui.theme.FluxerTheme
import app.fluxerhooks.ui.theme.LocalSnow
import app.fluxerhooks.ui.theme.fluxerWinter
import app.fluxerhooks.ui.updates.LocalUpdates
import app.fluxerhooks.ui.updates.UpdateModel
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.jetbrains.skia.EncodedImageFormat

/** Thème d'hiver et mises à jour : écrans dessinés dans build/previews/ pour les vérifier à l'œil. */
class RenderWinterTest {
    /** Gros plan : la neige d'un conteneur, d'un bouton et d'une pastille, en haute densité. */
    @Test
    fun closeUp() = render("winter-closeup", 1300, 900, density = 3f) {
        Column(Modifier.background(Dc.c.bgPrimary).padding(16.dp).padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
            DBox("z-closed", "Embed 1", subtitle = "Règles du serveur") {}
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                DButton("Envoyer", {}, icon = Ic.Send)
                Segmented(listOf("a" to "Compact"), "a", {})
                Avatar(null, 40.dp, fallbackIndex = 1)
            }
            // glaçons : pastille des erreurs et liste dépliée
            Box(
                Modifier.icicles(androidx.compose.foundation.shape.CircleShape, key = "issues-pill", maxLength = 14.dp)
                    .clip(androidx.compose.foundation.shape.CircleShape).background(Dc.c.bgFloating).padding(horizontal = 16.dp, vertical = 9.dp),
            ) { androidx.compose.material3.Text("2 erreurs à corriger", color = Dc.c.header) }
            Box(
                Modifier.padding(top = 10.dp).fillMaxWidth().icicles(app.fluxerhooks.ui.theme.Shapes.lg, key = "issues", maxLength = 24.dp)
                    .clip(app.fluxerhooks.ui.theme.Shapes.lg).background(Dc.c.bgFloating).padding(16.dp),
            ) { androidx.compose.material3.Text("Message 2 › Message vide", color = Dc.c.header) }
        }
    }

    /** Très gros plan des glaçons (détails de la glace). */
    @Test
    fun iciclesZoom() = render("winter-icicles-zoom", 520, 1000, density = 3.5f) {
        Column(Modifier.background(Dc.c.bgPrimary).padding(10.dp)) {
            Box(
                Modifier.fillMaxWidth().icicles(app.fluxerhooks.ui.theme.Shapes.lg, key = "issues", maxLength = 24.dp)
                    .clip(app.fluxerhooks.ui.theme.Shapes.lg).background(Dc.c.bgFloating).padding(10.dp),
            ) { androidx.compose.material3.Text("Message 2", color = Dc.c.header) }
            androidx.compose.foundation.layout.Spacer(Modifier.size(40.dp))
        }
    }

    private fun render(name: String, height: Int = 1400, width: Int = 600, density: Float = 1.5f, content: @Composable () -> Unit) {
        Native.text = RustText
        Native.colors = RustColors
        Native.app = RustApp
        val out = File("build/previews").apply { mkdirs() }.resolve("$name.png")
        ImageComposeScene(width = width, height = height, density = androidx.compose.ui.unit.Density(density)) {
            FluxerTheme(fluxerWinter()) { CompositionLocalProvider(LocalSnow provides true) { content() } }
        }.use { scene ->
            scene.render()
            repeat(3) { Thread.sleep(800); scene.render(200_000_000) }
            val image = scene.render(1_000_000_000)
            out.writeBytes(image.encodeToData(EncodedImageFormat.PNG)!!.bytes)
        }
        assertTrue(out.length() > 5_000)
    }

    private fun newCore(): RustCore {
        val dir = kotlin.io.path.createTempDirectory("fh-winter").toFile()
        return RustCore(dir.resolve("data").path, dir.resolve("cache").path, "linux", "test", MemorySecretStorage())
    }

    @Test
    fun season() {
        Native.app = RustApp
        assertEquals("winter", RustApp.seasonalTheme(12, 1))
        assertEquals("winter", RustApp.seasonalTheme(1, 15))
        assertEquals(null, RustApp.seasonalTheme(1, 16))
        assertEquals(null, RustApp.seasonalTheme(11, 30))
        val log = RustApp.changelog()
        assertEquals(BuildInfo.VERSION_NAME, log.first().version, "BuildInfo lit la même version que le cœur")
        assertTrue(log.first().changes.isNotEmpty())
    }

    /** Chaque widget de base, du plus grand au plus fin : la neige s'adapte à sa taille. */
    @Test
    fun widgets() = render("winter-widgets", 1500) {
        Column(Modifier.background(Dc.c.bgPrimary).padding(16.dp).padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(22.dp)) {
            openBoxes("w-open")
            DBox("w-open", "Message 1", subtitle = "Bonjour à tous", badge = "V2") {
                DField("Joyeuses fêtes !", {}, "Contenu", maxLength = 2000)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    DButton("Envoyer", {}, icon = Ic.Send)
                    DButton("Annuler", {}, kind = BtnKind.SECONDARY, small = true)
                    DButton("Supprimer", {}, kind = BtnKind.GHOST, small = true)
                }
            }
            DBox("w-closed", "Embed 1", subtitle = "Règles du serveur") {}
            SettingsGroup("Réglages") {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    DSwitch("Vibrations", true, {})
                    DSlider(0.6f, {})
                    Segmented(listOf("a" to "Confortable", "b" to "Compact"), "a", {})
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Avatar(null, 40.dp, fallbackIndex = 2)
                        ThingIcon(Ic.App)
                        IconAction(Ic.Send, "Envoyer", {}, background = Dc.c.brand, tint = Dc.c.brandText)
                        Badge("BOT")
                    }
                }
            }
            ErrorBox("Webhook introuvable (supprimé ou URL incorrecte).")
        }
    }

    @Test
    fun settingsAndUpdates() {
        val core = newCore()
        val scope = CoroutineScope(Dispatchers.Default)
        val settings = SettingsModel(core)
        val updates = UpdateModel(core, NoHost, scope)
        render("winter-settings", 4200) {
            CompositionLocalProvider(LocalSettings provides settings, LocalUpdates provides updates) {
                app.fluxerhooks.ui.settings.SettingsScreen(core) {}
            }
        }
        updates.banner = UpdateModel.Banner.Available(
            UpdateInfo("beta-0.2", "Encore plus de neige", "2026-12-24", "- Nouveauté", null, null, 0, null, null, true),
        )
        render("winter-about", 1500) {
            CompositionLocalProvider(LocalSettings provides settings, LocalUpdates provides updates) {
                Column(Modifier.background(Dc.c.bgPrimary).padding(16.dp).padding(top = 12.dp)) {
                    app.fluxerhooks.ui.updates.AboutGroup(updates, highlight = true)
                    app.fluxerhooks.ui.updates.AppFooter(full = true)
                }
            }
        }
        render("winter-whatsnew", 2400) {
            CompositionLocalProvider(LocalUpdates provides updates) {
                Box(Modifier.background(Dc.c.bgPrimary)) {
                    app.fluxerhooks.ui.updates.WhatsNewSheet(updates, updates.changelog.take(1)) {}
                }
            }
        }
        render("winter-banner", 260) {
            CompositionLocalProvider(LocalUpdates provides updates) {
                Box(Modifier.fillMaxWidth().background(Dc.c.bgPrimary).padding(top = 16.dp)) {
                    app.fluxerhooks.ui.updates.UpdateBanner(updates, {})
                }
            }
        }
    }

    @Test
    fun editorAndProfile() {
        val core = newCore()
        core.docImport("""{"targets":[{"url":"https://fluxer.app/api/webhooks/123456789012345678/abcdefghijklmnopqrstuvwxyz"}],"messages":[{"content":"Joyeux Noël ❄️","embeds":[{"title":"Calendrier de l'Avent","description":"Une surprise par jour !"}]}]}""")
        val scope = CoroutineScope(Dispatchers.Default)
        val editor = app.fluxerhooks.ui.editor.EditorModel(core, scope)
        val settings = SettingsModel(core)
        val updates = UpdateModel(core, NoHost, scope)
        openBoxes(editor.state.messages[0].id, editor.state.messages[0].embeds[0].id)
        render("winter-editor", 2200) {
            CompositionLocalProvider(LocalSettings provides settings, LocalUpdates provides updates) {
                app.fluxerhooks.ui.editor.EditorPane(editor)
            }
        }
        val profile = app.fluxerhooks.ui.profile.ProfileModel(core, scope)
        render("winter-profile", 1500) {
            CompositionLocalProvider(LocalSettings provides settings) {
                app.fluxerhooks.ui.profile.ProfileScreen(profile, editor, {}, {})
            }
        }
    }
}
