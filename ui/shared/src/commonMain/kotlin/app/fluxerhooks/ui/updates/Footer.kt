// Pied de page de l'éditeur et des paramètres, repris de DiscoAppHooks (ui/Footer.kt).
package app.fluxerhooks.ui.updates

import app.fluxerhooks.ui.hand

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.fluxerhooks.ui.Ic
import app.fluxerhooks.ui.ThingIcon
import app.fluxerhooks.ui.theme.BorderWidth
import app.fluxerhooks.ui.theme.Dc
import app.fluxerhooks.ui.tr

/** Icône, version, liens GitHub / Nouveautés et crédits ; [full] : variante des paramètres. */
@Composable
fun AppFooter(full: Boolean) {
    val updates = LocalUpdates.current ?: return
    val dc = Dc.c
    val repo = updates.githubRepo
    val author = updates.changelog.firstOrNull()?.authors?.firstOrNull()
    Column(
        Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 12.dp, start = 8.dp, end = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (!full) HorizontalDivider(color = dc.divider, modifier = Modifier.padding(bottom = 10.dp))
        ThingIcon(Ic.App, if (full) 56.dp else 44.dp)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("FluxerHooks", color = dc.header, fontWeight = FontWeight.Bold, fontSize = if (full) 18.sp else 16.sp)
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier.clip(CircleShape).background(dc.brand.copy(alpha = 0.14f)).padding(horizontal = 8.dp, vertical = 2.dp),
            ) { Text(updates.currentVersion, color = dc.brand, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
        }
        Text(tr("Éditeur de messages webhook pour Fluxer · Rust & Compose Multiplatform"), color = dc.muted, fontSize = 13.sp, textAlign = TextAlign.Center)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), modifier = Modifier.fillMaxWidth()) {
            if (repo.isNotBlank()) FooterLink(Ic.Github, "GitHub") { updates.openUrl("https://github.com/$repo") }
            FooterLink(Ic.NewReleases, tr("Nouveautés")) { updates.showWhatsNew() }
            if (full && repo.isNotBlank()) FooterLink(Ic.History, tr("Versions")) { updates.openUrl("https://github.com/$repo/releases") }
        }
        Text(
            listOfNotNull(author?.let { tr("Fait par {0}", "0" to it) }, tr("Non affilié à Fluxer")).joinToString(" · "),
            color = dc.muted.copy(alpha = 0.8f), fontSize = 12.sp, textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun FooterLink(icon: ImageVector, label: String, onClick: () -> Unit) {
    val dc = Dc.c
    Row(
        Modifier.clip(CircleShape).background(dc.bgSecondary).border(BorderWidth, dc.divider, CircleShape)
            .hand().clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = dc.interactive, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, color = dc.header, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}
