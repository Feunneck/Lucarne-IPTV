package io.lucarne.tv.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/**
 * Un match du calendrier sportif. Heures en secondes depuis 1970.
 * [live] : en cours ; [half] : 1 ou 2 (mi-temps en cours), 0 si inconnu ; [paused] : à la mi-temps.
 */
data class SportEvent(
    val id: String, val startSec: Long,
    val home: String, val away: String, val homeShort: String?, val awayShort: String?,
    val homeCrest: String?, val awayCrest: String?,
    val comp: String, val status: String, val scoreHome: Int?, val scoreAway: Int?, val half: Int = 0,
    /** Discipline ; [title] : intitulé quand ce n'est pas un match à deux équipes (Grand Prix, tournoi de tennis). */
    val kind: Sport.Kind = Sport.Kind.FOOT, val title: String? = null,
    /** Fin connue (tournoi), sinon null ; [clock] : minute de jeu ou détail en direct (« 67' », « 3e quart-temps »). */
    val endSec: Long? = null, val clock: String? = null,
) {
    /** Statut « en cours » resté figé (cache, API en retard) plus de 4 h après le coup d'envoi : en réalité terminé. */
    private val stale get() = endSec == null && nowSec() > startSec + 4 * 3600
    private val liveStatus get() = status == "IN_PLAY" || status == "PAUSED" || status == "LIVE"
    val live get() = liveStatus && !stale
    val paused get() = status == "PAUSED" && !stale
    val finished get() = status == "FINISHED" || status == "AWARDED" || (liveStatus && stale)
    /** « EN DIRECT · 2e mi-temps », « MI-TEMPS », « Terminé » ; null avant le match. */
    fun liveLabel(): String? = when {
        paused -> "MI-TEMPS"
        live -> "EN DIRECT" + when {
            clock != null -> " · $clock"
            half == 1 -> " · 1re mi-temps"; half == 2 -> " · 2e mi-temps"
            else -> ""
        }
        finished -> "Terminé"
        else -> null
    }
    companion object {
        /** Horloge (secondes) ; les tests la figent pour des matchs datés d'un jour fixe. */
        var nowSec: () -> Long = { System.currentTimeMillis() / 1000 }
    }
}

/**
 * Calendrier du football par football-data.org :
 * Ligue 1, Ligue des champions, Premier League, Liga, Serie A, Bundesliga, Eredivisie, Primeira Liga, Championship,
 * Brasileirão, Euro, Coupe du monde ; écussons ; scores (léger différé sur l'offre gratuite). 10 requêtes / min au plus.
 *
 * Choix : TheSportsDB gratuit ne renvoie qu'un match par compétition et
 * plafonne vite (erreur 429) ; API-Sports gratuit n'ouvre pas la saison en cours. Rugby, F1, tennis, NBA : le guide des chaînes.
 *
 * Partie pure : [parse] (testée dans SportsCalendarTest). Le réseau et le disque sont dans [SportsCalendar].
 */
object FootballData {
    const val BASE = "https://api.football-data.org/v4"

    /** Noms français des compétitions (l'API les donne en anglais). */
    fun compName(name: String?, code: String?): String = when (code) {
        "FL1" -> "Ligue 1"; "CL" -> "Ligue des champions"; "PL" -> "Premier League"; "PD" -> "Liga"; "SA" -> "Serie A"
        "BL1" -> "Bundesliga"; "DED" -> "Eredivisie"; "PPL" -> "Primeira Liga"; "ELC" -> "Championship"; "BSA" -> "Brasileirão"
        "EC" -> "Euro"; "WC" -> "Coupe du monde"; "EL" -> "Europa League"; "FL2" -> "Ligue 2"
        else -> name ?: "Football"
    }

    /** Écusson : l'API renvoie parfois du SVG, que l'appli n'affiche pas ; le même écusson existe en PNG. */
    fun crest(url: String?): String? = url?.takeIf { it.startsWith("http") }?.let { if (it.endsWith(".svg")) it.removeSuffix(".svg") + ".png" else it }

    private fun JsonElement?.obj() = this as? JsonObject
    private fun JsonObject.s(k: String) = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content
    private fun JsonObject.i(k: String) = s(k)?.toIntOrNull()

    /** Réponse de /v4/matches → matchs (les matchs sans équipes connues, « à déterminer », sont ignorés). */
    fun parse(json: String): List<SportEvent> {
        val root = Json.parseToJsonElement(json).jsonObject
        val list = (root["matches"] as? JsonArray) ?: return emptyList()
        return list.mapNotNull { e ->
            val o = e.obj() ?: return@mapNotNull null
            val home = o["homeTeam"].obj() ?: return@mapNotNull null
            val away = o["awayTeam"].obj() ?: return@mapNotNull null
            val hn = home.s("name") ?: return@mapNotNull null
            val an = away.s("name") ?: return@mapNotNull null
            val start = parseUtc(o.s("utcDate")) ?: return@mapNotNull null
            val comp = o["competition"].obj()
            val score = o["score"].obj()
            val full = score?.get("fullTime").obj()
            val halfT = score?.get("halfTime").obj()
            val status = o.s("status") ?: "SCHEDULED"
            // 2e mi-temps : le score de la mi-temps est connu et le match a repris
            val half = when {
                status != "IN_PLAY" -> 0
                halfT?.i("home") != null -> 2
                else -> 1
            }
            SportEvent(
                id = o.s("id") ?: "$start$hn", startSec = start,
                home = home.s("shortName") ?: hn, away = away.s("shortName") ?: an,
                homeShort = home.s("tla"), awayShort = away.s("tla"),
                homeCrest = crest(home.s("crest")), awayCrest = crest(away.s("crest")),
                comp = compName(comp?.s("name"), comp?.s("code")), status = status,
                scoreHome = full?.i("home"), scoreAway = full?.i("away"), half = half,
            )
        }
    }

    /** « 2026-11-07T19:45:00Z » → secondes depuis 1970, ou null. */
    fun parseUtc(v: String?): Long? = v?.let {
        runCatching {
            val f = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", java.util.Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }
            // ESPN écrit « 2026-11-07T18:00Z », sans les secondes
            val core = it.removeSuffix("Z").substringBefore('.').substringBefore('+').let { c -> if (c.length == 16) "$c:00" else c }
            f.parse(core)!!.time / 1000
        }.getOrNull()
    }

    // ---------- cache disque (sans la clé, jamais) ----------
    fun encode(at: Long, list: List<SportEvent>): String = buildJsonObject {
        put("at", at)
        put("e", buildJsonArray {
            list.forEach { v -> add(buildJsonObject {
                put("id", v.id); put("t", v.startSec); put("h", v.home); put("a", v.away); put("hs", v.homeShort); put("as", v.awayShort)
                put("hc", v.homeCrest); put("ac", v.awayCrest); put("c", v.comp); put("st", v.status)
                put("sh", v.scoreHome); put("sa", v.scoreAway); put("hf", v.half)
                put("k", v.kind.name); put("ti", v.title); put("en", v.endSec); put("cl", v.clock)
            }) }
        })
    }.toString()

    fun decode(text: String): Pair<Long, List<SportEvent>> {
        val o = Json.parseToJsonElement(text).jsonObject
        val at = o.s("at")?.toLongOrNull() ?: 0L
        val list = (o["e"] as? JsonArray).orEmpty().mapNotNull { e ->
            val v = e.obj() ?: return@mapNotNull null
            SportEvent(v.s("id") ?: return@mapNotNull null, v.s("t")?.toLongOrNull() ?: return@mapNotNull null,
                v.s("h") ?: "", v.s("a") ?: "", v.s("hs"), v.s("as"), v.s("hc"), v.s("ac"), v.s("c") ?: "Football",
                v.s("st") ?: "SCHEDULED", v.i("sh"), v.i("sa"), v.i("hf") ?: 0,
                runCatching { Sport.Kind.valueOf(v.s("k") ?: "FOOT") }.getOrDefault(Sport.Kind.FOOT), v.s("ti"), v.s("en")?.toLongOrNull(), v.s("cl"))
        }
        return at to list
    }
}

/**
 * Réseau + cache disque du calendrier. Aucun travail en arrière-plan : seul l'écran Sport l'appelle, tant qu'il est affiché
 * (calendrier au plus toutes les heures, scores du jour au plus toutes les minutes).
 */
class SportsCalendar(private val dir: java.io.File, private val key: () -> String?) {
    private val http by lazy {
        Http.shared.newBuilder().connectTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(10, java.util.concurrent.TimeUnit.SECONDS).build()
    }
    private val file get() = java.io.File(dir, "sport-calendrier.json")
    @Volatile private var mem: Pair<Long, List<SportEvent>>? = null
    @Volatile private var retryAt = 0L
    /** Dernier problème, en clair (« Clé refusée… »), ou null. Jamais la clé ni la réponse brute. */
    @Volatile var problem: String? = null
        private set

    val configured get() = !key().isNullOrBlank()

    /** Ce qui est connu (mémoire, sinon disque), même ancien : affiché tout de suite. */
    fun known(): List<SportEvent> {
        mem?.let { return it.second }
        val d = runCatching { FootballData.decode(file.readText()) }.getOrNull() ?: return emptyList()
        mem = d
        return d.second
    }
    fun knownAt(): Long = mem?.first ?: 0L

    /** Date locale « 2026-11-05 » dans [offset] jours (sans java.time, absent de Fire OS 7). */
    private fun day(offset: Int): String {
        val c = java.util.Calendar.getInstance().apply { add(java.util.Calendar.DAY_OF_YEAR, offset) }
        return java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(c.time)
    }

    /** Calendrier d'aujourd'hui à J+3, si le dernier a plus d'une heure (ou [force]). */
    suspend fun calendar(force: Boolean = false): List<SportEvent> {
        val cur = mem ?: known().let { mem }
        if (!force && cur != null && System.currentTimeMillis() - cur.first < 60 * 60_000L) return cur.second
        val got = fetch("/matches?dateFrom=${day(0)}&dateTo=${day(9)}") ?: return cur?.second.orEmpty()   // 10 jours au plus (offre gratuite)
        save(got)
        return got
    }

    /** Scores du jour (une requête), fusionnés au calendrier connu. */
    suspend fun refreshToday(): List<SportEvent> {
        val got = fetch("/matches?dateFrom=${day(0)}&dateTo=${day(1)}") ?: return known()
        val byId = got.associateBy { it.id }
        val merged = known().map { byId[it.id] ?: it } + got.filter { g -> known().none { it.id == g.id } }
        mem = (mem?.first ?: System.currentTimeMillis()) to merged.sortedBy { it.startSec }
        runCatching { val tmp = java.io.File(file.path + ".tmp"); tmp.writeText(FootballData.encode(mem!!.first, mem!!.second)); tmp.remplacer(file) }
        return mem!!.second
    }

    private fun save(list: List<SportEvent>) {
        val now = System.currentTimeMillis()
        mem = now to list.sortedBy { it.startSec }
        runCatching { val tmp = java.io.File(file.path + ".tmp"); tmp.writeText(FootballData.encode(now, mem!!.second)); tmp.remplacer(file) }
    }

    private suspend fun fetch(path: String): List<SportEvent>? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val k = key()?.trim().orEmpty()
        if (k.isEmpty()) { problem = null; return@withContext null }
        // limite de débit dépassée : on attend le délai annoncé par le serveur avant toute nouvelle requête
        if (System.currentTimeMillis() < retryAt) return@withContext null
        runCatching {
            http.newCall(okhttp3.Request.Builder().url(FootballData.BASE + path).header("X-Auth-Token", k).build()).execute().use { r ->
                when (r.code) {
                    200 -> { problem = null; FootballData.parse(r.body?.string().orEmpty()) }
                    400, 401, 403 -> { problem = "Clé du calendrier refusée : vérifie-la dans les Réglages"; null }
                    429 -> {
                        val wait = r.header("X-RequestCounter-Reset")?.trim()?.toLongOrNull()?.coerceIn(5, 3600) ?: 60
                        retryAt = System.currentTimeMillis() + wait * 1000
                        problem = "Calendrier : trop de demandes, nouvel essai dans $wait s"; null
                    }
                    else -> { problem = "Calendrier indisponible pour le moment (${r.code})"; null }
                }
            }
        }.getOrElse { problem = "Calendrier injoignable (connexion)"; null }
    }
}

object SportKey {
    private fun sp(ctx: android.content.Context) = ctx.applicationContext.getSharedPreferences("sport", android.content.Context.MODE_PRIVATE)
    fun get(ctx: android.content.Context): String? = sp(ctx).getString("cle", null)?.takeIf { it.isNotBlank() }
    fun set(ctx: android.content.Context, v: String?) { sp(ctx).edit().apply { if (v.isNullOrBlank()) remove("cle") else putString("cle", v.trim()) }.apply() }
    /** ESPN (source non officielle, en dernier recours) : activée par défaut, désactivable dans Réglages › Sport. */
    fun espnOn(ctx: android.content.Context) = sp(ctx).getBoolean("espn", true)
    fun setEspn(ctx: android.content.Context, on: Boolean) = sp(ctx).edit().putBoolean("espn", on).apply()
    /** Dernier filtre de l'onglet Sport (Tous, Football, Rugby, Basket, F1). */
    fun filter(ctx: android.content.Context): String = sp(ctx).getString("filtre", "ALL") ?: "ALL"
    fun setFilter(ctx: android.content.Context, f: String) = sp(ctx).edit().putString("filtre", f).apply()
}

/**
 * Écussons des équipes absentes du calendrier (série 14 : « sur les matchs en direct il n'y avait pas les
 * logos » — Europa League, Conference League, rugby… ne sont pas dans l'offre gratuite de football-data.org).
 * Recherche par nom sur TheSportsDB (clé publique de démonstration « 123 », documentée par TheSportsDB : ce n'est pas une
 * clé personnelle), résultat vérifié par [SportTeams.same], gardé sur le disque (trouvé : pour toujours ; introuvable :
 * 7 jours). Une requête toutes les 2,5 s au plus (limite gratuite : 30 / min), seulement pendant que l'écran Sport est affiché.
 */
class TeamBadges(private val dir: java.io.File) {
    private val file get() = java.io.File(dir, "sport-ecussons2.json")
    private val http by lazy {
        Http.shared.newBuilder().connectTimeout(6, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(8, java.util.concurrent.TimeUnit.SECONDS).build()
    }
    /** nom normalisé → (écusson ou "" si introuvable, heure de la recherche) */
    private var map: HashMap<String, Pair<String, Long>>? = null
    @Volatile private var lastCall = 0L
    @Volatile private var blockedUntil = 0L

    private fun key(name: String) = Search.norm(name).lowercase().trim()

    private fun load(): HashMap<String, Pair<String, Long>> = map ?: HashMap<String, Pair<String, Long>>().also { m ->
        runCatching {
            Json.parseToJsonElement(file.readText()).jsonObject.forEach { (k, v) ->
                val a = v as? JsonArray ?: return@forEach
                m[k] = ((a[0] as JsonPrimitive).content) to ((a[1] as JsonPrimitive).content.toLong())
            }
        }
        map = m
    }

    /** Écusson déjà connu (sans réseau), ou null. */
    fun known(name: String): String? = synchronized(this) { load()[key(name)]?.first?.takeIf { it.isNotEmpty() } }

    /** Écusson connu ou cherché (réseau, lent : à appeler une équipe à la fois). */
    suspend fun find(name: String, sport: String? = null): String? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val k = key(name)
        synchronized(this@TeamBadges) { load()[k] }?.let { (url, at) ->
            if (url.isNotEmpty() || System.currentTimeMillis() - at < 7 * 24 * 3600_000L) return@withContext url.ifEmpty { null }
        }
        if (System.currentTimeMillis() < blockedUntil) return@withContext null
        // formes essayées : le nom, sans son dernier mot (« Juventus Turin » → « Juventus »), le mot le plus long
        val q = SEARCH_NAMES[k] ?: name.trim()
        val words = q.split(' ').filter { it.isNotBlank() }
        val tries = listOfNotNull(q, words.dropLast(1).joinToString(" ").takeIf { words.size >= 2 && it.length >= 4 },
            words.maxByOrNull { it.length }?.takeIf { words.size >= 2 && it.length >= 5 }).distinct()
        var found: String? = null
        for (t in tries) {
            val wait = 2_500 - (System.currentTimeMillis() - lastCall)
            if (wait > 0) kotlinx.coroutines.delay(wait)
            lastCall = System.currentTimeMillis()
            val body = runCatching {
                http.newCall(okhttp3.Request.Builder().url("https://www.thesportsdb.com/api/v1/json/123/searchteams.php?t=" +
                    java.net.URLEncoder.encode(t, "UTF-8")).build()).execute().use { r ->
                    if (r.code == 429) { blockedUntil = System.currentTimeMillis() + 60_000; null } else r.body?.string()
                }
            }.getOrNull() ?: break
            found = runCatching { pick(q, body, sport) }.getOrNull()
            if (found != null) break
        }
        synchronized(this@TeamBadges) {
            val m = load(); m[k] = (found ?: "") to System.currentTimeMillis()
            runCatching {
                val txt = buildJsonObject { m.forEach { (n, v) -> put(n, buildJsonArray { add(JsonPrimitive(v.first)); add(JsonPrimitive(v.second)) }) } }.toString()
                val tmp = java.io.File(file.path + ".tmp"); tmp.writeText(txt); tmp.remplacer(file)
            }
        }
        found
    }

    companion object {
        /** Nom court du calendrier → nom chez TheSportsDB, quand la recherche par le nom court ne trouve rien. */
        private val SEARCH_NAMES = mapOf("bayonne" to "Aviron Bayonnais", "perpignan" to "USA Perpignan")

        /** Réponse de searchteams → écusson (version réduite) de l'équipe qui correspond vraiment à [name], ou null. */
        fun pick(name: String, json: String, sport: String? = null): String? {
            val teams = (Json.parseToJsonElement(json).jsonObject["teams"] as? JsonArray) ?: return null
            // le mot le plus distinctif du nom doit se retrouver chez l'équipe trouvée (« USA Perpignan » ≠ sélection « USA »)
            val key = SportTeams.tokens(name).maxByOrNull { it.length }
            for (e in teams) {
                val o = e as? JsonObject ?: continue
                fun s(k: String) = (o[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content
                if (sport != null && s("strSport")?.equals(sport, ignoreCase = true) == false) continue
                val all = (listOfNotNull(s("strTeam"), s("strTeamShort")) + s("strTeamAlternate").orEmpty().split(',')).flatMap { SportTeams.tokens(it) }
                if (key != null && key !in all) continue
                val names = listOfNotNull(s("strTeam"), s("strTeamShort")) + s("strTeamAlternate").orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }
                if (names.any { SportTeams.same(name, it) }) return s("strBadge")?.takeIf { it.startsWith("http") }?.let { "$it/small" }
            }
            return null
        }
    }
}
