@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.fluxerhooks.ui.desktop

import app.fluxerhooks.ui.hand

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.isSecondaryPressed
import app.fluxerhooks.ui.DMenu
import app.fluxerhooks.ui.DMenuItem
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.fluxerhooks.ui.Avatar
import app.fluxerhooks.ui.Badge
import app.fluxerhooks.ui.BtnKind
import app.fluxerhooks.ui.ConfirmDialog
import app.fluxerhooks.ui.CoreApi
import app.fluxerhooks.ui.DButton
import app.fluxerhooks.ui.DDialog
import app.fluxerhooks.ui.DField
import app.fluxerhooks.ui.Hint
import app.fluxerhooks.ui.Ic
import app.fluxerhooks.ui.Lenient
import app.fluxerhooks.ui.LocalSettings
import app.fluxerhooks.ui.LocalToast
import app.fluxerhooks.ui.SectionTitle
import app.fluxerhooks.ui.bool
import app.fluxerhooks.ui.editor.EditorModel
import app.fluxerhooks.ui.long
import app.fluxerhooks.ui.preview.PreviewPane
import app.fluxerhooks.ui.previewTimeLabel
import app.fluxerhooks.ui.profile.AccountMainTab
import app.fluxerhooks.ui.profile.AutomationsContent
import app.fluxerhooks.ui.profile.BackupRow
import app.fluxerhooks.ui.profile.BotSystemsContent
import app.fluxerhooks.ui.profile.BotTokenSheet
import app.fluxerhooks.ui.profile.GuildIcon
import app.fluxerhooks.ui.profile.GuildList
import app.fluxerhooks.ui.profile.LoginSheet
import app.fluxerhooks.ui.profile.PresenceSheet
import app.fluxerhooks.ui.profile.ProfileModel
import app.fluxerhooks.ui.profile.SavedAccountRow
import app.fluxerhooks.ui.profile.statusColor
import app.fluxerhooks.ui.profile.statuses
import app.fluxerhooks.ui.str
import app.fluxerhooks.ui.theme.BorderWidth
import app.fluxerhooks.ui.theme.Dc
import app.fluxerhooks.ui.theme.Shapes
import app.fluxerhooks.ui.theme.chat
import app.fluxerhooks.ui.tr
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/* ═════════════════════════ Bibliothèque ═════════════════════════ */

private enum class LibFilter(val label: String) { BACKUPS("Sauvegardes"), PINNED("Épinglées"), TEMPLATES("Modèles") }

private fun templates(core: CoreApi): List<JsonObject> =
    runCatching { (Lenient.parseToJsonElement(core.templatesJson()) as JsonArray).mapNotNull { it as? JsonObject } }.getOrDefault(emptyList())

/** Messages d'une sauvegarde exportée (tableau « messages », à la racine ou un peu plus bas). */
private fun backupMessages(json: String?): List<JsonObject> = runCatching {
    fun find(e: JsonElement, depth: Int): JsonArray? = (e as? JsonObject)?.let { o ->
        (o["messages"] as? JsonArray) ?: if (depth < 3) o.values.firstNotNullOfOrNull { find(it, depth + 1) } else null
    }
    find(Lenient.parseToJsonElement(json!!), 0)?.mapNotNull { it as? JsonObject }.orEmpty()
}.getOrDefault(emptyList())

@Composable
internal fun LibraryScreen(core: CoreApi, model: EditorModel, profile: ProfileModel, ds: DesktopState, compact: Boolean) {
    val dc = Dc.c
    var filter by remember { mutableStateOf(LibFilter.BACKUPS) }
    var query by remember { mutableStateOf("") }
    var tplList by remember { mutableStateOf(templates(core)) }
    var selectedBackup by remember { mutableStateOf<String?>(null) }
    var selectedTemplate by remember { mutableStateOf<String?>(null) }
    var savingTemplate by remember { mutableStateOf(false) }
    // dossier affiché : null = tous, "" = sans dossier
    var folder by remember { mutableStateOf<String?>(null) }
    var creatingFolder by remember { mutableStateOf(false) }
    var folderMenu by remember { mutableStateOf<app.fluxerhooks.ui.profile.FolderRow?>(null) }
    var editingFolder by remember { mutableStateOf<app.fluxerhooks.ui.profile.FolderRow?>(null) }
    var deletingFolder by remember { mutableStateOf<app.fluxerhooks.ui.profile.FolderRow?>(null) }
    LaunchedEffect(Unit) { profile.refreshBackups(); profile.refreshFolders() }
    val q = query.trim().lowercase()
    val folders = profile.folders
    val backups = profile.backups.filter {
        (filter != LibFilter.PINNED || it.pinned) && app.fluxerhooks.ui.profile.inFolder(it.folder, folder, folders) && (q.isEmpty() || q in it.name.lowercase() || q in it.preview.lowercase())
    }
    val tpls = tplList.filter {
        (if (it.bool("builtin") == true) folder == null else app.fluxerhooks.ui.profile.inFolder(it.str("folder"), folder, folders)) &&
            (q.isEmpty() || q in app.fluxerhooks.ui.templateName(it).lowercase() || q in app.fluxerhooks.ui.templateDescription(it).orEmpty().lowercase())
    }
    val filtersPanel: @Composable (Modifier, Boolean) -> Unit = { m, _ ->
            Column(m.island(snowKey = "desk-1").padding(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Bibliothèque").uppercase(), color = dc.muted, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(8.dp).weight(1f))
                PinButton(ds, "library")
            }
            FilterRow(Ic.Backup, LibFilter.BACKUPS.label, profile.backups.size, filter == LibFilter.BACKUPS) { filter = LibFilter.BACKUPS }
            FilterRow(Ic.PushPin, LibFilter.PINNED.label, profile.backups.count { it.pinned }, filter == LibFilter.PINNED) { filter = LibFilter.PINNED }
            FilterRow(Ic.Templates, LibFilter.TEMPLATES.label, tplList.size, filter == LibFilter.TEMPLATES) { filter = LibFilter.TEMPLATES }
            // dossiers (clic droit sur un dossier : renommer, supprimer)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Dossiers").uppercase(), color = dc.muted, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 8.dp, top = 14.dp, bottom = 6.dp).weight(1f))
            }
            FilterRow(Ic.Folder, "Tous les dossiers", profile.backups.size, folder == null) { folder = null }
            FilterRow(Ic.Close, "Sans dossier", profile.backups.count { b -> folders.none { it.id == b.folder } }, folder == "") { folder = "" }
            for (f in folders) {
                Box(
                    Modifier.pointerInput(f.id) {
                        awaitPointerEventScope {
                            while (true) {
                                val e = awaitPointerEvent()
                                if (e.type == androidx.compose.ui.input.pointer.PointerEventType.Press && e.buttons.isSecondaryPressed) { folderMenu = f; e.changes.forEach { it.consume() } }
                            }
                        }
                    },
                ) {
                    FilterRow(Ic.Folder, f.name, profile.backups.count { it.folder == f.id }, folder == f.id, dot = app.fluxerhooks.ui.profile.folderColor(f.color, dc.brand)) { folder = f.id }
                    DMenu(folderMenu == f, { folderMenu = null }, title = f.name) {
                        DMenuItem("Renommer le dossier", Ic.Edit, { folderMenu = null; editingFolder = f })
                        DMenuItem("Supprimer le dossier", Ic.Delete, { folderMenu = null; deletingFolder = f }, danger = true)
                    }
                }
            }
            FilterRow(Ic.Add, "Nouveau dossier", -1, false) { creatingFolder = true }
            Spacer(Modifier.weight(1f))
            Hint("Les sauvegardes et tes modèles suivent tes appareils liés.", Modifier.padding(8.dp))
        }
    }
    val content: @Composable RowScope.() -> Unit = {
        // grille
        Column(Modifier.weight(1f).fillMaxHeight().island(snowKey = "desk-2")) {
            IslandHeader(
                if (compact) tr("Bibliothèque") + " · " + tr(filter.label) else filter.label,
                tr(if ((if (filter == LibFilter.TEMPLATES) tpls.size else backups.size) > 1) "{0} éléments" else "{0} élément", "0" to (if (filter == LibFilter.TEMPLATES) tpls.size else backups.size)),
                height = 60.dp,
            ) {
                Box(Modifier.width(240.dp)) { DField(query, { query = it }, "", placeholder = "Rechercher") }
                if (filter == LibFilter.TEMPLATES) DButton("Enregistrer le brouillon comme modèle", { savingTemplate = true }, icon = Ic.Save, small = true)
                else DButton("Sauvegarder le brouillon", { ds.savingBackup = true }, icon = Ic.Save, small = true)
            }
            if (compact) {
                Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (f in LibFilter.entries) app.fluxerhooks.ui.Segmented(listOf(f to f.label), filter, { filter = it })
                }
            }
            val empty = if (filter == LibFilter.TEMPLATES) tpls.isEmpty() else backups.isEmpty()
            if (empty) {
                Column(Modifier.fillMaxSize().padding(40.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Icon(if (filter == LibFilter.TEMPLATES) Ic.Templates else Ic.Bookmarks, null, tint = dc.interactive, modifier = Modifier.size(48.dp))
                    Spacer(Modifier.height(12.dp))
                    Text(tr(if (q.isNotEmpty()) "Rien ne correspond." else if (filter == LibFilter.TEMPLATES) "Aucun modèle" else "Aucune sauvegarde"), color = dc.header, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    Hint("Garde tes messages favoris ici pour les renvoyer plus tard.", Modifier.padding(top = 4.dp))
                }
            } else {
                LazyVerticalGrid(
                    GridCells.Adaptive(232.dp), Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (filter == LibFilter.TEMPLATES) {
                        items(tpls, key = { it.str("id").orEmpty() }) { t ->
                            val id = t.str("id").orEmpty()
                            LibCard(
                                app.fluxerhooks.ui.templateName(t),
                                listOfNotNull(tr(if (t.bool("builtin") == true) "Modèle intégré" else "Mon modèle"), tr("{0} message(s)", "0" to (t.long("messageCount") ?: 0))).joinToString(" · "),
                                app.fluxerhooks.ui.templateDescription(t).orEmpty(), selected = id == selectedTemplate, accent = if (t.bool("builtin") == true) dc.link else dc.brand,
                            ) { selectedTemplate = id }
                        }
                    } else {
                        items(backups, key = { it.id }) { b ->
                            LibCard(
                                b.name, tr("{0} message(s) · ", "0" to b.messageCount) + previewTimeLabel(b.updatedMs), b.preview,
                                selected = b.id == selectedBackup, pinned = b.pinned,
                            ) { selectedBackup = b.id }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.width(8.dp))
        // détail
        Column(Modifier.width(if (compact) 360.dp else 420.dp).fillMaxHeight().island(snowKey = "desk-3")) {
            if (filter == LibFilter.TEMPLATES) {
                val t = tpls.firstOrNull { it.str("id") == selectedTemplate }
                if (t == null) DetailPlaceholder("Choisis un modèle pour le voir et l'utiliser.")
                else TemplateDetail(core, model, profile, t, ds, onChanged = { tplList = templates(core) }) { tplList = templates(core); selectedTemplate = null }
            } else {
                val b = backups.firstOrNull { it.id == selectedBackup }
                if (b == null) DetailPlaceholder("Choisis une sauvegarde pour voir ses messages.")
                else BackupDetail(model, profile, b, ds) { selectedBackup = null }
            }
        }
    }
    // filtres à gauche, épinglables (fenêtre étroite : en onglets dans l'en-tête)
    if (compact) Row(Modifier.fillMaxSize()) { content() }
    else PinnableSide(ds, "library", 240.dp, panel = filtersPanel, main = content)
    if (creatingFolder) {
        app.fluxerhooks.ui.profile.FolderDialog("Nouveau dossier", "", app.fluxerhooks.ui.profile.FOLDER_COLORS.first(), { creatingFolder = false }) { name, color ->
            profile.createFolder(name, color)?.let { folder = it }
        }
    }
    editingFolder?.let { f ->
        app.fluxerhooks.ui.profile.FolderDialog("Renommer le dossier", f.name, f.color.ifBlank { app.fluxerhooks.ui.profile.FOLDER_COLORS.first() }, { editingFolder = null }) { name, color ->
            profile.renameFolder(f.id, name, color)
        }
    }
    deletingFolder?.let { f ->
        ConfirmDialog(tr("Supprimer le dossier « {0} » ?", "0" to f.name), tr("Ses sauvegardes et modèles restent, sans dossier."), confirm = "Supprimer",
            onConfirm = { profile.deleteFolder(f.id); if (folder == f.id) folder = null }, onDismiss = { deletingFolder = null })
    }
    if (savingTemplate) {
        val toast = LocalToast.current
        var name by remember { mutableStateOf("") }
        var description by remember { mutableStateOf("") }
        DDialog("Nouveau modèle", { savingTemplate = false }, confirmText = "Enregistrer", confirmEnabled = name.isNotBlank(), onConfirm = {
            runCatching { core.saveTemplate(name.trim(), description.trim()) }.onSuccess { toast(tr("Modèle enregistré")) }
            tplList = templates(core); savingTemplate = false
        }) {
            DField(name, { name = it }, "Nom", placeholder = "Mon modèle", maxLength = 60)
            DField(description, { description = it }, "Description", placeholder = "À quoi il sert", maxLength = 120)
            Hint("Les messages de l'éditeur sont enregistrés sans fichiers joints ni destinations.")
        }
    }
}

@Composable
private fun FilterRow(icon: ImageVector, label: String, count: Int, selected: Boolean, dot: Color? = null, onClick: () -> Unit) {
    val dc = Dc.c
    Row(
        Modifier.fillMaxWidth().height(38.dp).clip(Shapes.md).background(if (selected) dc.selected else Color.Transparent).hand().clickable(onClick = onClick).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = dot ?: if (selected) dc.header else dc.interactive, modifier = Modifier.size(19.dp))
        Spacer(Modifier.width(10.dp))
        Text(tr(label), color = if (selected) dc.header else dc.text, fontSize = 15.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (count >= 0) Text("$count", color = dc.muted, fontSize = 13.sp)
    }
}

/** Vignette : un message en miniature (avatar, lignes, embed), puis le nom et les détails. */
@Composable
private fun LibCard(title: String, meta: String, preview: String, selected: Boolean, pinned: Boolean = false, accent: Color = Dc.c.brand, onClick: () -> Unit) {
    val dc = Dc.c
    val shape = RoundedCornerShape(12.dp)
    Column(
        Modifier.clip(shape).background(dc.bgPrimary)
            .border(if (selected) 2.dp else BorderWidth, if (selected) dc.brand else dc.border, shape)
            .hand().clickable(onClick = onClick),
    ) {
        Row(Modifier.fillMaxWidth().height(112.dp).background(dc.chat).padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(24.dp).clip(CircleShape).background(accent))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.fillMaxWidth(0.5f).height(7.dp).clip(CircleShape).background(dc.header.copy(alpha = 0.55f)))
                Text(preview.ifBlank { "…" }, color = dc.text, fontSize = 12.sp, lineHeight = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Box(
                    Modifier.fillMaxWidth().height(26.dp).clip(RoundedCornerShape(4.dp)).background(dc.bgSecondary)
                        .border(BorderWidth, dc.divider, RoundedCornerShape(4.dp)),
                ) { Box(Modifier.width(3.dp).fillMaxHeight().background(accent)) }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, color = dc.header, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(meta, color = dc.muted, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (pinned) Icon(Ic.PushPin, tr("Épinglée"), tint = dc.brandBorder, modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
private fun DetailPlaceholder(text: String) {
    val dc = Dc.c
    Column(Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Icon(Ic.Preview, null, tint = dc.interactive.copy(alpha = 0.6f), modifier = Modifier.size(40.dp))
        Spacer(Modifier.height(10.dp))
        Hint(text)
    }
}

@Composable
private fun BackupDetail(model: EditorModel, profile: ProfileModel, b: BackupRow, ds: DesktopState, onDeleted: () -> Unit) {
    val dc = Dc.c
    val toast = LocalToast.current
    @Suppress("DEPRECATION")
    val clip = androidx.compose.ui.platform.LocalClipboardManager.current
    val messages = remember(b.id, b.updatedMs) { backupMessages(profile.exportBackup(b.id)) }
    var confirm by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    var renaming by remember { mutableStateOf(false) }
    var moving by remember { mutableStateOf(false) }
    IslandHeader(b.name, tr("{0} message(s) · ", "0" to b.messageCount) + previewTimeLabel(b.updatedMs)) {
        Box {
            TopIcon(Ic.Folder, "Déplacer vers un dossier", selected = b.folder != null, size = 32.dp) { moving = true }
            app.fluxerhooks.ui.profile.MoveToFolderMenu(profile, b.folder, moving, { moving = false }) { f -> profile.moveBackup(b.id, f) }
        }
        TopIcon(Ic.PushPin, if (b.pinned) "Désépingler" else "Épingler", selected = b.pinned, size = 32.dp) { profile.pinBackup(b.id, !b.pinned) }
    }
    Box(Modifier.fillMaxWidth().height(300.dp).padding(12.dp).clip(Shapes.lg).border(BorderWidth, dc.border, Shapes.lg)) {
        PreviewPane(messages, Modifier.fillMaxSize())
    }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        DButton("Ouvrir dans l'éditeur", {
            confirm = tr("Charger « {0} » ? L'éditeur actuel sera remplacé (annulable avec ↶).", "0" to b.name) to {
                val error = model.loadBackup(b.id)
                if (error == null) ds.go(DeskScreen.EDITOR) else toast(error)
            }
        }, icon = Ic.Edit, modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DButton("Écraser avec le brouillon", {
                confirm = tr("Remplacer le contenu de « {0} » par l'éditeur actuel ?", "0" to b.name) to { profile.saveBackup(b.name, b.id) }
            }, icon = Ic.Save, kind = BtnKind.SECONDARY, modifier = Modifier.weight(1f))
            DButton("Renommer", { renaming = true }, icon = Ic.Rename, kind = BtnKind.SECONDARY, modifier = Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DButton("Copier le JSON", {
                profile.exportBackup(b.id)?.let { clip.setText(androidx.compose.ui.text.AnnotatedString(it)); toast(tr("JSON copié")) }
            }, icon = Ic.Json, kind = BtnKind.SECONDARY, modifier = Modifier.weight(1f))
            DButton("Supprimer", {
                confirm = tr("Supprimer définitivement « {0} » ?", "0" to b.name) to { profile.deleteBackup(b.id); onDeleted() }
            }, icon = Ic.Delete, kind = BtnKind.DANGER, modifier = Modifier.weight(1f))
        }
    }
    if (renaming) {
        var name by remember { mutableStateOf(b.name) }
        DDialog("Renommer", { renaming = false }, confirmText = "Enregistrer", confirmEnabled = name.isNotBlank(), onConfirm = {
            profile.renameBackup(b.id, name.trim()); renaming = false
        }) { DField(name, { name = it }, "Nom") }
    }
    confirm?.let { (text, action) ->
        ConfirmDialog("Confirmer", text, confirm = "Confirmer", danger = false, onConfirm = action, onDismiss = { confirm = null })
    }
}

@Composable
private fun TemplateDetail(core: CoreApi, model: EditorModel, profile: ProfileModel, t: JsonObject, ds: DesktopState, onChanged: () -> Unit, onDeleted: () -> Unit) {
    val toast = LocalToast.current
    val id = t.str("id").orEmpty()
    var confirmDelete by remember { mutableStateOf(false) }
    var moving by remember { mutableStateOf(false) }
    val mine = t.bool("builtin") != true
    IslandHeader(app.fluxerhooks.ui.templateName(t), app.fluxerhooks.ui.templateDescription(t)?.takeIf { it.isNotBlank() }) {
        if (mine) {
            Box {
                TopIcon(Ic.Folder, "Déplacer vers un dossier", selected = t.str("folder") != null, size = 32.dp) { moving = true }
                app.fluxerhooks.ui.profile.MoveToFolderMenu(profile, t.str("folder"), moving, { moving = false }) { f -> profile.moveTemplate(id, f); onChanged() }
            }
            val pinned = t.bool("pinned") == true
            TopIcon(Ic.PushPin, if (pinned) "Désépingler" else "Épingler", selected = pinned, size = 32.dp) { profile.pinTemplate(id, !pinned); onChanged() }
        }
    }
    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Hint("Les messages de l'éditeur sont remplacés par ceux du modèle (annulable avec ↶). Les destinations sont gardées.")
        DButton("Remplacer les messages", {
            model.tryApply { core.loadTemplate(id, false) }?.let(toast) ?: ds.go(DeskScreen.EDITOR)
        }, icon = Ic.Edit, modifier = Modifier.fillMaxWidth())
        DButton("Ajouter à la suite", {
            model.tryApply { core.loadTemplate(id, true) }?.let(toast) ?: ds.go(DeskScreen.EDITOR)
        }, icon = Ic.Add, kind = BtnKind.SECONDARY, modifier = Modifier.fillMaxWidth())
        if (t.bool("builtin") != true) DButton("Supprimer", { confirmDelete = true }, icon = Ic.Delete, kind = BtnKind.DANGER, modifier = Modifier.fillMaxWidth())
    }
    if (confirmDelete) {
        ConfirmDialog(tr("Supprimer « {0} » ?", "0" to app.fluxerhooks.ui.templateName(t)), "Le modèle sera supprimé.", confirm = "Supprimer",
            onConfirm = { runCatching { core.deleteTemplate(id) }; onDeleted() }, onDismiss = { confirmDelete = false })
    }
}

/* ═════════════════════════ Automatisations ═════════════════════════ */

@Composable
internal fun AutomationsScreen(core: CoreApi, model: EditorModel) {
    Column(Modifier.fillMaxSize().island(snowKey = "desk-4")) {
        IslandHeader(
            "Automatisations",
            "Envois programmés de tes sauvegardes. Un seul de tes appareils liés envoie chacune.",
            height = 64.dp,
        )
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            app.fluxerhooks.ui.DesktopPage(maxWidth = 900.dp) {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) { AutomationsContent(core, model) }
            }
        }
    }
}

/* ═════════════════════════ Bot et serveurs ═════════════════════════ */

@Composable
internal fun BotScreen(core: CoreApi, profile: ProfileModel, ds: DesktopState) {
    val dc = Dc.c
    LaunchedEffect(Unit) { profile.loadBot(force = false); while (true) { profile.refreshBotState(); delay(2000) } }
    var connecting by remember { mutableStateOf(false) }
    var presenceEditing by remember { mutableStateOf(false) }
    val settings = LocalSettings.current
    val presence = settings?.json?.get("botPresence") as? JsonObject
    val status = presence?.str("status") ?: "online"
    val activity = presence?.str("text")?.takeIf { it.isNotBlank() }
    PinnableSide(ds, "bot", 280.dp, panel = { m, _ ->
        Column(m.island(snowKey = "desk-5")) {
            IslandHeader("Serveurs du bot", profile.botGuilds?.let { tr(if (it.size > 1) "{0} serveurs" else "{0} serveur", "0" to it.size) }) { PinButton(ds, "bot") }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val guilds = profile.botGuilds
                when {
                    !profile.hasBot -> Hint("Connecte ton bot pour voir ses serveurs.", Modifier.padding(8.dp))
                    guilds == null -> Hint("Chargement des serveurs…", Modifier.padding(8.dp))
                    guilds.isEmpty() -> Hint("Ton bot n'est membre d'aucun serveur : invite-le depuis le portail développeur de Fluxer.", Modifier.padding(8.dp))
                    else -> for (g in guilds) {
                        Row(Modifier.fillMaxWidth().clip(Shapes.md).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            GuildIcon(g.name, g.iconUrl)
                            Spacer(Modifier.width(12.dp))
                            Text(g.name, color = dc.header, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            if (g.owner) Icon(Ic.Crown, tr("Propriétaire"), tint = dc.warning, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
        }
    }) {
        // le bot et ses systèmes
        Column(Modifier.weight(1f).fillMaxHeight().island(snowKey = "desk-6").verticalScroll(rememberScrollState())) {
            app.fluxerhooks.ui.DesktopPage(maxWidth = 960.dp) {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    BotCard(profile, status, activity, onConnect = { connecting = true }, onPresence = { presenceEditing = true })
                    if (profile.hasBot) {
                        SectionTitle("Systèmes du bot")
                        BotSystemsContent(core, profile.botGuilds)
                    }
                }
            }
        }
        }
    if (connecting) BotTokenSheet(profile) { connecting = false }
    if (presenceEditing) PresenceSheet(profile, status, activity.orEmpty(), profile.botState?.status == "online") { presenceEditing = false }
}

@Composable
private fun BotCard(profile: ProfileModel, status: String, activity: String?, onConnect: () -> Unit, onPresence: () -> Unit) {
    val dc = Dc.c
    val user = profile.bot
    val state = profile.botState
    Column(Modifier.fillMaxWidth().clip(Shapes.lg).background(dc.bgPrimary).border(BorderWidth, dc.border, Shapes.lg)) {
        Box(Modifier.fillMaxWidth().height(70.dp).background(user?.accentColor?.let { Color(0xFF000000 or it) } ?: dc.brand))
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(user?.avatarUrl, 64.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(user?.name ?: tr("Aucun bot"), color = dc.header, fontWeight = FontWeight.ExtraBold, fontSize = 20.sp, maxLines = 1)
                    if (user != null) { Spacer(Modifier.width(8.dp)); Badge("BOT") }
                }
                if (!profile.hasBot) {
                    Hint("Connecte ton bot pour le mettre en ligne et faire tourner ses systèmes (rôles par réaction, bienvenue, départ).")
                } else {
                    val (color, text) = when (state?.status) {
                        "online" -> statusColor(status) to (statuses.firstOrNull { it.first == status }?.second ?: "En ligne")
                        "connecting" -> statusColor("idle") to "Connexion…"
                        "reconnecting" -> statusColor("idle") to "Reconnexion…"
                        "error" -> statusColor("dnd") to "Erreur"
                        else -> statusColor("offline") to "Hors ligne"
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(10.dp).clip(CircleShape).background(color))
                        Spacer(Modifier.width(6.dp))
                        Text(listOfNotNull(tr(text), activity).joinToString(" · "), color = dc.text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    (state?.error ?: profile.botError)?.let { Hint(it, color = dc.danger) }
                }
            }
            if (profile.hasBot) {
                val online = state?.status == "online" || state?.status == "connecting" || state?.status == "reconnecting"
                Text(tr("En ligne"), color = dc.header, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Spacer(Modifier.width(8.dp))
                Switch(online, { profile.setBotOnline(it) }, modifier = Modifier.hand(), colors = SwitchDefaults.colors(checkedTrackColor = dc.positive, checkedThumbColor = Color.White, checkedBorderColor = dc.positive))
            }
        }
        HorizontalDivider(color = dc.divider)
        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (profile.hasBot) {
                DButton("Statut et activité", onPresence, icon = Ic.Edit, small = true, kind = BtnKind.SECONDARY)
                DButton("Actualiser le profil", { profile.loadBot() }, icon = Ic.Refresh, small = true, kind = BtnKind.SECONDARY)
                Spacer(Modifier.weight(1f))
                DButton("Déconnecter le bot", { profile.disconnectBot() }, icon = Ic.Logout, small = true, kind = BtnKind.DANGER)
            } else {
                DButton("Connecter un bot", onConnect, icon = Ic.Bot, small = true)
            }
        }
    }
}

/* ═════════════════════════ Comptes ═════════════════════════ */

@Composable
internal fun AccountsScreen(profile: ProfileModel) {
    val dc = Dc.c
    var login by remember { mutableStateOf<SavedAccountRow?>(null) }
    var loginOpen by remember { mutableStateOf(false) }
    val uri = androidx.compose.ui.platform.LocalUriHandler.current
    val account = profile.account
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f).fillMaxHeight().island(snowKey = "desk-7")) {
            IslandHeader("Comptes Fluxer", "Tes comptes, leurs serveurs et leurs webhooks. Les tokens restent chiffrés sur cet appareil.", height = 64.dp) {
                DButton("Ajouter un compte", { login = null; loginOpen = true }, icon = Ic.Add, small = true)
            }
            FlowRow(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                for (a in profile.accounts) {
                    AccountCard(a, active = a.id == account?.id, onUse = { profile.switchAccount(a.id) { r -> login = r; loginOpen = true } }, onForget = { profile.forgetAccount(a.id) })
                }
                // ajouter un compte
                Column(
                    Modifier.width(320.dp).height(200.dp).clip(Shapes.lg).border(1.dp, dc.border, Shapes.lg).hand().clickable { login = null; loginOpen = true },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                ) {
                    Icon(Ic.Add, null, tint = dc.interactive, modifier = Modifier.size(28.dp))
                    Spacer(Modifier.height(6.dp))
                    Text(tr(if (profile.accounts.isEmpty()) "Se connecter à Fluxer" else "Ajouter un compte"), color = dc.muted, fontSize = 15.sp)
                }
            }
        }
        Column(Modifier.width(420.dp).fillMaxHeight().island(snowKey = "desk-8")) {
            IslandHeader("Compte actif")
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
              // bannière et avatar comme sur téléphone, sur toute la largeur de la colonne
              app.fluxerhooks.ui.profile.AccountHeaderDesktop(profile)
              Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                profile.accountError?.let { Hint(it, color = dc.danger) }
                AccountMainTab(profile)
                if (profile.hasUser) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DButton("Actualiser", { profile.loadAccount() }, icon = Ic.Refresh, small = true, kind = BtnKind.SECONDARY)
                        if (account != null) DButton("Modifier le profil", { profile.webapp?.let { runCatching { uri.openUri("$it/channels/@me") } } }, icon = Ic.OpenPage, small = true, kind = BtnKind.SECONDARY)
                        Spacer(Modifier.weight(1f))
                        DButton("Se déconnecter", { profile.signOut() }, icon = Ic.Logout, small = true, kind = BtnKind.DANGER)
                    }
                    SectionTitle("Serveurs")
                    GuildList(profile.accountGuilds, "Aucun serveur.") { g -> if (profile.botGuilds.orEmpty().any { it.id == g.id }) "BOT" else null }
                }
              }
            }
        }
    }
    if (loginOpen) LoginSheet(profile, login) { loginOpen = false }
}

@Composable
private fun AccountCard(a: SavedAccountRow, active: Boolean, onUse: () -> Unit, onForget: () -> Unit) {
    val dc = Dc.c
    val shape = Shapes.lg
    Column(
        Modifier.width(320.dp).clip(shape).background(dc.bgPrimary)
            .border(if (active) 2.dp else BorderWidth, if (active) dc.brand else dc.border, shape),
    ) {
        Box(Modifier.fillMaxWidth().height(64.dp).background(Brush.linearGradient(listOf(dc.brand, dc.brandBorder))))
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
            Box(Modifier.offset(y = (-28).dp).clip(CircleShape).background(dc.bgPrimary).padding(4.dp)) { Avatar(a.avatar, 56.dp) }
            Column(Modifier.offset(y = (-18).dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(a.name, color = dc.header, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (active) { Spacer(Modifier.width(8.dp)); Badge(tr("Actif"), dc.positive) }
                }
                Text(a.username, color = dc.muted, fontSize = 13.5.sp, maxLines = 1)
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!active) DButton("Utiliser ce compte", onUse, small = true)
                    DButton("Oublier", onForget, icon = Ic.Logout, small = true, kind = BtnKind.SECONDARY)
                }
            }
        }
    }
}
