package io.lucarne.tv.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import io.lucarne.tv.data.Repository
import io.lucarne.tv.data.SearchResult
import io.lucarne.tv.ui.*
import io.lucarne.tv.v2.Item
import io.lucarne.tv.v2.Rail
import io.lucarne.tv.v2.Shape
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun film(repo: Repository, g: io.lucarne.tv.data.VodGroup) = Item("vod:${g.primary.id}", stripYear(g.title), null, g.icon ?: repo.knownPoster(g.primary.id), badge = g.rating?.let(::usefulRating))
internal fun serie(g: io.lucarne.tv.data.SeriesGroup) = Item("series:${g.primary.id}", stripYear(g.title), null, g.cover, badge = g.rating?.let(::usefulRating))

/** Films ou séries : des rangées par rayon, ou une grille quand on choisit un rayon. */
@Composable
fun Catalogue(repo: Repository, catalog: Repository.Catalog, films: Boolean, a: Actions, rayonInitial: String? = null) {
    val genre = if (films) "vod" else "series"
    var rayon by rememberSaveable { mutableStateOf(rayonInitial) }
    val tri by repo.prefs.vodSort.collectAsState("recent")
    var filtre by rememberSaveable(stateSaver = FilterSaver) { mutableStateOf(emptySet()) }
    val fv by repo.prefs.favVod.collectAsState(emptySet()); val fs by repo.prefs.favSeries.collectAsState(emptySet()); val vus by repo.prefs.watched.collectAsState(emptySet()); val caches by repo.prefs.hiddenCats.collectAsState(emptySet())
    val cats = remember(catalog, caches) { (if (films) catalog.vodColumn else catalog.seriesColumn).filter { "$genre:${it.id}" !in caches } }
    LaunchedEffect(caches) { if ("$genre:$rayon" in caches) rayon = null }
    val feuille = LocalFeuille.current; val scope = rememberCoroutineScope(); val ouvrir = ouvreur(repo, a); val menu = menus(repo, catalog, a)
    val noms = remember(cats, fv.isEmpty(), fs.isEmpty()) { listOf<Pair<String?, String>>(null to "À la une", CAT_ALL to if (films) "Tous les films" else "Toutes les séries") + (if (if (films) fv.isEmpty() else fs.isEmpty()) emptyList() else listOf(CAT_FAV to "Ma liste")) + cats.map { it.id to prettyCat(it.name) } }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.padding(horizontal = marge()).heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
            Texte(if (films) "Films" else "Séries", Modifier.weight(1f), taille = 28, titre = true)
            Bouton("Rayons", Modifier.height(44.dp)) { feuille.spec = MenuSpec(if (films) "Rayons de films" else "Rayons de séries", null, noms.map { (id, n) -> MenuAction((if (id == rayon) "✓  " else "") + n) { rayon = id } }) }
        }
        LazyRow(contentPadding = PaddingValues(horizontal = marge()), horizontalArrangement = Arrangement.spacedBy(8.dp)) { items(noms, key = { it.first ?: "une" }) { (id, n) -> Pastille(n, id == rayon) { rayon = id } } }
        val r = rayon
        if (r == null) {
            val rails by produceState(emptyList<Rail>(), catalog, cats, fv, fs) {
                value = bg {
                    fun rail(id: String, t: String, l: List<Item>) = if (l.isEmpty()) null else Rail(id, t, Shape.POSTER, l)
                    if (films) listOfNotNull(rail("new", "Nouveautés", catalog.homeRecentVod.take(24).map { film(repo, it) }), rail("best", "Les mieux notés", catalog.vodRated.take(24).map { film(repo, it) }), rail("liste", "Ma liste", catalog.favVod(fv).take(20).map { film(repo, it) })) + cats.mapNotNull { c -> rail(c.id, prettyCat(c.name), catalog.vodGroupsByCat[c.id].orEmpty().take(20).map { film(repo, it) }) }
                    else listOfNotNull(rail("new", "Nouveautés", catalog.homeRecentSeries.take(24).map(::serie)), rail("best", "Les mieux notées", catalog.seriesRated.take(24).map(::serie)), rail("liste", "Ma liste", catalog.favSeries(fs).take(20).map(::serie))) + cats.mapNotNull { c -> rail(c.id, prettyCat(c.name), catalog.seriesGroupsByCat[c.id].orEmpty().take(20).map(::serie)) }
                }
            }
            LazyColumn(contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp + basEcran()), verticalArrangement = Arrangement.spacedBy(24.dp)) {
                items(rails, key = { it.id }) { x -> Rangee(x, { menu(it, "") }, tout = if (x.id in setOf("new", "best")) null else ({ rayon = if (x.id == "liste") CAT_FAV else x.id })) { ouvrir(it, false) } }
            }
        } else {
            val l by produceState<List<Item>?>(null, catalog, r, tri, filtre, fv, fs) {
                value = bg {
                    if (films) gridItems(when (r) { CAT_ALL -> catalog.vodByAdded; CAT_FAV -> catalog.favVod(fv); else -> catalog.vodGroupsByCat[r].orEmpty() }, tri, filtre, { it.title }, { it.rating },
                        { g -> g.variants.any { io.lucarne.tv.data.Grouping.weight(it.name, catalog.vodCategoryName[it.categoryId]) == 4 } }, { g -> g.variants.any { "vod:${it.id}" in vus } }, { catalog.vodAzRank[it] ?: Int.MAX_VALUE }).map { film(repo, it) }
                    else gridItems(when (r) { CAT_ALL -> catalog.seriesByModified; CAT_FAV -> catalog.favSeries(fs); else -> catalog.seriesGroupsByCat[r].orEmpty() }, tri, filtre, { it.title }, { it.rating },
                        { g -> g.variants.any { io.lucarne.tv.data.Grouping.weight(it.name, catalog.seriesCategoryName[it.categoryId]) == 4 } }, { false }, { catalog.seriesAzRank[it] ?: Int.MAX_VALUE }).map(::serie)
                }
            }
            val etat = rememberLazyGridState(); LaunchedEffect(r, tri, filtre) { etat.scrollToItem(0) }
            Row(Modifier.padding(horizontal = marge()), verticalAlignment = Alignment.CenterVertically) {
                Texte(l?.let { "${it.size} titre" + if (it.size > 1) "s" else "" } ?: " ", Modifier.weight(1f), taille = 13, couleur = Brume)
                Texte(TRIS.first { it.first == tri || it.first == "recent" && TRIS.none { x -> x.first == tri } }.second + "  ▾", Modifier.touche { feuille.spec = MenuSpec("Trier", null, TRIS.map { (k, n) -> MenuAction((if (k == tri) "✓  " else "") + n) { scope.launch { repo.prefs.setVodSort(k) } } }) }.padding(vertical = 12.dp), taille = 14, gras = FontWeight.SemiBold)
                Spacer(Modifier.width(18.dp))
                Texte((if (filtre.isEmpty()) "Filtrer" else "Filtres (${filtre.size})") + "  ▾", Modifier.touche { feuille.spec = MenuSpec("Filtrer", null, GridFilter.entries.filter { films || it != GridFilter.UNSEEN }.map { x -> MenuAction((if (x in filtre) "✓  " else "") + x.label) { filtre = if (x in filtre) filtre - x else filtre + x } }) }.padding(vertical = 12.dp), taille = 14, gras = FontWeight.SemiBold, couleur = if (filtre.isEmpty()) Craie else Paille)
            }
            if (l == null) Attente(Modifier.fillMaxSize())
            else if (l!!.isEmpty()) Vide("Rien ici", if (r == CAT_FAV) "Un appui long sur une affiche l'ajoute à ta liste." else "Aucun titre ne correspond à ces filtres.")
            else LazyVerticalGrid(GridCells.Adaptive(if (large()) 128.dp else 106.dp), state = etat, contentPadding = PaddingValues(start = marge(), end = marge(), top = 4.dp, bottom = 24.dp + basEcran()), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                items(l!!, key = { it.id }) { x -> Carte(x, Shape.POSTER, onLong = { menu(x, "") }) { ouvrir(x, false) } }
            }
        }
    }
}
internal val TRIS = listOf("recent" to "Ajout récent", "rating" to "Mieux notés", "year" to "Plus récents", "az" to "De A à Z")

@Composable
fun Recherche(repo: Repository, catalog: Repository.Catalog, a: Actions, initial: String = "") {
    var q by rememberSaveable { mutableStateOf(initial) }
    var vue by rememberSaveable { mutableIntStateOf(0) }
    val clavier = LocalFocusManager.current; val scope = rememberCoroutineScope()
    val recentes by repo.prefs.recentSearches.collectAsState(emptyList())
    val r by produceState<SearchResult?>(null, q, catalog) {
        if (q.trim().length < 2) { value = null; return@produceState }
        if (!UiMode.preview) delay(180); value = bg { catalog.search(q) }
    }
    fun retenir() { if (q.trim().length > 1) scope.launch { repo.prefs.addRecentSearch(q.trim()) } }
    val garde = remember(a) { Actions({ retenir(); a.film(it) }, { retenir(); a.serie(it) }, { retenir(); a.chaine(it) }, a.lireFilm, a.lireEpisode, a.replay, a.personne, a.reglages, a.telechargements, a.enregistrement, a.sport, a.tout, a.twitch, a.plateforme, a.qui, a.manette) }
    val ouvrir = ouvreur(repo, garde); val menu = menus(repo, catalog, a)
    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        val ctxV = androidx.compose.ui.platform.LocalContext.current; val parle = remember { !UiMode.preview && dictee().resolveActivity(ctxV.packageManager) != null }
        val ecoute = if (!parle) null else androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { x -> x.data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.takeIf { it.isNotBlank() }?.let { q = it } }
        Row(Modifier.padding(horizontal = marge(), vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) { Champ(q, { q = it }, "Chaîne, film ou série", Modifier.weight(1f), loupe = true, clavier = KeyboardOptions(imeAction = ImeAction.Search), actions = KeyboardActions(onSearch = { clavier.clearFocus(); retenir() }))
            if (parle || UiMode.preview) { Spacer(Modifier.width(10.dp)); Rond("Dicter", taille = 48.dp, onClick = { runCatching { ecoute?.launch(dictee()) } }) { Dessin(Signe.MICRO, Craie, 20.dp) } } }
        val s = r
        if (s == null) {
            if (recentes.isEmpty()) Vide("Que veux-tu voir ?", "Deux lettres suffisent. Une faute de frappe n'empêche pas de trouver.")
            else LazyColumn(contentPadding = PaddingValues(bottom = basEcran())) {
                item { TitreRangee("Récentes") }
                items(recentes, key = { it }) { t -> Row(Modifier.fillMaxWidth().padding(horizontal = marge()), verticalAlignment = Alignment.CenterVertically) {
                    Texte(t, Modifier.weight(1f).touche { q = t }.padding(vertical = 14.dp), taille = 16); Box(Modifier.size(44.dp).touche("Retirer $t") { scope.launch { repo.prefs.removeRecentSearch(t) } }, contentAlignment = Alignment.Center) { Dessin(Signe.CROIX, Brume, 12.dp) } } }
            }
            return@Column
        }
        if (s.isEmpty) { Vide("Rien trouvé", "Essaie avec moins de lettres, ou un autre mot."); return@Column }
        Selecteur(listOf("Tout", "Chaînes", "Films", "Séries"), vue, Modifier.align(Alignment.CenterHorizontally)) { vue = it }
        if (vue == 0) LazyColumn(contentPadding = PaddingValues(top = 14.dp, bottom = 24.dp + basEcran()), verticalArrangement = Arrangement.spacedBy(22.dp)) {
            if (s.live.isNotEmpty()) item { Rangee(Rail("chaines", "Chaînes · ${s.liveTotal}", Shape.WIDE, s.live.take(20).map { Item("live:${it.primary.id}", it.title, null, it.icon) }), { menu(it, "") }, { vue = 1 }) { ouvrir(it, true) } }
            if (s.vod.isNotEmpty()) item { Rangee(Rail("films", "Films · ${s.vodTotal}", Shape.POSTER, s.vod.take(20).map { film(repo, it) }), { menu(it, "") }, { vue = 2 }) { ouvrir(it, false) } }
            if (s.series.isNotEmpty()) item { Rangee(Rail("series", "Séries · ${s.seriesTotal}", Shape.POSTER, s.series.take(20).map(::serie)), { menu(it, "") }, { vue = 3 }) { ouvrir(it, false) } }
        } else {
            val l = when (vue) { 1 -> s.live.map { Item("live:${it.primary.id}", it.title, null, it.icon) }; 2 -> s.vod.map { film(repo, it) }; else -> s.series.map(::serie) }
            LazyVerticalGrid(GridCells.Adaptive(if (vue == 1) 160.dp else if (large()) 128.dp else 106.dp), contentPadding = PaddingValues(start = marge(), end = marge(), top = 14.dp, bottom = 24.dp + basEcran()), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                items(l, key = { it.id }) { x -> Carte(x, if (vue == 1) Shape.WIDE else Shape.POSTER, onLong = { menu(x, "") }) { ouvrir(x, false) } }
            }
        }
    }
}

/** Les films et les séries d'une plateforme, parmi ceux du catalogue. */
@Composable
fun Plateforme(repo: Repository, catalog: Repository.Catalog, id: String, a: Actions, retour: () -> Unit) {
    val d = io.lucarne.tv.data.Decouvrir; val nom = d.providers.firstOrNull { it.shelf == id }?.name ?: d.shelves.firstOrNull { it.id == id }?.title.orEmpty(); val ouvrir = ouvreur(repo, a); val menu = menus(repo, catalog, a)
    val l by produceState<List<Rail>?>(null, catalog, id) { value = bg { io.lucarne.tv.v2.DecouvrirData.platformRails(catalog, repo, d.shelves.firstOrNull { it.id == id }, nom) } }
    LazyColumn(Modifier.fillMaxSize().background(Nuit), contentPadding = PaddingValues(bottom = 24.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()), verticalArrangement = Arrangement.spacedBy(24.dp)) {
        item { Row(Modifier.statusBarsPadding().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) { Rond("Retour", onClick = retour) { Dessin(Signe.RETOUR, Craie, 17.dp) }; Texte(nom, Modifier.padding(start = 14.dp), taille = 28, titre = true) } }
        if (l?.isEmpty() == true) item { Vide("Rien pour l'instant", "Aucun titre de cette plateforme n'est au catalogue.") }
        items(l.orEmpty(), key = { it.id }) { r -> Rangee(r, { menu(it, r.id) }) { ouvrir(it, false) } }
    }
}
