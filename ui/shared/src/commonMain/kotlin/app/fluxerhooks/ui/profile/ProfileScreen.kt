// Porté de DiscoAppHooks (ui/Profile.kt, ui/Screens.kt › sauvegardes) : profil du compte et du bot,
// sauvegardes, serveurs ; adapté à Fluxer (connexion par mot de passe et code, token du bot, présence).
@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package app.fluxerhooks.ui.profile

import app.fluxerhooks.ui.tr
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.fluxerhooks.ui.*
import app.fluxerhooks.ui.editor.EditorModel
import app.fluxerhooks.ui.theme.Dc
import app.fluxerhooks.ui.theme.Shapes
import coil3.compose.AsyncImage

/* ── présence (vocabulaire de Fluxer) ───────────────────────────────────── */

internal val statuses = listOf("online" to "En ligne", "idle" to "Inactif", "dnd" to "Ne pas déranger", "invisible" to "Invisible")

/** Couleurs des statuts de Fluxer (--status-online, idle, dnd, offline). */
fun statusColor(status: String): Color = when (status) {
    "online" -> Color(0xFF1DAF6B)
    "idle" -> Color(0xFFF6BB09)
    "dnd" -> Color(0xFFEF4343)
    else -> Color(0xFF9CA3B0)
}

/**
 * « Vous » : profil du compte Fluxer, disposé comme dans DiscoAppHooks, avec les sauvegardes et
 * les serveurs. Le bouton robot de la bannière ouvre la vue du bot ; l'engrenage, les paramètres.
 */
@Composable
fun ProfileScreen(model: ProfileModel, editor: EditorModel, onOpenSettings: () -> Unit, onBackupLoaded: () -> Unit) {
    var botView by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { model.loadAccount(force = false); model.loadBot(force = false); model.refreshBackups() }
    if (botView) BotProfileView(model, onBack = { botView = false })
    else AccountProfileView(model, editor, onOpenBot = { botView = true }, onOpenSettings, onBackupLoaded)
}

/* ── éléments communs ───────────────────────────────────────────────────── */

@Composable
private fun ProfileHeader(
    bannerUrl: String?,
    bannerColor: Color,
    avatarUrl: String?,
    dot: Color? = null,
    topStart: (@Composable () -> Unit)? = null,
    topEnd: (@Composable () -> Unit)? = null,
    bubble: (@Composable () -> Unit)? = null,
    ring: Color? = null,
) {
    val dc = Dc.c
    Box(Modifier.fillMaxWidth().height(190.dp)) {
        Box(Modifier.fillMaxWidth().height(130.dp).background(bannerColor)) {
            bannerUrl?.let { AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
            topStart?.let { Box(Modifier.align(Alignment.TopStart).padding(12.dp)) { it() } }
            topEnd?.let { Box(Modifier.align(Alignment.TopEnd).padding(12.dp)) { it() } }
        }
        Box(Modifier.padding(start = 12.dp).align(Alignment.BottomStart)) {
            Box(Modifier.size(104.dp).clip(CircleShape).background(dc.solid(ring ?: dc.bgPrimary)), contentAlignment = Alignment.Center) {
                Avatar(avatarUrl, 92.dp)
            }
            if (dot != null) {
                val c by animateColorAsState(dot, label = "dot")
                Box(
                    Modifier.align(Alignment.BottomEnd).padding(end = 6.dp, bottom = 6.dp).size(26.dp)
                        .clip(CircleShape).background(dc.solid(dc.bgPrimary)).padding(4.dp).clip(CircleShape).background(c),
                )
            }
        }
        bubble?.let { Box(Modifier.align(Alignment.BottomStart).padding(start = 118.dp, bottom = 52.dp)) { it() } }
    }
}

/** Bouton carré translucide sur la bannière. */
@Composable
private fun BannerButton(icon: ImageVector, description: String, onClick: () -> Unit) {
    Box(
        Modifier.size(40.dp).clip(Shapes.lg).background(Color.Black.copy(alpha = 0.45f)).hand().clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, tr(description), tint = Color.White, modifier = Modifier.size(22.dp)) }
}

@Composable
private fun StatusBubble(text: String?, placeholder: String, onClick: () -> Unit) {
    val dc = Dc.c
    Box {
        Box(Modifier.offset(x = (-8).dp, y = (-6).dp).size(10.dp).clip(CircleShape).background(dc.bgSecondary))
        Box(Modifier.offset(x = 4.dp, y = (-14).dp).size(16.dp).clip(CircleShape).background(dc.bgSecondary))
        Row(
            Modifier.padding(top = 2.dp).shadow(4.dp, RoundedCornerShape(22.dp)).clip(RoundedCornerShape(22.dp))
                .background(dc.bgSecondary).border(app.fluxerhooks.ui.theme.BorderWidth, dc.divider, RoundedCornerShape(22.dp))
                .hand().clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (text.isNullOrBlank()) {
                Icon(Ic.Add, null, tint = dc.header, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(placeholder, color = dc.text, fontSize = 15.sp, fontStyle = FontStyle.Italic)
            } else {
                Text(text, color = dc.text, fontSize = 15.sp, fontStyle = FontStyle.Italic, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 200.dp))
            }
        }
    }
}

@Composable
private fun ProfileButton(text: String, icon: ImageVector, loading: Boolean = false, onClick: () -> Unit) {
    DButton(text, onClick, modifier = Modifier.fillMaxWidth(), icon = icon, loading = loading)
}

@Composable
private fun ProfileTabs(titles: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    val dc = Dc.c
    Column(Modifier.padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth()) {
            titles.forEachIndexed { i, t ->
                val sel = i == selected
                Column(
                    Modifier.weight(1f).clip(Shapes.md).hand().clickable { onSelect(i) }.padding(top = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(tr(t), color = if (sel) dc.header else dc.muted, fontWeight = FontWeight.SemiBold, fontSize = if (titles.size > 3) 14.sp else 16.sp, maxLines = 1)
                    Spacer(Modifier.height(10.dp))
                    Box(Modifier.width(56.dp).height(3.dp).clip(RoundedCornerShape(2.dp)).background(if (sel) dc.brand else Color.Transparent))
                }
            }
        }
        HorizontalDivider(color = dc.divider)
    }
}

@Composable
internal fun Card(onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(Shapes.md).background(Dc.c.bgSecondary).border(app.fluxerhooks.ui.theme.BorderWidth, Dc.c.divider, Shapes.md)
            .then(if (onClick != null) Modifier.hand().clickable(onClick = onClick) else Modifier)
            .padding(16.dp),
        content = content,
    )
}

@Composable
internal fun GuildIcon(name: String, url: String?) {
    if (url != null) AsyncImage(url, null, Modifier.size(40.dp).clip(Shapes.lg))
    else Box(Modifier.size(40.dp).clip(Shapes.lg).background(Dc.c.brand), contentAlignment = Alignment.Center) {
        Text(name.split(' ').mapNotNull { it.firstOrNull() }.take(2).joinToString(""), color = Dc.c.brandText, fontWeight = FontWeight.Bold)
    }
}

@Composable
internal fun GuildList(guilds: List<GuildRow>?, empty: String, badge: (GuildRow) -> String? = { null }) {
    val dc = Dc.c
    when {
        guilds == null -> Hint("Chargement des serveurs…")
        guilds.isEmpty() -> Card { Hint(empty) }
        else -> Column(Modifier.clip(Shapes.md).background(dc.bgSecondary).border(app.fluxerhooks.ui.theme.BorderWidth, dc.divider, Shapes.md)) {
            guilds.forEachIndexed { i, g ->
                if (i > 0) HorizontalDivider(color = dc.divider, modifier = Modifier.padding(start = 64.dp))
                Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    GuildIcon(g.name, g.iconUrl)
                    Spacer(Modifier.width(12.dp))
                    Text(g.name, color = dc.header, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (g.owner) Icon(Ic.Crown, tr("Propriétaire"), tint = dc.warning, modifier = Modifier.size(18.dp))
                    badge(g)?.let { Spacer(Modifier.width(6.dp)); Badge(it) }
                }
            }
        }
    }
}

private fun Long?.bannerColor(default: Color): Color = this?.let { Color(0xFF000000 or it) } ?: default

/* ── le compte ──────────────────────────────────────────────────────────── */

/**
 * Bureau : bannière, avatar (même taille et même position que sur téléphone), nom et pseudo du
 * compte actif, en tête de la colonne « Compte actif ».
 */
@Composable
internal fun AccountHeaderDesktop(model: ProfileModel) {
    val dc = Dc.c
    val account = model.account
    ProfileHeader(
        bannerUrl = account?.bannerUrl,
        bannerColor = account?.accentColor.bannerColor(dc.brand),
        avatarUrl = account?.avatarUrl,
        // anneau de la couleur du panneau, comme celui du téléphone se fond dans la page
        ring = dc.bgSecondary,
    )
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Spacer(Modifier.height(8.dp))
        Text(account?.name ?: tr("Ton compte Fluxer"), color = dc.header, fontWeight = FontWeight.ExtraBold, fontSize = 26.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (account != null) {
            Text(listOfNotNull(account.username, account.pronouns).joinToString(" • "), color = dc.text, fontSize = 16.sp)
        } else {
            Text(if (model.accountLoading) tr("Chargement du profil…") else tr("Connecte ton compte pour afficher ton profil"), color = dc.text, fontSize = 16.sp)
        }
    }
}

@Composable
private fun AccountProfileView(
    model: ProfileModel,
    editor: EditorModel,
    onOpenBot: () -> Unit,
    onOpenSettings: () -> Unit,
    onBackupLoaded: () -> Unit,
) {
    val dc = Dc.c
    val account = model.account
    var tab by remember { mutableIntStateOf(0) }
    var menu by remember { mutableStateOf(false) }
    var login by remember { mutableStateOf<SavedAccountRow?>(null) }
    var loginOpen by remember { mutableStateOf(false) }
    val uri = androidx.compose.ui.platform.LocalUriHandler.current
    Column(Modifier.fillMaxSize().background(dc.bgPrimary).verticalScroll(rememberScrollState()).padding(bottom = LocalBottomInset.current + 16.dp)) {
        ProfileHeader(
            bannerUrl = account?.bannerUrl,
            bannerColor = account?.accentColor.bannerColor(dc.brand),
            avatarUrl = account?.avatarUrl,
            topEnd = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BannerButton(Ic.Bot, "Mon bot", onOpenBot)
                    BannerButton(Ic.Settings, "Paramètres", onOpenSettings)
                }
            },
        )
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier.clip(Shapes.md).hand(model.hasUser || model.accounts.isNotEmpty()).clickable(enabled = model.hasUser || model.accounts.isNotEmpty()) { menu = true },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(account?.name ?: tr("Ton compte Fluxer"), color = dc.header, fontWeight = FontWeight.ExtraBold, fontSize = 26.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (model.hasUser || model.accounts.isNotEmpty()) Icon(Ic.Expand, tr("Comptes"), tint = dc.header, modifier = Modifier.padding(start = 4.dp).size(22.dp))
            }
            if (account != null) {
                Text(listOfNotNull(account.username, account.pronouns).joinToString(" • "), color = dc.text, fontSize = 16.sp)
            } else {
                Text(if (model.accountLoading) tr("Chargement du profil…") else tr("Connecte ton compte pour afficher ton profil"), color = dc.text, fontSize = 16.sp)
            }
            model.accountError?.let { Hint(it, color = dc.danger) }
            Spacer(Modifier.height(12.dp))
            if (account != null) {
                ProfileButton("Modifier le profil", Ic.Edit) { model.webapp?.let { runCatching { uri.openUri("$it/channels/@me") } } }
            } else if (!model.hasUser) {
                ProfileButton("Se connecter à Fluxer", Ic.Login) { login = null; loginOpen = true }
            }
        }
        Spacer(Modifier.height(10.dp))
        ProfileTabs(listOf("Principal", "Sauvegardes", "Planifiés", "Serveurs"), tab) { tab = it }
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            when (tab) {
                0 -> AccountMainTab(model)
                1 -> BackupsContent(model, editor, onBackupLoaded)
                2 -> AutomationsContent(model.core, editor)
                else -> if (!model.hasUser) Card { Hint("Connecte-toi pour voir tes serveurs.") }
                else GuildList(model.accountGuilds, "Aucun serveur.") { g -> if (model.botGuilds.orEmpty().any { it.id == g.id }) "BOT" else null }
            }
        }
    }
    DMenu(menu, { menu = false }) {
        for (a in model.accounts) {
            val active = a.id == account?.id
            DMenuItem(
                a.name + if (active) " (actif)" else "", if (active) Ic.Check else Ic.You,
                { menu = false; if (!active) model.switchAccount(a.id) { r -> login = r; loginOpen = true } },
            )
            MenuDivider()
        }
        DMenuItem("Ajouter un compte", Ic.Add, { menu = false; login = null; loginOpen = true })
        if (model.hasUser) {
            MenuDivider()
            DMenuItem("Actualiser", Ic.Redo, { menu = false; model.loadAccount() })
            MenuDivider()
            DMenuItem("Se déconnecter", Ic.Logout, { menu = false; model.signOut() }, danger = true)
        }
    }
    if (loginOpen) LoginSheet(model, login) { loginOpen = false }
}

@Composable
internal fun AccountMainTab(model: ProfileModel) {
    val dc = Dc.c
    val account = model.account
    if (account == null) {
        Card {
            Text(tr("Ton compte Fluxer"), color = dc.header, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Spacer(Modifier.height(6.dp))
            Hint(
                "Connecte-toi pour voir ici ton profil et tes serveurs, lister les rôles, salons et émojis dans l'éditeur, et retrouver tes webhooks. Le token reste chiffré sur cet appareil.",
            )
        }
        return
    }
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Abonnement"), color = dc.header, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, modifier = Modifier.weight(1f))
            Icon(Ic.Sparkle, null, tint = if (account.premium) dc.brand else dc.interactive, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(6.dp))
            Text(if (account.premium) tr("Plutonium") else tr("Gratuit"), color = dc.header, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(tr("Bio"), color = dc.header, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
        if (account.bio != null) Markdown(account.bio, place = MdPlace.STANDARD, style = androidx.compose.ui.text.TextStyle(fontSize = 16.sp, lineHeight = 22.sp))
        else Text(tr("Pas de bio."), color = dc.muted, fontSize = 16.sp)
    }
}

/** Connexion à Fluxer : identifiant et mot de passe, puis code de double authentification si demandé. */
@Composable
internal fun LoginSheet(model: ProfileModel, reauth: SavedAccountRow?, onDismiss: () -> Unit) {
    var login by remember { mutableStateOf(reauth?.username.orEmpty()) }
    var password by remember { mutableStateOf("") }
    var ticket by remember { mutableStateOf<String?>(null) }
    var code by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    DSheet({ model.cancelLogin(); onDismiss() }) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(if (reauth != null) tr("Se reconnecter à {0}", "0" to (reauth.name)) else tr("Se connecter à Fluxer"), style = MaterialTheme.typography.titleLarge)
            ErrorBox(error)
            if (ticket == null) {
                DField(login, { login = it; error = null }, "E-mail ou nom d'utilisateur", keyboardType = KeyboardType.Email)
                DField(password, { password = it; error = null }, "Mot de passe", secret = true)
                Hint("La vérification anti-robot est faite automatiquement. Le token de session est chiffré sur cet appareil.")
                DButton(
                    if (model.busy) "Connexion…" else "Se connecter",
                    { error = null; model.login(login, password, { error = it }, { ticket = it }) { onDismiss() } },
                    icon = Ic.Login, loading = model.busy, enabled = login.isNotBlank() && password.isNotEmpty(), modifier = Modifier.fillMaxWidth(),
                )
            } else {
                Hint("Double authentification : saisis le code à 6 chiffres de ton application d'authentification.")
                DField(code, { code = it.filter(Char::isDigit).take(8); error = null }, "Code", keyboardType = KeyboardType.Number)
                DButton(
                    "Valider", { error = null; model.loginMfa(ticket!!, code, { error = it }) { onDismiss() } },
                    icon = Ic.Check, loading = model.busy, enabled = code.length >= 6, modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

/* ── le bot ─────────────────────────────────────────────────────────────── */

@Composable
private fun BotProfileView(model: ProfileModel, onBack: () -> Unit) {
    val dc = Dc.c
    val settings = LocalSettings.current
    val user = model.bot
    val state = model.botState
    var tab by remember { mutableIntStateOf(0) }
    var presenceEditing by remember { mutableStateOf(false) }
    var stateMenu by remember { mutableStateOf(false) }
    var connecting by remember { mutableStateOf(false) }
    val presence = settings?.json?.get("botPresence") as? kotlinx.serialization.json.JsonObject
    val status = presence?.str("status") ?: "online"
    val activity = presence?.str("text")?.takeIf { it.isNotBlank() }
    LaunchedEffect(Unit) {
        while (true) { model.refreshBotState(); kotlinx.coroutines.delay(2000) }
    }
    val online = state?.status == "online"
    val dot = when (state?.status) {
        "online" -> statusColor(status)
        "connecting", "reconnecting" -> statusColor("idle")
        "error" -> statusColor("dnd")
        else -> statusColor("offline")
    }
    val stateText = when (state?.status) {
        "online" -> statuses.firstOrNull { it.first == status }?.second ?: tr("En ligne")
        "connecting" -> "Connexion…"
        "reconnecting" -> "Reconnexion…"
        "error" -> "Erreur"
        else -> "Hors ligne"
    }
    Column(Modifier.fillMaxSize().background(dc.bgPrimary).verticalScroll(rememberScrollState()).padding(bottom = LocalBottomInset.current + 16.dp)) {
        ProfileHeader(
            bannerUrl = user?.bannerUrl,
            bannerColor = user?.accentColor.bannerColor(dc.brand),
            avatarUrl = user?.avatarUrl,
            dot = if (model.hasBot) dot else null,
            topStart = { BannerButton(Ic.Back, "Retour au profil", onBack) },
            bubble = if (model.hasBot) ({ StatusBubble(activity, "Définir un statut") { presenceEditing = true } }) else null,
        )
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Spacer(Modifier.height(8.dp))
            Row(Modifier.clip(Shapes.md).hand(model.hasBot).clickable(enabled = model.hasBot) { stateMenu = true }, verticalAlignment = Alignment.CenterVertically) {
                Text(user?.name ?: tr("Aucun bot"), color = dc.header, fontWeight = FontWeight.ExtraBold, fontSize = 26.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (model.hasBot) Icon(Ic.Expand, tr("Présence"), tint = dc.header, modifier = Modifier.padding(start = 4.dp).size(22.dp))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (user != null) "${user.username} • ${tr(stateText)}" else "Connecte ton bot pour le mettre en ligne", color = dc.text, fontSize = 16.sp)
                if (user != null) {
                    Spacer(Modifier.width(8.dp))
                    Badge("BOT")
                }
            }
            (state?.error ?: model.botError)?.takeIf { model.hasBot }?.let { Hint(it, color = dc.danger) }
            Spacer(Modifier.height(12.dp))
            if (model.hasBot) ProfileButton("Statut et activité", Ic.Edit) { presenceEditing = true }
            else ProfileButton("Connecter un bot", Ic.Bot) { connecting = true }
        }
        if (model.hasBot) {
            Spacer(Modifier.height(10.dp))
            ProfileTabs(listOf("Principal", "Systèmes", "Serveurs"), tab) { tab = it }
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                when (tab) {
                    0 -> {
                        Card {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(tr("En ligne"), color = dc.header, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, modifier = Modifier.weight(1f))
                                Switch(
                                    online || state?.status == "connecting" || state?.status == "reconnecting", { model.setBotOnline(it) }, modifier = Modifier.hand(),
                                    colors = SwitchDefaults.colors(checkedTrackColor = dc.positive, checkedThumbColor = Color.White, checkedBorderColor = dc.positive),
                                )
                            }
                            Hint("Connecté à Fluxer par l'app (même en arrière-plan) : il fait tourner ses systèmes (rôles par réaction, bienvenue…).")
                            Spacer(Modifier.height(12.dp))
                            HorizontalDivider(color = dc.divider)
                            Row(
                                Modifier.fillMaxWidth().clip(Shapes.md).hand().clickable { presenceEditing = true }.padding(top = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(Modifier.size(12.dp).clip(CircleShape).background(statusColor(status)))
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(tr(statuses.firstOrNull { it.first == status }?.second ?: tr("En ligne")), color = dc.header, fontWeight = FontWeight.SemiBold)
                                    Text(activity ?: tr("Aucun statut personnalisé"), color = dc.muted, fontSize = 13.sp)
                                }
                                Icon(Ic.ChevronRight, null, tint = dc.interactive)
                            }
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(tr("Bio"), color = dc.header, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                            if (user?.bio != null) Markdown(user.bio, place = MdPlace.STANDARD, style = androidx.compose.ui.text.TextStyle(fontSize = 16.sp, lineHeight = 22.sp))
                            else Text(tr("Pas de bio : elle se modifie dans le portail développeur de Fluxer."), color = dc.muted, fontSize = 16.sp)
                        }
                    }
                    1 -> BotSystemsContent(model.core, model.botGuilds)
                    else -> GuildList(model.botGuilds, "Ton bot n'est membre d'aucun serveur : invite-le depuis le portail développeur de Fluxer.")
                }
            }
        }
    }
    if (presenceEditing) PresenceSheet(model, status, activity.orEmpty(), online) { presenceEditing = false }
    if (connecting) BotTokenSheet(model) { connecting = false }
    DMenu(stateMenu, { stateMenu = false }) {
        DMenuItem(if (online) "Mettre hors ligne" else "Mettre en ligne", if (online) Ic.Power else Ic.Now, { stateMenu = false; model.setBotOnline(!online) })
        MenuDivider()
        DMenuItem("Statut et activité", Ic.Edit, { stateMenu = false; presenceEditing = true })
        MenuDivider()
        DMenuItem("Actualiser le profil", Ic.Redo, { stateMenu = false; model.loadBot() })
        MenuDivider()
        DMenuItem("Déconnecter le bot", Ic.Logout, { stateMenu = false; model.disconnectBot() }, danger = true)
    }
}

/** Statut en ligne et statut personnalisé du bot. */
@Composable
internal fun PresenceSheet(model: ProfileModel, current: String, currentText: String, online: Boolean, onDismiss: () -> Unit) {
    val dc = Dc.c
    val settings = LocalSettings.current
    var status by remember { mutableStateOf(current) }
    var text by remember { mutableStateOf(currentText) }
    DSheet(onDismiss) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(tr("Statut et activité"), style = MaterialTheme.typography.titleLarge)
            FieldLabel("Statut en ligne")
            Column(Modifier.clip(Shapes.md).background(dc.bgSecondary).border(app.fluxerhooks.ui.theme.BorderWidth, dc.divider, Shapes.md)) {
                statuses.forEachIndexed { i, (id, label) ->
                    if (i > 0) HorizontalDivider(color = dc.divider, modifier = Modifier.padding(start = 48.dp))
                    Row(Modifier.fillMaxWidth().hand().clickable { status = id }.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(14.dp).clip(CircleShape).background(statusColor(id)))
                        Spacer(Modifier.width(18.dp))
                        Text(tr(label), color = dc.header, fontWeight = FontWeight.Medium, fontSize = 16.sp, modifier = Modifier.weight(1f))
                        if (status == id) Icon(Ic.Check, null, tint = dc.brand)
                    }
                }
            }
            DField(text, { text = it.take(128) }, "Statut personnalisé", placeholder = "Prêt à t'aider !", maxLength = 128)
            Hint(if (online) "Appliqué tout de suite sur Fluxer." else "Appliqué dès que ton bot sera en ligne.")
            DButton("Enregistrer", { model.setPresence(status, text.trim(), settings); onDismiss() }, icon = Ic.Check, modifier = Modifier.fillMaxWidth())
        }
    }
}

/** Connecter un bot : son token (portail développeur de Fluxer), vérifié avant d'être gardé. */
@Composable
internal fun BotTokenSheet(model: ProfileModel, onDismiss: () -> Unit) {
    var token by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    DSheet(onDismiss) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(tr("Connecter un bot"), style = MaterialTheme.typography.titleLarge)
            ErrorBox(error)
            DField(token, { token = it.trim(); error = null }, "Token du bot", secret = true, placeholder = "Colle le token de ton bot")
            Hint("Portail développeur de Fluxer › ton application › Bot › Token. Il reste chiffré sur cet appareil et n'est jamais synchronisé.")
            DButton(
                "Connecter", { error = null; model.connectBot(token, { error = it }) { onDismiss() } },
                icon = Ic.Check, loading = model.busy, enabled = token.length > 20, modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/* ── sauvegardes ────────────────────────────────────────────────────────── */

/** Sauvegardes de l'éditeur, avec leurs actions (profil › Sauvegardes). */
@Composable
fun BackupsContent(model: ProfileModel, editor: EditorModel, onLoaded: () -> Unit) {
    val dc = Dc.c
    @Suppress("DEPRECATION")
    val clip = androidx.compose.ui.platform.LocalClipboardManager.current
    val toast = LocalToast.current
    var naming by remember { mutableStateOf<Pair<String?, String>?>(null) }
    var confirm by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    var menuFor by remember { mutableStateOf<BackupRow?>(null) }
    var moving by remember { mutableStateOf<BackupRow?>(null) }
    // dossier affiché : null = tous, "" = sans dossier
    var folder by remember { mutableStateOf<String?>(null) }
    val shown = model.backups.filter { inFolder(it.folder, folder, model.folders) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        DButton("Sauvegarder l'éditeur actuel", { naming = null to "" }, icon = Ic.Save, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(6.dp))
        Hint("Les sauvegardes sont gardées sur cet appareil (et sur tes appareils liés). Exporte-les en JSON pour les partager.")
        FolderBar(model, folder, { folder = it })
        if (shown.isEmpty()) {
            Column(Modifier.fillMaxWidth().padding(vertical = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                ThingIcon(Ic.Bookmarks, 64.dp, dc.bgSecondary, dc.interactive)
                Spacer(Modifier.height(12.dp))
                Text(tr("Aucune sauvegarde"), style = MaterialTheme.typography.titleMedium)
                Hint("Garde tes messages favoris ici pour les renvoyer plus tard.", Modifier.padding(top = 4.dp))
            }
        }
        for (b in shown) key(b.id) {
            Row(
                Modifier.fillMaxWidth().clip(Shapes.md).background(dc.bgSecondary).border(app.fluxerhooks.ui.theme.BorderWidth, dc.divider, Shapes.md)
                    .hand().clickable {
                        confirm = tr("Charger « {0} » ? L'éditeur actuel sera remplacé (annulable avec ↶).", "0" to b.name) to {
                            if (editor.loadBackup(b.id) == null) onLoaded()
                        }
                    }
                    .padding(start = 12.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ThingIcon(if (b.pinned) Ic.PushPin else Ic.File, 44.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(b.name, color = dc.header, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(tr("{0} message(s) · ", "0" to (b.messageCount)) + previewTimeLabel(b.updatedMs), color = dc.muted, fontSize = 13.sp)
                    if (b.preview.isNotBlank()) Text(b.preview, color = dc.text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconAction(Ic.More, "Options", { menuFor = b })
            }
        }
    }
    menuFor?.let { b ->
        DMenu(true, { menuFor = null }) {
            DMenuItem("Écraser avec l'éditeur actuel", Ic.Save, {
                menuFor = null; confirm = tr("Remplacer le contenu de « {0} » par l'éditeur actuel ?", "0" to b.name) to { model.saveBackup(b.name, b.id) }
            })
            MenuDivider()
            DMenuItem(if (b.pinned) "Désépingler" else "Épingler", Ic.PushPin, { menuFor = null; model.pinBackup(b.id, !b.pinned) })
            MenuDivider()
            DMenuItem("Renommer", Ic.Edit, { menuFor = null; naming = b.id to b.name })
            MenuDivider()
            DMenuItem("Déplacer vers un dossier", Ic.Folder, { menuFor = null; moving = b })
            MenuDivider()
            DMenuItem("Copier le JSON", Ic.Duplicate, {
                menuFor = null; model.exportBackup(b.id)?.let { clip.setText(androidx.compose.ui.text.AnnotatedString(it)); toast("JSON copié") }
            })
            MenuDivider()
            DMenuItem("Supprimer", Ic.Delete, { menuFor = null; confirm = tr("Supprimer définitivement « {0} » ?", "0" to b.name) to { model.deleteBackup(b.id) } }, danger = true)
        }
    }
    moving?.let { b -> MoveToFolderMenu(model, b.folder, true, { moving = null }) { f -> model.moveBackup(b.id, f) } }
    naming?.let { (id, initial) ->
        var name by remember { mutableStateOf(initial) }
        DDialog(if (id == null) "Nouvelle sauvegarde" else "Renommer", { naming = null }, confirmText = "Enregistrer", onConfirm = {
            // une nouvelle sauvegarde va dans le dossier affiché
            if (id == null) model.saveBackup(name)?.let { nid -> folder?.takeIf { it.isNotEmpty() }?.let { f -> model.moveBackup(nid, f) } }
            else model.renameBackup(id, name)
            naming = null
        }) { DField(name, { name = it }, "Nom", placeholder = "Annonce du serveur") }
    }
    confirm?.let { (text, action) ->
        ConfirmDialog("Confirmer", text, confirm = "Confirmer", danger = false, onConfirm = action, onDismiss = { confirm = null })
    }
}
