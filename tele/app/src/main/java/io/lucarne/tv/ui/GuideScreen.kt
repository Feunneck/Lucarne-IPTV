package io.lucarne.tv.ui

import androidx.compose.foundation.lazy.itemsIndexed

import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.key.type

import androidx.compose.ui.input.key.onPreviewKeyEvent

import androidx.compose.foundation.background
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.layout.layout
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.*
import io.lucarne.tv.data.EpgEntry
import io.lucarne.tv.data.LiveChannel
import io.lucarne.tv.data.LiveGroup
import io.lucarne.tv.data.Repository
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private const val DP_PER_MIN = 4f          // 4 dp par minute → 30 min = 120 dp
private val CHANNEL_W = 168.dp
private val ROW_H = 46.dp

/** Cases du Guide (style gris anthracite) : à venir, en cours (un peu plus clair), passées (plus sombres, texte atténué). */
// style streaming : cases en verre translucide (le halo d'ambiance passe au travers), la case en cours nettement plus claire
private val CellBg = Color.White.copy(alpha = 0.07f)
private val CellNow = Color.White.copy(alpha = 0.22f)
private val CellPast = Color.White.copy(alpha = 0.035f)
private val CellEmpty = Color.White.copy(alpha = 0.014f)

private val COL_W = 310.dp

@OptIn(ExperimentalTvMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun GuideScreen(repo: Repository, catalog: Repository.Catalog, onPlayLive: (Int, String) -> Unit, onPlayTimeshift: (Int, Long, Int) -> Unit,
                /** Style streaming : vue « Guide » du Direct (l'écran gère alors ses marges, sous la capsule). */
                inLive: Boolean = false,
                /** Changer de vue du Direct : 0 = « À la une », 1 = « Liste » (boutons en haut à droite) ; null dans l'onglet Guide. */
                onView: ((Int) -> Unit)? = null,
                /** Ouvert depuis une autre vue du Direct : le focus va dans la grille (programme en cours de la 1re chaîne). */
                grab: Boolean = false) {
    val favs by repo.prefs.favLive.collectAsState(initial = emptySet())
    val recent by repo.prefs.recentLive.collectAsState(initial = null)
    val lastLive by repo.prefs.lastLive.collectAsState(initial = -1)
    var cat by rememberSaveable { mutableStateOf(startCat(repo, catalog)) }
    var selected by remember { mutableStateOf<Pair<LiveChannel, EpgEntry>?>(null) }
    // programme sous le curseur : lu seulement par l'aperçu du haut (bouger dans la grille ne la recompose pas)
    val hovered = remember { mutableStateOf<Triple<LiveGroup, EpgEntry?, Long>?>(null) }

    val recentSnap = remember(cat, recent == null) { recent.orEmpty() }
    val groups = remember(catalog, cat, favs, recentSnap) { groupsFor(catalog, cat, favs, recentSnap).take(400) }
    val playCat = if (cat == CAT_RECENT || cat == CAT_NEW) CAT_ALL else cat
    // Début de la grille : demi-heure en cours moins 30 min
    // ou le moment choisi en tête : ce soir, demain, les jours suivants
    var demi by remember { mutableLongStateOf(System.currentTimeMillis() / 1_800_000) }   // relus à chaque demi-heure : « Ce soir » et « Demain » restent justes
    val moments = remember(demi) { GuideJours.liste(System.currentTimeMillis() / 1000) }
    var moment by remember { mutableStateOf(moments[if (UiMode.preview && UiMode.focus == "moment") 2 else 0]) }
    val enDirect = moment.debut == 0L
    val origin = remember(moment) { moment.debut.takeIf { it > 0 } ?: run { val n = System.currentTimeMillis() / 1000; (n - n % 1800) - 1800 } }
    val windowMin = moment.minutes
    // curseur horaire : Haut / Bas visent la case de la ligne voisine qui contient cette heure
    val nav = remember { GuideNav(System.currentTimeMillis() / 1000) }
    val hScroll = rememberScrollState()
    var gridFocused by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val menu = LocalActionMenu.current
    val reminders = rememberReminders(repo)   // cloche sur les émissions avec un rappel (une fois ou récurrent)
    val density = LocalDensity.current
    var nowSec by remember { mutableLongStateOf(System.currentTimeMillis() / 1000) }
    // calé sur le changement de minute (l'heure affichée en tête du Guide retardait jusqu'à 30 s)
    LaunchedEffect(Unit) { while (true) { delay(60_000 - System.currentTimeMillis() % 60_000 + 50); nowSec = System.currentTimeMillis() / 1000; demi = nowSec / 1800 } }
    val nowX = ((nowSec - origin) / 60f * DP_PER_MIN).dp
    fun goNow() = scope.launch {
        nav.cursor = System.currentTimeMillis() / 1000
        val x = with(density) { (nowX - 60.dp).coerceAtLeast(0.dp).roundToPx() }
        if (UiMode.preview) hScroll.scrollTo(x) else hScroll.animateScrollTo(x)
    }
    val premier = remember { booleanArrayOf(true) }
    LaunchedEffect(moment) {
        nav.left = if (enDirect) 0L else origin
        if (premier[0]) { premier[0] = false; return@LaunchedEffect }   // l'ouverture se place elle-même, plus bas
        hovered.value = null
        if (enDirect) goNow() else { nav.cursor = origin + 900; hScroll.scrollTo(0) }
    }
    // la chaîne en lecture (la dernière regardée) : ▶ devant son nom, et l'aperçu en attendant un programme sous le curseur
    val playing = remember(catalog, lastLive) { catalog.liveGroupById[lastLive] }
    val entryCell = remember { SafeFocus() }
    val backNavG = LocalBackNav.current
    DisposableEffect(Unit) { backNavG.downFocus = entryCell; onDispose { if (backNavG.downFocus === entryCell) backNavG.downFocus = null } }

    val rows = androidx.compose.foundation.lazy.rememberLazyListState()
    Row(Modifier.fillMaxSize().then(if (inLive) Modifier.padding(top = TopInset + 6.dp, start = SafeH, end = SafeH) else Modifier)) {
        Box(Modifier.width(if (gridFocused) 0.dp else COL_W).clipToBounds().onPreviewKeyEvent { ev ->
            if (ev.type != androidx.compose.ui.input.key.KeyEventType.KeyDown || ev.nativeKeyEvent.keyCode != android.view.KeyEvent.KEYCODE_DPAD_RIGHT) false
            else {
                // la ligne quittée si elle est encore à l'écran, sinon la 1re ligne entièrement visible
                val r = rows.firstVisibleItemIndex + if (rows.firstVisibleItemScrollOffset > 0) 1 else 0
                val seen = rows.layoutInfo.visibleItemsInfo.any { it.index == nav.lastRow }
                (seen && nav.focusRow(nav.lastRow)) || nav.focusRow(r) || nav.focusRow(rows.firstVisibleItemIndex) || nav.focusChannel(r)
            }
        }) {
        CategoryColumn(repo, "live", catalog.liveColumn, cat, catalog.liveColumnCount, title = if (inLive) "Direct" else "Guide", width = COL_W, header = { sel ->
            LiveFixedEntries(catalog, favs, cat, sel, !recent.isNullOrEmpty()) { cat = it }
        }) { cat = it }
        }
        Spacer(Modifier.width(if (gridFocused) 0.dp else 24.dp))
    Column(Modifier.weight(1f).fillMaxHeight().onFocusChanged { gridFocused = it.hasFocus }) {
        // ---------- aperçu de la chaîne et du programme sous le curseur ----------
        Isolated { GuidePreview(repo, hovered.value, playing, nowSec, onNow = { goNow() }, onView = onView) }
        // où l'on est : catégorie, nombre de chaînes et position dans la liste (la colonne des catégories se replie dans la grille)
        val here by remember(groups) { derivedStateOf { (rows.firstVisibleItemIndex + 1).coerceAtMost(groups.size.coerceAtLeast(1)) } }
        val catTitle = when (cat) { CAT_ALL -> "Toutes les chaînes"; CAT_FAV -> "Favoris"; CAT_RECENT -> "Récemment regardées"; CAT_NEW -> "Récemment ajoutées"
            else -> catalog.liveColumnTitle(cat)?.let { prettyCat(it) } ?: "" }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 6.dp, start = 4.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(catTitle, fontSize = LucarneType.Label, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, softWrap = false)
            val realTotal = if (cat == CAT_ALL) catalog.liveGroups.size else groups.size
            Text("  ·  " + (if (realTotal > groups.size) "${fmtCount(groups.size)} affichées sur ${fmtCount(realTotal)}" else fmtCount(realTotal)) + (if (cat == CAT_ALL && realTotal <= groups.size) "" else " chaînes"), fontSize = LucarneType.Label, color = LucarneColors.Muted, maxLines = 1)
            // le moment affiché : Haut depuis la première chaîne, puis Gauche et Droite
            LazyRow(Modifier.weight(1f).padding(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                itemsIndexed(moments, key = { _, m -> m.nom }) { i, m ->
                    MomentPill(m.nom, m.debut == moment.debut, onDown = { nav.focusRow(rows.firstVisibleItemIndex) || nav.focusChannel(rows.firstVisibleItemIndex) },
                        onLeave = { gridFocused = false; backNavG.focusCategory?.invoke() }, first = i == 0) { moment = m }
                }
            }
            if (groups.size > 8 && realTotal <= groups.size) Isolated { Text("$here / ${groups.size}", fontSize = LucarneType.Label, fontWeight = FontWeight.Medium, color = Color.White.copy(alpha = 0.7f), maxLines = 1) }
        }

        // ---------- en-tête horaire : la date et l'heure dans la colonne des chaînes, puis l'échelle ----------
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(dayFr(if (enDirect) nowSec else origin), fontSize = LucarneType.Label, fontWeight = FontWeight.Medium, color = Color.White.copy(alpha = 0.85f), maxLines = 1,
                modifier = Modifier.width(CHANNEL_W + 6.dp).padding(start = 4.dp))
            // repère à moitié sorti à gauche (grille défilée) : effacé en fondu plutôt que coupé net
            Box(Modifier.horizontalScroll(hScroll)) {
                Row {
                    for (i in 0 until windowMin / 30) {
                        val x = (i * 30 * DP_PER_MIN).dp
                        // la pastille de l'heure actuelle recouvrait le repère voisin (« 16:00 ») : on masque ce repère
                        val hidden = enDirect && (x - nowX).value in -72f..30f   // étiquette (~45 dp) qui toucherait la pastille (de −21 à +30 dp autour de maintenant)
                        Text(if (hidden) "" else hhmm(origin + i * 1800L), fontSize = LucarneType.Label, fontWeight = FontWeight.Medium, color = Color.White.copy(alpha = 0.8f),
                            modifier = Modifier.width((30 * DP_PER_MIN).dp).graphicsLayer { alpha = if (x.toPx() < hScroll.value - 2f) 0f else 1f }.padding(start = 4.dp))
                    }
                }
                // repère « maintenant » sur l'échelle
                if (enDirect) Text(hhmm(nowSec), fontSize = LucarneType.Caption, fontWeight = FontWeight.Bold, color = Color.White,
                    modifier = Modifier.offset(x = nowX - 21.dp).background(LucarneColors.Live, RoundedCornerShape(6.dp)).padding(horizontal = 6.dp))
            }
        }
        Spacer(Modifier.height(6.dp))

        if (groups.isEmpty()) { CenterMessage("Aucune chaîne dans cette catégorie"); return@Column }

        // la ligne sélectionnée reste hors des fondus (et de la marge de sécurité du bas)
        CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides rememberEdgeIntoView(26.dp, 60.dp)) {
        LazyColumn(Modifier.weight(1f).fadeEdges(bottomHeight = 56.dp, topVisible = { rows.canScrollBackward }, bottomVisible = { rows.canScrollForward }),
            state = rows, verticalArrangement = Arrangement.spacedBy(4.dp), contentPadding = PaddingValues(top = 2.dp, bottom = SafeV)) {
            itemsIndexed(groups, key = { _, it -> it.key }) { rowIndex, g ->
                val ch = g.epgVariant
                var epg by remember(ch.id) { mutableStateOf<List<EpgEntry>?>(null) }
                LoadEffect(ch.id) { pause(300); epg = repo.fullEpg(ch.id).ifEmpty { repo.epg(ch.id) } }
                if (UiMode.preview && UiMode.focus == "sheet" && rowIndex == 0 && selected == null)
                    epg?.nowEntry()?.let { e -> SideEffect { selected = g.primary to e } }
                CompositionLocalProvider(LocalGuideRow provides (nav to rowIndex)) {
                Row(Modifier.height(ROW_H).onFocusChanged { if (it.hasFocus) nav.lastRow = rowIndex }.onPreviewKeyEvent { ev -> nav.key(rowIndex, ev, nowSec) }, verticalAlignment = Alignment.CenterVertically) {
                    // chaîne (style streaming) : ▶ si elle est en lecture, logo (tuile claire s'il est sombre), nom, ♥ si favorite
                    val dark = rememberDarkLogo(g.icon)
                    val isPlaying = playing?.key == g.key
                    // la chaîne est sélectionnable : Retour depuis une émission y amène, OK la lance,
                    // Retour depuis elle mène aux catégories
                    val chReq = remember { FocusRequester() }
                    var chFocused by remember { mutableStateOf(false) }
                    var chLong by remember { mutableStateOf(false) }
                    DisposableEffect(rowIndex) { nav.channels[rowIndex] = chReq; onDispose { if (nav.channels[rowIndex] === chReq) nav.channels.remove(rowIndex) } }
                    Row(Modifier.width(CHANNEL_W).fillMaxHeight().focusRequester(chReq).onFocusChanged { chFocused = it.isFocused; if (it.isFocused) nav.chRow = rowIndex else if (nav.chRow == rowIndex) nav.chRow = -1; if (it.isFocused) hovered.value = Triple(g, epg?.nowEntry(), nowSec) }
                        .onKeyEvent { ev ->
                            when (ev.nativeKeyEvent.keyCode) {
                                android.view.KeyEvent.KEYCODE_BACK, android.view.KeyEvent.KEYCODE_DPAD_LEFT -> {   // (Gauche : la colonne repliée n'est plus « à gauche » pour la recherche de focus)
                                    if (ev.type == androidx.compose.ui.input.key.KeyEventType.KeyUp) {
                                        // le relâchement de la touche Gauche qui vient d'amener ici ne doit pas repartir aux catégories
                                        if (ev.nativeKeyEvent.keyCode == android.view.KeyEvent.KEYCODE_DPAD_LEFT && nav.skipLeftUp) nav.skipLeftUp = false
                                        else { gridFocused = false; backNavG.focusCategory?.invoke() } }; true }
                                android.view.KeyEvent.KEYCODE_DPAD_CENTER, android.view.KeyEvent.KEYCODE_ENTER -> {
                                    // OK : lance la chaîne (au relâchement) ; appui LONG : menu de la chaîne, sans la lancer
                                    if (ev.type == androidx.compose.ui.input.key.KeyEventType.KeyDown) {
                                        if (ev.nativeKeyEvent.repeatCount == 0) chLong = false
                                        else if (!chLong) { chLong = true
                                            val fav = g.variants.any { it.id in favs }
                                            val arch = g.variants.firstOrNull { it.hasArchive }
                                            val now = epg?.nowEntry()
                                            menu(MenuSpec(g.title, null, listOfNotNull(
                                                MenuAction("Regarder") { scope.launch { GuideReturn.pending = true; onPlayLive(rememberedLiveId(repo, catalog, g), playCat) } },
                                                if (arch != null && now != null) MenuAction("↺ Regarder depuis le début", "L'émission en cours, depuis son début") { onPlayTimeshift(arch.id, now.start, ((now.stop - now.start) / 60).toInt().coerceAtLeast(1)) } else null,
                                                if (fav) MenuAction("Retirer des favoris") { scope.launch { g.variants.filter { it.id in favs }.forEach { repo.prefs.toggleFavLive(it.id) } } }
                                                else MenuAction("Ajouter aux favoris", "Elle apparaîtra dans la rangée Favoris et sur l'accueil") { scope.launch { repo.prefs.toggleFavLive(g.primary.id) } },
                                            ), back = chReq)) }
                                    }
                                    else if (ev.type == androidx.compose.ui.input.key.KeyEventType.KeyUp && !chLong) scope.launch { GuideReturn.pending = true; onPlayLive(rememberedLiveId(repo, catalog, g), playCat) }
                                    true }
                                else -> false
                            }
                        }.focusable()
                        .background(if (chFocused) Color.White else Color.White.copy(alpha = if (isPlaying) 0.12f else 0.06f), RoundedCornerShape(10.dp))
                        .padding(start = 6.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        val chFg = if (chFocused) LucarneColors.Bg else Color.White
                        Text(if (isPlaying) "▶" else "", fontSize = LucarneType.Caption, color = chFg, modifier = Modifier.width(16.dp))
                        // au focus (fond blanc) : tuile sombre, sinon un logo blanc disparaît
                        Box(Modifier.size(44.dp, 30.dp).let { if (chFocused && !dark) it.background(LucarneColors.Bg, RoundedCornerShape(5.dp)) else if (dark) it.background(Color(0xFFF3EFE6), RoundedCornerShape(5.dp)) else it }, contentAlignment = Alignment.Center) {
                            if (g.icon != null) Img(g.icon, g.title, Modifier.fillMaxSize().padding(2.dp), contentScale = androidx.compose.ui.layout.ContentScale.Fit)
                            else Text(g.title.take(3).uppercase(), fontSize = LucarneType.Caption, fontWeight = FontWeight.Bold)
                        }
                        Spacer(Modifier.width(9.dp))
                        Text(g.title, fontSize = LucarneType.Caption, fontWeight = FontWeight.SemiBold, lineHeight = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, color = chFg, modifier = Modifier.weight(1f))
                        if (g.variants.any { it.id in favs }) Text(FAV_ON, fontSize = LucarneType.Caption, color = Color.White.copy(alpha = 0.6f))
                    }
                    Spacer(Modifier.width(6.dp))
                    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides GuideBringIntoView) {
                    Box(Modifier.horizontalScroll(hScroll).fillMaxHeight()) {
                        // pas d'espacement entre les cases : il s'additionnait et décalait les programmes par rapport à l'échelle.
                        // Toutes les lignes ont la même largeur (8 h) : une ligne plus courte (en chargement, guide incomplet)
                        // abaissait le défilement maximal partagé et ramenait toute la grille vers la gauche en descendant.
                        Row(Modifier.fillMaxHeight().width((windowMin * DP_PER_MIN).dp)) {
                            val list = epg
                            val calc = remember(list, origin) {
                                if (list == null) null else {
                                    val iw = list.filter { it.stop > origin && it.start < origin + windowMin * 60 }
                                    val sorted = iw.sortedBy { it.start }
                                    val nextStarts = LongArray(sorted.size)
                                    for (i in sorted.indices.reversed()) {
                                        nextStarts[i] = if (i == sorted.size - 1) Long.MAX_VALUE else if (sorted[i + 1].start > sorted[i].start) sorted[i + 1].start else nextStarts[i + 1]
                                    }
                                    // émissions de la ligne, avec leurs bornes affichées (le début annoncé du suivant fait foi)
                                    val sg = ArrayList<Triple<EpgEntry, Long, Long>>()
                                    var cur = origin
                                    for ((idx, e) in sorted.withIndex()) {
                                        val s0 = maxOf(e.start, origin, cur); val st0 = minOf(e.stop, nextStarts[idx], origin + windowMin * 60)
                                        if (st0 - s0 < 60) continue
                                        sg += Triple(e, s0, st0); cur = st0
                                    }
                                    Triple(iw, sg as List<Triple<EpgEntry, Long, Long>>, GuideDilation.widths(sg.map { (it.third - it.second) / 60f * DP_PER_MIN }))
                                }
                            }
                            val inWindow = calc?.first
                            when {
                                list == null -> Box(Modifier.width(400.dp).fillMaxHeight(), contentAlignment = Alignment.CenterStart) { Text("…", color = LucarneColors.Muted) }
                                inWindow.isNullOrEmpty() -> EmptyCells(origin, origin + windowMin * 60, origin, "Aucune info",
                                    onFocus = { hovered.value = Triple(g, null, nowSec) }, tags = if (io.lucarne.tv.ui.UiMode.preview) listOf("guide:$rowIndex:0", "guide:$rowIndex:now") else emptyList()) { onPlayLive(g.primary.id, playCat) }
                                else -> {
                                    var cursor = origin
                                    var shown = 0
                                    val segs = calc!!.second
                                    val widths = calc.third
                                    var xdp = 0f   // début de la case suivante dans la ligne (dp), pour garder le titre collé au bord gauche
                                    for ((k, seg) in segs.withIndex()) {
                                        val (e, s, st) = seg
                                        // trou dans le guide du fournisseur : une case vide focalisable (à 30 min et plus), pour que
                                        // Haut / Bas restent à la même heure au lieu de sauter vers la case la plus proche
                                        if (s - cursor >= 1800) { EmptyCells(cursor, s, origin, "Aucune info",
                                            onFocus = { hovered.value = Triple(g, null, nowSec) }) { onPlayLive(g.primary.id, playCat) }
                                            xdp += (s - cursor) / 60f * DP_PER_MIN }
                                        else if (s > cursor) { Spacer(Modifier.width(((s - cursor) / 60f * DP_PER_MIN).dp)); xdp += (s - cursor) / 60f * DP_PER_MIN }
                                        val w = widths[k].dp
                                        val cellX = xdp
                                        xdp += widths[k]
                                        val rem = if (e.start > nowSec) reminderFor(repo, g.primary.id, e) else null
                                        val isNow = nowSec in e.start until e.stop
                                        ProgramCell(e.start, e.title, w, stop = e.stop, now = isNow, past = e.stop <= nowSec, span = s to st,
                                            bell = rem != null && reminders.covering(rem) != null,
                                            tags = if (io.lucarne.tv.ui.UiMode.preview) listOfNotNull("guide:$rowIndex:${shown++}", if (isNow) "guide:$rowIndex:now" else null) else { shown++; emptyList() },
                                            entry = if (rowIndex == 0 && (if (enDirect) isNow else k == 0)) entryCell else null,
                                            // émission à venir : appui long → « Me prévenir » / « Retirer le rappel »
                                            // programme en cours : appui long = sa fiche (OK lance la chaîne)
                                            onLongClick = if (isNow) ({ _: FocusRequester -> selected = g.primary to e }) else rem?.let { r -> { back: FocusRequester -> menu(MenuSpec(e.title, "${g.title} · ${dateFr(e.start)} à ${hhmm(e.start)}",
                                                reminderActions(repo, scope, r, reminders.covering(r)) + MenuAction("Regarder la chaîne maintenant") { onPlayLive(g.primary.id, playCat) }, back = back)) } },
                                            replay = e.stop <= nowSec && (e.hasArchive || ch.hasArchive),
                                            scroll = hScroll, x0 = cellX.dp,
                                            onFocus = { hovered.value = Triple(g, e, nowSec) }) {
                                            if (isNow) scope.launch { GuideReturn.pending = true; onPlayLive(rememberedLiveId(repo, catalog, g), playCat) } else selected = g.primary to e
                                        }
                                        cursor = st
                                    }
                                    // fin du guide avant la fin de la fenêtre (souvent vers 1 h du matin) : même chose
                                    val end = origin + windowMin * 60
                                    if (end - cursor >= 1800) EmptyCells(cursor, end, origin, "Aucune info",
                                        onFocus = { hovered.value = Triple(g, null, nowSec) }) { onPlayLive(g.primary.id, playCat) }
                                }
                            }
                        }
                        // ligne « maintenant » : rouge, fine
                        if (enDirect) Box(Modifier.offset(x = nowX).width(1.dp).fillMaxHeight().background(LucarneColors.Live.copy(alpha = 0.55f)))   // fin et translucide : le texte des cases reste lisible
                    }
                    }
                }
                }
            }
        }
        }
    }
    }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, ev ->
            if (ev == androidx.lifecycle.Lifecycle.Event.ON_RESUME && GuideReturn.pending) scope.launch {
                GuideReturn.pending = false
                val ll = repo.prefs.lastLive.first()
                val pk = catalog.liveGroupById[ll]?.key
                val idx = groups.indexOfFirst { it.key == pk }.coerceAtLeast(0)
                delay(150)
                nav.anyFocus = false; var n = 0
                while (!nav.anyFocus && n++ < 80) { nav.focusRow(idx); delay(25) }
                runCatching { android.util.Log.i("Lucarne", "focus : guide au retour du lecteur, ligne $idx, pris=${nav.anyFocus}") }
            }
        }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs) }
    }
    // première ouverture : la grille démarre sur l'heure actuelle
    LaunchedEffect(Unit) {
        pause(50); goNow()
        if (grab) { var n = 0; while (!nav.focusRow(0) && n++ < 40) delay(25) }
        else if (GuideReturn.pending || !backNavG.inRail) {
            GuideReturn.pending = false
            // la chaîne regardée, relue dans les préférences (l'état « playing » n'est pas encore chargé à ce moment-là)
            val ll = repo.prefs.lastLive.first()
            val pk = catalog.liveGroupById[ll]?.key
            val idx = groups.indexOfFirst { it.key == pk }
            runCatching { android.util.Log.i("Lucarne", "focus : guide, retour du lecteur=${GuideReturn.pending}, ligne $idx") }
            // jusqu'à 2 s : l'écran d'accueil redonne le focus à la capsule au retour, on le reprend tant qu'aucune case ne l'a
            if (idx >= 0) { nav.anyFocus = false; var n = 0; while (!nav.anyFocus && n++ < 80) { nav.focusRow(idx); delay(25) }
                runCatching { android.util.Log.i("Lucarne", "focus : guide, ligne $idx, pris=${nav.anyFocus} après $n essais") } }
        }
    }

    // Fiche programme
    selected?.let { (ch, e) ->
        val g = catalog.liveGroupById[ch.id]
        val sheetFirst = remember { FocusRequester() }
        LaunchedEffect(e) { delay(80); runCatching { sheetFirst.requestFocus() } }
        // ouverte par un appui long sur OK : son relâchement ne doit pas « cliquer » le 1er bouton (la chaîne se lançait toute seule)
        val sheetGuard = remember(e) { OkGuard(android.os.SystemClock.uptimeMillis()) }
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)), contentAlignment = Alignment.Center) {
            Column(Modifier.onPreviewKeyEvent { sheetGuard.swallow(it.nativeKeyEvent) }.backCloses { selected = null }.trapFocus().width(600.dp).glass(RoundedCornerShape(20.dp), alpha = 0.97f).padding(26.dp)) {
                val nowS = System.currentTimeMillis() / 1000
                val live = nowS in e.start until e.stop
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ChannelLogoTile(g?.icon ?: ch.icon, g?.title ?: ch.name, 64.dp, 40.dp, rememberDarkLogo(g?.icon ?: ch.icon), 8.dp)
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(g?.title ?: ch.name, fontSize = LucarneType.Body, fontWeight = FontWeight.SemiBold, color = LucarneColors.Accent2)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("${dateFr(e.start)}  ·  ${hhmm(e.start)} – ${hhmm(e.stop)}", fontSize = LucarneType.Label, color = LucarneColors.Muted, maxLines = 1, softWrap = false)
                            if (live) { Spacer(Modifier.width(10.dp)); LiveBadgeText() }
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                Text(e.title, fontSize = LucarneType.Headline, lineHeight = 29.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (live) { Spacer(Modifier.height(8.dp)); ProgressBar(e.progress(), Modifier.width(220.dp), Color.White, 4.dp) }
                if (e.description.isNotBlank()) { Spacer(Modifier.height(12.dp)); Text(e.description, fontSize = LucarneType.Body, lineHeight = 21.sp, color = LucarneColors.Text.copy(alpha = 0.85f), maxLines = 7, overflow = TextOverflow.Ellipsis) }
                Spacer(Modifier.height(20.dp))
                ButtonRow {
                    val isPast = e.stop <= System.currentTimeMillis() / 1000
                    val replayCh = catalog.liveGroupById[ch.id]?.variants?.firstOrNull { it.hasArchive } ?: ch
                    if (isPast && (e.hasArchive || replayCh.hasArchive))
                        LucarneButton("↺ Regarder en replay", Modifier.focusRequester(sheetFirst), primary = true) { selected = null; onPlayTimeshift(replayCh.id, e.start, ((e.stop - e.start) / 60).toInt().coerceAtLeast(1)) }
                    LucarneButton("▶ Regarder la chaîne", if (isPast && (e.hasArchive || replayCh.hasArchive)) Modifier else Modifier.focusRequester(sheetFirst), primary = !isPast) { selected = null; GuideReturn.pending = true; onPlayLive(ch.id, playCat) }
                    LucarneButton("Fermer") { selected = null }
                }
            }
        }
        androidx.activity.compose.BackHandler { selected = null }
    }
}

/** « jeu. 8 nov. » : le jour de la grille, en tête de la colonne des chaînes. */
private val dayFormat = java.text.SimpleDateFormat("EEE d MMM", java.util.Locale.FRANCE)
fun dayFr(epochSec: Long): String = dayFormat.format(java.util.Date(epochSec * 1000)).replaceFirstChar { it.uppercase() }

@Composable
private fun GuidePreview(repo: Repository, h: Triple<LiveGroup, EpgEntry?, Long>?, playing: LiveGroup?, nowSec: Long, onNow: () -> Unit, onView: ((Int) -> Unit)?) {
    val g = h?.first ?: playing
    var e = h?.second
    if (h == null && g != null) {
        var cur by remember(g.key) { mutableStateOf<EpgEntry?>(null) }
        LoadEffect(g.key) { cur = runCatching { repo.epg(g.epgVariant.id).nowEntry() }.getOrNull() }
        e = cur
    }
    AmbientFollow(g?.icon)
    val previewOn by repo.prefs.preview.collectAsState(initial = !repo.prefs.lightDevice)
    var videoGroup by remember { mutableStateOf<LiveGroup?>(null) }
    LaunchedEffect(g?.key) { pause(1600); videoGroup = g }   // le logo couvre l'attente du flux (900 ms + connexion)
    Row(Modifier.fillMaxWidth().height(128.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(228.dp, 128.dp).background(Color.Black.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
            .clip(RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) {
            val client = repo.client
            val vg = videoGroup?.takeIf { it.key == g?.key }
            val still = if (UiMode.preview && vg != null) vg.variants.firstNotNullOfOrNull { v -> UiMode.videoStill?.invoke(v.id) } else null
            if (previewOn && client != null && !UiMode.preview && g != null) ChannelPreview(client.liveUrl(previewVariant(g).id), Modifier.fillMaxSize(), fill = true)
            if (vg != null && previewOn && still != null) Img(still, null, Modifier.fillMaxSize(), androidx.compose.ui.layout.ContentScale.Crop)
            // le logo, tant que la vidéo de cette chaîne n'est pas lancée (et toujours sans aperçu vidéo)
            if (g != null && (vg == null || !previewOn || (UiMode.preview && still == null))) Box(Modifier.fillMaxSize().background(LucarneColors.Card), contentAlignment = Alignment.Center) {
                Box(Modifier.size(120.dp, 70.dp), contentAlignment = Alignment.Center) {
                    if (g.icon != null) Img(g.icon, g.title, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Fit)
                    else Text(g.title, fontSize = LucarneType.TitleSmall, fontWeight = FontWeight.Bold, maxLines = 2)
                }
            }
        }
        Spacer(Modifier.width(20.dp))
        Column(Modifier.weight(1f)) {
            if (g == null) { Text("Choisis un programme dans la grille", fontSize = LucarneType.BodyLarge, color = LucarneColors.Muted); return@Column }
            Text(g.title.uppercase(), fontSize = LucarneType.Label, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp, color = Color.White.copy(alpha = 0.7f), maxLines = 1,
                overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(4.dp))
            if (e != null) Text(e.title, fontSize = 25.sp, lineHeight = 29.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
            else Text("Pas d'information pour ce créneau", fontSize = LucarneType.BodyLarge, color = LucarneColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (e != null) {
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${hhmm(e.start)} – ${hhmm(e.stop)}" + if (e.stop <= nowSec || e.start - nowSec > 18 * 3600) "  ·  ${dateFr(e.start)}" else "",
                        fontSize = LucarneType.Body, color = Color.White.copy(alpha = 0.8f), maxLines = 1)
                    if (nowSec in e.start until e.stop) {
                        Spacer(Modifier.width(12.dp)); ProgressBar(e.progress(), Modifier.width(110.dp), Color.White, 3.dp)
                        Spacer(Modifier.width(12.dp)); Text("${((e.stop - nowSec) / 60).coerceAtLeast(1)} min", fontSize = LucarneType.Body, color = Color.White.copy(alpha = 0.8f), maxLines = 1)
                    } else if (e.stop <= nowSec && e.hasArchive) { Spacer(Modifier.width(12.dp)); OutlineBadge("↺ REPLAY", 12) }
                }
            }
        }
        // : plus de boutons « Maintenant / Liste / À la une » à côté de l'aperçu
    }
}

/**
 * Case de programme. Sous ~120 dp il n'y a pas la place de « 15:05 Titre » : l'heure saute, puis le titre ; une case très
 * courte reste sélectionnable (le bandeau du haut affiche alors tout). Focus : blanche, texte sombre (pas de grossissement :
 * la case reste alignée sur l'échelle des heures).
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun ProgramCell(start: Long?, title: String, width: Dp, stop: Long? = null, entry: SafeFocus? = null, now: Boolean, past: Boolean, replay: Boolean, onFocus: () -> Unit,
                        /** plage horaire affichée (pour le curseur du Guide) */ span: Pair<Long, Long>? = null,
                        bell: Boolean = false, tags: List<String> = emptyList(), onLongClick: ((FocusRequester) -> Unit)? = null,
                        /** défilement de la grille et début de la case dans la ligne : le titre reste visible au bord gauche */
                        scroll: androidx.compose.foundation.ScrollState? = null, x0: Dp = 0.dp, onClick: () -> Unit) {
    val me = remember { FocusRequester() }
    val rowNav = LocalGuideRow.current
    if (span != null && rowNav != null) DisposableEffect(span, rowNav.second) {
        val cell = GuideNav.Cell(span.first, span.second, me)
        rowNav.first.add(rowNav.second, cell)
        onDispose { rowNav.first.remove(rowNav.second, cell) }
    }
    var mod = Modifier.width(width).fillMaxHeight().padding(end = if (width > 4.dp) 3.dp else 0.dp).focusRequester(me)
    for (t in tags) mod = mod.shotFocus(t)
    if (entry != null) mod = mod.safeFocus(entry)
    var focused by remember { mutableStateOf(false) }
    var longFired by remember { mutableStateOf(false) }
    val bgColor = if (focused) Color.White else if (start == null) CellEmpty else if (now) CellNow else if (past) CellPast else CellBg
    val fg = if (focused) LucarneColors.Bg else if (past) LucarneColors.Text.copy(alpha = 0.6f) else LucarneColors.Text
    // l'écart visuel entre deux cases est pris DANS la largeur de la case (3 dp à droite) : l'échelle des heures reste juste
    Box(mod.onFocusChanged { focused = it.isFocused; if (it.isFocused) { onFocus(); if (span != null) rowNav?.first?.focused(span) } }
        .onKeyEvent { ev ->
            val k = ev.nativeKeyEvent
            // Retour depuis une émission : la chaîne de la ligne
            if (k.keyCode == android.view.KeyEvent.KEYCODE_BACK && rowNav != null) {
                if (ev.type == androidx.compose.ui.input.key.KeyEventType.KeyUp) rowNav.first.focusChannel(rowNav.second)
                return@onKeyEvent true
            }
            if (k.keyCode != android.view.KeyEvent.KEYCODE_DPAD_CENTER && k.keyCode != android.view.KeyEvent.KEYCODE_ENTER &&
                k.keyCode != android.view.KeyEvent.KEYCODE_NUMPAD_ENTER) return@onKeyEvent false
            when (ev.type) {
                androidx.compose.ui.input.key.KeyEventType.KeyDown -> {
                    if (k.repeatCount == 0) longFired = false
                    else if (!longFired && onLongClick != null && (k.isLongPress || k.repeatCount >= 1)) { longFired = true; onLongClick(me) }
                    true
                }
                androidx.compose.ui.input.key.KeyEventType.KeyUp -> { if (!longFired) onClick(); longFired = false; true }
                else -> false
            }
        }
        .focusable()
        .background(bgColor, RoundedCornerShape(8.dp))
        .clipToBounds()) {
      CompositionLocalProvider(LocalContentColor provides fg) {
        val sub = fg.copy(alpha = if (focused) 0.7f else 0.62f)
        Row(Modifier.fillMaxSize().stickyStart(scroll, x0).padding(horizontal = if (width < 72.dp) 0.dp else if (width < 100.dp) 6.dp else 10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (bell && width >= 40.dp) {
                androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(io.lucarne.tv.R.drawable.ic_bell), "rappel",
                    Modifier.size(14.dp), colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(sub))
                Spacer(Modifier.width(5.dp))
            }
            when {
                // il faut la place d'au moins ~6 caractères entiers ; sinon case vide (le bandeau du haut donne le détail)
                width < 72.dp -> Unit
                // cases courtes (72 à 120 dp) : titre sur deux lignes, un peu plus petit, SEULEMENT si chaque mot tient entier sur une ligne
                // ; sinon une ligne, comme avant,
                // pour ne pas couper un mot au milieu (« Mo t… »)
                width < 120.dp -> {
                    val room = width - (if (width < 100.dp) 12.dp else 20.dp)
                    val longest = title.split(' ', '-', '\'', '’', ',').maxOfOrNull { it.length } ?: 0
                    val two = (longest * 6.0f).dp <= room
                    if (title.isEmpty()) Unit
                    else if (two) Text((if (replay) "↺ " else "") + title, fontSize = 12.sp, lineHeight = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    else {
                        if (replay) Text("↺ ", fontSize = LucarneType.Caption, color = sub)
                        Text(title, fontSize = LucarneType.Caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                // style streaming : le titre d'abord, l'horaire « 13:00 - 17:00 » dessous
                else -> Column {
                    if (title.isNotEmpty()) Text(title, fontSize = LucarneType.Label, fontWeight = if (now) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1, lineHeight = 17.sp, overflow = TextOverflow.Ellipsis)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (start != null) Text(hhmm(start) + (stop?.let { " – " + hhmm(it) } ?: ""), fontSize = LucarneType.Caption, color = sub, maxLines = 1)
                        if (replay) Text(if (start != null) "  ↺" else "↺", fontSize = LucarneType.Caption, color = sub)
                    }
                }
            }
        }
      }
    }
}

/**
 * Guide : une case plus large que l'écran (chaîne sans programme = une case de 8 h, long programme) déjà visible ne fait
 * plus défiler la grille. Avant, en descendant, le focus sur une telle case ramenait son début à l'écran : toute la grille
 * repartait des heures en arrière. Une case qui tient à l'écran est amenée juste ce qu'il faut.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private val GuideBringIntoView = object : androidx.compose.foundation.gestures.BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val trailing = offset + size
        return when {
            offset >= 0f && trailing <= containerSize -> 0f                     // déjà entièrement visible
            size > containerSize && offset < containerSize && trailing > 0f -> 0f // plus large que l'écran et visible
            // commencée avant l'écran mais assez visible (son titre reste collé à gauche) : pas de défilement (la frise ne saute plus à chaque pas)
            offset < 0f && trailing >= minOf(size, 420f) -> 0f
            offset < 0f -> offset                                                // à gauche : on montre son début
            else -> minOf(trailing - containerSize, offset)                       // à droite : juste assez
        }
    }
}

/**
 * Zone sans programme, de [from] à [to] : des cases de 30 min alignées sur l'échelle (pas une seule case de plusieurs
 * heures). Le focus garde ainsi sa position dans le temps : depuis une case géante, Bas partait de toute sa largeur et
 * tombait sur la case la plus à gauche de la ligne suivante (la grille reculait de plusieurs heures).
 */
@Composable
private fun EmptyCells(from: Long, to: Long, origin: Long, label: String, onFocus: () -> Unit, tags: List<String> = emptyList(), onClick: () -> Unit) {
    var t = from
    var first = true      // première case (porte les repères d'écran)
    var labelled = false  // le libellé va sur la première case assez large pour le lire en entier (avant : « nfo » coupé)
    while (to - t >= 60) {
        val next = minOf(to, origin + ((t - origin) / 1800 + 1) * 1800)   // prochaine demi-heure de l'échelle
        val w = ((next - t) / 60f * DP_PER_MIN).dp
        val say = !labelled && w >= 110.dp
        if (say) labelled = true
        ProgramCell(null, if (say) label else "", w, now = false, past = false, replay = false, span = t to next,
            tags = if (first) tags else emptyList(), onFocus = onFocus, onClick = onClick)
        first = false
        t = next
    }
}

object GuideReturn { @Volatile var pending = false }

/** Ligne du Guide en cours de composition (curseur partagé + numéro de ligne). */
private val LocalGuideRow = staticCompositionLocalOf<Pair<GuideNav, Int>?> { null }

/**
 * Curseur horaire du Guide : Haut / Bas visent, dans la ligne voisine, la case qui contient [cursor] (et non la plus à
 * gauche visible, qui faisait dériver la grille d'environ 30 min sur 10 lignes). Gauche / Droite déplacent le curseur au
 * début de la case atteinte.
 */
class GuideNav(start: Long) {
    class Cell(val start: Long, val end: Long, val req: FocusRequester)
    var cursor: Long = start
    /** Dernière ligne qui a eu le focus (Droite depuis les catégories y revient). */
    var lastRow = 0
    private var horizontal = false
    private val rows = HashMap<Int, MutableList<Cell>>()
    fun add(row: Int, c: Cell) { rows.getOrPut(row) { ArrayList() }.add(c) }
    fun remove(row: Int, c: Cell) { rows[row]?.remove(c) }

    /** Cellule de chaîne de chaque ligne (Retour depuis une émission y amène). */
    val channels = HashMap<Int, FocusRequester>()
    fun focusChannel(row: Int): Boolean = channels[row]?.let { runCatching { it.requestFocus() }.isSuccess } ?: false
    /** Une case de la grille a eu le focus. */
    var anyFocus = false
    /** Ligne dont la cellule de chaîne a le focus (-1 : aucune) ; plage de la dernière case focalisée. */
    var chRow = -1
    var skipLeftUp = false
    private var lastSpan: Pair<Long, Long>? = null
    /** Début de la grille quand elle montre un autre moment que maintenant, 0 sinon : la première case y mène à la chaîne. */
    var left = 0L
    fun focused(span: Pair<Long, Long>) {
        anyFocus = true
        chRow = -1; lastSpan = span
        if (horizontal) { cursor = span.first; horizontal = false }
        else if (cursor !in span.first until span.second) cursor = cursor.coerceIn(span.first, span.second - 1)
    }

    fun key(row: Int, ev: androidx.compose.ui.input.key.KeyEvent, now: Long = 0L): Boolean {
        if (ev.type != androidx.compose.ui.input.key.KeyEventType.KeyDown) return false
        val code = ev.nativeKeyEvent.keyCode
        if (chRow == row) {
            when (code) {
                // recherche de focus normale (la chaîne voisine est alignée dessous / dessus et la liste défile toute seule)
                android.view.KeyEvent.KEYCODE_DPAD_DOWN, android.view.KeyEvent.KEYCODE_DPAD_UP -> return false
                android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    val c = (rows[row]?.firstOrNull { now >= it.start && now < it.end } ?: if (left > 0) rows[row]?.minByOrNull { it.start } else null) ?: return false
                    horizontal = true
                    return runCatching { c.req.requestFocus() }.isSuccess
                }
            }
        } else if (code == android.view.KeyEvent.KEYCODE_DPAD_LEFT && now > 0L && lastSpan?.let { if (left > 0) it.first <= left else now >= it.first && now < it.second } == true) {
            skipLeftUp = true
            if (focusChannel(row)) return true
            skipLeftUp = false
            return false
        }
        return when (code) {
            android.view.KeyEvent.KEYCODE_DPAD_LEFT, android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> { horizontal = true; false }
            android.view.KeyEvent.KEYCODE_DPAD_DOWN -> jump(row + 1)
            android.view.KeyEvent.KEYCODE_DPAD_UP -> jump(row - 1)
            else -> false
        }
    }

    /** Focus sur la case de la ligne [row] à l'heure du curseur (false si la ligne n'est pas encore composée). */
    fun focusRow(row: Int): Boolean = jump(row)

    /** La case de la ligne [row] qui contient le curseur (sinon la plus proche) ; false si la ligne n'est pas à l'écran. */
    private fun jump(row: Int): Boolean {
        val cells = rows[row]?.takeIf { it.isNotEmpty() } ?: return false   // pas encore composée : déplacement normal
        val c = cells.firstOrNull { cursor >= it.start && cursor < it.end }
            ?: cells.minByOrNull { minOf(kotlin.math.abs(it.start - cursor), kotlin.math.abs(it.end - cursor)) } ?: return false
        return runCatching { c.req.requestFocus() }.isSuccess
    }
}

private fun Modifier.stickyStart(scroll: androidx.compose.foundation.ScrollState?, x0: Dp): Modifier = if (scroll == null) this else
    this.layout { m, c ->
        val p = m.measure(c)
        layout(c.maxWidth, p.height) {
            val raw = scroll.value - x0.roundToPx()
            val shift = raw.coerceIn(0, maxOf(0, c.maxWidth - 72.dp.roundToPx()))
            // moins de 72 dp encore visibles : pas de texte (il serait coupé par le bord)
            if (raw <= shift) p.place(shift, 0)
        }
    }

internal object GuideDilation {
    const val MIN_DP = 78f

    fun widths(base: List<Float>): FloatArray {
        val w = base.toFloatArray()
        var i = 0
        while (i < w.size) {
            if (w[i] >= MIN_DP) { i++; continue }
            var j = i
            while (j < w.size && w[j] < MIN_DP) j++
            // groupe de cases courtes consécutives [i, j)
            var deficit = 0f
            for (k in i until j) deficit += MIN_DP - w[k]
            var need = deficit
            var k = i - 1
            while (need > 0f && k >= 0) { val t = minOf(maxOf(0f, w[k] - MIN_DP), need); w[k] -= t; need -= t; k-- }
            val given = deficit - need
            if (given > 0f) for (g in i until j) w[g] += given * (MIN_DP - w[g]) / deficit
            i = j
        }
        return w
    }
}

/** Aperçu du Guide : la variante la plus légère connue (SD/HD) plutôt que le 4K/FHD de la lecture, pour ne pas charger la connexion ; à défaut, la principale. */
private fun previewVariant(g: io.lucarne.tv.data.LiveGroup): io.lucarne.tv.data.LiveChannel =
    g.variants.filter { io.lucarne.tv.data.Grouping.weight(it.name, null).let { w -> w in 1..2 } }.minByOrNull { io.lucarne.tv.data.Grouping.weight(it.name, null) } ?: g.primary

/** « Ce soir », « Demain »… : un appui déplace la grille, Bas y redescend, Retour ou Gauche au bord rend les catégories. */
@Composable
private fun MomentPill(nom: String, actif: Boolean, first: Boolean, onDown: () -> Boolean, onLeave: () -> Unit, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    var down by remember { mutableStateOf(false) }
    Box(Modifier.height(28.dp).onFocusChanged { focused = it.isFocused; if (!it.isFocused) down = false }
        .onKeyEvent { ev ->
            val press = ev.type == androidx.compose.ui.input.key.KeyEventType.KeyDown
            when (ev.nativeKeyEvent.keyCode) {
                android.view.KeyEvent.KEYCODE_DPAD_CENTER, android.view.KeyEvent.KEYCODE_ENTER, android.view.KeyEvent.KEYCODE_NUMPAD_ENTER -> { if (press) down = true else if (down) { down = false; onClick() }; true }
                android.view.KeyEvent.KEYCODE_DPAD_DOWN -> press && onDown()
                android.view.KeyEvent.KEYCODE_DPAD_LEFT -> if (first) { if (press) onLeave(); true } else false
                android.view.KeyEvent.KEYCODE_BACK -> { if (!press) onLeave(); true }
                else -> false
            }
        }.focusable()
        .background(if (focused) LucarneColors.Accent else Color.White.copy(alpha = if (actif) 0.20f else 0.06f), RoundedCornerShape(14.dp))
        .padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
        Text(nom, fontSize = LucarneType.Caption, fontWeight = if (actif) FontWeight.Bold else FontWeight.Medium, maxLines = 1, softWrap = false,
            color = if (focused) LucarneColors.Bg else Color.White.copy(alpha = if (actif) 1f else 0.7f))
    }
}
