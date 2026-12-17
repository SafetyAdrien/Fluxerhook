package app.fluxerhooks.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale

/*
 * Points d'accroche des widgets portés de DiscoAppHooks, remplis au fil du portage :
 * validation et modèle de document (cœur Rust), dialogues, markdown en direct, images distantes.
 */

enum class Severity { ERROR, WARNING }

/** Problème signalé sur un élément du document (chemin JSON Pointer). */
/**
 * Problème du brouillon. [text] est le texte français (clé de traduction, `{0}`, `{1}`… remplacés
 * par [args]) : [message] le traduit à chaque affichage, il suit donc un changement de langue.
 */
data class Issue(val path: String, val text: String, val severity: Severity, val args: List<Any?> = emptyList()) {
    val message: String get() = tr(text, *args.mapIndexed { i, v -> "$i" to v }.toTypedArray())
}

/** Modifications du document par chemin (JSON Pointer : `/messages/0/content`). */
interface DocumentOps {
    fun setText(path: String, text: String)
    fun move(arrayPath: String, from: Int, to: Int)
}

/** Dialogues de l'éditeur. */
sealed interface EditorDialog {
    data class ElementJson(val path: String, val title: String) : EditorDialog
    data class Import(val initial: String = "") : EditorDialog
    data object Export : EditorDialog
    data class Rename(val index: Int) : EditorDialog
    data class Restore(val index: Int) : EditorDialog
    data object Send : EditorDialog
    data object Templates : EditorDialog
    data object History : EditorDialog
    /** Guides : bien rédiger ses messages (ancienne app). */
    data object Guides : EditorDialog
    /** « Ajouter un message » : standard ou Components V2. */
    data object AddMessage : EditorDialog
}

val LocalDialogs = staticCompositionLocalOf<(EditorDialog) -> Unit> { {} }

/** Image distante (avatar, icône), chargée par Coil ; sans adresse, le fond seul. */
@Composable
fun RemoteImage(url: String?, modifier: Modifier, scale: ContentScale) {
    if (url.isNullOrBlank()) Box(modifier) else coil3.compose.AsyncImage(url, null, modifier, contentScale = scale)
}


/** Erreur inattendue dans une tâche de fond : signalée à l'écran au lieu de fermer l'app. */
object UnexpectedErrors {
    var report: (Throwable) -> Unit = {}
}

/**
 * Portée de tâches des modèles : une tâche qui échoue sans être attrapée n'arrête ni les autres ni
 * l'app (Android ferme l'app sur une exception non attrapée), l'erreur est affichée.
 */
@androidx.compose.runtime.Composable
fun rememberSafeScope(): kotlinx.coroutines.CoroutineScope {
    val base = androidx.compose.runtime.rememberCoroutineScope()
    return androidx.compose.runtime.remember(base) {
        kotlinx.coroutines.CoroutineScope(
            base.coroutineContext + kotlinx.coroutines.SupervisorJob(base.coroutineContext[kotlinx.coroutines.Job]) +
                kotlinx.coroutines.CoroutineExceptionHandler { _, e ->
                    if (e !is kotlinx.coroutines.CancellationException) UnexpectedErrors.report(e)
                },
        )
    }
}
