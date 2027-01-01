package io.lucarne.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import io.lucarne.tv.data.Search
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import io.lucarne.tv.data.Category
import io.lucarne.tv.data.EpgEntry
import io.lucarne.tv.data.LiveChannel
import io.lucarne.tv.data.LiveGroup
import io.lucarne.tv.data.Repository
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Regroupe les éléments focalisables (nécessaire pour que les règles d'entrée/sortie de focus s'appliquent). */
private fun Modifier.focusGroupCompat(): Modifier = this.focusGroup()

const val CAT_ALL = "all"
/** À l'ouverture du Direct, comme sur l'iPhone : tes favoris, sinon la première catégorie du fournisseur. */
fun startCat(repo: Repository, catalog: Repository.Catalog): String =
    if (repo.prefs.favLiveNow.value?.let { catalog.favLive(it).isNotEmpty() } == true) CAT_FAV else catalog.liveColumn.firstOrNull()?.id ?: CAT_ALL
const val CAT_FAV = "fav"
/** Style streaming : chaînes regardées dernièrement (historique des Préférences), la plus récente d'abord. */
const val CAT_RECENT = "recent"
/** Style streaming : chaînes ajoutées dernièrement chez le fournisseur (date « added »). */
const val CAT_NEW = "new"
/** Catégories virtuelles (pas des catégories du fournisseur) : toutes les qualités d'une chaîne y sont proposées. */
fun isVirtualCat(cat: String) = cat == CAT_ALL || cat == CAT_FAV || cat == CAT_RECENT || cat == CAT_NEW

/** Les 60 chaînes les plus récemment ajoutées (date d'ajout de leur version la plus récente) ; vide si le fournisseur n'en donne pas. */
fun newestGroups(catalog: Repository.Catalog): List<LiveGroup> =
    catalog.liveGroups.filter { g -> g.variants.any { it.added > 0 } }.sortedByDescending { g -> g.variants.maxOf { it.added } }.take(60)

fun channelsFor(catalog: Repository.Catalog, cat: String, favs: Set<Int>): List<LiveChannel> = when (cat) {
    CAT_ALL, CAT_RECENT -> catalog.liveGroups.map { it.primary }
    CAT_FAV -> catalog.favLive(favs).map { g -> g.variants.firstOrNull { it.id in favs } ?: g.primary }
    CAT_NEW -> newestGroups(catalog).map { it.primary }
    else -> catalog.liveGroupsIn(cat).map { it.primary }
}

fun groupsFor(catalog: Repository.Catalog, cat: String, favs: Set<Int>, recent: List<Int> = emptyList()): List<LiveGroup> = when (cat) {
    CAT_ALL -> catalog.liveGroups
    CAT_FAV -> catalog.favLive(favs)
    CAT_RECENT -> recent.mapNotNull { catalog.liveGroupById[it] }.distinctBy { it.key }
    CAT_NEW -> newestGroups(catalog)
    else -> catalog.liveGroupsIn(cat)
}

/** Colonne de catégories commune (direct / films / séries) avec masquage par appui long. */
@Composable
fun CategoryColumn(
    repo: Repository, kind: String, categories: List<Category>, selected: String,
    counts: Map<String, Int> = emptyMap(),
    toRight: SafeFocus? = null,
    /** En-tête de groupe en petites capitales grises (« DIRECT »), au-dessus des entrées fixes. */
    title: String? = null,
    width: androidx.compose.ui.unit.Dp = 250.dp,
    /** En-tête (« Toutes… », « Favoris »…) : la ligne sélectionnée y pose `Modifier.safeFocus(it)`. */
    header: @Composable (SafeFocus) -> Unit, onSelect: (String) -> Unit,
) {
    val hidden by repo.prefs.hiddenCats.collectAsState(initial = emptySet())
    val showHidden by repo.prefs.showHidden.collectAsState(initial = false)
    val scope = rememberCoroutineScope()
    val visible = remember(categories, hidden, showHidden) { if (showHidden) categories else categories.filter { "$kind:${it.id}" !in hidden } }
    val backNav = LocalBackNav.current
    val menu = LocalActionMenu.current
    val selectedReq = remember { SafeFocus() }
    val state = androidx.compose.foundation.lazy.rememberLazyListState()
    // index de la ligne sélectionnée dans la LazyColumn : 0 = l'en-tête, puis une ligne par catégorie
    val selIndex = visible.indexOfFirst { it.id == selected }.let { if (it < 0) 0 else it + 1 }
    val focusSelected: () -> Boolean = {
        val now = selectedReq.orNull()
        if (now != null) runCatching { now.requestFocus() }.isSuccess
        else {
            scope.launch {
                state.scrollToItem(selIndex)
                var n = 0
                while (selectedReq.orNull() == null && n++ < 20) delay(16)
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
    LazyColumn(Modifier.width(width).fillMaxHeight().padding(bottom = SafeV)
        .fadeBottom(LucarneColors.Bg, 56.dp, visible = { state.canScrollForward })
        .onFocusChanged { backNav.inCategory = it.hasFocus }.exitTo(androidx.compose.ui.focus.FocusDirection.Right) { toRight?.orNull() },
        contentPadding = PaddingValues(top = 4.dp, bottom = 10.dp, end = 6.dp),
        state = state, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                if (title != null) { SideGroupTitle(title); SideDivider() }
                header(selectedReq)
                SideDivider()
            }
        }
        items(visible, key = { it.id }) { c ->
            val isHidden = "$kind:${c.id}" in hidden
            val n = counts[c.id]
            val me = remember { FocusRequester() }
            val nHidden = hidden.count { it.startsWith("$kind:") }
            ListRow(if (isHidden) "(masquée) ${prettyCat(c.name)}" else prettyCat(c.name), selected = selected == c.id,
                modifier = (if (selected == c.id) Modifier.safeFocus(selectedReq) else Modifier).focusRequester(me).previewFocus("cat:${c.id}"),
                leading = { SideIcon(EntryIcon.Folder) },
                trailing = if (n != null) ({ CountText(n) }) else null,
                onLongClick = {
                    menu(MenuSpec(prettyCat(c.name), if (n != null) "${fmtCount(n)} titres" else null, listOfNotNull(
                        if (isHidden) MenuAction("Afficher de nouveau cette catégorie") { scope.launch { repo.prefs.toggleHiddenCat(kind, c.id) } }
                        else MenuAction("Masquer cette catégorie", "Elle n'apparaîtra plus dans cette liste") { scope.launch { repo.prefs.toggleHiddenCat(kind, c.id) } },
                        if (nHidden > 0 || showHidden) MenuAction(if (showHidden) "Cacher les catégories masquées" else "Montrer les catégories masquées ($nHidden)") {
                            scope.launch { repo.prefs.setShowHidden(!showHidden) } } else null,
                    ), back = if (!isHidden && !showHidden) selectedReq.req else me))   // masquée : la ligne disparaît
                }) { onSelect(c.id) }
        }
        item { Text("Appui long sur OK : masquer", fontSize = LucarneType.Caption, color = LucarneColors.Muted, modifier = Modifier.padding(14.dp, 8.dp)) }
    }
}

/** Entrées fixes de la colonne du Direct (vues Liste et Guide) : Favoris, Récemment regardées, Récemment ajoutées, Toutes. */
@Composable
fun LiveFixedEntries(catalog: Repository.Catalog, favs: Set<Int>, cat: String, sel: SafeFocus, recent: Boolean = false, onCat: (String) -> Unit) {
    val n = remember(catalog, favs) { catalog.favLive(favs).size }
    if (n > 0) ListRow("Favoris", modifier = (if (cat == CAT_FAV) Modifier.safeFocus(sel) else Modifier).previewFocus("cat:$CAT_FAV"),
        leading = { SideIcon(EntryIcon.Heart) }, trailing = { CountText(n) }, selected = cat == CAT_FAV) { onCat(CAT_FAV) }
    if (recent) ListRow("Récentes", modifier = (if (cat == CAT_RECENT) Modifier.safeFocus(sel) else Modifier).previewFocus("cat:$CAT_RECENT"),
        leading = { SideIcon(EntryIcon.History) }, selected = cat == CAT_RECENT) { onCat(CAT_RECENT) }
    ListRow("Toutes les chaînes", modifier = (if (cat == CAT_ALL) Modifier.safeFocus(sel) else Modifier).previewFocus("cat:$CAT_ALL"),
        leading = { SideIcon(EntryIcon.Live) }, trailing = { CountText(catalog.liveGroups.size) }, selected = cat == CAT_ALL) { onCat(CAT_ALL) }
}

/** En-tête de groupe de la colonne de gauche : petites capitales grises, espacées. */
@Composable
fun SideGroupTitle(text: String) {
    Text(text.uppercase(), fontSize = LucarneType.Caption, fontWeight = FontWeight.SemiBold, letterSpacing = 1.6.sp, color = LucarneColors.Muted,
        modifier = Modifier.padding(start = 14.dp, top = 2.dp, bottom = 6.dp))
}

/** Séparateur fin de la colonne de gauche. */
@Composable
fun SideDivider() {
    Box(Modifier.padding(horizontal = 10.dp, vertical = 6.dp).fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.10f)))
}

/** Icône d'une entrée de la colonne de gauche, de la couleur du texte (sombre au focus). */
@Composable
fun SideIcon(icon: EntryIcon) {
    LucarneIcon(icon, androidx.tv.material3.LocalContentColor.current.copy(alpha = 0.9f), size = 19.dp)
}

@Composable
fun LiveScreen(repo: Repository, catalog: Repository.Catalog, onPlay: (Int, String) -> Unit, onPlayTimeshift: (Int, Long, Int) -> Unit) {
    // -1 tant que la vue retenue n'est pas lue : rien n'est dessiné (avant, « À la une » s'ouvrait un instant, aperçu vidéo compris)
    val masques by io.lucarne.tv.data.Menu.caches.collectAsState(); val guide = io.lucarne.tv.data.Menu.GUIDE !in masques
    val vueGardee by repo.prefs.liveViewNow.collectAsState(); val view = if (vueGardee == 2 && !guide) 0 else vueGardee
    val favs by repo.prefs.favLive.collectAsState(initial = emptySet())
    val previewOn by repo.prefs.preview.collectAsState(initial = !repo.prefs.lightDevice)
    var picking by remember { mutableStateOf<Pair<LiveGroup, String>?>(null) }
    val scope = rememberCoroutineScope()
    val menu = LocalActionMenu.current
    val reminders = rememberReminders(repo)

    // chaîne mise en avant : celle qui a le focus, après une courte pause (pas de clignotement en parcourant vite)
    var focusedGroup by remember { mutableStateOf<LiveGroup?>(null) }
    var shown by remember { mutableStateOf<LiveGroup?>(null) }
    LoadEffect(Unit) {
        if (shown == null) {
            val ll = repo.prefs.lastLive.first()
            shown = catalog.liveGroupById[ll] ?: catalog.favLive(favs).firstOrNull() ?: catalog.liveGroups.firstOrNull()
        }
    }
    LaunchedEffect(focusedGroup) { val g = focusedGroup ?: return@LaunchedEffect; pause(350); shown = g }

    /** Plusieurs qualités : celle retenue pour cette chaîne, sinon la meilleure ; « Changer de qualité » est dans l'appui long. */
    fun play(g: LiveGroup, cat: String, inCat: List<LiveChannel> = g.variants) {
        if (inCat.size <= 1) { onPlay((inCat.firstOrNull() ?: g.primary).id, cat); return }
        scope.launch {
            val q = runCatching { repo.prefs.quality("live", g.key) }.getOrNull()
            val id = q?.let { liveOptions(catalog, inCat).firstOrNull { o -> o.named(q) }?.id }
            onPlay(id ?: inCat.first().id, cat)
        }
    }
    fun fromStart(g: LiveGroup) { scope.launch {
        val e = repo.epg(g.epgVariant.id).nowEntry()
        val arch = g.variants.firstOrNull { it.hasArchive }
        if (e != null && arch != null) onPlayTimeshift(arch.id, e.start, ((e.stop - e.start) / 60).toInt().coerceAtLeast(1)) else play(g, CAT_ALL)
    } }
    fun replays(g: LiveGroup, back: FocusRequester?) { scope.launch {
        val arch = g.variants.firstOrNull { it.hasArchive } ?: return@launch
        val nowSec = System.currentTimeMillis() / 1000
        val past = repo.fullEpg(g.epgVariant.id).ifEmpty { repo.epg(g.epgVariant.id) }.filter { it.stop <= nowSec }.sortedByDescending { it.start }.take(30)
        menu(MenuSpec("Replays · ${g.title}", if (past.isEmpty()) "Pas d'émission passée dans le guide" else "Les émissions passées, la plus récente d'abord",
            past.map { e -> MenuAction("${hhmm(e.start)}  ${e.title}", dateFr(e.start)) { onPlayTimeshift(arch.id, e.start, ((e.stop - e.start) / 60).toInt().coerceAtLeast(1)) } },
            back = back))
    } }
    fun remind(g: LiveGroup, next: EpgEntry, back: FocusRequester?) {
        val r = reminderFor(repo, g.epgVariant.id, next)
        menu(MenuSpec(next.title, "${r.channel} · ${dateFr(next.start)} à ${hhmm(next.start)}", reminderActions(repo, scope, r, reminders.covering(r)), back = back))
    }
    var grab by remember { mutableStateOf(false) }
    val setView: (Int) -> Unit = { v -> grab = true; scope.launch { repo.prefs.setLiveView(v) } }
    val toggleView = { setView((view + 1) % if (guide) 3 else 2) }
    fun channelMenu(g: LiveGroup, ch: LiveChannel, cat: String, inCat: List<LiveChannel>, back: FocusRequester) { scope.launch {
        val fav = g.variants.any { it.id in favs }
        // vue Liste (style streaming) : plus de bandeau en haut, « Me prévenir » et le changement de vue passent ici
        val next = if (view == 1) runCatching { repo.epg(g.epgVariant.id).nextEntry() }.getOrNull() else null
        menu(MenuSpec(g.title, if (inCat.size > 1) "${inCat.size} qualités" else null, listOfNotNull(
            MenuAction("Regarder") { play(g, cat, inCat) },
            if (g.hasArchive) MenuAction("↺ Regarder depuis le début", "L'émission en cours, depuis son début") { fromStart(g) } else null,
            if (g.hasArchive) MenuAction("↺ Replays", "Les émissions passées de cette chaîne") { replays(g, back) } else null,
            next?.let { e -> MenuAction("🔔 Me prévenir : ${hhmm(e.start)} ${e.title}", "L'émission suivante sur cette chaîne") { remind(g, e, back) } },
            if (inCat.size > 1) MenuAction("Changer de qualité", "La qualité choisie sera retenue pour cette chaîne") { picking = g to cat } else null,
            if (fav) MenuAction("Retirer des favoris") { scope.launch { g.variants.filter { it.id in favs }.forEach { repo.prefs.toggleFavLive(it.id) } } }
            else MenuAction("Ajouter aux favoris", "Elle apparaîtra dans la rangée Favoris et sur l'accueil") { scope.launch { repo.prefs.toggleFavLive(ch.id) } },
            *favMoves(catalog, favs, g).map { (label, by) -> MenuAction(label) { scope.launch { repo.prefs.moveFavLive(g.variants.map { it.id }.toSet(), by, catalog.favLive(favs).map { x -> x.variants.map { it.id }.toSet() }) } } }.toTypedArray(),
            if (view == 1) MenuAction("Vue « À la une »", "La chaîne en grand, puis les rangées") { setView(0) } else null,
            if (view == 1 && guide) MenuAction("Vue « Guide »", "La grille des programmes · touche Menu ≡") { setView(2) } else null,
        ), back = back))
    } }
    fun more(g: LiveGroup, back: FocusRequester) {
        menu(MenuSpec(g.title, null, listOfNotNull(
            if (g.hasArchive) MenuAction("↺  Replays", "Les émissions passées de cette chaîne") { replays(g, back) } else null,
            MenuAction("☰  Vue liste", "Catégories à gauche, chaînes en lignes · touche Menu ≡") { setView(1) },
            if (guide) MenuAction("Vue guide", "La grille des programmes, la chaîne en aperçu") { setView(2) } else null,
        ), back = back))
    }

    Box(Modifier.fillMaxSize().onPreviewKeyEvent { ev ->
        // touche Menu (≡) de la télécommande : passer d'une vue à l'autre
        if (ev.nativeKeyEvent.keyCode == android.view.KeyEvent.KEYCODE_MENU && ev.type == androidx.compose.ui.input.key.KeyEventType.KeyUp) { toggleView(); true } else false
    }) {
        val header: @Composable (Boolean, FocusRequester) -> Unit = { compact, mainReq ->
            shown?.let { g -> LiveHeader(repo, catalog, g, g.variants.any { it.id in favs }, compact, mainReq, view,
                onWatch = { play(g, CAT_ALL) }, onStart = { fromStart(g) }, onMore = { more(g, mainReq) }, onRemind = { e -> remind(g, e, mainReq) }) }
        }
        if (view < 0) Unit
        else if (view == 2) GuideScreen(repo, catalog, onPlay, onPlayTimeshift, inLive = true, onView = setView, grab = grab)
        else if (view == 0) io.lucarne.tv.v2.DirectAffiche(repo, catalog, favs, onPlay = { g -> play(g, CAT_ALL) },
            onMenu = { g, back -> channelMenu(g, g.variants.firstOrNull { it.id in favs } ?: g.primary, CAT_ALL, g.variants, back) }, onGuide = if (guide) ({ setView(2) }) else null, forceFocus = grab)
        else LiveList(repo, catalog, favs, onFocusGroup = { focusedGroup = it }, onPlay = { g, cat, inCat -> play(g, cat, inCat) },
            onMenu = { g, ch, cat, inCat, back -> channelMenu(g, ch, cat, inCat, back) }, onView = setView, grab = grab)
    }

    picking?.let { (g, cat) ->
        val opts = g.variants
        VariantPicker(g.title, "Chaîne disponible en plusieurs qualités", liveOptions(catalog, opts),
            memory = Triple(repo.prefs, "live", g.key), onPick = { id -> picking = null; onPlay(id, cat) }, onClose = { picking = null })
    }
}

/** Guide d'une chaîne, rechargé quand l'émission en cours se termine (relu chaque minute). */
@Composable
private fun rememberEpg(repo: Repository, epgId: Int, wait: Long = 300): List<EpgEntry>? {
    var epg by remember(epgId) { mutableStateOf<List<EpgEntry>?>(null) }
    LoadEffect(epgId) { pause(wait); epg = runCatching { repo.epg(epgId) }.getOrNull() }
    var minute by remember { mutableLongStateOf(System.currentTimeMillis() / 60_000) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(30_000); minute = System.currentTimeMillis() / 60_000 } }
    LaunchedEffect(minute) { if (epg != null && epg?.nowEntry() == null) epg = runCatching { repo.epg(epgId) }.getOrNull() }
    return epg
}

/**
 * Bandeau de la chaîne mise en avant. Grand (« À la une ») : logo, nom, EN DIRECT, ×N, ↺, ♥ ; programme en cours (2 lignes
 * au besoin, le résumé laisse alors sa place), horaire, barre, temps restant ; « À suivre » ; boutons.
 * Compact (« Liste ») : tout sur une bande, boutons à droite.
 */
@Composable
private fun LiveHeader(repo: Repository, catalog: Repository.Catalog, g: LiveGroup, fav: Boolean, compact: Boolean, mainReq: FocusRequester, view: Int,
                       onWatch: () -> Unit, onStart: () -> Unit, onMore: () -> Unit, onRemind: (EpgEntry) -> Unit) {
    val epg = rememberEpg(repo, g.epgVariant.id, 0)
    val now = epg?.nowEntry()
    val next = epg?.nextEntry()
    val dark = rememberDarkLogo(g.icon)
    val left = now?.let { ((it.stop - System.currentTimeMillis() / 1000) / 60).coerceAtLeast(0) }
    val remaining = left?.let { if (it >= 60) "reste ${it / 60} h ${"%02d".format(it % 60)}" else "reste $it min" }
    val buttons: @Composable () -> Unit = {
        LucarneButton("▶  Regarder", Modifier.focusRequester(mainReq).previewFocus("main"), primary = !compact, small = compact, onClick = onWatch)
        if (g.hasArchive && now != null) LucarneButton(if (compact) "↺  Du début" else "↺  Depuis le début", small = compact, onClick = onStart)
        // le rappel vise l'émission SUIVANTE, écrite sur le bouton (« Me prévenir » seul, sur un programme en cours, était ambigu)
        if (next != null) LucarneButton("🔔  Me prévenir : ${hhmm(next.start)} ${next.title.let { if (it.length > (if (compact) 16 else 26)) it.take(if (compact) 15 else 25).trimEnd() + "…" else it }}",
            small = compact) { onRemind(next) }
        LucarneButton("⋯", small = compact, onClick = onMore)
    }
    if (compact) {
        Row(Modifier.fillMaxWidth().height(58.dp), verticalAlignment = Alignment.CenterVertically) {
            ChannelLogoTile(g.icon, g.title, 76.dp, 46.dp, dark, 10.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(g.title, fontSize = LucarneType.Body, fontWeight = FontWeight.Bold, color = Color.White.copy(alpha = 0.85f), maxLines = 1)
                    Spacer(Modifier.width(10.dp)); LiveBadgeText()
                    if (fav) { Spacer(Modifier.width(8.dp)); Text(FAV_ON, fontSize = LucarneType.Label, color = FavColor) }
                }
                Text(now?.title ?: "Programme indisponible", fontSize = LucarneType.Title, lineHeight = 24.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (now != null) Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${hhmm(now.start)} – ${hhmm(now.stop)}", fontSize = LucarneType.Caption, color = Color.White)
                    // barre de 80 dp : « reste 1 h 15 » doit tenir à côté des boutons (il était coupé en « reste 1 h »)
                    Spacer(Modifier.width(10.dp)); ProgressBar(now.progress(), Modifier.width(80.dp), Color.White, 3.dp)
                    remaining?.let { Spacer(Modifier.width(10.dp)); Text(it, fontSize = LucarneType.Caption, color = LucarneColors.Muted, maxLines = 1, softWrap = false) }
                }
            }
            Spacer(Modifier.width(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { buttons() }
        }
        return
    }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ChannelLogoTile(g.icon, g.title, 64.dp, 38.dp, dark)
            Spacer(Modifier.width(12.dp))
            Text(g.title, fontSize = LucarneType.Title, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1)
            Spacer(Modifier.width(12.dp)); LiveBadgeText()
            if (g.variants.size > 1) { Spacer(Modifier.width(8.dp)); OutlineBadge("×${g.variants.size}") }
            if (g.hasArchive) { Spacer(Modifier.width(8.dp)); OutlineBadge("↺ REPLAY", 11) }
            if (fav) { Spacer(Modifier.width(8.dp)); Text(FAV_ON, fontSize = LucarneType.TitleSmall, color = FavColor) }
        }
        Spacer(Modifier.height(6.dp))
        // le titre du programme passe sur 2 lignes plutôt que d'être coupé ; le résumé laisse alors sa place
        val title = now?.title ?: if (epg == null) " " else "Programme indisponible"
        val measurer = androidx.compose.ui.text.rememberTextMeasurer()
        val maxW = with(androidx.compose.ui.platform.LocalDensity.current) { 780.dp.roundToPx() }
        val twoLines = remember(title) { measurer.measure(title, androidx.compose.ui.text.TextStyle(fontSize = 34.sp, fontWeight = FontWeight.Normal, fontFamily = TitleFont),
            constraints = androidx.compose.ui.unit.Constraints(maxWidth = maxW)).lineCount > 1 }
        Text(title, fontSize = 34.sp, lineHeight = 39.sp, fontFamily = TitleFont, fontWeight = FontWeight.Normal, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 780.dp))
        Spacer(Modifier.height(6.dp))
        Row(Modifier.height(22.dp), verticalAlignment = Alignment.CenterVertically) {
            if (now != null) {
                Text("${hhmm(now.start)} – ${hhmm(now.stop)}", fontSize = LucarneType.BodyLarge, fontWeight = FontWeight.Medium, color = Color.White)
                Spacer(Modifier.width(12.dp)); ProgressBar(now.progress(), Modifier.width(150.dp), Color.White, 3.dp)
                remaining?.let { Spacer(Modifier.width(12.dp)); Text(it, fontSize = LucarneType.BodyLarge, color = Color.White.copy(alpha = 0.85f)) }
            }
        }
        if (!twoLines) {
            Spacer(Modifier.height(6.dp))
            Text(now?.description?.takeIf { it.isNotBlank() } ?: " ", fontSize = LucarneType.Body, lineHeight = 20.sp, color = Color.White.copy(alpha = 0.85f), maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 640.dp))
        }
        Spacer(Modifier.height(4.dp))
        Text(next?.let { "À suivre  ·  ${hhmm(it.start)}  ${it.title}" } ?: " ", fontSize = LucarneType.Label, color = LucarneColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { buttons() }
    }
}

/** Direct « À la une » : bandeau de la chaîne mise en avant, puis rangées de cartes de chaînes (une rangée entière visible). */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun LiveFeatured(repo: Repository, catalog: Repository.Catalog, shown: LiveGroup?, favs: Set<Int>, previewOn: Boolean,
                         header: @Composable (Boolean, FocusRequester) -> Unit, onFocusGroup: (LiveGroup) -> Unit, onPlay: (LiveGroup) -> Unit,
                         onMenu: (LiveGroup, FocusRequester) -> Unit) {
    val rows = remember(catalog, favs) {
        listOfNotNull(
            catalog.favLive(favs).takeIf { it.isNotEmpty() }?.let { "Favoris" to it.take(30) },
            catalog.liveFrench.takeIf { it.isNotEmpty() }?.let { "Chaînes françaises" to it.take(40) },
            catalog.sportGroups.takeIf { it.isNotEmpty() }?.let { "Sport" to it.take(30) },
        )
    }
    val client = repo.client
    val video = previewOn && client != null && shown != null
    val look = rememberBackLook(if (video) null else shown?.icon)
    val tint = look?.tint ?: LucarneColors.Bg
    val nav = rememberRowNav()
    val mainReq = remember { FocusRequester() }
    nav.hero = mainReq
    Box(Modifier.fillMaxSize()) {
        if (video && UiMode.preview) Img(shown!!.variants.firstNotNullOfOrNull { v -> UiMode.videoStill?.invoke(v.id) }, null, Modifier.fillMaxSize(), ContentScale.Crop)
        else if (video) ChannelPreview(client!!.liveUrl(shown!!.primary.id), Modifier.fillMaxSize(), fill = true)
        PageBackdrop(null, if (video) Color.Transparent else tint, bottomFrom = 0.38f, left = if (video) 0.85f else 0.9f)
        if (video) {
            val side = BakedGradient.horizontal(0f to LucarneColors.Bg.copy(alpha = 0.85f), 0.5f to LucarneColors.Bg.copy(alpha = 0.45f), 0.85f to Color.Transparent)
            val low = BakedGradient.vertical(0.35f to Color.Transparent, 0.62f to LucarneColors.Bg.copy(alpha = 0.9f), 1f to LucarneColors.Bg)
            Box(Modifier.fillMaxSize().drawBehind {
                drawBaked(side, size = androidx.compose.ui.geometry.Size(size.width * 0.85f, size.height), toX = 0.85f)
                drawBaked(low, topLeft = androidx.compose.ui.geometry.Offset(0f, size.height * 0.35f), size = androidx.compose.ui.geometry.Size(size.width, size.height * 0.65f), fromY = 0.35f)
            })
        }
        Column(Modifier.fillMaxSize().padding(top = TopInset)) {
            Box(Modifier.padding(horizontal = SafeH).height(258.dp).heroDown(nav)) { header(false, mainReq) }
            val density = androidx.compose.ui.platform.LocalDensity.current
            val spec = remember(density) { RowsBringIntoView(with(density) { 40.dp.toPx() }, with(density) { (SafeV + 44.dp).toPx() }) } // + nom et programme sous la carte
            val tvSpec = androidx.compose.foundation.gestures.LocalBringIntoViewSpec.current
            CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides spec) {
            Column(Modifier.fillMaxSize().clipToBounds().rowViewport(nav).verticalScroll(rememberScrollState())) {
            CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides tvSpec) {
                rows.forEachIndexed { r, (title, groups) ->
                    RowHeader(title, Modifier.padding(top = 0.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp), contentPadding = PaddingValues(start = SafeH, end = SafeH, top = 12.dp, bottom = 10.dp)) {
                        itemsIndexed(groups, key = { _, g -> g.key }) { i, g ->
                            val epg = rememberEpg(repo, g.epgVariant.id)
                            val now = epg?.nowEntry()
                            val me = remember { FocusRequester() }
                            ChannelCard(g.title, g.icon, now?.title, now?.progress(), Modifier.rowCell(nav, r, i).focusRequester(me).onFocusChanged { if (it.isFocused) onFocusGroup(g) },
                                number = g.primary.num.takeIf { it > 0 }, variants = g.variants.size, archive = g.hasArchive, favorite = g.variants.any { it.id in favs },
                                onLongClick = { onMenu(g, me) }) { onPlay(g) }
                        }
                    }
                }
                Spacer(Modifier.height(SafeV))
            }
            }
            }
        }
    }
}

/**
 * Direct « Liste », style streaming : colonne de gauche posée sur le fond (DIRECT,
 * Favoris, Récemment regardées, Récemment ajoutées, puis les dossiers des catégories), et à droite le titre de la catégorie
 * suivi de « › », puis des lignes larges : logo, nom (+ ♥), programme en cours dessous, horaires et barre fine à droite.
 * Plus de bandeau en haut : OK regarde, l'appui long ouvre les actions (depuis le début, replays, me prévenir, qualité…).
 * Le halo d'ambiance prend la couleur du logo de la chaîne en focus.
 */
@Composable
private fun LiveList(repo: Repository, catalog: Repository.Catalog, favs: Set<Int>,
                     onFocusGroup: (LiveGroup) -> Unit, onPlay: (LiveGroup, String, List<LiveChannel>) -> Unit,
                     onMenu: (LiveGroup, LiveChannel, String, List<LiveChannel>, FocusRequester) -> Unit, onView: (Int) -> Unit, grab: Boolean = false) {
    var cat by rememberSaveable { mutableStateOf(startCat(repo, catalog)) }
    val lastLive by repo.prefs.lastLive.collectAsState(initial = -1)
    val recent by repo.prefs.recentLive.collectAsState(initial = null)
    val backNav = LocalBackNav.current
    // l'historique bouge pendant qu'on regarde : « Récemment regardées » n'est relue qu'en y entrant (et à son premier chargement)
    val recentSnap = remember(cat, recent == null) { recent.orEmpty() }
    val groups = remember(catalog, cat, favs, recentSnap) { groupsFor(catalog, cat, favs, recentSnap) }
    val listReq = remember { SafeFocus() }
    val backReq = remember { SafeFocus() }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    var entered by remember { mutableStateOf(false) }
    var shownCat by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(cat) {
        val restored = shownCat == cat
        shownCat = cat
        // la chaîne qu'on vient de regarder, si elle est dans cette catégorie : la liste y revient (et le focus, à l'arrivée)
        val ll = repo.prefs.lastLive.first()
        val back = groups.indexOfFirst { g -> g.variants.any { it.id == ll } }
        if (restored) androidx.compose.runtime.withFrameNanos { }
        if (!restored || (back >= 0 && listState.layoutInfo.visibleItemsInfo.none { it.index == back })) listState.scrollToItem(maxOf(0, back - 3))
        if (!entered) {
            entered = true
            if (back >= 0 && (!backNav.inRail || grab)) {
                var n = 0
                while (backReq.orNull() == null && n++ < 30) kotlinx.coroutines.delay(16)
                backReq.orNull()?.let { runCatching { it.requestFocus() } }
            } else if (grab) {
                var n = 0
                while (listReq.orNull() == null && n++ < 30) kotlinx.coroutines.delay(16)
                listReq.orNull()?.let { runCatching { it.requestFocus() } }
            }
        }
    }
    val catTitle = when (cat) {
        CAT_ALL -> "Toutes les chaînes"; CAT_FAV -> "Favoris"; CAT_RECENT -> "Récemment regardées"; CAT_NEW -> "Récemment ajoutées"
        else -> catalog.liveColumnTitle(cat)?.let(::prettyCat) ?: "Chaînes"
    }
    Row(Modifier.fillMaxSize().padding(top = TopInset + 6.dp, start = SafeH, end = SafeH)) {
        CategoryColumn(repo, "live", catalog.liveColumn, cat, catalog.liveColumnCount, toRight = listReq, title = "Direct", header = { sel ->
            LiveFixedEntries(catalog, favs, cat, sel, !recent.isNullOrEmpty()) { cat = it }
        }) { cat = it }
        Spacer(Modifier.width(28.dp))
        Column(Modifier.weight(1f).fillMaxHeight()) {
            Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    Text(catTitle, fontSize = LucarneType.Headline, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false))
                    Text("  ›", fontSize = LucarneType.Headline, color = Color.White.copy(alpha = 0.6f))
                }
                Spacer(Modifier.width(16.dp))
                // changement de vue (aussi touche Menu ≡) : seul bouton de l'écran, discret
                if (io.lucarne.tv.data.Menu.GUIDE !in io.lucarne.tv.data.Menu.caches.collectAsState().value) KeyCap({ onView(2) }, Modifier.height(34.dp).width(120.dp), radius = 17.dp, scale = 1f) {
                    Text("Guide", fontSize = LucarneType.Label, fontWeight = FontWeight.Medium, maxLines = 1)
                }
                Spacer(Modifier.width(10.dp))
                KeyCap({ onView(0) }, Modifier.height(34.dp).width(132.dp), radius = 17.dp, scale = 1f) {
                    Text("À la une", fontSize = LucarneType.Label, fontWeight = FontWeight.Medium, maxLines = 1)
                }
            }
            Spacer(Modifier.height(10.dp))
            if (groups.isEmpty()) CenterMessage(when (cat) {
                CAT_FAV -> "Pas encore de favori · appui long sur une chaîne pour l'ajouter"
                CAT_RECENT -> "Aucune chaîne regardée pour l'instant"
                CAT_NEW -> "Le fournisseur n'indique pas de chaîne récente"
                else -> "Aucune chaîne dans cette catégorie"
            })
            else LazyColumn(Modifier.weight(1f).fillMaxWidth().fadeBottom(visible = { listState.canScrollForward }),
                state = listState, verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(top = 4.dp, bottom = SafeV, start = 4.dp, end = 4.dp)) {
                itemsIndexed(groups, key = { _, g -> g.key }) { index, g ->
                    val virtual = isVirtualCat(cat)
                    val ch = g.variants.firstOrNull { it.id in favs } ?: g.primary
                    val inCat = g.variants
                    // les listes virtuelles zappent dans toutes les chaînes (« récemment » n'est pas une catégorie du fournisseur)
                    val playCat = if (cat == CAT_RECENT || cat == CAT_NEW) CAT_ALL else cat
                    val rowReq = remember { FocusRequester() }
                    val isFirst by remember(index) { derivedStateOf { index == listState.firstVisibleItemIndex } }
                    LiveRow(repo, g, ch, inCat.size, g.variants.any { it.id in favs },
                        (if (isFirst) Modifier.safeFocus(listReq) else Modifier)
                            .then(if (g.variants.any { it.id == lastLive }) Modifier.safeFocus(backReq) else Modifier)
                            .focusRequester(rowReq).previewFocus("live:$index").onFocusChanged { if (it.isFocused) onFocusGroup(g) },
                        onLongClick = { onMenu(g, ch, playCat, inCat, rowReq) }) { onPlay(g, playCat, inCat) }
                }
            }
        }
    }
}

@OptIn(androidx.tv.material3.ExperimentalTvMaterial3Api::class)
@Composable
private fun LiveRow(repo: Repository, g: LiveGroup, ch: LiveChannel, variants: Int, fav: Boolean, modifier: Modifier, onLongClick: () -> Unit, onClick: () -> Unit) {
    val epg = rememberEpg(repo, g.epgVariant.id, 350)
    val now = epg?.nowEntry()
    val logo = g.icon ?: ch.icon
    val dark = rememberDarkLogo(logo)
    val shape = RoundedCornerShape(12.dp)
    androidx.tv.material3.Surface(onClick = onClick, onLongClick = onLongClick, modifier = modifier.fillMaxWidth().height(64.dp).ambientOnFocus(logo),
        shape = androidx.tv.material3.ClickableSurfaceDefaults.shape(shape),
        colors = androidx.tv.material3.ClickableSurfaceDefaults.colors(containerColor = Color.White.copy(alpha = 0.06f),
            focusedContainerColor = Color.White.copy(alpha = 0.20f), contentColor = Color.White, focusedContentColor = Color.White),
        scale = androidx.tv.material3.ClickableSurfaceDefaults.scale(focusedScale = if (Gpu.sobre) 1f else 1.012f),
        border = androidx.tv.material3.ClickableSurfaceDefaults.border(border = androidx.tv.material3.Border(androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = 0.06f)), shape = shape),
            focusedBorder = androidx.tv.material3.Border(androidx.compose.foundation.BorderStroke(2.dp, Color.White.copy(alpha = 0.92f)), shape = shape)),
    ) {
        Row(Modifier.fillMaxSize().padding(start = 16.dp, end = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(64.dp, 40.dp).let { if (dark) it.background(Color(0xFFF3EFE6), RoundedCornerShape(7.dp)) else it }, contentAlignment = Alignment.Center) {
                var failed by remember(logo) { mutableStateOf(logo == null) }
                if (failed) Text(g.title.take(3).uppercase(), fontSize = LucarneType.Label, fontWeight = FontWeight.Bold, color = if (dark) LucarneColors.Bg else Color.White)
                if (logo != null) Img(logo, g.title, Modifier.fillMaxSize().padding(3.dp), contentScale = ContentScale.Fit, onFailed = { failed = true })
            }
            Spacer(Modifier.width(18.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(g.title, fontSize = LucarneType.TitleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (fav) { Spacer(Modifier.width(8.dp)); Text(FAV_ON, fontSize = LucarneType.Label, color = Color.White.copy(alpha = 0.75f)) }
                    if (g.hasArchive) { Spacer(Modifier.width(8.dp)); Text("↺", fontSize = LucarneType.Label, fontWeight = FontWeight.Bold, color = Color.White.copy(alpha = 0.6f)) }
                    if (variants > 1) { Spacer(Modifier.width(10.dp)); Text("$variants versions", fontSize = LucarneType.Caption, color = LucarneColors.Muted, maxLines = 1) }
                }
                // sans programme : rien (le nom seul, centré verticalement), plutôt que « Pas d'information » à chaque ligne
                if (now != null) Text(now.title, fontSize = LucarneType.Body, color = LucarneColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (now != null) {
                Spacer(Modifier.width(18.dp))
                Column(Modifier.width(132.dp), horizontalAlignment = Alignment.End) {
                    Text("${hhmm(now.start)} – ${hhmm(now.stop)}", fontSize = LucarneType.Body, color = Color.White.copy(alpha = 0.78f), maxLines = 1, softWrap = false)
                    Spacer(Modifier.height(7.dp))
                    ProgressBar(now.progress(), Modifier.fillMaxWidth(), Color.White, 3.dp)
                }
            }
        }
    }
}

/** Lignes de la fenêtre de choix d'une chaîne : la qualité en titre, la catégorie seulement si elle diffère d'une version à l'autre. */
fun liveOptions(catalog: Repository.Catalog, variants: List<LiveChannel>): List<PickOption> {
    val multiCat = variants.map { catalog.liveCat(it) }.distinct().size > 1
    return variants.map { ch ->
        val from = catalog.liveCategoryName[ch.categoryId]
        val q = io.lucarne.tv.data.Grouping.clearLabel(ch.name, from)
        val cat = catalog.liveMergedName[catalog.liveCat(ch)]?.let(::prettyCat)
        PickOption(ch.id, q, listOfNotNull(if (multiCat) cat else null, if (ch.hasArchive) "↺ replay" else null).joinToString("  ·  ").ifBlank { null },
            old = io.lucarne.tv.data.Grouping.label(ch.name, null, io.lucarne.tv.data.Grouping.channel(ch.name).first.substringBefore(" · ")))
    }
}

/** « Monter » et « Descendre » d'une chaîne parmi les favoris. */
fun favMoves(catalog: Repository.Catalog, favs: Set<Int>, g: LiveGroup): List<Pair<String, Int>> {
    val l = catalog.favLive(favs); val i = l.indexOfFirst { it.key == g.key }
    return if (i < 0) emptyList() else listOfNotNull(if (i > 0) "Monter dans mes favoris" to -1 else null, if (i < l.lastIndex) "Descendre dans mes favoris" to 1 else null)
}


/** Nombre aligné à droite dans une ligne de catégorie. */
@Composable
fun CountText(n: Int) {
    Text(if (n >= 1000) "%,d".format(n).replace(',', ' ') else n.toString(), fontSize = LucarneType.Caption, color = LucarneColors.Muted)
}

@Composable
fun ProgressBar(progress: Float, modifier: Modifier = Modifier, color: Color = Color.White, height: androidx.compose.ui.unit.Dp = 4.dp) {
    Box(modifier.height(height).background(Color.White.copy(alpha = 0.26f), RoundedCornerShape(height / 2))) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(progress.coerceIn(0.01f, 1f)).background(color, RoundedCornerShape(height / 2)))
    }
}

/** Fondu en haut d'une liste qui défile sous un titre : la ligne à moitié coupée s'efface au lieu de coller au titre. */
fun Modifier.fadeTop(background: Color = LucarneColors.Bg, height: androidx.compose.ui.unit.Dp = 22.dp, visible: () -> Boolean = { true }): Modifier =
    if (!Gpu.sobre) this.fadeMask(top = height, bottom = null, topVisible = visible, bottomVisible = { false })
    else this.drawWithContent {
        drawContent()
        // seulement quand la liste a défilé : en haut de liste, le fondu recouvrait le cadre du 1er élément (TF1)
        if (!visible()) return@drawWithContent
        val h = height.toPx()
        drawRect(Brush.verticalGradient(0f to background, 1f to background.copy(alpha = 0f), startY = 0f, endY = h),
            size = androidx.compose.ui.geometry.Size(size.width, h))
    }

fun Modifier.fadeEdges(topHeight: androidx.compose.ui.unit.Dp = 22.dp, bottomHeight: androidx.compose.ui.unit.Dp = 70.dp,
                       topVisible: () -> Boolean = { true }, bottomVisible: () -> Boolean = { true }): Modifier =
    if (!Gpu.sobre) this.fadeMask(top = topHeight, bottom = bottomHeight, topVisible = topVisible, bottomVisible = bottomVisible)
    else this.fadeTop(height = topHeight, visible = topVisible).fadeBottom(height = bottomHeight, visible = bottomVisible)

/** Fondu en bas d'une liste qui continue : la rangée coupée par le bord de l'écran s'efface (aperçu volontaire). */
fun Modifier.fadeBottom(background: Color = LucarneColors.Bg, height: androidx.compose.ui.unit.Dp = 70.dp, visible: () -> Boolean = { true }): Modifier =
    if (!Gpu.sobre) this.fadeMask(top = null, bottom = height, topVisible = { false }, bottomVisible = visible)
    else this.drawWithContent {
        drawContent()
        if (!visible()) return@drawWithContent
        val h = height.toPx()
        drawRect(Brush.verticalGradient(0f to background.copy(alpha = 0f), 1f to background, startY = size.height - h, endY = size.height),
            topLeft = androidx.compose.ui.geometry.Offset(0f, size.height - h), size = androidx.compose.ui.geometry.Size(size.width, h))
    }

private fun Modifier.fadeMask(top: androidx.compose.ui.unit.Dp?, bottom: androidx.compose.ui.unit.Dp?, topVisible: () -> Boolean, bottomVisible: () -> Boolean): Modifier = this
    .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        if (top != null && topVisible()) {
            val h = top.toPx()
            drawRect(Brush.verticalGradient(0f to Color.Transparent, 1f to Color.Black, startY = 0f, endY = h),
                size = androidx.compose.ui.geometry.Size(size.width, h), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
        }
        if (bottom != null && bottomVisible()) {
            val h = bottom.toPx()
            drawRect(Brush.verticalGradient(0f to Color.Black, 1f to Color.Transparent, startY = size.height - h, endY = size.height),
                topLeft = androidx.compose.ui.geometry.Offset(0f, size.height - h), size = androidx.compose.ui.geometry.Size(size.width, h),
                blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
        }
    }

/** Couleur réelle du panneau de droite (verre 7 % sur le fond) : sert au fondu du haut de sa liste. */
private val PanelColor = LucarneColors.Panel


