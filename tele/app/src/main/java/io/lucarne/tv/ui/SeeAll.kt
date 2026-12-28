package io.lucarne.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import io.lucarne.tv.data.HomeRows
import io.lucarne.tv.data.Repository

@Composable
fun SeeAllCard(cardW: Dp, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(modifier.width(cardW)) {
        KeyCap(onClick, Modifier.width(cardW).height(cardW * 1.5f), radius = 12.dp, scale = 1.05f) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("›", fontSize = 44.sp, lineHeight = 44.sp, fontWeight = FontWeight.Bold, color = Color.White)
                Spacer(Modifier.height(6.dp))
                Text("Tout voir", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
            }
        }
    }
}

/** Ce que montre « Tout voir » pour une rangée : (kind, id du groupe) ; titre de la page. */
private fun seeAllTitle(code: String) = HomeRows.byCode(code)?.label ?: "Tout voir"

/**
 * Page « Tout voir » : la rangée entière de l'accueil en grille (7 affiches de front), titre en haut. Retour : l'accueil.
 * Films récemment ajoutés (jusqu'à 300), Séries mises à jour (300), Tendances cette semaine (toutes celles du catalogue).
 */
@Composable
fun SeeAllScreen(repo: Repository, code: String, onOpenVod: (Int) -> Unit, onOpenSeries: (Int) -> Unit) {
    val catalog = repo.catalog ?: run { CenterMessage("Ouverture du catalogue…"); return }
    val favVod by repo.prefs.favVod.collectAsState(initial = emptySet())
    val favSeries by repo.prefs.favSeries.collectAsState(initial = emptySet())
    var items by remember(code) { mutableStateOf<List<Pair<String, Int>>?>(null) }
    LoadEffect(code) {
        items = when (code) {
            "F" -> catalog.homeRecentVod.take(300).map { "vod" to it.primary.id }
            "S" -> catalog.seriesByModified.take(300).map { "series" to it.primary.id }
            else -> {
                val refs = runCatching { repo.tmdb?.trending() }.getOrNull().orEmpty()
                bg {
                    refs.mapNotNull { r ->
                        if (r.type == "movie") catalog.vodGroupByTmdb[r.id]?.let { "vod" to it.primary.id }
                        else catalog.seriesGroupByTmdb[r.id]?.let { "series" to it.primary.id }
                    }.distinct()
                }
            }
        }.filter { (k, id) -> if (k == "vod") catalog.vodGroupById[id] != null else catalog.seriesGroupById[id] != null }   // case vide = focus perdu
    }
    var opened by rememberSaveable { mutableStateOf("") }
    val reqs = remember { HashMap<Int, FocusRequester>() }
    fun req(i: Int) = reqs.getOrPut(i) { FocusRequester() }
    val grid = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
    LaunchedEffect(items) {
        val l = items ?: return@LaunchedEffect
        if (l.isEmpty()) return@LaunchedEffect
        val target = l.indexOfFirst { (k, id) -> k + id == opened }.coerceAtLeast(0)
        pause(60)
        if (target > 0 && grid.layoutInfo.visibleItemsInfo.none { it.index == target }) grid.scrollToItem(target)
        repeat(20) { if (runCatching { req(target).requestFocus() }.isSuccess) return@LaunchedEffect; withFrameNanos { } }
    }
    Column(Modifier.fillMaxSize().background(LucarneColors.Bg).padding(top = SafeV)) {
        Row(Modifier.padding(start = SafeH, end = SafeH, bottom = 6.dp), verticalAlignment = Alignment.Bottom) {
            Text(seeAllTitle(code), fontSize = 28.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Spacer(Modifier.width(14.dp))
            items?.let { Text(if (it.size > 1) "${it.size} titres" else "${it.size} titre", fontSize = LucarneType.BodyLarge, color = LucarneColors.Muted, modifier = Modifier.padding(bottom = 4.dp)) }
        }
        val l = items
        when {
            l == null -> SkeletonLines(3)
            l.isEmpty() -> CenterMessage("Rien à montrer pour le moment")
            else -> LazyVerticalGrid(GridCells.Fixed(7), Modifier.fillMaxSize(), state = grid,
                contentPadding = PaddingValues(start = SafeH, end = SafeH, top = 10.dp, bottom = SafeV),
                horizontalArrangement = Arrangement.spacedBy(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                itemsIndexed(l, key = { _, p -> p.first + p.second }) { i, (kind, id) ->
                    val m = Modifier.focusRequester(req(i))
                    if (kind == "vod") catalog.vodGroupById[id]?.let { g ->
                        PosterCard(stripYear(g.title), vodPosterOf(repo, g), m, badge = g.rating?.let(::usefulRating),
                            favorite = g.variants.any { it.id in favVod }, sub = yearOf(g.title), oneLine = true) { opened = kind + id; onOpenVod(g.primary.id) }
                    } else catalog.seriesGroupById[id]?.let { g ->
                        PosterCard(g.title, g.cover, m, badge = g.rating?.let(::usefulRating),
                            favorite = g.variants.any { it.id in favSeries }, sub = g.primary.releaseDate?.take(4), oneLine = true) { opened = kind + id; onOpenSeries(g.primary.id) }
                    }
                }
            }
        }
    }
}
