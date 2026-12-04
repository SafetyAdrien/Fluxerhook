// Paramètres : disposition de DiscoAppHooks (ui/Screens.kt › SettingsScreen, SubScreen), réglages
// de l'ancienne FluxerHooks (thème et accent, interface, aperçu, éditeur, appareils liés, instance,
// données), apparence de Fluxer.
@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package app.fluxerhooks.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.fluxerhooks.ui.*
import app.fluxerhooks.ui.theme.Dc
import app.fluxerhooks.ui.theme.Shapes
import app.fluxerhooks.ui.theme.snowInset
import app.fluxerhooks.ui.theme.themeColors
import app.fluxerhooks.ui.theme.varColor
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Écran secondaire : bouton retour, titre, actions. */
@Composable
fun SubScreen(title: String, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit = {}, content: @Composable (PaddingValues) -> Unit) {
    val dc = Dc.c
    Scaffold(
        containerColor = dc.solid(dc.bgPrimary),
        topBar = {
            Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconAction(Ic.Back, "Retour", onBack, tint = dc.header)
                Spacer(Modifier.width(6.dp))
                Text(tr(title), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                actions()
            }
        },
        content = content,
    )
}

private val themes = listOf(
    "dark" to "Sombre", "light" to "Clair", "amoled" to "Noir AMOLED", "fluxer" to "Fluxer Indigo", "midnight" to "Minuit", "system" to "Système",
)

private val accents = listOf("#4641D9", "#5865F2", "#7C3AED", "#DB2777", "#E11D48", "#EA580C", "#16A34A", "#0891B2", "#0EA5E9", "#64748B")

private fun hexColor(hex: String): Color? = hex.removePrefix("#").takeIf { it.length == 6 }?.toLongOrNull(16)?.let { Color(0xFF000000 or it) }

private fun pct(v: Double) = "${(v * 100).toInt()} %"

/**
 * [jump] : partie à montrer en arrivant (`about` depuis la popup de mise à jour), avec un compteur
 * pour pouvoir y revenir deux fois de suite.
 */
@Composable
fun SettingsScreen(core: CoreApi, jump: Pair<String, Int>? = null, onBack: () -> Unit) {
    val icons = LocalAppIcons.current?.takeIf { it.current != null }
    var iconsOpen by remember { mutableStateOf(false) }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    var highlight by remember { mutableStateOf<String?>(null) }
    // « À propos » demandé d'ailleurs (popup de mise à jour), comme DiscoAppHooks.
    LaunchedEffect(jump) {
        val target = jump?.first ?: return@LaunchedEffect
        kotlinx.coroutines.delay(120)
        val index = listState.layoutInfo.totalItemsCount - 2 // « À propos », juste avant le pied de page
        if (index >= 0) listState.animateScrollToItem(index)
        highlight = target
        kotlinx.coroutines.delay(1600)
        highlight = null
    }
    Box(Modifier.fillMaxSize()) {
    SubScreen("Paramètres", onBack) { pad ->
        LazyColumn(
            Modifier.fillMaxSize().padding(pad),
            state = listState,
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = LocalBottomInset.current + 16.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            for (key in SETTINGS_SECTIONS) {
                item(key = key) { SettingsSection(key, core, highlight = highlight == key, onOpenIcons = icons?.let { { iconsOpen = true } }) }
            }
            item(key = "footer") { app.fluxerhooks.ui.updates.AppFooter(full = true) }
        }
    }
    // Page des icônes par-dessus les paramètres (la liste garde sa position au retour).
    if (iconsOpen && icons != null) AppIconScreen(icons) { iconsOpen = false }
    }
}

/** Parties des paramètres, dans l'ordre de la page du téléphone (le bureau les range par catégories). */
val SETTINGS_SECTIONS = listOf("language", "appearance", "theme", "wallpaper", "vars", "interface", "preview", "editor", "devices", "instance", "data", "about")

/**
 * Une partie des paramètres : la même sur la page du téléphone et dans une catégorie du bureau.
 * [onOpenIcons] : ligne « Icône de l'app » sous les thèmes (téléphone ; le bureau a sa catégorie).
 */
@Composable
fun SettingsSection(key: String, core: CoreApi, highlight: Boolean = false, onOpenIcons: (() -> Unit)? = null) {
    val s = LocalSettings.current ?: return
    fun set(k: String, v: JsonElement) = s.patch(k to v)
    fun setStyle(k: String, v: JsonElement) {
        val ms = (s.json["messageStyle"] as? JsonObject).orEmpty()
        s.patch("messageStyle" to JsonObject(ms + (k to v)))
    }
    val style = (s.json["messageStyle"] as? JsonObject) ?: EmptyObj
    val desktop = LocalDesktop.current
    when (key) {
        "language" -> LanguageRow()
        // interface du téléphone : actuelle ou ancienne (le bureau garde la sienne)
        "appearance" -> if (!desktop) SettingsGroup("Apparence") { app.fluxerhooks.ui.legacy.InterfaceStyleChoice() }
        "theme" -> SettingsGroup("Thème et couleur") {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp), maxItemsInEachRow = 3) {
                    for ((id, label) in themes) {
                        ThemeCard(id, label, s.str("theme", "dark") == id, Modifier.weight(1f)) { set("theme", JsonPrimitive(id)) }
                    }
                }
                FieldLabel("Couleur d'accent")
                AccentRow(s.str("accent", "#4641D9")) { set("accent", JsonPrimitive(it)) }
            }
            // ── second en-tête : thèmes saisonniers, prioritaires pendant leur période
            MenuDivider()
            SeasonalThemes()
            // Icône de l'app (DiscoAppHooks : Apparence › Icône d'App, sous les thèmes)
            val icons = LocalAppIcons.current?.takeIf { it.current != null }
            if (icons != null && onOpenIcons != null) {
                MenuDivider()
                AppIconRow(icons, onOpenIcons)
            }
        }
        "wallpaper" -> WallpaperGroup(core)
        "vars" -> ColorVarsGroup()
        "interface" -> SettingsGroup("Interface") {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val zoom = s.num("zoom", 1.0)
                FieldLabel(tr("Zoom de l'interface · {0}", "0" to (pct(zoom))))
                DSlider(zoom.toFloat(), { v -> set("zoom", JsonPrimitive((v * 20).toInt() / 20.0)) }, 0.8f..1.4f)
                val font = s.num("fontScale", 1.0)
                FieldLabel(tr("Taille du texte · {0}", "0" to (pct(font))))
                DSlider(font.toFloat(), { v -> set("fontScale", JsonPrimitive((v * 20).toInt() / 20.0)) }, 0.85f..1.3f)
            }
            MenuDivider()
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                // bureau : éditeur et aperçu sont toujours côte à côte
                if (!desktop) {
                    DSwitch(
                        "Écran partagé", s.str("splitView", "auto") == "auto", { set("splitView", JsonPrimitive(if (it) "auto" else "off")) },
                        subtitle = "Éditeur et aperçu côte à côte sur grand écran",
                    )
                }
                DSwitch("Compteurs de caractères", s.bool("showCounters", true), { set("showCounters", JsonPrimitive(it)) })
            }
        }
        "preview" -> SettingsGroup("Aperçu des messages") {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Segmented(listOf("cozy" to "Confortable", "compact" to "Compact"), s.str("previewDisplay", "cozy"), { set("previewDisplay", JsonPrimitive(it)) })
                val size = (style["fontSize"] as? JsonPrimitive)?.content?.toDoubleOrNull() ?: 16.0
                FieldLabel(tr("Taille du texte des messages · {0} px", "0" to (size.toInt())))
                DSlider(size.toFloat(), { v -> setStyle("fontSize", JsonPrimitive(v.toInt())) }, 12f..20f)
                DSwitch("Afficher l'heure", style.bool("showTimestamps") ?: true, { setStyle("showTimestamps", JsonPrimitive(it)) })
                DSwitch("Afficher le badge BOT", style.bool("showBotTag") ?: true, { setStyle("showBotTag", JsonPrimitive(it)) })
                DSwitch("Regrouper les messages consécutifs", style.bool("groupMessages") ?: false, { setStyle("groupMessages", JsonPrimitive(it)) })
            }
        }
        "editor" -> SettingsGroup("Éditeur") {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                DSwitch("Confirmer avant d'envoyer", s.bool("confirmBeforeSend"), { set("confirmBeforeSend", JsonPrimitive(it)) })
                DSwitch("Replier les messages envoyés", s.bool("autoCollapseSent"), { set("autoCollapseSent", JsonPrimitive(it)) })
                if (!desktop) DSwitch("Vibrations", s.bool("haptics", true), { set("haptics", JsonPrimitive(it)) })
            }
        }
        "devices" -> DevicesGroup(core)
        "instance" -> InstanceGroup(core)
        "data" -> DataGroup(core)
        "about" -> {
            val updates = app.fluxerhooks.ui.updates.LocalUpdates.current
            val coreInfo = @Composable {
                MenuDivider()
                SettingsRow("FluxerHooks", icon = Ic.About, subtitle = tr("Cœur Rust {0} · appareil {1}", "0" to (core.version), "1" to (core.deviceId.take(8))))
            }
            if (updates != null) {
                app.fluxerhooks.ui.updates.AboutGroup(updates, highlight, footer = coreInfo)
            } else {
                SettingsGroup("À propos") { coreInfo() }
            }
        }
    }
}

/**
 * Second en-tête de « Thème et couleur » : les thèmes saisonniers. Pendant sa période, le thème
 * d'hiver passe avant le thème choisi (couleurs d'une nuit d'hiver et neige sur l'interface).
 */
@Composable
private fun SeasonalThemes() {
    val dc = Dc.c
    val s = LocalSettings.current ?: return
    val enabled = s.bool(app.fluxerhooks.ui.theme.SEASONAL_SETTING, true)
    val season = app.fluxerhooks.ui.theme.rememberSeason()
    val active = season == "winter" && enabled
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Thèmes saisonniers"), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = dc.headerSecondary, modifier = Modifier.weight(1f))
            if (active) app.fluxerhooks.ui.Badge(tr("Actif"), dc.positive)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            ThemeCard("winter", "Hiver", active, Modifier.width(116.dp)) { s.patch(app.fluxerhooks.ui.theme.SEASONAL_SETTING to JsonPrimitive(!enabled)) }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(tr("Hiver"), color = dc.header, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Hint(
                    if (season == "winter") "Du 1er décembre au 15 janvier : nuit d'hiver, neige sur les messages et les fenêtres, glaçons sous la liste des erreurs. Il passe avant le thème choisi."
                    else "Revient chaque année du 1er décembre au 15 janvier, avant le thème choisi.",
                )
            }
        }
        DSwitch(
            "Thèmes saisonniers automatiques", enabled, { s.patch(app.fluxerhooks.ui.theme.SEASONAL_SETTING to JsonPrimitive(it)) },
            subtitle = "Désactivé : ton thème reste le même toute l'année",
        )
    }
}

/** Carte d'un thème : ses couleurs en miniature (fond, surface, accent). */
@Composable
private fun ThemeCard(id: String, label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val dc = Dc.c
    val colors = remember(id) { themeColors(if (id == "system") "dark" else id, true, null) }
    val light = remember(id) { if (id == "system") themeColors("light", false, null) else null }
    Column(
        modifier.clip(Shapes.lg).border(if (selected) 1.5.dp else app.fluxerhooks.ui.theme.BorderWidth, if (selected) dc.brand else dc.divider, Shapes.lg)
            .hand().clickable(onClick = onClick).padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.fillMaxWidth().height(52.dp).clip(Shapes.md)) {
            Row(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f).fillMaxHeight().background(colors.bgPrimary))
                if (light != null) Box(Modifier.weight(1f).fillMaxHeight().background(light.bgPrimary))
            }
            Column(Modifier.padding(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(Modifier.size(40.dp, 8.dp).clip(CircleShape).background(colors.bgTertiary))
                Box(Modifier.size(28.dp, 8.dp).clip(CircleShape).background(colors.brand))
            }
            if (id == "winter") {
                Icon(Ic.SnowflakeFilled, null, tint = Color.White.copy(alpha = 0.9f), modifier = Modifier.align(Alignment.TopEnd).padding(5.dp).size(16.dp))
            }
            if (selected) Icon(Ic.CheckCircle, null, tint = dc.brand, modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp).size(18.dp))
        }
        Spacer(Modifier.height(6.dp))
        Text(tr(label), color = dc.header, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun AccentRow(current: String, onPick: (String) -> Unit) {
    val dc = Dc.c
    var custom by remember { mutableStateOf(false) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(
            Modifier.size(38.dp).clip(CircleShape)
                .background(Brush.linearGradient(listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta)))
                .hand().clickable { custom = true },
            contentAlignment = Alignment.Center,
        ) { Icon(Ic.Add, "Couleur personnalisée", tint = Color.White, modifier = Modifier.size(20.dp)) }
        for (c in accents) {
            val sel = c.equals(current, ignoreCase = true)
            Box(
                Modifier.size(38.dp).clip(CircleShape).background(hexColor(c) ?: dc.brand)
                    .border(if (sel) 3.dp else 0.dp, if (sel) dc.header else Color.Transparent, CircleShape)
                    .hand().clickable { onPick(c) },
            )
        }
    }
    if (custom) {
        ColorPickerDialog(
            current.removePrefix("#").toLongOrNull(16), allowNone = false,
            onDismiss = { custom = false },
            onPick = { v -> v?.let { onPick("#" + it.toString(16).padStart(6, '0').uppercase()) }; custom = false },
        )
    }
}

/* ── appareils liés ─────────────────────────────────────────────────────── */

@Composable
private fun DevicesGroup(core: CoreApi) {
    val dc = Dc.c
    val scope = rememberCoroutineScope()
    var devices by remember { mutableStateOf(runCatching { core.linkedDevices() }.getOrDefault(emptyList())) }
    var pairing by remember { mutableStateOf<String?>(null) }
    var entering by remember { mutableStateOf(false) }
    var code by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf("merge") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var confirmUnlink by remember { mutableStateOf<LinkedDeviceInfo?>(null) }
    fun refresh() { devices = runCatching { core.linkedDevices() }.getOrDefault(devices) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(3000); refresh() } }
    SettingsGroup("Appareils liés") {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Hint("Synchronise brouillons, sauvegardes, modèles et paramètres entre ton téléphone et ton ordinateur, chiffrés de bout en bout. Les tokens ne quittent jamais l'appareil.")
            for (d in devices) {
                Row(Modifier.fillMaxWidth().clip(Shapes.md).background(dc.bgTertiary).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (d.platform == "android") Ic.Phone else Ic.Desktop, null, tint = dc.interactive, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(d.name, color = dc.header, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        Text(
                            (if (d.live) "Connecté" else d.status) + (d.lastSyncMs?.let { " · " + previewTimeLabel(it) } ?: ""),
                            color = if (d.live) dc.positive else dc.muted, fontSize = 12.sp,
                        )
                    }
                    IconAction(Ic.Delete, "Délier", { confirmUnlink = d }, tint = dc.danger, size = 36.dp)
                }
            }
            ErrorBox(error)
            pairing?.let { c ->
                Column(Modifier.fillMaxWidth().clip(Shapes.md).background(dc.bgTertiary).padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(tr("Code à saisir sur l'autre appareil"), color = dc.muted, fontSize = 13.sp)
                    Text(c, color = dc.header, fontSize = 30.sp, fontWeight = FontWeight.Bold, letterSpacing = 4.sp)
                    DButton("Annuler", { core.stopPairing(); pairing = null }, kind = BtnKind.SECONDARY, small = true)
                }
            }
            if (entering) {
                DField(code, { code = it.uppercase().take(12); error = null }, "Code affiché sur l'autre appareil", placeholder = "ABCD-1234")
                Segmented(listOf("merge" to "Fusionner", "mine" to "Garder les miennes", "theirs" to "Prendre les siennes"), mode, { mode = it })
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DButton("Lier", {
                        busy = true; error = null
                        scope.launch {
                            try {
                                core.pairWithCode(code.trim(), mode); entering = false; code = ""; refresh()
                            } catch (e: CoreException) {
                                error = app.fluxerhooks.ui.editor.describe(e)
                            } finally { busy = false }
                        }
                    }, icon = Ic.Link, loading = busy, enabled = code.length >= 4, small = true)
                    DButton("Annuler", { entering = false }, kind = BtnKind.SECONDARY, small = true)
                }
            } else if (pairing == null) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DButton("Afficher un code", {
                        error = null
                        scope.launch {
                            try { pairing = core.startPairing().first } catch (e: CoreException) { error = app.fluxerhooks.ui.editor.describe(e) }
                        }
                    }, icon = Ic.Desktop, kind = BtnKind.SECONDARY, small = true)
                    DButton("Saisir un code", { entering = true }, icon = Ic.Phone, kind = BtnKind.SECONDARY, small = true)
                }
                if (devices.isNotEmpty()) {
                    DButton("Synchroniser maintenant", { scope.launch { runCatching { core.syncNow() }; refresh() } }, icon = Ic.Redo, kind = BtnKind.GHOST, small = true)
                }
            }
        }
    }
    confirmUnlink?.let { d ->
        ConfirmDialog("Délier « ${d.name} » ?", "Les deux appareils ne se synchroniseront plus. Leurs données restent en place.", confirm = "Délier",
            onConfirm = { runCatching { core.unlink(d.peerId) }; refresh() }, onDismiss = { confirmUnlink = null })
    }
}

/* ── instance ───────────────────────────────────────────────────────────── */

@Composable
private fun InstanceGroup(core: CoreApi) {
    val s = LocalSettings.current ?: return
    val scope = rememberCoroutineScope()
    var url by remember { mutableStateOf(s.str("instance", "https://fluxer.app")) }
    var result by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var testing by remember { mutableStateOf(false) }
    SettingsGroup("Instance Fluxer") {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            DField(url, { url = it.trim(); result = null }, "Adresse de l'instance", placeholder = "https://fluxer.app", keyboardType = KeyboardType.Uri)
            Hint("Pour une instance auto-hébergée. Propre à cet appareil : jamais synchronisée.")
            DButton("Tester et enregistrer", {
                testing = true
                val before = s.str("instance", "https://fluxer.app")
                s.patch("instance" to JsonPrimitive(url))
                scope.launch {
                    result = try {
                        val e = core.endpoints(); true to tr("API {0}", "0" to (e.api))
                    } catch (e: CoreException) {
                        s.patch("instance" to JsonPrimitive(before)); false to app.fluxerhooks.ui.editor.describe(e)
                    } finally { testing = false }
                }
            }, icon = Ic.Link, loading = testing, kind = BtnKind.SECONDARY, small = true)
            result?.let { (ok, text) -> Hint(text, color = if (ok) Dc.c.positive else Dc.c.danger) }
        }
    }
}

/* ── données ────────────────────────────────────────────────────────────── */

@Composable
private fun DataGroup(core: CoreApi) {
    @Suppress("DEPRECATION")
    val clip = androidx.compose.ui.platform.LocalClipboardManager.current
    val toast = LocalToast.current
    var exporting by remember { mutableStateOf(false) }
    var importing by remember { mutableStateOf(false) }
    SettingsGroup("Données") {
        SettingsRow("Exporter une sauvegarde complète", icon = Ic.Export, subtitle = "Brouillon, sauvegardes, modèles, automatisations, paramètres", onClick = { exporting = true })
        MenuDivider()
        SettingsRow("Restaurer une sauvegarde complète", icon = Ic.Import, subtitle = "De cette app ou de l'ancienne FluxerHooks", onClick = { importing = true })
    }
    if (exporting) {
        var password by remember { mutableStateOf("") }
        DDialog("Exporter", { exporting = false }, confirmText = "Copier", onConfirm = {
            runCatching { core.exportFullBackup(password.ifBlank { null }) }
                .onSuccess { clip.setText(androidx.compose.ui.text.AnnotatedString(it)); toast("Sauvegarde copiée") }
                .onFailure { toast(it.message ?: tr("Erreur")) }
            exporting = false
        }) {
            DField(password, { password = it }, "Mot de passe (facultatif)", secret = true)
            Hint("Avec un mot de passe, tes comptes et le token du bot sont ajoutés, chiffrés. Sans mot de passe, ils ne sont pas inclus.")
        }
    }
    if (importing) {
        var text by remember { mutableStateOf("") }
        var password by remember { mutableStateOf("") }
        var error by remember { mutableStateOf<String?>(null) }
        DDialog("Restaurer", { importing = false }, confirmText = "Restaurer", confirmEnabled = text.isNotBlank(), onConfirm = {
            try {
                val (items, accounts) = core.importFullBackup(text, password.ifBlank { null })
                toast(tr("{0} élément(s) restauré(s)", "0" to (items)) + if (accounts > 0) tr(", {0} compte(s)", "0" to (accounts)) else "")
                importing = false
            } catch (e: CoreException) {
                error = app.fluxerhooks.ui.editor.describe(e)
            }
        }) {
            ErrorBox(error)
            DField(text, { text = it; error = null }, "Sauvegarde (JSON)", singleLine = false, minLines = 4, monospace = true, trailing = { app.fluxerhooks.ui.editor.PasteButton { text = it } })
            DField(password, { password = it; error = null }, "Mot de passe (si chiffrée)", secret = true)
            Hint("Les données présentes sont remplacées par celles de la sauvegarde.")
        }
    }
}

private fun JsonObject?.orEmpty(): JsonObject = this ?: EmptyObj

/* ── fond d'écran ───────────────────────────────────────────────────────── */

@Composable
private fun WallpaperGroup(core: CoreApi) {
    val dc = Dc.c
    val s = LocalSettings.current ?: return
    val toast = LocalToast.current
    val wp = (s.json["wallpaper"] as? JsonObject) ?: EmptyObj
    fun setWp(vararg values: Pair<String, JsonElement>) = s.patch("wallpaper" to JsonObject(wp + values.toMap()))
    fun num(k: String, d: Double) = (wp[k] as? JsonPrimitive)?.content?.toDoubleOrNull() ?: d
    val uri = wp.str("uri")?.takeIf { it.isNotBlank() }
    val pick = rememberFilePicker { files ->
        files.firstOrNull()?.let { f ->
            runCatching { core.importWallpaper(f.path) }.onSuccess { setWp("uri" to JsonPrimitive(it)) }.onFailure { toast(it.message ?: tr("Image illisible")) }
        }
    }
    SettingsGroup("Fond d'écran") {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (uri != null) {
                coil3.compose.AsyncImage(
                    if (uri.startsWith("/")) "file://$uri" else uri, null, contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    modifier = Modifier.fillMaxWidth().height(120.dp).clip(Shapes.lg),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DButton(if (uri != null) "Changer" else "Choisir une image", { pick("image/*") }, icon = Ic.Image, kind = BtnKind.SECONDARY, small = true)
                if (uri != null) DButton("Retirer", { setWp("uri" to kotlinx.serialization.json.JsonNull) }, icon = Ic.Delete, kind = BtnKind.GHOST, small = true)
            }
            if (uri != null) {
                FieldLabel(tr("Assombrissement · {0}", "0" to (pct(num("dim", 0.35)))))
                DSlider(num("dim", 0.35).toFloat(), { v -> setWp("dim" to JsonPrimitive((v * 20).toInt() / 20.0)) }, 0f..0.9f)
                if (supportsBlur) {
                    FieldLabel(tr("Flou · {0}", "0" to (num("blur", 0.0).toInt())))
                    DSlider(num("blur", 0.0).toFloat(), { v -> setWp("blur" to JsonPrimitive(v.toInt())) }, 0f..20f)
                }
                FieldLabel(tr("Opacité des conteneurs · {0}", "0" to (pct(num("surfaceOpacity", 0.85)))))
                DSlider(num("surfaceOpacity", 0.85).toFloat(), { v -> setWp("surfaceOpacity" to JsonPrimitive((v * 20).toInt() / 20.0)) }, 0.55f..1f)
                Segmented(listOf("black" to "Voile noir", "accent" to "Voile coloré"), wp.str("tint") ?: "black", { setWp("tint" to JsonPrimitive(it)) })
            } else {
                Hint("Une image derrière toute l'interface, avec flou, assombrissement et conteneurs translucides.")
            }
        }
    }
}

/* ── couleurs de l'interface (variables de l'ancienne app) ──────────────── */

@Composable
private fun ColorVarsGroup() {
    val dc = Dc.c
    val s = LocalSettings.current ?: return
    val vars = (s.json["themeVars"] as? JsonObject) ?: EmptyObj
    var editing by remember { mutableStateOf<String?>(null) }
    val enabled = s.bool("customCssEnabled", true)
    SettingsGroup("Couleurs de l'interface") {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            DSwitch("Appliquer mes couleurs", enabled, { s.patch("customCssEnabled" to JsonPrimitive(it)) }, subtitle = "Remplacent celles du thème, partie par partie")
        }
        for ((name, label) in app.fluxerhooks.ui.theme.THEME_VARS) {
            MenuDivider()
            val custom = vars.str(name)?.let { app.fluxerhooks.ui.theme.cssColor(it) }
            val shown = custom ?: dc.varColor(name)
            SettingsRow(label, subtitle = if (custom != null) vars.str(name) else "Couleur du thème", onClick = { editing = name }, trailing = {
                if (custom != null) IconAction(Ic.Close, "Rétablir", { s.patch("themeVars" to JsonObject(vars - name)) }, size = 32.dp)
                Box(Modifier.size(28.dp).clip(Shapes.sm).background(shown).border(app.fluxerhooks.ui.theme.BorderWidth, dc.divider, Shapes.sm))
            })
        }
        if (vars.isNotEmpty()) {
            MenuDivider()
            SettingsRow("Rétablir toutes les couleurs", icon = Ic.Reset, danger = true, onClick = { s.patch("themeVars" to JsonObject(emptyMap())) })
        }
    }
    editing?.let { name ->
        val start = vars.str(name)?.let { app.fluxerhooks.ui.theme.cssColor(it) } ?: dc.varColor(name)
        val argb = (start.alpha * 255).toLong() shl 24 or ((start.red * 255).toLong() shl 16) or ((start.green * 255).toLong() shl 8) or (start.blue * 255).toLong()
        ColorPickerDialog(
            argb, withAlpha = true, onDismiss = { editing = null },
            onPick = { v ->
                if (v != null) {
                    val rgb = (v and 0xFFFFFF).toString(16).padStart(6, '0').uppercase()
                    val a = ((v ushr 24) and 0xFF).toString(16).padStart(2, '0').uppercase()
                    s.patch("themeVars" to JsonObject(vars + (name to JsonPrimitive("#$rgb" + if (a == "FF") "" else a))))
                }
                editing = null
            },
        )
    }
}

/* ── langue ─────────────────────────────────────────────────────────────── */

@Composable
private fun LanguageRow() {
    val dc = Dc.c
    val s = LocalSettings.current ?: return
    var open by remember { mutableStateOf(false) }
    val setting = s.str("language", "en")
    val (native, flag) = LANGUAGES.firstOrNull { it.first == I18n.lang }?.second ?: ("English" to "🇬🇧")
    Row(
        Modifier.fillMaxWidth().clip(Shapes.md).background(dc.bgSecondary).border(app.fluxerhooks.ui.theme.BorderWidth, dc.divider, Shapes.md).hand().clickable { open = true }.padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(40.dp).clip(Shapes.md).background(dc.brand.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
            Icon(Ic.Language, null, tint = dc.brand, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(tr("Langue"), color = dc.header, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Text((if (setting == "system") tr("Langue du système") + " · " else "") + "$flag $native", color = dc.muted, fontSize = 12.sp, maxLines = 1)
        }
        Icon(Ic.ChevronRight, null, tint = dc.interactive)
    }
    DMenu(open, { open = false }) {
        DMenuItem("Langue du système", Ic.Phone, { open = false; s.patch("language" to JsonPrimitive("system")) })
        for ((code, info) in LANGUAGES) {
            MenuDivider()
            DMenuItem("${info.second}  ${info.first}" + if (code == setting) "  ✓" else "", null, { open = false; s.patch("language" to JsonPrimitive(code)) })
        }
    }
}
