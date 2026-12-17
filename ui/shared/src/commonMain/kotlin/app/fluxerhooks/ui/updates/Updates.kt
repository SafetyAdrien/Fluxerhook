// Mises à jour : popup, carte « À propos » et journal des modifications, repris de DiscoAppHooks
// (ui/Updates.kt) dans l'apparence de Fluxer.
package app.fluxerhooks.ui.updates

import app.fluxerhooks.ui.hand

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.fluxerhooks.ui.BtnKind
import app.fluxerhooks.ui.ChangeKind
import app.fluxerhooks.ui.ChangelogEntry
import app.fluxerhooks.ui.DButton
import app.fluxerhooks.ui.DSwitch
import app.fluxerhooks.ui.Hint
import app.fluxerhooks.ui.Ic
import app.fluxerhooks.ui.IconAction
import app.fluxerhooks.ui.Markdown
import app.fluxerhooks.ui.MdPlace
import app.fluxerhooks.ui.MenuDivider
import app.fluxerhooks.ui.SettingsGroup
import app.fluxerhooks.ui.SettingsRow
import app.fluxerhooks.ui.ThingIcon
import app.fluxerhooks.ui.UpdateAsset
import app.fluxerhooks.ui.humanSize
import app.fluxerhooks.ui.theme.BorderWidth
import app.fluxerhooks.ui.theme.Dc
import app.fluxerhooks.ui.theme.Shapes
import app.fluxerhooks.ui.theme.hsl
import app.fluxerhooks.ui.theme.snowCap
import app.fluxerhooks.ui.tr

/**
 * Les notices flottantes (popup et carte de mise à jour) gardent un fond sombre dans tous les
 * thèmes, légèrement teinté de la couleur de marque : le texte blanc reste bien contrasté (une
 * carte gris clair paraissait délavée dans les thèmes clairs).
 */
@Composable
fun noticeColor(): Color {
    val dc = Dc.c
    val base = if (dc.dark) lerp(dc.solid(dc.bgSecondaryAlt), Color.Black, 0.45f) else hsl(258f, 10f, 12.44f)
    return lerp(base, dc.brand, 0.10f)
}

/** Texte sur [noticeColor]. */
val NoticeText = Color.White

/**
 * Petite popup arrondie qui glisse du haut quand une mise à jour est disponible. Un toucher ouvre
 * Paramètres › À propos ; glisser vers le haut ou ✕ la ferme.
 */
@Composable
fun UpdateBanner(updates: UpdateModel, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val dc = Dc.c
    val banner = updates.banner
    // garde le dernier contenu pendant l'animation de sortie
    var shown by remember { mutableStateOf(banner) }
    if (banner != null) shown = banner
    // « Mise à jour disponible » reste affichée jusqu'à ce qu'on la touche ou la ferme : elle n'est
    // annoncée qu'une fois par version, et peut arriver derrière une feuille.
    AnimatedVisibility(
        visible = banner != null,
        modifier = modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        enter = slideInVertically(spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow)) { -it * 2 } +
            fadeIn(tween(220)) + scaleIn(spring(dampingRatio = 0.7f), initialScale = 0.92f),
        exit = slideOutVertically(tween(260, easing = FastOutLinearInEasing)) { -it * 2 } + fadeOut(tween(200)),
    ) {
        val b = shown as? UpdateModel.Banner.Available ?: return@AnimatedVisibility
        val title = tr("Mise à jour disponible · {0}", "0" to b.info.version)
        val sub = b.info.title.ifBlank { tr("Touche pour voir les nouveautés") }
        // légère pulsation de l'icône
        val pulse by rememberInfiniteTransition(label = "pulse").animateFloat(
            1f, 1.12f, infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "s",
        )
        var drag by remember { mutableFloatStateOf(0f) }
        Row(
            Modifier
                .widthIn(max = 520.dp)
                .fillMaxWidth()
                .graphicsLayer { translationY = drag.coerceAtMost(0f) }
                .pointerInput(Unit) {
                    detectVerticalDragGestures(
                        onDragEnd = { if (drag < -40f) updates.dismissBanner(); drag = 0f },
                    ) { _, dy -> drag += dy }
                }
                .snowCap(Shapes.lg, key = "update-banner")
                .shadow(16.dp, Shapes.lg)
                .clip(Shapes.lg)
                .background(noticeColor())
                .border(BorderWidth, Color.White.copy(alpha = 0.10f), Shapes.lg)
                .hand().clickable { updates.banner = null; onOpen() }
                .padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(38.dp).graphicsLayer { scaleX = pulse; scaleY = pulse }.clip(Shapes.md).background(dc.brand),
                contentAlignment = Alignment.Center,
            ) { Icon(Ic.Update, null, tint = Color.White, modifier = Modifier.size(22.dp)) }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, color = NoticeText, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(sub, color = NoticeText.copy(alpha = 0.78f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconAction(Ic.Close, "Fermer", { updates.dismissBanner() }, tint = NoticeText.copy(alpha = 0.85f), size = 36.dp)
        }
    }
}

private data class KindInfo(val label: String, val icon: ImageVector, val color: Color)

@Composable
private fun kindInfo(k: ChangeKind): KindInfo {
    val dc = Dc.c
    return when (k) {
        ChangeKind.FEATURE -> KindInfo("Nouveau", Ic.KindFeature, dc.brandLightOrBrand())
        ChangeKind.VISUAL -> KindInfo("Design", Ic.KindVisual, dc.md.important)
        ChangeKind.CHANGE -> KindInfo("Modifié", Ic.KindChange, dc.md.warning)
        ChangeKind.FIX -> KindInfo("Corrigé", Ic.KindFix, dc.positive)
        ChangeKind.TECHNICAL -> KindInfo("Technique", Ic.KindTechnical, dc.muted)
    }
}

private fun app.fluxerhooks.ui.theme.DColors.brandLightOrBrand(): Color = if (dark) hsl(app.fluxerhooks.ui.theme.hueOf(brand).first, 90f, 72f) else brand

/**
 * Groupe « À propos » : nom de l'app, mise à jour juste en dessous, journal complet. [highlight] :
 * ouvert depuis la popup de mise à jour (le groupe s'entoure un instant de la couleur de marque).
 */
@Composable
fun AboutGroup(updates: UpdateModel, highlight: Boolean, footer: @Composable () -> Unit = {}) {
    val dc = Dc.c
    val glow by animateFloatAsState(if (highlight) 1f else 0f, tween(600), label = "glow")
    Column(Modifier.fillMaxWidth().border((2 * glow).dp, dc.brand.copy(alpha = glow), Shapes.lg)) {
        SettingsGroup("À propos") {
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                ThingIcon(Ic.App, 48.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text("FluxerHooks", color = dc.header, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Text(tr("Version {0}", "0" to updates.currentVersion), color = dc.muted, fontSize = 13.sp)
                }
            }
            // ── la mise à jour, juste sous le nom de l'app
            UpdateCard(updates)
            MenuDivider()
            SettingsRow(
                "Nouveautés de cette version", Ic.NewReleases,
                subtitle = tr("Notes de version de la {0}", "0" to updates.currentVersion), onClick = { updates.showWhatsNew() },
            )
            MenuDivider()
            ChangelogList(updates.changelog)
            footer()
        }
    }
}

@Composable
private fun UpdateCard(updates: UpdateModel) {
    val dc = Dc.c
    val info = updates.update
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        AnimatedContent(info != null, label = "upd") { available ->
            if (available && info != null) {
                Column(
                    Modifier.fillMaxWidth().clip(Shapes.lg).background(noticeColor()).padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val fg = NoticeText
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Ic.Update, null, tint = dc.brandLightOrBrand())
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text(tr("Version {0} disponible", "0" to info.version), color = fg, fontWeight = FontWeight.Bold)
                            val meta = listOfNotNull(
                                info.title.takeIf { it.isNotBlank() }, info.date.takeIf { it.isNotBlank() },
                                info.assetSize.takeIf { it > 0 }?.let(::humanSize),
                            )
                            if (meta.isNotEmpty()) Text(meta.joinToString(" · "), color = fg.copy(alpha = 0.7f), fontSize = 13.sp)
                        }
                    }
                    if (info.notes.isNotBlank()) {
                        Markdown(info.notes, place = MdPlace.STANDARD, style = TextStyle(fontSize = 14.sp, lineHeight = 19.sp), color = fg.copy(alpha = 0.9f))
                    }
                    val progress = updates.downloadProgress
                    val asset = updates.host.updateAsset
                    when {
                        progress != null -> {
                            if (progress < 0f) {
                                LinearProgressIndicator(Modifier.fillMaxWidth().clip(CircleShape), color = dc.brand, trackColor = NoticeText.copy(alpha = 0.15f))
                            } else {
                                val animated by animateFloatAsState(progress, label = "dl")
                                LinearProgressIndicator({ animated }, Modifier.fillMaxWidth().height(6.dp).clip(CircleShape), color = dc.brand, trackColor = NoticeText.copy(alpha = 0.15f))
                            }
                            Text(
                                if (progress < 0f) tr("Téléchargement…") else tr("Téléchargement… {0} %", "0" to (progress * 100).toInt()),
                                color = fg.copy(alpha = 0.7f), fontSize = 13.sp,
                            )
                        }
                        updates.downloaded != null -> DButton(
                            if (asset == UpdateAsset.APP_IMAGE || asset == UpdateAsset.APP_IMAGE_DEV) "Redémarrer pour mettre à jour" else "Installer",
                            { updates.installUpdate() },
                            icon = if (asset == UpdateAsset.APP_IMAGE || asset == UpdateAsset.APP_IMAGE_DEV) Ic.Relaunch else Ic.Install,
                            loading = updates.installing, modifier = Modifier.fillMaxWidth(),
                        )
                        info.assetUrl != null -> DButton("Télécharger et installer", { updates.downloadUpdate() }, icon = Ic.Download, modifier = Modifier.fillMaxWidth())
                        info.pageUrl != null -> DButton("Ouvrir la page de la version", { updates.openUrl(info.pageUrl) }, icon = Ic.OpenPage, modifier = Modifier.fillMaxWidth())
                    }
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Ic.Verified, null, tint = dc.positive, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(updates.updateMessage ?: tr("Aucune mise à jour connue."), color = dc.text, fontSize = 14.sp, modifier = Modifier.weight(1f))
                }
            }
        }
        if (updates.updateSource.isNotBlank()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                DButton(
                    "Rechercher une mise à jour", { updates.checkForUpdates(manual = true) },
                    kind = BtnKind.SECONDARY, small = true, icon = Ic.Refresh, loading = updates.updateChecking,
                )
            }
            DSwitch(
                "Vérifier automatiquement", updates.autoCheck, { updates.toggleAutoCheck(it) },
                subtitle = "Au démarrage, puis toutes les 10 secondes tant que l'app est ouverte",
            )
        }
    }
}

@Composable
private fun ChangelogList(entries: List<ChangelogEntry>) {
    val dc = Dc.c
    var open by remember { mutableStateOf(false) }
    val rot by animateFloatAsState(if (open) 180f else 0f, label = "rot")
    Row(
        Modifier.fillMaxWidth().hand().clickable { open = !open }.padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Ic.History, null, tint = dc.interactive, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(tr("Journal des modifications"), color = dc.header, fontWeight = FontWeight.Medium, fontSize = 16.sp)
            Hint(tr("{0} version(s) · {1} changements", "0" to entries.size, "1" to entries.sumOf { it.changes.size }))
        }
        Icon(Ic.Expand, null, tint = dc.interactive, modifier = Modifier.rotate(rot))
    }
    AnimatedVisibility(open, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            for (e in entries) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.clip(CircleShape).background(dc.brand).padding(horizontal = 10.dp, vertical = 3.dp)) {
                            Text(e.version, color = dc.brandText, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(prettyDate(e.date), color = dc.muted, fontSize = 13.sp)
                    }
                    if (e.title.isNotBlank()) Text(tr(e.title), color = dc.header, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    // regroupés par type
                    for (kind in ChangeKind.entries) {
                        val items = e.changes.filter { it.kind == kind }
                        if (items.isEmpty()) continue
                        val k = kindInfo(kind)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(k.icon, null, tint = k.color, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(tr(k.label), color = k.color, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }
                        for (c in items) {
                            Row(Modifier.padding(start = 6.dp)) {
                                Text("•", color = dc.muted, modifier = Modifier.width(14.dp))
                                Text(tr(c.text), color = dc.text, fontSize = 14.sp, lineHeight = 19.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** « 2026-12-01 » → « 1 déc. 2026 » (dans la langue de l'app). */
fun prettyDate(iso: String): String = runCatching {
    val (y, m, d) = iso.split("-").map { it.toInt() }
    val months = listOf("janv.", "févr.", "mars", "avr.", "mai", "juin", "juil.", "août", "sept.", "oct.", "nov.", "déc.")
    "$d ${tr(months[m - 1])} $y"
}.getOrDefault(iso)
