// Automatisations (envois programmés), reprises de l'ancienne app (screens/AutomationsPanel.tsx),
// dans la disposition et l'apparence des autres écrans.
@file:OptIn(ExperimentalLayoutApi::class)

package app.fluxerhooks.ui.profile

import app.fluxerhooks.ui.tr
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.fluxerhooks.ui.*
import app.fluxerhooks.ui.editor.EditorModel
import app.fluxerhooks.ui.editor.describe
import app.fluxerhooks.ui.theme.Dc
import app.fluxerhooks.ui.theme.Shapes
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

private val WEEKDAYS = listOf("Dim", "Lun", "Mar", "Mer", "Jeu", "Ven", "Sam")
private val INTERVALS = listOf(15, 30, 60, 120, 360, 720, 1440, 10080)

private fun intervalLabel(m: Int) = when {
    m < 60 -> tr("{0} min", "0" to (m))
    m < 1440 -> "${m / 60} h"
    m == 1440 -> tr("1 jour")
    else -> tr("1 semaine")
}

private fun objects(json: String) = runCatching { (Lenient.parseToJsonElement(json) as JsonArray).mapNotNull { it as? JsonObject } }.getOrDefault(emptyList())

/** Programmation lisible (« Chaque jour à 09:00 »…). */
private fun describeSchedule(a: JsonObject): String {
    val s = a["schedule"] as? JsonObject ?: return ""
    val at = s.str("at")?.let(::isoToMillis)
    val time = at?.let { formatFluxerTimestamp(it / 1000, "t") }.orEmpty()
    return when (s.str("kind")) {
        "once" -> tr("Une fois, {0}", "0" to (at?.let { formatFluxerTimestamp(it / 1000, "f") } ?: "?"))
        "interval" -> tr("Toutes les {0}", "0" to intervalLabel((s["everyMinutes"] as? JsonPrimitive)?.intOrNull ?: 60))
        "weekly" -> {
            val days = (s["weekdays"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.intOrNull }?.sorted().orEmpty()
            tr("Chaque {0} à {1}", "0" to days.joinToString(", ") { tr(WEEKDAYS.getOrElse(it) { "?" }).lowercase() }, "1" to time)
        }
        else -> tr("Chaque jour à {0}", "0" to (time))
    }
}

/** Liste des automatisations, avec l'éditeur d'une automatisation. */
@Composable
fun AutomationsContent(core: CoreApi, editor: EditorModel) {
    val dc = Dc.c
    val scope = rememberCoroutineScope()
    val toast = LocalToast.current
    var list by remember { mutableStateOf(objects(core.automationsJson())) }
    var log by remember { mutableStateOf(objects(core.automationLogJson())) }
    var editing by remember { mutableStateOf<JsonObject?>(null) }
    var creating by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf<JsonObject?>(null) }
    fun reload() { list = objects(core.automationsJson()); log = objects(core.automationLogJson()) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(5000); reload() } }

    if (creating || editing != null) {
        AutomationEditor(core, editor, editing) { creating = false; editing = null; reload() }
        return
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth().clip(Shapes.md).background(dc.brand.copy(alpha = 0.12f)).padding(10.dp)) {
            Icon(Ic.About, null, tint = dc.brand, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Hint(
                "Les envois partent de cet appareil. Android vérifie en arrière-plan environ toutes les 15 minutes ; avec des appareils liés, un seul appareil envoie chaque automatisation.",
                color = dc.text,
            )
        }
        DButton("Nouvelle automatisation", { creating = true }, icon = Ic.Add, modifier = Modifier.fillMaxWidth())
        if (list.isEmpty()) {
            Column(Modifier.fillMaxWidth().padding(vertical = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                ThingIcon(Ic.Timer, 64.dp, dc.bgSecondary, dc.interactive)
                Spacer(Modifier.height(12.dp))
                Text(tr("Aucune automatisation"), style = MaterialTheme.typography.titleMedium)
                Hint("Programme l'envoi d'une sauvegarde ou d'un modèle : une fois, à intervalle, chaque jour ou chaque semaine.", Modifier.padding(top = 4.dp))
            }
        }
        for (a in list) key(a.str("id")) {
            val id = a.str("id").orEmpty()
            val enabled = a.bool("enabled") == true
            Column(
                Modifier.fillMaxWidth().clip(Shapes.md).background(dc.bgSecondary)
                    .border(app.fluxerhooks.ui.theme.BorderWidth, if (enabled) dc.brand else dc.divider, Shapes.md).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Ic.Timer, null, tint = if (enabled) dc.brand else dc.muted, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(a.str("name").orEmpty(), color = dc.header, fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.weight(1f))
                    Switch(
                        enabled, { v -> runCatching { core.toggleAutomation(id, v) }; reload() }, modifier = Modifier.hand(),
                        colors = SwitchDefaults.colors(checkedTrackColor = dc.brand, checkedThumbColor = dc.brandText, checkedBorderColor = dc.brand),
                    )
                }
                Text(describeSchedule(a), color = dc.text, fontSize = 13.sp)
                val next = a.str("nextRun")?.let(::isoToMillis)
                Text(
                    (if (enabled && next != null) tr("Prochain envoi : {0}", "0" to formatFluxerTimestamp(next / 1000, "f")) else tr("En pause")) +
                        tr(" · {0} exécution(s)", "0" to (a.long("runs") ?: 0)),
                    color = dc.muted, fontSize = 12.sp,
                )
                a.str("lastResult")?.let { Text(tr("Dernier : {0}", "0" to (it)), color = dc.muted, fontSize = 12.sp) }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    DButton("Lancer", {
                        busy = id
                        scope.launch {
                            val r = try { core.runAutomationNow(id) } catch (e: CoreException) { describe(e) }
                            busy = null; toast(r); reload()
                        }
                    }, icon = Ic.Play, small = true, loading = busy == id, kind = BtnKind.SECONDARY)
                    DButton("Modifier", { editing = a }, icon = Ic.Edit, small = true, kind = BtnKind.SECONDARY)
                    Spacer(Modifier.weight(1f))
                    IconAction(Ic.Delete, "Supprimer", { confirmDelete = a }, tint = dc.danger, size = 36.dp)
                }
            }
        }
        if (log.isNotEmpty()) {
            DBox("automation-log", "Historique", subtitle = "${log.size}") {
                for (l in log.take(20)) {
                    val at = l.str("at")?.let(::isoToMillis)
                    Text("${at?.let { previewTimeLabel(it) } ?: ""} · ${l.str("name")} — ${l.str("result")}", color = dc.muted, fontSize = 12.sp)
                }
            }
        }
    }
    confirmDelete?.let { a ->
        ConfirmDialog(tr("Supprimer « {0} » ?", "0" to a.str("name")), "L'automatisation ne sera plus envoyée.", confirm = "Supprimer",
            onConfirm = { runCatching { core.deleteAutomation(a.str("id").orEmpty()) }; reload() }, onDismiss = { confirmDelete = null })
    }
}

@Composable
private fun AutomationEditor(core: CoreApi, editor: EditorModel, initial: JsonObject?, onDone: () -> Unit) {
    val dc = Dc.c
    val toast = LocalToast.current
    val schedule = initial?.get("schedule") as? JsonObject
    val backups = remember { objects(core.backupsJson()) }
    val templates = remember { objects(core.templatesJson()) }
    var name by remember { mutableStateOf(initial?.str("name").orEmpty()) }
    var source by remember {
        mutableStateOf((initial?.get("source") as? JsonObject)?.let { "${it.str("kind")}:${it.str("id")}" })
    }
    val currentTargets = editor.activeTargets().map { it.url }
    var useCurrent by remember { mutableStateOf(initial?.let { (it["targets"] as? JsonArray)?.isNotEmpty() == true } ?: true) }
    var kind by remember { mutableStateOf(schedule?.str("kind") ?: "daily") }
    var at by remember { mutableStateOf(schedule?.str("at")?.let(::isoToMillis) ?: (nowMs() + 3_600_000)) }
    var every by remember { mutableIntStateOf((schedule?.get("everyMinutes") as? JsonPrimitive)?.intOrNull ?: 60) }
    var days by remember {
        mutableStateOf((schedule?.get("weekdays") as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.intOrNull }?.toSet() ?: setOf(localWeekday(nowMs())))
    }
    var error by remember { mutableStateOf<String?>(null) }
    var picking by remember { mutableStateOf(false) }
    val options = backups.map { "backup:${it.str("id")}" to tr("Sauvegarde · {0}", "0" to (it.str("name"))) } +
        templates.map { "template:${it.str("id")}" to tr("Modèle · {0}", "0" to (it.str("name"))) }
    Column(
        Modifier.fillMaxWidth().clip(Shapes.md).background(dc.bgSecondary).border(app.fluxerhooks.ui.theme.BorderWidth, dc.divider, Shapes.md).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(if (initial != null) tr("Modifier l'automatisation") else tr("Nouvelle automatisation"), style = MaterialTheme.typography.titleMedium)
        ErrorBox(error)
        DField(name, { name = it.take(60) }, "Nom", placeholder = "Ex : Rappel du règlement", maxLength = 60)
        DSelect("Messages à envoyer", options, source, { source = it }, placeholder = "Choisir une sauvegarde ou un modèle")
        if (options.isEmpty()) Hint("Crée d'abord une sauvegarde (onglet Sauvegardes).")
        DSwitch(
            "Utiliser les destinations actuelles", useCurrent, { useCurrent = it },
            subtitle = if (useCurrent) tr("{0} destination(s) de l'éditeur", "0" to (currentTargets.size)) else "Webhooks enregistrés dans la sauvegarde",
        )
        Segmented(listOf("once" to "Une fois", "interval" to "Intervalle", "daily" to "Jour", "weekly" to "Semaine"), kind, { kind = it })
        FieldLabel(if (kind == "once") "Date et heure" else if (kind == "interval") "Premier envoi" else "Heure (et date de début)")
        Row(
            Modifier.fillMaxWidth().clip(Shapes.md).background(dc.input).hand().clickable { picking = true }.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Ic.Calendar, null, tint = dc.brand, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Text(formatFluxerTimestamp(at / 1000, "f"), color = dc.text)
        }
        if (kind == "interval") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (m in INTERVALS) Chip(intervalLabel(m), every == m) { every = m }
            }
        }
        if (kind == "weekly") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                WEEKDAYS.forEachIndexed { i, d -> Chip(d, i in days) { days = if (i in days) days - i else days + i } }
            }
        }
        Hint("Variables dans les messages : {date}, {heure}, {jour}, {compteur} (numéro d'envoi), {timestamp} (date affichée par Fluxer).")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DButton("Annuler", onDone, kind = BtnKind.SECONDARY, modifier = Modifier.weight(1f))
            DButton("Enregistrer", {
                val src = source ?: return@DButton
                val (k, id) = src.split(":", limit = 2).let { it[0] to it.getOrElse(1) { "" } }
                val targets = if (useCurrent) currentTargets else emptyList()
                if (k == "template" && targets.isEmpty()) {
                    error = "Un modèle n'a pas de destination : garde « destinations actuelles » activé."; return@DButton
                }
                val json = JsonObject(
                    mapOf(
                        "id" to JsonPrimitive(initial?.str("id").orEmpty()),
                        "name" to JsonPrimitive(name.trim().ifEmpty { "Automatisation" }),
                        "enabled" to JsonPrimitive(true),
                        "source" to JsonObject(mapOf("kind" to JsonPrimitive(k), "id" to JsonPrimitive(id))),
                        "targets" to JsonArray(targets.map(::JsonPrimitive)),
                        "schedule" to JsonObject(
                            mapOf(
                                "kind" to JsonPrimitive(kind),
                                "at" to JsonPrimitive(millisToIso(at)),
                                "everyMinutes" to JsonPrimitive(every),
                                "weekdays" to JsonArray(days.sorted().map(::JsonPrimitive)),
                            ),
                        ),
                        "runs" to JsonPrimitive(0),
                    ),
                )
                try {
                    core.saveAutomation(json.toString()); toast("Automatisation enregistrée"); onDone()
                } catch (e: CoreException) {
                    error = describe(e)
                }
            }, icon = Ic.Check, enabled = source != null, modifier = Modifier.weight(1f))
        }
    }
    if (picking) DateTimePickerSheet(at, { picking = false }) { at = it; picking = false }
}

@Composable
private fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
    val dc = Dc.c
    Text(
        tr(label), color = if (selected) dc.brandText else dc.header, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.clip(CircleShape).background(if (selected) dc.brand else dc.btnSecondary).hand().clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
    )
}
