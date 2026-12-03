package app.fluxerhooks.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/*
 * Thème d'hiver : une couche de neige (« snow cap ») sur le bord haut des conteneurs principaux
 * (messages, intégrations) et des fenêtres (feuilles du bas, dialogues, popup de mise à jour), et des
 * glaçons sous la liste des erreurs. Neige en relief : dégradé doux du blanc au bleu glacier,
 * dessous ombré, ombre portée, bouts arrondis qui retombent, coulures arrondies.
 *
 * Légèreté : la neige est dessinée **une seule fois** dans une image (par largeur d'élément), puis
 * simplement recopiée à chaque affichage ; sa forme ne dépend que de la largeur, d'une clé stable et
 * de l'épaisseur (au dp près) : un toucher, un effet d'appui ou une boîte qui s'ouvre ne la
 * recalculent pas (pas de scintillement). Modificateur en nœud (pas de `composed`).
 */

/** Neige affichée (thème d'hiver actif). */
val LocalSnow = staticCompositionLocalOf { false }

/** Épaisseur de la couche de neige sur un conteneur. */
val SnowThickness: Dp = 15.dp

/**
 * Marge à ajouter en haut d'une liste quand la neige est affichée : la neige du premier élément
 * dépasse au-dessus de lui et serait coupée par le bord de la liste.
 */
@Composable
fun snowInset(): Dp = if (LocalSnow.current) 10.dp else 0.dp

/**
 * Couche de neige sur le bord haut de cet élément, qui suit sa forme [shape]. À placer **avant**
 * `shadow` / `clip` / `background` dans la chaîne : la neige déborde au-dessus et sur les côtés.
 * [key] : identité stable de l'élément (sa forme de neige reste la même d'un affichage à l'autre).
 */
fun Modifier.snowCap(shape: Shape = RectangleShape, key: Any? = null, maxThickness: Dp = SnowThickness): Modifier =
    this then SnowElement(Decoration.CAP, shape, key.hashCode(), maxThickness, null)

/** Forme du haut des feuilles du bas (coins de 24 dp). */
private val SheetTop = androidx.compose.foundation.shape.RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)

/**
 * Neige sur le bord haut d'une feuille du bas (`ModalBottomSheet(modifier = …)`) : la feuille est
 * décalée à l'intérieur de son conteneur pendant qu'elle s'ouvre ou qu'on la tire ; la neige suit ce
 * décalage ([state]) sans être redessinée.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
fun Modifier.sheetSnow(state: androidx.compose.material3.SheetState): Modifier =
    this then SnowElement(Decoration.CAP, SheetTop, 0x5EE7, SnowThickness, SheetOffset(state))

/**
 * Glaçons sous le bord bas de cet élément : fine pellicule de givre le long du bord et pointes de
 * glace translucides, de [maxLength] au plus. À placer avant `shadow` / `clip`.
 */
fun Modifier.icicles(shape: Shape = RectangleShape, key: Any? = null, maxLength: Dp = 16.dp): Modifier =
    this then SnowElement(Decoration.ICICLES, shape, key.hashCode(), maxLength, null)

private enum class Decoration { CAP, ICICLES }

/** Décalage vertical d'une feuille du bas (lu au dessin : la neige suit la feuille). */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
private class SheetOffset(val state: androidx.compose.material3.SheetState) {
    fun get(): Float? = runCatching { state.requireOffset() }.getOrNull()
    override fun equals(other: Any?) = other is SheetOffset && other.state === state
    override fun hashCode() = state.hashCode()
}

private data class SnowElement(
    val decoration: Decoration,
    val shape: Shape,
    val seed: Int,
    val extent: Dp,
    val offset: SheetOffset?,
) : ModifierNodeElement<SnowNode>() {
    override fun create() = SnowNode(decoration, shape, seed, extent, offset)
    override fun update(node: SnowNode) = node.update(decoration, shape, seed, extent, offset)
    override fun InspectorInfo.inspectableProperties() {
        name = if (decoration == Decoration.CAP) "snowCap" else "icicles"
    }
}

/** Image de la décoration et sa position par rapport au coin haut gauche (ou bas gauche) de l'élément. */
private class Sprite(val key: Long, val image: ImageBitmap, val left: Float, val top: Float)

private class SnowNode(
    var decoration: Decoration,
    var shape: Shape,
    var seed: Int,
    /** Épaisseur de neige ou longueur des glaçons, au plus. */
    var extent: Dp,
    var offset: SheetOffset?,
) : Modifier.Node(), DrawModifierNode, CompositionLocalConsumerModifierNode {
    private var sprite: Sprite? = null

    fun update(decoration: Decoration, shape: Shape, seed: Int, extent: Dp, offset: SheetOffset?) {
        if (decoration != this.decoration || shape != this.shape || seed != this.seed || extent != this.extent) {
            sprite = null
            invalidateDraw()
        }
        this.decoration = decoration
        this.shape = shape
        this.seed = seed
        this.extent = extent
        this.offset = offset
    }

    override fun onDetach() {
        sprite = null
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        if (!currentValueOf(LocalSnow)) return
        val s = spriteFor(size, density, layoutDirection, this) ?: return
        when (decoration) {
            Decoration.CAP -> {
                val dy = if (offset != null) offset?.get() ?: return else 0f
                drawImage(s.image, Offset(s.left, s.top + dy))
            }
            Decoration.ICICLES -> drawImage(s.image, Offset(s.left, size.height + s.top))
        }
    }

    /** Image en cache, refaite seulement si la largeur, l'épaisseur (au dp près) ou le rayon change. */
    private fun spriteFor(size: Size, px: Float, dir: LayoutDirection, d: Density): Sprite? {
        if (size.width <= 0f || size.height <= 0f) return null
        val outline = shape.createOutline(size, dir, d)
        val radius = when (decoration) {
            Decoration.CAP -> topRadius(outline, size)
            Decoration.ICICLES -> bottomRadius(outline, size)
        }
        val maxPx = extent.value * px
        // épaisseur au dp près : une boîte qui grandit en s'ouvrant ne refait pas sa neige à chaque image
        val thickness = when (decoration) {
            Decoration.CAP -> floor(minOf(maxPx, size.height * 0.30f, size.width * 0.22f) / px) * px
            Decoration.ICICLES -> min(maxPx, size.width * 0.12f)
        }
        val key = (size.width.roundToInt().toLong() shl 32) or ((thickness / px).roundToInt().toLong() shl 16) or (radius / px).roundToInt().toLong()
        sprite?.takeIf { it.key == key }?.let { return it }
        val built = when (decoration) {
            Decoration.CAP -> SnowCap.build(size.width, thickness, radius, px, seed.toLong())?.let { render(it.bounds, px, dir) { it.draw(this) } }
            Decoration.ICICLES -> Icicles.build(size.width, thickness, radius, px, seed.toLong())?.let { render(it.bounds, px, dir) { it.draw(this) } }
        }
        sprite = built?.let { (image, left, top) -> Sprite(key, image, left, top) }
        return sprite
    }
}

/** Dessine une fois dans une image ; renvoie l'image et la position de son coin haut gauche. */
private fun render(bounds: FloatArray, px: Float, dir: LayoutDirection, block: DrawScope.() -> Unit): Triple<ImageBitmap, Float, Float>? {
    val left = floor(bounds[0])
    val top = floor(bounds[1])
    val w = ceil(bounds[2] - left).toInt()
    val h = ceil(bounds[3] - top).toInt()
    if (w <= 0 || h <= 0 || w > 8192 || h > 2048) return null
    val image = ImageBitmap(w, h)
    CanvasDrawScope().draw(Density(px), dir, Canvas(image), Size(w.toFloat(), h.toFloat())) {
        translate(-left, -top) { block() }
    }
    return Triple(image, left, top)
}

/** Rayon des coins hauts d'une forme (0 pour un rectangle). */
private fun topRadius(outline: Outline, size: Size): Float = when (outline) {
    is Outline.Rounded -> max(outline.roundRect.topLeftCornerRadius.x, outline.roundRect.topRightCornerRadius.x)
    is Outline.Generic -> min(size.width, size.height) / 2f
    is Outline.Rectangle -> 0f
}

/** Rayon des coins bas d'une forme (0 pour un rectangle). */
private fun bottomRadius(outline: Outline, size: Size): Float = when (outline) {
    is Outline.Rounded -> max(outline.roundRect.bottomLeftCornerRadius.x, outline.roundRect.bottomRightCornerRadius.x)
    is Outline.Generic -> min(size.width, size.height) / 2f
    is Outline.Rectangle -> 0f
}

/** Couleurs de la neige : blanc éclairé en haut, bleu glacier dans l'ombre (neige vectorielle douce). */
private object SnowColors {
    val top = Color(0xFFFFFFFF)
    val light = Color(0xFFF7FAFE)
    val mid = Color(0xFFE6EEF7)
    val shade = Color(0xFFCAD8E8)
    val deep = Color(0xFFAFC3D9)
    val underside = Color(0xFF7F99B7)
    val cast = Color(0xFF040A14)
    val rim = Color(0x3A6A8299)
}

/** Une couche de neige calculée pour une largeur d'élément (coordonnées : coin haut gauche de l'élément). */
private class SnowCap(
    val body: Path,
    val top: Path,
    val bottom: Path,
    val minY: Float,
    /** Bas du corps (hors coulures) : fin du dégradé principal. */
    val bodyBottom: Float,
    val maxY: Float,
    val x0: Float,
    val x1: Float,
    val thickness: Float,
    val px: Float,
) {
    /** Rectangle couvert, ombre portée comprise : gauche, haut, droite, bas. */
    val bounds: FloatArray
        get() = floatArrayOf(x0 - thickness * 0.2f - 2f, minY - 2f, x1 + thickness * 0.3f + 2f, maxY + thickness * 0.4f + 2f)

    fun draw(scope: DrawScope) = with(scope) {
        val t = thickness
        // 1. Ombre portée sur l'élément : la forme décalée vers le bas, en couches de plus en plus douces.
        for ((i, a) in listOf(0.20f, 0.13f, 0.08f, 0.045f).withIndex()) {
            translate(t * 0.03f * i, t * (0.08f + 0.08f * i)) { drawPath(body, SnowColors.cast.copy(alpha = a)) }
        }
        // 2. Corps : dégradé vertical doux, blanc éclairé en haut, bleu glacier vers le bas ; les
        //    coulures, plus basses, finissent dans le bleu le plus profond.
        val span = (maxY - minY).coerceAtLeast(1f)
        val b = ((bodyBottom - minY) / span).coerceIn(0.3f, 1f)
        val brush = Brush.verticalGradient(
            0f to SnowColors.top, b * 0.30f to SnowColors.light, b * 0.58f to SnowColors.mid, b * 0.92f to SnowColors.shade, 1f to SnowColors.deep,
            startY = minY, endY = maxY,
        )
        drawPath(body, brush)
        clipPath(body) {
            // 3. Volume : dessous ombré (couches fines et nombreuses : un dégradé continu, sans bandes)…
            for (i in 0 until 12) {
                val wf = 1.25f * (1f - i / 12f) + 0.06f
                drawPath(bottom, SnowColors.underside.copy(alpha = 0.032f), style = Stroke(t * wf, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            // … et lumière sur le dessus des bosses.
            for (i in 0 until 4) {
                translate(0f, t * (0.10f + 0.05f * i)) {
                    drawPath(top, Color.White.copy(alpha = 0.30f), style = Stroke(t * (0.16f + 0.06f * i), cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
            }
        }
        // 4. Contour très léger : la neige reste lisible sur les surfaces claires.
        drawPath(body, SnowColors.rim, style = Stroke(max(px * 0.6f, 0.5f), join = StrokeJoin.Round))
    }

    companion object {
        /**
         * Neige d'un élément de largeur [w] dont les coins hauts ont le rayon [radius], d'épaisseur [t]
         * (px). null : élément trop petit.
         */
        fun build(w: Float, t: Float, radius: Float, px: Float, seed: Long): SnowCap? {
            if (w <= 0f || t < px * 1.2f) return null
            val r = radius.coerceIn(0f, w / 2f)
            val rnd = Random(seed)

            // Surface de l'élément : hauteur du bord haut à l'abscisse x (suit les coins arrondis).
            fun surface(x: Float): Float {
                val cx = x.coerceIn(0f, w)
                val d = when {
                    cx < r -> r - cx
                    cx > w - r -> cx - (w - r)
                    else -> return 0f
                }
                return r - sqrt(max(0f, r * r - d * d))
            }

            // Étendue : toute la largeur, avec un débord qui retombe sur les côtés, pour un coin peu
            // arrondi ; seulement le dessus pour un cercle ou une pilule (calotte).
            val overhang = when {
                r <= t * 0.6f -> t * 0.32f
                r >= t * 1.5f -> 0f
                else -> t * 0.32f * (1f - (r - t * 0.6f) / (t * 0.9f))
            }
            val depth = t * 0.95f
            var x0 = 0f
            var x1 = w
            if (r > depth) {
                val dx = r - sqrt(max(0f, r * r - (r - depth) * (r - depth)))
                x0 = dx
                x1 = w - dx
            }
            x0 -= overhang
            x1 += overhang
            val span = x1 - x0
            if (span < t * 1.2f) return null

            // Surface prolongée dans le débord : la neige retombe sur le côté.
            fun base(x: Float): Float = when {
                x < 0f -> surface(0f) + (-x) * 1.1f
                x > w -> surface(w) + (x - w) * 1.1f
                else -> surface(x)
            }

            // Bosses douces et larges sur le dessus, légère ondulation du dessous.
            val f1 = 0.45f + rnd.nextFloat() * 0.30f
            val f2 = 1.25f + rnd.nextFloat() * 0.7f
            val p1 = rnd.nextFloat() * 2f * PI.toFloat()
            val p2 = rnd.nextFloat() * 2f * PI.toFloat()
            fun noise(x: Float, a: Float, b: Float) = 0.65f * sin(x / t * f1 * a + p1 + b) + 0.35f * sin(x / t * f2 * a + p2 - b)

            // Coulures : larges bosses courtes et quelques langues plus longues aux bouts arrondis
            // (assez courtes pour laisser le texte lisible).
            class Drip(val c: Float, val half: Float, val len: Float, val p: Float)
            val drips = mutableListOf<Drip>()
            if (t >= px * 2.5f) {
                val n = (span / (t * 1.9f)).toInt().coerceAtLeast(1)
                for (i in 0 until n) {
                    val c = x0 + span * ((i + 0.2f + rnd.nextFloat() * 0.6f) / n)
                    val fromEnd = min(c - x0, x1 - c)
                    if (fromEnd < t * 0.55f) continue
                    val roll = rnd.nextFloat()
                    drips += when {
                        roll < 0.42f -> Drip(c, t * (0.45f + rnd.nextFloat() * 0.35f), t * (0.12f + rnd.nextFloat() * 0.22f), 1.0f)
                        roll < 0.80f -> Drip(c, t * (0.22f + rnd.nextFloat() * 0.14f), t * (0.35f + rnd.nextFloat() * (if (fromEnd < t * 2f) 0.55f else 0.35f)), 1.7f)
                        else -> continue
                    }
                }
            }
            fun drip(x: Float): Float {
                var s = 0f
                for (d in drips) {
                    val u = (x - d.c) / d.half
                    if (abs(u) < 1f) s = max(s, d.len * (1f - u * u).pow(d.p))
                }
                return s
            }

            // Ligne médiane et demi-épaisseur du corps ; aux deux bouts, la demi-épaisseur suit un
            // demi-cercle : des bouts ronds et bombés, qui retombent un peu sur les côtés.
            fun upper(x: Float) = t * (0.68f + 0.17f * noise(x, 1f, 0f))
            fun lower(x: Float) = t * (0.30f + 0.06f * noise(x, 1.9f, 1.3f))
            val capR = t * 0.5f
            fun endRound(x: Float): Float {
                val d = min(x - x0, x1 - x)
                if (d >= capR) return 1f
                val q = 1f - d.coerceAtLeast(0f) / capR
                return sqrt(max(0f, 1f - q * q))
            }
            fun topY(x: Float): Float {
                val mid = base(x) + (lower(x) - upper(x)) / 2f
                return mid - (upper(x) + lower(x)) / 2f * endRound(x)
            }
            fun bottomY(x: Float): Float {
                val mid = base(x) + (lower(x) - upper(x)) / 2f
                return mid + (upper(x) + lower(x)) / 2f * endRound(x) + drip(x) * endRound(x)
            }

            val step = (t * 0.10f).coerceIn(px * 0.6f, px * 2.5f)
            val xs = buildList {
                var x = x0
                while (x < x1) { add(x); x += step }
                add(x1)
            }
            val tops = xs.map { Offset(it, topY(it)) }
            val bottoms = xs.map { Offset(it, bottomY(it)) }
            val body = Path().apply {
                smooth(tops, true)
                smooth(bottoms.asReversed(), false)
                close()
            }
            val top = Path().apply { smooth(tops, true) }
            val bottom = Path().apply { smooth(bottoms, true) }
            return SnowCap(
                body, top, bottom, tops.minOf { it.y }, xs.maxOf { base(it) + lower(it) }, bottoms.maxOf { it.y }, x0, x1, t, px,
            )
        }
    }
}

/**
 * Glaçons sous un élément de largeur donnée (coordonnées : coin bas gauche de l'élément, y vers le
 * bas), dessinés comme de la vraie glace : un fin bourrelet vitreux le long du bord, d'où pendent des
 * glaçons en grappes — quelques longs, des moyens, de petites amorces — à la base évasée qui s'y fond,
 * en forme de carotte (large en haut, longue pointe fine), aux renflements de croissance irréguliers
 * et légèrement courbés. La glace est transparente comme du verre : haut givré qui s'efface, bords
 * lumineux, bande sombre de réfraction et reflet central, quelques bulles et des gouttes aux pointes.
 */
private class Icicles(
    /** Bourrelet et glaçons réunis en une seule forme (pas de surépaisseur aux jonctions). */
    val ice: Path,
    val spikes: List<Spike>,
    val drops: List<Offset>,
    val w: Float,
    val radius: Float,
    val maxLen: Float,
    val px: Float,
) {
    class Spike(
        val path: Path,
        val leftEdge: Path,
        val rightEdge: Path,
        /** Reflet central (côté lumière) et bande sombre de réfraction (côté ombre). */
        val streak: Path,
        val shade: Path,
        val top: Float,
        val tip: Offset,
        val left: Float,
        val right: Float,
        /** Éclat près du haut : centre et demi-largeur / demi-hauteur. */
        val glint: Pair<Offset, Size>,
        val rings: List<Path>,
        val bubbles: List<Pair<Offset, Float>>,
    )

    val bounds: FloatArray get() = floatArrayOf(-3f, -radius - 4f * px, w + 3f, maxLen + 10f * px)

    fun draw(scope: DrawScope) = with(scope) {
        val hair = max(px * 0.5f, 0.5f)
        // 1. Glace : givrée contre le bord, puis transparente comme du verre jusqu'aux pointes.
        drawPath(
            ice,
            Brush.verticalGradient(
                0f to Color(0xE8EEF6FC), 0.09f to Color(0xA6D6ECFA), 0.22f to Color(0x73C4E4F8),
                0.6f to Color(0x52B5DDF6), 1f to Color(0x38A6D4F2),
                startY = -px * 2f, endY = maxLen,
            ),
        )
        for (s in spikes) {
            val len = (s.tip.y - s.top).coerceAtLeast(1f)
            clipPath(s.path) {
                // 2. Haut givré qui s'efface dans la glace claire.
                drawRect(
                    Brush.verticalGradient(listOf(Color(0x73F4FAFF), Color(0x00F4FAFF)), startY = s.top, endY = s.top + len * 0.35f),
                    topLeft = Offset(s.left, s.top), size = Size(s.right - s.left, len * 0.35f),
                )
                // 3. Réfraction : bande sombre côté ombre, reflet clair côté lumière.
                drawPath(s.shade, Brush.verticalGradient(listOf(Color(0x332A5B80), Color(0x14325F82)), startY = s.top, endY = s.tip.y))
                drawPath(s.streak, Brush.verticalGradient(listOf(Color(0xA6FFFFFF), Color(0x00FFFFFF)), startY = s.top + len * 0.05f, endY = s.top + len * 0.9f))
                // 4. Renflements de croissance, à peine visibles.
                for (ring in s.rings) {
                    drawPath(ring, Color(0x26FFFFFF), style = Stroke(px * 0.6f, cap = StrokeCap.Round))
                    translate(0f, px * 0.7f) { drawPath(ring, Color(0x14244E70), style = Stroke(px * 0.5f, cap = StrokeCap.Round)) }
                }
                // 5. Bulles d'air prises dans la glace.
                for ((c, r) in s.bubbles) {
                    drawCircle(Color(0x59FFFFFF), r, c)
                    drawCircle(Color(0x2E2A5B80), r, c, style = Stroke(px * 0.3f))
                }
            }
            // 6. Bords lumineux : la glace capte la lumière sur ses arêtes (plus fort côté lumière).
            drawPath(s.leftEdge, Brush.verticalGradient(listOf(Color(0x99FFFFFF), Color(0x1AFFFFFF)), startY = s.top, endY = s.tip.y), style = Stroke(px * 0.6f, cap = StrokeCap.Butt, join = StrokeJoin.Round))
            drawPath(s.rightEdge, Brush.verticalGradient(listOf(Color(0x4DE6F4FF), Color(0x0DE6F4FF)), startY = s.top, endY = s.tip.y), style = Stroke(px * 0.45f, cap = StrokeCap.Butt, join = StrokeJoin.Round))
            // 7. Éclat allongé près du haut (sur les glaçons assez grands pour le porter).
            val (c, half) = s.glint
            if (len > maxLen * 0.3f) {
                drawOval(Color(0x99FFFFFF), topLeft = Offset(c.x - half.width * 0.8f, c.y - half.height * 0.8f), size = Size(half.width * 1.6f, half.height * 1.6f))
            }
        }
        // 8. Contour très léger du bourrelet et des glaçons.
        drawPath(ice, Color(0x4D86B0D2), style = Stroke(hair, join = StrokeJoin.Round))
        // 9. Gouttes sur le point de tomber.
        for (d in drops) {
            val r = px * 1.2f
            val drop = Path().apply {
                moveTo(d.x, d.y - r * 2.3f)
                cubicTo(d.x + r * 0.3f, d.y - r * 1.3f, d.x + r, d.y - r * 0.7f, d.x + r, d.y)
                cubicTo(d.x + r, d.y + r * 1.1f, d.x - r, d.y + r * 1.1f, d.x - r, d.y)
                cubicTo(d.x - r, d.y - r * 0.7f, d.x - r * 0.3f, d.y - r * 1.3f, d.x, d.y - r * 2.3f)
                close()
            }
            drawPath(drop, Brush.verticalGradient(listOf(Color(0x99DDF0FC), Color(0xB37DBCE8)), startY = d.y - r * 2.3f, endY = d.y + r))
            drawPath(drop, Color(0x80B5D9F2), style = Stroke(hair))
            drawOval(Color(0xF2FFFFFF), topLeft = Offset(d.x - r * 0.6f, d.y - r * 0.75f), size = Size(r * 0.5f, r * 0.8f))
        }
    }

    companion object {
        fun build(w: Float, maxLen: Float, radius: Float, px: Float, seed: Long): Icicles? {
            if (w < px * 24f || maxLen < px * 3f) return null
            val r = radius.coerceIn(0f, w / 2f)
            val rnd = Random(seed xor 0x1C1C1E)
            fun rf(a: Float, b: Float) = a + rnd.nextFloat() * (b - a)
            fun smooth01(x: Float) = x.coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }
            // Bord bas de l'élément (0 au milieu, remonte dans les coins arrondis).
            fun edge(x: Float): Float {
                val d = when {
                    x < r -> r - x
                    x > w - r -> x - (w - r)
                    else -> return 0f
                }
                return -(r - sqrt(max(0f, r * r - d * d)))
            }

            // ── Fin bourrelet vitreux le long du bas du bord (s'efface dans les coins)
            val fx0 = r * 0.35f
            val fx1 = w - r * 0.35f
            fun taper(x: Float): Float = smooth01(min(x - fx0, fx1 - x) / max(r * 0.7f, px * 6f))
            val p1 = rf(0f, 6.3f)
            val p2 = rf(0f, 6.3f)
            fun lipBottom(x: Float): Float =
                edge(x) + px * (1.1f + 0.45f * sin(x / (px * 13f) + p1) + 0.25f * sin(x / (px * 5f) + p2)) * taper(x)
            val step = px * 1.5f
            val xs = buildList { var x = fx0; while (x < fx1) { add(x); x += step }; add(fx1) }
            val lip = Path().apply {
                smooth(xs.map { Offset(it, edge(it) - px * 0.9f * taper(it)) }, true)
                smooth(xs.asReversed().map { Offset(it, lipBottom(it)) }, false)
                close()
            }

            // ── Glaçons en grappes : un long au milieu, des plus courts autour, des trous entre les grappes
            val spikes = mutableListOf<Spike>()
            val drops = mutableListOf<Offset>()
            var ice = lip
            val start = fx0 + max(r * 0.4f, px * 3f)
            val end = fx1 - max(r * 0.4f, px * 3f)
            var x = start + rf(0f, 6f) * px
            while (x < end) {
                // une grappe de 2 à 6 glaçons
                val count = rnd.nextInt(2, 7)
                val peak = rnd.nextInt(0, count)
                val clusterScale = rf(0.7f, 1f)
                for (i in 0 until count) {
                    if (x >= end) break
                    val fromEnd = (min(x - start, end - x) / max((end - start) / 2f, 1f)).coerceIn(0f, 1f)
                    val env = 0.45f + 0.55f * sqrt(fromEnd)
                    val dist = abs(i - peak).toFloat()
                    val len = maxLen * env * clusterScale * (if (dist == 0f) rf(0.82f, 1f) else rf(0.2f, 0.65f) / (1f + dist * 0.4f))
                    if (len < px * 2f) { x += px * rf(1.5f, 3f); continue }
                    val ratio = len / maxLen
                    val half = px * rf(1.5f, 2.2f) * (0.5f + 0.8f * ratio)
                    val top = lipBottom(x) - px * 1.4f // part sous le bourrelet : la jonction disparaît
                    val k = rf(0.85f, 1.3f) // cône plus ou moins creusé, pointe fine
                    val amp = rf(0.05f, 0.11f)
                    val freq = rf(4f, 8f)
                    val ph = rf(0f, 6.3f)
                    val bend = rf(-0.7f, 0.7f) * half
                    val asym = rf(-0.1f, 0.1f)
                    fun profile(s: Float): Float {
                        val taperS = (1f - s).coerceAtLeast(0f).pow(k)
                        val flare = 1f + 0.9f * (1f - smooth01(s / 0.16f)) // base évasée qui se fond dans le bourrelet
                        val ripple = 1f + amp * sin(s * freq * 2f * PI.toFloat() + ph) * (1f - s)
                        return half * taperS * flare * ripple
                    }
                    fun cx(s: Float) = x + bend * s * s + sin(s * 6f + ph) * half * 0.1f * s
                    fun yAt(s: Float) = top + s * (len + px * 1.4f)
                    val n = (len / px * 1.1f).toInt().coerceIn(12, 48)
                    val ss = (0..n).map { it / n.toFloat() }
                    val leftSide = ss.map { s -> Offset(cx(s) - profile(s) * (1f + asym), yAt(s)) }
                    val rightSide = ss.map { s -> Offset(cx(s) + profile(s) * (1f - asym), yAt(s)) }
                    val tip = Offset(cx(1f), yAt(1f))
                    val path = Path().apply {
                        smooth(leftSide, true)
                        lineTo(tip.x, tip.y)
                        smooth(rightSide.asReversed(), false)
                        close()
                    }
                    // arêtes lumineuses, sous le bourrelet seulement
                    val below = ss.filter { it >= 0.12f && it <= 0.86f }
                    val leftEdge = Path().apply { smooth(below.map { s -> Offset(cx(s) - profile(s) * (1f + asym) + px * 0.35f, yAt(s)) }, true) }
                    val rightEdge = Path().apply { smooth(below.map { s -> Offset(cx(s) + profile(s) * (1f - asym) - px * 0.3f, yAt(s)) }, true) }
                    // bandes : reflet (−0.5r → −0.18r) et ombre de réfraction (+0.1r → +0.45r)
                    fun band(a: Float, b: Float) = Path().apply {
                        smooth(ss.map { s -> Offset(cx(s) + profile(s) * a, yAt(s)) }, true)
                        smooth(ss.asReversed().map { s -> Offset(cx(s) + profile(s) * b, yAt(s)) }, false)
                        close()
                    }
                    val streak = band(-0.46f, -0.24f)
                    val shade = band(0.12f, 0.5f)
                    // éclat allongé, en haut côté lumière
                    val gs = rf(0.14f, 0.22f)
                    val glint = Offset(cx(gs) - profile(gs) * 0.4f, yAt(gs)) to Size(max(px * 0.45f, profile(gs) * 0.14f), max(px * 1.2f, len * 0.07f))
                    // quelques renflements marqués sur les grands glaçons
                    val rings = mutableListOf<Path>()
                    if (ratio > 0.45f) {
                        var sr = rf(0.2f, 0.3f)
                        while (sr < 0.8f && rings.size < 3) {
                            val rr = profile(sr)
                            if (rr > px * 1f) {
                                val y0 = yAt(sr)
                                rings += Path().apply {
                                    moveTo(cx(sr) - rr, y0)
                                    quadraticTo(cx(sr), y0 + rr * rf(0.3f, 0.55f), cx(sr) + rr, y0 - rr * rf(-0.1f, 0.15f))
                                }
                            }
                            sr += rf(0.15f, 0.25f)
                        }
                    }
                    val bubbles = if (ratio > 0.5f) {
                        (0 until rnd.nextInt(0, 3)).map {
                            val s = rf(0.15f, 0.5f)
                            Offset(cx(s) + profile(s) * rf(-0.3f, 0.4f), yAt(s)) to px * rf(0.3f, 0.6f)
                        }
                    } else {
                        emptyList()
                    }
                    spikes += Spike(
                        path, leftEdge, rightEdge, streak, shade, top, tip,
                        x - half * 2.2f, x + half * 2.2f + abs(bend), glint, rings, bubbles,
                    )
                    ice = Path().apply { op(ice, path, androidx.compose.ui.graphics.PathOperation.Union) }
                    if (dist == 0f && ratio > 0.7f && rnd.nextFloat() < 0.3f) drops += Offset(tip.x, tip.y + px * 2.8f)
                    // serrés dans la grappe (les bases se touchent)
                    x += half * rf(1.3f, 2.0f)
                }
                // trou entre deux grappes
                x += px * rf(4f, 13f)
            }
            return Icicles(ice, spikes, drops, w, r, maxLen, px)
        }
    }
}

/** Contour lissé (courbes entre les milieux des points). */
private fun Path.smooth(points: List<Offset>, first: Boolean) {
    if (first) moveTo(points[0].x, points[0].y) else lineTo(points[0].x, points[0].y)
    for (i in 1 until points.size) {
        val a = points[i - 1]
        val c = points[i]
        quadraticTo(a.x, a.y, (a.x + c.x) / 2f, (a.y + c.y) / 2f)
    }
    lineTo(points.last().x, points.last().y)
}
