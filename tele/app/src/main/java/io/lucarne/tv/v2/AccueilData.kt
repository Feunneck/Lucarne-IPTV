package io.lucarne.tv.v2

import io.lucarne.tv.data.ContinueEntry
import io.lucarne.tv.data.HomeRows
import io.lucarne.tv.data.Repository
import io.lucarne.tv.ui.remainingLabel
import io.lucarne.tv.ui.usefulRating

/** Épisode suivant d'une série suivie (« Nouveaux épisodes »). */
class FreshEp(val seriesId: Int, val epId: Int, val label: String, val cover: String?)

/**
 * Données de l'Accueil v2 : fonction pure catalogue + préférences -> rangées immuables (appelée hors du fil principal).
 * Identifiants d'items : « vod:ID », « series:ID », « ep:SÉRIE:ÉPISODE », « live:ID », « rec:ID ».
 * L'ordre et la visibilité suivent le réglage « Rangées de l'accueil » (HomeRows) ; « À venir » se place après « Nouveaux épisodes ».
 */
object AccueilData {
    fun rails(
        catalog: Repository.Catalog,
        cont: List<ContinueEntry>,
        favLive: Set<Int>,
        upcoming: List<Triple<Int, String, String>> = emptyList(),   // (série, « S23 E7 · jeu. 7 janv. », image)
        fresh: List<FreshEp> = emptyList(),
        trending: List<Pair<String, Int>> = emptyList(),             // ("vod" | "series", id du groupe)
        order: String? = null,
        recordings: List<io.lucarne.tv.data.Recording> = emptyList(),
        favVod: Set<Int> = emptySet(), favSeries: Set<Int> = emptySet(),
        sport: List<Item> = emptyList(), hidden: Set<String> = emptySet(),
    ): List<Rail> {
        val byCode = HashMap<String, Rail>()
        // « À la une » : quatre films et trois séries parmi les nouveautés, en alternance, comme sur l'iPhone
        val uneF = catalog.homeRecentVod.take(12).filter { it.icon != null }.take(4); val uneS = catalog.homeRecentSeries.take(12).filter { it.cover != null }.take(3)
        val une = (0..3).flatMap { i -> listOfNotNull(
            uneF.getOrNull(i)?.let { g -> val r = cont.firstOrNull { e -> !e.next && g.variants.any { e.key == "vod:${it.id}" } }   // la version commencée, pas une autre
                Item(r?.key ?: "vod:${g.primary.id}", io.lucarne.tv.ui.stripYear(g.title), "Film", g.icon, badge = g.rating?.let(::usefulRating), progress = r?.progress) },
            uneS.getOrNull(i)?.let { g -> Item("series:${g.primary.id}", io.lucarne.tv.ui.stripYear(g.title), "Série", g.cover, badge = g.rating?.let(::usefulRating)) }) }
        fun film(g: io.lucarne.tv.data.VodGroup) = Item("vod:${g.primary.id}", io.lucarne.tv.ui.stripYear(g.title), null, g.icon, badge = g.rating?.let(::usefulRating))
        fun serie(g: io.lucarne.tv.data.SeriesGroup) = Item("series:${g.primary.id}", io.lucarne.tv.ui.stripYear(g.title), null, g.cover, badge = g.rating?.let(::usefulRating))
        val resume = cont.mapNotNull { e ->
            val p = e.key.split(":")
            val sub = if (e.next) e.subtitle.ifBlank { null } else remainingLabel(e.positionMs, e.durationMs) ?: e.subtitle.ifBlank { null }
            when (p.getOrNull(0)) {
                "vod" -> p.getOrNull(1)?.toIntOrNull()?.let { id ->
                    Item("vod:$id", io.lucarne.tv.ui.stripYear(catalog.vodGroupById[id]?.title ?: e.title), sub, e.image, if (e.next) null else e.progress, if (e.next) "Suivant" else null, caption = sub)
                }
                "ep" -> p.getOrNull(1)?.toIntOrNull()?.let { sid ->
                    Item("ep:$sid:${p.getOrNull(2)}", io.lucarne.tv.ui.stripYear(catalog.seriesGroupById[sid]?.title ?: e.title), sub, e.image, if (e.next) null else e.progress, if (e.next) "Suivant" else null, caption = sub)
                }
                else -> null
            }
        }.take(15)
        if (resume.isNotEmpty()) byCode["R"] = Rail("resume", "Reprendre", Shape.WIDE, resume, play = true)
        if (fresh.isNotEmpty()) byCode["N"] = Rail("newep", "Nouveaux épisodes", Shape.POSTER, fresh.map { f ->
            Item("ep:${f.seriesId}:${f.epId}", catalog.seriesGroupById[f.seriesId]?.title?.let { x -> io.lucarne.tv.ui.stripYear(x) } ?: catalog.seriesById[f.seriesId]?.name.orEmpty(), f.label, f.cover, badge = "Nouveau", caption = f.label) }, play = true)
        if (upcoming.isNotEmpty()) byCode["V"] = Rail("upcoming", "À venir", Shape.WIDE, upcoming.map { (sid, when_, img) ->
            Item("series:$sid", catalog.seriesGroupById[sid]?.title?.let { x -> io.lucarne.tv.ui.stripYear(x) } ?: catalog.seriesById[sid]?.name.orEmpty(), when_, img.ifBlank { null }, caption = when_) })
        if (trending.isNotEmpty()) byCode["T"] = Rail("trending", "Top 10 de la semaine", Shape.POSTER, trending.mapIndexedNotNull { i, (kind, id) ->
            if (kind == "vod") catalog.vodGroupById[id]?.let { g -> Item("vod:$id", io.lucarne.tv.ui.stripYear(g.title), null, g.icon, badge = g.rating?.let(::usefulRating), rank = i + 1) }
            else catalog.seriesGroupById[id]?.let { g -> Item("series:$id", io.lucarne.tv.ui.stripYear(g.title), null, g.cover, badge = g.rating?.let(::usefulRating), rank = i + 1) } })
        val films = catalog.homeRecentVod.take(24).map(::film)
        if (films.isNotEmpty()) byCode["F"] = Rail("films", "Nouveaux films", Shape.POSTER, films)
        val series = catalog.homeRecentSeries.take(24).map(::serie)
        if (series.isNotEmpty()) byCode["S"] = Rail("series", "Nouvelles séries", Shape.POSTER, series)
        // tes chaînes favorites, et rien d'autre : sans favorite, pas de rangée (le reste est dans le Direct)
        val chans = catalog.favLive(favLive).take(16).map { g -> val c = g.variants.firstOrNull { it.id in favLive } ?: g.primary; Item("live:${c.id}", g.title, "En direct", g.icon) }
        if (chans.isNotEmpty()) byCode["C"] = Rail("channels", "Tes chaînes favorites", Shape.WIDE, chans, play = true)
        if (sport.isNotEmpty()) byCode["P"] = Rail("sport", "Sport du jour", Shape.MATCH, sport)
        val mine = catalog.favVod(favVod).map(::film) + catalog.favSeries(favSeries).map(::serie)
        if (mine.isNotEmpty()) byCode["L"] = Rail("list", "Ma liste", Shape.POSTER, mine.take(20))
        catalog.vodRated.map(::film).let { if (it.isNotEmpty()) byCode["B"] = Rail("bestfilms", "Films les mieux notés", Shape.POSTER, it) }
        catalog.seriesRated.map(::serie).let { if (it.isNotEmpty()) byCode["D"] = Rail("bestseries", "Séries les mieux notées", Shape.POSTER, it) }
        val shelves = catalog.vodColumn.filter { "vod:${it.id}" !in hidden }.take(6).mapNotNull { c ->
            catalog.vodGroupsByCat[c.id].orEmpty().take(20).map(::film).takeIf { it.isNotEmpty() }?.let { Rail("rayon:${c.id}", io.lucarne.tv.ui.prettyCat(c.name), Shape.POSTER, it) } }
        // « Tout voir » en fin de rangée (Tendances, Films, Séries) : ouvre l'onglet correspondant
        for ((code, label) in listOf("T" to "tendances", "F" to "nouveaux films", "S" to "nouvelles séries")) byCode[code]?.let { r ->
            byCode[code] = r.copy(items = r.items + Item("all:$code", "Tout voir", "Voir les $label"))
        }
        val out = HomeRows.parse(order).filter { it.shown }.flatMap { if (it.row == HomeRows.Row.SHELVES) shelves else listOfNotNull(byCode[it.row.code]) }.toMutableList()
        // les enregistrements : juste après « Reprendre », seulement s'il y en a
        if (recordings.isNotEmpty()) out.add(if (out.firstOrNull()?.id == "resume") 1 else 0, Rail("rec", "Enregistrements", Shape.WIDE, recordings.map { r ->
            Item("rec:${r.id}", r.title, r.channel + " · " + io.lucarne.tv.ui.dateFr(r.start / 1000), r.icon, if (r.position > 15_000 && r.durationMs > 0) r.position.toFloat() / r.durationMs else null) }, play = true))
        if (une.isNotEmpty()) out.add(0, Rail("une", "À la une", Shape.UNE, une))
        return out
    }
}
