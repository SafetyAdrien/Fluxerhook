package app.fluxerhooks.ui

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.use
import app.fluxerhooks.core.RustText
import app.fluxerhooks.ui.preview.PreviewPane
import app.fluxerhooks.ui.theme.FluxerTheme
import app.fluxerhooks.ui.theme.fluxerDark
import java.io.File
import kotlin.test.Test
import androidx.compose.foundation.layout.height
import androidx.compose.ui.unit.dp
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonObject
import org.jetbrains.skia.EncodedImageFormat

/** Dessine l'aperçu hors écran (Compose Desktop) dans build/previews/, pour le vérifier à l'œil. */
class RenderPreviewTest {
    private val sample = """
    {"messages":[{"id":"m1","content":"# Annonce\n**Gras**, *italique*, __souligné__, ~~barré~~, `code` et ||spoiler||\n> Une citation\n- élément\n- autre élément\n-# sous-texte <t:1764324000:R>","username":"Annonces","avatar_url":"",
      "embeds":[{"id":"e1","title":"Titre de l'embed","url":"https://fluxer.app","description":"Description avec **markdown** et un [lien](https://fluxer.app).","color":4604377,
        "author":{"name":"Auteur","url":"","icon_url":""},"thumbnail":{"url":""},"image":{"url":""},"footer":{"text":"Pied de page","icon_url":""},"timestamp":"2026-11-29T10:00:00.000Z",
        "fields":[{"id":"f1","name":"Champ 1","value":"Valeur 1","inline":true},{"id":"f2","name":"Champ 2","value":"Valeur 2","inline":true},{"id":"f3","name":"Large","value":"Sur toute la largeur","inline":false}]}],
      "attachments":[],"reference":"","threadMode":"channel","thread_name":""},
     {"id":"m2","content":"## Markdown de Fluxer 👋🏽 :smile: 🇫🇷\n<@123> <#456> @everyone </aide sujet:1> [Fluxer](https://fluxer.app) https://exemple.fr/caf%C3%A9\n1. un\n2. deux\n   - imbriqué\n```rs\nfn main() { println!(\"salut\"); }\n```\n> [!WARNING]\n> Attention à **ceci**\n> [!TIP]\n> Une astuce\n| Nom | Valeur |\n|:-|-:|\n| a | 1 |\n| b | 22 |\n### Petit titre\ntexte final","username":"Test","avatar_url":"","embeds":[],"attachments":[],"reference":"","threadMode":"channel","thread_name":""},
     {"id":"m3","content":"😀 🎉 :wave:","username":"Jumbo","avatar_url":"","embeds":[],"attachments":[],"reference":"","threadMode":"channel","thread_name":""}]}
    """.trimIndent()

    /** Fil ouvert sous un message (pastille de Fluxer) et post de forum avec ses tags. */
    @Test
    fun renderThreads() {
        Native.text = RustText
        // mêmes messages que la capture de Fluxer : deux messages, chacun avec son fil
        val msgs = (Lenient.parseToJsonElement(
            """{"messages":[{"id":"a","content":"Premier message","username":"Adrien","_thread":{"name":"Premier Thread (Fil)","auto_archive_duration":1440}},
            {"id":"b","content":"Second message","username":"Adrien","_thread":{"name":"Second Thread (Fil)","auto_archive_duration":1440}}]}""",
        ) as JsonObject).arr("messages")
        val forum = (Lenient.parseToJsonElement(
            """{"messages":[{"id":"c","content":"Bienvenue sur le forum","username":"Annonces","thread_name":"Mise à jour 2.0","applied_tags":["t1","t3"]}]}""",
        ) as JsonObject).arr("messages")
        val tags = listOf(ForumTag("t1", "Annonce", emojiName = "📢"), ForumTag("t2", "Aide"), ForumTag("t3", "Résolu", emojiName = "✅"))
        val profile = app.fluxerhooks.ui.preview.PreviewProfile("Webhook", null, defaultAvatar = 0)
        fun shot(name: String, w: Int, h: Int, density: Float, content: @androidx.compose.runtime.Composable () -> Unit) {
            val out = File("build/previews").apply { mkdirs() }.resolve("$name.png")
            ImageComposeScene(width = w, height = h, density = androidx.compose.ui.unit.Density(density)) { FluxerTheme(fluxerDark()) { content() } }.use { scene ->
                scene.render()
                Thread.sleep(3000)
                scene.render(250_000_000)
                out.writeBytes(scene.render(500_000_000).encodeToData(EncodedImageFormat.PNG)!!.bytes)
            }
            assertTrue(out.length() > 5_000)
        }
        // à l'échelle de la capture (1 px CSS ≈ 1 px)
        shot("preview-threads", 434, 271, 1f) { PreviewPane(msgs, profile = profile) }
        shot("preview-forum", 600, 360, 1.5f) { PreviewPane(forum, profile = profile, isForum = true, forumTags = tags) }
    }

    @Test
    fun renderPreview() {
        Native.text = RustText
        val messages = (Lenient.parseToJsonElement(sample) as JsonObject).arr("messages")
        val out = File("build/previews").apply { mkdirs() }.resolve("preview.png")
        ImageComposeScene(width = 600, height = 2000, density = androidx.compose.ui.unit.Density(1.5f)) {
            FluxerTheme(fluxerDark()) { PreviewPane(messages) }
        }.use { scene ->
            scene.render() // première passe (chargement de la police, des émojis)
            Thread.sleep(4000)
            scene.render(250_000_000)
            Thread.sleep(500)
            val image = scene.render(500_000_000)
            out.writeBytes(image.encodeToData(EncodedImageFormat.PNG)!!.bytes)
        }
        assertTrue(out.length() > 10_000)
        println("Aperçu : ${out.absolutePath}")
    }
}
