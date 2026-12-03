package app.fluxerhooks.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import app.fluxerhooks.ui.Native
import app.fluxerhooks.ui.localDateParts
import app.fluxerhooks.ui.nowMs
import kotlinx.coroutines.delay

/** Réglage (paramètres) : thèmes saisonniers automatiques, activés par défaut. */
const val SEASONAL_SETTING = "seasonalThemes"

/** Thème saisonnier d'un instant (date locale), d'après le cœur Rust : `winter` ou null. */
fun seasonAt(ms: Long): String? {
    val d = localDateParts(ms)
    return Native.app?.seasonalTheme(d[1] + 1, d[2])
}

/**
 * Thème saisonnier du jour, revu toutes les 10 minutes : l'app ouverte la nuit du 30 novembre
 * passe à l'hiver le 1er décembre sans redémarrer.
 */
@Composable
fun rememberSeason(): String? {
    var season by remember { mutableStateOf(seasonAt(nowMs())) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(10 * 60 * 1000L)
            season = seasonAt(nowMs())
        }
    }
    return season
}
