package app.fluxerhooks.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.fluxerhooks.ui.BtnKind
import app.fluxerhooks.ui.ColorPickerDialog
import app.fluxerhooks.ui.DButton
import app.fluxerhooks.ui.DField
import app.fluxerhooks.ui.DSwitch
import app.fluxerhooks.ui.Hint
import app.fluxerhooks.ui.Ic
import app.fluxerhooks.ui.IconAction
import app.fluxerhooks.ui.LocalSettings
import app.fluxerhooks.ui.LocalToast
import app.fluxerhooks.ui.Segmented
import app.fluxerhooks.ui.SettingsGroup
import app.fluxerhooks.ui.SettingsRow
import app.fluxerhooks.ui.legacy.LegacyBox
import app.fluxerhooks.ui.legacy.LocalLegacy
import app.fluxerhooks.ui.theme.Dc
import app.fluxerhooks.ui.theme.STYLE_CATEGORIES
import app.fluxerhooks.ui.theme.StyleVar
import app.fluxerhooks.ui.theme.Shapes
import app.fluxerhooks.ui.theme.cssColor
import app.fluxerhooks.ui.theme.parseCss
import app.fluxerhooks.ui.theme.parseCssVars
import app.fluxerhooks.ui.theme.varsToCssText
import app.fluxerhooks.ui.tr
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/*
 * « Couleurs et styles » (ancienne app : CssEditorSheet.tsx), dans les deux interfaces : variables
 * par catégorie, CSS avancé par catégorie, partage du thème.
 */

/** Une partie de l'éditeur : boîte de l'ancienne app, ou groupe des paramètres actuels. */
@Composable
private fun Group(title: String, icon: String?, subtitle: String? = null, content: @Composable ColumnScope.() -> Unit) {
    if (LocalLegacy.current != null) LegacyBox(title, icon = icon, subtitle = subtitle, content = content)
    // bureau : les titres des parties restent (ils distinguent variables, CSS et partage)
    else androidx.compose.runtime.CompositionLocalProvider(app.fluxerhooks.ui.LocalHideGroupTitles provides false) {
        SettingsGroup(title) { Column(Modifier.padding(vertical = 4.dp)) { content() } }
    }
}

/** Couleur ou taille d'origine d'une variable (thème en cours). */
@Composable
private fun defaultColor(v: StyleVar): Color {
    val dc = Dc.c
    val lg = LocalLegacy.current
    val p = lg?.palette
    return when (v.name) {
        "brand-primary", "button-primary-background" -> lg?.accent ?: dc.brand
        "background-primary", "app-background", "sheet-background" -> p?.bg ?: dc.bgPrimary
        "background-secondary", "header-background" -> p?.bgAlt ?: dc.bgSecondaryAlt
        "background-surface", "box-background" -> p?.surface ?: dc.bgSecondary
        "background-input", "box-nested-background", "button-background", "chip-background", "segmented-background", "input-background" -> p?.surface2 ?: dc.input
        "border-color", "box-border", "input-border" -> p?.border ?: dc.divider
        "text-muted", "subtitle-color", "label-color" -> p?.textMuted ?: dc.muted
        "chat-background", "preview-background" -> p?.preview ?: dc.bgFloating
        "embed-background", "embed-card-background" -> p?.embedBg ?: dc.embedBg
        "text-link" -> p?.link ?: dc.link
        "mention-background" -> p?.mentionBg ?: dc.mentionBg
        "mention-text" -> p?.mentionText ?: dc.mentionText
        else -> p?.text ?: dc.text
    }
}

@Composable
private fun defaultSize(v: StyleVar): Float {
    val lg = LocalLegacy.current
    val s = LocalSettings.current
    return when (v.name) {
        "radius", "box-radius" -> lg?.radius?.value ?: (s?.num("radius", 12.0)?.toFloat() ?: 8f)
        "button-radius", "input-radius" -> lg?.radiusSm?.value ?: 8f
        "title-size", "input-text-size" -> 15f
        else -> v.min
    }
}

private fun hex(c: Color): String {
    val rgb = ((c.red * 255).toInt() shl 16) or ((c.green * 255).toInt() shl 8) or (c.blue * 255).toInt()
    val a = (c.alpha * 255).toInt()
    return "#" + rgb.toString(16).padStart(6, '0').uppercase() + if (a < 255) a.toString(16).padStart(2, '0').uppercase() else ""
}

@Composable
fun StyleEditor(onDone: (() -> Unit)? = null) {
    val s = LocalSettings.current ?: return
    val dc = Dc.c
    val lg = LocalLegacy.current
    val toast = LocalToast.current
    val clip = LocalClipboardManager.current
    val vars = (s.json["themeVars"] as? JsonObject) ?: JsonObject(emptyMap())
    val sheets = (s.json["customCss"] as? JsonObject) ?: JsonObject(emptyMap())
    val enabled = s.bool("customCssEnabled", true)
    var cat by remember { mutableStateOf("essential") }
    val category = STYLE_CATEGORIES.first { it.key == cat }
    var editing by remember { mutableStateOf<StyleVar?>(null) }
    fun setVar(name: String, value: JsonPrimitive?) = s.patch("themeVars" to JsonObject(if (value == null) vars - name else vars + (name to value)))

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Group("Couleurs et styles", "color-palette-outline") {
            DSwitch("Activer la personnalisation", enabled, { s.patch("customCssEnabled" to JsonPrimitive(it)) }, subtitle = "Désactivé : le thème choisi s'affiche tel quel")
            Segmented(STYLE_CATEGORIES.map { it.key to it.label }, cat, { cat = it })
        }
        Group(category.section, category.icon) {
            for (v in category.vars) {
                val raw = (vars[v.name] as? JsonPrimitive)?.content?.trim()?.takeIf { it.isNotEmpty() }
                if (v.size) {
                    val n = raw?.removeSuffix("px")?.toFloatOrNull()
                    val shown = n ?: defaultSize(v)
                    SettingsRow(
                        v.label, subtitle = v.hint ?: if (n == null) "Valeur du thème" else null,
                        trailing = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (n != null) IconAction(Ic.Close, "Rétablir", { setVar(v.name, null) }, size = 32.dp)
                                IconAction(Ic.Down, tr("Diminuer : {0}", "0" to tr(v.label)), { setVar(v.name, JsonPrimitive((shown - 1).coerceIn(v.min, v.max).toInt())) }, size = 32.dp)
                                Text("${shown.toInt()} px", color = lg?.accent ?: dc.header, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.widthIn(min = 44.dp))
                                IconAction(Ic.Up, tr("Augmenter : {0}", "0" to tr(v.label)), { setVar(v.name, JsonPrimitive((shown + 1).coerceIn(v.min, v.max).toInt())) }, size = 32.dp)
                            }
                        },
                    )
                } else {
                    val custom = raw?.let { cssColor(it) }
                    val shown = custom ?: defaultColor(v)
                    SettingsRow(
                        v.label, subtitle = if (custom != null) raw else v.hint ?: "Couleur du thème",
                        onClick = { editing = v },
                        trailing = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (custom != null) IconAction(Ic.Close, "Rétablir", { setVar(v.name, null) }, size = 32.dp)
                                Box(Modifier.size(28.dp).clip(Shapes.sm).background(shown).border(1.dp, lg?.border ?: dc.divider, Shapes.sm))
                            }
                        },
                    )
                }
            }
        }
        if (category.selectors.isNotEmpty()) {
            val saved = (sheets[category.key] as? JsonPrimitive)?.content.orEmpty()
            var src by remember(category.key, saved) { mutableStateOf(saved) }
            val (rules, errors) = remember(src) { parseCss(src) }
            Group(
                "CSS avancé", "code-slash-outline",
                subtitle = if (saved.isNotBlank()) tr("{0} règle(s) active(s)", "0" to parseCss(saved).first.size) else "Sélecteurs et propriétés",
            ) {
                for ((name, description) in category.selectors) SettingsRow(name, subtitle = description)
                DField(src, { src = it }, null, singleLine = false, minLines = 5, monospace = true, placeholder = category.example)
                if (src.isNotBlank()) {
                    if (errors.isNotEmpty()) Hint(errors.joinToString("\n"), color = lg?.danger ?: dc.danger)
                    else Hint(tr("{0} règle(s) valide(s)", "0" to rules.size))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DButton("Exemple", { src = category.example }, icon = Ic.Sparkle, kind = BtnKind.SECONDARY, small = true)
                    DButton(
                        if (src != saved) "Appliquer" else "Appliqué",
                        { s.patch("customCss" to JsonObject(if (src.isBlank()) sheets - category.key else sheets + (category.key to JsonPrimitive(src)))); toast(tr("Styles appliqués")) },
                        icon = Ic.Check, small = true, enabled = src != saved,
                    )
                }
            }
        }
        Group("Partager le thème", "share-social-outline", subtitle = "Variables au format CSS :root") {
            Hint("Copie tes variables pour les partager, ou colle celles d'un autre thème.")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DButton("Copier les variables", { clip.setText(AnnotatedString(varsToCssText(vars))); toast(tr("Variables copiées")) }, icon = Ic.Duplicate, kind = BtnKind.SECONDARY, small = true, enabled = vars.isNotEmpty())
                DButton("Coller des variables", {
                    val pasted = parseCssVars(clip.getText()?.text.orEmpty())
                    if (pasted.isEmpty()) toast(tr("Aucune variable reconnue dans le presse-papiers."))
                    else { s.patch("themeVars" to JsonObject(vars + pasted)); toast(tr("{0} variable(s) appliquée(s)", "0" to pasted.size)) }
                }, icon = Ic.Paste, kind = BtnKind.SECONDARY, small = true)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DButton(
                "Réinitialiser la section", {
                    s.patch(
                        "themeVars" to JsonObject(vars - category.vars.map { it.name }.toSet()),
                        "customCss" to JsonObject(sheets - category.key),
                    )
                },
                icon = Ic.Reset, kind = BtnKind.SECONDARY, modifier = if (onDone != null) Modifier.weight(1f) else Modifier.fillMaxWidth(),
            )
            if (onDone != null) DButton("Terminé", onDone, icon = Ic.Check, modifier = Modifier.weight(1f))
        }
    }
    editing?.let { v ->
        val start = (vars[v.name] as? JsonPrimitive)?.content?.let { cssColor(it) } ?: defaultColor(v)
        val argb = (start.alpha * 255).toLong() shl 24 or ((start.red * 255).toLong() shl 16) or ((start.green * 255).toLong() shl 8) or (start.blue * 255).toLong()
        ColorPickerDialog(
            argb, withAlpha = true, onDismiss = { editing = null },
            onPick = { c ->
                if (c != null) setVar(v.name, JsonPrimitive(hex(Color(c.toInt()))))
                editing = null
            },
        )
    }
}
