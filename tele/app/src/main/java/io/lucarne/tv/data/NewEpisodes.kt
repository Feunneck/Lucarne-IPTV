package io.lucarne.tv.data

/**
 * « Nouveaux épisodes » de l'accueil : pour une série déjà suivie, le premier épisode après le dernier vu (dans l'ordre
 * saison / épisode) et le nombre d'épisodes restants. Rien si aucun épisode n'a été vu ou si la série est à jour.
 */
object NewEpisodes {
    data class Next(val episode: Episode, val unseen: Int)

    fun next(seriesId: Int, seasons: Map<Int, List<Episode>>, watched: Set<String>): Next? {
        val eps = seasons.values.flatten().sortedWith(compareBy({ it.season }, { it.number }))
        val last = eps.indexOfLast { "ep:$seriesId:${it.id}" in watched }
        if (last < 0 || last >= eps.size - 1) return null
        return Next(eps[last + 1], eps.size - 1 - last)
    }

    /** Séries suivies : celles dont un épisode a été vu (identifiants tirés des clés « ep:série:épisode »). */
    fun followed(watched: Set<String>): List<Int> =
        watched.mapNotNull { k -> k.split(":").takeIf { it.size == 3 && it[0] == "ep" }?.get(1)?.toIntOrNull() }.distinct()
}
