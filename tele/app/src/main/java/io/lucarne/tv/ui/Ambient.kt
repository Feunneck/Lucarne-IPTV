package io.lucarne.tv.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import coil.imageLoader
import coil.request.ImageRequest
import kotlinx.coroutines.launch

object Ambient {
    /** Teinte du contenu en focus ; null = pas de teinte (halo gris neutre). */
    var color by mutableStateOf<Color?>(null)
    var covered by mutableIntStateOf(0)
    internal val cache = java.util.concurrent.ConcurrentHashMap<String, Color>()
    internal val NONE = Color.Unspecified
    internal val dark = java.util.concurrent.ConcurrentHashMap<String, Boolean>()
}

/**
 * Blason sombre : clarté moyenne des points opaques sous 0,3 (Utah Jazz, bleu nuit et noir : invisible sur le fond de carte
 * assombri). Les points transparents ne comptent pas. Testable sur PC.
 */
fun isDarkImage(px: IntArray, w: Int, h: Int): Boolean {
    if (w <= 0 || h <= 0) return false
    val step = maxOf(1, minOf(w, h) / 32)
    var sum = 0.0; var n = 0
    var y = 0
    while (y < h) {
        var x = 0
        while (x < w) {
            val c = px[y * w + x]
            if ((c ushr 24) >= 128) {
                sum += 0.2126 * (c shr 16 and 0xff) / 255.0 + 0.7152 * (c shr 8 and 0xff) / 255.0 + 0.0722 * (c and 0xff) / 255.0; n++
            }
            x += step
        }
        y += step
    }
    return n > 0 && sum / n < 0.3
}

@Composable
fun rememberDarkImage(url: String?): Boolean {
    val ctx = LocalContext.current
    val local = LocalImages.current
    var d by remember(url) { mutableStateOf(url?.let { Ambient.dark[it] } ?: false) }
    if (url != null && !Ambient.dark.containsKey(url)) LoadEffect(url) {
        val bmp = smallBitmap(ctx, local, url) ?: return@LoadEffect
        d = bg { runCatching { val w = bmp.width; val h = bmp.height; val px = IntArray(w * h); bmp.getPixels(px, 0, w, 0, 0, w, h); isDarkImage(px, w, h) }.getOrDefault(false) }
        Ambient.dark[url] = d
    }
    return d
}

private suspend fun smallBitmap(ctx: android.content.Context, local: ((String) -> android.graphics.Bitmap?)?, url: String): android.graphics.Bitmap? =
    if (local != null) local(url) else runCatching {
        (ctx.imageLoader.execute(ImageRequest.Builder(ctx).data(url).size(64, 64).allowHardware(false).build()).drawable
            as? android.graphics.drawable.BitmapDrawable)?.bitmap
    }.getOrNull()

/**
 * Teinte vive d'une image : moyenne des points pondérée par la saturation et la clarté (les pixels transparents d'un logo et
 * les gris ne comptent pas), puis éclaircie à une luminosité fixe pour que le halo ait la même force sur toutes les images.
 * null si l'image est presque grise (logo noir et blanc) : on garde alors le halo neutre.
 */
fun ambientHue(img: ImageBitmap): Color? {
    val w = img.width; val h = img.height
    if (w <= 0 || h <= 0) return null
    val px = IntArray(w * h); img.readPixels(px)
    return ambientHue(px, w, h)
}

/** [ambientHue] sur des points ARGB (testable sur PC). */
fun ambientHue(px: IntArray, w: Int, h: Int): Color? {
    if (w <= 0 || h <= 0) return null
    val step = maxOf(1, minOf(w, h) / 32)
    // 12 familles de teinte : on garde la plus présente (le rouge OU le bleu d'un logo bicolore, jamais leur mélange violet)
    val bins = 12
    val r = DoubleArray(bins); val g = DoubleArray(bins); val b = DoubleArray(bins); val wt = DoubleArray(bins)
    var total = 0.0; var n = 0
    var y = 0
    while (y < h) {
        var x = 0
        while (x < w) {
            val c = px[y * w + x]
            if ((c ushr 24) >= 128) {
                val cr = (c shr 16 and 0xff) / 255.0; val cg = (c shr 8 and 0xff) / 255.0; val cb = (c and 0xff) / 255.0
                val mx = maxOf(cr, cg, cb); val mn = minOf(cr, cg, cb)
                val sat = if (mx <= 0.0) 0.0 else (mx - mn) / mx
                val k = sat * sat * mx
                n++
                if (k > 0.0) {
                    val d = mx - mn
                    var hue = when (mx) { cr -> ((cg - cb) / d) % 6.0; cg -> (cb - cr) / d + 2.0; else -> (cr - cg) / d + 4.0 } * 60.0
                    if (hue < 0) hue += 360.0
                    val i = ((hue / 360.0 * bins).toInt()).coerceIn(0, bins - 1)
                    r[i] += cr * k; g[i] += cg * k; b[i] += cb * k; wt[i] += k; total += k
                }
            }
            x += step
        }
        y += step
    }
    if (n == 0 || total / n < 0.02) return null
    // famille dominante, avec ses deux voisines (une teinte à cheval sur deux cases reste entière)
    val best = (0 until bins).maxBy { wt[(it + bins - 1) % bins] + wt[it] + wt[(it + 1) % bins] }
    var sr = 0.0; var sg = 0.0; var sb = 0.0; var sw = 0.0
    for (j in -1..1) { val i = (best + j + bins) % bins; sr += r[i]; sg += g[i]; sb += b[i]; sw += wt[i] }
    if (sw <= 0.0) return null
    val cr = sr / sw; val cg = sg / sw; val cb = sb / sw
    val mx = maxOf(cr, cg, cb).coerceAtLeast(1e-3)
    // même éclat pour toutes les teintes : composante la plus forte ramenée à 0,85
    val f = 0.85 / mx
    return Color((cr * f).toFloat().coerceIn(0f, 1f), (cg * f).toFloat().coerceIn(0f, 1f), (cb * f).toFloat().coerceIn(0f, 1f))
}

private suspend fun measureAmbient(ctx: android.content.Context, local: ((String) -> android.graphics.Bitmap?)?, url: String): Color? {
    Ambient.cache[url]?.let { return it.takeIf { c -> c != Ambient.NONE } }
    val bmp = if (local != null) local(url) else runCatching {
        (ctx.imageLoader.execute(ImageRequest.Builder(ctx).data(url).size(64, 64).allowHardware(false).build()).drawable
            as? android.graphics.drawable.BitmapDrawable)?.bitmap
    }.getOrNull()
    if (bmp == null) return null
    val c = bg { runCatching { ambientHue(bmp.asImageBitmap()) }.getOrNull() }
    Ambient.cache[url] = c ?: Ambient.NONE
    return c
}

fun Modifier.ambientOnFocus(url: String?): Modifier = composed {
    val ctx = LocalContext.current
    val local = LocalImages.current
    val scope = rememberCoroutineScope()
    this.onFocusChanged { f ->
        if (!f.isFocused && !f.hasFocus) return@onFocusChanged
        AmbientFocus.url = url
        val u = url ?: run { Ambient.color = null; return@onFocusChanged }
        val known = Ambient.cache[u]
        if (known != null) { Ambient.color = known.takeIf { it != Ambient.NONE }; return@onFocusChanged }
        if (local != null) { Ambient.color = kotlinx.coroutines.runBlocking { measureAmbient(ctx, local, u) }; return@onFocusChanged }
        scope.launch { val c = measureAmbient(ctx, null, u); if (AmbientFocus.url == u) Ambient.color = c }
    }
}

@Composable
fun rememberImageHue(url: String?): Color? {
    val ctx = LocalContext.current
    val local = LocalImages.current
    var c by remember(url) { mutableStateOf(url?.let { Ambient.cache[it] }?.takeIf { it != Ambient.NONE }) }
    if (url != null && !Ambient.cache.containsKey(url)) LoadEffect(url) { c = measureAmbient(ctx, local, url) }
    return c
}

/** Le halo suit l'image [url] (logo de la chaîne mise en avant du Guide), sans dépendre d'un focus. */
@Composable
fun AmbientFollow(url: String?) {
    val ctx = LocalContext.current
    val local = LocalImages.current
    LoadEffect(url) {
        AmbientFocus.url = url
        val c = url?.let { measureAmbient(ctx, local, it) }
        if (AmbientFocus.url == url) Ambient.color = c
    }
}

private object AmbientFocus { @Volatile var url: String? = null }

@Composable
fun AmbientHalo(modifier: Modifier = Modifier) {
    val target = Ambient.color ?: NeutralHalo
    val c = if (Gpu.light || UiMode.preview) target   // puce légère : changement direct (une seule image du halo à cuire)
        else animateColorAsState(target, tween(450), label = "halo").value
    if (Ambient.covered > 0) return
    val halo = BakedGradient.radial(0.56f, 0.22f, 0.62f, 0f to Color.White.copy(alpha = 0.34f), 0.45f to Color.White.copy(alpha = 0.13f), 1f to Color.Transparent)
    val haloTint = androidx.compose.ui.graphics.ColorFilter.tint(c, androidx.compose.ui.graphics.BlendMode.SrcIn)
    Box(modifier.fillMaxSize().drawBehind {
        drawBaked(halo, colorFilter = haloTint)
    })
}

fun cardScale(): Float = if (io.lucarne.tv.BuildConfig.LIGHT) 1f else 1.05f

/** Halo sans contenu en focus : gris bleuté très léger (la page ne paraît jamais noire et plate). */
private val NeutralHalo = Color(0xFF5F8F7B)
