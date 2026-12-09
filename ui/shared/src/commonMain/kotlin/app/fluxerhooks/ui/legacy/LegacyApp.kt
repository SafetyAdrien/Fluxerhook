package app.fluxerhooks.ui.legacy

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.fluxerhooks.ui.CoreApi
import app.fluxerhooks.ui.ActiveField
import app.fluxerhooks.ui.EditorDialog
import app.fluxerhooks.ui.LocalDialogs
import app.fluxerhooks.ui.LocalGuild
import app.fluxerhooks.ui.LocalRichActions
import app.fluxerhooks.ui.LocalSettings
import app.fluxerhooks.ui.RemoteImage
import app.fluxerhooks.ui.RichActions
import app.fluxerhooks.ui.editor.EditorModel
import app.fluxerhooks.ui.hand
import app.fluxerhooks.ui.profile.ProfileModel
import app.fluxerhooks.ui.supportsBlur
import app.fluxerhooks.ui.tr
import app.fluxerhooks.ui.updates.UpdateModel

/** Écran de départ (accueil ; les tests de rendu en choisissent un autre). */
internal object LegacyStart {
    var page = "home"
    var tab = "editor"
    var sheet: LegacySheet? = null
}

/** Pages de l'ancienne app (feuilles plein écran au-dessus de l'accueil ou de l'éditeur). */
enum class LegacySheet { SETTINGS, BOT, JSON, DATA, ACCOUNT, CSS, HISTORY }

/**
 * L'ancienne interface (HomeScreen.tsx) : accueil, éditeur et aperçu, avec ses pages. Mêmes
 * données et même cœur Rust que l'interface actuelle.
 */
@Composable
fun LegacyApp(core: CoreApi, model: EditorModel, updates: UpdateModel) {
    val t = lt
    val scope = app.fluxerhooks.ui.rememberSafeScope()
    val profile = remember { ProfileModel(core, scope) }
    app.fluxerhooks.ui.profile.PrefetchProfileImages(profile)
    LaunchedEffect(profile.hasUser) { if (profile.hasUser) profile.loadAccount(force = false); profile.loadBot(force = false) }
    var page by remember { mutableStateOf(LegacyStart.page) }
    var tab by remember { mutableStateOf(LegacyStart.tab) }
    var sheet by remember { mutableStateOf(if (InterfaceSwitch.consume()) LegacySheet.SETTINGS else LegacyStart.sheet) }
    // page ouverte depuis le profil : à sa fermeture, retour au profil
    var backTo by remember { mutableStateOf<LegacySheet?>(null) }
    fun openSheet(s: LegacySheet?) {
        if (s == null && backTo != null && sheet != backTo) { sheet = backTo; backTo = null; return }
        if (s == null) backTo = null
        sheet = s
    }
    var dialog by remember { mutableStateOf<EditorDialog?>(null) }
    var richSheet by remember { mutableStateOf<Pair<String, ActiveField>?>(null) }
    val richActions = remember {
        object : RichActions {
            override fun openImport(field: ActiveField) { richSheet = "files" to field }
            override fun openMentions(field: ActiveField) { richSheet = "mentions" to field }
            override fun openEmojis(field: ActiveField) { richSheet = "emojis" to field }
        }
    }
    val openDialog = remember { { d: EditorDialog -> dialog = d } }
    val editorList = androidx.compose.foundation.lazy.rememberLazyListState()

    // retour Android : page → (profil) ; aperçu → éditeur → accueil
    LegacyBackHandler(sheet != null) { openSheet(null) }
    LegacyBackHandler(sheet == null && page == "editor") { if (tab == "preview") tab = "editor" else page = "home" }

    CompositionLocalProvider(
        LocalDialogs provides openDialog,
        LocalRichActions provides richActions,
        LocalGuild provides model.guild,
        app.fluxerhooks.ui.LocalBottomInset provides 0.dp,
    ) {
        Box(Modifier.fillMaxSize().background(app.fluxerhooks.ui.theme.LocalStyleRules.current.color("app") ?: Color.Transparent)) {
            AnimatedContent(
                page,
                transitionSpec = {
                    (fadeIn(tween(260, easing = FastOutSlowInEasing)) + slideInHorizontally(tween(260)) { if (targetState == "editor") 60 else 0 }) togetherWith
                        fadeOut(tween(120))
                },
                label = "page",
            ) { p ->
                if (p == "home") {
                    LegacyLanding(model, profile, updates.currentVersion, onOpenEditor = { page = "editor" }, onAction = { openSheet(it) })
                } else {
                    Column(Modifier.fillMaxSize()) {
                        LegacyTopBar(
                            model, profile, preview = tab == "preview",
                            onBack = { page = "home" }, onTitle = { openSheet(LegacySheet.DATA) },
                            onJson = { openSheet(LegacySheet.JSON) }, onAccount = { openSheet(LegacySheet.ACCOUNT) },
                        )
                        Box(Modifier.weight(1f)) {
                            if (tab == "editor") LegacyEditorList(model, profile, editorList, onBrowse = { openSheet(LegacySheet.BOT) })
                            else LegacyPreview(model, profile)
                            if (tab == "editor") HistoryPill(model, Modifier.align(Alignment.BottomStart).padding(start = 18.dp, bottom = 24.dp)) { openSheet(LegacySheet.HISTORY) }
                            PreviewFab(tab == "editor", Modifier.align(Alignment.BottomEnd).padding(end = 18.dp, bottom = 18.dp)) {
                                tab = if (tab == "editor") "preview" else "editor"
                            }
                        }
                    }
                }
            }
            sheet?.let { s ->
                LegacySheetHost(
                    s, core, model, profile,
                    onClose = { openSheet(null) },
                    onOpen = { backTo = s; sheet = it },
                    onOpenEditor = { backTo = null; sheet = null; page = "editor"; tab = "editor" },
                )
            }
            LegacyToast(model, Modifier.align(Alignment.BottomCenter))
        }
        app.fluxerhooks.ui.EditorOverlays(core, model, richSheet, { richSheet = null }, dialog) { dialog = null }
        // mises à jour de l'app : la même popup que l'interface actuelle
        Box(Modifier.fillMaxSize()) {
            app.fluxerhooks.ui.updates.UpdateBanner(updates, onOpen = { sheet = LegacySheet.SETTINGS }, modifier = Modifier.align(Alignment.TopCenter))
        }
        var settled by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { kotlinx.coroutines.delay(700); settled = true }
        if (settled) updates.whatsNew?.let { app.fluxerhooks.ui.updates.WhatsNewSheet(updates, it) { updates.whatsNew = null } }
    }
}

/* ── accueil (LandingPage.tsx) ───────────────────────────────────────────── */

@Composable
private fun LegacyLanding(
    model: EditorModel, profile: ProfileModel, version: String,
    onOpenEditor: () -> Unit, onAction: (LegacySheet) -> Unit,
) {
    val t = lt
    val user = profile.account
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        // contenu au moins aussi haut que l'écran : bannière et bouton centrés, pied de page en bas
        Column(
            Modifier.widthIn(max = 900.dp).fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = maxHeight)
                .padding(start = t.gap, end = t.gap, top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    tr("BIENVENUE") + (user?.let { ", " + it.name.ifBlank { it.username }.uppercase() } ?: ""),
                    color = t.textMuted, fontWeight = FontWeight.ExtraBold, fontSize = 12.sp, letterSpacing = 1.sp,
                    modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Box(Modifier.clip(CircleShape).hand().clickable { onAction(LegacySheet.ACCOUNT) }.padding(4.dp)) {
                    if (user != null) LegacyAvatar(user.avatarUrl, user.name.ifBlank { user.username }, 32.dp)
                    else LIcon("person-circle-outline", 30.dp, t.text)
                }
                Box(Modifier.clip(CircleShape).hand().clickable { onAction(LegacySheet.SETTINGS) }.padding(4.dp)) {
                    LIcon("settings-sharp", 24.dp, t.text)
                }
            }
            Column(Modifier.padding(vertical = t.gap + 8.dp), verticalArrangement = Arrangement.spacedBy(t.gap + 10.dp)) {
                Hero()
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        Modifier
                            .shadow(8.dp, CircleShape, ambientColor = t.accent, spotColor = t.accent)
                            .clip(CircleShape)
                            .background(t.accent)
                            .hand().clickable(onClick = onOpenEditor)
                            .padding(vertical = 15.dp, horizontal = 28.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        LIcon("message-plus-outline", 22.dp, t.onAccent, mci = true)
                        Text(tr("Créer un message"), color = t.onAccent, fontWeight = FontWeight.Black, fontSize = 17.sp)
                    }
                    val n = model.state.messages.size
                    val targets = model.activeTargets().size
                    Text(
                        tr(if (n > 1) "{0} brouillons" else "{0} brouillon", "0" to n) + " · " +
                            (if (targets > 0) tr(if (targets > 1) "{0} destinations" else "{0} destination", "0" to targets) else tr("aucune destination")),
                        color = t.textMuted, fontSize = 12.sp, textAlign = TextAlign.Center,
                    )
                }
            }
            Text(
                "FluxerHooks-$version · " + tr("non affilié à Fluxer"), color = t.textFaint, fontSize = 12.sp,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** Bannière : dégradé, taches de couleur animées sous un verre dépoli, éclair et titre. */
@Composable
private fun Hero() {
    val t = lt
    val accent = t.accent
    val loop = rememberInfiniteTransition(label = "hero")
    fun spec(ms: Int, delay: Int = 0) = infiniteRepeatable<Float>(tween(ms, delay, FastOutSlowInEasing), RepeatMode.Reverse)
    val b1 by loop.animateFloat(0f, 1f, spec(5200), label = "b1")
    val b2 by loop.animateFloat(0f, 1f, spec(6400, 400), label = "b2")
    val b3 by loop.animateFloat(0f, 1f, spec(7200, 900), label = "b3")
    val b4 by loop.animateFloat(0f, 1f, spec(4800, 200), label = "b4")
    val pulse by loop.animateFloat(0f, 1f, spec(1600), label = "pulse")
    val float by loop.animateFloat(0f, 1f, spec(2600, 300), label = "float")
    val sparkle by loop.animateFloat(0f, 1f, infiniteRepeatable(tween(1800, easing = LinearEasing), RepeatMode.Reverse), label = "sparkle")
    val shape = RoundedCornerShape(t.radius + 10.dp)
    BoxWithConstraints(Modifier.fillMaxWidth().height(340.dp).clip(shape).background(shade(accent, -0.55f))) {
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(shade(accent, -0.35f), shade(accent, -0.65f)), Offset.Zero, Offset(w, h))))
        // taches de couleur, floutées (verre dépoli)
        Canvas(Modifier.fillMaxSize().then(if (supportsBlur) Modifier.blur(36.dp) else Modifier).alpha(if (supportsBlur) 1f else 0.55f)) {
            fun blob(c: Color, size: Float, x: Float, y: Float, dx: Float, dy: Float, p: Float) {
                val r = size / 2 * (1f + 0.18f * p)
                drawCircle(c.copy(alpha = 0.75f), r, Offset(x + size / 2 + dx * p, y + size / 2 + dy * p))
            }
            blob(accent, w * 0.7f, -w * 0.2f, -h * 0.35f, w * 0.18f, h * 0.15f, b1)
            blob(Color(0xFF7E7AFF), w * 0.55f, w * 0.55f, h * 0.25f, -w * 0.2f, -h * 0.2f, b2)
            blob(Color(0xFF22B8E6), w * 0.38f, w * 0.1f, h * 0.62f, w * 0.25f, -h * 0.12f, b3)
            blob(Color(0xFFB8B6FE), w * 0.25f, w * 0.72f, -h * 0.1f, -w * 0.1f, h * 0.18f, b4)
        }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.4f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.35f))))
        Canvas(Modifier.fillMaxSize()) {
            listOf(Triple(0.08f, 0.18f, 4f), Triple(0.85f, 0.12f, 3f), Triple(0.62f, 0.5f, 5f), Triple(0.25f, 0.72f, 3f), Triple(0.92f, 0.7f, 4f), Triple(0.45f, 0.1f, 3f))
                .forEachIndexed { i, (x, y, s) ->
                    val p = ((sparkle + i * 0.27f) % 1f).let { if (it > 0.5f) 1f - it else it } * 2f
                    drawCircle(Color.White.copy(alpha = 0.1f + 0.8f * p), s.dp.toPx() / 2 * (0.6f + 0.7f * p), Offset(w * x, h * y))
                }
        }
        Column(
            Modifier.fillMaxSize().padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        ) {
            Box(Modifier.graphicsLayer { translationY = -6.dp.toPx() * float }, contentAlignment = Alignment.Center) {
                Box(
                    Modifier.size(76.dp).scale(0.92f + 0.16f * pulse).alpha(0.2f + 0.7f * pulse)
                        .clip(RoundedCornerShape(26.dp)).background(Color.White.copy(alpha = 0.18f)),
                )
                Box(Modifier.size(60.dp).clip(RoundedCornerShape(20.dp)).background(Color.White), contentAlignment = Alignment.Center) {
                    LIcon("lightning-bolt", 36.dp, accent, mci = true)
                }
            }
            Text(
                "FluxerHooks", color = Color.White, maxLines = 1, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
                style = TextStyle(
                    fontSize = 44.sp, lineHeight = 50.sp, fontWeight = FontWeight.Black, letterSpacing = (-1).sp,
                    shadow = Shadow(accent.copy(alpha = 0.9f), Offset(0f, 2f), 18f),
                ),
            )
            Text(
                tr("Compose, prévisualise et publie tes messages sur Fluxer : webhooks, bots, embeds, threads et forums."),
                color = Color.White.copy(alpha = 0.86f), fontSize = 15.sp, lineHeight = 21.sp, textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = 520.dp),
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (x in listOf("Embeds", "Threads & forums", "Automatisations")) {
                    Box(
                        Modifier.clip(CircleShape).background(Color.White.copy(alpha = 0.14f)).border(1.dp, Color.White.copy(alpha = 0.22f), CircleShape)
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    ) { Text(tr(x), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
                }
            }
        }
    }
}

/** Avatar rond ; sans image, l'initiale sur la couleur d'accent. */
@Composable
fun LegacyAvatar(url: String?, name: String?, size: androidx.compose.ui.unit.Dp) {
    val t = lt
    if (!url.isNullOrBlank()) {
        RemoteImage(url, Modifier.size(size).clip(CircleShape).background(t.surface2), androidx.compose.ui.layout.ContentScale.Crop)
    } else {
        Box(Modifier.size(size).clip(CircleShape).background(t.accent), contentAlignment = Alignment.Center) {
            Text((name ?: "?").trim().firstOrNull()?.uppercase() ?: "?", color = t.onAccent, fontWeight = FontWeight.ExtraBold, fontSize = (size.value * 0.38f).sp)
        }
    }
}

/* ── barre de l'éditeur ──────────────────────────────────────────────────── */

@Composable
private fun LegacyTopBar(
    model: EditorModel, profile: ProfileModel, preview: Boolean,
    onBack: () -> Unit, onTitle: () -> Unit, onJson: () -> Unit, onAccount: () -> Unit,
) {
    val t = lt
    val settings = LocalSettings.current
    val targets = model.activeTargets().size
    val messages = model.state.messages
    val hasEdits = messages.any { it.reference.isNotBlank() }
    var confirm by remember { mutableStateOf(false) }
    val sendAll = { if (settings?.bool("confirmBeforeSend") == true) confirm = true else model.send() }
    Column(Modifier.fillMaxWidth().background(app.fluxerhooks.ui.theme.LocalStyleRules.current.color("header") ?: t.palette.bgAlt)) {
        Row(
            Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, top = 6.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                Modifier.size(40.dp).clip(RoundedCornerShape(14.dp)).background(t.surface2).hand().clickable(onClick = onBack),
                contentAlignment = Alignment.Center,
            ) { LIcon("arrow-left", 22.dp, t.text, mci = true) }
            Column(
                Modifier.weight(1f).padding(start = 4.dp).clip(RoundedCornerShape(t.radiusSm)).hand().clickable(onClick = onTitle)
                    .padding(vertical = 2.dp, horizontal = 6.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(tr(if (preview) "Aperçu" else "Éditeur"), color = t.text, fontWeight = FontWeight.Black, fontSize = 17.sp, maxLines = 1)
                    LIcon("chevron-down", 18.dp, t.textMuted, mci = true)
                }
                Text(
                    if (targets > 0) tr(if (targets > 1) "{0} destinations prêtes" else "{0} destination prête", "0" to targets) else tr("Aucune destination"),
                    color = t.textMuted, fontSize = 11.sp, maxLines = 1,
                )
            }
            LegacyIconBtn("code-slash-outline", "JSON", onJson)
            Box(Modifier.clip(CircleShape).hand().clickable(onClick = onAccount).padding(4.dp)) {
                val user = profile.account
                if (user != null) LegacyAvatar(user.avatarUrl, user.name.ifBlank { user.username }, 26.dp)
                else LIcon("person-circle-outline", 25.dp, t.text)
            }
            Spacer(Modifier.width(6.dp))
            val busy = model.busy == "all"
            Row(
                Modifier
                    .height(40.dp)
                    .widthIn(min = 40.dp)
                    .alpha(if (targets == 0) 0.6f else 1f)
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (targets == 0) t.surface2 else t.accent)
                    .hand(targets > 0 && !busy).clickable(enabled = targets > 0 && !busy, onClick = sendAll)
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
            ) {
                val fg = if (targets > 0) t.onAccent else t.textMuted
                if (busy) CircularProgressIndicator(Modifier.size(18.dp), color = t.onAccent, strokeWidth = 2.dp)
                else LIcon(if (hasEdits) "content-save-outline" else "send", 20.dp, fg, mci = true)
                if (messages.size > 1) Text("${messages.size}", color = fg, fontWeight = FontWeight.ExtraBold, fontSize = 13.sp)
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(t.border))
    }
    if (confirm) {
        app.fluxerhooks.ui.ConfirmDialog(
            tr(if (messages.size > 1) "Envoyer {0} messages ?" else "Envoyer le message ?", "0" to messages.size), "",
            confirm = "Envoyer", danger = false, onConfirm = { model.send() }, onDismiss = { confirm = false },
        )
    }
}

/** Annuler, historique, rétablir : pastille flottante en bas à gauche. */
@Composable
private fun HistoryPill(model: EditorModel, modifier: Modifier, onHistory: () -> Unit) {
    val t = lt
    Row(
        modifier
            .shadow(8.dp, CircleShape)
            .clip(CircleShape)
            .background(t.surface)
            .border(1.dp, t.border, CircleShape)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        for ((icon, on, action) in listOf(
            Triple("undo-variant", model.canUndo, { model.undo() }),
            Triple("history", true, onHistory),
            Triple("redo-variant", model.canRedo, { model.redo() }),
        )) {
            Box(
                Modifier.size(42.dp).clip(CircleShape).alpha(if (on) 1f else 0.35f).hand(on).clickable(enabled = on) { action() },
                contentAlignment = Alignment.Center,
            ) { LIcon(icon, 22.dp, if (icon == "history") t.accent else t.text, mci = true) }
        }
    }
}

/** Bouton rond de l'aperçu (œil) ou de retour à l'éditeur (crayon). */
@Composable
private fun PreviewFab(editor: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .size(60.dp)
            .shadow(10.dp, CircleShape, ambientColor = Color(0xFF4641D9), spotColor = Color(0xFF4641D9))
            .clip(CircleShape)
            .background(Color(0xFF4641D9))
            .hand().clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { LIcon(if (editor) "eye-outline" else "pencil-outline", 28.dp, Color.White, mci = true) }
}

/** Notification en bas de l'écran, liseré coloré à gauche (ToastProvider). */
@Composable
private fun LegacyToast(model: EditorModel, modifier: Modifier) {
    val t = lt
    var shown by remember { mutableStateOf<app.fluxerhooks.ui.editor.Notice?>(null) }
    // la notification est prise puis effacée du modèle ; sa durée dépend d'un effet à part
    // (effacer `model.notice` relance l'effet qui l'a lue)
    LaunchedEffect(model.notice) {
        val n = model.notice ?: return@LaunchedEffect
        shown = n
        model.notice = null
    }
    LaunchedEffect(shown) {
        val n = shown ?: return@LaunchedEffect
        kotlinx.coroutines.delay(if (n.ok) 2600 else 5000)
        shown = null
    }
    AnimatedVisibility(
        shown != null, modifier.padding(start = 16.dp, end = 16.dp, bottom = 84.dp),
        enter = fadeIn(tween(180)) + slideInVertically(tween(180)) { it / 3 },
        exit = fadeOut(tween(200)) + slideOutVertically(tween(200)) { it / 3 },
    ) {
        val n = shown ?: return@AnimatedVisibility
        val color = if (n.ok) t.success else t.danger
        Row(
            Modifier
                .fillMaxWidth()
                .shadow(8.dp, RoundedCornerShape(t.radius))
                .clip(RoundedCornerShape(t.radius))
                .background(t.palette.bgAlt)
                .drawLeftBar(color)
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            LIcon(if (n.ok) "checkmark-circle" else "alert-circle", 20.dp, color)
            Text(tr(n.text), color = t.text, fontSize = 14.sp, modifier = Modifier.weight(1f))
        }
    }
}

internal fun Modifier.drawLeftBar(color: Color) =
    this.drawBehind { drawRect(color, size = androidx.compose.ui.geometry.Size(4.dp.toPx(), size.height)) }
