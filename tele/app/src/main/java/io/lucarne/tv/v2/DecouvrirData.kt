package io.lucarne.tv.v2

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import io.lucarne.tv.data.Decouvrir
import io.lucarne.tv.data.Repository
import io.lucarne.tv.data.Sport
import io.lucarne.tv.ui.LucarneColors
import io.lucarne.tv.ui.hhmm
import io.lucarne.tv.ui.stripYear
import io.lucarne.tv.ui.usefulRating
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

typealias Card = io.lucarne.tv.data.SportBoard.Card

/** Les matchs en cours puis ceux des 24 prochaines heures, les grandes compétitions d'abord : la rangée « Sport du jour » de l'iPhone. */
internal fun sportToday(events: List<io.lucarne.tv.data.SportEvent>, nowSec: Long): List<Item> {
    val cards = io.lucarne.tv.data.SportBoard.build(events, null, { null }, nowSec, nowSec + 86_400, nowSec + 2 * 86_400, "", null).cards
        .filter { it.liveAt(nowSec) || !it.ev.finished && it.start > nowSec && it.start < nowSec + 86_400 }
        .sortedWith(compareBy({ if (it.liveAt(nowSec)) 0 else 1 }, { io.lucarne.tv.data.SportBoard.compRank(it.comp) }, { it.start })).take(12)
    val byId = sportRails(cards, nowSec, null).first.flatMap { it.items }.associateBy { it.id }
    return cards.mapNotNull { byId["m:" + it.key] }
}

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

/** Rangées de l'écran Sport (une par jour) et table id → match ; pur, sans état (testable). */
internal fun sportRails(cards: List<io.lucarne.tv.data.SportBoard.Card>, nowSec: Long, filterLabel: String?): Pair<List<Rail>, Map<String, io.lucarne.tv.data.SportBoard.Card>> {
    val order = compareBy<io.lucarne.tv.data.SportBoard.Card>({ it.start }, { io.lucarne.tv.data.SportBoard.compRank(it.comp) }, { it.key })
    val byDay = cards.filter { it.liveAt(nowSec) || it.stop >= nowSec - 3 * 3600 }.groupBy { dayIndex(it, nowSec) }
        .filterKeys { it in 0 until 21 }.toSortedMap()
    val map = HashMap<String, io.lucarne.tv.data.SportBoard.Card>()
    val rails = byDay.map { (d, l) ->
        Rail("d$d", dayName(d, nowSec) + (filterLabel?.let { " · $it" } ?: ""), Shape.MATCH, l.sortedWith(order).take(40).map { c ->
            val live = c.liveAt(nowSec); val done = c.ev.finished
            val id = "m:" + c.key; map[id] = c
            val showScore = (live || done) && c.ev.scoreHome != null && c.ev.scoreAway != null
            Item(id, if (c.home != null && c.away != null) "${c.home} – ${c.away}" else c.title,
                sub = listOfNotNull(c.comp, if (live || done) null else hhmm(c.start), c.sure?.title ?: c.bcLabel.ifBlank { null }).joinToString(" · "),
                caption = listOfNotNull(if (live) "En cours" else if (done) "Terminé" else hhmm(c.start), c.sure?.title ?: c.bcLabel.ifBlank { null }).joinToString(" · "),
                at = c.start, span = when (c.kind) { io.lucarne.tv.data.Sport.Kind.FOOT -> 90; io.lucarne.tv.data.Sport.Kind.RUGBY -> 80; else -> null },
                comp = c.comp, chan = if (c.canWatch) (c.sure?.title ?: channelLine(c)) else null,
                badge = if (live) (c.ev.liveLabel() ?: "En direct") else if (done) "Terminé" else null,
                overview = null,
                tint = compColor(c.comp, c.kind).toArgb(), crestA = c.homeCrest, crestB = c.awayCrest, nameA = c.home, nameB = c.away,
                score = if (showScore) "${c.ev.scoreHome} – ${c.ev.scoreAway}" else hhmm(c.start), live = live)
        }, play = true)
    }
    val out = if (rails.isEmpty() && filterLabel != null) listOf(Rail("flt", "Aucun match pour ce sport", Shape.WIDE, listOf(Item("flt:all", "Tous les sports", sub = "Retirer le filtre")))) else rails
    return out to map
}

/** 0 = aujourd'hui, 1 = demain… (jour local du coup d'envoi ; un match en cours compte pour aujourd'hui). */
internal fun dayIndex(c: Card, nowSec: Long): Int {
    if (c.liveAt(nowSec)) return 0
    val now = java.util.Calendar.getInstance().apply { timeInMillis = nowSec * 1000 }
    val at = java.util.Calendar.getInstance().apply { timeInMillis = c.start * 1000 }
    return ((at.get(java.util.Calendar.YEAR) - now.get(java.util.Calendar.YEAR)) * 366 + at.get(java.util.Calendar.DAY_OF_YEAR) - now.get(java.util.Calendar.DAY_OF_YEAR)).coerceAtLeast(0)
}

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
