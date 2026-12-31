package io.lucarne.tv.v2

import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import io.lucarne.tv.data.Decouvrir
import io.lucarne.tv.data.Repository
import io.lucarne.tv.ui.HeroCache
import io.lucarne.tv.ui.LocalActionMenu
import io.lucarne.tv.ui.StartKeys
import io.lucarne.tv.ui.seriesMenu
import io.lucarne.tv.ui.stripYear
import io.lucarne.tv.ui.usefulRating
import io.lucarne.tv.ui.vodMenu
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Carte quittée de Découvrir, pour y revenir au retour d'une fiche. */
object DecouvrirReturn { @Volatile var key: String? = null }
/** Carte quittée d'une page plateforme (distincte : ne pas écraser le retour vers la tuile de la plateforme). */
object PlateformeReturn { @Volatile var key: String? = null }

/** Étagères de Découvrir : les listes de TMDB ramenées aux titres du fournisseur ; une étagère de moins de 5 titres n'est pas affichée. */
object DecouvrirData {
    private const val MIN = 5
    private const val MAX = 40
    fun item(catalog: Repository.Catalog, repo: Repository?, code: String): Item? {
        val tmdb = code.drop(1).toIntOrNull() ?: return null
        return if (code[0] == 'm') catalog.vodGroupByTmdb[tmdb]?.let { g -> Item("vod:${g.primary.id}", stripYear(g.title), null, g.icon ?: repo?.knownPoster(g.primary.id), badge = g.rating?.let(::usefulRating)) }
        else catalog.seriesGroupByTmdb[tmdb]?.let { g -> Item("series:${g.primary.id}", stripYear(g.title), null, g.cover, badge = g.rating?.let(::usefulRating)) }
    }
    private fun items(catalog: Repository.Catalog, repo: Repository?, ids: List<String>, ranked: Boolean = false, limit: Int = MAX): List<Item> =
        ids.mapNotNull { item(catalog, repo, it) }.distinctBy { it.id }.take(limit).let { l -> if (ranked) l.mapIndexed { i, x -> x.copy(rank = i + 1) } else l }
    private fun rail(catalog: Repository.Catalog, repo: Repository?, s: Decouvrir.Shelf, title: String = s.title, min: Int = MIN): Rail? {
        val l = items(catalog, repo, s.ids, s.rank, if (s.rank) 10 else MAX)
        return if (l.size >= min) Rail("d:${s.id}", title, Shape.POSTER, l) else null
    }

    /** « Films récemment ajoutés » et « Séries récemment ajoutées » : toujours en tête de Découvrir. */
    fun recentRails(catalog: Repository.Catalog, repo: Repository?): List<Rail> {
        val f = catalog.homeRecentVod.take(MAX).map { g -> Item("vod:${g.primary.id}", stripYear(g.title), null, g.icon ?: repo?.knownPoster(g.primary.id), badge = g.rating?.let(::usefulRating)) }
        val t = catalog.homeRecentSeries.take(MAX).map { g -> Item("series:${g.primary.id}", stripYear(g.title), null, g.cover, badge = g.rating?.let(::usefulRating)) }
        return listOfNotNull(f.takeIf { it.isNotEmpty() }?.let { Rail("d:recentf", "Nouveautés · films", Shape.POSTER, it) },
            t.takeIf { it.isNotEmpty() }?.let { Rail("d:recents", "Nouveautés · séries", Shape.POSTER, it) })
    }

    /** Rangée des plateformes (logos) : une tuile par plateforme dont l'étagère a au moins 5 titres au catalogue. */
    fun platformRail(catalog: Repository.Catalog, repo: Repository?, shelves: List<Decouvrir.Shelf>, providers: List<Decouvrir.Provider>): Rail? {
        val by = shelves.associateBy { it.id }
        val tiles = providers.mapNotNull { p ->
            val s = by[p.shelf] ?: return@mapNotNull null
            val f = s.ids.count { it[0] == 'm' && item(catalog, repo, it) != null }; val t = s.ids.count { it[0] == 't' && item(catalog, repo, it) != null }
            if (f + t < MIN) null else Item("plat:${p.shelf}", p.name, listOfNotNull(f.takeIf { it > 0 }?.let { "$it films" }, t.takeIf { it > 0 }?.let { "$it séries" }).joinToString(" · "),
                Decouvrir.logoUrl(p.logo))
        }
        return if (tiles.size >= 2) Rail("d:plats", "Plateformes", Shape.WIDE, tiles) else null
    }

    /**
     * Étagères dans l'ordre du fichier. Rangée des plateformes
     * après la 1re étagère, « Parce que tu as regardé » après elle. Un fichier ancien (sans plateformes) garde l'entrelacement d'avant.
     */
    fun rails(catalog: Repository.Catalog, repo: Repository?, shelves: List<Decouvrir.Shelf>, providers: List<Decouvrir.Provider>, reco: Rail?): List<Rail> {
        fun title(s: Decouvrir.Shelf) = if (s.group == "saga") "Saga ${s.title}" else if (s.group == "plateforme") "Sur ${s.title}" else s.title
        val plats = platformRail(catalog, repo, shelves, providers)
        val recents = recentRails(catalog, repo)
        val out = ArrayList<Rail>()
        if (providers.isNotEmpty()) {   // fichier v2 : son ordre est l'ordre d'affichage, même si une plateforme manque
            shelves.filter { it.group != "plateforme" }.forEach { s -> rail(catalog, repo, s, title(s), if (s.group == "saga") 2 else MIN)?.let { out += it } }
            if (plats != null) out.add(minOf(1, out.size), plats)
            reco?.let { out.add(minOf(if (plats != null) 2 else 1, out.size), it) }
            return (recents + out).distinctBy { it.id }
        }
        val groups = listOf("top10", "top", "plateforme", "humeur", "saga").map { g -> shelves.filter { it.group == g }.mapNotNull { s -> rail(catalog, repo, s, title(s), if (g == "saga") 2 else MIN) } }
        var i = 0
        while (groups.any { i < it.size }) { groups.forEach { if (i < it.size) out += it[i] }; i++ }
        reco?.let { out.add(0, it) }
        return (recents + out).distinctBy { it.id }
    }

    /** Les deux étagères d'une page plateforme : films puis séries. */
    fun platformRails(catalog: Repository.Catalog, repo: Repository?, shelf: Decouvrir.Shelf?, name: String): List<Rail> {
        if (shelf == null) return emptyList()
        val f = items(catalog, repo, shelf.ids.filter { it[0] == 'm' }); val t = items(catalog, repo, shelf.ids.filter { it[0] == 't' })
        return listOfNotNull(f.takeIf { it.isNotEmpty() }?.let { Rail("pf", "Films sur $name", Shape.POSTER, it) }, t.takeIf { it.isNotEmpty() }?.let { Rail("ps", "Séries sur $name", Shape.POSTER, it) })
    }
}

/** Actions communes (Découvrir et pages plateforme) : titres ouverts, favoris, menu ; les tuiles « plat: » ouvrent la page de la plateforme. */
@Composable
private fun rememberDiscoverActions(repo: Repository, catalog: Repository.Catalog, onOpenVod: (Int) -> Unit, onOpenSeries: (Int) -> Unit, onOpenPlatform: (String) -> Unit, leave: (String?) -> Unit): AccueilActions {
    val scope = rememberCoroutineScope()
    val menuHost = LocalActionMenu.current
    val favVod by repo.prefs.favVod.collectAsState(initial = emptySet())
    val favSeries by repo.prefs.favSeries.collectAsState(initial = emptySet())
    fun id(item: Item) = item.id.split(":").getOrNull(1)?.toIntOrNull() ?: -1
    fun isVod(item: Item) = item.id.startsWith("vod:")
    fun isPlat(item: Item) = item.id.startsWith("plat:")
    // les favoris sont lus à l'appel (délégué `by`) : les basculer ne recrée pas les actions, donc ne recompose pas les cartes
    return remember(repo, catalog, menuHost) {
        AccueilActions(
            open = { item -> if (isPlat(item)) onOpenPlatform(item.id.substringAfter(":")) else if (isVod(item)) onOpenVod(id(item)) else onOpenSeries(id(item)) },
            play = { item -> if (isPlat(item)) onOpenPlatform(item.id.substringAfter(":")) else if (isVod(item)) onOpenVod(id(item)) else onOpenSeries(id(item)) },
            fav = { item -> if (!isPlat(item)) scope.launch { if (isVod(item)) repo.prefs.toggleFavVod(id(item)) else repo.prefs.toggleFavSeries(id(item)) } },
            enrich = { item ->
                if (isPlat(item)) item else {
                    val d = try { HeroCache.load(repo, catalog, if (isVod(item)) "vod" else "series", id(item)) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }
                    if (d == null) item else item.copy(overview = d.plot ?: item.overview, backdrop = d.backdrop ?: item.backdrop, logo = d.logo, sub = d.meta.joinToString(" · ").ifBlank { item.sub })
                }
            },
            leave = leave,
            isFav = { item -> if (isPlat(item)) false else { val i = id(item); if (isVod(item)) catalog.vodGroupById[i]?.variants?.any { it.id in favVod } == true else catalog.seriesGroupById[i]?.variants?.any { it.id in favSeries } == true } },
            menu = { item, _, back ->
                if (!isPlat(item)) {
                    val i = id(item)
                    val spec = if (isVod(item)) catalog.vodGroupById[i]?.let { g -> val fav = g.variants.any { it.id in favVod }
                        vodMenu(g, fav, back, onOpenVod, onPlay = { onOpenVod(i) }, toggleFav = { scope.launch { if (fav) g.variants.filter { it.id in favVod }.forEach { repo.prefs.toggleFavVod(it.id) } else repo.prefs.toggleFavVod(g.primary.id) } }) }
                    else catalog.seriesGroupById[i]?.let { g -> val fav = g.variants.any { it.id in favSeries }
                        seriesMenu(g, fav, back, onOpenSeries, toggleFav = { scope.launch { if (fav) g.variants.filter { it.id in favSeries }.forEach { repo.prefs.toggleFavSeries(it.id) } else repo.prefs.toggleFavSeries(g.primary.id) } }) }
                    spec?.let(menuHost)
                }
            },
        )
    }
}

@Composable
private fun resumeTick(): Int {
    var tick by remember { mutableIntStateOf(0) }
    val owner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, ev -> if (ev == androidx.lifecycle.Lifecycle.Event.ON_RESUME) tick++ }
        owner.lifecycle.addObserver(obs); onDispose { owner.lifecycle.removeObserver(obs) }
    }
    return tick
}

/**
 * Étagères de l'ancien onglet Découvrir, maintenant à la suite de l'Accueil : tendances,
 * plateformes, humeurs, sagas) et « Parce que tu as regardé … » (TMDB). Rien n'est affiché qui ne soit pas dans le catalogue ; vide tant que
 * rien n'est chargé. Les « récemment ajoutés » n'en font pas partie : l'Accueil a déjà les siens.
 */
@Composable
fun rememberDiscoverRails(repo: Repository, catalog: Repository.Catalog): List<Rail> {
    val ctx = LocalContext.current
    val cont by repo.prefs.continueWatching.collectAsState(initial = null)   // null = pas encore lu
    var loaded by remember { mutableStateOf(Decouvrir.shelves to Decouvrir.providers) }
    LaunchedEffect(Unit) {
        Decouvrir.readLocal(ctx.filesDir); loaded = Decouvrir.shelves to Decouvrir.providers   // la copie du disque s'affiche tout de suite
        Decouvrir.load(ctx)
        // fichier plus récent : appliqué tout de suite seulement si l'écran n'avait rien ; sinon à la prochaine ouverture (les rangées ne changent pas sous le focus)
        if (loaded.first.isEmpty()) loaded = Decouvrir.shelves to Decouvrir.providers
    }
    val seed = remember(cont?.firstOrNull()?.key, cont == null) { if (cont == null) null else cont?.firstOrNull()?.key ?: "" }   // "" : rien regardé
    val reco by produceState<Rail?>(null, catalog, seed) {
        value = null
        if (seed == null) return@produceState
        val p = seed.split(":").takeIf { seed.isNotEmpty() } ?: return@produceState
        val (type, tmdb, name) = when (p.getOrNull(0)) {
            "vod" -> p.getOrNull(1)?.toIntOrNull()?.let { catalog.vodGroupById[it] }?.let { g -> Triple("movie", g.variants.firstOrNull { it.tmdb > 0 }?.tmdb ?: 0, stripYear(g.title)) }
            "ep" -> p.getOrNull(1)?.toIntOrNull()?.let { catalog.seriesGroupById[it] }?.let { g -> Triple("tv", g.variants.firstOrNull { it.tmdb > 0 }?.tmdb ?: 0, g.title) }
            else -> null
        } ?: return@produceState
        if (tmdb > 0) {
            val ids = try { repo.tmdb?.recommendations(type, tmdb).orEmpty() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { emptyList() }
            value = withContext(Dispatchers.Default) {
                val items = ids.mapNotNull { DecouvrirData.item(catalog, repo, (if (type == "movie") "m" else "t") + it) }.distinctBy { it.id }.take(30)
                if (items.size >= 5) Rail("d:reco", "Parce que tu as regardé $name", Shape.POSTER, items) else null
            }
        }
    }
    val server by produceState<List<Rail>>(emptyList(), catalog, loaded) {
        value = io.lucarne.tv.ui.bg { DecouvrirData.rails(catalog, repo, loaded.first, loaded.second, null).filter { !it.id.startsWith("d:recent") } }
    }
    return remember(server, reco) {
        reco?.let { r -> server.toMutableList().also { l ->
            val p = l.indexOfFirst { it.id == "d:plats" }   // juste après les plateformes
            l.add(if (p >= 0) p + 1 else 0, r) } } ?: server
    }
}

/** Page d'une plateforme (OK sur son logo) : ses films puis ses séries disponibles au catalogue, même mise en page. */
@Composable
fun PlateformeScreen(repo: Repository, catalog: Repository.Catalog, shelfId: String, onOpenVod: (Int) -> Unit, onOpenSeries: (Int) -> Unit) {
    val ctx = LocalContext.current
    var loaded by remember { mutableStateOf(Decouvrir.shelves) }
    LaunchedEffect(Unit) { if (loaded.isEmpty()) { Decouvrir.readLocal(ctx.filesDir); loaded = Decouvrir.shelves } }
    val name = remember(loaded) { Decouvrir.providers.firstOrNull { it.shelf == shelfId }?.name ?: loaded.firstOrNull { it.id == shelfId }?.title ?: "" }
    val railsN by produceState<List<Rail>?>(null, catalog, loaded) { value = io.lucarne.tv.ui.bg { DecouvrirData.platformRails(catalog, repo, loaded.firstOrNull { it.id == shelfId }, name) } }
    val rails = railsN.orEmpty()
    val actions = rememberDiscoverActions(repo, catalog, onOpenVod, onOpenSeries, {}) { PlateformeReturn.key = it }
    val tick = resumeTick()
    androidx.compose.runtime.CompositionLocalProvider(io.lucarne.tv.ui.LocalRailInset provides io.lucarne.tv.ui.SafeH) {
        if (railsN != null && rails.isEmpty()) io.lucarne.tv.ui.CenterMessage("Rien de cette plateforme n'est au catalogue")
        else AccueilAffiche(rails, actions, Modifier, restoreKeyOf = { PlateformeReturn.key }, restoreTick = tick, userMoved = { false })   // page poussée : toujours demander le focus
    }
}
