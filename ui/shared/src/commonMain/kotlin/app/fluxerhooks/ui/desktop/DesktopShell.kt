@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package app.fluxerhooks.ui.desktop

import app.fluxerhooks.ui.hand

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.fluxerhooks.ui.ActiveField
import app.fluxerhooks.ui.Avatar
import app.fluxerhooks.ui.CoreApi
import app.fluxerhooks.ui.DButton
import app.fluxerhooks.ui.DDialog
import app.fluxerhooks.ui.DField
import app.fluxerhooks.ui.DMenu
import app.fluxerhooks.ui.DMenuItem
import app.fluxerhooks.ui.DesktopKeys
import app.fluxerhooks.ui.EditorDialog
import app.fluxerhooks.ui.EditorOverlays
import app.fluxerhooks.ui.BtnKind
import app.fluxerhooks.ui.ConfirmDialog
import app.fluxerhooks.ui.Hint
import app.fluxerhooks.ui.Ic
import app.fluxerhooks.ui.LocalBottomInset
import app.fluxerhooks.ui.LocalDialogs
import app.fluxerhooks.ui.LocalGuild
import app.fluxerhooks.ui.LocalRichActions
import app.fluxerhooks.ui.LocalToast
import app.fluxerhooks.ui.RichActions
import app.fluxerhooks.ui.editor.EditorModel
import app.fluxerhooks.ui.profile.ProfileModel
import app.fluxerhooks.ui.settings.LocalAppIcons
import app.fluxerhooks.ui.theme.BorderWidth
import app.fluxerhooks.ui.theme.Dc
import app.fluxerhooks.ui.theme.Shapes
import app.fluxerhooks.ui.theme.snowCap
import app.fluxerhooks.ui.tr
import app.fluxerhooks.ui.updates.UpdateModel
import kotlinx.coroutines.delay

/*
 * Interface de bureau (Linux), validée sur la maquette design/bureau : barre du haut, barre de
 * navigation à gauche (comme les serveurs de Fluxer), écrans en panneaux, barre d'état, paramètres
 * plein écran, palette de commandes et raccourcis clavier. Android garde l'interface du téléphone.
 */

/** Écrans de la barre de gauche. */
internal enum class DeskScreen(val label: String) {
    EDITOR("Éditeur"), LIBRARY("Bibliothèque"), AUTOMATIONS("Automatisations"), BOT("Bot et serveurs"), ACCOUNTS("Comptes");

    val icon: ImageVector
        get() = when (this) {
            EDITOR -> Ic.Editor
            LIBRARY -> Ic.Library
            AUTOMATIONS -> Ic.Automations
            BOT -> Ic.Bot
            ACCOUNTS -> Ic.Account
        }
}

/** Ce qui est ouvert dans le panneau central de l'éditeur. */
internal sealed interface DeskSelection {
    data object Destinations : DeskSelection
    data class Message(val id: String) : DeskSelection
}

/** État de la fenêtre de bureau (écran, sélection, fenêtres ouvertes). */
internal class DesktopState {
    var screen by mutableStateOf(DeskScreen.EDITOR)
    var settingsOpen by mutableStateOf(false)
    var settingsPage by mutableStateOf("theme")
    var paletteOpen by mutableStateOf(false)
    /** Aperçu affiché quand la fenêtre est étroite (il l'est toujours en grand). */
    var previewPeek by mutableStateOf(false)
    var previewHidden by mutableStateOf(false)
    var selection by mutableStateOf<DeskSelection?>(null)
    var dialog by mutableStateOf<EditorDialog?>(null)
    var richSheet by mutableStateOf<Pair<String, ActiveField>?>(null)
    var savingBackup by mutableStateOf(false)
    var confirmReset by mutableStateOf(false)
    /** Largeur de l'aperçu (poignée entre l'éditeur et l'aperçu). */
    var previewWidth by mutableStateOf(DefaultPreviewWidth)
    /** Aperçu en mode Téléphone : le panneau prend la largeur d'un smartphone. */
    var previewPhone by mutableStateOf(false)
    /** L'aperçu tient à côté de l'éditeur (sinon il s'ouvre par-dessus, à la demande). */
    var previewInline by mutableStateOf(true)
    /** Panneaux de gauche épinglés (« outline », « library », « bot ») ; sinon ils s'ouvrent au survol. */
    val pinned = mutableStateMapOf("outline" to true, "library" to true, "bot" to true)
    /** Problème à montrer dans l'éditeur (barre d'état, palette). */
    var pendingIssue by mutableStateOf<String?>(null)
    /** Un menu est ouvert depuis le plan : le panneau survolé reste affiché. */
    var outlineMenuOpen by mutableStateOf(false)
    /** Enregistre la disposition (posé par la fenêtre). */
    var persist: () -> Unit = {}

    /** Disposition propre à cet appareil (jamais synchronisée). */
    fun load(core: CoreApi) {
        val o = runCatching { core.get(LAYOUT_KEY)?.let { app.fluxerhooks.ui.Lenient.parseToJsonElement(it) as kotlinx.serialization.json.JsonObject } }.getOrNull() ?: return
        (o["previewWidth"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toFloatOrNull()?.let { previewWidth = it.dp }
        (o["previewPhone"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toBooleanStrictOrNull()?.let { previewPhone = it }
        (o["pinned"] as? kotlinx.serialization.json.JsonObject)?.forEach { (k, v) ->
            (v as? kotlinx.serialization.json.JsonPrimitive)?.content?.toBooleanStrictOrNull()?.let { pinned[k] = it }
        }
    }

    fun save(core: CoreApi) {
        val json = kotlinx.serialization.json.buildJsonObject {
            put("previewWidth", kotlinx.serialization.json.JsonPrimitive(previewWidth.value))
            put("previewPhone", kotlinx.serialization.json.JsonPrimitive(previewPhone))
            put("pinned", kotlinx.serialization.json.buildJsonObject { for ((k, v) in pinned) put(k, kotlinx.serialization.json.JsonPrimitive(v)) })
        }
        runCatching { core.set(LAYOUT_KEY, json.toString()) }
    }

    fun openSettings(page: String? = null) {
        if (page != null) settingsPage = page
        settingsOpen = true
        paletteOpen = false
    }

    fun go(s: DeskScreen) {
        screen = s
        settingsOpen = false
    }

    /** Message sélectionné (par identifiant, stable quand on réordonne), sinon le premier. */
    fun messageIndex(model: EditorModel): Int {
        val msgs = model.state.messages
        val id = (selection as? DeskSelection.Message)?.id
        return msgs.indexOfFirst { it.id == id }.takeIf { it >= 0 } ?: 0
    }
}

/** Disposition de la fenêtre (largeur de l'aperçu, panneaux épinglés) : propre à l'appareil. */
private const val LAYOUT_KEY = "fluxerhooks:desktop:v1"

/** Largeurs de fenêtre (en dp, après l'échelle de bureau) où le plan se réduit, puis l'aperçu se cache. */
private val CompactOutline = 1250.dp
private val NoPreview = 1100.dp

@Composable
fun DesktopShell(core: CoreApi, model: EditorModel, updates: UpdateModel) {
    DesktopShellContent(core, model, updates, remember { DesktopState() })
}

/** La fenêtre de bureau, avec son état (les tests le choisissent pour dessiner chaque écran). */
@Composable
internal fun DesktopShellContent(core: CoreApi, model: EditorModel, updates: UpdateModel, ds: DesktopState) {
    val dc = Dc.c
    val scope = app.fluxerhooks.ui.rememberSafeScope()
    val profile = remember { ProfileModel(core, scope) }
    app.fluxerhooks.ui.profile.PrefetchProfileImages(profile)
    val toast = LocalToast.current
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(model.notice) {
        model.notice?.let { snackbar.currentSnackbarData?.dismiss(); snackbar.showSnackbar(it.text); model.notice = null }
    }
    LaunchedEffect(Unit) { profile.loadAccount(force = false); profile.loadBot(force = false); profile.refreshBackups() }
    LaunchedEffect(ds) { ds.persist = { ds.save(core) }; ds.load(core) }
    val openDialog = remember { { d: EditorDialog -> ds.dialog = d } }
    val richActions = remember {
        object : RichActions {
            override fun openImport(field: ActiveField) { ds.richSheet = "files" to field }
            override fun openMentions(field: ActiveField) { ds.richSheet = "mentions" to field }
            override fun openEmojis(field: ActiveField) { ds.richSheet = "emojis" to field }
        }
    }
    val commands = desktopCommands(ds, model, updates)
    // Raccourcis de la fenêtre (Main.kt les passe ici, même sans champ sélectionné).
    DisposableEffect(ds, model) {
        DesktopKeys.handler = { e -> handleKey(e, ds, model) }
        onDispose { DesktopKeys.handler = null }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val compact = maxWidth < CompactOutline
        val narrow = maxWidth < NoPreview
        Column(Modifier.fillMaxSize()) {
            TopBar(ds, model, profile, narrow, previewOverlay = !ds.previewInline)
            Row(Modifier.weight(1f).fillMaxWidth()) {
                Rail(ds, updates)
                CompositionLocalProvider(
                    LocalBottomInset provides 0.dp,
                    LocalDialogs provides openDialog,
                    LocalRichActions provides richActions,
                    LocalGuild provides model.guild,
                ) {
                    Box(Modifier.weight(1f).fillMaxHeight().padding(end = 8.dp, bottom = 4.dp)) {
                        when (ds.screen) {
                            DeskScreen.EDITOR -> EditorScreen(core, model, profile, ds, compact = compact, narrow = narrow)
                            DeskScreen.LIBRARY -> LibraryScreen(core, model, profile, ds, compact = compact)
                            DeskScreen.AUTOMATIONS -> AutomationsScreen(core, model)
                            DeskScreen.BOT -> BotScreen(core, profile, ds)
                            DeskScreen.ACCOUNTS -> AccountsScreen(profile)
                        }
                    }
                }
            }
            StatusBar(core, model, profile, updates, ds)
        }
        if (ds.settingsOpen) {
            CompositionLocalProvider(LocalBottomInset provides 0.dp) { DesktopSettings(core, ds) }
        }
        UpdateToast(updates, onNotes = { ds.openSettings("about") }, modifier = Modifier.align(Alignment.BottomEnd).padding(end = 18.dp, bottom = 40.dp))
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = 40.dp)) {
            Snackbar(it, containerColor = dc.solid(dc.bgFloating), contentColor = dc.header, shape = Shapes.md)
        }
    }

    CompositionLocalProvider(LocalBottomInset provides 0.dp, LocalGuild provides model.guild) {
        EditorOverlays(core, model, ds.richSheet, { ds.richSheet = null }, ds.dialog) { ds.dialog = null }
    }
    if (ds.paletteOpen) CommandPalette(commands) { ds.paletteOpen = false }
    updates.whatsNew?.let { app.fluxerhooks.ui.updates.WhatsNewSheet(updates, it) { updates.whatsNew = null } }
    if (ds.savingBackup) {
        var name by remember { mutableStateOf("") }
        DDialog("Sauvegarder le brouillon", { ds.savingBackup = false }, confirmText = "Enregistrer", confirmEnabled = name.isNotBlank(), onConfirm = {
            profile.saveBackup(name.trim())
            toast(tr("Sauvegarde « {0} » enregistrée", "0" to name.trim()))
            ds.savingBackup = false
        }) {
            DField(name, { name = it }, "Nom", placeholder = "Annonce du serveur")
            Hint("Gardée sur cet appareil et sur tes appareils liés ; retrouve-la dans la Bibliothèque.")
        }
    }
    if (ds.confirmReset) {
        ConfirmDialog(
            "Réinitialiser l'éditeur ?", "Tous les messages seront remplacés par un message vide. Annulable avec ↶.",
            confirm = "Réinitialiser", onConfirm = { model.reset() }, onDismiss = { ds.confirmReset = false },
        )
    }
}

/* ── raccourcis clavier ───────────────────────────────────────────────── */

private fun handleKey(e: KeyEvent, ds: DesktopState, model: EditorModel): Boolean {
    if (e.type != KeyEventType.KeyDown) return false
    val ctrl = e.isCtrlPressed || e.isMetaPressed
    val index = ds.messageIndex(model)
    val base = "/messages/$index"
    fun editor(action: () -> Unit): Boolean { ds.go(DeskScreen.EDITOR); action(); return true }
    return when {
        ctrl && e.key == Key.K -> { ds.paletteOpen = !ds.paletteOpen; true }
        ctrl && e.key == Key.Enter -> editor { ds.dialog = EditorDialog.Send }
        ctrl && e.key == Key.Z && !e.isShiftPressed -> { model.undo(); true }
        ctrl && (e.key == Key.Y || (e.key == Key.Z && e.isShiftPressed)) -> { model.redo(); true }
        ctrl && e.key == Key.N -> editor { if (model.state.messages.size < 10) ds.dialog = EditorDialog.AddMessage }
        ctrl && e.key == Key.E -> editor {
            model.state.messages.getOrNull(index)?.takeIf { !it.componentsV2 && it.embeds.size < 10 }?.let { model.insert("$base/embeds", "embed") }
        }
        ctrl && e.key == Key.D -> editor { if (model.state.messages.size < 10) model.duplicate(base) }
        ctrl && e.key == Key.S -> { ds.savingBackup = true; true }
        ctrl && e.key == Key.P -> { if (ds.previewInline) ds.previewHidden = !ds.previewHidden else ds.previewPeek = !ds.previewPeek; true }
        ctrl && e.key == Key.Comma -> { ds.openSettings(); true }
        e.isAltPressed && e.key == Key.DirectionUp && ds.screen == DeskScreen.EDITOR -> {
            if (index > 0) model.move("/messages", index, index - 1); true
        }
        e.isAltPressed && e.key == Key.DirectionDown && ds.screen == DeskScreen.EDITOR -> {
            if (index < model.state.messages.size - 1) model.move("/messages", index, index + 1); true
        }
        e.key == Key.Escape && ds.paletteOpen -> { ds.paletteOpen = false; true }
        e.key == Key.Escape && ds.settingsOpen && ds.dialog == null -> { ds.settingsOpen = false; true }
        else -> false
    }
}

/* ── barre du haut ────────────────────────────────────────────────────── */

@Composable
private fun TopBar(ds: DesktopState, model: EditorModel, profile: ProfileModel, narrow: Boolean, previewOverlay: Boolean) {
    val dc = Dc.c
    Row(
        Modifier.fillMaxWidth().height(56.dp).padding(start = 18.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        AppIconImage(26.dp)
        Text("FluxerHooks", color = dc.header, fontWeight = FontWeight.Bold, fontSize = 17.sp, maxLines = 1)
        Text("/", color = dc.muted, fontSize = 16.sp)
        Text(tr(if (ds.screen == DeskScreen.EDITOR) "Brouillon" else ds.screen.label), color = dc.header, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, maxLines = 1)
        if (ds.screen == DeskScreen.EDITOR && !narrow) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Ic.Synced, null, tint = dc.muted, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(tr("Enregistré"), color = dc.muted, fontSize = 13.sp, maxLines = 1)
            }
        }
        Spacer(Modifier.weight(1f))
        SearchBox(if (narrow) 220.dp else 460.dp) { ds.paletteOpen = true }
        Spacer(Modifier.weight(1f))
        if (ds.screen == DeskScreen.EDITOR) {
            if (previewOverlay) TopIcon(Ic.Preview, if (ds.previewPeek) "Masquer l'aperçu · Ctrl P" else "Aperçu · Ctrl P", selected = ds.previewPeek) { ds.previewPeek = !ds.previewPeek }
            else TopIcon(Ic.Preview, if (ds.previewHidden) "Aperçu · Ctrl P" else "Masquer l'aperçu · Ctrl P", selected = !ds.previewHidden) { ds.previewHidden = !ds.previewHidden }
            TopIcon(Ic.Undo, "Annuler · Ctrl Z", enabled = model.canUndo) { model.undo() }
            TopIcon(Ic.Redo, "Rétablir · Ctrl Maj Z", enabled = model.canRedo) { model.redo() }
            TopIcon(Ic.History, "Historique d'édition") { ds.dialog = EditorDialog.History }
            TopIcon(Ic.About, "Guides") { ds.dialog = EditorDialog.Guides }
            Box(Modifier.padding(horizontal = 4.dp).size(1.dp, 24.dp).background(dc.divider))
        }
        AccountChip(profile, narrow) { ds.go(DeskScreen.ACCOUNTS) }
        SendButton(ds, model)
    }
}

/** Icône de l'app en place (Paramètres › Icône de l'app). */
@Composable
internal fun AppIconImage(size: Dp) {
    val icons = LocalAppIcons.current
    val bitmap = icons?.current?.let { icons.image(it) }
    if (bitmap != null) Image(bitmap, null, Modifier.size(size))
    else Box(Modifier.size(size).clip(RoundedCornerShape(size * 0.28f)).background(Dc.c.brand))
}

@Composable
private fun SearchBox(width: Dp, onClick: () -> Unit) {
    val dc = Dc.c
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    Row(
        Modifier.width(width).height(36.dp).clip(Shapes.lg).background(dc.bgSecondary)
            .border(BorderWidth, if (hovered) dc.brandBorder else dc.border, Shapes.lg)
            .hoverable(hover).hand().clickable(onClick = onClick).padding(start = 12.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Ic.Search, null, tint = dc.muted, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(tr("Rechercher ou lancer une commande…"), color = dc.muted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Kbd("Ctrl K")
    }
}

/** Touche(s) de clavier, comme dans la maquette (« Ctrl K »). */
@Composable
internal fun Kbd(keys: String, onBrand: Boolean = false) {
    val dc = Dc.c
    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        for (k in keys.split(' ')) {
            Text(
                tr(k), color = if (onBrand) Color.White else dc.interactive, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                modifier = Modifier.clip(RoundedCornerShape(5.dp)).background(if (onBrand) Color.White.copy(alpha = 0.18f) else dc.bgTertiary)
                    .border(BorderWidth, if (onBrand) Color.White.copy(alpha = 0.25f) else dc.border, RoundedCornerShape(5.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
    }
}

/** Infobulle de bureau, au survol. */
@Composable
internal fun Tip(text: String, content: @Composable () -> Unit) {
    val dc = Dc.c
    @Suppress("DEPRECATION")
    TooltipBox(
        positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip = {
            PlainTooltip(containerColor = dc.solid(dc.bgFloating), contentColor = dc.header, shape = Shapes.md) {
                Text(tr(text), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        },
        state = rememberTooltipState(),
    ) { content() }
}

@Composable
internal fun TopIcon(icon: ImageVector, tip: String, enabled: Boolean = true, selected: Boolean = false, size: Dp = 36.dp, onClick: () -> Unit) {
    val dc = Dc.c
    Tip(tip) {
        Box(
            Modifier.size(size).clip(Shapes.md).background(if (selected) dc.selected else Color.Transparent)
                .hand(enabled).clickable(enabled = enabled, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, tr(tip), tint = if (!enabled) dc.interactive.copy(alpha = 0.35f) else if (selected) dc.header else dc.interactive, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun AccountChip(profile: ProfileModel, narrow: Boolean, onClick: () -> Unit) {
    val dc = Dc.c
    val account = profile.account
    Tip(if (account != null) "Comptes Fluxer" else "Se connecter à Fluxer") {
        Row(
            Modifier.height(36.dp).clip(CircleShape).background(dc.bgSecondary).border(BorderWidth, dc.border, CircleShape)
                .hand().clickable(onClick = onClick).padding(start = 3.dp, end = if (narrow) 3.dp else 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (account != null) Avatar(account.avatarUrl, 30.dp)
            else Box(Modifier.size(30.dp).clip(CircleShape).background(dc.bgTertiary), contentAlignment = Alignment.Center) {
                Icon(Ic.Account, null, tint = dc.interactive, modifier = Modifier.size(18.dp))
            }
            if (!narrow) {
                Spacer(Modifier.width(8.dp))
                Text(account?.name ?: tr("Se connecter"), color = dc.header, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1)
            }
        }
    }
}

/** Bouton « Envoyer » et son menu (envoyer à…, envoyer le message ouvert, sauvegarder). */
@Composable
private fun SendButton(ds: DesktopState, model: EditorModel) {
    val dc = Dc.c
    var menu by remember { mutableStateOf(false) }
    Box {
        Row(Modifier.height(38.dp).clip(Shapes.lg).background(dc.brand), verticalAlignment = Alignment.CenterVertically) {
            Tip("Envoyer · Ctrl Entrée") {
                Row(
                    Modifier.fillMaxHeight().hand(model.busy == null).clickable(enabled = model.busy == null) { ds.go(DeskScreen.EDITOR); ds.dialog = EditorDialog.Send }.padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Ic.Send, null, tint = dc.brandText, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(tr("Envoyer"), color = dc.brandText, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                }
            }
            Box(Modifier.size(1.dp, 22.dp).background(Color.White.copy(alpha = 0.25f)))
            Box(Modifier.fillMaxHeight().hand().clickable { menu = true }.padding(horizontal = 9.dp), contentAlignment = Alignment.Center) {
                Icon(Ic.Expand, tr("Plus d'options d'envoi"), tint = dc.brandText, modifier = Modifier.size(18.dp))
            }
        }
        DMenu(menu, { menu = false }) {
            DMenuItem("Envoyer…", Ic.Send, { menu = false; ds.go(DeskScreen.EDITOR); ds.dialog = EditorDialog.Send })
            val i = ds.messageIndex(model)
            model.state.messages.getOrNull(i)?.let { m ->
                DMenuItem(tr("Envoyer « {0} » seul", "0" to model.messageLabel(i)), Ic.Message, { menu = false; model.send(m.id) }, enabled = model.busy == null)
            }
            DMenuItem("Sauvegarder le brouillon", Ic.Save, { menu = false; ds.savingBackup = true })
        }
    }
}

/* ── barre de navigation ──────────────────────────────────────────────── */

@Composable
private fun Rail(ds: DesktopState, updates: UpdateModel) {
    Column(
        Modifier.width(76.dp).fillMaxHeight().padding(top = 4.dp, bottom = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (s in DeskScreen.entries) {
            RailItem(s.icon, s.label, selected = !ds.settingsOpen && ds.screen == s) { ds.go(s) }
        }
        Spacer(Modifier.weight(1f))
        RailItem(Ic.Sparkle, "Nouveautés", dot = updates.update != null) { updates.showWhatsNew() }
        RailItem(Ic.Settings, "Paramètres · Ctrl ,", selected = ds.settingsOpen) { ds.openSettings() }
    }
}

@Composable
private fun RailItem(icon: ImageVector, label: String, selected: Boolean = false, dot: Boolean = false, onClick: () -> Unit) {
    val dc = Dc.c
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    val radius by animateDpAsState(if (selected || hovered) 15.dp else 24.dp, label = "rail")
    val bg by animateColorAsState(if (selected) dc.brand else if (hovered) dc.bgSecondaryAlt else dc.bgSecondary, label = "railBg")
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        // pastille de l'écran ouvert, comme les serveurs de Fluxer
        if (selected || hovered) {
            Box(
                Modifier.align(Alignment.CenterStart).size(4.dp, if (selected) 30.dp else 12.dp)
                    .clip(RoundedCornerShape(topEnd = 4.dp, bottomEnd = 4.dp)).background(dc.header),
            )
        }
        Tip(label) {
            Box(
                Modifier.size(48.dp).clip(RoundedCornerShape(radius)).background(bg).hoverable(hover).hand().clickable(onClick = onClick),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, tr(label), tint = if (selected) dc.brandText else if (hovered) dc.header else dc.interactive, modifier = Modifier.size(24.dp))
            }
        }
        if (dot) {
            Box(
                Modifier.align(Alignment.Center).offset(x = 18.dp, y = (-18).dp).size(14.dp).clip(CircleShape)
                    .background(dc.bgPrimary).padding(3.dp).clip(CircleShape).background(dc.danger),
            )
        }
    }
}

/* ── barre d'état ─────────────────────────────────────────────────────── */

@Composable
private fun StatusBar(core: CoreApi, model: EditorModel, profile: ProfileModel, updates: UpdateModel, ds: DesktopState) {
    val dc = Dc.c
    LaunchedEffect(Unit) { while (true) { profile.refreshBotState(); delay(3000) } }
    val devices by produceState(0) { while (true) { value = runCatching { core.linkedDevices().size }.getOrDefault(0); delay(15_000) } }
    val messages = model.state.messages
    val embeds = messages.sumOf { it.embeds.size }
    val errors = model.errorCount
    val warnings = model.warningCount
    Row(
        Modifier.fillMaxWidth().height(28.dp).padding(start = 84.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        val state = profile.botState?.status
        val (botColor, botText) = when {
            !profile.hasBot -> dc.interactive.copy(alpha = 0.5f) to tr("Aucun bot")
            state == "online" -> dc.positive to tr("Bot en ligne")
            state == "connecting" || state == "reconnecting" -> dc.warning to tr("Bot : connexion…")
            state == "error" -> dc.danger to tr("Bot : erreur")
            else -> dc.interactive.copy(alpha = 0.5f) to tr("Bot hors ligne")
        }
        StatusItem(onClick = { ds.go(DeskScreen.BOT) }) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(botColor))
            Text(botText, color = dc.muted, fontSize = 12.5.sp)
        }
        StatusItem(onClick = { ds.openSettings("devices") }) {
            Icon(Ic.Synced, null, tint = dc.muted, modifier = Modifier.size(15.dp))
            Text(
                if (devices == 0) tr("Aucun appareil lié") else tr(if (devices > 1) "Lié à {0} appareils" else "Lié à {0} appareil", "0" to devices),
                color = dc.muted, fontSize = 12.5.sp,
            )
        }
        Spacer(Modifier.weight(1f))
        Text(
            tr(if (messages.size > 1) "{0} messages" else "{0} message", "0" to messages.size) + " · " + tr(if (embeds > 1) "{0} embeds" else "{0} embed", "0" to embeds),
            color = dc.muted, fontSize = 12.5.sp,
        )
        if (errors + warnings > 0) {
            StatusItem(onClick = {
                ds.go(DeskScreen.EDITOR)
                ds.pendingIssue = model.issues.values.flatten().minByOrNull { if (it.severity == app.fluxerhooks.ui.Severity.ERROR) 0 else 1 }?.path
            }) {
                Icon(if (errors > 0) Ic.Error else Ic.Warning, null, tint = if (errors > 0) dc.danger else dc.warning, modifier = Modifier.size(15.dp))
                Text(
                    tr(if (errors + warnings > 1) "{0} à corriger" else "{0} à corriger", "0" to (errors + warnings)),
                    color = if (errors > 0) dc.danger else dc.warning, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold,
                )
            }
        }
        StatusItem(onClick = { ds.openSettings("about") }) {
            Text(updates.currentVersion, color = dc.muted, fontSize = 12.5.sp)
        }
    }
}

@Composable
private fun StatusItem(onClick: () -> Unit, content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.clip(Shapes.sm).hand().clickable(onClick = onClick).padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        content = content,
    )
}

/* ── notification de mise à jour ──────────────────────────────────────── */

@Composable
private fun UpdateToast(updates: UpdateModel, onNotes: () -> Unit, modifier: Modifier) {
    val dc = Dc.c
    val banner = updates.banner as? UpdateModel.Banner.Available ?: return
    val info = banner.info
    Row(
        modifier.width(420.dp).shadow(18.dp, Shapes.xl).clip(Shapes.xl).background(dc.solid(dc.bgFloating))
            .border(BorderWidth, dc.border, Shapes.xl).padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(40.dp).clip(Shapes.lg).background(dc.brand.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
            Icon(Ic.Sparkle, null, tint = dc.brandBorder, modifier = Modifier.size(22.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(tr("FluxerHooks {0} est disponible", "0" to info.version), color = dc.header, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            if (info.title.isNotBlank()) Text(info.title, color = dc.muted, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            updates.downloadProgress?.let { p ->
                LinearProgressIndicator(
                    progress = { if (p < 0f) 0f else p }, color = dc.brand, trackColor = dc.bgTertiary,
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp).height(5.dp).clip(CircleShape),
                )
            }
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (info.assetUrl != null) {
                    DButton(
                        if (updates.downloaded != null) "Installer" else "Mettre à jour",
                        { if (updates.downloaded != null) updates.installUpdate() else updates.downloadUpdate() },
                        icon = Ic.Relaunch, small = true, loading = updates.downloadProgress != null || updates.installing,
                    )
                }
                DButton("Notes", onNotes, kind = BtnKind.SECONDARY, small = true)
                DButton("Plus tard", { updates.dismissBanner() }, kind = BtnKind.SECONDARY, small = true)
            }
        }
    }
}

/* ── palette de commandes ─────────────────────────────────────────────── */

internal data class Command(val label: String, val icon: ImageVector, val group: String, val keys: String? = null, val run: () -> Unit)

@Composable
private fun desktopCommands(ds: DesktopState, model: EditorModel, updates: UpdateModel): List<Command> {
    val i = ds.messageIndex(model)
    val label = model.messageLabel(i)
    val base = "/messages/$i"
    fun ed(a: () -> Unit): () -> Unit = { ds.go(DeskScreen.EDITOR); a() }
    val actions = "Actions"
    val goTo = "Aller à"
    return listOf(
        Command(tr("Envoyer…"), Ic.Send, actions, "Ctrl ↵", ed { ds.dialog = EditorDialog.Send }),
        Command(tr("Ajouter un message"), Ic.Add, actions, "Ctrl N", ed { ds.dialog = EditorDialog.AddMessage }),
        Command(tr("Ajouter un embed à « {0} »", "0" to label), Ic.Components, actions, "Ctrl E", ed { model.insert("$base/embeds", "embed") }),
        Command(tr("Dupliquer « {0} »", "0" to label), Ic.Duplicate, actions, "Ctrl D", ed { model.duplicate(base) }),
        Command(tr("Sauvegarder le brouillon"), Ic.Save, actions, "Ctrl S") { ds.savingBackup = true },
        Command(tr("Modèles"), Ic.Templates, actions, null, ed { ds.dialog = EditorDialog.Templates }),
        Command(tr("Importer du JSON ou un lien"), Ic.Import, actions, null, ed { ds.dialog = EditorDialog.Import() }),
        Command(tr("Exporter"), Ic.Export, actions, null, ed { ds.dialog = EditorDialog.Export }),
        Command(tr("Historique d'édition"), Ic.History, actions, null, ed { ds.dialog = EditorDialog.History }),
        Command(tr("Guides"), Ic.About, actions, null, ed { ds.dialog = EditorDialog.Guides }),
        Command(tr("Annuler"), Ic.Undo, actions, "Ctrl Z") { model.undo() },
        Command(tr("Rétablir"), Ic.Redo, actions, "Ctrl Maj Z") { model.redo() },
        Command(tr("Afficher ou masquer l'aperçu"), Ic.Preview, actions, "Ctrl P") { if (ds.previewInline) ds.previewHidden = !ds.previewHidden else ds.previewPeek = !ds.previewPeek },
        Command(
            tr(if (ds.pinned["outline"] != false) "Masquer le panneau Document (il s'affiche au survol)" else "Garder le panneau Document affiché"),
            Ic.Sidebar, actions,
        ) { ds.pinned["outline"] = ds.pinned["outline"] == false; ds.persist() },
        Command(tr("Réinitialiser l'éditeur"), Ic.Reset, actions, null, ed { ds.confirmReset = true }),
        Command(tr("Éditeur"), Ic.Editor, goTo) { ds.go(DeskScreen.EDITOR) },
        Command(tr("Destinations et profil"), Ic.Webhook, goTo) { ds.go(DeskScreen.EDITOR); ds.selection = DeskSelection.Destinations },
        Command(tr("Bibliothèque"), Ic.Library, goTo) { ds.go(DeskScreen.LIBRARY) },
        Command(tr("Automatisations"), Ic.Automations, goTo) { ds.go(DeskScreen.AUTOMATIONS) },
        Command(tr("Bot et serveurs"), Ic.Bot, goTo) { ds.go(DeskScreen.BOT) },
        Command(tr("Comptes"), Ic.Account, goTo) { ds.go(DeskScreen.ACCOUNTS) },
        Command(tr("Nouveautés"), Ic.Sparkle, goTo) { updates.showWhatsNew() },
    ) + SETTINGS_PAGES.map { p -> Command(tr("Paramètres › {0}", "0" to tr(p.label)), p.icon, goTo, if (p.key == "theme") "Ctrl ," else null) { ds.openSettings(p.key) } }
}

/** Recherche sans accents ni majuscules (« parametres » trouve « Paramètres »). */
private fun fold(s: String): String {
    val from = "àâäáãåçéèêëíìîïñóòôöõúùûüýÿœæ"
    val to = "aaaaaaceeeeiiiinooooouuuuyyoa"
    return s.lowercase().map { c -> from.indexOf(c).takeIf { it >= 0 }?.let { to[it] } ?: c }.joinToString("")
}

@Composable
private fun CommandPalette(commands: List<Command>, onDismiss: () -> Unit) {
    val dc = Dc.c
    var query by remember { mutableStateOf("") }
    var selected by remember { mutableIntStateOf(0) }
    val words = fold(query).split(' ').filter { it.isNotBlank() }
    val found = commands.filter { c -> val l = fold(c.label); words.all { it in l } }
    val focus = remember { FocusRequester() }
    fun run(c: Command) { onDismiss(); c.run() }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(
            Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                Modifier.padding(top = 96.dp).width(660.dp).heightIn(max = 560.dp)
                    .shadow(28.dp, Shapes.xl).clip(Shapes.xl).background(dc.solid(dc.bgFloating)).border(BorderWidth, dc.border, Shapes.xl)
                    .clickable(remember { MutableInteractionSource() }, indication = null) {},
            ) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Ic.Search, null, tint = dc.muted, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(12.dp))
                    Box(Modifier.weight(1f)) {
                        if (query.isEmpty()) Text(tr("Une action, un écran, un réglage…"), color = dc.muted, fontSize = 17.sp)
                        BasicTextField(
                            query, { query = it; selected = 0 },
                            singleLine = true,
                            textStyle = TextStyle(color = dc.header, fontSize = 17.sp),
                            cursorBrush = SolidColor(dc.header),
                            modifier = Modifier.fillMaxWidth().focusRequester(focus).onPreviewKeyEvent { e ->
                                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                when (e.key) {
                                    Key.DirectionDown -> { selected = (selected + 1).coerceAtMost((found.size - 1).coerceAtLeast(0)); true }
                                    Key.DirectionUp -> { selected = (selected - 1).coerceAtLeast(0); true }
                                    Key.Enter -> { found.getOrNull(selected)?.let(::run); true }
                                    Key.Escape -> { onDismiss(); true }
                                    else -> false
                                }
                            },
                        )
                    }
                }
                HorizontalDivider(color = dc.divider)
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(vertical = 6.dp)) {
                    if (found.isEmpty()) Text(tr("Rien ne correspond."), color = dc.muted, modifier = Modifier.padding(18.dp))
                    var lastGroup: String? = null
                    found.forEachIndexed { k, c ->
                        if (c.group != lastGroup) {
                            lastGroup = c.group
                            Text(
                                tr(c.group).uppercase(), color = dc.muted, fontSize = 11.5.sp, fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(start = 18.dp, top = 10.dp, bottom = 4.dp),
                            )
                        }
                        val sel = k == selected
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 8.dp).clip(Shapes.md).background(if (sel) dc.selected else Color.Transparent)
                                .hand().clickable { run(c) }.padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(c.icon, null, tint = if (sel) dc.header else dc.interactive, modifier = Modifier.size(19.dp))
                            Spacer(Modifier.width(12.dp))
                            Text(c.label, color = if (sel) dc.header else dc.text, fontSize = 15.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            c.keys?.let { Kbd(it) }
                        }
                    }
                }
                HorizontalDivider(color = dc.divider)
                Row(Modifier.padding(horizontal = 18.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) { Kbd("↑ ↓"); Text(tr("choisir"), color = dc.muted, fontSize = 12.sp) }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) { Kbd("↵"); Text(tr("lancer"), color = dc.muted, fontSize = 12.sp) }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) { Kbd("Échap"); Text(tr("fermer"), color = dc.muted, fontSize = 12.sp) }
                }
            }
        }
        LaunchedEffect(Unit) { delay(50); runCatching { focus.requestFocus() } }
    }
}

/* ── petits contrôles de bureau ───────────────────────────────────────── */

/** Bascule compacte (aperçu : bureau / téléphone, confort / compact). */
@Composable
internal fun <T> MiniSeg(options: List<Triple<T, String, ImageVector?>>, selected: T, onSelect: (T) -> Unit) {
    val dc = Dc.c
    Row(
        Modifier.height(30.dp).clip(Shapes.md).background(dc.bgTertiary.copy(alpha = 0.6f)).border(BorderWidth, dc.border, Shapes.md).padding(2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        for ((value, label, icon) in options) {
            val on = value == selected
            val item = @Composable {
                Box(
                    Modifier.fillMaxHeight().clip(RoundedCornerShape(6.dp)).background(if (on) dc.selected else Color.Transparent)
                        .hand().clickable { onSelect(value) }.padding(horizontal = if (icon != null) 7.dp else 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    if (icon != null) Icon(icon, tr(label), tint = if (on) dc.header else dc.interactive, modifier = Modifier.size(17.dp))
                    else Text(tr(label), color = if (on) dc.header else dc.interactive, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }
            if (icon != null) Tip(label) { item() } else item()
        }
    }
}

/** Étiquette (Standard, V2, Bientôt…), lisible en thème sombre comme en clair. */
@Composable
internal fun DeskTag(text: String, color: Color? = null) {
    val dc = Dc.c
    val fg = color ?: dc.interactive
    Text(
        tr(text), color = fg, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1,
        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(fg.copy(alpha = 0.16f)).padding(horizontal = 7.dp, vertical = 2.dp),
    )
}

/* ── îlots ────────────────────────────────────────────────────────────── */

/**
 * Panneau de la fenêtre : coins arrondis, bord fin, fond de Fluxer. Thème d'hiver : la neige est sur
 * les panneaux (les conteneurs principaux du bureau), pas sur les boîtes qu'ils contiennent.
 */
@Composable
internal fun Modifier.island(background: Color? = null, snowKey: String = "island"): Modifier {
    val dc = Dc.c
    val shape = RoundedCornerShape(14.dp)
    return this.snowCap(shape, key = snowKey).clip(shape).background(background ?: dc.bgSecondary).border(BorderWidth, dc.border, shape)
}

/** En-tête d'un panneau : titre, sous-titre et actions. */
@Composable
internal fun IslandHeader(title: String, subtitle: String? = null, height: Dp = 52.dp, actions: @Composable RowScope.() -> Unit = {}) {
    val dc = Dc.c
    Row(
        Modifier.fillMaxWidth().heightIn(min = height).padding(start = 16.dp, end = 10.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(tr(title), color = dc.header, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) Text(tr(subtitle), color = dc.muted, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        actions()
    }
    HorizontalDivider(color = dc.divider)
}
