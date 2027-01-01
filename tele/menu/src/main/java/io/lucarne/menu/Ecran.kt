@file:OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)

package io.lucarne.menu

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

sealed class Suivis { object ARelier : Suivis(); object Chargement : Suivis(); class Liste(val l: List<Direct>) : Suivis() }

/** Où on en était : la carte choisie et le défilement des rangées, gardés pendant qu'une autre page s'affiche. */
class Souvenir {
    var cle: String? = null
    val films = LazyListState(); val applis = LazyListState(); val directs = LazyListState()
    private val portes = HashMap<String, FocusRequester>()
    fun porte(cle: String) = portes.getOrPut(cle) { FocusRequester() }
}

/** Tout ce que l'accueil affiche. [films] null : l'appli Lucarne n'a rien donné. */
class Etat(val heure: String, val ville: String?, val meteo: Meteo?, val ciel: Ciel, val films: List<Film>?, val applis: List<Appli>, val suivis: Suivis?, val coupe: Boolean = false, val etrangere: Boolean = false, val prises: Boolean = false, val sansLucarne: Boolean = false)
class Actions(val film: (Film) -> Unit = {}, val appli: (Appli) -> Unit = {}, val appliLong: (Appli) -> Unit = {}, val toutes: () -> Unit = {}, val direct: (Direct) -> Unit = {}, val relier: () -> Unit = {},
    val chercher: () -> Unit = {}, val regler: () -> Unit = {}, val veiller: () -> Unit = {}, val lucarne: () -> Unit = {}, val sources: () -> Unit = {})

/** Une rangée ne glisse que si la carte choisie approche du bord ; on garde toujours la suivante en vue. */
private class Bords(private val marge: Float, private val apercu: Float) : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = when {
        offset < marge + apercu * 0.2f -> offset - marge
        offset + size > containerSize - marge - apercu -> offset + size - (containerSize - marge - apercu)
        else -> 0f
    }
}

@Composable
fun EcranAccueil(e: Etat, a: Actions, premier: FocusRequester = remember { FocusRequester() }, retour: Int = 0, souvenir: Souvenir = remember { Souvenir() }) {
    // Centre de la carte choisie, en pixels de l'écran : le halo et la légende s'y rendent sans rien remettre en page.
    val cible = remember { mutableStateOf<Place?>(null) }
    var film by remember { mutableStateOf<Film?>(null) }; val filmX = remember { floatArrayOf(0f) }
    val d = LocalDensity.current
    var tenu by remember { mutableStateOf(false) }
    // La carte choisie a disparu (direct terminé, rangée remplacée) : la télécommande ne doit jamais rester muette.
    LaunchedEffect(tenu, e.films == null, e.suivis) { if (!tenu) { delay(120); if (!(souvenir.cle?.let { souvenir.porte(it).poser(2) } ?: false)) premier.poser() } }
    LaunchedEffect(retour) { if (retour > 0) { souvenir.films.scrollToItem(0); souvenir.applis.scrollToItem(0); souvenir.directs.scrollToItem(0); premier.poser() } }
    val bords = remember(d) { with(d) { Bords(96.px.toPx(), 120.px.toPx()) } }
    Box(Modifier.fillMaxSize().onFocusChanged { tenu = it.hasFocus }.background(Teinte.Nuit)) {
        Crossfade(e.ciel, animationSpec = tween(1400), label = "ciel") { Image(painterResource(it.haut), null, Modifier.fillMaxWidth().height(400.px), contentScale = ContentScale.FillBounds) }
        Halo(cible)
        Mot(e.heure, 88, Modifier.offset(96.px, 34.px), police = Titre)
        Row(Modifier.offset(98.px, 146.px), Arrangement.spacedBy(12.px), Alignment.CenterVertically) {
            if (e.coupe) Mot("Pas de connexion", 26, couleur = Teinte.Paille)
            else if (e.meteo != null) { PictoMeteo(e.meteo.code, e.meteo.jour); Mot("${e.meteo.degres}°" + (e.ville?.let { " · $it" } ?: ""), 26, couleur = Color(0xFFD5D3C8)) }
        }
        Row(Modifier.offset(if (e.prises) 1572.px else 1638.px, 44.px), Arrangement.spacedBy(12.px)) {
            if (e.prises) Rond(Trace.PRISE, "Sources HDMI et antenne", ok = a.sources)
            Rond(Trace.LOUPE, "Rechercher dans Lucarne", ok = a.chercher); Rond(Trace.ROUE, "Réglages du menu", ok = a.regler); Rond(Trace.LUNE, "Écran de veille", ok = a.veiller)
        }
        CompositionLocalProvider(LocalBringIntoViewSpec provides bords, LocalPlace provides cible) {
            Mot("Nouveautés films", 30, Modifier.offset(96.px, 260.px), police = Titre)
            if (e.films == null) Box(Modifier.offset(96.px, 318.px)) {
                Carte(if (e.sansLucarne) "Installer Lucarne" else "Ouvrir Lucarne", a.lucarne, Modifier.size(676.px, 240.px).focusRequester(premier), zoom = 1.03f) {
                    Column(Modifier.fillMaxSize().background(Teinte.Carte).padding(36.px), Arrangement.Center) {
                        Mot("Les derniers films s'afficheront ici", 30, police = Titre); Spacer(Modifier.height(12.px))
                        Mot(if (e.etrangere) "Lucarne et ce menu ne viennent pas de la même source : réinstalle les deux depuis la même page." else if (e.sansLucarne) "Appuie sur OK pour installer l'appli Lucarne sur cette télé." else "Ouvre Lucarne sur cette télé et connecte ton compte.", 24, couleur = Teinte.Doux, lignes = 2)
                    }
                }
            } else {
                LazyRow(Modifier.offset(y = 298.px).height(280.px).focusRestorer(), souvenir.films, PaddingValues(start = 96.px, end = 96.px, top = 20.px, bottom = 20.px), horizontalArrangement = Arrangement.spacedBy(20.px)) {
                    itemsIndexed(e.films, key = { _, f -> f.lien }) { i, f ->
                        Carte(f.titre, { a.film(f) }, Modifier.size(160.px, 240.px).then(if (i == 0) Modifier.focusRequester(premier) else Modifier).focusRequester(souvenir.porte(f.lien)), rayon = 10,
                            choisi = { if (it) { film = f; souvenir.cle = f.lien } else if (film === f) film = null }) { Affiche(f) }
                    }
                }
                val vu = remember { mutableStateOf<Film?>(null) }; film?.let { vu.value = it }
                val alpha by animateFloatAsState(if (film != null) 1f else 0f, tween(160), label = "légende")
                vu.value?.let { f ->
                    Row(Modifier.offset(y = 580.px).widthIn(max = 1100.px).graphicsLayer { this.alpha = alpha; if (film != null) cible.value?.let { filmX[0] = it.x }; translationX = filmX[0].coerceAtMost(1920.px.toPx() - 96.px.toPx() - size.width) }) {
                        Mot(f.titre, 24, Modifier.weight(1f, false), gras = FontWeight.SemiBold); if (f.detail.isNotBlank()) Mot("  ·  ${f.detail}", 24, couleur = Teinte.Doux)
                    }
                }
            }
            Mot("Tes applis", 30, Modifier.offset(96.px, 624.px), police = Titre)
            LazyRow(Modifier.offset(y = 656.px).height(152.px).focusRestorer(), souvenir.applis, contentPadding = PaddingValues(start = 96.px, end = 96.px, top = 20.px, bottom = 20.px), horizontalArrangement = Arrangement.spacedBy(24.px)) {
                // jusqu'à cinq, les tuiles se partagent la largeur ; au-delà, la rangée défile
                val l = if (e.applis.size in 1..4) (1728 - 112 - 24 * e.applis.size) / e.applis.size else 299
                itemsIndexed(e.applis, key = { _, p -> p.paquet }) { i, p ->
                    Carte(p.nom, { a.appli(p) }, Modifier.size(minOf(l, 390).px, 112.px).focusRequester(souvenir.porte(p.paquet)), choisi = { if (it) souvenir.cle = p.paquet }, long = { a.appliLong(p) }, zoom = 1.06f) { Tuile(p) }
                }
                item(key = "toutes") {
                    Carte("Toutes les applis", a.toutes, Modifier.size(112.px, 112.px).focusRequester(souvenir.porte("toutes")), choisi = { if (it) souvenir.cle = "toutes" }, zoom = 1.06f) { Box(Modifier.fillMaxSize().background(Teinte.Carte), Alignment.Center) { Dessin(Trace.GRILLE, 44, Teinte.Doux) } }
                }
            }
            if (e.suivis != null) {
                Row(Modifier.offset(96.px, 818.px), Arrangement.spacedBy(14.px), Alignment.CenterVertically) {
                    Box(Modifier.size(12.px).background(if ((e.suivis as? Suivis.Liste)?.l?.isNotEmpty() == true) Teinte.Tomate else Teinte.Brume, CircleShape)); Mot("Sur Twitch", 30, police = Titre)
                }
                when (val s = e.suivis) {
                    null, is Suivis.Chargement -> {}
                    is Suivis.ARelier -> Box(Modifier.offset(96.px, 870.px)) {
                        Carte("Relier Twitch", a.relier, Modifier.size(596.px, 162.px), zoom = 1.03f) {
                            Column(Modifier.fillMaxSize().background(Teinte.Carte).padding(horizontal = 32.px), Arrangement.Center) { Mot("Relier ton compte Twitch", 26, police = Titre); Spacer(Modifier.height(8.px)); Mot("Tes chaînes suivies apparaîtront dès qu'elles sont en direct.", 22, couleur = Teinte.Doux, lignes = 2) }
                        }
                    }
                    is Suivis.Liste -> if (s.l.isEmpty()) Mot("Personne en direct pour l'instant.", 24, Modifier.offset(96.px, 884.px), couleur = Teinte.Brume)
                    else LazyRow(Modifier.offset(y = 850.px).height(202.px).focusRestorer(), souvenir.directs, contentPadding = PaddingValues(start = 96.px, end = 96.px, top = 20.px, bottom = 20.px), horizontalArrangement = Arrangement.spacedBy(20.px)) {
                        itemsIndexed(s.l, key = { _, t -> t.login }) { _, t ->
                            Carte("${t.nom}, ${t.jeu}", { a.direct(t) }, Modifier.size(288.px, 162.px).focusRequester(souvenir.porte(t.login)), choisi = { if (it) souvenir.cle = t.login }, zoom = 1.07f) { Apercu(t) }
                        }
                    }
                }
            }
        }
    }
}

/** La lumière de la lucarne, posée sous la carte choisie. Une seule image, que la puce graphique déplace. */
@Composable
private fun Halo(cible: State<Place?>) {
    val p = remember { Animatable(Offset.Zero, Offset.VectorConverter) }; var pose by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { snapshotFlow { cible.value }.collectLatest { c -> if (c == null) return@collectLatest; val o = Offset(c.cx, c.cy); if (!pose) { p.snapTo(o); pose = true } else p.animateTo(o, spring(dampingRatio = 0.9f, stiffness = 300f)) } }
    Image(painterResource(R.drawable.halo), null, Modifier.size(760.px, 560.px).graphicsLayer { translationX = p.value.x - size.width / 2; translationY = p.value.y - size.height / 2; alpha = if (pose) 1f else 0f }, contentScale = ContentScale.FillBounds)
}

@Composable
private fun BoxScope.Affiche(f: Film) {
    Column(Modifier.fillMaxSize().background(Teinte.Choisi).padding(14.px), Arrangement.Bottom) { Mot(f.titre, 20, police = Titre, lignes = 4, interligne = 24) }
    if (f.image != null) AsyncImage(f.image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
}
@Composable
fun BoxScope.Tuile(p: Appli) {
    Box(Modifier.fillMaxSize().background(Color(p.fond)), Alignment.Center) {
        when {
            p.image == null -> Mot(p.nom, 28, gras = FontWeight.Bold)
            p.large -> Image(p.image.asImageBitmap(), null, Modifier.fillMaxHeight(), contentScale = ContentScale.FillHeight)
            else -> Row(Modifier.padding(horizontal = 20.px), Arrangement.spacedBy(16.px), Alignment.CenterVertically) { Image(p.image.asImageBitmap(), null, Modifier.size(64.px)); Mot(p.nom, 24, gras = FontWeight.SemiBold, lignes = 2) }
        }
    }
}
@Composable
private fun BoxScope.Apercu(t: Direct) {
    Box(Modifier.fillMaxSize().background(Teinte.Carte))
    if (t.image != null) AsyncImage(t.image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    Box(Modifier.fillMaxSize().background(remember { Brush.verticalGradient(0.25f to Color.Transparent, 1f to Color(0xE00B1311)) }))
    Column(Modifier.align(Alignment.BottomStart).padding(16.px, 0.px, 14.px, 13.px)) {
        Mot(t.nom, 24, gras = FontWeight.SemiBold)
        Row { Mot(t.jeu.ifBlank { "En direct" }, 20, Modifier.weight(1f, false), couleur = Color(0xFFDCD9CE)); Mot(" · ${Twitch.compte(t.spectateurs)}", 20, couleur = Color(0xFFDCD9CE)) }
    }
}
