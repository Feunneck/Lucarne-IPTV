package io.lucarne.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import io.lucarne.tv.data.VodGroup
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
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
import io.lucarne.tv.data.VodInfo
import kotlinx.coroutines.launch

/** Versions d'un film : « Français · FHD », « VOSTFR · 4K »… (langue et qualité lisibles), le nom du fournisseur en dessous. */
fun vodOptions(catalog: Repository.Catalog, variants: List<io.lucarne.tv.data.VodItem>) = variants.map {
    val cat = catalog.vodCategoryName[it.categoryId]
    val lang = io.lucarne.tv.data.Grouping.language(it.name, cat)
    val q = io.lucarne.tv.data.Grouping.qualityLabel(it.name, cat)
    val main = listOfNotNull(lang, q).joinToString(" · ").ifBlank { catalog.vodLabel(it) }
    PickOption(it.id, main, listOfNotNull(catalog.vodLabel(it).takeIf { l -> l != main }, it.ext.uppercase()).distinct().joinToString("  ·  "))
}

/**
 * Affiche d'un film : celle de la liste du fournisseur, sinon celle de sa fiche (demandée seulement pour les cartes
 * affichées, puis gardée sur le disque ; voir Repository.vodPoster).
 */
@Composable
fun vodPosterOf(repo: Repository, g: io.lucarne.tv.data.VodGroup): String? {
    g.icon?.let { return it }
    var p by remember(g.primary.id) { mutableStateOf(repo.knownPoster(g.primary.id)) }
    if (p == null) LaunchedEffect(g.primary.id) { kotlinx.coroutines.delay(250); p = runCatching { repo.vodPoster(g.primary.id) }.getOrNull() }
    return p
}

/**
 * Onglet Films (style gris anthracite) : catégories dans la colonne de gauche, grille d'affiches à
 * droite (note, versions, titre et année dessous), tri en pastilles au-dessus. Ordre des catégories :
 * « Films récemment ajoutés » du fournisseur en premier (ouverte par défaut), puis Tous, puis les autres catégories du
 * fournisseur. Clic : la fiche (ou la fenêtre des versions).
 */
@Composable
fun VodScreen(repo: Repository, catalog: Repository.Catalog, onOpen: (Int) -> Unit, onPlay: (Int) -> Unit) {
    val view by repo.prefs.catalogViewNow.collectAsState()
    val viewScope = rememberCoroutineScope()
    val setView: (Int) -> Unit = { v -> viewScope.launch { repo.prefs.setCatalogView(v) } }
    when (view) {
        null -> return
        0 -> { Box(Modifier.fillMaxSize().menuKey { setView(1) }) { io.lucarne.tv.v2.CatalogAffiche(repo, catalog, "vod", onOpen) { setView(1) } }; return }
    }
    Box(Modifier.fillMaxSize().menuKey { setView(0) }) { VodCategories(repo, catalog, onOpen, onPlay) { setView(0) } }
}

@Composable
private fun VodCategories(repo: Repository, catalog: Repository.Catalog, onOpen: (Int) -> Unit, onPlay: (Int) -> Unit, onFeatured: () -> Unit) {
    val favs by repo.prefs.favVod.collectAsState(initial = emptySet())
    val sort by repo.prefs.vodSort.collectAsState(initial = "recent")
    val recentCat = catalog.vodRecentCategory
    var cat by rememberSaveable { mutableStateOf(recentCat?.id ?: "recent") }
    var picking by remember { mutableStateOf<VodGroup?>(null) }
    val scope = rememberCoroutineScope()
    val menu = LocalActionMenu.current

    fun compute(): List<VodGroup> {
        val base = when (cat) {
            "recent" -> catalog.vodByAdded.take(400)
            CAT_ALL -> catalog.vodByAdded
            CAT_FAV -> catalog.vodByAdded.filter { g -> g.variants.any { it.id in favs } }
            else -> catalog.vodGroupsByCat[cat].orEmpty()
        }
        return when (sort) {
            "az" -> catalog.vodAzRank.let { r -> base.sortedBy { r[it] ?: Int.MAX_VALUE } }
            "rating" -> base.map { it to (it.rating?.toDoubleOrNull() ?: 0.0) }.sortedByDescending { it.second }.map { it.first }
            else -> base
        }
    }
    val firstKey = remember { listOf<Any?>(catalog, cat, favs, sort) }
    var items by remember { mutableStateOf(compute()) }
    LaunchedEffect(catalog, cat, favs, sort) {
        if (listOf<Any?>(catalog, cat, favs, sort) == firstKey) return@LaunchedEffect
        items = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { compute() }
    }
    val favCount = remember(catalog, favs) { catalog.vodGroups.count { g -> g.variants.any { it.id in favs } } }
    val otherCats = remember(catalog) { catalog.vodCategories.filter { it.id != recentCat?.id } }
    val title = when (cat) {
        "recent" -> "Ajouts récents"; CAT_ALL -> "Tous les films"; CAT_FAV -> "Favoris"
        recentCat?.id -> "Récemment ajoutés"
        else -> prettyCat(catalog.vodCategoryName[cat] ?: "")
    }

    val gridReq = remember { SafeFocus() }
    val gridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
    OnBackToTop { gridState.scrollToItem(0) }
    // remonter en haut seulement sur un vrai choix (catégorie, tri), pas au retour d'une fiche
    var toTop by remember { mutableIntStateOf(0) }
    LaunchedEffect(toTop) { if (toTop > 0) gridState.scrollToItem(0) }
    // au retour d'une fiche, le focus revient sur la carte ouverte
    var reopen by rememberSaveable { mutableStateOf<String?>(null) }
    Row(Modifier.fillMaxSize()) {
        CategoryColumn(repo, "vod", otherCats, cat, catalog.vodCatCount, toRight = gridReq, header = { sel ->
            if (recentCat != null) ListRow("Films récemment ajoutés", modifier = if (cat == recentCat.id) Modifier.safeFocus(sel) else Modifier,
                trailing = { catalog.vodCatCount[recentCat.id]?.let { CountText(it) } }, selected = cat == recentCat.id) { cat = recentCat.id; toTop++ }
            else ListRow("Ajouts récents", modifier = if (cat == "recent") Modifier.safeFocus(sel) else Modifier, selected = cat == "recent") { cat = "recent"; toTop++ }
            ListRow("Tous les films", modifier = if (cat == CAT_ALL) Modifier.safeFocus(sel) else Modifier, trailing = { CountText(catalog.vodGroups.size) }, selected = cat == CAT_ALL) { cat = CAT_ALL; toTop++ }
        }) { cat = it; toTop++ }
        Spacer(Modifier.width(22.dp))
        Column(Modifier.weight(1f).fillMaxHeight()) {
        GridHeader(title, items.size, "films", sort, onFeatured) { scope.launch { repo.prefs.setVodSort(it) }; toTop++ }
        if (items.isEmpty()) CenterMessage(if (cat == CAT_FAV) "Appui long sur un film pour l'ajouter aux favoris" else "Aucun film dans cette catégorie")
        else PosterGrid(items, gridState, key = { it.key }) { index, g ->
            val me = remember { FocusRequester() }
            LaunchedEffect(g.key) { if (reopen == g.key.toString()) { pause(50); runCatching { me.requestFocus() }; reopen = null } }
            val isFirst by remember(index) { derivedStateOf { index == gridState.firstVisibleItemIndex } }
            val fav = g.variants.any { it.id in favs }
            val genre = rememberGenre(repo, catalog, "vod", g.primary.id)
            val sub = remember(g, genre) { listOfNotNull(listOfNotNull(yearOf(g.title), genre).joinToString(" | ").ifBlank { null }, if (g.variants.size > 1) "${g.variants.size} versions" else null).joinToString(" · ").ifBlank { null } }
            PosterCard(stripYear(g.title), vodPosterOf(repo, g), badge = g.rating?.let(::ratingChip), favorite = fav, sub = sub,
                modifier = (if (isFirst) Modifier.safeFocus(gridReq) else Modifier).focusRequester(me).previewFocus("grid:$index"),
                onLongClick = { menu(vodMenu(g, fav, back = me, onOpen = onOpen, onPlay = { if (g.variants.size > 1) picking = g else onPlay(g.primary.id) },
                    toggleFav = { scope.launch { if (fav) g.variants.filter { it.id in favs }.forEach { repo.prefs.toggleFavVod(it.id) } else repo.prefs.toggleFavVod(g.primary.id) } })) },
                onClick = { reopen = g.key.toString(); if (g.variants.size > 1) picking = g else onOpen(g.primary.id) })
        }
        }
    }

    picking?.let { g ->
        VariantPicker(g.title, "Lecture directe · la meilleure qualité est en premier", vodOptions(catalog, g.variants),
            extraLabel = "Voir la fiche (synopsis, bande-annonce)", onExtra = { picking = null; onOpen(g.primary.id) },
            memory = Triple(repo.prefs, "vod", g.key), onPick = { picking = null; onPlay(it) }, onClose = { picking = null })
    }
}

/** « Titre (2024) » : l'année passe sous l'affiche, le titre reste court. */
val RX_YEAR_SUFFIX = Regex("""\s*\((19|20)\d{2}\)\s*$""")

/** Titre sans « (2024) » final ; sans parenthèse fermante au bout, pas d'expression régulière (une par carte à l'ouverture d'un onglet). */
fun stripYear(title: String): String = if (title.trimEnd().endsWith(')')) title.replace(RX_YEAR_SUFFIX, "") else title
