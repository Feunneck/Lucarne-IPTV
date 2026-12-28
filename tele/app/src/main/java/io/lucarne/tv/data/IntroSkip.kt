package io.lucarne.tv.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/**
 * Génériques : base publique TheIntroDB, la même que Lucarne sur iPhone. Seuls l'identifiant TMDB, la saison et l'épisode partent.
 * Le bouton « Passer le générique » n'existe que si un intervalle est connu pour l'épisode en cours.
 */
object IntroSkip {
    private const val API = "https://api.theintrodb.org/v4/media"
    private val known = ConcurrentHashMap<String, Pair<Long, Long>>()
    private val asked = ConcurrentHashMap.newKeySet<String>()
    private fun key(tmdb: Int, season: Int, episode: Int) = "$tmdb:$season:$episode"

    /** Intervalle (début, fin) en ms du générique, ou null. */
    fun range(tmdb: Int, season: Int, episode: Int): Pair<Long, Long>? = known[key(tmdb, season, episode)]

    internal fun parse(text: String): Pair<Long, Long>? = runCatching {
        val a = JSONObject(text).optJSONArray("intro") ?: return null
        (0 until a.length()).firstNotNullOfOrNull { i ->
            val o = a.optJSONObject(i) ?: return@firstNotNullOfOrNull null
            val s = o.optLong("start_ms", 0L); val e = o.optLong("end_ms", -1L)
            if (e - s in 5_000L..180_000L) s to e else null
        }
    }.getOrNull()

    /** Demande une seule fois par épisode ; une panne se retente à la prochaine lecture. */
    suspend fun load(tmdb: Int, season: Int, episode: Int) {
        val k = key(tmdb, season, episode)
        if (tmdb <= 0 || season <= 0 || known.containsKey(k) || !asked.add(k)) return
        withContext(Dispatchers.IO) {
            runCatching {
                val c = Http.shared.newBuilder().connectTimeout(5, java.util.concurrent.TimeUnit.SECONDS).readTimeout(10, java.util.concurrent.TimeUnit.SECONDS).build()
                c.newCall(okhttp3.Request.Builder().url("$API?tmdb_id=$tmdb&season=$season&episode=$episode").build()).execute().use { r ->
                    if (r.code == 200) parse(r.body?.string().orEmpty())?.let { known[k] = it } else if (r.code != 404) asked.remove(k)
                }
            }.onFailure { asked.remove(k) }
        }
    }
}
