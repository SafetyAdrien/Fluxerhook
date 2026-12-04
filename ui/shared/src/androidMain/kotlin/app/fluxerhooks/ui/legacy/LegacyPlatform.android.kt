package app.fluxerhooks.ui.legacy

import androidx.compose.runtime.Composable

@Composable
actual fun LegacyBackHandler(enabled: Boolean, onBack: () -> Unit) =
    androidx.activity.compose.BackHandler(enabled, onBack)
