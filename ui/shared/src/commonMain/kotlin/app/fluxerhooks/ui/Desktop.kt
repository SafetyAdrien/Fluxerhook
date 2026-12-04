package app.fluxerhooks.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.fluxerhooks.ui.theme.Dc
import app.fluxerhooks.ui.theme.Shapes
import app.fluxerhooks.ui.theme.snowCap

/**
 * Interface de bureau (Linux) : panneaux côte à côte, fenêtres centrées au lieu des feuilles du
 * bas, menus ancrés à leur bouton, densité de bureau. Android garde l'interface du téléphone.
 */
val LocalDesktop = staticCompositionLocalOf { false }

/**
 * Vrai dans l'app de bureau (posé une fois au démarrage par FluxerHooksApp) : les curseurs de souris
 * ci-dessous ne s'appliquent qu'au bureau ; sur Android ils ne font rien.
 */
object DesktopPlatform {
    var active = false
}

/** Main au survol d'un élément cliquable (bureau ; flèche normale quand il est désactivé). */
fun Modifier.hand(enabled: Boolean = true): Modifier =
    if (DesktopPlatform.active && enabled) this.pointerHoverIcon(PointerIcon.Hand) else this

/** Curseur de bureau au survol ([MoveCursor] pour déplacer, croix pour viser…). */
fun Modifier.cursor(icon: PointerIcon): Modifier =
    if (DesktopPlatform.active) this.pointerHoverIcon(icon) else this

/** Curseur « déplacer » (poignées de glisser-déposer). */
expect val MoveCursor: PointerIcon

/** Curseur « redimensionner » horizontal (poignée entre deux panneaux). */
expect val ResizeHorizontalCursor: PointerIcon

/** Curseur « redimensionner » vertical (poignée des champs de texte multiligne). */
expect val ResizeVerticalCursor: PointerIcon

/**
 * Bureau : point d'arrivée d'un problème qui n'a ni champ ni boîte à lui (message entier, composants
 * du message) : on y défile et il s'entoure de rouge un instant. Les champs et les boîtes passent
 * d'abord ; sur Android, rien ne change.
 */
@Composable
fun Modifier.issueAnchor(path: String): Modifier {
    if (!LocalDesktop.current) return this
    val bring = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    var flash by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(path) {
        androidx.compose.runtime.snapshotFlow { IssueNav.target }.collect { target ->
            if (target != path) return@collect
            kotlinx.coroutines.delay(300) // un champ ou une boîte de ce chemin le prend d'abord
            if (IssueNav.target != path) return@collect
            IssueNav.target = null
            bring.bringIntoView()
            flash = true
            kotlinx.coroutines.delay(1600)
            flash = false
        }
    }
    val alpha by androidx.compose.animation.core.animateFloatAsState(if (flash) 1f else 0f, label = "issueFlash")
    return this.then(Modifier.bringIntoViewRequester(bring).border(1.dp, Dc.c.danger.copy(alpha = alpha), Shapes.md))
}

/** Échelle de base du bureau (avant le zoom de l'interface) : textes de 16 sp à ~14 px. */
const val DESKTOP_SCALE = 0.9f

/**
 * Raccourcis clavier de la fenêtre : l'écran de bureau pose [handler], la fenêtre lui passe chaque
 * touche (Main.kt), même quand aucun champ n'a le focus.
 */
object DesktopKeys {
    var handler: ((KeyEvent) -> Boolean)? = null
    fun handle(e: KeyEvent): Boolean = handler?.invoke(e) ?: false
}

/**
 * Fenêtre centrée du bureau : remplace les feuilles du bas ([DSheet]). Un clic à côté ou Échap la
 * ferme ; son contenu défile s'il dépasse 88 % de la hauteur de la fenêtre.
 */
@Composable
fun DesktopDialog(onDismiss: () -> Unit, width: Dp = 640.dp, content: @Composable ColumnScope.() -> Unit) {
    val dc = Dc.c
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        BoxWithConstraints(
            Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                Modifier
                    .widthIn(max = width)
                    .fillMaxWidth(0.94f)
                    .heightIn(max = maxHeight * 0.88f)
                    .snowCap(Shapes.xl, key = "desktop-dialog")
                    .shadow(28.dp, Shapes.xl, ambientColor = Color.Black, spotColor = Color.Black)
                    .clip(Shapes.xl)
                    .background(dc.solid(dc.bgFloating))
                    .border(app.fluxerhooks.ui.theme.BorderWidth, dc.border, Shapes.xl)
                    // un clic dans la fenêtre ne la ferme pas
                    .clickable(remember { MutableInteractionSource() }, indication = null) {}
                    .padding(top = 20.dp),
                content = content,
            )
        }
    }
}

/** Remplissage commun des pages larges : contenu limité en largeur pour rester lisible. */
@Composable
fun DesktopPage(maxWidth: Dp = 880.dp, content: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = maxWidth).fillMaxWidth().padding(horizontal = 24.dp, vertical = 18.dp), content = content)
    }
}
