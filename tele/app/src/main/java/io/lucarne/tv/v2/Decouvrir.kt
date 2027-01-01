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
