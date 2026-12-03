package app.fluxerhooks.ui

import app.fluxerhooks.core.MemorySecretStorage
import app.fluxerhooks.core.RustApp
import app.fluxerhooks.core.RustCore
import app.fluxerhooks.ui.updates.UpdateModel
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/** Mises à jour : la logique de DiscoAppHooks, avec un serveur de versions simulé. */
class UpdateModelTest {
    private val next = UpdateInfo(
        "beta-9.0", "Encore mieux", "2027-01-02", "- tout", "https://example.invalid/FluxerHooks-beta-9.0.apk",
        "FluxerHooks-beta-9.0.apk", 6, null, "https://example.invalid/r", true,
    )

    private class Host(dir: File) : AppHost {
        val installed = mutableListOf<String>()
        /** Android : « Installer des applis inconnues » accordé. */
        @Volatile var allowed = true
        var asked = 0
        override val updateAsset = UpdateAsset.APK
        override val updateDir: String = dir.path
        override val canInstall get() = allowed
        override fun installUpdate(path: String): String? {
            if (!allowed) { asked++; return "Autorise l'installation d'applications pour FluxerHooks : l'installation reprendra à ton retour." }
            installed += path
            return null
        }
        override fun openUrl(url: String) {}
    }

    private fun setup(): Pair<RustCore, File> {
        Native.app = RustApp
        val dir = kotlin.io.path.createTempDirectory("fh-updates").toFile()
        return RustCore(dir.resolve("data").path, dir.resolve("cache").path, "linux", "test", MemorySecretStorage()) to dir
    }

    /** Le cœur, avec un flux de versions simulé : [tag] la plus récente, [info] ce qu'elle contient. */
    private fun fake(core: RustCore, tag: String?, info: UpdateInfo?, calls: MutableList<String>) = object : CoreApi by core {
        override suspend fun latestReleaseTag(source: String): String? { calls += "tag"; return tag }
        override suspend fun checkForUpdate(source: String, currentVersion: String, asset: UpdateAsset): UpdateInfo? { calls += "check"; return info }
        override suspend fun downloadUpdate(url: String, destPath: String, expectedSize: Long, checksumsUrl: String?, assetName: String?): Long {
            File(destPath).apply { parentFile.mkdirs() }.writeText("apk ok")
            return 6
        }
    }

    /** Premier plan / arrière-plan, notifié aux observateurs comme le ferait l'interface. */
    private fun foreground(on: Boolean) {
        AppLifecycle.foreground = on
        androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
    }

    private fun pollOnce(model: UpdateModel) = runBlocking {
        val job = CoroutineScope(Dispatchers.Default).launch { model.run() }
        delay(400)
        job.cancelAndJoin()
    }

    @Test
    fun notesShownOnceAfterAnUpdate() {
        val (core, dir) = setup()
        val scope = CoroutineScope(Dispatchers.Default)
        // premier lancement : pas de notes
        assertNull(UpdateModel(core, Host(dir), scope).whatsNew)
        // l'app vient d'être mise à jour depuis une version plus ancienne : ses notes, une fois
        core.set("fluxerhooks:updates:v1", """{"lastSeenVersion":"beta-0.0.9"}""")
        val updated = UpdateModel(core, Host(dir), scope)
        assertEquals(BuildInfo.VERSION_NAME, updated.whatsNew?.first()?.version)
        assertNull(UpdateModel(core, Host(dir), scope).whatsNew, "pas une deuxième fois")
    }

    @Test
    fun popupAnnouncedOnceAndRemembersDismissal() {
        AppLifecycle.foreground = true
        val (core, dir) = setup()
        val scope = CoroutineScope(Dispatchers.Default)
        val calls = mutableListOf<String>()
        val api = fake(core, "beta-9.0", next, calls)
        val model = UpdateModel(api, Host(dir), scope)
        pollOnce(model)
        assertEquals(listOf("tag", "check"), calls, "étiquette nouvelle : la release complète est demandée")
        assertEquals(next, (model.banner as? UpdateModel.Banner.Available)?.info)
        model.dismissBanner()
        assertNull(model.banner)
        // relancée : même version, déjà refusée → pas de popup, mais la carte « À propos » la propose
        val again = UpdateModel(api, Host(dir), scope)
        pollOnce(again)
        assertNull(again.banner)
        assertEquals(next, again.update)
    }

    @Test
    fun upToDateDoesNotFetchTheRelease() {
        AppLifecycle.foreground = true
        val (core, dir) = setup()
        val calls = mutableListOf<String>()
        val model = UpdateModel(fake(core, BuildInfo.VERSION_NAME, null, calls), Host(dir), CoroutineScope(Dispatchers.Default))
        pollOnce(model)
        assertEquals(listOf("tag"), calls, "même version : le flux léger suffit")
        assertNull(model.banner)
    }

    @Test
    fun downloadThenInstall() = runBlocking {
        val (core, dir) = setup()
        val host = Host(dir.resolve("updates"))
        val model = UpdateModel(fake(core, "beta-9.0", next, mutableListOf()), host, CoroutineScope(Dispatchers.Default))
        model.checkForUpdates(manual = true)
        withTimeout(5000) { while (model.update == null) delay(20) }
        assertNull(model.banner, "vérification demandée : pas de popup")
        model.downloadUpdate()
        withTimeout(5000) { while (host.installed.isEmpty()) delay(20) }
        val file = assertNotNull(model.downloaded)
        assertTrue(file.endsWith("/FluxerHooks-beta-9.0.apk"))
        assertEquals(listOf(file), host.installed)
    }

    /** Android : après l'autorisation d'installer, l'installation repart seule au retour dans l'app. */
    @Test
    fun installResumesAfterPermission() = runBlocking {
        foreground(true)
        val (core, dir) = setup()
        val host = Host(dir.resolve("updates")).apply { allowed = false }
        val model = UpdateModel(fake(core, BuildInfo.VERSION_NAME, next, mutableListOf()), host, CoroutineScope(Dispatchers.Default))
        val loop = CoroutineScope(Dispatchers.Default).launch { model.run() }
        model.checkForUpdates(manual = true)
        withTimeout(5000) { while (model.update == null) delay(20) }
        model.downloadUpdate()
        withTimeout(5000) { while (host.asked == 0 || model.installing) delay(20) }
        assertTrue(host.installed.isEmpty(), "pas d'installation sans l'autorisation")
        // le réglage du système s'ouvre (app en arrière-plan), l'utilisateur autorise puis revient
        foreground(false)
        delay(100)
        host.allowed = true
        foreground(true)
        withTimeout(5000) { while (host.installed.isEmpty()) delay(20) }
        assertEquals(listOf(model.downloaded), host.installed)
        assertEquals(1, host.asked)
        // un autre retour dans l'app ne relance pas l'installation
        foreground(false)
        delay(100)
        foreground(true)
        delay(300)
        assertEquals(1, host.installed.size)
        loop.cancelAndJoin()
    }

    /** Après une mise à jour, le fichier installé est supprimé ; le reste du dossier n'est pas touché. */
    @Test
    fun updateFilesRemovedAfterAnUpdate() = runBlocking {
        val (core, dir) = setup()
        val updates = dir.resolve("updates").apply { mkdirs() }
        val apk = updates.resolve("FluxerHooks-beta-0.1.apk").apply { writeText("apk") }
        val part = updates.resolve("FluxerHooks-beta-0.1.apk.part").apply { writeText("p") }
        val other = updates.resolve("notes.txt").apply { writeText("x") }
        val scope = CoroutineScope(Dispatchers.Default)
        // même version qu'au dernier lancement : rien n'est supprimé
        core.set("fluxerhooks:updates:v1", "{\"lastSeenVersion\":\"${BuildInfo.VERSION_NAME}\"}")
        UpdateModel(core, Host(updates), scope)
        delay(300)
        assertTrue(apk.exists() && part.exists())
        // l'app vient d'être mise à jour
        core.set("fluxerhooks:updates:v1", """{"lastSeenVersion":"beta-0.0.9"}""")
        UpdateModel(core, Host(updates), scope)
        withTimeout(5000) { while (apk.exists() || part.exists()) delay(20) }
        assertTrue(other.exists())
    }
}
