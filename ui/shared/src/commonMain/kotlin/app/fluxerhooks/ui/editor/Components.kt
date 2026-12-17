// Composants des messages, repris de DiscoAppHooks (ui/ComponentEditors.kt) dans l'apparence de
// Fluxer : rangées de boutons et menus déroulants (message classique) et Components V2 (conteneurs,
// sections, textes, galeries, séparateurs, fichiers). Même place, même disposition, mêmes boîtes.
//
// Fluxer prépare ces composants : on les ajoute, on les range, on les voit dans l'aperçu, mais une
// boîte ouverte montre son contenu flouté sous « Coming Soon » (rien ne part encore vers Fluxer).
@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.fluxerhooks.ui.editor

import app.fluxerhooks.ui.issueAnchor

import app.fluxerhooks.ui.hand

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.fluxerhooks.ui.AddRow
import app.fluxerhooks.ui.BtnKind
import app.fluxerhooks.ui.DBox
import app.fluxerhooks.ui.DButton
import app.fluxerhooks.ui.DField
import app.fluxerhooks.ui.DMenu
import app.fluxerhooks.ui.DMenuItem
import app.fluxerhooks.ui.DSelect
import app.fluxerhooks.ui.DSwitch
import app.fluxerhooks.ui.FieldLabel
import app.fluxerhooks.ui.Hint
import app.fluxerhooks.ui.Ic
import app.fluxerhooks.ui.IconAction
import app.fluxerhooks.ui.ItemActions
import app.fluxerhooks.ui.LocalLocked
import app.fluxerhooks.ui.MdLevel
import app.fluxerhooks.ui.MenuDivider
import app.fluxerhooks.ui.Native
import app.fluxerhooks.ui.PathField
import app.fluxerhooks.ui.ReorderBoxes
import app.fluxerhooks.ui.SectionTitle
import app.fluxerhooks.ui.Segmented
import app.fluxerhooks.ui.arr
import app.fluxerhooks.ui.bool
import app.fluxerhooks.ui.child
import app.fluxerhooks.ui.int
import app.fluxerhooks.ui.issueAt
import app.fluxerhooks.ui.long
import app.fluxerhooks.ui.str
import app.fluxerhooks.ui.supportsBlur
import app.fluxerhooks.ui.theme.BorderWidth
import app.fluxerhooks.ui.theme.Dc
import app.fluxerhooks.ui.tr
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Types de composants (API). */
object CT {
    const val ACTION_ROW = 1
    const val BUTTON = 2
    const val STRING_SELECT = 3
    const val USER_SELECT = 5
    const val ROLE_SELECT = 6
    const val MENTIONABLE_SELECT = 7
    const val CHANNEL_SELECT = 8
    const val SECTION = 9
    const val TEXT_DISPLAY = 10
    const val THUMBNAIL = 11
    const val MEDIA_GALLERY = 12
    const val FILE = 13
    const val SEPARATOR = 14
    const val CONTAINER = 17
    fun isSelect(t: Int?) = t in setOf(STRING_SELECT, USER_SELECT, ROLE_SELECT, MENTIONABLE_SELECT, CHANNEL_SELECT)
}

/** Styles de boutons (API). */
object BS {
    const val PRIMARY = 1
    const val SECONDARY = 2
    const val SUCCESS = 3
    const val DANGER = 4
    const val LINK = 5
    const val PREMIUM = 6
}

/** Limites des composants (celles du cœur, `components::limits`). */
object CompLimits {
    const val V1_ROWS = 5
    const val ROW_WIDTH = 5
    const val BUTTON_LABEL = 80
    const val CUSTOM_ID = 100
    const val SELECT_OPTIONS = 25
    const val SELECT_PLACEHOLDER = 150
    const val OPTION_TEXT = 100
    const val GALLERY_ITEMS = 10
    const val SECTION_TEXTS = 3
    const val V2_TOTAL_COMPONENTS = 40
    const val V2_TOTAL_TEXT = 4000
}

/** Coins des composants de message (boutons, menus) : 8 dp, comme les boutons de Fluxer. */
val ComponentShape = RoundedCornerShape(8.dp)

/** Clé stable d'un composant (`_key`, donnée par le cœur). */
val JsonObject.ckey: String get() = str("_key") ?: hashCode().toString()

/** Composants d'un message (objets JSON). */
val DraftMessage.componentObjects: List<JsonObject> get() = components.mapNotNull { it as? JsonObject }

// ── « Coming Soon » ────────────────────────────────────────────────────

/**
 * Contenu d'une boîte de composant ouverte : bientôt sur Fluxer. Le contenu (la vraie disposition)
 * est flouté sous un voile à 80 % et ne réagit plus ; un gros « Coming Soon » l'annonce. Le défilement
 * de l'éditeur passe à travers.
 */
@Composable
fun ComingSoon(content: @Composable ColumnScope.() -> Unit) {
    val dc = Dc.c
    // assez haut pour le titre et sa phrase, même sur une petite rangée de boutons
    Box(Modifier.fillMaxWidth().heightIn(min = 176.dp)) {
        CompositionLocalProvider(LocalLocked provides true) {
            Column(
                Modifier.fillMaxWidth().then(if (supportsBlur) Modifier.blur(10.dp) else Modifier),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                content = content,
            )
        }
        // voile à 80 % : il bloque les touchers sur le contenu, sans prendre le défilement
        Box(
            Modifier.matchParentSize()
                .clip(RoundedCornerShape(6.dp))
                .background(dc.solid(dc.bgSecondary).copy(alpha = 0.8f))
                .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } },
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                Icon(Ic.ComingSoon, null, tint = dc.brandLightOrBrand(), modifier = Modifier.size(28.dp))
                Spacer(Modifier.height(6.dp))
                Text("Coming Soon", color = dc.header, fontSize = 30.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                Spacer(Modifier.height(4.dp))
                Text(
                    tr("Fluxer prépare cette fonctionnalité : elle sera disponible ici dès sa sortie."),
                    color = dc.muted, fontSize = 13.sp, textAlign = TextAlign.Center,
                )
            }
        }
    }
}

private fun app.fluxerhooks.ui.theme.DColors.brandLightOrBrand(): Color =
    if (dark) app.fluxerhooks.ui.theme.hsl(app.fluxerhooks.ui.theme.hueOf(brand).first, 90f, 72f) else brand

private fun typeInfo(t: Int?): Pair<String, ImageVector> = when (t) {
    CT.CONTAINER -> "Conteneur" to Ic.CompContainer
    CT.TEXT_DISPLAY -> "Texte" to Ic.CompText
    CT.SECTION -> "Section" to Ic.CompSection
    CT.MEDIA_GALLERY -> "Galerie" to Ic.CompGallery
    CT.SEPARATOR -> "Séparateur" to Ic.CompSeparator
    CT.FILE -> "Fichier" to Ic.CompFile
    CT.ACTION_ROW -> "Rangée d'actions" to Ic.CompButtons
    else -> "Composant" to Ic.CompV2
}

private fun summary(c: JsonObject): String? = when (c.int("type")) {
    CT.TEXT_DISPLAY -> c.str("content")?.lineSequence()?.firstOrNull()?.takeIf { it.isNotBlank() }
    CT.SECTION -> c.arr("components").firstOrNull()?.str("content")?.lineSequence()?.firstOrNull()?.takeIf { it.isNotBlank() }
    CT.CONTAINER -> tr("{0} élément(s)", "0" to c.arr("components").size)
    CT.MEDIA_GALLERY -> tr("{0} média(s)", "0" to c.arr("items").size)
    CT.FILE -> c.child("file")?.str("url")?.removePrefix("attachment://")?.takeIf { it.isNotBlank() }
    CT.ACTION_ROW -> c.arr("components").map { it.str("label")?.takeIf { l -> l.isNotBlank() } ?: it.str("placeholder") ?: tr("menu") }
        .joinToString().takeIf { it.isNotBlank() }
    CT.SEPARATOR -> tr(if (c.bool("divider") == false) "Espace" else "Ligne")
    else -> null
}

// ── message classique : rangées de boutons et menus ───────────────────

/** Sous les embeds, comme DiscoAppHooks : rangées de boutons et menus déroulants. */
@Composable
fun ActionRowsSection(model: EditorModel, m: DraftMessage, base: String) {
    val rows = m.componentObjects
    val max = CompLimits.V1_ROWS
    SectionTitle(tr("Composants · {0}/{1} rangées", "0" to rows.size, "1" to max), Modifier.issueAnchor("$base/components"))
    ReorderBoxes(rows, { it.ckey }, onMove = { a, b -> model.move("$base/components", a, b) }, spacing = 12.dp) { i, r, handle, dragging ->
        ActionRowEditor(model, "$base/components", i, r, rows.size, m, null, handle, dragging)
    }
    AddRow {
        DButton("Rangée de boutons", { model.insert("$base/components", "action_row") }, icon = Ic.Add, kind = BtnKind.SECONDARY, small = true, enabled = rows.size < max)
        DButton("Menu déroulant", { model.insert("$base/components", "select_row") }, icon = Ic.Add, kind = BtnKind.SECONDARY, small = true, enabled = rows.size < max)
    }
}

// ── Components V2 : arbre de composants ────────────────────────────────

/** À la place du contenu et des embeds d'un message Components V2. */
@Composable
fun ComponentsV2Section(model: EditorModel, m: DraftMessage, base: String) {
    val items = m.componentObjects
    val total = remember(items) { Native.app?.countComponents(JsonArray(items).toString()) ?: items.size }
    SectionTitle(tr("Components V2 · {0}/{1}", "0" to total, "1" to CompLimits.V2_TOTAL_COMPONENTS), Modifier.issueAnchor("$base/components"))
    ComponentList(model, "$base/components", items, m, parent = null)
}

private data class ParentContainer(val arrayPath: String, val index: Int)

@Composable
private fun ComponentList(model: EditorModel, arrPath: String, items: List<JsonObject>, m: DraftMessage, parent: ParentContainer?) {
    ReorderBoxes(items, { it.ckey }, onMove = { a, b -> model.move(arrPath, a, b) }, spacing = 12.dp) { i, c, handle, dragging ->
        ComponentItem(model, arrPath, i, c, items, m, parent, handle, dragging)
    }
    AddComponentMenu(model, arrPath, inContainer = parent != null)
}

@Composable
private fun AddComponentMenu(model: EditorModel, arrPath: String, inContainer: Boolean) {
    var open by remember { mutableStateOf(false) }
    DButton(
        if (inContainer) "Ajouter" else "Ajouter un composant", { open = true },
        icon = Ic.Add, kind = if (inContainer) BtnKind.GHOST else BtnKind.SECONDARY,
        small = inContainer, modifier = if (inContainer) Modifier else Modifier.fillMaxWidth(),
    )
    DMenu(open, { open = false }, title = "Ajouter un composant") {
        val entries = buildList {
            if (!inContainer) add(Triple("Conteneur", Ic.CompContainer, "container"))
            add(Triple("Texte", Ic.CompText, "text_display"))
            add(Triple("Section (texte + accessoire)", Ic.CompSection, "section"))
            add(Triple("Galerie de médias", Ic.CompGallery, "media_gallery"))
            add(Triple("Séparateur", Ic.CompSeparator, "separator"))
            add(Triple("Fichier", Ic.CompFile, "file"))
            add(Triple("Rangée de boutons", Ic.CompButtons, "action_row"))
            add(Triple("Menu déroulant", Ic.CompSelect, "select_row"))
        }
        entries.forEachIndexed { i, (label, icon, kind) ->
            if (i > 0) MenuDivider()
            DMenuItem(label, icon, { open = false; model.insert(arrPath, kind) })
        }
    }
}

@Composable
private fun ComponentItem(
    model: EditorModel, arrPath: String, i: Int, c: JsonObject, siblings: List<JsonObject>, m: DraftMessage, parent: ParentContainer?,
    handle: Modifier? = null, dragging: Boolean = false,
) {
    val p = "$arrPath/$i"
    val type = c.int("type")
    if (type == CT.ACTION_ROW) {
        ActionRowEditor(model, arrPath, i, c, siblings.size, m, parent, handle, dragging)
        return
    }
    val label = tr(typeInfo(type).first)
    val accent = if (type == CT.CONTAINER) c.long("accent_color")?.let { Color(0xFF000000 or it) } else null
    DBox(
        c.ckey, label, subtitle = summary(c), accent = accent, issuePath = p,
        dragHandle = handle, dragging = dragging,
        actions = {
            ItemActions(
                i, siblings.size, onMove = { a, b -> model.move(arrPath, a, b) }, onDelete = { model.remove(p) },
                onDuplicate = { model.duplicate(p) }, jsonPath = p, jsonTitle = tr("JSON · {0}", "0" to label),
            ) { dismiss -> MoveMenuEntries(model, arrPath, i, c, siblings, parent, dismiss) }
        },
    ) {
        ComingSoon {
            when (type) {
                CT.TEXT_DISPLAY -> PathField(
                    model, "$p/content", c.str("content"), "Contenu", singleLine = false, minLines = 3,
                    maxLength = CompLimits.V2_TOTAL_TEXT, tools = true, markdown = MdLevel.FULL,
                )
                CT.CONTAINER -> {
                    ColorField("Couleur d'accent", c.long("accent_color")) { model.setNumber("$p/accent_color", it) }
                    DSwitch("Spoiler", c.bool("spoiler") == true, { model.setBool("$p/spoiler", it) }, subtitle = "Floute tout le conteneur")
                    ComponentList(model, "$p/components", c.arr("components"), m, ParentContainer(arrPath, i))
                }
                CT.SECTION -> SectionEditor(model, p, c, m)
                CT.MEDIA_GALLERY -> GalleryEditor(model, p, c)
                CT.SEPARATOR -> {
                    DSwitch("Ligne visible", c.bool("divider") != false, { model.setBool("$p/divider", it) })
                    Segmented(listOf(1 to "Petit espace", 2 to "Grand espace"), c.int("spacing") ?: 1, { model.setJson("$p/spacing", it.toString()) })
                }
                CT.FILE -> FileComponentEditor(model, p, c, m)
                else -> Hint("Ce type de composant n'est pas éditable ici : utilise l'éditeur JSON.", color = Dc.c.warning)
            }
        }
    }
}

/** Entrées du menu ⋯ qui changent un composant de niveau (conteneurs). */
@Composable
private fun MoveMenuEntries(
    model: EditorModel, arrPath: String, i: Int, c: JsonObject, siblings: List<JsonObject>, parent: ParentContainer?, dismiss: () -> Unit,
) {
    val isContainer = c.int("type") == CT.CONTAINER
    if (parent == null && !isContainer) {
        MenuDivider()
        DMenuItem("Envelopper dans un conteneur", Ic.CompContainer, { dismiss(); model.wrapInContainer("$arrPath/$i") })
        if (siblings.getOrNull(i - 1)?.int("type") == CT.CONTAINER) {
            MenuDivider()
            DMenuItem("Entrer dans le conteneur au-dessus", Ic.CompEnter, { dismiss(); model.relocate("$arrPath/$i", "$arrPath/${i - 1}/components", -1) })
        }
        if (siblings.getOrNull(i + 1)?.int("type") == CT.CONTAINER) {
            MenuDivider()
            DMenuItem("Entrer dans le conteneur en dessous", Ic.CompEnter, { dismiss(); model.relocate("$arrPath/$i", "$arrPath/${i + 1}/components", 0) })
        }
    }
    if (parent != null) {
        MenuDivider()
        DMenuItem("Sortir du conteneur", Ic.Logout, { dismiss(); model.relocate("$arrPath/$i", parent.arrayPath, (parent.index + 1).toLong()) })
    }
}

@Composable
private fun SectionEditor(model: EditorModel, p: String, c: JsonObject, m: DraftMessage) {
    val dc = Dc.c
    val texts = c.arr("components")
    texts.forEachIndexed { ti, t ->
        key(t.ckey) {
            val tp = "$p/components/$ti"
            Row {
                PathField(
                    model, "$tp/content", t.str("content"), tr("Texte {0}", "0" to (ti + 1)), singleLine = false, minLines = 2,
                    modifier = Modifier.weight(1f), tools = true, markdown = MdLevel.FULL,
                )
                Column {
                    Spacer(Modifier.height(20.dp))
                    IconAction(Ic.Close, "Retirer ce texte", { model.remove(tp) }, enabled = texts.size > 1, tint = dc.danger)
                }
            }
        }
    }
    if (texts.size < CompLimits.SECTION_TEXTS) {
        DButton("Ajouter un texte", { model.insert("$p/components", "text_display") }, icon = Ic.Add, kind = BtnKind.GHOST, small = true)
    }
    val acc = c.child("accessory")
    SectionTitle("Accessoire")
    Segmented(
        listOf(CT.THUMBNAIL to "Miniature", CT.BUTTON to "Bouton"), acc?.int("type"),
        { t -> if (t != acc?.int("type")) model.setTemplate("$p/accessory", if (t == CT.THUMBNAIL) "thumbnail" else "button_link") },
        shape = ComponentShape,
    )
    when (acc?.int("type")) {
        CT.THUMBNAIL -> {
            PathField(model, "$p/accessory/media/url", acc.child("media")?.str("url"), "Image", keyboardType = KeyboardType.Uri, placeholder = "https://… ou attachment://…")
            PathField(model, "$p/accessory/description", acc.str("description"), "Description", placeholder = "Texte alternatif")
            DSwitch("Spoiler", acc.bool("spoiler") == true, { model.setBool("$p/accessory/spoiler", it) })
        }
        CT.BUTTON -> ButtonFields(model, "$p/accessory", acc)
        else -> Hint("Une section doit avoir un accessoire.", color = dc.danger)
    }
}

@Composable
private fun GalleryEditor(model: EditorModel, p: String, c: JsonObject) {
    val items = c.arr("items")
    val max = CompLimits.GALLERY_ITEMS
    items.forEachIndexed { gi, item ->
        key(item.ckey) {
            val ip = "$p/items/$gi"
            DBox(
                item.ckey, tr("Média {0}", "0" to (gi + 1)), subtitle = item.child("media")?.str("url")?.takeIf { it.isNotBlank() }, issuePath = ip,
                actions = {
                    ItemActions(
                        gi, items.size, onMove = { a, b -> model.move("$p/items", a, b) }, onDelete = { model.remove(ip) },
                        onDuplicate = { model.duplicate(ip) }, canDuplicate = items.size < max, jsonPath = ip, jsonTitle = tr("JSON du média {0}", "0" to (gi + 1)),
                    )
                },
            ) {
                PathField(model, "$ip/media/url", item.child("media")?.str("url"), "URL", keyboardType = KeyboardType.Uri, placeholder = "https://… ou attachment://…")
                PathField(model, "$ip/description", item.str("description"), "Description", placeholder = "Texte alternatif")
                DSwitch("Spoiler", item.bool("spoiler") == true, { model.setBool("$ip/spoiler", it) })
            }
        }
    }
    DButton(
        tr("Ajouter un lien · {0}/{1}", "0" to items.size, "1" to max), { model.insert("$p/items", "gallery_item") }, icon = Ic.Add,
        kind = BtnKind.GHOST, small = true, enabled = items.size < max,
    )
}

@Composable
private fun FileComponentEditor(model: EditorModel, p: String, c: JsonObject, m: DraftMessage) {
    val names = m.attachments.mapNotNull { (it as? JsonObject)?.str("name") }
    val current = c.child("file")?.str("url")?.removePrefix("attachment://")?.takeIf { it.isNotBlank() }
    if (names.isNotEmpty()) {
        DSelect("Fichier joint", names.map { it to it }, current, { model.setText("$p/file/url", "attachment://$it") }, placeholder = "Choisir un fichier du message")
    } else {
        Hint("Joins d'abord un fichier au message (outil fichier d'un champ de texte).")
    }
    DSwitch("Spoiler", c.bool("spoiler") == true, { model.setBool("$p/spoiler", it) })
}

// ── rangées d'actions, boutons, menus ──────────────────────────────────

@Composable
private fun ActionRowEditor(
    model: EditorModel, arrPath: String, i: Int, row: JsonObject, count: Int, m: DraftMessage, parent: ParentContainer?,
    handle: Modifier? = null, dragging: Boolean = false,
) {
    val p = "$arrPath/$i"
    val children = row.arr("components")
    val hasSelect = children.any { CT.isSelect(it.int("type")) }
    val max = CompLimits.ROW_WIDTH
    DBox(
        row.ckey, if (hasSelect) "Menu déroulant" else "Rangée de boutons", subtitle = summary(row),
        issuePath = p, dragHandle = handle, dragging = dragging,
        actions = {
            ItemActions(
                i, count, onMove = { a, b -> model.move(arrPath, a, b) }, onDelete = { model.remove(p) },
                onDuplicate = { model.duplicate(p) }, jsonPath = p, jsonTitle = tr("JSON de la rangée"),
            ) { dismiss ->
                if (parent != null) {
                    MenuDivider()
                    DMenuItem("Sortir du conteneur", Ic.Logout, { dismiss(); model.relocate(p, parent.arrayPath, (parent.index + 1).toLong()) })
                }
            }
        },
    ) {
        // Boutons et menus déroulants : bientôt sur Fluxer, comme les Components V2.
        ComingSoon {
            children.forEachIndexed { ci, child ->
                key(child.ckey) {
                    val cp = "$p/components/$ci"
                    if (child.int("type") == CT.BUTTON) {
                        DBox(
                            child.ckey,
                            child.str("label")?.takeIf { it.isNotBlank() } ?: child.child("emoji")?.str("name") ?: tr("Bouton {0}", "0" to (ci + 1)),
                            subtitle = tr(styleName(child.int("style"))), issuePath = cp,
                            actions = {
                                ItemActions(
                                    ci, children.size, onMove = { a, b -> model.move("$p/components", a, b) }, onDelete = { model.remove(cp) },
                                    onDuplicate = { model.duplicate(cp) }, canDuplicate = children.size < max, jsonPath = cp, jsonTitle = tr("JSON du bouton"),
                                )
                            },
                        ) { ButtonFields(model, cp, child) }
                    } else {
                        SelectFields(model, cp, child)
                    }
                }
            }
            if (!hasSelect) {
                AddRow {
                    DButton("Bouton lien", { model.insert("$p/components", "button_link") }, icon = Ic.Link, kind = BtnKind.GHOST, small = true, enabled = children.size < max)
                    DButton("Bouton interactif", { model.insert("$p/components", "button") }, icon = Ic.CompInteractive, kind = BtnKind.GHOST, small = true, enabled = children.size < max)
                }
            }
        }
    }
}

private fun styleName(style: Int?) = when (style) {
    BS.PRIMARY -> "Primaire"
    BS.SECONDARY -> "Secondaire"
    BS.SUCCESS -> "Succès"
    BS.DANGER -> "Danger"
    BS.LINK -> "Lien"
    BS.PREMIUM -> "Premium"
    else -> "?"
}

private fun JsonObject.with(vararg values: Pair<String, kotlinx.serialization.json.JsonElement>): JsonObject = JsonObject(this + values)
private fun JsonObject.without(vararg keys: String): JsonObject = JsonObject(this - keys.toSet())

private fun withStyle(b: JsonObject, style: Int): JsonObject {
    val o = b.with("style" to JsonPrimitive(style))
    return if (style == BS.LINK) {
        o.without("custom_id", "sku_id").let { if (it.containsKey("url")) it else it.with("url" to JsonPrimitive("")) }
    } else {
        o.without("url", "sku_id").let { if (it.containsKey("custom_id")) it else it.with("custom_id" to JsonPrimitive("fh_" + app.fluxerhooks.ui.nowMs().toString(36))) }
    }
}

@Composable
private fun ButtonFields(model: EditorModel, p: String, b: JsonObject) {
    val dc = Dc.c
    val style = b.int("style") ?: BS.SECONDARY
    FieldLabel("Type de bouton")
    ButtonStylePicker(style) { model.setObject(p, withStyle(b, it)) }
    PathField(model, "$p/label", b.str("label"), "Libellé", maxLength = CompLimits.BUTTON_LABEL)
    EmojiField(model, "$p/emoji", b.child("emoji"))
    if (style == BS.LINK) {
        PathField(model, "$p/url", b.str("url"), "URL", keyboardType = KeyboardType.Uri, placeholder = "https://…")
    } else {
        PathField(model, "$p/custom_id", b.str("custom_id"), "Custom ID", maxLength = CompLimits.CUSTOM_ID)
        Hint("Ton bot recevra l'interaction de ce bouton.", color = dc.warning)
    }
    DSwitch("Désactivé", b.bool("disabled") == true, { model.setBool("$p/disabled", it) })
}

/** Émoji d'un bouton ou d'une option : choisi dans le sélecteur de Fluxer (ou du serveur). */
@Composable
private fun EmojiField(model: EditorModel, path: String, emoji: JsonObject?) {
    val dc = Dc.c
    var picking by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FieldLabel("Emoji")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.padding(top = 7.dp, end = 7.dp)) {
                Box(
                    Modifier.size(52.dp).clip(RoundedCornerShape(12.dp)).background(dc.input)
                        .border(BorderWidth, if (issueAt(path) != null) dc.danger else dc.divider, RoundedCornerShape(12.dp))
                        .hand().clickable { picking = true },
                    contentAlignment = Alignment.Center,
                ) {
                    if (emoji != null) app.fluxerhooks.ui.preview.ComponentEmoji(emoji, 30.dp)
                    else Icon(Ic.Emoji, tr("Choisir un emoji"), tint = dc.interactive)
                }
                if (emoji != null) {
                    Box(
                        Modifier.align(Alignment.TopEnd).offset(x = 7.dp, y = (-7).dp).size(22.dp).clip(CircleShape).background(dc.danger)
                            .border(2.dp, dc.solid(dc.bgSecondary), CircleShape).hand().clickable { model.remove(path) },
                        contentAlignment = Alignment.Center,
                    ) { Icon(Ic.Close, tr("Retirer l'emoji"), tint = Color.White, modifier = Modifier.size(14.dp)) }
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    when {
                        emoji == null -> tr("Aucun emoji")
                        emoji.str("id") != null -> ":${emoji.str("name") ?: "emoji"}:"
                        else -> tr("Emoji standard")
                    },
                    color = dc.header, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                )
                Text(tr("Touche-le pour le changer"), color = dc.muted, fontSize = 12.sp, maxLines = 1)
            }
        }
    }
    if (picking && !LocalLocked.current) {
        EmojiPickerSheet(model, { picking = false }) { e ->
            model.setObject(
                path,
                JsonObject(
                    buildMap {
                        put("name", JsonPrimitive(e.name))
                        e.id?.let { put("id", JsonPrimitive(it)) }
                        if (e.animated) put("animated", JsonPrimitive(true))
                    },
                ),
            )
            picking = false
        }
    }
}

private val selectKinds = listOf(
    CT.STRING_SELECT to "Texte", CT.USER_SELECT to "Utilisateurs", CT.ROLE_SELECT to "Rôles",
    CT.MENTIONABLE_SELECT to "Mentionnables", CT.CHANNEL_SELECT to "Salons",
)

@Composable
private fun SelectFields(model: EditorModel, p: String, s: JsonObject) {
    val type = s.int("type")
    Segmented(selectKinds, type, { t ->
        if (t != type) {
            var o = s.with("type" to JsonPrimitive(t)).without("default_values")
            o = if (t == CT.STRING_SELECT) {
                if (o.arr("options").isEmpty()) o.with("options" to JsonArray(listOf(JsonObject(mapOf("label" to JsonPrimitive("Option 1"), "value" to JsonPrimitive("option_1")))))) else o
            } else o.without("options")
            model.setObject(p, o)
        }
    }, shape = ComponentShape)
    PathField(model, "$p/custom_id", s.str("custom_id"), "Custom ID", maxLength = CompLimits.CUSTOM_ID)
    PathField(model, "$p/placeholder", s.str("placeholder"), "Texte indicatif", maxLength = CompLimits.SELECT_PLACEHOLDER)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        NumberField(model, "$p/min_values", s.long("min_values"), "Min", Modifier.weight(1f))
        NumberField(model, "$p/max_values", s.long("max_values"), "Max", Modifier.weight(1f))
    }
    DSwitch("Désactivé", s.bool("disabled") == true, { model.setBool("$p/disabled", it) })
    if (type == CT.STRING_SELECT) {
        val options = s.arr("options")
        val max = CompLimits.SELECT_OPTIONS
        SectionTitle(tr("Options · {0}/{1}", "0" to options.size, "1" to max))
        options.forEachIndexed { oi, o ->
            key(o.ckey) {
                val op = "$p/options/$oi"
                DBox(
                    o.ckey, o.str("label")?.takeIf { it.isNotBlank() } ?: tr("Option {0}", "0" to (oi + 1)), subtitle = o.str("value"), issuePath = op,
                    actions = {
                        ItemActions(
                            oi, options.size, onMove = { a, b -> model.move("$p/options", a, b) }, onDelete = { model.remove(op) },
                            onDuplicate = { model.duplicate(op) }, canDuplicate = options.size < max, jsonPath = op, jsonTitle = tr("JSON de l'option"),
                        )
                    },
                ) {
                    PathField(model, "$op/label", o.str("label"), "Libellé", maxLength = CompLimits.OPTION_TEXT)
                    PathField(model, "$op/value", o.str("value"), "Valeur", maxLength = CompLimits.OPTION_TEXT)
                    PathField(model, "$op/description", o.str("description"), "Description", maxLength = CompLimits.OPTION_TEXT)
                    EmojiField(model, "$op/emoji", o.child("emoji"))
                    DSwitch("Sélectionnée par défaut", o.bool("default") == true, { model.setBool("$op/default", it) })
                }
            }
        }
        DButton("Ajouter une option", { model.insert("$p/options", "select_option") }, icon = Ic.Add, kind = BtnKind.GHOST, small = true, enabled = options.size < max)
    }
    Hint("Ton bot recevra le choix fait dans ce menu.", color = Dc.c.warning)
}

@Composable
private fun NumberField(model: EditorModel, path: String, value: Long?, label: String, modifier: Modifier) {
    DField(
        value?.toString() ?: "",
        { t -> model.setNumber(path, t.filter(Char::isDigit).take(2).toLongOrNull()) },
        label, modifier = modifier, keyboardType = KeyboardType.Number, placeholder = "1", error = issueAt(path),
    )
}

/**
 * Types de boutons montrés comme les vrais boutons qu'ils donnent (couleurs de Fluxer, coins de
 * 8 dp, 32 dp de haut). Le choisi est entouré.
 */
@Composable
private fun ButtonStylePicker(selected: Int, onSelect: (Int) -> Unit) {
    val dc = Dc.c
    val styles = listOf(BS.PRIMARY to "Primaire", BS.SECONDARY to "Secondaire", BS.SUCCESS to "Succès", BS.DANGER to "Danger", BS.LINK to "Lien")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((style, label) in styles) {
            val sel = style == selected
            val bg = when (style) { BS.PRIMARY -> dc.brand; BS.SUCCESS -> dc.btnSuccess; BS.DANGER -> dc.btnDanger; else -> dc.btnSecondary }
            val fg = if (style == BS.SECONDARY || style == BS.LINK) dc.header else Color.White
            Box(Modifier.border(2.dp, if (sel) dc.header else Color.Transparent, RoundedCornerShape(11.dp)).padding(3.dp)) {
                Row(
                    Modifier.heightIn(min = 32.dp).clip(ComponentShape).background(bg)
                        .border(BorderWidth, Color.White.copy(alpha = 0.08f), ComponentShape)
                        .hand().clickable { onSelect(style) }.padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (sel) { Icon(Ic.Check, null, tint = fg, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)) }
                    Text(tr(label), color = fg, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    if (style == BS.LINK) { Spacer(Modifier.width(6.dp)); Icon(Ic.OpenPage, null, tint = fg, modifier = Modifier.size(14.dp)) }
                }
            }
        }
    }
}
