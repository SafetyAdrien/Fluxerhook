// Modèles : ceux intégrés et ceux de l'utilisateur (ancienne app, state/templates.ts), ouverts dans
// l'éditeur ; feuille dans la disposition de DiscoAppHooks.
package app.fluxerhooks.ui.editor

import app.fluxerhooks.ui.tr
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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

/** Icône d'un modèle (noms d'icônes de l'ancienne app → Phosphor). */
private fun templateIcon(name: String?): ImageVector = when (name) {
    "shield-checkmark-outline" -> Ic.Shield
    "megaphone-outline" -> Ic.Announcement
    "hand-left-outline" -> Ic.Wave
    "people-outline" -> Ic.Users
    "git-commit-outline" -> Ic.Commit
    "calendar-outline" -> Ic.Calendar
    "stats-chart-outline" -> Ic.Chart
    "construct-outline" -> Ic.Wrench
    else -> Ic.File
}

@Composable
fun TemplatesSheet(model: EditorModel, core: CoreApi, onDismiss: () -> Unit) {
    val dc = Dc.c
    val toast = LocalToast.current
    var list by remember { mutableStateOf(templates(core)) }
    var chosen by remember { mutableStateOf<JsonObject?>(null) }
    var saving by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<JsonObject?>(null) }
    DSheet(onDismiss) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.92f).padding(horizontal = 16.dp)) {
            Text(tr("Modèles"), style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(12.dp))
            DButton("Enregistrer l'éditeur comme modèle", { saving = true }, icon = Ic.Save, kind = BtnKind.SECONDARY, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(12.dp))
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
                val (mine, builtin) = list.partition { it.bool("builtin") != true }
                for ((title, items) in listOf("Mes modèles" to mine, "Modèles intégrés" to builtin)) {
                    if (items.isEmpty()) continue
                    item(key = "h-$title") { Text(tr(title).uppercase(), color = dc.muted, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp)) }
                    items(items, key = { it.str("id").orEmpty() }) { t ->
                        Row(
                            Modifier.fillMaxWidth().clip(Shapes.md).background(dc.bgSecondary).border(app.fluxerhooks.ui.theme.BorderWidth, dc.divider, Shapes.md).hand().clickable { chosen = t }
                                .padding(start = 12.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ThingIcon(templateIcon(t.str("icon")), 40.dp)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(app.fluxerhooks.ui.templateName(t), color = dc.header, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    listOfNotNull(app.fluxerhooks.ui.templateDescription(t)?.takeIf { it.isNotBlank() }, tr("{0} message(s)", "0" to (t.long("messageCount") ?: 0))).joinToString(" · "),
                                    color = dc.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (t.bool("builtin") != true) IconAction(Ic.Delete, "Supprimer", { confirmDelete = t }, tint = dc.danger, size = 36.dp)
                        }
                    }
                }
            }
        }
    }
    chosen?.let { t ->
        val id = t.str("id").orEmpty()
        DDialog(app.fluxerhooks.ui.templateName(t), { chosen = null }, confirmText = "Remplacer les messages", onConfirm = {
            model.tryApply { core.loadTemplate(id, false) }?.let(toast) ?: run { chosen = null; onDismiss() }
        }) {
            Hint("Les messages de l'éditeur sont remplacés par ceux du modèle (annulable avec ↶). Les destinations sont gardées.")
            DButton("Ajouter à la suite", {
                model.tryApply { core.loadTemplate(id, true) }?.let(toast) ?: run { chosen = null; onDismiss() }
            }, kind = BtnKind.SECONDARY, modifier = Modifier.fillMaxWidth())
        }
    }
    if (saving) {
        var name by remember { mutableStateOf("") }
        var description by remember { mutableStateOf("") }
        DDialog("Nouveau modèle", { saving = false }, confirmText = "Enregistrer", onConfirm = {
            runCatching { core.saveTemplate(name, description) }.onSuccess { toast("Modèle enregistré") }
            list = templates(core); saving = false
        }) {
            DField(name, { name = it }, "Nom", placeholder = "Mon modèle", maxLength = 60)
            DField(description, { description = it }, "Description", placeholder = "À quoi il sert", maxLength = 120)
            Hint("Les messages de l'éditeur sont enregistrés sans fichiers joints ni destinations.")
        }
    }
    confirmDelete?.let { t ->
        ConfirmDialog(tr("Supprimer « {0} » ?", "0" to t.str("name")), "Le modèle sera supprimé.", confirm = "Supprimer",
            onConfirm = { runCatching { core.deleteTemplate(t.str("id").orEmpty()) }; list = templates(core) }, onDismiss = { confirmDelete = null })
    }
}

private fun templates(core: CoreApi): List<JsonObject> =
    runCatching { (Lenient.parseToJsonElement(core.templatesJson()) as JsonArray).mapNotNull { it as? JsonObject } }.getOrDefault(emptyList())
