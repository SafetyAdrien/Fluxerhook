// Historique d'édition (ancienne app : screens/HistorySheet.tsx) : chaque étape dit ce qu'elle a
// fait et se restaure d'un toucher ; on peut vider l'historique. L'historique est linéaire : une
// nouvelle modification efface les étapes annulées.
package app.fluxerhooks.ui.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.fluxerhooks.ui.*
import app.fluxerhooks.ui.theme.Dc
import app.fluxerhooks.ui.theme.Shapes
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Une étape : `offset` < 0 annulable, 0 actuelle, > 0 rétablissable ; ce qu'elle a fait. */
data class HistoryEntry(
    val offset: Long,
    val atMs: Long,
    val messages: Long,
    val embeds: Long,
    val chars: Long,
    val kind: String,
    val label: String,
    val args: List<String>,
) {
    val current get() = offset == 0L
    val future get() = offset > 0

    /** Texte de l'étape, traduit. */
    fun text(): String = if (label.isBlank()) tr("Modification") else tr(label, *args.mapIndexed { i, a -> "$i" to a }.toTypedArray())

    fun summary(): String = tr("{0} msg · {1} embed(s) · {2} caractères", "0" to messages, "1" to embeds, "2" to chars)

    fun time(): String = formatFluxerTimestamp(atMs / 1000, "T")

    fun day(): String = formatFluxerTimestamp(atMs / 1000, "D")
}

/** Étapes, de la plus récente à la plus ancienne. */
fun historyEntries(model: EditorModel): List<HistoryEntry> =
    runCatching { (Lenient.parseToJsonElement(model.historyJson()) as JsonArray).mapNotNull { it as? JsonObject } }.getOrDefault(emptyList()).map {
        HistoryEntry(
            it.long("offset") ?: 0, it.long("atMs") ?: 0, it.long("messages") ?: 0, it.long("embeds") ?: 0, it.long("chars") ?: 0,
            it.str("kind").orEmpty(), it.str("label").orEmpty(),
            (it["args"] as? JsonArray).orEmpty().mapNotNull { a -> (a as? JsonPrimitive)?.content },
        )
    }.reversed()

/** Icône d'une étape selon ce qu'elle a fait. */
fun historyIcon(kind: String): ImageVector = when (kind) {
    "add" -> Ic.Add
    "remove" -> Ic.Delete
    "move" -> Ic.Select
    "restore" -> Ic.Restore
    "initial" -> Ic.Flag
    else -> Ic.Edit
}

@Composable
fun HistorySheet(model: EditorModel, onDismiss: () -> Unit) {
    val dc = Dc.c
    val steps = remember(model.state, model.canUndo, model.canRedo) { historyEntries(model) }
    val days = remember(steps) { steps.groupBy { it.day() }.toList() }
    val list = rememberLazyListState()
    var confirmClear by remember { mutableStateOf(false) }
    DSheet(onDismiss) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.85f).padding(horizontal = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Historique"), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                IconAction(Ic.Undo, "Annuler", { model.undo() }, enabled = model.canUndo)
                IconAction(Ic.Redo, "Rétablir", { model.redo() }, enabled = model.canRedo)
            }
            Hint("Touche une étape pour y revenir. Les étapes plus récentes restent disponibles jusqu'à la prochaine modification.")
            Spacer(Modifier.height(10.dp))
            LazyColumn(Modifier.weight(1f), state = list, verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(bottom = 12.dp)) {
                for ((day, items) in days) {
                    item(key = "d:$day") { SectionTitle(day, Modifier.padding(top = 6.dp)) }
                    items(items, key = { "${it.offset}:${it.atMs}" }) { s ->
                        Row(
                            Modifier.fillMaxWidth().clip(Shapes.md)
                                .background(if (s.current) dc.brand.copy(alpha = 0.15f) else dc.bgSecondary)
                                .border(app.fluxerhooks.ui.theme.BorderWidth, if (s.current) dc.brand else dc.divider, Shapes.md)
                                .hand(!s.current).clickable(enabled = !s.current) { model.goTo(s.offset) }
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                Modifier.size(34.dp).clip(Shapes.md).background(if (s.current) dc.brand else dc.bgTertiary),
                                contentAlignment = Alignment.Center,
                            ) { Icon(historyIcon(s.kind), null, tint = if (s.current) dc.brandText else dc.interactive, modifier = Modifier.size(18.dp)) }
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(s.text(), color = if (s.future) dc.muted else dc.header, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(s.time() + " · " + s.summary(), color = dc.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            when {
                                s.current -> Badge(tr("Actuel"))
                                s.future -> Text(tr("Annulé"), color = dc.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                else -> Icon(Ic.Restore, tr("Revenir à cette étape"), tint = dc.interactive, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
            if (steps.size > 1) {
                DButton("Vider l'historique", { confirmClear = true }, icon = Ic.Delete, kind = BtnKind.DANGER, modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp))
            }
        }
    }
    if (confirmClear) {
        ConfirmDialog(
            "Vider l'historique ?", "Le brouillon actuel est conservé et devient le nouveau point de départ.",
            confirm = "Vider", onConfirm = { model.clearHistory(); model.notice = Notice(true, tr("Historique vidé")) }, onDismiss = { confirmClear = false },
        )
    }
}
