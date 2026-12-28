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
    ): List<Rail> {
        val byCode = HashMap<String, Rail>()
        val resume = cont.mapNotNull { e ->
            val p = e.key.split(":")
            val sub = if (e.next) e.subtitle.ifBlank { null } else remainingLabel(e.positionMs, e.durationMs) ?: e.subtitle.ifBlank { null }
            when (p.getOrNull(0)) {
                "vod" -> p.getOrNull(1)?.toIntOrNull()?.let { id ->
                    Item("vod:$id", io.lucarne.tv.ui.stripYear(catalog.vodGroupById[id]?.title ?: e.title), sub, e.image, if (e.next) null else e.progress, if (e.next) "Suivant" else null)
                }
                "ep" -> p.getOrNull(1)?.toIntOrNull()?.let { sid ->
                    Item("ep:$sid:${p.getOrNull(2)}", io.lucarne.tv.ui.stripYear(catalog.seriesGroupById[sid]?.title ?: e.title), sub, e.image, if (e.next) null else e.progress, if (e.next) "Suivant" else null)
                }
                else -> null
            }
        }.take(20)
        if (resume.isNotEmpty()) byCode["R"] = Rail("resume", "Reprendre", Shape.WIDE, resume, play = true)
        if (fresh.isNotEmpty()) byCode["N"] = Rail("newep", "Nouveaux épisodes", Shape.POSTER, fresh.map { f ->
            Item("ep:${f.seriesId}:${f.epId}", catalog.seriesGroupById[f.seriesId]?.title ?: catalog.seriesById[f.seriesId]?.name.orEmpty(), f.label, f.cover, badge = "Nouveau") }, play = true)
        if (upcoming.isNotEmpty()) byCode["V"] = Rail("upcoming", "À venir", Shape.WIDE, upcoming.map { (sid, when_, img) ->
            Item("series:$sid", catalog.seriesGroupById[sid]?.title ?: catalog.seriesById[sid]?.name.orEmpty(), when_, img.ifBlank { null }) })
        if (trending.isNotEmpty()) byCode["T"] = Rail("trending", "Tendances cette semaine", Shape.POSTER, trending.mapIndexedNotNull { i, (kind, id) ->
            if (kind == "vod") catalog.vodGroupById[id]?.let { g -> Item("vod:$id", io.lucarne.tv.ui.stripYear(g.title), null, g.icon, badge = g.rating?.let(::usefulRating), rank = i + 1) }
            else catalog.seriesGroupById[id]?.let { g -> Item("series:$id", io.lucarne.tv.ui.stripYear(g.title), null, g.cover, badge = g.rating?.let(::usefulRating), rank = i + 1) } })
        val films = catalog.homeRecentVod.take(30).map { g -> Item("vod:${g.primary.id}", io.lucarne.tv.ui.stripYear(g.title), null, g.icon, badge = g.rating?.let(::usefulRating)) }
        if (films.isNotEmpty()) byCode["F"] = Rail("films", "Films récemment ajoutés", Shape.POSTER, films)
        val series = catalog.seriesByModified.take(20).map { g -> Item("series:${g.primary.id}", io.lucarne.tv.ui.stripYear(g.title), null, g.cover, badge = g.rating?.let(::usefulRating)) }
        if (series.isNotEmpty()) byCode["S"] = Rail("series", "Séries mises à jour", Shape.POSTER, series)
        val chans = catalog.liveGroups.filter { g -> g.variants.any { it.id in favLive } }.take(12)
            .map { g -> val c = g.variants.first { it.id in favLive }; Item("live:${c.id}", g.title, null, g.icon) }
        if (chans.isNotEmpty()) byCode["C"] = Rail("channels", "Chaînes favorites", Shape.WIDE, chans, play = true)
        // « Tout voir » en fin de rangée (Tendances, Films, Séries) : ouvre l'onglet correspondant
        for ((code, label) in listOf("T" to "Tendances", "F" to "Films", "S" to "Séries")) byCode[code]?.let { r ->
            byCode[code] = r.copy(items = r.items + Item("all:$code", "Tout voir", "Voir les $label"))
        }
        val out = HomeRows.parse(order).filter { it.shown }.mapNotNull { byCode[it.row.code] }.toMutableList()
        // les enregistrements : juste après « Reprendre », seulement s'il y en a
        if (recordings.isNotEmpty()) out.add(if (out.firstOrNull()?.id == "resume") 1 else 0, Rail("rec", "Enregistrements", Shape.WIDE, recordings.map { r ->
            Item("rec:${r.id}", r.title, r.channel + " · " + io.lucarne.tv.ui.dateFr(r.start / 1000), r.icon, if (r.position > 15_000 && r.durationMs > 0) r.position.toFloat() / r.durationMs else null) }, play = true))
        return out
    }
}
