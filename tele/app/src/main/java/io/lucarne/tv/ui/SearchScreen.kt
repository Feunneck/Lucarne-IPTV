package io.lucarne.tv.ui

import androidx.compose.ui.input.key.onPreviewKeyEvent

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.*
import io.lucarne.tv.data.LiveGroup
import io.lucarne.tv.data.Repository
import io.lucarne.tv.data.SeriesGroup
import io.lucarne.tv.data.SearchResult
import io.lucarne.tv.data.VodGroup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withPermit

private val KEY_LIST = ('a'..'z').map { it.toString() } + ('0'..'9').map { it.toString() } + listOf("'", "-", ".")

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun SearchScreen(
    repo: Repository, catalog: Repository.Catalog, autoFocus: Boolean,
    onPlayLive: (Int, String) -> Unit, onOpenVod: (Int) -> Unit, onPlayVod: (Int) -> Unit, onOpenSeries: (Int) -> Unit,
    initialQuery: String = "",
) {
    var query by rememberSaveable { mutableStateOf(initialQuery) }
    var results by remember { mutableStateOf(if (initialQuery.length >= 2) catalog.search(initialQuery) else SearchResult()) }
    var pickLive by remember { mutableStateOf<LiveGroup?>(null) }
    var pickVod by remember { mutableStateOf<VodGroup?>(null) }
    var pickSeries by remember { mutableStateOf<SeriesGroup?>(null) }
    val firstKey = remember { FocusRequester() }
    val keysState = rememberLazyListState()
    var opened by rememberSaveable { mutableStateOf("") }
    var restoreTick by remember { mutableIntStateOf(0) }   // choix de version fermé sans choisir : la carte reprend le focus
    // retour non consommé au bout de 2,5 s (« À la télé » arrivée en retard, résultat disparu) : oublié, jamais de focus volé
    LaunchedEffect(Unit) { val stale = opened; if (stale.isNotEmpty()) { delay(2_500); if (opened == stale) opened = "" } }
    // requête modifiée : le retour mémorisé ne vaut plus
    LaunchedEffect(query) { if (opened.isNotEmpty() && !opened.startsWith(query.trim() + "|")) opened = "" }
    val cardReqs = remember { HashMap<String, FocusRequester>() }
    fun cardReq(id: String) = cardReqs.getOrPut(id) { FocusRequester() }

    val recent by repo.prefs.recentSearches.collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    val menu = LocalActionMenu.current
    val reminders = rememberReminders(repo)
    // « À la télé » : guide des chaînes favorites et des chaînes FR TV (50 au plus), chargé à l'ouverture de l'écran (cache 30 min)
    val favs by repo.prefs.favLive.collectAsState(initial = emptySet())
    var tvGuide by remember { mutableStateOf<List<Pair<LiveGroup, io.lucarne.tv.data.EpgEntry>>>(emptyList()) }
    LaunchedEffect(catalog, favs) {
        val fav = catalog.liveGroups.filter { g -> g.variants.any { it.id in favs } }
        val fr = (catalog.liveSections.groups(io.lucarne.tv.data.LiveSections.GENERAL) ?: catalog.liveCategoriesMerged.firstOrNull { c -> io.lucarne.tv.data.Search.norm(c.name).startsWith("fr tv") }
            ?.let { c -> catalog.liveGroupsByCat[c.id] }).orEmpty().take(40)
        val chans = (fav + fr).distinctBy { it.key }.filter { g -> g.variants.any { it.epgId != null } }.take(50)
        val sem = kotlinx.coroutines.sync.Semaphore(4)
        // guide déjà connu (mémoire ou disque, partagé avec Sport) réutilisé tant qu'il couvre encore les 2 prochaines heures :
        // le réseau seulement pour les chaînes sans guide utile (avant : 50 requêtes à chaque ouverture après 30 min)
        repo.loadSportCache()
        val nowSec = System.currentTimeMillis() / 1000
        tvGuide = kotlinx.coroutines.coroutineScope {
            chans.map { g -> async { sem.withPermit {
                val known = repo.sportEpgKnown(g.epgVariant.id)?.second?.takeIf { l -> l.any { it.stop > nowSec + 2 * 3600 } }
                (known ?: runCatching { repo.sportEpg(g.epgVariant.id) }.getOrDefault(emptyList())).map { g to it }
            } } }.awaitAll().flatten()
        }
    }
    var onTv by remember { mutableStateOf<List<Pair<LiveGroup, io.lucarne.tv.data.EpgEntry>>>(emptyList()) }
    var resultsFor by remember { mutableStateOf("") }   // requête dont les résultats sont à l'écran (pas de « Aucun résultat » pendant le calcul)
    // « À la télé » recalculé aussi quand le guide finit de charger (sinon la section restait vide au retour sur l'écran)
    LaunchedEffect(tvGuide) { if (query.trim().length >= 2) onTv = withContext(Dispatchers.Default) { tvMatches(tvGuide, query) } }
    LaunchedEffect(query) {
        if (query.trim().length < 2) { results = SearchResult(); onTv = emptyList(); resultsFor = ""; return@LaunchedEffect }
        delay(180)   // on attend la fin de la frappe
        val t0 = System.nanoTime()
        results = withContext(Dispatchers.Default) { catalog.search(query) }
        resultsFor = query.trim()
        val ms = (System.nanoTime() - t0) / 1_000_000
        onTv = withContext(Dispatchers.Default) { tvMatches(tvGuide, query) }
        android.util.Log.i("Lucarne", "recherche : ${query.length} lettres, ${results.total} résultats en $ms ms" + (if (results.fuzzy) " (avec fautes tolérées)" else "") +
            ", ${onTv.size} à la télé en ${(System.nanoTime() - t0) / 1_000_000 - ms} ms")
    }
    var trends by remember { mutableStateOf<List<Pair<String, Int>>>(emptyList()) }
    LoadEffect(catalog) {
        if (UiMode.preview) return@LoadEffect
        val refs = runCatching { repo.tmdb?.trending() }.getOrNull().orEmpty()
        trends = bg {
            refs.mapNotNull { r ->
                if (r.type == "movie") catalog.vodGroupByTmdb[r.id]?.let { "vod" to it.primary.id } else catalog.seriesGroupByTmdb[r.id]?.let { "series" to it.primary.id }
            }.distinct().take(12)
        }
    }
    val trendRow: @Composable () -> Unit = {
        if (trends.isNotEmpty()) {
            Spacer(Modifier.height(18.dp))
            SectionHeader("Tendances cette semaine")
            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(top = 8.dp, bottom = 6.dp, start = 6.dp, end = SafeH)) {
                itemsIndexed(trends, key = { _, it -> it.first + it.second }) { _, (kind, id) ->
                    if (kind == "vod") catalog.vodGroupById[id]?.let { g ->
                        PosterCard(stripYear(g.title), vodPosterOf(repo, g), width = POSTER_W, badge = g.rating?.let(::ratingChip), sub = "Film", oneLine = false,
                            onClick = { onOpenVod(g.primary.id) })
                    } else catalog.seriesGroupById[id]?.let { g ->
                        PosterCard(g.title, g.cover, width = POSTER_W, badge = g.rating?.let(::ratingChip), sub = "Série", oneLine = false, onClick = { onOpenSeries(g.primary.id) })
                    }
                }
            }
        }
    }
    // un résultat ouvert : la recherche rejoint les « Recherches récentes »
    fun keepQuery(id: String = "") { if (id.isNotEmpty()) opened = "${query.trim()}|$id"; scope.launch { repo.prefs.addRecentSearch(query) } }
    LaunchedEffect(autoFocus) { if (autoFocus) { delay(80); keysState.scrollToItem(0); runCatching { firstKey.requestFocus() } } }
    var voice by remember { mutableStateOf(false) }
    val voiceField = remember { androidx.compose.ui.focus.FocusRequester() }
    val ime = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    LaunchedEffect(voice) { if (voice) { delay(60); runCatching { voiceField.requestFocus() }; ime?.show() } }
    fun endVoice() { ime?.hide(); voice = false; scope.launch { delay(80); keysState.scrollToItem(0); withFrameNanos { }; runCatching { firstKey.requestFocus() } } }
    androidx.activity.compose.BackHandler(enabled = voice) { endVoice() }

    Column(Modifier.fillMaxSize().onPreviewKeyEvent { ev ->
        val ne = ev.nativeKeyEvent
        if (ne.action != android.view.KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
        when {
            ne.keyCode == android.view.KeyEvent.KEYCODE_DEL -> { if (query.isNotEmpty()) query = query.dropLast(1); true }
            ne.keyCode == android.view.KeyEvent.KEYCODE_SPACE -> { if (query.isNotEmpty() && !query.endsWith(" ")) query += " "; true }
            else -> {
                val c = ne.unicodeChar.takeIf { it > 0 }?.toChar()
                // les chiffres du pavé de la télécommande restent aux touches ; lettres et ponctuation simple vont à la recherche
                if (c != null && (c.isLetter() || c in "'-.")) { query += c.lowercaseChar(); true } else false
            }
        }
    }) {
        val entryKey = remember { SafeFocus() }
        val backNavR = LocalBackNav.current
        DisposableEffect(Unit) { backNavR.downFocus = entryKey; onDispose { if (backNavR.downFocus === entryKey) backNavR.downFocus = null } }
        // ----- Champ pleine largeur, puis clavier sur une ligne défilante -----
        Box(Modifier.fillMaxWidth().height(50.dp).glass(RoundedCornerShape(12.dp)).padding(horizontal = 16.dp), contentAlignment = Alignment.CenterStart) {
            if (voice) androidx.compose.foundation.text.BasicTextField(query, { query = it }, singleLine = true,
                textStyle = androidx.compose.ui.text.TextStyle(color = Color.White, fontSize = 19.sp),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(LucarneColors.Accent),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { endVoice() }, onDone = { endVoice() }),
                modifier = Modifier.fillMaxWidth().focusRequester(voiceField))
            else Row(verticalAlignment = Alignment.CenterVertically) {
                LucarneIcon(EntryIcon.Search, LucarneColors.Muted, size = 18.dp)
                Spacer(Modifier.width(10.dp))
                if (query.isEmpty()) Text("Chaîne, film ou série…", color = LucarneColors.Muted, fontSize = 17.sp)
                else Text("$query▏", fontSize = 19.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.height(10.dp))
        LazyRow(Modifier.fillMaxWidth().bleed(0.dp, SafeH), state = keysState, horizontalArrangement = Arrangement.spacedBy(KEY_GAP),
            contentPadding = PaddingValues(start = 4.dp, end = SafeH, top = 4.dp, bottom = 4.dp)) {
            items(KEY_LIST) { k ->
                val mod = if (k == "a") Modifier.safeFocus(entryKey).focusRequester(firstKey) else Modifier
                Key(k, KEY, mod.shotFocus("key:$k")) { query += k }
            }
            item { Key("⌫", KEY * 2, Modifier.shotFocus("key:⌫")) { query = query.dropLast(1) } }
            item { Key("Espace", 92.dp) { if (query.isNotEmpty() && !query.endsWith(" ")) query += " " } }
            item { Key("Effacer", 92.dp) { query = "" } }
            item { Key("🎤 Voix", 92.dp) { voice = true } }
        }
        // dictée : la consigne reste (sans elle, rien n'indique quoi faire), en 14 sp
        if (voice) { Spacer(Modifier.height(6.dp)); Text("Maintiens le bouton Alexa (micro) de la télécommande, parle, puis relâche. Retour : clavier de Lucarne.",
            fontSize = LucarneType.Label, lineHeight = 19.sp, color = LucarneColors.Accent2) }
        Spacer(Modifier.height(8.dp))

        // ----- Résultats : rangées qui défilent jusqu'au bord droit de l'écran -----
        val live = results.live; val vod = results.vod; val series = results.series
        Column(Modifier.weight(1f).fillMaxWidth().bleed(0.dp, SafeH)) {
            when {
                query.trim().isEmpty() && (recent.isNotEmpty() || trends.isNotEmpty()) -> Column {
                    if (recent.isNotEmpty()) Column(Modifier.padding(end = SafeH)) {
                        SectionHeader("Recherches récentes")
                        Text("OK : relancer · appui long : retirer", fontSize = LucarneType.Caption, color = LucarneColors.Muted)
                        Spacer(Modifier.height(10.dp))
                        recent.take(if (trends.isEmpty()) 8 else 4).forEach { q ->
                            ListRow("🕘  $q", onLongClick = { scope.launch { repo.prefs.removeRecentSearch(q) } }) {
                                query = q
                                scope.launch { delay(120); keysState.scrollToItem(0); withFrameNanos { }; runCatching { firstKey.requestFocus() } }
                            }
                        }
                    }
                    trendRow()
                }
                query.trim().length < 2 -> SearchHint("Tape au moins deux lettres", "Chaînes, films et séries s'affichent au fur et à mesure.")
                // calcul en cours (180 ms de frappe + la recherche) : rien plutôt qu'un « Aucun résultat » qui clignote
                results.isEmpty && onTv.isEmpty() && resultsFor != query.trim() && !UiMode.preview -> Spacer(Modifier.height(1.dp))
                results.isEmpty && onTv.isEmpty() -> SearchHint("Aucun résultat pour « ${query.trim()} »", "Essaie un autre mot ou une orthographe plus courte.")
                else -> {
                    val sections = listOf("tv" to onTv.isNotEmpty(), "live" to live.isNotEmpty(), "vod" to vod.isNotEmpty(), "series" to series.isNotEmpty()).filter { it.second }.map { it.first }
                    val shotAt = UiMode.focus?.takeIf { UiMode.preview && it.startsWith("res:") }?.split(':')?.getOrNull(1)?.let { s -> sections.indexOf(s) }?.takeIf { it > 0 }
                    val list = rememberLazyListState(shotAt?.let { it + 1 } ?: 0)
                    val tvState = rememberLazyListState(previewStart("res:tv:"))
                    val liveState = rememberLazyListState(previewStart("res:live:"))
                    val vodState = rememberLazyListState(previewStart("res:vod:"))
                    val seriesState = rememberLazyListState(previewStart("res:series:"))
                    // Bas depuis la dernière rangée : rien en dessous (avant, le focus sautait sur le clavier)
                    val last = sections.lastOrNull()
                    // retour d'une fiche : la carte ouverte retrouve le focus (la liste et la rangée défilent jusqu'à elle)
                    LaunchedEffect(results, onTv, restoreTick) {
                        val p = opened.split('|')
                        if (p.size < 3 || p[0] != query.trim()) return@LaunchedEffect
                        val sec = p[1]; val key = p.drop(2).joinToString("|")
                        val idx = when (sec) {
                            "tv" -> onTv.indexOfFirst { (g, e) -> "${g.key}:${e.start}" == key }
                            "live" -> live.indexOfFirst { it.key == key }
                            "vod" -> vod.indexOfFirst { it.key == key }
                            else -> series.indexOfFirst { it.key == key }
                        }
                        val at = sections.indexOf(sec)
                        if (idx < 0 || at < 0) return@LaunchedEffect
                        val row = when (sec) { "tv" -> tvState; "live" -> liveState; "vod" -> vodState; else -> seriesState }
                        list.scrollToItem(at + 1)   // l'élément 0 est « N résultats »
                        if (row.layoutInfo.visibleItemsInfo.none { it.index == idx }) row.scrollToItem(idx)
                        repeat(30) {
                            if (runCatching { cardReq("$sec|$key").requestFocus() }.isSuccess) { opened = ""; return@LaunchedEffect }
                            androidx.compose.runtime.withFrameNanos { }
                        }
                    }
                    // la carte sélectionnée reste entière, hors des fondus (en bas, son titre et son année compris) ; à droite,
                    // la carte suivante reste en aperçu
                    CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides rememberEdgeIntoView(24.dp, 72.dp)) {
                    // pas de fondu en bas
                    LazyColumn(Modifier.fillMaxSize().fadeTop(visible = { list.canScrollBackward }),
                        state = list, verticalArrangement = Arrangement.spacedBy(2.dp), contentPadding = PaddingValues(bottom = SafeV)) {
                        item { Text("${fmtCount(results.total)} résultats" + if (results.fuzzy) " · avec les orthographes approchantes" else "", fontSize = LucarneType.Caption, color = LucarneColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        if (onTv.isNotEmpty()) item {
                            ResultTitle("À la télé", onTv.size, onTv.size)
                            LazyRow(state = tvState, horizontalArrangement = Arrangement.spacedBy(14.dp),
                                contentPadding = PaddingValues(top = 6.dp, bottom = 6.dp, start = 6.dp, end = SafeH)) {
                                itemsIndexed(onTv, key = { _, (g, e) -> "${g.key}:${e.start}" }) { i, (g, e) ->
                                    TvTile(g, e, reminders.covering(reminderFor(repo, g.primary.id, e)) != null,
                                        Modifier.shotFocus("res:tv:$i").focusRequester(cardReq("tv|${g.key}:${e.start}")).noDown(last == "tv"),
                                        onLong = { back -> keepQuery(); tvMenu(repo, scope, menu, catalog, reminders, g, e, back, onPlayLive) }) {
                                        val now = System.currentTimeMillis() / 1000
                                        // retour mémorisé seulement quand on quitte l'écran (lecture) ; un menu rend le focus lui-même
                                        if (now in e.start until e.stop) { keepQuery("tv|${g.key}:${e.start}"); scope.launch { onPlayLive(rememberedLiveId(repo, catalog, g), CAT_ALL) } }
                                        else { keepQuery(); tvMenu(repo, scope, menu, catalog, reminders, g, e, null, onPlayLive) }
                                    }
                                }
                            }
                        }
                        if (live.isNotEmpty()) item {
                            ResultTitle("Chaînes", results.liveTotal, live.size)
                            LazyRow(state = liveState, horizontalArrangement = Arrangement.spacedBy(12.dp),
                                contentPadding = PaddingValues(top = 6.dp, bottom = 6.dp, start = 6.dp, end = SafeH)) {
                                itemsIndexed(live, key = { _, g -> g.key }) { i, g ->
                                    var now by remember(g.key) { mutableStateOf<io.lucarne.tv.data.EpgEntry?>(null) }
                                    LoadEffect(g.key) { pause(300); now = runCatching { repo.epg(g.epgVariant.id).nowEntry() }.getOrNull() }
                                    ChannelCard(g.title, g.icon, now?.title ?: if (g.variants.size > 1) "${g.variants.size} qualités" else " ", now?.progress(),
                                        Modifier.shotFocus("res:live:$i").focusRequester(cardReq("live|${g.key}")).noDown(last == "live"),
                                        variants = g.variants.size, archive = g.hasArchive,
                                        favorite = g.variants.any { it.id in favs }, w = 128.dp) {
                                        keepQuery("live|${g.key}"); if (g.variants.size > 1) pickLive = g else onPlayLive(g.primary.id, CAT_ALL)
                                    }
                                }
                            }
                        }
                        if (vod.isNotEmpty()) item {
                            ResultTitle("Films", results.vodTotal, vod.size)
                            LazyRow(state = vodState, horizontalArrangement = Arrangement.spacedBy(12.dp),
                                contentPadding = PaddingValues(top = 6.dp, bottom = 6.dp, start = 6.dp, end = SafeH)) {
                                itemsIndexed(vod, key = { _, g -> g.key }) { i, g ->
                                    PosterCard(stripYear(g.title), vodPosterOf(repo, g), width = POSTER_W, badge = g.rating?.let(::ratingChip), restLines = 2,
                                        sub = listOfNotNull(yearOf(g.title), if (g.variants.size > 1) "${g.variants.size} versions" else null).joinToString(" · "),
                                        modifier = Modifier.shotFocus("res:vod:$i").focusRequester(cardReq("vod|${g.key}")).noDown(last == "vod"),
                                        onClick = { keepQuery("vod|${g.key}"); if (g.variants.size > 1) pickVod = g else onOpenVod(g.primary.id) })
                                }
                            }
                        }
                        if (series.isNotEmpty()) item {
                            ResultTitle("Séries", results.seriesTotal, series.size)
                            LazyRow(state = seriesState, horizontalArrangement = Arrangement.spacedBy(12.dp),
                                contentPadding = PaddingValues(top = 6.dp, bottom = 6.dp, start = 6.dp, end = SafeH)) {
                                itemsIndexed(series, key = { _, g -> g.key }) { i, g ->
                                    PosterCard(g.title, g.cover, width = POSTER_W, badge = g.rating?.let(::ratingChip), restLines = 2,
                                        sub = listOfNotNull(g.primary.releaseDate?.take(4)?.takeIf { it.length == 4 }, if (g.variants.size > 1) "${g.variants.size} versions" else null).joinToString(" · "),
                                        modifier = Modifier.shotFocus("res:series:$i").focusRequester(cardReq("series|${g.key}")).noDown(last == "series"),
                                        onClick = { keepQuery("series|${g.key}"); if (g.variants.size > 1) pickSeries = g else onOpenSeries(g.primary.id) })
                                }
                            }
                        }
                    }
                    }
                }
            }
        }
    }

    pickLive?.let { g ->
        VariantPicker(g.title, "Chaîne disponible en plusieurs qualités",
            liveOptions(catalog, g.variants),
            memory = Triple(repo.prefs, "live", g.key), onPick = { pickLive = null; onPlayLive(it, CAT_ALL) }, onClose = { pickLive = null; restoreTick++ })
    }
    pickVod?.let { g ->
        VariantPicker(g.title, "Lecture directe · la meilleure qualité est en premier", vodOptions(catalog, g.variants),
            extraLabel = "Voir la fiche (synopsis, bande-annonce)", onExtra = { pickVod = null; onOpenVod(g.primary.id) },
            memory = Triple(repo.prefs, "vod", g.key), onPick = { pickVod = null; onPlayVod(it) }, onClose = { pickVod = null; restoreTick++ })
    }
    pickSeries?.let { g ->
        VariantPicker(g.title, "La meilleure qualité est en premier",
            g.variants.map { PickOption(it.id, catalog.seriesLabel(it), catalog.seriesCategoryName[it.categoryId]?.let(::prettyCat)) },
            memory = Triple(repo.prefs, "series", g.key), onPick = { pickSeries = null; onOpenSeries(it) }, onClose = { pickSeries = null; restoreTick++ })
    }
}

/** Émissions du guide (en cours ou dans les 24 h) dont le titre correspond à la recherche, chaînes favorites d'abord. */
private fun tvMatches(guide: List<Pair<LiveGroup, io.lucarne.tv.data.EpgEntry>>, query: String): List<Pair<LiveGroup, io.lucarne.tv.data.EpgEntry>> {
    val words = io.lucarne.tv.data.Search.norm(query).split(' ').filter { it.isNotBlank() }
    if (words.isEmpty()) return emptyList()
    val now = System.currentTimeMillis() / 1000
    val soon = guide.filter { (_, e) -> e.stop > now && e.start < now + 24 * 3600 }
    // correspondances exactes d'abord ; fautes tolérées seulement s'il n'y en a aucune (« jour » ne doit pas trouver « Tour »)
    fun match(maxCost: Int) = soon.filter { (_, e) -> val tw = io.lucarne.tv.data.Search.norm(e.title).split(' ')
        words.all { w -> io.lucarne.tv.data.Search.wordCost(w, tw).let { it in 0..maxCost } } }
    return match(0).ifEmpty { match(2) }.distinctBy { (g, e) -> g.key + e.start }.sortedBy { (_, e) -> e.start }.take(12)
}

private fun tvMenu(repo: Repository, scope: kotlinx.coroutines.CoroutineScope, menu: (MenuSpec) -> Unit, catalog: Repository.Catalog,
                   reminders: List<io.lucarne.tv.data.Reminder>, g: LiveGroup, e: io.lucarne.tv.data.EpgEntry, back: FocusRequester?, onPlayLive: (Int, String) -> Unit) {
    val now = System.currentTimeMillis() / 1000
    val acts = buildList {
        add(MenuAction("▶  Regarder ${g.title}" + if (now < e.start) " maintenant" else "") { scope.launch { onPlayLive(rememberedLiveId(repo, catalog, g), CAT_ALL) } })
        if (now < e.start) { val r = reminderFor(repo, g.primary.id, e); addAll(reminderActions(repo, scope, r, reminders.covering(r))) }
    }
    menu(MenuSpec(e.title, "${g.title} · ${dateFr(e.start)} ${hhmm(e.start)}–${hhmm(e.stop)}", acts, back = back))
}

/** Émission « À la télé » : logo et nom de la chaîne, titre, horaire (« En cours » en rouge). */
@Composable
private fun TvTile(g: LiveGroup, e: io.lucarne.tv.data.EpgEntry, bell: Boolean, modifier: Modifier, onLong: (FocusRequester) -> Unit, onClick: () -> Unit) {
    val me = remember { FocusRequester() }
    val now = System.currentTimeMillis() / 1000
    val dark = rememberDarkLogo(g.icon)
    FocusCard(onClick = onClick, onLongClick = { onLong(me) }, modifier = modifier.width(204.dp).height(100.dp).focusRequester(me)) {
        Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ChannelLogoTile(g.icon, g.title, 44.dp, 28.dp, dark, 6.dp)
                Spacer(Modifier.width(8.dp))
                Text(g.title, fontSize = LucarneType.Caption, color = LucarneColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (bell) androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(io.lucarne.tv.R.drawable.ic_bell), "rappel",
                    Modifier.size(15.dp), colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(LucarneColors.Accent2))
            }
            Spacer(Modifier.height(6.dp))
            Text(e.title, fontSize = LucarneType.Body, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 18.sp)
            Spacer(Modifier.weight(1f))
            val live = now in e.start until e.stop
            Text(if (live) "En cours · jusqu'à ${hhmm(e.stop)}" else "${if (e.start - now > 18 * 3600) dateFr(e.start) + " · " else ""}${hhmm(e.start)}",
                fontSize = LucarneType.Caption, color = if (live) LucarneColors.Live else LucarneColors.Muted, maxLines = 1)
        }
    }
}

@Composable
private fun ResultTitle(text: String, total: Int, shown: Int) {
    // une seule ligne (avant : le texte passait à la ligne et décalait le titre de la section)
    SectionHeader(text, total, Modifier.padding(top = 6.dp, end = SafeH), note = if (total > shown) "·  les $shown plus pertinents" else null)
}

/** Dernière rangée de résultats : Bas ne fait rien (sans cela, le focus sautait sur le clavier, à gauche). */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
private fun Modifier.noDown(on: Boolean): Modifier =
    if (on) this.focusProperties { down = FocusRequester.Cancel } else this

/** Message de l'espace des résultats (rien à chercher, aucun résultat). */
@Composable
private fun SearchHint(title: String, sub: String) {
    Box(Modifier.fillMaxSize().padding(end = SafeH, bottom = TopInset), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, fontSize = LucarneType.Title, fontWeight = FontWeight.SemiBold, color = Color.White, textAlign = TextAlign.Center)
            Spacer(Modifier.height(6.dp))
            Text(sub, fontSize = LucarneType.Body, color = LucarneColors.Muted, textAlign = TextAlign.Center)
        }
    }
}

/** Touche du clavier : grise, blanche au focus (texte sombre), léger grossissement. */
@Composable
private fun Key(label: String, width: Dp, modifier: Modifier = Modifier, onClick: () -> Unit) {
    KeyCap(onClick, modifier.width(width).height(KEY_H)) {
        Text(label, fontSize = if (label.length > 1) 15.sp else 21.sp, fontWeight = if (label.length > 1) FontWeight.Medium else FontWeight.Normal,
            textAlign = TextAlign.Center, maxLines = 1)
    }
}

private val KEY = 44.dp
private val KEY_H = 40.dp
private val KEY_GAP = 5.dp
private val POSTER_W = 96.dp
