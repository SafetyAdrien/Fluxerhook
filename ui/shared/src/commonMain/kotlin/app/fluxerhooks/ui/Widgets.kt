@file:OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

// Porté de DiscoAppHooks (ui/Widgets.kt) : même disposition, apparence de Fluxer.

package app.fluxerhooks.ui

import app.fluxerhooks.ui.theme.sheetSnow
import app.fluxerhooks.ui.theme.snowCap

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import app.fluxerhooks.ui.legacy.AppIcon
import app.fluxerhooks.ui.legacy.LIcon
import app.fluxerhooks.ui.legacy.LegacyBadge
import app.fluxerhooks.ui.legacy.LegacyBox
import app.fluxerhooks.ui.legacy.LegacyButton
import app.fluxerhooks.ui.legacy.LegacyChip
import app.fluxerhooks.ui.legacy.LegacySectionLabel
import app.fluxerhooks.ui.legacy.LegacySegmented
import app.fluxerhooks.ui.legacy.LegacyToggleRow
import app.fluxerhooks.ui.legacy.LocalLegacy
import app.fluxerhooks.ui.legacy.LocalLegacySurface2
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.zIndex
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import kotlinx.coroutines.launch
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.fluxerhooks.ui.theme.Dc
import app.fluxerhooks.ui.theme.Shapes
import app.fluxerhooks.ui.res.Res
import app.fluxerhooks.ui.res.fluxer_avatar_0
import app.fluxerhooks.ui.res.fluxer_avatar_1
import app.fluxerhooks.ui.res.fluxer_avatar_2
import app.fluxerhooks.ui.res.fluxer_avatar_3
import app.fluxerhooks.ui.res.fluxer_avatar_4
import app.fluxerhooks.ui.res.fluxer_avatar_5
import app.fluxerhooks.ui.theme.BorderWidth
import app.fluxerhooks.ui.theme.accent
import app.fluxerhooks.ui.theme.accentFocus
import app.fluxerhooks.ui.theme.snowInset

// Dynamique : seuls les champs qui lisent les problèmes se redessinent quand ils changent.
val LocalIssues = compositionLocalOf<Map<String, List<Issue>>> { emptyMap() }
internal val LocalBoxLevel = compositionLocalOf { 0 }
/** Where a writing field lives, so files / mentions can be placed there. */
data class RichTarget(val messageIndex: Int, val anchorPath: String)

/** A writing field, as seen by the import / mention / emoji sheets. */
class ActiveField(
    val id: Long,
    val label: String?,
    val rich: RichTarget?,
    val text: () -> String,
    /** Inserts at the cursor (replacing the selection). */
    val insert: (String) -> Unit,
    val focus: () -> Unit,
)

/** Opens the rich-input sheets (provided by the main screen). */
interface RichActions {
    fun openImport(field: ActiveField)
    fun openMentions(field: ActiveField)
    fun openEmojis(field: ActiveField)
}

val LocalRichActions = staticCompositionLocalOf<RichActions?> { null }

private var fieldIds = 0L

/**
 * Without a prior touch (non-touch mode, common on old Android), Compose
 * gives the first focusable element the focus at launch, and a focused
 * text field opens the keyboard. Text fields can only take the focus once
 * the user has touched the screen or pressed a key.
 */
object UserInput {
    var started by mutableStateOf(false)
}

/**
 * Aller à un problème : chemin JSON Pointer visé. Le champ de ce chemin le prend (défilement jusqu'à
 * lui et focus), sinon la boîte dont c'est l'`issuePath` (défilement jusqu'à son en-tête).
 */
object IssueNav {
    var target by mutableStateOf<String?>(null)
}

/** Inside an action sheet rows are separated by 1 dp gaps instead of dividers. */
private val LocalInMenu = staticCompositionLocalOf { false }

@Composable
fun issueAt(path: String): Issue? {
    val list = LocalIssues.current[path] ?: return null
    return list.firstOrNull { it.severity == Severity.ERROR } ?: list.firstOrNull()
}

/**
 * Problème propre à un conteneur (chemin exact : message vide, embed vide, sondage non
 * modifiable…) : une erreur ne s'affiche que sur l'élément concerné, jamais sur ceux qui le
 * contiennent ; un champ montre la sienne lui-même.
 */
@Composable
fun ownIssue(path: String): Issue? = issueAt(path)

@Composable
fun severityUnder(path: String): Severity? {
    val map = LocalIssues.current
    var result: Severity? = null
    for ((p, list) in map) {
        if (p == path || p.startsWith("$path/")) {
            if (list.any { it.severity == Severity.ERROR }) return Severity.ERROR
            result = Severity.WARNING
        }
    }
    return result
}

/** Longueur au sens de Fluxer (serveur TypeScript : unités UTF-16, comme `String.length`). */
fun String.fluxerLength(): Int = length

// ── buttons ────────────────────────────────────────────────────────────

enum class BtnKind { BRAND, SECONDARY, SUCCESS, DANGER, GHOST }

@Composable
fun DButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: BtnKind = BtnKind.BRAND,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    small: Boolean = false,
    loading: Boolean = false,
) {
    if (LocalLegacy.current != null) {
        LegacyButton(text, onClick, modifier, kind, icon, enabled = enabled, small = small, loading = loading)
        return
    }
    @Suppress("NAME_SHADOWING") val text = tr(text)
    val dc = Dc.c
    val css = app.fluxerhooks.ui.theme.LocalStyleRules.current
    val bg = when (kind) {
        BtnKind.BRAND -> css.color("button-primary") ?: dc.brand
        BtnKind.SECONDARY -> css.color("button") ?: dc.btnSecondary
        BtnKind.SUCCESS -> dc.btnSuccess
        BtnKind.DANGER -> dc.btnDanger
        BtnKind.GHOST -> Color.Transparent
    }
    val fg = when (kind) {
        BtnKind.BRAND -> dc.brandText
        BtnKind.SECONDARY, BtnKind.GHOST -> css.color("button-text", "color") ?: dc.header
        else -> Color.White
    }
    val active = enabled && !loading
    val shape = css.size("button", "borderRadius")?.let { RoundedCornerShape(it.dp) } ?: if (small) Shapes.sm else Shapes.md
    Box(
        modifier
            .heightIn(min = if (small) 36.dp else 44.dp)
            .clip(shape)
            .background(if (active) bg else bg.copy(alpha = 0.5f))
            .then(if (kind == BtnKind.GHOST) Modifier.border(BorderWidth, dc.accent, shape) else Modifier)
            .hand(active).clickable(enabled = active, onClick = onClick)
            .padding(horizontal = if (small) 14.dp else 18.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            val tint = fg.copy(alpha = if (enabled) 1f else 0.6f)
            if (loading) {
                CircularProgressIndicator(Modifier.size(16.dp), color = fg, strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
            } else if (icon != null) {
                Icon(icon, null, tint = tint, modifier = Modifier.size(if (small) 18.dp else 20.dp))
                if (text.isNotEmpty()) Spacer(Modifier.width(8.dp))
            }
            if (text.isNotEmpty()) {
                Text(
                    text, color = tint, fontSize = if (small) 14.sp else 15.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** Round icon button (Discord header / chat bar style). */
@Composable
fun IconAction(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    tint: Color = Dc.c.interactive,
    size: Dp = 40.dp,
    background: Color = Color.Transparent,
) {
    @Suppress("NAME_SHADOWING") val description = tr(description)
    Box(
        Modifier.size(size).clip(CircleShape).background(background).hand(enabled).clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        val legacy = LocalLegacy.current != null
        AppIcon(
            icon, description, tint = if (enabled) tint else tint.copy(alpha = if (legacy) 0.35f else 0.3f),
            size = if (size < 36.dp) 18.dp else if (legacy) 20.dp else 22.dp,
        )
    }
}

// ── action sheets (Discord mobile menus) ───────────────────────────────

/**
 * Bottom action sheet replacing dropdown menus, like Discord mobile's
 * long-press menus: rows grouped in a rounded card.
 */
@Composable
fun DMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    @Suppress("UNUSED_PARAMETER") containerColor: Color = Color.Unspecified,
    title: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (!expanded) return
    val dc = Dc.c
    // bureau : menu compact ancré à son bouton (clic à côté ou Échap pour le fermer)
    if (LocalDesktop.current) {
        androidx.compose.material3.DropdownMenu(
            expanded = true, onDismissRequest = onDismissRequest,
            modifier = modifier.widthIn(min = 230.dp),
            shape = Shapes.lg, containerColor = dc.solid(dc.bgFloating),
            border = androidx.compose.foundation.BorderStroke(app.fluxerhooks.ui.theme.BorderWidth, dc.border),
            shadowElevation = 12.dp,
        ) {
            if (title != null) {
                Text(tr(title), color = dc.muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                    modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 6.dp))
            }
            CompositionLocalProvider(LocalInMenu provides true) { content() }
        }
        return
    }
    val sheetState = androidx.compose.material3.rememberModalBottomSheetState()
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        containerColor = dc.solid(dc.bgSecondaryAlt),
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        modifier = Modifier.sheetSnow(sheetState),
        dragHandle = {
            Box(Modifier.padding(top = 10.dp, bottom = 6.dp).size(width = 36.dp, height = 4.dp).clip(CircleShape).background(dc.interactive.copy(alpha = 0.4f)))
        },
    ) {
        Column(
            modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 28.dp),
        ) {
            if (title != null) {
                Text(tr(title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 4.dp, bottom = 12.dp))
            }
            CompositionLocalProvider(LocalInMenu provides true) {
                Column(
                    Modifier.fillMaxWidth().clip(Shapes.lg).background(dc.divider),
                    verticalArrangement = Arrangement.spacedBy(1.dp),
                    content = content,
                )
            }
        }
    }
}

@Composable
fun DMenuItem(text: String, icon: ImageVector?, onClick: () -> Unit, danger: Boolean = false, enabled: Boolean = true) {
    @Suppress("NAME_SHADOWING") val text = tr(text)
    val dc = Dc.c
    val color = (if (danger) dc.danger else dc.header).let { if (enabled) it else it.copy(alpha = 0.4f) }
    if (LocalDesktop.current) {
        // ligne de menu de bureau : icône à gauche, survol, hauteur réduite
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 6.dp).clip(Shapes.sm)
                .hand(enabled).clickable(enabled = enabled, onClick = onClick).heightIn(min = 36.dp).padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) {
                Icon(icon, null, tint = if (danger) color else dc.interactive.copy(alpha = if (enabled) 1f else 0.4f), modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(10.dp))
            }
            Text(text, color = color, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, modifier = Modifier.weight(1f))
        }
        return
    }
    Row(
        Modifier
            .fillMaxWidth()
            .background(dc.bgSecondary)
            .hand(enabled).clickable(enabled = enabled, onClick = onClick)
            .heightIn(min = 52.dp)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, color = color, fontSize = 16.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
        if (icon != null) AppIcon(icon, null, tint = if (danger) color else dc.interactive.copy(alpha = if (enabled) 1f else 0.4f), size = 22.dp)
    }
}

@Composable
fun MenuDivider() {
    if (LocalInMenu.current) return
    HorizontalDivider(color = Dc.c.divider, thickness = 1.dp, modifier = Modifier.padding(horizontal = 16.dp))
}

/**
 * Actions of a list element ("box"), inline in its header like Discohook:
 * edit (JSON), duplicate, delete, and ⋯ for moving and extra entries.
 */
@Composable
fun ItemActions(
    index: Int,
    count: Int,
    onMove: (Int, Int) -> Unit,
    onDelete: () -> Unit,
    onDuplicate: (() -> Unit)? = null,
    canDuplicate: Boolean = true,
    /** Pencil: edits this element's JSON (path + dialog title)… */
    jsonPath: String? = null,
    jsonTitle: String = "JSON",
    /** …or a custom edit action, with its accessibility label. */
    onEdit: (() -> Unit)? = null,
    editLabel: String = "Modifier (JSON)",
    editIcon: ImageVector = Ic.Edit,
    extra: @Composable ColumnScope.(dismiss: () -> Unit) -> Unit = {},
) {
    val dialogs = LocalDialogs.current
    var menu by remember { mutableStateOf(false) }
    val edit = onEdit ?: jsonPath?.let { p -> { dialogs(EditorDialog.ElementJson(p, jsonTitle)) } }
    if (edit != null) HeaderAction(editIcon, editLabel, edit)
    if (onDuplicate != null) HeaderAction(Ic.Duplicate, "Dupliquer", onDuplicate, enabled = canDuplicate)
    HeaderAction(Ic.Delete, "Supprimer", onDelete)
    HeaderAction(Ic.More, "Plus d'actions", { menu = true })
    DMenu(menu, { menu = false }) {
        DMenuItem("Monter", Ic.Up, { menu = false; onMove(index, index - 1) }, enabled = index > 0)
        MenuDivider()
        DMenuItem("Descendre", Ic.Down, { menu = false; onMove(index, index + 1) }, enabled = index < count - 1)
        extra { menu = false }
    }
}

/** Small icon button of a box header. */
@Composable
private fun HeaderAction(icon: ImageVector, description: String, onClick: () -> Unit, enabled: Boolean = true) {
    val tint = Dc.c.interactive
    Box(
        Modifier.size(32.dp).clip(CircleShape).hand(enabled).clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { AppIcon(icon, tr(description), tint = if (enabled) tint else tint.copy(alpha = 0.3f), size = 18.dp) }
}

// ── boxes ──────────────────────────────────────────────────────────────

/**
 * Collapsible, nestable box: the building block of the whole editor.
 * Top-level boxes are 16 dp squircle cards; nested ones alternate surface
 * colours so the hierarchy stays readable. Issues tint the border.
 */
@Composable
fun DBox(
    stateKey: String,
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    accent: Color? = null,
    /** Every box starts folded, to keep the editor compact. */
    initiallyOpen: Boolean = false,
    issuePath: String? = null,
    badge: String? = null,
    /** Drag & drop: modifier carrying the drag gesture (long press on the header). */
    dragHandle: Modifier? = null,
    dragging: Boolean = false,
    /** Ancienne interface : icône de l'en-tête (nom Ionicons, « mci: » pour Material Community). */
    legacyIcon: String? = null,
    /**
     * Le conteneur montre-t-il le problème de [issuePath] ? Non quand ce chemin est celui d'un champ
     * de la boîte (repère pour y amener), le champ affichant déjà son erreur.
     */
    showIssue: Boolean = true,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    @Suppress("NAME_SHADOWING") val title = tr(title)
    @Suppress("NAME_SHADOWING") val subtitle = subtitle?.let { tr(it) }
    val dc = Dc.c
    val level = LocalBoxLevel.current
    val lift by animateFloatAsState(if (dragging) 1f else 0f, label = "lift")
    // Keyed by the element's stable key, not by position: survives drag & drop.
    val open = forceOpenBoxes || (boxOpenStates[stateKey] ?: initiallyOpen)
    val setOpen = { v: Boolean -> boxOpenStates[stateKey] = v }
    // seulement le problème de cet élément, pas ceux des éléments qu'il contient
    val own = if (showIssue) issuePath?.let { ownIssue(it) } else null
    val severity = own?.severity
    // Cartes de Fluxer : rayon --radius-lg (8 px), 6 px une fois imbriquées.
    // « Couleurs et styles » : fond, bordure et arrondi des conteneurs
    val css = app.fluxerhooks.ui.theme.LocalStyleRules.current
    val shape: Shape = css.size("box", "borderRadius")?.let { RoundedCornerShape(it.dp) } ?: if (level == 0) Shapes.md else Shapes.sm
    // bureau : les boîtes internes (Auteur, Corps…) un ton au-dessus du panneau, pas un ton plus sombre
    val bg = if (level % 2 == 0) css.color("box") ?: dc.bgSecondary else css.color("box-nested") ?: if (LocalDesktop.current) dc.bgSecondaryAlt else dc.bgPrimary
    val borderColor = when (severity) {
        Severity.ERROR -> dc.danger
        Severity.WARNING -> dc.warning.copy(alpha = 0.7f)
        null -> css.color("box", "borderColor") ?: dc.accent
    }
    val rotation by animateFloatAsState(if (open) 0f else -90f, label = "chevron")
    val bringBox = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    if (issuePath != null) {
        LaunchedEffect(issuePath) {
            androidx.compose.runtime.snapshotFlow { IssueNav.target }.collect { target ->
                if (target != issuePath) return@collect
                kotlinx.coroutines.delay(450) // un champ de ce chemin passe d'abord
                if (IssueNav.target != issuePath) return@collect
                IssueNav.target = null
                setOpen(true)
                bringBox.bringIntoView()
            }
        }
    }
    if (LocalLegacy.current != null) {
        LegacyBox(
            title, modifier.bringIntoViewRequester(bringBox), subtitle = subtitle, icon = legacyIcon, accent = accent,
            open = open, onToggle = { setOpen(!open) }, badge = badge, level = level, severity = severity,
            dragHandle = dragHandle, dragging = dragging, actions = actions,
            content = { own?.let { OwnIssueNote(it) }; content() },
        )
        return
    }
    Column(
        modifier
            .bringIntoViewRequester(bringBox)
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = 1f + 0.02f * lift
                scaleY = 1f + 0.02f * lift
            }
            // thème d'hiver : neige sur les conteneurs principaux seulement (messages, intégrations)
            // bureau : les boîtes sont dans un panneau, c'est le panneau qui porte la neige
            .then(if (level == 0 && !LocalDesktop.current) Modifier.snowCap(shape, key = stateKey) else Modifier)
            .shadow((10 * lift).dp, shape, clip = false)
            .clip(shape)
            .background(bg)
            .border(if (dragging) 1.5.dp else BorderWidth, if (dragging) dc.brand else borderColor, shape)
            .then(
                if (accent != null) Modifier.drawBehind {
                    drawRoundRect(accent, size = Size(4.dp.toPx(), size.height), cornerRadius = CornerRadius(2.dp.toPx()))
                } else Modifier,
            ),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                // Long press anywhere on the header drags the element (when reorderable).
                .then(dragHandle ?: Modifier)
                .hand().clickable { setOpen(!open) }
                .padding(start = if (accent != null) 10.dp else 6.dp, end = 8.dp, top = 2.dp, bottom = 2.dp)
                .heightIn(min = if (level == 0) 44.dp else 40.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Open / close arrow, on the left
            Icon(
                Ic.Expand, if (open) "Replier" else "Déplier",
                tint = if (dragging) dc.brand else dc.interactive,
                modifier = Modifier.padding(horizontal = 4.dp).size(22.dp).rotate(rotation),
            )
            Spacer(Modifier.width(4.dp))
            BoxWithConstraints(Modifier.weight(1f)) {
            // the badge (V2, MODIF…) keeps its room: the title ellipsizes first
            val badgeRoom = if (badge != null) (6 + 10 + badge.length * 7).dp else 0.dp
            val titleMax = (maxWidth - badgeRoom).coerceAtLeast(0.dp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    title,
                    color = css.color("title", "color") ?: dc.header,
                    fontSize = css.size("title", "fontSize")?.sp ?: if (level == 0) 16.sp else 15.sp,
                    fontWeight = if (level == 0) FontWeight.Bold else FontWeight.SemiBold,
                    // The title has priority; the subtitle takes what is left.
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = titleMax),
                )
                if (badge != null) {
                    Spacer(Modifier.width(6.dp))
                    Badge(badge)
                }
                if (!subtitle.isNullOrBlank()) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        subtitle, color = css.color("subtitle", "color") ?: dc.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
            }
            }
            if (severity != null) {
                Icon(
                    if (severity == Severity.ERROR) Ic.Error else Ic.Warning, null,
                    tint = if (severity == Severity.ERROR) dc.danger else dc.warning,
                    modifier = Modifier.padding(horizontal = 4.dp).size(18.dp),
                )
            }
            actions()
        }
        AnimatedVisibility(open, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            CompositionLocalProvider(LocalBoxLevel provides level + 1) {
                Column(
                    Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 14.dp, top = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    own?.let { OwnIssueNote(it) }
                    content()
                }
            }
        }
    }
}

/** Open/closed state of every box, by key (process lifetime). */
internal val boxOpenStates = androidx.compose.runtime.snapshots.SnapshotStateMap<String, Boolean>()

/** Tests (audit des traductions) : toutes les boîtes ouvertes, pour voir tout leur contenu. */
internal var forceOpenBoxes = false

/** Unfolds boxes from outside (e.g. "Connecter un bot" from a sheet). */
fun openBoxes(vararg keys: String) { for (k in keys) boxOpenStates[k] = true }

/** Replie toutes les boîtes (menu ⋯ › Tout replier). */
fun closeAllBoxes() { for (k in boxOpenStates.keys.toList()) boxOpenStates[k] = false }

/**
 * Drag & drop list of boxes (long press on a header). Each move is applied
 * to the document as one undo step when the item is dropped.
 *
 * Items are keyed by their stable editor key, so after a drop they move to
 * their new place without being recreated: no flash, no image reload.
 */
@Composable
fun <T> ReorderBoxes(
    items: List<T>,
    itemKey: (T) -> String,
    onMove: (from: Int, to: Int) -> Unit,
    spacing: Dp = 10.dp,
    content: @Composable (index: Int, item: T, handle: Modifier, dragging: Boolean) -> Unit,
) {
    val keys = items.map(itemKey)
    val state = rememberReorderState(keys, onMove, spacing)
    Column(verticalArrangement = Arrangement.spacedBy(spacing)) {
        items.forEachIndexed { index, item ->
            key(keys[index]) {
                ReorderSlot(state, index, keys[index]) { handle, dragging -> content(index, item, handle, dragging) }
            }
        }
    }
}

/**
 * État d'une liste réordonnable : partagé par ses éléments, qu'ils soient dans une `Column`
 * ([ReorderBoxes]) ou chacun dans son propre élément d'une `LazyColumn` (seuls les éléments visibles
 * sont alors composés). Positions mesurées dans la fenêtre : identiques dans les deux cas.
 */
class ReorderState internal constructor(
    internal val scope: kotlinx.coroutines.CoroutineScope,
    internal val haptic: androidx.compose.ui.hapticfeedback.HapticFeedback,
    internal val spacingPx: Float,
    internal val desktop: Boolean,
) {
    internal var keys: List<String> = emptyList()
    internal var onMove: (Int, Int) -> Unit = { _, _ -> }
    // Layout of every item: key → (top, height)
    internal val bounds = mutableMapOf<String, Pair<Float, Int>>()
    internal var draggingKey by mutableStateOf<String?>(null)
    internal var dragOffset by mutableFloatStateOf(0f)
    // Dropped item: glides from where it was released to its new slot.
    internal val settle = androidx.compose.animation.core.Animatable(0f)
    internal var settlingKey by mutableStateOf<String?>(null)
    // Bureau : l'élément suit la souris dans tous les sens (glisser-déposer libre) et se prend d'un
    // simple cliquer-glisser ; l'ordre ne dépend que de la hauteur, comme sur téléphone.
    internal var dragX by mutableFloatStateOf(0f)
    internal val settleX = androidx.compose.animation.core.Animatable(0f)

    internal fun targetIndex(): Int {
        val k = draggingKey ?: return -1
        val from = keys.indexOf(k)
        val (top, height) = bounds[k] ?: return from
        val center = top + dragOffset + height / 2f
        var to = from
        keys.forEachIndexed { i, other ->
            if (other == k) return@forEachIndexed
            val (t, hgt) = bounds[other] ?: return@forEachIndexed
            val mid = t + hgt / 2f
            if (i > from && center > mid) to = maxOf(to, i)
            if (i < from && center < mid) to = minOf(to, i)
        }
        return to
    }

    internal fun start(k: String) {
        draggingKey = k; dragOffset = 0f; dragX = 0f
        if (!desktop) haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
    }

    internal fun end(k: String) {
        val f = keys.indexOf(k)
        val t = targetIndex()
        val startX = dragX
        val startY = if (f >= 0 && t >= 0 && t != f) {
            // where the item is now vs. where its slot will be
            val (top, h) = bounds[k] ?: (0f to 0)
            val (tTop, tH) = bounds[keys[t]] ?: (0f to 0)
            val newTop = if (t > f) tTop + tH - h else tTop
            top + dragOffset - newTop
        } else dragOffset
        settlingKey = k
        draggingKey = null; dragOffset = 0f; dragX = 0f
        scope.launch { settle.snapTo(startY); settle.animateTo(0f, androidx.compose.animation.core.spring(stiffness = 700f)); settlingKey = null }
        if (desktop) scope.launch { settleX.snapTo(startX); settleX.animateTo(0f, androidx.compose.animation.core.spring(stiffness = 700f)) }
        if (f >= 0 && t >= 0 && t != f) onMove(f, t)
    }

    internal fun cancel() { draggingKey = null; dragOffset = 0f; dragX = 0f }
}

@Composable
fun rememberReorderState(keys: List<String>, onMove: (from: Int, to: Int) -> Unit, spacing: Dp): ReorderState {
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val spacingPx = with(androidx.compose.ui.platform.LocalDensity.current) { spacing.toPx() }
    val desktop = LocalDesktop.current
    val state = remember(scope, desktop) { ReorderState(scope, haptic, spacingPx, desktop) }
    state.keys = keys
    state.onMove = onMove
    val from = state.draggingKey?.let { keys.indexOf(it) } ?: -1
    val to = if (from >= 0) state.targetIndex() else -1
    var lastTarget by remember { mutableIntStateOf(-1) }
    LaunchedEffect(to) {
        if (to >= 0 && lastTarget >= 0 && to != lastTarget) haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
        lastTarget = to
    }
    return state
}

/** Un élément d'une liste réordonnable ([rememberReorderState]). */
@Composable
fun ReorderSlot(state: ReorderState, index: Int, k: String, content: @Composable (handle: Modifier, dragging: Boolean) -> Unit) {
    val desktop = state.desktop
    val isDragging = k == state.draggingKey
    val from = state.draggingKey?.let { state.keys.indexOf(it) } ?: -1
    val to = if (from >= 0) state.targetIndex() else -1
    val draggedHeight = state.draggingKey?.let { state.bounds[it]?.second }?.toFloat() ?: 0f
    // Neighbours make room for the dragged item.
    val shiftTarget = when {
        from < 0 || isDragging -> 0f
        index in (from + 1)..to -> -(draggedHeight + state.spacingPx)
        index in to until from -> draggedHeight + state.spacingPx
        else -> 0f
    }
    val shift by animateFloatAsState(
        shiftTarget,
        // back to 0 instantly when the drop reorders the list (the layout moved them)
        animationSpec = if (from < 0) androidx.compose.animation.core.snap() else androidx.compose.animation.core.spring(stiffness = 600f),
        label = "shift",
    )
    // élément sorti de l'écran (liste paresseuse) : sa position n'est plus connue
    androidx.compose.runtime.DisposableEffect(state, k) { onDispose { state.bounds.remove(k) } }
    // Gardée d'un affichage à l'autre : le contenu (un message entier) n'est pas redessiné
    // à chaque frappe ailleurs dans l'éditeur.
    val handle = remember(state, k, desktop) { Modifier.cursor(MoveCursor).pointerInput(k, desktop) {
        if (desktop) {
            detectDragGestures(onDragStart = { state.start(k) }, onDragEnd = { state.end(k) }, onDragCancel = { state.cancel() }) { change, amount ->
                change.consume()
                state.dragOffset += amount.y
                state.dragX += amount.x
            }
        } else {
            detectDragGesturesAfterLongPress(onDragStart = { state.start(k) }, onDragEnd = { state.end(k) }, onDragCancel = { state.cancel() }) { change, amount ->
                change.consume()
                state.dragOffset += amount.y
            }
        }
    } }
    Box(
        Modifier
            .onGloballyPositioned {
                // positions mesurées hors glissement (l'élément glissé est décalé par graphicsLayer, sans effet ici)
                state.bounds[k] = it.positionInRoot().y to it.size.height
            }
            .zIndex(if (isDragging || k == state.settlingKey) 1f else 0f)
            .graphicsLayer {
                translationY = when {
                    isDragging -> state.dragOffset
                    k == state.settlingKey -> state.settle.value
                    else -> shift
                }
                if (desktop) translationX = if (isDragging) state.dragX else if (k == state.settlingKey) state.settleX.value else 0f
            },
    ) { content(handle, isDragging) }
}

/** Problème propre à un conteneur, écrit en tête de son contenu. */
@Composable
fun OwnIssueNote(issue: Issue) {
    val dc = Dc.c
    val color = if (issue.severity == Severity.ERROR) dc.danger else dc.warning
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(if (issue.severity == Severity.ERROR) Ic.Error else Ic.Warning, null, tint = color, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(issue.message, color = color, fontSize = 13.sp)
    }
}

@Composable
fun Badge(text: String, color: Color = Dc.c.brand) {
    if (LocalLegacy.current != null) {
        LegacyBadge(text, color.takeIf { it != Dc.c.brand })
        return
    }
    @Suppress("NAME_SHADOWING") val text = tr(text)
    Box(Modifier.clip(RoundedCornerShape(4.dp)).background(color).padding(horizontal = 5.dp, vertical = 1.dp)) {
        Text(text, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold, lineHeight = 13.sp)
    }
}

/** Ancienne interface : icônes des parties des paramètres, et celles ouvertes d'emblée. */
private val legacyGroupIcons = mapOf(
    "Fond d'écran" to "image-outline", "Aperçu des messages" to "chatbubbles-outline", "Appareils liés" to "phone-portrait-outline",
    "Instance Fluxer" to "globe-outline", "Données" to "folder-open-outline", "À propos" to "information-circle-outline",
    "Couleurs de l'interface" to "color-palette-outline", "Interface" to "phone-portrait-outline", "Éditeur" to "create-outline",
)
private val legacyOpenGroups = setOf("Appareils liés", "Couleurs de l'interface")

/** Field caption: sentence case, like Discord's current forms. */
@Composable
fun FieldLabel(text: String, modifier: Modifier = Modifier, required: Boolean = false, trailing: @Composable RowScope.() -> Unit = {}) {
    @Suppress("NAME_SHADOWING") val text = tr(text)
    val legacy = LocalLegacy.current != null
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        val labelColor = app.fluxerhooks.ui.theme.LocalStyleRules.current.color("label", "color")
        if (legacy) Text(text, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = labelColor ?: Dc.c.muted)
        else Text(text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = labelColor ?: Dc.c.headerSecondary)
        if (required) {
            // like Discohook: a small italic mark next to the label
            Spacer(Modifier.width(6.dp))
            Text(tr("requis"), fontSize = 12.sp, fontStyle = androidx.compose.ui.text.font.FontStyle.Italic, color = Dc.c.muted)
        }
        Spacer(Modifier.weight(1f))
        trailing()
    }
}

/** Error shown inside a dialog (toasts would be hidden behind it). */
@Composable
fun ErrorBox(message: String?) {
    @Suppress("NAME_SHADOWING") val message = message?.let { tr(it) }
    if (message.isNullOrBlank()) return
    val dc = Dc.c
    Row(
        Modifier
            .fillMaxWidth()
            .clip(Shapes.md)
            .background(dc.danger.copy(alpha = 0.12f))
            .border(BorderWidth, dc.danger.copy(alpha = 0.6f), Shapes.md)
            .padding(12.dp),
    ) {
        Icon(Ic.Error, null, tint = dc.danger, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(message, color = dc.text, fontSize = 14.sp, lineHeight = 18.sp)
    }
}

@Composable
fun Hint(text: String, modifier: Modifier = Modifier, color: Color = Dc.c.muted) {
    @Suppress("NAME_SHADOWING") val text = tr(text)
    if (LocalLegacy.current != null) Text(text, modifier = modifier, fontSize = 12.sp, lineHeight = 16.sp, color = color)
    else Text(text, modifier = modifier, fontSize = 13.sp, lineHeight = 17.sp, color = color)
}

// ── inputs ─────────────────────────────────────────────────────────────

/**
 * Discord-style text input. Keeps its own cursor state so the round-trip
 * through the Rust engine never makes the cursor jump.
 */
@Composable
fun DField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String?,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    singleLine: Boolean = true,
    minLines: Int = 1,
    maxLength: Int? = null,
    error: Issue? = null,
    keyboardType: KeyboardType = KeyboardType.Text,
    monospace: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
    leading: (@Composable () -> Unit)? = null,
    onDone: (() -> Unit)? = null,
    /** Message / place this field belongs to. */
    rich: RichTarget? = null,
    /** Message-writing field: shows the media, @ and emoji tools. */
    tools: Boolean = false,
    secret: Boolean = false,
    /** Fluxer refuse le message sans lui: "requis" next to the label, counter always shown. */
    required: Boolean = false,
    /** Chemin du document : « aller au problème » amène ici et place le curseur dans le champ. */
    navPath: String? = null,
    /** Texte que Fluxer affiche en markdown: shown live with its formatting. */
    markdown: MdLevel? = null,
) {
    @Suppress("NAME_SHADOWING") val label = label?.let { tr(it) }
    @Suppress("NAME_SHADOWING") val placeholder = placeholder?.let { tr(it) }
    val dc = Dc.c
    val mdTransform = remember(markdown, dc) { markdown?.let { MarkdownTransformation(it, dc) } }
    var tfv by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
    LaunchedEffect(value) {
        if (value != tfv.text) tfv = TextFieldValue(value, TextRange(value.length))
    }
    val latestOnChange by rememberUpdatedState(onValueChange)
    val richActions = LocalRichActions.current
    val focusRequester = remember { androidx.compose.ui.focus.FocusRequester() }
    val bringIntoView = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    if (navPath != null) {
        // Surveille la cible sans redémarrer quand on la consomme (sinon l'effet s'annulerait lui-même).
        LaunchedEffect(navPath) {
            androidx.compose.runtime.snapshotFlow { IssueNav.target }.collect { target ->
                if (target != navPath) return@collect
                IssueNav.target = null
                kotlinx.coroutines.delay(150) // boîtes en cours d'ouverture
                bringIntoView.bringIntoView()
                UserInput.started = true
                runCatching { focusRequester.requestFocus() }
            }
        }
    }
    val myId = remember { ++fieldIds }
    val active = remember(rich, label) {
        ActiveField(
            id = myId, label = label, rich = rich,
            text = { tfv.text },
            insert = { t ->
                val sel = tfv.selection
                val start = sel.min.coerceIn(0, tfv.text.length)
                val end = sel.max.coerceIn(0, tfv.text.length)
                val next = tfv.text.replaceRange(start, end, t)
                tfv = TextFieldValue(next, TextRange(start + t.length))
                latestOnChange(next)
            },
            focus = { runCatching { focusRequester.requestFocus() } },
        )
    }
    val count = remember(tfv.text) { tfv.text.fluxerLength() }
    val over = maxLength != null && count > maxLength
    val locked = LocalLocked.current
    var focused by remember { mutableStateOf(false) }
    // Champ multiligne : poignée en bas à droite pour l'agrandir vers le bas (resize: vertical).
    // Hauteur gardée par chemin du document le temps de la session ; jamais sous la hauteur d'origine.
    val density = androidx.compose.ui.platform.LocalDensity.current
    var forcedHeight by remember(navPath) { mutableStateOf(navPath?.let { textareaHeights[it] }) }
    var baseHeightPx by remember { mutableIntStateOf(0) }
    var currentHeightPx by remember { mutableIntStateOf(0) }
    // ancienne interface : champs de l'ancienne app (fond opposé au conteneur, bord coloré au focus)
    val lg = LocalLegacy.current
    val lgSurface2 = LocalLegacySurface2.current
    val css = app.fluxerhooks.ui.theme.LocalStyleRules.current
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(if (lg != null) 5.dp else 8.dp)) {
        // Without a label, the counter goes inside the field (no empty line above it).
        val showCounter = maxLength != null && (count > maxLength * 0.7 || over)
        if (label != null) {
            FieldLabel(label, required = required) {
                if (maxLength != null && (required || count > maxLength * 0.7 || over)) {
                    Text(
                        "$count/$maxLength", fontSize = if (lg != null) 11.sp else 12.sp, fontWeight = if (lg != null) FontWeight.Normal else FontWeight.SemiBold,
                        color = if (over) dc.danger else lg?.textFaint ?: dc.muted,
                    )
                }
            }
        }
        val isErr = error?.severity == Severity.ERROR
        BasicTextField(
            value = tfv,
            onValueChange = { nv ->
                val changed = nv.text != tfv.text
                tfv = nv
                if (changed) onValueChange(nv.text)
            },
            modifier = Modifier
                // Toucher le champ suffit à le déverrouiller (feuilles et dialogues sont d'autres fenêtres).
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                            UserInput.started = true
                        }
                    }
                }
                .focusProperties { canFocus = UserInput.started && !locked }
                .focusRequester(focusRequester)
                .onFocusChanged { focused = it.isFocused }
                .bringIntoViewRequester(bringIntoView),
            singleLine = singleLine,
            readOnly = locked,
            minLines = minLines,
            maxLines = if (singleLine) 1 else 30,
            keyboardOptions = KeyboardOptions(
                keyboardType = keyboardType,
                imeAction = if (onDone != null) androidx.compose.ui.text.input.ImeAction.Done else androidx.compose.ui.text.input.ImeAction.Default,
            ),
            keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { onDone?.invoke() }),
            textStyle = MaterialTheme.typography.bodyLarge.copy(
                color = css.color("input-text", "color") ?: dc.text,
                fontFamily = if (monospace) FontFamily.Monospace else FontFamily.Default,
                fontSize = if (monospace) 13.sp else css.size("input-text", "fontSize")?.sp ?: if (lg != null) 15.sp else 16.sp,
            ),
            cursorBrush = SolidColor(dc.brand),
            visualTransformation = when {
                secret -> androidx.compose.ui.text.input.PasswordVisualTransformation()
                mdTransform != null -> mdTransform
                else -> androidx.compose.ui.text.input.VisualTransformation.None
            },
            decorationBox = { inner ->
                val showTools = tools && rich != null && richActions != null
                val toolsLeft = LocalToolsLeft.current
                val fieldShape = css.size("input", "borderRadius")?.let { RoundedCornerShape(it.dp) } ?: if (lg != null) RoundedCornerShape(lg.radiusSm) else Shapes.md
                val idleBorder = css.color("input", "borderColor")
                Box(
                    Modifier
                        .fillMaxWidth()
                        .then(forcedHeight?.let { Modifier.heightIn(min = it) } ?: Modifier)
                        .then(if (lg != null) Modifier.heightIn(min = if (singleLine) 44.dp else 92.dp) else Modifier)
                        .onSizeChanged {
                            currentHeightPx = it.height
                            if (forcedHeight == null) baseHeightPx = it.height
                        }
                        .clip(fieldShape)
                        .background(css.color("input") ?: if (lg != null) (if (lgSurface2) lg.surface else lg.surface2) else dc.input)
                        .then(
                            if (lg != null) Modifier.border(1.5.dp, if (isErr || over) lg.danger else if (focused) lg.accent else idleBorder ?: Color.Transparent, fieldShape)
                            else Modifier.border(BorderWidth, if (isErr || over) dc.danger else if (focused) dc.accentFocus else idleBorder ?: dc.accent, fieldShape),
                        ),
                ) {
                    // Texte en haut à gauche ; outils d'écriture (fichier, mention, émoji) sur la même
                    // ligne, en haut à droite dans le champ (à gauche pour les gauchers : réglage).
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .then(if (lg != null && singleLine) Modifier.heightIn(min = 41.dp) else Modifier)
                            .padding(
                                start = if (showTools && toolsLeft) (if (lg != null) 6.dp else 4.dp) else if (lg != null) 12.dp else 16.dp,
                                end = if (showTools && !toolsLeft || lg != null && trailing != null) (if (lg != null) 6.dp else 4.dp) else if (lg != null) 12.dp else 16.dp,
                            ),
                        verticalAlignment = if (singleLine) Alignment.CenterVertically else Alignment.Top,
                    ) {
                        if (showTools && toolsLeft) {
                            InputTools(active, richActions!!)
                            Spacer(Modifier.width(if (lg != null) 8.dp else 4.dp))
                        }
                        if (leading != null) {
                            leading(); Spacer(Modifier.width(8.dp))
                        }
                        Box(
                            Modifier.weight(1f).padding(
                                top = if (lg != null) 10.dp else if (showTools) 10.dp else 11.dp,
                                bottom = if (!singleLine) 14.dp else if (lg != null) 10.dp else 11.dp,
                            ),
                        ) {
                            if (tfv.text.isEmpty() && placeholder != null) {
                                Text(
                                    placeholder, color = lg?.textFaint ?: dc.muted, fontSize = if (lg != null) 15.sp else 16.sp,
                                    maxLines = if (singleLine) 1 else 3, overflow = TextOverflow.Ellipsis,
                                )
                            }
                            inner()
                        }
                        if (label == null && showCounter) {
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "$count/$maxLength", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = if (over) dc.danger else dc.muted,
                                modifier = if (singleLine) Modifier else Modifier.padding(top = 13.dp),
                            )
                        }
                        if (trailing != null) {
                            Spacer(Modifier.width(4.dp)); trailing()
                        }
                        if (showTools && !toolsLeft) {
                            Spacer(Modifier.width(4.dp))
                            InputTools(active, richActions!!)
                        }
                    }
                    if (!singleLine) {
                        ResizeGrip(
                            Modifier.align(Alignment.BottomEnd),
                            onDrag = { dy ->
                                val next = with(density) { (currentHeightPx + dy).coerceAtLeast(baseHeightPx.toFloat()).toDp() }
                                forcedHeight = next
                                navPath?.let { textareaHeights[it] = next }
                            },
                            onReset = { forcedHeight = null; navPath?.let { textareaHeights.remove(it) } },
                        )
                    }
                }
            },
        )
        if (error != null) {
            Text(error.message, fontSize = 13.sp, lineHeight = 16.sp, color = if (isErr) dc.danger else dc.warning)
        }
    }
}

/**
 * Contenu verrouillé (fonction pas encore disponible sur Fluxer, sous « Coming Soon ») : les champs
 * ne prennent ni le focus ni la saisie.
 */
val LocalLocked = androidx.compose.runtime.staticCompositionLocalOf { false }

/** Writing tools (file, mention, emoji) on the left of text inputs (setting). */
val LocalToolsLeft = androidx.compose.runtime.staticCompositionLocalOf { false }

/** Hauteurs choisies avec la poignée des champs multiligne, par chemin du document. */
private val textareaHeights = mutableMapOf<String, androidx.compose.ui.unit.Dp>()

/** Outils d'écriture côte à côte, en haut du champ (sans en sortir). */
@Composable
private fun InputTools(active: ActiveField, richActions: RichActions) {
    if (LocalLegacy.current != null) {
        // ancienne app : boutons carrés dans le champ (FieldButton), en haut à droite
        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            app.fluxerhooks.ui.legacy.LegacyFieldButton("mci:image-plus-outline", tr("Importer un fichier ou un média"), { richActions.openImport(active) })
            app.fluxerhooks.ui.legacy.LegacyFieldButton("mci:at", tr("Mentionner"), { richActions.openMentions(active) })
            app.fluxerhooks.ui.legacy.LegacyFieldButton("happy-outline", tr("Emoji"), { richActions.openEmojis(active) })
        }
        return
    }
    Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        InputTool(Ic.Media, "Importer un fichier ou un média") { richActions.openImport(active) }
        InputTool(Ic.Mention, "Mentionner") { richActions.openMentions(active) }
        InputTool(Ic.Emoji, "Emoji") { richActions.openEmojis(active) }
    }
}

/**
 * Poignée de redimensionnement des champs multiligne (coin bas droit, comme un textarea) : glisser
 * vers le bas agrandit le champ, vers le haut le ramène (jamais sous sa hauteur d'origine) ;
 * double-touche ou double-clic : hauteur d'origine.
 */
@Composable
private fun ResizeGrip(modifier: Modifier, onDrag: (Float) -> Unit, onReset: () -> Unit) {
    val dc = Dc.c
    val latestDrag by rememberUpdatedState(onDrag)
    val latestReset by rememberUpdatedState(onReset)
    Box(
        modifier
            .size(26.dp)
            .cursor(ResizeVerticalCursor)
            .pointerInput(Unit) {
                detectVerticalDragGestures { change, dy -> change.consume(); latestDrag(dy) }
            }
            .pointerInput(Unit) { detectTapGestures(onDoubleTap = { latestReset() }) },
        contentAlignment = Alignment.BottomEnd,
    ) {
        LocalLegacy.current?.let { t ->
            // ancienne app : icône « drag-horizontal-variant » dans le coin
            Box(Modifier.padding(end = 2.dp, bottom = 2.dp).size(width = 22.dp, height = 18.dp), contentAlignment = Alignment.Center) {
                LIcon("drag-horizontal-variant", 16.dp, t.textFaint, mci = true)
            }
            return@Box
        }
        androidx.compose.foundation.Canvas(Modifier.padding(5.dp).size(10.dp)) {
            val c = dc.interactive.copy(alpha = 0.7f)
            val w = size.width
            val stroke = 1.5.dp.toPx()
            drawLine(c, androidx.compose.ui.geometry.Offset(w * 0.15f, w), androidx.compose.ui.geometry.Offset(w, w * 0.15f), stroke, androidx.compose.ui.graphics.StrokeCap.Round)
            drawLine(c, androidx.compose.ui.geometry.Offset(w * 0.6f, w), androidx.compose.ui.geometry.Offset(w, w * 0.6f), stroke, androidx.compose.ui.graphics.StrokeCap.Round)
        }
    }
}

@Composable
private fun InputTool(icon: ImageVector, description: String, onClick: () -> Unit) {
    val dc = Dc.c
    Box(
        Modifier.size(34.dp).clip(CircleShape).hand().clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, tr(description), tint = dc.interactive, modifier = Modifier.size(20.dp)) }
}

/** A [DField] bound to a JSON Pointer of the document. */
@Composable
fun PathField(
    vm: DocumentOps,
    path: String,
    value: String?,
    label: String?,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    singleLine: Boolean = true,
    minLines: Int = 1,
    maxLength: Int? = null,
    keyboardType: KeyboardType = KeyboardType.Text,
    trailing: (@Composable () -> Unit)? = null,
    leading: (@Composable () -> Unit)? = null,
    tools: Boolean = false,
    required: Boolean = false,
    markdown: MdLevel? = null,
) {
    DField(
        rich = Regex("^/messages/(\\d+)/").find(path)?.let { RichTarget(it.groupValues[1].toInt(), path) },
        tools = tools,
        required = required,
        markdown = markdown,
        value = value ?: "",
        onValueChange = { vm.setText(path, it) },
        label = label,
        modifier = modifier,
        placeholder = placeholder,
        singleLine = singleLine,
        minLines = minLines,
        maxLength = maxLength,
        error = issueAt(path),
        keyboardType = keyboardType,
        trailing = trailing,
        leading = leading,
        navPath = path,
    )
}

@Composable
fun DSwitch(title: String, checked: Boolean, onChange: (Boolean) -> Unit, subtitle: String? = null, enabled: Boolean = true) {
    if (LocalLegacy.current != null) {
        LegacyToggleRow(title, checked, onChange, subtitle, enabled = enabled)
        return
    }
    @Suppress("NAME_SHADOWING") val title = tr(title)
    @Suppress("NAME_SHADOWING") val subtitle = subtitle?.let { tr(it) }
    val dc = Dc.c
    Row(
        Modifier
            .fillMaxWidth()
            .clip(Shapes.sm)
            .hand(enabled).clickable(enabled = enabled) { onChange(!checked) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = if (enabled) dc.header else dc.muted)
            if (subtitle != null) Hint(subtitle)
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            enabled = enabled,
            modifier = Modifier.hand(enabled),
            colors = SwitchDefaults.colors(
                checkedTrackColor = dc.brand,
                checkedThumbColor = Color.White,
                checkedBorderColor = dc.brand,
                uncheckedTrackColor = dc.btnSecondary,
                uncheckedThumbColor = Color.White,
                uncheckedBorderColor = dc.btnSecondary,
            ),
        )
    }
}

/** Discord-style slider: round white thumb, rounded track (optional gradient). */
@Composable
fun DSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    trackBrush: androidx.compose.ui.graphics.Brush? = null,
) {
    val dc = Dc.c
    Slider(
        value = value,
        onValueChange = onValueChange,
        valueRange = valueRange,
        modifier = Modifier.hand(),
        thumb = {
            val legacy = LocalLegacy.current
            if (legacy != null) {
                Box(Modifier.size(24.dp).shadow(3.dp, CircleShape).clip(CircleShape).background(Color.White).padding(3.dp).clip(CircleShape).background(legacy.accent))
            } else {
                Box(
                    Modifier.size(22.dp).shadow(3.dp, CircleShape).clip(CircleShape).background(Color.White),
                )
            }
        },
        track = { st ->
            val span = (st.valueRange.endInclusive - st.valueRange.start).takeIf { it > 0f } ?: 1f
            val frac = ((st.value - st.valueRange.start) / span).coerceIn(0f, 1f)
            Box(
                Modifier.fillMaxWidth().height(if (LocalLegacy.current != null) 6.dp else 8.dp).clip(CircleShape)
                    .then(if (trackBrush != null) Modifier.background(trackBrush) else Modifier.background(dc.btnSecondary)),
            ) {
                if (trackBrush == null) Box(Modifier.fillMaxWidth(frac).fillMaxHeight().clip(CircleShape).background(dc.brand))
            }
        },
    )
}

/** Pill chips (single choice). */
@Composable
fun <T> Segmented(
    options: List<Pair<T, String>>,
    selected: T?,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    colorFor: ((T) -> Color)? = null,
    /** Pills by default; [ComponentShape] for Discord component choices. */
    shape: Shape = CircleShape,
) {
    if (LocalLegacy.current != null) {
        // ancienne app : contrôle segmenté ; pastilles colorées pour les styles de boutons
        if (colorFor == null && options.size <= 4) LegacySegmented(options, selected, onSelect, modifier)
        else FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((value, label) in options) LegacyChip(label, value == selected, { onSelect(value) }, color = colorFor?.invoke(value))
        }
        return
    }
    @Suppress("NAME_SHADOWING") val options = options.map { it.first to tr(it.second) }
    val dc = Dc.c
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((value, label) in options) {
            val sel = value == selected
            val active = colorFor?.invoke(value) ?: dc.brand
            Box(
                Modifier
                    .clip(shape)
                    .background(if (sel) active else app.fluxerhooks.ui.theme.LocalStyleRules.current.color("chip") ?: dc.btnSecondary)
                    .hand().clickable { onSelect(value) }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            ) {
                Text(label, color = if (sel) Color.White else dc.header, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
fun <T> DSelect(
    label: String?,
    options: List<Pair<T, String>>,
    selected: T?,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "Choisir…",
) {
    @Suppress("NAME_SHADOWING") val label = label?.let { tr(it) }
    @Suppress("NAME_SHADOWING") val placeholder = tr(placeholder)
    @Suppress("NAME_SHADOWING") val options = options.map { it.first to tr(it.second) }
    val dc = Dc.c
    var open by remember { mutableStateOf(false) }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (label != null) FieldLabel(label)
        Row(
            Modifier
                .fillMaxWidth()
                .clip(Shapes.md)
                .background(dc.input)
                .border(BorderWidth, dc.accent, Shapes.md)
                .hand().clickable { open = true }
                .padding(horizontal = 16.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val text = options.firstOrNull { it.first == selected }?.second
            Text(text ?: placeholder, color = if (text == null) dc.muted else dc.text, fontSize = 16.sp, modifier = Modifier.weight(1f), maxLines = 1)
            Icon(Ic.Select, null, tint = dc.interactive)
        }
    }
    DMenu(open, { open = false }, title = label) {
        options.forEachIndexed { i, (v, l) ->
            if (i > 0) MenuDivider()
            DMenuItem(l, if (v == selected) Ic.Check else null, { open = false; onSelect(v) })
        }
    }
}

/**
 * Les personnes sont des cercles. Sans image, [fallbackIndex] montre l'avatar par défaut de Fluxer
 * (`media/images/avatars/{n}.png`, choisi par `id % 6`, voir [defaultAvatarIndex]).
 */
@Composable
fun Avatar(url: String?, size: Dp, modifier: Modifier = Modifier, fallbackIndex: Int? = null) {
    if (url.isNullOrBlank() && fallbackIndex != null) {
        androidx.compose.foundation.Image(
            org.jetbrains.compose.resources.painterResource(defaultAvatars[fallbackIndex.mod(defaultAvatars.size)]), null,
            modifier.size(size).clip(CircleShape), contentScale = ContentScale.Crop,
        )
    } else {
        RemoteImage(url, modifier.size(size).clip(CircleShape).background(Dc.c.bgTertiary), ContentScale.Crop)
    }
}

private val defaultAvatars = listOf(
    Res.drawable.fluxer_avatar_0, Res.drawable.fluxer_avatar_1, Res.drawable.fluxer_avatar_2,
    Res.drawable.fluxer_avatar_3, Res.drawable.fluxer_avatar_4, Res.drawable.fluxer_avatar_5,
)

/** Avatar par défaut de Fluxer pour un ID (utilisateur, bot, webhook) : `id % 6` (AvatarUtils.ts). */
fun defaultAvatarIndex(id: String?): Int = id?.trim()?.toULongOrNull()?.rem(6u)?.toInt() ?: 0

/** Les choses (serveurs, apps, fichiers) ont les coins arrondis de Fluxer. */
@Composable
fun ThingIcon(icon: ImageVector, size: Dp = 40.dp, background: Color = Dc.c.brand, tint: Color = Color.White) {
    Box(Modifier.size(size).clip(RoundedCornerShape(size * 0.25f)).background(background), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(size * 0.55f))
    }
}

@Composable
fun DDialog(
    title: String,
    onDismiss: () -> Unit,
    confirmText: String? = null,
    onConfirm: (() -> Unit)? = null,
    confirmEnabled: Boolean = true,
    confirmKind: BtnKind = BtnKind.BRAND,
    dismissText: String = "Annuler",
    loading: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    @Suppress("NAME_SHADOWING") val title = tr(title)
    @Suppress("NAME_SHADOWING") val confirmText = confirmText?.let { tr(it) }
    @Suppress("NAME_SHADOWING") val dismissText = tr(dismissText)
    val dc = Dc.c
    AlertDialog(
        onDismissRequest = onDismiss,
        // la neige dépasse au-dessus de la fenêtre : place réservée dans la fenêtre du dialogue
        modifier = Modifier.padding(top = snowInset()).snowCap(Shapes.xl, key = "dialog"),
        containerColor = dc.bgFloating,
        titleContentColor = dc.header,
        textContentColor = dc.text,
        shape = Shapes.xl,
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp), content = content)
        },
        confirmButton = {
            if (confirmText != null && onConfirm != null) {
                DButton(confirmText, onConfirm, kind = confirmKind, enabled = confirmEnabled, loading = loading)
            }
        },
        dismissButton = { DButton(dismissText, onDismiss, kind = BtnKind.SECONDARY) },
    )
}

@Composable
fun ConfirmDialog(
    title: String,
    text: String,
    confirm: String = "Confirmer",
    danger: Boolean = true,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    @Suppress("NAME_SHADOWING") val title = tr(title)
    @Suppress("NAME_SHADOWING") val text = tr(text)
    @Suppress("NAME_SHADOWING") val confirm = tr(confirm)
    DDialog(
        title = title, onDismiss = onDismiss, confirmText = confirm,
        onConfirm = { onConfirm(); onDismiss() },
        confirmKind = if (danger) BtnKind.DANGER else BtnKind.BRAND,
    ) { Text(text, fontSize = 16.sp) }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, trailing: @Composable RowScope.() -> Unit = {}) {
    if (LocalLegacy.current != null) {
        LegacySectionLabel(text, modifier, trailing)
        return
    }
    @Suppress("NAME_SHADOWING") val text = tr(text)
    Row(modifier.fillMaxWidth().padding(top = 6.dp, start = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Dc.c.muted, modifier = Modifier.weight(1f))
        trailing()
    }
}

@Composable
fun AddRow(content: @Composable FlowRowScope.() -> Unit) {
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}

/** Paramètres du bureau : les groupes d'une page n'affichent pas leur titre (celui de la page suffit). */
val LocalHideGroupTitles = staticCompositionLocalOf { false }

/** Grouped settings list (Discord mobile "You" tab style). */
@Composable
fun SettingsGroup(title: String?, content: @Composable ColumnScope.() -> Unit) {
    // page des paramètres du bureau : son titre suffit
    if (LocalLegacy.current != null) {
        // ancienne app : une boîte à titre et icône, repliable comme dans ses paramètres
        if (LocalHideGroupTitles.current || title == null) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
            return
        }
        val key = "legacy-settings:$title"
        val open = boxOpenStates[key] ?: (title in legacyOpenGroups)
        LegacyBox(title, icon = legacyGroupIcons[title], open = open, onToggle = { boxOpenStates[key] = !open }, content = content)
        return
    }
    @Suppress("NAME_SHADOWING") val title = title?.takeUnless { LocalHideGroupTitles.current }?.let { tr(it) }
    Column(Modifier.fillMaxWidth()) {
        if (title != null) SectionTitle(title, Modifier.padding(bottom = 8.dp, start = 4.dp))
        Column(Modifier.fillMaxWidth().clip(Shapes.md).background(Dc.c.bgSecondary).border(app.fluxerhooks.ui.theme.BorderWidth, Dc.c.divider, Shapes.md), content = content)
    }
}

@Composable
fun SettingsRow(
    title: String,
    icon: ImageVector? = null,
    subtitle: String? = null,
    value: String? = null,
    danger: Boolean = false,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    @Suppress("NAME_SHADOWING") val title = tr(title)
    @Suppress("NAME_SHADOWING") val subtitle = subtitle?.let { tr(it) }
    @Suppress("NAME_SHADOWING") val value = value?.let { tr(it) }
    val dc = Dc.c
    LocalLegacy.current?.let { t ->
        Row(
            Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(t.radiusSm))
                .then(if (onClick != null) Modifier.hand().clickable(onClick = onClick) else Modifier)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (icon != null) AppIcon(icon, null, tint = if (danger) t.danger else t.textMuted, size = 20.dp)
            Column(Modifier.weight(1f)) {
                Text(title, color = if (danger) t.danger else t.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (subtitle != null) Text(subtitle, color = t.textMuted, fontSize = 12.sp, maxLines = 2, modifier = Modifier.padding(top = 2.dp))
            }
            if (value != null) Text(value, color = t.textMuted, fontSize = 14.sp)
            if (trailing != null) trailing()
            else if (onClick != null) LIcon("chevron-forward", 18.dp, t.textFaint)
        }
        return
    }
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.hand().clickable(onClick = onClick) else Modifier)
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = if (danger) dc.danger else dc.interactive, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(14.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, color = if (danger) dc.danger else dc.header, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            if (subtitle != null) Hint(subtitle)
        }
        if (value != null) Text(value, color = dc.muted, fontSize = 15.sp)
        if (trailing != null) trailing()
        else if (onClick != null) Icon(Ic.ChevronRight, null, tint = dc.interactive)
    }
}
