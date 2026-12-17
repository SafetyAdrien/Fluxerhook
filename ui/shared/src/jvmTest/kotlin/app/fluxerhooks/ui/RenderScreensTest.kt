package app.fluxerhooks.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.use
import app.fluxerhooks.core.RustColors
import app.fluxerhooks.core.RustText
import app.fluxerhooks.ui.theme.FluxerTheme
import app.fluxerhooks.ui.theme.fluxerDark
import app.fluxerhooks.ui.editor.pollData
import java.io.File
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.size
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import kotlin.test.Test
import kotlin.test.assertTrue
import org.jetbrains.skia.EncodedImageFormat

/** Dessine des écrans hors écran dans build/previews/, pour les vérifier à l'œil. */
class RenderScreensTest {
    private fun render(name: String, height: Int = 1400, zoom: Int = 1, content: @Composable () -> Unit) {
        Native.text = RustText
        Native.colors = RustColors
        val out = File("build/previews").apply { mkdirs() }.resolve("$name.png")
        ImageComposeScene(width = 600 * zoom, height = height * zoom, density = androidx.compose.ui.unit.Density(1.5f * zoom)) {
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

    /** Sondage : import (cœur → éditeur), éditeur du sondage et aperçu dans le salon. */
    @Test
    fun pollEditor() {
        val core = newCore()
        core.docImport(
            """{"targets":[{"url":"https://fluxer.app/api/webhooks/123456789012345678/abcdefghijklmnopqrstuvwxyz"}],"messages":[{"content":"Vote !",
            "poll":{"question":{"text":"On mange quoi ce soir ?"},"answers":[{"poll_media":{"text":"Pizza","emoji":{"name":"🍕"}}},{"poll_media":{"text":"Sushis","emoji":{"name":"🍣"}}},{"poll_media":{"text":"Burger"}}],
            "duration":72,"allow_multiselect":true,"anonymous_voting":true}}]}""",
        )
        val m = app.fluxerhooks.ui.editor.EditorModel(core, kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default))
        val poll = m.state.messages[0].pollData
        kotlin.test.assertNotNull(poll)
        kotlin.test.assertEquals(listOf("Pizza", "Sushis", "Burger"), poll.answers.map { it.media.text })
        kotlin.test.assertEquals(72L, poll.duration)
        kotlin.test.assertTrue(poll.anonymousVoting && poll.allowMultiselect)
        kotlin.test.assertEquals(app.fluxerhooks.ui.editor.PollVisibility.AFTER_END, poll.visibility)
        // le message envoyé par l'éditeur garde son sondage (JSON relu par le cœur)
        val sent = app.fluxerhooks.ui.editor.EditorJson.encodeToString(app.fluxerhooks.ui.editor.DraftMessage.serializer(), m.state.messages[0])
        kotlin.test.assertTrue("\"anonymous_voting\":true" in sent && "Sushis" in sent, sent)
        render("poll-editor", 1500) {
            androidx.compose.foundation.layout.Column(
                androidx.compose.ui.Modifier.background(app.fluxerhooks.ui.theme.Dc.c.bgSecondaryAlt).padding(16.dp),
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp),
            ) {
                app.fluxerhooks.ui.editor.PollEditorContentFor(m, m.state.messages[0], "/messages/0")
            }
        }
        render("poll-preview", 700) {
            androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.background(app.fluxerhooks.ui.theme.Dc.c.bgPrimary)) {
                app.fluxerhooks.ui.preview.PreviewPane(m.messagesJson)
            }
        }
    }

    /** Sondage dans la vraie boîte du message (téléphone), réponses vides : erreurs sur les champs seulement. */
    @Test
    fun pollInMessage() {
        val core = newCore()
        core.docImport(
            """{"targets":[{"url":"https://fluxer.app/api/webhooks/123456789012345678/abcdefghijklmnopqrstuvwxyz"}],"messages":[{"content":"",
            "poll":{"question":{"text":""},"answers":[{"poll_media":{"text":"Pizza","emoji":{"name":"🍕"}}},{"poll_media":{"text":""}}],"duration":24}}]}""",
        )
        val m = app.fluxerhooks.ui.editor.EditorModel(core, kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default))
        val id = m.state.messages[0].id
        openBoxes(id, "$id-poll")
        render("poll-in-message", 2200) {
            androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.background(app.fluxerhooks.ui.theme.Dc.c.bgPrimary)) {
                app.fluxerhooks.ui.editor.EditorPane(m)
            }
        }
    }

    /** Les quatre états du design officiel : au repos, réponse choisie, après le vote, terminé. */
    @Test
    fun pollStates() {
        val poll = Lenient.parseToJsonElement(
            """{"question":{"text":"Titre du Sondage"},"answers":[{"poll_media":{"text":"Réponse 1"}},{"poll_media":{"text":"Réponse 2","emoji":{"name":"🇫🇷"}}},
            {"poll_media":{"text":"Réponse 3","emoji":{"name":"🧭"}}},{"poll_media":{"text":"Réponse 4","emoji":{"name":"🐼"}}}],"duration":24}""",
        ) as kotlinx.serialization.json.JsonObject
        render("poll-states", 2100) {
            androidx.compose.foundation.layout.Column(
                androidx.compose.ui.Modifier.background(app.fluxerhooks.ui.theme.Dc.c.bgPrimary).padding(12.dp),
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp),
            ) {
                app.fluxerhooks.ui.editor.PollPreview(poll, 0.8f)
                app.fluxerhooks.ui.editor.PollPreview(poll, 0.8f, initialPicked = setOf(1))
                app.fluxerhooks.ui.editor.PollPreview(poll, 0.8f, initialPicked = setOf(1), initialVoted = true)
                app.fluxerhooks.ui.editor.PollPreview(poll, 0.8f, initialPicked = setOf(1), closed = true)
            }
        }
    }

    /** Sondage en japonais : les traductions s'affichent (polices, mise en page). */
    @Test
    fun pollStatesJapanese() {
        Native.text = RustText
        I18n.setLanguage("ja")
        try {
            val poll = Lenient.parseToJsonElement(
                """{"question":{"text":"Titre du Sondage"},"answers":[{"poll_media":{"text":"Réponse 1"}},{"poll_media":{"text":"Réponse 2","emoji":{"name":"🇫🇷"}}}],"duration":24,"anonymous_voting":true}""",
            ) as kotlinx.serialization.json.JsonObject
            render("poll-states-ja", 900) {
                androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.background(app.fluxerhooks.ui.theme.Dc.c.bgPrimary).padding(12.dp)) {
                    app.fluxerhooks.ui.editor.PollPreview(poll, 0.8f, initialPicked = setOf(1))
                    app.fluxerhooks.ui.editor.PollPreview(poll, 0.8f, initialPicked = setOf(1), closed = true)
                }
            }
        } finally {
            I18n.setLanguage("fr")
        }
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

    /** Intégrations (webhook détecté, bot), et boîte des fils : salon ordinaire puis forum avec tags. */
    @Test
    fun threadsAndIntegrations() {
        val tags = """[{"id":"t1","name":"Annonce","emoji_name":"📢"},{"id":"t2","name":"Aide","emoji_name":null},{"id":"t3","name":"Résolu","emoji_name":"✅"}]"""
        fun editor(kind: Int, message: String): app.fluxerhooks.ui.editor.EditorModel {
            val core = newCore()
            core.docImport("""{"targets":[{"url":"https://fluxer.app/api/webhooks/123456789012345678/abcdefghijklmnopqrstuvwxyz"}],"messages":[$message]}""")
            // profil lu à l'ajout du webhook (nom, salon, type, tags du forum)
            core.docSetJson(
                "/targets/0/info",
                """{"id":"123456789012345678","token":"x","name":"Annonces","channel_id":"42","guild_id":"7","channel_name":"nouveautés","channel_type":$kind,"available_tags":$tags}""",
            )
            return app.fluxerhooks.ui.editor.EditorModel(core, kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default))
        }
        val text = editor(0, """{"content":"Nouvelle version !","_thread":{"name":"Discussion","auto_archive_duration":4320}}""")
        openBoxes("connections", "targets", "bots", "webhook-profile", "${text.state.messages[0].id}-thread")
        render("editor-thread", 2600) { app.fluxerhooks.ui.editor.EditorPane(text) }
        val forum = editor(15, """{"content":"Bienvenue","thread_name":"Mise à jour 2.0","threadMode":"forum_post","applied_tags":["t1","t3"]}""")
        openBoxes("${forum.state.messages[0].id}-thread")
        closeAllBoxes()
        openBoxes("${forum.state.messages[0].id}-thread", forum.state.messages[0].id)
        render("editor-forum", 1700) { app.fluxerhooks.ui.editor.EditorPane(forum) }
    }

    /** Pastille des problèmes : touchée, elle liste les problèmes ; un problème amène à son champ. */
    @OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
    @Test
    fun issuesPopupNavigates() = androidx.compose.ui.test.runComposeUiTest {
        Native.text = RustText
        Native.colors = RustColors
        I18n.setLanguage("fr")
        val core = newCore()
        core.docImport("""{"messages":[{"content":"Bonjour","embeds":[{"title":"Règles","fields":[{"name":"","value":"Valeur"}]}]},{"content":""}]}""")
        val editor = app.fluxerhooks.ui.editor.EditorModel(core, kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default))
        setContent { FluxerTheme(fluxerDark()) { androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.size(400.dp, 900.dp)) { app.fluxerhooks.ui.editor.EditorPane(editor) } } }
        val dir = File("build/previews").apply { mkdirs() }
        fun shot(name: String) = dir.resolve("$name.png").writeBytes(
            org.jetbrains.skia.Image.makeFromBitmap(onRoot().captureToImage().asSkiaBitmap()).encodeToData(EncodedImageFormat.PNG)!!.bytes,
        )
        onNodeWithText("2 erreurs à corriger").performClick()
        waitForIdle()
        shot("issues-open")
        // le problème du champ sans nom : il ouvre Message 1 › Embed 1 › Champs › Champ 1 et met le curseur dans « Nom »
        onNodeWithText("Message 1 › Embed 1 › Champ 1 › Nom").performClick()
        mainClock.advanceTimeBy(2500)
        waitForIdle()
        shot("issues-after")
        onNode(androidx.compose.ui.test.isFocused()).assertExists("le champ du problème doit avoir le focus")
    }
}
