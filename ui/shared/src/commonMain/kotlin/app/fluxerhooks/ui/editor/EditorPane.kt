@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.fluxerhooks.ui.editor

import app.fluxerhooks.ui.tr
import androidx.compose.foundation.background
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.draw.clip
import app.fluxerhooks.ui.ColorPickerDialog
import app.fluxerhooks.ui.TimestampField
import app.fluxerhooks.ui.FieldLabel
import app.fluxerhooks.ui.IconAction
import app.fluxerhooks.ui.theme.Shapes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.fluxerhooks.ui.Avatar
import app.fluxerhooks.ui.BtnKind
import app.fluxerhooks.ui.DBox
import app.fluxerhooks.ui.DButton
import app.fluxerhooks.ui.DField
import app.fluxerhooks.ui.DSwitch
import app.fluxerhooks.ui.Hint
import app.fluxerhooks.ui.Ic
import app.fluxerhooks.ui.ItemActions
import app.fluxerhooks.ui.LocalBottomInset
import app.fluxerhooks.ui.LocalIssues
import app.fluxerhooks.ui.MdLevel
import app.fluxerhooks.ui.PathField
import app.fluxerhooks.ui.ReorderBoxes
import app.fluxerhooks.ui.SectionTitle
import app.fluxerhooks.ui.Segmented
import app.fluxerhooks.ui.Severity
import app.fluxerhooks.ui.issueAt
import app.fluxerhooks.ui.theme.Dc
import androidx.compose.runtime.CompositionLocalProvider

/*
 * Éditeur : disposition de DiscoAppHooks (ui/Editor.kt) — intégrations, profil, une boîte par
 * message avec ses sous-boîtes, embeds déplaçables — dans l'apparence de Fluxer. Les messages,
 * embeds et champs se réordonnent par appui long sur leur en-tête.
 */

@Composable
fun EditorPane(model: EditorModel, modifier: Modifier = Modifier) {
    val dc = Dc.c
    val s = model.state
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val hasProfile = s.targets.any { it.url.isNotBlank() }
    val issueCount = model.errorCount + model.warningCount
    /** Ouvre les boîtes du chemin, fait défiler jusqu'à lui et met le curseur dans le champ. */
    fun goTo(rawPath: String) {
        scope.launch {
            val path = when {
                Regex("^/messages/\\d+/username$").matches(rawPath) && hasProfile -> "/messages/0/username"
                // message vide : on écrit dans son contenu ; embed vide : dans sa description
                Regex("^/messages/\\d+$").matches(rawPath) -> "$rawPath/content"
                Regex("^/messages/\\d+/embeds/\\d+$").matches(rawPath) -> "$rawPath/description"
                else -> rawPath
            }
            app.fluxerhooks.ui.openBoxes(*boxKeysFor(path, model.state).toTypedArray())
            val items = listOfNotNull("connections", if (hasProfile) "profile" else null, "messages", "add")
            val item = when {
                path == "/messages/0/username" && hasProfile -> "profile"
                path.startsWith("/messages") -> "messages"
                else -> "connections"
            }
            listState.animateScrollToItem(items.indexOf(item).coerceAtLeast(0))
            // Le champ du chemin le prend, sinon la boîte la plus proche (chemin parent).
            var candidate = path
            while (true) {
                app.fluxerhooks.ui.IssueNav.target = candidate
                kotlinx.coroutines.delay(900)
                if (app.fluxerhooks.ui.IssueNav.target == null) break
                candidate = candidate.substringBeforeLast('/', "")
                if (candidate.isEmpty() || candidate == "/messages") {
                    app.fluxerhooks.ui.IssueNav.target = null
                    break
                }
            }
        }
    }
    CompositionLocalProvider(LocalIssues provides model.issues) {
        Box(modifier.fillMaxSize()) {
            LazyColumn(
                Modifier.fillMaxSize().background(dc.bgPrimary),
                state = listState,
                // en haut : place pour la pastille des problèmes ; en bas : barre d'onglets et bulle d'aperçu
                contentPadding = PaddingValues(
                    start = 16.dp, end = 16.dp, top = if (issueCount > 0) 60.dp else 4.dp, bottom = LocalBottomInset.current + 24.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "connections") { ConnectionsCard(model) }
                if (hasProfile) item(key = "profile") { WebhookProfileBox(model) }
                item(key = "messages") {
                    ReorderBoxes(s.messages, { it.id }, onMove = { a, b -> model.move("/messages", a, b) }, spacing = 12.dp) { i, m, handle, dragging ->
                        MessageEditor(model, i, m, s.messages.size, handle, dragging)
                    }
                }
                item(key = "add") {
                    DButton(
                        "Ajouter un message", { model.insert("/messages", "message") }, icon = Ic.Add, modifier = Modifier.fillMaxWidth(),
                        enabled = s.messages.size < 10,
                    )
                }
            }
            if (issueCount > 0) IssuesPopup(model, ::goTo)
        }
    }
}

/** Boîtes à ouvrir pour atteindre un chemin (clés d'état des DBox). */
private fun boxKeysFor(path: String, s: EditorState): List<String> {
    val parts = path.trim('/').split('/')
    if (parts.firstOrNull() != "messages") return listOf("connections", "targets")
    val m = parts.getOrNull(1)?.toIntOrNull()?.let { s.messages.getOrNull(it) } ?: return emptyList()
    val rest = parts.drop(2)
    val keys = mutableListOf(m.id)
    when (rest.firstOrNull()) {
        "username", "avatar_url" -> if (path == "/messages/0/username") return listOf("webhook-profile")
        "thread_name", "thread_id", "reference", "threadMode", "applied_tags" -> keys += "${m.id}-thread"
        "suppressEmbeds", "suppressNotifications", "mentions" -> keys += "${m.id}-options"
        "embeds" -> {
            val e = rest.getOrNull(1)?.toIntOrNull()?.let { m.embeds.getOrNull(it) }
            if (e != null) {
                keys += e.id
                when (rest.getOrNull(2)) {
                    "author" -> keys += "${e.id}-author"
                    "title", "description", "url", "color" -> keys += "${e.id}-body"
                    "image", "thumbnail" -> keys += "${e.id}-images"
                    "footer", "timestamp" -> keys += "${e.id}-footer"
                    "fields" -> {
                        keys += "${e.id}-fields"
                        rest.getOrNull(3)?.toIntOrNull()?.let { e.fields.getOrNull(it) }?.let { keys += it.id }
                    }
                }
            }
        }
    }
    return keys
}

/**
 * Problèmes du document : pastille flottante en haut de l'éditeur ; touchée, elle déplie la liste,
 * et chaque problème amène directement au champ à corriger.
 */
@Composable
private fun BoxScope.IssuesPopup(model: EditorModel, goTo: (String) -> Unit) {
    val dc = Dc.c
    var open by remember { mutableStateOf(false) }
    val errors = model.errorCount
    val warnings = model.warningCount
    val color = if (errors > 0) dc.danger else dc.warning
    val issues = model.issues.values.flatten().sortedBy { if (it.severity == Severity.ERROR) 0 else 1 }
    if (open) {
        // toucher à côté referme la liste
        Box(
            Modifier.matchParentSize().clickable(
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null,
            ) { open = false },
        )
    }
    Column(
        Modifier.align(Alignment.TopCenter).padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            Modifier
                .shadow(8.dp, androidx.compose.foundation.shape.CircleShape)
                .clip(androidx.compose.foundation.shape.CircleShape)
                .background(dc.solid(dc.bgFloating))
                .border(1.dp, color.copy(alpha = 0.6f), androidx.compose.foundation.shape.CircleShape)
                .clickable { open = !open }
                .padding(start = 12.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(if (errors > 0) Ic.Error else Ic.Warning, null, tint = color, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                if (errors > 0) tr(if (errors > 1) "{0} erreurs à corriger" else "{0} erreur à corriger", "0" to errors)
                else tr(if (warnings > 1) "{0} avertissements" else "{0} avertissement", "0" to warnings),
                color = dc.header, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, fontSize = 14.sp,
            )
            if (errors > 0 && warnings > 0) {
                Spacer(Modifier.width(6.dp))
                Text("· " + tr(if (warnings > 1) "{0} avertissements" else "{0} avertissement", "0" to warnings), color = dc.muted, fontSize = 13.sp)
            }
            Spacer(Modifier.width(4.dp))
            val rot by androidx.compose.animation.core.animateFloatAsState(if (open) 180f else 0f, label = "chevron")
            Icon(Ic.Expand, null, tint = dc.interactive, modifier = Modifier.size(18.dp).graphicsLayer { rotationZ = rot })
        }
        androidx.compose.animation.AnimatedVisibility(
            open,
            enter = androidx.compose.animation.fadeIn() + androidx.compose.animation.expandVertically(),
            exit = androidx.compose.animation.fadeOut() + androidx.compose.animation.shrinkVertically(),
        ) {
            Column(
                Modifier
                    .padding(top = 8.dp)
                    .fillMaxWidth()
                    .shadow(12.dp, app.fluxerhooks.ui.theme.Shapes.lg)
                    .clip(app.fluxerhooks.ui.theme.Shapes.lg)
                    .background(dc.solid(dc.bgFloating))
                    .border(1.dp, dc.border, app.fluxerhooks.ui.theme.Shapes.lg)
                    .heightIn(max = 420.dp)
                    .verticalScroll(androidx.compose.foundation.rememberScrollState())
                    .padding(vertical = 6.dp),
            ) {
                if (errors > 0) {
                    Text(
                        tr("Fluxer refuserait ces messages en l'état"), color = dc.muted, fontSize = 12.sp,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    )
                }
                issues.take(60).forEachIndexed { i, issue ->
                    if (i > 0) androidx.compose.material3.HorizontalDivider(color = dc.divider, modifier = Modifier.padding(start = 42.dp))
                    val err = issue.severity == Severity.ERROR
                    Row(
                        Modifier.fillMaxWidth().clickable { open = false; goTo(issue.path) }.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(if (err) Ic.Error else Ic.Warning, null, tint = if (err) dc.danger else dc.warning, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(describePath(issue.path), fontSize = 12.sp, color = dc.muted, maxLines = 1)
                            Text(issue.message, fontSize = 14.sp, color = dc.text)
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(tr("Corriger"), color = dc.link, fontSize = 13.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                        Icon(Ic.ChevronRight, null, tint = dc.link, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
    }
}

/** Emplacement lisible d'un problème. */
fun describePath(path: String): String {
    val parts = path.trim('/').split('/')
    val out = mutableListOf<String>()
    var i = 0
    while (i < parts.size) {
        val p = parts[i]
        val next = parts.getOrNull(i + 1)?.toIntOrNull()
        when (p) {
            "messages" -> { out += tr("Message {0}", "0" to ((next ?: 0) + 1)); i++ }
            "embeds" -> { out += tr("Embed {0}", "0" to ((next ?: 0) + 1)); i++ }
            "fields" -> { out += tr("Champ {0}", "0" to ((next ?: 0) + 1)); i++ }
            else -> out += tr(when (p) {
                "content" -> "Contenu"; "title" -> "Titre"; "description" -> "Description"; "url" -> "URL"
                "name" -> "Nom"; "value" -> "Valeur"; "footer" -> "Pied de page"; "author" -> "Auteur"
                "text" -> "Texte"; "username" -> "Nom"; "avatar_url" -> "Avatar"; "thread_name" -> "Titre du post"
                "reference" -> "Lien du message"; "image" -> "Image"; "thumbnail" -> "Miniature"
                "embeds" -> "Embeds"; "fields" -> "Champs"
                else -> p
            })
        }
        i++
    }
    return out.joinToString(" › ")
}

/* ── webhooks et bot ───────────────────────────────────────────────────── */

@Composable
private fun ConnectionsCard(model: EditorModel) {
    val n = model.state.targets.count { it.url.isNotBlank() }
    val summary = if (n == 0) "Aucun webhook · touche pour en ajouter" else tr(if (n > 1) "{0} destinations" else "{0} destination", "0" to n)
    DBox("connections", "Intégrations", subtitle = summary) {
        DBox("targets", "Webhooks", subtitle = if (n == 0) null else "$n") {
            model.state.targets.forEachIndexed { i, t ->
                key(t.id) {
                    val valid = t.url.isBlank() || isSendableUrl(t.url)
                    Row(verticalAlignment = Alignment.Bottom) {
                        DField(
                            t.url, { v -> model.setText("/targets/$i/url", v) },
                            label = if (i == 0) "URL du webhook ou bot:<salon>" else null,
                            modifier = Modifier.weight(1f),
                            placeholder = "https://fluxer.com/api/webhooks/…",
                            keyboardType = KeyboardType.Uri,
                            error = if (valid) null else app.fluxerhooks.ui.Issue("", "URL de webhook invalide.", Severity.ERROR),
                        )
                    }
                    DSwitch("Envoyer vers cette destination", t.enabled, { v -> model.setBool("/targets/$i/enabled", v) })
                    if (model.state.targets.size > 1) {
                        DButton("Retirer", { model.remove("/targets/$i") }, kind = BtnKind.GHOST, small = true, icon = Ic.Delete)
                    }
                }
            }
            DButton("Ajouter un webhook", { model.insert("/targets", "target") }, icon = Ic.Add, kind = BtnKind.SECONDARY, small = true)
        }
    }
}

/** Nom et avatar de publication, communs à tous les messages. */
@Composable
private fun WebhookProfileBox(model: EditorModel) {
    val first = model.state.messages.firstOrNull() ?: DraftMessage()
    val mixed = model.state.messages.map { it.username to it.avatarUrl }.distinct().size > 1
    DBox(
        "webhook-profile", "Profil",
        subtitle = first.username.ifBlank { "profil du webhook" },
        issuePath = "/messages/0/username",
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Avatar(first.avatarUrl, 44.dp)
            Spacer(Modifier.width(12.dp))
            DField(
                first.username, { model.setProfile("username", it) }, "Nom d'utilisateur",
                maxLength = Limits.USERNAME, placeholder = "Nom du webhook", error = issueAt("/messages/0/username"),
                navPath = "/messages/0/username",
            )
        }
        DField(first.avatarUrl, { model.setProfile("avatar_url", it) }, "URL de l'avatar", placeholder = "Avatar du webhook", keyboardType = KeyboardType.Uri)
        Hint(
            if (mixed) "Tes messages avaient des profils différents : modifier ici applique le même à tous."
            else "S'applique à tous les messages. Vide = le nom et l'avatar du webhook. (Un bot publie toujours avec son propre profil.)",
        )
    }
}

/* ── messages ──────────────────────────────────────────────────────────── */

private fun messageSubtitle(m: DraftMessage): String {
    if (m.threadMode == "forum_post" && m.threadName.isNotBlank()) return tr("Post : {0}", "0" to (m.threadName))
    m.content.takeIf { it.isNotBlank() }?.let { return it.lineSequence().first() }
    m.embeds.firstOrNull()?.let { e -> (e.title.ifBlank { e.description }).takeIf { it.isNotBlank() }?.let { return tr("Embed : {0}", "0" to (it)) } }
    return "Vide"
}

@Composable
private fun MessageEditor(model: EditorModel, index: Int, m: DraftMessage, count: Int, handle: Modifier?, dragging: Boolean) {
    val base = "/messages/$index"
    val badge = when {
        m.reference.isNotBlank() -> "MODIF"
        m.threadMode == "forum_post" -> "POST"
        else -> null
    }
    val dialogs = app.fluxerhooks.ui.LocalDialogs.current
    DBox(
        m.id, model.messageLabel(index), subtitle = messageSubtitle(m),
        issuePath = base, badge = badge, dragHandle = handle, dragging = dragging, initiallyOpen = count == 1,
        actions = {
            ItemActions(
                index, count,
                onMove = { a, b -> model.move("/messages", a, b) },
                onDelete = { model.remove(base) },
                onDuplicate = { model.duplicate(base) },
                canDuplicate = count < 10,
                jsonPath = base, jsonTitle = tr("JSON de {0}", "0" to (model.messageLabel(index))),
                extra = { dismiss ->
                    app.fluxerhooks.ui.MenuDivider()
                    app.fluxerhooks.ui.DMenuItem("Renommer", Ic.Rename, { dismiss(); dialogs(app.fluxerhooks.ui.EditorDialog.Rename(index)) })
                    app.fluxerhooks.ui.DMenuItem("Charger un message envoyé", Ic.Restore, { dismiss(); dialogs(app.fluxerhooks.ui.EditorDialog.Restore(index)) })
                },
            )
        },
    ) {
        PathField(
            model, "$base/content", m.content, "Contenu",
            singleLine = false, minLines = 3, maxLength = Limits.CONTENT, placeholder = "Écris ton message… (markdown Fluxer)", tools = true, markdown = MdLevel.FULL,
        )
        ThreadBox(model, m, base)
        EmbedsSection(model, m, base)
        OptionsBox(model, m, base)
        Row(verticalAlignment = Alignment.CenterVertically) {
            DButton(
                if (m.reference.isNotBlank()) "Mettre à jour ce message" else "Envoyer ce message", { model.send(m.id) },
                icon = Ic.Send, small = true, loading = model.busy == m.id, enabled = model.busy == null,
            )
            model.sent[m.id]?.let {
                Spacer(Modifier.width(10.dp))
                Hint(if (it.edited) "Mis à jour" else tr("Envoyé · {0}", "0" to (it.messageId)))
            }
        }
    }
}

@Composable
private fun ThreadBox(model: EditorModel, m: DraftMessage, base: String) {
    DBox("${m.id}-thread", "Fil, post de forum & modification", issuePath = "$base/thread_name") {
        Segmented(
            listOf("channel" to "Salon", "thread" to "Fil existant", "forum_post" to "Nouveau post"),
            m.threadMode, { v -> model.setText("$base/threadMode", v) },
        )
        when (m.threadMode) {
            "thread" -> PathField(model, "$base/thread_id", m.threadId, "ID du fil", keyboardType = KeyboardType.Number)
            "forum_post" -> PathField(model, "$base/thread_name", m.threadName, "Titre du post", maxLength = 100, required = true)
        }
        PathField(model, "$base/reference", m.reference, "Lien du message à modifier", placeholder = "Vide = nouveau message", keyboardType = KeyboardType.Uri)
    }
}

@Composable
private fun EmbedsSection(model: EditorModel, m: DraftMessage, base: String) {
    SectionTitle("Embeds · ${m.embeds.size}/${Limits.EMBEDS}")
    ReorderBoxes(m.embeds, { it.id }, onMove = { a, b -> model.move("$base/embeds", a, b) }, spacing = 12.dp) { i, e, handle, dragging ->
        EmbedEditor(model, m, base, i, e, handle, dragging)
    }
    DButton(
        "Ajouter un embed", { model.insert("$base/embeds", "embed") }, icon = Ic.Add,
        kind = BtnKind.SECONDARY, modifier = Modifier.fillMaxWidth(), enabled = m.embeds.size < Limits.EMBEDS,
    )
}

@Composable
private fun EmbedEditor(model: EditorModel, m: DraftMessage, base: String, i: Int, e: Embed, handle: Modifier?, dragging: Boolean) {
    val dc = Dc.c
    val p = "$base/embeds/$i"
    DBox(
        e.id, tr("Embed {0}", "0" to (i + 1)), subtitle = e.title.ifBlank { e.description.ifBlank { e.author.name } }.ifBlank { null },
        accent = e.color?.let { Color(0xFF000000 or it) } ?: dc.embedBorder,
        issuePath = p, dragHandle = handle, dragging = dragging,
        actions = {
            ItemActions(i, m.embeds.size, { a, b -> model.move("$base/embeds", a, b) }, { model.remove(p) }, { model.duplicate(p) }, m.embeds.size < Limits.EMBEDS, jsonPath = p, jsonTitle = tr("JSON de l'embed {0}", "0" to (i + 1)))
        },
    ) {
        DBox("${e.id}-author", "Auteur", issuePath = "$p/author") {
            PathField(model, "$p/author/name", e.author.name, "Nom", maxLength = Limits.AUTHOR)
            PathField(model, "$p/author/url", e.author.url, "URL", keyboardType = KeyboardType.Uri, placeholder = "https://…")
            PathField(model, "$p/author/icon_url", e.author.iconUrl, "URL de l'icône", keyboardType = KeyboardType.Uri, placeholder = "https://…")
        }
        DBox("${e.id}-body", "Corps", issuePath = "$p/title") {
            PathField(model, "$p/title", e.title, "Titre", maxLength = Limits.TITLE, markdown = MdLevel.TITLE)
            PathField(model, "$p/url", e.url, "URL du titre", keyboardType = KeyboardType.Uri, placeholder = "https://…")
            PathField(model, "$p/description", e.description, "Description", singleLine = false, minLines = 3, maxLength = Limits.DESCRIPTION, tools = true, markdown = MdLevel.FULL)
            ColorField("Couleur", e.color) { c -> model.setNumber("$p/color", c) }
        }
        DBox("${e.id}-fields", "Champs · ${e.fields.size}/${Limits.FIELDS}", issuePath = "$p/fields") {
            e.fields.forEachIndexed { fi, f ->
                key(f.id) {
                    val fp = "$p/fields/$fi"
                    DBox(
                        f.id, tr("Champ {0}", "0" to (fi + 1)), issuePath = fp,
                        subtitle = f.name.takeIf { it.isNotBlank() }?.lineSequence()?.first(),
                        actions = {
                            ItemActions(fi, e.fields.size, { a, b -> model.move("$p/fields", a, b) }, { model.remove(fp) }, { model.duplicate(fp) }, e.fields.size < Limits.FIELDS, jsonPath = fp, jsonTitle = tr("JSON du champ {0}", "0" to (fi + 1)))
                        },
                    ) {
                        // Fluxer exige le nom et la valeur, marqués « requis » comme dans Discohook.
                        PathField(model, "$fp/name", f.name, "Nom", maxLength = Limits.FIELD_NAME, required = true, markdown = MdLevel.TITLE)
                        PathField(model, "$fp/value", f.value, "Valeur", singleLine = false, minLines = 2, maxLength = Limits.FIELD_VALUE, tools = true, required = true, markdown = MdLevel.FULL)
                        DSwitch("En ligne", f.inline, { v -> model.setBool("$fp/inline", v) }, subtitle = "Jusqu'à 3 champs côte à côte")
                    }
                }
            }
            DButton("Ajouter un champ", { model.insert("$p/fields", "field") }, icon = Ic.Add, kind = BtnKind.SECONDARY, small = true, enabled = e.fields.size < Limits.FIELDS)
        }
        DBox("${e.id}-images", "Images", issuePath = "$p/image") {
            PathField(model, "$p/image/url", e.image.url, "Image", keyboardType = KeyboardType.Uri, placeholder = "https://… ou attachment://…")
            PathField(model, "$p/thumbnail/url", e.thumbnail.url, "Miniature", keyboardType = KeyboardType.Uri, placeholder = "https://… ou attachment://…")
        }
        DBox("${e.id}-footer", "Pied de page", issuePath = "$p/footer") {
            PathField(model, "$p/footer/text", e.footer.text, "Texte", singleLine = false, maxLength = Limits.FOOTER)
            PathField(model, "$p/footer/icon_url", e.footer.iconUrl, "URL de l'icône", keyboardType = KeyboardType.Uri, placeholder = "https://…")
            TimestampField(e.timestamp, { iso -> model.setJson("$p/timestamp", iso?.let { "\"$it\"" } ?: "null") }, issueAt("$p/timestamp")?.message)
        }
    }
}

/** Couleur de l'embed : la pastille ouvre le sélecteur de couleur (comme DiscoAppHooks). */
@Composable
fun ColorField(label: String, color: Long?, onChange: (Long?) -> Unit) {
    val dc = Dc.c
    var picking by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FieldLabel(label)
        Row(
            Modifier.fillMaxWidth().clip(Shapes.md).background(dc.input).padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(36.dp).clip(Shapes.md)
                    .background(color?.let { Color(0xFF000000 or it) } ?: dc.bgTertiary)
                    .border(1.dp, if (color == null) dc.interactive.copy(alpha = 0.5f) else dc.border, Shapes.md)
                    .clickable { picking = true },
                contentAlignment = Alignment.Center,
            ) {
                if (color == null) Icon(Ic.Add, "Choisir une couleur", tint = dc.interactive, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(10.dp))
            Text(
                colorToHex(color).ifEmpty { "Aucune" }, color = if (color != null) dc.text else dc.muted,
                modifier = Modifier.weight(1f).clickable { picking = true },
            )
            if (color != null) IconAction(Ic.Close, "Retirer la couleur", { onChange(null) }, size = 32.dp)
        }
    }
    if (picking) ColorPickerDialog(color, onDismiss = { picking = false }, onPick = { onChange(it); picking = false })
}

@Composable
private fun OptionsBox(model: EditorModel, m: DraftMessage, base: String) {
    DBox("${m.id}-options", "Options") {
        DSwitch("Masquer les aperçus de liens", m.suppressEmbeds, { v -> model.setBool("$base/suppressEmbeds", v) })
        DSwitch("Message silencieux", m.suppressNotifications, { v -> model.setBool("$base/suppressNotifications", v) }, subtitle = "Pas de notification pour les membres")
        SectionTitle("Mentions autorisées")
        Segmented(
            listOf("none" to "Aucune", "users" to "Membres", "users_roles" to "Membres et rôles", "all" to "Toutes"),
            m.mentions, { v -> model.setText("$base/mentions", v) },
        )
    }
}
