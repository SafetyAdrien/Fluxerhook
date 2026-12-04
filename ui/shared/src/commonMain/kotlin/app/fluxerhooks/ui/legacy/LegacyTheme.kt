package app.fluxerhooks.ui.legacy

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalDensity
import app.fluxerhooks.ui.res.Res
import app.fluxerhooks.ui.res.ionicons_legacy
import app.fluxerhooks.ui.res.materialcommunityicons_legacy
import app.fluxerhooks.ui.theme.DColors
import org.jetbrains.compose.resources.Font
import kotlin.math.max
import kotlin.math.roundToInt

/*
 * Ancienne interface (FluxerHooks-Mobile beta-0.0.17, React Native) : ses palettes, ses mesures
 * (src/theme/themes.ts, src/state/settings.tsx) et ses icônes (Ionicons, Material Community).
 * Choisie dans Paramètres › Apparence ; Android seulement.
 */

/** Réglage : « new » (interface actuelle) ou « legacy » (ancienne interface). */
const val UI_STYLE_SETTING = "uiStyle"

data class LegacyPalette(
    val name: String,
    val dark: Boolean,
    val bg: Color,
    val bgAlt: Color,
    val surface: Color,
    val surface2: Color,
    val border: Color,
    val text: Color,
    val textMuted: Color,
    val textFaint: Color,
    val preview: Color,
    val embedBg: Color,
    val codeBg: Color,
    val mentionBg: Color,
    val mentionText: Color,
    val link: Color,
    val danger: Color,
    val success: Color,
    val warning: Color,
)

private fun c(hex: Long) = Color(0xFF000000 or hex)

val LEGACY_PALETTES: Map<String, LegacyPalette> = listOf(
    LegacyPalette(
        "dark", true, c(0x16171B), c(0x1C1D22), c(0x222329), c(0x2B2C33), c(0x34353D), c(0xECEDF2), c(0xA3A6B1), c(0x70737E),
        c(0x1E1F24), c(0x26272D), c(0x15161A), Color(88, 101, 242, 64), c(0xC9CDFB), c(0x00A8FC), c(0xF0475B), c(0x2DC770), c(0xF0B232),
    ),
    LegacyPalette(
        "light", false, c(0xF2F3F7), c(0xFFFFFF), c(0xFFFFFF), c(0xEDEEF2), c(0xDCDEE5), c(0x17181C), c(0x5A5E6B), c(0x8C909C),
        c(0xFFFFFF), c(0xF3F4F7), c(0xEAEBEF), Color(88, 101, 242, 38), c(0x3C46C9), c(0x006CE7), c(0xD92C40), c(0x1F9D55), c(0xC98A0B),
    ),
    LegacyPalette(
        "amoled", true, c(0x000000), c(0x08080A), c(0x0F0F12), c(0x18181C), c(0x24242A), c(0xF2F2F5), c(0xA0A0AA), c(0x6A6A74),
        c(0x050506), c(0x121215), c(0x0B0B0D), Color(88, 101, 242, 64), c(0xC9CDFB), c(0x2DB4FF), c(0xFF4D61), c(0x30D679), c(0xFFC23D),
    ),
    LegacyPalette(
        "fluxer", true, c(0x12122A), c(0x181838), c(0x1F1F45), c(0x292955), c(0x35356A), c(0xEEEEFF), c(0xA9A9D6), c(0x7474A8),
        c(0x17173A), c(0x22224A), c(0x101026), Color(124, 120, 255, 77), c(0xD4D2FF), c(0x7DB7FF), c(0xFF5A72), c(0x3DDC97), c(0xFFC857),
    ),
    LegacyPalette(
        "midnight", true, c(0x0B1220), c(0x0F1829), c(0x152036), c(0x1C2943), c(0x263553), c(0xE6EDF7), c(0x9AA9C2), c(0x677792),
        c(0x111B2E), c(0x172339), c(0x0A111E), Color(56, 139, 253, 64), c(0xBFD8FF), c(0x58A6FF), c(0xF85166), c(0x3FB950), c(0xD29922),
    ),
).associateBy { it.name }

/** `shade` de l'ancienne app : vers le noir (< 0) ou le blanc (> 0). */
internal fun shade(color: Color, amount: Float): Color {
    val t = if (amount < 0) 0f else 1f
    val p = kotlin.math.abs(amount)
    return Color((t - color.red) * p + color.red, (t - color.green) * p + color.green, (t - color.blue) * p + color.blue)
}

/** `readableOn` : texte noir ou blanc sur une couleur. */
internal fun readableOn(color: Color): Color {
    val l = (color.red * 299 + color.green * 587 + color.blue * 114) * 255 / 1000
    return if (l > 150) c(0x111214) else Color.White
}

/** Le `theme` de l'ancienne app (buildTheme) : palette, accent, arrondis, espacements. */
class LegacyTokens(
    val palette: LegacyPalette,
    val accent: Color,
    radiusPx: Int,
    compact: Boolean,
    /** Opacité des surfaces sur un fond d'écran (null : pas de fond d'écran). */
    private val wallpaperOpacity: Float?,
) {
    private fun a(c: Color) = if (wallpaperOpacity != null) c.copy(alpha = wallpaperOpacity) else c
    val dark = palette.dark
    val bg = if (wallpaperOpacity != null) Color.Transparent else palette.bg
    val bgAlt = a(palette.bgAlt)
    val surface = a(palette.surface)
    val surface2 = a(palette.surface2)
    val preview = a(palette.preview)
    val embedBg = a(palette.embedBg)
    val border = palette.border
    val text = palette.text
    val textMuted = palette.textMuted
    val textFaint = palette.textFaint
    val danger = palette.danger
    val success = palette.success
    val warning = palette.warning
    val link = palette.link
    val accentSoft = accent.copy(alpha = if (dark) 0.22f else 0.14f)
    val accentPressed = shade(accent, -0.15f)
    val onAccent = readableOn(accent)
    val radius: Dp = radiusPx.dp
    val radiusSm: Dp = max(4, (radiusPx * 0.6f).roundToInt()).dp
    val gap: Dp = (if (compact) 8 else 12).dp
    val pad: Dp = (if (compact) 10 else 14).dp
}

/** Présent seulement dans l'ancienne interface : les widgets communs prennent alors l'ancien style. */
val LocalLegacy = staticCompositionLocalOf<LegacyTokens?> { null }

/** Thème de l'ancienne app d'après les réglages (mêmes clés que l'ancienne app). */
fun legacyTokens(
    theme: String, systemDark: Boolean, accentHex: String, radius: Double, density: String, wallpaperOpacity: Float?,
    /** Variables de « Couleurs et styles » (null : désactivées). */
    vars: kotlinx.serialization.json.JsonObject? = null,
): LegacyTokens {
    val name = if (theme == "system") (if (systemDark) "dark" else "light") else theme
    var palette = LEGACY_PALETTES[name] ?: LEGACY_PALETTES.getValue("dark")
    fun v(n: String) = (vars?.get(n) as? kotlinx.serialization.json.JsonPrimitive)?.content?.trim()?.takeIf { it.isNotEmpty() }
    fun col(n: String) = v(n)?.let { app.fluxerhooks.ui.theme.cssColor(it) }
    // couleurs essentielles : elles remplacent celles de la palette (ancienne app : paletteOverrides)
    palette = palette.copy(
        bg = col("background-primary") ?: palette.bg,
        bgAlt = col("background-secondary") ?: palette.bgAlt,
        surface = col("background-surface") ?: palette.surface,
        surface2 = col("background-input") ?: palette.surface2,
        border = col("border-color") ?: palette.border,
        text = col("text-primary") ?: palette.text,
        textMuted = col("text-muted") ?: palette.textMuted,
        preview = col("chat-background") ?: palette.preview,
        embedBg = col("embed-background") ?: palette.embedBg,
        link = col("text-link") ?: palette.link,
        mentionBg = col("mention-background") ?: palette.mentionBg,
        mentionText = col("mention-text") ?: palette.mentionText,
    )
    val accent = col("brand-primary") ?: accentHex.removePrefix("#").takeIf { it.length == 6 }?.toLongOrNull(16)?.let { c(it) } ?: c(0x4641D9)
    val r = v("radius")?.removeSuffix("px")?.toDoubleOrNull() ?: radius
    return LegacyTokens(palette, accent, r.roundToInt().coerceIn(0, 28), density == "compact", wallpaperOpacity)
}

/**
 * Couleurs des widgets communs dans l'ancienne interface : celles de la palette ancienne, pour que
 * tout ce qui est partagé (feuilles, menus, sélecteurs) garde l'ancien aspect.
 */
fun LegacyTokens.dcolors(base: DColors): DColors = base.copy(
    dark = dark,
    bgPrimary = bg,
    bgSecondary = surface,
    bgSecondaryAlt = surface2,
    bgTertiary = surface2,
    bgFloating = palette.bgAlt,
    hover = text.copy(alpha = 0.05f),
    selected = accentSoft,
    input = surface2,
    border = border,
    divider = border,
    text = text,
    muted = textMuted,
    header = text,
    headerSecondary = text,
    interactive = textMuted,
    interactiveActive = text,
    link = link,
    brand = accent,
    brandBorder = accent,
    brandText = onAccent,
    btnSecondary = surface2,
    btnSuccess = success,
    btnDanger = danger,
    mentionBg = palette.mentionBg,
    mentionText = palette.mentionText,
    codeBg = palette.codeBg,
    embedBg = embedBg,
    embedBorder = border,
    danger = danger,
    warning = warning,
    positive = success,
    composer = surface2,
    opaqueBg = palette.bg,
)

/* ── icônes ─────────────────────────────────────────────────────────────── */

@Composable
private fun ioniconsFont() = FontFamily(Font(Res.font.ionicons_legacy))

@Composable
private fun mciFont() = FontFamily(Font(Res.font.materialcommunityicons_legacy))

/**
 * Icône de l'ancienne app par son nom (`chevron-down`, `eye-outline`…) : Ionicons, ou Material
 * Community avec [mci]. Même police et mêmes glyphes que l'ancienne app.
 */
@Composable
fun LIcon(name: String, size: Dp, color: Color, modifier: Modifier = Modifier, mci: Boolean = false) {
    val code = (if (mci) MCI else IONICONS)[name] ?: return
    // police d'icônes : taille en dp (jamais agrandie par la taille du texte)
    val fontSize = with(LocalDensity.current) { size.toSp() }
    androidx.compose.foundation.layout.Box(modifier.size(size), contentAlignment = androidx.compose.ui.Alignment.Center) {
        Text(
            codepointString(code),
            color = color,
            style = TextStyle(
                fontFamily = if (mci) mciFont() else ioniconsFont(),
                fontSize = fontSize,
                lineHeight = fontSize,
                textAlign = TextAlign.Center,
                lineHeightStyle = androidx.compose.ui.text.style.LineHeightStyle(
                    androidx.compose.ui.text.style.LineHeightStyle.Alignment.Center,
                    androidx.compose.ui.text.style.LineHeightStyle.Trim.Both,
                ),
            ),
        )
    }
}

/** Un point de code en texte (les icônes Material Community sont hors du plan de base). */
private fun codepointString(code: Int): String =
    if (code < 0x10000) code.toChar().toString()
    else (code - 0x10000).let { v -> charArrayOf(((v shr 10) + 0xD800).toChar(), ((v and 0x3FF) + 0xDC00).toChar()).concatToString() }
