@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.fluxerhooks.ui.editor

import app.fluxerhooks.ui.hand

import app.fluxerhooks.ui.theme.icicles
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
import app.fluxerhooks.ui.ReorderSlot
import androidx.compose.foundation.lazy.itemsIndexed
import app.fluxerhooks.ui.SectionTitle
import app.fluxerhooks.ui.Segmented
import app.fluxerhooks.ui.Severity
import app.fluxerhooks.ui.issueAt
import app.fluxerhooks.ui.theme.Dc
import app.fluxerhooks.ui.profile.ProfileModel
import androidx.compose.ui.focus.focusRequester
import androidx.compose.runtime.CompositionLocalProvider

/*
 * Éditeur : disposition de DiscoAppHooks (ui/Editor.kt) — intégrations, profil, une boîte par
 * message avec ses sous-boîtes, embeds déplaçables — dans l'apparence de Fluxer. Les messages,
 * embeds et champs se réordonnent par appui long sur leur en-tête.
 */

@Composable
fun EditorPane(
    model: EditorModel,
    modifier: Modifier = Modifier,
    profile: ProfileModel = rememberProfile(model),
) {
    val dc = Dc.c
    val s = model.state
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val hasProfile = model.webhookTargets.isNotEmpty()
    // Salons du serveur des webhooks : repère les forums (titre du post, tags) et nomme les salons.
    androidx.compose.runtime.LaunchedEffect(s.targets.map { it.url }) {
        model.ensureTargetInfo()
        if (s.targets.any { isSendableUrl(it.url) }) model.loadGuild()
    }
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
            val items = listOf("connections", "messages", "add")
            val item = when {
                path == "/messages/0/username" && hasProfile -> "connections"
                path.startsWith("/messages") -> "messages"
                else -> "connections"
            }
            listState.animateScrollToItem(items.indexOf(item).coerceAtLeast(0))
            focusPath(path)
        }
    }
    val reorder = app.fluxerhooks.ui.rememberReorderState(s.messages.map { it.id }, { a, b -> model.move("/messages", a, b) }, 12.dp)
    CompositionLocalProvider(LocalIssues provides model.issues) {
        Box(modifier.fillMaxSize()) {
            LazyColumn(
                Modifier.fillMaxSize().background(dc.bgPrimary),
                state = listState,
                // en haut : place pour la pastille des problèmes ; en bas : barre d'onglets et bulle d'aperçu
                contentPadding = PaddingValues(
                    start = 16.dp, end = 16.dp, top = (if (issueCount > 0) 60.dp else 4.dp) + app.fluxerhooks.ui.theme.snowInset(), bottom = LocalBottomInset.current + 24.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "connections") { ConnectionsCard(model, profile) }
                // un élément par message : seuls les messages à l'écran sont composés et mesurés
                itemsIndexed(s.messages, key = { _, m -> "msg:" + m.id }) { i, m ->
                    ReorderSlot(reorder, i, m.id) { handle, dragging ->
                        MessageEditor(model, profile, i, m, s.messages.size, handle, dragging)
                    }
                }
                item(key = "add") {
                    // DiscoAppHooks : un choix entre message standard et Components V2
                    val dialogs = app.fluxerhooks.ui.LocalDialogs.current
                    DButton(
                        "Ajouter un message", { dialogs(app.fluxerhooks.ui.EditorDialog.AddMessage) }, icon = Ic.Add, modifier = Modifier.fillMaxWidth(),
                        enabled = s.messages.size < 10,
                    )
                }
                item(key = "footer") { app.fluxerhooks.ui.updates.AppFooter(full = false) }
            }
            if (issueCount > 0) IssuesPopup(model, ::goTo)
        }
    }
}

/** Le champ du chemin prend le curseur, sinon la boîte la plus proche (chemin parent). */
internal suspend fun focusPath(path: String) {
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

/** Chemin où écrire pour corriger un problème (message vide : son contenu ; embed vide : sa description). */
internal fun editablePath(rawPath: String, hasProfile: Boolean): String = when {
    Regex("^/messages/\\d+/username$").matches(rawPath) && hasProfile -> "/messages/0/username"
    Regex("^/messages/\\d+$").matches(rawPath) -> "$rawPath/content"
    Regex("^/messages/\\d+/embeds/\\d+$").matches(rawPath) -> "$rawPath/description"
    else -> rawPath
}

/** Bot et compte (Intégrations) quand l'écran n'en fournit pas (tests, aperçus). */
@Composable
private fun rememberProfile(model: EditorModel): ProfileModel {
    val scope = app.fluxerhooks.ui.rememberSafeScope()
    return remember(model) { ProfileModel(model.core, scope) }
}

/** Boîtes à ouvrir pour atteindre un chemin (clés d'état des DBox). */
internal fun boxKeysFor(path: String, s: EditorState): List<String> {
    val parts = path.trim('/').split('/')
    if (parts.firstOrNull() != "messages") return listOf("connections", "targets")
    val m = parts.getOrNull(1)?.toIntOrNull()?.let { s.messages.getOrNull(it) } ?: return emptyList()
    val rest = parts.drop(2)
    val keys = mutableListOf(m.id)
    when (rest.firstOrNull()) {
        "username", "avatar_url" -> if (path == "/messages/0/username") return listOf("connections", "targets", "webhook-profile")
        "thread_name", "thread_id", "reference", "threadMode", "applied_tags", "_thread" -> keys += "${m.id}-thread"
        "suppressEmbeds", "suppressNotifications", "mentions" -> keys += "${m.id}-options"
        "poll" -> keys += "${m.id}-poll"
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
                // thème d'hiver : glaçons sous la pastille, tant que la liste est repliée
                .then(if (!open) Modifier.icicles(androidx.compose.foundation.shape.CircleShape, key = "issues-pill", maxLength = 14.dp) else Modifier)
                .shadow(8.dp, androidx.compose.foundation.shape.CircleShape)
                .clip(androidx.compose.foundation.shape.CircleShape)
                .background(dc.solid(dc.bgFloating))
                .border(app.fluxerhooks.ui.theme.BorderWidth, color.copy(alpha = 0.6f), androidx.compose.foundation.shape.CircleShape)
                .hand().clickable { open = !open }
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
                    // place sous la liste pour ses glaçons (l'animation d'ouverture coupe ce qui dépasse)
                    .padding(top = 8.dp, bottom = if (app.fluxerhooks.ui.theme.LocalSnow.current) 30.dp else 0.dp)
                    .fillMaxWidth()
                    .icicles(app.fluxerhooks.ui.theme.Shapes.lg, key = "issues", maxLength = 24.dp)
                    .shadow(12.dp, app.fluxerhooks.ui.theme.Shapes.lg)
                    .clip(app.fluxerhooks.ui.theme.Shapes.lg)
                    .background(dc.solid(dc.bgFloating))
                    .border(app.fluxerhooks.ui.theme.BorderWidth, dc.divider, app.fluxerhooks.ui.theme.Shapes.lg)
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
                        Modifier.fillMaxWidth().hand().clickable { open = false; goTo(issue.path) }.padding(horizontal = 14.dp, vertical = 10.dp),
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
            "answers" -> if (next != null) { out += tr("Réponse {0}", "0" to (next + 1)); i++ } else out += tr("Réponses")
            // chemins internes du sondage, sans libellé
            "poll_media" -> Unit
            else -> out += tr(when (p) {
                "content" -> "Contenu"; "title" -> "Titre"; "description" -> "Description"; "url" -> "URL"
                "name" -> "Nom"; "value" -> "Valeur"; "footer" -> "Pied de page"; "author" -> "Auteur"
                "text" -> "Texte"; "username" -> "Nom"; "avatar_url" -> "Avatar"; "thread_name" -> "Titre du post"
                "reference" -> "Lien du message"; "image" -> "Image"; "thumbnail" -> "Miniature"
                "_thread" -> "Nouveau fil"; "thread_id" -> "ID du fil"; "applied_tags" -> "Tags"
                "embeds" -> "Embeds"; "fields" -> "Champs"
                "poll" -> "Sondage"; "question" -> "Question"; "duration" -> "Durée"
                else -> p
            })
        }
        i++
    }
    return out.joinToString(" › ")
}

/* ── webhooks et bot ───────────────────────────────────────────────────── */

/** Où partent les messages (webhooks) et le bot facultatif, dans une boîte repliable. */
@Composable
private fun ConnectionsCard(model: EditorModel, profile: ProfileModel) {
    val n = model.webhookTargets.size
    val bot = profile.bot?.name ?: if (profile.hasBot) tr("bot connecté") else null
    val summary = when {
        n == 0 && bot == null -> tr("Aucun webhook · touche pour en ajouter")
        else -> listOfNotNull(
            if (n == 0) tr("Aucun webhook") else tr(if (n > 1) "{0} webhooks" else "{0} webhook", "0" to n),
            bot?.let { tr("Bot {0}", "0" to it) },
        ).joinToString(" · ")
    }
    DBox("connections", "Intégrations", subtitle = summary) {
        ConnectionsContent(model, profile)
    }
}

/** Webhooks, profil de publication et bot : la carte Intégrations, ou la page Destinations du bureau. */
@Composable
internal fun ConnectionsContent(model: EditorModel, profile: ProfileModel) {
    TargetsBox(model, profile)
    BotsBox(model, profile)
}

@Composable
private fun TargetsBox(model: EditorModel, profile: ProfileModel) {
    val dc = Dc.c
    val media = app.fluxerhooks.ui.LocalMediaHost.current
    val targets = model.webhookTargets
    var adding by remember { mutableStateOf(false) }
    // Met un instant en valeur le webhook qui vient d'être détecté et ajouté.
    var fresh by remember { mutableStateOf<String?>(null) }
    androidx.compose.runtime.LaunchedEffect(fresh) { if (fresh != null) { kotlinx.coroutines.delay(1800); fresh = null } }
    var removing by remember { mutableStateOf<WebhookTarget?>(null) }
    var browsing by remember { mutableStateOf(false) }
    DBox(
        "targets", "Webhooks", badge = targets.size.takeIf { it > 0 }?.toString(),
        subtitle = targets.firstOrNull { it.value.enabled }?.value?.let { tr("Envoi avec « {0} »", "0" to targetName(it)) } ?: "Où les messages sont envoyés",
    ) {
        for ((_, t) in targets) {
            key(t.id) {
                val glow by androidx.compose.animation.animateColorAsState(
                    if (t.id == fresh) dc.positive.copy(alpha = 0.18f) else dc.bgTertiary.copy(alpha = 0.5f), label = "fresh",
                )
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(Shapes.md)
                        .background(glow)
                        .border(app.fluxerhooks.ui.theme.BorderWidth, if (t.id == fresh) dc.positive else Color.Transparent, Shapes.md)
                        .padding(start = 8.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    androidx.compose.material3.Checkbox(
                        t.enabled, { model.setTargetEnabled(t.id, it) }, modifier = Modifier.hand(),
                        colors = androidx.compose.material3.CheckboxDefaults.colors(checkedColor = dc.brand, uncheckedColor = dc.interactive, checkmarkColor = dc.brandText),
                    )
                    Avatar(webhookAvatarUrl(infoOf(t), media), 36.dp, fallbackIndex = app.fluxerhooks.ui.defaultAvatarIndex(webhookId(t)))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            targetName(t), fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, color = dc.header,
                            maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        )
                        val channelId = model.targetChannelId(t)
                        val channel = model.channelOf(t)?.name?.takeIf { it.isNotBlank() }?.let { "#$it" } ?: channelId?.let { tr("Salon {0}", "0" to it) }
                        Text(
                            channel ?: tr("Profil non détecté · touche ⋯ › Actualiser"),
                            fontSize = 12.sp, color = dc.muted, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        )
                    }
                    var menu by remember { mutableStateOf(false) }
                    IconAction(Ic.More, "Options du webhook", { menu = true })
                    app.fluxerhooks.ui.DMenu(menu, { menu = false }, title = targetName(t)) {
                        app.fluxerhooks.ui.DMenuItem("Actualiser", Ic.Refresh, { menu = false; model.refreshTarget(t.id) })
                        app.fluxerhooks.ui.DMenuItem("Retirer", Ic.Delete, { menu = false; removing = t }, danger = true)
                    }
                }
            }
        }
        // Le champ d'adresse est là où le prochain webhook apparaîtra.
        androidx.compose.animation.AnimatedVisibility(
            targets.isEmpty() || adding,
            enter = androidx.compose.animation.expandVertically() + androidx.compose.animation.fadeIn(),
            exit = androidx.compose.animation.shrinkVertically() + androidx.compose.animation.fadeOut(),
        ) {
            InlineWebhookInput(
                model, autoFocus = adding,
                onAdded = { t -> adding = false; fresh = t.id },
                onCancel = if (targets.isNotEmpty()) ({ adding = false }) else null,
            )
        }
        // le profil de publication des messages, juste après les webhooks
        if (targets.isNotEmpty()) WebhookProfileBox(model)
        if (targets.isNotEmpty() && !adding) {
            DButton(
                "Ajouter un webhook", { adding = true }, icon = Ic.Add,
                kind = BtnKind.SECONDARY, modifier = Modifier.fillMaxWidth(), enabled = model.state.targets.size < 10,
            )
        }
        // choisir un webhook d'un salon de ses serveurs (compte ou bot)
        DButton(
            "Parcourir mes serveurs", { browsing = true }, icon = Ic.Server,
            kind = BtnKind.SECONDARY, modifier = Modifier.fillMaxWidth(),
        )
    }
    if (browsing) ServerBrowserSheet(model.core, model, profile) { browsing = false }
    removing?.let { t ->
        app.fluxerhooks.ui.ConfirmDialog(
            "Retirer le webhook ?", tr("« {0} » sera retiré de l'application (il n'est pas supprimé sur Fluxer).", "0" to targetName(t)),
            confirm = "Retirer", onConfirm = { model.removeTarget(t.id) }, onDismiss = { removing = null },
        )
    }
}

/**
 * Champ qui se vérifie tout seul : dès que le texte semble complet (après une courte pause), [check]
 * part, avec une roue, puis un état réussi ou une erreur. Le bouton Coller vérifie aussitôt.
 */
@Composable
private fun AutoCheckField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    looksValid: (String) -> Boolean,
    invalidHint: String,
    checkingText: String,
    check: (value: String, onOk: () -> Unit, onError: (String) -> Unit) -> Unit,
    keyboardType: KeyboardType,
    leadingIcon: androidx.compose.ui.graphics.vector.ImageVector,
    modifier: Modifier = Modifier,
    secret: Boolean = false,
    onCancel: (() -> Unit)? = null,
) {
    val dc = Dc.c
    val text = value.trim()
    val valid = remember(text) { looksValid(text) }
    var checking by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var now by remember { mutableStateOf(0) } // collé : sans attente
    // « Invalide » seulement quand on s'arrête d'écrire, pas après deux lettres.
    var showInvalid by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(text, now) {
        error = null
        showInvalid = false
        if (!valid) {
            if (text.isNotEmpty()) { kotlinx.coroutines.delay(1200); showInvalid = true }
            return@LaunchedEffect
        }
        if (now == 0) kotlinx.coroutines.delay(450)
        checking = true
        check(text, { checking = false }) { checking = false; error = it }
    }
    val border = when {
        error != null -> dc.danger
        checking -> dc.brand
        else -> null
    }
    DField(
        value, { onValueChange(it); now = 0 }, null,
        modifier = modifier.then(if (border != null) Modifier.border(app.fluxerhooks.ui.theme.BorderWidth, border, Shapes.md) else Modifier),
        placeholder = placeholder,
        keyboardType = keyboardType,
        secret = secret,
        leading = { Icon(leadingIcon, null, tint = if (valid) dc.brand else dc.muted, modifier = Modifier.size(20.dp)) },
        trailing = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                when {
                    checking -> androidx.compose.material3.CircularProgressIndicator(Modifier.padding(horizontal = 6.dp).size(20.dp), color = dc.brand, strokeWidth = 2.dp)
                    value.isEmpty() -> {
                        PasteButton { onValueChange(it.trim()); now++ }
                        if (onCancel != null) IconAction(Ic.Close, "Annuler", onCancel, size = 32.dp)
                    }
                    else -> IconAction(Ic.Close, "Effacer", { onValueChange(""); error = null }, size = 32.dp)
                }
            }
        },
    )
    androidx.compose.animation.AnimatedContent(
        when { checking -> 1; error != null -> 2; showInvalid && !valid -> 3; else -> 0 }, label = "check",
    ) { state ->
        when (state) {
            1 -> Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Ic.Detect, null, tint = dc.brand, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Hint(checkingText, color = dc.brand)
            }
            2 -> app.fluxerhooks.ui.ErrorBox(error)
            3 -> Hint(invalidHint, color = dc.danger)
            else -> Spacer(Modifier.size(0.dp))
        }
    }
}

/** Adresse d'un webhook, directement dans la boîte Webhooks : coller suffit. */
@Composable
private fun InlineWebhookInput(model: EditorModel, autoFocus: Boolean = false, onAdded: (WebhookTarget) -> Unit = {}, onCancel: (() -> Unit)? = null) {
    var url by remember { mutableStateOf("") }
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    androidx.compose.runtime.LaunchedEffect(autoFocus) { if (autoFocus) runCatching { focus.requestFocus() } }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        AutoCheckField(
            url, { url = it },
            placeholder = "Colle l'URL du webhook…",
            looksValid = { isWebhookUrl(it) },
            invalidHint = "Ce n'est pas une URL de webhook Fluxer (https://…/api/webhooks/…).",
            checkingText = "Détection du profil du webhook…",
            check = { v, ok, err -> model.addTarget(v, { t -> ok(); url = ""; onAdded(t) }, err) },
            keyboardType = KeyboardType.Uri,
            leadingIcon = Ic.Link,
            modifier = Modifier.focusRequester(focus),
            onCancel = onCancel,
        )
        if (model.webhookTargets.isEmpty()) {
            Hint("Fluxer → Paramètres du salon → Intégrations → Webhooks → Copier l'URL. Le nom et l'avatar sont détectés automatiquement.")
        }
    }
}

/** Bot facultatif : salons, rôles et membres du serveur, publication avec son propre compte. */
@Composable
private fun BotsBox(model: EditorModel, profile: ProfileModel) {
    val dc = Dc.c
    val user = profile.bot
    val guilds = profile.botGuilds.orEmpty().map { it.id to it.name }
    androidx.compose.runtime.LaunchedEffect(profile.hasBot) { if (profile.hasBot) profile.loadBot(force = false) }
    androidx.compose.runtime.LaunchedEffect(guilds) { if (profile.hasBot) model.loadBotGuild(guilds) }
    val destination = model.channel(model.botChannelId)
    var confirmDisconnect by remember { mutableStateOf(false) }
    DBox(
        "bots", "Bot Fluxer",
        subtitle = when {
            !profile.hasBot -> "Optionnel · salons, rôles et membres du serveur"
            user != null -> user.name + (destination?.let { " · #${it.name}" } ?: "")
            else -> "Connecté"
        },
        badge = if (profile.hasBot) "BOT" else null,
    ) {
        if (profile.hasBot) {
            Row(
                Modifier.fillMaxWidth().clip(Shapes.md).background(dc.bgTertiary.copy(alpha = 0.5f))
                    .padding(start = 10.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Avatar(user?.avatarUrl, 40.dp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        user?.name ?: tr("Bot connecté"), color = dc.header, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                        maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                    val bg = model.botGuild
                    val error = model.botGuildError ?: profile.botError
                    Text(
                        when {
                            model.botGuildLoading -> tr("Chargement du serveur…")
                            bg != null -> tr(
                                "{0} · {1} salons · {2} rôles",
                                "0" to bg.name, "1" to bg.data.channels.count { app.fluxerhooks.ui.isSendableChannel(it.kind) }, "2" to bg.data.roles.size,
                            )
                            error != null -> error
                            profile.botGuilds?.isEmpty() == true -> tr("Membre d'aucun serveur : invite-le d'abord")
                            else -> tr("Connecté")
                        },
                        color = if (error != null && bg == null) dc.warning else dc.muted, fontSize = 12.sp,
                        maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                }
                // Actualiser : bot renommé, nouvel avatar, nouveaux salons ou rôles sur le serveur…
                if (model.botGuildLoading) {
                    androidx.compose.material3.CircularProgressIndicator(Modifier.padding(horizontal = 10.dp).size(20.dp), color = dc.brand, strokeWidth = 2.dp)
                } else {
                    IconAction(Ic.Refresh, "Actualiser le bot et le serveur", { profile.loadBot(); model.loadBotGuild(guilds, refresh = true) }, size = 36.dp)
                }
                IconAction(Ic.LinkBreak, "Déconnecter le bot", { confirmDisconnect = true }, tint = dc.danger, size = 36.dp)
            }
            // Où « Envoyer › Bot » publie : choisi une fois, ici.
            if (guilds.size > 1) {
                app.fluxerhooks.ui.DSelect("Serveur", guilds, model.botGuild?.id ?: model.botGuildId, { model.selectBotGuild(it, guilds) })
            }
            val bg = model.botGuild
            if (bg != null) {
                app.fluxerhooks.ui.ChannelPicker(
                    "Salon d'envoi", bg, model.botChannelId, { model.selectBotChannel(it.id) },
                    placeholder = "Choisir le salon où le bot envoie",
                )
                Hint("« Envoyer » propose alors d'envoyer avec le bot dans ce salon : c'est le bot lui-même qui publie (son compte), et il peut ensuite modifier ou supprimer ses messages. Permissions : Envoyer des messages, Intégrer des liens, Joindre des fichiers (Créer des posts pour un forum).")
            }
        } else {
            var token by remember { mutableStateOf("") }
            AutoCheckField(
                token, { token = it },
                placeholder = "Colle le token de ton bot…",
                looksValid = { t -> t.removePrefix("Bot ").trim().let { it.length > 20 && it.none(Char::isWhitespace) } },
                invalidHint = "Un token de bot est une longue suite de lettres et de chiffres, sans espace.",
                checkingText = "Vérification du token et détection du bot…",
                check = { v, ok, err -> profile.connectBot(v.removePrefix("Bot ").trim(), err) { ok(); token = "" } },
                keyboardType = KeyboardType.Password,
                leadingIcon = Ic.Key,
                secret = true,
            )
            Hint("Les webhooks ne donnent pas la liste des salons, rôles et membres. Avec le token de ton propre bot (invité sur le serveur), l'app peut les afficher, publier avec le bot, créer des fils sous les messages et repérer les forums. Le token reste chiffré sur cet appareil.")
            Hint("Portail développeur de Fluxer → ton application → Bot → Token.")
        }
    }
    if (confirmDisconnect) {
        app.fluxerhooks.ui.ConfirmDialog(
            "Déconnecter le bot ?", "Le token sera effacé de cet appareil. Tu pourras le recoller plus tard.",
            confirm = "Déconnecter", onConfirm = { profile.disconnectBot(); model.clearBot() }, onDismiss = { confirmDisconnect = false },
        )
    }
}

/**
 * Nom et avatar de publication, pour tous les messages (Fluxer prend le profil du webhook quand ils
 * sont vides). Affiché dès qu'un webhook est ajouté, juste sous lui.
 */
@Composable
private fun WebhookProfileBox(model: EditorModel) {
    val first = model.state.messages.firstOrNull() ?: DraftMessage()
    val mixed = model.state.messages.map { it.username to it.avatarUrl }.distinct().size > 1
    val hook = model.webhookTargets.firstOrNull { it.value.enabled }?.value ?: model.webhookTargets.firstOrNull()?.value
    val hookName = hook?.let { targetName(it) } ?: "Webhook"
    val hookAvatar = hook?.let { webhookAvatarUrl(infoOf(it), app.fluxerhooks.ui.LocalMediaHost.current) }
    DBox(
        "webhook-profile", "Profil",
        subtitle = first.username.ifBlank { tr("{0} (profil du webhook)", "0" to hookName) },
        issuePath = "/messages/0/username", showIssue = false,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Avatar(first.avatarUrl.ifBlank { null } ?: hookAvatar, 44.dp, fallbackIndex = app.fluxerhooks.ui.defaultAvatarIndex(hook?.let { webhookId(it) }))
            Spacer(Modifier.width(12.dp))
            DField(
                first.username, { model.setProfile("username", it) }, "Nom d'utilisateur",
                maxLength = Limits.USERNAME, placeholder = hookName, error = issueAt("/messages/0/username"),
                navPath = "/messages/0/username",
            )
        }
        DField(
            first.avatarUrl, { model.setProfile("avatar_url", it) }, "URL de l'avatar",
            placeholder = tr("Avatar de « {0} »", "0" to hookName), keyboardType = KeyboardType.Uri, error = issueAt("/messages/0/avatar_url"),
        )
        Hint(
            if (mixed) "Tes messages avaient des profils différents : modifier ici applique le même à tous."
            else "S'applique à tous les messages. Vide = le nom et l'avatar du webhook. (Un bot publie toujours avec son propre profil.)",
        )
    }
}

/* ── messages ──────────────────────────────────────────────────────────── */

internal fun messageSubtitle(m: DraftMessage): String {
    if (m.threadName.isNotBlank()) return tr("Post : {0}", "0" to (m.threadName))
    m.content.takeIf { it.isNotBlank() }?.let { return it.lineSequence().first() }
    m.embeds.firstOrNull()?.let { e -> (e.title.ifBlank { e.description }).takeIf { it.isNotBlank() }?.let { return tr("Embed : {0}", "0" to (it)) } }
    if (m.components.isNotEmpty()) return tr("{0} composant(s)", "0" to m.components.size)
    m.pollData?.let { return tr("Sondage : {0}", "0" to it.question.text.ifBlank { tr("sans question") }) }
    return "Vide"
}

@Composable
private fun MessageEditor(model: EditorModel, profile: ProfileModel, index: Int, m: DraftMessage, count: Int, handle: Modifier?, dragging: Boolean) {
    val base = "/messages/$index"
    val v2 = m.componentsV2
    val badge = when {
        m.reference.isNotBlank() -> "MODIF"
        m.threadName.isNotBlank() -> "POST"
        v2 -> "V2"
        else -> null
    }
    val dialogs = app.fluxerhooks.ui.LocalDialogs.current
    var confirmV2 by remember { mutableStateOf(false) }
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
                // accès rapide : renommer ; le code (JSON) passe dans le menu ⋯
                onEdit = { dialogs(app.fluxerhooks.ui.EditorDialog.Rename(index)) }, editLabel = "Renommer", editIcon = Ic.Rename,
                extra = { dismiss ->
                    app.fluxerhooks.ui.MenuDivider()
                    app.fluxerhooks.ui.DMenuItem("Modifier le JSON", Ic.Json, {
                        dismiss(); dialogs(app.fluxerhooks.ui.EditorDialog.ElementJson(base, tr("JSON de {0}", "0" to (model.messageLabel(index)))))
                    })
                    app.fluxerhooks.ui.DMenuItem("Charger un message envoyé", Ic.Restore, { dismiss(); dialogs(app.fluxerhooks.ui.EditorDialog.Restore(index)) })
                    if (!v2) app.fluxerhooks.ui.DMenuItem("Convertir en Components V2", Ic.CompV2, { dismiss(); confirmV2 = true })
                },
            )
        },
    ) {
        MessageForm(model, profile, index, m)
    }
    if (confirmV2) {
        app.fluxerhooks.ui.ConfirmDialog(
            "Convertir en Components V2 ?", "Le contenu et les embeds deviennent des conteneurs et des textes. Annulable avec ↶.",
            confirm = "Convertir", danger = false, onConfirm = { model.convertToV2(index) }, onDismiss = { confirmV2 = false },
        )
    }
}

/**
 * Tout ce qu'on écrit dans un message : contenu, fil ou post, embeds, composants, options et envoi.
 * Dans la boîte du message sur téléphone, dans le panneau central sur bureau.
 */
@Composable
internal fun MessageForm(model: EditorModel, profile: ProfileModel, index: Int, m: DraftMessage, showSend: Boolean = true) {
    val base = "/messages/$index"
    val v2 = m.componentsV2
    if (!v2) {
        PathField(
            model, "$base/content", m.content, "Contenu",
            singleLine = false, minLines = 3, maxLength = Limits.CONTENT, placeholder = "Écris ton message… (markdown Fluxer)", tools = true, markdown = MdLevel.FULL,
        )
    }
    ThreadBox(model, profile, m, index)
    if (!v2) {
        // sondage natif, au-dessus des embeds comme dans le salon (DiscoAppHooks)
        PollSection(model, m, base)
        EmbedsSection(model, m, base)
        // boutons et menus déroulants, sous les embeds (DiscoAppHooks)
        ActionRowsSection(model, m, base)
    } else {
        ComponentsV2Section(model, m, base)
    }
    OptionsBox(model, m, base)
    if (showSend) {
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
private fun ThreadBox(model: EditorModel, profile: ProfileModel, m: DraftMessage, index: Int) {
    val dialogs = app.fluxerhooks.ui.LocalDialogs.current
    val base = "/messages/$index"
    val forum = model.forumDestination
    val thread = m.newThread
    // Titre du post et fil existant : le mode d'envoi (salon, fil, post) suit ces champs.
    val threadOps = remember(model, index) {
        object : app.fluxerhooks.ui.DocumentOps {
            override fun setText(path: String, text: String) = model.setThreadText(index, path.substringAfterLast('/'), text)
            override fun move(arrayPath: String, from: Int, to: Int) = model.move(arrayPath, from, to)
        }
    }
    DBox(
        "${m.id}-thread", "Fil, post de forum & modification",
        subtitle = when {
            m.reference.isNotBlank() -> "Modifie un message existant"
            m.threadName.isNotBlank() -> tr("Crée un post : {0}", "0" to m.threadName)
            thread != null -> tr("Crée le fil « {0} »", "0" to thread.name)
            m.threadId.isNotBlank() -> tr("Dans le fil {0}", "0" to m.threadId)
            else -> "Salon du webhook"
        },
        issuePath = "$base/thread_id", showIssue = false,
    ) {
        // ── post de forum / média : titre et tags. Dans un salon connu qui n'est pas un forum, il
        // ne reste que le fil plus bas (une façon de nommer un fil).
        val showPostTitle = forum != null || !model.destinationKnown || m.threadName.isNotBlank()
        if (forum != null) SectionTitle(tr("Post dans #{0}", "0" to forum.name))
        if (showPostTitle) {
            PathField(
                threadOps, "$base/thread_name", m.threadName, "Titre du post",
                maxLength = Limits.THREAD_NAME, required = forum != null,
                placeholder = if (forum != null) "Titre du post" else "Seulement pour un salon forum / média",
            )
        }
        when {
            forum != null -> if (forum.tags.isNotEmpty()) ForumTagPicker(model, base, m, forum)
            model.destinationKnown && m.threadName.isNotBlank() ->
                Hint("Ce salon n'est pas un forum : ce titre ouvre un fil sous le message (avec ton bot).")
            showPostTitle -> Hint("Crée un nouveau post quand le webhook appartient à un salon forum ou média.")
        }

        // ── fil public ouvert sous le message (c'est le bot qui le crée)
        if (forum == null) {
            DSwitch(
                "Créer un fil à l'envoi", thread != null,
                { on ->
                    if (on) model.setJson("$base/_thread", """{"name":"","auto_archive_duration":1440}""")
                    else model.remove("$base/_thread")
                },
                subtitle = if (profile.hasBot) "Le bot ouvre un fil public sous le message, comme « Créer un fil » dans Fluxer"
                else "Connecte un bot (Intégrations › Bot Fluxer) pour créer un fil à l'envoi",
                enabled = profile.hasBot || thread != null,
            )
            if (thread != null) {
                PathField(
                    model, "$base/_thread/name", thread.name, "Nom du fil",
                    maxLength = Limits.THREAD_NAME, required = true, placeholder = "Discussion",
                )
                FieldLabel("Archiver après inactivité")
                Segmented(
                    listOf(60L to "1 h", 1440L to "24 h", 4320L to "3 jours", 10080L to "1 semaine"),
                    thread.autoArchiveDuration,
                    { model.setNumber("$base/_thread/auto_archive_duration", it) },
                )
            }
        }

        // ── fil / message existants
        PathField(
            threadOps, "$base/thread_id", m.threadId, "ID du fil existant", keyboardType = KeyboardType.Number,
            placeholder = "Envoyer dans un fil / post existant",
        )
        PathField(
            model, "$base/reference", m.reference, "Lien du message à modifier",
            placeholder = "https://fluxer.app/channels/… ou ID", keyboardType = KeyboardType.Uri,
            trailing = {
                IconAction(Ic.CloudDownload, "Charger depuis Fluxer", { dialogs(app.fluxerhooks.ui.EditorDialog.Restore(index)) }, size = 32.dp)
            },
        )
        Hint("Avec un lien ou un ID, « Envoyer » modifie ce message au lieu d'en créer un (le webhook ou le bot doit en être l'auteur).")
    }
}

/**
 * Tags d'un post de forum / média, comme le filtre de tags de Fluxer : pastilles avec leur émoji,
 * les choisies aux couleurs de la marque (5 au plus).
 */
@Composable
private fun ForumTagPicker(model: EditorModel, base: String, m: DraftMessage, forum: app.fluxerhooks.ui.NamedItem) {
    val dc = Dc.c
    val chosen = m.appliedTags
    FieldLabel("Tags") {
        Text("${chosen.size}/5", fontSize = 12.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, color = dc.muted)
    }
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (tag in forum.tags) {
            val on = tag.id in chosen
            val enabled = on || chosen.size < 5
            app.fluxerhooks.ui.ForumTagPill(
                tag, selected = on,
                modifier = Modifier
                    .clip(Shapes.md)
                    .hand(enabled).clickable(enabled = enabled) {
                        val next = if (on) chosen - tag.id else chosen + tag.id
                        model.setJson("$base/applied_tags", kotlinx.serialization.json.JsonArray(next.map { kotlinx.serialization.json.JsonPrimitive(it) }).toString())
                    }
                    .graphicsLayer { alpha = if (enabled) 1f else 0.45f },
            )
        }
    }
}

@Composable
private fun EmbedsSection(model: EditorModel, m: DraftMessage, base: String) {
    SectionTitle(tr("Embeds · {0}/{1}", "0" to m.embeds.size, "1" to Limits.EMBEDS))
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
        DBox("${e.id}-body", "Corps", issuePath = "$p/title", showIssue = false) {
            PathField(model, "$p/title", e.title, "Titre", maxLength = Limits.TITLE, markdown = MdLevel.TITLE)
            PathField(model, "$p/url", e.url, "URL du titre", keyboardType = KeyboardType.Uri, placeholder = "https://…")
            PathField(model, "$p/description", e.description, "Description", singleLine = false, minLines = 3, maxLength = Limits.DESCRIPTION, tools = true, markdown = MdLevel.FULL)
            ColorField("Couleur", e.color) { c -> model.setNumber("$p/color", c) }
        }
        DBox("${e.id}-fields", tr("Champs · {0}/{1}", "0" to e.fields.size, "1" to Limits.FIELDS), issuePath = "$p/fields") {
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
                    .border(app.fluxerhooks.ui.theme.BorderWidth, if (color == null) dc.interactive.copy(alpha = 0.5f) else dc.divider, Shapes.md)
                    .hand().clickable { picking = true },
                contentAlignment = Alignment.Center,
            ) {
                if (color == null) Icon(Ic.Add, tr("Choisir une couleur"), tint = dc.interactive, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(10.dp))
            Text(
                colorToHex(color).ifEmpty { tr("Aucune") }, color = if (color != null) dc.text else dc.muted,
                modifier = Modifier.weight(1f).hand().clickable { picking = true },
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
