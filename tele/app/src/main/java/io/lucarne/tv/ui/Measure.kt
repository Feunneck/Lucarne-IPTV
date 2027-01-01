package io.lucarne.tv.ui

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp


private fun mix(a: Color, b: Color, t: Float) = Color(a.red + (b.red - a.red) * t, a.green + (b.green - a.green) * t, a.blue + (b.blue - a.blue) * t, 1f)

/** Couleur dominante d'une image, assombrie pour servir de fond de page (pixels pondérés par leur saturation). */
fun dominantColor(img: ImageBitmap): Color {
    val step = maxOf(1, minOf(img.width, img.height) / 24)
    val px = IntArray(img.width * img.height)
    img.readPixels(px)
    var r = 0.0; var g = 0.0; var b = 0.0; var wt = 0.0
    for (y in 0 until img.height / step) for (x in 0 until img.width / step) {
        val c = px[(y * step) * img.width + x * step]
        val cr = (c shr 16 and 0xff) / 255.0; val cg = (c shr 8 and 0xff) / 255.0; val cb = (c and 0xff) / 255.0
        val mx = maxOf(cr, cg, cb); val mn = minOf(cr, cg, cb)
        val k = 0.05 + (if (mx <= 0.0) 0.0 else (mx - mn) / mx) * mx
        r += cr * k; g += cg * k; b += cb * k; wt += k
    }
    return mix(LucarneColors.Bg, Color((r / wt).toFloat(), (g / wt).toFloat(), (b / wt).toFloat()), 0.42f)
}

/** Logo sombre (bleu nuit, noir) : posé sur une tuile claire pour rester lisible. Calculé une fois, au chargement du logo. */
fun isDarkLogo(img: ImageBitmap): Boolean {
    val px = IntArray(img.width * img.height); img.readPixels(px)
    var lum = 0.0; var n = 0
    for (c in px) { if ((c ushr 24) < 128) continue
        lum += 0.2126 * (c shr 16 and 0xff) + 0.7152 * (c shr 8 and 0xff) + 0.0722 * (c and 0xff); n++ }
    return n > 0 && lum / n < 70
}

/** Fondu des bords d'une rangée qui défile (pastilles, zapping) : rien de coupé net. [left] seulement si la rangée a défilé. */
fun Modifier.edgeFade(left: Boolean, right: Boolean = true, width: Dp = 28.dp): Modifier = if (Gpu.sobre) this else this   // un calque hors écran de moins sur un petit boîtier
    .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
    .drawWithContent {
        drawContent()
        val f = (width.toPx() / size.width).coerceIn(0f, 0.3f)
        drawRect(Brush.horizontalGradient(0f to (if (left) Color.Transparent else Color.Black), f to Color.Black, 1f - f to Color.Black,
            1f to (if (right) Color.Transparent else Color.Black)), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
    }

/** Teinte de page : gris neutre à peine coloré par l'image (le style gris anthracite est presque monochrome). */
fun sobreTint(dominant: Color?): Color = dominant?.let { Color(LucarneColors.Bg.red * 0.72f + it.red * 0.28f, LucarneColors.Bg.green * 0.72f + it.green * 0.28f, LucarneColors.Bg.blue * 0.72f + it.blue * 0.28f) } ?: LucarneColors.Bg

private fun lum(c: Int) = (0.2126 * (c shr 16 and 0xff) + 0.7152 * (c shr 8 and 0xff) + 0.0722 * (c and 0xff)) / 255.0

fun backdropScrim(img: ImageBitmap): Float {
    val w = img.width; val h = img.height
    val cw: Int; val ch: Int; val ox: Int
    if (w * 9 > h * 16) { ch = h; cw = h * 16 / 9; ox = w - cw } else { cw = w; ch = w * 9 / 16; ox = 0 }
    val px = IntArray(w * h); img.readPixels(px)
    // grille de 96 × 54 cases ; chaque case = moyenne de 4 points (comme une image réduite)
    val gx = 96; val gy = 54
    fun cell(i: Int, j: Int): Double {
        var t = 0.0
        for (a in 0..1) for (b in 0..1) {
            val x = (ox + (i + 0.25 + a * 0.5) * cw / gx).toInt().coerceIn(0, w - 1); val y = ((j + 0.25 + b * 0.5) * ch / gy).toInt().coerceIn(0, h - 1)
            t += lum(px[y * w + x])
        }
        return t / 4
    }
    var sum = 0.0; var n = 0; var edges = 0
    for (j in (gy * 0.1).toInt() until (gy * 0.75).toInt()) {
        var prev = -1.0
        for (i in 0 until (gx * 0.6).toInt()) {
            val l = cell(i, j); sum += l; n++
            if (prev >= 0 && kotlin.math.abs(l - prev) > 0.18) edges++
            prev = l
        }
    }
    val l = (sum / n).toFloat(); val busy = edges.toFloat() / n
    return when {
        l > 0.85f || (l > 0.6f && busy > 0.08f) -> -1f
        else -> (((l - 0.2f) / 0.4f).coerceIn(0f, 1f) * 0.55f + if (busy > 0.1f) 0.15f else 0f).coerceAtMost(0.7f)
    }
}

/** Traitement d'un logo de titre selon le fond : tel quel, passé en blanc (logo d'une seule couleur trop sombre), petit
 *  voile clair derrière (logo coloré trop sombre), ou titre en texte (logo trop fin et peu lisible). */
enum class LogoFix { OK, WHITE, VEIL, TEXT }

fun logoFix(logo: ImageBitmap, bg: Color): LogoFix {
    val w = logo.width; val h = logo.height
    val px = IntArray(w * h); logo.readPixels(px)
    return logoFix(px, w, h, bg)
}

/** Même calcul sur des pixels ARGB (testé dans LogoFixTest). */
fun logoFix(px: IntArray, w: Int, h: Int, bg: Color): LogoFix {
    val step = maxOf(1, maxOf(w, h) / 200)
    var n = 0; var tot = 0; var l = 0.0; var sat = 0.0
    var y = 0
    while (y < h) { var x = 0
        while (x < w) { val c = px[y * w + x]; tot++
            if ((c ushr 24) > 128) { n++; l += lum(c)
                val r = (c shr 16 and 0xff) / 255.0; val g = (c shr 8 and 0xff) / 255.0; val b = (c and 0xff) / 255.0
                val mx = maxOf(r, g, b); sat += if (mx <= 0.0) 0.0 else (mx - minOf(r, g, b)) / mx }
            x += step }
        y += step }
    if (n == 0) return LogoFix.TEXT
    if (n.toFloat() / tot > 0.85f) return LogoFix.TEXT
    val contrast = l / n - (0.2126 * bg.red + 0.7152 * bg.green + 0.0722 * bg.blue)
    return when {
        contrast >= 0.25 -> LogoFix.OK
        n.toFloat() / tot < 0.08f -> LogoFix.TEXT
        sat / n < 0.6 -> LogoFix.WHITE
        else -> LogoFix.VEIL
    }
}
