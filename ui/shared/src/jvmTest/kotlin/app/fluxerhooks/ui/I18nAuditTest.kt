package app.fluxerhooks.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.runDesktopComposeUiTest
import app.fluxerhooks.core.MemorySecretStorage
import app.fluxerhooks.core.RustApp
import app.fluxerhooks.core.RustColors
import app.fluxerhooks.core.RustCore
import app.fluxerhooks.core.RustText
import app.fluxerhooks.ui.desktop.DeskScreen
import app.fluxerhooks.ui.desktop.DesktopShellContent
import app.fluxerhooks.ui.desktop.DesktopState
import app.fluxerhooks.ui.desktop.SETTINGS_PAGES
import app.fluxerhooks.ui.editor.EditorModel
import app.fluxerhooks.ui.legacy.LegacySheet
import app.fluxerhooks.ui.legacy.LegacyStart
import app.fluxerhooks.ui.theme.Dc
import app.fluxerhooks.ui.theme.FluxerTheme
import app.fluxerhooks.ui.theme.fluxerDark
import app.fluxerhooks.ui.updates.LocalUpdates
import app.fluxerhooks.ui.updates.UpdateModel
import java.io.File
import kotlin.test.Test
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers

/**
 * Audit des traductions : chaque écran (téléphone, bureau, ancienne interface, paramètres,
 * dialogues et feuilles) est dessiné en anglais, toutes boîtes ouvertes ; tout texte affiché qui
 * a l'air français est relevé dans build/i18n-audit.txt. Le test échoue s'il en reste
 * (`-Di18n.report=1` : rapport seulement).
 */
@OptIn(ExperimentalTestApi::class)
class I18nAuditTest {
    /** Données d'exemple en anglais : seuls les textes de l'app peuvent rester en français. */
    private val doc = """{"targets":[{"url":"https://fluxer.app/api/webhooks/123456789012345678/abcdefghijklmnopqrstuvwxyz"}],"messages":[
      {"content":"Hello **world**","embeds":[{"title":"Roles","description":"Pick one","color":4604377,"author":{"name":"Team"},
        "fields":[{"name":"Gamers","value":"Game channels","inline":true}],"footer":{"text":"Footer"}}],
        "components":[{"type":1,"components":[{"type":2,"style":1,"label":"OK","custom_id":"ok"},{"type":2,"style":5,"label":"Site","url":"https://fluxer.app"}]},
          {"type":1,"components":[{"type":3,"custom_id":"pick","placeholder":"Pick","options":[{"label":"One","value":"one"}]}]}],
        "poll":{"question":{"text":"Dinner?"},"answers":[{"poll_media":{"text":"Pizza","emoji":{"name":"🍕"}}},{"poll_media":{"text":""}}],"duration":72,"anonymous_voting":true},
        "_thread":{"name":"Talk","auto_archive_duration":1440}},
      {"content":"","embeds":[{}]},
      {"componentsV2":true,"components":[{"type":17,"components":[{"type":10,"content":"Hi"},{"type":14},{"type":12,"items":[{"media":{"url":"https://fluxer.app/a.png"}}]}]}]}
    ]}"""

    /** Textes qui ne se traduisent pas (noms propres, noms des langues dans leur langue). */
    private val allowed = setOf(
        "Français", "English", "Español", "Deutsch", "Italiano", "Português (Brasil)", "Nederlands", "Polski", "Русский", "日本語",
        "FluxerHooks", "Fluxer", "Discohook", "DiscoAppHooks", "Plutonium", "Components V2",
    )
    private val accents = Regex("[àâçéèêëîïôûùüÿœæÀÂÇÉÈÊÎÔÛ]")
    private val words = Regex(
        """(?i)(?<![\p{L}'])(le|la|les|des|du|une|et|pour|avec|sans|dans|sur|ton|ta|tes|cette|ces|est|sont|pas|aucun|aucune|ajouter|ajoute|supprimer|envoyer|modifier|nouveau|nouvelle|choisir|choisis|couleur|paramètres|fermer|annuler|retour|compte|serveur|serveurs|salon|salons|fil|sauvegarde|sauvegardes|modèle|modèles|aperçu|contenu|titre|auteur|champ|champs|oui|tout|tous|toutes|moins|jours|heures|appareil|appareils|lien|chargement|actualiser|enregistrer|copier|coller|réponse|réponses|sondage|thème|langue|données|bientôt|vide|requis|ici|depuis|rien|mes|mon|aujourd|utiliser|afficher|masquer|choix|fichier|fichiers|aide|clair|sombre|envoi|mise|jour|connecte|connexion|déconnecter|ouvrir|réinitialiser|renommer|dupliquer|monter|descendre|retirer|voir|cacher|valeur|libellé|bouton|boutons|rangée|rangées|émoji|émojis|lu|lus|élément|éléments)(?![\p{L}'])""",
    )

    private fun looksFrench(s: String): Boolean {
        val t = s.trim()
        if (t.length < 2 || t in allowed) return false
        if (t.startsWith("http") || t.startsWith("/")) return false
        // contenu de l'éditeur JSON : données d'exemple, pas des textes de l'app
        if (t.startsWith("{") || t.startsWith("[")) return false
        return accents.containsMatchIn(t) || words.containsMatchIn(t)
    }

    private val found = sortedMapOf<String, MutableSet<String>>()

    private fun newCore(settings: String = """{"language":"en"}"""): RustCore {
        Native.text = RustText
        Native.colors = RustColors
        Native.app = RustApp
        val dir = kotlin.io.path.createTempDirectory("fh-i18n").toFile()
        val core = RustCore(dir.resolve("data").path, dir.resolve("cache").path, "linux", "test", MemorySecretStorage())
        core.patchSettings(settings)
        core.docImport(doc)
        core.saveBackup("Weekly news", null)
        I18n.setLanguage("en")
        return core
    }

    private class Host : AppHost {
        override val desktopLayout = true
        override val updateAsset = UpdateAsset.NONE
        override val updateDir = ""
        override fun installUpdate(path: String): String? = null
        override fun openUrl(url: String) {}
        override fun currentAppIcon() = "default"
        override fun appIconImage(key: String): ImageBitmap? = null
    }

    /** Dessine [content] et relève ses textes (textes, champs, descriptions d'icônes). */
    private fun audit(screen: String, width: Int = 480, height: Int = 6000, content: @Composable () -> Unit) {
        forceOpenBoxes = true
        try {
            runDesktopComposeUiTest(width, height) {
                setContent { content() }
                repeat(3) { waitForIdle(); Thread.sleep(150) }
                val nodes = onAllNodes(SemanticsMatcher("tout") { true }, useUnmergedTree = true).fetchSemanticsNodes(atLeastOneRootRequired = false)
                for (n in nodes) {
                    val c = n.config
                    val texts = buildList {
                        c.getOrNull(SemanticsProperties.Text)?.forEach { add(it.text) }
                        c.getOrNull(SemanticsProperties.EditableText)?.let { add(it.text) }
                        c.getOrNull(SemanticsProperties.ContentDescription)?.let { addAll(it) }
                    }
                    for (t in texts) if (looksFrench(t)) found.getOrPut(t) { sortedSetOf() } += screen
                }
            }
        } catch (e: Throwable) {
            found.getOrPut("‼ écran en échec : ${e.message?.take(160)}") { sortedSetOf() } += screen
        } finally {
            forceOpenBoxes = false
        }
    }

    @Composable
    private fun Providers(core: RustCore, desktop: Boolean, content: @Composable () -> Unit) {
        val scope = CoroutineScope(Dispatchers.Default)
        val settings = androidx.compose.runtime.remember { SettingsModel(core) }
        val host = androidx.compose.runtime.remember { Host() }
        val updates = androidx.compose.runtime.remember { UpdateModel(core, host, scope) }
        FluxerTheme(fluxerDark()) {
            CompositionLocalProvider(LocalSettings provides settings, LocalUpdates provides updates, LocalDesktop provides desktop) {
                Box(Modifier.fillMaxSize().background(Dc.c.bgPrimary)) { content() }
            }
        }
    }

    @Test
    fun everyScreenIsTranslated() {
        val scope = CoroutineScope(Dispatchers.Default)

        // ── téléphone, nouvelle interface ──
        run {
            val core = newCore()
            val model = EditorModel(core, scope)
            val profile = app.fluxerhooks.ui.profile.ProfileModel(core, scope)
            audit("tel/app") { FluxerHooksApp(core) }
            audit("tel/éditeur") { Providers(core, false) { app.fluxerhooks.ui.editor.EditorPane(model, profile = profile) } }
            audit("tel/aperçu") { Providers(core, false) { app.fluxerhooks.ui.preview.PreviewPane(model.messagesJson) } }
            audit("tel/profil") { Providers(core, false) { app.fluxerhooks.ui.profile.ProfileScreen(profile, model, {}, {}) } }
            audit("tel/sauvegardes") { Providers(core, false) { Column { app.fluxerhooks.ui.profile.BackupsContent(profile, model) {} } } }
            audit("tel/planifiés") { Providers(core, false) { Column { app.fluxerhooks.ui.profile.AutomationsContent(core, model) } } }
            audit("tel/paramètres") { Providers(core, false) { app.fluxerhooks.ui.settings.SettingsScreen(core) {} } }
            audit("tel/envoi") { Providers(core, false) { app.fluxerhooks.ui.editor.SendSheetContent(model) } }
            audit("tel/émojis") { Providers(core, false) { Column { app.fluxerhooks.ui.editor.EmojiPicker(model) {} } } }
            audit("tel/sondage-aperçu") {
                Providers(core, false) {
                    val poll = model.messagesJson[0].child("poll")!!
                    Column {
                        app.fluxerhooks.ui.editor.PollPreview(poll, 1f)
                        app.fluxerhooks.ui.editor.PollPreview(poll, 1f, initialPicked = setOf(0), initialVoted = true)
                        app.fluxerhooks.ui.editor.PollPreview(poll, 1f, initialPicked = setOf(0), closed = true)
                    }
                }
            }
        }

        // ── bureau : écrans, paramètres, dialogues, palette ──
        run {
            val core = newCore()
            val model = EditorModel(core, scope)
            fun desk(name: String, setup: (DesktopState) -> Unit) = audit("bureau/$name", 1440, 2600) {
                Providers(core, true) {
                    val host = androidx.compose.runtime.remember { Host() }
                    val updates = androidx.compose.runtime.remember { UpdateModel(core, host, scope) }
                    val ds = androidx.compose.runtime.remember { DesktopState().also(setup) }
                    DesktopShellContent(core, model, updates, ds)
                }
            }
            for (s in DeskScreen.entries) desk(s.name.lowercase()) { it.screen = s }
            desk("destinations") { it.selection = app.fluxerhooks.ui.desktop.DeskSelection.Destinations }
            desk("message-2") { it.selection = app.fluxerhooks.ui.desktop.DeskSelection.Message(model.state.messages[1].id) }
            desk("message-v2") { it.selection = app.fluxerhooks.ui.desktop.DeskSelection.Message(model.state.messages[2].id) }
            for (p in SETTINGS_PAGES) desk("paramètres/${p.key}") { it.openSettings(p.key) }
            desk("palette") { it.paletteOpen = true }
            for (d in listOf(
                EditorDialog.Send, EditorDialog.AddMessage, EditorDialog.Templates, EditorDialog.History, EditorDialog.Guides,
                EditorDialog.Export, EditorDialog.Import(), EditorDialog.Rename(0), EditorDialog.Restore(0), EditorDialog.ElementJson("/messages/0", "JSON"),
            )) desk("dialogue/${d::class.simpleName}") { it.dialog = d }
        }

        // ── ancienne interface ──
        run {
            for ((name, page, tab, sheet) in listOf(
                Quad("accueil", "home", "editor", null), Quad("éditeur", "editor", "editor", null), Quad("aperçu", "editor", "preview", null),
            ) + LegacySheet.entries.map { Quad("feuille-${it.name.lowercase()}", "home", "editor", it) }) {
                val core = newCore("""{"language":"en","uiStyle":"legacy"}""")
                LegacyStart.page = page; LegacyStart.tab = tab; LegacyStart.sheet = sheet
                try {
                    audit("ancienne/$name", 480, 6000) { FluxerHooksApp(core) }
                } finally {
                    LegacyStart.page = "home"; LegacyStart.tab = "editor"; LegacyStart.sheet = null
                }
            }
        }

        val out = File("build/i18n-audit.txt")
        out.writeText(found.entries.joinToString("\n") { (t, screens) -> "$t\t${screens.joinToString(", ")}" })
        println("Audit des traductions : ${found.size} texte(s) en français → ${out.absolutePath}")
        if (System.getProperty("i18n.report") == null) {
            kotlin.test.assertTrue(found.isEmpty(), "${found.size} texte(s) non traduit(s), voir ${out.absolutePath}")
        }
    }

    private data class Quad(val a: String, val b: String, val c: String, val d: LegacySheet?)
}
