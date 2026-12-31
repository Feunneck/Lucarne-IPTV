package io.lucarne.tv.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import androidx.compose.ui.unit.sp
import androidx.tv.material3.*


fun Modifier.glass(shape: Shape = RoundedCornerShape(16.dp), alpha: Float = 0.86f): Modifier = this
    .background(LucarneColors.Panel.copy(alpha = alpha), shape)
    .border(BorderStroke(1.dp, Color.White.copy(alpha = 0.13f)), shape)

/**
 * Déborde dans les marges latérales ([start] à gauche, [end] à droite) : une rangée qui défile va jusqu'au bord de l'écran
 * (la carte suivante s'y devine) au lieu d'être coupée net à 48 dp du bord. À compenser par un contentPadding équivalent.
 */
fun Modifier.bleed(start: Dp, end: Dp = start): Modifier = layout { m, c ->
    val s = start.roundToPx(); val e = end.roundToPx()
    val p = m.measure(c.offset(horizontal = s + e))
    layout((p.width - s - e).coerceAtLeast(0), p.height) { p.place(-s, 0) }
}

/** Fondu du bord gauche d'une rangée qui a défilé (même principe que [fadeEnd]). */
fun Modifier.fadeStart(background: Color = LucarneColors.Bg, width: Dp = 32.dp, visible: () -> Boolean = { true }): Modifier = this
    .drawWithContent {
        drawContent()
        if (!visible()) return@drawWithContent
        val w = width.toPx()
        drawRect(Brush.horizontalGradient(0f to background, 1f to background.copy(alpha = 0f), startX = 0f, endX = w),
            size = androidx.compose.ui.geometry.Size(w, size.height))
    }

/** Fondu du bord droit d'une rangée qui continue (dégradé de la couleur du fond, sans calque hors écran). */
fun Modifier.fadeEnd(background: Color = LucarneColors.Bg, width: Dp = 48.dp, visible: () -> Boolean = { true }): Modifier = this
    .drawWithContent {
        drawContent()
        if (!visible()) return@drawWithContent
        val w = width.toPx()
        drawRect(Brush.horizontalGradient(0f to background.copy(alpha = 0f), 1f to background, startX = size.width - w, endX = size.width),
            topLeft = androidx.compose.ui.geometry.Offset(size.width - w, 0f), size = androidx.compose.ui.geometry.Size(w, size.height))
    }

/**
 * Défilement au focus qui garde l'élément à [top] du haut et à [bottom] du bas de la zone qui défile : l'élément sélectionné
 * ne finit jamais sous un fondu ([fadeTop] / [fadeBottom]) ni dans la marge de sécurité du bas. À fournir par
 * LocalBringIntoViewSpec autour de la liste verticale seulement (les rangées horizontales dedans gardent le réglage d'origine).
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun rememberEdgeIntoView(top: Dp, bottom: Dp): androidx.compose.foundation.gestures.BringIntoViewSpec {
    val d = androidx.compose.ui.platform.LocalDensity.current
    val t = with(d) { top.toPx() }; val b = with(d) { bottom.toPx() }
    return remember(t, b) {
        object : androidx.compose.foundation.gestures.BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                // élément trop grand pour les deux marges : marges réduites d'autant
                val room = (containerSize - size).coerceAtLeast(0f)
                val k = if (t + b > room && t + b > 0f) room / (t + b) else 1f
                val lead = t * k; val trail = containerSize - b * k
                val end = offset + size
                return when {
                    offset < lead -> offset - lead
                    end > trail -> end - trail
                    else -> 0f
                }
            }
        }
    }
}

/** Titre d'une rangée (20 sp, gras) suivi de son nombre d'éléments en gris. */
@Composable
fun SectionHeader(text: String, count: Int? = null, modifier: Modifier = Modifier, note: String? = null) {
    Row(modifier, verticalAlignment = Alignment.Bottom) {
        Text(text, fontSize = LucarneType.Title, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1)
        if (count != null) { Spacer(Modifier.width(10.dp)); Text(fmtCount(count), fontSize = LucarneType.Label, color = LucarneColors.Muted, maxLines = 1, modifier = Modifier.padding(bottom = 2.dp)) }
        if (note != null) { Spacer(Modifier.width(10.dp)); Text(note, fontSize = LucarneType.Caption, color = LucarneColors.Muted, maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.padding(bottom = 2.dp)) }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun FocusCard(onClick: () -> Unit, modifier: Modifier = Modifier, onLongClick: (() -> Unit)? = null, radius: Dp = 12.dp, scale: Float = cardScale(),
              container: Color = LucarneColors.Card.copy(alpha = 0.88f), content: @Composable BoxScope.() -> Unit) {
    val shape = RoundedCornerShape(radius)
    Surface(onClick = onClick, onLongClick = onLongClick, modifier = modifier,
        shape = ClickableSurfaceDefaults.shape(shape),
        colors = ClickableSurfaceDefaults.colors(containerColor = container, focusedContainerColor = LucarneColors.Glass,
            contentColor = Color.White, focusedContentColor = Color.White),
        scale = focusScale(scale),
        border = ClickableSurfaceDefaults.border(border = Border(BorderStroke(1.dp, Color.White.copy(alpha = 0.10f)), shape = shape),
            focusedBorder = focusRing(radius)),
        glow = sobreGlow(),
    ) { Box(Modifier.fillMaxSize(), content = content) }
}

/**
 * Anneau de focus des images (affiches, cartes de chaîne, cartes Sport) —, « plus jolis les encadrés
 * sur les photos ») : liseré blanc de 3 dp détaché de l'image par 4 dp d'espace, coins arrondis assortis (comme Google TV).
 */
fun focusRing(radius: Dp): Border = Border(BorderStroke(3.dp, LucarneColors.GlassBorder), inset = 4.dp, shape = RoundedCornerShape(radius + 4.dp))

/** Touche ou petite pastille : gris bouton au repos, blanche au focus avec texte sombre (comme [LucarneButton]). */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun KeyCap(onClick: () -> Unit, modifier: Modifier = Modifier, selected: Boolean = false, radius: Dp = 9.dp, scale: Float = 1.08f,
           content: @Composable BoxScope.() -> Unit) {
    val shape = RoundedCornerShape(radius)
    Surface(onClick = onClick, modifier = modifier,
        shape = ClickableSurfaceDefaults.shape(shape),
        // style streaming : comme la capsule, focus en clair translucide + fin liseré, texte blanc
        colors = ClickableSurfaceDefaults.colors(containerColor = if (selected) Color.White.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.08f),
            focusedContainerColor = Color.White.copy(alpha = 0.30f), contentColor = LucarneColors.Text, focusedContentColor = Color.White),
        scale = focusScale(scale),
        border = ClickableSurfaceDefaults.border(border = Border(BorderStroke(1.dp, Color.White.copy(alpha = if (selected) 0f else 0.10f)), shape = shape),
            focusedBorder = Border(BorderStroke(1.5.dp, Color.White.copy(alpha = 0.9f)), shape = shape)),
        glow = sobreGlow(),
    ) { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center, content = content) }
}

fun Modifier.shotFocus(tag: String): Modifier = if (!UiMode.preview || UiMode.focus != tag) this else composed {
    val r = remember { FocusRequester() }
    var got by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        repeat(40) {
            if (got) return@LaunchedEffect
            runCatching { r.requestFocus() }
            kotlinx.coroutines.delay(25)
        }
    }
    // composé tard (vue choisie après lecture des préférences) : on demande aussi dès la mise en page
    this.onFocusChanged { if (it.isFocused || it.hasFocus) got = true }.focusRequester(r)
        .onGloballyPositioned { if (!got) runCatching { r.requestFocus() } }
}

fun previewStart(prefix: String): Int {
    if (!UiMode.preview) return 0
    val f = UiMode.focus ?: return 0
    if (!f.startsWith(prefix)) return 0
    return ((f.removePrefix(prefix).toIntOrNull() ?: 0) - 2).coerceAtLeast(0)
}

@OptIn(ExperimentalTvMaterial3Api::class)
fun focusScale(focused: Float) = ClickableSurfaceDefaults.scale(focusedScale = focused, pressedScale = focused * 0.97f)
