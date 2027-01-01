package io.lucarne.tv.data

import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock

import kotlinx.coroutines.async
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

enum class SportSource(val label: String, val file: String) {
    FOOTBALL_DATA("football-data.org", "sport-src-fd.json"),
    API_SPORTS("API-Sports", "sport-src-as.json"),
    JOLPICA("Jolpica (F1)", "sport-src-f1b.json"),
    THE_SPORTS_DB("TheSportsDB", "sport-src-tsdb3.json"),
    ESPN("ESPN (non officiel)", "sport-espn6.json"),
}

/** État d'une source, affiché dans Réglages › Sport. */
enum class SourceState(val label: String) {
    OK("OK"), NO_KEY("sans clé"), QUOTA("quota atteint"), REFUSED("refusé"), DOWN("injoignable"), OFF("désactivé"), WAITING("pas encore interrogé")
}

object SportPicks {
    val KINDS = listOf(Sport.Kind.FOOT, Sport.Kind.RUGBY, Sport.Kind.BASKET, Sport.Kind.MOTOR)
    val FOOT = setOf("Ligue 1", "Premier League", "Liga", "Serie A", "Bundesliga", "Ligue des champions", "Europa League", "Conference League")
    /** : Ligue des nations, Euro, Coupe du monde (tous les matchs), et tous les matchs des Bleus. */
    val NATIONS = setOf("Ligue des nations", "Euro", "Coupe du monde")
    fun wanted(e: SportEvent): Boolean = when (e.kind) {
        Sport.Kind.FOOT -> e.comp in FOOT || e.comp in NATIONS || e.home == "France" || e.away == "France"
        Sport.Kind.RUGBY -> e.comp == "Top 14" || e.home == "France" || e.away == "France"
        Sport.Kind.BASKET -> e.comp == "NBA"
        Sport.Kind.MOTOR -> e.comp == "Formule 1"
        else -> false
    }
    fun chip(k: Sport.Kind) = when (k) { Sport.Kind.FOOT -> "Football"; Sport.Kind.RUGBY -> "Rugby"; Sport.Kind.BASKET -> "Basket"; Sport.Kind.MOTOR -> "F1"; else -> k.label }
}

/** Fusion et dédoublonnage : même match = même sport, début à ± 15 min, mêmes équipes (dans un sens ou dans l'autre). */
object SportMerge {
    const val TOLERANCE_SEC = 15 * 60L

    fun same(a: SportEvent, b: SportEvent): Boolean {
        if (a.kind != b.kind || kotlin.math.abs(a.startSec - b.startSec) > TOLERANCE_SEC) return false
        val teams = a.home.isNotBlank() && a.away.isNotBlank() && b.home.isNotBlank() && b.away.isNotBlank()
        if (teams) return SportTeams.sameMatch(a.home, a.away, b.home to b.away)
        // séances de F1 (pas d'équipes) : même séance = même type de séance au même moment
        if (a.home.isBlank() && b.home.isBlank()) return sessionOf(a.title) == sessionOf(b.title)
        return false
    }

    private fun sessionOf(t: String?) = t?.substringAfterLast(" · ")?.lowercase()?.trim().orEmpty()

    /** [lists] dans l'ordre de priorité des sources : la première garde son match, les suivantes complètent ce qui manque. */
    fun merge(lists: List<List<SportEvent>>): List<SportEvent> {
        val out = ArrayList<SportEvent>()
        for (list in lists) for (e in list) {
            val i = out.indexOfFirst { same(it, e) }
            if (i < 0) out += e else out[i] = complete(out[i], e)
        }
        return out.sortedWith(compareBy<SportEvent> { it.startSec }.thenBy { it.id })
    }

    /** Ce que la source moins prioritaire [o] sait de plus : blasons, et l'état en direct ou final si [b] en est resté avant le match. */
    private fun complete(b: SportEvent, o: SportEvent): SportEvent {
        var r = b.copy(homeCrest = b.homeCrest ?: o.homeCrest, awayCrest = b.awayCrest ?: o.awayCrest,
            homeShort = b.homeShort ?: o.homeShort, awayShort = b.awayShort ?: o.awayShort)
        // rang : terminé 2 > en cours 1 > à venir 0 ; l'autre source ne l'emporte que si elle en sait plus (jamais de retour en arrière)
        fun rank(e: SportEvent) = if (e.status == "FINISHED" || e.status == "AWARDED") 3 else if (e.live) 2 else if (e.finished) 1 else 0   // 1 = « en cours » figé
        if (rank(o) > rank(b) || (rank(o) == 2 && rank(b) == 2 && o.scoreHome != null && (o.scoreHome ?: 0) + (o.scoreAway ?: 0) > (b.scoreHome ?: 0) + (b.scoreAway ?: 0))) r = r.copy(status = o.status, scoreHome = o.scoreHome, scoreAway = o.scoreAway, half = o.half, clock = o.clock)
        return r
    }
}

private fun JsonElement?.obj() = this as? JsonObject
private fun JsonElement?.arr() = this as? JsonArray
private fun JsonObject.s(k: String) = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content
private fun JsonObject.l(k: String) = s(k)?.toLongOrNull()
private fun JsonObject.i(k: String) = s(k)?.toIntOrNull()

/** API-Sports (football v3, rugby v1, basketball v1) : analyse des réponses, ligues retenues. Partie pure, testée. */
object ApiSports {
    fun host(k: Sport.Kind) = when (k) {
        Sport.Kind.FOOT -> "https://v3.football.api-sports.io/fixtures"
        Sport.Kind.RUGBY -> "https://v1.rugby.api-sports.io/games"
        else -> "https://v1.basketball.api-sports.io/games"
    }
    val KINDS = listOf(Sport.Kind.FOOT, Sport.Kind.RUGBY, Sport.Kind.BASKET)

    /** Football : identifiant de ligue → nom (clé de [TvRights.TABLE]) ; le second booléen = matchs de la France seulement. */
    private val FOOT = mapOf(61 to ("Ligue 1" to false), 62 to ("Ligue 2" to false), 66 to ("Coupe de France" to false),
        2 to ("Ligue des champions" to false), 3 to ("Europa League" to false), 848 to ("Conference League" to false),
        39 to ("Premier League" to false), 140 to ("Liga" to false), 135 to ("Serie A" to false), 78 to ("Bundesliga" to false),
        5 to ("Ligue des nations" to false), 10 to ("Match amical" to true), 1 to ("Coupe du monde" to false), 4 to ("Euro" to false),
        32 to ("Qualifications Coupe du monde" to true))

    private fun norm(s: String) = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")

    /** Rugby : par le nom de la ligue (identifiants peu documentés), null = ligue ignorée. */
    fun rugbyComp(name: String): String? = norm(name).let { n -> when {
        "top 14" in n -> "Top 14"; "pro d2" in n -> "Pro D2"
        "champions cup" in n -> "Champions Cup"; "challenge cup" in n -> "Challenge Cup"
        "six nations" in n || "6 nations" in n -> "Six Nations"
        "nations championship" in n -> "Nations Championship"; "autumn nations" in n -> "Nations Championship"
        "rugby championship" in n -> "Rugby Championship"; "world cup" in n && "u20" !in n && "women" !in n -> "Coupe du monde de rugby"
        "premiership" in n && "women" !in n -> "Premiership"
        else -> null } }

    /** Basket : NBA, Euroleague, Eurocup, championnat de France (Betclic Élite). */
    fun basketComp(id: Int?, name: String, country: String?): String? = when {
        id == 12 -> "NBA"; id == 120 -> "Euroleague"; id == 194 -> "Eurocup"
        country == "France" && norm(name).let { "lnb" in it || "pro a" in it || "elite" in it } -> "Betclic Élite"
        else -> null
    }

    /** État API-Sports → état commun ([SportEvent.status]) et détail en français. */
    internal fun status(short: String?, elapsed: Int?, kind: Sport.Kind): Triple<String, Int, String?> = when (short) {
        "1H" -> Triple("IN_PLAY", 1, elapsed?.let { "$it'" }); "2H" -> Triple("IN_PLAY", 2, elapsed?.let { "$it'" })
        "ET", "P", "BT", "PT", "OT" -> Triple("IN_PLAY", 0, if (kind == Sport.Kind.BASKET) "prolongation" else "prolongation")
        "Q1", "Q2", "Q3", "Q4" -> Triple("IN_PLAY", 0, "${short.drop(1)}e quart-temps")
        "HT" -> Triple("PAUSED", 0, null)
        "LIVE", "INT" -> Triple("IN_PLAY", 0, null)
        "FT", "AET", "PEN", "AOT", "AW" -> Triple("FINISHED", 0, null)
        "AWD", "WO" -> Triple("AWARDED", 0, null)
        "PST", "POST", "CANC", "ABD", "SUSP", "INTR" -> Triple("POSTPONED", 0, null)
        else -> Triple("SCHEDULED", 0, null)
    }

    fun parse(json: String, kind: Sport.Kind): List<SportEvent> {
        val root = runCatching { Json.parseToJsonElement(json).jsonObject }.getOrNull() ?: return emptyList()
        val out = ArrayList<SportEvent>()
        for (x in root["response"].arr().orEmpty()) {
            val o = x.obj() ?: continue
            val fx = if (kind == Sport.Kind.FOOT) o["fixture"].obj() ?: continue else o
            val league = o["league"].obj() ?: continue
            val lid = league.i("id"); val lname = league.s("name").orEmpty()
            val country = o["country"].obj()?.s("name") ?: league.s("country")
            val teams = o["teams"].obj() ?: continue
            val h = teams["home"].obj() ?: continue; val a = teams["away"].obj() ?: continue
            val hn = Espn.fr(h.s("name") ?: continue); val an = Espn.fr(a.s("name") ?: continue)
            val comp = when (kind) {
                Sport.Kind.FOOT -> FOOT[lid]?.let { (c, franceOnly) -> if (franceOnly && hn != "France" && an != "France") null else c }
                Sport.Kind.RUGBY -> rugbyComp(lname)
                else -> basketComp(lid, lname, country)
            } ?: continue
            val start = fx.l("timestamp") ?: FootballData.parseUtc(fx.s("date")) ?: continue
            val st = fx["status"].obj()
            val (status, half, clock) = status(st?.s("short"), st?.i("elapsed") ?: st?.i("timer"), kind)
            val show = status != "SCHEDULED" && status != "POSTPONED"
            val (sh, sa) = when (kind) {
                Sport.Kind.FOOT -> o["goals"].obj()?.let { it.i("home") to it.i("away") } ?: (null to null)
                Sport.Kind.BASKET -> o["scores"].obj()?.let { it["home"].obj()?.i("total") to it["away"].obj()?.i("total") } ?: (null to null)
                else -> o["scores"].obj()?.let { it.i("home") to it.i("away") } ?: (null to null)
            }
            out += SportEvent("as:${kind.name.lowercase()}:${fx.s("id") ?: continue}", start, hn, an, null, null,
                h.s("logo")?.takeIf { it.startsWith("http") }, a.s("logo")?.takeIf { it.startsWith("http") },
                comp, status, sh.takeIf { show }, sa.takeIf { show }, half, kind = kind, clock = clock)
        }
        return out
    }

    /** Erreur signalée dans la réponse (clé refusée, plan, quota), sinon null. */
    fun error(json: String): String? {
        val root = runCatching { Json.parseToJsonElement(json).jsonObject }.getOrNull() ?: return "réponse illisible"
        return when (val e = root["errors"]) {
            is JsonObject -> e.values.firstOrNull()?.let { (it as? JsonPrimitive)?.content ?: it.toString() }
            is JsonArray -> e.firstOrNull()?.toString()
            else -> null
        }
    }
}

/** Jolpica (F1) : une carte par séance (essais, qualifications, sprint, course). Partie pure, testée. */
object Jolpica {
    const val URL = "https://api.jolpi.ca/ergast/f1/%d/races/?format=json&limit=40"

    private val PLACES = mapOf("Brazilian" to "Brésil", "São Paulo" to "São Paulo", "Mexico City" to "Mexico", "Las Vegas" to "Las Vegas",
        "Qatar" to "Qatar", "Abu Dhabi" to "Abou Dhabi", "United States" to "États-Unis", "Japanese" to "Japon", "Spanish" to "Espagne",
        "Monaco" to "Monaco", "Belgian" to "Belgique", "British" to "Grande-Bretagne", "Hungarian" to "Hongrie", "Dutch" to "Pays-Bas",
        "Italian" to "Italie", "Australian" to "Australie", "Chinese" to "Chine", "Bahrain" to "Bahreïn", "Saudi Arabian" to "Arabie saoudite",
        "Miami" to "Miami", "Canadian" to "Canada", "Austrian" to "Autriche", "Azerbaijan" to "Azerbaïdjan", "Singapore" to "Singapour",
        "Emilia Romagna" to "Émilie-Romagne", "Madrid" to "Madrid", "Barcelona-Catalunya" to "Barcelone")

    fun gp(raceName: String): String = raceName.removeSuffix(" Grand Prix").trim().let { "GP de ${PLACES[it] ?: it}" }

    private val SESSIONS = listOf("FirstPractice" to "Essais libres 1", "SecondPractice" to "Essais libres 2", "ThirdPractice" to "Essais libres 3",
        "SprintQualifying" to "Qualifications sprint", "SprintShootout" to "Qualifications sprint", "Sprint" to "Course sprint", "Qualifying" to "Qualifications")

    fun parse(json: String): List<SportEvent> {
        val root = runCatching { Json.parseToJsonElement(json).jsonObject }.getOrNull() ?: return emptyList()
        val races = root["MRData"].obj()?.get("RaceTable").obj()?.get("Races").arr().orEmpty()
        val out = ArrayList<SportEvent>()
        for (r in races) {
            val o = r.obj() ?: continue
            val name = gp(o.s("raceName") ?: continue)
            val id = "${o.s("season")}-${o.s("round")}"
            val flag = flag(o["Circuit"].obj()?.get("Location").obj()?.s("country"))
            fun at(x: JsonObject?) = x?.let { d -> d.s("date")?.let { FootballData.parseUtc(it + "T" + (d.s("time") ?: "12:00:00Z")) } }
            for ((k, label) in SESSIONS) at(o[k].obj())?.let { out += motor("jolpica:$id:$k", it, "$name · $label", flag) }
            at(o)?.let { out += motor("jolpica:$id:Race", it, "$name · Course", flag) }
        }
        return out.distinctBy { it.id }
    }

    /** Drapeau du pays du Grand Prix (flagcdn, public, sans clé), gardé dans le blason « domicile » : la case F1 n'est plus que du texte. */
    private val ISO = mapOf("Australia" to "au", "Austria" to "at", "Azerbaijan" to "az", "Bahrain" to "bh", "Belgium" to "be", "Brazil" to "br",
        "Canada" to "ca", "China" to "cn", "Hungary" to "hu", "Italy" to "it", "Japan" to "jp", "Malaysia" to "my", "Mexico" to "mx", "Monaco" to "mc",
        "Netherlands" to "nl", "Qatar" to "qa", "Saudi Arabia" to "sa", "Singapore" to "sg", "Spain" to "es", "UAE" to "ae", "UK" to "gb",
        "USA" to "us", "United States" to "us", "France" to "fr", "Portugal" to "pt", "Turkey" to "tr", "Germany" to "de", "Argentina" to "ar")
    fun flag(country: String?): String? = ISO[country]?.let { "https://flagcdn.com/w160/$it.png" }

    private fun motor(id: String, start: Long, title: String, flag: String?) =
        SportEvent(id, start, "", "", null, null, flag, null, "Formule 1", "SCHEDULED", null, null, kind = Sport.Kind.MOTOR, title = title)
}

/** TheSportsDB (clé de test publique) : prochain match de quelques ligues, avec les blasons. Partie pure, testée. */
object TheSportsDb {
    const val URL = "https://www.thesportsdb.com/api/v1/json/123/eventsnextleague.php?id=%d"
    /** Identifiant TheSportsDB → (nom affiché, sport). */
    val LEAGUES = mapOf(4430 to ("Top 14" to Sport.Kind.RUGBY), 4714 to ("Six Nations" to Sport.Kind.RUGBY),
        4387 to ("NBA" to Sport.Kind.BASKET), 5852 to ("Nations Championship" to Sport.Kind.RUGBY))
    /** Prochains matchs d'une équipe (le XV de France : ses tests de novembre ne sont dans aucune ligue suivie à l'avance). */
    const val TEAM_URL = "https://www.thesportsdb.com/api/v1/json/123/eventsnext.php?id=%d"
    val TEAMS = mapOf(137128 to Sport.Kind.RUGBY)
    /** Programme d'un jour pour un sport (offre gratuite : 3 matchs au plus). */
    const val DAY_URL = "https://www.thesportsdb.com/api/v1/json/123/eventsday.php?d=%s&s=Rugby"

    /** Compétition d'un match d'après le nom de sa ligue (requêtes par équipe ou par jour), null = ignorée. */
    fun compOf(league: String?, kind: Sport.Kind): String? = league?.let { if (kind == Sport.Kind.RUGBY) ApiSports.rugbyComp(it) else null }

    /** « France Rugby » → « France », « Wales Rugby » → « Pays de Galles ». */
    fun team(n: String) = Espn.fr(n.removeSuffix(" Rugby").trim())

    fun parse(json: String, comp: String?, kind: Sport.Kind): List<SportEvent> {
        val root = runCatching { Json.parseToJsonElement(json).jsonObject }.getOrNull() ?: return emptyList()
        return root["events"].arr().orEmpty().mapNotNull { e ->
            val o = e.obj() ?: return@mapNotNull null
            val start = o.s("strTimestamp")?.let { FootballData.parseUtc(if (it.endsWith("Z") || it.contains('+')) it else it + "Z") }
                ?: o.s("dateEvent")?.let { d -> FootballData.parseUtc(d + "T" + (o.s("strTime") ?: "12:00:00") + "Z") } ?: return@mapNotNull null
            val c = comp ?: compOf(o.s("strLeague"), kind) ?: return@mapNotNull null
            SportEvent("tsdb:${o.s("idEvent") ?: return@mapNotNull null}", start, team(o.s("strHomeTeam") ?: return@mapNotNull null),
                team(o.s("strAwayTeam") ?: return@mapNotNull null), null, null,
                o.s("strHomeTeamBadge")?.takeIf { it.startsWith("http") }, o.s("strAwayTeamBadge")?.takeIf { it.startsWith("http") },
                c, "SCHEDULED", null, null, kind = kind)
        }
    }
}

/** Compteur de requêtes par source et par jour (le quota d'API-Sports est de 100 par sport et par jour). */
class SportBudget(private val get: (String) -> Int, private val put: (String, Int) -> Unit, private val today: () -> String) {
    fun used(key: String) = get("$key@${today()}")
    fun left(key: String, limit: Int) = limit - used(key)
    /** Vrai si chacune des [keys] a encore au moins [need] requêtes avant [limit] (marge comprise). */
    fun enough(keys: List<String>, need: Int, limit: Int) = keys.all { left(it, limit) >= need }
    fun take(key: String, limit: Int): Boolean {
        val n = used(key); if (n >= limit) return false
        put("$key@${today()}", n + 1); return true
    }
}

/**
 * Réseau, cache disque et état des sources. Seul l'écran Sport l'appelle, tant qu'il est affiché :
 * une mise à jour complète par jour et par source (au premier affichage du jour), puis, pour les matchs du jour en cours
 * ou imminents, un suivi léger (au plus toutes les 10 min par sport, dans le quota).
 */
class SportHub(
    private val dir: java.io.File,
    private val fd: SportsCalendar?,
    private val espn: EspnCalendar?,
    private val apiKey: () -> String,
    private val espnOn: () -> Boolean,
    private val budget: SportBudget,
) {
    private val http by lazy {
        Http.shared.newBuilder().connectTimeout(8, java.util.concurrent.TimeUnit.SECONDS).readTimeout(12, java.util.concurrent.TimeUnit.SECONDS).build()
    }
    private val mem = java.util.concurrent.ConcurrentHashMap<SportSource, Pair<Long, List<SportEvent>>>()
    val states = java.util.concurrent.ConcurrentHashMap<SportSource, SourceState>()
    private val liveAt = java.util.concurrent.ConcurrentHashMap<Sport.Kind, Long>()

    companion object {
        const val AS_LIMIT = 45   // sur 100 : la même clé peut servir à deux boîtiers
        const val FORCE_NEED = 22   // actualisation à la main : 2 requêtes par sport + 20 gardées pour le suivi des matchs du soir
        fun dayKey(offset: Int = 0): String = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
            .apply { timeZone = java.util.TimeZone.getTimeZone("Europe/Paris") }
            .format(java.util.Date(System.currentTimeMillis() + offset * 86_400_000L))
    }

    private fun cached(s: SportSource): Pair<Long, List<SportEvent>>? = mem[s] ?: when (s) {
        SportSource.ESPN -> espn?.let { it.knownAt() to it.known() }
        SportSource.FOOTBALL_DATA -> fd?.let { it.knownAt() to it.known() }
        else -> runCatching { FootballData.decode(java.io.File(dir, s.file).readText()) }.getOrNull()
    }?.also { if (s != SportSource.ESPN && s != SportSource.FOOTBALL_DATA) mem[s] = it }

    /** [at] : heure de la mise à jour retenue (une passe incomplète garde l'ancienne, pour être refaite). */
    private fun store(s: SportSource, list: List<SportEvent>, at: Long = System.currentTimeMillis()) {
        val now = at; mem[s] = now to list.sortedBy { it.startSec }
        runCatching { val f = java.io.File(dir, s.file); val tmp = java.io.File(f.path + ".tmp"); tmp.writeText(FootballData.encode(now, mem[s]!!.second)); tmp.remplacer(f) }
    }

    /** Tout ce qui est connu, fusionné (sources dans l'ordre de priorité), seulement les sports retenus. */
    fun known(): List<SportEvent> = withBadges(SportMerge.merge(order().map { s -> cached(s)?.second.orEmpty().filter(SportPicks::wanted) }))

    /** Écussons trouvés à part (TheSportsDB, par nom) pour les équipes qu'aucune source n'illustre ; lus sur le disque, sans réseau. */
    @Volatile var badges: TeamBadges? = null
    private fun withBadges(all: List<SportEvent>): List<SportEvent> {
        // drapeaux donnés par ESPN à des clubs, déjà dans son cache disque : écartés aussi à la lecture
        val list = all.map { e -> if (e.kind == Sport.Kind.MOTOR) e else {
            val h = e.homeCrest?.let { Espn.clubLogo(it, e.home) }; val a = e.awayCrest?.let { Espn.clubLogo(it, e.away) }
            if (h == e.homeCrest && a == e.awayCrest) e else e.copy(homeCrest = h, awayCrest = a) } }
        val b = badges ?: return list
        return list.map { e ->
            if (e.kind == Sport.Kind.MOTOR || (e.homeCrest != null && e.awayCrest != null)) e
            else e.copy(homeCrest = e.homeCrest ?: e.home.takeIf { it.isNotBlank() }?.let(b::known),
                awayCrest = e.awayCrest ?: e.away.takeIf { it.isNotBlank() }?.let(b::known))
        }
    }

    /** Cherche (lentement, une équipe à la fois) les écussons qui manquent encore ; au plus [max] équipes par passage. */
    suspend fun findMissingBadges(max: Int = 24) {
        val b = badges ?: return
        val names = known().filter { it.kind != Sport.Kind.MOTOR }.flatMap { e ->
            listOfNotNull(e.home.takeIf { e.homeCrest == null && it.isNotBlank() }?.let { it to e.kind },
                e.away.takeIf { e.awayCrest == null && it.isNotBlank() }?.let { it to e.kind })
        }.distinctBy { it.first }.take(max)
        for ((n, k) in names) b.find(n, when (k) { Sport.Kind.RUGBY -> "Rugby"; Sport.Kind.BASKET -> "Basketball"; Sport.Kind.FOOT -> "Soccer"; else -> null })
    }
    fun knownAt(): Long = order().mapNotNull { cached(it)?.first }.maxOrNull() ?: 0L

    private fun order() = listOfNotNull(SportSource.FOOTBALL_DATA, SportSource.API_SPORTS, SportSource.JOLPICA, SportSource.THE_SPORTS_DB,
        SportSource.ESPN.takeIf { espnOn() })

    private fun sameDay(ms: Long) = ms > 0 && java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
        .apply { timeZone = java.util.TimeZone.getTimeZone("Europe/Paris") }.format(java.util.Date(ms)) == dayKey()

    /** Mise à jour du jour pour chaque source qui ne l'a pas encore eue ; [force] : toutes. */
    // une seule passe à la fois : celle de l'écran Sport et celle de Réglages › Sport (actualisation à la main) s'attendent
    private val passLock = kotlinx.coroutines.sync.Mutex()
    private val forceScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO)
    /** Vrai pendant une actualisation lancée à la main (Réglages grise alors sa ligne). */
    val forcing = kotlinx.coroutines.flow.MutableStateFlow(false)

    /**
     * Actualisation à la main (Réglages › Sport) : la passe existante, toutes les sources, sans autre changement. Refusée, avec le
     * message à afficher, si le quota d'API-Sports du jour ne laisse pas la place (2 requêtes par sport, plus une réserve pour le
     * suivi des matchs en direct de ce soir). Renvoie null si lancée ou déjà en cours (une 2e pression ne relance rien).
     */
    fun forceRefresh(): String? {
        if (forcing.value) return null
        if (apiKey().isNotBlank() && !budget.enough(ApiSports.KINDS.map { "as:${it.name}" }, FORCE_NEED, AS_LIMIT)) return "Limite du jour atteinte, réessayez demain"
        if (!forcing.compareAndSet(false, true)) return null
        forceScope.launch { try { refresh(force = true) } finally { forcing.value = false } }
        return null
    }

    suspend fun refresh(force: Boolean = false): List<SportEvent> = passLock.withLock { kotlinx.coroutines.coroutineScope {
        val jobs = listOf(
            async { if (fd == null || !fd.configured) states[SportSource.FOOTBALL_DATA] = SourceState.NO_KEY
                    else if (force || !sameDay(fd.knownAt())) { fd.calendar(force = true); states[SportSource.FOOTBALL_DATA] = if (fd.problem == null) SourceState.OK else stateOf(fd.problem) } },
            async { if (force || !sameDay(cached(SportSource.API_SPORTS)?.first ?: 0)) apiSportsDaily() else states.putIfAbsent(SportSource.API_SPORTS, SourceState.OK) },
            async { if (force || !sameDay(cached(SportSource.JOLPICA)?.first ?: 0)) jolpica() else states.putIfAbsent(SportSource.JOLPICA, SourceState.OK) },
            async { if (force || !sameDay(cached(SportSource.THE_SPORTS_DB)?.first ?: 0)) tsdb() else states.putIfAbsent(SportSource.THE_SPORTS_DB, SourceState.OK) },
            async { if (!espnOn()) states[SportSource.ESPN] = SourceState.OFF
                    else if (espn != null) { espn.refresh(6 * 60 * 60_000L); states[SportSource.ESPN] = if (espn.problem == null) SourceState.OK else SourceState.DOWN } },
        )
        jobs.forEach { it.await() }
        runCatching { findMissingBadges() }
        known()
    } }

    private fun stateOf(problem: String?) = when {
        problem == null -> SourceState.OK
        "refus" in problem -> SourceState.REFUSED
        "trop de demandes" in problem -> SourceState.QUOTA
        else -> SourceState.DOWN
    }

    /** Suivi léger des matchs du jour : par sport ayant un match en cours ou qui commence dans les 15 min, au plus toutes les 10 min. */
    suspend fun refreshLive(): List<SportEvent> {
        val nowS = System.currentTimeMillis() / 1000
        val cur = known()
        fun hot(e: SportEvent) = e.live || (!e.finished && e.status != "POSTPONED" && e.startSec in (nowS - 3 * 3600)..(nowS + 15 * 60))
        val kinds = cur.filter(::hot).map { it.kind }.toSet()
        if (kinds.isEmpty()) return cur
        for (k in kinds.intersect(ApiSports.KINDS.toSet())) {
            if (System.currentTimeMillis() - (liveAt[k] ?: 0L) < 10 * 60_000L) continue
            liveAt[k] = System.currentTimeMillis()
            val got = apiSports(k, dayKey()) ?: continue
            val old = cached(SportSource.API_SPORTS)?.second.orEmpty()
            val byId = got.associateBy { it.id }
            store(SportSource.API_SPORTS, old.map { byId[it.id] ?: it } + got.filter { g -> old.none { it.id == g.id } })
        }
        if (espnOn()) espn?.refreshLive()
        if (fd?.configured == true && Sport.Kind.FOOT in kinds) fd.refreshToday()
        return known()
    }

    private suspend fun apiSportsDaily() {
        if (apiKey().isBlank()) { states[SportSource.API_SPORTS] = SourceState.NO_KEY; return }
        val all = ArrayList<SportEvent>()
        var any = false
        for (k in ApiSports.KINDS) for (d in listOf(dayKey(0), dayKey(1))) apiSports(k, d)?.let { all += it; any = true }
        // un échec complet ne doit pas effacer ce qu'on savait
        if (any) store(SportSource.API_SPORTS, all.distinctBy { it.id })
    }

    private suspend fun apiSports(k: Sport.Kind, day: String): List<SportEvent>? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val key = apiKey()
        if (key.isBlank()) { states[SportSource.API_SPORTS] = SourceState.NO_KEY; return@withContext null }
        if (!budget.take("as:${k.name}", AS_LIMIT)) { states[SportSource.API_SPORTS] = SourceState.QUOTA; return@withContext null }
        runCatching {
            http.newCall(okhttp3.Request.Builder().url("${ApiSports.host(k)}?date=$day&timezone=Europe/Paris").header("x-apisports-key", key).build()).execute().use { r ->
                val body = r.body?.string().orEmpty()
                when {
                    r.code == 401 || r.code == 403 -> { states[SportSource.API_SPORTS] = SourceState.REFUSED; null }
                    r.code == 429 -> { states[SportSource.API_SPORTS] = SourceState.QUOTA; null }
                    r.code != 200 -> { states[SportSource.API_SPORTS] = SourceState.DOWN; null }
                    else -> {
                        val err = ApiSports.error(body)
                        if (err != null) {
                            states[SportSource.API_SPORTS] = when {
                                "limit" in err.lowercase() || "requests" in err.lowercase() -> SourceState.QUOTA
                                "key" in err.lowercase() || "token" in err.lowercase() -> SourceState.REFUSED
                                else -> SourceState.OK   // « plan » : date hors de l'offre gratuite, pas une panne
                            }
                            emptyList()
                        } else { states[SportSource.API_SPORTS] = SourceState.OK; ApiSports.parse(body, k) }
                    }
                }
            }
        }.getOrElse { states[SportSource.API_SPORTS] = SourceState.DOWN; null }
    }

    private suspend fun get(url: String): String? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        runCatching { http.newCall(okhttp3.Request.Builder().url(url).build()).execute().use { r -> if (r.code == 200) r.body?.string() else null } }.getOrNull()
    }

    private suspend fun jolpica() {
        val y = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)
        val body = get(Jolpica.URL.format(y))
        if (body == null) { states[SportSource.JOLPICA] = SourceState.DOWN; return }
        val nowS = System.currentTimeMillis() / 1000
        store(SportSource.JOLPICA, Jolpica.parse(body).filter { it.startSec >= nowS - 86_400 })   // reste de la saison
        states[SportSource.JOLPICA] = SourceState.OK
    }

    private suspend fun tsdbGet(url: String): String? {
        kotlinx.coroutines.delay(6_500)
        return get(url) ?: run { kotlinx.coroutines.delay(20_000); get(url) }
    }

    private suspend fun tsdb() {
        val all = ArrayList<SportEvent>(); var ok = 0; var asked = 0
        val prev = cached(SportSource.THE_SPORTS_DB)
        val old = prev?.second.orEmpty(); val oldAt = prev?.first ?: 0L
        fun merged() = (all + old.filter { o -> all.none { it.id == o.id } }).distinctBy { it.id }
        fun keep(l: List<SportEvent>) { ok++; all += l; store(SportSource.THE_SPORTS_DB, merged(), oldAt) }
        suspend fun ask(url: String, parse: (String) -> List<SportEvent>) { asked++; tsdbGet(url)?.let { keep(parse(it)) } }
        for ((id, k) in TheSportsDb.TEAMS) ask(TheSportsDb.TEAM_URL.format(id)) { TheSportsDb.parse(it, null, k) }
        // programme rugby des 8 prochains jours (tests internationaux, coupes)
        for (d in 0..7) ask(TheSportsDb.DAY_URL.format(dayKey(d))) { TheSportsDb.parse(it, null, Sport.Kind.RUGBY) }
        for ((id, v) in TheSportsDb.LEAGUES) ask(TheSportsDb.URL.format(id)) { TheSportsDb.parse(it, v.first, v.second) }
        if (ok == 0) { states[SportSource.THE_SPORTS_DB] = SourceState.DOWN; return }
        // tout a répondu : la liste neuve remplace l'ancienne ; sinon les anciens matchs des ligues muettes restent, et la
        // passe sera refaite à la prochaine ouverture
        // presque tout (≥ 3/4) : la passe compte pour la journée (une ligue durablement muette ne la fait pas refaire à chaque ouverture)
        if (ok == asked) store(SportSource.THE_SPORTS_DB, all.distinctBy { it.id })
        else store(SportSource.THE_SPORTS_DB, merged(), if (ok * 4 >= asked * 3) System.currentTimeMillis() else oldAt)
        states[SportSource.THE_SPORTS_DB] = SourceState.OK
    }

    /** État de chaque source, pour Réglages › Sport. */
    fun report(): List<Pair<SportSource, SourceState>> = SportSource.entries.map { s ->
        s to (if (s == SportSource.ESPN && !espnOn()) SourceState.OFF
              else if (s == SportSource.API_SPORTS && apiKey().isBlank()) SourceState.NO_KEY
              else if (s == SportSource.FOOTBALL_DATA && fd?.configured != true) SourceState.NO_KEY
              else states[s] ?: if (cached(s)?.first ?: 0L > 0L) SourceState.OK else SourceState.WAITING)
    }

    /** Requêtes API-Sports utilisées aujourd'hui, par sport (« Football 4 / 100 »). */
    fun apiSportsUsage(): String = ApiSports.KINDS.joinToString(" · ") { "${SportPicks.chip(it)} ${budget.used("as:${it.name}")}/100" }
}
