package io.lucarne.menu

import android.view.KeyEvent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Les maquettes sont en 1920 × 1080 ; une télé Android compte 960 × 540 dp. */
val Int.px: Dp get() = (this / 2f).dp
val Int.tx: TextUnit get() = (this / 2f).sp

object Teinte {
    val Nuit = Color(0xFF0F1A17); val Craie = Color(0xFFF3EFE6); val Doux = Color(0xFFCFCDC2); val Brume = Color(0xFF9DAAA3)
    val Paille = Color(0xFFF8D987); val Tomate = Color(0xFFF0503C); val Panneau = Color(0xFF16241F); val Carte = Color(0xFF1A2824); val Choisi = Color(0xFF2C3D37)
}
val Titre = FontFamily(Font(R.font.young_serif))
val Texte = FontFamily(Font(R.font.inter_regular), Font(R.font.inter_semibold, FontWeight.SemiBold), Font(R.font.inter_bold, FontWeight.Bold))

@Composable
fun Mot(t: String, taille: Int, modifier: Modifier = Modifier, couleur: Color = Teinte.Craie, gras: FontWeight = FontWeight.Normal, police: FontFamily = Texte, lignes: Int = 1, interligne: Int = 0) =
    BasicText(t, modifier, TextStyle(color = couleur, fontSize = taille.tx, fontFamily = police, fontWeight = gras, lineHeight = if (interligne > 0) interligne.tx else TextUnit.Unspecified), maxLines = lignes, overflow = TextOverflow.Ellipsis)

/** OK, et appui long sur OK (ou touche Menu) quand [long] existe. */
fun Modifier.touche(ok: () -> Unit, long: (() -> Unit)? = null): Modifier = composed {
    val source = remember { MutableInteractionSource() }
    var tenu by remember { mutableStateOf(false) }
    val base = if (long == null) this else onPreviewKeyEvent { ev ->
        val e = ev.nativeKeyEvent
        val centre = e.keyCode == KeyEvent.KEYCODE_DPAD_CENTER || e.keyCode == KeyEvent.KEYCODE_ENTER || e.keyCode == KeyEvent.KEYCODE_BUTTON_A
        when {
            e.keyCode == KeyEvent.KEYCODE_MENU -> { if (e.action == KeyEvent.ACTION_UP) long(); true }
            centre && e.action == KeyEvent.ACTION_DOWN && e.repeatCount > 0 -> { if (!tenu && e.eventTime - e.downTime > 450) { tenu = true; long() }; true }
            centre && e.action == KeyEvent.ACTION_UP && tenu -> { tenu = false; true }
            else -> false
        }
    }
    base.clickable(source, null, onClick = ok)
}

/** Tracés 24 × 24, au trait. */
object Trace {
    const val LOUPE = "M4.5 11a6.5 6.5 0 1 0 13 0a6.5 6.5 0 1 0 -13 0M16 16l5 5"
    const val ROUE = "M9 12a3 3 0 1 0 6 0a3 3 0 1 0 -6 0M18.76 10.19L21.28 10.53L21.28 13.47L18.76 13.81L18.06 15.5L19.6 17.53L17.53 19.6L15.5 18.06L13.81 18.76L13.47 21.28L10.53 21.28L10.19 18.76L8.5 18.06L6.47 19.6L4.4 17.53L5.94 15.5L5.24 13.81L2.72 13.47L2.72 10.53L5.24 10.19L5.94 8.5L4.4 6.47L6.47 4.4L8.5 5.94L10.19 5.24L10.53 2.72L13.47 2.72L13.81 5.24L15.5 5.94L17.53 4.4L19.6 6.47L18.06 8.5Z"
    const val LUNE = "M19.5 14.5A8 8 0 0 1 9.5 4.5a8 8 0 1 0 10 10z"
    const val SOLEIL = "M7 12a5 5 0 1 0 10 0a5 5 0 1 0 -10 0z"
    const val RAYONS = "M12 2v2M12 20v2M2 12h2M20 12h2M5 5l1.4 1.4M17.6 17.6L19 19M5 19l1.4-1.4M17.6 6.4L19 5"
    const val NUAGE = "M7 19a5 5 0 0 1-.6-9.96A6 6 0 0 1 18 9.5 4.8 4.8 0 0 1 17.5 19z"
    const val AVERSE = "M7 15a4.5 4.5 0 0 1-.5-8.97A5.5 5.5 0 0 1 17 6.5 4.3 4.3 0 0 1 17 15z"
    const val GOUTTES = "M8 18l-1 3M12.5 18l-1 3M17 18l-1 3"
    const val FLOCON = "M12 2v20M3.3 7l17.4 10M20.7 7L3.3 17M9.5 3.5L12 6l2.5-2.5M9.5 20.5L12 18l2.5 2.5"
    const val PRISE = "M3 5h18v12h-18zM8 21h8M8 11h7M12 8l3 3l-3 3"
    const val GRILLE = "M4 4h6v6h-6zM14 4h6v6h-6zM4 14h6v6h-6zM14 14h6v6h-6z"
}
@Composable
fun Dessin(trace: String, taille: Int, couleur: Color, modifier: Modifier = Modifier, plein: Boolean = false, trait: Float = 1.9f) {
    val chemin = remember(trace) { PathParser().parsePathString(trace).toPath() }
    Box(modifier.size(taille.px).drawBehind {
        scale(size.width / 24f, Offset.Zero) { if (plein) drawPath(chemin, couleur) else drawPath(chemin, couleur, style = Stroke(trait, cap = StrokeCap.Round, join = StrokeJoin.Round)) }
    })
}
@Composable
fun PictoMeteo(code: Int, jour: Boolean, taille: Int = 28) = Box {
    when {
        Temps.neige(code) -> Dessin(Trace.FLOCON, taille, Color(0xFFDFEAF0))
        Temps.pluie(code) -> { Dessin(Trace.AVERSE, taille, Color(0xFFD5D3C8), plein = true); Dessin(Trace.GOUTTES, taille, Color(0xFF8FB8D8)) }
        Temps.nuage(code) -> Dessin(Trace.NUAGE, taille, Color(0xFFD5D3C8), plein = true)
        jour -> { Dessin(Trace.SOLEIL, taille, Teinte.Paille, plein = true); Dessin(Trace.RAYONS, taille, Teinte.Paille) }
        else -> Dessin(Trace.LUNE, taille, Teinte.Paille, plein = true)
    }
}

/** Où est la carte choisie : son centre et son bord gauche, en pixels de l'écran. */
class Place(val cx: Float, val cy: Float, val x: Float)
val LocalPlace = compositionLocalOf<MutableState<Place?>?> { null }
/** Le panneau qui porte les cartes : les places s'y mesurent, pour qu'il puisse glisser sans que rien ne soit recalculé. */
val LocalRepere = compositionLocalOf<Array<androidx.compose.ui.layout.LayoutCoordinates?>?> { null }

/**
 * Cadre commun des affiches, des applis et des directs : éclairé, agrandi et cerné de paille quand il est choisi, un peu assombri sinon.
 * Tout se joue au dessin ; choisir une carte ne remet rien en page.
 */
@Composable
fun Carte(nom: String, ok: () -> Unit, modifier: Modifier = Modifier, long: (() -> Unit)? = null, rayon: Int = 12, zoom: Float = 1.09f, choisi: (Boolean) -> Unit = {}, contenu: @Composable BoxScope.(Boolean) -> Unit) {
    var f by remember { mutableStateOf(false) }
    val k by animateFloatAsState(if (f) 1f else 0f, tween(140), label = "choix")
    val forme = remember(rayon) { RoundedCornerShape(rayon.px) }
    val place = LocalPlace.current; val repere = LocalRepere.current
    val rep = remember { arrayOfNulls<androidx.compose.ui.layout.LayoutCoordinates>(1) }
    fun dire() { val c = rep[0] ?: return; if (c.isAttached) (repere?.get(0)?.takeIf { it.isAttached }?.localPositionOf(c, Offset.Zero) ?: c.positionInRoot()).let { p -> place?.value = Place(p.x + c.size.width / 2f, p.y + c.size.height / 2f, p.x) } }
    Box(modifier
        .onGloballyPositioned { rep[0] = it; if (f) dire() }
        .graphicsLayer { val z = 1f + (zoom - 1f) * k; scaleX = z; scaleY = z }
        .drawWithContent {
            drawContent()
            if (k > 0.01f) { val t = 4.px.toPx(); drawRoundRect(Teinte.Paille.copy(alpha = k), Offset(-t / 2, -t / 2), androidx.compose.ui.geometry.Size(size.width + t, size.height + t), androidx.compose.ui.geometry.CornerRadius(rayon.px.toPx() + t / 2), Stroke(t)) }
        }
        .onFocusChanged { if (it.isFocused != f) { f = it.isFocused; if (f) dire(); choisi(f) } }
        .touche(ok, long)
        .semantics { contentDescription = nom; role = androidx.compose.ui.semantics.Role.Button }
        .clip(forme)) {
        contenu(f)
        Box(Modifier.matchParentSize().graphicsLayer { alpha = 1f - k }.background(Color(0x420F1A17)).border(1.dp, Color(0x1CFFFFFF), forme))
    }
}
/** Un rond discret ; choisi, il dit son nom. */
@Composable
fun Rond(trace: String, nom: String, modifier: Modifier = Modifier, point: Boolean = false, ok: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    Row(modifier.height(60.px).onFocusChanged { f = it.isFocused }.touche(ok).semantics { contentDescription = nom; role = androidx.compose.ui.semantics.Role.Button }
        .background(if (f) Teinte.Paille else Color(0xC716241F), CircleShape).padding(horizontal = 15.px), Arrangement.spacedBy(14.px), Alignment.CenterVertically) {
        Box { Dessin(trace, 30, if (f) Teinte.Nuit else Teinte.Craie); if (point) Box(Modifier.align(Alignment.TopEnd).size(11.px).background(Teinte.Tomate, CircleShape)) }
        if (f) Mot(nom, 24, Modifier.padding(end = 10.px), Teinte.Nuit, FontWeight.SemiBold)
    }
}

/** Une liste ne se construit qu'à l'image suivante : on insiste jusqu'à ce que la carte existe. */
suspend fun androidx.compose.ui.focus.FocusRequester.poser(essais: Int = 12): Boolean {
    repeat(essais) { withFrameNanos { }; if (runCatching { requestFocus() }.isSuccess) return true }
    return false
}
