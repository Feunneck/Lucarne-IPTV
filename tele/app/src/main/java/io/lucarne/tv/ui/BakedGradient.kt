package io.lucarne.tv.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.roundToInt

object BakedGradient {
    private const val MAX = 24
    private val cache = object : LinkedHashMap<String, ImageBitmap>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?) = size > MAX
    }

    private fun key(kind: String, stops: Array<out Pair<Float, Color>>, extra: String = "") =
        kind + extra + stops.joinToString("|") { "${it.first}:${it.second.value}" }

    private fun bake(w: Int, h: Int, brush: Brush): ImageBitmap {
        val img = ImageBitmap(w, h)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(img), Size(w.toFloat(), h.toFloat())) { drawRect(brush) }
        return img
    }

    /** Dégradé horizontal (gauche → droite) sur toute la largeur de la zone. */
    fun horizontal(vararg stops: Pair<Float, Color>): ImageBitmap = synchronized(cache) {
        cache.getOrPut(key("h", stops)) { bake(256, 1, Brush.horizontalGradient(*stops, startX = 0f, endX = 256f)) }
    }

    /** Dégradé vertical (haut → bas) sur toute la hauteur de la zone. */
    fun vertical(vararg stops: Pair<Float, Color>): ImageBitmap = synchronized(cache) {
        cache.getOrPut(key("v", stops)) { bake(1, 256, Brush.verticalGradient(*stops, startY = 0f, endY = 256f)) }
    }

    /**
     * Dégradé radial pour une zone au format 16:9 : centre ([cx], [cy]) en fractions de la zone, rayon [r] en fraction
     * de sa largeur. Image 192 × 108.
     */
    fun radial(cx: Float, cy: Float, r: Float, vararg stops: Pair<Float, Color>): ImageBitmap = synchronized(cache) {
        cache.getOrPut(key("r", stops, "$cx,$cy,$r;")) {
            bake(192, 108, Brush.radialGradient(*stops, center = Offset(192 * cx, 108 * cy), radius = 192 * r))
        }
    }
}

/**
 * Dessine [part] de l'image cuite [img] (fractions 0..1 de l'image, le long des deux axes) dans le rectangle
 * [topLeft] / [size] : sert à ne peindre que la partie visible d'un dégradé (le reste est transparent).
 */
fun DrawScope.drawBaked(img: ImageBitmap, topLeft: Offset = Offset.Zero, size: Size = this.size,
                        fromX: Float = 0f, toX: Float = 1f, fromY: Float = 0f, toY: Float = 1f, alpha: Float = 1f, colorFilter: ColorFilter? = null) {
    val sx = (img.width * fromX).roundToInt().coerceIn(0, img.width - 1)
    val sy = (img.height * fromY).roundToInt().coerceIn(0, img.height - 1)
    val sw = ((img.width * toX).roundToInt() - sx).coerceAtLeast(1)
    val sh = ((img.height * toY).roundToInt() - sy).coerceAtLeast(1)
    drawImage(img, IntOffset(sx, sy), IntSize(sw, sh),
        IntOffset(topLeft.x.roundToInt(), topLeft.y.roundToInt()), IntSize(size.width.roundToInt(), size.height.roundToInt()),
        alpha = alpha, colorFilter = colorFilter, filterQuality = FilterQuality.Low)
}
