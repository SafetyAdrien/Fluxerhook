package app.fluxerhooks.ui.desktop

import app.fluxerhooks.ui.hand

import androidx.compose.foundation.background
import app.fluxerhooks.ui.issueAnchor
import app.fluxerhooks.ui.cursor
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.fluxerhooks.ui.Badge
import app.fluxerhooks.ui.CoreApi
import app.fluxerhooks.ui.DButton
import app.fluxerhooks.ui.DMenu
import app.fluxerhooks.ui.DMenuItem
import app.fluxerhooks.ui.EditorDialog
import app.fluxerhooks.ui.Ic
import app.fluxerhooks.ui.LocalIssues
import app.fluxerhooks.ui.LocalSettings
import app.fluxerhooks.ui.Segmented
import app.fluxerhooks.ui.Severity
import app.fluxerhooks.ui.ConfirmDialog
import app.fluxerhooks.ui.editor.ConnectionsContent
import app.fluxerhooks.ui.editor.DraftMessage
import app.fluxerhooks.ui.editor.EditorModel
import app.fluxerhooks.ui.editor.MessageForm
import app.fluxerhooks.ui.editor.boxKeysFor
import app.fluxerhooks.ui.editor.componentObjects
import app.fluxerhooks.ui.editor.describePath
import app.fluxerhooks.ui.editor.editablePath
import app.fluxerhooks.ui.editor.focusPath
import app.fluxerhooks.ui.editor.isSendableUrl
import app.fluxerhooks.ui.editor.messageSubtitle
import app.fluxerhooks.ui.editor.targetName
import app.fluxerhooks.ui.openBoxes
import app.fluxerhooks.ui.preview.MessageDisplay
import app.fluxerhooks.ui.preview.PreviewPane
import app.fluxerhooks.ui.previewProfile
import app.fluxerhooks.ui.profile.ProfileModel
import app.fluxerhooks.ui.theme.Dc
import app.fluxerhooks.ui.theme.Shapes
import app.fluxerhooks.ui.theme.chat
import app.fluxerhooks.ui.tr
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive

/*
 * Éditeur de bureau : plan du document à gauche, message choisi au centre, aperçu en direct à
 * droite. Les formulaires sont ceux du téléphone (MessageForm, ConnectionsContent).
 */

@Composable
internal fun EditorScreen(core: CoreApi, model: EditorModel, profile: ProfileModel, ds: DesktopState, compact: Boolean, narrow: Boolean) {
    val s = model.state
    // Salons du serveur des webhooks : forums (titre du post, tags) et noms des salons.
    LaunchedEffect(s.targets.map { it.url }) {
        model.ensureTargetInfo()
        if (s.targets.any { isSendableUrl(it.url) }) model.loadGuild()
    }
    // sélection d'un message qui n'existe plus (supprimé, annulé) : le premier
    LaunchedEffect(s.messages.map { it.id }) {
        val sel = ds.selection
        if (sel is DeskSelection.Message && s.messages.none { it.id == sel.id }) ds.selection = DeskSelection.Message(s.messages.first().id)
    }
    val scope = rememberCoroutineScope()
    val hasProfile = model.webhookTargets.isNotEmpty()
    /** Ouvre le message et les boîtes du chemin, puis met le curseur dans le champ. */
    val goTo: (String) -> Unit = { raw ->
        // message Components V2 : pas de champ « Contenu », on va droit au message
        val whole = Regex("^/messages/(\\d+)$").find(raw)?.groupValues?.get(1)?.toIntOrNull()
        val path = if (whole != null && s.messages.getOrNull(whole)?.componentsV2 == true) raw else editablePath(raw, hasProfile)
        val parts = path.trim('/').split('/')
        val i = if (parts.firstOrNull() == "messages") parts.getOrNull(1)?.toIntOrNull() else null
        val m = i?.let { s.messages.getOrNull(it) }
        ds.selection = if (m != null && path != "/messages/0/username") DeskSelection.Message(m.id) else DeskSelection.Destinations
        openBoxes(*boxKeysFor(path, model.state).toTypedArray())
        scope.launch { focusPath(path) }
    }
    // un problème choisi ailleurs (barre d'état, palette) : on y va
    LaunchedEffect(ds.pendingIssue) {
        val p = ds.pendingIssue ?: return@LaunchedEffect
        ds.pendingIssue = null
        goTo(p)
    }
    CompositionLocalProvider(LocalIssues provides model.issues) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val pinned = ds.pinned["outline"] != false
            val outlineWidth = if (!pinned) PeekStripWidth else if (compact) 68.dp else 290.dp
            // Éditeur et aperçu redimensionnables, chacun au-dessus d'une largeur minimale
            val previewMax = maxWidth - outlineWidth - 8.dp - MinEditorWidth - SplitterWidth
            val inline = previewMax >= MinPreviewWidth
            SideEffect { ds.previewInline = inline }
            // mode Téléphone : le panneau prend la largeur d'un smartphone ; mode Bureau : celle choisie
            val previewWidth = if (ds.previewPhone) PhonePreviewWidth.coerceAtMost(previewMax.coerceAtLeast(MinPreviewWidth))
            else ds.previewWidth.coerceIn(MinPreviewWidth, previewMax.coerceAtLeast(MinPreviewWidth))
            PinnableSide(
                ds, "outline", if (compact) 68.dp else 290.dp, keepOpen = ds.outlineMenuOpen,
                panel = { m, overlay -> Outline(model, ds, compact && !overlay, goTo, m) },
            ) {
                CenterPanel(core, model, profile, ds, goTo, Modifier.weight(1f).fillMaxHeight())
                if (inline && !ds.previewHidden) {
                    Splitter(
                        enabled = !ds.previewPhone,
                        onDrag = { d -> ds.previewWidth = (ds.previewWidth.coerceIn(MinPreviewWidth, previewMax) - d).coerceIn(MinPreviewWidth, previewMax) },
                        onEnd = { ds.persist() },
                        onReset = { ds.previewWidth = DefaultPreviewWidth; ds.persist() },
                    )
                    PreviewPanel(model, profile, ds, Modifier.width(previewWidth).fillMaxHeight())
                }
            }
            // fenêtre étroite : l'aperçu passe par-dessus, à la demande
            if (!inline && ds.previewPeek) {
                PreviewPanel(
                    model, profile, ds,
                    Modifier.align(Alignment.TopEnd).width(if (ds.previewPhone) PhonePreviewWidth else 460.dp).fillMaxHeight().shadow(24.dp, Shapes.lg),
                )
            }
        }
    }
}

/** Largeurs : aperçu par défaut, minimums de l'éditeur et de l'aperçu, poignée, bande du panneau masqué. */
internal val DefaultPreviewWidth = 520.dp
private val MinEditorWidth = 460.dp
private val MinPreviewWidth = 360.dp
private val SplitterWidth = 12.dp
internal val PeekStripWidth = 38.dp
/** Largeur d'un smartphone (aperçu en mode Téléphone). */
private val PhonePreviewWidth = 400.dp

/** Poignée entre l'éditeur et l'aperçu : glisser pour redimensionner, double-clic pour revenir à la largeur d'origine. */
@Composable
private fun Splitter(enabled: Boolean, onDrag: (androidx.compose.ui.unit.Dp) -> Unit, onEnd: () -> Unit, onReset: () -> Unit) {
    val density = androidx.compose.ui.platform.LocalDensity.current
    if (!enabled) {
        // mode Téléphone : largeur fixe, rien à glisser
        Spacer(Modifier.width(SplitterWidth))
        return
    }
    Tip("Glisser pour redimensionner · double-clic : largeur d'origine") {
        Box(
            Modifier.width(SplitterWidth).fillMaxHeight()
                .cursor(app.fluxerhooks.ui.ResizeHorizontalCursor)
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(onDragEnd = { onEnd() }, onDragCancel = { onEnd() }) { change, dx ->
                        change.consume(); onDrag(with(density) { dx.toDp() })
                    }
                }
                .pointerInput(Unit) { detectTapGestures(onDoubleTap = { onReset() }) },
        )
    }
}

/** Le bouton qui garde un panneau de gauche affiché, ou le laisse n'apparaître qu'au survol. */
@Composable
internal fun PinButton(ds: DesktopState, key: String, size: androidx.compose.ui.unit.Dp = 32.dp) {
    val pinned = ds.pinned[key] != false
    TopIcon(
        Ic.Sidebar, if (pinned) "Masquer le panneau (il s'affiche au survol)" else "Garder le panneau affiché",
        selected = pinned, size = size,
    ) {
        ds.pinned[key] = !pinned
        ds.persist()
    }
}

/**
 * Panneau de gauche épinglable ([key] : « outline », « library », « bot »). Épinglé, il reste à sa
 * place ; sinon une fine bande garde son icône et le panneau glisse par-dessus au survol, jusqu'à ce
 * que le pointeur le quitte ([keepOpen] : un menu ouvert depuis lui le garde affiché).
 */
@Composable
internal fun PinnableSide(
    ds: DesktopState, key: String, width: androidx.compose.ui.unit.Dp, keepOpen: Boolean = false,
    panel: @Composable (Modifier, Boolean) -> Unit,
    main: @Composable RowScope.() -> Unit,
) {
    val dc = Dc.c
    val pinned = ds.pinned[key] != false
    val stripHover = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val panelHover = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val stripHovered by stripHover.collectIsHoveredAsState()
    val panelHovered by panelHover.collectIsHoveredAsState()
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(pinned, stripHovered, panelHovered, keepOpen) {
        if (pinned) shown = false
        else if (stripHovered || panelHovered || keepOpen) shown = true
        else { kotlinx.coroutines.delay(350); shown = false }
    }
    Box(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxSize()) {
            if (pinned) {
                panel(Modifier.width(width).fillMaxHeight(), false)
            } else {
                // bande du panneau masqué : son icône pour le garder affiché, le survol pour l'ouvrir
                Column(
                    Modifier.width(PeekStripWidth).fillMaxHeight().island(snowKey = "peek-$key").hoverable(stripHover).padding(top = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    PinButton(ds, key)
                    Spacer(Modifier.height(10.dp))
                    Icon(Ic.ChevronRight, null, tint = dc.interactive.copy(alpha = 0.6f), modifier = Modifier.size(16.dp))
                }
            }
            Spacer(Modifier.width(8.dp))
            main()
        }
        if (!pinned && shown) {
            panel(
                Modifier.width(maxOf(width, 290.dp)).fillMaxHeight()
                    .shadow(24.dp, androidx.compose.foundation.shape.RoundedCornerShape(14.dp))
                    .hoverable(panelHover),
                true,
            )
        }
    }
}

/* ── plan du document ─────────────────────────────────────────────────── */

@Composable
private fun Outline(model: EditorModel, ds: DesktopState, compact: Boolean, goTo: (String) -> Unit, modifier: Modifier) {
    val dc = Dc.c
    val s = model.state
    val selected = ds.selection
    val currentIndex = ds.messageIndex(model)
    Column(modifier.island(snowKey = "desk-outline")) {
        if (!compact) {
            IslandHeader("Document") {
                TopIcon(Ic.Templates, "Modèles", size = 32.dp) { ds.dialog = EditorDialog.Templates }
                TopIcon(Ic.Import, "Importer JSON ou lien", size = 32.dp) { ds.dialog = EditorDialog.Import() }
                TopIcon(Ic.Export, "Exporter", size = 32.dp) { ds.dialog = EditorDialog.Export }
                PinButton(ds, "outline")
            }
        } else {
            Box(Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) { PinButton(ds, "outline") }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 6.dp)) {
            // destinations
            val targets = s.targets.filter { isSendableUrl(it.url) }
            SectionLabel("Destinations", targets.size, compact)
            for (t in targets) {
                val bot = t.url.trim().startsWith("bot:")
                val channel = model.channelOf(t)?.name?.takeIf { it.isNotBlank() }
                OutlineRow(
                    if (bot) Ic.Hash else Ic.Webhook,
                    listOfNotNull(targetName(t), channel?.let { "#$it" }).joinToString(" · "),
                    compact, selected = selected == DeskSelection.Destinations,
                    trailing = { if (t.enabled) Box(Modifier.size(8.dp).clip(CircleShape).background(dc.positive)) },
                ) { ds.selection = DeskSelection.Destinations }
            }
            OutlineRow(Ic.Add, tr(if (targets.isEmpty()) "Ajouter une destination" else "Destinations et profil"), compact, muted = true) {
                ds.selection = DeskSelection.Destinations
            }
            Spacer(Modifier.height(10.dp))
            // messages
            SectionLabel("Messages", s.messages.size, compact)
            // glisser un message (dans tous les sens) pour le déplacer, comme les boîtes du téléphone
            app.fluxerhooks.ui.ReorderBoxes(s.messages, { it.id }, onMove = { a, b -> model.move("/messages", a, b) }, spacing = 0.dp) { i, m, handle, dragging ->
                val isSel = selected != DeskSelection.Destinations && i == currentIndex
                Column(
                    if (dragging) Modifier.shadow(12.dp, Shapes.md).clip(Shapes.md).background(dc.solid(dc.bgFloating)) else Modifier,
                ) {
                    MessageRow(model, ds, i, m, compact, isSel, handle)
                    if (isSel && !compact && !dragging) MessageChildren(model, ds, i, m, goTo)
                }
            }
            OutlineRow(Ic.Add, tr("Ajouter un message"), compact, muted = true, enabled = s.messages.size < 10) { ds.dialog = EditorDialog.AddMessage }
            // erreurs à corriger
            val issues = model.issues.values.flatten().sortedBy { if (it.severity == Severity.ERROR) 0 else 1 }
            if (issues.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                SectionLabel("À corriger", issues.size, compact)
                for (issue in issues.take(40)) {
                    val err = issue.severity == Severity.ERROR
                    if (compact) {
                        OutlineRow(if (err) Ic.Error else Ic.Warning, issue.message, true, tint = if (err) dc.danger else dc.warning) { goTo(issue.path) }
                    } else {
                        Row(
                            Modifier.fillMaxWidth().clip(Shapes.md).hand().clickable { goTo(issue.path) }.padding(horizontal = 8.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Icon(if (err) Ic.Error else Ic.Warning, null, tint = if (err) dc.danger else dc.warning, modifier = Modifier.padding(top = 2.dp).size(16.dp))
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f)) {
                                Text(describePath(issue.path), color = dc.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(issue.message, color = dc.text, fontSize = 13.5.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String, count: Int, compact: Boolean) {
    val dc = Dc.c
    if (compact) {
        Box(Modifier.fillMaxWidth().padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(24.dp, 2.dp).clip(CircleShape).background(dc.divider))
        }
        return
    }
    Row(Modifier.padding(start = 8.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(tr(text).uppercase(), color = dc.muted, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp)
        Spacer(Modifier.width(6.dp))
        Text(
            "$count", color = dc.interactive, fontSize = 11.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.clip(CircleShape).background(dc.bgTertiary).padding(horizontal = 6.dp),
        )
    }
}

@Composable
private fun OutlineRow(
    icon: ImageVector, text: String, compact: Boolean,
    selected: Boolean = false, muted: Boolean = false, enabled: Boolean = true, tint: Color? = null,
    trailing: @Composable RowScope.() -> Unit = {},
    onClick: () -> Unit,
) {
    val dc = Dc.c
    val row = @Composable {
        Row(
            Modifier.fillMaxWidth().height(36.dp).clip(Shapes.md).background(if (selected) dc.selected else Color.Transparent)
                .hand(enabled).clickable(enabled = enabled, onClick = onClick).padding(horizontal = if (compact) 0.dp else 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = if (compact) Arrangement.Center else Arrangement.Start,
        ) {
            Icon(icon, null, tint = tint ?: if (selected) dc.header else dc.interactive.copy(alpha = if (enabled) 1f else 0.4f), modifier = Modifier.size(18.dp))
            if (!compact) {
                Spacer(Modifier.width(9.dp))
                Text(
                    text, color = if (selected) dc.header else if (muted) dc.muted else dc.text, fontSize = 14.sp, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                )
                trailing()
            }
        }
    }
    if (compact) Tip(text) { row() } else row()
}

/** Un message du plan : clic pour l'ouvrir, clic droit pour ses actions. */
@Composable
private fun MessageRow(model: EditorModel, ds: DesktopState, i: Int, m: DraftMessage, compact: Boolean, selected: Boolean, handle: Modifier = Modifier) {
    val dc = Dc.c
    var menu by remember { mutableStateOf(false) }
    var confirmV2 by remember { mutableStateOf(false) }
    LaunchedEffect(menu) { ds.outlineMenuOpen = menu }
    val label = model.messageLabel(i)
    val issue = model.issues.entries.filter { it.key == "/messages/$i" || it.key.startsWith("/messages/$i/") }.flatMap { it.value }
    val err = issue.any { it.severity == Severity.ERROR }
    Box(
        handle.pointerInput(m.id) {
            awaitPointerEventScope {
                while (true) {
                    val e = awaitPointerEvent()
                    if (e.type == PointerEventType.Press && e.buttons.isSecondaryPressed) {
                        ds.selection = DeskSelection.Message(m.id)
                        menu = true
                        e.changes.forEach { it.consume() }
                    }
                }
            }
        },
    ) {
        OutlineRow(
            if (m.componentsV2) Ic.CompV2 else Ic.Message,
            "$label — ${messageSubtitle(m)}".takeIf { compact } ?: label, compact, selected = selected,
            tint = if (issue.isNotEmpty()) (if (err) dc.danger else dc.warning) else null,
            trailing = {
                if (m.componentsV2) DeskTag("V2", dc.brandBorder)
                else if (m.threadName.isNotBlank()) DeskTag("POST", dc.brandBorder)
                else if (m.reference.isNotBlank()) DeskTag("MODIF", dc.brandBorder)
            },
        ) { ds.selection = DeskSelection.Message(m.id) }
        DMenu(menu, { menu = false }, title = label) {
            val base = "/messages/$i"
            val count = model.state.messages.size
            DMenuItem(if (m.reference.isNotBlank()) "Mettre à jour ce message" else "Envoyer ce message", Ic.Send, { menu = false; model.send(m.id) }, enabled = model.busy == null)
            DMenuItem("Dupliquer", Ic.Duplicate, { menu = false; model.duplicate(base) }, enabled = count < 10)
            DMenuItem("Monter", Ic.ArrowUp, { menu = false; model.move("/messages", i, i - 1) }, enabled = i > 0)
            DMenuItem("Descendre", Ic.ArrowDown, { menu = false; model.move("/messages", i, i + 1) }, enabled = i < count - 1)
            DMenuItem("Renommer", Ic.Rename, { menu = false; ds.dialog = EditorDialog.Rename(i) })
            DMenuItem("Charger un message envoyé", Ic.Restore, { menu = false; ds.dialog = EditorDialog.Restore(i) })
            if (!m.componentsV2) DMenuItem("Convertir en Components V2", Ic.CompV2, { menu = false; confirmV2 = true })
            DMenuItem("Modifier le JSON", Ic.Json, { menu = false; ds.dialog = EditorDialog.ElementJson(base, tr("JSON de {0}", "0" to label)) })
            DMenuItem("Supprimer", Ic.Delete, { menu = false; model.remove(base) }, danger = true, enabled = count > 1)
        }
    }
    if (confirmV2) {
        ConfirmDialog(
            "Convertir en Components V2 ?", "Le contenu et les embeds deviennent des conteneurs et des textes. Annulable avec ↶.",
            confirm = "Convertir", danger = false, onConfirm = { model.convertToV2(i) }, onDismiss = { confirmV2 = false },
        )
    }
}

/** Parties du message ouvert : un clic y amène dans le panneau central. */
@Composable
private fun MessageChildren(model: EditorModel, ds: DesktopState, i: Int, m: DraftMessage, goTo: (String) -> Unit) {
    val dc = Dc.c
    val base = "/messages/$i"
    @Composable
    fun child(icon: @Composable () -> Unit, text: String, onClick: () -> Unit, trailing: @Composable RowScope.() -> Unit = {}) {
        Row(
            Modifier.fillMaxWidth().height(31.dp).clip(Shapes.md).hand().clickable(onClick = onClick).padding(start = 32.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            icon()
            Spacer(Modifier.width(8.dp))
            Text(text, color = dc.text, fontSize = 13.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            trailing()
        }
    }
    if (!m.componentsV2) {
        child({ Icon(Ic.TextContent, null, tint = dc.interactive, modifier = Modifier.size(15.dp)) }, tr("Contenu"), { goTo("$base/content") })
        m.embeds.forEachIndexed { k, e ->
            val color = e.color?.let { Color(0xFF000000 or it) } ?: dc.bgTertiary
            child(
                { Box(Modifier.size(10.dp).clip(Shapes.xs).background(color)) },
                e.title.ifBlank { e.description }.takeIf { it.isNotBlank() }?.let { tr("Embed « {0} »", "0" to it.lineSequence().first().take(40)) } ?: tr("Embed {0}", "0" to (k + 1)),
                { goTo("$base/embeds/$k") },
            )
        }
    }
    if (m.components.isNotEmpty()) {
        child(
            { Icon(Ic.Components, null, tint = dc.interactive, modifier = Modifier.size(15.dp)) },
            tr(if (m.componentsV2) "{0} composant(s)" else "Composants · {0} rangée(s)", "0" to m.componentObjects.size),
            { ds.selection = DeskSelection.Message(m.id) },
            trailing = { DeskTag("Bientôt", dc.warning) },
        )
    }
}

/* ── panneau central ──────────────────────────────────────────────────── */

@Composable
private fun CenterPanel(core: CoreApi, model: EditorModel, profile: ProfileModel, ds: DesktopState, goTo: (String) -> Unit, modifier: Modifier) {
    val dc = Dc.c
    Column(modifier.island(snowKey = "desk-center")) {
        if (ds.selection == DeskSelection.Destinations) {
            LaunchedEffect(Unit) { openBoxes("targets", "bots", "webhook-profile") }
            IslandHeader("Destinations et profil", "Où partent les messages, avec quel nom et quel avatar, et le bot facultatif.") {
                IssuesButton(model, goTo, short = false)
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                    Column(
                        Modifier.widthIn(max = 860.dp).fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) { ConnectionsContent(model, profile) }
                }
            }
            return@Column
        }
        val i = ds.messageIndex(model)
        val m = model.state.messages.getOrNull(i) ?: return@Column
        val label = model.messageLabel(i)
        val count = model.state.messages.size
        val base = "/messages/$i"
        // en-tête : fil d'Ariane, titre, actions (panneau étroit : envoi en icône)
        BoxWithConstraints(Modifier.fillMaxWidth()) {
        // place du titre d'abord : libellés complets si la place le permet, sinon compteur et icônes
        val wide = maxWidth > 820.dp
        val roomy = maxWidth > 680.dp
        Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 12.dp, bottom = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Messages"), color = dc.muted, fontSize = 13.sp)
                Icon(Ic.ChevronRight, null, tint = dc.muted, modifier = Modifier.padding(horizontal = 4.dp).size(14.dp))
                Text(label, color = dc.muted, fontSize = 13.sp, maxLines = 1)
            }
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(label, color = dc.header, fontWeight = FontWeight.Bold, fontSize = 22.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    DeskTag(
                        when {
                            m.componentsV2 -> "Components V2"
                            m.threadName.isNotBlank() -> "Post de forum"
                            m.reference.isNotBlank() -> "Modification"
                            else -> "Standard"
                        },
                        if (m.componentsV2) dc.brandBorder else null,
                    )
                }
                TopIcon(Ic.Duplicate, "Dupliquer · Ctrl D", enabled = count < 10) { model.duplicate(base) }
                TopIcon(Ic.ArrowUp, "Monter · Alt ↑", enabled = i > 0) { model.move("/messages", i, i - 1) }
                TopIcon(Ic.ArrowDown, "Descendre · Alt ↓", enabled = i < count - 1) { model.move("/messages", i, i + 1) }
                TopIcon(Ic.Delete, "Supprimer", enabled = count > 1) { model.remove(base) }
                IssuesButton(model, goTo, short = !roomy)
                Spacer(Modifier.width(4.dp))
                val sendLabel = if (m.reference.isNotBlank()) "Mettre à jour ce message" else "Envoyer ce message"
                if (wide) {
                    DButton(sendLabel, { model.send(m.id) }, icon = Ic.Send, small = true, loading = model.busy == m.id, enabled = model.busy == null, kind = app.fluxerhooks.ui.BtnKind.SECONDARY)
                } else {
                    TopIcon(Ic.Send, sendLabel, enabled = model.busy == null) { model.send(m.id) }
                }
            }
            model.sent[m.id]?.let {
                Text(if (it.edited) tr("Mis à jour") else tr("Envoyé · {0}", "0" to (it.messageId)), color = dc.positive, fontSize = 13.sp)
            }
        }
        }
        HorizontalDivider(color = dc.divider)
        // de la place : le corps et les champs des embeds sont dépliés d'emblée
        LaunchedEffect(m.id, m.embeds.size) {
            openBoxes(*m.embeds.flatMap { listOf(it.id, "${it.id}-body", "${it.id}-fields") }.toTypedArray())
        }
        key(m.id) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                    Column(
                        // problème sur le message entier : on remonte en haut et il s'entoure de rouge
                        Modifier.widthIn(max = 860.dp).fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp).issueAnchor(base).padding(4.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        MessageForm(model, profile, i, m, showSend = false)
                    }
                }
            }
        }
    }
}

/**
 * Erreurs à corriger, comme la pastille du téléphone : la liste s'ouvre sous le bouton et chaque
 * erreur mène au champ (message ouvert, boîtes dépliées, défilement, curseur).
 */
@Composable
private fun IssuesButton(model: EditorModel, goTo: (String) -> Unit, short: Boolean) {
    val dc = Dc.c
    val errors = model.errorCount
    val warnings = model.warningCount
    if (errors + warnings == 0) return
    var open by remember { mutableStateOf(false) }
    val color = if (errors > 0) dc.danger else dc.warning
    val issues = model.issues.values.flatten().sortedBy { if (it.severity == Severity.ERROR) 0 else 1 }
    Box {
        Tip(if (errors > 0) "Erreurs à corriger" else "Avertissements") {
            Row(
                Modifier.height(32.dp).clip(CircleShape).background(dc.solid(dc.bgFloating))
                    .border(app.fluxerhooks.ui.theme.BorderWidth, color.copy(alpha = 0.6f), CircleShape)
                    .hand().clickable { open = true }.padding(start = 10.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(if (errors > 0) Ic.Error else Ic.Warning, null, tint = color, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    if (short) "${errors + warnings}"
                    else if (errors > 0) tr(if (errors > 1) "{0} erreurs à corriger" else "{0} erreur à corriger", "0" to errors)
                    else tr(if (warnings > 1) "{0} avertissements" else "{0} avertissement", "0" to warnings),
                    color = dc.header, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp, maxLines = 1,
                )
                Spacer(Modifier.width(2.dp))
                Icon(Ic.Expand, null, tint = dc.interactive, modifier = Modifier.size(16.dp))
            }
        }
        DMenu(open, { open = false }, title = if (errors > 0) "Fluxer refuserait ces messages en l'état" else null) {
            for (issue in issues.take(60)) {
                val err = issue.severity == Severity.ERROR
                Row(
                    Modifier.widthIn(min = 360.dp, max = 480.dp).padding(horizontal = 6.dp).clip(Shapes.sm)
                        .hand().clickable { open = false; goTo(issue.path) }.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(if (err) Ic.Error else Ic.Warning, null, tint = if (err) dc.danger else dc.warning, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(describePath(issue.path), fontSize = 12.sp, color = dc.muted, maxLines = 1)
                        Text(issue.message, fontSize = 14.sp, color = dc.text)
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(tr("Corriger"), color = dc.link, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Icon(Ic.ChevronRight, null, tint = dc.link, modifier = Modifier.size(15.dp))
                }
            }
        }
    }
}

/* ── aperçu en direct ─────────────────────────────────────────────────── */

@Composable
private fun PreviewPanel(model: EditorModel, profile: ProfileModel, ds: DesktopState, modifier: Modifier) {
    val dc = Dc.c
    val settings = LocalSettings.current
    val phone = ds.previewPhone
    val display = if (settings?.str("previewDisplay", "cozy") == "compact") MessageDisplay.COMPACT else MessageDisplay.COZY
    val first = model.activeTargets().firstOrNull() ?: model.webhookTargets.firstOrNull()?.value
    val channel = first?.let { model.channelOf(it)?.name?.takeIf { n -> n.isNotBlank() } }
    Column(modifier.island(dc.chat, snowKey = "desk-preview")) {
        Row(
            Modifier.fillMaxWidth().height(52.dp).padding(start = 16.dp, end = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(Ic.Channel, null, tint = dc.muted, modifier = Modifier.size(20.dp))
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(channel ?: tr("aperçu"), color = dc.header, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (channel != null) Text(tr("aperçu en direct"), color = dc.muted, fontSize = 13.sp, maxLines = 1)
            }
            MiniSeg(listOf(Triple(false, "Bureau", Ic.Monitor), Triple(true, "Téléphone", Ic.Phone)), phone, { ds.previewPhone = it; ds.persist() })
            MiniSeg(listOf(Triple(MessageDisplay.COZY, "Confort", null), Triple(MessageDisplay.COMPACT, "Compact", null)), display, { d ->
                settings?.patch("previewDisplay" to JsonPrimitive(if (d == MessageDisplay.COMPACT) "compact" else "cozy"))
            })
        }
        HorizontalDivider(color = dc.divider)
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            PreviewPane(
                model.messagesJson,
                Modifier.fillMaxSize(),
                profile = previewProfile(model, profile),
                display = display,
                // même règle que l'envoi : destination forum, ou inconnue (le titre crée alors un post)
                isForum = model.forumDestination != null || !model.destinationKnown,
                forumTags = model.forumDestination?.tags.orEmpty(),
            )
        }
    }
}
