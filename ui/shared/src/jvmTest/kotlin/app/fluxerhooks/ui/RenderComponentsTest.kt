package app.fluxerhooks.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.use
import app.fluxerhooks.core.MemorySecretStorage
import app.fluxerhooks.core.RustApp
import app.fluxerhooks.core.RustColors
import app.fluxerhooks.core.RustCore
import app.fluxerhooks.core.RustText
import app.fluxerhooks.ui.editor.ckey
import app.fluxerhooks.ui.editor.componentObjects
import app.fluxerhooks.ui.theme.FluxerTheme
import app.fluxerhooks.ui.theme.fluxerDark
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.JsonObject
import org.jetbrains.skia.EncodedImageFormat

/** Composants (boutons, menus, Components V2) : éditeur sous « Coming Soon » et aperçu réel. */
class RenderComponentsTest {
    private val doc = """{"messages":[
      {"data":{"content":"Choisis ton rôle **ci-dessous** :","embeds":[{"title":"Rôles","description":"Un clic suffit.","color":4604377}],
        "components":[
          {"type":1,"components":[
            {"type":2,"style":1,"label":"Valider","custom_id":"ok","emoji":{"name":"✅"}},
            {"type":2,"style":2,"label":"Plus tard","custom_id":"later"},
            {"type":2,"style":4,"label":"Refuser","custom_id":"no","disabled":true},
            {"type":2,"style":5,"label":"Site","url":"https://fluxer.app"}]},
          {"type":1,"components":[{"type":3,"custom_id":"role","placeholder":"Choisis un rôle","options":[{"label":"Rouge","value":"r"},{"label":"Bleu","value":"b"}]}]}
        ]}},
      {"data":{"flags":32768,"components":[
        {"type":17,"accent_color":4604377,"components":[
          {"type":10,"content":"## Mise à jour 2.0\nNouveautés de la semaine."},
          {"type":9,"components":[{"type":10,"content":"**Thème d'hiver** : de la neige partout."}],
            "accessory":{"type":2,"style":5,"label":"Voir","url":"https://fluxer.app"}},
          {"type":14,"divider":true,"spacing":1},
          {"type":10,"content":"-# Publié par l'équipe"},
          {"type":1,"components":[{"type":2,"style":3,"label":"J'adore","custom_id":"like","emoji":{"name":"❤️"}}]}
        ]},
        {"type":10,"content":"Texte hors du conteneur"},
        {"type":14,"divider":false,"spacing":2},
        {"type":1,"components":[{"type":5,"custom_id":"who"}]}
      ]}}
    ]}"""

    private fun render(name: String, height: Int, content: @Composable () -> Unit) {
        Native.text = RustText
        Native.colors = RustColors
        Native.app = RustApp
        val out = File("build/previews").apply { mkdirs() }.resolve("$name.png")
        ImageComposeScene(width = 600, height = height, density = androidx.compose.ui.unit.Density(1.5f)) {
            FluxerTheme(fluxerDark()) { content() }
        }.use { scene ->
            scene.render()
            repeat(3) { Thread.sleep(600); scene.render(200_000_000) }
            out.writeBytes(scene.render(1_000_000_000).encodeToData(EncodedImageFormat.PNG)!!.bytes)
        }
        assertTrue(out.length() > 5_000)
    }

    private fun editor(): app.fluxerhooks.ui.editor.EditorModel {
        val dir = kotlin.io.path.createTempDirectory("fh-comp").toFile()
        val core = RustCore(dir.resolve("data").path, dir.resolve("cache").path, "linux", "test", MemorySecretStorage())
        core.docImport(doc)
        return app.fluxerhooks.ui.editor.EditorModel(core, CoroutineScope(Dispatchers.Default))
    }

    @Test
    fun importedComponentsAreKept() {
        val e = editor()
        val (classic, v2) = e.state.messages
        assertEquals(2, classic.components.size)
        assertTrue(!classic.componentsV2 && v2.componentsV2)
        assertTrue(v2.content.isEmpty() && v2.embeds.isEmpty())
        assertTrue(classic.componentObjects.all { it.str("_key") != null }, "clés des composants")
        // envoi : le message classique part (les boutons sont seulement signalés), le V2 attend Fluxer
        val codes = e.issues.values.flatten()
        assertTrue(codes.none { it.path == "/messages/0" && it.severity == Severity.ERROR })
        assertTrue(codes.any { it.path == "/messages/1" && it.severity == Severity.ERROR })
        // export : composants sans clés, drapeau V2
        val out = e.export(false)
        assertTrue(!out.contains("_key") && out.contains("32768"), out)
    }

    /** « Ajouter un message » (DiscoAppHooks) : standard ou V2, profil commun, pas de rouge avant d'y toucher. */
    @Test
    fun addMessageStep() {
        val e = editor()
        e.setProfile("username", "Annonces")
        e.addMessage(false)
        val m = e.state.messages.last()
        assertEquals("Annonces", m.username)
        assertTrue(!m.componentsV2)
        val p = "/messages/${e.state.messages.size - 1}"
        // vide, mais tout juste ajouté : rien dans l'éditeur, tout dans la feuille d'envoi
        assertTrue(e.issues.keys.none { it == p || it.startsWith("$p/") }, "erreurs masquées")
        assertTrue(e.allIssues.keys.any { it == p }, "l'envoi voit l'erreur")
        // on écrit puis on efface : le message n'est plus neuf, son erreur revient
        e.setText("$p/content", "a")
        e.setText("$p/content", "")
        assertTrue(e.issues.keys.any { it == p }, "erreur visible après modification")
        // un embed ajouté (vide) attend aussi qu'on y touche
        e.insert("$p/embeds", "embed")
        assertTrue(e.issues.keys.none { it.startsWith("$p/embeds/0") }, "embed neuf sans avertissement")
        assertTrue(e.allIssues.keys.any { it == "$p/embeds/0" }, "l'envoi le voit")
        e.setText("$p/embeds/0/title", "Titre")
        e.setText("$p/embeds/0/title", "")
        assertTrue(e.issues.keys.any { it == "$p/embeds/0" }, "avertissement après modification")
        e.addMessage(true)
        assertTrue(e.state.messages.last().componentsV2)
        render("components-add-dialog", 900) {
            Box(Modifier.background(app.fluxerhooks.ui.theme.Dc.c.bgPrimary)) {
                app.fluxerhooks.ui.editor.AddMessageDialog(e) {}
            }
        }
    }

    @Test
    fun editorAndPreview() {
        val e = editor()
        val (classic, v2) = e.state.messages
        closeAllBoxes()
        openBoxes(classic.id, v2.id, classic.componentObjects[0].ckey, v2.componentObjects[0].ckey)
        render("components-editor", 3800) {
            Box(Modifier.background(app.fluxerhooks.ui.theme.Dc.c.bgPrimary)) { app.fluxerhooks.ui.editor.EditorPane(e) }
        }
        render("components-preview", 1500) {
            app.fluxerhooks.ui.preview.PreviewPane(e.messagesJson)
        }
        // petite rangée (un seul bouton replié) : le voile garde sa phrase entière
        val small = editor()
        small.remove("/messages/0/components/1")
        small.remove("/messages/0/components/0/components/3")
        small.remove("/messages/0/components/0/components/2")
        small.remove("/messages/0/components/0/components/1")
        closeAllBoxes()
        openBoxes(small.state.messages[0].id, small.state.messages[0].componentObjects[0].ckey)
        render("components-small-row", 1700) {
            Box(Modifier.background(app.fluxerhooks.ui.theme.Dc.c.bgPrimary)) { app.fluxerhooks.ui.editor.EditorPane(small) }
        }
        // conversion d'un message classique en Components V2
        e.convertToV2(0)
        val converted = e.state.messages[0]
        assertTrue(converted.componentsV2 && converted.content.isEmpty())
        assertEquals(10, (converted.componentObjects.first())["type"].toString().toInt())
        e.undo()
        assertTrue(!e.state.messages[0].componentsV2)
    }
}

