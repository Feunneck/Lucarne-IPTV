package io.lucarne.tv.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import coil.imageLoader
import coil.request.ImageRequest
import io.lucarne.tv.data.Repository
import kotlinx.coroutines.delay

// data class : la même affiche donne la même cible d'une recomposition à l'autre (sinon le dépliage repartait de zéro à chaque image)
data class UnfoldTarget(val kind: String, val id: Int, val title: String)

/** Donne au dépliage l'accès aux fiches (HeroCache) ; fourni par l'écran principal. */
class UnfoldState(val repo: Repository, val catalog: Repository.Catalog) {
    companion object {
        /** Arrêt avant le dépliage : tant qu'on appuie, aucune carte ne se déplie. */
        const val DELAY_MS = 500L
        /** Durée de l'ouverture (la fermeture est instantanée). */
        const val OPEN_MS = 200
        /** Largeur de la carte dépliée : paysage 16:9 à la hauteur de l'affiche (2:3), soit 1,5 × 16 / 9 de sa largeur. */
        const val WIDE = 1.5f * 16f / 9f
    }
}

val LocalUnfold = staticCompositionLocalOf<UnfoldState?> { null }

fun unfoldRoom(cardW: Dp): Dp = cardW * (UnfoldState.WIDE - 1f)

/** Ce qu'affiche la carte dépliée. */
class Unfolded(val data: HeroCache.Data, val backdrop: String?)

/** Fond TMDB en w780 : assez net pour la carte, quatre fois plus léger que l'original. */
fun cardBackdrop(url: String?) = url?.replace(RX_TMDB_SIZE, "/t/p/w780/")

/**
 * La fiche à montrer quand [focused] dure plus de [UnfoldState.DELAY_MS] ; null sinon (ou tant que l'image n'est pas prête).
 * [cardW] / [cardH] : taille de la carte dépliée en pixels (l'image est décodée à cette taille avant l'ouverture).
 */
@Composable
fun rememberUnfolded(target: UnfoldTarget?, focused: Boolean, cardW: Int, cardH: Int): Unfolded? {
    val st = LocalUnfold.current
    val ctx = LocalContext.current
    var shown by remember(target) { mutableStateOf<Unfolded?>(null) }
    if (target == null || st == null || UiMode.preview) return null
    LaunchedEffect(focused, target) {
        if (!focused) { shown = null; return@LaunchedEffect }
        shown = null
        delay(UnfoldState.DELAY_MS)
        val d = HeroCache.load(st.repo, st.catalog, target.kind, target.id) ?: return@LaunchedEffect
        val back = cardBackdrop(d.backdrop)
        if (back != null) runCatching { ctx.imageLoader.execute(ImageRequest.Builder(ctx).data(back).size(cardW.coerceAtLeast(1), cardH.coerceAtLeast(1)).build()) }
        shown = Unfolded(d, back)
    }
    return if (focused) shown else null
}

/**
 * Contenu de la carte dépliée, mis en page une fois à sa taille finale ([fullWidth]) et dévoilé par l'élargissement de la
 * carte (découpé par sa forme) : pas de fondu enchaîné avec l'affiche ni de texte remis en page à chaque image.
 */
@Composable
fun UnfoldedCard(u: Unfolded, fullWidth: Dp, maxTextWidth: Dp) {
    val veil = remember { BakedGradient.horizontal(0f to Color.Black.copy(alpha = 0.84f), 0.55f to Color.Black.copy(alpha = 0.42f), 1f to Color.Transparent) }
    val low = remember { BakedGradient.vertical(0.4f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.78f)) }
    Box(Modifier.fillMaxHeight().wrapContentWidth(Alignment.Start, unbounded = true).requiredWidth(fullWidth)) {
        if (u.backdrop != null) Img(u.backdrop, null, Modifier.fillMaxSize(), ContentScale.Crop, alignment = Alignment.TopEnd)
        else if (u.data.poster != null) Img(u.data.poster, null, Modifier.fillMaxSize(), ContentScale.Crop)
        Box(Modifier.fillMaxSize().drawBehind { drawBaked(veil); drawBaked(low) })
        Column(Modifier.align(Alignment.BottomStart).padding(start = 16.dp, end = 16.dp, bottom = 14.dp)) {
            if (u.data.meta.isNotEmpty()) MetaLine(u.data.meta.take(3), size = 14)
            u.data.plot?.takeIf { it.isNotBlank() }?.let {
                Spacer(Modifier.height(6.dp))
                Text(it, fontSize = LucarneType.Caption, lineHeight = 17.sp, color = Color.White.copy(alpha = 0.9f), maxLines = 3, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = maxTextWidth))
            }
        }
    }
}

private val RX_TMDB_SIZE = Regex("""/t/p/(original|w\d+)/""")
