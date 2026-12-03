// Porté de DiscoAppHooks (ui/DateTimePicker.kt) : même disposition, couleurs et icônes de Fluxer.
@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package app.fluxerhooks.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.fluxerhooks.ui.theme.Dc
import app.fluxerhooks.ui.theme.Shapes

/** Date et heure locales en cours de modification (mois de 0 à 11). */
private data class Moment(val year: Int, val month: Int, val day: Int, val hour: Int, val minute: Int) {
    fun toMillis(): Long = localMillis(year, month, day, hour, minute)
    fun utcDay(): Long = utcDayMillis(year, month, day)

    companion object {
        fun of(millis: Long): Moment = localDateParts(millis).let { Moment(it[0], it[1], it[2], it[3], it[4]) }
    }
}

private fun pad2(n: Int) = n.toString().padStart(2, '0')

/** Jour de la semaine local (0 = dimanche), comme les automatisations. */
fun localWeekday(ms: Long): Int {
    val p = localDateParts(ms)
    val days = utcDayMillis(p[0], p[1], p[2]) / 86_400_000L
    return (((days + 4) % 7 + 7) % 7).toInt() // 1er janvier 1970 : jeudi
}

/** ISO 8601 (champ `timestamp` des embeds). */
fun millisToIso(ms: Long): String = kotlin.time.Instant.fromEpochMilliseconds(ms).toString()
fun isoToMillis(iso: String): Long? = runCatching { kotlin.time.Instant.parse(iso).toEpochMilliseconds() }.getOrNull()

/**
 * Feuille date et heure des horodatages d'embed : aperçu tel que Fluxer l'affiche,
 * raccourcis, calendrier et horloge (24 h ou 12 h selon l'appareil).
 */
@Composable
fun DateTimePickerSheet(initialMillis: Long, onDismiss: () -> Unit, onPick: (Long) -> Unit) {
    DSheet(onDismiss) {
        DateTimePickerContent(initialMillis, onDismiss, onPick, Modifier.verticalScroll(rememberScrollState()))
    }
}

@Composable
fun DateTimePickerContent(initialMillis: Long, onDismiss: () -> Unit, onPick: (Long) -> Unit, modifier: Modifier = Modifier) {
    val dc = Dc.c
    val is24h = remember { is24HourClock() }
    var moment by remember { mutableStateOf(Moment.of(initialMillis)) }
    // Les raccourcis recréent les sélecteurs avec la nouvelle valeur.
    var generation by remember { mutableIntStateOf(0) }
    var tab by remember { mutableIntStateOf(0) } // 0 = date, 1 = heure

    Column(
        modifier.fillMaxWidth().padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(tr("Horodatage"), style = MaterialTheme.typography.titleLarge)
            // ── aperçu, comme Fluxer l'affiche
            val ms = moment.toMillis()
            Row(
                Modifier.fillMaxWidth().clip(Shapes.md).background(dc.bgSecondary).border(app.fluxerhooks.ui.theme.BorderWidth, dc.divider, Shapes.md).padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(40.dp).clip(Shapes.md).background(dc.brand.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
                    Icon(Ic.Clock, null, tint = dc.brand, modifier = Modifier.size(22.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(formatFluxerTimestamp(ms / 1000, "F"), color = dc.header, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                    Text(formatFluxerTimestamp(ms / 1000, "R"), color = dc.muted, fontSize = 13.sp)
                }
            }
            // ── raccourcis
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                fun preset(label: String, icon: ImageVector, millis: () -> Long) = label to (icon to millis)
                val presets = listOf(
                    preset("Maintenant", Ic.Now) { nowMs() },
                    preset("Dans 1 h", Ic.Later) { nowMs() + 3_600_000 },
                    preset("Demain 9:00", Ic.Morning) {
                        val t = localDateParts(nowMs() + 86_400_000L)
                        localMillis(t[0], t[1], t[2], 9, 0)
                    },
                    preset("Dans 1 semaine", Ic.Week) { nowMs() + 7 * 86_400_000L },
                )
                for ((label, pair) in presets) {
                    val (icon, millis) = pair
                    Row(
                        Modifier.clip(CircleShape).background(dc.btnSecondary)
                            .hand().clickable { moment = Moment.of(millis()); generation++ }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(icon, null, tint = dc.header, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(tr(label), color = dc.header, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            // ── date / heure
            Row(Modifier.fillMaxWidth().clip(CircleShape).background(dc.bgSecondary).padding(4.dp)) {
                val hour = if (is24h) moment.hour else (moment.hour % 12).let { if (it == 0) 12 else it }
                val timeText = pad2(hour) + ":" + pad2(moment.minute) + if (is24h) "" else if (moment.hour < 12) " AM" else " PM"
                for ((i, item) in listOf(
                    Triple("Date", Ic.Calendar, formatFluxerTimestamp(moment.toMillis() / 1000, "d")),
                    Triple("Heure", Ic.Clock, timeText),
                ).withIndex()) {
                    val sel = tab == i
                    Row(
                        Modifier.weight(1f).clip(CircleShape).background(if (sel) dc.brand else Color.Transparent)
                            .hand().clickable { tab = i }.padding(vertical = 10.dp),
                        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(item.second, null, tint = if (sel) dc.brandText else dc.interactive, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(item.third, color = if (sel) dc.brandText else dc.header, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1)
                    }
                }
            }
        }
        AnimatedContent(
            tab, label = "tab",
            transitionSpec = {
                val dir = if (targetState > initialState) 1 else -1
                (slideInHorizontally { it / 4 * dir } + fadeIn()) togetherWith (slideOutHorizontally { -it / 4 * dir } + fadeOut())
            },
        ) { t ->
            key(generation) {
                if (t == 0) DatePane(moment) { y, m, d -> moment = moment.copy(year = y, month = m, day = d) }
                else TimePane(moment, is24h) { h, mi -> moment = moment.copy(hour = h, minute = mi) }
            }
        }
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            DButton("Annuler", onDismiss, kind = BtnKind.SECONDARY, modifier = Modifier.weight(1f))
            DButton("Appliquer", { onPick(moment.toMillis()) }, icon = Ic.Check, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun DatePane(moment: Moment, onChange: (Int, Int, Int) -> Unit) {
    val dc = Dc.c
    val state = rememberDatePickerState(initialSelectedDateMillis = moment.utcDay(), initialDisplayMode = DisplayMode.Picker)
    LaunchedEffect(state.selectedDateMillis) {
        val sel = state.selectedDateMillis ?: return@LaunchedEffect
        val p = utcDayParts(sel)
        onChange(p[0], p[1], p[2])
    }
    CompositionLocalProvider(LocalContentColor provides dc.interactive) { DatePicker(
        state,
        modifier = Modifier.fillMaxWidth(),
        title = null,
        headline = null,
        showModeToggle = false,
        colors = DatePickerDefaults.colors(
            containerColor = Color.Transparent,
            weekdayContentColor = dc.muted,
            subheadContentColor = dc.headerSecondary,
            navigationContentColor = dc.interactive,
            yearContentColor = dc.text,
            currentYearContentColor = dc.brand,
            selectedYearContentColor = dc.brandText,
            selectedYearContainerColor = dc.brand,
            dayContentColor = dc.text,
            disabledDayContentColor = dc.muted,
            selectedDayContentColor = dc.brandText,
            selectedDayContainerColor = dc.brand,
            todayContentColor = dc.brand,
            todayDateBorderColor = dc.brand,
            dividerColor = dc.divider,
        ),
    ) }
}

@Composable
private fun TimePane(moment: Moment, is24h: Boolean, onChange: (Int, Int) -> Unit) {
    val dc = Dc.c
    val state = rememberTimePickerState(initialHour = moment.hour, initialMinute = moment.minute, is24Hour = is24h)
    LaunchedEffect(state.hour, state.minute) { onChange(state.hour, state.minute) }
    Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
        TimePicker(
            state,
            colors = TimePickerDefaults.colors(
                clockDialColor = dc.bgSecondary,
                clockDialSelectedContentColor = dc.brandText,
                clockDialUnselectedContentColor = dc.text,
                selectorColor = dc.brand,
                containerColor = dc.solid(dc.bgSecondaryAlt),
                periodSelectorBorderColor = dc.border,
                periodSelectorSelectedContainerColor = dc.brand,
                periodSelectorUnselectedContainerColor = Color.Transparent,
                periodSelectorSelectedContentColor = dc.brandText,
                periodSelectorUnselectedContentColor = dc.text,
                timeSelectorSelectedContainerColor = dc.brand,
                timeSelectorUnselectedContainerColor = dc.bgSecondary,
                timeSelectorSelectedContentColor = dc.brandText,
                timeSelectorUnselectedContentColor = dc.header,
            ),
        )
    }
}

/** Horodatage d'embed : bouton calendrier, valeur, « Maintenant », retirer. */
@Composable
fun TimestampField(iso: String?, onChange: (String?) -> Unit, error: String? = null) {
    val dc = Dc.c
    val millis = iso?.let(::isoToMillis)
    var picking by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FieldLabel("Horodatage")
        Row(
            Modifier.fillMaxWidth().clip(Shapes.md).background(dc.input).padding(start = 8.dp, top = 6.dp, bottom = 6.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconAction(Ic.Calendar, "Choisir la date et l'heure", { picking = true }, tint = dc.brand, size = 36.dp)
            Spacer(Modifier.width(6.dp))
            Text(
                millis?.let { formatFluxerTimestamp(it / 1000, "f") } ?: tr("Aucun"),
                color = if (millis != null) dc.text else dc.muted,
                modifier = Modifier.weight(1f).hand().clickable { picking = true },
            )
            DButton("Maintenant", { onChange(millisToIso(nowMs())) }, kind = BtnKind.SECONDARY, small = true)
            if (iso != null) IconAction(Ic.Close, "Retirer", { onChange(null) }, tint = dc.danger, size = 36.dp)
        }
        if (error != null) Text(error, color = dc.danger, fontSize = 12.sp)
    }
    if (picking) {
        DateTimePickerSheet(
            initialMillis = millis ?: nowMs(),
            onDismiss = { picking = false },
            onPick = { onChange(millisToIso(it)); picking = false },
        )
    }
}
