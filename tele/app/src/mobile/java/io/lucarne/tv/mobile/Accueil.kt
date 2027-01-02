package io.lucarne.tv.mobile

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import io.lucarne.tv.data.HomeRows
import io.lucarne.tv.data.NewEpisodes
import io.lucarne.tv.data.Repository
import io.lucarne.tv.ui.*
import io.lucarne.tv.v2.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Ce qu'un écran peut ouvrir ; une seule fois pour toute l'appli. */
class Actions(
    val film: (Int) -> Unit, val serie: (Int) -> Unit, val chaine: (Int) -> Unit, val lireFilm: (Int) -> Unit, val lireEpisode: (Int, Int) -> Unit,
    val replay: (Int, Long, Int) -> Unit, val personne: (Int) -> Unit, val reglages: () -> Unit, val telechargements: () -> Unit, val enregistrement: (String) -> Unit, val sport: () -> Unit, val tout: (String) -> Unit,
    val twitch: (String) -> Unit = {}, val plateforme: (String) -> Unit = {}, val qui: () -> Unit = {}, val manette: () -> Unit = {},
)

/** Les rangées de l'accueil, dans le même ordre et avec les mêmes règles que la télé et l'iPhone. */
@Composable
fun rangeesAccueil(repo: Repository, catalog: Repository.Catalog): List<Rail> {
    val cont by repo.prefs.continueWatching.collectAsState(emptyList())
    val favLive by repo.prefs.favLive.collectAsState(emptySet())
    val favVod by repo.prefs.favVod.collectAsState(emptySet())
    val favSeries by repo.prefs.favSeries.collectAsState(emptySet())
    val watched by repo.prefs.watched.collectAsState(emptySet())
    val ordre by repo.prefs.homeRows.collectAsState(HomeRows.DEFAULT)
    val caches by repo.prefs.hiddenCats.collectAsState(emptySet())
    LaunchedEffect(Unit) { runCatching { repo.prefs.migrateHomeRowsOnce() } }
    val tendances by produceState(emptyList<Pair<String, Int>>(), catalog) {
        delay(600)
        val refs = runCatching { repo.tmdb?.trending() }.getOrNull().orEmpty()
        value = withContext(Dispatchers.Default) { refs.mapNotNull { r -> if (r.type == "movie") catalog.vodGroupByTmdb[r.id]?.let { "vod" to it.primary.id } else catalog.seriesGroupByTmdb[r.id]?.let { "series" to it.primary.id } }.distinct().take(10) }
    }
    val suivies = remember(watched) { NewEpisodes.followed(watched).toSet() }
    val nouveaux by produceState(emptyList<FreshEp>(), suivies, watched.size, catalog) {
        delay(1200)
        val encours = cont.mapNotNull { it.key.split(":").takeIf { p -> p[0] == "ep" }?.getOrNull(1)?.toIntOrNull() }.toSet()
        val out = ArrayList<FreshEp>()
        for (sid in suivies.filter { it !in encours && catalog.seriesById[it] != null }.take(15)) {
            val saisons = runCatching { repo.seriesEpisodes(sid, catalog.seriesById[sid]?.lastModified ?: 0L) }.getOrNull() ?: continue
            NewEpisodes.next(sid, saisons, watched)?.let { out += FreshEp(sid, it.episode.id, "S${it.episode.season} E${it.episode.number} · " + if (it.unseen > 1) "${it.unseen} non vus" else "1 non vu", catalog.seriesById[sid]?.cover) }
        }
        value = out
    }
    val aVenir by produceState(emptyList<Triple<Int, String, String>>(), suivies, catalog) {
        delay(2000)
        val jour = java.time.LocalDate.now(); val out = ArrayList<Pair<Int, Triple<Int, Int, String>>>()
        for (sid in suivies.filter { (catalog.seriesById[it]?.tmdb ?: 0) > 0 }.take(25)) runCatching { repo.tmdb?.nextToAir(catalog.seriesById[sid]!!.tmdb) }.getOrNull()?.takeIf { it.third >= jour.toString() }?.let { out += sid to it }
        value = out.sortedBy { it.second.third }.take(12).map { (sid, n) ->
            val d = runCatching { java.time.LocalDate.parse(n.third) }.getOrNull()
            val quand = when (d?.let { java.time.temporal.ChronoUnit.DAYS.between(jour, it) }) { 0L -> "aujourd'hui"; 1L -> "demain"; else -> d?.format(java.time.format.DateTimeFormatter.ofPattern("EEE d MMM", java.util.Locale.FRENCH)) ?: n.third }
            Triple(sid, "S${n.first} E${n.second} · $quand", catalog.seriesById[sid]?.cover.orEmpty())
        }
    }
    val masques by io.lucarne.tv.data.Menu.caches.collectAsState()
    val veutSport = remember(ordre, masques) { io.lucarne.tv.data.Menu.SPORT !in masques && HomeRows.parse(ordre).any { it.shown && it.row == HomeRows.Row.SPORT } }
    val sport by produceState(emptyList<Item>(), veutSport, catalog) {
        val hub = repo.sportHub ?: return@produceState
        if (!veutSport) { value = emptyList(); return@produceState }
        launch(Dispatchers.IO) { runCatching { hub.refresh() } }
        while (true) { value = withContext(Dispatchers.IO) { runCatching { sportToday(hub.known(), System.currentTimeMillis() / 1000) }.getOrDefault(emptyList()) }; delay(if (value.isEmpty()) 5_000 else 60_000) }
    }
    val app = androidx.compose.ui.platform.LocalContext.current.applicationContext as? io.lucarne.tv.LucarneApp
    val enr by (app?.recordings?.list ?: remember { MutableStateFlow(emptyList()) }).collectAsState()
    return produceState(emptyList<Rail>(), listOf(catalog, enr, cont, favLive, favVod, favSeries, ordre, caches, tendances, nouveaux, aVenir, sport)) {
        value = bg { AccueilData.rails(catalog, cont, favLive, aVenir, nouveaux, tendances, ordre, enr, favVod, favSeries, sport, caches) }
    }.value
}

/** Captures : des rangées inventées à la place de TMDB. */
var decouvrirDeBanc: List<Rail> = emptyList()

@Composable
fun Accueil(repo: Repository, catalog: Repository.Catalog, a: Actions, raccourcis: List<Pair<Int, String>> = emptyList(), onOnglet: (Int) -> Unit = {}) {
    val rails = rangeesAccueil(repo, catalog)
    val une = rails.firstOrNull { it.shape == Shape.UNE }?.items.orEmpty()
    val decouvrir = if (UiMode.preview) decouvrirDeBanc else rememberDiscoverRails(repo, catalog)
    val suite = remember(rails, decouvrir) { val l = rails.filter { it.shape != Shape.UNE }; l + decouvrir.filter { d -> l.none { it.id == d.id } } }
    val personnes by repo.prefs.personnes.collectAsState(emptyList()); val moi by repo.prefs.personne.collectAsState(io.lucarne.tv.data.Personne.PRINCIPAL)
    val etat = rememberLazyListState()
    val teinte = une.firstOrNull()
    val ouvrir = ouvreur(repo, a); val menu = menus(repo, catalog, a)
    Box(Modifier.fillMaxSize()) {
        if (teinte != null) Box(Modifier.fillMaxWidth().height(460.dp).graphicsLayer { alpha = if (etat.firstVisibleItemIndex == 0) 1f else 0.3f }.background(Brush.verticalGradient(listOf(LucarneColors.Shutter.copy(alpha = 0.42f), Color.Transparent))))
        LazyColumn(Modifier.fillMaxSize(), etat, contentPadding = PaddingValues(bottom = 28.dp + basEcran()), verticalArrangement = Arrangement.spacedBy(28.dp)) {
            item(key = "tete") {
                Row(Modifier.statusBarsPadding().padding(horizontal = marge()).padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (!large()) { LucarneMark(size = 42.dp); Spacer(Modifier.width(10.dp)) }; Texte("Lucarne", Modifier.weight(1f), taille = 28, titre = true)
                    if (personnes.size > 1) { Box(Modifier.size(42.dp).touche("Profil ${moi.nom}", onClick = a.qui), contentAlignment = Alignment.Center) { PastillePersonne(moi, 38.dp) }; Spacer(Modifier.width(8.dp)) }
                    BoutonTele(); Spacer(Modifier.width(8.dp)); Rond("Téléchargements", onClick = a.telechargements) { Dessin(Signe.TELECHARGER, Craie, 17.dp) }; Spacer(Modifier.width(8.dp))
                    Rond("Réglages", onClick = a.reglages) { LucarneIcon(EntryIcon.Gear, Craie, size = 19.dp) }
                }
            }
            // Ce que l'utilisateur a sorti de la barre reste à un geste.
            if (raccourcis.isNotEmpty()) item(key = "raccourcis") { Row(Modifier.padding(horizontal = marge()).widthIn(max = 560.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                for ((k, n) in raccourcis) Box(Modifier.weight(1f).heightIn(min = 48.dp).touche(n) { onOnglet(k) }.background(LucarneColors.Card.copy(alpha = 0.8f), RoundedCornerShape(14.dp)).border(1.dp, Color.White.copy(alpha = 0.09f), RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) { Texte(n, taille = 15, gras = FontWeight.SemiBold) } } }
            if (une.isNotEmpty()) item(key = "une") { Une(repo, catalog, une, a) }
            items(suite, key = { it.id }, contentType = { it.shape }) { r -> Rangee(r, onLong = { menu(it, r.id) }, tout = if (r.id == "channels") ({ a.tout("direct") }) else null) { ouvrir(it, r.play) } }
        }
        if (etat.firstVisibleItemIndex > 0) Box(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).background(Nuit))
    }
}

/** Place à laisser en bas d'une liste, sous la barre d'onglets ou la barre de gestes. */
@Composable
fun basEcran() = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + (if (large()) 0.dp else 74.dp) + (if (Lectures.enPetit) 80.dp else 0.dp)

/** Ce qu'ouvre une carte, d'après son identifiant. */
@Composable
fun ouvreur(repo: Repository, a: Actions): (Item, Boolean) -> Unit = remember(a) {
    { x, joue ->
        val p = x.id.split(":"); val id = p.getOrNull(1)?.toIntOrNull() ?: -1
        when (p[0]) {
            "vod" -> if (joue) a.lireFilm(id) else a.film(id)
            "ep" -> p.getOrNull(2)?.toIntOrNull()?.let { a.lireEpisode(id, it) } ?: a.serie(id)
            "series" -> a.serie(id); "live" -> a.chaine(id); "rec" -> a.enregistrement(p[1]); "m" -> a.sport(); "all" -> a.tout(x.id.removePrefix("all:")); "plat" -> a.plateforme(x.id.removePrefix("plat:"))
        }
    }
}

@Composable
fun menus(repo: Repository, catalog: Repository.Catalog, a: Actions): (Item, String) -> Unit {
    val feuille = LocalFeuille.current; val scope = rememberCoroutineScope()
    val fv by repo.prefs.favVod.collectAsState(emptySet()); val fs by repo.prefs.favSeries.collectAsState(emptySet()); val fl by repo.prefs.favLive.collectAsState(emptySet())
    val app = androidx.compose.ui.platform.LocalContext.current.applicationContext as? io.lucarne.tv.LucarneApp
    return menu@{ x, rangee ->
        val p = x.id.split(":"); val id = p.getOrNull(1)?.toIntOrNull() ?: -1
        val l = ArrayList<MenuAction>()
        if (p[0] == "rec") { feuille.spec = MenuSpec(x.title, x.sub, listOf(MenuAction("Lecture") { a.enregistrement(p[1]) }, MenuAction("Supprimer cet enregistrement") { scope.launch(Dispatchers.IO) { app?.recordings?.delete(p[1]) } })) ; return@menu }
        when (p[0]) {
            "vod" -> { l += MenuAction("Lecture") { a.lireFilm(id) }; l += MenuAction("Voir la fiche") { a.film(id) } }
            "ep" -> { p.getOrNull(2)?.toIntOrNull()?.let { e -> l += MenuAction("Lecture") { a.lireEpisode(id, e) } }; l += MenuAction("Voir la fiche") { a.serie(id) } }
            "series" -> l += MenuAction("Voir la fiche") { a.serie(id) }
            "live" -> l += MenuAction("Regarder") { a.chaine(id) }
        }
        when (p[0]) {
            "vod" -> { val ids = catalog.vodGroupById[id]?.variants.orEmpty().map { it.id }.filter { it in fv }; l += MenuAction(if (ids.isEmpty()) "Ajouter à ma liste" else "Retirer de ma liste") { scope.launch { if (ids.isEmpty()) repo.prefs.toggleFavVod(id) else ids.forEach { repo.prefs.toggleFavVod(it) } } } }
            "series", "ep" -> { val ids = catalog.seriesGroupById[id]?.variants.orEmpty().map { it.id }.filter { it in fs }; l += MenuAction(if (ids.isEmpty()) "Ajouter à ma liste" else "Retirer de ma liste") { scope.launch { if (ids.isEmpty()) repo.prefs.toggleFavSeries(id) else ids.forEach { repo.prefs.toggleFavSeries(it) } } } }
            "live" -> { val ids = catalog.liveGroupById[id]?.variants.orEmpty().map { it.id }.filter { it in fl }; l += MenuAction(if (ids.isEmpty()) "Ajouter aux favoris" else "Retirer des favoris") { scope.launch { if (ids.isEmpty()) repo.prefs.toggleFavLive(id) else ids.forEach { repo.prefs.toggleFavLive(it) } } } }
        }
        if (rangee == "resume") l += MenuAction("Retirer de « Reprendre »") { scope.launch { repo.prefs.removeContinueAll(x.id) } }
        if (l.isNotEmpty()) feuille.spec = MenuSpec(x.title, x.sub ?: x.caption, l)
    }
}

/** « À la une » : une affiche par page sur l'écran étroit, une grande image et son affiche quand le pliant est ouvert. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Une(repo: Repository, catalog: Repository.Catalog, l: List<Item>, a: Actions) {
    val pages = rememberPagerState { l.size }
    val vie = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(pages.settledPage, pages.isScrollInProgress, l.size) {
        if (pages.isScrollInProgress || l.size < 2 || UiMode.preview) return@LaunchedEffect
        vie.repeatOnLifecycle(Lifecycle.State.RESUMED) { delay(8_000); while (Lectures.enGrand) delay(1_000); pages.animateScrollToPage((pages.settledPage + 1) % l.size) }
    }
    val fv by repo.prefs.favVod.collectAsState(emptySet()); val fs by repo.prefs.favSeries.collectAsState(emptySet()); val scope = rememberCoroutineScope()
    val vaste = large()
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        HorizontalPager(pages, contentPadding = PaddingValues(horizontal = marge()), pageSpacing = 14.dp, key = { l[it].id }) { i ->
            val x = l[i]; val id = x.id.substringAfter(":").toIntOrNull() ?: -1; val serie = x.id.startsWith("series:")
            val plus by produceState<HeroCache.Data?>(null, x.id) { value = runCatching { HeroCache.load(repo, catalog, if (serie) "series" else "vod", id) }.getOrNull() }
            val dedans = if (serie) catalog.seriesGroupById[id]?.variants?.any { it.id in fs } == true else catalog.vodGroupById[id]?.variants?.any { it.id in fv } == true
            Box(Modifier.fillMaxWidth().then(if (vaste) Modifier.height(380.dp) else Modifier.aspectRatio(0.78f)).touche(x.title) { if (serie) a.serie(id) else a.film(id) }
                .clip(RoundedCornerShape(24.dp)).background(LucarneColors.Card).border(1.dp, Color.White.copy(alpha = 0.13f), RoundedCornerShape(24.dp))) {
                if (vaste) {
                    Affiche(plus?.backdrop ?: x.image, x.title, Modifier.fillMaxSize(), 24.dp, nom = false)
                    Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Nuit.copy(alpha = 0.94f), 0.45f to Nuit.copy(alpha = 0.72f), 1f to Nuit.copy(alpha = 0.1f))))
                    Affiche(x.image, x.title, Modifier.align(Alignment.CenterEnd).padding(end = 26.dp).width(190.dp).aspectRatio(2f / 3f), 16.dp)
                } else { Affiche(x.image, x.title, Modifier.fillMaxSize(), 24.dp, nom = false); Box(Modifier.fillMaxSize().background(voile(0.34f to 0f, 0.55f to 0.62f, 0.74f to 0.95f, 0.82f to 1f))) }
                Column(Modifier.align(Alignment.BottomStart).padding(if (vaste) 26.dp else 16.dp).then(if (vaste) Modifier.widthIn(max = 400.dp).padding(end = 10.dp) else Modifier.fillMaxWidth()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Texte(x.title, taille = if (vaste) 36 else 31, titre = true, lignes = 2)
                    Texte(listOfNotNull(x.sub, plus?.meta?.firstOrNull { it.length == 4 }, x.badge).joinToString("  ·  "), taille = 14, couleur = Craie.copy(alpha = 0.8f))
                    if (vaste) plus?.plot?.let { Texte(it, taille = 14, couleur = Craie.copy(alpha = 0.82f), lignes = 3) }
                    Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Bouton(if (serie) "Épisodes" else if (x.progress != null) "Reprendre" else "Lecture", if (vaste) Modifier else Modifier.weight(1f), true, if (serie) Signe.EPISODES else Signe.LECTURE) { if (serie) a.serie(id) else a.lireFilm(id) }
                        Bouton("Ma liste", if (vaste) Modifier else Modifier.weight(1f), icone = if (dedans) Signe.COCHE else Signe.PLUS) {
                            scope.launch { if (serie) { val ids = catalog.seriesGroupById[id]?.variants.orEmpty().map { it.id }.filter { it in fs }; if (ids.isEmpty()) repo.prefs.toggleFavSeries(id) else ids.forEach { repo.prefs.toggleFavSeries(it) } }
                                else { val ids = catalog.vodGroupById[id]?.variants.orEmpty().map { it.id }.filter { it in fv }; if (ids.isEmpty()) repo.prefs.toggleFavVod(id) else ids.forEach { repo.prefs.toggleFavVod(it) } } }
                        }
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { for (i in l.indices) Box(Modifier.size(if (i == pages.currentPage) 18.dp else 6.dp, 6.dp).background(Color.White.copy(alpha = if (i == pages.currentPage) 0.95f else 0.25f), CircleShape)) }
    }
}
