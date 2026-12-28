package io.lucarne.tv.v2

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.border
import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.focusable
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import io.lucarne.tv.ui.LucarneColors
import io.lucarne.tv.ui.Outfit

/**
 * Carte unique de l'Accueil v2. Le focus ne remonte AUCUN état au parent : échelle et liseré sont lus en phase dessin
 * (graphicsLayer / drawBehind), donc un déplacement du focus ne recompose que cette carte. `onFocus` est stable et ne sert
 * qu'à informer la vedette (qui seule en lit la valeur).
 */
@Composable
fun FocusCard(item: Item, shape: Shape, modifier: Modifier = Modifier, requester: FocusRequester? = null, previewFocused: Boolean = false, onFocus: (Item) -> Unit, onLongClick: (() -> Unit)? = null, onClick: () -> Unit = {}) {
    var focused by remember { mutableStateOf(previewFocused) }
    var longFired by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) T.FocusScale else 1f, tween(T.FocusMs), label = "scale")
    val w = if (shape == Shape.WIDE) T.WideW else T.PosterW
    val h = if (shape == Shape.WIDE) T.WideH else T.PosterH
    val rr = RoundedCornerShape(T.Corner)
    val wide = shape == Shape.WIDE
    Column(modifier.width(w)) {
        Box(
            Modifier.size(w, h)
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .clip(rr).background(LucarneColors.Card)
                .then(if (focused) Modifier.border(T.FocusRing, LucarneColors.GlassBorder, rr) else Modifier)
                .then(if (requester != null) Modifier.focusRequester(requester) else Modifier)
                .onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocus(item) }
                .focusable()
                .onKeyEvent { ev ->
                    // OK : clic au relâchement ; maintenir OK (répétition de touche) : menu. combinedClickable ne reçoit pas la
                    // répétition de touche d'une télécommande (constaté sur la TV) : même mécanisme que l'ancien code.
                    val k = ev.nativeKeyEvent
                    if (k.keyCode != android.view.KeyEvent.KEYCODE_DPAD_CENTER && k.keyCode != android.view.KeyEvent.KEYCODE_ENTER &&
                        k.keyCode != android.view.KeyEvent.KEYCODE_NUMPAD_ENTER) false
                    else when (ev.type) {
                        androidx.compose.ui.input.key.KeyEventType.KeyDown -> {
                            if (k.repeatCount == 0 && !k.isLongPress) longFired = false
                            else if (!longFired && onLongClick != null) { longFired = true; onLongClick() }
                            true
                        }
                        androidx.compose.ui.input.key.KeyEventType.KeyUp -> { if (!longFired) onClick(); longFired = false; true }
                        else -> false
                    }
                },
        ) {
            if (item.image != null) io.lucarne.tv.ui.Img(item.image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else Text(item.title, Modifier.align(Alignment.Center).padding(12.dp), 16, 0.7f, FontWeight.Medium, lines = 2)   // image absente : le titre dans la carte
            item.badge?.let {
                Text(it, Modifier.align(Alignment.TopStart).padding(6.dp).background(if (it == "Direct") LucarneColors.Live else LucarneColors.Button, RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 3.dp), 14, 1f, FontWeight.SemiBold)
            }
            item.progress?.let { p ->
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).background(Color.White.copy(alpha = 0.25f)))
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(p.coerceIn(0f, 1f)).height(4.dp).background(Color.White))
            }
        }
        Spacer(Modifier.height(8.dp))
        // 16:9 : titre + sous-titre toujours ; affiches : titre au focus seulement (hauteur réservée, la rangée ne bouge pas)
        if (wide) {
            // au focus, le titre défile s'il est trop long (jamais coupé par « … ») ; la hauteur de la rangée ne change pas
            if (focused) Text(item.title, Modifier.basicMarquee(initialDelayMillis = 800, repeatDelayMillis = 1200, velocity = 40.dp), 16, 1f, FontWeight.SemiBold, clip = true)
            else Text(item.title, Modifier, 16, 0.7f, FontWeight.Medium)
            item.sub?.let { Text(it, Modifier, 14, 0.7f) }
        } else Box(Modifier.height(22.dp)) { if (focused) Text(item.title, Modifier.wrapContentHeight(Alignment.Top, unbounded = true), 16, 1f, FontWeight.SemiBold, lines = 2) }   // jusqu'à 2 lignes, la 2e déborde dans l'espace libre sous la carte
    }
}

@Composable
private fun Text(s: String, modifier: Modifier, size: Int, alpha: Float = 1f, weight: FontWeight = FontWeight.Normal, lines: Int = 1, clip: Boolean = false) =
    BasicText(s, modifier, style = TextStyle(color = Color.White.copy(alpha = alpha), fontSize = size.sp, fontFamily = Outfit, fontWeight = weight),
        maxLines = lines, overflow = if (clip) TextOverflow.Clip else TextOverflow.Ellipsis)
