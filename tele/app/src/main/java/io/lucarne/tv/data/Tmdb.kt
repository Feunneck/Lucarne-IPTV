package io.lucarne.tv.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/**
 * TMDB : logo officiel du titre, image de fond, distribution (nom, rôle, photo) et images des
 * épisodes, à partir de l'identifiant TMDB que donne le fournisseur. Une demande par titre ouvert, gardée sur le disque.
 * Données fournies par TMDB (mention « Données TMDB » dans Réglages › À propos, comme TMDB le demande).
 *
 * Clé API v3 : celle intégrée à la compilation (BuildConfig.TMDB_API_KEY, lue hors du dépôt), ou celle saisie dans
 * Réglages › TMDB ([TmdbKey]). Jamais écrite dans un journal. Sans clé ou sans identifiant : les replis (titre, initiales).
 * Partie pure : [Tmdb] (testée dans TmdbTest).
 */
object Tmdb {
    const val API = "https://api.themoviedb.org/3"
    const val IMG = "https://image.tmdb.org/t/p/"

    class Person(val name: String, val role: String?, val photo: String?, val id: Int = 0)
    class Info(val title: String?, val logo: String?, val backdrop: String?, val overview: String?, val year: String?, val genres: List<String>,
               val runtimeMin: Int?, val seasons: Int?, val cast: List<Person>, val director: String?,
               /** Saga (collection TMDB) à laquelle appartient le film, ou null. */
               val collection: Int? = null, val collectionName: String? = null,
               /** Style streaming : note TMDB (sur 10), état de la série (« En cours », « Terminée »), âge conseillé en France (« 16+ »). */
               val vote: Double? = null, val status: String? = null, val age: String? = null)
    /** Un titre TMDB (tendances, filmographie, saga) : « movie » ou « tv » et son identifiant. */
    class Ref(val type: String, val id: Int, val title: String?, val date: String?, val role: String? = null, val popularity: Double = 0.0)
    class PersonInfo(val name: String, val photo: String?, val known: String?, val credits: List<Ref>)
    class Episode(val number: Int, val name: String?, val still: String?, val runtimeMin: Int?, val airDate: String? = null, val vote: Double? = null, val overview: String? = null)

    private fun JsonElement?.o() = this as? JsonObject
    private fun JsonElement?.a() = this as? JsonArray
    private fun JsonObject.s(k: String) = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content?.takeIf { it.isNotBlank() }
    private fun JsonObject.i(k: String) = s(k)?.toDoubleOrNull()?.toInt()

    /** Adresse d'image TMDB à la taille [size] (w342, w780, w1280, original…). */
    fun img(path: String?, size: String) = path?.takeIf { it.startsWith("/") }?.let { "$IMG$size$it" }

    /** Logo : français d'abord, puis anglais, puis sans texte ; le mieux noté de chaque langue. */
    fun pickLogo(images: JsonObject?): String? {
        val logos = images?.get("logos").a()?.mapNotNull { it.o() } ?: return null
        for (lang in listOf("fr", "en", null)) {
            logos.filter { it.s("iso_639_1") == lang }.maxByOrNull { it.s("vote_average")?.toDoubleOrNull() ?: 0.0 }?.s("file_path")?.let { return it }
        }
        return logos.firstOrNull()?.s("file_path")
    }

    fun parseDetails(json: String, logoSize: String = "w500", backdropSize: String = "w1280", profileSize: String = "w185"): Info {
        val o = Json.parseToJsonElement(json).jsonObject
        val images = o["images"].o()
        val credits = o["aggregate_credits"].o() ?: o["credits"].o()
        val cast = credits?.get("cast").a()?.mapNotNull { it.o() }?.take(15)?.map { c ->
            val role = c.s("character") ?: c["roles"].a()?.firstOrNull()?.o()?.s("character")
            Person(c.s("name") ?: "", role, img(c.s("profile_path"), profileSize), c.i("id") ?: 0)
        }?.filter { it.name.isNotEmpty() }.orEmpty()
        val director = credits?.get("crew").a()?.mapNotNull { it.o() }?.firstOrNull { it.s("job") == "Director" }?.s("name")
            ?: o["created_by"].a()?.mapNotNull { it.o()?.s("name") }?.firstOrNull()
        return Info(
            title = o.s("title") ?: o.s("name"),
            logo = img(pickLogo(images), logoSize),
            backdrop = img(o.s("backdrop_path"), backdropSize),
            overview = o.s("overview"),
            year = (o.s("release_date") ?: o.s("first_air_date"))?.take(4),
            genres = o["genres"].a()?.mapNotNull { it.o()?.s("name") }.orEmpty(),
            runtimeMin = o.i("runtime") ?: o["episode_run_time"].a()?.firstOrNull()?.let { (it as? JsonPrimitive)?.content?.toIntOrNull() },
            seasons = o.i("number_of_seasons"),
            cast = cast, director = director,
            collection = o["belongs_to_collection"].o()?.i("id"), collectionName = o["belongs_to_collection"].o()?.s("name"),
            vote = o.s("vote_average")?.toDoubleOrNull()?.takeIf { it > 0 && (o.i("vote_count") ?: 0) >= 20 },
            status = when (o.s("status")) { "Returning Series", "In Production" -> "En cours"; "Ended" -> "Terminée"; "Canceled" -> "Annulée"; else -> null },
            age = frenchAge(o),
        )
    }

    /** Âge conseillé en France : classification de la série (content_ratings) ou du film (release_dates), « 16+ » ; « Tous publics » omis. */
    fun frenchAge(o: JsonObject): String? {
        val fr = { arr: JsonArray? -> arr?.mapNotNull { it.o() }?.firstOrNull { it.s("iso_3166_1") == "FR" } }
        val raw = fr(o["content_ratings"].o()?.get("results").a())?.s("rating")
            ?: fr(o["release_dates"].o()?.get("results").a())?.get("release_dates").a()?.mapNotNull { it.o()?.s("certification") }?.firstOrNull()
        val n = raw?.filter { it.isDigit() }?.toIntOrNull() ?: return null
        return if (n in 10..18) "$n+" else null
    }

    /** /trending/all/week : titres dans l'ordre TMDB (personnes exclues). */
    fun parseTrending(json: String): List<Ref> =
        Json.parseToJsonElement(json).jsonObject["results"].a()?.mapNotNull { it.o() }?.mapNotNull { r ->
            val t = r.s("media_type") ?: return@mapNotNull null
            if (t != "movie" && t != "tv") return@mapNotNull null
            Ref(t, r.i("id") ?: return@mapNotNull null, r.s("title") ?: r.s("name"), r.s("release_date") ?: r.s("first_air_date"))
        }.orEmpty()

    /** /person/{id}?append_to_response=combined_credits : nom, photo, films et séries (rôle tenu), plus connus d'abord. */
    fun parsePerson(json: String, profileSize: String = "w342"): PersonInfo {
        val o = Json.parseToJsonElement(json).jsonObject
        val cc = o["combined_credits"].o()
        val refs = (cc?.get("cast").a()?.mapNotNull { it.o() }.orEmpty() + cc?.get("crew").a()?.mapNotNull { it.o() }.orEmpty()).mapNotNull { r ->
            val t = r.s("media_type") ?: return@mapNotNull null
            if (t != "movie" && t != "tv") return@mapNotNull null
            Ref(t, r.i("id") ?: return@mapNotNull null, r.s("title") ?: r.s("name"), r.s("release_date") ?: r.s("first_air_date"),
                r.s("character") ?: r.s("job"), r.s("popularity")?.toDoubleOrNull() ?: 0.0)
        }.distinctBy { it.type + it.id }.sortedByDescending { it.popularity }
        return PersonInfo(o.s("name") ?: "", img(o.s("profile_path"), profileSize), o.s("known_for_department"), refs)
    }

    /** /collection/{id} : les films de la saga, dans l'ordre de sortie (les films sans date à la fin). */
    fun parseCollection(json: String): List<Ref> =
        Json.parseToJsonElement(json).jsonObject["parts"].a()?.mapNotNull { it.o() }?.mapNotNull { r ->
            Ref("movie", r.i("id") ?: return@mapNotNull null, r.s("title"), r.s("release_date"))
        }.orEmpty().sortedWith(compareBy({ it.date.isNullOrBlank() }, { it.date }))

    /** Réponse de /tv/{id}/season/{n} : épisodes (numéro, titre, image, durée). */
    fun parseSeason(json: String, stillSize: String = "w300"): List<Episode> =
        Json.parseToJsonElement(json).jsonObject["episodes"].a()?.mapNotNull { it.o() }?.mapNotNull { e ->
            Episode(e.i("episode_number") ?: return@mapNotNull null, e.s("name"), img(e.s("still_path"), stillSize), e.i("runtime"),
                e.s("air_date"), e.s("vote_average")?.toDoubleOrNull()?.takeIf { it > 0 }, e.s("overview"))
        }.orEmpty()

    fun detailsUrl(type: String, id: Int, key: String) =
        "$API/$type/$id?api_key=$key&language=fr-FR&append_to_response=images,${if (type == "tv") "aggregate_credits,content_ratings" else "credits,release_dates"}&include_image_language=fr,en,null"
    fun seasonUrl(id: Int, season: Int, key: String) = "$API/tv/$id/season/$season?api_key=$key&language=fr-FR"
    fun recommendationsUrl(type: String, id: Int, key: String) = "$API/$type/$id/recommendations?api_key=$key&language=fr-FR&page=1"
    /** Identifiants d'une liste TMDB (« results »). */
    fun parseIds(json: String): List<Int> = Json.parseToJsonElement(json).jsonObject["results"].a()?.mapNotNull { it.o()?.i("id") }.orEmpty()
    fun trendingUrl(page: Int, key: String) = "$API/trending/all/week?api_key=$key&language=fr-FR&page=$page"
    fun personUrl(id: Int, key: String) = "$API/person/$id?api_key=$key&language=fr-FR&append_to_response=combined_credits"
    fun collectionUrl(id: Int, key: String) = "$API/collection/$id?api_key=$key&language=fr-FR"
}

object TmdbKey {
    private fun sp(ctx: android.content.Context) = ctx.applicationContext.getSharedPreferences("tmdb", android.content.Context.MODE_PRIVATE)
    fun get(ctx: android.content.Context): String = sp(ctx).getString("cle", null)?.takeIf { it.isNotBlank() } ?: io.lucarne.tv.BuildConfig.TMDB_API_KEY
    fun custom(ctx: android.content.Context): Boolean = !sp(ctx).getString("cle", null).isNullOrBlank()
    fun set(ctx: android.content.Context, v: String?) { sp(ctx).edit().apply { if (v.isNullOrBlank()) remove("cle") else putString("cle", v.trim()) }.apply() }
}

object DataMode { @Volatile var offline = false }

/** Réseau + cache disque (un fichier par titre, gardé 30 jours). Jamais la clé dans un journal ni un message d'erreur. */
class TmdbClient(private val dir: java.io.File, private val key: () -> String, private val light: Boolean) {
    private val http by lazy {
        Http.shared.newBuilder().connectTimeout(6, java.util.concurrent.TimeUnit.SECONDS).readTimeout(10, java.util.concurrent.TimeUnit.SECONDS).build()
    }
    private fun cache(name: String) = java.io.File(java.io.File(dir, "tmdb").apply { mkdirs() }, name)

    private suspend fun fetch(url: String, file: java.io.File, maxAgeMs: Long = 30L * 86400_000L): String? {
        if (DataMode.offline) return runCatching { file.readText() }.getOrNull()
        return fetchNet(url, file, maxAgeMs)
    }
    private suspend fun fetchNet(url: String, file: java.io.File, maxAgeMs: Long): String? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        if (file.exists() && System.currentTimeMillis() - file.lastModified() < maxAgeMs) return@withContext runCatching { file.readText() }.getOrNull()
        runCatching {
            http.newCall(okhttp3.Request.Builder().url(url).build()).execute().use { r -> if (r.code == 200) r.body?.string() else null }
        }.getOrNull()?.also { t -> runCatching { val tmp = java.io.File(file.path + ".tmp"); tmp.writeText(t); tmp.renameTo(file) } }
            ?: runCatching { file.readText() }.getOrNull()   // hors ligne : l'ancienne copie
    }

    /** Prochain épisode annoncé d'une série suivie (TMDB « next_episode_to_air »), rafraîchi toutes les 12 h : (saison, épisode, date AAAA-MM-JJ). */
    suspend fun nextToAir(id: Int): Triple<Int, Int, String>? {
        val k = key().takeIf { it.isNotBlank() } ?: return null
        val t = fetch("${Tmdb.API}/tv/$id?api_key=$k&language=fr-FR", cache("next-$id.json"), 12L * 3600_000L) ?: return null
        return runCatching {
            val n = kotlinx.serialization.json.Json.parseToJsonElement(t).jsonObject["next_episode_to_air"] as? kotlinx.serialization.json.JsonObject ?: return null
            val d = (n["air_date"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.takeIf { it.length == 10 } ?: return null
            Triple((n["season_number"] as kotlinx.serialization.json.JsonPrimitive).content.toInt(), (n["episode_number"] as kotlinx.serialization.json.JsonPrimitive).content.toInt(), d)
        }.onFailure { android.util.Log.w("Lucarne", "TMDB à venir : réponse illisible (${it.javaClass.simpleName})") }.getOrNull()
    }

    /** Fiche TMDB d'un film (« movie ») ou d'une série (« tv »), ou null (pas de clé, pas de réseau, identifiant inconnu). */
    suspend fun details(type: String, id: Int): Tmdb.Info? {
        val k = key().takeIf { it.isNotBlank() } ?: return null
        val t = fetch(Tmdb.detailsUrl(type, id, k), cache("$type-$id.json")) ?: return null
        return runCatching { Tmdb.parseDetails(t, logoSize = "w500", backdropSize = "w1280") }.getOrNull()
    }

    suspend fun season(id: Int, season: Int): List<Tmdb.Episode> {
        val k = key().takeIf { it.isNotBlank() } ?: return emptyList()
        val t = fetch(Tmdb.seasonUrl(id, season, k), cache("tv-$id-s$season.json")) ?: return emptyList()
        return runCatching { Tmdb.parseSeason(t) }.getOrDefault(emptyList())
    }

    /** Tendances de la semaine (films et séries), 3 pages TMDB (60 titres), gardées une journée. */
    suspend fun trending(): List<Tmdb.Ref> {
        trendingMem?.let { (at, l) -> if (System.currentTimeMillis() - at < 3600_000L && l.isNotEmpty()) return l }
        val k = key().takeIf { it.isNotBlank() } ?: return emptyList()
        return (1..3).flatMap { p ->
            fetch(Tmdb.trendingUrl(p, k), cache("trending-$p.json"), 86400_000L)?.let { runCatching { Tmdb.parseTrending(it) }.getOrNull() }.orEmpty()
        }.distinctBy { it.type + it.id }.also { if (it.isNotEmpty()) trendingMem = System.currentTimeMillis() to it }
    }
    @Volatile private var trendingMem: Pair<Long, List<Tmdb.Ref>>? = null

    /** Titres proches d'un film (« movie ») ou d'une série (« tv »), gardés 7 jours. */
    suspend fun recommendations(type: String, id: Int): List<Int> {
        val k = key().takeIf { it.isNotBlank() } ?: return emptyList()
        val t = fetch(Tmdb.recommendationsUrl(type, id, k), cache("reco-$type-$id.json"), 7L * 86400_000L) ?: return emptyList()
        return runCatching { Tmdb.parseIds(t) }.getOrDefault(emptyList())
    }

    /** Page acteur : nom, photo, filmographie (gardée 30 jours). */
    suspend fun person(id: Int): Tmdb.PersonInfo? {
        val k = key().takeIf { it.isNotBlank() } ?: return null
        val t = fetch(Tmdb.personUrl(id, k), cache("person-$id.json")) ?: return null
        return runCatching { Tmdb.parsePerson(t, if (light) "w342" else "h632") }.getOrNull()
    }

    /** Films d'une saga, dans l'ordre (gardés 30 jours). */
    suspend fun collection(id: Int): List<Tmdb.Ref> {
        val k = key().takeIf { it.isNotBlank() } ?: return emptyList()
        val t = fetch(Tmdb.collectionUrl(id, k), cache("collection-$id.json")) ?: return emptyList()
        return runCatching { Tmdb.parseCollection(t) }.getOrDefault(emptyList())
    }

    /** « Tester la clé » : une requête simple ; message en clair, jamais la clé. */
    suspend fun test(candidate: String): String = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        if (candidate.isBlank()) return@withContext "Aucune clé"
        runCatching {
            http.newCall(okhttp3.Request.Builder().url("${Tmdb.API}/configuration?api_key=${candidate.trim()}").build()).execute().use { r ->
                when (r.code) { 200 -> "Clé valide"; 401 -> "Clé refusée par TMDB (vérifie la « clé API » v3, 32 caractères)"; else -> "TMDB répond ${r.code}" }
            }
        }.getOrElse { "TMDB injoignable (connexion)" }
    }
}
