package io.lucarne.tv.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.*
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext


val LocalImages = staticCompositionLocalOf<((String) -> android.graphics.Bitmap?)?> { null }

object UiMode {
    @Volatile var preview = false
    @Volatile var focus: String? = null
    @Volatile var videoStill: ((Int) -> String?)? = null
    @Volatile var scrollY: Int = 0
}

fun Modifier.previewFocus(tag: String): Modifier = if (!UiMode.preview || UiMode.focus != tag) this else composed {
    val r = remember { androidx.compose.ui.focus.FocusRequester() }
    var done by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { if (runCatching { r.requestFocus() }.isSuccess) done = true }
    // élément d'une liste paresseuse : il n'est accroché qu'à la mise en page, le focus est demandé à ce moment-là
    this.focusRequester(r).onGloballyPositioned { if (!done) { done = true; runCatching { r.requestFocus() } } }
}
suspend fun pause(ms: Long) { if (!UiMode.preview) kotlinx.coroutines.delay(ms) }
@Composable
fun LoadEffect(vararg keys: Any?, block: suspend kotlinx.coroutines.CoroutineScope.() -> Unit) {
    if (UiMode.preview) remember(*keys) { runCatching { kotlinx.coroutines.runBlocking { block() } }; 0 }
    else LaunchedEffect(*keys, block = block)
}

suspend fun <T> bg(block: () -> T): T = if (UiMode.preview) block() else withContext(Dispatchers.Default) { block() }

@Composable
fun Img(url: String?, contentDescription: String?, modifier: Modifier = Modifier, contentScale: ContentScale = ContentScale.Crop,
        alignment: Alignment = Alignment.Center, alpha: Float = 1f, colorFilter: ColorFilter? = null, onLoaded: ((Boolean) -> Unit)? = null,
        onFailed: (() -> Unit)? = null) {
    val local = LocalImages.current
    if (local != null) {
        val b = remember(url) { url?.let(local) }
        LaunchedEffect(b) { onLoaded?.invoke(b != null); if (b == null) onFailed?.invoke() }
        if (b != null) androidx.compose.foundation.Image(b.asImageBitmap(), contentDescription, modifier, alignment, contentScale, alpha, colorFilter)
        return
    }
    if (url == null) return
    AsyncImage(url, contentDescription, modifier, alignment = alignment, contentScale = contentScale, alpha = alpha, colorFilter = colorFilter,
        onState = if (onLoaded == null && onFailed == null) null else { s ->
            onLoaded?.invoke(s is coil.compose.AsyncImagePainter.State.Success)
            // échec réel seulement (pas « en cours de chargement »)
            if (s is coil.compose.AsyncImagePainter.State.Error) onFailed?.invoke()
        })
}

private suspend fun smallBitmap(ctx: android.content.Context, local: ((String) -> android.graphics.Bitmap?)?, url: String, w: Int, h: Int): android.graphics.Bitmap? {
    if (local != null) return local(url)
    val r = runCatching { ctx.imageLoader.execute(ImageRequest.Builder(ctx).data(url).size(w, h).allowHardware(false).build()) }.getOrNull()
    return (r?.drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap
}

/** Lecture d'une image de fond : voile sombre à ajouter derrière les textes, teinte de page, ou image à ne pas afficher. */
class BackLook(val scrim: Float, val tint: Color, val hide: Boolean)

@Composable
fun rememberBackLook(url: String?): BackLook? {
    val ctx = LocalContext.current
    val local = LocalImages.current
    var look by remember { mutableStateOf<BackLook?>(null) }
    val live = local == null && !UiMode.preview
    val known = if (live) HeroCache.look(url) else null
    LoadEffect(url) {
        if (url == null || known != null) return@LoadEffect
        if (live) { HeroCache.measure(ctx, url)?.let { look = it }; return@LoadEffect }
        val bmp = smallBitmap(ctx, local, url, 192, 108) ?: return@LoadEffect
        look = bg {
            runCatching { val ib = bmp.asImageBitmap(); val s = backdropScrim(ib); BackLook(s.coerceAtLeast(0f), sobreTint(dominantColor(ib)), s < 0f) }.getOrNull()
        }
    }
    if (url == null) return null
    return known ?: look
}

@Composable
fun rememberLogoFix(url: String?, bg: Color): LogoFix? {
    val ctx = LocalContext.current
    val local = LocalImages.current
    var fix by remember(url, bg) { mutableStateOf<LogoFix?>(null) }
    LoadEffect(url, bg) {
        if (url == null) return@LoadEffect
        val bmp = smallBitmap(ctx, local, url, 300, 120) ?: run { fix = LogoFix.TEXT; return@LoadEffect }
        fix = bg { runCatching { logoFix(bmp.asImageBitmap(), bg) }.getOrDefault(LogoFix.OK) }
    }
    return fix
}

/**
 * Fond plein écran : l'image (alignée en haut à droite), assombrie à gauche pour le texte, fondue en bas dans la couleur
 * de la page ; [scrim] : voile en plus quand l'image est claire ou chargée de texte. Sans image : la couleur de la page.
 */
@Composable
fun PageBackdrop(url: String?, tint: Color, scrim: Float = 0f, bottomFrom: Float = 0.45f, left: Float = 0.9f, poster: String? = null, posterH: androidx.compose.ui.unit.Dp = 300.dp) {
    if (tint.alpha >= 0.999f) DisposableEffect(Unit) { Ambient.covered++; onDispose { Ambient.covered-- } }
    var imageReady by remember(url == null) { mutableStateOf(false) }   // remis à faux quand le fond passe sans image (puis de nouveau avec)
    // Couche mise en cache (une texture) : l'image et ses trois dégradés ne sont plus redessinés à chaque image du défilement
    // des rangées, seulement quand le fond change.
    Box(Modifier.fillMaxSize().graphicsLayer(compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen)
        .then(if (imageReady && url != null) Modifier else Modifier.background(tint))) {
        if (url != null) {
            // l'image précédente reste dessous tant que la nouvelle n'est pas prête (Coil ne peint rien avant) : pas d'éclair
            var shown by remember { mutableStateOf(url) }
            val under = shown
            if (under != null && under != url) Img(under, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = Alignment.TopEnd)
            Img(url, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = Alignment.TopEnd, onLoaded = { ok -> if (ok) { shown = url; imageReady = true } })
        }
        else if (poster != null) {
            // sans image de fond : l'affiche nette à droite (agrandie en fond, une affiche verticale devient floue)
            Img(poster, null, Modifier.align(Alignment.TopEnd).padding(top = TopInset + 10.dp, end = SafeH + 20.dp).height(posterH).aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(12.dp)), contentScale = ContentScale.Crop)
        }
        if (url != null && scrim > 0f) Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(
            0f to Color.Black.copy(alpha = scrim), 0.55f to Color.Black.copy(alpha = scrim * 0.8f), 0.85f to Color.Transparent)))
        val side = BakedGradient.horizontal(0f to tint.copy(alpha = left), 0.42f to tint.copy(alpha = left * 0.55f), 0.78f to Color.Transparent)
        val vert = BakedGradient.vertical(0f to Color.Black.copy(alpha = 0.45f), 0.2f to Color.Transparent, bottomFrom to Color.Transparent,
            (bottomFrom + 0.22f).coerceAtMost(0.98f) to tint.copy(alpha = 0.94f), 1f to tint)
        Box(Modifier.fillMaxSize().drawWithCache {
            val w = size.width; val h = size.height
            onDrawBehind {
                drawBaked(side, size = Size(w * 0.78f, h), toX = 0.78f)
                drawBaked(vert, size = Size(w, h * 0.2f), toY = 0.2f)
                drawBaked(vert, topLeft = Offset(0f, h * bottomFrom), size = Size(w, h * (1f - bottomFrom)), fromY = bottomFrom)
            }
        })
    }
}

/** Logo du titre (traité selon le fond) ou, à défaut / logo illisible, le titre en texte. */
@Composable
fun TitleLogo(title: String, logo: String?, bg: Color, height: Dp, maxWidth: Dp, textSize: Int, maxLines: Int = 2) {
    val fix = rememberLogoFix(logo, bg)
    if (logo == null || fix == LogoFix.TEXT)
        Text(title, fontSize = textSize.sp, lineHeight = (textSize * 1.15f).sp, fontFamily = TitleFont, fontWeight = FontWeight.Normal, color = Color.White, maxLines = maxLines,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = maxWidth))
    else Box(Modifier.height(height).widthIn(max = maxWidth)) {
        if (fix == LogoFix.VEIL) Box(Modifier.matchParentSize().background(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.24f), Color.Transparent))))
        Img(logo, title, Modifier.height(height), contentScale = ContentScale.Fit, alignment = Alignment.CenterStart,
            alpha = if (fix == null) 0f else 1f, colorFilter = if (fix == LogoFix.WHITE) ColorFilter.tint(Color.White) else null)
    }
}

/** Étiquette « EN DIRECT » (rouge, seule couleur vive de l'appli avec la note). */
@Composable
fun LiveBadgeText() {
    Text("EN DIRECT", fontSize = LucarneType.Caption, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp, color = Color.White,
        modifier = Modifier.background(LucarneColors.Live, RoundedCornerShape(5.dp)).padding(horizontal = 6.dp, vertical = 1.dp))
}

/** Petit badge cerclé (« ×3 », « FHD », « ↺ REPLAY »). */
@Composable
fun OutlineBadge(t: String, size: Int = 12) {
    Text(t, fontSize = size.sp, fontWeight = FontWeight.Bold, color = Color.White.copy(alpha = 0.88f), maxLines = 1,
        modifier = Modifier.border(BorderStroke(1.dp, Color.White.copy(alpha = 0.6f)), RoundedCornerShape(5.dp)).padding(horizontal = 5.dp))
}

/** Tuile du logo d'une chaîne : claire pour un logo sombre ([isDarkLogo]), sombre sinon. */
@Composable
fun ChannelLogoTile(url: String?, name: String, w: Dp, h: Dp, dark: Boolean = false, radius: Dp = 8.dp) {
    // logo en erreur : les trois lettres de la chaîne, comme sans logo (avant : une tuile vide)
    var failed by remember(url) { mutableStateOf(false) }
    Box(Modifier.size(w, h).background(if (dark) Color(0xFFF3EFE6) else Color.Black.copy(alpha = 0.42f), RoundedCornerShape(radius)), contentAlignment = Alignment.Center) {
        if (url != null && !failed) Img(url, name, Modifier.fillMaxSize().padding(h * 0.14f), contentScale = ContentScale.Fit, onFailed = { failed = true })
        else Text(name.take(3).uppercase(), fontSize = LucarneType.Caption, fontWeight = FontWeight.Bold, color = if (dark) LucarneColors.Bg else Color.White)
    }
}

@Composable
fun rememberDarkLogo(url: String?): Boolean {
    val ctx = LocalContext.current
    val local = LocalImages.current
    var dark by remember(url) { mutableStateOf(url?.let { DarkLogos.known[it] } ?: false) }
    if (url != null && !DarkLogos.known.containsKey(url)) LoadEffect(url) {
        val bmp = smallBitmap(ctx, local, url, 96, 56) ?: return@LoadEffect
        val d = bg { runCatching { isDarkLogo(bmp.asImageBitmap()) }.getOrDefault(false) }
        DarkLogos.known[url] = d; dark = d
    }
    return dark
}
private object DarkLogos { val known = java.util.concurrent.ConcurrentHashMap<String, Boolean>() }

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun ChannelCard(name: String, logo: String?, now: String?, progress: Float?, modifier: Modifier = Modifier, number: Int? = null, variants: Int = 1,
                archive: Boolean = false, favorite: Boolean = false, w: Dp = 160.dp, onLongClick: (() -> Unit)? = null, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    val dark = rememberDarkLogo(logo)
    Column(Modifier.width(w)) {
        Surface(onClick = onClick, onLongClick = onLongClick,
            modifier = modifier.fillMaxWidth().height(w * 0.56f).onFocusChanged { focused = it.isFocused }.ambientOnFocus(logo),
            shape = ClickableSurfaceDefaults.shape(shape),
            colors = ClickableSurfaceDefaults.colors(containerColor = LucarneColors.Card.copy(alpha = 0.88f), focusedContainerColor = LucarneColors.Glass,
                contentColor = Color.White, focusedContentColor = Color.White),
            scale = focusScale(cardScale()),
            border = ClickableSurfaceDefaults.border(border = Border(BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)), shape = shape),
                focusedBorder = focusRing(12.dp)),
            glow = sobreGlow(),
        ) {
            Box(Modifier.fillMaxSize()) {
                number?.let { Text("$it", fontSize = LucarneType.Caption, fontWeight = FontWeight.SemiBold, color = Color.White.copy(alpha = 0.8f), modifier = Modifier.padding(8.dp)) }
                Row(Modifier.align(Alignment.TopEnd).padding(7.dp), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (archive) Text("↺", fontSize = LucarneType.Caption, fontWeight = FontWeight.Bold, color = Color.White.copy(alpha = 0.85f))
                    if (variants > 1) OutlineBadge("×$variants", 11)
                }
                Box(Modifier.align(Alignment.Center).size(w * 0.5f, w * 0.24f).let { if (dark) it.background(Color(0xFFF3EFE6), RoundedCornerShape(6.dp)) else it },
                    contentAlignment = Alignment.Center) {
                    var failed by remember(logo) { mutableStateOf(logo == null) }
                    if (failed) Text(name, fontSize = LucarneType.Body, fontWeight = FontWeight.Bold, color = Color.White, textAlign = TextAlign.Center, maxLines = 2)
                    if (logo != null) Img(logo, name, Modifier.fillMaxSize().padding(3.dp), contentScale = ContentScale.Fit, onFailed = { failed = true })
                }
                Row(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = 9.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    ProgressBar(progress ?: 0f, Modifier.weight(1f), Color.White, 2.5.dp)
                    if (favorite) { Spacer(Modifier.width(6.dp)); Text(FAV_ON, fontSize = LucarneType.Caption, color = FavColor) }
                }
            }
        }
        Text(name, fontSize = LucarneType.Body, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = if (focused) 11.dp else 7.dp))
        Text(now ?: "", fontSize = LucarneType.Caption, color = LucarneColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Titre d'une rangée (20 sp, gras), aligné sur la marge de sécurité. */
@Composable
fun RowHeader(text: String, modifier: Modifier = Modifier) {
    Text(text, fontSize = LucarneType.Title, fontWeight = FontWeight.Bold, color = Color.White, modifier = modifier.padding(start = SafeH, top = 14.dp))
}

/** Grand numéro des « Tendances » (1 à 10), posé contre l'affiche. */
@Composable
fun RankNumber(n: Int, posterHeight: Dp = 192.dp) {
    // le chiffre, haut comme la moitié de l'affiche, posé en bas contre elle (10 : un peu plus étroit)
    Box(Modifier.width(if (n >= 10) 96.dp else 64.dp).height(posterHeight), contentAlignment = Alignment.BottomEnd) {
        Text("$n", fontSize = 92.sp, lineHeight = 92.sp, fontWeight = FontWeight.Bold, color = Color.White.copy(alpha = 0.92f), maxLines = 1, softWrap = false,
            letterSpacing = (-4).sp, modifier = Modifier.offset(y = 14.dp))
    }
}

@Composable
fun ScrollVeil(page: androidx.compose.foundation.ScrollState, tint: Color) {
    Box(Modifier.fillMaxSize().drawBehind { val f = (page.value / 260f).coerceIn(0f, 1f); if (f > 0f) drawRect(tint, alpha = 0.82f * f) })
}

fun Modifier.scrollTopFade(page: androidx.compose.foundation.ScrollState, tint: Color): Modifier = this.drawWithContent {
    drawContent()
    val f = (page.value / 90f).coerceIn(0f, 1f)
    if (f > 0f) drawBaked(BakedGradient.vertical(0f to tint, 0.35f to tint.copy(alpha = 0.85f), 1f to tint.copy(alpha = 0f)),
        size = Size(size.width, 54.dp.toPx()), alpha = f)
}
