@file:OptIn(androidx.compose.ui.InternalComposeUiApi::class)

package app.fluxerhooks.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import app.fluxerhooks.core.MemorySecretStorage
import app.fluxerhooks.core.RustApp
import app.fluxerhooks.core.RustColors
import app.fluxerhooks.core.RustCore
import app.fluxerhooks.core.RustText
import app.fluxerhooks.ui.desktop.DeskScreen
import app.fluxerhooks.ui.desktop.DeskSelection
import app.fluxerhooks.ui.desktop.DesktopShellContent
import app.fluxerhooks.ui.desktop.DesktopState
import app.fluxerhooks.ui.editor.EditorModel
import app.fluxerhooks.ui.settings.AppIconModel
import app.fluxerhooks.ui.settings.LocalAppIcons
import app.fluxerhooks.ui.theme.Dc
import app.fluxerhooks.ui.theme.FluxerTheme
import app.fluxerhooks.ui.theme.fluxerDark
import app.fluxerhooks.ui.theme.fluxerLight
import app.fluxerhooks.ui.updates.LocalUpdates
import app.fluxerhooks.ui.updates.UpdateModel
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.jetbrains.skia.EncodedImageFormat

/** Interface de bureau : chaque écran dessiné à la taille d'une vraie fenêtre (build/previews/desktop-*.png). */
class RenderDesktopTest {
    private val doc = """{"messages":[
      {"data":{"content":"Choisis ton rôle **ci-dessous** : un clic suffit.","embeds":[{"title":"Rôles","description":"Un clic suffit. Tu peux changer quand tu veux.","color":4604377,
        "fields":[{"name":"🎮 Joueurs","value":"Accès aux salons de jeu","inline":true},{"name":"🎨 Créatifs","value":"Partage tes créations","inline":true},{"name":"📣 Annonces","value":"Ne rate rien","inline":true}],
        "footer":{"text":"FluxerHooks"}}],
        "components":[{"type":1,"components":[{"type":2,"style":1,"label":"Valider","custom_id":"ok"},{"type":2,"style":2,"label":"Plus tard","custom_id":"later"}]}]}},
      {"data":{"flags":32768,"components":[{"type":17,"accent_color":4604377,"components":[{"type":10,"content":"## Mise à jour 2.0\nNouveautés de la semaine."}]}]}}
    ]}"""

    private class Host : AppHost {
        override val desktopLayout = true
        override val updateAsset = UpdateAsset.NONE
        override val updateDir = ""
        override fun installUpdate(path: String): String? = null
        override fun openUrl(url: String) {}
        override fun currentAppIcon() = "default"
        override fun appIconImage(key: String): ImageBitmap? {
            val f = File("../desktopApp/src/main/resources/appicons/$key.png")
            return if (f.isFile) org.jetbrains.skia.Image.makeFromEncoded(f.readBytes()).toComposeImageBitmap() else null
        }
    }

    private fun render(
        name: String, width: Int = 1440, height: Int = 900, light: Boolean = false, winter: Boolean = false,
        check: ((DesktopState, EditorModel) -> Unit)? = null,
        act: ((ImageComposeScene) -> Unit)? = null,
        setup: (DesktopState, EditorModel) -> Unit = { _, _ -> },
    ) {
        Native.text = RustText
        Native.colors = RustColors
        Native.app = RustApp
        val dir = kotlin.io.path.createTempDirectory("fh-desk").toFile()
        val core = RustCore(dir.resolve("data").path, dir.resolve("cache").path, "linux", "test", MemorySecretStorage())
        core.docImport(doc)
        val scope = CoroutineScope(Dispatchers.Default)
        val model = EditorModel(core, scope)
        val host = Host()
        val updates = UpdateModel(core, host, scope)
        val settings = SettingsModel(core)
        val icons = AppIconModel(host, scope)
        val ds = DesktopState().also { setup(it, model) }
        val out = File("build/previews").apply { mkdirs() }.resolve("desktop-$name.png")
        // échelle de bureau (DESKTOP_SCALE), comme FluxerHooksApp
        ImageComposeScene(width = width, height = height, density = Density(DESKTOP_SCALE)) {
            FluxerTheme(if (light) fluxerLight() else fluxerDark()) {
                CompositionLocalProvider(
                    LocalSettings provides settings,
                    LocalUpdates provides updates,
                    LocalAppIcons provides icons,
                    LocalDesktop provides true,
                    app.fluxerhooks.ui.theme.LocalSnow provides winter,
                ) {
                    Box(Modifier.fillMaxSize().background(Dc.c.bgPrimary)) { DesktopShellContent(core, model, updates, ds) }
                }
            }
        }.use { scene ->
            scene.render()
            repeat(3) { Thread.sleep(400); scene.render(200_000_000) }
            act?.let { it(scene); repeat(4) { Thread.sleep(300); scene.render(300_000_000) } }
            check?.invoke(ds, model)
            out.writeBytes(scene.render(1_000_000_000).encodeToData(EncodedImageFormat.PNG)!!.bytes)
        }
        assertTrue(out.length() > 10_000, name)
    }

    @Test fun editor() = render("editor")
    @Test fun destinations() = render("destinations") { ds, _ -> ds.selection = DeskSelection.Destinations }
    @Test fun secondMessage() = render("message-v2") { ds, m -> ds.selection = DeskSelection.Message(m.state.messages[1].id) }
    @Test fun library() = render("library") { ds, _ -> ds.screen = DeskScreen.LIBRARY }
    @Test fun automations() = render("automations") { ds, _ -> ds.screen = DeskScreen.AUTOMATIONS }
    @Test fun bot() = render("bot") { ds, _ -> ds.screen = DeskScreen.BOT }
    @Test fun accounts() = render("accounts") { ds, _ -> ds.screen = DeskScreen.ACCOUNTS }
    @Test fun settingsTheme() = render("settings-theme") { ds, _ -> ds.openSettings("theme") }
    @Test fun settingsIcon() = render("settings-icon") { ds, _ -> ds.openSettings("icon") }
    @Test fun settingsKeys() = render("settings-keys") { ds, _ -> ds.openSettings("keys") }
    @Test fun palette() = render("palette") { ds, _ -> ds.paletteOpen = true }
    @Test fun send() = render("send") { ds, _ -> ds.dialog = EditorDialog.Send }
    @Test fun addMessage() = render("add-message") { ds, _ -> ds.dialog = EditorDialog.AddMessage }
    @Test fun light() = render("light", light = true)
    @Test fun narrow() = render("w1100", width = 1100)
    @Test fun tiny() = render("w900", width = 900) { ds, _ -> ds.previewPeek = false }
    @Test fun winter() = render("winter", winter = true)

    /** Panneau Document masqué : une bande avec son icône, et le panneau par-dessus au survol. */
    @Test fun outlineUnpinned() = render("outline-unpinned") { ds, _ -> ds.pinned["outline"] = false }
    @Test fun outlineHover() = render(
        "outline-hover",
        setup = { ds, _ -> ds.pinned["outline"] = false },
        act = { scene ->
            // la bande est juste à droite de la barre de navigation (76 dp, échelle de bureau 0,9)
            scene.sendPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Move, androidx.compose.ui.geometry.Offset(86f, 300f))
        },
    )

    /** Aperçu redimensionné, et ramené dans ses limites quand on le veut trop large. */
    @Test fun resizedPreview() = render("preview-resized", setup = { ds, _ -> ds.previewWidth = 380.dp })
    @Test fun previewClamped() = render("preview-clamped", setup = { ds, _ -> ds.previewWidth = 3000.dp })

    /** Erreur sur un message entier (V2) : le message s'ouvre et l'erreur est prise par son point d'arrivée. */
    @Test fun issueOnMessage() = render("issue-message", check = { ds, model ->
        assertTrue(ds.selection == DeskSelection.Message(model.state.messages[1].id), "le message de l'erreur est ouvert")
        assertTrue(IssueNav.target == null, "l'erreur a été prise (défilement, contour rouge)")
    }) { ds, _ -> ds.pendingIssue = "/messages/1" }

    /** Avertissement sur les composants : on arrive sur leur section. */
    @Test fun issueOnComponents() = render("issue-components", check = { ds, model ->
        assertTrue(ds.selection == DeskSelection.Message(model.state.messages[0].id))
        assertTrue(IssueNav.target == null, "la section des composants l'a prise")
    }) { ds, _ -> ds.pendingIssue = "/messages/0/components" }

    /** Aperçu en mode Téléphone : le panneau prend la largeur d'un smartphone. */
    @Test fun phonePreview() = render("preview-phone") { ds, _ -> ds.previewPhone = true }

    /** Glisser-déposer d'un message dans le plan, en partant de travers : l'ordre change. */
    @Test fun dragMessage() {
        var firstBefore: String? = null
        render(
            "drag-message",
            setup = { ds, m -> firstBefore = m.state.messages[0].id; ds.selection = DeskSelection.Message(m.state.messages[1].id) },
            act = { scene ->
                val P = androidx.compose.ui.input.pointer.PointerEventType
                val pressed = androidx.compose.ui.input.pointer.PointerButtons(isPrimaryPressed = true)
                fun at(x: Float, y: Float) = androidx.compose.ui.geometry.Offset(x, y)
                // « Message 2 » est la 2ᵉ ligne des messages (le 1ᵉʳ n'est pas ouvert : pas de sous-lignes)
                scene.sendPointerEvent(P.Move, at(160f, 250f))
                scene.sendPointerEvent(P.Press, at(160f, 250f), buttons = pressed, button = androidx.compose.ui.input.pointer.PointerButton.Primary)
                var y = 250f; var x = 160f
                repeat(12) { y -= 6f; x += 9f; scene.render(); scene.sendPointerEvent(P.Move, at(x, y), buttons = pressed) }
                scene.render()
                scene.sendPointerEvent(P.Release, at(x, y), button = androidx.compose.ui.input.pointer.PointerButton.Primary)
            },
            check = { _, m -> assertTrue(m.state.messages[1].id == firstBefore, "le 2ᵉ message est passé en premier") },
        )
    }

    /** Sélecteur de couleur sur bureau : Annuler / Appliquer en icônes, aperçu carré, « aucune couleur » dans le champ, favoris. */
    @Test fun colorPicker() {
        Native.text = RustText
        Native.colors = RustColors
        Native.app = RustApp
        val dir = kotlin.io.path.createTempDirectory("fh-color").toFile()
        val core = RustCore(dir.resolve("data").path, dir.resolve("cache").path, "linux", "test", MemorySecretStorage())
        val settings = SettingsModel(core)
        settings.setFavoriteColors(listOf(0xFF4641D9L, 0xFFE0479AL, 0xFF14A877L))
        assertTrue(settings.favoriteColors == listOf(0xFF4641D9L, 0xFFE0479AL, 0xFF14A877L), "favoris enregistrés dans l'ordre")
        settings.setFavoriteColors(settings.favoriteColors.toMutableList().apply { add(0, removeAt(2)) })
        assertTrue(settings.favoriteColors.first() == 0xFF14A877L, "favori déplacé")
        val out = File("build/previews").apply { mkdirs() }.resolve("desktop-color-picker.png")
        ImageComposeScene(width = 640, height = 900, density = Density(DESKTOP_SCALE)) {
            FluxerTheme(fluxerDark()) {
                CompositionLocalProvider(LocalSettings provides settings, LocalDesktop provides true) {
                    Box(Modifier.fillMaxSize().background(Dc.c.bgFloating)) {
                        ColorPickerContent(0x4641D9L, {}, {}, modifier = Modifier.padding(top = 20.dp))
                    }
                }
            }
        }.use { scene ->
            scene.render()
            out.writeBytes(scene.render(500_000_000).encodeToData(EncodedImageFormat.PNG)!!.bytes)
        }
        assertTrue(out.length() > 10_000)
    }

    /** Disposition gardée sur l'appareil : largeur de l'aperçu et panneaux épinglés. */
    @Test fun layoutSaved() {
        Native.app = RustApp
        val dir = kotlin.io.path.createTempDirectory("fh-layout").toFile()
        val core = RustCore(dir.resolve("data").path, dir.resolve("cache").path, "linux", "test", MemorySecretStorage())
        DesktopState().apply { previewWidth = 444.dp; pinned["outline"] = false; save(core) }
        val back = DesktopState().apply { load(core) }
        assertTrue(back.previewWidth == 444.dp && back.pinned["outline"] == false && back.pinned["library"] == true)
    }

    /** Raccourcis de la fenêtre (Main.kt les passe à DesktopKeys) : palette, paramètres, Échap, nouveau message, annuler. */
    @Test fun shortcuts() = render("shortcuts", check = { ds, model ->
        fun key(k: androidx.compose.ui.input.key.Key, ctrl: Boolean = false, shift: Boolean = false) = DesktopKeys.handle(
            androidx.compose.ui.input.key.KeyEvent(k, androidx.compose.ui.input.key.KeyEventType.KeyDown, isCtrlPressed = ctrl, isShiftPressed = shift),
        )
        val K = androidx.compose.ui.input.key.Key
        assertTrue(key(K.K, ctrl = true) && ds.paletteOpen, "Ctrl K ouvre la palette")
        assertTrue(key(K.Escape) && !ds.paletteOpen, "Échap la ferme")
        assertTrue(key(K.Comma, ctrl = true) && ds.settingsOpen, "Ctrl , ouvre les paramètres")
        assertTrue(key(K.Escape) && !ds.settingsOpen, "Échap les ferme")
        assertTrue(key(K.N, ctrl = true) && ds.dialog == EditorDialog.AddMessage, "Ctrl N : ajouter un message")
        ds.dialog = null
        val before = model.state.messages.size
        assertTrue(key(K.D, ctrl = true))
        Thread.sleep(300)
        assertTrue(model.state.messages.size == before + 1, "Ctrl D duplique le message ouvert")
        assertTrue(key(K.Z, ctrl = true))
        Thread.sleep(300)
        assertTrue(model.state.messages.size == before, "Ctrl Z annule")
        assertTrue(key(K.Z, ctrl = true, shift = true))
        Thread.sleep(300)
        assertTrue(model.state.messages.size == before + 1, "Ctrl Maj Z rétablit")
        assertTrue(!key(K.A), "une touche seule passe au champ")
    })
}
