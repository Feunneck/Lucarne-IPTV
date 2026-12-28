@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package io.lucarne.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.*
import androidx.compose.foundation.border
import io.lucarne.tv.data.EpgEntry
import io.lucarne.tv.data.LiveGroup
import io.lucarne.tv.data.Repository
import io.lucarne.tv.data.Sport
import io.lucarne.tv.data.SportBoard
import io.lucarne.tv.data.SourceState
import io.lucarne.tv.data.SportEvent
import io.lucarne.tv.data.SportTeams
import io.lucarne.tv.data.TvRights
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

private typealias Card = SportBoard.Card

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun SportScreen(repo: Repository, catalog: Repository.Catalog, onPlayLive: (Int, String) -> Unit, onPlayTimeshift: (Int, Long, Int) -> Unit) {
    val filter: String? = null
    var events by remember { mutableStateOf<List<SportEvent>?>(null) }
    var byBc by remember { mutableStateOf<Map<TvRights.Bc, List<LiveGroup>>?>(null) }
    var board by remember { mutableStateOf<SportBoard.Board?>(null) }
    var guideTick by remember { mutableIntStateOf(0) }
    var minute by remember { mutableIntStateOf(0) }
    var tv by remember { mutableStateOf<io.lucarne.tv.data.Xmltv.Index?>(null) }
    var byName by remember { mutableStateOf<Map<String, LiveGroup>>(emptyMap()) }
    var calAt by remember { mutableStateOf(0L) }
    var updating by remember { mutableStateOf(false) }
    var calNote by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val menu = LocalActionMenu.current
    val reminders = rememberReminders(repo)
    val espn = repo.espn
    val hub = repo.sportHub
    val t0 = remember { System.currentTimeMillis() }
    // onglet gardé composé mais caché : plus de mise à jour réseau ni de recalcul toutes les minutes tant qu'il n'est pas affiché
    val tabActive = rememberUpdatedState(LocalTabActive.current)
    val activeNow = tabActive.value
    var diskLoaded by remember { mutableStateOf(false) }
    val lastFull = remember { longArrayOf(0L) }   // dernière passe complète, gardée d'un affichage à l'autre (règle de l'heure)
    // la passe réseau (TheSportsDB : ~2 min) n'est pas coupée par un changement d'onglet : elle finit en arrière-plan, sans
    // recalcul d'écran, et n'est jamais lancée deux fois (sinon chaque visite courte la relançait depuis le début)
    val refreshJob = remember { arrayOfNulls<kotlinx.coroutines.Job>(1) }
    val lastKeyAt = remember { longArrayOf(0L) }

    LaunchedEffect(catalog) {
        byBc = withContext(Dispatchers.Default) { catalog.sportChannels.also { byName = catalog.sportByName } }
        runCatching {
            byBc!!.forEach { (bc, l) -> android.util.Log.i("Lucarne", "Sport : ${bc.label} (${bc.name}) → ${l.size} chaîne(s) : ${l.take(8).joinToString { it.title }}") }
        }
    }

    LaunchedEffect(hub) {
        withContext(Dispatchers.IO) { repo.loadSportCache() }
        events = withContext(Dispatchers.IO) { hub?.known() ?: espn?.known().orEmpty() }; calAt = hub?.knownAt() ?: 0L
        runCatching { android.util.Log.i("Lucarne", "temps : Sport, ${events?.size} matchs depuis le disque en ${System.currentTimeMillis() - t0} ms") }
        diskLoaded = true
    }
    LaunchedEffect(hub, activeNow, diskLoaded) {
        if (hub == null || !activeNow || !diskLoaded) { updating = false; return@LaunchedEffect }
        while (true) {
            val now = System.currentTimeMillis()
            if (now - lastFull[0] >= 60 * 60_000L) {
                updating = true
                val t1 = System.currentTimeMillis()
                // les sources lentes (TheSportsDB : ~2 min) ne retiennent pas l'écran : il relit la fusion toutes les 10 s
                val job = refreshJob[0]?.takeIf { it.isActive }
                    ?: scope.launch(Dispatchers.IO) { try { hub.refresh() } finally { lastFull[0] = System.currentTimeMillis() } }.also { refreshJob[0] = it }
                while (job.isActive) {
                    delay(10_000L)
                    if (android.os.SystemClock.uptimeMillis() - lastKeyAt[0] < 3_000L) continue
                    val k = withContext(Dispatchers.IO) { hub.known() }; if (k != events) events = k
                }
                events = withContext(Dispatchers.IO) { hub.known() }; calAt = hub.knownAt(); updating = false
                calNote = hub.report().filter { it.second == SourceState.DOWN || it.second == SourceState.REFUSED }.takeIf { it.isNotEmpty() }
                    ?.joinToString { "${it.first.label} ${it.second.label}" }
                runCatching { android.util.Log.i("Lucarne", "temps : Sport, calendrier à jour (${events?.size} matchs) en ${System.currentTimeMillis() - t1} ms ; sources : " +
                    hub.report().joinToString { "${it.first.label}=${it.second.label}" }) }
            } else {
                val got = withContext(Dispatchers.IO) { hub.refreshLive() }
                if (got != events) events = got
                // une passe finie pendant que l'onglet était caché : le pied de page (heure, sources en panne) suit
                calAt = hub.knownAt()
                calNote = hub.report().filter { it.second == SourceState.DOWN || it.second == SourceState.REFUSED }.takeIf { it.isNotEmpty() }
                    ?.joinToString { "${it.first.label} ${it.second.label}" }
            }
            minute++
            delay(if (events?.any { it.live } == true) 30_000L else 60_000L)
        }
    }

    // guide TV français (XML TV Fr) : le disque tout de suite, puis un nouveau fichier toutes les 12 h, lu en arrière-plan
    // (fil de priorité basse), seulement pendant que l'écran Sport est affiché
    // (Sport est gardé composé : relancé à chaque retour sur l'onglet, la règle des 12 h est dans XmltvGuide.refresh)
    LaunchedEffect(repo.xmltv, activeNow) {
        if (!activeNow) return@LaunchedEffect
        val x = repo.xmltv ?: return@LaunchedEffect
        tv = withContext(Dispatchers.IO) { x.knownPrepared()?.second }
        val t1 = System.currentTimeMillis()
        val changed = withContext(Dispatchers.IO) { runCatching { x.refresh() }.getOrDefault(false) }
        // un téléchargement déjà en cours (lancé à une visite précédente) : on attend sa fin pour relire le guide
        if (!changed) { while (x.downloading) delay(5_000L); tv = withContext(Dispatchers.IO) { x.knownPrepared()?.second } }
        if (changed) {
            tv = withContext(Dispatchers.IO) { x.knownPrepared()?.second }
            runCatching { android.util.Log.i("Lucarne", "temps : Sport, guide XML TV à jour (${tv?.size} émissions de sport) en ${System.currentTimeMillis() - t1} ms") }
        }
    }

    // l'écran : recalculé hors du fil de l'interface à chaque changement (calendrier, guide, filtre, minute)
    LaunchedEffect(events, byBc, filter, guideTick, minute, tv) {
        val ev = events ?: return@LaunchedEffect
        val m = byBc   // pas encore prêt : l'écran s'affiche quand même, avec le diffuseur seul
        val t1 = System.currentTimeMillis()
        board = withContext(Dispatchers.Default) {
            val nowSec = System.currentTimeMillis() / 1000
            val c = java.util.Calendar.getInstance()
            fun dayStart(offset: Int) = (c.clone() as java.util.Calendar).apply {
                add(java.util.Calendar.DAY_OF_YEAR, offset); set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0)
            }.timeInMillis / 1000
            SportBoard.build(ev, m, { g -> repo.sportEpgKnown(g.epgVariant.id)?.second }, nowSec, dayStart(1), dayStart(2),
                if (c.get(java.util.Calendar.HOUR_OF_DAY) >= 17) "Ce soir" else "Aujourd'hui", filter, tv, { byName[it] })
        }
        runCatching { android.util.Log.i("Lucarne", "temps : Sport, écran calculé en ${System.currentTimeMillis() - t1} ms (${board?.cards?.size} cartes, ${System.currentTimeMillis() - t0} ms depuis l'ouverture)") }
    }

    // complément du guide : seulement les chaînes des matchs en cours ou des 3 prochaines heures dont la chaîne n'est pas sûre,
    // 3 requêtes à la fois, en arrière-plan ; guide gardé 30 min (et sur le disque). Un seul recalcul à la fin.
    val needed = remember(board) { board?.let { SportBoard.guideNeeded(it.cards, System.currentTimeMillis() / 1000) }.orEmpty() }
    val neededKey = needed.joinToString(",") { it.key }
    LaunchedEffect(neededKey, activeNow) {
        if (needed.isEmpty() || !activeNow) return@LaunchedEffect
        val todo = needed.filter { g -> g.variants.any { it.epgId != null } &&
            (repo.sportEpgKnown(g.epgVariant.id)?.first ?: 0L) < System.currentTimeMillis() - 30 * 60_000L }
        if (todo.isEmpty()) return@LaunchedEffect
        val t1 = System.currentTimeMillis()
        val sem = Semaphore(3)
        withContext(Dispatchers.IO) {
            kotlinx.coroutines.coroutineScope { todo.map { g -> async { sem.withPermit { runCatching { repo.sportEpg(g.epgVariant.id) } } } }.awaitAll() }
            repo.saveSportCache()
        }
        runCatching { android.util.Log.i("Lucarne", "temps : Sport, guide de ${todo.size} chaîne(s) en ${System.currentTimeMillis() - t1} ms") }
        guideTick++
    }

    // lancer une chaîne dans sa qualité retenue (comme depuis Direct)
    fun play(g: LiveGroup) { scope.launch { onPlayLive(rememberedLiveId(repo, catalog, g), CAT_ALL) } }

    /**
     * « Regarder » : la chaîne sûre ; sinon une petite fenêtre avec les chaînes du diffuseur, celles dont le guide annonce
     * ce match d'abord, puis celles qui ont un programme en cours (guide court demandé ici, 1,5 s au plus).
     */
    fun watch(c: Card, back: FocusRequester?) {
        c.sure?.let { play(it); return }
        if (c.channels.isEmpty()) return
        scope.launch {
            val chans = c.channels.take(16)
            val got = java.util.concurrent.ConcurrentHashMap<String, List<EpgEntry>>()
            kotlinx.coroutines.withTimeoutOrNull(1_500) {
                val sem = Semaphore(4)
                chans.filter { g -> g.variants.any { it.epgId != null } }.map { g -> async(Dispatchers.IO) {
                    sem.withPermit { runCatching { repo.epg(g.epgVariant.id) }.getOrNull()?.let { got[g.key] = it } }
                } }.awaitAll()
            }
            val nowS = System.currentTimeMillis() / 1000
            fun cur(g: LiveGroup) = (got[g.key] ?: repo.sportEpgKnown(g.epgVariant.id)?.second)?.firstOrNull { nowS in it.start until it.stop }
            fun hit(g: LiveGroup) = (got[g.key].orEmpty() + repo.sportEpgKnown(g.epgVariant.id)?.second.orEmpty()).firstOrNull { SportBoard.matches(c.ev, it) }
            val ordered = chans.sortedBy { g -> if (hit(g) != null) 0 else if (cur(g) != null) 1 else 2 }
            menu(MenuSpec("Sur quelle chaîne ?", "${c.title} · ${c.bcLabel}", ordered.map { g ->
                val h = hit(g); val p = cur(g)
                MenuAction("▶  ${g.title}", when {
                    h != null -> "Annonce ce match : ${hhmm(h.start)} ${h.title}"
                    p != null -> "En cours : ${p.title}"
                    else -> "Pas de programme annoncé"
                }) { play(g) }
            }, back = back))
        }
    }

    /** Chaîne pour un rappel ou « Depuis le début » : la sûre, sinon la principale du diffuseur. */
    fun mainChannel(c: Card) = c.sure ?: c.channels.firstOrNull()
    fun entryOf(c: Card) = c.entry ?: EpgEntry(c.title, c.comp, c.start, c.stop, true)

    val ctx = androidx.compose.ui.platform.LocalContext.current
    var picked by remember { mutableStateOf<String?>(null) }
    // filtre en pastilles : Tous par défaut, dernier choix retenu
    var sport by remember { mutableStateOf(io.lucarne.tv.data.SportKey.filter(ctx)) }
    fun pick(f: String) { if (f != sport) { sport = f; picked = null; io.lucarne.tv.data.SportKey.setFilter(ctx, f) } }

    fun openMenu(c: Card, back: FocusRequester) {
        val nowSec = System.currentTimeMillis() / 1000
        val live = c.liveAt(nowSec)
        val g = mainChannel(c)
        val acts = buildList {
            if (c.canWatch) add(MenuAction(if (c.sure != null) "▶  Regarder ${c.sure.title}" else "▶  Regarder (${c.bcLabel})") { watch(c, back) })
            if (live && c.sure != null && c.sure.hasArchive) {
                val e = entryOf(c); val arch = c.sure.variants.first { v -> v.hasArchive }
                add(MenuAction("↺  Depuis le début", "${c.sure.title} · depuis ${hhmm(e.start)}") { onPlayTimeshift(arch.id, e.start, ((e.stop - e.start) / 60).toInt().coerceAtLeast(1)) })
            }
            if (!live && g != null) { val r = reminderFor(repo, g.primary.id, entryOf(c)); addAll(reminderActions(repo, scope, r, reminders.covering(r))) }
        }
        val withMatches = board?.cards?.filter { it.liveAt(nowSec) || it.stop >= nowSec - 3 * 3600 }?.map { it.kind.name }?.toSet().orEmpty()
        val filterActs = (listOf("ALL" to "Tous les sports") + io.lucarne.tv.data.SportPicks.KINDS.filter { it.name in withMatches }.map { it.name to io.lucarne.tv.data.SportPicks.chip(it) })
            .filter { it.first != sport }.map { (k, l) -> MenuAction("Filtrer : $l") { pick(k) } }
        menu(MenuSpec(c.title, listOf(c.comp, "${dateFr(c.start)} ${hhmm(c.start)}", c.sure?.title ?: c.bcLabel.ifBlank { null }).filterNotNull().joinToString(" · "), acts + filterActs, back = back))
    }

    val nowSec = System.currentTimeMillis() / 1000
    var day by rememberSaveable { mutableIntStateOf(0) }
    val streamEntry = remember { FocusRequester() }
    val tabFocus = remember { FocusRequester() }
    val dayFocus = remember { FocusRequester() }
    val firstTile = remember { FocusRequester() }

    Column(Modifier.fillMaxSize().onPreviewKeyEvent { lastKeyAt[0] = android.os.SystemClock.uptimeMillis(); false }) {
        val b = board
        if (b == null) { Box(Modifier.fillMaxSize().padding(start = RailW + 20.dp, top = TopInset)) { if (events?.isEmpty() == true && !updating) CenterMessage("Calendrier indisponible pour le moment") else TabSkeleton() }; return@Column }   // même forme que le squelette d'ouverture : pas de saut
        val all = remember(b) { b.cards.filter { it.kind in io.lucarne.tv.data.SportPicks.KINDS && (it.ev.finished || it.liveAt(nowSec) || it.stop >= nowSec - 3 * 3600) } }
        val mine = remember(all, sport) { all.filter { sport == "ALL" || it.kind.name == sport } }
        val days = remember(mine, nowSec / 3600) { (0..20).filter { d -> mine.any { dayIndex(it, nowSec) == d } } }
        val curDay = days.firstOrNull { it == day } ?: days.firstOrNull() ?: 0
        val dayCards = remember(mine, curDay, nowSec / 60) {
            mine.filter { dayIndex(it, nowSec) == curDay }.sortedWith(compareBy<Card> { it.start }.thenBy { SportBoard.compRank(it.comp) }.thenBy { it.key })
        }
        val slots = remember(dayCards) { dayCards.groupBy { it.start / 60 }.toList() }   // une colonne par heure de coup d'envoi
        val focused = dayCards.firstOrNull { it.key == picked }
            ?: dayCards.firstOrNull { it.liveAt(nowSec) } ?: dayCards.firstOrNull { it.start > nowSec } ?: dayCards.firstOrNull()

        run {
            io.lucarne.tv.v2.SportAffiche(mine, nowSec, if (sport == "ALL") null else io.lucarne.tv.data.SportPicks.KINDS.firstOrNull { it.name == sport }?.let { io.lucarne.tv.data.SportPicks.chip(it) },
                empty = if (updating) "Mise à jour du calendrier…" else "Aucun match prévu dans les 3 prochaines semaines", onWatch = ::watch, onMenu = ::openMenu,
                onResetFilter = if (sport != "ALL") ({ pick("ALL") }) else null)
            return@Column
        }
    }
}

/** 0 = aujourd'hui, 1 = demain… (jour local du coup d'envoi ; un match en cours compte pour aujourd'hui). */
internal fun dayIndex(c: Card, nowSec: Long): Int {
    if (c.liveAt(nowSec)) return 0
    val now = java.util.Calendar.getInstance().apply { timeInMillis = nowSec * 1000 }
    val at = java.util.Calendar.getInstance().apply { timeInMillis = c.start * 1000 }
    return ((at.get(java.util.Calendar.YEAR) - now.get(java.util.Calendar.YEAR)) * 366 + at.get(java.util.Calendar.DAY_OF_YEAR) - now.get(java.util.Calendar.DAY_OF_YEAR)).coerceAtLeast(0)
}

private val KIND_ICON = mapOf(Sport.Kind.FOOT to "⚽", Sport.Kind.RUGBY to "🏉", Sport.Kind.BASKET to "🏀", Sport.Kind.MOTOR to "🏎", Sport.Kind.TENNIS to "🎾")
private val KIND_LABEL = mapOf(Sport.Kind.FOOT to "Football", Sport.Kind.RUGBY to "Rugby", Sport.Kind.BASKET to "Basket", Sport.Kind.MOTOR to "Formule 1", Sport.Kind.TENNIS to "Tennis")

private val JOURS_LONGS = listOf("Dimanche", "Lundi", "Mardi", "Mercredi", "Jeudi", "Vendredi", "Samedi")
/** « Aujourd'hui », « Demain », « Lundi 9 ». */
internal fun dayName(d: Int, nowSec: Long): String = when (d) {
    0 -> "Aujourd'hui"; 1 -> "Demain"
    else -> java.util.Calendar.getInstance().apply { timeInMillis = nowSec * 1000; add(java.util.Calendar.DAY_OF_YEAR, d) }
        .let { JOURS_LONGS[it.get(java.util.Calendar.DAY_OF_WEEK) - 1] + " " + it.get(java.util.Calendar.DAY_OF_MONTH) }
}

/** Couleur d'une compétition (liseré et teinte des cartes, bandeau) ; sobre : une seule touche de couleur par carte. */
internal fun compColor(comp: String, kind: Sport.Kind): Color = when (comp) {
    "Ligue 1" -> Color(0xFFD4E157)
    "Ligue des champions" -> Color(0xFF5C7CFA)
    "Europa League" -> Color(0xFFFF9F43)
    "Conference League" -> Color(0xFF2ED573)
    "Premier League" -> Color(0xFFB86BFF)
    "Liga" -> Color(0xFFFF6B6B)
    "Serie A" -> Color(0xFF39A0FF)
    "Bundesliga" -> Color(0xFFFF4757)
    "Ligue 2" -> Color(0xFFA3CB38)
    "Coupe de France" -> Color(0xFF4DABF7)
    "Ligue des nations", "Match amical", "Nations Championship", "Six Nations" -> Color(0xFF4C6EF5)
    "Top 14" -> Color(0xFF22B8CF)
    "Champions Cup", "Challenge Cup" -> Color(0xFF15AABF)
    "NBA" -> Color(0xFFFF922B)
    "Formule 1" -> Color(0xFFFF3B3B)
    else -> when (kind) { Sport.Kind.TENNIS -> Color(0xFF51CF66); Sport.Kind.RUGBY -> Color(0xFF22B8CF); else -> LucarneColors.Accent2 }
}

/** Ligne « chaîne » d'une carte : la chaîne sûre, sinon le diffuseur et le nombre de chaînes possibles. */
internal fun channelLine(c: Card): String = when {
    !c.ready -> c.bcLabel
    c.sure != null -> c.sure.title
    c.tvName != null && c.channels.isEmpty() -> "${c.tvName} (absent de ton bouquet)"
    c.tvName != null -> "Annoncé sur ${c.tvName}"
    c.channels.size > 1 -> "${c.channels.size} chaînes ${c.bcLabel}"
    c.bcs.isNotEmpty() -> "${c.bcLabel} (absent de ton bouquet)"
    else -> "diffuseur inconnu en France"
}

/** Identifiant de la chaîne dans la qualité retenue pour ce groupe (sinon la meilleure). */
suspend fun rememberedLiveId(repo: Repository, catalog: Repository.Catalog, g: LiveGroup): Int {
    val q = runCatching { repo.prefs.quality("live", g.key) }.getOrNull()
    return q?.let { liveOptions(catalog, g.variants).firstOrNull { o -> o.label == q }?.id } ?: g.primary.id
}
