package app.fluxerhooks.ui.legacy

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.fluxerhooks.ui.BtnKind
import app.fluxerhooks.ui.Ic
import app.fluxerhooks.ui.Severity
import app.fluxerhooks.ui.hand
import app.fluxerhooks.ui.tr

/* Composants de l'ancienne app (src/components/ui.tsx) : Box, Button, IconBtn, Badge, ToggleRow… */

/** Le conteneur parent est en `surface2` (SurfaceContext) : les champs prennent l'autre teinte. */
val LocalLegacySurface2 = staticCompositionLocalOf { false }

/** Thème de l'ancienne interface (seulement à l'intérieur de celle-ci). */
val lt: LegacyTokens
    @Composable get() = LocalLegacy.current ?: error("LegacyTokens hors de l'ancienne interface")

/** Icônes des écrans communs dans l'ancienne interface : leur équivalent Ionicons / Material Community. */
private val iconNames: Map<ImageVector, String> by lazy {
    mapOf(
        Ic.Expand to "chevron-down", Ic.Error to "alert-circle", Ic.Warning to "warning", Ic.Edit to "create-outline",
        Ic.Duplicate to "copy-outline", Ic.Delete to "trash-outline", Ic.More to "ellipsis-horizontal", Ic.Up to "arrow-up",
        Ic.Down to "arrow-down", Ic.ArrowUp to "arrow-up", Ic.ArrowDown to "arrow-down", Ic.Media to "mci:image-plus-outline",
        Ic.Mention to "mci:at", Ic.Emoji to "happy-outline", Ic.Select to "chevron-expand-outline", Ic.Check to "checkmark",
        Ic.ChevronRight to "chevron-forward", Ic.ChevronLeft to "chevron-back", Ic.Back to "mci:arrow-left",
        Ic.Undo to "mci:undo-variant", Ic.Redo to "mci:redo-variant", Ic.Send to "paper-plane", Ic.Preview to "eye-outline",
        Ic.Close to "close", Ic.Channel to "chatbox-outline", Ic.Import to "download-outline", Ic.Link to "link-outline",
        Ic.Share to "share-outline", Ic.Save to "save-outline", Ic.Reset to "refresh", Ic.Settings to "settings-sharp",
        Ic.Add to "add", Ic.Bot to "mci:robot-outline", Ic.Theme to "color-palette-outline", Ic.About to "information-circle-outline",
        Ic.Forum to "chatbubbles-outline", Ic.Key to "key-outline", Ic.LinkBreak to "unlink-outline", Ic.Refresh to "refresh",
        Ic.CloudDownload to "cloud-download-outline", Ic.Detect to "search", Ic.MediaChannel to "images-outline",
        Ic.Thread to "git-merge-outline", Ic.File to "document-text-outline", Ic.Calendar to "calendar-outline",
        Ic.Clock to "time-outline", Ic.Now to "flash-outline", Ic.Later to "time-outline", Ic.Paste to "clipboard-outline",
        Ic.CheckCircle to "checkmark-circle", Ic.Json to "code-slash-outline", Ic.Rename to "create-outline",
        Ic.Restore to "mci:history", Ic.History to "mci:history", Ic.Export to "share-outline", Ic.Search to "search",
        Ic.Voice to "volume-high-outline", Ic.Announcement to "megaphone-outline", Ic.Users to "people-outline",
        Ic.Shield to "shield-outline", Ic.Hash to "keypad-outline", Ic.Server to "server-outline", Ic.Files to "documents-outline",
        Ic.Image to "image-outline", Ic.Video to "videocam-outline", Ic.Audio to "musical-notes-outline",
        Ic.Upload to "cloud-upload-outline", Ic.EyeSlash to "eye-off-outline", Ic.Login to "log-in-outline",
        Ic.Logout to "log-out-outline", Ic.Sparkle to "sparkles-outline", Ic.Power to "power-outline",
        Ic.Bookmarks to "bookmarks-outline", Ic.PushPin to "pin-outline", Ic.Phone to "phone-portrait-outline",
        Ic.Desktop to "desktop-outline", Ic.Timer to "timer-outline", Ic.Play to "play-outline", Ic.Templates to "albums-outline",
        Ic.Language to "language-outline", Ic.Star to "star-outline", Ic.StarFilled to "star", Ic.Update to "arrow-up-circle-outline",
        Ic.Download to "download-outline", Ic.OpenPage to "open-outline", Ic.Tag to "pricetag-outline", Ic.Code to "code-slash-outline",
        Ic.Library to "mci:archive-outline", Ic.Automations to "mci:clock-fast", Ic.Account to "person-circle-outline",
        Ic.Webhook to "link", Ic.Message to "chatbubble-ellipses", Ic.Components to "grid-outline", Ic.CompV2 to "grid-outline",
        Ic.CompContainer to "browsers-outline", Ic.CompText to "text-outline", Ic.CompSection to "reorder-four-outline",
        Ic.CompGallery to "images-outline", Ic.CompSeparator to "remove-outline", Ic.CompFile to "attach",
        Ic.CompButtons to "hand-left-outline", Ic.CompSelect to "chevron-down-circle-outline", Ic.Backup to "mci:archive-outline",
        Ic.Grip to "reorder-three-outline", Ic.Wrench to "construct-outline", Ic.Chart to "stats-chart-outline",
        Ic.Crown to "ribbon-outline", Ic.Gif to "mci:file-gif-box", Ic.Synced to "cloud-done-outline", Ic.NoColor to "close-circle-outline", Ic.Folder to "folder-open-outline",
    )
}

/** Nom de l'ancienne icône d'une icône commune (null : pas d'équivalent, on garde Phosphor). */
fun legacyIconName(icon: ImageVector): String? = iconNames[icon]

/** Icône d'un widget commun : Phosphor dans l'interface actuelle, l'ancienne icône dans l'ancienne. */
@Composable
fun AppIcon(icon: ImageVector, description: String?, tint: Color, size: Dp, modifier: Modifier = Modifier) {
    val name = if (LocalLegacy.current != null) iconNames[icon] else null
    if (name != null) LIcon(name.removePrefix("mci:"), size, tint, modifier, mci = name.startsWith("mci:"))
    else Icon(icon, description, tint = tint, modifier = modifier.size(size))
}

/** Ancienne icône par son nom, « mci: » devant pour Material Community. */
@Composable
fun LNamedIcon(name: String, size: Dp, color: Color, modifier: Modifier = Modifier) =
    LIcon(name.removePrefix("mci:"), size, color, modifier, mci = name.startsWith("mci:"))

/* ── Box : conteneur repliable ───────────────────────────────────────────── */

@Composable
fun LegacyBox(
    title: String?,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: String? = null,
    accent: Color? = null,
    open: Boolean = true,
    onToggle: (() -> Unit)? = null,
    badge: String? = null,
    badgeContent: (@Composable () -> Unit)? = null,
    level: Int = 0,
    severity: Severity? = null,
    dragHandle: Modifier? = null,
    dragging: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    val t = lt
    val css = app.fluxerhooks.ui.theme.LocalStyleRules.current
    val surface2 = level % 2 == 1
    val shape = RoundedCornerShape(css.size("box", "borderRadius")?.dp ?: t.radius)
    val borderColor = when {
        dragging -> t.accent
        severity == Severity.ERROR -> t.danger
        severity == Severity.WARNING -> t.warning
        else -> css.color("box", "borderColor") ?: t.border
    }
    Column(
        modifier
            .fillMaxWidth()
            .then(if (dragging) Modifier.shadow(10.dp, shape, clip = false) else Modifier)
            .clip(shape)
            .background(if (surface2) css.color("box-nested") ?: t.surface2 else css.color("box") ?: t.surface)
            .border(if (severity != null || dragging) 1.dp else Dp.Hairline, borderColor, shape)
            .then(
                if (accent != null) Modifier.drawBehind {
                    drawRect(accent, size = Size(4.dp.toPx(), size.height))
                } else Modifier,
            ),
    ) {
        if (title != null) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .then(dragHandle ?: Modifier)
                    .then(if (onToggle != null) Modifier.hand().clickable(onClick = onToggle) else Modifier)
                    .padding(start = t.pad + (if (accent != null) 4.dp else 0.dp), end = t.pad, top = t.pad - 2.dp, bottom = t.pad - 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (onToggle != null) LIcon(if (open) "chevron-down" else "chevron-forward", 18.dp, t.textMuted)
                if (icon != null) LNamedIcon(icon, 18.dp, accent ?: t.accent)
                Column(Modifier.weight(1f)) {
                    Text(
                        tr(title), color = css.color("title", "color") ?: t.text, fontWeight = FontWeight.Bold,
                        fontSize = css.size("title", "fontSize")?.sp ?: 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            tr(subtitle), color = css.color("subtitle", "color") ?: t.textMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 1.dp),
                        )
                    }
                }
                // problème : le bord de la boîte se colore (l'en-tête garde sa place pour le titre)
                badgeContent?.invoke()
                if (badge != null) LegacyBadge(badge)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp), content = actions)
            }
        }
        if (open) {
            CompositionLocalProvider(LocalLegacySurface2 provides surface2, app.fluxerhooks.ui.LocalBoxLevel provides level + 1) {
                Column(
                    Modifier.fillMaxWidth().padding(start = t.pad, end = t.pad, bottom = t.pad, top = if (title != null) 0.dp else t.pad),
                    verticalArrangement = Arrangement.spacedBy(t.gap),
                    content = content,
                )
            }
        }
    }
}

/** Pastille (compteurs « 0/10 », état…). */
@Composable
fun LegacyBadge(text: String, color: Color? = null) {
    val t = lt
    Box(Modifier.clip(CircleShape).background(color ?: t.accentSoft).padding(horizontal = 8.dp, vertical = 2.dp)) {
        Text(tr(text), color = if (color != null) Color.White else t.accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
    }
}

/** Titre de section en capitales (SectionLabel). */
@Composable
fun LegacySectionLabel(text: String, modifier: Modifier = Modifier, right: @Composable RowScope.() -> Unit = {}) {
    val t = lt
    val css = app.fluxerhooks.ui.theme.LocalStyleRules.current
    Row(modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            tr(text).uppercase(), color = css.color("label", "color") ?: t.textMuted, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.8.sp,
            modifier = Modifier.weight(1f),
        )
        right()
    }
}

/* ── boutons ─────────────────────────────────────────────────────────────── */

@Composable
fun LegacyButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: BtnKind = BtnKind.SECONDARY,
    icon: ImageVector? = null,
    iconName: String? = null,
    enabled: Boolean = true,
    small: Boolean = false,
    loading: Boolean = false,
) {
    val t = lt
    val css = app.fluxerhooks.ui.theme.LocalStyleRules.current
    val bg = when (kind) {
        BtnKind.BRAND -> css.color("button-primary") ?: t.accent
        BtnKind.DANGER -> t.danger
        BtnKind.SUCCESS -> t.success
        BtnKind.SECONDARY -> css.color("button") ?: t.surface2
        BtnKind.GHOST -> Color.Transparent
    }
    val fg = when (kind) {
        BtnKind.BRAND -> t.onAccent
        BtnKind.DANGER, BtnKind.SUCCESS -> Color.White
        BtnKind.GHOST -> t.accent
        BtnKind.SECONDARY -> css.color("button-text", "color") ?: t.text
    }
    val active = enabled && !loading
    Row(
        modifier
            .heightIn(min = if (small) 34.dp else 44.dp)
            .alpha(if (enabled) 1f else 0.45f)
            .clip(RoundedCornerShape(css.size("button", "borderRadius")?.dp ?: t.radiusSm))
            .background(bg)
            .hand(active).clickable(enabled = active, onClick = onClick)
            .padding(horizontal = if (small) 10.dp else 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally),
    ) {
        val name = iconName ?: icon?.let { legacyIconName(it) }
        if (loading) CircularProgressIndicator(Modifier.size(18.dp), color = fg, strokeWidth = 2.dp)
        else if (name != null) LNamedIcon(name, if (name.startsWith("mci:")) (if (small) 17.dp else 19.dp) else if (small) 16.dp else 18.dp, fg)
        else if (icon != null) Icon(icon, null, tint = fg, modifier = Modifier.size(if (small) 16.dp else 18.dp))
        val label = tr(text)
        if (label.isNotEmpty()) {
            Text(label, color = fg, fontWeight = FontWeight.Bold, fontSize = if (small) 13.sp else 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Bouton rond à icône seule (IconBtn). */
@Composable
fun LegacyIconBtn(
    name: String,
    description: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    color: Color? = null,
    size: Dp = 20.dp,
) {
    val t = lt
    Box(
        Modifier.clip(CircleShape).alpha(if (enabled) 1f else 0.35f).hand(enabled).clickable(enabled = enabled, onClick = onClick).padding(7.dp),
        contentAlignment = Alignment.Center,
    ) { LNamedIcon(name, size, color ?: t.textMuted) }
}

/** Bouton carré dans un champ (outils d'écriture : FieldButton). */
@Composable
fun LegacyFieldButton(name: String, description: String, onClick: () -> Unit, active: Boolean = false, color: Color? = null) {
    val t = lt
    val normal = if (active) t.accentSoft else if (t.dark) Color.Black.copy(alpha = 0.22f) else Color.Black.copy(alpha = 0.07f)
    val shape = RoundedCornerShape(maxOf(6.dp, t.radiusSm - 2.dp))
    Box(
        Modifier
            .size(34.dp)
            .clip(shape)
            .background(normal)
            .then(if (active) Modifier.border(1.dp, t.accent.copy(alpha = 0.5f), shape) else Modifier)
            .hand().clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        LNamedIcon(name, if (name.startsWith("mci:")) 19.dp else 18.dp, color ?: if (active) t.accent else t.textMuted)
    }
}

/* ── interrupteurs, sélecteurs ───────────────────────────────────────────── */

/** Interrupteur Android de React Native : piste fine, pastille ronde colorée. */
@Composable
fun LegacySwitch(checked: Boolean, enabled: Boolean = true) {
    val t = lt
    val x by animateDpAsState(if (checked) 16.dp else 0.dp, label = "switch")
    Box(Modifier.size(width = 36.dp, height = 24.dp).alpha(if (enabled) 1f else 0.5f), contentAlignment = Alignment.CenterStart) {
        Box(Modifier.padding(horizontal = 2.dp).fillMaxWidth().height(14.dp).clip(CircleShape).background(if (checked) t.accentSoft else t.border))
        Box(Modifier.offset(x = x).size(20.dp).shadow(2.dp, CircleShape).clip(CircleShape).background(if (checked) t.accent else t.textFaint))
    }
}

/** Ligne à interrupteur (ToggleRow). */
@Composable
fun LegacyToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit, description: String? = null, icon: String? = null, enabled: Boolean = true) {
    val t = lt
    Row(
        Modifier.fillMaxWidth().heightIn(min = 44.dp).hand(enabled).clickable(enabled = enabled) { onChange(!checked) },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (icon != null) LNamedIcon(icon, 20.dp, t.textMuted)
        Column(Modifier.weight(1f)) {
            Text(tr(label), color = if (enabled) t.text else t.textMuted, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            if (!description.isNullOrBlank()) Text(tr(description), color = t.textMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
        }
        LegacySwitch(checked, enabled)
    }
}

/** Contrôle segmenté (Segmented) : une ligne de choix de même largeur. */
@Composable
fun <T> LegacySegmented(options: List<Pair<T, String>>, selected: T?, onSelect: (T) -> Unit, modifier: Modifier = Modifier, icons: List<String?>? = null) {
    val t = lt
    val surface2 = LocalLegacySurface2.current
    val css = app.fluxerhooks.ui.theme.LocalStyleRules.current
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(t.radiusSm)).background(css.color("segmented") ?: if (surface2) t.surface else t.surface2).padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        options.forEachIndexed { i, (value, label) ->
            val active = value == selected
            Row(
                Modifier
                    .weight(1f)
                    .heightIn(min = 36.dp)
                    .clip(RoundedCornerShape(maxOf(3.dp, t.radiusSm - 3.dp)))
                    .background(if (active) t.accent else Color.Transparent)
                    .hand().clickable { onSelect(value) }
                    .padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
            ) {
                icons?.getOrNull(i)?.let { LNamedIcon(it, 15.dp, if (active) t.onAccent else t.textMuted) }
                Text(tr(label), color = if (active) t.onAccent else t.textMuted, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Pastille à choisir (Chip). */
@Composable
fun LegacyChip(label: String, selected: Boolean, onClick: () -> Unit, color: Color? = null, icon: String? = null) {
    val t = lt
    val on = color ?: t.accent
    val css = app.fluxerhooks.ui.theme.LocalStyleRules.current
    Row(
        Modifier
            .heightIn(min = 32.dp)
            .clip(CircleShape)
            .background(if (selected) on else css.color("chip") ?: t.surface2)
            .border(1.dp, if (selected) on else t.border, CircleShape)
            .hand().clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (icon != null) LNamedIcon(icon, 14.dp, if (selected) t.onAccent else t.textMuted)
        Text(tr(label), color = if (selected) t.onAccent else t.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** Curseur avec libellé, valeur et boutons − / + (Slider). */
@Composable
fun LegacySlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    step: Float,
    onChange: (Float) -> Unit,
    format: (Float) -> String = { it.toString() },
    icon: String? = null,
) {
    val t = lt
    var width by remember { mutableIntStateOf(1) }
    var drag by remember { mutableStateOf<Float?>(null) }
    val shown = drag ?: value
    val ratio = ((shown - range.start) / (range.endInclusive - range.start)).coerceIn(0f, 1f)
    fun snap(v: Float) = (kotlin.math.round(kotlin.math.round(v / step) * step * 1000f) / 1000f).coerceIn(range.start, range.endInclusive)
    fun toValue(x: Float) = snap(range.start + (x / width).coerceIn(0f, 1f) * (range.endInclusive - range.start))
    val latest by rememberUpdatedState(onChange)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (icon != null) LNamedIcon(icon, 18.dp, t.textMuted)
            Text(tr(label), color = t.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text(format(shown), color = t.accent, fontWeight = FontWeight.ExtraBold, fontSize = 13.sp)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            LegacyIconBtn("remove", tr("Diminuer"), { latest(snap(value - step)) }, enabled = value > range.start, size = 16.dp)
            val density = LocalDensity.current
            Box(
                Modifier
                    .weight(1f)
                    .height(36.dp)
                    .onSizeChanged { width = it.width.coerceAtLeast(1) }
                    .pointerInput(Unit) {
                        detectTapGestures { latest(toValue(it.x)) }
                    }
                    .pointerInput(Unit) {
                        detectDragGestures(
                            onDragStart = { drag = toValue(it.x) },
                            onDragEnd = { drag?.let(latest); drag = null },
                            onDragCancel = { drag = null },
                        ) { change, _ -> change.consume(); drag = toValue(change.position.x) }
                    },
                contentAlignment = Alignment.CenterStart,
            ) {
                Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(t.surface2)) {
                    Box(Modifier.fillMaxWidth(ratio).fillMaxHeight().clip(CircleShape).background(t.accent))
                }
                val thumb = 24.dp
                val left = with(density) { (ratio * width).toDp() } - thumb / 2
                Box(
                    Modifier.offset(x = left.coerceAtLeast(0.dp)).size(thumb).shadow(3.dp, CircleShape).clip(CircleShape)
                        .background(Color.White).padding(3.dp).clip(CircleShape).background(t.accent),
                )
            }
            LegacyIconBtn("add", tr("Augmenter"), { latest(snap(value + step)) }, enabled = value < range.endInclusive, size = 16.dp)
        }
    }
}
