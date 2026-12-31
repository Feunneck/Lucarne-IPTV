package io.lucarne.tv.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.*
import io.lucarne.tv.data.Episode
import io.lucarne.tv.data.Repository
import io.lucarne.tv.data.SeriesInfo
import io.lucarne.tv.data.Tmdb
import io.lucarne.tv.data.VodInfo
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first


/** Personne de la distribution : photo ronde (ou initiales), nom sur 2 lignes, rôle dessous. OK : sa page. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun PersonCard(name: String, role: String?, photo: String?, modifier: Modifier = Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Column(Modifier.width(104.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Surface(onClick = onClick, modifier = modifier.size(84.dp).onFocusChanged { focused = it.isFocused },
            shape = ClickableSurfaceDefaults.shape(CircleShape),
            colors = ClickableSurfaceDefaults.colors(containerColor = LucarneColors.Card, focusedContainerColor = LucarneColors.Card),
            scale = focusScale(1.08f),
            border = ClickableSurfaceDefaults.border(focusedBorder = Border(BorderStroke(2.dp, Color.White), shape = CircleShape)),
            glow = sobreGlow(),
        ) {
            Box(Modifier.fillMaxSize().background(posterBrush(name)), contentAlignment = Alignment.Center) {
                Text(name.split(' ').filter { it.isNotBlank() }.take(2).joinToString("") { it.take(1) }, fontSize = LucarneType.Headline, fontWeight = FontWeight.Bold, color = Color.White)
                if (photo != null) Img(photo, name, Modifier.fillMaxSize(), ContentScale.Crop)
            }
        }
        Text(name, fontSize = LucarneType.Label, lineHeight = 17.sp, fontWeight = FontWeight.Medium, color = if (focused) Color.White else Color.White.copy(alpha = 0.9f),
            maxLines = 2, textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = if (focused) 12.dp else 8.dp).height(34.dp))
        Text(role ?: "", fontSize = LucarneType.Caption, lineHeight = 16.sp, color = LucarneColors.Muted, maxLines = 2, overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center, modifier = Modifier.height(32.dp))
    }
}

/** Page de rangées sous un grand bandeau : défilement minimal, la rangée au focus entière (son titre compris). */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun DetailPage(heroHeight: Dp, hero: @Composable BoxScope.() -> Unit, rows: @Composable ColumnScope.() -> Unit) {
    val density = LocalDensity.current
    val spec = remember(density) { RowsBringIntoView(with(density) { 44.dp.toPx() }, with(density) { (SafeV + 48.dp).toPx() }) } // + titre et 2e ligne sous l'affiche
    val tvSpec = androidx.compose.foundation.gestures.LocalBringIntoViewSpec.current
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides spec) {
        Column(Modifier.fillMaxSize().clipToBounds().verticalScroll(scroll)) {
            CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides tvSpec) {
                Box(Modifier.fillMaxWidth().height(heroHeight).onFocusChanged { if (it.hasFocus) scope.launch { scroll.animateScrollTo(0) } }, content = hero)
                rows()
                Spacer(Modifier.height(SafeV))
            }
        }
    }
}

// ------------------------------------------------------------------------------------------------------------------
// FICHE FILM
// ------------------------------------------------------------------------------------------------------------------
@Composable
fun VodDetailScreen(repo: Repository, id: Int, onPlay: (Int) -> Unit, onOpenVod: (Int) -> Unit = {}, onOpenPerson: (Int) -> Unit = {}) {
    val catalog = repo.catalog
    val group = catalog?.vodGroupById?.get(id)
    val vod = group?.primary ?: catalog?.vodById?.get(id)
    if (catalog == null || vod == null) { CenterMessage("Film introuvable : le fournisseur l'a peut-être retiré. Retour pour revenir."); return }
    val variants = group?.variants ?: listOf(vod)
    val favs by repo.prefs.favVod.collectAsState(initial = emptySet())
    var info by remember { mutableStateOf<VodInfo?>(null) }
    var tmdb by remember { mutableStateOf<Tmdb.Info?>(null) }
    var saga by remember { mutableStateOf<List<io.lucarne.tv.data.VodGroup>>(emptyList()) }
    var resume by remember { mutableStateOf<Pair<Int, Long>?>(null) }   // variante, position
    var picker by remember { mutableStateOf(false) }
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val isFav = variants.any { it.id in favs }
    val mainReq = remember { FocusRequester() }
    val title = stripYear((group?.title ?: vod.name))
    // version par défaut selon les langues préférées (Réglages › Lecture) ; le bouton « Version » permet d'en choisir une autre
    val audioLang by repo.prefs.audioLang.collectAsState(initial = "fr")
    // une version choisie à la main pour ce film passe avant
    var kept by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(group?.key, picker) { kept = group?.key?.let { runCatching { repo.prefs.quality("vod", it) }.getOrNull() } }
    val preferred = kept?.let { q -> vodOptions(catalog, variants).firstOrNull { it.named(q) }?.id }?.let { k -> variants.firstOrNull { it.id == k } } ?: variants[io.lucarne.tv.data.Grouping.preferredIndex(variants, { it.name }, { catalog.vodCategoryName[it.categoryId] }, audioLang)]

    LoadEffect(id) {
        val tmdbId = variants.firstOrNull { it.tmdb > 0 }?.tmdb ?: 0
        if (tmdbId > 0) launch {
            tmdb = repo.tmdb?.details("movie", tmdbId)
            // la saga : les films de la collection TMDB présents dans le catalogue, dans l'ordre de sortie
            tmdb?.collection?.let { c ->
                saga = repo.tmdb?.collection(c).orEmpty().mapNotNull { r -> catalog.vodGroupByTmdb[r.id] }.distinctBy { it.key }.takeIf { it.size > 1 }.orEmpty()
            }
        }
        for (v in variants) { info = repo.vodInfo(v.id); if (!info?.plot.isNullOrBlank() || info?.trailer != null) break }
        for (v in variants) { val p = repo.prefs.getPosition("vod:${v.id}"); if (p > io.lucarne.tv.data.FinDeTitre.COUP_D_OEIL) { resume = v.id to p; break } }
    }
    LaunchedEffect(Unit) { if (UiMode.focus == null) { pause(120); runCatching { mainReq.requestFocus() } } }

    fun launch(variantId: Int, fromStart: Boolean) {
        scope.launch { if (fromStart) repo.prefs.removeContinue("vod:$variantId"); onPlay(variantId) }
    }

    val backdrop = tmdb?.backdrop ?: info?.backdrop?.takeIf { it.startsWith("http") }
    val look = rememberBackLook(backdrop)
    val tint = look?.tint ?: LucarneColors.Bg
    Box(Modifier.fillMaxSize().background(LucarneColors.Bg)) {
        PageBackdrop(backdrop?.takeIf { look?.hide != true }, tint, scrim = look?.scrim ?: 0f, bottomFrom = 0.55f,
            poster = if (backdrop == null) group?.icon ?: vod.icon ?: info?.poster else null)
        // heure de fin si on lance maintenant (ou si on reprend), comme Apple TV : remise à jour chaque minute
        val clock by produceState(System.currentTimeMillis()) { while (true) { kotlinx.coroutines.delay(30_000); value = System.currentTimeMillis() } }
        DetailPage(heroHeight = 452.dp, hero = {
            Column(Modifier.align(Alignment.BottomStart).padding(start = SafeH, end = SafeH, bottom = 8.dp).widthIn(max = 620.dp)) {
                Text("FILM", fontSize = LucarneType.Caption, fontWeight = FontWeight.Bold, letterSpacing = 2.sp, color = LucarneColors.Muted)
                Spacer(Modifier.height(8.dp))
                TitleLogo(title, tmdb?.logo, tint, 84.dp, 400.dp, 40)
                Spacer(Modifier.height(12.dp))
                MetaLine(listOfNotNull(info?.releaseDate?.take(4)?.takeIf { it.length == 4 } ?: tmdb?.year, group?.rating?.let(::ratingChip),
                    prettyDuration(info?.duration) ?: tmdb?.runtimeMin?.let { if (it >= 60) "${it / 60} h ${"%02d".format(it % 60)}" else "$it min" },
                    (tmdb?.genres?.take(2)?.joinToString(", ")?.ifBlank { null } ?: mainGenre(info?.genre)),
                    endAt(durationMinutes(info?.duration) ?: tmdb?.runtimeMin, resume?.second, clock),
                    if (variants.size > 1) "${variants.size} versions" else null))
                Spacer(Modifier.height(12.dp))
                val plot = info?.plot?.takeIf { it.isNotBlank() } ?: tmdb?.overview
                if (info == null && tmdb == null) SkeletonLines(3, Modifier.width(560.dp))
                else if (!plot.isNullOrBlank()) Text(plot, fontSize = LucarneType.BodyLarge, lineHeight = 22.sp, color = Color.White.copy(alpha = 0.88f), maxLines = 4, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(18.dp))
                ButtonRow {
                    resume?.let { (vid, pos) ->
                        val v = variants.first { it.id == vid }
                        LucarneButton("▶  Reprendre à ${msToClock(pos)}" + if (variants.size > 1) " · ${catalog.vodLabel(v)}" else "", Modifier.focusRequester(mainReq).previewFocus("main"), primary = true) { launch(vid, false) }
                    }
                    LucarneButton(if (resume != null) "↺  Depuis le début" else "▶  Lecture", if (resume == null) Modifier.focusRequester(mainReq).previewFocus("main") else Modifier, primary = resume == null) {
                        launch(preferred.id, true)
                    }
                    if (variants.size > 1) LucarneButton("Version : " + (vodOptions(catalog, listOf(preferred)).first().label) + "  ▾") { picker = true }
                    val trailer = info?.trailer ?: group?.trailer ?: vod.trailer
                    if (trailer != null) LucarneButton("Bande-annonce") { Trailer.open(ctx, trailer) }
                    LucarneButton(if (isFav) "✓  Ma liste" else "+  Ma liste") { scope.launch { if (isFav) variants.filter { it.id in favs }.forEach { repo.prefs.toggleFavVod(it.id) } else repo.prefs.toggleFavVod(vod.id) } }
                }
                Spacer(Modifier.height(14.dp))
                val director = info?.director?.takeIf { it.isNotBlank() } ?: tmdb?.director
                director?.let { CreditLine("Réalisation", it) }
                val cast = tmdb?.cast?.take(4)?.joinToString(", ") { it.name }?.ifBlank { null } ?: info?.cast?.takeIf { it.isNotBlank() }
                cast?.let { CreditLine("Avec", it) }
            }
        }) {
            val people = tmdb?.cast.orEmpty().take(15)
            if (people.isNotEmpty()) {
                RowHeader("Distribution")
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = SafeH, vertical = 12.dp)) {
                    itemsIndexed(people, key = { _, it -> it.name + it.id }) { i, p -> PersonCard(p.name, p.role, p.photo, Modifier.previewFocus("person:$i")) { if (p.id > 0) onOpenPerson(p.id) } }
                }
            }
            if (saga.isNotEmpty()) {
                RowHeader(tmdb?.collectionName?.let { "La saga · ${it.removeSuffix(" - Saga").removeSuffix(" (Saga)")}" } ?: "La saga")
                LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp), contentPadding = PaddingValues(horizontal = SafeH, vertical = 12.dp)) {
                    itemsIndexed(saga, key = { _, g -> g.key }) { i, g ->
                        val here = g.variants.any { it.id == id } || g.key == group?.key
                        PosterCard(stripYear(g.title), vodPosterOf(repo, g), width = 128.dp, badge = if (here) "Ce film" else g.rating?.let(::ratingChip),
                            favorite = g.variants.any { it.id in favs }, sub = listOfNotNull("${i + 1}", yearOf(g.title)).joinToString(" · "),
                            modifier = Modifier.previewFocus("saga:$i")) { if (!here) onOpenVod(g.primary.id) }
                    }
                }
            }
            Suggestions(repo, "movie", variants.firstOrNull { it.tmdb > 0 }?.tmdb ?: 0, group?.key ?: "", group?.categoryIds?.toList() ?: listOf(vod.categoryId), SafeH, onOpenVod)
            if (variants.size > 1) Text("Versions disponibles : " + variants.joinToString("  ·  ") { catalog.vodLabel(it) }, fontSize = LucarneType.Caption, color = LucarneColors.Muted,
                modifier = Modifier.padding(start = SafeH, end = SafeH, top = 14.dp))
        }

        if (picker) {
            VariantPicker(title, options = vodOptions(catalog, variants),
                memory = Triple(repo.prefs, "vod", group?.key ?: "id:${vod.id}"), onPick = { picker = false; launch(it, true) }, onClose = { picker = false })
        }
    }
}

/** Les saisons dans l'ordre, les bonus (saison 0) à la fin, comme sur l'iPhone. */
internal fun saisonsEnOrdre(s: Collection<Int>): List<Int> = s.sortedBy { if (it == 0) Int.MAX_VALUE else it }

private class Voisin(val key: String, val id: Int, val title: String, val image: String?, val rating: String?, val year: String?, val film: io.lucarne.tv.data.VodGroup? = null)

/** Au bas d'une fiche : les titres proches selon TMDB s'il y en a au moins quatre dans le catalogue, sinon ceux du même rayon. */
@Composable
private fun Suggestions(repo: Repository, type: String, tmdb: Int, key: String, cats: List<String>, start: Dp, onOpen: (Int) -> Unit) {
    val catalog = repo.catalog ?: return
    val rows by produceState<Pair<String, List<Voisin>>?>(null, type, tmdb, key) {
        val ids = if (tmdb > 0) try { repo.tmdb?.recommendations(type, tmdb).orEmpty() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { emptyList() } else emptyList()
        val hidden = runCatching { repo.prefs.hiddenCats.first() }.getOrDefault(emptySet())
        value = bg {
            fun film(g: io.lucarne.tv.data.VodGroup) = Voisin(g.key, g.primary.id, stripYear(g.title), g.icon, g.rating?.let(::ratingChip), yearOf(g.title), g)
            fun serie(g: io.lucarne.tv.data.SeriesGroup) = Voisin(g.key, g.primary.id, stripYear(g.title), g.cover, g.rating?.let(::ratingChip), yearOf(g.title))
            val movie = type == "movie"
            val near = (if (movie) ids.mapNotNull { catalog.vodGroupByTmdb[it] }.map(::film) else ids.mapNotNull { catalog.seriesGroupByTmdb[it] }.map(::serie)).distinctBy { it.key }.filter { it.key != key }.take(18)
            if (near.size >= 4) "Tu aimeras aussi" to near
            else "Dans le même rayon" to cats.firstOrNull { (if (movie) "vod:$it" else "series:$it") !in hidden }.let { c ->
                if (movie) catalog.vodGroupsByCat[c].orEmpty().asSequence().filter { it.key != key }.take(18).map(::film).toList()
                else catalog.seriesGroupsByCat[c].orEmpty().asSequence().filter { it.key != key }.take(18).map(::serie).toList() }
        }
    }
    val (titre, l) = rows ?: return
    if (l.isEmpty()) return
    Text(titre, fontSize = 21.sp, fontFamily = TitleFont, color = Color.White, modifier = Modifier.padding(start = start, top = 14.dp))
    LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp), contentPadding = PaddingValues(horizontal = start, vertical = 12.dp)) {
        itemsIndexed(l, key = { _, v -> v.key }) { i, v -> PosterCard(v.title, v.film?.let { vodPosterOf(repo, it) } ?: v.image, width = 128.dp, badge = v.rating, sub = v.year, modifier = Modifier.previewFocus("proche:$i")) { onOpen(v.id) } }
    }
}

@Composable
private fun CreditLine(label: String, value: String) {
    Row(Modifier.padding(top = 2.dp)) {
        Text("$label  ", fontSize = LucarneType.Label, fontWeight = FontWeight.SemiBold, color = LucarneColors.Muted)
        Text(value, fontSize = LucarneType.Label, color = Color.White.copy(alpha = 0.88f), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// ------------------------------------------------------------------------------------------------------------------
// FICHE SÉRIE : en-tête, boutons, création ; saisons en colonne, épisodes en grandes lignes ; distribution en bas
// ------------------------------------------------------------------------------------------------------------------
@Composable
fun SeriesDetailScreen(repo: Repository, id: Int, onPlay: (Int, Int) -> Unit, onOpenPerson: (Int) -> Unit = {}, onOpenSeries: (Int) -> Unit = {}) {
    val catalog = repo.catalog
    val group = catalog?.seriesGroupById?.get(id)
    val base = group?.primary ?: catalog?.seriesById?.get(id)
    if (catalog == null || base == null) { CenterMessage("Série introuvable : le fournisseur l'a peut-être retirée. Retour pour revenir."); return }
    val variants = group?.variants ?: listOf(base)
    var variantId by rememberSaveable { mutableIntStateOf(if (variants.any { it.id == id }) id else variants.first().id) }
    val series = catalog.seriesById[variantId] ?: base
    val favs by repo.prefs.favSeries.collectAsState(initial = emptySet())
    var info by remember { mutableStateOf<SeriesInfo?>(null) }
    var tmdb by remember { mutableStateOf<Tmdb.Info?>(null) }
    var tmdbEps by remember { mutableStateOf<Map<Int, Tmdb.Episode>>(emptyMap()) }
    var season by rememberSaveable { mutableIntStateOf(-1) }
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var positions by remember { mutableStateOf<Map<Int, Long>>(emptyMap()) }
    val isFav = variants.any { it.id in favs }
    val mainReq = remember { FocusRequester() }
    var mainFocused by remember { mutableStateOf(false) }
    // focus dans la colonne des saisons ou dans les épisodes : l'en-tête se replie (titre et puces seulement)
    var below by remember { mutableStateOf(false) }
    val tmdbId = variants.firstOrNull { it.tmdb > 0 }?.tmdb ?: 0
    // version à l'ouverture (série ouverte par sa carte, pas par une version précise) : la dernière choisie à la main pour
    // cette série, sinon celle qui correspond aux langues préférées
    LaunchedEffect(group?.key) {
        if (group == null || variants.size < 2 || id != group.primary.id) return@LaunchedEffect
        val kept = repo.prefs.quality("series", group.key)?.let { l -> seriesOptions(catalog, variants).firstOrNull { it.named(l) }?.id?.let { k -> variants.firstOrNull { it.id == k } } }
        val pick = kept ?: variants[io.lucarne.tv.data.Grouping.preferredIndex(variants, { it.name }, { catalog.seriesCategoryName[it.categoryId] },
            repo.prefs.audioLang.first())]
        if (pick.id != variantId) variantId = pick.id
    }

    LoadEffect(variantId) {
        info = null
        info = repo.seriesInfo(variantId)
        if (season < 0 || info?.seasons?.containsKey(season) != true) season = info?.seasons?.keys?.let(::saisonsEnOrdre)?.firstOrNull() ?: -1
    }
    LoadEffect(tmdbId) { if (tmdbId > 0) tmdb = repo.tmdb?.details("tv", tmdbId) }
    LoadEffect(info, season) {
        val eps = info?.seasons?.get(season) ?: return@LoadEffect
        val byKey = repo.prefs.getPositions(eps.map { "ep:$variantId:${it.id}" })
        positions = eps.associate { it.id to (byKey["ep:$variantId:${it.id}"] ?: 0L) }
        tmdbEps = if (tmdbId > 0 && season >= 0) repo.tmdb?.season(tmdbId, season).orEmpty().associateBy { it.number } else emptyMap()
    }
    val watched by repo.prefs.watched.collectAsState(initial = emptySet())
    // vu dans n'importe quelle version de la série (clé commune groupe + saison + épisode)
    fun sharedKey(ep: Episode) = group?.key?.let { io.lucarne.tv.data.Prefs.sharedEpisodeKey(it, ep.season, ep.number) }
    fun seen(ep: Episode) = "ep:$variantId:${ep.id}" in watched || sharedKey(ep)?.let { it in watched } == true
    // reprise à l'échelle de la série (pas seulement de la saison affichée) : dernier épisode commencé, sinon le suivant celui du dernier vu
    val cont by repo.prefs.continueWatching.collectAsState(initial = emptyList())
    val resume: Triple<Episode, String, Boolean>? = run {
        val all = info?.seasons?.values?.flatten() ?: return@run null
        val c = cont.filter { it.key.startsWith("ep:$variantId:") }.maxByOrNull { it.updated }
        val ep = c?.let { e -> all.firstOrNull { "ep:$variantId:${it.id}" == e.key } }
        if (c != null && ep != null && !c.next && c.positionMs > io.lucarne.tv.data.FinDeTitre.COUP_D_OEIL) {
            val left = ((c.durationMs - c.positionMs) / 60_000).toInt().coerceAtLeast(1)
            Triple(ep, "Reprendre S${ep.season} E${ep.number}" + if (c.durationMs > 0) " · $left min restantes" else "", true)
        } else info?.seasons?.let { s -> io.lucarne.tv.data.NewEpisodes.next(variantId, s, watched) }?.episode
            ?.let { Triple(it, "Lire S${it.season} E${it.number} · épisode suivant", false) }
    }
    // à l'ouverture, la liste se place sur la saison de la reprise (une seule fois par version)
    var seasonPlaced by remember(variantId) { mutableStateOf(false) }
    LaunchedEffect(resume?.first?.id, info) { if (!seasonPlaced && resume != null && info?.seasons?.containsKey(resume.first.season) == true) { season = resume.first.season; seasonPlaced = true } }

    val backdrop = tmdb?.backdrop ?: info?.backdrop?.takeIf { it.startsWith("http") }
    val look = rememberBackLook(backdrop)
    val tint = look?.tint ?: LucarneColors.Bg
    val title = stripYear(group?.title ?: series.name)
    ActionMenuHost {
    val menu = LocalActionMenu.current
    Box(Modifier.fillMaxSize().background(LucarneColors.Bg)) {
        PageBackdrop(backdrop?.takeIf { look?.hide != true }, tint, scrim = look?.scrim ?: 0f, bottomFrom = if (below) 0.25f else 0.5f, left = 0.92f,
            poster = if (backdrop == null) group?.cover ?: series.cover else null, posterH = 176.dp)
        Column(Modifier.fillMaxSize().padding(top = SafeV + if (below) 0.dp else 10.dp)) {
            Column(Modifier.padding(horizontal = SafeH)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(3.dp, 14.dp).background(Color.White, RoundedCornerShape(2.dp))); Spacer(Modifier.width(8.dp))
                    Text("SÉRIE", fontSize = LucarneType.Caption, fontWeight = FontWeight.Bold, letterSpacing = 2.5.sp, color = Color.White.copy(alpha = 0.85f))
                }
                val seasonsCount = info?.seasons?.size ?: tmdb?.seasons
                val chips = listOfNotNull(series.releaseDate?.take(4)?.takeIf { it.length == 4 } ?: tmdb?.year,
                    tmdb?.genres?.firstOrNull() ?: mainGenre(info?.genre),
                    seasonsCount?.takeIf { it > 0 }?.let { "$it saison" + if (it > 1) "s" else "" }, group?.rating?.let(::ratingChip))
                if (!below) {
                    Spacer(Modifier.height(6.dp))
                    TitleLogo(title, tmdb?.logo, tint, 64.dp, 620.dp, if (title.length > 24) 34 else 44)
                    Spacer(Modifier.height(10.dp)); MetaLine(chips); Spacer(Modifier.height(8.dp))
                    Text((info?.plot ?: series.plot ?: tmdb?.overview)?.takeIf { it.isNotBlank() } ?: " ", fontSize = LucarneType.Body, lineHeight = 20.sp, color = Color.White.copy(alpha = 0.88f),
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 720.dp))
                    Spacer(Modifier.height(14.dp))
                    // bouton principal : reprendre l'épisode commencé, sinon le premier pas encore vu
                    val eps = info?.seasons?.get(season).orEmpty()
                    val started = eps.firstOrNull { !seen(it) && (positions[it.id] ?: 0L) > io.lucarne.tv.data.FinDeTitre.COUP_D_OEIL }
                    val next = resume?.first ?: started ?: eps.firstOrNull { !seen(it) } ?: eps.firstOrNull()
                    ButtonRow {
                        if (next != null) {
                            val p = positions[next.id] ?: 0L
                            LaunchedEffect(Unit) { if (!mainFocused && UiMode.focus == null) { mainFocused = true; pause(30); runCatching { mainReq.requestFocus() } } }
                            LucarneButton("▶  " + (resume?.takeIf { it.first.id == next.id }?.second ?: if (p > io.lucarne.tv.data.FinDeTitre.COUP_D_OEIL) "Reprendre S${next.season} E${next.number}" else "Lire S${next.season} E${next.number}"),
                                Modifier.focusRequester(mainReq).previewFocus("main"), primary = true) { onPlay(variantId, next.id) }
                        }
                        if (info?.trailer != null) LucarneButton("Bande-annonce") { Trailer.open(ctx, info!!.trailer!!) }
                        LucarneButton(if (isFav) "✓  Ma liste" else "+  Ma liste") { scope.launch { if (isFav) variants.filter { it.id in favs }.forEach { repo.prefs.toggleFavSeries(it.id) } else repo.prefs.toggleFavSeries(base.id) } }
                    }
                    tmdb?.director?.let { Spacer(Modifier.height(10.dp)); CreditLine("Création", it) }
                } else {
                    Text(title, fontSize = 26.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp, bottom = 4.dp))
                    MetaLine(chips, 14)
                }
                if (variants.size > 1) {
                    Spacer(Modifier.height(10.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        // choix retenu pour cette série (s'applique à la prochaine ouverture et aux épisodes suivants)
                        items(seriesOptions(catalog, variants), key = { it.id }) { v -> Pill(v.label, null, v.id == variantId) {
                            variantId = v.id; group?.key?.let { k -> scope.launch { repo.prefs.setQuality("series", k, v.label) } } } }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            val seasons = info?.seasons?.keys?.let(::saisonsEnOrdre).orEmpty()
            val seasonsState = androidx.compose.foundation.lazy.rememberLazyListState()
            LaunchedEffect(seasonPlaced, seasons.size) { if (seasonPlaced) seasons.indexOf(season).takeIf { it > 0 }?.let { seasonsState.scrollToItem((it - 1).coerceAtLeast(0)) } }
            Row(Modifier.weight(1f).padding(horizontal = SafeH).onFocusChanged { below = it.hasFocus }) {
                // colonne des saisons : coupée au-dessus de la marge du bas (le reste défile)
                LazyColumn(Modifier.width(160.dp).fillMaxHeight(), state = seasonsState, verticalArrangement = Arrangement.spacedBy(4.dp), contentPadding = PaddingValues(bottom = SafeV)) {
                    itemsIndexed(seasons) { si, s ->
                        val list = info!!.seasons[s].orEmpty()
                        val n = list.count { seen(it) }
                        // appui long : toute la saison vue (ou non vue si elle l'est déjà), comme Plex — en une écriture
                        val allSeen = list.isNotEmpty() && n == list.size
                        val seasonReq = remember { FocusRequester() }   // le focus revient sur la saison à la fermeture du menu
                        val seasonMenu = {
                            menu(MenuSpec(if (s == 0) "Bonus" else "Saison $s", "${list.size} épisode${if (list.size > 1) "s" else ""}", listOf(
                                MenuAction(if (allSeen) "Marquer toute la saison comme non vue" else "Marquer toute la saison comme vue") {
                                    scope.launch { repo.prefs.markWatchedAll(list.flatMap { ep -> listOfNotNull("ep:$variantId:${ep.id}", sharedKey(ep)) }, !allSeen) }
                                }), back = seasonReq))
                        }
                        SeasonItem(if (s == 0) "Bonus" else "Saison $s", "${list.size} épisode${if (list.size > 1) "s" else ""}" + if (n > 0) " · $n vu${if (n > 1) "s" else ""}" else "", s == season, Modifier.focusRequester(seasonReq).previewFocus("season:$si"), onLongClick = seasonMenu) { season = s }
                    }
                }
                Spacer(Modifier.width(18.dp))
                if (info == null) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { repeat(3) { Box(Modifier.fillMaxWidth().height(112.dp).background(Color.White.copy(alpha = 0.06f), RoundedCornerShape(14.dp))) } }
                } else if (seasons.isEmpty()) CenterMessage("Aucun épisode dans cette version : essaie une autre version de la série.")
                else LazyColumn(Modifier.weight(1f).fadeBottom(tint), verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(top = 4.dp, bottom = SafeV, start = 4.dp, end = 4.dp)) {
                    itemsIndexed(info!!.seasons[season].orEmpty(), key = { _, it -> it.id }) { ei, ep ->
                        val me = remember { FocusRequester() }
                        val isSeen = seen(ep)
                        val t = tmdbEps[ep.number]
                        EpisodeCard(ep, t, positions[ep.id] ?: 0L, isSeen, Modifier.focusRequester(me).previewFocus("ep:$ei"), fallbackImage = backdrop ?: group?.cover ?: series.cover,
                            onLongClick = {
                                menu(MenuSpec("S${ep.season} E${ep.number} · ${cleanEpisodeTitle(ep.title)}", null, listOf(
                                    MenuAction("Lecture") { onPlay(variantId, ep.id) },
                                    MenuAction(if (isSeen) "Marquer comme non vu" else "Marquer comme vu") { scope.launch { repo.prefs.markWatched("ep:$variantId:${ep.id}", !isSeen); sharedKey(ep)?.let { repo.prefs.markWatched(it, !isSeen) } } },
                                    // rattrapage en une écriture : tout ce qui précède (saisons d'avant + cet épisode) devient « vu »
                                    MenuAction("Marquer vu jusqu'ici") {
                                        val upTo = info!!.seasons.filterKeys { it < ep.season }.values.flatten() + info!!.seasons[ep.season].orEmpty().filter { it.number <= ep.number }
                                        val keys = upTo.map { e -> "ep:$variantId:${e.id}" }.toSet()
                                        scope.launch {
                                            repo.prefs.markWatchedAll(upTo.flatMap { e -> listOfNotNull("ep:$variantId:${e.id}", sharedKey(e)) }, true)
                                            // une reprise en cours sur un épisode désormais « vu » ne doit plus proposer « Reprendre »
                                            cont.firstOrNull { it.key in keys }?.let { repo.prefs.removeContinue(it.key) }
                                        }
                                    },
                                ), back = me))
                            }) { onPlay(variantId, ep.id) }
                    }
                    val people = tmdb?.cast.orEmpty().take(15)
                    if (people.isNotEmpty()) item {
                        Text("Distribution", fontSize = 21.sp, fontFamily = TitleFont, color = Color.White, modifier = Modifier.padding(top = 10.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 12.dp, horizontal = 4.dp)) {
                            items(people, key = { it.name + it.id }) { p -> PersonCard(p.name, p.role, p.photo) { if (p.id > 0) onOpenPerson(p.id) } }
                        }
                    }
                    item(key = "suggestions") { Column { Suggestions(repo, "tv", tmdbId, group?.key ?: "", group?.categoryIds?.toList() ?: listOf(base.categoryId), 4.dp, onOpenSeries) } }
                }
            }
        }
    }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun SeasonItem(name: String, sub: String, selected: Boolean, modifier: Modifier = Modifier, onLongClick: (() -> Unit)? = null, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Surface(onClick = onClick, onLongClick = onLongClick, modifier = modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused },
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
        colors = ClickableSurfaceDefaults.colors(containerColor = if (selected) Color.White.copy(alpha = 0.12f) else Color.Transparent,
            focusedContainerColor = Color.White, contentColor = Color.White, focusedContentColor = LucarneColors.Bg),
        scale = focusScale(1.03f),
    ) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(3.dp, if (selected || focused) 30.dp else 18.dp).background(if (selected && !focused) Color.White else Color.Transparent, RoundedCornerShape(2.dp)))
            Spacer(Modifier.width(10.dp))
            Column {
                Text(name, fontSize = 17.sp, fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.Normal,
                    color = if (focused) LucarneColors.Bg else Color.White.copy(alpha = if (selected) 1f else 0.72f))
                if (selected || focused) Text(sub, fontSize = LucarneType.Caption, color = if (focused) LucarneColors.Bg.copy(alpha = 0.65f) else LucarneColors.Muted)
            }
        }
    }
}

/** Épisode en grande ligne : image 16:9 (✓ si vu, barre si commencé), titre, note, durée, date de diffusion, résumé. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun EpisodeCard(ep: Episode, t: Tmdb.Episode?, pos: Long, seen: Boolean, modifier: Modifier, fallbackImage: String?, onLongClick: () -> Unit, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Surface(onClick = onClick, onLongClick = onLongClick, modifier = modifier.fillMaxWidth().height(112.dp),
        shape = ClickableSurfaceDefaults.shape(shape),
        // style streaming : verre translucide, plus clair au focus avec un liseré blanc
        colors = ClickableSurfaceDefaults.colors(containerColor = Color.White.copy(alpha = 0.06f), focusedContainerColor = Color.White.copy(alpha = 0.20f),
            contentColor = Color.White, focusedContentColor = Color.White),
        scale = focusScale(1f),
        border = ClickableSurfaceDefaults.border(border = Border(BorderStroke(1.dp, Color.White.copy(alpha = 0.06f)), shape = shape),
            focusedBorder = Border(BorderStroke(2.dp, Color.White.copy(alpha = 0.92f)), shape = shape)),
    ) {
        Row(Modifier.fillMaxSize().padding(8.dp)) {
            Box(Modifier.fillMaxHeight().aspectRatio(16f / 9f).clip(RoundedCornerShape(9.dp)).background(posterBrush(ep.title))) {
                Img(ep.image ?: t?.still ?: fallbackImage, null, Modifier.fillMaxSize(), ContentScale.Crop)
                if (seen) Text("✓ vu", fontSize = LucarneType.Caption, fontWeight = FontWeight.Bold, color = LucarneColors.Bg,
                    modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).background(Color.White, RoundedCornerShape(5.dp)).padding(horizontal = 5.dp))
                val dur = ep.duration?.split(":")?.mapNotNull { it.toIntOrNull() }?.let { if (it.size == 3) (it[0] * 3600 + it[1] * 60 + it[2]) * 1000L else 0L } ?: 0L
                if (pos > io.lucarne.tv.data.FinDeTitre.COUP_D_OEIL && !seen) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(8.dp)) {
                    ProgressBar(if (dur > 0) (pos.toFloat() / dur).coerceIn(0.03f, 1f) else 0.5f, Modifier.fillMaxWidth(), Color.White, 3.dp) }
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f).padding(top = 2.dp, end = 6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val name = cleanEpisodeTitle(ep.title).let { if (it.startsWith("Épisode") || it.isBlank()) t?.name ?: it else it }
                    Text("${ep.number}. $name", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    t?.vote?.takeIf { it >= 2.0 }?.let { Spacer(Modifier.width(10.dp)); Badge("★ " + fmtRating(it.toString())) }
                    (prettyDuration(ep.duration) ?: t?.runtimeMin?.let { "$it min" })?.let { Spacer(Modifier.width(8.dp)); MetaChip(it) }
                }
                val date = t?.airDate?.let { runCatching { java.time.LocalDate.parse(it).format(java.time.format.DateTimeFormatter.ofPattern("d MMMM yyyy", java.util.Locale.FRANCE)) }.getOrNull() }
                val extra = listOfNotNull(date, if (pos > io.lucarne.tv.data.FinDeTitre.COUP_D_OEIL && !seen) "reprendre à ${msToClock(pos)}" else null).joinToString("  ·  ")
                if (extra.isNotBlank()) Text(extra, fontSize = LucarneType.Caption, color = LucarneColors.Muted, modifier = Modifier.padding(top = 3.dp))
                Text((ep.plot?.takeIf { it.isNotBlank() } ?: t?.overview) ?: "", fontSize = LucarneType.Caption, lineHeight = 17.sp, color = Color.White.copy(alpha = 0.78f),
                    maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}

// ------------------------------------------------------------------------------------------------------------------
// PAGE ACTEUR : photo, nom, films et séries présents dans le catalogue (rien pour ce qui n'est pas disponible)
// ------------------------------------------------------------------------------------------------------------------
@Composable
fun PersonScreen(repo: Repository, personId: Int, onOpenVod: (Int) -> Unit, onOpenSeries: (Int) -> Unit) {
    val catalog = repo.catalog ?: run { CenterMessage("Catalogue non chargé"); return }
    var person by remember { mutableStateOf<Tmdb.PersonInfo?>(null) }
    var loaded by remember { mutableStateOf(false) }
    LoadEffect(personId) { person = repo.tmdb?.person(personId); loaded = true }
    val favVod by repo.prefs.favVod.collectAsState(initial = emptySet())
    val favSeries by repo.prefs.favSeries.collectAsState(initial = emptySet())
    val films = remember(person) { person?.credits.orEmpty().filter { it.type == "movie" }.mapNotNull { r -> catalog.vodGroupByTmdb[r.id]?.let { it to r } }.distinctBy { it.first.key } }
    val shows = remember(person) { person?.credits.orEmpty().filter { it.type == "tv" }.mapNotNull { r -> catalog.seriesGroupByTmdb[r.id]?.let { it to r } }.distinctBy { it.first.key } }
    val first = remember { FocusRequester() }
    LaunchedEffect(films.size + shows.size) { if (films.isNotEmpty() || shows.isNotEmpty()) { pause(80); runCatching { first.requestFocus() } } }
    Box(Modifier.fillMaxSize().background(LucarneColors.Bg)) {
        DetailPage(heroHeight = 250.dp, hero = {
            Row(Modifier.align(Alignment.BottomStart).padding(start = SafeH, end = SafeH, bottom = 6.dp), verticalAlignment = Alignment.Bottom) {
                Box(Modifier.size(150.dp, 200.dp).clip(RoundedCornerShape(14.dp)).background(posterBrush(person?.name ?: "?"))) {
                    person?.photo?.let { Img(it, person?.name, Modifier.fillMaxSize(), ContentScale.Crop) }
                }
                Spacer(Modifier.width(24.dp))
                Column(Modifier.padding(bottom = 6.dp)) {
                    Text(when (person?.known) { "Acting" -> "ACTEUR · ACTRICE"; "Directing" -> "RÉALISATION"; "Writing" -> "SCÉNARIO"; else -> "PERSONNE" },
                        fontSize = LucarneType.Caption, fontWeight = FontWeight.Bold, letterSpacing = 2.sp, color = LucarneColors.Muted, maxLines = 1, softWrap = false)
                    Text(person?.name ?: if (loaded) "Introuvable" else " ", fontSize = 40.sp, fontFamily = TitleFont, fontWeight = FontWeight.Normal, color = Color.White, maxLines = 2)
                    Text(if (!loaded) " " else if (films.isEmpty() && shows.isEmpty()) "Aucun de ses films ni de ses séries n'est dans ton catalogue."
                        else listOfNotNull(films.size.takeIf { it > 0 }?.let { "$it film" + if (it > 1) "s" else "" }, shows.size.takeIf { it > 0 }?.let { "$it série" + if (it > 1) "s" else "" }).joinToString(" et ") + " dans ton catalogue",
                        fontSize = LucarneType.Body, color = Color.White.copy(alpha = 0.85f))
                }
            }
        }) {
            if (films.isNotEmpty()) {
                RowHeader("Films")
                LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp), contentPadding = PaddingValues(horizontal = SafeH, vertical = 12.dp)) {
                    itemsIndexed(films, key = { _, it -> it.first.key }) { i, (g, r) ->
                        PosterCard(stripYear(g.title), vodPosterOf(repo, g), width = 128.dp, badge = g.rating?.let(::ratingChip), favorite = g.variants.any { it.id in favVod },
                            sub = r.role?.takeIf { it.isNotBlank() } ?: yearOf(g.title), modifier = if (i == 0) Modifier.focusRequester(first) else Modifier) { onOpenVod(g.primary.id) }
                    }
                }
            }
            if (shows.isNotEmpty()) {
                RowHeader("Séries")
                LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp), contentPadding = PaddingValues(horizontal = SafeH, vertical = 12.dp)) {
                    itemsIndexed(shows, key = { _, it -> it.first.key }) { i, (g, r) ->
                        PosterCard(g.title, g.cover, width = 128.dp, badge = g.rating?.let(::ratingChip), favorite = g.variants.any { it.id in favSeries },
                            sub = r.role?.takeIf { it.isNotBlank() } ?: g.primary.releaseDate?.take(4), modifier = if (i == 0 && films.isEmpty()) Modifier.focusRequester(first) else Modifier) { onOpenSeries(g.primary.id) }
                    }
                }
            }
        }
    }
}

/** Version d'une série : « VOSTFR · FHD », « MULTI · 4K »… (repli : l'étiquette du fournisseur). */
fun seriesVersionLabel(catalog: io.lucarne.tv.data.Repository.Catalog, s: io.lucarne.tv.data.SeriesItem): String {
    val cat = catalog.seriesCategoryName[s.categoryId]
    return listOfNotNull(io.lucarne.tv.data.Grouping.language(s.name, cat), io.lucarne.tv.data.Grouping.qualityLabel(s.name, cat)).joinToString(" · ").ifBlank { catalog.seriesLabel(s) }
}

fun seriesOptions(catalog: io.lucarne.tv.data.Repository.Catalog, l: List<io.lucarne.tv.data.SeriesItem>): List<PickOption> = l.map { v ->
    val main = seriesVersionLabel(catalog, v)
    PickOption(v.id, main, catalog.seriesLabel(v).takeIf { it != main }, old = catalog.seriesCategoryName[v.categoryId] ?: v.name)
}.apart { id -> l.firstOrNull { it.id == id }?.let { catalog.seriesCategoryName[it.categoryId] } }

/** « fin à 23:41 » : maintenant + la durée (moins la position de reprise) ; rien si la durée est inconnue. */
fun endAt(minutes: Int?, resumeMs: Long?, now: Long): String? {
    val m = minutes?.takeIf { it > 0 } ?: return null
    val left = (m * 60_000L - (resumeMs ?: 0L)).takeIf { it > 60_000L } ?: return null
    return "fin à " + java.text.SimpleDateFormat("HH:mm", java.util.Locale.FRANCE).format(java.util.Date(now + left))
}
