package io.lucarne.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import io.lucarne.tv.data.Repository
import io.lucarne.tv.data.SeriesGroup
import io.lucarne.tv.data.SeriesInfo
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import kotlinx.coroutines.launch

/** Onglet Séries : en-tête de la série survolée, une affiche par titre, fenêtre de choix de la version au clic. */
// expressions préparées une fois
private val RX_EP_PREFIX = Regex("""^.*?\bS\d{1,2}\s*E\d{1,3}\b\s*[-–:·]*\s*""", RegexOption.IGNORE_CASE)

/**
 * Onglet Séries (même écran que Films) : colonne de gauche « Mises à jour récentes », Toutes, Favoris, puis les catégories du
 * fournisseur ; badge « NOUVEAU » sur les séries suivies dont un épisode est sorti depuis.
 */
@Composable
fun SeriesScreen(repo: Repository, catalog: Repository.Catalog, onOpen: (Int) -> Unit) {
    val view by repo.prefs.catalogViewNow.collectAsState()
    val viewScope = rememberCoroutineScope()
    val setView: (Int) -> Unit = { v -> viewScope.launch { repo.prefs.setCatalogView(v) } }
    when (view) {
        null -> return
        0 -> { Box(Modifier.fillMaxSize().menuKey { setView(1) }) { io.lucarne.tv.v2.CatalogAffiche(repo, catalog, "series", onOpen) { setView(1) } }; return }
    }
    Box(Modifier.fillMaxSize().menuKey { setView(0) }) { SeriesCategories(repo, catalog, onOpen) { setView(0) } }
}

@Composable
private fun SeriesCategories(repo: Repository, catalog: Repository.Catalog, onOpen: (Int) -> Unit, onFeatured: () -> Unit) {
    val favs by repo.prefs.favSeries.collectAsState(initial = emptySet())
    val sort by repo.prefs.vodSort.collectAsState(initial = "recent")
    var cat by rememberSaveable { mutableStateOf(CAT_ALL) }
    var filter by rememberSaveable(stateSaver = FilterSaver) { mutableStateOf(emptySet<GridFilter>()) }
    val watched by repo.prefs.watched.collectAsState(initial = emptySet())
    val scope = rememberCoroutineScope()
    val menu = LocalActionMenu.current

    fun compute(): List<SeriesGroup> {
        val base = when (cat) {
            CAT_ALL -> catalog.seriesByModified
            CAT_FAV -> catalog.favSeries(favs)
            else -> catalog.seriesGroupsByCat[cat].orEmpty()
        }
        val begun = watched.mapNotNullTo(HashSet()) { k -> if (k.startsWith("ep:")) k.split(':').getOrNull(1)?.toIntOrNull() else null }
        return gridItems(base, sort, filter, { it.title }, { it.rating }, { g -> g.variants.any { io.lucarne.tv.data.Grouping.weight(it.name, catalog.seriesCategoryName[it.categoryId]) == 4 } },
            { g -> g.variants.any { it.id in begun } }, { catalog.seriesAzRank[it] ?: Int.MAX_VALUE })
    }
    val firstKey = remember { listOf<Any?>(catalog, cat, favs, sort, filter) }
    // tri A à Z demandé avant que le classement soit prêt : il se calcule à côté, l'écran reste vivant
    val later = remember { sort == "az" && !catalog.azReady && !UiMode.preview }
    var waiting by remember { mutableStateOf(later) }
    var items by remember { mutableStateOf(if (later) emptyList() else compute()) }
    LaunchedEffect(catalog, cat, favs, sort, filter) {
        if (listOf<Any?>(catalog, cat, favs, sort, filter) == firstKey && !waiting) return@LaunchedEffect
        items = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { compute() }
        waiting = false
    }
    val favCount = remember(catalog, favs) { catalog.favSeries(favs).size }
    val title = when (cat) {
        CAT_ALL -> "Toutes les séries"; CAT_FAV -> "Ma liste"
        else -> prettyCat(catalog.seriesCategoryName[cat] ?: "")
    }
    // séries suivies avec un épisode sorti depuis le dernier vu : badge « NOUVEAU »
    val followed = remember(watched) { io.lucarne.tv.data.NewEpisodes.followed(watched).toSet() }

    val gridReq = remember { SafeFocus() }
    val gridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
    OnBackToTop { gridState.scrollToItem(0) }
    var toTop by remember { mutableIntStateOf(0) }
    LaunchedEffect(toTop) { if (toTop > 0) gridState.scrollToItem(0) }
    var reopen by rememberSaveable { mutableStateOf<String?>(null) }
    Row(Modifier.fillMaxSize()) {
        CategoryColumn(repo, "series", catalog.seriesColumn, cat, catalog.seriesCatCount, toRight = gridReq, header = { sel ->
            ListRow("Toutes les séries", modifier = if (cat == CAT_ALL) Modifier.safeFocus(sel) else Modifier, trailing = { CountText(catalog.seriesGroups.size) }, selected = cat == CAT_ALL) { cat = CAT_ALL; toTop++ }
            ListRow("$FAV_ON Ma liste", modifier = if (cat == CAT_FAV) Modifier.safeFocus(sel) else Modifier, trailing = { CountText(favCount) }, selected = cat == CAT_FAV) { cat = CAT_FAV; toTop++ }
        }) { cat = it; toTop++ }
        Spacer(Modifier.width(22.dp))
        Column(Modifier.weight(1f).fillMaxHeight()) {
        GridHeader(title, items.size, "séries", sort, onFeatured, filter, { filter = it; toTop++ }) { scope.launch { repo.prefs.setVodSort(it) }; toTop++ }
        if (items.isEmpty()) CenterMessage(if (cat == CAT_FAV) "Appui long sur une série pour l'ajouter à ta liste" else if (waiting) "Tri de A à Z…" else if (filter.isEmpty()) "Aucune série" else "Aucun titre avec ces filtres : retires-en un pour en voir plus")
        else PosterGrid(items, gridState, key = { it.key }) { index, g ->
            val me = remember { FocusRequester() }
            LaunchedEffect(g.key) { if (reopen == g.key.toString()) { pause(50); runCatching { me.requestFocus() }; reopen = null } }
            val isFirst by remember(index) { derivedStateOf { index == gridState.firstVisibleItemIndex } }
            val fav = g.variants.any { it.id in favs }
            val isNew = remember(g, followed) { g.variants.any { it.id in followed } && g.lastModified > System.currentTimeMillis() / 1000 - 14 * 86400 }
            val genre = rememberGenre(repo, catalog, "series", g.primary.id)
            val sub = remember(g, genre) { listOfNotNull(listOfNotNull(yearOf(g.title), genre).joinToString(" | ").ifBlank { null }, if (g.variants.size > 1) "${g.variants.size} versions" else null).joinToString(" · ").ifBlank { null } }
            PosterCard(stripYear(g.title), g.cover, restLines = 2, badge = g.rating?.let(::ratingChip), favorite = fav, sub = sub, corner = if (isNew) "NOUVEAU" else null,
                modifier = (if (isFirst) Modifier.safeFocus(gridReq) else Modifier).focusRequester(me).previewFocus("grid:$index"),
                onLongClick = { menu(seriesMenu(g, fav, back = me, onOpen = onOpen,
                    toggleFav = { scope.launch { if (fav) g.variants.filter { it.id in favs }.forEach { repo.prefs.toggleFavSeries(it.id) } else repo.prefs.toggleFavSeries(g.primary.id) } })) },
                onClick = { reopen = g.key.toString(); onOpen(g.primary.id) })
        }
        }
    }
}

/** « VisionQuest (MULTI) FHD - S01E02 - Épisode 2 » → « Épisode 2 » : le nom de la série et la qualité sont déjà affichés. */
fun cleanEpisodeTitle(t: String): String =
    t.replace(RX_EP_PREFIX, "").replace(RX_LANG_TAG, " ").replace(Regex("\\s{2,}"), " ").trim().ifBlank { t }

/** Étiquettes de langue du fournisseur (« |FR| », « [FR] », « (VF) ») à ne pas afficher dans un titre. */
private val RX_LANG_TAG = Regex("""[|\[(]\s*(?:FR|VF|VOSTFR|MULTI|VO)\s*[|\])]""", RegexOption.IGNORE_CASE)

/** « Romance, Téléfilm, Comédie » → « Romance » : une puce, pas une liste. */
fun mainGenre(g: String?): String? = g?.split(",", "/", "|", "&")?.map { it.trim() }?.firstOrNull { it.isNotEmpty() }

/** « 00:45:06 » → « 45 min », « 01:02:17 » → « 1 h 02 ». */
/** Durée en minutes d'une durée du fournisseur (« 01:53:20 », « 113:20 ») ; null si illisible. */
fun durationMinutes(d: String?): Int? {
    val p = d?.split(":")?.mapNotNull { it.trim().toIntOrNull() } ?: return null
    return when (p.size) { 3 -> p[0] * 60 + p[1]; 2 -> p[0]; else -> null }?.takeIf { it > 0 }
}

fun prettyDuration(d: String?): String? {
    val p = d?.split(":")?.mapNotNull { it.trim().toIntOrNull() } ?: return d
    val (h, m) = when (p.size) { 3 -> p[0] to p[1]; 2 -> 0 to p[0]; else -> return d?.takeIf { it.isNotBlank() } }
    return if (h > 0) "$h h %02d".format(m) else "$m min"
}
