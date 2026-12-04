package app.fluxerhooks.ui.editor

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.fluxerhooks.ui.BtnKind
import app.fluxerhooks.ui.DButton
import app.fluxerhooks.ui.DSheet
import app.fluxerhooks.ui.Ic
import app.fluxerhooks.ui.Lenient
import app.fluxerhooks.ui.Markdown
import app.fluxerhooks.ui.MdPlace
import app.fluxerhooks.ui.hand
import app.fluxerhooks.ui.legacy.AppIcon
import app.fluxerhooks.ui.legacy.LIcon
import app.fluxerhooks.ui.legacy.LocalLegacy
import app.fluxerhooks.ui.str
import app.fluxerhooks.ui.theme.Dc
import app.fluxerhooks.ui.theme.Shapes
import app.fluxerhooks.ui.tr
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/* Guides (ancienne app : onglet « Guides » du panneau du profil), dans les deux interfaces. */

/** Icône Phosphor d'un guide (interface actuelle) d'après son icône de l'ancienne app. */
private fun guideIcon(name: String): ImageVector = when (name) {
    "rocket-launch-outline" -> Ic.NewReleases
    "format-text" -> Ic.TextContent
    "at" -> Ic.Mention
    "card-text-outline" -> Ic.Message
    "account-edit-outline" -> Ic.Account
    "forum-outline" -> Ic.Forum
    "pencil-box-outline" -> Ic.Edit
    "lead-pencil" -> Ic.Rename
    "archive-outline" -> Ic.Backup
    "timer-outline" -> Ic.Timer
    "history" -> Ic.History
    else -> Ic.About
}

@Composable
private fun GuideIcon(g: Guide, size: androidx.compose.ui.unit.Dp) {
    val dc = Dc.c
    val legacy = LocalLegacy.current
    Box(
        Modifier.size(size).clip(if (legacy != null) RoundedCornerShape(legacy.radiusSm) else Shapes.md).background(legacy?.accentSoft ?: dc.brand.copy(alpha = 0.18f)),
        contentAlignment = Alignment.Center,
    ) {
        if (legacy != null) LIcon(g.icon, size * 0.55f, legacy.accent, mci = true)
        else androidx.compose.material3.Icon(guideIcon(g.icon), null, tint = dc.brand, modifier = Modifier.size(size * 0.55f))
    }
}

/**
 * Liste des guides, puis le guide ouvert. Un exemple s'ajoute au brouillon comme nouveau message ;
 * un modèle cité s'ajoute à la suite des messages.
 */
@Composable
fun GuidesContent(editor: EditorModel, onUsed: () -> Unit) {
    val dc = Dc.c
    val legacy = LocalLegacy.current
    var open by remember { mutableStateOf<String?>(null) }
    val guide = GUIDES.firstOrNull { it.id == open }
    val text = legacy?.text ?: dc.header
    val muted = legacy?.textMuted ?: dc.muted
    if (guide == null) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(tr("Tout ce que tu peux faire avec les messages FluxerHooks, et comment bien les rédiger."), color = muted, fontSize = 13.sp, lineHeight = 18.sp)
            for (g in GUIDES) {
                val shape = if (legacy != null) RoundedCornerShape(legacy.radius) else Shapes.md
                Row(
                    Modifier.fillMaxWidth().clip(shape).background(legacy?.surface ?: dc.bgSecondary).border(1.dp, legacy?.border ?: dc.divider, shape)
                        .hand().clickable { open = g.id }.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    GuideIcon(g, 38.dp)
                    Column(Modifier.weight(1f)) {
                        Text(tr(g.title), color = text, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
                        Text(tr(g.summary), color = muted, fontSize = 12.sp, maxLines = 2)
                    }
                    AppIcon(Ic.ChevronRight, null, legacy?.textFaint ?: dc.interactive, 16.dp)
                }
            }
        }
        return
    }
    val clip = LocalClipboardManager.current
    val templates = remember { runCatching { (Lenient.parseToJsonElement(editor.core.templatesJson()) as JsonArray).mapNotNull { it as? JsonObject } }.getOrDefault(emptyList()) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.hand().clickable { open = null }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            AppIcon(Ic.ChevronLeft, null, legacy?.accent ?: dc.brand, 16.dp)
            Text(tr("Tous les guides"), color = legacy?.accent ?: dc.brand, fontWeight = FontWeight.Bold, fontSize = 13.sp)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GuideIcon(guide, 40.dp)
            Text(tr(guide.title), color = text, fontSize = 18.sp, fontWeight = FontWeight.Black, modifier = Modifier.weight(1f))
        }
        for (b in guide.blocks) {
            when (b) {
                is GuideBlock.P -> Text(tr(b.text), color = legacy?.text ?: dc.text, fontSize = 14.sp, lineHeight = 20.sp)
                is GuideBlock.Items -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (i in b.items) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("•", color = legacy?.accent ?: dc.brand, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            Text(tr(i), color = legacy?.text ?: dc.text, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.weight(1f))
                        }
                    }
                }
                is GuideBlock.Example -> {
                    val shape = if (legacy != null) RoundedCornerShape(legacy.radiusSm) else Shapes.md
                    Column(
                        Modifier.fillMaxWidth().clip(shape).background(legacy?.surface ?: dc.bgSecondary).border(1.dp, legacy?.border ?: dc.divider, shape).padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        b.label?.let { Text(tr(it).uppercase(), color = muted, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.6.sp) }
                        Box(Modifier.fillMaxWidth().clip(shape).background(legacy?.palette?.codeBg ?: dc.codeBg).padding(10.dp)) {
                            Text(b.code, color = legacy?.text ?: dc.text, fontFamily = FontFamily.Monospace, fontSize = 13.sp)
                        }
                        Markdown(b.code, place = MdPlace.STANDARD, style = TextStyle(fontSize = 15.sp, lineHeight = 21.sp, color = legacy?.text ?: dc.text))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            DButton("Copier", { clip.setText(AnnotatedString(b.code)); editor.notice = Notice(true, tr("Exemple copié.")) }, icon = Ic.Duplicate, kind = BtnKind.SECONDARY, small = true)
                            DButton("Ajouter au brouillon", {
                                val n = editor.state.messages.size
                                editor.addMessage(false)
                                editor.setText("/messages/$n/content", b.code)
                                editor.notice = Notice(true, tr("Exemple ajouté au brouillon."))
                            }, icon = Ic.Add, small = true)
                        }
                    }
                }
                is GuideBlock.Templates -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (id in b.ids) {
                        val tpl = templates.firstOrNull { it.str("id") == id } ?: continue
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(tr(tpl.str("name").orEmpty()), color = text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, modifier = Modifier.weight(1f))
                            DButton("Utiliser", {
                                val err = editor.tryApply { editor.core.loadTemplate(id, true) }
                                editor.notice = if (err != null) Notice(false, err) else Notice(true, tr("Modèle « {0} » ajouté.", "0" to tr(tpl.str("name").orEmpty())))
                                if (err == null) onUsed()
                            }, icon = Ic.Add, kind = BtnKind.SECONDARY, small = true)
                        }
                    }
                }
            }
        }
    }
}

/** Les guides dans une feuille (interface actuelle). */
@Composable
fun GuidesSheet(editor: EditorModel, onDismiss: () -> Unit) {
    DSheet(onDismiss) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(tr("Guides"), style = MaterialTheme.typography.titleLarge)
            GuidesContent(editor, onUsed = onDismiss)
        }
    }
}
