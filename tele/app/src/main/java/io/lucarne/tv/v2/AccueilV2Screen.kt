package io.lucarne.tv.v2

import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import io.lucarne.tv.data.NewEpisodes
import io.lucarne.tv.ui.nowEntry
import io.lucarne.tv.ui.progress
import io.lucarne.tv.data.Repository
import io.lucarne.tv.ui.CAT_FAV
import io.lucarne.tv.ui.HeroCache
import io.lucarne.tv.ui.LocalActionMenu
import io.lucarne.tv.ui.MenuAction
import io.lucarne.tv.ui.MenuSpec
import io.lucarne.tv.ui.seriesMenu
import io.lucarne.tv.ui.vodMenu
import io.lucarne.tv.ui.StartKeys
import io.lucarne.tv.ui.TopInset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** Carte quittée (« rangée|titre »), pour y revenir au retour d'une fiche ou du lecteur. */
object AccueilV2Return { @Volatile var key: String? = null }

/**
 * Accueil v2 branché sur l'application : état calculé hors du fil principal (catalogue + préférences -> rangées), une
 * seule source de vérité, vedette complétée à la demande (HeroCache, pas de préchargement de masse).
 */
@Composable
fun AccueilV2Screen(
    repo: Repository, catalog: Repository.Catalog,
    onPlayLive: (Int, String) -> Unit, onOpenVod: (Int) -> Unit, onOpenSeries: (Int) -> Unit,
    onPlayVod: (Int) -> Unit, onPlayEp: (Int, Int) -> Unit,
    onSeeAll: (String) -> Unit = {},
    onOpenPlatform: (String) -> Unit = {},
    onPlayRec: (String) -> Unit = {},
    onSport: () -> Unit = {},
    sportVoulu: Boolean = true,
) {
    val recordings = (androidx.compose.ui.platform.LocalContext.current.applicationContext as? io.lucarne.tv.LucarneApp)?.recordings
    val recs by (recordings?.list ?: remember { kotlinx.coroutines.flow.MutableStateFlow(emptyList()) }).collectAsState()
    val scope = rememberCoroutineScope()
    val cont by repo.prefs.continueWatching.collectAsState(initial = emptyList())
    val favLive by repo.prefs.favLive.collectAsState(initial = emptySet())
    val watched by repo.prefs.watched.collectAsState(initial = emptySet())
    val rowsOrder by repo.prefs.homeRows.collectAsState(initial = io.lucarne.tv.data.HomeRows.DEFAULT)
    val favVodS = repo.prefs.favVod.collectAsState(initial = emptySet())
    val favSeriesS = repo.prefs.favSeries.collectAsState(initial = emptySet())
    val favLiveS = repo.prefs.favLive.collectAsState(initial = emptySet())
    val hiddenCats by repo.prefs.hiddenCats.collectAsState(initial = emptySet())
    val menuHost = LocalActionMenu.current

    LaunchedEffect(Unit) { runCatching { repo.prefs.migrateHomeRowsOnce() }; runCatching { repo.prefs.migrateLiveViewOnce() }; runCatching { repo.prefs.restoreGuideOnce() } }
    // migration des « vus » en trop (une seule fois), qui vivait dans l'ancien Accueil
    LaunchedEffect(catalog) {
        kotlinx.coroutines.delay(4000)
        withContext(Dispatchers.IO) {
            runCatching { repo.prefs.cleanSharedWatchedOnce(catalogReady = catalog.seriesGroups.isNotEmpty()) { sid -> catalog.seriesGroupById[sid]?.let { it.key to (it.variants.size == 1) } } }
                .onFailure { android.util.Log.w("Lucarne", "nettoyage des vus : ${it.javaClass.simpleName}") }
        }
    }
    // Tendances (TMDB) limitées au catalogue, 10 au plus
    var trending by remember { mutableStateOf<List<Pair<String, Int>>>(emptyList()) }
    LaunchedEffect(catalog) {
        kotlinx.coroutines.delay(800)
        val refs = runCatching { repo.tmdb?.trending() }.getOrNull().orEmpty()
        trending = withContext(Dispatchers.Default) {
            refs.mapNotNull { r -> if (r.type == "movie") catalog.vodGroupByTmdb[r.id]?.let { "vod" to it.primary.id } else catalog.seriesGroupByTmdb[r.id]?.let { "series" to it.primary.id } }.distinct().take(10)
        }
    }
    // Nouveaux épisodes : séries suivies rattrapées, hors de « Reprendre »
    var fresh by remember { mutableStateOf<List<FreshEp>>(emptyList()) }
    LaunchedEffect(watched, cont.size) {
        kotlinx.coroutines.delay(1500)
        val inCont = cont.mapNotNull { it.key.split(":").takeIf { p -> p[0] == "ep" }?.getOrNull(1)?.toIntOrNull() }.toSet()
        val out = ArrayList<FreshEp>()
        for (sid in NewEpisodes.followed(watched).filter { it !in inCont && catalog.seriesById[it] != null }.take(15)) {
            val seasons = runCatching { repo.seriesEpisodes(sid, catalog.seriesById[sid]?.lastModified ?: 0L) }.getOrNull() ?: continue
            NewEpisodes.next(sid, seasons, watched)?.let { out += FreshEp(sid, it.episode.id, "S${it.episode.season} E${it.episode.number} · " + if (it.unseen > 1) "${it.unseen} non vus" else "1 non vu", catalog.seriesById[sid]?.cover) }
        }
        fresh = out
    }

    // « À venir » : calendrier TMDB des séries suivies, 4 appels en parallèle au plus, après le premier affichage
    var upcoming by remember { mutableStateOf<List<Triple<Int, String, String>>>(emptyList()) }
    LaunchedEffect(watched.size, catalog) {
        kotlinx.coroutines.delay(2500)
        val today = java.time.LocalDate.now()
        val gate = Semaphore(4)
        val found = withContext(Dispatchers.IO) {
            NewEpisodes.followed(watched).filter { catalog.seriesById[it]?.tmdb?.let { t -> t > 0 } == true }.take(25).map { sid ->
                async { gate.withPermit { repo.tmdb?.nextToAir(catalog.seriesById[sid]!!.tmdb)?.takeIf { it.third >= today.toString() }?.let { sid to it } } }
            }.awaitAll().filterNotNull()
        }
        upcoming = found.sortedBy { it.second.third }.take(12).map { (sid, n) ->
            val d = runCatching { java.time.LocalDate.parse(n.third) }.getOrNull()
            val delta = d?.let { java.time.temporal.ChronoUnit.DAYS.between(today, it) }
            val label = when (delta) { 0L -> "aujourd'hui"; 1L -> "demain"
                else -> d?.format(java.time.format.DateTimeFormatter.ofPattern("EEE d MMM", java.util.Locale.FRENCH)) ?: n.third }
            Triple(sid, "S${n.first} E${n.second} · $label", catalog.seriesById[sid]?.cover.orEmpty())
        }
    }

    // Sport du jour : les matchs en cours et des 24 prochaines heures, relus chaque minute depuis le calendrier enregistré
    var sport by remember { mutableStateOf<List<Item>>(emptyList()) }
    val wantSport = remember(rowsOrder, sportVoulu) { sportVoulu && io.lucarne.tv.data.HomeRows.parse(rowsOrder).any { it.shown && it.row == io.lucarne.tv.data.HomeRows.Row.SPORT } }
    LaunchedEffect(repo.sportHub, wantSport, catalog) {
        val hub = repo.sportHub
        if (hub == null || !wantSport) { sport = emptyList(); return@LaunchedEffect }
        kotlinx.coroutines.delay(1200)
        var asked = false
        while (true) {
            sport = withContext(Dispatchers.IO) { runCatching { sportToday(hub.known(), System.currentTimeMillis() / 1000) }.getOrDefault(emptyList()) }
            if (!asked) { asked = true; scope.launch(Dispatchers.IO) { runCatching { hub.refresh() } } }
            kotlinx.coroutines.delay(60_000)
        }
    }
    val baseRails by produceState(emptyList<Rail>(), listOf(catalog, cont, favLive, upcoming, fresh, trending, rowsOrder, recs, favVodS.value, favSeriesS.value, sport, hiddenCats)) {
        val vods = favVodS.value; val sers = favSeriesS.value
        value = io.lucarne.tv.ui.bg { AccueilData.rails(catalog, cont, favLive, upcoming, fresh, trending, rowsOrder, recs, vods, sers, sport, hiddenCats) }
    }
    val resumeBg = remember { mutableStateMapOf<String, String>() }
    LaunchedEffect(baseRails) {
        val resume = baseRails.firstOrNull { it.id == "resume" } ?: return@LaunchedEffect
        val found = HashMap<String, String>()
        for (it in resume.items.take(10)) {
            if (it.id in resumeBg) continue
            val kind = when (it.id.substringBefore(":")) { "vod" -> "vod"; "ep" -> "series"; else -> null } ?: continue
            val id = it.id.split(":").getOrNull(1)?.toIntOrNull() ?: continue
            val d = try { HeroCache.load(repo, catalog, kind, id) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }
            d?.backdrop?.let { u -> found[it.id] = u }
        }
        if (found.isNotEmpty()) resumeBg.putAll(found)   // d'un coup : une seule mise à jour des rangées
    }
    val bgSnap = resumeBg.toMap()
    val own = remember(baseRails, bgSnap) {
        if (bgSnap.isEmpty()) baseRails
        else baseRails.map { r -> if (r.id != "resume") r else r.copy(items = r.items.map { x -> bgSnap[x.id]?.let { u -> x.copy(image = u) } ?: x }) }
    }
    // ce qui passe en ce moment sur tes chaînes : titre et avancement sous le logo
    var onAir by remember { mutableStateOf<Map<String, Pair<String, Float>>>(emptyMap()) }
    val liveIds = remember(baseRails) { baseRails.firstOrNull { it.id == "channels" }?.items?.map { it.id }.orEmpty() }
    val shown = io.lucarne.tv.ui.LocalTabActive.current
    val emptyAt = remember { HashMap<String, Long>() }   // chaîne sans programme : redemandée au bout d'un quart d'heure
    LaunchedEffect(liveIds, shown) {
        if (!shown) return@LaunchedEffect
        kotlinx.coroutines.delay(if (io.lucarne.tv.ui.Gpu.sobre) 2500 else 900)
        while (true) {
            val next = HashMap(onAir)
            for (k in liveIds) {
                if (System.currentTimeMillis() - (emptyAt[k] ?: 0L) < 15 * 60_000L) continue
                val g = k.substringAfter(':').toIntOrNull()?.let { catalog.liveGroupById[it] } ?: continue
                val now = try { repo.epg(g.epgVariant.id).nowEntry() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }
                if (now == null) { next.remove(k); emptyAt[k] = System.currentTimeMillis() } else next[k] = now.title to (kotlin.math.round((now.progress() ?: 0f) * 50) / 50f)
            }
            if (next != onAir) onAir = next   // les seize chaînes d'un coup
            kotlinx.coroutines.delay(60_000)
        }
    }
    val airSnap = onAir
    // à la suite des rangées de l'Accueil : plateformes, tendances du jour, humeurs, sagas, « Parce que tu as regardé » (ex-onglet Découvrir)
    val discover = rememberDiscoverRails(repo, catalog)
    // retour d'une carte d'une rangée « d:… » : on attend (0,7 s au plus) que cette rangée soit arrivée, sinon le focus partirait sur la 1re carte
    val wantId = remember { AccueilV2Return.key?.substringBefore('|')?.takeIf { it.startsWith("d:") } }
    var gate by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(700); gate = true }
    val withAir = remember(own, airSnap) { if (airSnap.isEmpty()) own else own.map { r -> if (r.id != "channels") r else r.copy(items = r.items.map { x -> airSnap[x.id]?.let { (t, p) -> x.copy(caption = t, progress = p) } ?: x }) } }
    val railsNow = remember(withAir, discover, gate) {
        if (wantId != null && !gate && discover.none { it.id == wantId }) emptyList()
        else withAir + discover.filter { d -> own.none { it.title.equals(d.title, true) } }
    }

    // rangées recalculées mais identiques : on garde les mêmes objets, rien n'est recomposé à l'écran
    val before = remember { arrayOfNulls<List<Rail>>(1) }
    val rails = remember(railsNow) {
        val old = before[0].orEmpty().associateBy { it.id }
        val l = railsNow.map { n -> old[n.id]?.takeIf { it == n } ?: n }
        (before[0]?.takeIf { o -> o.size == l.size && o.indices.all { o[it] === l[it] } } ?: l).also { before[0] = it }
    }

    fun parse(item: Item): Triple<String, Int, Int?> {
        val p = item.id.split(":")
        return Triple(p[0], p.getOrNull(1)?.toIntOrNull() ?: -1, p.getOrNull(2)?.toIntOrNull())
    }
    val actions = remember(repo, catalog, cont, menuHost) {
        AccueilActions(
            open = { item -> val (k, id, _) = parse(item); when (k) { "m" -> onSport(); "rec" -> onPlayRec(item.id.removePrefix("rec:")); "all" -> onSeeAll(item.id.removePrefix("all:")); "plat" -> onOpenPlatform(item.id.removePrefix("plat:")); "vod" -> onOpenVod(id); "series", "ep" -> onOpenSeries(id); "live" -> onPlayLive(id, CAT_FAV) } },
            play = { item -> val (k, id, ep) = parse(item)
                when (k) { "m" -> onSport(); "rec" -> onPlayRec(item.id.removePrefix("rec:")); "all" -> onSeeAll(item.id.removePrefix("all:")); "plat" -> onOpenPlatform(item.id.removePrefix("plat:")); "vod" -> onPlayVod(id); "ep" -> if (ep != null) onPlayEp(id, ep) else onOpenSeries(id); "series" -> onOpenSeries(id); "live" -> onPlayLive(id, CAT_FAV) } },
            fav = { item -> val (k, id, _) = parse(item)
                scope.launch { when (k) {
                    // toutes les versions du titre : retirer retire vraiment, quelle que soit celle mise en favori
                    "vod" -> { val g = catalog.vodGroupById[id]; val on = g?.variants?.filter { it.id in favVodS.value }.orEmpty(); if (on.isEmpty()) repo.prefs.toggleFavVod(g?.primary?.id ?: id) else on.forEach { repo.prefs.toggleFavVod(it.id) } }
                    "series", "ep" -> { val g = catalog.seriesGroupById[id]; val on = g?.variants?.filter { it.id in favSeriesS.value }.orEmpty(); if (on.isEmpty()) repo.prefs.toggleFavSeries(g?.primary?.id ?: id) else on.forEach { repo.prefs.toggleFavSeries(it.id) } }
                    "live" -> repo.prefs.toggleFavLive(id) } } },
            enrich = { item ->
                val (k, id, _) = parse(item)
                if (k == "live") {
                    val now = catalog.liveGroupById[id]?.let { g -> try { repo.epg(g.epgVariant.id).nowEntry() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null } }
                    return@AccueilActions if (now == null) item.copy(sub = "En direct") else item.copy(sub = "En direct · ${io.lucarne.tv.ui.hhmm(now.start)} – ${io.lucarne.tv.ui.hhmm(now.stop)} · ${now.title}", overview = now.description.ifBlank { null }, progress = now.progress())
                }
                val kind = when (k) { "vod" -> "vod"; "series", "ep" -> "series"; else -> null }
                val d = kind?.let { try { HeroCache.load(repo, catalog, it, id) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                    android.util.Log.w("Lucarne", "vedette : ${e.javaClass.simpleName}"); null } }
                if (d == null) item else item.copy(overview = d.plot ?: item.overview, backdrop = d.backdrop ?: item.backdrop, logo = d.logo,
                    sub = (listOfNotNull(item.sub?.takeIf { it == "Film" || it == "Série" }) + d.meta).joinToString(" · ").ifBlank { item.sub })
            },
            leave = { AccueilV2Return.key = it },
            isFav = { item -> val (k, id, _) = parse(item); when (k) { "vod" -> catalog.vodGroupById[id]?.variants?.any { it.id in favVodS.value } ?: (id in favVodS.value); "series", "ep" -> catalog.seriesGroupById[id]?.variants?.any { it.id in favSeriesS.value } ?: (id in favSeriesS.value); "live" -> id in favLiveS.value; else -> false } },
            menu = { item, rail, back ->
                val (k, id, ep) = parse(item)
                val play = { if (k == "vod") onPlayVod(id) else if (k == "ep" && ep != null) onPlayEp(id, ep) else if (k == "live") onPlayLive(id, CAT_FAV) else Unit }
                val spec: MenuSpec? = when {
                    k == "rec" -> item.id.removePrefix("rec:").let { rid -> MenuSpec(item.title, item.sub, listOf(MenuAction("Lire") { onPlayRec(rid) },
                        MenuAction("Supprimer cet enregistrement", recs.firstOrNull { it.id == rid }?.let { "Libère ${io.lucarne.tv.ui.fmtSize(it.bytes)}" }) { scope.launch(Dispatchers.IO) { recordings?.delete(rid) } }), back) }
                    rail == "resume" -> MenuSpec(item.title, item.sub, listOfNotNull(
                        MenuAction(if (item.badge == "Suivant") "Lancer l'épisode" else "Reprendre") { play() },
                        if (k == "vod" && item.badge != "Suivant") MenuAction("Revoir depuis le début") { scope.launch { repo.prefs.removeContinue(item.id); onPlayVod(id) } } else null,
                        MenuAction("Voir la fiche") { if (k == "vod") onOpenVod(id) else onOpenSeries(id) },
                        MenuAction("Retirer de « Reprendre »", "Ne plus proposer de reprendre ce titre") { scope.launch { repo.prefs.removeContinueAll(item.id) } },
                        if (k == "ep") MenuAction("Retirer toute la série de « Reprendre »") { scope.launch { cont.filter { it.key.startsWith("ep:$id:") }.forEach { repo.prefs.removeContinueAll(it.key) } } } else null,
                    ), back)
                    rail == "newep" -> MenuSpec(item.title, item.sub, listOf(MenuAction("Lancer ${item.sub?.substringBefore(" · ").orEmpty()}") { play() }, MenuAction("Voir la fiche") { onOpenSeries(id) }), back)
                    k == "vod" -> catalog.vodGroupById[id]?.let { g -> val fav = id in favVodS.value
                        vodMenu(g, fav, back, onOpenVod, onPlay = { onPlayVod(id) }, toggleFav = { scope.launch { if (fav) g.variants.filter { it.id in favVodS.value }.forEach { repo.prefs.toggleFavVod(it.id) } else repo.prefs.toggleFavVod(g.primary.id) } }) }
                    k == "series" -> catalog.seriesGroupById[id]?.let { g -> val fav = id in favSeriesS.value
                        seriesMenu(g, fav, back, onOpenSeries, toggleFav = { scope.launch { if (fav) g.variants.filter { it.id in favSeriesS.value }.forEach { repo.prefs.toggleFavSeries(it.id) } else repo.prefs.toggleFavSeries(g.primary.id) } }) }
                    k == "live" -> MenuSpec(item.title, null, listOf(
                        MenuAction("Regarder") { onPlayLive(id, CAT_FAV) },
                        MenuAction(if (id in favLiveS.value) "Retirer des favoris" else "Ajouter aux favoris") { scope.launch { repo.prefs.toggleFavLive(id) } }), back)
                    else -> null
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
    AccueilAffiche(rails, actions, Modifier, restoreKeyOf = { AccueilV2Return.key }, restoreTick = tick, userMoved = { StartKeys.touched })
}

/** Les matchs en cours puis ceux des 24 prochaines heures, les grandes compétitions d'abord : la rangée « Sport du jour » de l'iPhone. */
internal fun sportToday(events: List<io.lucarne.tv.data.SportEvent>, nowSec: Long): List<Item> {
    val cards = io.lucarne.tv.data.SportBoard.build(events, null, { null }, nowSec, nowSec + 86_400, nowSec + 2 * 86_400, "", null).cards
        .filter { it.liveAt(nowSec) || !it.ev.finished && it.start > nowSec && it.start < nowSec + 86_400 }
        .sortedWith(compareBy({ if (it.liveAt(nowSec)) 0 else 1 }, { io.lucarne.tv.data.SportBoard.compRank(it.comp) }, { it.start })).take(12)
    val byId = sportRails(cards, nowSec, null).first.flatMap { it.items }.associateBy { it.id }
    return cards.mapNotNull { byId["m:" + it.key] }
}
