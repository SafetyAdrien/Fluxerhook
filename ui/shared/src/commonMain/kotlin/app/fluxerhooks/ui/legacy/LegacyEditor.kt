package app.fluxerhooks.ui.legacy

import app.fluxerhooks.ui.editor.pollData
import app.fluxerhooks.ui.editor.PollLimits
import app.fluxerhooks.ui.editor.PollEditorContent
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.fluxerhooks.ui.ActiveField
import app.fluxerhooks.ui.BtnKind
import app.fluxerhooks.ui.ConfirmDialog
import app.fluxerhooks.ui.DField
import app.fluxerhooks.ui.EditorDialog
import app.fluxerhooks.ui.LocalDialogs
import app.fluxerhooks.ui.LocalIssues
import app.fluxerhooks.ui.LocalRichActions
import app.fluxerhooks.ui.LocalSettings
import app.fluxerhooks.ui.MdLevel
import app.fluxerhooks.ui.PathField
import app.fluxerhooks.ui.RichTarget
import app.fluxerhooks.ui.boxOpenStates
import app.fluxerhooks.ui.editor.DraftMessage
import app.fluxerhooks.ui.editor.EditorModel
import app.fluxerhooks.ui.editor.Embed
import app.fluxerhooks.ui.editor.Limits
import app.fluxerhooks.ui.editor.WebhookTarget
import app.fluxerhooks.ui.editor.colorToHex
import app.fluxerhooks.ui.editor.infoOf
import app.fluxerhooks.ui.editor.isSendableUrl
import app.fluxerhooks.ui.editor.webhookAvatarUrl
import app.fluxerhooks.ui.hand
import app.fluxerhooks.ui.issueAt
import app.fluxerhooks.ui.profile.ProfileModel
import app.fluxerhooks.ui.severityUnder
import app.fluxerhooks.ui.str
import app.fluxerhooks.ui.tr

/* Éditeur de l'ancienne app : HomeScreen (liste), TargetsEditor, BotCard, MessageEditor, EmbedEditor. */

/** Boîte repliable dont l'état reste le temps de la session (clé stable, comme memoryKey). */
@Composable
private fun MemBox(
    key: String,
    title: String,
    icon: String?,
    subtitle: String? = null,
    badge: String? = null,
    defaultOpen: Boolean = false,
    accent: Color? = null,
    issuePath: String? = null,
    /** Non quand [issuePath] est celui d'un champ de la boîte (il montre déjà son erreur). */
    showIssue: Boolean = true,
    actions: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {},
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    val open = app.fluxerhooks.ui.forceOpenBoxes || (boxOpenStates[key] ?: defaultOpen)
    // seulement le problème de cet élément, pas ceux des éléments qu'il contient
    val own = if (showIssue) issuePath?.let { app.fluxerhooks.ui.ownIssue(it) } else null
    LegacyBox(
        title, subtitle = subtitle, icon = icon, accent = accent, open = open, onToggle = { boxOpenStates[key] = !open },
        badge = badge, level = app.fluxerhooks.ui.LocalBoxLevel.current, severity = own?.severity,
        actions = actions, content = { own?.let { app.fluxerhooks.ui.OwnIssueNote(it) }; content() },
    )
}

@Composable
fun LegacyEditorList(model: EditorModel, profile: ProfileModel, state: LazyListState, onBrowse: () -> Unit) {
    val t = lt
    val s = model.state
    val dialogs = LocalDialogs.current
    LaunchedEffect(s.targets.map { it.url }) {
        model.ensureTargetInfo()
        if (s.targets.any { isSendableUrl(it.url) }) model.loadGuild()
    }
    // toujours au moins un champ d'adresse de webhook (ancienne app)
    LaunchedEffect(model.webhookTargets.isEmpty(), s.targets.none { it.url.isBlank() }) {
        if (s.targets.none { !it.url.trim().startsWith("bot:") }) model.insert("/targets", "target")
    }
    CompositionLocalProvider(LocalIssues provides model.issues) {
        LazyColumn(
            Modifier.fillMaxSize(),
            state = state,
            contentPadding = PaddingValues(start = t.gap, end = t.gap, top = t.gap, bottom = 120.dp),
            verticalArrangement = Arrangement.spacedBy(t.gap),
        ) {
            item(key = "webhooks") { WebhooksBox(model, profile, onBrowse) }
            item(key = "bot") { BotCard(model, profile, onBrowse) }
            item(key = "label") {
                val all = s.messages.all { boxOpenStates[it.id] == false || (boxOpenStates[it.id] == null && s.messages.size > 1) }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        tr("MESSAGES ·") + " " + s.messages.size, color = t.textMuted, fontWeight = FontWeight.ExtraBold, fontSize = 12.sp,
                        letterSpacing = 0.6.sp, modifier = Modifier.weight(1f),
                    )
                    LegacyIconBtn(
                        if (all) "chevron-expand-outline" else "chevron-collapse-outline", tr(if (all) "Tout déplier" else "Tout replier"),
                        { for (m in s.messages) boxOpenStates[m.id] = all },
                    )
                }
            }
            itemsIndexed(s.messages, key = { _, m -> m.id }) { i, m -> MessageEditor(model, profile, i, m, s.messages.size) }
            item(key = "add") {
                LegacyButton("Ajouter un message", { dialogs(EditorDialog.AddMessage) }, Modifier.fillMaxWidth(), iconName = "add", enabled = s.messages.size < 10)
            }
        }
    }
}

/* ── webhooks ────────────────────────────────────────────────────────────── */

@Composable
private fun WebhooksBox(model: EditorModel, profile: ProfileModel, onBrowse: () -> Unit) {
    val hooks = model.state.targets.withIndex().filter { !it.value.url.trim().startsWith("bot:") }
    val valid = hooks.count { infoOf(it.value) != null }
    MemBox(
        "legacy:webhooks", "Webhooks", "link",
        subtitle = if (valid > 0) tr("{0} webhook(s) vérifié(s)", "0" to valid) else tr("Colle l’URL d’un webhook Fluxer"),
        badge = if (hooks.size > 1) "${hooks.size}" else null,
        issuePath = "/targets",
    ) {
        for ((i, tg) in hooks) key(tg.id) { TargetRow(model, i, tg, canRemove = hooks.size > 1 || tg.url.isNotBlank()) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            LegacyButton("Autre webhook", { model.insert("/targets", "target") }, iconName = "add", small = true)
            LegacyButton(
                if (profile.hasBot || profile.hasUser) "Parcourir mes serveurs" else "Choisir sur mon serveur", onBrowse,
                iconName = "server-outline", small = true,
            )
        }
    }
}

@Composable
private fun TargetRow(model: EditorModel, index: Int, tg: WebhookTarget, canRemove: Boolean) {
    val t = lt
    val clip = LocalClipboardManager.current
    val info = infoOf(tg)
    Column(Modifier.alpha(if (tg.enabled) 1f else 0.55f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        DField(
            tg.url, { model.setText("/targets/$index/url", it.trim()) }, null,
            placeholder = "https://api.fluxer.app/webhooks/…/…", keyboardType = KeyboardType.Uri,
            error = issueAt("/targets/$index/url"),
            trailing = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    LegacyFieldButton("mci:content-paste", tr("Coller depuis le presse-papiers"), {
                        clip.getText()?.text?.trim()?.let { model.setText("/targets/$index/url", it) }
                    })
                    if (canRemove) LegacyFieldButton("close", tr("Retirer ce webhook"), { model.removeTarget(tg.id) })
                }
            },
        )
        if (info != null) {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(t.radiusSm)).background(t.surface2).padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                LegacyAvatar(webhookAvatarUrl(info, app.fluxerhooks.ui.LocalMediaHost.current), info.str("name"), 34.dp)
                Column(Modifier.weight(1f)) {
                    Text(info.str("name").orEmpty(), color = t.text, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val ch = model.channelOf(tg)
                    Text(
                        ch?.let { (if (it.isForum) tr("Forum") else "#") + " " + it.name } ?: tr("Salon {0}", "0" to (info.str("channel_id") ?: "")),
                        color = t.textMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                Box(Modifier.hand().clickable { model.setTargetEnabled(tg.id, !tg.enabled) }) { LegacySwitch(tg.enabled) }
                LegacyIconBtn("refresh", tr("Revérifier"), { model.refreshTarget(tg.id) }, size = 18.dp)
            }
        }
    }
}

/* ── bot Fluxer ──────────────────────────────────────────────────────────── */

private val STATUS_COLORS = mapOf("online" to Color(0xFF23A55A), "idle" to Color(0xFFF0B232), "dnd" to Color(0xFFF23F43), "invisible" to Color(0xFF80848E))

@Composable
private fun BotCard(model: EditorModel, profile: ProfileModel, onBrowse: () -> Unit) {
    val t = lt
    val bots = model.state.targets.withIndex().filter { it.value.url.trim().startsWith("bot:") }
    val st = profile.botState?.status ?: "offline"
    LaunchedEffect(profile.hasBot) { if (profile.hasBot) profile.loadBot(force = false) }
    MemBox(
        "legacy:bot", "Bot Fluxer", "hardware-chip-outline",
        subtitle = if (profile.hasBot) {
            (profile.bot?.name ?: "Bot") + " · " + tr(
                when (st) { "online" -> "en ligne"; "error" -> "erreur"; "offline", "stopped" -> "arrêté"; else -> "connexion…" },
            ) + " · " + tr("{0} salon(s)", "0" to bots.size)
        } else tr("Publier directement avec un bot, sans webhook"),
        badge = bots.count { it.value.enabled }.takeIf { it > 0 }?.toString(),
    ) {
        if (!profile.hasBot) {
            var draft by remember { mutableStateOf("") }
            var show by remember { mutableStateOf(false) }
            var busy by remember { mutableStateOf(false) }
            var error by remember { mutableStateOf<String?>(null) }
            val clip = LocalClipboardManager.current
            DField(
                draft, { draft = it; error = null }, null, placeholder = "Token du bot (ID_application.secret)", secret = !show, monospace = true,
                error = error?.let { app.fluxerhooks.ui.Issue("", it, app.fluxerhooks.ui.Severity.ERROR) },
                trailing = {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        LegacyFieldButton(if (show) "mci:eye-off-outline" else "mci:eye-outline", tr(if (show) "Masquer le token" else "Afficher le token"), { show = !show })
                        LegacyFieldButton("mci:content-paste", tr("Coller le token"), { clip.getText()?.text?.trim()?.let { draft = it } })
                    }
                },
            )
            if (error == null) Text(tr("Envoyé uniquement à l’API Fluxer, stocké chiffré (Android Keystore)."), color = t.textFaint, fontSize = 12.sp)
            LegacyButton(
                "Connecter le bot", {
                    busy = true
                    profile.connectBot(draft.trim().removePrefix("Bot ").trim(), onError = { error = it; busy = false }, onDone = { draft = ""; busy = false })
                },
                kind = BtnKind.BRAND, iconName = "log-in-outline", small = true, loading = busy, enabled = draft.isNotBlank(),
            )
        } else {
            var confirmOut by remember { mutableStateOf(false) }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LegacyAvatar(profile.bot?.avatarUrl, profile.bot?.name ?: "Bot", 36.dp)
                Column(Modifier.weight(1f)) {
                    Text(profile.bot?.name ?: tr("Bot connecté"), color = t.text, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1)
                    Text(tr("Token chiffré sur ce téléphone"), color = t.textMuted, fontSize = 12.sp, maxLines = 1)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    LegacyFieldButton("albums-outline", tr("Parcourir les serveurs du bot"), onBrowse)
                    LegacyFieldButton("log-out-outline", tr("Retirer le token"), { confirmOut = true }, color = t.danger)
                }
            }
            if (confirmOut) {
                ConfirmDialog("Retirer le token du bot ?", "Il sera effacé de ce téléphone.", confirm = "Retirer", onConfirm = { profile.disconnectBot() }, onDismiss = { confirmOut = false })
            }
            BotRuntime(profile)
            // salons où le bot publie lui-même
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(t.radiusSm)).background(t.accentSoft).padding(10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LIcon("flash-outline", 16.dp, t.accent)
                Text(
                    tr("Le bot publie lui-même : aucun webhook à créer. Messages, embeds, fichiers, threads et nouveaux posts de forum (avec tags) sont pris en charge."),
                    color = t.text, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.weight(1f),
                )
            }
            for ((_, tg) in bots) key(tg.id) {
                val ch = model.channelOf(tg)
                Row(
                    Modifier.fillMaxWidth().alpha(if (tg.enabled) 1f else 0.55f).clip(RoundedCornerShape(t.radiusSm)).background(t.surface2).padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(Modifier.size(34.dp).clip(RoundedCornerShape(t.radiusSm)).background(t.accentSoft), contentAlignment = Alignment.Center) {
                        LIcon(if (ch?.isForum == true) "chatbubbles-outline" else "chatbox-outline", 18.dp, t.accent)
                    }
                    Column(Modifier.weight(1f)) {
                        Text(ch?.name ?: app.fluxerhooks.ui.editor.targetName(tg), color = t.text, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(tr(if (ch?.isForum == true) "Forum" else "Salon textuel"), color = t.textMuted, fontSize = 12.sp, maxLines = 1)
                    }
                    Box(Modifier.hand().clickable { model.setTargetEnabled(tg.id, !tg.enabled) }) { LegacySwitch(tg.enabled) }
                    LegacyIconBtn("close-circle-outline", tr("Retirer ce salon"), { model.removeTarget(tg.id) }, color = t.danger, size = 18.dp)
                }
            }
            LegacyButton("Choisir un salon du bot", onBrowse, iconName = "add", small = true)
        }
    }
}

/** Bot démarré : connexion, statut publié et statut personnalisé. */
@Composable
private fun BotRuntime(profile: ProfileModel) {
    val t = lt
    val settings = LocalSettings.current
    val presence = settings?.json?.get("botPresence") as? kotlinx.serialization.json.JsonObject
    val status = presence?.str("status") ?: "online"
    val saved = presence?.str("text").orEmpty()
    var text by remember(saved) { mutableStateOf(saved) }
    val state = profile.botState
    val st = state?.status ?: "offline"
    val live = st == "online"
    val busy = st == "connecting" || st == "reconnecting"
    LaunchedEffect(Unit) {
        while (true) { profile.refreshBotState(); kotlinx.coroutines.delay(2000) }
    }
    val dot = when { live -> STATUS_COLORS[status] ?: t.success; st == "error" -> t.danger; busy -> t.warning; else -> t.textFaint }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(t.radiusSm)).background(t.surface2).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(12.dp).clip(CircleShape).background(dot))
            Column(Modifier.weight(1f)) {
                Text(
                    tr(if (live) "Bot démarré" else if (busy) "Connexion…" else if (st == "error") "Le bot n’a pas pu démarrer" else "Bot arrêté"),
                    color = t.text, fontWeight = FontWeight.Bold, fontSize = 14.sp,
                )
                Text(
                    when {
                        live -> tr("En ligne") + (state?.guilds?.takeIf { it > 0 }?.let { " · " + tr(if (it > 1) "{0} serveurs" else "{0} serveur", "0" to it) } ?: "")
                        st == "connecting" -> tr("Démarrage du bot…")
                        st == "reconnecting" -> tr("Reconnexion au gateway…")
                        st == "error" -> state?.error ?: profile.botError ?: tr("Erreur de connexion")
                        else -> tr("Bot arrêté (hors ligne)")
                    },
                    color = if (st == "error") t.danger else t.textMuted, fontSize = 12.sp, maxLines = 2,
                )
            }
            when {
                busy -> CircularProgressIndicator(Modifier.size(22.dp), color = t.accent, strokeWidth = 2.dp)
                live -> LegacyButton("Arrêter", { profile.setBotOnline(false) }, iconName = "stop-circle-outline", small = true)
                else -> LegacyButton("Démarrer", { profile.setBotOnline(true) }, kind = BtnKind.BRAND, iconName = "play", small = true)
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((v, l) in listOf("online" to "En ligne", "idle" to "Absent", "dnd" to "Ne pas déranger", "invisible" to "Invisible")) {
                val on = status == v
                val c = STATUS_COLORS.getValue(v)
                Row(
                    Modifier.clip(CircleShape).background(if (on) c.copy(alpha = 0.16f) else Color.Transparent).border(1.5.dp, if (on) c else t.border, CircleShape)
                        .hand().clickable { profile.setPresence(v, text, settings) }.padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(Modifier.size(9.dp).clip(CircleShape).background(c))
                    Text(tr(l), color = t.text, fontSize = 13.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium)
                }
            }
        }
        DField(
            text, { text = it.take(128) }, null, placeholder = "Statut personnalisé (facultatif)",
            onDone = { profile.setPresence(status, text, settings) },
            trailing = if (text != saved) ({ LegacyFieldButton("checkmark", tr("Appliquer le statut"), { profile.setPresence(status, text, settings) }, active = true) }) else null,
        )
        Text(
            tr("Le bot reste en ligne même app fermée : une notification « Bot en ligne » l’indique et permet de l’arrêter."),
            color = t.textFaint, fontSize = 11.sp, lineHeight = 15.sp,
        )
    }
}

/* ── message ─────────────────────────────────────────────────────────────── */

@Composable
private fun MessageEditor(model: EditorModel, profile: ProfileModel, index: Int, m: DraftMessage, count: Int) {
    val t = lt
    val base = "/messages/$index"
    val dialogs = LocalDialogs.current
    val rich = LocalRichActions.current
    val isEdit = m.reference.isNotBlank()
    val v2 = m.componentsV2
    var confirmDelete by remember { mutableStateOf(false) }
    var confirmV2 by remember { mutableStateOf(false) }
    // fichiers du message : la feuille d'import, rattachée au contenu du message
    val filesField = remember(index) {
        ActiveField(-1000L - index, null, RichTarget(index, "$base/content"), { model.state.messages.getOrNull(index)?.content.orEmpty() }, {}, {})
    }
    val summary = m.content.trim().lineSequence().firstOrNull()?.take(60)?.takeIf { it.isNotBlank() }
        ?: if (m.embeds.isNotEmpty()) tr("{0} embed(s)", "0" to m.embeds.size) else if (m.components.isNotEmpty()) tr("{0} composant(s)", "0" to m.components.size)
        else m.pollData?.let { tr("Sondage : {0}", "0" to it.question.text.ifBlank { tr("sans question") }) } ?: tr("Vide")
    MemBox(
        m.id, model.messageLabel(index) + (if (isEdit) tr(" · édition") else ""), if (isEdit) "create" else "chatbubble-ellipses",
        subtitle = if (v2) "V2 · $summary" else summary, defaultOpen = count == 1, issuePath = base,
        actions = {
            LegacyIconBtn("arrow-up", tr("Monter le message"), { model.move("/messages", index, index - 1) }, enabled = index > 0, size = 18.dp)
            LegacyIconBtn("arrow-down", tr("Descendre le message"), { model.move("/messages", index, index + 1) }, enabled = index < count - 1, size = 18.dp)
            LegacyIconBtn("mci:image-plus-outline", tr("Importer des images"), { rich?.openImport(filesField) }, size = 19.dp)
            LegacyIconBtn("copy-outline", tr("Dupliquer le message"), { model.duplicate(base) }, enabled = count < 10, size = 18.dp)
            LegacyIconBtn("trash-outline", tr("Supprimer le message"), { confirmDelete = true }, color = t.danger, size = 18.dp)
        },
    ) {
        if (!v2) {
            MemBox(
                "${m.id}:content", "Contenu", "chatbox-ellipses-outline",
                subtitle = m.content.trim().lineSequence().firstOrNull()?.take(60)?.takeIf { it.isNotBlank() },
                badge = if (m.content.isNotEmpty()) "${m.content.length}/${Limits.CONTENT}" else null,
                issuePath = "$base/content", showIssue = false,
            ) {
                PathField(
                    model, "$base/content", m.content, null, singleLine = false, minLines = 3, maxLength = Limits.CONTENT,
                    placeholder = "Écris ton message… (markdown, @ pour les mentions)", tools = true, markdown = MdLevel.FULL,
                )
            }
        }
        ProfileBox(model, profile, index, m)
        DestinationBox(model, profile, index, m)
        if (!v2) {
            // ajout : sondage natif de Fluxer (au-dessus des embeds, comme dans le salon)
            val poll = m.pollData
            MemBox(
                "${m.id}:poll", "Sondage", "stats-chart-outline", issuePath = "$base/poll",
                subtitle = poll?.question?.text?.takeIf { it.isNotBlank() }, badge = poll?.let { "${it.answers.size}/${PollLimits.ANSWERS}" },
            ) {
                PollEditorContent(model, m, base)
            }
            MemBox("${m.id}:embeds", "Embeds", "albums-outline", badge = "${m.embeds.size}/${Limits.EMBEDS}", issuePath = "$base/embeds") {
                m.embeds.forEachIndexed { i, e -> key(e.id) { LegacyEmbedEditor(model, index, m, i, e) } }
                LegacyButton(
                    "Ajouter un embed", { model.insert("$base/embeds", "embed") }, Modifier.fillMaxWidth(),
                    kind = BtnKind.GHOST, iconName = "add-circle-outline", enabled = m.embeds.size < Limits.EMBEDS,
                )
            }
            // ajout : boutons et menus déroulants (sous les embeds)
            MemBox("${m.id}:components", "Composants", "grid-outline", badge = m.components.size.takeIf { it > 0 }?.toString(), issuePath = "$base/components") {
                app.fluxerhooks.ui.editor.ActionRowsSection(model, m, base)
            }
        } else {
            app.fluxerhooks.ui.editor.ComponentsV2Section(model, m, base)
        }
        FilesBox(model, index, m, isEdit) { rich?.openImport(filesField) }
        OptionsBox(model, base, m)
        EditSentBox(model, index, m)
        model.sent[m.id]?.let { sent ->
            val clip = LocalClipboardManager.current
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(t.radiusSm)).background(t.accentSoft).padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(tr("Envoyé · ID") + " " + sent.messageId, color = t.text, fontSize = 13.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LegacyButton("Éditer ce message", { model.setText("$base/reference", sent.messageId) }, iconName = "create-outline", small = true)
                    LegacyButton("Copier le lien", {
                        clip.setText(AnnotatedString(sent.messageId)); model.notice = app.fluxerhooks.ui.editor.Notice(true, tr("Lien copié."))
                    }, iconName = "link-outline", small = true)
                    LegacyButton("Supprimer", { dialogs(EditorDialog.Restore(index)) }, kind = BtnKind.GHOST, iconName = "trash-outline", small = true)
                }
            }
        }
        // ajouts : renommer, JSON du message, Components V2 (l'en-tête garde les icônes de l'ancienne app)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            LegacyButton("Renommer", { dialogs(EditorDialog.Rename(index)) }, iconName = "create-outline", small = true)
            LegacyButton("JSON", { dialogs(EditorDialog.ElementJson(base, tr("JSON de {0}", "0" to model.messageLabel(index)))) }, iconName = "code-slash-outline", small = true)
            if (!v2) LegacyButton("Convertir en Components V2", { confirmV2 = true }, iconName = "grid-outline", small = true)
        }
        LegacyButton(
            if (isEdit) "Mettre à jour ce message" else "Envoyer ce message", { model.send(m.id) }, Modifier.fillMaxWidth(),
            kind = BtnKind.BRAND, iconName = if (isEdit) "save-outline" else "paper-plane", loading = model.busy == m.id, enabled = model.busy == null,
        )
    }
    if (confirmDelete) {
        ConfirmDialog("Supprimer ce message du brouillon ?", "", confirm = "Supprimer", onConfirm = { model.remove(base) }, onDismiss = { confirmDelete = false })
    }
    if (confirmV2) {
        ConfirmDialog(
            "Convertir en Components V2 ?", "Le contenu et les embeds deviennent des conteneurs et des textes. Annulable avec ↶.",
            confirm = "Convertir", danger = false, onConfirm = { model.convertToV2(index) }, onDismiss = { confirmV2 = false },
        )
    }
}

@Composable
private fun ProfileBox(model: EditorModel, profile: ProfileModel, index: Int, m: DraftMessage) {
    val t = lt
    val base = "/messages/$index"
    val hookName = model.webhookTargets.firstOrNull()?.value?.let { infoOf(it)?.str("name") }
    MemBox(
        "${m.id}:profile", "Profil", "person-outline", subtitle = m.username.trim().ifBlank { hookName ?: tr("Nom et avatar par défaut") },
        issuePath = "$base/username", showIssue = false,
    ) {
        if (model.state.targets.any { it.enabled && it.url.trim().startsWith("bot:") }) {
            Text(tr("Les salons du bot utilisent toujours le nom et l’avatar du bot ; ces réglages s’appliquent aux webhooks."), color = t.textMuted, fontSize = 12.sp)
        }
        PathField(model, "$base/username", m.username, "Nom affiché", maxLength = Limits.USERNAME, placeholder = hookName ?: "Nom du webhook")
        PathField(model, "$base/avatar_url", m.avatarUrl, "Avatar (URL)", placeholder = "https://…/avatar.png", keyboardType = KeyboardType.Uri)
    }
}

@Composable
private fun DestinationBox(model: EditorModel, profile: ProfileModel, index: Int, m: DraftMessage) {
    val t = lt
    val base = "/messages/$index"
    val forum = model.forumDestination
    val derived = when { m.threadName.isNotBlank() -> "forum_post"; m.threadId.isNotBlank() -> "thread"; else -> m.threadMode.takeIf { it != "channel" } ?: if (forum != null) "forum_post" else "channel" }
    var mode by remember(m.id) { mutableStateOf(derived) }
    MemBox(
        "${m.id}:dest", "Destination", "git-branch-outline",
        subtitle = when (mode) {
            "thread" -> tr("Thread {0}", "0" to m.threadId.ifBlank { "—" })
            "forum_post" -> tr("Nouveau post : {0}", "0" to m.threadName.ifBlank { "—" })
            else -> m.newThread?.let { tr("Crée le fil « {0} »", "0" to it.name) } ?: tr("Salon de la destination")
        },
        issuePath = "$base/thread_id", showIssue = false,
    ) {
        LegacySegmented(
            listOf("channel" to "Salon", "thread" to "Thread", "forum_post" to "Forum"), mode,
            { v ->
                mode = v
                if (v != "thread") model.setThreadText(index, "thread_id", "")
                if (v != "forum_post") model.setThreadText(index, "thread_name", "")
            },
            icons = listOf("chatbox-outline", "git-merge-outline", "chatbubbles-outline"),
        )
        if (forum != null && mode == "channel") {
            Text(
                tr("Ce webhook pointe vers un forum : choisis « Forum » pour créer un post, ou « Thread » pour répondre dans un post existant."),
                color = t.warning, fontSize = 12.sp,
            )
        }
        when (mode) {
            "thread" -> {
                DField(
                    m.threadId, { model.setThreadText(index, "thread_id", it.filter(Char::isDigit)) }, "ID du thread / post",
                    keyboardType = KeyboardType.Number, monospace = true, error = issueAt("$base/thread_id"), navPath = "$base/thread_id",
                )
                Text(tr("Le message sera publié dans ce thread (il est désarchivé automatiquement)."), color = t.textFaint, fontSize = 12.sp)
            }
            "forum_post" -> {
                DField(
                    m.threadName, { model.setThreadText(index, "thread_name", it) }, "Titre du post", maxLength = Limits.THREAD_NAME,
                    placeholder = "Titre du nouveau post", error = issueAt("$base/thread_name"), navPath = "$base/thread_name",
                )
                val tags = forum?.tags.orEmpty()
                LegacySectionLabel("Tags") { Text("${m.appliedTags.size}/5", color = t.textFaint, fontSize = 11.sp) }
                if (tags.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (tag in tags) {
                            val on = tag.id in m.appliedTags
                            LegacyChip(
                                listOfNotNull(tag.emojiName?.takeIf { it.isNotBlank() }, tag.name).joinToString(" "), on,
                                {
                                    val next = if (on) m.appliedTags - tag.id else if (m.appliedTags.size < 5) m.appliedTags + tag.id else m.appliedTags
                                    model.setJson("$base/applied_tags", next.joinToString(",", "[", "]") { "\"$it\"" })
                                },
                            )
                        }
                    }
                } else {
                    DField(
                        m.appliedTags.joinToString(", "), { v ->
                            val ids = v.split(Regex("[\\s,]+")).filter { it.isNotBlank() }.take(5)
                            model.setJson("$base/applied_tags", ids.joinToString(",", "[", "]") { "\"$it\"" })
                        }, null, placeholder = "IDs des tags séparés par des virgules", monospace = true,
                    )
                    Text(tr("Connecte un bot dans les paramètres pour choisir les tags dans une liste."), color = t.textFaint, fontSize = 12.sp)
                }
            }
            else -> {
                // ajout : fil public ouvert sous le message par le bot
                val thread = m.newThread
                app.fluxerhooks.ui.DSwitch(
                    "Créer un fil à l'envoi", thread != null,
                    { on -> if (on) model.setJson("$base/_thread", """{"name":"","auto_archive_duration":1440}""") else model.remove("$base/_thread") },
                    subtitle = if (profile.hasBot) "Le bot ouvre un fil public sous le message" else "Connecte un bot pour créer un fil à l'envoi",
                    enabled = profile.hasBot || thread != null,
                )
                if (thread != null) {
                    PathField(model, "$base/_thread/name", thread.name, "Nom du fil", maxLength = Limits.THREAD_NAME, required = true, placeholder = "Discussion")
                    LegacySectionLabel("Archiver après inactivité")
                    LegacySegmented(
                        listOf(60L to "1 h", 1440L to "24 h", 4320L to "3 jours", 10080L to "1 semaine"), thread.autoArchiveDuration,
                        { model.setNumber("$base/_thread/auto_archive_duration", it) },
                    )
                }
            }
        }
    }
}

@Composable
private fun FilesBox(model: EditorModel, index: Int, m: DraftMessage, isEdit: Boolean, onImport: () -> Unit) {
    val t = lt
    val base = "/messages/$index"
    // les images d'embed importées restent dans leur embed : ici, les fichiers du message seuls
    val files = m.attachments.withIndex().mapNotNull { (k, a) -> (a as? kotlinx.serialization.json.JsonObject)?.takeIf { it["embedRef"] == null }?.let { k to it } }
    MemBox("${m.id}:files", "Fichiers du message", "attach", badge = files.size.takeIf { it > 0 }?.toString()) {
        if (isEdit) Text(tr("Les fichiers ne sont envoyés qu’avec un nouveau message."), color = t.textFaint, fontSize = 12.sp)
        for ((k, a) in files) {
            val p = "$base/attachments/$k"
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(t.radiusSm)).background(t.surface).border(1.dp, t.border, RoundedCornerShape(t.radiusSm)).padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val clip = LocalClipboardManager.current
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(a.str("name") ?: "fichier", color = t.text, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            listOfNotNull((a["size"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toLongOrNull()?.let { app.fluxerhooks.ui.humanSize(it) }, a.str("mimeType")).joinToString(" · "),
                            color = t.textFaint, fontSize = 12.sp,
                        )
                    }
                    LegacyIconBtn("code-outline", tr("Copier la référence attachment://"), {
                        clip.setText(AnnotatedString("attachment://" + (a.str("name") ?: "")))
                        model.notice = app.fluxerhooks.ui.editor.Notice(true, tr("Référence copiée : colle-la dans l’image d’un embed."))
                    })
                    LegacyIconBtn("close-circle-outline", tr("Retirer le fichier"), { model.remove(p) }, color = t.danger)
                }
                LegacyToggleRow("Spoiler", (a["spoiler"] as? kotlinx.serialization.json.JsonPrimitive)?.content == "true", { model.setBool("$p/spoiler", it) })
                DField(a.str("description").orEmpty(), { model.setText("$p/description", it) }, null, placeholder = "Texte alternatif (accessibilité)")
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LegacyButton("Images", onImport, Modifier.weight(1f), iconName = "mci:image-plus-outline", enabled = m.attachments.size < 10)
            LegacyButton("Fichiers", onImport, Modifier.weight(1f), iconName = "mci:paperclip-plus", enabled = m.attachments.size < 10)
        }
    }
}

@Composable
private fun OptionsBox(model: EditorModel, base: String, m: DraftMessage) {
    MemBox("${m.id}:options", "Options", "options-outline") {
        LegacyToggleRow("Masquer les embeds", m.suppressEmbeds, { model.setBool("$base/suppressEmbeds", it) }, "Drapeau SUPPRESS_EMBEDS", icon = "eye-off-outline")
        LegacyToggleRow("Message silencieux", m.suppressNotifications, { model.setBool("$base/suppressNotifications", it) }, "Aucune notification de mention", icon = "notifications-off-outline")
        LegacySectionLabel("Mentions autorisées")
        LegacySegmented(
            listOf("none" to "Aucune", "users" to "Membres", "users_roles" to "+ Rôles", "all" to "Toutes"), m.mentions,
            { model.setText("$base/mentions", it) },
        )
        DField(
            m.replyTo, { model.setText("$base/reply_to", it.filter(Char::isDigit)) }, "Répondre au message (ID)",
            placeholder = "ID d'un message du même salon", keyboardType = KeyboardType.Number, monospace = true,
        )
    }
}

@Composable
private fun EditSentBox(model: EditorModel, index: Int, m: DraftMessage) {
    val base = "/messages/$index"
    val dialogs = LocalDialogs.current
    val isEdit = m.reference.isNotBlank()
    MemBox("${m.id}:edit", "Modifier un message envoyé", "create-outline", subtitle = tr(if (isEdit) "Mode édition actif" else "Lien ou ID du message"), issuePath = "$base/reference", showIssue = false) {
        PathField(model, "$base/reference", m.reference, null, placeholder = "https://web.fluxer.app/channels/…/…/… ou ID", keyboardType = KeyboardType.Uri)
        Text(tr("Le message doit avoir été envoyé par ce webhook. Pour un thread, règle aussi la destination."), color = lt.textFaint, fontSize = 12.sp)
        if (!isEdit) LegacyButton("Charger un message envoyé", { dialogs(EditorDialog.Restore(index)) }, iconName = "cloud-download-outline", small = true)
        if (isEdit) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LegacyButton("Charger le contenu", { dialogs(EditorDialog.Restore(index)) }, iconName = "download-outline", small = true)
                LegacyButton("Supprimer sur Fluxer", { dialogs(EditorDialog.Restore(index)) }, kind = BtnKind.DANGER, iconName = "trash-outline", small = true)
                LegacyButton("Quitter l'édition", { model.setText("$base/reference", "") }, kind = BtnKind.GHOST, iconName = "close", small = true)
            }
        }
    }
}

/* ── embed (EmbedEditor.tsx) ─────────────────────────────────────────────── */

private val EMBED_COLORS = listOf(
    0x4641d9L, 0x5865f2L, 0x57f287L, 0xfee75cL, 0xeb459eL, 0xed4245L, 0xf47b67L, 0x1abc9cL, 0x3498dbL, 0x9b59b6L,
    0xe67e22L, 0x95a5a6L, 0x2c2f33L, 0xffffffL,
)

@Composable
private fun LegacyEmbedEditor(model: EditorModel, mi: Int, m: DraftMessage, i: Int, e: Embed) {
    val t = lt
    val p = "/messages/$mi/embeds/$i"
    val total = e.title.length + e.description.length + e.author.name.length + e.footer.text.length + e.fields.sumOf { it.name.length + it.value.length }
    val count = m.embeds.size
    MemBox(
        e.id, tr("Embed {0}", "0" to (i + 1)) + (e.title.trim().takeIf { it.isNotEmpty() }?.let { " — $it" } ?: ""), "albums",
        subtitle = if (total > 0) tr("{0} caractères", "0" to total) else tr("Vide"),
        accent = e.color?.let { Color(0xFF000000 or it) }, issuePath = p,
        actions = {
            LegacyIconBtn("arrow-up", tr("Monter l'embed"), { model.move("/messages/$mi/embeds", i, i - 1) }, enabled = i > 0, size = 18.dp)
            LegacyIconBtn("arrow-down", tr("Descendre l'embed"), { model.move("/messages/$mi/embeds", i, i + 1) }, enabled = i < count - 1, size = 18.dp)
            LegacyIconBtn("copy-outline", tr("Dupliquer l'embed"), { model.duplicate(p) }, enabled = count < Limits.EMBEDS, size = 18.dp)
            LegacyIconBtn("trash-outline", tr("Supprimer l'embed"), { model.remove(p) }, color = t.danger, size = 18.dp)
        },
    ) {
        MemBox("${e.id}:author", "Auteur", "person-circle-outline", issuePath = "$p/author") {
            PathField(model, "$p/author/name", e.author.name, "Nom", maxLength = Limits.AUTHOR, placeholder = "Nom de l'auteur", tools = true, markdown = MdLevel.TITLE)
            PathField(model, "$p/author/url", e.author.url, "Lien", placeholder = "https://", keyboardType = KeyboardType.Uri)
            PathField(model, "$p/author/icon_url", e.author.iconUrl, "Icône (URL)", placeholder = "https://…/icon.png", keyboardType = KeyboardType.Uri)
        }
        MemBox("${e.id}:body", "Corps", "document-text-outline", issuePath = "$p/title", showIssue = false) {
            PathField(model, "$p/title", e.title, "Titre", maxLength = Limits.TITLE, placeholder = "Titre de l'embed (markdown)", tools = true, markdown = MdLevel.TITLE)
            PathField(model, "$p/url", e.url, "Lien du titre", placeholder = "https://", keyboardType = KeyboardType.Uri)
            PathField(
                model, "$p/description", e.description, "Description", singleLine = false, minLines = 3, maxLength = Limits.DESCRIPTION,
                placeholder = "Texte de l'embed (markdown, mentions…)", tools = true, markdown = MdLevel.FULL,
            )
            LegacyColorField(e.color) { model.setNumber("$p/color", it) }
        }
        MemBox("${e.id}:fields", "Champs", "grid-outline", badge = if (e.fields.isNotEmpty()) "${e.fields.size}/${Limits.FIELDS}" else null, issuePath = "$p/fields") {
            e.fields.forEachIndexed { fi, f ->
                key(f.id) {
                    val fp = "$p/fields/$fi"
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(t.radiusSm)).background(t.surface).border(1.dp, t.border, RoundedCornerShape(t.radiusSm)).padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CompositionLocalProvider(LocalLegacySurface2 provides false) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(tr("Champ") + " ${fi + 1}", color = t.textMuted, fontWeight = FontWeight.Bold, fontSize = 12.sp, modifier = Modifier.weight(1f))
                                LegacyIconBtn("arrow-up", tr("Monter le champ"), { model.move("$p/fields", fi, fi - 1) }, enabled = fi > 0, size = 17.dp)
                                LegacyIconBtn("arrow-down", tr("Descendre le champ"), { model.move("$p/fields", fi, fi + 1) }, enabled = fi < e.fields.size - 1, size = 17.dp)
                                LegacyIconBtn("close-circle-outline", tr("Supprimer le champ"), { model.remove(fp) }, color = t.danger, size = 18.dp)
                            }
                            PathField(model, "$fp/name", f.name, "Nom", maxLength = Limits.FIELD_NAME, placeholder = "Nom du champ", tools = true, required = true, markdown = MdLevel.TITLE)
                            PathField(
                                model, "$fp/value", f.value, "Valeur", singleLine = false, minLines = 2, maxLength = Limits.FIELD_VALUE,
                                placeholder = "Valeur (markdown, mentions…)", tools = true, required = true, markdown = MdLevel.FULL,
                            )
                            LegacyToggleRow("En ligne", f.inline, { model.setBool("$fp/inline", it) }, "Affiche jusqu'à 3 champs côte à côte")
                        }
                    }
                }
            }
            LegacyButton("Ajouter un champ", { model.insert("$p/fields", "field") }, Modifier.fillMaxWidth(), iconName = "add", enabled = e.fields.size < Limits.FIELDS)
        }
        MemBox("${e.id}:images", "Images", "image-outline", issuePath = "$p/image") {
            PathField(model, "$p/image/url", e.image.url, "Image", placeholder = "https://… ou importer ↗", keyboardType = KeyboardType.Uri)
            PathField(model, "$p/thumbnail/url", e.thumbnail.url, "Miniature", placeholder = "https://… ou importer ↗", keyboardType = KeyboardType.Uri)
        }
        MemBox("${e.id}:footer", "Pied de page", "reorder-two-outline", issuePath = "$p/footer") {
            PathField(model, "$p/footer/text", e.footer.text, "Texte", maxLength = Limits.FOOTER, placeholder = "Texte du pied de page", tools = true)
            PathField(model, "$p/footer/icon_url", e.footer.iconUrl, "Icône (URL)", placeholder = "https://…/icon.png", keyboardType = KeyboardType.Uri)
            LegacySectionLabel("Horodatage")
            app.fluxerhooks.ui.TimestampField(e.timestamp, { iso -> model.setJson("$p/timestamp", iso?.let { "\"$it\"" } ?: "null") }, issueAt("$p/timestamp")?.message)
        }
        if (total > 6000) {
            Text(tr("Attention : {0} caractères au total, au-delà de 6000 l'embed devient difficile à lire.", "0" to total), color = t.warning, fontSize = 12.sp)
        }
    }
}

/** Couleur de l'embed : aucune, récentes et préréglages, code hexadécimal et sélecteur. */
@Composable
private fun LegacyColorField(value: Long?, onChange: (Long?) -> Unit) {
    val t = lt
    val settings = LocalSettings.current
    var picking by remember { mutableStateOf(false) }
    var hex by remember(value) { mutableStateOf(colorToHex(value)) }
    val swatches = ((settings?.recentColors.orEmpty().map { it and 0xFFFFFF }) + EMBED_COLORS).distinct().take(14)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        LegacySectionLabel("Couleur")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                Modifier.size(34.dp).clip(CircleShape).border(2.dp, if (value == null) t.accent else t.border, CircleShape).hand().clickable { onChange(null) },
                contentAlignment = Alignment.Center,
            ) { LIcon("close", 16.dp, t.textMuted) }
            for (c in swatches) {
                Box(
                    Modifier.size(34.dp).clip(CircleShape).background(Color(0xFF000000 or c))
                        .border(if (value == c) 3.dp else 1.dp, if (value == c) t.text else t.border, CircleShape)
                        .hand().clickable { onChange(c) },
                )
            }
        }
        DField(
            hex, { v ->
                hex = v
                val n = v.trim().removePrefix("#").takeIf { it.length == 6 }?.toLongOrNull(16)
                if (n != null) onChange(n) else if (v.isBlank()) onChange(null)
            }, null, placeholder = "#4641D9", monospace = true,
            trailing = {
                val bg = value?.let { Color(0xFF000000 or it) }
                Box(
                    Modifier.size(34.dp).clip(RoundedCornerShape(maxOf(6.dp, t.radiusSm - 2.dp)))
                        .background(bg ?: if (t.dark) Color.Black.copy(alpha = 0.22f) else Color.Black.copy(alpha = 0.07f))
                        .hand().clickable { picking = true },
                    contentAlignment = Alignment.Center,
                ) { LIcon("palette-outline", 19.dp, bg?.let { readableOn(it) } ?: t.textMuted, mci = true) }
            },
        )
    }
    if (picking) app.fluxerhooks.ui.ColorPickerDialog(value, onDismiss = { picking = false }, onPick = { onChange(it); picking = false })
}

/* ── aperçu ──────────────────────────────────────────────────────────────── */

@Composable
fun LegacyPreview(model: EditorModel, profile: ProfileModel) {
    val t = lt
    val first = model.activeTargets().firstOrNull()
    val channel = first?.let { model.channelOf(it) }
    Column(Modifier.fillMaxSize().padding(t.gap), verticalArrangement = Arrangement.spacedBy(t.gap)) {
        if (channel != null) {
            Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                LIcon("chatbox-outline", 16.dp, t.textMuted)
                Text(channel.name.ifBlank { tr("Salon {0}", "0" to channel.id) }, color = t.textMuted, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }
        }
        Box(
            Modifier.fillMaxWidth().weight(1f, fill = false).clip(RoundedCornerShape(t.radius))
                .background(app.fluxerhooks.ui.theme.LocalStyleRules.current.color("preview") ?: t.preview)
                .border(1.dp, t.border, RoundedCornerShape(t.radius)),
        ) {
            app.fluxerhooks.ui.theme.PreviewStyle {
            app.fluxerhooks.ui.preview.PreviewPane(
                model.messagesJson, Modifier.fillMaxWidth(),
                profile = app.fluxerhooks.ui.previewProfile(model, profile),
                isForum = model.forumDestination != null || !model.destinationKnown,
                forumTags = model.forumDestination?.tags.orEmpty(),
            )
            }
        }
        Text(tr("Aperçu indicatif : le rendu final dépend du client Fluxer."), color = t.textFaint, fontSize = 12.sp, modifier = Modifier.fillMaxWidth(), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}
