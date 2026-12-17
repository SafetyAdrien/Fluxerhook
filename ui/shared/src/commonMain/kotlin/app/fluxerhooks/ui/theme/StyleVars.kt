package app.fluxerhooks.ui.theme

import app.fluxerhooks.ui.tr
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/*
 * « Couleurs et styles » (ancienne app : theme/css.ts) : variables par catégorie (couleurs et
 * tailles) et CSS avancé par catégorie, appliqués aux deux interfaces. Réglages : `themeVars`
 * (variables), `customCss` (CSS par catégorie), `customCssEnabled`.
 */

/** Variable : couleur ou taille ; cible une couleur de la palette, un réglage, ou une règle (sélecteur, propriété). */
data class StyleVar(
    val name: String,
    val label: String,
    val size: Boolean,
    val palette: String? = null,
    val setting: String? = null,
    val selector: String? = null,
    val prop: String? = null,
    val min: Float = 0f,
    val max: Float = 40f,
    val hint: String? = null,
)

data class StyleCategory(
    val key: String,
    val label: String,
    /** Icône Ionicons (ancienne app). */
    val icon: String,
    val section: String,
    /** Sélecteurs du CSS avancé, avec leur description. */
    val selectors: List<Pair<String, String>>,
    val example: String,
    val vars: List<StyleVar>,
)

val STYLE_CATEGORIES: List<StyleCategory> = listOf(
    StyleCategory(
        "essential", "Essentiel", "color-palette-outline", "Couleurs essentielles",
        listOf(),
        "",
        listOf(
            StyleVar("brand-primary", "Couleur principale", false, palette = null, setting = "accent", selector = null, prop = null, hint = "Boutons principaux, éléments actifs et liens d’action."),
            StyleVar("background-primary", "Fond principal", false, palette = "bg", setting = null, selector = null, prop = null, hint = "Avec un fond d’écran, tu ne verras pas cette couleur."),
            StyleVar("background-secondary", "Fond secondaire", false, palette = "bgAlt", setting = null, selector = null, prop = null, hint = "Barre supérieure de l’éditeur."),
            StyleVar("background-surface", "Conteneurs", false, palette = "surface", setting = null, selector = null, prop = null),
            StyleVar("background-input", "Champs et boutons", false, palette = "surface2", setting = null, selector = null, prop = null),
            StyleVar("border-color", "Bordures", false, palette = "border", setting = null, selector = null, prop = null),
            StyleVar("text-primary", "Texte principal", false, palette = "text", setting = null, selector = null, prop = null),
            StyleVar("text-muted", "Texte secondaire", false, palette = "textMuted", setting = null, selector = null, prop = null),
            StyleVar("chat-background", "Fond de l’aperçu", false, palette = "preview", setting = null, selector = null, prop = null, hint = "Le fond derrière les messages, comme un salon Fluxer."),
            StyleVar("embed-background", "Fond des embeds", false, palette = "embedBg", setting = null, selector = null, prop = null),
            StyleVar("text-link", "Liens", false, palette = "link", setting = null, selector = null, prop = null),
            StyleVar("mention-background", "Fond des mentions", false, palette = "mentionBg", setting = null, selector = null, prop = null),
            StyleVar("mention-text", "Texte des mentions", false, palette = "mentionText", setting = null, selector = null, prop = null),
            StyleVar("radius", "Arrondi général", true, palette = null, setting = "radius", selector = null, prop = null, min = 4f, max = 20f, hint = "Coins de tous les conteneurs et boutons."),
        ),
    ),
    StyleCategory(
        "layout", "Structure", "grid-outline", "Structure de l’application",
        listOf("app" to "Fond général de l’application", "header" to "Barre supérieure", "sheet" to "Fenêtres modales (paramètres, JSON…)"),
        "header {\n  background: #101018;\n  border-bottom-width: 0;\n}",
        listOf(
            StyleVar("app-background", "Fond de l’application", false, palette = null, setting = null, selector = "app", prop = "backgroundColor"),
            StyleVar("header-background", "Barre supérieure", false, palette = null, setting = null, selector = "header", prop = "backgroundColor"),
            StyleVar("sheet-background", "Fenêtres", false, palette = null, setting = null, selector = "sheet", prop = "backgroundColor", hint = "Paramètres, profil, JSON…"),
        ),
    ),
    StyleCategory(
        "components", "Composants", "cube-outline", "Composants",
        listOf("box" to "Conteneurs (boxes repliables)", "box-nested" to "Conteneurs imbriqués", "button" to "Tous les boutons", "button-primary" to "Boutons principaux", "chip" to "Pastilles (tags…)", "segmented" to "Sélecteurs à onglets"),
        "box {\n  border-width: 1px;\n  border-color: #4641D9;\n}\nbutton-primary {\n  border-radius: 999px;\n}",
        listOf(
            StyleVar("box-background", "Conteneurs", false, palette = null, setting = null, selector = "box", prop = "backgroundColor"),
            StyleVar("box-border", "Bordure des conteneurs", false, palette = null, setting = null, selector = "box", prop = "borderColor"),
            StyleVar("box-radius", "Arrondi des conteneurs", true, palette = null, setting = null, selector = "box", prop = "borderRadius", min = 0f, max = 32f),
            StyleVar("box-nested-background", "Conteneurs imbriqués", false, palette = null, setting = null, selector = "box-nested", prop = "backgroundColor"),
            StyleVar("button-background", "Boutons", false, palette = null, setting = null, selector = "button", prop = "backgroundColor"),
            StyleVar("button-radius", "Arrondi des boutons", true, palette = null, setting = null, selector = "button", prop = "borderRadius", min = 0f, max = 999f),
            StyleVar("button-primary-background", "Boutons principaux", false, palette = null, setting = null, selector = "button-primary", prop = "backgroundColor"),
            StyleVar("chip-background", "Pastilles", false, palette = null, setting = null, selector = "chip", prop = "backgroundColor"),
            StyleVar("segmented-background", "Sélecteurs à onglets", false, palette = null, setting = null, selector = "segmented", prop = "backgroundColor"),
        ),
    ),
    StyleCategory(
        "text", "Texte", "text-outline", "Texte",
        listOf("title" to "Titres des boxes", "subtitle" to "Sous-titres des boxes", "label" to "Libellés des champs et sections", "button-text" to "Texte des boutons"),
        "title {\n  letter-spacing: 0.5px;\n  text-transform: uppercase;\n}\nlabel {\n  color: #A9A9D6;\n}",
        listOf(
            StyleVar("title-color", "Titres", false, palette = null, setting = null, selector = "title", prop = "color"),
            StyleVar("title-size", "Taille des titres", true, palette = null, setting = null, selector = "title", prop = "fontSize", min = 10f, max = 28f),
            StyleVar("subtitle-color", "Sous-titres", false, palette = null, setting = null, selector = "subtitle", prop = "color"),
            StyleVar("label-color", "Libellés", false, palette = null, setting = null, selector = "label", prop = "color"),
            StyleVar("button-text-color", "Texte des boutons", false, palette = null, setting = null, selector = "button-text", prop = "color"),
        ),
    ),
    StyleCategory(
        "inputs", "Champs", "create-outline", "Champs de saisie",
        listOf("input" to "Zone de saisie", "input-text" to "Texte saisi"),
        "input {\n  border-width: 1px;\n  border-color: #35356A;\n}\ninput-text {\n  font-size: 16px;\n}",
        listOf(
            StyleVar("input-background", "Fond des champs", false, palette = null, setting = null, selector = "input", prop = "backgroundColor"),
            StyleVar("input-border", "Bordure des champs", false, palette = null, setting = null, selector = "input", prop = "borderColor"),
            StyleVar("input-radius", "Arrondi des champs", true, palette = null, setting = null, selector = "input", prop = "borderRadius", min = 0f, max = 32f),
            StyleVar("input-text-color", "Texte saisi", false, palette = null, setting = null, selector = "input-text", prop = "color"),
            StyleVar("input-text-size", "Taille du texte saisi", true, palette = null, setting = null, selector = "input-text", prop = "fontSize", min = 11f, max = 24f),
        ),
    ),
    StyleCategory(
        "preview", "Aperçu", "eye-outline", "Aperçu des messages",
        listOf("preview" to "Fond de l’aperçu", "message" to "Chaque message", "message-name" to "Nom de l’auteur", "message-text" to "Texte des messages", "embed" to "Cartes d’embed"),
        "preview {\n  background: #0B0B12;\n}\nembed {\n  border-radius: 12px;\n}",
        listOf(
            StyleVar("preview-background", "Fond de l’aperçu", false, palette = null, setting = null, selector = "preview", prop = "backgroundColor"),
            StyleVar("message-name-color", "Nom de l’auteur", false, palette = null, setting = null, selector = "message-name", prop = "color"),
            StyleVar("text-chat", "Texte des messages", false, palette = null, setting = null, selector = "message-text", prop = "color"),
            StyleVar("embed-card-background", "Cartes d’embed", false, palette = null, setting = null, selector = "embed", prop = "backgroundColor"),
        ),
    ),
)

val STYLE_VARS: Map<String, StyleVar> = STYLE_CATEGORIES.flatMap { it.vars }.associateBy { it.name }

/** Règles de style : sélecteur → propriété → valeur (couleur « #… » ou nombre). */
class StyleRules(val rules: Map<String, Map<String, String>> = emptyMap()) {
    fun color(selector: String, prop: String = "backgroundColor"): Color? = rules[selector]?.get(prop)?.let { cssColor(it) }
    fun size(selector: String, prop: String): Float? = rules[selector]?.get(prop)?.removeSuffix("px")?.trim()?.toFloatOrNull()
    val isEmpty get() = rules.isEmpty()
}

/** Règles en vigueur (vide : thème d'origine). */
val LocalStyleRules = staticCompositionLocalOf { StyleRules() }

private val ALIASES = mapOf("background" to "backgroundColor", "background-color" to "backgroundColor", "border" to "borderWidth", "radius" to "borderRadius")
private val NUMERIC = setOf("borderRadius", "borderWidth", "fontSize", "lineHeight", "letterSpacing", "opacity")
private val STRINGS = setOf("backgroundColor", "color", "borderColor", "fontWeight")

private fun camel(s: String) = s.trim().replace(Regex("-([a-z])")) { it.groupValues[1].uppercase() }

/** Lit du CSS simple (`sélecteur { propriété: valeur; }`) ; renvoie les règles et les erreurs. */
fun parseCss(src: String): Pair<Map<String, Map<String, String>>, List<String>> {
    val rules = mutableMapOf<String, MutableMap<String, String>>()
    val errors = mutableListOf<String>()
    val clean = src.replace(Regex("/\\*[\\s\\S]*?\\*/"), "")
    var consumed = 0
    for (m in Regex("([a-z0-9\\-,\\s]+)\\{([^}]*)\\}", RegexOption.IGNORE_CASE).findAll(clean)) {
        consumed += m.value.length
        val selectors = m.groupValues[1].split(",").map { it.trim() }.filter { it.isNotEmpty() }
        val style = mutableMapOf<String, String>()
        for (decl in m.groupValues[2].split(";")) {
            val d = decl.trim()
            if (d.isEmpty()) continue
            val i = d.indexOf(':')
            if (i < 0) { errors += tr("« {0} » : il manque « : »", "0" to d); continue }
            val raw = d.substring(0, i).trim().lowercase()
            val value = d.substring(i + 1).trim().removeSuffix("!important").trim()
            val prop = ALIASES[raw] ?: camel(raw)
            when (prop) {
                in NUMERIC -> value.removeSuffix("px").trim().toFloatOrNull()?.let { style[prop] = it.toString() } ?: run { errors += tr("{0} : valeur numérique attendue ({1})", "0" to raw, "1" to value) }
                in STRINGS -> style[prop] = value
                else -> errors += tr("propriété non prise en charge : {0}", "0" to raw)
            }
        }
        for (sel in selectors) rules.getOrPut(sel) { mutableMapOf() }.putAll(style)
    }
    if (clean.isNotBlank() && consumed == 0) errors += "Aucune règle valide : utilise la forme  sélecteur { propriété: valeur; }"
    return rules to errors
}

private fun value(v: Any?): String? = (v as? JsonPrimitive)?.content?.trim()?.takeIf { it.isNotEmpty() }

/** Règles des réglages : variables (avec une cible sélecteur) puis CSS avancé (qui l'emporte). */
fun styleRules(settings: JsonObject): StyleRules {
    if ((settings["customCssEnabled"] as? JsonPrimitive)?.content == "false") return StyleRules()
    val out = mutableMapOf<String, MutableMap<String, String>>()
    (settings["themeVars"] as? JsonObject)?.forEach { (name, raw) ->
        val v = STYLE_VARS[name] ?: return@forEach
        val sel = v.selector ?: return@forEach
        val prop = v.prop ?: return@forEach
        val value = value(raw) ?: return@forEach
        if (!v.size && cssColor(value) == null) return@forEach
        out.getOrPut(sel) { mutableMapOf() }[prop] = value
    }
    (settings["customCss"] as? JsonObject)?.forEach { (_, raw) ->
        val (rules, _) = parseCss(value(raw) ?: return@forEach)
        rules.forEach { (sel, props) -> out.getOrPut(sel) { mutableMapOf() }.putAll(props) }
    }
    return StyleRules(out)
}

/** Variables au format `:root { --nom: valeur; }` (partager un thème). */
fun varsToCssText(vars: JsonObject): String =
    ":root {\n" + vars.mapNotNull { (n, raw) -> val d = STYLE_VARS[n] ?: return@mapNotNull null; val v = value(raw) ?: return@mapNotNull null; "  --$n: " + (if (d.size) "${v}px" else v) + ";" }.joinToString("\n") + "\n}"

/** Lit des variables `--nom: valeur` collées (thème partagé). */
fun parseCssVars(text: String): Map<String, JsonPrimitive> {
    val out = mutableMapOf<String, JsonPrimitive>()
    for (m in Regex("--([a-z0-9-]+)\\s*:\\s*([^;}\\n]+)", RegexOption.IGNORE_CASE).findAll(text)) {
        val d = STYLE_VARS[m.groupValues[1].lowercase()] ?: continue
        val raw = m.groupValues[2].trim()
        if (d.size) raw.removeSuffix("px").trim().toFloatOrNull()?.let { out[d.name] = JsonPrimitive(it) }
        else if (cssColor(raw) != null) out[d.name] = JsonPrimitive(raw.uppercase())
    }
    return out
}

/** Fonds de l'interface actuelle d'après les règles (application, fenêtres). */
fun DColors.withRules(r: StyleRules): DColors =
    if (r.isEmpty) this else copy(bgPrimary = r.color("app") ?: bgPrimary, bgFloating = r.color("sheet") ?: bgFloating)

/** Aperçu des messages : fond, nom de l'auteur, texte et cartes d'embed d'après les règles. */
@Composable
fun PreviewStyle(content: @Composable () -> Unit) {
    val r = LocalStyleRules.current
    val bg = r.color("preview")
    val name = r.color("message-name", "color")
    val text = r.color("message-text", "color")
    val embed = r.color("embed")
    if (bg == null && name == null && text == null && embed == null) { content(); return }
    val dc = Dc.c
    CompositionLocalProvider(
        LocalDc provides dc.copy(bgFloating = bg ?: dc.bgFloating, header = name ?: dc.header, text = text ?: dc.text, embedBg = embed ?: dc.embedBg),
        content = content,
    )
}
