// Porté de DiscoAppHooks (ui/ColorPicker.kt) : même disposition, couleurs et icônes de Fluxer.
@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)

package app.fluxerhooks.ui

import app.fluxerhooks.ui.theme.sheetSnow


import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.clickable
import androidx.compose.material3.Icon
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.fluxerhooks.ui.theme.Dc
import app.fluxerhooks.ui.theme.Shapes
import kotlin.math.roundToInt

/** Couleurs de Fluxer : marque, statuts, lien, accent, puis la palette habituelle des rôles. */
private val fluxerSwatches = listOf(
    0x4641D9, 0x1DAF6B, 0xF6BB09, 0xEF4343, 0x6CCFF9, 0xBA5AF2, 0x9CA3B0, 0xFFFFFF, 0x000000,
).map { 0xFF000000L or it.toLong() }

private val roleSwatches = listOf(
    0x1ABC9C, 0x2ECC71, 0x3498DB, 0x9B59B6, 0xE91E63, 0xF1C40F, 0xE67E22, 0xE74C3C, 0x95A5A6, 0x607D8B,
    0x11806A, 0x1F8B4C, 0x206694, 0x71368A, 0xAD1457, 0xC27C0E, 0xA84300, 0x992D22, 0x979C9F, 0x546E7A,
).map { 0xFF000000L or it.toLong() }

private enum class Mode(val label: String) { HEX("HEX"), RGB("RGB"), HSL("HSL"), HSB("HSB"), CSS("CSS") }

private fun Long.toColor() = Color((this and 0xFFFFFFFFL).toInt())

private val colors: NativeColors get() = Native.colors ?: error("Couleurs du cœur indisponibles")

/** Damier derrière les couleurs translucides. */
private fun DrawScope.checker(cell: Float = 6.dp.toPx()) {
    val light = Color(0xFFCCCCCC)
    val dark = Color(0xFF999999)
    drawRect(light)
    var y = 0f
    var row = 0
    while (y < size.height) {
        var x = if (row % 2 == 0) 0f else cell
        while (x < size.width) {
            drawRect(dark, Offset(x, y), Size(cell, cell))
            x += cell * 2
        }
        y += cell; row++
    }
}

/** Feuille du bas, comme celles de DiscoAppHooks. */
@Composable
fun DSheet(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    // bureau : une fenêtre centrée au lieu d'une feuille qui monte du bas
    if (LocalDesktop.current) {
        DesktopDialog(onDismiss, content = content)
        return
    }
    val dc = Dc.c
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = dc.solid(dc.bgSecondaryAlt),
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        modifier = Modifier.sheetSnow(sheetState),
        dragHandle = { Box(Modifier.padding(top = 10.dp, bottom = 6.dp).size(36.dp, 4.dp).clip(CircleShape).background(dc.interactive.copy(alpha = 0.4f))) },
        content = content,
    )
}

/**
 * Sélecteur de couleur : carré saturation / luminosité, barres de teinte et d'opacité,
 * saisie HEX / RGB / HSL / HSB / CSS, favoris et récentes.
 * Sans [withAlpha], les couleurs sont sur 24 bits (embeds).
 */
@Composable
fun ColorPickerDialog(
    initial: Long?,
    onDismiss: () -> Unit,
    onPick: (Long?) -> Unit,
    withAlpha: Boolean = false,
    allowNone: Boolean = !withAlpha,
) {
    DSheet(onDismiss) {
        ColorPickerContent(initial, onDismiss, onPick, withAlpha, allowNone, Modifier.fillMaxHeight(0.94f).verticalScroll(rememberScrollState()))
    }
}

/** Contenu du sélecteur (dans la feuille du bas). */
@Composable
fun ColorPickerContent(
    initial: Long?,
    onDismiss: () -> Unit,
    onPick: (Long?) -> Unit,
    withAlpha: Boolean = false,
    allowNone: Boolean = !withAlpha,
    modifier: Modifier = Modifier,
) {
    val dc = Dc.c
    val settings = LocalSettings.current
    val toast = LocalToast.current
    // bureau : Appliquer / Annuler en icônes dans l'en-tête, aperçu carré, « aucune couleur » dans le
    // champ hexadécimal, favoris modifiables ; le téléphone garde sa disposition
    val desktop = LocalDesktop.current
    @Suppress("DEPRECATION")
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    val start = (initial ?: 0x4641D9L).let { if (withAlpha) it else 0xFF000000L or it }
    val startInfo = remember { colors.describe(start) }
    var h by remember { mutableFloatStateOf(startInfo.hsbH) }
    var s by remember { mutableFloatStateOf(startInfo.hsbS) }
    var b by remember { mutableFloatStateOf(startInfo.hsbB) }
    var a by remember { mutableIntStateOf(if (withAlpha) startInfo.alpha else 255) }
    var mode by remember { mutableStateOf(Mode.HEX) }

    val argb: Long = colors.hsb(h, s, b, a)
    val info = remember(argb) { colors.describe(argb) }
    /** Valeur rendue : 24 bits sauf pour un thème. */
    val outValue = if (withAlpha) argb else argb and 0xFFFFFF

    fun setArgb(c: Long) {
        val i = colors.describe(c and 0xFFFFFFFFL)
        // garde la teinte tant que la couleur est grise (teinte indéfinie)
        if (i.hsbS > 0f && i.hsbB > 0f) h = i.hsbH
        s = i.hsbS; b = i.hsbB
        if (withAlpha) a = i.alpha
    }

    run {
        Column(
            modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // ── en-tête : avant / après, valeur, favori
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (desktop) {
                    // aperçu carré (avant à gauche, après à droite), même arrondi
                    Row(Modifier.size(48.dp).clip(Shapes.md).border(app.fluxerhooks.ui.theme.BorderWidth, dc.divider, Shapes.md)) {
                        Box(Modifier.weight(1f).fillMaxHeight().drawBehind { checker(); drawRect(start.toColor()) })
                        Box(Modifier.weight(1f).fillMaxHeight().drawBehind { checker(); drawRect(argb.toColor()) })
                    }
                } else {
                    Row(Modifier.clip(Shapes.md).border(app.fluxerhooks.ui.theme.BorderWidth, dc.divider, Shapes.md)) {
                        Box(Modifier.size(44.dp).drawBehind { checker(); drawRect(start.toColor()) })
                        Box(Modifier.size(44.dp).drawBehind { checker(); drawRect(argb.toColor()) })
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(info.hex, color = dc.header, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, fontFamily = FontFamily.Monospace)
                    Text(info.cssName ?: info.cssRgb, color = dc.muted, fontSize = 13.sp)
                }
                if (settings != null) {
                    val fav = (argb and 0xFFFFFFFFL) in settings.favoriteColors
                    IconAction(
                        if (fav) Ic.StarFilled else Ic.Star, if (fav) "Retirer des favoris" else "Ajouter aux favoris",
                        { settings.toggleFavoriteColor(argb) }, tint = if (fav) dc.warning else dc.interactive, background = dc.bgSecondary,
                    )
                }
                Spacer(Modifier.width(6.dp))
                IconAction(Ic.Duplicate, "Copier", { clipboard.setText(AnnotatedString(info.hex)); toast(tr("{0} copié", "0" to (info.hex))) }, background = dc.bgSecondary)
                if (desktop) {
                    // séparateur, puis Annuler et Appliquer en icônes
                    Box(Modifier.padding(horizontal = 10.dp).size(1.dp, 26.dp).background(dc.interactive.copy(alpha = 0.35f)))
                    RoundIconButton(Ic.Close, "Annuler", background = Color(0xFFBEC1C8), tint = Color(0xFFA34B4B), onClick = onDismiss)
                    Spacer(Modifier.width(8.dp))
                    RoundIconButton(Ic.Check, "Appliquer", background = dc.btnSuccess, tint = Color.White) {
                        settings?.pushRecentColor(argb); onPick(outValue)
                    }
                }
            }

            // ── carré saturation / luminosité
            SvSquare(h, s, b) { ns, nb -> s = ns; b = nb }
            // ── teinte et opacité
            HueBar(h) { h = it }
            if (withAlpha) AlphaBar(argb, a) { a = it }

            // ── saisie précise
            Segmented(Mode.entries.map { it to it.label }, mode, { mode = it })
            when (mode) {
                Mode.HEX -> HexEditor(info.hex, withAlpha, onNone = if (desktop && allowNone) ({ onPick(null) }) else null) { colors.parse(it)?.let { c -> setArgb(c) } }
                Mode.RGB -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    fun rgb(r: Int, g: Int, bl: Int) = setArgb((a.toLong() shl 24) or (r.toLong() shl 16) or (g.toLong() shl 8) or bl.toLong())
                    val r = info.red; val g = info.green; val bl = info.blue
                    ChannelRow("R", r.toFloat(), 0f..255f, Brush.horizontalGradient(listOf(Color(0, g, bl), Color(255, g, bl)))) { rgb(it.roundToInt(), g, bl) }
                    ChannelRow("G", g.toFloat(), 0f..255f, Brush.horizontalGradient(listOf(Color(r, 0, bl), Color(r, 255, bl)))) { rgb(r, it.roundToInt(), bl) }
                    ChannelRow("B", bl.toFloat(), 0f..255f, Brush.horizontalGradient(listOf(Color(r, g, 0), Color(r, g, 255)))) { rgb(r, g, it.roundToInt()) }
                }
                Mode.HSL -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    fun hsl(hh: Float, ss: Float, ll: Float) = setArgb(colors.hsl(hh, ss, ll, a)).also { h = hh }
                    val hh = info.hslH; val ss = info.hslS; val ll = info.hslL
                    ChannelRow("H", hh, 0f..360f, hueBrush()) { hsl(it, ss, ll) }
                    ChannelRow("S", ss, 0f..100f, Brush.horizontalGradient(listOf(colors.hsl(hh, 0f, ll, 255).toColor(), colors.hsl(hh, 100f, ll, 255).toColor()))) { hsl(hh, it, ll) }
                    ChannelRow("L", ll, 0f..100f, Brush.horizontalGradient(listOf(Color.Black, colors.hsl(hh, ss, 50f, 255).toColor(), Color.White))) { hsl(hh, ss, it) }
                }
                Mode.HSB -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    ChannelRow("H", h, 0f..360f, hueBrush()) { h = it }
                    ChannelRow("S", s, 0f..100f, Brush.horizontalGradient(listOf(colors.hsb(h, 0f, b, 255).toColor(), colors.hsb(h, 100f, b, 255).toColor()))) { s = it }
                    ChannelRow("B", b, 0f..100f, Brush.horizontalGradient(listOf(Color.Black, colors.hsb(h, s, 100f, 255).toColor()))) { b = it }
                }
                Mode.CSS -> CssEditor(info, { clipboard.setText(it); toast(tr("{0} copié", "0" to (it.text))) }) { colors.parse(it)?.let { c -> setArgb(c) } }
            }

            // ── palettes
            if (settings != null && desktop) {
                FavoriteRow(settings, argb, copy = { hex -> clipboard.setText(AnnotatedString(hex)); toast(tr("{0} copié", "0" to hex)) }) { setArgb(it) }
                val recents = settings.recentColors
                if (recents.isNotEmpty()) SwatchRow("Récentes", recents, argb) { setArgb(it) }
            } else if (settings != null) {
                SwatchRow(
                    "Favoris", settings.favoriteColors, argb, emptyHint = "Touche ☆ pour garder une couleur ici. Appui long pour retirer.",
                    onLong = { settings.toggleFavoriteColor(it) },
                ) { setArgb(it) }
                val recents = settings.recentColors
                if (recents.isNotEmpty()) SwatchRow("Récentes", recents, argb) { setArgb(it) }
            }
            SwatchRow("Fluxer", fluxerSwatches, argb) { setArgb(it) }
            if (!desktop) SwatchRow("Rôles", roleSwatches, argb) { setArgb(it) }

            // ── actions (bureau : dans l'en-tête)
            if (!desktop) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (allowNone) DButton("Aucune", { onPick(null) }, kind = BtnKind.GHOST, small = true)
                Spacer(Modifier.weight(1f))
                DButton("Annuler", onDismiss, kind = BtnKind.SECONDARY)
                DButton("Appliquer", { settings?.pushRecentColor(argb); onPick(outValue) }, icon = Ic.Check)
            }
        }
    }
}

private fun hueBrush() = Brush.horizontalGradient((0..6).map { Color.hsv(it * 60f % 360f, 1f, 1f) })

@Composable
internal fun SvSquare(h: Float, s: Float, b: Float, onChange: (Float, Float) -> Unit) {
    val hueColor = Color.hsv(h.coerceIn(0f, 359.9f), 1f, 1f)
    val latest by rememberUpdatedState(onChange)
    fun update(o: Offset, size: IntSize) {
        latest((o.x / size.width).coerceIn(0f, 1f) * 100f, (1f - o.y / size.height).coerceIn(0f, 1f) * 100f)
    }
    Canvas(
        Modifier
            .fillMaxWidth()
            .aspectRatio(1.6f)
            .clip(Shapes.lg)
            .cursor(androidx.compose.ui.input.pointer.PointerIcon.Crosshair)
            .pointerInput(Unit) { detectTapGestures { update(it, size) } }
            .pointerInput(Unit) {
                detectDragGestures(onDragStart = { update(it, size) }) { change, _ -> change.consume(); update(change.position, size) }
            },
    ) {
        drawRect(Brush.horizontalGradient(listOf(Color.White, hueColor)))
        drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
        val c = Offset(s / 100f * size.width, (1f - b / 100f) * size.height)
        drawCircle(Color.Black.copy(alpha = 0.35f), radius = 13.dp.toPx(), center = c)
        drawCircle(Color.White, radius = 11.dp.toPx(), center = c, style = Stroke(3.dp.toPx()))
    }
}

@Composable
private fun GradientBar(fraction: Float, background: DrawScope.() -> Unit, onChange: (Float) -> Unit) {
    val latest by rememberUpdatedState(onChange)
    Box(
        Modifier
            .fillMaxWidth()
            .height(28.dp)
            .hand()
            .pointerInput(Unit) { detectTapGestures { latest((it.x / size.width).coerceIn(0f, 1f)) } }
            .pointerInput(Unit) {
                detectDragGestures(onDragStart = { latest((it.x / size.width).coerceIn(0f, 1f)) }) { change, _ ->
                    change.consume(); latest((change.position.x / size.width).coerceIn(0f, 1f))
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(Modifier.fillMaxWidth().height(14.dp).clip(CircleShape).drawBehind(background))
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val x = (maxWidth - 24.dp) * fraction.coerceIn(0f, 1f)
            Box(Modifier.offset(x = x).size(24.dp).shadow(3.dp, CircleShape).clip(CircleShape).background(Color.White))
        }
    }
}

@Composable
internal fun HueBar(h: Float, onChange: (Float) -> Unit) {
    val brush = hueBrush()
    GradientBar(h / 360f, { drawRect(brush) }) { onChange((it * 360f).coerceAtMost(359.9f)) }
}

@Composable
private fun AlphaBar(argb: Long, a: Int, onChange: (Int) -> Unit) {
    val solid = (argb or 0xFF000000L).toColor()
    GradientBar(a / 255f, { checker(4.dp.toPx()); drawRect(Brush.horizontalGradient(listOf(Color.Transparent, solid))) }) {
        onChange((it * 255).roundToInt())
    }
}

/** Un canal : nom, barre en dégradé, valeur exacte. */
@Composable
private fun ChannelRow(label: String, value: Float, range: ClosedFloatingPointRange<Float>, brush: Brush, onChange: (Float) -> Unit) {
    val dc = Dc.c
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = dc.headerSecondary, fontWeight = FontWeight.Bold, modifier = Modifier.width(22.dp))
        Box(Modifier.weight(1f)) {
            val span = range.endInclusive - range.start
            GradientBar((value - range.start) / span, { drawRect(brush) }) { onChange(range.start + it * span) }
        }
        Spacer(Modifier.width(10.dp))
        val shown = if (range.endInclusive > 100f && label != "H") value.roundToInt().toString() else num(value)
        DField(
            shown, { t -> t.replace(',', '.').toFloatOrNull()?.let { onChange(it.coerceIn(range.start, range.endInclusive)) } },
            null, modifier = Modifier.width(78.dp), keyboardType = KeyboardType.Decimal,
        )
    }
}

@Composable
private fun HexEditor(hex: String, withAlpha: Boolean, onNone: (() -> Unit)? = null, onParsed: (String) -> Unit) {
    val dc = Dc.c
    DField(
        hex,
        { t ->
            val clean = t.trim()
            if (clean.removePrefix("#").length in listOf(3, 6) + if (withAlpha) listOf(4, 8) else emptyList()) {
                onParsed(if (clean.startsWith("#")) clean else "#$clean")
            }
        },
        "Hexadécimal", monospace = true,
        placeholder = if (withAlpha) "#RRGGBBAA" else "#RRGGBB",
        // bureau : retirer la couleur (couleur par défaut des embeds de Fluxer), à droite du champ
        trailing = onNone?.let { none ->
            {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(1.dp, 20.dp).background(dc.divider))
                    Spacer(Modifier.width(4.dp))
                    IconAction(Ic.NoColor, "Retirer la couleur (couleur par défaut des embeds)", none, size = 36.dp)
                }
            }
        },
    )
}

/** Bouton rond plein (Appliquer / Annuler du sélecteur sur bureau). */
@Composable
private fun RoundIconButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, background: Color, tint: Color, onClick: () -> Unit) {
    app.fluxerhooks.ui.desktop.Tip(label) {
        Box(
            Modifier.size(40.dp).clip(CircleShape).background(background).hand().clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, tr(label), tint = tint, modifier = Modifier.size(20.dp)) }
    }
}

/**
 * Favoris (bureau) : « + » ajoute la couleur actuelle ; un clic droit sur une couleur l'utilise, la
 * remplace par la couleur actuelle, la copie, la déplace ou la retire.
 */
@Composable
private fun FavoriteRow(settings: SettingsModel, current: Long, copy: (String) -> Unit, onPick: (Long) -> Unit) {
    val dc = Dc.c
    val favs = settings.favoriteColors
    val cur = current and 0xFFFFFFFFL
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(tr("Favoris"), color = dc.headerSecondary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        if (favs.isEmpty()) Hint("Ajoute la couleur actuelle avec +. Clic droit sur une couleur pour la modifier ou la retirer.")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            favs.forEachIndexed { i, c ->
                var menu by remember { mutableStateOf(false) }
                val sel = (c and 0xFFFFFFFFL) == cur
                val hex = colors.describe(c and 0xFFFFFFFFL).hex
                Box {
                    Box(
                        Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .drawBehind { checker(); drawRect(c.toColor()) }
                            .border(if (sel) 3.dp else 1.dp, if (sel) dc.header else dc.divider, CircleShape)
                            .pointerInput(c) {
                                awaitPointerEventScope {
                                    while (true) {
                                        val e = awaitPointerEvent()
                                        if (e.type == androidx.compose.ui.input.pointer.PointerEventType.Press && e.buttons.isSecondaryPressed) {
                                            menu = true
                                            e.changes.forEach { it.consume() }
                                        }
                                    }
                                }
                            }
                            .hand().clickable { onPick(c) },
                    )
                    DMenu(menu, { menu = false }, title = hex) {
                        DMenuItem("Utiliser cette couleur", Ic.Check, { menu = false; onPick(c) })
                        DMenuItem("Remplacer par la couleur actuelle", Ic.Edit, {
                            menu = false
                            settings.setFavoriteColors(favs.mapIndexed { k, v -> if (k == i) cur else v }.filterIndexed { k, v -> k == i || v != cur })
                        }, enabled = !sel && cur !in favs)
                        DMenuItem(tr("Copier {0}", "0" to hex), Ic.Duplicate, { menu = false; copy(hex) })
                        DMenuItem("Déplacer vers la gauche", Ic.ChevronLeft, {
                            menu = false
                            settings.setFavoriteColors(favs.toMutableList().apply { add(i - 1, removeAt(i)) })
                        }, enabled = i > 0)
                        DMenuItem("Déplacer vers la droite", Ic.ChevronRight, {
                            menu = false
                            settings.setFavoriteColors(favs.toMutableList().apply { add(i + 1, removeAt(i)) })
                        }, enabled = i < favs.size - 1)
                        DMenuItem("Retirer des favoris", Ic.Delete, { menu = false; settings.setFavoriteColors(favs.filterIndexed { k, _ -> k != i }) }, danger = true)
                    }
                }
            }
            // ajouter la couleur actuelle
            // toujours là ; grisé quand la couleur actuelle est déjà un favori
            val canAdd = cur !in favs
            app.fluxerhooks.ui.desktop.Tip(if (canAdd) "Ajouter la couleur actuelle aux favoris" else "La couleur actuelle est déjà dans les favoris") {
                Box(
                    Modifier.size(34.dp).clip(CircleShape).border(1.dp, dc.interactive.copy(alpha = if (canAdd) 0.6f else 0.25f), CircleShape)
                        .hand(canAdd).clickable(enabled = canAdd) { settings.toggleFavoriteColor(cur) },
                    contentAlignment = Alignment.Center,
                ) { Icon(Ic.Add, tr("Ajouter la couleur actuelle aux favoris"), tint = dc.interactive.copy(alpha = if (canAdd) 1f else 0.35f), modifier = Modifier.size(18.dp)) }
            }
        }
    }
}

@Composable
private fun CssEditor(info: ColorInfo, copy: (AnnotatedString) -> Unit, onParsed: (String) -> Unit) {
    val dc = Dc.c
    var text by remember { mutableStateOf("") }
    val parsed = remember(text) { if (text.isBlank()) null else colors.parse(text) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        DField(
            text, { text = it; if (colors.parse(it) != null) onParsed(it) }, "Valeur CSS",
            placeholder = "rebeccapurple, rgb(70 65 217), hsl(242 70% 55%), 4604377…", monospace = true,
        )
        if (text.isNotBlank() && parsed == null) Hint("Valeur non reconnue.", color = dc.danger)
        val outputs = listOfNotNull(
            "HEX" to info.hex, "RGB" to info.cssRgb, "HSL" to info.cssHsl,
            "HSB" to "hsb(${num(info.hsbH)} ${num(info.hsbS)}% ${num(info.hsbB)}%)",
            "Entier (embed)" to info.intValue.toString(),
            info.cssName?.let { "Nom CSS" to it },
        )
        Column(Modifier.fillMaxWidth().clip(Shapes.md).background(dc.bgSecondary).border(app.fluxerhooks.ui.theme.BorderWidth, dc.divider, Shapes.md)) {
            outputs.forEachIndexed { i, (k, v) ->
                if (i > 0) HorizontalDivider(color = dc.divider)
                Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(k, color = dc.muted, fontSize = 13.sp, modifier = Modifier.width(110.dp))
                    Text(v, color = dc.header, fontFamily = FontFamily.Monospace, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    IconAction(Ic.Duplicate, tr("Copier {0}", "0" to (k)), { copy(AnnotatedString(v)) }, size = 36.dp)
                }
            }
        }
    }
}

/** Nombre à une décimale au plus (« 12.5 », « 40 »). */
private fun num(v: Float): String {
    val r = (v * 10f).roundToInt()
    val a = kotlin.math.abs(r)
    return (if (r < 0) "-" else "") + (a / 10) + (if (a % 10 == 0) "" else ".${a % 10}")
}

@Composable
private fun SwatchRow(title: String, colors: List<Long>, current: Long, emptyHint: String? = null, onLong: ((Long) -> Unit)? = null, onPick: (Long) -> Unit) {
    val dc = Dc.c
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(tr(title), color = dc.headerSecondary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        if (colors.isEmpty() && emptyHint != null) Hint(emptyHint)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (c in colors) {
                val sel = (c and 0xFFFFFFFFL) == (current and 0xFFFFFFFFL)
                Box(
                    Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .drawBehind { checker(); drawRect(c.toColor()) }
                        .border(if (sel) 3.dp else 1.dp, if (sel) dc.header else dc.divider, CircleShape)
                        .hand().combinedClickable(onClick = { onPick(c) }, onLongClick = onLong?.let { { it(c) } }),
                )
            }
        }
    }
}
