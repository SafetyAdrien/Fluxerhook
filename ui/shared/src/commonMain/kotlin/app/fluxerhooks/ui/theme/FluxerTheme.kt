package app.fluxerhooks.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.fluxerhooks.ui.res.Res
import app.fluxerhooks.ui.res.radio_canada_big
import kotlin.math.abs
import org.jetbrains.compose.resources.Font

/*
 * Système de design de Fluxer, repris de sa vraie interface (fluxer_app :
 * ThemeVariableManifest.ts, Button.module.css, ChannelEmbed.module.css). Les noms des jetons
 * (DColors) sont ceux de DiscoAppHooks, dont FluxerHooks reprend la disposition des écrans :
 * seules les valeurs changent.
 */

/** Couleur CSS `hsl(h, s%, l%)` (et `hsla`). */
fun hsl(h: Float, s: Float, l: Float, a: Float = 1f): Color {
    val sat = s / 100f
    val lig = l / 100f
    val c = (1f - abs(2f * lig - 1f)) * sat
    val hp = (h % 360f) / 60f
    val x = c * (1f - abs(hp % 2f - 1f))
    val (r, g, b) = when {
        hp < 1 -> Triple(c, x, 0f)
        hp < 2 -> Triple(x, c, 0f)
        hp < 3 -> Triple(0f, c, x)
        hp < 4 -> Triple(0f, x, c)
        hp < 5 -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    val m = lig - c / 2f
    return Color(r + m, g + m, b + m, a)
}

/** Jetons de couleur de l'interface (noms de DiscoAppHooks, valeurs de Fluxer). */
@Immutable
data class DColors(
    val dark: Boolean,
    val bgPrimary: Color,
    val bgSecondary: Color,
    val bgSecondaryAlt: Color,
    val bgTertiary: Color,
    val bgFloating: Color,
    val hover: Color,
    val selected: Color,
    val input: Color,
    val border: Color,
    val divider: Color,
    val text: Color,
    val muted: Color,
    val header: Color,
    val headerSecondary: Color,
    val interactive: Color,
    val interactiveActive: Color,
    val link: Color,
    val brand: Color,
    val brandBorder: Color,
    val brandText: Color,
    val btnSecondary: Color,
    val btnSuccess: Color,
    val btnDanger: Color,
    val mentionBg: Color,
    val mentionText: Color,
    val codeBg: Color,
    val codeBorder: Color,
    val embedBg: Color,
    val embedBorder: Color,
    val spoilerBg: Color,
    val timestampBg: Color,
    val danger: Color,
    val warning: Color,
    val positive: Color,
    /** Fond des barres de saisie (composer). */
    val composer: Color,
    /** Markdown (jetons de Fluxer : Markup.module.css, GenerateColorSystem.ts). */
    val md: MdColors,
    /** Fond d'écran affiché derrière l'interface (surfaces translucides). */
    val wallpaper: Boolean = false,
    /** Fond principal opaque d'origine (feuilles et fenêtres restent opaques sur un fond d'écran). */
    val opaqueBg: Color = Color.Unspecified,
) {
    /** Version opaque d'une surface (feuilles, menus : jamais transparents sur un fond d'écran). */
    fun solid(c: Color): Color = if (c.alpha >= 1f) c else if (c.alpha == 0f && opaqueBg != Color.Unspecified) opaqueBg else c.copy(alpha = 1f)

    /** Couleur des barres système. */
    val flat: Color get() = bgPrimary
}

/** Couleurs du markdown de Fluxer. */
data class MdColors(
    /** --text-chat-muted : citations, sous-texte. */
    val chatMuted: Color,
    /** --interactive-muted : barre des citations. */
    val quoteBar: Color,
    /** --text-code, --bg-code, --bg-code-block, --code-block-border. */
    val codeText: Color,
    val codeInlineBg: Color,
    val codeBlockBg: Color,
    val codeBorder: Color,
    /** --border-color, --bg-table-header, lignes impaires / paires. */
    val tableBorder: Color,
    val tableHeader: Color,
    val tableOdd: Color,
    val tableEven: Color,
    /** --alert-*-color. */
    val note: Color,
    val tip: Color,
    val important: Color,
    val warning: Color,
    val caution: Color,
    /** --markup-mention-fill (lien à 20 %). */
    val mentionFill: Color,
    /** --background-modifier-hover : horodatages. */
    val timestampBg: Color,
    /** --background-modifier-accent : divulgâchage révélé. */
    val spoilerRevealed: Color,
    /** --bg-tertiary : divulgâchage en bloc. */
    val blockSpoilerBg: Color,
)

/** Thème sombre de Fluxer (teinte 258, saturation 10 %). */
fun fluxerDark() = DColors(
    dark = true,
    bgPrimary = hsl(258f, 10f, 5f),
    bgSecondary = hsl(258f, 10f, 10.59f),
    bgSecondaryAlt = hsl(258f, 10f, 14.15f),
    bgTertiary = hsl(258f, 10f, 17.16f),
    bgFloating = hsl(258f, 10f, 12.44f),
    hover = hsl(258f, 10f, 100f, 0.05f),
    selected = hsl(258f, 10f, 100f, 0.1f),
    input = hsl(258f, 10f, 17.16f),
    border = hsl(258f, 10f, 50f, 0.2f),
    divider = hsl(258f, 13f, 80f, 0.15f),
    text = hsl(258f, 10f, 93.67f),
    muted = hsl(258f, 10f, 70.4f),
    header = hsl(258f, 10f, 96f),
    headerSecondary = hsl(258f, 10f, 90.36f),
    interactive = hsl(258f, 10f, 81.42f),
    interactiveActive = hsl(258f, 10f, 96f),
    link = hsl(198f, 92f, 70f),
    brand = hsl(242f, 70f, 55f),
    brandBorder = hsl(242f, 70f, 63f),
    brandText = hsl(0f, 0f, 98f),
    btnSecondary = hsl(258f, 10f, 17.16f),
    btnSuccess = hsl(139f, 55f, 44f),
    btnDanger = hsl(359f, 70f, 54f),
    mentionBg = hsl(198f, 92f, 70f, 0.15f),
    mentionText = hsl(198f, 92f, 70f),
    codeBg = hsl(258f, 10f, 14.15f),
    codeBorder = hsl(258f, 10f, 50f, 0.2f),
    embedBg = hsl(258f, 10f, 10.59f),
    embedBorder = hsl(258f, 13f, 80f, 0.15f),
    spoilerBg = hsl(258f, 10f, 17.16f),
    timestampBg = hsl(258f, 13f, 80f, 0.15f),
    danger = hsl(0f, 84f, 60f),
    warning = hsl(45f, 93f, 50f),
    positive = hsl(152f, 72f, 40f),
    composer = hsl(258f, 10f, 12.44f),
    md = MdColors(
        chatMuted = hsl(258f, 10f, 81.42f),
        quoteBar = Color(0xFF66678D),
        codeText = Color(0xFFE8E2E8),
        codeInlineBg = Color(0xFF242129),
        codeBlockBg = Color(0xFF211F26),
        codeBorder = Color(0x47A19AAD),
        tableBorder = hsl(258f, 10f, 50f, 0.2f),
        tableHeader = hsl(258f, 10f, 17.16f),
        tableOdd = hsl(258f, 10f, 5f),
        tableEven = hsl(258f, 10f, 10.59f),
        note = hsl(198f, 92f, 70f),
        tip = hsl(152f, 72f, 45f),
        important = hsl(278f, 85f, 65f),
        warning = hsl(45f, 93f, 55f),
        caution = hsl(359f, 75f, 60f),
        mentionFill = hsl(198f, 92f, 70f, 0.2f),
        timestampBg = hsl(258f, 10f, 100f, 0.05f),
        spoilerRevealed = hsl(258f, 13f, 80f, 0.15f),
        blockSpoilerBg = hsl(258f, 10f, 17.16f),
    ),
)

/** Thème clair de Fluxer (teinte 220). */
fun fluxerLight() = DColors(
    dark = false,
    bgPrimary = hsl(220f, 10f, 98.5f),
    bgSecondary = hsl(220f, 10f, 92.84f),
    bgSecondaryAlt = hsl(220f, 10f, 90.96f),
    bgTertiary = hsl(220f, 10f, 88.2f),
    bgFloating = hsl(220f, 10f, 94.61f),
    hover = hsl(220f, 10f, 10f, 0.05f),
    selected = hsl(220f, 10f, 10f, 0.1f),
    input = hsl(220f, 10f, 98.5f),
    border = hsl(220f, 10f, 40f, 0.15f),
    divider = hsl(220f, 10f, 40f, 0.22f),
    text = hsl(220f, 10f, 20.99f),
    muted = hsl(220f, 10f, 47.76f),
    header = hsl(220f, 10f, 15f),
    headerSecondary = hsl(220f, 10f, 33.78f),
    interactive = hsl(220f, 10f, 50f),
    interactiveActive = hsl(220f, 10f, 15f),
    link = hsl(198f, 92f, 45f),
    brand = hsl(242f, 70f, 55f),
    brandBorder = hsl(242f, 70f, 63f),
    brandText = hsl(0f, 0f, 98f),
    btnSecondary = hsl(220f, 10f, 98.5f),
    btnSuccess = hsl(139f, 55f, 44f),
    btnDanger = hsl(359f, 70f, 54f),
    mentionBg = hsl(198f, 92f, 45f, 0.15f),
    mentionText = hsl(198f, 92f, 45f),
    codeBg = hsl(220f, 10f, 90.96f),
    codeBorder = hsl(220f, 10f, 40f, 0.15f),
    embedBg = hsl(220f, 10f, 92.84f),
    embedBorder = hsl(220f, 10f, 40f, 0.22f),
    spoilerBg = hsl(220f, 10f, 88.2f),
    timestampBg = hsl(220f, 10f, 40f, 0.22f),
    danger = hsl(359f, 70f, 50f),
    warning = hsl(45f, 90f, 45f),
    positive = hsl(152f, 70f, 40f),
    composer = hsl(220f, 10f, 94.61f),
    md = MdColors(
        chatMuted = hsl(220f, 10f, 40f),
        quoteBar = hsl(220f, 10f, 70f),
        codeText = hsl(340f, 30f, 30f),
        codeInlineBg = hsl(220f, 10f, 90.96f),
        codeBlockBg = hsl(220f, 10f, 92f),
        codeBorder = hsl(220f, 10f, 40f, 0.18f),
        tableBorder = hsl(220f, 10f, 40f, 0.15f),
        tableHeader = hsl(220f, 10f, 88.2f),
        tableOdd = hsl(220f, 10f, 98.5f),
        tableEven = hsl(220f, 10f, 92.84f),
        note = hsl(198f, 92f, 45f),
        tip = hsl(150f, 80f, 35f),
        important = hsl(278f, 85f, 50f),
        warning = hsl(45f, 90f, 45f),
        caution = hsl(358f, 80f, 50f),
        mentionFill = hsl(198f, 92f, 45f, 0.2f),
        timestampBg = hsl(220f, 10f, 10f, 0.05f),
        spoilerRevealed = hsl(220f, 10f, 40f, 0.22f),
        blockSpoilerBg = hsl(220f, 10f, 88.2f),
    ),
)

/* ---------- Variantes (thèmes de l'ancienne app, construits comme ceux de Fluxer) ---------- */

private fun easeOut(t: Float) = 1f - (1f - t) * (1f - t)
private fun easeInOut(t: Float) = if (t < 0.5f) 2f * t * t else 1f - (-2f * t + 2f).let { it * it } / 2f

/**
 * Thème sombre dans une autre teinte, calculé comme le système de couleurs de Fluxer
 * (`GenerateColorSystem.ts`) : surfaces de [lo] à [hi] % (courbe easeOut), textes de 60 à 96 %
 * (easeInOut), mêmes positions que les jetons de Fluxer.
 */
fun fluxerDarkFamily(h: Float, s: Float, lo: Float, hi: Float, hover: Float = 0.05f): DColors {
    fun surf(p: Float) = hsl(h, s, lo + (hi - lo) * easeOut(p))
    fun txt(p: Float) = hsl(h, s, 60f + 36f * easeInOut(p))
    val base = fluxerDark()
    return base.copy(
        bgPrimary = surf(0f), bgSecondary = surf(0.16f), bgSecondaryAlt = surf(0.28f), bgTertiary = surf(0.4f), bgFloating = surf(0.22f),
        hover = hsl(h, s, 100f, hover), selected = hsl(h, s, 100f, hover * 2f), input = surf(0.4f),
        border = hsl(h, s, 50f, 0.2f), divider = hsl(h, s + 3f, 80f, 0.15f),
        text = txt(0.82f), muted = txt(0.38f), header = txt(1f), headerSecondary = txt(0.72f), interactive = txt(0.55f), interactiveActive = txt(1f),
        btnSecondary = surf(0.4f), codeBg = surf(0.28f), codeBorder = hsl(h, s, 50f, 0.2f), embedBg = surf(0.16f), embedBorder = hsl(h, s + 3f, 80f, 0.15f),
        spoilerBg = surf(0.4f), timestampBg = hsl(h, s + 3f, 80f, 0.15f), composer = surf(0.22f),
        md = base.md.copy(
            chatMuted = txt(0.55f), codeInlineBg = surf(0.31f), codeBlockBg = surf(0.26f), tableBorder = hsl(h, s, 50f, 0.2f),
            tableHeader = surf(0.4f), tableOdd = surf(0f), tableEven = surf(0.16f), timestampBg = hsl(h, s, 100f, hover),
            spoilerRevealed = hsl(h, s + 3f, 80f, 0.15f), blockSpoilerBg = surf(0.4f),
        ),
    )
}

/**
 * Thème d'hiver (saisonnier, du 1er décembre au 15 janvier) : nuit d'hiver bleu profond calculée
 * comme les thèmes de Fluxer, accent bleu glacier, liens et mentions givrés. La neige posée sur
 * les conteneurs (voir Snow.kt) ressort sur ces surfaces sombres.
 */
fun fluxerWinter(): DColors {
    val base = fluxerDarkFamily(214f, 38f, 6.5f, 25f)
    val ice = hsl(199f, 95f, 74f)
    return base.copy(
        brand = hsl(207f, 80f, 50f),
        brandBorder = hsl(203f, 85f, 62f),
        link = ice,
        mentionBg = hsl(199f, 95f, 74f, 0.15f),
        mentionText = ice,
        md = base.md.copy(note = ice, mentionFill = hsl(199f, 95f, 74f, 0.2f), quoteBar = hsl(208f, 30f, 45f)),
    )
}

/** Couleur CSS `#rgb`, `#rgba`, `#rrggbb` ou `#rrggbbaa` (`transparent` aussi). */
fun cssColor(v: String): Color? {
    val t = v.trim()
    if (t.equals("transparent", true)) return Color.Transparent
    val h = t.removePrefix("#").takeIf { t.startsWith("#") } ?: return null
    val full = when (h.length) {
        3, 4 -> h.map { "$it$it" }.joinToString("")
        6, 8 -> h
        else -> return null
    }
    val n = full.toLongOrNull(16) ?: return null
    return if (full.length == 6) Color(0xFF000000 or n) else Color(((n and 0xFF) shl 24) or (n ushr 8))
}

/** Variables « Couleurs essentielles » de l'ancienne app (`themeVars`), appliquées aux jetons. */
val THEME_VARS = listOf(
    "brand-primary" to "Couleur principale",
    "background-primary" to "Fond principal",
    "background-secondary" to "Barres et onglets",
    "background-surface" to "Conteneurs",
    "background-input" to "Champs et boutons",
    "border-color" to "Bordures",
    "text-primary" to "Texte principal",
    "text-muted" to "Texte secondaire",
    "embed-background" to "Fond des embeds",
    "text-link" to "Liens",
    "mention-background" to "Fond des mentions",
    "mention-text" to "Texte des mentions",
)

/** Valeur actuelle d'une variable dans ces couleurs (affichée tant qu'elle n'est pas personnalisée). */
fun DColors.varColor(name: String): Color = when (name) {
    "brand-primary" -> brand
    "background-primary" -> bgPrimary
    "background-secondary" -> bgSecondaryAlt
    "background-surface" -> bgSecondary
    "background-input" -> input
    "border-color" -> border
    "text-primary" -> text
    "text-muted" -> muted
    "embed-background" -> embedBg
    "text-link" -> link
    "mention-background" -> mentionBg
    "mention-text" -> mentionText
    else -> Color.Unspecified
}

fun DColors.withVars(vars: Map<String, String>): DColors {
    var c = this
    for ((name, value) in vars) {
        val v = cssColor(value) ?: continue
        c = when (name) {
            "brand-primary" -> c.withAccent(v)
            "background-primary" -> c.copy(bgPrimary = v)
            "background-secondary" -> c.copy(bgSecondaryAlt = v, bgFloating = v, composer = v)
            "background-surface" -> c.copy(bgSecondary = v)
            "background-input" -> c.copy(input = v, btnSecondary = v, bgTertiary = v)
            "border-color" -> c.copy(border = v, codeBorder = v)
            "text-primary" -> c.copy(text = v, header = v)
            "text-muted" -> c.copy(muted = v)
            "embed-background" -> c.copy(embedBg = v)
            "text-link" -> c.copy(link = v, mentionText = c.mentionText)
            "mention-background" -> c.copy(mentionBg = v, md = c.md.copy(mentionFill = v))
            "mention-text" -> c.copy(mentionText = v)
            else -> c
        }
    }
    return c
}

/** Fond d'écran : les surfaces deviennent translucides ([opacity]), le fond principal transparent. */
fun DColors.withWallpaper(opacity: Float): DColors {
    fun a(c: Color) = c.copy(alpha = c.alpha * opacity)
    return copy(
        bgPrimary = Color.Transparent, bgSecondary = a(bgSecondary), bgSecondaryAlt = a(bgSecondaryAlt), bgTertiary = a(bgTertiary),
        input = a(input), btnSecondary = a(btnSecondary), embedBg = a(embedBg), composer = a(composer), wallpaper = true, opaqueBg = bgPrimary,
    )
}

/** Couleur d'accent choisie dans les paramètres (bouton principal, sélection). */
fun DColors.withAccent(accent: Color?): DColors = if (accent == null) this else copy(
    brand = accent,
    brandBorder = Color(minOf(1f, accent.red * 1.15f + 0.05f), minOf(1f, accent.green * 1.15f + 0.05f), minOf(1f, accent.blue * 1.15f + 0.05f)),
)

/**
 * Thème des paramètres (`theme` de l'ancienne app) : Sombre et Clair de Fluxer, Noir AMOLED
 * (« Coal » de Fluxer), Fluxer Indigo et Minuit dans d'autres teintes, ou celui du système.
 */
fun themeColors(name: String, systemDark: Boolean, accentHex: String?): DColors {
    val base = when (name) {
        "light" -> fluxerLight()
        "amoled" -> fluxerDarkFamily(258f, 10f, 1f, 12f, hover = 0.04f)
        "fluxer" -> fluxerDarkFamily(242f, 38f, 7f, 26f)
        "midnight" -> fluxerDarkFamily(220f, 42f, 6f, 24f)
        "system" -> if (systemDark) fluxerDark() else fluxerLight()
        // saisonnier : ses propres couleurs, sans la couleur d'accent choisie
        "winter" -> return fluxerWinter()
        else -> fluxerDark()
    }
    val accent = accentHex?.trim()?.removePrefix("#")?.takeIf { it.length == 6 }?.toLongOrNull(16)?.let { Color(0xFF000000 or it) }
    return base.withAccent(accent?.takeIf { accentHex?.equals("#4641D9", ignoreCase = true) != true })
}

/** Fond de page du thème. */
fun Modifier.themeBackground(dc: DColors): Modifier = this.then(Modifier.background(dc.bgPrimary))

val LocalDc = staticCompositionLocalOf<DColors> { error("FluxerTheme manquant") }

/** Échelle du texte de l'aperçu (Paramètres › taille du texte). */
val LocalPreviewScale = staticCompositionLocalOf { 1f }

object Dc {
    val c: DColors @Composable get() = LocalDc.current
}

/** Bordure des conteneurs de Fluxer (`--background-modifier-accent`), plus fine qu'un trait de 1 dp. */
val BorderWidth = 0.75.dp

/** `--background-modifier-accent` : bordure des cartes, champs et séparateurs. */
val DColors.accent: Color get() = divider

/** `--background-modifier-accent-focus` : bordure d'un champ actif ou d'une carte survolée. */
val DColors.accentFocus: Color get() = divider.copy(alpha = (divider.alpha * 1.6f).coerceAtMost(1f))

/**
 * `--background-secondary-lighter` : fond de la liste des messages de Fluxer (ChannelMessages),
 * plus clair que `--background-primary`. C'est la surface 0,22 de l'échelle, celle de [DColors.bgFloating].
 */
val DColors.chat: Color get() = bgFloating

/** `--background-header-secondary` (surface 0,5 de l'échelle) : fond de la pastille d'un fil. */
val DColors.headerSecondaryBg: Color
    get() = if (dark) hueOf(bgTertiary).let { (h, s) -> hsl(h, s, lightnessOf(bgTertiary) + 2.09f) } else bgSecondaryAlt

/** `--brand-primary-light` (sombre : teinte de la marque, saturation 100 %, luminosité 84 %). */
val DColors.brandLight: Color get() = if (dark) hsl(hueOf(brand).first, 100f, 84f) else brand

/** Teinte et saturation HSL d'une couleur. */
fun hueOf(c: Color): Pair<Float, Float> {
    val max = maxOf(c.red, c.green, c.blue)
    val min = minOf(c.red, c.green, c.blue)
    val d = max - min
    if (d == 0f) return 0f to 0f
    val l = (max + min) / 2f
    val s = d / (1f - kotlin.math.abs(2f * l - 1f))
    val h = when (max) {
        c.red -> 60f * (((c.green - c.blue) / d) % 6f)
        c.green -> 60f * ((c.blue - c.red) / d + 2f)
        else -> 60f * ((c.red - c.green) / d + 4f)
    }
    return (if (h < 0) h + 360f else h) to s * 100f
}

/** Luminosité HSL (%) d'une couleur. */
fun lightnessOf(c: Color): Float = (maxOf(c.red, c.green, c.blue) + minOf(c.red, c.green, c.blue)) / 2f * 100f

/**
 * Formes : coins arrondis de Fluxer (--radius-sm 4 px, md 6, lg 8, xl 12, 2xl 16), aux noms
 * de DiscoAppHooks (qui utilisait des « squircles » façon Discord).
 */
object Shapes {
    val xs = RoundedCornerShape(4.dp)
    val sm = RoundedCornerShape(6.dp)
    val md = RoundedCornerShape(8.dp)
    val lg = RoundedCornerShape(12.dp)
    val xl = RoundedCornerShape(16.dp)
}

/** Police de Fluxer : Radio Canada Big (variable, graisses 400 à 700). */
@Composable
fun fluxerFont(): FontFamily = FontFamily(
    Font(Res.font.radio_canada_big, FontWeight.Normal),
    Font(Res.font.radio_canada_big, FontWeight.Medium),
    Font(Res.font.radio_canada_big, FontWeight.SemiBold),
    Font(Res.font.radio_canada_big, FontWeight.Bold),
)

@Composable
fun FluxerTheme(dc: DColors, previewScale: Float = 1f, fontFamily: FontFamily? = null, content: @Composable () -> Unit) {
    val scheme = if (dc.dark) {
        darkColorScheme(
            primary = dc.brand, onPrimary = dc.brandText,
            secondary = dc.btnSecondary, onSecondary = dc.header,
            background = dc.bgPrimary, onBackground = dc.text,
            surface = dc.bgSecondary, onSurface = dc.text,
            surfaceVariant = dc.bgTertiary, onSurfaceVariant = dc.muted,
            surfaceContainer = dc.bgFloating, surfaceContainerHigh = dc.bgFloating,
            surfaceContainerHighest = dc.bgSecondary, surfaceContainerLow = dc.bgSecondary,
            outline = dc.border, outlineVariant = dc.divider,
            error = dc.danger, onError = Color.White,
        )
    } else {
        lightColorScheme(
            primary = dc.brand, onPrimary = dc.brandText,
            secondary = dc.btnSecondary, onSecondary = dc.header,
            background = dc.bgPrimary, onBackground = dc.text,
            surface = dc.bgPrimary, onSurface = dc.text,
            surfaceVariant = dc.bgSecondary, onSurfaceVariant = dc.muted,
            surfaceContainer = dc.bgFloating, surfaceContainerHigh = dc.bgFloating,
            surfaceContainerHighest = dc.bgSecondary, surfaceContainerLow = dc.bgSecondary,
            outline = dc.border, outlineVariant = dc.divider,
            error = dc.danger, onError = Color.White,
        )
    }
    // ancienne interface : police du système (Roboto sur Android), comme l'ancienne app
    val font = fontFamily ?: fluxerFont()
    val base = TextStyle(color = dc.text, fontFamily = font)
    // Graisses de Fluxer : 600 pour les titres et boutons, 700 au plus (la police s'arrête à 700).
    val typography = remember(dc, font) {
        Typography(
            headlineSmall = base.copy(fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold, color = dc.header),
            titleLarge = base.copy(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold, color = dc.header),
            titleMedium = base.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = dc.header),
            titleSmall = base.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = dc.header),
            bodyLarge = base.copy(fontSize = 16.sp, lineHeight = 22.sp),
            bodyMedium = base.copy(fontSize = 14.sp, lineHeight = 18.sp),
            bodySmall = base.copy(fontSize = 12.sp, lineHeight = 16.sp, color = dc.muted),
            labelLarge = base.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
            labelMedium = base.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = dc.muted),
            labelSmall = base.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = dc.muted),
        )
    }
    val shapes = androidx.compose.material3.Shapes(
        extraSmall = Shapes.xs,
        small = Shapes.sm,
        medium = Shapes.md,
        large = Shapes.lg,
        extraLarge = Shapes.xl,
    )
    MaterialTheme(colorScheme = scheme, typography = typography, shapes = shapes) {
        CompositionLocalProvider(LocalDc provides dc, LocalPreviewScale provides previewScale, content = content)
    }
}
