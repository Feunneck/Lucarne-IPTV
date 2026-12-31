package io.lucarne.tv.ui

import io.lucarne.tv.data.nombre
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.*
import io.lucarne.tv.data.Repository
import kotlinx.coroutines.launch

/** Une pastille de catégorie : identifiant, libellé, nombre de titres ; [provider] : catégorie du fournisseur (masquable). */
class PillCat(val id: String, val label: String, val count: Int?, val provider: Boolean)

/** Pastille (catégorie, tri, filtre) : gris au repos, gris clair si sélectionnée, blanche au focus (texte sombre). */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun Pill(label: String, count: Int?, selected: Boolean, modifier: Modifier = Modifier, onLongClick: (() -> Unit)? = null, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(22.dp)
    Surface(onClick = onClick, onLongClick = onLongClick, modifier = modifier.height(38.dp).onFocusChanged { focused = it.isFocused },
        shape = ClickableSurfaceDefaults.shape(shape),
        // style streaming : focus en clair translucide + fin liseré, texte blanc
        colors = ClickableSurfaceDefaults.colors(containerColor = if (selected) Color.White.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.08f),
            focusedContainerColor = Color.White.copy(alpha = 0.30f), contentColor = Color.White, focusedContentColor = Color.White),
        scale = focusScale(1f),
        border = ClickableSurfaceDefaults.border(border = Border(BorderStroke(1.dp, Color.White.copy(alpha = if (selected) 0f else 0.13f)), shape = shape),
            focusedBorder = Border(BorderStroke(1.5.dp, Color.White.copy(alpha = 0.9f)), shape = shape)),
        glow = sobreGlow(),
    ) {
        Row(Modifier.fillMaxHeight().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, fontSize = LucarneType.Body, fontWeight = if (selected || focused) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1)
            count?.let { Spacer(Modifier.width(7.dp)); Text(fmtCount(it), fontSize = LucarneType.Caption, color = if (focused) Color.White.copy(alpha = 0.75f) else LucarneColors.Muted, maxLines = 1) }
        }
    }
}

/**
 * Catégories en pastilles qui défilent (Films, Séries, Direct) : la pastille au focus est toujours entière, le bord de la
 * rangée s'efface en fondu. Retour depuis le contenu ramène à la pastille sélectionnée ; Bas mène à [down].
 * Appui long sur une catégorie du fournisseur : la masquer (ou montrer les masquées).
 */
@Composable
fun CategoryPills(repo: Repository, kind: String, entries: List<PillCat>, selected: String, down: SafeFocus? = null,
                  trailing: (@Composable () -> Unit)? = null, onSelect: (String) -> Unit) {
    val hidden by repo.prefs.hiddenCats.collectAsState(initial = emptySet())
    val showHidden by repo.prefs.showHidden.collectAsState(initial = false)
    val scope = rememberCoroutineScope()
    val menu = LocalActionMenu.current
    val backNav = LocalBackNav.current
    val visible = remember(entries, hidden, showHidden) { if (showHidden) entries else entries.filter { !it.provider || "$kind:${it.id}" !in hidden } }
    val selectedReq = remember { SafeFocus() }
    val state = androidx.compose.foundation.lazy.rememberLazyListState(initialFirstVisibleItemIndex = maxOf(0, visible.indexOfFirst { it.id == selected } - 1))
    val selIndex = visible.indexOfFirst { it.id == selected }.coerceAtLeast(0)
    val focusSelected: () -> Boolean = {
        val now = selectedReq.orNull()
        if (now != null) runCatching { now.requestFocus() }.isSuccess
        else {
            scope.launch {
                state.scrollToItem(maxOf(0, selIndex - 1))
                var n = 0
                while (selectedReq.orNull() == null && n++ < 20) kotlinx.coroutines.delay(16)
                selectedReq.orNull()?.let { runCatching { it.requestFocus() } }
            }
            true
        }
    }
    DisposableEffect(Unit) {
        backNav.categoryFocus = selectedReq; backNav.focusCategory = focusSelected
        onDispose { if (backNav.categoryFocus === selectedReq) { backNav.categoryFocus = null; backNav.focusCategory = null } }
    }
    SideEffect { if (backNav.categoryFocus === selectedReq) backNav.focusCategory = focusSelected }
    val nHidden = hidden.count { it.startsWith("$kind:") }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        LazyRow(state = state, horizontalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(start = 4.dp, end = 24.dp, top = 8.dp, bottom = 8.dp),
            modifier = Modifier.weight(1f).edgeFade(left = state.firstVisibleItemIndex > 0, width = 40.dp)
                .onFocusChanged { backNav.inCategory = it.hasFocus }.exitTo(FocusDirection.Down) { down?.orNull() }) {
            itemsIndexed(visible, key = { _, c -> c.id }) { _, c ->
                val me = remember { FocusRequester() }
                val isHidden = c.provider && "$kind:${c.id}" in hidden
                Pill((if (isHidden) "(masquée) " else "") + c.label, c.count, c.id == selected,
                    (if (c.id == selected) Modifier.safeFocus(selectedReq) else Modifier).focusRequester(me),
                    onLongClick = if (!c.provider) null else ({
                        menu(MenuSpec(c.label, c.count?.let { "${fmtCount(it)} titres" }, listOfNotNull(
                            if (isHidden) MenuAction("Afficher de nouveau cette catégorie") { scope.launch { repo.prefs.toggleHiddenCat(kind, c.id) } }
                            else MenuAction("Masquer cette catégorie", "Elle n'apparaîtra plus dans les pastilles") { scope.launch { repo.prefs.toggleHiddenCat(kind, c.id) } },
                            if (nHidden > 0 || showHidden) MenuAction(if (showHidden) "Cacher les catégories masquées" else "Montrer les catégories masquées ($nHidden)") {
                                scope.launch { repo.prefs.setShowHidden(!showHidden) } } else null,
                        ), back = if (!isHidden && !showHidden) selectedReq.req else me))
                    })) { onSelect(c.id) }
            }
        }
        if (trailing != null) { Spacer(Modifier.width(12.dp)); trailing() }
    }
}

/** En-tête de la grille : nom de la catégorie, nombre de titres, et le tri et les filtres en pastilles. */
@Composable
fun GridHeader(title: String, count: Int, unit: String, sort: String, onFeatured: (() -> Unit)? = null, filter: Set<GridFilter> = emptySet(), onFilter: (Set<GridFilter>) -> Unit = {}, onSort: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 4.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = if (title.length <= 14) 24.sp else 19.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            Text("${fmtCount(count)} $unit", fontSize = LucarneType.Caption, color = LucarneColors.Muted)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // une seule pastille par réglage : les trois pastilles mangeaient la place du titre (« Récemme… »)
            SortPill(sort, onSort)
            FilterPill(filter, onFilter)
            // style streaming : retour à la vue « À la une » (aussi touche Menu ≡)
            if (onFeatured != null) { Spacer(Modifier.width(6.dp)); Pill("À la une", null, false) { onFeatured() } }
        }
    }
}

/** Tri de la grille : une pastille qui passe au suivant (OK), dans l'ordre et avec les noms de l'iPhone. */
@Composable
fun SortPill(sort: String, onSort: (String) -> Unit) {
    val i = SORTS.indexOfFirst { it.first == sort }.coerceAtLeast(0)
    Pill(SORTS[i].second, null, false) { onSort(SORTS[(i + 1) % SORTS.size].first) }
}
private val SORTS = listOf("recent" to "Ajout récent", "rating" to "Mieux notés", "year" to "Plus récents", "az" to "De A à Z")

/** Ce qu'on garde d'une grille avant de la trier. */
enum class GridFilter(val label: String) { UNSEEN("Non vus"), UHD("En 4K"), RECENT("Sortis depuis ${java.time.LocalDate.now().year - 5}"), RATED("Notés 7 et plus") }
val FilterSaver = androidx.compose.runtime.saveable.listSaver<Set<GridFilter>, String>({ s -> s.map { it.name } }, { l -> l.mapNotNull { n -> GridFilter.entries.firstOrNull { it.name == n } }.toSet() })
/** Une note de 10 isolée est presque toujours une note fantaisiste : elle passe en dernier. */
fun sortRating(r: String?): Double = (r?.nombre() ?: 0.0).let { if (it > 9.6) 0.0 else it }
fun <G> gridItems(base: List<G>, sort: String, filter: Set<GridFilter>, title: (G) -> String, rating: (G) -> String?, uhd: (G) -> Boolean, seen: (G) -> Boolean, az: (G) -> Int): List<G> {
    fun year(g: G) = yearOf(title(g))?.toIntOrNull() ?: 0
    val from = java.time.LocalDate.now().year - 5
    val l = if (filter.isEmpty()) base else base.filter { g ->
        (GridFilter.UNSEEN !in filter || !seen(g)) && (GridFilter.UHD !in filter || uhd(g)) && (GridFilter.RECENT !in filter || year(g) >= from) && (GridFilter.RATED !in filter || sortRating(rating(g)) >= 7.0) }
    return when (sort) {
        "az" -> l.sortedBy(az)
        "rating" -> l.map { it to sortRating(rating(it)) }.sortedByDescending { it.second }.map { it.first }
        "year" -> l.map { it to year(it) }.sortedByDescending { it.second }.map { it.first }
        else -> l
    }
}
@Composable
private fun FilterPill(filter: Set<GridFilter>, onFilter: (Set<GridFilter>) -> Unit) {
    val menu = LocalActionMenu.current; val me = remember { FocusRequester() }
    Pill(if (filter.isEmpty()) "Filtrer" else "Filtrer · ${filter.size}", null, filter.isNotEmpty(), Modifier.focusRequester(me)) {
        menu(MenuSpec("Filtrer", if (filter.isEmpty()) null else filter.joinToString(" · ") { it.label }, GridFilter.entries.map { f ->
            MenuAction((if (f in filter) "✓  " else "") + f.label) { onFilter(if (f in filter) filter - f else filter + f) } } +
            listOfNotNull(if (filter.isEmpty()) null else MenuAction("Tout afficher") { onFilter(emptySet()) }), back = me))
    }
}

/** Grille d'affiches (Films, Séries) : 5 colonnes à côté de la colonne des catégories ; rangées coupées en haut et en bas en fondu. */
@Composable
fun <T> PosterGrid(items: List<T>, state: LazyGridState, key: (T) -> Any, columns: Int = 5, content: @Composable (Int, T) -> Unit) {
    LazyVerticalGrid(
        modifier = Modifier.fillMaxSize().fadeEdges(topVisible = { state.canScrollBackward }, bottomVisible = {
            // seulement s'il reste vraiment de la grille sous l'écran : sur la dernière rangée, le titre (jusqu'à 3 lignes) ne passe pas dans le fondu
            val li = state.layoutInfo
            state.canScrollForward && (li.visibleItemsInfo.lastOrNull()?.let { it.index < li.totalItemsCount - 1 || it.offset.y + it.size.height > li.viewportEndOffset - li.afterContentPadding } ?: false)
        }),
        state = state,
        columns = GridCells.Fixed(columns),
        horizontalArrangement = Arrangement.spacedBy(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        // marges : le grossissement (×1,07) et le liseré des cartes du bord tiennent ; en bas, la marge de sécurité
        contentPadding = PaddingValues(top = 12.dp, bottom = SafeV, start = 6.dp, end = 6.dp),
    ) {
        itemsIndexed(items, key = { _, it -> key(it) }, contentType = { _, _ -> "affiche" }) { i, it -> content(i, it) }
    }
}
