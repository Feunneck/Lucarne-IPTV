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
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

sealed class Suivis { object ARelier : Suivis(); object Chargement : Suivis(); class Liste(val l: List<Direct>) : Suivis() }

/** Où on en était : la carte choisie et le défilement des rangées, gardés pendant qu'une autre page s'affiche. */
class Souvenir {
    var cle: String? = null; var retour = 0
    /** Une touche a déjà servi : on ne déplace plus le choix tout seul. */
    var touche = false; var pret = false
    val films = LazyListState(); val applis = LazyListState(); val directs = LazyListState()
    private val portes = HashMap<String, FocusRequester>()
    fun porte(cle: String) = portes.getOrPut(cle) { FocusRequester() }
}

/** Tout ce que l'accueil affiche. [films] null : l'appli Lucarne n'a rien donné. [enMain] : l'appli qu'on est en train de déplacer. */
class Etat(val heure: String, val ville: String?, val meteo: Meteo?, val ciel: Ciel, val films: List<Film>?, val applis: List<Appli>, val suivis: Suivis?, val coupe: Boolean = false, val etrangere: Boolean = false, val prises: Boolean = false, val sansLucarne: Boolean = false,
    val jour: String = "", val sobre: Boolean = false, val montrerFilms: Boolean = true, val mot: String? = null, val alerte: Boolean = false, val enMain: String? = null)
class Actions(val film: (Film) -> Unit = {}, val appli: (Appli) -> Unit = {}, val appliLong: (Appli) -> Unit = {}, val toutes: () -> Unit = {}, val direct: (Direct) -> Unit = {}, val relier: () -> Unit = {},
    val chercher: () -> Unit = {}, val regler: () -> Unit = {}, val lucarne: () -> Unit = {}, val sources: () -> Unit = {}, val deplacer: (Int) -> Unit = {}, val lacher: () -> Unit = {})

/** Une rangée ne glisse que si la carte choisie approche du bord ; on garde toujours la suivante en vue. */
private class Bords(private val marge: Float, private val apercu: Float) : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = when {
        offset < marge + apercu * 0.2f -> offset - marge
        offset + size > containerSize - marge - apercu -> offset + size - (containerSize - marge - apercu)
        else -> 0f
    }
}

/** Les hauteurs du panneau. Les applis d'abord, sous la scène ; le reste monte quand on descend. */
private object H { const val NOM = 596; const val APPLIS = 716; const val FILMS = 944; const val TWITCH = 1448; const val TOUT = 1760 }

@Composable
fun EcranAccueil(e: Etat, a: Actions, premier: FocusRequester = remember { FocusRequester() }, retour: Int = 0, souvenir: Souvenir = remember { Souvenir() }) {
    // Centre de la carte choisie, mesuré dans le panneau : le halo et la légende s'y rendent sans rien remettre en page.
    val cible = remember { mutableStateOf<Place?>(null) }; val repere = remember { arrayOfNulls<androidx.compose.ui.layout.LayoutCoordinates>(1) }
    var film by remember { mutableStateOf<Film?>(null) }; val filmX = remember { floatArrayOf(0f) }
    var appli by remember { mutableStateOf<Appli?>(null) }; var etage by remember { mutableIntStateOf(0) }
    val d = LocalDensity.current
    var tenu by remember { mutableStateOf(false) }
    val twitchY = if (e.montrerFilms) H.TWITCH else H.FILMS
    // La carte choisie a disparu (direct terminé, rangée remplacée) : la télécommande ne doit jamais rester muette.
    LaunchedEffect(tenu, e.films == null, e.suivis, e.applis.isEmpty(), e.montrerFilms) { if (!tenu) { delay(120); if (!(souvenir.cle?.let { souvenir.porte(it).poser(2) } ?: false)) premier.poser() } }
    // À l'ouverture, Android choisit la première icône venue avant que les applis soient lues : le choix revient à la première appli.
    LaunchedEffect(e.applis.isEmpty()) { if (!souvenir.touche && !souvenir.pret && e.applis.isNotEmpty()) { souvenir.pret = true; delay(150); if (!souvenir.touche) premier.poser() } }
    LaunchedEffect(retour) { if (retour != souvenir.retour) { souvenir.retour = retour; souvenir.films.scrollToItem(0); souvenir.applis.scrollToItem(0); souvenir.directs.scrollToItem(0); premier.poser() } }
    LaunchedEffect(e.enMain, e.applis) { val i = e.applis.indexOfFirst { it.paquet == e.enMain }; if (i >= 0 && e.applis.size > 5) souvenir.applis.animateScrollToItem((i - 2).coerceAtLeast(0)) }
    val bords = remember(d) { with(d) { Bords(96.px.toPx(), 120.px.toPx()) } }
    val monte by animateFloatAsState(when (etage) { 0 -> 0f; 1 -> if (e.montrerFilms) 640f else 300f; else -> if (e.montrerFilms) 720f else 300f }, tween(300, easing = androidx.compose.animation.core.FastOutSlowInEasing), label = "étage")
    Box(Modifier.fillMaxSize().onPreviewKeyEvent { souvenir.touche = true; false }.onFocusChanged { tenu = it.hasFocus }.background(Teinte.Nuit)) {
        if (!e.sobre) Crossfade(e.ciel, animationSpec = tween(1400), label = "ciel") { Image(painterResource(it.plein), null, Modifier.fillMaxSize().graphicsLayer { translationY = -monte * 0.12f * density / 2f; scaleX = 1.02f; scaleY = 1.02f }, contentScale = ContentScale.FillBounds) }
        Box(Modifier.fillMaxSize().background(remember { Brush.verticalGradient(0f to Color(0x730F1A17), 0.28f to Color(0x000F1A17), 0.5f to Color(0x260F1A17), 0.78f to Color(0xD90F1A17), 1f to Color(0xF50F1A17)) }))
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = (monte / 560f).coerceIn(0f, 1f) * 0.86f }.background(Teinte.Nuit))
        Box(Modifier.fillMaxWidth().wrapContentHeight(Alignment.Top, unbounded = true).height(H.TOUT.px).graphicsLayer { translationY = -monte * density / 2f }.onGloballyPositioned { repere[0] = it }) {
            CompositionLocalProvider(LocalBringIntoViewSpec provides bords, LocalPlace provides cible, LocalRepere provides repere) {
                Halo(cible, appli?.takeIf { etage == 0 }?.let { lueur(it.fond) } ?: Teinte.Paille)
                Box(Modifier.fillMaxWidth().height(H.NOM.px).graphicsLayer { alpha = 1f - (monte / 260f).coerceIn(0f, 1f) }.onFocusChanged { if (it.hasFocus) etage = 0 }) {
                    Mot(e.heure, 128, Modifier.offset(92.px, 38.px), police = Titre)
                    Row(Modifier.offset(100.px, 204.px), Arrangement.spacedBy(14.px), Alignment.CenterVertically) {
                        if (e.jour.isNotEmpty()) Mot(e.jour, 28, couleur = Color(0xFFE4E1D6))
                        if (e.coupe) Mot("Pas de connexion", 28, couleur = Teinte.Paille)
                        else if (e.meteo != null) { if (e.jour.isNotEmpty()) Mot("·", 28, couleur = Teinte.Brume); PictoMeteo(e.meteo.code, e.meteo.jour, 30); Mot("${e.meteo.degres}°" + (e.ville?.let { " $it" } ?: ""), 28, couleur = Color(0xFFE4E1D6)) }
                    }
                    if (e.mot != null) Mot(e.mot, 26, Modifier.offset(100.px, 262.px).widthIn(max = 820.px), Teinte.Paille, lignes = 2, interligne = 36)
                    Row(Modifier.align(Alignment.TopEnd).padding(top = 60.px, end = 96.px), Arrangement.spacedBy(14.px)) {
                        if (e.prises) Rond(Trace.PRISE, "Sources", ok = a.sources)
                        Rond(Trace.LOUPE, "Rechercher", ok = a.chercher); Rond(Trace.ROUE, "Réglages", point = e.alerte, ok = a.regler)
                    }
                }
                // Le nom de l'appli choisie, en grand ; quand on la déplace, le mode d'emploi.
                val dit = remember { mutableStateOf("") }; (if (e.enMain != null) e.applis.firstOrNull { it.paquet == e.enMain }?.nom else appli?.nom)?.let { dit.value = it }
                val voir by animateFloatAsState(if (appli != null && etage == 0) 1f else 0f, tween(180), label = "nom")
                Column(Modifier.offset(96.px, H.NOM.px).width(1500.px).height(104.px).graphicsLayer { alpha = voir }, Arrangement.Bottom) {
                    if (e.enMain != null) Mot("Gauche et droite pour la déplacer, OK pour la poser", 24, couleur = Teinte.Paille)
                    Mot(dit.value, 60, police = Titre)
                }
                LazyRow(Modifier.offset(y = H.APPLIS.px).fillMaxWidth().height(188.px).onFocusChanged { if (it.hasFocus) etage = 0 }
                    .onPreviewKeyEvent { ev -> if (e.enMain == null) false else { val k = ev.nativeKeyEvent; val bas = k.action == android.view.KeyEvent.ACTION_DOWN
                        // le reste passe : le système change lui-même les boutons d'une manette en OK et Retour
                        when (k.keyCode) { android.view.KeyEvent.KEYCODE_DPAD_UP, android.view.KeyEvent.KEYCODE_DPAD_DOWN -> {}; android.view.KeyEvent.KEYCODE_DPAD_LEFT -> if (bas) a.deplacer(-1); android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> if (bas) a.deplacer(1)
                            android.view.KeyEvent.KEYCODE_BACK, android.view.KeyEvent.KEYCODE_DPAD_CENTER, android.view.KeyEvent.KEYCODE_ENTER -> if (!bas) a.lacher()
                            else -> return@onPreviewKeyEvent false }; true } }
                    .focusRestorer(), souvenir.applis, contentPadding = PaddingValues(start = 96.px, end = 96.px, top = 24.px, bottom = 24.px), horizontalArrangement = Arrangement.spacedBy(24.px)) {
                    // jusqu'à cinq, les tuiles se partagent la largeur ; au-delà, la rangée défile
                    val l = if (e.applis.size in 1..4) (1728 - 140 - 24 * e.applis.size) / e.applis.size else 293
                    itemsIndexed(e.applis, key = { _, p -> p.paquet }) { i, p ->
                        Box(Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null).graphicsLayer { alpha = if (e.enMain == null || e.enMain == p.paquet) 1f else 0.4f }) {
                            Carte(p.nom, { a.appli(p) }, Modifier.size(minOf(l, 400).px, 140.px).then(if (i == 0) Modifier.focusRequester(premier) else Modifier).focusRequester(souvenir.porte(p.paquet)), rayon = 18, choisi = { if (it) { souvenir.cle = p.paquet; appli = p } else if (appli?.paquet == p.paquet) appli = null }, long = { a.appliLong(p) }, zoom = 1.08f) { Tuile(p) } }
                    }
                    item(key = "toutes") {
                        val tout = remember { Appli("toutes", "Toutes les applis", null, false, 0xFF1A2824.toInt()) }
                        Carte("Toutes les applis", a.toutes, Modifier.size(140.px, 140.px).then(if (e.applis.isEmpty()) Modifier.focusRequester(premier) else Modifier).focusRequester(souvenir.porte("toutes")), rayon = 18, choisi = { if (it) { souvenir.cle = "toutes"; appli = tout } else if (appli === tout) appli = null }, zoom = 1.08f) { Box(Modifier.fillMaxSize().background(Teinte.Carte), Alignment.Center) { Dessin(Trace.GRILLE, 50, Teinte.Doux) } }
                    }
                }
                if (e.montrerFilms) Box(Modifier.offset(y = H.FILMS.px).fillMaxWidth().height((H.TWITCH - H.FILMS).px).onFocusChanged { if (it.hasFocus) etage = 1 }) {
                    Mot("Nouveautés films", 32, Modifier.offset(96.px), police = Titre)
                    if (e.films == null) Box(Modifier.offset(96.px, 64.px)) {
                        Carte(if (e.sansLucarne) "Installer Lucarne" else "Ouvrir Lucarne", a.lucarne, Modifier.size(760.px, 260.px).focusRequester(souvenir.porte("lucarne")), rayon = 18, zoom = 1.03f, choisi = { if (it) souvenir.cle = "lucarne" }) {
                            Column(Modifier.fillMaxSize().background(Teinte.Carte).padding(40.px), Arrangement.Center) {
                                Mot("Les derniers films s'afficheront ici", 32, police = Titre); Spacer(Modifier.height(14.px))
                                Mot(if (e.etrangere) "Lucarne et ce menu ne viennent pas de la même source : réinstalle les deux depuis la même page." else if (e.sansLucarne) "Appuie sur OK pour installer l'appli Lucarne sur cette télé." else "Ouvre Lucarne sur cette télé et connecte ton compte.", 26, couleur = Teinte.Doux, lignes = 2, interligne = 36)
                            }
                        }
                    } else {
                        LazyRow(Modifier.offset(y = 36.px).fillMaxWidth().height(370.px).focusRestorer(), souvenir.films, PaddingValues(start = 96.px, end = 96.px, top = 26.px, bottom = 26.px), horizontalArrangement = Arrangement.spacedBy(24.px)) {
                            itemsIndexed(e.films, key = { _, f -> f.lien }) { _, f ->
                                Carte(f.titre, { a.film(f) }, Modifier.size(212.px, 318.px).focusRequester(souvenir.porte(f.lien)), rayon = 14, zoom = 1.08f,
                                    choisi = { if (it) { film = f; souvenir.cle = f.lien } else if (film === f) film = null }) { Affiche(f) }
                            }
                        }
                        val vu = remember { mutableStateOf<Film?>(null) }; film?.let { vu.value = it }
                        val alpha by animateFloatAsState(if (film != null) 1f else 0f, tween(160), label = "légende")
                        vu.value?.let { f ->
                            Column(Modifier.offset(y = 406.px).widthIn(max = 1100.px).graphicsLayer { this.alpha = alpha; if (film != null) cible.value?.let { filmX[0] = it.x }; translationX = filmX[0].coerceAtMost(1920.px.toPx() - 96.px.toPx() - size.width) }) {
                                Mot(f.titre, 30, police = Titre); if (f.detail.isNotBlank()) Mot(f.detail, 22, couleur = Teinte.Brume)
                            }
                        }
                    }
                }
                if (e.suivis != null) Box(Modifier.offset(y = twitchY.px).fillMaxWidth().height(300.px).onFocusChanged { if (it.hasFocus) etage = 2 }) {
                    Row(Modifier.offset(96.px), Arrangement.spacedBy(14.px), Alignment.CenterVertically) {
                        Box(Modifier.size(13.px).background(if ((e.suivis as? Suivis.Liste)?.l?.isNotEmpty() == true) Teinte.Tomate else Teinte.Brume, CircleShape)); Mot("Sur Twitch", 32, police = Titre)
                    }
                    when (val s = e.suivis) {
                        null, is Suivis.Chargement -> {}
                        is Suivis.ARelier -> Box(Modifier.offset(96.px, 62.px)) {
                            Carte("Relier Twitch", a.relier, Modifier.size(660.px, 180.px).focusRequester(souvenir.porte("relier")), rayon = 18, zoom = 1.03f, choisi = { if (it) souvenir.cle = "relier" }) {
                                Column(Modifier.fillMaxSize().background(Teinte.Carte).padding(horizontal = 36.px), Arrangement.Center) { Mot("Relier ton compte Twitch", 28, police = Titre); Spacer(Modifier.height(10.px)); Mot("Tes chaînes suivies apparaîtront dès qu'elles sont en direct.", 23, couleur = Teinte.Doux, lignes = 2, interligne = 32) }
                            }
                        }
                        is Suivis.Liste -> if (s.l.isEmpty()) Mot("Personne en direct pour l'instant.", 26, Modifier.offset(96.px, 74.px), couleur = Teinte.Brume)
                        else LazyRow(Modifier.offset(y = 34.px).fillMaxWidth().height(238.px).focusRestorer(), souvenir.directs, contentPadding = PaddingValues(start = 96.px, end = 96.px, top = 26.px, bottom = 26.px), horizontalArrangement = Arrangement.spacedBy(24.px)) {
                            itemsIndexed(s.l, key = { _, t -> t.login }) { _, t ->
                                Carte("${t.nom}, ${t.jeu}", { a.direct(t) }, Modifier.size(330.px, 186.px).focusRequester(souvenir.porte(t.login)), rayon = 14, choisi = { if (it) souvenir.cle = t.login }, zoom = 1.07f) { Apercu(t) }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Une couleur d'appli, assez claire pour éclairer ; une appli grise ou noire garde la lumière de la lucarne. */
internal fun lueur(c: Int): Color {
    val h = FloatArray(3); android.graphics.Color.colorToHSV(c, h)
    return if (h[1] < 0.25f || h[2] < 0.12f) Teinte.Paille else Color.hsv(h[0], (h[1] * 0.75f).coerceAtMost(0.7f), 1f)
}
/** La lumière posée sous la carte choisie. Une seule image, que la puce graphique déplace et teinte. */
@Composable
private fun Halo(cible: State<Place?>, couleur: Color) {
    val p = remember { Animatable(Offset.Zero, Offset.VectorConverter) }; var pose by remember { mutableStateOf(false) }
    val t by androidx.compose.animation.animateColorAsState(couleur, tween(260), label = "lueur")
    LaunchedEffect(Unit) { snapshotFlow { cible.value }.collectLatest { c -> if (c == null) return@collectLatest; val o = Offset(c.cx, c.cy); if (!pose) { p.snapTo(o); pose = true } else p.animateTo(o, spring(dampingRatio = 0.9f, stiffness = 300f)) } }
    Image(painterResource(R.drawable.halo), null, Modifier.size(980.px, 720.px).graphicsLayer { translationX = p.value.x - size.width / 2; translationY = p.value.y - size.height / 2; alpha = if (pose) 1f else 0f }, contentScale = ContentScale.FillBounds, colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(t))
}

@Composable
private fun BoxScope.Affiche(f: Film) {
    Column(Modifier.fillMaxSize().background(Teinte.Choisi).padding(18.px), Arrangement.Bottom) { Mot(f.titre, 26, police = Titre, lignes = 4, interligne = 32) }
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
