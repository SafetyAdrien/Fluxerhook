package app.fluxerhooks.ui.legacy

import androidx.compose.runtime.Composable

/** Bouton retour d'Android (ancienne app : aperçu → éditeur → accueil). Rien sur le bureau. */
@Composable
expect fun LegacyBackHandler(enabled: Boolean, onBack: () -> Unit)
