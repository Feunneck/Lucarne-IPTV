package io.lucarne.tv.ui

import io.lucarne.tv.data.Repository
import kotlinx.coroutines.async

/** Le résumé, le fond et les puces de la vedette, gardés le temps de la session. */
object HeroCache {
    class Data(val plot: String?, val meta: List<String>, val backdrop: String?, val logo: String?, val poster: String?)
    private const val MAX = 600
    private val data = LinkedHashMap<String, Data>(64, 0.75f, true)
    private var dirty = false
    fun key(kind: String, id: Int) = "$kind:$id"
    fun get(kind: String, id: Int): Data? = if (UiMode.preview) null else synchronized(data) { data[key(kind, id)] }
    private fun <V> trim(m: LinkedHashMap<String, V>) { while (m.size > MAX) m.remove(m.keys.first()) }

    suspend fun load(repo: Repository, catalog: Repository.Catalog, kind: String, id: Int): Data? {
        get(kind, id)?.let { return it }
        var plot: String? = null; var meta: List<String> = emptyList(); var backdrop: String? = null; var logo: String? = null; var poster: String? = null
        val tmdbId = if (kind == "vod") catalog.vodById[id]?.tmdb ?: 0 else catalog.seriesById[id]?.tmdb ?: 0
        var answered = false
        // TMDB en parallèle de la fiche du fournisseur (avant : l'une puis l'autre = deux allers-retours de suite à chaque première visite)
        return kotlinx.coroutines.coroutineScope {
        val tmdbDef = if (tmdbId > 0) async { repo.tmdb?.details(if (kind == "vod") "movie" else "tv", tmdbId) } else null
        if (kind == "vod") repo.vodInfo(id)?.let { i ->
            answered = true
            plot = i.plot; backdrop = i.backdrop?.takeIf { it.startsWith("http") }; poster = i.poster
            meta = listOfNotNull(i.releaseDate?.take(4)?.takeIf { it.length == 4 }, catalog.vodGroupById[id]?.rating?.let(::usefulRating), prettyDuration(i.duration), mainGenre(i.genre))
        } else repo.seriesInfo(id)?.let { i ->
            answered = true
            plot = i.plot ?: catalog.seriesById[id]?.plot; backdrop = i.backdrop?.takeIf { it.startsWith("http") }
            meta = listOfNotNull(catalog.seriesById[id]?.releaseDate?.take(4)?.takeIf { it.length == 4 }, catalog.seriesGroupById[id]?.rating?.let(::usefulRating),
                "${i.seasons.size} saison" + if (i.seasons.size > 1) "s" else "", mainGenre(i.genre))
        }
        tmdbDef?.await()?.let { t ->
            answered = true
            logo = t.logo; t.backdrop?.let { backdrop = it }
            if (plot.isNullOrBlank()) plot = t.overview
            // fiche du fournisseur absente ou incomplète : les puces viennent de TMDB
            if (meta.size < 2) meta = listOfNotNull(t.year, (if (kind == "vod") catalog.vodGroupById[id]?.rating else catalog.seriesGroupById[id]?.rating)?.let(::usefulRating),
                if (kind == "vod") t.runtimeMin?.let { if (it >= 60) "${it / 60} h ${"%02d".format(it % 60)}" else "$it min" } else t.seasons?.let { "$it saison" + if (it > 1) "s" else "" },
                t.genres.firstOrNull())
        }
        val d = Data(plot, meta, backdrop, logo, poster)
        // réseau en panne : rien à retenir, on réessaiera
        if (answered && !UiMode.preview) { synchronized(data) { data[key(kind, id)] = d; trim(data) }; dirty = true }
        d
        }
    }
}
