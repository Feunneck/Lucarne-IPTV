package io.lucarne.tv.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.lucarne.tv.data.Episode
import io.lucarne.tv.data.FinDeTitre
import io.lucarne.tv.data.NewEpisodes
import io.lucarne.tv.data.Prefs
import io.lucarne.tv.data.Repository
import io.lucarne.tv.data.SeriesInfo
import io.lucarne.tv.data.Tmdb
import io.lucarne.tv.data.VodInfo
import io.lucarne.tv.ui.*
import io.lucarne.tv.v2.Item
import io.lucarne.tv.v2.Rail
import io.lucarne.tv.v2.Shape
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Haut d'une fiche : la grande image qui se fond, le titre et les infos. Ouvert, l'affiche se pose à droite. */
@Composable
private fun Entete(fond: String?, affiche: String?, titre: String, infos: List<String>, retour: () -> Unit) {
    val vaste = large()
    Box(Modifier.fillMaxWidth().height(if (vaste) 400.dp else 430.dp)) {
        Affiche(fond ?: affiche, titre, Modifier.fillMaxSize(), 0.dp, nom = false)
        Box(Modifier.fillMaxSize().background(voile(0f to 0.25f, 0.4f to 0.05f, 0.72f to 0.72f, 1f to 1f)))
        if (vaste) Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Nuit.copy(alpha = 0.7f), 0.6f to Color.Transparent)))
        if (vaste) Affiche(affiche, titre, Modifier.align(Alignment.BottomEnd).padding(end = marge()).width(180.dp).aspectRatio(2f / 3f), 16.dp)
        Column(Modifier.align(Alignment.BottomStart).padding(horizontal = marge()).padding(end = if (vaste) 200.dp else 0.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Texte(titre, taille = 34, titre = true, lignes = 3)
            Texte(infos.joinToString("  ·  "), taille = 14, gras = FontWeight.SemiBold, couleur = Craie.copy(alpha = 0.85f), lignes = 2)
        }
        Rond("Retour", Modifier.statusBarsPadding().padding(start = 12.dp, top = 6.dp), fond = Nuit.copy(alpha = 0.6f), onClick = retour) { Dessin(Signe.RETOUR, Craie, 17.dp) }
    }
}

@Composable
private fun Resume(t: String?) {
    if (t.isNullOrBlank()) return
    var tout by rememberSaveable { mutableStateOf(false) }
    Texte(t, Modifier.padding(horizontal = marge()).widthIn(max = 720.dp).touche { tout = !tout }, taille = 16, gras = FontWeight.Normal, couleur = Craie.copy(alpha = 0.88f), lignes = if (tout) 40 else 4)
}

@Composable
private fun Equipe(l: List<Tmdb.Person>, a: Actions) {
    if (l.isEmpty()) return
    Column { TitreRangee("Distribution"); Spacer(Modifier.height(8.dp))
        LazyRow(contentPadding = PaddingValues(horizontal = marge()), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            items(l.take(15)) { p -> Column(Modifier.width(86.dp).touche(p.name) { if (p.id > 0) a.personne(p.id) }, horizontalAlignment = Alignment.CenterHorizontally) {
                Affiche(p.photo, p.name, Modifier.size(78.dp), 39.dp, nom = false); Texte(p.name, Modifier.padding(top = 6.dp), taille = 12, gras = FontWeight.SemiBold, lignes = 2, centre = true); p.role?.let { Texte(it, taille = 11, couleur = Brume, centre = true) } } }
        } }
}

/** « Tu aimeras aussi » avec TMDB, sinon le même rayon : la même règle que sur l'iPhone et la télé. */
@Composable
private fun proches(repo: Repository, catalog: Repository.Catalog, films: Boolean, tmdb: Int, cle: String, cats: Set<String>): Rail? = produceState<Rail?>(null, tmdb, cle) {
    val ids = if (tmdb > 0) runCatching { repo.tmdb?.recommendations(if (films) "movie" else "tv", tmdb) }.getOrNull().orEmpty() else emptyList()
    val caches = runCatching { repo.prefs.hiddenCats.first() }.getOrDefault(emptySet())
    value = bg {
        val l = if (films) ids.mapNotNull { catalog.vodGroupByTmdb[it] }.filter { it.key != cle }.distinctBy { it.key }.map { film(repo, it) } else ids.mapNotNull { catalog.seriesGroupByTmdb[it] }.filter { it.key != cle }.distinctBy { it.key }.map(::serie)
        val c = cats.firstOrNull { "${if (films) "vod" else "series"}:$it" !in caches }
        if (l.size >= 4) Rail("proches", "Tu aimeras aussi", Shape.POSTER, l.take(18))
        else (if (films) catalog.vodGroupsByCat[c].orEmpty().filter { it.key != cle }.take(18).map { film(repo, it) } else catalog.seriesGroupsByCat[c].orEmpty().filter { it.key != cle }.take(18).map(::serie)).let { if (it.isEmpty()) null else Rail("proches", "Dans le même rayon", Shape.POSTER, it) }
    }
}.value

@Composable
fun FicheFilm(repo: Repository, catalog: Repository.Catalog, id: Int, a: Actions, retour: () -> Unit) {
    val g = catalog.vodGroupById[id]
    if (g == null) { Column { Rond("Retour", Modifier.statusBarsPadding().padding(12.dp), onClick = retour) { Dessin(Signe.RETOUR, Craie, 17.dp) }; Vide("Film introuvable", "Le fournisseur l'a peut-être retiré.") }; return }
    var info by remember(id) { mutableStateOf<VodInfo?>(null) }; var t by remember(id) { mutableStateOf<Tmdb.Info?>(null) }; var saga by remember(id) { mutableStateOf<Rail?>(null) }
    val favs by repo.prefs.favVod.collectAsState(emptySet()); val cont by repo.prefs.continueWatching.collectAsState(emptyList()); val langue by repo.prefs.audioLang.collectAsState("fr")
    val scope = rememberCoroutineScope(); val feuille = LocalFeuille.current; val ctx = androidx.compose.ui.platform.LocalContext.current
    val dl = remember { if (io.lucarne.tv.ui.UiMode.preview) null else Telechargements.de(ctx) }; val file by (dl?.liste ?: remember { kotlinx.coroutines.flow.MutableStateFlow(emptyList<Telecharge>()) }).collectAsState(); val compte = repo.prefs.compteNow.collectAsState().value.orEmpty(); val droit = demandeNotifications()
    var garde by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(g.key) { garde = runCatching { repo.prefs.quality("vod", g.key) }.getOrNull() }
    val options = remember(g) { vodOptions(catalog, g.variants) }
    val choisi = garde?.let { q -> options.firstOrNull { it.named(q) } } ?: options.first { o -> o.id == g.variants[io.lucarne.tv.data.Grouping.preferredIndex(g.variants, { it.name }, { catalog.vodCategoryName[it.categoryId] }, langue)].id }
    val tid = g.variants.firstOrNull { it.tmdb > 0 }?.tmdb ?: 0
    LaunchedEffect(id) {
        if (tid > 0) launch { t = runCatching { repo.tmdb?.details("movie", tid) }.getOrNull(); t?.collection?.let { c -> val l = runCatching { repo.tmdb?.collection(c) }.getOrNull().orEmpty().mapNotNull { catalog.vodGroupByTmdb[it.id] }.distinctBy { it.key }.filter { it.key != g.key }; if (l.isNotEmpty()) saga = Rail("saga", t?.collectionName ?: "La saga", Shape.POSTER, l.map { film(repo, it) }) } }
        for (v in g.variants) { info = runCatching { repo.vodInfo(v.id) }.getOrNull(); if (!info?.plot.isNullOrBlank()) break }
    }
    val reprise = cont.firstOrNull { e -> !e.next && g.variants.any { e.key == "vod:${it.id}" } && e.positionMs > FinDeTitre.COUP_D_OEIL }
    val dedans = g.variants.filter { it.id in favs }
    val pres = proches(repo, catalog, true, tid, g.key, g.categoryIds); val ouvrir = ouvreur(repo, a); val menu = menus(repo, catalog, a)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + if (Lectures.enPetit) 80.dp else 0.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        item { Entete(t?.backdrop ?: info?.backdrop, g.icon ?: info?.poster, stripYear(g.title), listOfNotNull(g.rating?.let(::ratingChip), yearOf(g.title) ?: t?.year, prettyDuration(info?.duration) ?: t?.runtimeMin?.let { "${it / 60} h ${"%02d".format(it % 60)}" }, t?.genres?.take(2)?.joinToString(", ")?.ifBlank { null } ?: mainGenre(info?.genre), t?.age), retour) }
        item {
            Column(Modifier.padding(horizontal = marge()).widthIn(max = 720.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Bouton(if (reprise != null) "Reprendre à ${msToClock(reprise.positionMs)}" else "Lecture", Modifier.widthIn(max = 480.dp).fillMaxWidth(), true, Signe.LECTURE) { a.lireFilm(reprise?.key?.substringAfter(":")?.toIntOrNull() ?: choisi.id) }
                if (reprise != null) Barre(reprise.progress, Modifier.fillMaxWidth())
                Row(Modifier.widthIn(max = 480.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Bouton("Ma liste", Modifier.weight(1f), icone = if (dedans.isEmpty()) Signe.PLUS else Signe.COCHE) { scope.launch { if (dedans.isEmpty()) repo.prefs.toggleFavVod(g.primary.id) else dedans.forEach { repo.prefs.toggleFavVod(it.id) } } }
                    val v = catalog.vodById[choisi.id]
                    if (v != null && (dl != null || io.lucarne.tv.ui.UiMode.preview)) { val t = file.firstOrNull { it.compte == compte && g.variants.any { x -> it.id == "vod:${x.id}" } }; Box(Modifier.height(50.dp).background(Color.White.copy(alpha = 0.14f), androidx.compose.foundation.shape.RoundedCornerShape(15.dp)), contentAlignment = Alignment.Center) { BoutonTelecharger(t, stripYear(g.title)) { droit(); dl?.ajouter(telecharge(compte, catalog, v)) } } }
                    if (reprise != null) Bouton("Depuis le début", Modifier.weight(1f)) { val v = reprise.key.substringAfter(":").toInt(); scope.launch { repo.prefs.removeContinue(reprise.key); a.lireFilm(v) } }
                    (info?.trailer ?: g.trailer)?.let { b -> if (reprise == null) Bouton("Bande-annonce", Modifier.weight(1f)) { Trailer.open(ctx, b) } }
                }
                BoutonManette(repo, "vod/${choisi.id}", Modifier.widthIn(max = 480.dp).fillMaxWidth())
            }
        }
        item { Resume(t?.overview ?: info?.plot) }
        if (options.size > 1) item { Column { Texte("Version", Modifier.padding(horizontal = marge()), taille = 14, gras = FontWeight.SemiBold, couleur = Brume)
            LazyRow(contentPadding = PaddingValues(horizontal = marge()), horizontalArrangement = Arrangement.spacedBy(8.dp)) { items(options) { o -> Pastille(o.label, o.id == choisi.id) { garde = o.label; scope.launch { repo.prefs.setQuality("vod", g.key, o.label) } } } } } }
        item { Equipe(t?.cast.orEmpty(), a) }
        saga?.let { s -> item { Rangee(s, { menu(it, "") }) { ouvrir(it, false) } } }
        pres?.let { p -> item { Rangee(p, { menu(it, "") }) { ouvrir(it, false) } } }
    }
}

@Composable
fun FicheSerie(repo: Repository, catalog: Repository.Catalog, id: Int, a: Actions, retour: () -> Unit) {
    val g = catalog.seriesGroupById[id]
    if (g == null) { Column { Rond("Retour", Modifier.statusBarsPadding().padding(12.dp), onClick = retour) { Dessin(Signe.RETOUR, Craie, 17.dp) }; Vide("Série introuvable", "Le fournisseur l'a peut-être retirée.") }; return }
    var vid by rememberSaveable(id) { mutableIntStateOf(g.variants.firstOrNull { it.id == id }?.id ?: g.primary.id) }
    var info by remember(vid) { mutableStateOf<SeriesInfo?>(null) }; var rate by remember(vid) { mutableStateOf(false) }; var t by remember(id) { mutableStateOf<Tmdb.Info?>(null) }
    var saison by rememberSaveable(vid) { mutableIntStateOf(-1) }; var stills by remember { mutableStateOf<Map<Int, Tmdb.Episode>>(emptyMap()) }
    val favs by repo.prefs.favSeries.collectAsState(emptySet()); val cont by repo.prefs.continueWatching.collectAsState(emptyList()); val vus by repo.prefs.watched.collectAsState(emptySet())
    val scope = rememberCoroutineScope(); val feuille = LocalFeuille.current; val ctx = androidx.compose.ui.platform.LocalContext.current
    val dl = remember { if (io.lucarne.tv.ui.UiMode.preview) null else Telechargements.de(ctx) }; val file by (dl?.liste ?: remember { kotlinx.coroutines.flow.MutableStateFlow(emptyList<Telecharge>()) }).collectAsState(); val compte = repo.prefs.compteNow.collectAsState().value.orEmpty(); val droit = demandeNotifications()
    val tid = g.variants.firstOrNull { it.tmdb > 0 }?.tmdb ?: 0; val options = remember(g) { seriesOptions(catalog, g.variants) }
    LaunchedEffect(id) { if (g.variants.size > 1 && id == g.primary.id) repo.prefs.quality("series", g.key)?.let { q -> options.firstOrNull { it.named(q) }?.let { vid = it.id } }; if (tid > 0) t = runCatching { repo.tmdb?.details("tv", tid) }.getOrNull() }
    LoadEffect(vid) { info = runCatching { repo.seriesInfo(vid) }.getOrNull(); rate = info == null }
    val saisons = remember(info) { info?.seasons?.keys?.let(::saisonsEnOrdre).orEmpty() }
    fun vu(e: Episode) = "ep:$vid:${e.id}" in vus || Prefs.sharedEpisodeKey(g.key, e.season, e.number) in vus
    val suite: Triple<Episode, String, Float?>? = info?.let { x ->
        val c = cont.filter { it.key.startsWith("ep:$vid:") }.maxByOrNull { it.updated }; val tous = x.seasons.values.flatten(); val ep = c?.let { e -> tous.firstOrNull { "ep:$vid:${it.id}" == e.key } }
        if (c != null && ep != null && !c.next && c.positionMs > FinDeTitre.COUP_D_OEIL) Triple(ep, "Reprendre S${ep.season} E${ep.number}", c.progress)
        else (ep ?: NewEpisodes.next(vid, x.seasons, vus)?.episode ?: saisons.firstOrNull()?.let { x.seasons[it]?.firstOrNull() })?.let { Triple(it, "Lecture S${it.season} E${it.number}", null) }
    }
    LaunchedEffect(info) { if (saison < 0 || saison !in saisons) saison = suite?.first?.season ?: saisons.firstOrNull() ?: -1 }
    LaunchedEffect(saison, tid) { if (tid > 0 && saison >= 0) stills = runCatching { repo.tmdb?.season(tid, saison) }.getOrNull().orEmpty().associateBy { it.number } }
    val dedans = g.variants.filter { it.id in favs }; val eps = info?.seasons?.get(saison).orEmpty()
    val pres = proches(repo, catalog, false, tid, g.key, g.categoryIds); val ouvrir = ouvreur(repo, a); val menu = menus(repo, catalog, a)
    LazyVerticalGrid(GridCells.Adaptive(330.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + if (Lectures.enPetit) 80.dp else 0.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        fun large(cle: String, c: @Composable () -> Unit) = item(cle, span = { GridItemSpan(maxLineSpan) }) { c() }
        large("tete") { Entete(t?.backdrop ?: info?.backdrop, g.cover, stripYear(g.title), listOfNotNull(g.rating?.let(::ratingChip), g.primary.releaseDate?.take(4)?.takeIf { it.length == 4 } ?: t?.year, saisons.count { it > 0 }.takeIf { it > 0 }?.let { "$it saison" + if (it > 1) "s" else "" }, t?.status, t?.genres?.firstOrNull() ?: mainGenre(info?.genre)), retour) }
        large("boutons") {
            Column(Modifier.padding(horizontal = marge()).widthIn(max = 720.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Bouton(suite?.second ?: if (rate) "Réessayer" else "Chargement…", Modifier.widthIn(max = 480.dp).fillMaxWidth(), true, if (rate) null else Signe.LECTURE, suite != null || rate) { if (suite != null) a.lireEpisode(vid, suite.first.id) else scope.launch { info = runCatching { repo.seriesInfo(vid) }.getOrNull(); rate = info == null } }
                suite?.third?.let { Barre(it, Modifier.fillMaxWidth()) }
                Bouton("Ma liste", Modifier.widthIn(max = 480.dp).fillMaxWidth(), icone = if (dedans.isEmpty()) Signe.PLUS else Signe.COCHE) { scope.launch { if (dedans.isEmpty()) repo.prefs.toggleFavSeries(g.primary.id) else dedans.forEach { repo.prefs.toggleFavSeries(it.id) } } }
                BoutonManette(repo, "series/${g.primary.id}", Modifier.widthIn(max = 480.dp).fillMaxWidth())
            }
        }
        large("resume") { Resume(t?.overview ?: info?.plot ?: g.primary.plot) }
        if (options.size > 1) large("versions") { LazyRow(contentPadding = PaddingValues(horizontal = marge()), horizontalArrangement = Arrangement.spacedBy(8.dp)) { items(options) { o -> Pastille(o.label, o.id == vid) { vid = o.id; scope.launch { repo.prefs.setQuality("series", g.key, o.label) } } } } }
        large("episodes") { Column { Row(verticalAlignment = Alignment.CenterVertically) { TitreRangee("Épisodes", Modifier.weight(1f)); val reste = eps.filter { e -> file.none { it.id == "ep:$vid:${e.id}" && it.compte == compte && !it.auto } }
            if (dl != null && reste.isNotEmpty()) Row(Modifier.heightIn(min = 44.dp).touche("Télécharger la saison") { feuille.spec = MenuSpec("Télécharger ${if (reste.size > 1) "les ${reste.size} épisodes" else "l'épisode"} de ${if (saison == 0) "ces bonus" else "la saison $saison"} ?", null, listOf(MenuAction("Télécharger") { droit(); reste.forEach { dl.ajouter(telecharge(compte, catalog, vid, it)) } })) }.padding(horizontal = marge()), verticalAlignment = Alignment.CenterVertically) { Dessin(Signe.TELECHARGER, Brume, 15.dp); Texte("Saison", Modifier.padding(start = 8.dp), taille = 14, gras = FontWeight.SemiBold, couleur = Brume) } }; if (saisons.size > 1) LazyRow(contentPadding = PaddingValues(horizontal = marge()), horizontalArrangement = Arrangement.spacedBy(8.dp)) { items(saisons) { s -> Pastille(if (s == 0) "Bonus" else "Saison $s", s == saison) { saison = s } } } } }
        if (rate) large("panne") { Vide("Épisodes injoignables", "Le serveur n'a pas répondu. Réessaie dans un instant.") }
        items(eps.distinctBy { it.id }, key = { "e${it.id}" }) { e ->
            val s = stills[e.number]; val pos = cont.firstOrNull { it.key == "ep:$vid:${e.id}" && !it.next }; val fini = vu(e)
            Column(Modifier.padding(horizontal = marge()).touche(e.title, onLong = {
                feuille.spec = MenuSpec("S${e.season} E${e.number} · ${cleanEpisodeTitle(e.title)}", null, listOf(MenuAction("Lecture") { a.lireEpisode(vid, e.id) },
                    MenuAction(if (fini) "Marquer comme non vu" else "Marquer comme vu") { scope.launch { repo.prefs.markWatchedAll(listOf("ep:$vid:${e.id}", Prefs.sharedEpisodeKey(g.key, e.season, e.number)), !fini) } },
                    MenuAction("Marquer vu jusqu'ici") { scope.launch { val l = info!!.seasons.filterKeys { it in 1 until e.season }.values.flatten() + eps.filter { it.number <= e.number }; repo.prefs.markWatchedAll(l.flatMap { listOf("ep:$vid:${it.id}", Prefs.sharedEpisodeKey(g.key, it.season, it.number)) }, true) } }))
            }) { a.lireEpisode(vid, e.id) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(124.dp, 70.dp)) { Affiche(e.image ?: s?.still ?: g.cover, e.title, Modifier.fillMaxSize(), 11.dp, nom = false)
                        Box(Modifier.align(Alignment.Center).size(32.dp).background(Color.Black.copy(alpha = 0.45f), CircleShape), contentAlignment = Alignment.Center) { Dessin(if (fini) Signe.COCHE else Signe.LECTURE, Craie, 13.dp) }
                        pos?.let { Barre(it.progress, Modifier.align(Alignment.BottomCenter).padding(6.dp).fillMaxWidth(), 4.dp) } }
                    Column(Modifier.weight(1f).padding(start = 13.dp)) { Texte("${e.number}. ${s?.name ?: cleanEpisodeTitle(e.title)}", taille = 15, gras = FontWeight.SemiBold, lignes = 2, couleur = if (fini) Brume else Craie); (prettyDuration(e.duration) ?: s?.runtimeMin?.let { "$it min" })?.let { Texte(it, taille = 12, couleur = Brume) } }
                    if (dl != null || io.lucarne.tv.ui.UiMode.preview) BoutonTelecharger(file.firstOrNull { it.id == "ep:$vid:${e.id}" && it.compte == compte }, "l'épisode ${e.number}") { droit(); dl?.ajouter(telecharge(compte, catalog, vid, e)) }
                }
                (e.plot?.takeIf { it.isNotBlank() } ?: s?.overview)?.let { Texte(it, Modifier.padding(top = 7.dp), taille = 13, gras = FontWeight.Normal, couleur = Brume, lignes = 2) }
            }
        }
        large("equipe") { Equipe(t?.cast.orEmpty(), a) }
        if (pres != null) large("proches") { Rangee(pres, { menu(it, "") }) { ouvrir(it, false) } }
    }
}

@Composable
fun Personne(repo: Repository, catalog: Repository.Catalog, id: Int, a: Actions, retour: () -> Unit) {
    val p by produceState<Tmdb.PersonInfo?>(null, id) { value = runCatching { repo.tmdb?.person(id) }.getOrNull() }
    val l = remember(p, catalog) { p?.credits.orEmpty().mapNotNull { r -> if (r.type == "movie") catalog.vodGroupByTmdb[r.id]?.let { film(repo, it) } else catalog.seriesGroupByTmdb[r.id]?.let(::serie) }.distinctBy { it.id } }
    val ouvrir = ouvreur(repo, a); val menu = menus(repo, catalog, a)
    LazyVerticalGrid(GridCells.Adaptive(if (large()) 128.dp else 106.dp), Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(start = marge(), end = marge(), bottom = 32.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + if (Lectures.enPetit) 80.dp else 0.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item(span = { GridItemSpan(maxLineSpan) }) { Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth().padding(top = 6.dp)) { Rond("Retour", onClick = retour) { Dessin(Signe.RETOUR, Craie, 17.dp) } }
            Affiche(p?.photo, p?.name.orEmpty(), Modifier.size(140.dp), 70.dp, nom = false); Texte(p?.name.orEmpty(), taille = 28, titre = true, centre = true, lignes = 2); Texte(if (p == null) " " else if (l.isEmpty()) "Aucun de ses titres dans ton catalogue" else "${l.size} titre" + (if (l.size > 1) "s" else "") + " dans ton catalogue", taille = 14, couleur = Brume) } }
        items(l, key = { it.id }) { x -> Carte(x, Shape.POSTER, onLong = { menu(x, "") }) { ouvrir(x, false) } }
    }
}
