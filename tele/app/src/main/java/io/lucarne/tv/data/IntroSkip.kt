package io.lucarne.tv.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/** Un passage connu d'un épisode, en ms ; [end] nul : jusqu'à la fin. */
data class Passage(val kind: Kind, val start: Long, val end: Long?) {
    enum class Kind(val label: String) { RECAP("Passer le résumé"), INTRO("Passer le générique"), CREDITS("Épisode suivant") }
}

/**
 * Génériques : base publique TheIntroDB, la même que Lucarne sur iPhone. Seuls l'identifiant TMDB, la saison et l'épisode partent.
 * Les boutons n'existent que si un passage est connu pour l'épisode en cours.
 */
object IntroSkip {
    private const val API = "https://api.theintrodb.org/v4/media"
    private val known = ConcurrentHashMap<String, List<Passage>>()
    private val asked = ConcurrentHashMap.newKeySet<String>()
    private fun key(tmdb: Int, season: Int, episode: Int) = "$tmdb:$season:$episode"

    fun all(tmdb: Int, season: Int, episode: Int): List<Passage> = known[key(tmdb, season, episode)].orEmpty()

    /** Le passage à proposer maintenant ; rien dans les deux dernières secondes, où sauter n'apporte rien. */
    fun at(t: Long, l: List<Passage>, durationMs: Long): Passage? = l.firstOrNull { p ->
        if (p.kind == Passage.Kind.CREDITS) t >= p.start && durationMs - p.start < 900_000L && t < (p.end ?: durationMs)
        else t >= p.start && t < (p.end ?: 0L) - 2_000L }

    internal fun parse(text: String): List<Passage> = runCatching {
        val o = JSONObject(text)
        fun l(k: String, kind: Passage.Kind) = o.optJSONArray(k)?.let { a -> (0 until a.length()).mapNotNull { i ->
            val x = a.optJSONObject(i) ?: return@mapNotNull null
            val s = if (x.isNull("start_ms")) null else x.optLong("start_ms"); val e = if (x.isNull("end_ms")) null else x.optLong("end_ms")
            if (kind == Passage.Kind.CREDITS) s?.let { Passage(kind, it, e) } else if (e != null && e - (s ?: 0L) >= 5_000L) Passage(kind, s ?: 0L, e) else null
        } }.orEmpty()
        (l("recap", Passage.Kind.RECAP) + l("intro", Passage.Kind.INTRO) + l("credits", Passage.Kind.CREDITS)).sortedBy { it.start }
    }.getOrDefault(emptyList())

    /** Demande une seule fois par épisode ; une panne se retente à la prochaine lecture. */
    suspend fun load(tmdb: Int, season: Int, episode: Int, durationMs: Long = 0) {
        val k = key(tmdb, season, episode)
        if (tmdb <= 0 || season <= 0 || known.containsKey(k) || !asked.add(k)) return
        withContext(Dispatchers.IO) {
            runCatching {
                val c = Http.shared.newBuilder().connectTimeout(5, java.util.concurrent.TimeUnit.SECONDS).readTimeout(10, java.util.concurrent.TimeUnit.SECONDS).build()
                c.newCall(okhttp3.Request.Builder().url("$API?tmdb_id=$tmdb&season=$season&episode=$episode" + if (durationMs >= 300_000) "&duration_ms=$durationMs" else "").build()).execute().use { r ->
                    if (r.code == 200) known[k] = parse(r.body?.string().orEmpty()) else if (r.code != 404) asked.remove(k)
                }
            }.onFailure { asked.remove(k) }
        }
    }
}
