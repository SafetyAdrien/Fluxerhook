package app.fluxerhooks.ui.desktop

import app.fluxerhooks.ui.hand

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.fluxerhooks.ui.CoreApi
import app.fluxerhooks.ui.Hint
import app.fluxerhooks.ui.Ic
import app.fluxerhooks.ui.settings.AppIconGrid
import app.fluxerhooks.ui.settings.LocalAppIcons
import app.fluxerhooks.ui.settings.SettingsSection
import app.fluxerhooks.ui.theme.Dc
import app.fluxerhooks.ui.theme.Shapes
import app.fluxerhooks.ui.tr

/*
 * Paramètres du bureau, plein écran comme dans Fluxer : catégories à gauche, contenu limité en
 * largeur à droite, Échap ou la croix pour fermer. Les parties sont celles du téléphone
 * (SettingsSection) ; « Icône de l'app » et « Raccourcis clavier » ont leur page.
 */

internal data class SettingsPage(val key: String, val label: String, val icon: ImageVector, val group: String)

internal val SETTINGS_PAGES: List<SettingsPage>
    get() = listOf(
        SettingsPage("theme", "Thème et couleur", Ic.Theme, "Apparence"),
        SettingsPage("icon", "Icône de l'app", Ic.App, "Apparence"),
        SettingsPage("wallpaper", "Fond d'écran", Ic.Image, "Apparence"),
        SettingsPage("vars", "Couleurs de l'interface", Ic.Theme, "Apparence"),
        SettingsPage("interface", "Interface", Ic.Monitor, "Utilisation"),
        SettingsPage("preview", "Aperçu des messages", Ic.Preview, "Utilisation"),
        SettingsPage("editor", "Éditeur", Ic.Editor, "Utilisation"),
        SettingsPage("language", "Langue", Ic.Language, "Utilisation"),
        SettingsPage("keys", "Raccourcis clavier", Ic.Keyboard, "Utilisation"),
        SettingsPage("devices", "Appareils liés", Ic.Desktop, "Connexions"),
        SettingsPage("instance", "Instance", Ic.Server, "Connexions"),
        SettingsPage("data", "Sauvegarde complète", Ic.Save, "Données"),
        SettingsPage("about", "Mises à jour et à propos", Ic.Update, "FluxerHooks"),
    )

@Composable
internal fun DesktopSettings(core: CoreApi, ds: DesktopState) {
    val dc = Dc.c
    val pages = SETTINGS_PAGES.filter { it.key != "icon" || LocalAppIcons.current?.current != null }
    val page = pages.firstOrNull { it.key == ds.settingsPage } ?: pages.first()
    Row(Modifier.fillMaxSize().background(dc.solid(dc.bgPrimary)).hand(false).clickable(enabled = false) {}) {
        // catégories
        Box(Modifier.weight(0.3f).fillMaxHeight().background(dc.bgSecondary), contentAlignment = Alignment.TopEnd) {
            Column(Modifier.width(260.dp).fillMaxHeight().verticalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, top = 44.dp, bottom = 24.dp)) {
                var group: String? = null
                for (p in pages) {
                    if (p.group != group) {
                        group = p.group
                        Text(
                            tr(p.group).uppercase(), color = dc.muted, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp,
                            modifier = Modifier.padding(start = 10.dp, top = if (p == pages.first()) 0.dp else 18.dp, bottom = 6.dp),
                        )
                    }
                    val selected = p.key == page.key
                    Row(
                        Modifier.fillMaxWidth().height(38.dp).clip(Shapes.md).background(if (selected) dc.selected else Color.Transparent)
                            .hand().clickable { ds.settingsPage = p.key }.padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(p.icon, null, tint = if (selected) dc.header else dc.interactive, modifier = Modifier.size(19.dp))
                        Spacer(Modifier.width(10.dp))
                        Text(tr(p.label), color = if (selected) dc.header else dc.text, fontSize = 15.sp, maxLines = 1)
                    }
                }
            }
        }
        // contenu
        Box(Modifier.weight(0.7f).fillMaxHeight()) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                Column(
                    Modifier.widthIn(max = 800.dp).padding(start = 44.dp, end = 110.dp, top = 44.dp, bottom = 44.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    Text(tr(page.label), color = dc.header, fontWeight = FontWeight.Bold, fontSize = 24.sp)
                    when (page.key) {
                        "icon" -> LocalAppIcons.current?.let { AppIconGrid(it) }
                        "keys" -> ShortcutsPage()
                        else -> androidx.compose.runtime.CompositionLocalProvider(app.fluxerhooks.ui.LocalHideGroupTitles provides true) {
                            SettingsSection(page.key, core)
                        }
                    }
                }
            }
            // Échap, comme dans Fluxer
            Column(
                Modifier.align(Alignment.TopEnd).padding(top = 40.dp, end = 40.dp).clip(Shapes.md).hand().clickable { ds.settingsOpen = false }.padding(6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.size(40.dp).clip(CircleShape).border(2.dp, dc.interactive, CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Ic.Close, tr("Fermer"), tint = dc.interactive, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.height(4.dp))
                Text(tr("ÉCHAP"), color = dc.muted, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

/** Paramètres › Raccourcis clavier. */
@Composable
private fun ShortcutsPage() {
    val dc = Dc.c
    val rows = listOf(
        "Palette de commandes" to "Ctrl K",
        "Envoyer" to "Ctrl ↵",
        "Annuler" to "Ctrl Z",
        "Rétablir" to "Ctrl Maj Z",
        "Nouveau message" to "Ctrl N",
        "Ajouter un embed au message ouvert" to "Ctrl E",
        "Dupliquer le message ouvert" to "Ctrl D",
        "Monter le message ouvert" to "Alt ↑",
        "Descendre le message ouvert" to "Alt ↓",
        "Sauvegarder le brouillon" to "Ctrl S",
        "Afficher ou masquer l'aperçu" to "Ctrl P",
        "Paramètres" to "Ctrl ,",
        "Fermer une fenêtre ou les paramètres" to "Échap",
    )
    Hint("Valables partout dans la fenêtre, même quand un champ est sélectionné. Un clic droit sur un message du plan ouvre ses actions.")
    Column(Modifier.fillMaxWidth().clip(Shapes.md).background(dc.bgSecondary).border(app.fluxerhooks.ui.theme.BorderWidth, dc.divider, Shapes.md)) {
        rows.forEachIndexed { i, (action, keys) ->
            if (i > 0) HorizontalDivider(color = dc.divider)
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(tr(action), color = dc.text, fontSize = 15.sp, modifier = Modifier.weight(1f))
                Kbd(keys)
            }
        }
    }
}
