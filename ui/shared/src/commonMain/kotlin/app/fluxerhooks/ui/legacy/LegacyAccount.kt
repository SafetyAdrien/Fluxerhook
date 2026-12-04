package app.fluxerhooks.ui.legacy

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.fluxerhooks.ui.BtnKind
import app.fluxerhooks.ui.ConfirmDialog
import app.fluxerhooks.ui.DField
import app.fluxerhooks.ui.DMenu
import app.fluxerhooks.ui.DMenuItem
import app.fluxerhooks.ui.Ic
import app.fluxerhooks.ui.MenuDivider
import app.fluxerhooks.ui.RemoteImage
import app.fluxerhooks.ui.editor.EditorModel
import app.fluxerhooks.ui.hand
import app.fluxerhooks.ui.profile.ProfileModel
import app.fluxerhooks.ui.profile.SavedAccountRow
import app.fluxerhooks.ui.tr

/* « Mon profil Fluxer » de l'ancienne app (AccountSheet.tsx, ProfilePanel.tsx). */

/** Bouton carré de la barre (HeaderButton) : fond, bord, icône Material Community. */
@Composable
private fun HeaderButton(icon: String, description: String, active: Boolean = false, onClick: () -> Unit) {
    val t = lt
    val shape = RoundedCornerShape(14.dp)
    Box(
        Modifier.size(40.dp).clip(shape).background(if (active) t.accentSoft else t.surface2).border(1.dp, if (active) t.accent else t.border, shape)
            .hand().clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { LIcon(icon, 21.dp, if (active) t.accent else t.text, mci = true) }
}

@Composable
internal fun LegacyAccountPage(profile: ProfileModel, editor: EditorModel, onClose: () -> Unit, onOpen: (LegacySheet) -> Unit, onOpenEditor: () -> Unit) {
    val t = lt
    var adding by remember { mutableStateOf(false) }
    var reauth by remember { mutableStateOf<SavedAccountRow?>(null) }
    var panel by remember { mutableStateOf(false) }
    var switcher by remember { mutableStateOf(false) }
    var confirmOut by remember { mutableStateOf(false) }
    val showProfile = profile.hasUser && !adding
    LaunchedEffect(profile.hasUser) { if (profile.hasUser && profile.accountGuilds == null) profile.loadAccount() }
    Box(Modifier.fillMaxSize()) {
        LegacyPageFrame(
            when {
                reauth != null -> "Reconnecter le compte"
                adding -> "Ajouter un compte"
                profile.hasUser -> ""
                else -> "Compte Fluxer"
            },
            onClose = { if (adding) { adding = false; reauth = null } else onClose() },
            headerRight = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (showProfile) {
                        Box {
                            Row(
                                Modifier.clip(CircleShape).background(t.surface2).border(1.dp, t.border, CircleShape).hand().clickable { switcher = true }
                                    .padding(start = 4.dp, end = 10.dp, top = 4.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                LegacyAvatar(profile.account?.avatarUrl, profile.account?.name, 30.dp)
                                LIcon("account-switch-outline", 21.dp, t.text, mci = true)
                            }
                            DMenu(switcher, { switcher = false }) {
                                for (a in profile.accounts) {
                                    val active = a.id == profile.account?.id
                                    DMenuItem(a.name + if (active) tr(" (actif)") else "", if (active) Ic.CheckCircle else Ic.Account, {
                                        switcher = false
                                        if (!active) profile.switchAccount(a.id) { r -> reauth = r; adding = true }
                                    })
                                    MenuDivider()
                                }
                                DMenuItem("Ajouter un compte", Ic.Add, { switcher = false; reauth = null; adding = true })
                            }
                        }
                        HeaderButton("dock-right", tr("Sauvegardes et guides"), active = panel) { panel = true }
                    }
                    if (!adding) HeaderButton("cog", tr("Paramètres")) { onOpen(LegacySheet.SETTINGS) }
                }
            },
        ) {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp, 16.dp, 16.dp, 24.dp),
                verticalArrangement = Arrangement.spacedBy(t.gap),
            ) {
                if (!showProfile) {
                    item(key = "login") {
                        LoginBox(profile, reauth, onDone = { adding = false; reauth = null }, onCancel = if (adding && profile.hasUser) ({ adding = false; reauth = null }) else null)
                    }
                    return@LazyColumn
                }
                val a = profile.account
                item(key = "card") { ProfileCard(profile) }
                if (!a?.bio.isNullOrBlank()) {
                    item(key = "about") {
                        LegacyBox("À propos de moi", icon = "document-text-outline", open = true) {
                            app.fluxerhooks.ui.Markdown(
                                a!!.bio!!, place = app.fluxerhooks.ui.MdPlace.STANDARD,
                                style = androidx.compose.ui.text.TextStyle(fontSize = 15.sp, lineHeight = 21.sp, color = t.text),
                            )
                        }
                    }
                }
                item(key = "servers") {
                    var open by remember { mutableStateOf(false) }
                    val guilds = profile.accountGuilds.orEmpty()
                    LegacyBox("Serveurs", icon = "server-outline", badge = guilds.size.toString(), open = open, onToggle = { open = !open }) {
                        if (profile.accountGuilds == null) Text(tr("Chargement…"), color = t.textMuted, fontSize = 13.sp)
                        for (g in guilds) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                app.fluxerhooks.ui.profile.GuildIcon(g.name, g.iconUrl)
                                Text(g.name, color = t.text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                if (g.owner) LIcon("crown-outline", 18.dp, t.warning, mci = true)
                            }
                        }
                    }
                }
                item(key = "info") {
                    var open by remember { mutableStateOf(false) }
                    val clip = LocalClipboardManager.current
                    LegacyBox("Informations", icon = "information-circle-outline", open = open, onToggle = { open = !open }) {
                        a?.let { p ->
                            InfoRow("finger-print-outline", "Identifiant", p.id) { clip.setText(AnnotatedString(p.id)) }
                            InfoRow("at-outline", "Nom d'utilisateur", p.username) { clip.setText(AnnotatedString(p.username)) }
                            p.pronouns?.takeIf { it.isNotBlank() }?.let { InfoRow("chatbubble-ellipses-outline", "Pronoms", it, null) }
                            InfoRow("diamond-outline", "Abonnement", tr(if (p.premium) "Plutonium" else "Gratuit"), null)
                        }
                    }
                }
                item(key = "actions") {
                    val uri = LocalUriHandler.current
                    Row(horizontalArrangement = Arrangement.spacedBy(t.gap)) {
                        LegacyButton("Ouvrir Fluxer", { profile.webapp?.let { runCatching { uri.openUri(it) } } }, Modifier.weight(1f), iconName = "open-outline")
                        LegacyButton("Se déconnecter", { confirmOut = true }, Modifier.weight(1f), kind = BtnKind.DANGER, iconName = "log-out-outline")
                    }
                }
            }
        }
        // panneau latéral : sauvegardes (ProfilePanel)
        AnimatedVisibility(panel, enter = fadeIn(), exit = fadeOut()) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)).clickable(remember { MutableInteractionSource() }, null) { panel = false })
        }
        AnimatedVisibility(
            panel, Modifier.align(Alignment.CenterEnd),
            enter = slideInHorizontally { it }, exit = slideOutHorizontally { it },
        ) {
            BackupsPanel(profile, editor, onClose = { panel = false }, onOpenData = { panel = false; onOpen(LegacySheet.DATA) }, onLoaded = onOpenEditor)
        }
    }
    if (confirmOut) {
        ConfirmDialog("Se déconnecter ?", "Le token de session est effacé de ce téléphone.", confirm = "Se déconnecter", onConfirm = { profile.signOut() }, onDismiss = { confirmOut = false })
    }
}

/** Carte du profil : bannière, avatar, badges, nom et identifiant. */
@Composable
private fun ProfileCard(profile: ProfileModel) {
    val t = lt
    val a = profile.account
    val shape = RoundedCornerShape(t.radius)
    Column(Modifier.fillMaxWidth().clip(shape).background(t.surface).border(Dp1, t.border, shape)) {
        Box(Modifier.fillMaxWidth().height(126.dp)) {
            Box(Modifier.fillMaxSize().background(a?.accentColor?.let { Color(0xFF000000 or it) } ?: shade(t.accent, -0.3f)))
            if (!a?.bannerUrl.isNullOrBlank()) RemoteImage(a!!.bannerUrl, Modifier.fillMaxSize(), ContentScale.Crop)
        }
        Box(Modifier.fillMaxWidth()) {
            Box(Modifier.padding(start = 18.dp).offset(y = (-40).dp).size(78.dp).clip(CircleShape).background(t.surface).padding(4.dp)) {
                LegacyAvatar(a?.avatarUrl, a?.name, 70.dp)
            }
            Row(Modifier.align(Alignment.TopEnd).padding(top = 10.dp, end = 14.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (a?.premium == true) {
                    Box(Modifier.size(34.dp).clip(CircleShape).background(t.surface2), contentAlignment = Alignment.Center) {
                        LIcon("crown", 18.dp, Color(0xFF8B5CF6), mci = true)
                    }
                }
            }
        }
        Column(Modifier.padding(start = 18.dp, end = 18.dp, bottom = 18.dp).offset(y = (-24).dp)) {
            Text(a?.name ?: tr("Compte connecté"), color = t.text, fontWeight = FontWeight.Black, fontSize = 26.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("@" + (a?.username ?: ""), color = t.textMuted, fontSize = 15.sp, maxLines = 1)
                a?.pronouns?.takeIf { it.isNotBlank() }?.let {
                    Box(Modifier.clip(RoundedCornerShape(t.radiusSm)).background(t.surface2).padding(horizontal = 8.dp, vertical = 2.dp)) {
                        Text(it, color = t.textMuted, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

private val Dp1 = 1.dp

/** Ligne d'information : icône, libellé en capitales, valeur, bouton copier. */
@Composable
private fun InfoRow(icon: String, label: String, value: String, onCopy: (() -> Unit)?) {
    val t = lt
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(34.dp).clip(RoundedCornerShape(t.radiusSm)).background(t.accentSoft), contentAlignment = Alignment.Center) {
            LIcon(icon, 17.dp, t.accent)
        }
        Column(Modifier.weight(1f)) {
            Text(tr(label).uppercase(), color = t.textMuted, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.6.sp)
            Text(value, color = t.text, fontSize = 14.sp)
        }
        if (onCopy != null) LegacyFieldButton("mci:content-copy", tr("Copier : {0}", "0" to tr(label)), onCopy)
    }
}

/** Connexion à Fluxer, dans une boîte (LoginForm). */
@Composable
private fun LoginBox(profile: ProfileModel, reauth: SavedAccountRow?, onDone: () -> Unit, onCancel: (() -> Unit)?) {
    val t = lt
    var login by remember { mutableStateOf(reauth?.username.orEmpty()) }
    var password by remember { mutableStateOf("") }
    var ticket by remember { mutableStateOf<String?>(null) }
    var code by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    LegacyBox(
        when { reauth != null -> tr("Reconnecter {0}", "0" to reauth.name); onCancel != null -> tr("Ajouter un compte"); else -> tr("Se connecter à Fluxer") },
        icon = if (reauth != null) "refresh-circle-outline" else "log-in-outline",
    ) {
        if (reauth != null) Text(tr("La session de ce compte a expiré. Connecte-toi de nouveau : tu basculeras dessus automatiquement."), color = t.text, fontSize = 13.sp, lineHeight = 19.sp)
        Text(
            tr("Ton compte donne accès à tes serveurs, salons, threads et tags de forum, et à ton profil complet. Le token de session est stocké chiffré sur ce téléphone et n’est envoyé qu’à Fluxer."),
            color = t.textMuted, fontSize = 13.sp, lineHeight = 19.sp,
        )
        if (ticket != null) {
            Text(tr("Double authentification"), color = t.text, fontWeight = FontWeight.Bold)
            DField(code, { code = it.filter(Char::isDigit).take(8); error = null }, "Code de ton application d’authentification (ou code de secours)", keyboardType = KeyboardType.Number, monospace = true)
        } else {
            DField(login, { login = it; error = null }, "E-mail ou identifiant", keyboardType = KeyboardType.Email)
            DField(password, { password = it; error = null }, "Mot de passe", secret = true)
        }
        error?.let { e ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(t.radiusSm)).background(t.surface2).drawLeftBar(t.danger).padding(10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LIcon("alert-circle", 18.dp, t.danger)
                Text(e, color = t.text, fontSize = 13.sp, modifier = Modifier.weight(1f))
            }
        }
        LegacyButton(
            if (ticket != null) "Valider le code" else "Se connecter",
            {
                error = null
                val tk = ticket
                if (tk != null) profile.loginMfa(tk, code, { error = it }) { onDone() }
                else profile.login(login, password, { error = it }, { ticket = it }) { onDone() }
            },
            Modifier.fillMaxWidth(), kind = BtnKind.BRAND, iconName = "log-in-outline", loading = profile.busy,
            enabled = if (ticket != null) code.length >= 6 else login.isNotBlank() && password.isNotEmpty(),
        )
        if (ticket != null) LegacyButton("Annuler", { ticket = null; code = "" }, Modifier.fillMaxWidth(), kind = BtnKind.GHOST)
        if (ticket == null && onCancel != null) LegacyButton("Revenir au compte actuel", onCancel, Modifier.fillMaxWidth(), kind = BtnKind.GHOST, iconName = "arrow-back")
    }
}

/** Panneau latéral « Sauvegardes » : enregistrer le brouillon, retrouver et charger une sauvegarde. */
@Composable
private fun BackupsPanel(profile: ProfileModel, editor: EditorModel, onClose: () -> Unit, onOpenData: () -> Unit, onLoaded: () -> Unit) {
    val t = lt
    var name by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    var tab by remember { mutableStateOf("backups") }
    Column(
        Modifier.fillMaxHeight().fillMaxWidth(0.9f).background(t.palette.bg).border(Dp1, t.border).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f)) {
                LegacySegmented(listOf("backups" to "Sauvegardes", "guides" to "Guides"), tab, { tab = it }, icons = listOf("mci:archive-arrow-down-outline", "book-outline"))
            }
            LegacyIconBtn("close", tr("Fermer"), onClose, color = t.text, size = 22.dp)
        }
        if (tab == "guides") {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                app.fluxerhooks.ui.editor.GuidesContent(editor, onUsed = onLoaded)
            }
            return@Column
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f)) {
                DField(name, { name = it }, null, placeholder = "Nom de la sauvegarde", leading = { LIcon("content-save-outline", 20.dp, t.textFaint, mci = true) })
            }
            LegacyButton("Enregistrer", {
                profile.saveBackup(name.ifBlank { editor.messageLabel(0) }); name = ""
                editor.notice = app.fluxerhooks.ui.editor.Notice(true, tr("Sauvegarde enregistrée."))
            }, kind = BtnKind.BRAND, iconName = "mci:content-save")
        }
        DField(query, { query = it }, null, placeholder = "Rechercher…", leading = { LIcon("search", 18.dp, t.textFaint) })
        val list = profile.backups.filter { query.isBlank() || it.name.contains(query, ignoreCase = true) }
        LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(list, key = { it.id }) { b ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(t.radius)).background(t.surface).border(Dp1, t.border, RoundedCornerShape(t.radius))
                        .hand().clickable { if (editor.loadBackup(b.id) == null) onLoaded() }.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(Modifier.size(40.dp).clip(RoundedCornerShape(t.radiusSm)).background(t.surface2), contentAlignment = Alignment.Center) {
                        LIcon("archive-arrow-down-outline", 20.dp, t.textMuted, mci = true)
                    }
                    Column(Modifier.weight(1f)) {
                        Text(b.name, color = t.text, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            tr("Sauvegarde") + " · " + tr(if (b.messageCount > 1) "{0} messages" else "{0} message", "0" to b.messageCount),
                            color = t.textMuted, fontSize = 12.sp, maxLines = 1,
                        )
                    }
                    LIcon("open-outline", 18.dp, t.textMuted)
                }
            }
        }
        LegacyButton("Tout gérer dans Données", onOpenData, Modifier.fillMaxWidth(), iconName = "albums-outline")
        Spacer(Modifier.width(1.dp))
    }
}
