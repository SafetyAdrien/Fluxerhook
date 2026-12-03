// Historique d'édition (ancienne app : screens/HistorySheet.tsx) : chaque étape se restaure d'un
// toucher. L'éditeur repris de DiscoAppHooks garde un historique linéaire (sans les autres branches).
package app.fluxerhooks.ui.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.fluxerhooks.ui.*
import app.fluxerhooks.ui.theme.Dc
import app.fluxerhooks.ui.theme.Shapes
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

@Composable
fun HistorySheet(model: EditorModel, onDismiss: () -> Unit) {
    val dc = Dc.c
    val steps = remember(model.state, model.canUndo, model.canRedo) {
        runCatching { (Lenient.parseToJsonElement(model.historyJson()) as JsonArray).mapNotNull { it as? JsonObject } }.getOrDefault(emptyList()).reversed()
    }
    val list = rememberLazyListState()
    DSheet(onDismiss) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.85f).padding(horizontal = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Historique"), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                IconAction(Ic.Undo, "Annuler", { model.undo() }, enabled = model.canUndo)
                IconAction(Ic.Redo, "Rétablir", { model.redo() }, enabled = model.canRedo)
            }
            Hint("Touche une étape pour y revenir. Les étapes plus récentes restent disponibles jusqu'à la prochaine modification.")
            Spacer(Modifier.height(10.dp))
            LazyColumn(state = list, verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
                items(steps, key = { (it.long("offset") ?: 0).toString() + ":" + it.long("atMs") }) { s ->
                    val offset = s.long("offset") ?: 0
                    val current = offset == 0L
                    val future = offset > 0
                    Row(
                        Modifier.fillMaxWidth().clip(Shapes.md)
                            .background(if (current) dc.brand.copy(alpha = 0.15f) else dc.bgSecondary)
                            .border(app.fluxerhooks.ui.theme.BorderWidth, if (current) dc.brand else dc.divider, Shapes.md)
                            .hand(!current).clickable(enabled = !current) { model.goTo(offset) }
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(if (current) Ic.CheckCircle else if (future) Ic.Redo else Ic.Restore, null, tint = if (current) dc.brand else dc.interactive, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                when { current -> "État actuel"; future -> "Annulé (rétablissable)"; offset == -1L -> "Étape précédente"; else -> tr("Il y a {0} étapes", "0" to (-offset)) },
                                color = if (future) dc.muted else dc.header, fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                tr("{0} msg · {1} embed(s) · {2} caractères · ", "0" to (s.long("messages")), "1" to (s.long("embeds")), "2" to (s.long("chars"))) + previewTimeLabel(s.long("atMs") ?: 0),
                                color = dc.muted, fontSize = 12.sp,
                            )
                        }
                    }
                }
            }
        }
    }
}
