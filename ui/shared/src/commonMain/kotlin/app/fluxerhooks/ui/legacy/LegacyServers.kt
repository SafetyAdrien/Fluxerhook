package app.fluxerhooks.ui.legacy

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.fluxerhooks.ui.BtnKind
import app.fluxerhooks.ui.CoreApi
import app.fluxerhooks.ui.DField
import app.fluxerhooks.ui.Ic
import app.fluxerhooks.ui.editor.EditorModel
import app.fluxerhooks.ui.editor.Notice
import app.fluxerhooks.ui.editor.PickField
import app.fluxerhooks.ui.editor.PickOption
import app.fluxerhooks.ui.editor.ROLE_LABELS
import app.fluxerhooks.ui.editor.ServerBrowserModel
import app.fluxerhooks.ui.editor.browseChannelIcon
import app.fluxerhooks.ui.editor.channelTypeLabel
import app.fluxerhooks.ui.profile.ProfileModel
import app.fluxerhooks.ui.tr

/* « Mes serveurs » de l'ancienne app (BotBrowser.tsx) : compte ou bot, serveur, salon, webhooks. */

@Composable
internal fun LegacyServersPage(core: CoreApi, editor: EditorModel, profile: ProfileModel, onClose: () -> Unit, onOpenAccount: () -> Unit) {
    val t = lt
    val scope = app.fluxerhooks.ui.rememberSafeScope()
    val m = remember { ServerBrowserModel(core, editor, profile, scope) }
    LaunchedEffect(Unit) { m.load() }
    val done = { text: String -> editor.notice = Notice(true, text); onClose() }
    LegacyPage("Mes serveurs", onClose) {
        if (!m.hasSource) {
            item(key = "empty") {
                Column(Modifier.fillMaxWidth().padding(top = 28.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LIcon("people-circle-outline", 40.dp, t.textFaint)
                    Text(tr("Connecte un compte ou un bot"), color = t.text, fontWeight = FontWeight.Bold, fontSize = 16.sp, textAlign = TextAlign.Center)
                    Text(
                        tr("Pour parcourir tes serveurs et salons, connecte ton compte Fluxer ou le token d’un bot."),
                        color = t.textMuted, fontSize = 13.sp, textAlign = TextAlign.Center,
                    )
                }
            }
            item(key = "login") { LegacyButton("Se connecter à mon compte Fluxer", onOpenAccount, Modifier.fillMaxWidth(), kind = BtnKind.BRAND, iconName = "person-circle-outline") }
            item(key = "hint") {
                Text(tr("Pour utiliser un bot, colle son token dans la carte « Bot Fluxer » de l’éditeur."), color = t.textMuted, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            }
            return@LegacyPage
        }
        if (profile.hasUser && profile.hasBot) {
            item(key = "source") {
                LegacySegmented(listOf(false to "Mon compte", true to "Bot"), m.bot, { m.switchSource(it) }, icons = listOf("person-outline", "hardware-chip-outline"))
            }
        }
        item(key = "who") {
            val who = if (m.bot) profile.bot else profile.account
            if (who != null) {
                app.fluxerhooks.ui.SettingsRow(
                    who.name, subtitle = if (m.bot) "Bot connecté" else "@" + who.username,
                    onClick = if (m.bot) null else onOpenAccount,
                    trailing = null,
                )
            }
        }
        m.error?.let { e ->
            item(key = "error") {
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    LIcon("alert-circle", 18.dp, t.danger)
                    Text(e, color = t.text, fontSize = 13.sp, modifier = Modifier.weight(1f))
                }
            }
        }
        item(key = "guild") {
            PickField(
                if (m.allGuilds || m.bot) "Serveur" else "Serveur que tu administres", "Choisir un serveur", m.guildId,
                m.shownGuilds.map { PickOption(it.id, it.name, it.role?.let { r -> ROLE_LABELS[r] }, imageUrl = it.iconUrl) },
                { m.pickGuild(it) }, loading = m.loading && m.guilds == null,
                emptyText = if (m.allGuilds) "Aucun serveur" else "Aucun serveur administré : affiche tous tes serveurs.",
            )
        }
        if (!m.bot && m.guilds.orEmpty().size > m.managed.size) {
            item(key = "all") {
                FlowRow {
                    LegacyChip(
                        if (m.allGuilds) tr("Seulement ceux que j’administre ({0})", "0" to m.managed.size) else tr("Tous mes serveurs ({0})", "0" to m.guilds.orEmpty().size),
                        m.allGuilds, { m.allGuilds = !m.allGuilds }, icon = if (m.allGuilds) "shield-outline" else "albums-outline",
                    )
                }
            }
        }
        if (m.guildId != null) {
            item(key = "channel") {
                PickField(
                    "Salon, thread ou post", "Choisir un salon", m.channelId,
                    m.channels.orEmpty().map { c ->
                        PickOption(
                            c.id, c.name,
                            when {
                                c.isThread && c.archived -> "Archivé · sera désarchivé à l’envoi"
                                c.isThread && c.locked -> "Verrouillé"
                                c.isThread -> channelTypeLabel(c.kind)
                                else -> tr(channelTypeLabel(c.kind)) + (m.hookCount(c.id).takeIf { it > 0 }?.let { n -> " · " + tr(if (n > 1) "{0} webhooks" else "{0} webhook", "0" to n) } ?: "")
                            },
                            group = c.group, indent = c.indent, icon = browseChannelIcon(c.kind),
                        )
                    },
                    { m.pickChannel(it) }, loading = m.loading && m.channels == null,
                    emptyText = "Aucun salon accessible (permissions « Voir le salon » et « Gérer les webhooks » requises).",
                )
            }
            val sel = m.selected
            val hooks = if (sel == null) m.guildHooks.orEmpty() else m.channelHooks
            item(key = "hooks") {
                LegacyBox(
                    if (sel == null) "Webhooks du serveur" else "Webhooks du salon", icon = "link",
                    badge = (if (sel == null) m.guildHooks?.size else hooks.size)?.toString(),
                    subtitle = if (sel == null && hooks.isNotEmpty()) tr("Utilise-en un, ou choisis un salon ci-dessous") else null,
                ) {
                    if (sel == null && m.hooksError != null) Text(tr("Webhooks du serveur inaccessibles : choisis un salon pour voir les siens."), color = t.textMuted, fontSize = 13.sp)
                    if (hooks.isEmpty() && !m.loading) {
                        Text(tr(if (sel == null) "Aucun webhook dans ce serveur." else "Aucun webhook dans ce salon : crée-en un ci-dessous."), color = t.textMuted, fontSize = 13.sp)
                    }
                    for (h in hooks) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            LegacyAvatar(h.avatarUrl, h.name, 34.dp)
                            Column(Modifier.weight(1f)) {
                                Text(h.name, color = t.text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (sel == null) m.channels?.firstOrNull { it.id == h.channelId }?.let { Text("#" + it.name, color = t.textMuted, fontSize = 12.sp, maxLines = 1) }
                            }
                            LegacyButton("Utiliser", { m.use(h, replace = true, done) }, kind = BtnKind.BRAND, small = true)
                            LegacyButton("", { m.use(h, replace = false, done) }, iconName = "add", small = true)
                        }
                    }
                    if (sel != null) {
                        var name by remember(sel.id) { mutableStateOf("FluxerHooks") }
                        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(Modifier.weight(1f)) { DField(name, { name = it.take(80) }, "Nouveau webhook", placeholder = "FluxerHooks") }
                            LegacyButton("Créer", { m.create(name) }, iconName = "add-circle-outline", loading = m.loading, enabled = name.isNotBlank())
                        }
                        if (m.bot) Text(tr("Le bot peut aussi publier lui-même dans ce salon : ajoute-le depuis la carte « Bot Fluxer »."), color = t.textFaint, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}
