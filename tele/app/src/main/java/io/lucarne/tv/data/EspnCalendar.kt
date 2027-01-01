package io.lucarne.tv.data

import kotlinx.coroutines.async
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

object Espn {
    const val BASE = "https://site.api.espn.com/apis/site/v2/sports/"

    /** Compétition suivie : chemin ESPN, nom affiché (clé de [TvRights.TABLE]), discipline ; [franceOnly] : matchs des Bleus seulement. */
    data class League(val path: String, val comp: String, val kind: Sport.Kind, val franceOnly: Boolean = false)

    val LEAGUES = listOf(
        League("soccer/fra.1", "Ligue 1", Sport.Kind.FOOT),
        League("soccer/uefa.champions", "Ligue des champions", Sport.Kind.FOOT),
        League("soccer/uefa.europa", "Europa League", Sport.Kind.FOOT),
        League("soccer/uefa.europa.conf", "Conference League", Sport.Kind.FOOT),
        League("soccer/fra.2", "Ligue 2", Sport.Kind.FOOT),
        League("soccer/fra.coupe_de_france", "Coupe de France", Sport.Kind.FOOT),
        League("soccer/eng.1", "Premier League", Sport.Kind.FOOT),
        League("soccer/esp.1", "Liga", Sport.Kind.FOOT),
        League("soccer/ita.1", "Serie A", Sport.Kind.FOOT),
        League("soccer/ger.1", "Bundesliga", Sport.Kind.FOOT),
        League("soccer/uefa.nations", "Ligue des nations", Sport.Kind.FOOT),
        League("soccer/uefa.euro", "Euro", Sport.Kind.FOOT),
        League("soccer/fifa.world", "Coupe du monde", Sport.Kind.FOOT),
        League("soccer/fifa.worldq.uefa", "Qualifications Coupe du monde", Sport.Kind.FOOT, franceOnly = true),
        League("soccer/fifa.friendly", "Match amical", Sport.Kind.FOOT, franceOnly = true),
        League("rugby/270559", "Top 14", Sport.Kind.RUGBY),
        League("rugby/271937", "Champions Cup", Sport.Kind.RUGBY),
        League("rugby/272073", "Challenge Cup", Sport.Kind.RUGBY),
        League("rugby/180659", "Six Nations", Sport.Kind.RUGBY),
        League("rugby/17567", "Nations Championship", Sport.Kind.RUGBY),
        League("basketball/nba", "NBA", Sport.Kind.BASKET),
        League("racing/f1", "Formule 1", Sport.Kind.MOTOR),
        League("tennis/atp", "Tennis", Sport.Kind.TENNIS),
    )

    private fun JsonElement?.obj() = this as? JsonObject
    private fun JsonElement?.arr() = this as? JsonArray
    private fun JsonObject.s(k: String) = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content

    /** Noms français des pays (matchs des Bleus, tournois internationaux). */
    private val COUNTRIES = mapOf("France" to "France", "Italy" to "Italie", "Germany" to "Allemagne", "Spain" to "Espagne",
        "England" to "Angleterre", "Ireland" to "Irlande", "Scotland" to "Écosse", "Wales" to "Pays de Galles", "Belgium" to "Belgique",
        "Netherlands" to "Pays-Bas", "Portugal" to "Portugal", "Croatia" to "Croatie", "Türkiye" to "Turquie", "Turkey" to "Turquie",
        "South Africa" to "Afrique du Sud", "New Zealand" to "Nouvelle-Zélande", "Australia" to "Australie", "Argentina" to "Argentine",
        "Fiji" to "Fidji", "Japan" to "Japon", "Georgia" to "Géorgie", "Switzerland" to "Suisse", "Denmark" to "Danemark",
        "Norway" to "Norvège", "Sweden" to "Suède", "Austria" to "Autriche", "Poland" to "Pologne", "Brazil" to "Brésil", "Samoa" to "Samoa",
        "Tonga" to "Tonga", "Uruguay" to "Uruguay", "Canada" to "Canada", "United States" to "États-Unis", "USA" to "États-Unis")
    internal fun fr(name: String) = COUNTRIES[name] ?: MORE[name] ?: CLUBS[name] ?: name
    private val MORE = mapOf("Armenia" to "Arménie", "Cyprus" to "Chypre", "Albania" to "Albanie", "Finland" to "Finlande",
        "Czechia" to "Tchéquie", "Czech Republic" to "Tchéquie", "Serbia" to "Serbie", "Greece" to "Grèce", "Slovakia" to "Slovaquie",
        "Faroe Islands" to "Îles Féroé", "North Macedonia" to "Macédoine du Nord", "Israel" to "Israël", "Hungary" to "Hongrie",
        "Norway" to "Norvège", "Sweden" to "Suède", "Bosnia-Herzegovina" to "Bosnie-Herzégovine", "Bosnia and Herzegovina" to "Bosnie-Herzégovine",
        "Latvia" to "Lettonie", "Montenegro" to "Monténégro", "Belarus" to "Biélorussie", "San Marino" to "Saint-Marin", "Austria" to "Autriche",
        "Poland" to "Pologne", "Romania" to "Roumanie", "Bulgaria" to "Bulgarie", "Slovenia" to "Slovénie", "Iceland" to "Islande",
        "Lithuania" to "Lituanie", "Estonia" to "Estonie", "Malta" to "Malte", "Moldova" to "Moldavie", "Azerbaijan" to "Azerbaïdjan",
        "Andorra" to "Andorre", "Northern Ireland" to "Irlande du Nord", "Republic of Ireland" to "Irlande", "Brazil" to "Brésil",
        "Morocco" to "Maroc", "USA" to "États-Unis", "United States" to "États-Unis", "Mexico" to "Mexique", "Colombia" to "Colombie",
        "Senegal" to "Sénégal", "Algeria" to "Algérie", "Tunisia" to "Tunisie", "Egypt" to "Égypte", "Cameroon" to "Cameroun",
        "Ivory Coast" to "Côte d'Ivoire", "South Korea" to "Corée du Sud", "Korea Republic" to "Corée du Sud", "Saudi Arabia" to "Arabie saoudite",
        "Ecuador" to "Équateur", "Chile" to "Chili", "Peru" to "Pérou", "Russia" to "Russie", "Georgia" to "Géorgie", "Ukraine" to "Ukraine",
        "Kosovo" to "Kosovo", "Luxembourg" to "Luxembourg", "Kazakhstan" to "Kazakhstan", "Gibraltar" to "Gibraltar")
    /** Clubs dont ESPN écrit le nom sans accent. */
    private val CLUBS = mapOf("Stade Francais Paris" to "Stade Français", "Stade Francais" to "Stade Français", "Bordeaux Begles" to "Bordeaux-Bègles",
        "Montpellier Herault" to "Montpellier")

    internal fun clubLogo(url: String?, name: String): String? {
        val u = url?.takeIf { it.startsWith("http") } ?: return null
        if ("/countries/" !in u) return u
        val national = name in COUNTRIES.keys || name in COUNTRIES.values || name in MORE.keys || name in MORE.values
        return u.takeIf { national }
    }

    /** Réponse d'un tableau des scores → événements. [league] donne le nom et la discipline. */
    fun parse(json: String, league: League): List<SportEvent> {
        val root = Json.parseToJsonElement(json).jsonObject
        val out = ArrayList<SportEvent>()
        for (e in root["events"].arr().orEmpty()) {
            val o = e.obj() ?: continue
            val id = o.s("id") ?: continue
            val comps = o["competitions"].arr().orEmpty().mapNotNull { it.obj() }
            when (league.kind) {
                Sport.Kind.MOTOR -> {
                    // un Grand Prix : une carte par séance (essais, qualifications, course) avec son heure
                    val gp = gpName(o.s("name") ?: continue)
                    for (c in comps) {
                        val start = FootballData.parseUtc(c.s("date") ?: c.s("startDate")) ?: continue
                        val type = c["type"].obj()?.s("abbreviation") ?: c["type"].obj()?.s("text")
                        val (st, _, _, clock) = status(c["status"].obj() ?: o["status"].obj(), league.kind)
                        out += SportEvent("espn:${c.s("id") ?: (id + type)}", start, "", "", null, null, null, null, league.comp, st,
                            null, null, kind = league.kind, title = "$gp · ${session(type)}", endSec = null, clock = clock)
                    }
                }
                Sport.Kind.TENNIS -> {
                    // un tournoi : une carte tant qu'il se joue
                    val start = FootballData.parseUtc(o.s("date")) ?: continue
                    val end = FootballData.parseUtc(o.s("endDate"))
                    val (st, _, _, _) = status(o["status"].obj(), league.kind)
                    val name = o.s("name") ?: continue
                    out += SportEvent("espn:$id", start, "", "", null, null, null, null, tennisComp(name), st, null, null,
                        kind = league.kind, title = name, endSec = end)
                }
                else -> {
                    val c = comps.firstOrNull() ?: continue
                    val start = FootballData.parseUtc(c.s("date") ?: o.s("date")) ?: continue
                    val teams = c["competitors"].arr().orEmpty().mapNotNull { it.obj() }
                    val home = teams.firstOrNull { it.s("homeAway") == "home" } ?: teams.getOrNull(0) ?: continue
                    val away = teams.firstOrNull { it.s("homeAway") == "away" } ?: teams.getOrNull(1) ?: continue
                    val ht = home["team"].obj() ?: continue; val at = away["team"].obj() ?: continue
                    val hn = fr(ht.s("shortDisplayName") ?: ht.s("displayName") ?: continue)
                    val an = fr(at.s("shortDisplayName") ?: at.s("displayName") ?: continue)
                    if (league.franceOnly && hn != "France" && an != "France") continue
                    val (st, half, live, clock) = status(c["status"].obj() ?: o["status"].obj(), league.kind)
                    val show = live || st == "FINISHED" || st == "PAUSED"
                    out += SportEvent("espn:$id", start, hn, an, ht.s("abbreviation"), at.s("abbreviation"),
                        clubLogo(ht.s("logo"), hn), clubLogo(at.s("logo"), an),
                        league.comp, st, home.s("score")?.toIntOrNull()?.takeIf { show }, away.s("score")?.toIntOrNull()?.takeIf { show },
                        half, kind = league.kind, clock = clock)
                }
            }
        }
        return out
    }

    private data class St(val status: String, val half: Int, val live: Boolean, val clock: String?)

    /** État ESPN (pre / in / post) → état commun (SCHEDULED, IN_PLAY, PAUSED, FINISHED) et détail en français. */
    private fun status(s: JsonObject?, kind: Sport.Kind): St {
        val type = s?.get("type").obj()
        val state = type?.s("state") ?: "pre"
        val name = type?.s("name").orEmpty()
        val period = s?.s("period")?.toIntOrNull() ?: 0
        val clock = s?.s("displayClock")
        return when {
            name.contains("POSTPONED") || name.contains("CANCELED") -> St("POSTPONED", 0, false, null)
            state == "post" -> St("FINISHED", 0, false, null)
            state == "in" && name.contains("HALFTIME") -> St("PAUSED", 0, true, null)
            state == "in" -> St("IN_PLAY", if (kind == Sport.Kind.FOOT || kind == Sport.Kind.RUGBY) period else 0, true, when (kind) {
                Sport.Kind.FOOT -> clock?.takeIf { it.endsWith("'") || it.contains("'") }
                Sport.Kind.BASKET -> if (period in 1..4) "${period}e quart-temps" else if (period > 4) "prolongation" else null
                Sport.Kind.RUGBY -> clock?.takeIf { it.contains("'") }
                else -> null
            })
            else -> St("SCHEDULED", 0, false, null)
        }
    }

    /** « MSC Cruises São Paulo Grand Prix » → « GP de São Paulo ». */
    fun gpName(n: String): String {
        val core = n.substringBefore(" Grand Prix").trim()
        val place = core.split(' ').let { w -> if (w.size > 2) w.takeLast(if (w.takeLast(2).first().first().isUpperCase() && w.size > 3) 2 else 1) else w }.joinToString(" ")
        return "GP de ${PLACES[place] ?: place}"
    }
    private val PLACES = mapOf("Abu Dhabi" to "Abou Dhabi", "Las Vegas" to "Las Vegas", "Mexico City" to "Mexico", "United States" to "États-Unis",
        "Qatar" to "Qatar", "Brazil" to "Brésil", "Japan" to "Japon", "Spain" to "Espagne", "Monaco" to "Monaco", "Belgian" to "Belgique",
        "British" to "Grande-Bretagne", "Hungarian" to "Hongrie", "Dutch" to "Pays-Bas", "Italian" to "Italie", "Australian" to "Australie")
    private fun session(t: String?): String = when (t?.lowercase()) {
        "fp1" -> "Essais libres 1"; "fp2" -> "Essais libres 2"; "fp3" -> "Essais libres 3"
        "qual", "qualifying" -> "Qualifications"; "sq", "sprint qualifying", "sprint shootout" -> "Qualifications sprint"
        "sprint", "sr" -> "Course sprint"; "race" -> "Course"
        else -> t ?: "Séance"
    }
    /** Nom d'un tournoi → clé de [TvRights.TABLE] (« Rolex Paris Masters », « ATP Finals »…), sinon « Tennis ». */
    fun tennisComp(name: String): String = when {
        "paris masters" in name.lowercase() -> "Rolex Paris Masters"
        "finals" in name.lowercase() && "atp" in name.lowercase() -> "ATP Finals"
        "davis" in name.lowercase() -> "Coupe Davis"
        "wimbledon" in name.lowercase() -> "Wimbledon"
        "roland" in name.lowercase() || "french open" in name.lowercase() -> "Roland-Garros"
        "australian open" in name.lowercase() -> "Open d'Australie"
        "us open" in name.lowercase() -> "US Open"
        else -> "Tennis"
    }
}

/**
 * Réseau + cache disque du calendrier ESPN. Rien en arrière-plan : seul l'écran Sport l'appelle, tant qu'il est affiché.
 *  - [known] : ce qui est sur le disque, tout de suite (même ancien) ;
 *  - [refresh] : aujourd'hui, demain et après-demain, toutes compétitions, 4 requêtes à la fois, au plus toutes les heures ;
 *  - [refreshLive] : seulement les compétitions qui ont un match en cours ou imminent, pour aujourd'hui (scores).
 * Tout le travail (réseau, lecture du JSON) se fait hors du fil de l'interface.
 */
class EspnCalendar(private val dir: java.io.File) {
    private val WANTED = SportPicks.FOOT + SportPicks.NATIONS + setOf("Match amical", "Qualifications Coupe du monde", "Top 14", "Six Nations", "Nations Championship", "NBA", "Formule 1")
    private val http by lazy {
        Http.shared.newBuilder().connectTimeout(6, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(8, java.util.concurrent.TimeUnit.SECONDS).build()
    }
    private val file get() = java.io.File(dir, "sport-espn6.json")
    @Volatile private var mem: Pair<Long, List<SportEvent>>? = null
    @Volatile var problem: String? = null
        private set

    fun known(): List<SportEvent> {
        mem?.let { return it.second }
        val d = runCatching { FootballData.decode(file.readText()) }.getOrNull() ?: return emptyList()
        mem = d
        return d.second
    }
    fun knownAt(): Long { known(); return mem?.first ?: 0L }

    private fun day(offset: Int): String {
        val c = java.util.Calendar.getInstance().apply { add(java.util.Calendar.DAY_OF_YEAR, offset) }
        return java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US).format(c.time)
    }

    /** Tout le calendrier (3 jours) si le dernier a plus de [maxAgeMs] ; sinon ce qui est connu. */
    suspend fun refresh(maxAgeMs: Long = 60 * 60_000L): List<SportEvent> {
        val cur = known()
        if (mem != null && System.currentTimeMillis() - mem!!.first < maxAgeMs && cur.isNotEmpty()) return cur
        // : seulement les compétitions affichées ; le football sur 15 jours (trêves internationales)
        val jobs = Espn.LEAGUES.filter { it.comp in WANTED }.flatMap { l -> (0..(when { l.kind == Sport.Kind.FOOT -> 14; l.comp == "Top 14" -> 20; else -> 2 })).map { d -> l to day(d) } }
        val got = fetchAll(jobs) ?: return cur
        // un échec partiel (une compétition muette) ne doit pas effacer ce qu'on savait : on garde ses anciens matchs
        val okLeagues = got.second
        val merged = got.first + cur.filter { it.comp !in okLeagues && it.startSec > System.currentTimeMillis() / 1000 - 6 * 3600 }
        save(merged.distinctBy { it.id })
        return mem!!.second
    }

    /** Scores du jour pour les compétitions qui ont un match en cours ou qui commence dans l'heure. */
    suspend fun refreshLive(): List<SportEvent> {
        val cur = known()
        val nowS = System.currentTimeMillis() / 1000
        val hot = cur.filter { it.live || (!it.finished && it.startSec in (nowS - 4 * 3600)..(nowS + 3600)) }
        if (hot.isEmpty()) return cur
        val leagues = Espn.LEAGUES.filter { l -> hot.any { e -> e.comp == l.comp || (e.kind == l.kind && (l.kind == Sport.Kind.TENNIS || l.kind == Sport.Kind.MOTOR)) } }
        val got = fetchAll(leagues.map { it to day(0) }) ?: return cur
        val byId = got.first.associateBy { it.id }
        val merged = cur.map { byId[it.id] ?: it } + got.first.filter { g -> cur.none { it.id == g.id } }
        save(merged, keepTime = true)
        return mem!!.second
    }

    private fun save(list: List<SportEvent>, keepTime: Boolean = false) {
        val at = if (keepTime) mem?.first ?: System.currentTimeMillis() else System.currentTimeMillis()
        mem = at to list.sortedBy { it.startSec }
        runCatching { val tmp = java.io.File(file.path + ".tmp"); tmp.writeText(FootballData.encode(at, mem!!.second)); tmp.remplacer(file) }
    }

    /** Requêtes en parallèle (4 à la fois) ; null si rien n'a répondu. Renvoie aussi les compétitions qui ont répondu. */
    private suspend fun fetchAll(jobs: List<Pair<Espn.League, String>>): Pair<List<SportEvent>, Set<String>>? =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val sem = kotlinx.coroutines.sync.Semaphore(4)
            val res = kotlinx.coroutines.coroutineScope {
                jobs.map { (l, d) -> async {
                    sem.acquire()
                    try {
                        runCatching {
                            http.newCall(okhttp3.Request.Builder().url("${Espn.BASE}${l.path}/scoreboard?dates=$d").build()).execute().use { r ->
                                if (r.code != 200) null else l to Espn.parse(r.body?.string().orEmpty(), l)
                            }
                        }.getOrNull()
                    } finally { sem.release() }
                } }.map { it.await() }
            }
            val ok = res.filterNotNull()
            if (ok.isEmpty()) { problem = "Calendrier injoignable pour le moment"; return@withContext null }
            problem = null
            ok.flatMap { it.second } to ok.map { it.first.comp }.toSet()
        }
}
