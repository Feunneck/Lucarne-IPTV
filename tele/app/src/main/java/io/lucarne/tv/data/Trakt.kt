package io.lucarne.tv.data

import android.content.SharedPreferences
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Le suivi Trakt, facultatif : chacun crée sa clé gratuite sur trakt.tv et la colle dans les Réglages. Ce qui est vu ici y est noté, et ce
 * qui a été vu ailleurs se coche ici. Rien d'autre que le numéro TMDB du titre et l'avancement ne part.
 */
class Trakt(private val p: SharedPreferences, private val demander: (Request) -> Pair<Int, String> = ::envoyer) {
    class Code(val appareil: String, val code: String, val adresse: String, val pause: Int, val expire: Int)
    enum class Reponse { ATTENTE, RELIE, REFUS }
    /** Un film, ou un épisode d'une série, par numéro TMDB. */
    data class Titre(val tmdb: Int, val saison: Int = 0, val numero: Int = 0) { val film get() = numero == 0 }

    private fun lu(k: String) = Secret.open(p.getString(k, null)).orEmpty()
    private fun garder(vararg v: Pair<String, String>) = p.edit().apply { v.forEach { putString(it.first, Secret.seal(it.second)) } }.apply()
    val pret get() = lu("client").isNotEmpty() && lu("secret").isNotEmpty(); val relie get() = pret && !p.getString("jeton", null).isNullOrEmpty()
    /** Les deux clés, séparées par une espace. */
    val cles: String? get() = if (pret) lu("client") + " " + lu("secret") else null
    fun poserCles(c: String, s: String): Boolean { val r = Regex("[A-Za-z0-9_-]{32,128}"); if (!r.matches(c.trim()) || !r.matches(s.trim())) return false; garder("client" to c.trim(), "secret" to s.trim()); return true }
    fun oublier(tout: Boolean = false) { if (tout) p.edit().clear().apply() else p.edit().remove("jeton").remove("relance").remove("attente").apply() }

    private fun poster(chemin: String, o: JsonObject, avecJeton: Boolean = false) = demander(Request.Builder().url("$API/$chemin").post(o.toString().toRequestBody("application/json".toMediaType())).entetes(avecJeton).build())
    private fun Request.Builder.entetes(j: Boolean) = header("trakt-api-version", "2").header("trakt-api-key", lu("client")).apply { if (j) header("Authorization", "Bearer " + lu("jeton")) }
    private fun objet(t: String) = runCatching { Json.parseToJsonElement(t).jsonObject }.getOrNull()
    private fun JsonObject.s(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull.orEmpty()
    private fun JsonObject.n(k: String) = (this[k] as? JsonPrimitive)?.intOrNull ?: 0
    private fun corps(vararg v: Pair<String, Any>) = buildJsonObject { v.forEach { (k, x) -> if (x is Number) put(k, x) else put(k, x.toString()) } }

    fun demanderCode(): Code? { val (c, t) = poster("oauth/device/code", corps("client_id" to lu("client"))); return if (c != 200) null else objet(t)?.let { Code(it.s("device_code"), it.s("user_code"), it.s("verification_url").ifBlank { "https://trakt.tv/activate" }, maxOf(3, it.n("interval")), it.n("expires_in").coerceAtLeast(60)) }?.takeIf { it.code.isNotBlank() } }
    fun verifier(d: Code): Reponse { val (c, t) = poster("oauth/device/token", corps("code" to d.appareil, "client_id" to lu("client"), "client_secret" to lu("secret"))); return if (c == 200) { if (retenir(t)) Reponse.RELIE else Reponse.REFUS } else if (c == 400 || c == 429 || c == 0 || c >= 500) Reponse.ATTENTE else Reponse.REFUS }
    private fun retenir(t: String): Boolean { val o = objet(t) ?: return false; val j = o.s("access_token").ifBlank { return false }; garder("jeton" to j, "relance" to o.s("refresh_token")); return true }
    @Synchronized private fun renouveler(avant: String): Boolean { if (lu("jeton") != avant) return relie
        val (c, t) = poster("oauth/token", corps("refresh_token" to lu("relance"), "client_id" to lu("client"), "client_secret" to lu("secret"), "redirect_uri" to "urn:ietf:wg:oauth:2.0:oob", "grant_type" to "refresh_token"))
        if (c == 400 || c == 401) oublier(); return c == 200 && retenir(t) }
    private fun avecJeton(f: () -> Pair<Int, String>): Pair<Int, String> { if (!relie) return 401 to ""; val j = lu("jeton"); val r = f(); return if (r.first == 401 && renouveler(j)) f() else r }

    private fun ids(n: Int) = buildJsonObject { putJsonObject("ids") { put("tmdb", n) } }
    /** Vrai si Trakt l'a noté, ou ne connaît pas ce titre (inutile d'insister). */
    fun noterVu(x: Titre, quand: Long = System.currentTimeMillis()): Boolean { val d = java.time.Instant.ofEpochMilli(quand).toString()
        val o = buildJsonObject { if (x.film) putJsonArray("movies") { add(JsonObject(ids(x.tmdb) + ("watched_at" to JsonPrimitive(d)))) } else putJsonArray("shows") { add(JsonObject(ids(x.tmdb) + ("seasons" to buildJsonArray { addJsonObject { put("number", x.saison); putJsonArray("episodes") { addJsonObject { put("number", x.numero); put("watched_at", d) } } } }))) } }
        return avecJeton { poster("sync/history", o, true) }.first.let { it in 200..299 || it == 404 || it == 422 } }
    /** Où l'on s'est arrêté, pour reprendre dans une autre appli. */
    fun noterPause(x: Titre, pourcent: Double): Boolean { val o = buildJsonObject { if (x.film) put("movie", ids(x.tmdb)) else { put("show", ids(x.tmdb)); putJsonObject("episode") { put("season", x.saison); put("number", x.numero) } }; put("progress", Math.round(pourcent * 10) / 10.0) }
        return avecJeton { poster("scrobble/pause", o, true) }.first.let { it in 200..299 || it == 404 || it == 409 || it == 422 } }
    private fun lire(chemin: String): JsonArray? = avecJeton { demander(Request.Builder().url("$API/$chemin").entetes(true).build()) }.let { (c, t) -> if (c == 200) runCatching { Json.parseToJsonElement(t).jsonArray }.getOrNull() else null }
    private fun tmdb(o: JsonObject?, k: String) = ((o?.get(k) as? JsonObject)?.get("ids") as? JsonObject)?.n("tmdb") ?: 0
    fun filmsVus(): Set<Int>? = lire("sync/watched/movies")?.map { tmdb(it as? JsonObject, "movie") }?.filter { it > 0 }?.toSet()
    fun episodesVus(): List<Titre>? = lire("sync/watched/shows")?.flatMap { s -> val o = s as? JsonObject; val t = tmdb(o, "show"); if (t <= 0) emptyList() else (o?.get("seasons") as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.flatMap { x -> (x["episodes"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.map { Titre(t, x.n("number"), it.n("number")) } } }

    companion object {
        private const val API = "https://api.trakt.tv"; const val CREER = "https://trakt.tv/oauth/applications/new"
        private fun envoyer(r: Request): Pair<Int, String> = runCatching { Http.shared.newCall(r).execute().use { it.code to it.body?.string().orEmpty() } }.getOrDefault(0 to "")
    }
}

/** Écoute ce qui est vu dans l'appli et le porte à Trakt sans jamais gêner la lecture ; rapporte ce qui a été vu ailleurs. */
class TraktSuivi(private val sp: SharedPreferences, val trakt: Trakt, private val repo: Repository, private val scope: CoroutineScope) {
    private val pauses = HashMap<String, Job>()
    /** Une position notée chaque minute : on n'envoie que la dernière, quand la lecture s'est arrêtée. */
    /** Trakt appartient au profil qui l'a relié : ce que regardent les autres n'y va pas, et ses « vus » ne se cochent pas chez eux. */
    suspend fun aMoi(): Boolean { val q = sp.getString("qui", "").orEmpty()
        if (q.isNotEmpty() && repo.prefs.personnes.first().none { it.id == q }) { trakt.oublier(); sp.edit().remove("qui").apply(); return false }   // profil retiré
        return repo.prefs.personne.first().id == q }
    suspend fun appartenir() { val id = repo.prefs.personne.first().id; sp.edit().putString("qui", id).apply() }
    fun noter(cle: String, pos: Long, duree: Long, vu: Boolean) { if (!trakt.relie || Demo.isDemo(repo.compteActif)) return
        synchronized(pauses) { pauses.remove(cle)?.cancel(); if (!vu && (duree <= 0 || pos * 100 / duree !in 2..93)) return
            pauses[cle] = scope.launch(Dispatchers.IO) { if (!aMoi()) return@launch; if (!vu) delay(90_000); val t = titre(cle); if (t != null) { if (vu) { if (!trakt.noterVu(t)) mettreDeCote(t) } else trakt.noterPause(t, pos * 100.0 / duree) }; synchronized(pauses) { if (pauses[cle] === coroutineContext[Job]) pauses.remove(cle) } } } }
    private suspend fun titre(cle: String): Trakt.Titre? { val c = repo.catalog ?: return null; val p = cle.split(':'); val id = p.getOrNull(1)?.toIntOrNull() ?: return null
        return when (p[0]) { "vod" -> c.vodGroupById[id]?.variants?.firstOrNull { it.tmdb > 0 }?.let { Trakt.Titre(it.tmdb) }
            "ep" -> { val s = c.seriesGroupById[id]?.variants?.firstOrNull { it.tmdb > 0 } ?: return null; val e = runCatching { repo.seriesEpisodes(id, c.seriesById[id]?.lastModified ?: 0L) }.getOrNull()?.values?.flatten()?.firstOrNull { it.id == p.getOrNull(2)?.toIntOrNull() } ?: return null; if (e.number <= 0) null else Trakt.Titre(s.tmdb, e.season, e.number) }
            else -> null } }
    /** Sans réseau : gardé, et renvoyé au prochain passage. */
    private fun mettreDeCote(t: Trakt.Titre) = synchronized(this) { sp.edit().putStringSet("attente", (sp.getStringSet("attente", null).orEmpty() + "${t.tmdb}:${t.saison}:${t.numero}:${System.currentTimeMillis()}").toList().takeLast(300).toSet()).apply() }

    suspend fun actualiser(force: Boolean = false) = withContext(Dispatchers.IO) { val c = repo.catalog; if (!trakt.relie || !aMoi() || c == null || Demo.isDemo(repo.compteActif) || !force && System.currentTimeMillis() - sp.getLong("lu", 0) < 6 * 3600_000L) return@withContext false
        for (x in sp.getStringSet("attente", null).orEmpty()) { val n = x.split(':').mapNotNull { it.toLongOrNull() }; if (n.size != 4 || trakt.noterVu(Trakt.Titre(n[0].toInt(), n[1].toInt(), n[2].toInt()), n[3])) synchronized(this@TraktSuivi) { sp.edit().putStringSet("attente", sp.getStringSet("attente", null).orEmpty() - x).apply() } }
        val films = trakt.filmsVus() ?: return@withContext false; val eps = trakt.episodesVus() ?: return@withContext false
        val cles = films.mapNotNull { c.vodGroupByTmdb[it] }.flatMap { g -> g.variants.map { "vod:${it.id}" } } + eps.mapNotNull { e -> c.seriesGroupByTmdb[e.tmdb]?.let { Prefs.sharedEpisodeKey(it.key, e.saison, e.numero) } }
        val neufs = cles.toSet() - repo.prefs.watched.first(); if (neufs.isNotEmpty()) repo.prefs.markWatchedAll(neufs, true); sp.edit().putLong("lu", System.currentTimeMillis()).apply(); true }
}
