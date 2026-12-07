package app.fluxerhooks.ui.legacy

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.fluxerhooks.ui.CoreApi
import app.fluxerhooks.ui.theme.Dc
import app.fluxerhooks.ui.EditorDialog
import app.fluxerhooks.ui.LocalDialogs
import app.fluxerhooks.ui.LocalSettings
import app.fluxerhooks.ui.editor.EditorModel
import app.fluxerhooks.ui.hand
import app.fluxerhooks.ui.profile.ProfileModel
import app.fluxerhooks.ui.settings.SettingsSection
import app.fluxerhooks.ui.tr
import kotlinx.serialization.json.JsonPrimitive

/* ── Apparence : interface actuelle ou ancienne ──────────────────────────── */

/** Changement d'interface depuis les paramètres : la nouvelle interface rouvre ses paramètres. */
object InterfaceSwitch {
    var reopenSettings = false

    /** Vrai une seule fois après un changement d'interface. */
    fun consume(): Boolean = reopenSettings.also { reopenSettings = false }
}

/**
 * Choix de l'interface du téléphone (Paramètres › Apparence), dans les deux interfaces : l'actuelle,
 * ou l'ancienne (FluxerHooks-Mobile beta-0.0.17) avec les nouveautés depuis.
 */
@Composable
fun InterfaceStyleChoice() {
    val s = LocalSettings.current ?: return
    val current = s.str(UI_STYLE_SETTING, "new")
    val dc = Dc.c
    val legacy = LocalLegacy.current
    Column(Modifier.fillMaxWidth().padding(if (legacy != null) 0.dp else 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            for ((id, label) in listOf("new" to "Nouvelle", "legacy" to "Ancienne (Legacy)")) {
                val selected = current == id
                val accent = legacy?.accent ?: dc.brand
                val shape = RoundedCornerShape(legacy?.radiusSm ?: 8.dp)
                Column(
                    Modifier.weight(1f).clip(shape).border(2.dp, if (selected) accent else legacy?.border ?: dc.divider, shape)
                        .hand().clickable {
                            // l'autre interface s'ouvre sur ses paramètres : on n'en sort que par « retour »
                            if (!selected) {
                                InterfaceSwitch.reopenSettings = true
                                s.patch(UI_STYLE_SETTING to JsonPrimitive(id))
                                // réglage non enregistré : l'interface ne change pas, rien à rouvrir
                                if (s.str(UI_STYLE_SETTING, "new") != id) InterfaceSwitch.reopenSettings = false
                            }
                        },
                ) {
                    InterfaceThumb(id)
                    Row(
                        Modifier.fillMaxWidth().background(legacy?.surface ?: dc.bgSecondary).padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        LIcon(if (selected) "radio-button-on" else "radio-button-off", 16.dp, if (selected) accent else legacy?.textFaint ?: dc.muted)
                        Text(tr(label), color = legacy?.text ?: dc.header, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        Text(
            tr(
                if (current == "legacy") "Ancienne interface de FluxerHooks (avant le passage à Rust), avec les nouveautés depuis. Tes messages, réglages et comptes restent les mêmes."
                else "L'interface actuelle, aux couleurs de Fluxer. L'ancienne reprend celle de FluxerHooks avant le passage à Rust, avec les nouveautés depuis.",
            ),
            color = legacy?.textMuted ?: dc.muted, fontSize = if (legacy != null) 12.sp else 13.sp, lineHeight = 17.sp,
        )
    }
}

/** Miniature d'une interface : sa barre, ses boîtes et son bouton. */
@Composable
private fun InterfaceThumb(id: String) {
    if (id == "legacy") {
        val p = LEGACY_PALETTES.getValue("dark")
        val accent = Color(0xFF4641D9)
        Column(Modifier.fillMaxWidth().height(86.dp).background(p.bg)) {
            Row(Modifier.fillMaxWidth().height(16.dp).background(p.bgAlt).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(9.dp).clip(RoundedCornerShape(3.dp)).background(p.surface2))
                Spacer(Modifier.width(5.dp))
                Box(Modifier.width(28.dp).height(5.dp).clip(CircleShape).background(p.text.copy(alpha = 0.7f)))
                Spacer(Modifier.weight(1f))
                Box(Modifier.size(9.dp).clip(RoundedCornerShape(3.dp)).background(accent))
            }
            Column(Modifier.padding(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                repeat(2) { Box(Modifier.fillMaxWidth().height(14.dp).clip(RoundedCornerShape(4.dp)).background(p.surface)) }
                Row {
                    Box(Modifier.width(30.dp).height(12.dp).clip(CircleShape).background(p.surface))
                    Spacer(Modifier.weight(1f))
                    Box(Modifier.size(14.dp).clip(CircleShape).background(accent))
                }
            }
        }
    } else {
        val c = app.fluxerhooks.ui.theme.fluxerDark()
        Column(Modifier.fillMaxWidth().height(86.dp).background(c.bgPrimary).padding(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Box(Modifier.width(36.dp).height(6.dp).clip(CircleShape).background(c.header.copy(alpha = 0.8f)))
            repeat(2) { Box(Modifier.fillMaxWidth().height(14.dp).clip(RoundedCornerShape(3.dp)).background(c.bgSecondary).border(0.5.dp, c.divider, RoundedCornerShape(3.dp))) }
            Spacer(Modifier.weight(1f))
            Box(Modifier.align(Alignment.CenterHorizontally).width(48.dp).height(12.dp).clip(CircleShape).background(c.bgFloating).border(0.5.dp, c.divider, CircleShape))
        }
    }
}

/* ── pages plein écran (Sheet fullscreen) ────────────────────────────────── */

/** Page plein écran de l'ancienne app : flèche de retour, titre, contenu qui défile. */
@Composable
fun LegacyPage(
    title: String,
    onClose: () -> Unit,
    headerRight: @Composable RowScope.() -> Unit = {},
    content: LazyListScope.() -> Unit,
) {
    val t = lt
    LegacyPageFrame(title, onClose, headerRight) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                Modifier.widthIn(max = 900.dp).fillMaxWidth().fillMaxHeight(),
                contentPadding = PaddingValues(16.dp, 16.dp, 16.dp, 24.dp),
                verticalArrangement = Arrangement.spacedBy(t.gap),
                content = content,
            )
        }
    }
}

/** Cadre d'une page plein écran : barre avec flèche de retour et titre, puis le contenu. */
@Composable
fun LegacyPageFrame(title: String, onClose: () -> Unit, headerRight: @Composable RowScope.() -> Unit = {}, subtitle: String? = null, content: @Composable () -> Unit) {
    val t = lt
    val css = app.fluxerhooks.ui.theme.LocalStyleRules.current
    Column(Modifier.fillMaxSize().background(css.color("sheet") ?: t.palette.bg)) {
        Column(Modifier.fillMaxWidth().background(css.color("header") ?: t.palette.bgAlt)) {
            Row(
                Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, top = 6.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    Modifier.size(40.dp).clip(RoundedCornerShape(14.dp)).background(t.surface2).hand().clickable(onClick = onClose),
                    contentAlignment = Alignment.Center,
                ) { LIcon("arrow-left", 22.dp, t.text, mci = true) }
                Column(Modifier.weight(1f)) {
                    if (title.isNotEmpty()) Text(tr(title), color = t.text, fontSize = 18.sp, fontWeight = FontWeight.Black, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (subtitle != null) Text(subtitle, color = t.textMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                headerRight()
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(t.border))
        }
        Box(Modifier.fillMaxWidth().weight(1f)) { content() }
    }
}

/** Page ouverte au-dessus de l'accueil ou de l'éditeur. */
@Composable
internal fun LegacySheetHost(
    sheet: LegacySheet,
    core: CoreApi,
    model: EditorModel,
    profile: ProfileModel,
    onClose: () -> Unit,
    onOpen: (LegacySheet) -> Unit,
    onOpenEditor: () -> Unit,
) {
    val dialogs = LocalDialogs.current
    when (sheet) {
        LegacySheet.SETTINGS -> LegacySettings(core, profile, onClose, onOpen)
        LegacySheet.CSS -> LegacyPage("Couleurs et styles", onClose) { item { app.fluxerhooks.ui.settings.StyleEditor(onDone = onClose) } }
        LegacySheet.JSON -> LegacyPage("JSON", onClose) {
            item {
                LegacyBox("Importer / exporter en JSON", icon = "code-slash-outline") {
                    Text(tr("Compatible Discohook : colle un JSON pour le charger, ou copie celui de ton brouillon."), color = lt.textMuted, fontSize = 13.sp)
                    LegacyButton("Importer du JSON", { dialogs(EditorDialog.Import()) }, Modifier.fillMaxWidth(), iconName = "download-outline")
                    LegacyButton("Exporter le brouillon", { dialogs(EditorDialog.Export) }, Modifier.fillMaxWidth(), iconName = "share-outline")
                    LegacyButton("Modèles", { dialogs(EditorDialog.Templates) }, Modifier.fillMaxWidth(), iconName = "albums-outline")
                }
            }
        }
        LegacySheet.BOT -> LegacyServersPage(core, model, profile, onClose) { onOpen(LegacySheet.ACCOUNT) }
        LegacySheet.ACCOUNT -> LegacyAccountPage(profile, model, onClose, onOpen, onOpenEditor)
        LegacySheet.DATA -> LegacyDataPage(core, profile, model, onClose, onOpenEditor)
        LegacySheet.HISTORY -> LegacyHistoryPage(model, onClose)
    }
}

/* ── paramètres (SettingsSheet.tsx) ──────────────────────────────────────── */

private val THEMES = listOf("dark" to "Sombre", "light" to "Clair", "amoled" to "Noir AMOLED", "fluxer" to "Fluxer Indigo", "midnight" to "Minuit", "system" to "Système")
private val ACCENTS = listOf("#4641D9", "#5865F2", "#7C3AED", "#DB2777", "#E11D48", "#EA580C", "#16A34A", "#0891B2", "#0EA5E9", "#64748B")

private fun pct(v: Float) = "${kotlin.math.round(v * 100).toInt()} %"

@Composable
private fun LegacySettings(core: CoreApi, profile: ProfileModel, onClose: () -> Unit, onOpen: (LegacySheet) -> Unit) {
    val t = lt
    val s = LocalSettings.current ?: return
    fun set(k: String, v: kotlinx.serialization.json.JsonElement) = s.patch(k to v)
    LegacyPage("Paramètres", onClose) {
        item(key = "language") { SettingsSection("language", core) }
        item(key = "appearance") {
            LegacyBox("Apparence", icon = "phone-portrait-outline", subtitle = tr("Interface")) { InterfaceStyleChoice() }
        }
        item(key = "theme") {
            var accentOpen by remember { mutableStateOf(false) }
            LegacyBox("Thème et couleur", icon = "color-palette-outline") {
                for (row in THEMES.chunked(2)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for ((id, label) in row) ThemeCard(id, label, s.str("theme", "dark") == id, Modifier.weight(1f)) { set("theme", JsonPrimitive(id)) }
                    }
                }
                Text(tr("Couleur d’accent"), color = t.textMuted, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(
                        Modifier.size(38.dp).clip(CircleShape).border(2.dp, t.text, CircleShape)
                            .background(Brush.linearGradient(listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta)))
                            .hand().clickable { accentOpen = true },
                        contentAlignment = Alignment.Center,
                    ) { LIcon("add", 20.dp, Color.White) }
                    for (c in ACCENTS) {
                        val on = s.str("accent", "#4641D9").equals(c, ignoreCase = true)
                        Box(
                            Modifier.size(38.dp).clip(CircleShape).background(Color(0xFF000000 or c.removePrefix("#").toLong(16)))
                                .then(if (on) Modifier.border(3.dp, t.text, CircleShape) else Modifier)
                                .hand().clickable { set("accent", JsonPrimitive(c)) },
                        )
                    }
                }
            }
            if (accentOpen) {
                app.fluxerhooks.ui.ColorPickerDialog(
                    s.str("accent", "#4641D9").removePrefix("#").toLongOrNull(16), onDismiss = { accentOpen = false },
                    onPick = { c -> if (c != null) set("accent", JsonPrimitive(app.fluxerhooks.ui.editor.colorToHex(c))); accentOpen = false },
                    allowNone = false,
                )
            }
        }
        item(key = "css") {
            LegacyBox("Styles personnalisés (CSS)", icon = "code-slash-outline") {
                Text(tr("Personnalise chaque partie de l’interface par catégorie : structure, composants, texte, champs et aperçu."), color = t.textMuted, fontSize = 13.sp)
                LegacyButton("Couleurs et styles", { onOpen(LegacySheet.CSS) }, Modifier.fillMaxWidth(), iconName = "color-wand-outline")
            }
        }
        item(key = "zoom") {
            var open by remember { mutableStateOf(true) }
            val zoom = s.num("zoom", 1.0).toFloat()
            LegacyBox("Zoom et interface", icon = "phone-portrait-outline", subtitle = tr("Zoom {0}", "0" to pct(zoom)), open = open, onToggle = { open = !open }) {
                LegacySlider("Zoom de l’interface", zoom, 0.8f..1.4f, 0.05f, { set("zoom", JsonPrimitive(it.toDouble())) }, ::pct, icon = "search-outline")
                LegacySlider("Taille du texte", s.num("fontScale", 1.0).toFloat(), 0.85f..1.3f, 0.05f, { set("fontScale", JsonPrimitive(it.toDouble())) }, ::pct, icon = "text-outline")
                LegacySlider(
                    "Arrondi des conteneurs", s.num("radius", 12.0).toFloat(), 0f..24f, 2f, { set("radius", JsonPrimitive(it.toInt())) },
                    { "${it.toInt()} px" }, icon = "square-outline",
                )
                LegacySegmented(
                    listOf("comfortable" to "Confortable", "compact" to "Compact"), s.str("density", "comfortable"),
                    { set("density", JsonPrimitive(it)) }, icons = listOf("expand-outline", "contract-outline"),
                )
                LegacyToggleRow(
                    "Écran partagé", s.str("splitView", "auto") == "auto", { set("splitView", JsonPrimitive(if (it) "auto" else "off")) },
                    "Éditeur et aperçu côte à côte sur tablette et en paysage", icon = "tablet-landscape-outline",
                )
                LegacyToggleRow("Compteurs de caractères", s.bool("showCounters", true), { set("showCounters", JsonPrimitive(it)) }, icon = "calculator-outline")
            }
        }
        item(key = "wallpaper") { SettingsSection("wallpaper", core) }
        item(key = "preview") { SettingsSection("preview", core) }
        item(key = "sending") {
            var open by remember { mutableStateOf(false) }
            LegacyBox("Envoi", icon = "paper-plane-outline", open = open, onToggle = { open = !open }) {
                LegacyToggleRow("Confirmer avant d’envoyer", s.bool("confirmBeforeSend"), { set("confirmBeforeSend", JsonPrimitive(it)) }, icon = "shield-checkmark-outline")
                LegacyToggleRow("Replier les messages envoyés", s.bool("autoCollapseSent"), { set("autoCollapseSent", JsonPrimitive(it)) }, icon = "contract-outline")
                LegacyToggleRow("Vibrations", s.bool("haptics", true), { set("haptics", JsonPrimitive(it)) }, icon = "pulse-outline")
            }
        }
        item(key = "account") {
            LegacyBox("Compte Fluxer", icon = "person-circle-outline") {
                val user = profile.account
                app.fluxerhooks.ui.SettingsRow(
                    if (profile.hasUser) user?.name?.ifBlank { user.username } ?: tr("Compte connecté") else tr("Compte Fluxer"),
                    icon = app.fluxerhooks.ui.Ic.Account,
                    subtitle = if (profile.hasUser) "Voir mon profil" else "Se connecter pour accéder à ses serveurs",
                    onClick = { onOpen(LegacySheet.ACCOUNT) },
                )
            }
        }
        item(key = "devices") { SettingsSection("devices", core) }
        item(key = "instance") { SettingsSection("instance", core) }
        item(key = "data") {
            LegacyBox("Données", icon = "folder-open-outline") {
                app.fluxerhooks.ui.SettingsRow("Sauvegardes, backups, modèles et automatisations", icon = app.fluxerhooks.ui.Ic.Library, onClick = { onOpen(LegacySheet.DATA) })
                app.fluxerhooks.ui.SettingsRow("Importer / exporter en JSON", icon = app.fluxerhooks.ui.Ic.Json, subtitle = "Compatible Discohook", onClick = { onOpen(LegacySheet.JSON) })
                // sauvegarde complète (export, restauration) : la partie « Données » actuelle, sans son titre
                androidx.compose.runtime.CompositionLocalProvider(app.fluxerhooks.ui.LocalHideGroupTitles provides true) { SettingsSection("data", core) }
            }
        }
        item(key = "about") { SettingsSection("about", core) }
        item(key = "footer") { app.fluxerhooks.ui.updates.AppFooter(full = true) }
    }
}

/** Carte d'un thème : miniature de sa palette et bouton radio. */
@Composable
private fun ThemeCard(id: String, label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val t = lt
    val p = LEGACY_PALETTES[id]
    val shape = RoundedCornerShape(t.radiusSm)
    Column(modifier.clip(shape).border(2.dp, if (selected) t.accent else t.border, shape).hand().clickable(onClick = onClick)) {
        Row(Modifier.fillMaxWidth().height(54.dp)) {
            if (p != null) {
                Box(Modifier.width(18.dp).fillMaxHeight().background(p.bgAlt))
                Column(Modifier.weight(1f).fillMaxHeight().background(p.bg).padding(8.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Box(Modifier.fillMaxWidth(0.7f).height(8.dp).clip(CircleShape).background(p.surface2))
                    Box(Modifier.fillMaxWidth(0.45f).height(8.dp).clip(CircleShape).background(t.accent))
                    Box(Modifier.fillMaxWidth(0.6f).height(8.dp).clip(CircleShape).background(p.surface2))
                }
            } else {
                Box(Modifier.weight(1f).fillMaxHeight().background(LEGACY_PALETTES.getValue("light").bg))
                Box(Modifier.weight(1f).fillMaxHeight().background(LEGACY_PALETTES.getValue("dark").bg))
            }
        }
        Row(
            Modifier.fillMaxWidth().background(t.surface).padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            LIcon(if (selected) "radio-button-on" else "radio-button-off", 16.dp, if (selected) t.accent else t.textFaint)
            Text(tr(label), color = t.text, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
