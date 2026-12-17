package app.fluxerhooks.ui.legacy

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.fluxerhooks.ui.ConfirmDialog
import app.fluxerhooks.ui.CoreApi
import app.fluxerhooks.ui.DDialog
import app.fluxerhooks.ui.DField
import app.fluxerhooks.ui.DMenu
import app.fluxerhooks.ui.DMenuItem
import app.fluxerhooks.ui.EditorDialog
import app.fluxerhooks.ui.Ic
import app.fluxerhooks.ui.LocalDialogs
import app.fluxerhooks.ui.Lenient
import app.fluxerhooks.ui.MenuDivider
import app.fluxerhooks.ui.bool
import app.fluxerhooks.ui.editor.EditorModel
import app.fluxerhooks.ui.hand
import app.fluxerhooks.ui.long
import app.fluxerhooks.ui.profile.BackupRow
import app.fluxerhooks.ui.profile.FolderBar
import app.fluxerhooks.ui.profile.FolderRow
import app.fluxerhooks.ui.profile.MoveToFolderMenu
import app.fluxerhooks.ui.profile.inFolder
import app.fluxerhooks.ui.profile.ProfileModel
import app.fluxerhooks.ui.settings.SettingsSection
import app.fluxerhooks.ui.str
import app.fluxerhooks.ui.tr
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/* « Données » de l'ancienne app (DataScreen.tsx) : bibliothèque, automatisations, transfert. */

private fun templates(core: CoreApi): List<JsonObject> =
    runCatching { (Lenient.parseToJsonElement(core.templatesJson()) as JsonArray).mapNotNull { it as? JsonObject } }.getOrDefault(emptyList())

@Composable
internal fun LegacyDataPage(core: CoreApi, profile: ProfileModel, editor: EditorModel, onClose: () -> Unit, onOpenEditor: () -> Unit) {
    val t = lt
    val dialogs = LocalDialogs.current
    var tab by remember { mutableStateOf("library") }
    var naming by remember { mutableStateOf<Pair<String?, String>?>(null) }
    var tplList by remember { mutableStateOf(templates(core)) }
    val userTemplates = tplList.count { it.bool("builtin") != true }
    LegacyPageFrame(
        "Données", onClose,
        subtitle = tr("{0} sauvegardes · {1} modèles · {2} dossiers", "0" to profile.backups.size, "1" to userTemplates, "2" to profile.folders.size),
        headerRight = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SquareButton("download-outline", tr("Importer"), false) { dialogs(EditorDialog.Import()) }
                SquareButton("mci:content-save-outline", tr("Enregistrer le brouillon"), true) { naming = null to "" }
            }
        },
    ) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp)) {
                LegacySegmented(listOf("library" to "Bibliothèque", "automations" to "Automatisations", "transfer" to "Transfert"), tab, { tab = it })
            }
            when (tab) {
                "library" -> Library(core, profile, editor, tplList, onTemplatesChanged = { tplList = templates(core) }, onRename = { naming = it }, onOpenEditor = onOpenEditor)
                "automations" -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(t.gap)) {
                    item { app.fluxerhooks.ui.profile.AutomationsContent(core, editor) }
                }
                else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(t.gap)) {
                    item { SettingsSection("data", core) }
                    item { SettingsSection("devices", core) }
                }
            }
        }
    }
    naming?.let { (id, initial) ->
        var name by remember(id) { mutableStateOf(initial) }
        val apply = {
            if (id == null) profile.saveBackup(name.ifBlank { editor.messageLabel(0) }) else profile.renameBackup(id, name)
            naming = null
        }
        DDialog(if (id == null) "Nouvelle sauvegarde" else "Renommer", { naming = null }, confirmText = "Enregistrer", confirmEnabled = id == null || name.isNotBlank(), onConfirm = apply) {
            DField(name, { name = it }, "Nom", placeholder = editor.messageLabel(0), onDone = apply)
        }
    }
}

/** Bouton carré de l'en-tête (accent : action principale). */
@Composable
private fun SquareButton(icon: String, description: String, accent: Boolean, onClick: () -> Unit) {
    val t = lt
    Box(
        Modifier.size(40.dp).clip(RoundedCornerShape(14.dp)).background(if (accent) t.accent else t.surface2).hand().clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { LNamedIcon(icon, 22.dp, if (accent) t.onAccent else t.text) }
}

@Composable
private fun Library(
    core: CoreApi, profile: ProfileModel, editor: EditorModel, tplList: List<JsonObject>,
    onTemplatesChanged: () -> Unit, onRename: (Pair<String?, String>) -> Unit, onOpenEditor: () -> Unit,
) {
    val t = lt
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf("all") }
    var sortByName by remember { mutableStateOf(false) }
    // dossier affiché : null = tous, "" = sans dossier (les modèles intégrés ne sont dans aucun dossier)
    var folder by remember { mutableStateOf<String?>(null) }
    val folders = profile.folders
    val q = query.trim().lowercase()
    val backups = profile.backups
        .filter { inFolder(it.folder, folder, folders) }
        .filter { q.isEmpty() || it.name.lowercase().contains(q) || it.preview.lowercase().contains(q) }
        .filter { filter == "all" || filter == "backups" || (filter == "pinned" && it.pinned) }
        .let { l -> if (sortByName) l.sortedBy { it.name.lowercase() } else l.sortedWith(compareByDescending<BackupRow> { it.pinned }.thenByDescending { it.updatedMs }) }
    val (mine, builtin) = tplList
        .filter { q.isEmpty() || app.fluxerhooks.ui.templateName(it).lowercase().contains(q) || app.fluxerhooks.ui.templateDescription(it).orEmpty().lowercase().contains(q) }
        .filter { filter == "all" || filter == "templates" || (filter == "pinned" && it.bool("pinned") == true) }
        .filter { it.bool("builtin") != true && inFolder(it.str("folder"), folder, folders) || it.bool("builtin") == true && folder == null }
        .let { l -> if (sortByName) l.sortedBy { app.fluxerhooks.ui.templateName(it).lowercase() } else l.sortedByDescending { it.bool("pinned") == true } }
        .partition { it.bool("builtin") != true }
    val total = backups.size + mine.size + builtin.size
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 24.dp), verticalArrangement = Arrangement.spacedBy(t.gap)) {
        item(key = "search") { DField(query, { query = it }, null, placeholder = "Rechercher…", leading = { LIcon("search", 20.dp, t.textFaint) }) }
        item(key = "chips") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((id, label) in listOf("all" to "Tout", "backups" to "Sauvegardes", "templates" to "Modèles", "pinned" to "Épinglés")) {
                    LegacyChip(label, filter == id, { filter = id })
                }
            }
        }
        item(key = "folders") { FolderBar(profile, folder, { folder = it }) }
        item(key = "count") {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(tr(when (filter) { "backups" -> "Sauvegardes"; "templates" -> "Modèles"; "pinned" -> "Épinglés"; else -> "Tout" }), color = t.text, fontWeight = FontWeight.Black, fontSize = 20.sp)
                Text("$total", color = t.textMuted, fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.weight(1f))
                SquareButton(if (sortByName) "text-outline" else "mci:sort-variant", tr(if (sortByName) "Trier par date" else "Trier par nom"), false) { sortByName = !sortByName }
            }
        }
        if (backups.isNotEmpty()) {
            item(key = "h-backups") { SectionHeader("mci:archive-outline", "Sauvegardes", backups.size) }
            items(backups, key = { "b" + it.id }) { b -> BackupCard(profile, editor, b, folders, onRename, onOpenEditor) }
        }
        if (mine.isNotEmpty()) {
            item(key = "h-mine") { SectionHeader("albums-outline", "Mes modèles", mine.size) }
            items(mine, key = { "m" + it.str("id") }) { tpl -> TemplateCard(core, profile, editor, tpl, onTemplatesChanged, onOpenEditor) }
        }
        if (builtin.isNotEmpty()) {
            item(key = "h-builtin") { SectionHeader("sparkles-outline", "Modèles intégrés", builtin.size) }
            items(builtin, key = { "t" + it.str("id") }) { tpl -> TemplateCard(core, profile, editor, tpl, onTemplatesChanged, onOpenEditor) }
        }
        if (total == 0) {
            item(key = "empty") {
                Column(Modifier.fillMaxWidth().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LIcon("file-tray-outline", 40.dp, t.textFaint)
                    Text(tr("Rien ici pour l’instant"), color = t.text, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Text(tr("Enregistre ton brouillon avec le bouton en haut à droite."), color = t.textMuted, fontSize = 13.sp)
                }
            }
        }
    }
}

/** En-tête de section : icône, libellé en capitales, nombre, trait. */
@Composable
private fun SectionHeader(icon: String, label: String, count: Int) {
    val t = lt
    Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        LNamedIcon(icon, 16.dp, t.textMuted)
        Text(tr(label).uppercase() + "  $count", color = t.textMuted, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.8.sp)
        Box(Modifier.weight(1f).height(1.dp).background(t.border))
    }
}

/** Carte de la bibliothèque : icône, titre, informations, aperçu, menu ⋮. */
@Composable
private fun LibraryCard(icon: String, accentIcon: Boolean, title: String, meta: String, preview: String?, onClick: () -> Unit, menu: @Composable (dismiss: () -> Unit) -> Unit) {
    val t = lt
    var open by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(t.radius)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(t.surface).border(1.dp, t.border, shape).hand().clickable(onClick = onClick).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.size(52.dp).clip(RoundedCornerShape(t.radiusSm)).background(if (accentIcon) t.accentSoft else t.surface2), contentAlignment = Alignment.Center) {
            LNamedIcon(icon, 26.dp, if (accentIcon) t.accent else t.textMuted)
        }
        Column(Modifier.weight(1f)) {
            Text(title, color = t.text, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(meta, color = t.textMuted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!preview.isNullOrBlank()) Text(preview, color = t.textFaint, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box {
            LegacyIconBtn("ellipsis-vertical", tr("Plus d'actions"), { open = true }, size = 20.dp)
            DMenu(open, { open = false }) { menu { open = false } }
        }
    }
}

@Composable
private fun BackupCard(profile: ProfileModel, editor: EditorModel, b: BackupRow, folders: List<FolderRow>, onRename: (Pair<String?, String>) -> Unit, onOpenEditor: () -> Unit) {
    val clip = LocalClipboardManager.current
    var confirm by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    var moving by remember { mutableStateOf(false) }
    val date = if (b.updatedMs > 0) app.fluxerhooks.ui.previewTimeLabel(b.updatedMs) else null
    val folderName = folders.firstOrNull { it.id == b.folder }?.name
    LibraryCard(
        "mci:archive-arrow-down-outline", false, (if (b.pinned) "📌 " else "") + b.name,
        listOfNotNull(tr(if (b.messageCount > 1) "{0} messages" else "{0} message", "0" to b.messageCount), date, folderName?.let { "📁 $it" }).joinToString(" · "),
        b.preview, onClick = { if (editor.loadBackup(b.id) == null) onOpenEditor() },
    ) { dismiss ->
        DMenuItem("Charger dans l'éditeur", Ic.Download, { dismiss(); if (editor.loadBackup(b.id) == null) onOpenEditor() })
        MenuDivider()
        DMenuItem("Écraser avec l'éditeur actuel", Ic.Save, {
            dismiss(); confirm = tr("Remplacer le contenu de « {0} » par l'éditeur actuel ?", "0" to b.name) to { profile.saveBackup(b.name, b.id) }
        })
        MenuDivider()
        DMenuItem(if (b.pinned) "Désépingler" else "Épingler", Ic.PushPin, { dismiss(); profile.pinBackup(b.id, !b.pinned) })
        MenuDivider()
        DMenuItem("Renommer", Ic.Edit, { dismiss(); onRename(b.id to b.name) })
        MenuDivider()
        DMenuItem("Déplacer vers un dossier", Ic.Folder, { dismiss(); moving = true })
        MenuDivider()
        DMenuItem("Copier le JSON", Ic.Duplicate, {
            dismiss(); profile.exportBackup(b.id)?.let { clip.setText(AnnotatedString(it)); editor.notice = app.fluxerhooks.ui.editor.Notice(true, tr("JSON copié")) }
        })
        MenuDivider()
        DMenuItem("Supprimer", Ic.Delete, { dismiss(); confirm = tr("Supprimer définitivement « {0} » ?", "0" to b.name) to { profile.deleteBackup(b.id) } }, danger = true)
    }
    confirm?.let { (text, action) -> ConfirmDialog(text, "", confirm = "Confirmer", onConfirm = action, onDismiss = { confirm = null }) }
    if (moving) MoveToFolderMenu(profile, b.folder, true, { moving = false }) { f -> profile.moveBackup(b.id, f) }
}

@Composable
private fun TemplateCard(core: CoreApi, profile: ProfileModel, editor: EditorModel, tpl: JsonObject, onChanged: () -> Unit, onOpenEditor: () -> Unit) {
    val id = tpl.str("id").orEmpty()
    val builtin = tpl.bool("builtin") == true
    val pinned = tpl.bool("pinned") == true
    var moving by remember { mutableStateOf(false) }
    var choose by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val count = tpl.long("messageCount") ?: 0
    val use = { append: Boolean ->
        val err = editor.tryApply { core.loadTemplate(id, append) }
        if (err != null) editor.notice = app.fluxerhooks.ui.editor.Notice(false, err) else onOpenEditor()
    }
    LibraryCard(
        tpl.str("icon") ?: "document-text-outline", true, (if (pinned) "📌 " else "") + app.fluxerhooks.ui.templateName(tpl),
        tr(if (count > 1) "{0} messages" else "{0} message", "0" to count), app.fluxerhooks.ui.templateDescription(tpl),
        onClick = { choose = true },
    ) { dismiss ->
        DMenuItem("Remplacer les messages", Ic.Download, { dismiss(); use(false) })
        MenuDivider()
        DMenuItem("Ajouter à la suite", Ic.Add, { dismiss(); use(true) })
        if (!builtin) {
            MenuDivider()
            DMenuItem(if (pinned) "Désépingler" else "Épingler", Ic.PushPin, { dismiss(); profile.pinTemplate(id, !pinned); onChanged() })
            MenuDivider()
            DMenuItem("Déplacer vers un dossier", Ic.Folder, { dismiss(); moving = true })
            MenuDivider()
            DMenuItem("Supprimer", Ic.Delete, { dismiss(); confirmDelete = true }, danger = true)
        }
    }
    if (moving) MoveToFolderMenu(profile, tpl.str("folder"), true, { moving = false }) { f -> profile.moveTemplate(id, f); onChanged() }
    if (choose) {
        DDialog(app.fluxerhooks.ui.templateName(tpl), { choose = false }, confirmText = "Remplacer les messages", onConfirm = { choose = false; use(false) }) {
            app.fluxerhooks.ui.templateDescription(tpl)?.takeIf { it.isNotBlank() }?.let { app.fluxerhooks.ui.Hint(it) }
            LegacyButton("Ajouter à la suite", { choose = false; use(true) }, Modifier.fillMaxWidth(), iconName = "add")
        }
    }
    if (confirmDelete) {
        ConfirmDialog(tr("Supprimer « {0} » ?", "0" to app.fluxerhooks.ui.templateName(tpl)), tr("Le modèle sera supprimé."), confirm = "Supprimer", onConfirm = {
            runCatching { core.deleteTemplate(id) }; onChanged()
        }, onDismiss = { confirmDelete = false })
    }
}
