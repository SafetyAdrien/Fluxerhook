package app.fluxerhooks.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import app.fluxerhooks.core.MemorySecretStorage
import app.fluxerhooks.core.RustApp
import app.fluxerhooks.core.RustColors
import app.fluxerhooks.core.RustCore
import app.fluxerhooks.core.RustText
import app.fluxerhooks.ui.theme.FluxerTheme
import app.fluxerhooks.ui.theme.fluxerDark
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers

/**
 * Saisie dans un éditeur chargé (10 messages, 3 embeds et 5 champs chacun) : temps par frappe, de
 * l'appel au cœur jusqu'à l'image suivante. Mesure indicative (affichée), pas un seuil.
 */
class EditorPerfTest {
    private fun bigDoc(): String {
        val field = """{"name":"Nom du champ","value":"Une valeur **en gras** et `du code`","inline":true}"""
        val embed = """{"title":"Titre de l'embed","description":"Une description avec *du markdown* et une [lien](https://fluxer.app).","color":4604377,"fields":[${List(5) { field }.joinToString(",")}],"footer":{"text":"Pied de page"}}"""
        val message = """{"content":"Bonjour à tous ! **Annonce** importante.","embeds":[${List(3) { embed }.joinToString(",")}]}"""
        return """{"messages":[${List(10) { message }.joinToString(",")}]}"""
    }

    /** Une frappe dans un message garde les mêmes objets pour tout le reste (Compose les saute). */
    @Test
    fun unchangedPartsKeepTheirObjects() {
        Native.text = RustText
        val dir = kotlin.io.path.createTempDirectory("fh-share").toFile()
        val core = RustCore(dir.resolve("data").path, dir.resolve("cache").path, "linux", "test", MemorySecretStorage())
        core.docImport(bigDoc())
        val editor = app.fluxerhooks.ui.editor.EditorModel(core, CoroutineScope(Dispatchers.Default))
        val before = editor.state
        val issues = editor.issues
        val firstEmbed = before.messages[0].embeds[0]
        editor.setText("/messages/0/content", "Nouveau texte")
        val after = editor.state
        kotlin.test.assertNotSame(before.messages[0], after.messages[0], "le message modifié change")
        kotlin.test.assertSame(firstEmbed, after.messages[0].embeds[0], "ses embeds inchangés restent les mêmes")
        for (i in 1 until after.messages.size) kotlin.test.assertSame(before.messages[i], after.messages[i], "message ${i + 1} inchangé")
        kotlin.test.assertSame(before.targets, after.targets)
        kotlin.test.assertSame(issues, editor.issues, "problèmes inchangés : même objet")
        assertEquals("Nouveau texte", after.messages[0].content)
        editor.undo()
        assertEquals(before.messages[0].content, editor.state.messages[0].content)
    }

    /** Part du cœur (Rust + pont) et du décodage Kotlin dans une frappe. */
    @Test
    fun corePart() {
        Native.text = RustText
        val dir = kotlin.io.path.createTempDirectory("fh-perf-core").toFile()
        val core = RustCore(dir.resolve("data").path, dir.resolve("cache").path, "linux", "test", MemorySecretStorage())
        core.docImport(bigDoc())
        var text = "Bonjour"
        repeat(20) { text += "x"; core.docSetText("/messages/0/content", text) }
        val n = 200
        var t0 = System.nanoTime()
        var last: DocState? = null
        repeat(n) { text += "a"; last = core.docSetText("/messages/0/content", text) }
        val coreMs = (System.nanoTime() - t0) / 1e6 / n
        t0 = System.nanoTime()
        repeat(n) {
            app.fluxerhooks.ui.editor.EditorJson.decodeFromString(app.fluxerhooks.ui.editor.EditorState.serializer(), last!!.json)
            (Lenient.parseToJsonElement(last!!.json) as kotlinx.serialization.json.JsonObject)
        }
        val decodeMs = (System.nanoTime() - t0) / 1e6 / n
        println("PERF cœur (Rust + pont) : %.2f ms ; décodage Kotlin : %.2f ms ; JSON %d octets".format(coreMs, decodeMs, last!!.json.length))
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun typingInALoadedEditor() = typing(bigDoc(), "chargé")

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun typingInASmallEditor() = typing("""{"messages":[{"content":"Bonjour à tous ! **Annonce** importante."}]}""", "presque vide")

    @OptIn(ExperimentalTestApi::class)
    private fun typing(docJson: String, label: String) = androidx.compose.ui.test.runComposeUiTest {
        Native.text = RustText
        Native.colors = RustColors
        Native.app = RustApp
        I18n.setLanguage("fr")
        val dir = kotlin.io.path.createTempDirectory("fh-perf").toFile()
        val core = RustCore(dir.resolve("data").path, dir.resolve("cache").path, "linux", "test", MemorySecretStorage())
        core.docImport(docJson)
        val editor = app.fluxerhooks.ui.editor.EditorModel(core, CoroutineScope(Dispatchers.Default))
        openBoxes(editor.state.messages[0].id)
        setContent {
            FluxerTheme(fluxerDark()) {
                Box(Modifier.size(420.dp, 900.dp)) { app.fluxerhooks.ui.editor.EditorPane(editor) }
            }
        }
        waitForIdle()
        val field = onAllNodes(hasSetTextAction())[0]
        // échauffement
        repeat(10) { field.performTextInput("x"); waitForIdle() }
        val n = System.getenv("PERF_N")?.toIntOrNull() ?: 120
        val t0 = System.nanoTime()
        repeat(n) { field.performTextInput("a"); waitForIdle() }
        val perKey = (System.nanoTime() - t0) / 1e6 / n
        println("PERF frappe dans un éditeur %s : %.2f ms / caractère".format(label, perKey))
        assertEquals(n + 10, editor.state.messages[0].content.length - "Bonjour à tous ! **Annonce** importante.".length)
    }
}
