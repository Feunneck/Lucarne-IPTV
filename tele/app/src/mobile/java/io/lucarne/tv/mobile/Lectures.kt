package io.lucarne.tv.mobile

import android.content.Context
import android.view.TextureView
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player
import io.lucarne.tv.ui.LucarneColors
import io.lucarne.tv.ui.PlayerTarget
import io.lucarne.tv.ui.UiMode
import kotlinx.coroutines.launch

/** Ce qui joue, par-dessus toute l'appli : en grand, ou réduit en bas de l'écran pendant qu'on la parcourt. */
object Lectures {
    class Ouverte(val cible: PlayerTarget, val enregistrement: String?, val n: Int)
    var ouverte by mutableStateOf<Ouverte?>(null); private set
    var reduite by mutableStateOf(false)
    /** Ce que le lecteur montre en ce moment : on a pu changer de chaîne ou d'épisode depuis l'ouverture. */
    var cle: String? = null
    private var n = 0
    /** Toucher ce qui joue déjà l'agrandit ; tout le reste le remplace. */
    fun ouvrir(c: PlayerTarget, enregistrement: String?, k: String) { if (ouverte == null || cle != k) { cle = k; ouverte = Ouverte(c, enregistrement, ++n) }; reduite = false }
    /** Le lecteur passe lui-même à autre chose (replay, retour au direct) : il garde sa taille. */
    fun remplacer(c: PlayerTarget) { cle = null; ouverte = Ouverte(c, null, ++n) }
    fun fermer() { ouverte = null; cle = null; reduite = false }
    val enPetit get() = ouverte != null && reduite
    val enGrand get() = ouverte != null && !reduite
    fun voulu(ctx: Context) = Telechargements.reglages(ctx).getBoolean("mini", true)
}

/** La vidéo en petit, son titre, pause et fermer. Un appui l'agrandit ; vers le haut aussi, vers le bas la ferme. */
@Composable
fun MiniLecteur(player: Player, format: Float, titre: String, detail: String, alerte: Boolean, avance: Float?, joue: Boolean, attend: Boolean, panne: Boolean, modifier: Modifier, pause: () -> Unit, fermer: () -> Unit, ouvrir: () -> Unit) {
    val glisse = remember { Animatable(0f) }; val scope = rememberCoroutineScope(); val d = LocalDensity.current; val haut by rememberUpdatedState(ouvrir); val bas by rememberUpdatedState(fermer)
    Box(modifier.padding(horizontal = 12.dp).widthIn(max = 560.dp).fillMaxWidth().graphicsLayer { translationY = glisse.value }.background(LucarneColors.Panel, RoundedCornerShape(20.dp)).border(1.dp, Paille.copy(alpha = 0.4f), RoundedCornerShape(20.dp)).clip(RoundedCornerShape(20.dp))
        .pointerInput(Unit) { detectVerticalDragGestures(onDragCancel = { scope.launch { glisse.animateTo(0f) } }, onDragEnd = { val v = glisse.value; if (v < -with(d) { 14.dp.toPx() }) haut() else if (v > with(d) { 34.dp.toPx() }) bas(); scope.launch { glisse.animateTo(0f) } }) { c, y -> c.consume(); scope.launch { glisse.snapTo((glisse.value + y * 0.7f).coerceIn(with(d) { -20.dp.toPx() }, with(d) { 50.dp.toPx() })) } } }) {
        Row(Modifier.height(72.dp).padding(start = 9.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).fillMaxHeight().touche("Agrandir $titre", onClick = ouvrir), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(96.dp, 54.dp).clip(RoundedCornerShape(10.dp)).background(Color.Black), contentAlignment = Alignment.Center) {
                    // une texture, pas une surface : elle suit les coins ronds et le glissement
                    if (!UiMode.preview) AndroidView({ c -> TextureView(c).also { player.setVideoTextureView(it) } }, Modifier.aspectRatio(format.coerceIn(0.5f, 2.4f)), update = { it.keepScreenOn = joue }, onRelease = { runCatching { player.clearVideoTextureView(it) } })
                    if (attend && !panne) Attente(Modifier.size(24.dp))
                }
                Column(Modifier.padding(horizontal = 11.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Texte(titre, taille = 15, gras = FontWeight.Bold)
                    Row(verticalAlignment = Alignment.CenterVertically) { if (alerte) Box(Modifier.padding(end = 6.dp).size(7.dp).background(LucarneColors.Live, CircleShape)); Texte(detail, taille = 12, couleur = Brume) }
                }
            }
            Rond(if (panne) "Réessayer" else if (joue) "Pause" else "Lecture", taille = 40.dp, fond = Paille, onClick = pause) { Dessin(if (joue) Signe.PAUSE else Signe.LECTURE, Nuit, 15.dp) }
            Box(Modifier.size(44.dp).touche("Fermer", onClick = fermer), contentAlignment = Alignment.Center) { Dessin(Signe.CROIX, Craie.copy(alpha = 0.8f), 13.dp) }
        }
        if (avance != null) Barre(avance, Modifier.align(Alignment.BottomCenter).padding(horizontal = 16.dp).fillMaxWidth(), 2.5.dp)
    }
}
