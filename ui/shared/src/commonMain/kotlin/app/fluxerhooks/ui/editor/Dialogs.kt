// Porté de DiscoAppHooks (ui/Dialogs.kt) : mêmes dialogues et feuille d'envoi, sur le modèle
// de FluxerHooks (destinations : webhooks ou salon du bot), apparence de Fluxer.
@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package app.fluxerhooks.ui.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.fluxerhooks.ui.*
import app.fluxerhooks.ui.theme.Dc
import app.fluxerhooks.ui.theme.Shapes

@Suppress("DEPRECATION")
@Composable
private fun clipboard() = androidx.compose.ui.platform.LocalClipboardManager.current

@Composable
fun PasteButton(onPaste: (String) -> Unit) {
    val clip = clipboard()
    IconAction(Ic.Paste, "Coller", { clip.getText()?.text?.let(onPaste) }, size = 28.dp)
}

/** Importer : remplace les messages, ou les ajoute à la suite. */
@Composable
fun ImportDialog(model: EditorModel, initial: String, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(initial) }
    var error by remember { mutableStateOf<String?>(null) }
    DDialog("Importer", onDismiss, confirmText = "Remplacer", confirmEnabled = text.isNotBlank(), onConfirm = {
        error = model.importText(text)
        if (error == null) onDismiss()
    }) {
        Hint("Colle du JSON : export FluxerHooks, message ou payload de webhook, ou données Discohook.")
        DField(
            text, { text = it; error = null }, "JSON", singleLine = false, minLines = 5, monospace = true,
            trailing = { PasteButton { text = it } },
        )
        ErrorBox(error)
        DButton("Ajouter à la suite des messages", {
            error = model.appendText(text)
            if (error == null) onDismiss()
        }, kind = BtnKind.SECONDARY, enabled = text.isNotBlank(), modifier = Modifier.fillMaxWidth())
    }
}

/** Exporter : JSON à copier (avec ou sans les webhooks). */
@Composable
fun ExportDialog(model: EditorModel, onDismiss: () -> Unit) {
    val clip = clipboard()
    val toast = LocalToast.current
    var withTargets by remember { mutableStateOf(false) }
    val json = remember(withTargets, model.state) { model.export(withTargets) }
    DDialog("Exporter", onDismiss, confirmText = "Copier", onConfirm = {
        clip.setText(AnnotatedString(json)); toast("JSON copié"); onDismiss()
    }) {
        DSwitch(
            "Inclure les webhooks", withTargets, { withTargets = it },
            subtitle = "Les URL de webhook permettent à quiconque de publier : ne les partage pas.",
        )
        Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
            DField(json, {}, null, singleLine = false, minLines = 6, monospace = true)
        }
    }
}

/** Nomme un message (éditeur seulement, jamais envoyé sur Fluxer). */
@Composable
fun RenameMessageDialog(model: EditorModel, index: Int, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(model.messageName(index)) }
    val apply = { model.setText("/messages/$index/_name", name.trim()); onDismiss() }
    DDialog("Renommer le message", onDismiss, confirmText = "Enregistrer", onConfirm = apply) {
        DField(
            name, { name = it }, "Nom", placeholder = tr("Message {0}", "0" to (index + 1)), maxLength = 80, onDone = apply,
            trailing = if (name.isNotEmpty()) ({ IconAction(Ic.Close, "Effacer", { name = "" }, size = 28.dp) }) else null,
        )
        Hint(tr("Pour t'y retrouver dans l'éditeur : le nom n'est pas envoyé sur Fluxer. Laisse vide pour revenir à « Message {0} ».", "0" to (index + 1)))
    }
}

/** JSON d'un élément du document (message, embed, champ…), modifiable. */
@Composable
fun ElementJsonDialog(model: EditorModel, path: String, title: String, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(model.elementJson(path)) }
    var error by remember { mutableStateOf<String?>(null) }
    val clip = clipboard()
    val toast = LocalToast.current
    DDialog(title, onDismiss, confirmText = "Appliquer", onConfirm = {
        error = model.replaceJson(path, text)
        if (error == null) onDismiss()
    }) {
        ErrorBox(error)
        Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
            DField(text, { text = it; error = null }, null, singleLine = false, minLines = 10, monospace = true)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DButton("Copier", { clip.setText(AnnotatedString(text)); toast("JSON copié") }, kind = BtnKind.SECONDARY, small = true, icon = Ic.Duplicate)
            DButton("Coller", { clip.getText()?.text?.let { text = it } }, kind = BtnKind.SECONDARY, small = true, icon = Ic.Paste)
        }
    }
}

/** Charger un message déjà envoyé (pour le modifier), ou le supprimer sur Fluxer. */
@Composable
fun RestoreDialog(model: EditorModel, index: Int, onDismiss: () -> Unit) {
    val targets = model.state.targets.filter { isSendableUrl(it.url) }
    var target by remember { mutableStateOf(targets.firstOrNull { it.enabled }?.id ?: targets.firstOrNull()?.id) }
    val url = targets.firstOrNull { it.id == target }?.url
    var link by remember { mutableStateOf(model.state.messages.getOrNull(index)?.reference.orEmpty()) }
    var confirmDelete by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    DDialog(
        "Charger un message envoyé", onDismiss, confirmText = "Charger", loading = model.working,
        confirmEnabled = url != null && link.isNotBlank(),
        onConfirm = {
            error = null
            url?.let { model.restoreMessage(index, it, link, { e -> error = e }) { onDismiss() } }
        },
    ) {
        ErrorBox(error)
        if (targets.isEmpty()) {
            Hint("Ajoute d'abord le webhook (ou le salon du bot) qui a envoyé le message.", color = Dc.c.warning)
        } else {
            DSelect("Auteur du message", targets.map { it.id to targetName(it) }, target, { target = it })
        }
        DField(
            link, { link = it; error = null }, "Lien ou ID du message", placeholder = "Appui long sur le message → Copier le lien",
            keyboardType = KeyboardType.Uri, trailing = { PasteButton { link = it.trim() } },
        )
        Hint(tr("Le message remplace « {0} » dans l'éditeur ; le prochain envoi le modifiera sur Fluxer.", "0" to (model.messageLabel(index))))
        DButton(
            "Supprimer ce message sur Fluxer", { confirmDelete = true }, kind = BtnKind.DANGER, small = true,
            icon = Ic.Delete, enabled = url != null && link.isNotBlank() && !model.working,
        )
    }
    if (confirmDelete) {
        ConfirmDialog(
            "Supprimer sur Fluxer ?", "Le message sera définitivement supprimé du salon. Cette action est irréversible.",
            confirm = "Supprimer",
            onConfirm = { url?.let { model.deleteRemote(index, it, link, { e -> error = e }) { onDismiss() } } },
            onDismiss = { confirmDelete = false },
        )
    }
}

/* ── envoi ─────────────────────────────────────────────────────────────── */

/** Feuille d'envoi : destinations et messages à cocher, puis le résultat de chaque envoi. */
@Composable
fun SendSheet(model: EditorModel, onDismiss: () -> Unit) {
    DSheet({ if (!model.sending) { model.clearSendRows(); onDismiss() } }) {
        SendSheetContent(model, Modifier.verticalScroll(rememberScrollState()))
    }
}

@Composable
fun SendSheetContent(model: EditorModel, modifier: Modifier = Modifier) {
    val dc = Dc.c
    val targets = model.state.targets.filter { isSendableUrl(it.url) }
    val messages = model.state.messages
    var selectedTargets by remember { mutableStateOf(targets.filter { it.enabled }.map { it.id }.toSet()) }
    var selectedMessages by remember { mutableStateOf(messages.map { it.id }.toSet()) }
    Column(
        modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(tr("Envoyer"), style = MaterialTheme.typography.titleLarge)
        if (model.sendRows.isNotEmpty()) {
            SendResults(model)
            return@Column
        }
        if (targets.isEmpty()) {
            Hint("Aucune destination : ajoute un webhook, ou choisis le salon du bot, dans Intégrations.")
            return@Column
        }
        SectionTitle("Destinations")
        for (t in targets) {
            CheckRow(t.id in selectedTargets, { selectedTargets = if (it) selectedTargets + t.id else selectedTargets - t.id }) {
                val avatar = webhookAvatarUrl(infoOf(t), app.fluxerhooks.ui.LocalMediaHost.current)
                if (t.url.startsWith("bot:")) ThingIcon(Ic.Bot, 28.dp) else Avatar(avatar, 28.dp, fallbackIndex = app.fluxerhooks.ui.defaultAvatarIndex(webhookId(t)))
                Spacer(Modifier.width(8.dp))
                Text(targetName(t), color = dc.text, fontWeight = FontWeight.Medium, maxLines = 1)
            }
        }
        SectionTitle("Messages")
        messages.forEachIndexed { i, m ->
            val editing = m.reference.isNotBlank()
            val errors = model.allIssues.filterKeys { it == "/messages/$i" || it.startsWith("/messages/$i/") }.values.flatten().count { it.severity == Severity.ERROR }
            CheckRow(m.id in selectedMessages, { selectedMessages = if (it) selectedMessages + m.id else selectedMessages - m.id }) {
                Column(Modifier.weight(1f)) {
                    Text(model.messageLabel(i), color = dc.text, fontWeight = FontWeight.Medium)
                    Text(
                        when {
                            errors > 0 -> tr("{0} erreur(s) : sera refusé", "0" to (errors))
                            editing -> tr("Modification du message existant")
                            m.threadName.isNotBlank() && (model.forumDestination != null || !model.destinationKnown) -> tr("Nouveau post de forum")
                            m.threadName.isNotBlank() || m.newThread != null -> tr("Nouveau message · nouveau fil")
                            m.threadId.isNotBlank() -> tr("Dans un fil existant")
                            else -> tr("Nouveau message")
                        },
                        color = if (errors > 0) dc.danger else dc.muted, fontSize = 12.sp,
                    )
                }
                if (editing) Badge("MODIF", dc.warning)
            }
        }
        val n = selectedMessages.size * selectedTargets.size
        DButton(
            if (n <= 1) "Envoyer" else tr("Envoyer ({0} envois)", "0" to (n)),
            { model.sendBatch(messages.map { it.id }.filter { it in selectedMessages }, targets.map { it.id }.filter { it in selectedTargets }) },
            icon = Ic.Send, modifier = Modifier.fillMaxWidth(), enabled = n > 0,
        )
        Hint("Les messages partent dans l'ordre, une destination après l'autre.")
    }
}

@Composable
private fun CheckRow(checked: Boolean, onChange: (Boolean) -> Unit, content: @Composable RowScope.() -> Unit) {
    val dc = Dc.c
    Row(
        Modifier.fillMaxWidth().clip(Shapes.md).background(dc.bgSecondary).hand().clickable { onChange(!checked) }.padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked, onChange, modifier = Modifier.hand(), colors = CheckboxDefaults.colors(checkedColor = dc.brand, uncheckedColor = dc.interactive, checkmarkColor = dc.brandText))
        content()
    }
}

@Composable
private fun SendResults(model: EditorModel) {
    val dc = Dc.c
    val clip = clipboard()
    val toast = LocalToast.current
    val singleTarget = model.sendRows.map { it.targetId }.distinct().size == 1
    for (row in model.sendRows) {
        Row(
            Modifier.fillMaxWidth().clip(Shapes.md).background(dc.bgSecondary).padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            when (row.status) {
                SendStatus.PENDING -> Icon(Ic.Clock, null, tint = dc.muted)
                SendStatus.RUNNING -> CircularProgressIndicator(Modifier.size(22.dp), color = dc.brand, strokeWidth = 2.dp)
                SendStatus.OK -> Icon(Ic.CheckCircle, null, tint = dc.positive)
                SendStatus.ERROR -> Icon(Ic.Error, null, tint = dc.danger)
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("${model.messageLabel(row.messageIndex)} → ${row.targetName}", color = dc.text, fontWeight = FontWeight.Medium)
                when (row.status) {
                    SendStatus.OK -> {
                        Text(if (row.edited) tr("Modifié") else tr("Envoyé"), color = dc.positive, fontSize = 12.sp)
                        // fil ouvert sous le message par le bot (ou pourquoi il ne l'a pas été)
                        threadNote(row.result?.note)?.let { (ok, text) ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Ic.Thread, null, tint = if (ok) dc.positive else dc.warning, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(text, color = if (ok) dc.positive else dc.warning, fontSize = 12.sp)
                            }
                        }
                    }
                    SendStatus.ERROR -> Text(row.detail ?: tr("Erreur"), color = dc.danger, fontSize = 12.sp)
                    else -> {}
                }
            }
            val r = row.result
            if (row.status == SendStatus.OK && r != null) {
                IconAction(Ic.Duplicate, "Copier l'ID du message", { clip.setText(AnnotatedString(r.messageId)); toast("ID copié") })
                if (!row.edited && singleTarget) {
                    IconAction(Ic.Link, "Lier pour modifier plus tard", {
                        model.linkMessage(row.messageId, r.messageId)
                        toast(tr("{0} lié : le prochain envoi le modifiera", "0" to (model.messageLabel(row.messageIndex))))
                    })
                }
            }
        }
    }
    if (!model.sending) {
        DButton("Terminé", { model.clearSendRows() }, kind = BtnKind.SECONDARY, modifier = Modifier.fillMaxWidth())
    }
}

/**
 * « Ajouter un message », comme DiscoAppHooks : message standard (contenu, embeds, boutons) ou
 * Components V2 (mise en page libre, que Fluxer prépare : badge « BIENTÔT »).
 */
@Composable
fun AddMessageDialog(model: EditorModel, onDismiss: () -> Unit) {
    val dc = Dc.c
    DDialog("Ajouter un message", onDismiss) {
        @Composable
        fun choice(title: String, desc: String, icon: androidx.compose.ui.graphics.vector.ImageVector, badge: String?, onClick: () -> Unit) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(Shapes.md)
                    .background(dc.bgSecondary)
                    .border(app.fluxerhooks.ui.theme.BorderWidth, dc.divider, Shapes.md)
                    .hand().clickable(onClick = onClick)
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(icon, null, tint = dc.header, modifier = Modifier.size(32.dp))
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(tr(title), fontWeight = FontWeight.SemiBold, fontSize = 17.sp, color = dc.header)
                        if (badge != null) { Spacer(Modifier.width(6.dp)); Badge(badge, dc.warning) }
                    }
                    Text(tr(desc), color = dc.muted, fontSize = 13.sp)
                }
            }
        }
        choice("Message standard", "Contenu, jusqu'à 10 embeds et des rangées de boutons.", Ic.Editor, null) {
            model.addMessage(false); onDismiss()
        }
        choice("Sondage", "Question et jusqu'à 10 réponses : les membres votent dans le salon.", Ic.Poll, null) {
            model.addPollMessage(); onDismiss()
        }
        choice("Components V2", "Conteneurs, sections, galeries, séparateurs, fichiers : mise en page libre.", Ic.CompV2, "BIENTÔT") {
            model.addMessage(true); onDismiss()
        }
    }
}
