@file:OptIn(ExperimentalMaterial3Api::class)

package app.fluxerhooks.ui

import app.fluxerhooks.ui.tr
import app.fluxerhooks.ui.theme.sheetSnow

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.input.key.onPreviewKeyEvent
import app.fluxerhooks.ui.theme.withVars
import app.fluxerhooks.ui.theme.withWallpaper
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.fluxerhooks.ui.legacy.dcolors
import app.fluxerhooks.ui.theme.styleRules
import app.fluxerhooks.ui.theme.withRules
import androidx.compose.ui.unit.sp
import app.fluxerhooks.ui.editor.EditorModel
import app.fluxerhooks.ui.editor.EditorPane
import app.fluxerhooks.ui.preview.PreviewPane
import app.fluxerhooks.ui.theme.Dc
import app.fluxerhooks.ui.theme.chat
import app.fluxerhooks.ui.theme.FluxerTheme
import app.fluxerhooks.ui.theme.fluxerDark
import app.fluxerhooks.ui.theme.themeBackground
import kotlinx.coroutines.launch

/*
 * Racine de l'app : disposition de DiscoAppHooks (ui/App.kt) — en-tête à grand titre et actions
 * rondes, barre d'onglets flottante, bulle d'aperçu déplaçable — dans l'apparence de Fluxer.
 */

private enum class Tab(val label: String, val icon: ImageVector, val selectedIcon: ImageVector) {
    EDITOR("Éditeur", Ic.Editor, Ic.EditorSelected),
    YOU("Vous", Ic.You, Ic.YouSelected),
}

/** Fond d'écran : image, flou, assombrissement (noir ou couleur d'accent). */
@Composable
private fun Wallpaper(uri: String, w: kotlinx.serialization.json.JsonObject, dc: app.fluxerhooks.ui.theme.DColors) {
    fun num(k: String, d: Float) = (w[k] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toFloatOrNull() ?: d
    val blur = num("blur", 0f).coerceIn(0f, 20f)
    val dim = num("dim", 0.35f).coerceIn(0f, 0.9f)
    val tint = if (w.str("tint") == "accent") dc.brand else androidx.compose.ui.graphics.Color.Black
    coil3.compose.AsyncImage(
        if (uri.startsWith("/")) "file://$uri" else uri, null,
        contentScale = androidx.compose.ui.layout.ContentScale.Crop,
        modifier = Modifier.fillMaxSize().then(if (blur > 0f && supportsBlur) Modifier.blur(blur.dp) else Modifier),
    )
    Box(Modifier.fillMaxSize().background(tint.copy(alpha = dim)))
}

/** Hauteur occupée par la barre d'onglets flottante (les listes en tiennent compte). */
val LocalBottomInset = staticCompositionLocalOf { 0.dp }

/**
 * [host] : ce que fournit la plateforme (installation des mises à jour, liens) ; les aperçus et
 * les tests s'en passent.
 */
@Composable
fun FluxerHooksApp(core: CoreApi, host: AppHost = NoHost) {
    // curseurs de souris de bureau (Modifier.hand) : seulement dans l'app de bureau
    DesktopPlatform.active = host.desktopLayout
    val scope = app.fluxerhooks.ui.rememberSafeScope()
    val model = remember { EditorModel(core, scope) }
    // erreur inattendue d'une tâche : un message, pas une fermeture de l'app
    remember(model) {
        UnexpectedErrors.report = { e -> model.notice = app.fluxerhooks.ui.editor.Notice(false, tr("Erreur inattendue : {0}", "0" to (e.message ?: e::class.simpleName ?: "?"))) }
    }
    val settings = remember { SettingsModel(core) }
    val updates = remember { app.fluxerhooks.ui.updates.UpdateModel(core, host, scope) { model.notice = app.fluxerhooks.ui.editor.Notice(true, it) } }
    // Icône de l'app : modèle du processus, pour qu'un changement en cours survive à l'écran.
    val icons = remember(host) {
        if (host.currentAppIcon() != null) app.fluxerhooks.ui.settings.AppIconModel.shared(host)
        else app.fluxerhooks.ui.settings.AppIconModel(host, scope)
    }
    // Valeurs des CompositionLocal gardées : une nouvelle lambda à chaque passage redessinerait toute l'app.
    val toast = remember(model) { { text: String -> model.notice = app.fluxerhooks.ui.editor.Notice(true, text) } }
    // Vérification des mises à jour tant que l'app est à l'écran (DiscoAppHooks : onForeground).
    LaunchedEffect(updates) { updates.run() }
    // Langue de l'interface (comme l'ancienne app : l'anglais tant qu'aucune langue n'est choisie).
    val language = settings.str("language", "en")
    remember(language) { I18n.setLanguage(language); language }
    val systemDark = androidx.compose.foundation.isSystemInDarkTheme()
    val wallpaper = settings.json["wallpaper"] as? kotlinx.serialization.json.JsonObject
    val wallpaperUri = wallpaper?.str("uri")?.takeIf { it.isNotBlank() }
    // Thème saisonnier (hiver : 1er décembre – 15 janvier) : passe avant le thème choisi.
    val season = app.fluxerhooks.ui.theme.rememberSeason()
    // Ancienne interface (Paramètres › Apparence) : téléphone seulement ; ses palettes, sans thème saisonnier.
    val legacy = !host.desktopLayout && settings.str(app.fluxerhooks.ui.legacy.UI_STYLE_SETTING, "new") == "legacy"
    val winter = !legacy && season == "winter" && settings.bool(app.fluxerhooks.ui.theme.SEASONAL_SETTING, true)
    val legacyTokens = if (!legacy) null else remember(settings.json, systemDark) {
        app.fluxerhooks.ui.legacy.legacyTokens(
            settings.str("theme", "dark"), systemDark, settings.str("accent", "#4641D9"), settings.num("radius", 12.0),
            settings.str("density", "comfortable"),
            vars = (settings.json["themeVars"] as? kotlinx.serialization.json.JsonObject)?.takeIf { settings.bool("customCssEnabled", true) },
            wallpaperOpacity = wallpaperUri?.let { (wallpaper["surfaceOpacity"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toFloatOrNull()?.coerceIn(0.55f, 1f) ?: 0.85f },
        )
    }
    val colors = if (legacyTokens != null) remember(legacyTokens) {
        legacyTokens.dcolors(if (legacyTokens.dark) app.fluxerhooks.ui.theme.fluxerDark() else app.fluxerhooks.ui.theme.fluxerLight())
    } else remember(settings.json, systemDark, winter) {
        var c = app.fluxerhooks.ui.theme.themeColors(if (winter) "winter" else settings.str("theme", "dark"), systemDark, settings.str("accent", "#4641D9"))
        // « Couleurs et styles » : variables de couleur personnalisées (ancienne app : themeVars).
        if (settings.bool("customCssEnabled", true)) {
            val vars = (settings.json["themeVars"] as? kotlinx.serialization.json.JsonObject)
                ?.mapNotNull { (k, v) -> (v as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it.isString }?.let { k to it.content } }?.toMap().orEmpty()
            c = c.withVars(vars)
        }
        // « Couleurs et styles » : fond de l'application et des fenêtres
        c = c.withRules(styleRules(settings.json))
        if (wallpaperUri != null) {
            val opacity = (wallpaper["surfaceOpacity"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toFloatOrNull() ?: 0.85f
            c = c.withWallpaper(opacity.coerceIn(0.55f, 1f))
        }
        c
    }
    // Zoom de l'interface et taille du texte (Paramètres › Interface).
    val density = androidx.compose.ui.platform.LocalDensity.current
    val zoom = settings.num("zoom", 1.0).toFloat().coerceIn(0.8f, 1.4f)
    val fontScale = settings.num("fontScale", 1.0).toFloat().coerceIn(0.85f, 1.3f)
    // bureau : densité de bureau (16 sp ≈ 14 px) sous le zoom choisi
    val base = if (host.desktopLayout) DESKTOP_SCALE else 1f
    val scaled = androidx.compose.ui.unit.Density(density.density * zoom * base, density.fontScale * fontScale)
    CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides scaled) {
    FluxerTheme(colors, fontFamily = if (legacy) androidx.compose.ui.text.font.FontFamily.Default else null) {
        val dc = Dc.c
        CompositionLocalProvider(
            app.fluxerhooks.ui.legacy.LocalLegacy provides legacyTokens,
            app.fluxerhooks.ui.theme.LocalStyleRules provides remember(settings.json) { app.fluxerhooks.ui.theme.styleRules(settings.json) },
            LocalSettings provides settings,
            LocalToast provides toast,
            app.fluxerhooks.ui.updates.LocalUpdates provides updates,
            app.fluxerhooks.ui.theme.LocalSnow provides winter,
            app.fluxerhooks.ui.settings.LocalAppIcons provides icons,
            LocalDesktop provides host.desktopLayout,
        ) {
            Box(Modifier.fillMaxSize().background(dc.solid(dc.bgPrimary))) {
                if (wallpaperUri != null && wallpaper != null) Wallpaper(wallpaperUri, wallpaper, dc)
                Box(
                    Modifier.fillMaxSize().themeBackground(dc).systemBarsPadding().imePadding()
                        // le premier toucher / la première touche déverrouille le focus des champs (DiscoAppHooks)
                        .pointerInput(Unit) {
                            awaitPointerEventScope {
                                while (true) {
                                    awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                                    UserInput.started = true
                                }
                            }
                        }
                        .onPreviewKeyEvent { UserInput.started = true; false },
                ) {
                    if (host.desktopLayout) app.fluxerhooks.ui.desktop.DesktopShell(core, model, updates)
                    else if (legacy) app.fluxerhooks.ui.legacy.LegacyApp(core, model, updates)
                    else MainScreen(core, model, updates)
                }
            }
        }
    }
    }
}

@Composable
private fun MainScreen(core: CoreApi, model: EditorModel, updates: app.fluxerhooks.ui.updates.UpdateModel) {
    val dc = Dc.c
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(model.notice) {
        model.notice?.let { snackbar.currentSnackbarData?.dismiss(); snackbar.showSnackbar(it.text); model.notice = null }
    }
    var section by remember { mutableStateOf(Tab.EDITOR) }
    var previewOpen by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var confirmReset by remember { mutableStateOf(false) }
    var dialog by remember { mutableStateOf<EditorDialog?>(null) }
    val openDialog = remember { { d: EditorDialog -> dialog = d } }
    val scope = app.fluxerhooks.ui.rememberSafeScope()
    val profile = remember { app.fluxerhooks.ui.profile.ProfileModel(core, scope) }
    // compte et bot actualisés dès le lancement : l'onglet « Vous » est prêt avant qu'on l'ouvre
    LaunchedEffect(profile) { profile.loadAccount(force = false); profile.loadBot(force = false) }
    app.fluxerhooks.ui.profile.PrefetchProfileImages(profile)
    // ouverts d'emblée quand on arrive d'un changement d'interface (Paramètres › Apparence)
    var settingsOpen by remember { mutableStateOf(app.fluxerhooks.ui.legacy.InterfaceSwitch.consume()) }
    // « À propos » demandé d'ailleurs (popup de mise à jour) : cible et compteur (même cible deux fois).
    var settingsJump by remember { mutableStateOf<Pair<String, Int>?>(null) }
    val goToAbout = { settingsOpen = true; settingsJump = "about" to ((settingsJump?.second ?: 0) + 1) }
    /** Feuille des outils d'écriture ouverte (« mentions », « emojis », « files ») et son champ. */
    var richSheet by remember { mutableStateOf<Pair<String, ActiveField>?>(null) }
    val toast = LocalToast.current
    val richActions = remember {
        object : RichActions {
            override fun openImport(field: ActiveField) { richSheet = "files" to field }
            override fun openMentions(field: ActiveField) { richSheet = "mentions" to field }
            override fun openEmojis(field: ActiveField) { richSheet = "emojis" to field }
        }
    }
    val bottomInset = 84.dp

    Box(Modifier.fillMaxSize()) {
        Scaffold(
            containerColor = dc.bgPrimary,
            snackbarHost = {
                SnackbarHost(snackbar, Modifier.padding(bottom = bottomInset)) {
                    Snackbar(it, containerColor = dc.bgFloating, contentColor = dc.header, shape = app.fluxerhooks.ui.theme.Shapes.md)
                }
            },
            topBar = {
                if (section == Tab.EDITOR) Header(model, onMenu = { menu = true }, onSend = { dialog = EditorDialog.Send })
            },
        ) { pad ->
            CompositionLocalProvider(
                LocalBottomInset provides bottomInset,
                LocalDialogs provides openDialog,
                LocalRichActions provides richActions,
                LocalGuild provides model.guild,
            ) {
                Box(Modifier.fillMaxSize().padding(top = pad.calculateTopPadding())) {
                    when (section) {
                        Tab.YOU -> app.fluxerhooks.ui.profile.ProfileScreen(profile, model, onOpenSettings = { settingsOpen = true }, onBackupLoaded = { section = Tab.EDITOR })
                        Tab.EDITOR -> {
                            EditorPane(model, profile = profile)
                            Box(Modifier.fillMaxSize().padding(bottom = bottomInset)) {
                                PreviewBubble(onOpen = { previewOpen = true })
                            }
                        }
                    }
                }
            }
        }
        FloatingTabBar(section, model.errorCount, Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp)) { section = it }
    }

    // retour d'Android : ferme les paramètres
    app.fluxerhooks.ui.legacy.LegacyBackHandler(settingsOpen) { settingsOpen = false; settingsJump = null }
    if (settingsOpen) {
        Box(Modifier.fillMaxSize()) {
            app.fluxerhooks.ui.settings.SettingsScreen(core, jump = settingsJump) { settingsOpen = false; settingsJump = null }
        }
    }
    // Compte à rebours du changement d'icône, au-dessus de tout : il continue quand on quitte la
    // page des icônes ou les paramètres (seul « Annuler » l'arrête).
    app.fluxerhooks.ui.settings.LocalAppIcons.current?.let { icons ->
        CompositionLocalProvider(LocalBottomInset provides if (settingsOpen) 0.dp else bottomInset) {
            Box(Modifier.fillMaxSize()) { app.fluxerhooks.ui.settings.AppIconCountdown(icons, Modifier.align(Alignment.BottomCenter)) }
        }
    }
    // Popup « Mise à jour disponible », au-dessus de tout (écran des paramètres compris).
    Box(Modifier.fillMaxSize()) {
        app.fluxerhooks.ui.updates.UpdateBanner(updates, onOpen = goToAbout, modifier = Modifier.align(Alignment.TopCenter))
    }
    // Une feuille affichée dès la première image ne s'anime pas (sa fenêtre n'est pas encore
    // mesurée) : les notes de version attendent que l'écran soit posé.
    var settled by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(700); settled = true }
    if (settled) updates.whatsNew?.let { app.fluxerhooks.ui.updates.WhatsNewSheet(updates, it) { updates.whatsNew = null } }
    if (previewOpen) CompositionLocalProvider(LocalGuild provides model.guild) { PreviewSheet(model, profile) { previewOpen = false } }
    EditorOverlays(core, model, richSheet, { richSheet = null }, dialog) { dialog = null }
    DMenu(menu, { menu = false }) {
        DMenuItem("Modèles", Ic.Templates, { menu = false; dialog = EditorDialog.Templates })
        MenuDivider()
        DMenuItem("Historique", Ic.Restore, { menu = false; dialog = EditorDialog.History })
        MenuDivider()
        DMenuItem("Guides", Ic.About, { menu = false; dialog = EditorDialog.Guides })
        MenuDivider()
        DMenuItem("Importer", Ic.Import, { menu = false; dialog = EditorDialog.Import() })
        DMenuItem("Exporter", Ic.Export, { menu = false; dialog = EditorDialog.Export })
        MenuDivider()
        DMenuItem("Tout replier", Ic.Expand, { menu = false; closeAllBoxes() })
        MenuDivider()
        DMenuItem("Réinitialiser l'éditeur", Ic.Reset, { menu = false; confirmReset = true }, danger = true)
    }
    if (confirmReset) {
        ConfirmDialog(
            "Réinitialiser l'éditeur ?", "Tous les messages seront remplacés par un message vide. Annulable avec ↶.",
            confirm = "Réinitialiser", onConfirm = { model.reset() }, onDismiss = { confirmReset = false },
        )
    }
}

/** Outils d'écriture (mentions, émojis, fichiers) et fenêtres de l'éditeur, communs au téléphone et au bureau. */
@Composable
internal fun EditorOverlays(
    core: CoreApi, model: EditorModel,
    richSheet: Pair<String, ActiveField>?, closeRich: () -> Unit,
    dialog: EditorDialog?, closeDialog: () -> Unit,
) {
    richSheet?.let { (kind, field) ->
        when (kind) {
            "mentions" -> app.fluxerhooks.ui.editor.MentionSheet(model, field, closeRich)
            "emojis" -> app.fluxerhooks.ui.editor.EmojiSheet(model, field, closeRich)
            else -> app.fluxerhooks.ui.editor.FilesSheet(model, field, closeRich)
        }
    }
    when (val d = dialog) {
        null -> {}
        is EditorDialog.ElementJson -> app.fluxerhooks.ui.editor.ElementJsonDialog(model, d.path, d.title, closeDialog)
        is EditorDialog.Import -> app.fluxerhooks.ui.editor.ImportDialog(model, d.initial, closeDialog)
        EditorDialog.Export -> app.fluxerhooks.ui.editor.ExportDialog(model, closeDialog)
        is EditorDialog.Rename -> app.fluxerhooks.ui.editor.RenameMessageDialog(model, d.index, closeDialog)
        is EditorDialog.Restore -> app.fluxerhooks.ui.editor.RestoreDialog(model, d.index, closeDialog)
        EditorDialog.Send -> app.fluxerhooks.ui.editor.SendSheet(model, closeDialog)
        EditorDialog.Templates -> app.fluxerhooks.ui.editor.TemplatesSheet(model, core, closeDialog)
        EditorDialog.History -> app.fluxerhooks.ui.editor.HistorySheet(model, closeDialog)
        EditorDialog.Guides -> app.fluxerhooks.ui.editor.GuidesSheet(model, closeDialog)
        EditorDialog.AddMessage -> app.fluxerhooks.ui.editor.AddMessageDialog(model, closeDialog)
    }
}

/** En-tête : grand titre en gras, actions rondes à droite. */
@Composable
private fun Header(model: EditorModel, onMenu: () -> Unit, onSend: () -> Unit) {
    val dc = Dc.c
    Row(
        Modifier.fillMaxWidth().background(dc.bgPrimary).heightIn(min = 60.dp).padding(start = 16.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(tr("Éditeur"), style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        IconAction(Ic.Undo, "Annuler", { model.undo() }, enabled = model.canUndo)
        IconAction(Ic.Redo, "Rétablir", { model.redo() }, enabled = model.canRedo)
        IconAction(Ic.More, "Plus", onMenu, background = dc.bgSecondary)
        Spacer(Modifier.width(8.dp))
        if (model.busy != null) {
            Box(Modifier.size(40.dp).clip(CircleShape).background(dc.brand), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(18.dp), color = dc.brandText, strokeWidth = 2.dp)
            }
        } else {
            IconAction(Ic.Send, "Envoyer", onSend, tint = dc.brandText, background = dc.brand)
        }
    }
}

/**
 * Barre d'onglets flottante : une pilule détachée au-dessus du contenu ; l'onglet choisi
 * s'élargit en capsule de couleur avec son libellé.
 */
@Composable
private fun FloatingTabBar(current: Tab, errors: Int, modifier: Modifier, onSelect: (Tab) -> Unit) {
    val dc = Dc.c
    val shape = RoundedCornerShape(30.dp)
    Row(
        modifier
            .shadow(18.dp, shape, ambientColor = Color.Black, spotColor = Color.Black)
            .clip(shape)
            .background(dc.bgFloating.copy(alpha = 0.96f))
            .border(app.fluxerhooks.ui.theme.BorderWidth, dc.divider, shape)
            .padding(6.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (tab in Tab.entries) {
            val selected = tab == current
            val bg by animateColorAsState(if (selected) dc.brand else Color.Transparent, label = "tabBg")
            val fg = if (selected) dc.brandText else dc.interactive
            Box {
                Row(
                    Modifier
                        .clip(CircleShape)
                        .background(bg)
                        .hand().clickable { onSelect(tab) }
                        .animateContentSize(spring(dampingRatio = 0.8f, stiffness = 600f))
                        .heightIn(min = 48.dp)
                        .padding(horizontal = if (selected) 18.dp else 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(if (selected) tab.selectedIcon else tab.icon, tr(tab.label), tint = fg, modifier = Modifier.size(24.dp))
                    if (selected) {
                        Spacer(Modifier.width(10.dp))
                        Text(tr(tab.label), color = fg, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                }
                if (tab == Tab.EDITOR && errors > 0) {
                    Box(
                        Modifier.align(Alignment.TopEnd).offset(x = 4.dp, y = (-4).dp)
                            .size(if (errors > 9) 22.dp else 18.dp).clip(CircleShape).background(dc.danger),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(if (errors > 99) "99" else "$errors", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 11.sp, lineHeight = 11.sp)
                    }
                }
            }
        }
    }
}

/**
 * Bouton d'aperçu flottant : il se déplace au doigt ; lâché contre un bord, il s'y range en ne
 * laissant qu'une languette pour le ramener.
 */
@Composable
private fun PreviewBubble(onOpen: () -> Unit) {
    val dc = Dc.c
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = with(density) { maxWidth.toPx() }
        val h = with(density) { maxHeight.toPx() }
        val size = with(density) { 56.dp.toPx() }
        val margin = with(density) { 14.dp.toPx() }
        val tab = with(density) { 26.dp.toPx() }
        var side by rememberSaveable { mutableIntStateOf(1) }
        var docked by rememberSaveable { mutableStateOf(false) }
        var yFrac by rememberSaveable { mutableFloatStateOf(1f) }
        val x = remember { Animatable(if (side > 0) w - size - margin else margin) }
        val y = remember { Animatable(yFrac * (h - size)) }
        val scope = rememberCoroutineScope()
        LaunchedEffect(w, h) { x.snapTo(if (side > 0) w - size - margin else margin); y.snapTo(yFrac * (h - size)) }
        val springSpec = spring<Float>(dampingRatio = 0.75f, stiffness = 500f)

        AnimatedVisibility(
            !docked,
            enter = fadeIn() + scaleIn(initialScale = 0.6f),
            exit = fadeOut() + scaleOut(targetScale = 0.6f),
            modifier = Modifier.offset { IntOffset(x.value.toInt(), y.value.toInt()) },
        ) {
            Box(
                Modifier
                    .size(56.dp)
                    .shadow(10.dp, CircleShape)
                    .clip(CircleShape)
                    .background(dc.brand)
                    .pointerInput(w, h) {
                        detectDragGestures(
                            onDragEnd = {
                                yFrac = (y.value / (h - size)).coerceIn(0f, 1f)
                                val left = x.value < (w - size) / 2
                                side = if (left) -1 else 1
                                val tuck = x.value < -size * 0.25f || x.value > w - size * 0.75f
                                scope.launch {
                                    if (tuck) {
                                        x.animateTo(if (left) -size else w, springSpec); docked = true
                                    } else {
                                        x.animateTo(if (left) margin else w - size - margin, springSpec)
                                    }
                                }
                            },
                        ) { change, drag ->
                            change.consume()
                            scope.launch {
                                x.snapTo((x.value + drag.x).coerceIn(-size, w))
                                y.snapTo((y.value + drag.y).coerceIn(0f, h - size))
                            }
                        }
                    }
                    .hand().clickable(onClick = onOpen),
                contentAlignment = Alignment.Center,
            ) { Icon(Ic.Preview, tr("Aperçu"), tint = dc.brandText, modifier = Modifier.size(26.dp)) }
        }
        AnimatedVisibility(
            docked,
            enter = slideInHorizontally { if (side > 0) it else -it },
            exit = slideOutHorizontally { if (side > 0) it else -it },
            modifier = Modifier.offset { IntOffset((if (side > 0) w - tab else 0f).toInt(), y.value.toInt()) },
        ) {
            val shape = if (side > 0) RoundedCornerShape(topStart = 14.dp, bottomStart = 14.dp) else RoundedCornerShape(topEnd = 14.dp, bottomEnd = 14.dp)
            Box(
                Modifier.size(26.dp, 56.dp).shadow(6.dp, shape).clip(shape).background(dc.brand)
                    .hand().clickable {
                        docked = false
                        scope.launch { x.animateTo(if (side > 0) w - size - margin else margin, springSpec) }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(if (side > 0) Ic.ChevronLeft else Ic.ChevronRight, "Afficher le bouton d'aperçu", tint = dc.brandText)
            }
        }
    }
}

/**
 * Profil affiché par l'aperçu quand le message n'en donne pas : celui de la première destination
 * active (webhook : son nom, son avatar ou l'avatar par défaut de Fluxer ; bot : toujours son propre
 * profil, Fluxer ignore alors le nom et l'avatar du message).
 */
@Composable
internal fun previewProfile(model: EditorModel, profile: app.fluxerhooks.ui.profile.ProfileModel): app.fluxerhooks.ui.preview.PreviewProfile {
    val first = model.activeTargets().firstOrNull() ?: model.webhookTargets.firstOrNull()?.value
    return when {
        first == null -> app.fluxerhooks.ui.preview.PreviewProfile("Webhook", null)
        first.url.trim().startsWith("bot:") -> app.fluxerhooks.ui.preview.PreviewProfile(
            profile.bot?.name ?: tr("Bot Fluxer"), profile.bot?.avatarUrl, defaultAvatarIndex(profile.bot?.id), fixed = true,
        )
        else -> app.fluxerhooks.ui.preview.PreviewProfile(
            app.fluxerhooks.ui.editor.targetName(first),
            app.fluxerhooks.ui.editor.webhookAvatarUrl(app.fluxerhooks.ui.editor.infoOf(first), LocalMediaHost.current),
            defaultAvatarIndex(app.fluxerhooks.ui.editor.webhookId(first)),
        )
    }
}

/** L'aperçu, sur toute la hauteur, ouvert depuis la bulle. */
@Composable
private fun PreviewSheet(model: EditorModel, profile: app.fluxerhooks.ui.profile.ProfileModel, onDismiss: () -> Unit) {
    val dc = Dc.c
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        // fond de la liste des messages de Fluxer (--background-secondary-lighter)
        containerColor = dc.solid(dc.chat),
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        modifier = Modifier.sheetSnow(sheetState),
        dragHandle = {
            Box(Modifier.padding(top = 10.dp, bottom = 4.dp).size(36.dp, 4.dp).clip(CircleShape).background(dc.interactive.copy(alpha = 0.4f)))
        },
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.94f)) {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Ic.Channel, null, tint = dc.muted, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(6.dp))
                Column(Modifier.weight(1f)) {
                    Text(tr("aperçu"), style = MaterialTheme.typography.titleLarge, maxLines = 1)
                    val n = model.state.messages.size
                    Text(tr(if (n > 1) "{0} messages" else "{0} message", "0" to n), color = dc.muted, fontSize = 13.sp, maxLines = 1)
                }
                IconAction(Ic.Close, "Fermer l'aperçu", onDismiss)
            }
            HorizontalDivider(color = dc.divider)
            app.fluxerhooks.ui.theme.PreviewStyle {
            PreviewPane(
                model.messagesJson, Modifier.weight(1f),
                profile = previewProfile(model, profile),
                // même règle que l'envoi : destination forum, ou inconnue (le titre crée alors un post)
                isForum = model.forumDestination != null || !model.destinationKnown,
                forumTags = model.forumDestination?.tags.orEmpty(),
            )
            }
        }
    }
}

/** Onglet « Vous » (provisoire, jusqu'au portage de Profile.kt) : bot et informations. */
@Composable
private fun ProfileScreen(core: CoreApi) {
    val scope = rememberCoroutineScope()
    var token by remember { mutableStateOf("") }
    var saved by remember { mutableStateOf(core.hasBotToken()) }
    var botStatus by remember { mutableStateOf<String?>(null) }
    var instance by remember { mutableStateOf<String?>(null) }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp).padding(bottom = LocalBottomInset.current),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Text(tr("Vous"), style = MaterialTheme.typography.headlineSmall)
        SettingsGroup("Bot Fluxer") {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Hint(if (saved) "Token enregistré (chiffré sur l'appareil)." else "Aucun token enregistré.")
                DField(token, { token = it }, "Token du bot", secret = true, placeholder = "Colle le token de ton bot")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DButton("Enregistrer", { core.setBotToken(token.ifBlank { null }); token = ""; saved = core.hasBotToken() }, small = true)
                    DButton("Mettre en ligne", {
                        scope.launch {
                            botStatus = try {
                                core.startBot(); "Démarrage demandé."
                            } catch (e: CoreException) {
                                app.fluxerhooks.ui.editor.describe(e)
                            }
                        }
                    }, kind = BtnKind.SUCCESS, small = true, enabled = saved)
                    DButton("Arrêter", { scope.launch { runCatching { core.stopBot() }; botStatus = "Arrêté." } }, kind = BtnKind.SECONDARY, small = true)
                }
                botStatus?.let { Hint(it) }
            }
        }
        SettingsGroup("À propos") {
            SettingsRow("FluxerHooks", icon = Ic.About, subtitle = tr("Cœur Rust {0} · appareil {1}", "0" to (core.version), "1" to (core.deviceId.take(8))))
            SettingsRow("Tester l'instance", icon = Ic.Link, subtitle = instance, onClick = {
                instance = "…"
                scope.launch {
                    instance = runCatching { core.endpoints() }.fold({ tr("API {0} · {1}", "0" to (it.api), "1" to (it.gateway)) }, { tr("Erreur : {0}", "0" to (it.message)) })
                }
            })
        }
    }
}
