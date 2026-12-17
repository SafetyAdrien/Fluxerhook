// Notes de version affichées une fois après une mise à jour, reprises de DiscoAppHooks
// (ui/ReleaseNotes.kt) : la mise en page d'une release GitHub, dans l'apparence de Fluxer.
@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package app.fluxerhooks.ui.updates

import app.fluxerhooks.ui.theme.sheetSnow

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.fluxerhooks.ui.ChangeKind
import app.fluxerhooks.ui.ChangelogEntry
import app.fluxerhooks.ui.DButton
import app.fluxerhooks.ui.Ic
import app.fluxerhooks.ui.theme.Dc
import app.fluxerhooks.ui.tr

/** Sections de « Changements détaillés », dans l'ordre. */
private enum class Section(val title: String, val kinds: Set<ChangeKind>) {
    ADDED("Ajouts", setOf(ChangeKind.FEATURE)),
    CHANGED("Modifications", setOf(ChangeKind.CHANGE, ChangeKind.VISUAL, ChangeKind.TECHNICAL)),
    FIXED("Corrections", setOf(ChangeKind.FIX)),
}

/** Sujet court, façon commit : première proposition, première lettre en minuscule. */
private fun subject(text: String): String {
    val cut = text.indexOfAny(charArrayOf(':', ';', '.', '(', '：', '；', '。', '（'))
    val s = (if (cut in 12..90) text.substring(0, cut) else text).trim().trimEnd(',', ' ')
    val second = s.getOrNull(1)
    return if (second != null && second.isLowerCase()) s.replaceFirstChar { it.lowercase() } else s
}

private fun isPrerelease(v: String) = Regex("alpha|beta|bêta|rc|pre", RegexOption.IGNORE_CASE).containsMatchIn(v)

/**
 * Notes de version, montrées une fois après une mise à jour (et par « Nouveautés ») comme une
 * release GitHub : titre et badge, ligne de publication, « Quoi de neuf », « Changements
 * détaillés » (Ajouts / Modifications / Corrections) et « Contributeurs ».
 */
@Composable
fun WhatsNewSheet(updates: UpdateModel, versions: List<ChangelogEntry>, onDismiss: () -> Unit) {
    val dc = Dc.c
    if (app.fluxerhooks.ui.LocalDesktop.current) {
        // bureau : fenêtre centrée, la même mise en page qu'une release GitHub
        app.fluxerhooks.ui.DesktopDialog(onDismiss, width = 720.dp) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp)) {
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(28.dp)) {
                    for (v in versions) ReleaseBody(updates, v)
                    Spacer(Modifier.height(4.dp))
                }
                Spacer(Modifier.height(14.dp))
                Row { Spacer(Modifier.weight(1f)); DButton("Compris", onDismiss, icon = Ic.Check) }
                Spacer(Modifier.height(18.dp))
            }
        }
        return
    }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = dc.solid(dc.bgSecondaryAlt),
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        modifier = Modifier.sheetSnow(sheetState),
        dragHandle = { Box(Modifier.padding(top = 10.dp, bottom = 6.dp).size(36.dp, 4.dp).clip(CircleShape).background(dc.interactive.copy(alpha = 0.4f))) },
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.92f).padding(horizontal = 16.dp)) {
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(28.dp),
            ) {
                for (v in versions) ReleaseBody(updates, v)
                Spacer(Modifier.height(4.dp))
            }
            Spacer(Modifier.height(12.dp))
            DButton("Compris", onDismiss, icon = Ic.Check, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
private fun ReleaseBody(updates: UpdateModel, v: ChangelogEntry) {
    val dc = Dc.c
    val repo = updates.githubRepo
    val sha = updates.gitSha
    val authors = v.authors.ifEmpty { listOf(repo.substringBefore('/', "").ifBlank { "FluxerHooks" }) }
    val by = authors.first()
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // ── titre et badge
        FlowRow(verticalArrangement = Arrangement.Center, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(tr(v.title).ifBlank { "FluxerHooks ${v.version}" }, style = MaterialTheme.typography.headlineSmall)
            val pre = isPrerelease(v.version)
            val badge = if (pre) dc.md.warning else dc.positive
            Box(
                Modifier.align(Alignment.CenterVertically).clip(CircleShape).border(1.dp, badge, CircleShape)
                    .padding(horizontal = 10.dp, vertical = 2.dp),
            ) { Text(tr(if (pre) "Préversion" else "Dernière"), color = badge, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
        }
        // ── ligne de publication, étiquette et commit
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                GithubAvatar(by, 20)
                Spacer(Modifier.width(6.dp))
                Text(
                    buildAnnotatedString {
                        withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = dc.header)) { append(by) }
                        append(" ")
                        append(tr("a publié cette version le {0}", "0" to prettyDate(v.date)))
                    },
                    color = dc.muted, fontSize = 13.sp,
                )
            }
            Chip(Ic.Tag, v.version)
            if (sha.isNotBlank()) Chip(Ic.Commit, sha, mono = true)
        }
        HorizontalDivider(color = dc.divider)

        // ── Quoi de neuf : phrases complètes, créditées à leur auteur
        H2(tr("Quoi de neuf"))
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (c in v.changes) Bullet {
                Text(
                    buildAnnotatedString {
                        append(tr(c.text).trimEnd('.'))
                        append(tr(", par "))
                        userLink(by)
                    },
                    color = dc.text, fontSize = 15.sp, lineHeight = 21.sp,
                )
            }
        }

        // ── Changements détaillés
        H2(tr("Changements détaillés"))
        for (section in Section.entries) {
            val items = v.changes.filter { it.kind in section.kinds }
            if (items.isEmpty()) continue
            H3(tr(section.title))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (c in items) Bullet {
                    Text(
                        buildAnnotatedString {
                            append(subject(tr(c.text)))
                            append(" (")
                            userLink(by)
                            append(")")
                            if (sha.isNotBlank()) {
                                append(" (")
                                if (repo.isNotBlank()) {
                                    withLink(LinkAnnotation.Url("https://github.com/$repo/commit/$sha", TextLinkStyles(SpanStyle(color = dc.link, fontFamily = FontFamily.Monospace)))) { append(sha) }
                                } else {
                                    withStyle(SpanStyle(fontFamily = FontFamily.Monospace)) { append(sha) }
                                }
                                append(")")
                            }
                        },
                        color = dc.text, fontSize = 14.sp, lineHeight = 20.sp,
                    )
                }
            }
        }
        H3(tr("Contributeurs"))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (a in authors) Row(verticalAlignment = Alignment.CenterVertically) {
                GithubAvatar(a, 32)
                Spacer(Modifier.width(8.dp))
                Text(a, color = dc.header, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            }
        }
    }
}

/** Avatar GitHub d'un contributeur (cercle : les personnes sont rondes). */
@Composable
private fun GithubAvatar(user: String, size: Int) {
    coil3.compose.AsyncImage(
        "https://github.com/$user.png?size=${size * 3}", user,
        Modifier.size(size.dp).clip(CircleShape).background(Dc.c.bgTertiary),
    )
}

private fun AnnotatedString.Builder.userLink(user: String) {
    withLink(LinkAnnotation.Url("https://github.com/$user", TextLinkStyles(SpanStyle(color = Color(0xFF4493F8), fontWeight = FontWeight.SemiBold)))) {
        append("@$user")
    }
}

@Composable
private fun H2(text: String) {
    val dc = Dc.c
    Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
        Text(text, color = dc.header, fontSize = 21.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        HorizontalDivider(color = dc.divider) // soulignement façon GitHub
    }
}

@Composable
private fun H3(text: String) {
    Text(text, color = Dc.c.header, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp))
}

@Composable
private fun Bullet(content: @Composable () -> Unit) {
    Row {
        Text("•", color = Dc.c.text, fontSize = 15.sp, modifier = Modifier.width(18.dp).padding(start = 4.dp))
        Box(Modifier.weight(1f)) { content() }
    }
}

@Composable
private fun Chip(icon: ImageVector, text: String, mono: Boolean = false) {
    val dc = Dc.c
    Row(
        Modifier.clip(RoundedCornerShape(6.dp)).background(dc.bgSecondary).padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = dc.muted, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(4.dp))
        Text(text, color = dc.text, fontSize = 12.sp, fontFamily = if (mono) FontFamily.Monospace else MaterialTheme.typography.bodyMedium.fontFamily)
    }
}
