package io.lucarne.tv.v2

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import io.lucarne.tv.ui.EntryIcon
import io.lucarne.tv.ui.LucarneColors
import io.lucarne.tv.ui.LucarneIcon
import io.lucarne.tv.ui.Outfit

/**
 * « À la une », comme en haut de l'iPhone : sept nouveautés en grand, leurs boutons, les points dessous. L'image, le titre et les
 * infos sont ceux du grand tableau. Droite après le dernier bouton : titre suivant ; Gauche avant le premier : le précédent, puis le menu.
 * Avance seule toutes les 8 secondes (12 sur un petit boîtier, un seul tour), jamais quand on hésite sur « Ma liste » ou « Fiche » ni
 * appli en arrière-plan ; chaque touche relance l'attente.
 */
@Composable
internal fun UneShelf(
    items: List<Item>, startId: String?, req: FocusRequester, actions: AccueilActions, elsewhere: Boolean,
    onUp: (() -> Unit)?, onShow: (Item) -> Unit,
) {
    var index by remember(items.map { it.id }) { mutableIntStateOf(items.indexOfFirst { it.id == startId }.coerceAtLeast(0)) }
    val item = items[index.coerceIn(items.indices)]
    var inside by remember { mutableStateOf(false) }
    var touch by remember { mutableIntStateOf(0) }
    val active = io.lucarne.tv.ui.LocalTabActive.current
    var menuOpen by remember { mutableStateOf(false) }   // menu d'appui long ouvert : rien ne bouge derrière
    fun go(to: Int) { index = to; touch++; onShow(items[to]) }
    var onMain by remember { mutableStateOf(false) }
    var alone by remember(touch) { mutableIntStateOf(0) }   // titres passés sans une seule touche
    val moved = remember { longArrayOf(0L) }; val before = remember { arrayOfNulls<Item>(1) }
    val life = androidx.compose.ui.platform.LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(index, touch, inside, onMain, elsewhere, active, menuOpen, life) {
        val sobre = io.lucarne.tv.ui.Gpu.sobre
        if (!active || elsewhere && !inside || inside && !onMain || menuOpen || items.size < 2 || sobre && alone >= items.size || io.lucarne.tv.ui.UiMode.preview) return@LaunchedEffect
        life.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            kotlinx.coroutines.delay(if (sobre) 12_000 else 8_000)
            before[0] = item; moved[0] = android.os.SystemClock.uptimeMillis(); alone++
            index = (index + 1) % items.size; onShow(items[index])
        }
    }
    val serie = item.id.startsWith("series:")
    // « Fiche » n'existe que pour un film : s'il disparaît sous le focus, le focus revient au premier bouton
    val wasInside = remember(serie) { inside }
    LaunchedEffect(serie) { if (wasInside) runCatching { req.requestFocus() } }
    // OK pressé à l'instant où la une change toute seule : c'est le titre qu'on lisait qui part
    fun aimed() = before[0]?.takeIf { android.os.SystemClock.uptimeMillis() - moved[0] < 500 } ?: item
    Column(Modifier.fillMaxSize().padding(start = 28.dp, top = 6.dp).onFocusChanged { inside = it.hasFocus; if (it.hasFocus) { menuOpen = false; onShow(item) } }
        .onPreviewKeyEvent { e -> if (e.type == KeyEventType.KeyDown) touch++
            if (e.key == Key.DirectionUp) { if (e.type == KeyEventType.KeyDown) onUp?.invoke(); true } else false }) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val menu = { menuOpen = true; actions.leave("une|" + item.id); actions.menu(item, "une", req) }
            UneButton(if (serie) "Épisodes" else if (item.progress != null) "Reprendre" else "Lecture", if (serie) Glyph.SERIES else Glyph.PLAY, Modifier.focusRequester(req).onFocusChanged { onMain = it.isFocused }
                .onPreviewKeyEvent { e -> if (e.key == Key.DirectionLeft && index > 0) { if (e.type == KeyEventType.KeyDown) go(index - 1); true } else false }, menu) {
                val x = aimed(); actions.leave("une|" + x.id); if (x.id.startsWith("series:")) actions.open(x) else actions.play(x) }
            val next = Modifier.onPreviewKeyEvent { e -> if (e.key == Key.DirectionRight) { if (e.type == KeyEventType.KeyDown) { go((index + 1) % items.size); runCatching { req.requestFocus() } }; true } else false }
            UneButton("Ma liste", if (actions.isFav(item)) Glyph.CHECK else Glyph.PLUS, if (serie) next else Modifier, menu) { actions.fav(item) }
            if (!serie) UneButton("Fiche", null, next, menu) { actions.leave("une|" + item.id); actions.open(item) }
        }
        Row(Modifier.padding(top = 14.dp, start = 2.dp), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            for (i in items.indices) Box(Modifier.size(if (i == index) 20.dp else 6.dp, 6.dp).background(Color.White.copy(alpha = if (i == index) 0.95f else 0.28f), RoundedCornerShape(3.dp)))
        }
    }
}

internal enum class Glyph { PLAY, SERIES, PLUS, CHECK }

@Composable
internal fun GlyphIcon(g: Glyph, tint: Color, size: androidx.compose.ui.unit.Dp) {
    if (g == Glyph.SERIES) LucarneIcon(EntryIcon.Series, tint, size = size + 2.dp)
    else Canvas(Modifier.size(size)) {
        val w = this.size.width; val s = w * 0.13f
        when (g) {
            Glyph.PLAY -> drawPath(Path().apply { moveTo(w * 0.2f, w * 0.08f); lineTo(w * 0.92f, w * 0.5f); lineTo(w * 0.2f, w * 0.92f); close() }, tint)
            Glyph.PLUS -> { drawLine(tint, Offset(w / 2, w * 0.1f), Offset(w / 2, w * 0.9f), s, StrokeCap.Round); drawLine(tint, Offset(w * 0.1f, w / 2), Offset(w * 0.9f, w / 2), s, StrokeCap.Round) }
            else -> { drawLine(tint, Offset(w * 0.1f, w * 0.55f), Offset(w * 0.4f, w * 0.84f), s, StrokeCap.Round); drawLine(tint, Offset(w * 0.4f, w * 0.84f), Offset(w * 0.92f, w * 0.2f), s, StrokeCap.Round) }
        }
    }
}

/** Bouton de l'iPhone, à la taille de la télé : paille quand il a le focus, verre sinon. */
@Composable
private fun UneButton(label: String, glyph: Glyph?, modifier: Modifier, onLong: () -> Unit, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(io.lucarne.tv.ui.UiMode.preview && (glyph == Glyph.PLAY || glyph == Glyph.SERIES)) }
    var long by remember { mutableStateOf(false) }
    var down by remember { mutableStateOf(false) }   // appui commencé ici : un relâchement venu d'un autre écran ne lance rien
    val fg = if (focused) LucarneColors.Bg else LucarneColors.Text
    val shape = RoundedCornerShape(14.dp)
    Row(modifier.height(48.dp).graphicsLayer { val k = if (focused) 1.04f else 1f; scaleX = k; scaleY = k }
        .background(if (focused) LucarneColors.Accent else Color(0xFF2B3834).copy(alpha = 0.92f), shape)
        .border(1.dp, Color.White.copy(alpha = if (focused) 0f else 0.14f), shape)
        .onFocusChanged { if (!io.lucarne.tv.ui.UiMode.preview) focused = it.isFocused; if (!it.isFocused) down = false }.focusable()
        .onKeyEvent { ev ->
            val c = ev.nativeKeyEvent
            if (c.keyCode != android.view.KeyEvent.KEYCODE_DPAD_CENTER && c.keyCode != android.view.KeyEvent.KEYCODE_ENTER && c.keyCode != android.view.KeyEvent.KEYCODE_NUMPAD_ENTER) false
            else { if (ev.type == KeyEventType.KeyDown) { if (c.repeatCount == 0) { long = false; down = true } else if (!long) { long = true; onLong() } } else { val go = down && !long; down = false; if (go) onClick() }; true }
        }.widthIn(min = 128.dp).padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        if (glyph != null) { GlyphIcon(glyph, fg, 16.dp); Spacer(Modifier.width(11.dp)) }
        BasicText(label, maxLines = 1, style = TextStyle(color = fg, fontSize = 17.sp, fontFamily = Outfit, fontWeight = FontWeight.SemiBold))
    }
}
