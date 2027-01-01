package io.lucarne.tv.v2

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.toArgb
import io.lucarne.tv.ui.hhmm
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import io.lucarne.tv.data.Repository
import io.lucarne.tv.ui.HeroCache
import io.lucarne.tv.ui.LocalActionMenu
import io.lucarne.tv.ui.StartKeys
import io.lucarne.tv.ui.nowEntry
import io.lucarne.tv.ui.progress
import io.lucarne.tv.ui.prettyCat
import io.lucarne.tv.ui.seriesMenu
import io.lucarne.tv.ui.vodMenu
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Carte quittée de l'écran Films / Séries (« étagère|titre »), pour y revenir au retour d'une fiche. */
object ParcourirReturn { @Volatile var vod: String? = null; @Volatile var series: String? = null }

/**
 * Films / Séries en « Affiche » : la même mise en page que l'Accueil (image plein cadre du titre en focus, une étagère d'affiches
 * sans titre dessous), avec pour étagères : récemment ajoutés / mis à jour, favoris, puis les catégories du fournisseur, dans son ordre.
 * « Toutes les catégories » (dernière carte de la 1re étagère, ou touche Menu) ouvre la grille complète.
 */
@Composable
fun CatalogAffiche(repo: Repository, catalog: Repository.Catalog, kind: String, onOpen: (Int) -> Unit, onCategories: () -> Unit) {
    val scope = rememberCoroutineScope()
    val vod = kind == "vod"
    val favVod by repo.prefs.favVod.collectAsState(initial = emptySet())
    val favSeries by repo.prefs.favSeries.collectAsState(initial = emptySet())
    val menuHost = LocalActionMenu.current

    val masquees by repo.prefs.hiddenCats.collectAsState(initial = null)
    val baseRails by produceState(emptyList<Rail>(), catalog, kind, favVod, favSeries, masquees) {
        val hidden = masquees ?: return@produceState   // pas encore lues : une catégorie masquée apparaîtrait un instant
        fun shown(l: List<io.lucarne.tv.data.Category>) = l.filter { "$kind:${it.id}" !in hidden }
        value = withContext(Dispatchers.Default) {
            val out = ArrayList<Rail>()
            val seeCats = Item("all:cats", "Toutes les catégories", "Voir la grille complète")
            if (vod) {
                val recent = catalog.homeRecentVod.take(24).map { g -> Item("vod:${g.primary.id}", io.lucarne.tv.ui.stripYear(g.title), null, (g.icon ?: repo.knownPoster(g.primary.id)), badge = g.rating?.let { r -> io.lucarne.tv.ui.usefulRating(r) }) }
                if (recent.isNotEmpty()) out += Rail("recent", "Nouveautés", Shape.POSTER, recent + seeCats)
                val favs = catalog.favVod(favVod).take(40).map { g -> Item("vod:${g.primary.id}", io.lucarne.tv.ui.stripYear(g.title), null, (g.icon ?: repo.knownPoster(g.primary.id))) }
                if (favs.isNotEmpty()) out += Rail("favs", "Ma liste", Shape.POSTER, favs)
                catalog.vodRated.map { g -> Item("vod:${g.primary.id}", io.lucarne.tv.ui.stripYear(g.title), null, g.icon, badge = g.rating?.let { r -> io.lucarne.tv.ui.usefulRating(r) }) }.let { if (it.isNotEmpty()) out += Rail("rated", "Les mieux notés", Shape.POSTER, it) }
                for (c in shown(catalog.vodColumn)) {
                    val items = catalog.vodGroupsByCat[c.id].orEmpty().take(20).map { g -> Item("vod:${g.primary.id}", io.lucarne.tv.ui.stripYear(g.title), null, (g.icon ?: repo.knownPoster(g.primary.id)), badge = g.rating?.let { r -> io.lucarne.tv.ui.usefulRating(r) }) }
                    out += Rail("cat:${c.id}", prettyCat(c.name), Shape.POSTER, items)
                }
            } else {
                val recent = catalog.homeRecentSeries.take(24).map { g -> Item("series:${g.primary.id}", io.lucarne.tv.ui.stripYear(g.title), null, g.cover, badge = g.rating?.let { r -> io.lucarne.tv.ui.usefulRating(r) }) }
                if (recent.isNotEmpty()) out += Rail("recent", "Nouveautés", Shape.POSTER, recent + seeCats)
                val favs = catalog.favSeries(favSeries).take(40).map { g -> Item("series:${g.primary.id}", io.lucarne.tv.ui.stripYear(g.title), null, g.cover) }
                if (favs.isNotEmpty()) out += Rail("favs", "Ma liste", Shape.POSTER, favs)
                catalog.seriesRated.map { g -> Item("series:${g.primary.id}", io.lucarne.tv.ui.stripYear(g.title), null, g.cover, badge = g.rating?.let { r -> io.lucarne.tv.ui.usefulRating(r) }) }.let { if (it.isNotEmpty()) out += Rail("rated", "Les mieux notées", Shape.POSTER, it) }
                for (c in shown(catalog.seriesColumn)) {
                    val items = catalog.seriesGroupsByCat[c.id].orEmpty().take(20).map { g -> Item("series:${g.primary.id}", io.lucarne.tv.ui.stripYear(g.title), null, g.cover, badge = g.rating?.let { r -> io.lucarne.tv.ui.usefulRating(r) }) }
                    out += Rail("cat:${c.id}", prettyCat(c.name), Shape.POSTER, items)
                }
            }
            out
        }
    }

    // films sans affiche dans la liste du fournisseur : celle de leur fiche (demandée pour les cartes des premières étagères, gardée sur le disque)
    val posterFill = remember { mutableStateMapOf<String, String>() }
    if (vod) LaunchedEffect(baseRails) {
        // les premières étagères seulement, et posées par petits paquets : chaque pose redessine l'écran
        val missing = baseRails.take(4).flatMap { it.items }.filter { it.image == null && it.id.startsWith("vod:") && it.id !in posterFill }.take(60)
        for (lot in missing.chunked(12)) {
            val found = HashMap<String, String>()
            for (it in lot) {
                val vid = it.id.substringAfter(":").toIntOrNull() ?: continue
                val u = try { repo.vodPoster(vid) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }
                if (u != null) found[it.id] = u
            }
            if (found.isNotEmpty()) posterFill.putAll(found)
        }
    }
    val fillSnap = posterFill.toMap()
    val rails = remember(baseRails, fillSnap) {
        if (fillSnap.isEmpty()) baseRails else baseRails.mapIndexed { i, r -> if (i >= 4) r else r.copy(items = r.items.map { x -> if (x.image == null) fillSnap[x.id]?.let { u -> x.copy(image = u) } ?: x else x }) }
    }

    fun id(item: Item) = item.id.split(":").getOrNull(1)?.toIntOrNull() ?: -1
    val actions = remember(repo, catalog, menuHost, kind) {   // favoris lus à l'appel : les basculer ne recompose pas toutes les cartes
        AccueilActions(
            open = { item -> if (item.id.startsWith("all:")) onCategories() else onOpen(id(item)) },
            play = { item -> if (item.id.startsWith("all:")) onCategories() else onOpen(id(item)) },
            fav = { item -> scope.launch { if (vod) repo.prefs.toggleFavVod(id(item)) else repo.prefs.toggleFavSeries(id(item)) } },
            enrich = { item ->
                val d = try { HeroCache.load(repo, catalog, kind, id(item)) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }
                if (d == null) item else item.copy(overview = d.plot ?: item.overview, backdrop = d.backdrop ?: item.backdrop, logo = d.logo, sub = d.meta.joinToString(" · ").ifBlank { item.sub })
            },
            leave = { if (vod) ParcourirReturn.vod = it else ParcourirReturn.series = it },
            isFav = { item -> val i = id(item); if (vod) catalog.vodGroupById[i]?.variants?.any { it.id in favVod } == true else catalog.seriesGroupById[i]?.variants?.any { it.id in favSeries } == true },
            menu = { item, _, back ->
                val i = id(item)
                val spec = if (vod) catalog.vodGroupById[i]?.let { g -> val fav = g.variants.any { it.id in favVod }
                    vodMenu(g, fav, back, onOpen, onPlay = { onOpen(i) }, toggleFav = { scope.launch { if (fav) g.variants.filter { it.id in favVod }.forEach { repo.prefs.toggleFavVod(it.id) } else repo.prefs.toggleFavVod(g.primary.id) } }) }
                else catalog.seriesGroupById[i]?.let { g -> val fav = g.variants.any { it.id in favSeries }
                    seriesMenu(g, fav, back, onOpen, toggleFav = { scope.launch { if (fav) g.variants.filter { it.id in favSeries }.forEach { repo.prefs.toggleFavSeries(it.id) } else repo.prefs.toggleFavSeries(g.primary.id) } }) }
                spec?.let(menuHost)
            },
        )
    }
    var tick by remember { mutableIntStateOf(0) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, ev -> if (ev == Lifecycle.Event.ON_RESUME) tick++ }
        owner.lifecycle.addObserver(obs); onDispose { owner.lifecycle.removeObserver(obs) }
    }
    AccueilAffiche(rails, actions, Modifier, restoreKeyOf = { if (vod) ParcourirReturn.vod else ParcourirReturn.series }, restoreTick = tick, userMoved = { StartKeys.touched })
}

/** Carte quittée de Favoris, pour y revenir au retour d'une fiche. */
object FavorisReturn { @Volatile var key: String? = null }

/**
 * Favoris en « Affiche » : trois étagères (films, séries, chaînes) sous l'image plein cadre du titre en focus.
 * Chaînes : OK lance le direct ; films et séries : OK ouvre la fiche ; OK maintenu : options (retirer des favoris…).
 */
@Composable
fun FavorisAffiche(repo: Repository, catalog: Repository.Catalog, onPlayLive: (Int, String) -> Unit, onOpenVod: (Int) -> Unit, onOpenSeries: (Int) -> Unit) {
    val scope = rememberCoroutineScope()
    val favVodN by repo.prefs.favVod.collectAsState(initial = null)
    val favSeriesN by repo.prefs.favSeries.collectAsState(initial = null)
    val favLiveN by repo.prefs.favLive.collectAsState(initial = null)
    // favoris pas encore lus : aucune étagère (sinon des « + Ajouter » provisoires faussent le retour de focus d'une fiche)
    val loaded = favVodN != null && favSeriesN != null && favLiveN != null
    val favVod = favVodN ?: emptySet(); val favSeries = favSeriesN ?: emptySet(); val favLive = favLiveN ?: emptySet()
    val menuHost = LocalActionMenu.current
    var ready by remember { mutableStateOf(false) }
    val rails by produceState(emptyList<Rail>(), catalog, favVod, favSeries, favLive, loaded) {
        if (!loaded) return@produceState
        value = withContext(Dispatchers.Default) {
            val out = ArrayList<Rail>()
            val f = catalog.favVod(favVod).map { g -> Item("vod:${g.primary.id}", io.lucarne.tv.ui.stripYear(g.title), null, (g.icon ?: repo.knownPoster(g.primary.id)), badge = g.rating?.let { r -> io.lucarne.tv.ui.usefulRating(r) }) }
            fun add(kind: String, what: String) = listOf(Item("add:$kind", "Rien pour le moment", "+ Ajouter", null, overview = "Appui long sur $what, puis « ${if (kind == "live") "Ajouter aux favoris" else "Ajouter à ma liste"} »."))
            out += Rail("vod", "Films de ma liste", Shape.POSTER, f.ifEmpty { add("vod", "un film (onglet Films)") })
            val s = catalog.favSeries(favSeries).map { g -> Item("series:${g.primary.id}", io.lucarne.tv.ui.stripYear(g.title), null, g.cover, badge = g.rating?.let { r -> io.lucarne.tv.ui.usefulRating(r) }) }
            out += Rail("series", "Séries de ma liste", Shape.POSTER, s.ifEmpty { add("series", "une série (onglet Séries)") })
            val c = catalog.favLive(favLive).map { g -> Item("live:${g.variants.first { it.id in favLive }.id}", g.title, null, g.icon) }
            out += Rail("live", "Chaînes favorites", Shape.WIDE, c.ifEmpty { add("live", "une chaîne (onglet Direct)") }, play = c.isNotEmpty())
            out
        }
        ready = true
    }
    fun id(item: Item) = item.id.split(":").getOrNull(1)?.toIntOrNull() ?: -1
    fun hint(item: Item, back: androidx.compose.ui.focus.FocusRequester?) = menuHost(io.lucarne.tv.ui.MenuSpec(if (item.id == "add:live") "Ajouter aux favoris" else "Ajouter à ma liste", item.overview, listOf(io.lucarne.tv.ui.MenuAction("Compris") {}), back))
    val actions = remember(repo, catalog, menuHost, favVod, favSeries, favLive) {
        AccueilActions(
            open = { item -> when (item.id.substringBefore(":")) { "vod" -> onOpenVod(id(item)); "series" -> onOpenSeries(id(item)); "live" -> onPlayLive(id(item), io.lucarne.tv.ui.CAT_FAV)} },
            play = { item -> when (item.id.substringBefore(":")) { "vod" -> onOpenVod(id(item)); "series" -> onOpenSeries(id(item)); "live" -> onPlayLive(id(item), io.lucarne.tv.ui.CAT_FAV)} },
            fav = { item -> scope.launch { when (item.id.substringBefore(":")) { "vod" -> repo.prefs.toggleFavVod(id(item)); "series" -> repo.prefs.toggleFavSeries(id(item)); "live" -> catalog.liveGroupById[id(item)]?.variants?.filter { it.id in favLive }?.forEach { repo.prefs.toggleFavLive(it.id) } } } },
            enrich = { item ->
                val kind = when (item.id.substringBefore(":")) { "vod" -> "vod"; "series" -> "series"; else -> null }
                val d = kind?.let { try { HeroCache.load(repo, catalog, it, id(item)) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null } }
                if (d == null) item else item.copy(overview = d.plot ?: item.overview, backdrop = d.backdrop ?: item.backdrop, logo = d.logo, sub = d.meta.joinToString(" · ").ifBlank { item.sub })
            },
            withBack = { item, back -> when (item.id.substringBefore(":")) { "vod" -> onOpenVod(id(item)); "series" -> onOpenSeries(id(item)); "live" -> onPlayLive(id(item), io.lucarne.tv.ui.CAT_FAV); "add" -> hint(item, back) } },
            leave = { FavorisReturn.key = it },
            isFav = { !it.id.startsWith("add:") },
            menu = { item, _, back ->
                val i = id(item)
                val spec = when (item.id.substringBefore(":")) {
                    "vod" -> catalog.vodGroupById[i]?.let { g -> vodMenu(g, true, back, onOpenVod, onPlay = { onOpenVod(i) }, toggleFav = { scope.launch { g.variants.filter { it.id in favVod }.forEach { repo.prefs.toggleFavVod(it.id) } } }) }
                    "series" -> catalog.seriesGroupById[i]?.let { g -> seriesMenu(g, true, back, onOpenSeries, toggleFav = { scope.launch { g.variants.filter { it.id in favSeries }.forEach { repo.prefs.toggleFavSeries(it.id) } } }) }
                    "add" -> null
                    else -> io.lucarne.tv.ui.MenuSpec(item.title, null, listOf(
                        io.lucarne.tv.ui.MenuAction("Regarder") { onPlayLive(i, io.lucarne.tv.ui.CAT_FAV) },
                        io.lucarne.tv.ui.MenuAction("Retirer des favoris") { scope.launch { catalog.liveGroupById[i]?.variants?.filter { it.id in favLive }?.forEach { repo.prefs.toggleFavLive(it.id) } } }), back)
                }
                spec?.let(menuHost)
            },
        )
    }
    var tick by remember { mutableIntStateOf(0) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, ev -> if (ev == Lifecycle.Event.ON_RESUME) tick++ }
        owner.lifecycle.addObserver(obs); onDispose { owner.lifecycle.removeObserver(obs) }
    }
    androidx.compose.foundation.layout.Box(Modifier.androidx_fill()) {
        AccueilAffiche(rails, actions, Modifier, restoreKeyOf = { FavorisReturn.key }, restoreTick = tick, userMoved = { StartKeys.touched })
    }
}
private fun Modifier.androidx_fill(): Modifier = this.then(Modifier.fillMaxSize())

/** Dernière chaîne quittée de Direct (clé « étagère|titre »). */
object DirectReturn { @Volatile var key: String? = null }

/**
 * Direct en « Affiche » : sous l'image, une étagère de chaînes (logos larges) ; la vedette affiche le programme EN COURS de la
 * chaîne en focus (horaire, résumé, barre d'avancement). OK lance la chaîne ; OK maintenu : options. La dernière carte de la
 * première étagère ouvre le Guide TV (la grille des programmes), comme la touche Menu.
 */
@Composable
fun DirectAffiche(repo: Repository, catalog: Repository.Catalog, favs: Set<Int>, onPlay: (io.lucarne.tv.data.LiveGroup) -> Unit,
                  onMenu: (io.lucarne.tv.data.LiveGroup, androidx.compose.ui.focus.FocusRequester) -> Unit, onGuide: (() -> Unit)?, forceFocus: Boolean = false) {
    val recent by repo.prefs.recentLive.collectAsState(initial = emptyList())
    val masquees by repo.prefs.hiddenCats.collectAsState(initial = null)
    val rails by produceState(emptyList<Rail>(), catalog, favs, recent, masquees to (onGuide == null)) {
        val hidden = masquees ?: return@produceState
        value = withContext(Dispatchers.Default) {
            fun item(g: io.lucarne.tv.data.LiveGroup) = Item("live:${g.primary.id}", g.title, null, g.icon)
            val guide = if (onGuide == null) emptyList() else listOf(Item("all:guide", "Guide TV", "La grille des programmes"))
            val out = ArrayList<Rail>()
            val fav = catalog.favLive(favs).take(40).map(::item)
            val seen = recent.mapNotNull { catalog.liveGroupById[it] }.distinctBy { it.key }.take(30).map(::item)
            if (fav.isNotEmpty()) out += Rail("fav", "Favoris", Shape.WIDE, fav + guide, play = true)
            if (seen.isNotEmpty()) out += Rail("seen", "Regardées récemment", Shape.WIDE, if (fav.isEmpty()) seen + guide else seen, play = true)
            catalog.liveFrench.takeIf { it.isNotEmpty() }?.let { out += Rail("frtv", "Chaînes françaises", Shape.WIDE, it.take(40).map(::item), play = true) }
            catalog.sportGroups.takeIf { it.isNotEmpty() }?.let { out += Rail("sport", "Sport", Shape.WIDE, it.take(30).map(::item), play = true) }
            // puis les catégories du fournisseur, dans son ordre
            for (c in catalog.liveColumn.filter { "live:${it.id}" !in hidden })
                out += Rail("cat:${c.id}", prettyCat(c.name), Shape.WIDE, catalog.liveGroupsByCat[c.id].orEmpty().take(40).map(::item), play = true)
            if (out.isEmpty()) out += Rail("all", "Chaînes", Shape.WIDE, catalog.liveGroups.take(40).map(::item) + guide, play = true)
            else if (out.none { r -> r.items.any { it.id == "all:guide" } }) out[0] = out[0].copy(items = out[0].items + guide)
            out
        }
    }
    fun grp(item: Item) = item.id.split(":").getOrNull(1)?.toIntOrNull()?.let { catalog.liveGroupById[it] }
    val actions = remember(repo, catalog, favs) {
        AccueilActions(
            open = { item -> if (item.id == "all:guide") onGuide?.invoke() else grp(item)?.let(onPlay) },
            play = { item -> if (item.id == "all:guide") onGuide?.invoke() else grp(item)?.let(onPlay) },
            enrich = { item ->
                val g = grp(item)
                val now = g?.let { try { repo.epg(it.epgVariant.id).nowEntry() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null } }
                if (now == null) item.copy(sub = if (g != null) "EN DIRECT" else item.sub)
                else item.copy(sub = "EN DIRECT · ${io.lucarne.tv.ui.hhmm(now.start)} – ${io.lucarne.tv.ui.hhmm(now.stop)} · ${now.title}",
                    overview = now.description.ifBlank { null }, progress = now.progress())
            },
            leave = { DirectReturn.key = it },
            isFav = { item -> grp(item)?.let { g -> g.variants.any { it.id in favs } } ?: false },
            menu = { item, _, back -> grp(item)?.let { onMenu(it, back) } },
        )
    }
    var tick by remember { mutableIntStateOf(0) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, ev -> if (ev == Lifecycle.Event.ON_RESUME) tick++ }
        owner.lifecycle.addObserver(obs); onDispose { owner.lifecycle.removeObserver(obs) }
    }
    AccueilAffiche(rails, actions, Modifier, restoreKeyOf = { DirectReturn.key }, restoreTick = tick, userMoved = { StartKeys.touched && !forceFocus })
}


/** Dernier match quitté de l'écran Sport (clé « étagère|titre »). */
object SportReturn { @Volatile var key: String? = null }

/**
 * Sport en « Affiche » : une étagère par jour (aujourd'hui, demain…), des cartes de match (couleur de la compétition, écussons, score
 * ou heure) ; l'image du haut donne le match en focus : compétition, chaîne, état. OK : regarder (ou choisir la chaîne) ; OK maintenu :
 * depuis le début, rappel, et filtre par sport (Tous, Football, Rugby…).
 */
@Composable
fun SportAffiche(cards: List<io.lucarne.tv.data.SportBoard.Card>, nowSec: Long, filterLabel: String?, empty: String, onResetFilter: (() -> Unit)?,
                 onWatch: (io.lucarne.tv.data.SportBoard.Card, androidx.compose.ui.focus.FocusRequester) -> Unit,
                 onMenu: (io.lucarne.tv.data.SportBoard.Card, androidx.compose.ui.focus.FocusRequester) -> Unit) {
    val minute = nowSec / 60
    var ready by remember { mutableStateOf(false) }
    val built by produceState<Pair<List<Rail>, Map<String, io.lucarne.tv.data.SportBoard.Card>>>(emptyList<Rail>() to emptyMap(), cards, minute, filterLabel) {
        value = withContext(Dispatchers.Default) { sportRails(cards, nowSec, filterLabel).also { ready = true } }
    }
    val (rails, byId) = built
    val actions = remember(byId, onResetFilter != null) {
        AccueilActions(
            leave = { SportReturn.key = it },
            menu = { item, _, back -> byId[item.id]?.let { onMenu(it, back) } },
            withBack = { item, back -> if (item.id == "flt:all") onResetFilter?.invoke() else byId[item.id]?.let { onWatch(it, back) } },
        )
    }
    var tick by remember { mutableIntStateOf(0) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, ev -> if (ev == Lifecycle.Event.ON_RESUME) tick++ }
        owner.lifecycle.addObserver(obs); onDispose { owner.lifecycle.removeObserver(obs) }
    }
    // filtre changé (menu) : la carte quittée a disparu, le focus et l'image du haut reviennent sur la 1re carte
    var lastFilter by remember { mutableStateOf(filterLabel) }
    LaunchedEffect(filterLabel, rails) {
        if (filterLabel != lastFilter && ready && rails.isNotEmpty()) {
            lastFilter = filterLabel
            SportReturn.key = rails.first().id + "|" + rails.first().items.first().id; tick++
        }
    }
    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
        AccueilAffiche(rails, actions, Modifier, restoreKeyOf = { SportReturn.key }, restoreTick = tick, userMoved = { StartKeys.touched })
        if (ready && rails.isEmpty()) androidx.compose.foundation.text.BasicText(empty, Modifier.align(androidx.compose.ui.Alignment.Center).padding(start = io.lucarne.tv.ui.RailW, end = 48.dp),
            style = androidx.compose.ui.text.TextStyle(color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.8f), fontSize = 20.sp, fontFamily = io.lucarne.tv.ui.Outfit))
    }
}

/** Rangées de l'écran Sport (une par jour) et table id → match ; pur, sans état (testable). */
internal fun sportRails(cards: List<io.lucarne.tv.data.SportBoard.Card>, nowSec: Long, filterLabel: String?): Pair<List<Rail>, Map<String, io.lucarne.tv.data.SportBoard.Card>> {
    val order = compareBy<io.lucarne.tv.data.SportBoard.Card>({ it.start }, { io.lucarne.tv.data.SportBoard.compRank(it.comp) }, { it.key })
    val byDay = cards.filter { it.liveAt(nowSec) || it.stop >= nowSec - 3 * 3600 }.groupBy { io.lucarne.tv.ui.dayIndex(it, nowSec) }
        .filterKeys { it in 0 until 21 }.toSortedMap()
    val map = HashMap<String, io.lucarne.tv.data.SportBoard.Card>()
    val rails = byDay.map { (d, l) ->
        Rail("d$d", io.lucarne.tv.ui.dayName(d, nowSec) + (filterLabel?.let { " · $it" } ?: ""), Shape.MATCH, l.sortedWith(order).take(40).map { c ->
            val live = c.liveAt(nowSec); val done = c.ev.finished
            val id = "m:" + c.key; map[id] = c
            val showScore = (live || done) && c.ev.scoreHome != null && c.ev.scoreAway != null
            Item(id, if (c.home != null && c.away != null) "${c.home} – ${c.away}" else c.title,
                sub = listOfNotNull(c.comp, if (live || done) null else hhmm(c.start), c.sure?.title ?: c.bcLabel.ifBlank { null }).joinToString(" · "),
                caption = listOfNotNull(if (live) "En cours" else if (done) "Terminé" else hhmm(c.start), c.sure?.title ?: c.bcLabel.ifBlank { null }).joinToString(" · "),
                at = c.start, span = when (c.kind) { io.lucarne.tv.data.Sport.Kind.FOOT -> 90; io.lucarne.tv.data.Sport.Kind.RUGBY -> 80; else -> null },
                comp = c.comp, chan = if (c.canWatch) (c.sure?.title ?: io.lucarne.tv.ui.channelLine(c)) else null,
                badge = if (live) (c.ev.liveLabel() ?: "En direct") else if (done) "Terminé" else null,
                overview = null,
                tint = io.lucarne.tv.ui.compColor(c.comp, c.kind).toArgb(), crestA = c.homeCrest, crestB = c.awayCrest, nameA = c.home, nameB = c.away,
                score = if (showScore) "${c.ev.scoreHome} – ${c.ev.scoreAway}" else hhmm(c.start), live = live)
        }, play = true)
    }
    val out = if (rails.isEmpty() && filterLabel != null) listOf(Rail("flt", "Aucun match pour ce sport", Shape.WIDE, listOf(Item("flt:all", "Tous les sports", sub = "Retirer le filtre")))) else rails
    return out to map
}
