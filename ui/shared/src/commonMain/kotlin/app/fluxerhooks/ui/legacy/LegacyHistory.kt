package app.fluxerhooks.ui.legacy

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.fluxerhooks.ui.BtnKind
import app.fluxerhooks.ui.ConfirmDialog
import app.fluxerhooks.ui.editor.EditorModel
import app.fluxerhooks.ui.editor.Notice
import app.fluxerhooks.ui.editor.historyEntries
import app.fluxerhooks.ui.hand
import app.fluxerhooks.ui.tr

/* « Historique d'édition » de l'ancienne app (HistorySheet.tsx). */

private val KIND_ICON = mapOf(
    "edit" to "pencil-outline", "add" to "plus-circle-outline", "remove" to "minus-circle-outline", "move" to "swap-vertical",
    "restore" to "backup-restore", "import" to "tray-arrow-down", "backup" to "content-save-outline", "initial" to "flag-outline",
)

@Composable
internal fun LegacyHistoryPage(model: EditorModel, onClose: () -> Unit) {
    val t = lt
    val steps = remember(model.state, model.canUndo, model.canRedo) { historyEntries(model) }
    val days = remember(steps) { steps.groupBy { it.day() }.toList() }
    var confirmClear by remember { mutableStateOf(false) }
    LegacyPage("Historique d’édition", onClose) {
        item(key = "buttons") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LegacyButton("Annuler la modification", { model.undo() }, Modifier.weight(1f), iconName = "arrow-undo-outline", enabled = model.canUndo)
                LegacyButton("Rétablir la modification", { model.redo() }, Modifier.weight(1f), iconName = "arrow-redo-outline", enabled = model.canRedo)
            }
        }
        item(key = "hint") {
            Text(
                tr("Chaque modification de l’éditeur est enregistrée. Touche une étape pour y revenir : les étapes plus récentes restent disponibles jusqu’à la prochaine modification."),
                color = t.textMuted, fontSize = 12.sp, lineHeight = 17.sp,
            )
        }
        if (steps.size <= 1) {
            item(key = "empty") {
                Column(Modifier.fillMaxWidth().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LIcon("time-outline", 40.dp, t.textFaint)
                    Text(tr("Aucune modification"), color = t.text, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Text(tr("Les modifications apparaîtront ici dès que tu modifieras l’éditeur."), color = t.textMuted, fontSize = 13.sp)
                }
            }
        }
        for ((day, items) in days) {
            item(key = "d:$day") {
                Text(day.uppercase(), color = t.textMuted, fontWeight = FontWeight.ExtraBold, fontSize = 12.sp, letterSpacing = 0.4.sp, modifier = Modifier.padding(top = 6.dp))
            }
            items(items, key = { "${it.offset}:${it.atMs}" }) { e ->
                val shape = RoundedCornerShape(t.radiusSm)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .alpha(if (e.future) 0.62f else 1f)
                        .clip(shape)
                        .background(if (e.current) t.accentSoft else t.surface)
                        .border(if (e.current) 1.5.dp else 1.dp, if (e.current) t.accent else t.border, shape)
                        .hand(!e.current).clickable(enabled = !e.current) {
                            model.goTo(e.offset)
                            model.notice = Notice(true, tr("Revenu à : {0}", "0" to e.text()))
                        }
                        .padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(if (e.current) t.accent else t.surface2), contentAlignment = Alignment.Center) {
                        LIcon(KIND_ICON[e.kind] ?: "pencil-outline", 18.dp, if (e.current) t.onAccent else t.accent, mci = true)
                    }
                    Column(Modifier.weight(1f)) {
                        Text(e.text(), color = t.text, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(e.time() + " · " + e.summary(), color = t.textMuted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    when {
                        e.current -> Box(Modifier.clip(CircleShape).background(t.accent).padding(horizontal = 8.dp, vertical = 3.dp)) {
                            Text(tr("ACTUEL"), color = t.onAccent, fontWeight = FontWeight.ExtraBold, fontSize = 10.sp)
                        }
                        e.future -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            LIcon("redo-variant", 14.dp, t.textMuted, mci = true)
                            Text(tr("annulé"), color = t.textMuted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        }
                        else -> LIcon("backup-restore", 18.dp, t.textMuted, mci = true)
                    }
                }
            }
        }
        if (steps.size > 1) {
            item(key = "clear") {
                LegacyButton("Vider l’historique", { confirmClear = true }, Modifier.fillMaxWidth(), kind = BtnKind.DANGER, iconName = "trash-outline")
            }
        }
    }
    if (confirmClear) {
        ConfirmDialog(
            "Vider l’historique ?", "Le brouillon actuel est conservé et devient le nouveau point de départ.", confirm = "Vider",
            onConfirm = { model.clearHistory(); model.notice = Notice(true, tr("Historique vidé")) }, onDismiss = { confirmClear = false },
        )
    }
}
