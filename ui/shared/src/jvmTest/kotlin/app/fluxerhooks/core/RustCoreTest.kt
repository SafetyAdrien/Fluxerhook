package app.fluxerhooks.core

import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import uniffi.fluxerhooks.FfiException

/** Appels réels Kotlin → JNA → Rust. */
class RustCoreTest {
    private fun core(): RustCore {
        val dir = createTempDirectory("fh-kt").toFile()
        return RustCore(dir.resolve("data").path, dir.resolve("cache").path, "linux", "test", MemorySecretStorage())
    }

    @Test
    fun storageAndMessages() = core().use { core ->
        assertEquals("0.1.0", core.version)
        assertEquals(36, core.deviceId.length)
        core.set("fluxerhooks:backups:v1", "[]")
        assertEquals("[]", core.get("fluxerhooks:backups:v1"))
        val payload = core.raw.messagePayload("""{"content":"Salut","embeds":[]}""", false)
        assertTrue(payload.contains("\"content\":\"Salut\""), payload)
        val err = assertFailsWith<FfiException.Invalid> { core.raw.messagePayload("pas du json", false) }
        assertTrue(err.code.startsWith("json"))
    }

    @Test
    fun backupsAndSecretsCrossTheBridge() = core().use { core ->
        core.set("fluxerhooks:templates:v1", """[{"id":"t","name":"Annonce"}]""")
        core.raw.setBotToken("Bot abc")
        assertTrue(core.raw.hasBotToken())
        val text = core.raw.exportBackup("mot de passe")
        core().use { other ->
            assertFailsWith<FfiException.WrongPassword> { other.raw.importBackup(text, "faux") }
            val r = other.raw.importBackup(text, "mot de passe")
            assertTrue(r.items >= 1u)
            assertEquals("""[{"id":"t","name":"Annonce"}]""", other.get("fluxerhooks:templates:v1"))
            assertTrue(other.raw.hasBotToken())
        }
    }

    @Test
    fun kotlinDraftsAreReadByRust() = core().use { core ->
        val m = app.fluxerhooks.ui.editor.DraftMessage(
            content = "Bonjour",
            username = "Annonces",
            embeds = listOf(
                app.fluxerhooks.ui.editor.Embed(
                    title = "Titre",
                    color = 0x4641D9,
                    fields = listOf(app.fluxerhooks.ui.editor.EmbedField(name = "", value = "v", inline = true)),
                ),
            ),
        )
        val json = app.fluxerhooks.ui.editor.EditorJson.encodeToString(app.fluxerhooks.ui.editor.DraftMessage.serializer(), m)
        val payload = core.raw.messagePayload(json, false)
        assertTrue(payload.contains("\"username\":\"Annonces\""), payload)
        assertTrue(payload.contains("\"color\":4604377"), payload)
        assertTrue(payload.contains("\"inline\":true"), payload)
        // Document de l'éditeur, modifié par chemins dans le cœur Rust, relu par Kotlin.
        core.docInsert("/messages/0/embeds", "embed")
        core.docSetText("/messages/0/embeds/0/title", "Titre")
        var st = core.docSetJson("/messages/0/embeds/0/color", "4604377")
        val doc = app.fluxerhooks.ui.editor.EditorJson.decodeFromString(app.fluxerhooks.ui.editor.EditorState.serializer(), st.json)
        assertEquals("Titre", doc.messages[0].embeds[0].title)
        assertEquals(4604377L, doc.messages[0].embeds[0].color)
        assertTrue(st.canUndo)
        st = core.docUndo()
        assertTrue(st.json.contains("\"color\":null"), st.json)
        assertTrue(core.docRedo().issues.none { it.path == "/messages/0" }, "le message n'est plus vide")
    }

    @Test
    fun suspendCallsRunOnTheRustRuntime() = runBlocking {
        core().use { core ->
            assertEquals(0u, core.raw.runDueAutomations())
            assertTrue(core.raw.linkedDevices().isEmpty())
        }
    }
}
