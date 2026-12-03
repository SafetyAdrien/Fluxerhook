// Paramètres › Icône de l'app, repris de DiscoAppHooks (AppIcons.kt) : la ligne des paramètres, la
// page des icônes par familles et le compte à rebours avant le redémarrage d'Android.
@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.fluxerhooks.ui.settings

import app.fluxerhooks.ui.hand

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.fluxerhooks.ui.AppHost
import app.fluxerhooks.ui.AppLifecycle
import app.fluxerhooks.ui.Hint
import app.fluxerhooks.ui.Ic
import app.fluxerhooks.ui.LocalBottomInset
import app.fluxerhooks.ui.SettingsGroup
import app.fluxerhooks.ui.theme.Dc
import app.fluxerhooks.ui.tr
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Une icône de l'app : une entrée du lanceur Android (activity-alias), une image sous Linux. */
data class AppIconOption(val key: String, val label: String, val group: String)

/**
 * Icônes proposées, « Défaut » en premier (la forme « cookie » ; orange pour FluxerHooks Dev).
 * Mêmes clés que design/icones/export.py, les activity-alias du manifeste et resources/appicons.
 */
val APP_ICONS = listOf(
    AppIconOption("default", "Défaut", "Couleurs"),
    AppIconOption("sombre", "Sombre", "Couleurs"),
    AppIconOption("violet", "Violet", "Couleurs"),
    AppIconOption("menthe", "Menthe", "Couleurs"),
    AppIconOption("rose", "Rose", "Couleurs"),
    AppIconOption("bulle", "Bulle-crochet", "Styles"),
    AppIconOption("embed", "Carte embed", "Styles"),
    AppIconOption("envoi", "Crochet d'envoi", "Styles"),
    AppIconOption("lettre", "Monogramme", "Styles"),
    AppIconOption("noeuds", "Bulle de nœuds", "Styles"),
    AppIconOption("verre", "Verre liquide", "Styles"),
)

fun appIcon(key: String?): AppIconOption = APP_ICONS.firstOrNull { it.key == key } ?: APP_ICONS.first()

/**
 * Changement d'icône. Le choix et son compte à rebours vivent ici, hors de la page des icônes :
 * quitter la page ou les paramètres ne l'annule pas (dans DiscoAppHooks, le compte à rebours
 * appartenait à la page et s'arrêtait avec elle). Seul « Annuler » l'arrête.
 *
 * Android : l'icône change au bout de [countdown] secondes, puis l'app redémarre par sa nouvelle
 * entrée (si elle est à l'écran ; sinon l'icône change seulement). Linux : tout de suite.
 */
class AppIconModel(private val host: AppHost, private val scope: CoroutineScope, private val countdown: Int = 3) {
    /** null : cette plateforme ne change pas d'icône (aperçus, tests). */
    var current by mutableStateOf(host.currentAppIcon()); private set
    var pending by mutableStateOf<AppIconOption?>(null); private set
    var seconds by mutableIntStateOf(countdown); private set
    val needsRestart: Boolean get() = host.appIconNeedsRestart
    private var job: Job? = null
    private val images = HashMap<String, ImageBitmap?>()

    fun image(key: String): ImageBitmap? = images.getOrPut(key) { runCatching { host.appIconImage(key) }.getOrNull() }

    fun choose(icon: AppIconOption) {
        if (pending?.key == icon.key) return
        if (icon.key == current) { cancel(); return }
        job?.cancel()
        if (!host.appIconNeedsRestart) {
            pending = null
            apply(icon)
            return
        }
        pending = icon
        seconds = countdown
        job = scope.launch {
            while (seconds > 0) { delay(1000); seconds-- }
            apply(icon)
            // le lanceur prend la nouvelle entrée avant le redémarrage
            delay(400)
            pending = null
            if (AppLifecycle.foreground) host.restartApp()
        }
    }

    fun cancel() {
        job?.cancel()
        job = null
        pending = null
    }

    private fun apply(icon: AppIconOption) {
        runCatching { host.setAppIcon(icon.key) }
        current = host.currentAppIcon() ?: icon.key
    }

    companion object {
        private var shared: AppIconModel? = null

        /**
         * Modèle de l'app, gardé pour tout le processus : un écran recréé (rotation, redémarrage)
         * retrouve le compte à rebours en cours au lieu de le perdre.
         */
        fun shared(host: AppHost): AppIconModel =
            shared ?: AppIconModel(host, CoroutineScope(SupervisorJob() + Dispatchers.Main)).also { shared = it }
    }
}

val LocalAppIcons = staticCompositionLocalOf<AppIconModel?> { null }

/** Paramètres › Thème et couleur : « Icône de l'app », avec l'icône en place. */
@Composable
fun AppIconRow(model: AppIconModel, onOpen: () -> Unit) {
    val dc = Dc.c
    val shown = appIcon(model.pending?.key ?: model.current)
    Row(
        Modifier.fillMaxWidth().hand().clickable(onClick = onOpen).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        model.image(shown.key)?.let { Image(it, null, Modifier.size(40.dp)) }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(tr("Icône de l'app"), color = dc.header, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
            Text(tr(shown.label), color = dc.muted, fontSize = 13.sp, maxLines = 1)
        }
        Icon(Ic.ChevronRight, null, tint = dc.interactive)
    }
}

/** Paramètres › Icône de l'app : toutes les icônes par familles, « Défaut » en premier. */
@Composable
fun AppIconScreen(model: AppIconModel, onBack: () -> Unit) {
    SubScreen("Icône de l'app", onBack) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp).padding(top = 4.dp, bottom = LocalBottomInset.current + 96.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            AppIconGrid(model)
        }
    }
}

/** Les icônes par familles, avec leur explication : page du téléphone ou catégorie du bureau. */
@Composable
fun AppIconGrid(model: AppIconModel) {
    Hint(
        if (model.needsRestart) {
            "L'icône change sur l'écran d'accueil et l'app redémarre 3 secondes après ton choix. Tu peux quitter cette page : le changement se fera quand même. « Défaut » remet l'icône d'origine."
        } else {
            "L'icône change tout de suite : fenêtre, barre des tâches et menu des applications. « Défaut » remet l'icône d'origine."
        },
    )
    for ((group, icons) in APP_ICONS.groupBy { it.group }) {
        SettingsGroup(group) {
            FlowRow(
                Modifier.fillMaxWidth().padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val selected = model.pending?.key ?: model.current
                for (icon in icons) IconTile(model, icon, selected == icon.key) { model.choose(icon) }
            }
        }
    }
}

@Composable
private fun IconTile(model: AppIconModel, icon: AppIconOption, selected: Boolean, onClick: () -> Unit) {
    val dc = Dc.c
    Column(
        // 4 par ligne sur un téléphone, assez large pour « Bulle de nœuds » sur deux lignes
        Modifier.width(82.dp).clip(RoundedCornerShape(14.dp)).hand().clickable(onClick = onClick).padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Box(
                Modifier.size(64.dp).clip(RoundedCornerShape(18.dp))
                    .border(2.5.dp, if (selected) dc.brand else Color.Transparent, RoundedCornerShape(18.dp)),
            )
            model.image(icon.key)?.let { Image(it, tr(icon.label), Modifier.size(54.dp)) }
            if (selected) {
                Box(
                    Modifier.align(Alignment.TopEnd).offset(x = 4.dp, y = (-4).dp).size(20.dp).clip(CircleShape).background(dc.brand),
                    contentAlignment = Alignment.Center,
                ) { Icon(Ic.Check, null, tint = Color.White, modifier = Modifier.size(14.dp)) }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            tr(icon.label), color = if (selected) dc.header else dc.text, fontSize = 12.sp, maxLines = 2,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal, textAlign = TextAlign.Center,
        )
    }
}

/**
 * Compte à rebours avant le redémarrage, en bas de l'écran. Posé au-dessus de toute l'app (pas
 * dans la page des icônes) : il reste visible, et le changement continue, quand on quitte la page.
 */
@Composable
fun AppIconCountdown(model: AppIconModel, modifier: Modifier = Modifier) {
    val icon = model.pending ?: return
    val dc = Dc.c
    Row(
        modifier
            .padding(bottom = LocalBottomInset.current + 12.dp, start = 16.dp, end = 16.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(dc.solid(dc.bgFloating))
            .border(1.dp, dc.border, RoundedCornerShape(18.dp))
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        model.image(icon.key)?.let { Image(it, null, Modifier.size(44.dp)) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                if (icon.key == "default") tr("Icône par défaut") else tr("Icône « {0} »", "0" to tr(icon.label)),
                color = dc.header, fontWeight = FontWeight.SemiBold, fontSize = 15.sp,
            )
            Text(tr("L'app redémarre dans {0} s…", "0" to model.seconds), color = dc.muted, fontSize = 13.sp)
        }
        TextButton({ model.cancel() }, modifier = Modifier.hand()) { Text(tr("Annuler"), color = dc.link, fontWeight = FontWeight.SemiBold) }
    }
}
