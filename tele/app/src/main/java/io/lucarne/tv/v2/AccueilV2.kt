package io.lucarne.tv.v2

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.layout.layout
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.draw.drawBehind
import io.lucarne.tv.ui.drawBaked
import coil.compose.AsyncImage
import io.lucarne.tv.ui.LucarneColors
import io.lucarne.tv.ui.Outfit
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/** Actions de l'Accueil, passées en bloc (stables) : la navigation vit hors de ce fichier. */
class AccueilActions(
    val open: (Item) -> Unit = {}, val play: (Item) -> Unit = {}, val fav: (Item) -> Unit = {},
    /** Complète la vedette (synopsis, fond, méta) : appelée hors composition, mise en cache par l'appelant. */
    val enrich: suspend (Item) -> Item = { it },
    /** Mémorise la carte quittée (clé « rangée|titre ») pour y revenir. */
    val leave: (String?) -> Unit = {},
    /** Menu d'appui long (carte, rangée, focus de retour). */
    val menu: (Item, String, FocusRequester) -> Unit = { _, _, _ -> },
    /** Favori ? Lu seulement par la vedette (état Compose), jamais par les rangées. */
    val isFav: (Item) -> Boolean = { false },
    /** Si présent, OK appelle ceci (avec le requester de la carte, pour y revenir après un menu) à la place de open / play. */
    val withBack: ((Item, androidx.compose.ui.focus.FocusRequester) -> Unit)? = null,
)

/**
 * Accueil v2. Structure : [vedette en couche derrière] + LazyColumn de LazyRow.
 * La vedette est la SEULE à lire `hero` : un changement de focus ne recompose que la vedette et la carte concernée,
 * jamais les rangées (c'était le coût principal de l'ancien Column à défilement unique).
 * `restoreKey` : carte où revenir (retour d'une fiche) ; si absente ou disparue, le focus va sur « Lire ».
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun AccueilV2(
    rails: List<Rail>, actions: AccueilActions, modifier: Modifier = Modifier,
    topInset: Dp = 84.dp, restoreKey: String? = null, restoreTick: Int = 0, userMoved: () -> Boolean = { false },
    bar: Tab? = null, clock: String = "", previewFocusId: String? = null,
) {
    var hero by remember { mutableStateOf<Item?>(null) }
    // au démarrage les rangées arrivent après la première composition : la vedette prend la première carte (jamais vide)
    LaunchedEffect(rails) { if (hero == null) hero = rails.firstOrNull()?.items?.firstOrNull() }
    val tabActive = io.lucarne.tv.ui.LocalTabActive.current
    var raw by remember { mutableStateOf<Item?>(null) }
    // focus brut -> vedette après focus stable : pas de chargement pendant un défilement rapide
    LaunchedEffect(Unit) { snapshotFlow { raw }.collect { v -> if (v != null) { delay(T.HeroSettleMs); if (raw == v) hero = v } } }
    // la clé de rangée/titre est connue de la carte seule : on la garde pour le retour
    val lastKey = remember { arrayOfNulls<String>(1) }
    val onFocus = remember { { it: Item -> if (!it.id.startsWith("all:")) raw = it } }   // « Tout voir » ne change pas la vedette
    val entry = remember { io.lucarne.tv.ui.SafeFocus() }
    val playReq = entry.req
    // Bas depuis la capsule : « Lire » (comme l'ancien Accueil) ; Retour depuis le contenu : page remontée tout en haut
    val backNav = io.lucarne.tv.ui.LocalBackNav.current
    val has = hero != null   // figé dans l'effet : l'incrément et le décrément portent sur la même valeur
    DisposableEffect(has) {
        if (has) { entry.attached++; backNav.downFocus = entry }
        onDispose { if (has) { entry.attached--; if (backNav.downFocus === entry) backNav.downFocus = null } }
    }
    val colState = rememberLazyListState()
    io.lucarne.tv.ui.OnBackToTop { colState.scrollToItem(0) }
    // rotation facultative (T.HeroRotateMs > 0) : seulement tant que personne n'a touché à la télécommande
    if (T.HeroRotateMs > 0) LaunchedEffect(rails) {
        val first = rails.firstOrNull()?.items.orEmpty().filter { !it.id.startsWith("all:") }.take(5)
        var i = 0
        while (first.size > 1) { delay(T.HeroRotateMs); if (raw != null || userMoved()) break; i = (i + 1) % first.size; hero = first[i] }
    }
    var contentFocused by remember { mutableStateOf(false) }
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val rowStates = remember { HashMap<String, LazyListState>() }
    val cardReqs = remember { HashMap<String, FocusRequester>() }

    // retour : défiler jusqu'à la rangée puis à la carte, un seul requestFocus (plus de boucle d'essais)
    LaunchedEffect(rails.isNotEmpty(), restoreTick, tabActive) {
        if (rails.isEmpty() || !tabActive) return@LaunchedEffect   // onglet caché : jamais de focus volé
        val t0 = android.os.SystemClock.uptimeMillis()   // une touche pressée après ce point arrête la prise de focus automatique
        // les boutons de la vedette n'existent qu'une fois la vedette choisie : sans cette attente le focus de départ était perdu
        snapshotFlow { hero != null }.first { it }; delay(120)
        if (restoreKey == null && userMoved()) return@LaunchedEffect
        val rk = restoreKey?.split("|")
        val ri = rk?.let { k -> rails.indexOfFirst { it.id == k[0] } } ?: -1
        val ii = if (ri >= 0) rails[ri].items.indexOfFirst { it.id == rk!![1] } else -1
        if (ri >= 0 && ii >= 0) {
            colState.scrollToItem(ri)
            rowStates.getOrPut(rails[ri].id) { LazyListState() }.scrollToItem(ii)
            delay(60)
            val ok = cardReqs[restoreKey]?.let { runCatching { it.requestFocus() }.isSuccess } == true
            if (!ok) { colState.scrollToItem(0); runCatching { playReq.requestFocus() } }
        } else {
            colState.scrollToItem(0)
            var tries = 0
            while (!contentFocused && tries < 40 && !(restoreKey == null && userMoved()) && io.lucarne.tv.ui.StartKeys.lastKey < t0) { runCatching { playReq.requestFocus() }; delay(150); if (!contentFocused) runCatching { focusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Down) }; delay(100); tries++ }
        }
        actions.leave(null)   // consommée : un retour ne se rejoue pas
    }

    BoxWithConstraints(modifier.fillMaxSize().background(LucarneColors.Bg).onFocusChanged { contentFocused = it.hasFocus }) {
        val listTop = maxHeight * T.HeroFraction - 24.dp
        // dès que la liste défile, le texte de la vedette s'efface (les rangées passent devant l'image)
        val scrolled = remember { derivedStateOf { colState.firstVisibleItemIndex > 0 || colState.firstVisibleItemScrollOffset > 24 } }
        // Télé (leanback) : le réglage d'origine recentre chaque carte à 30 % de la hauteur, même déjà visible, et ferait fuir
        // la vedette. Colonne : plus petit défilement qui montre la carte avec le titre de sa rangée ; rangées : réglage d'origine.
        val tvSpec = androidx.compose.foundation.gestures.LocalBringIntoViewSpec.current
        val density = androidx.compose.ui.platform.LocalDensity.current
        val colSpec = remember(density) { io.lucarne.tv.ui.RowsBringIntoView(with(density) { 170.dp.toPx() }, with(density) { 56.dp.toPx() }) }   // 56 dp : le titre d'une affiche focalisée reste visible au-dessus du bord bas
        val scope = rememberCoroutineScope()
        // Bas depuis la vedette : 1re carte visible de la 1re rangée (la vedette et les rangées sont deux couches : la recherche
        // de focus par défaut ne les relie pas — constaté sur la TV)
        val toFirstRow = {
            val r = rails.firstOrNull()
            val i = r?.let { rowStates[it.id]?.firstVisibleItemIndex ?: 0 } ?: 0
            val id = r?.items?.getOrNull(i)?.id
            if (r != null && id != null) cardReqs[r.id + "|" + id]?.let { runCatching { it.requestFocus() }.isSuccess } == true else false
        }
        HeroLayer({ hero }, { scrolled.value }, actions, topInset, playReq, onDown = toFirstRow,
            onHeroFocus = { scope.launch { colState.animateScrollToItem(0) } }) { actions.leave("bandeau") }
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides colSpec) {
        LazyColumn(
            Modifier.fillMaxSize(), state = colState,
            contentPadding = PaddingValues(top = listTop, bottom = 48.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            items(rails, key = { it.id }, contentType = { it.shape }) { rail ->
                Column {
                    BasicText(rail.title, Modifier.padding(start = T.MarginH, bottom = 10.dp),
                        style = TextStyle(color = Color.White, fontSize = T.RowTitle, fontFamily = Outfit, fontWeight = FontWeight.SemiBold))
                    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides tvSpec) {
                    LazyRow(
                        state = rowStates.getOrPut(rail.id) { LazyListState() },
                        contentPadding = PaddingValues(horizontal = T.MarginH),
                        horizontalArrangement = Arrangement.spacedBy(T.Gutter),
                    ) {
                        items(rail.items, key = { rail.id + ":" + it.id }) { item ->
                            val k = rail.id + "|" + item.id
                            val req = remember(k) { FocusRequester() }
                            DisposableEffect(k) { cardReqs[k] = req; onDispose { cardReqs.remove(k) } }
                            Row(verticalAlignment = Alignment.Top) {
                                // Top 10 : le rang est le sens de la rangée, en gros chiffre à gauche de l'affiche
                                item.rank?.let { RankNumber(it) }
                                FocusCard(item, rail.shape,
                                    // Haut depuis la 1re rangée : « Lire » (comme l'ancien Accueil)
                                    modifier = if (rail === rails.first()) Modifier.onPreviewKeyEvent { e ->
                                        e.type == KeyEventType.KeyDown && e.key == Key.DirectionUp && runCatching { playReq.requestFocus() }.isSuccess } else Modifier,
                                    requester = req, previewFocused = previewFocusId == k,
                                    onFocus = { lastKey[0] = k; onFocus(it) },
                                    onLongClick = { actions.leave(k); actions.menu(item, rail.id, req) },
                                    onClick = { actions.leave(k); if (rail.play) actions.play(item) else actions.open(item) })
                            }
                        }
                    }
                    }
                }
            }
        }
        }
        // voile sous la barre dès que la liste défile : les rangées ne se mélangent pas aux onglets
        val veil by animateFloatAsState(if (scrolled.value) 1f else 0f, tween(T.FadeMs), label = "veil")
        Box(Modifier.fillMaxWidth().height(150.dp).align(Alignment.TopStart).graphicsLayer { alpha = veil }
            .baked(true, 0f to LucarneColors.Bg.copy(alpha = 0.96f), 0.6f to LucarneColors.Bg.copy(alpha = 0.85f), 1f to Color.Transparent))
        if (bar != null) TopBar(bar, Modifier.align(Alignment.TopStart), clock = clock)
    }
}

/** Vedette : fond fondu + titre + synopsis + actions. Seul composable à lire l'état `hero`. */
@Composable
private fun HeroLayer(hero: () -> Item?, scrolled: () -> Boolean, actions: AccueilActions, topInset: Dp, playReq: FocusRequester, onDown: () -> Boolean, onHeroFocus: () -> Unit, leaving: () -> Unit) {
    val base = hero()
    // complétée hors composition (synopsis, fond, méta) ; en attendant, la carte telle quelle
    val h by produceState(base, base?.id) { value = base; if (base != null) value = try { actions.enrich(base).also { kotlin.coroutines.coroutineContext.ensureActive() } } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { base } }
    Box(Modifier.fillMaxWidth().fillMaxHeight(T.HeroFraction + 0.1f)) {
        if (io.lucarne.tv.ui.LocalTabActive.current) io.lucarne.tv.ui.PageBackdrop(h?.image, LucarneColors.Bg, bottomFrom = 0.55f, left = 0.92f)
        val textAlpha by animateFloatAsState(if (scrolled()) 0f else 1f, tween(150), label = "heroText")
        var titleLines by remember(h?.id) { mutableIntStateOf(2) }
        Column(Modifier.align(Alignment.TopStart).padding(start = T.MarginH, top = topInset).widthIn(max = 540.dp).graphicsLayer { alpha = textAlpha }
            .onFocusChanged { if (it.hasFocus) onHeroFocus() }
            .onPreviewKeyEvent { e -> e.type == KeyEventType.KeyDown && e.key == Key.DirectionDown && onDown() }) {
            // logo-titre TMDB quand il existe (48 dp, comme un titre d'une ligne : les boutons ne bougent pas ; 72 dp de haut au plus), sinon le titre en texte
            var logoOk by remember(h?.logo) { mutableStateOf(h?.logo != null) }       // pas d'échec connu
            var logoShown by remember(h?.logo) { mutableStateOf(false) }               // le logo est réellement affiché
            // texte tant que le logo n'est pas chargé (pas de saut de mise en page), puis hauteur fixe de 72 dp pour le logo
            if (!(logoOk && logoShown)) BasicText(h?.title.orEmpty(), maxLines = 2, overflow = TextOverflow.Ellipsis, onTextLayout = { titleLines = it.lineCount },
                style = TextStyle(color = Color.White, fontSize = T.HeroTitle, lineHeight = 46.sp, fontFamily = io.lucarne.tv.ui.TitleFont, fontWeight = FontWeight.Normal))
            // chargé à sa vraie taille (360 x 72 dp) mais sans place dans la mise en page tant qu'il n'est pas affiché
            if (logoOk) {
                val lw = with(LocalDensity.current) { 300.dp.roundToPx() }; val lh = with(LocalDensity.current) { 48.dp.roundToPx() }
                AsyncImage(h?.logo, h?.title,
                    Modifier.layout { m, _ -> val p = m.measure(Constraints(maxWidth = lw, maxHeight = lh)); layout(p.width, if (logoShown) lh else 0) { p.place(0, 0) } }
                        .graphicsLayer { alpha = if (logoShown) 1f else 0f },
                    contentScale = ContentScale.Fit, alignment = Alignment.CenterStart,
                    onSuccess = { logoShown = true }, onError = { logoOk = false })
            }
            listOfNotNull(h?.badge?.uppercase(), h?.sub).takeIf { it.isNotEmpty() }?.joinToString(" · ")?.let { Spacer(Modifier.height(8.dp)); BasicText(it, maxLines = 1, overflow = TextOverflow.Ellipsis, style = TextStyle(color = LucarneColors.Muted, fontSize = T.Meta, fontFamily = Outfit)) }
            h?.overview?.takeIf { logoOk && logoShown || titleLines <= 1 }?.let { Spacer(Modifier.height(10.dp)); BasicText(it, maxLines = 2, overflow = TextOverflow.Ellipsis,
                style = TextStyle(color = Color.White.copy(alpha = 0.85f), fontSize = 17.sp, lineHeight = 24.sp, fontFamily = Outfit)) }
            if (h != null) { Spacer(Modifier.height(14.dp)); HeroActions(fav = actions.isFav(h!!), playReq = playReq, onPlay = { leaving(); actions.play(h!!) }, onInfo = { leaving(); actions.open(h!!) }, onFav = { actions.fav(h!!) }) }
        }
    }
}

/** Grand chiffre du Top 10 : posé contre l'affiche, calé en bas. */
@Composable
private fun RankNumber(n: Int) {
    Box(Modifier.width(if (n >= 10) 104.dp else 70.dp).height(T.PosterH), contentAlignment = Alignment.BottomEnd) {
        BasicText("$n", Modifier.offset(x = 0.dp, y = 12.dp), maxLines = 1, softWrap = false,
            style = TextStyle(color = Color.White.copy(alpha = 0.55f), fontSize = 84.sp, fontFamily = Outfit, fontWeight = FontWeight.Bold, letterSpacing = (-4).sp))
    }
}

private fun Modifier.baked(vertical: Boolean, vararg stops: Pair<Float, Color>): Modifier = this.drawBehind {
    drawBaked(if (vertical) io.lucarne.tv.ui.BakedGradient.vertical(*stops) else io.lucarne.tv.ui.BakedGradient.horizontal(*stops))
}
