package io.lucarne.tv.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/**
 * Étagères de l'accueil (tendances, plateformes, genres, mieux notés), composées ici à partir de TMDB avec la clé des Réglages,
 * puis croisées avec le catalogue. Refaites une fois par jour ; sans clé, elles n'existent pas et l'accueil garde ses autres rangées.
 * Copie sur le disque : {"v":2,"at":ms,"shelves":[{"id","title","kind":"movie|tv|mix","group","ids"}],"providers":[…]}
 */
object Decouvrir {
    private const val FRESH_MS = 20 * 3600_000L
    /** [ids] : « m123 » (film TMDB 123) ou « t45 » (série TMDB 45), dans l'ordre de l'étagère. */
    class Shelf(val id: String, val title: String, val group: String, val ids: List<String>, val rank: Boolean = false)
    /** Plateforme (logo TMDB : chemin seul), [shelf] = étagère « mix » qui la porte. */
    class Provider(val id: Int, val name: String, val logo: String?, val shelf: String)
    @Volatile var shelves: List<Shelf> = emptyList(); private set
    @Volatile var providers: List<Provider> = emptyList(); private set
    fun logoUrl(path: String?) = path?.takeIf { it.startsWith("/") }?.let { "https://image.tmdb.org/t/p/w185$it" }
    @Volatile private var loadedAt = 0L

    private fun readLocalSync(f: File) { if (shelves.isEmpty() && f.exists()) runCatching { val t = f.readText(); shelves = parse(t); providers = parseProviders(t); loadedAt = f.lastModified() } }

    internal fun parseProviders(text: String): List<Provider> {
        val arr = JSONObject(text).optJSONArray("providers") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val sh = o.optString("shelf"); if (sh.isEmpty() || o.optString("name").isEmpty()) null else Provider(o.optInt("id"), o.optString("name"), o.optString("logo").takeIf { it.isNotEmpty() && it != "null" }, sh)
        }
    }

    internal fun parse(text: String): List<Shelf> {
        val arr = JSONObject(text).optJSONArray("shelves") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            if (o.optString("id").isBlank()) return@mapNotNull null   // un id vide ou en double ferait planter les listes
            val kind = o.optString("kind"); val ids = o.optJSONArray("ids") ?: return@mapNotNull null
            val list = (0 until ids.length()).mapNotNull { j ->
                val v = ids.opt(j)
                if (v is Number) (if (kind == "tv") "t" else "m") + v.toInt() else (v as? String)?.takeIf { it.length > 1 && (it[0] == 'm' || it[0] == 't') }
            }
            if (list.isEmpty()) null else Shelf(o.optString("id"), o.optString("title"), o.optString("group"), list, o.optString("style") == "rank")
        }.distinctBy { it.id }
    }

    /** Copie du disque seulement (instantanée) : de quoi afficher avant la réponse de TMDB. */
    suspend fun readLocal(dir: File) = withContext(Dispatchers.IO) {
        val f = File(dir, "decouvrir.json")
        readLocalSync(f)
    }

    private val PLATFORMS = listOf(8 to "Netflix", 119 to "Prime Video", 337 to "Disney+", 381 to "Canal+", 350 to "Apple TV+", 1899 to "Max", 531 to "Paramount+")
    private val MOODS = listOf(Triple("rire", "Envie de rire", "35"), Triple("frissons", "Frissons", "27"), Triple("action", "Ça bouge", "28"),
        Triple("sf", "Ailleurs et demain", "878"), Triple("famille", "En famille", "10751"), Triple("docu", "Histoires vraies", "99"))

    private class Refused : Exception()
    /** Une page TMDB ; la clé reste dans l'adresse, jamais dans un journal. */
    private fun page(path: String, key: String): JSONObject {
        val c = Http.shared.newBuilder().connectTimeout(6, java.util.concurrent.TimeUnit.SECONDS).readTimeout(10, java.util.concurrent.TimeUnit.SECONDS).build()
        val sep = if ('?' in path) "&" else "?"
        c.newCall(okhttp3.Request.Builder().url("${Tmdb.API}$path${sep}api_key=$key&language=fr-FR&region=FR").build()).execute().use { r ->
            if (r.code == 401) throw Refused()
            if (r.code != 200) throw java.io.IOException("TMDB ${r.code}")
            return JSONObject(r.body?.string().orEmpty())
        }
    }
    internal fun ids(o: JSONObject): List<Int> = o.optJSONArray("results")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it)?.optInt("id")?.takeIf { id -> id > 0 } } }.orEmpty()

    /** Compose les étagères ; une panne en route garde celles d'avant. [get] : une page TMDB (remplacée dans les tests). */
    internal fun build(now: Long, get: (String) -> JSONObject): String {
        val shelves = org.json.JSONArray(); val providers = org.json.JSONArray()
        fun shelf(id: String, title: String, kind: String, group: String, ids: List<Any>, rank: Boolean = false) {
            if (ids.isEmpty()) return
            shelves.put(JSONObject().put("id", id).put("title", title).put("kind", kind).put("group", group).put("ids", org.json.JSONArray(ids)).apply { if (rank) put("style", "rank") })
        }
        fun pages(path: String, n: Int) = (1..n).flatMap { ids(get(path + (if ('?' in path) "&" else "?") + "page=$it")) }.distinct()
        shelf("top-films", "Top 10 des films", "movie", "top10", pages("/trending/movie/week", 5), true)
        shelf("top-series", "Top 10 des séries", "tv", "top10", pages("/trending/tv/week", 5), true)
        val logos = runCatching { get("/watch/providers/movie?watch_region=FR").optJSONArray("results") }.getOrNull()
        for ((id, name) in PLATFORMS) {
            val q = "watch_region=FR&with_watch_providers=$id&sort_by=popularity.desc"
            val m = pages("/discover/movie?$q", 4).map { "m$it" }; val t = pages("/discover/tv?$q", 4).map { "t$it" }
            if (m.size + t.size == 0) continue
            shelf("plat-$id", name, "mix", "plateforme", m + t)
            val logo = logos?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) }.firstOrNull { it.optInt("provider_id") == id }?.optString("logo_path") }
            providers.put(JSONObject().put("id", id).put("name", name).put("shelf", "plat-$id").apply { if (!logo.isNullOrEmpty()) put("logo", logo) })
        }
        for ((id, title, genre) in MOODS) shelf("humeur-$id", title, "movie", "humeur", pages("/discover/movie?with_genres=$genre&sort_by=popularity.desc&vote_count.gte=200", 4))
        shelf("notes-films", "Les films les mieux notés", "movie", "top", pages("/movie/top_rated", 5))
        shelf("notes-series", "Les séries les mieux notées", "tv", "top", pages("/tv/top_rated", 5))
        return JSONObject().put("v", 2).put("at", now).put("shelves", shelves).put("providers", providers).toString()
    }

    suspend fun load(ctx: android.content.Context) = withContext(Dispatchers.IO) {
        val f = File(ctx.filesDir, "decouvrir.json")
        readLocalSync(f)
        val key = TmdbKey.get(ctx)
        if (key.isBlank() || DataMode.offline || System.currentTimeMillis() - loadedAt < FRESH_MS) return@withContext
        runCatching {
            val t = build(System.currentTimeMillis()) { page(it, key) }; val p = parse(t)
            if (p.isNotEmpty()) { shelves = p; providers = parseProviders(t); val tmp = File(f.path + ".tmp"); tmp.writeText(t); tmp.remplacer(f); loadedAt = System.currentTimeMillis() }
        }.onFailure { android.util.Log.w("Lucarne", "découvrir : indisponible (${it.javaClass.simpleName})") }
    }
}
