package app.fluxerhooks.ui.profile

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.fluxerhooks.ui.ConfirmDialog
import app.fluxerhooks.ui.DDialog
import app.fluxerhooks.ui.DField
import app.fluxerhooks.ui.DMenu
import app.fluxerhooks.ui.DMenuItem
import app.fluxerhooks.ui.FieldLabel
import app.fluxerhooks.ui.Ic
import app.fluxerhooks.ui.MenuDivider
import app.fluxerhooks.ui.hand
import app.fluxerhooks.ui.legacy.LocalLegacy
import app.fluxerhooks.ui.theme.Dc
import app.fluxerhooks.ui.tr

/*
 * Dossiers de la bibliothèque (ancienne app : « Tous les dossiers », « Sans dossier », « + Dossier »),
 * dans les deux interfaces. Filtre : null = tous, "" = sans dossier, sinon l'id du dossier.
 */

/** Couleurs proposées pour un dossier (celles d'accent de l'app). */
val FOLDER_COLORS = listOf("#4641D9", "#5865F2", "#7C3AED", "#DB2777", "#E11D48", "#EA580C", "#16A34A", "#0891B2", "#0EA5E9", "#64748B")

fun folderColor(hex: String, fallback: Color): Color =
    hex.removePrefix("#").takeIf { it.length == 6 }?.toLongOrNull(16)?.let { Color(0xFF000000 or it) } ?: fallback

/** Un élément est dans le filtre de dossier choisi. */
fun inFolder(itemFolder: String?, filter: String?, folders: List<FolderRow>): Boolean = when (filter) {
    null -> true
    "" -> itemFolder == null || folders.none { it.id == itemFolder }
    else -> itemFolder == filter
}

/**
 * Pastilles des dossiers : tous, sans dossier, chaque dossier (appui long : renommer, supprimer),
 * et « + Dossier ».
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FolderBar(model: ProfileModel, selected: String?, onSelect: (String?) -> Unit, modifier: Modifier = Modifier) {
    val legacy = LocalLegacy.current
    val dc = Dc.c
    var creating by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<FolderRow?>(null) }
    var menuFor by remember { mutableStateOf<FolderRow?>(null) }
    var deleting by remember { mutableStateOf<FolderRow?>(null) }

    @Composable
    fun chip(label: String, on: Boolean, icon: androidx.compose.ui.graphics.vector.ImageVector?, dot: Color?, onClick: () -> Unit, onLong: (() -> Unit)? = null) {
        val accent = legacy?.accent ?: dc.brand
        val bg = if (on) accent else legacy?.surface2 ?: dc.btnSecondary
        val fg = if (on) legacy?.onAccent ?: Color.White else legacy?.text ?: dc.header
        Row(
            Modifier
                .heightIn(min = 32.dp)
                .clip(CircleShape)
                .background(bg)
                .then(if (legacy != null) Modifier.border(1.dp, if (on) accent else legacy.border, CircleShape) else Modifier)
                .hand().combinedClickable(onClick = onClick, onLongClick = onLong)
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (icon != null) app.fluxerhooks.ui.legacy.AppIcon(icon, null, fg, 15.dp)
            if (dot != null) Box(Modifier.size(10.dp).clip(CircleShape).background(dot))
            Text(tr(label), color = fg, fontSize = if (legacy != null) 13.sp else 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }

    val content: @Composable () -> Unit = {
        chip("Tous les dossiers", selected == null, Ic.Folder, null, { onSelect(null) })
        chip("Sans dossier", selected == "", null, null, { onSelect("") })
        for (f in model.folders) {
            Box {
                chip(f.name, selected == f.id, null, folderColor(f.color, dc.brand), { onSelect(f.id) }, { menuFor = f })
                DMenu(menuFor == f, { menuFor = null }) {
                    DMenuItem("Renommer le dossier", Ic.Edit, { menuFor = null; editing = f })
                    MenuDivider()
                    DMenuItem("Supprimer le dossier", Ic.Delete, { menuFor = null; deleting = f }, danger = true)
                }
            }
        }
        chip("Dossier", false, Ic.Add, null, { creating = true })
    }
    if (legacy != null) {
        FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
    } else {
        Row(modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) { content() }
    }

    if (creating) {
        FolderDialog("Nouveau dossier", "", FOLDER_COLORS.first(), { creating = false }) { name, color ->
            model.createFolder(name, color)?.let { onSelect(it) }
        }
    }
    editing?.let { f ->
        FolderDialog("Renommer le dossier", f.name, f.color.ifBlank { FOLDER_COLORS.first() }, { editing = null }) { name, color -> model.renameFolder(f.id, name, color) }
    }
    deleting?.let { f ->
        ConfirmDialog(
            tr("Supprimer le dossier « {0} » ?", "0" to f.name), tr("Ses sauvegardes et modèles restent, sans dossier."),
            confirm = "Supprimer", onConfirm = { model.deleteFolder(f.id); if (selected == f.id) onSelect(null) }, onDismiss = { deleting = null },
        )
    }
}

/** Nom et couleur d'un dossier. */
@Composable
fun FolderDialog(title: String, initialName: String, initialColor: String, onDismiss: () -> Unit, onSave: (String, String) -> Unit) {
    var name by remember { mutableStateOf(initialName) }
    var color by remember { mutableStateOf(initialColor) }
    val dc = Dc.c
    val legacy = LocalLegacy.current
    val apply = { if (name.isNotBlank()) { onSave(name.trim(), color); onDismiss() } }
    DDialog(title, onDismiss, confirmText = "Enregistrer", confirmEnabled = name.isNotBlank(), onConfirm = apply) {
        DField(name, { name = it.take(60) }, "Nom", placeholder = "Annonces", onDone = apply)
        FieldLabel("Couleur")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            for (c in FOLDER_COLORS) {
                val on = c.equals(color, ignoreCase = true)
                Box(
                    Modifier.size(34.dp).clip(CircleShape).background(folderColor(c, dc.brand))
                        .then(if (on) Modifier.border(3.dp, legacy?.text ?: dc.header, CircleShape) else Modifier)
                        .hand().clickable { color = c },
                )
            }
        }
    }
}

/** Menu « Déplacer vers un dossier » d'une sauvegarde ou d'un modèle. */
@Composable
fun MoveToFolderMenu(model: ProfileModel, current: String?, expanded: Boolean, onDismiss: () -> Unit, onMove: (String?) -> Unit) {
    DMenu(expanded, onDismiss) {
        DMenuItem("Sans dossier", if (current == null) Ic.CheckCircle else Ic.Close, { onDismiss(); onMove(null) })
        for (f in model.folders) {
            MenuDivider()
            DMenuItem(f.name, if (current == f.id) Ic.CheckCircle else Ic.Folder, { onDismiss(); onMove(f.id) })
        }
    }
}
