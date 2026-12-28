package io.lucarne.tv.data

/**
 * Écran Sport : chaînes de sport et classement de leurs émissions par discipline, à partir du titre et du
 * résumé du guide. Pur (sans Android) : testé dans SportTest.
 */
object Sport {
    /** Même normalisation pour les textes et les mots-clés (« L'Équipe » → « l equipe », « Canal+ » → « canal »). */
    private val SPACES = Regex("\\s+")
    private fun n(s: String) = Search.norm(s).replace(SPACES, " ").trim()

    enum class Kind(val label: String) { FOOT("Football"), RUGBY("Rugby"), TENNIS("Tennis"), MOTOR("F1 / Moteurs"), BASKET("Basket"), OTHER("Autres") }

    /** Chaînes de sport connues (nom normalisé, sans accents, minuscules). */
    private val CHANNELS = listOf(
        "canal+ sport", "canal+ foot", "canal+ premier league", "canal+ live", "bein", "rmc sport", "eurosport", "l'equipe", "lequipe",
        "dazn", "ligue 1+", "ligue1+", "infosport", "sport en france", "automoto", "golf+", "trace sport", "equidia", "multisports",
        "foot+", "sky sport", "tnt sports", "nba", "mlb", "nfl", "motorsport", "red bull tv", "teleclub", "sportdigital", "polsat sport",
    ).map(::n)
    /** Catégorie du fournisseur consacrée au sport. */
    fun isSportCategory(name: String): Boolean = n(name).let { n -> "sport" in n || "foot" in n || "dazn" in n || "ligue 1" in n || "bein" in n }
    fun isSportChannel(name: String): Boolean = n(name).let { n -> CHANNELS.any { it in n } }

    // Mots-clés par discipline (normalisés). L'ordre compte : moteurs et basket avant foot (« Grand Prix de… », « NBA… »).
    private val KEYS: List<Pair<Kind, List<String>>> = listOf(
        // d'autres sports d'abord : « Padel : Coupe du monde », « Handball. Coupe du monde… » ne sont pas du foot
        Kind.OTHER to listOf("padel", "golf", "handball", "hand ball", "volley", "cyclisme", "tour de france", "natation", "athletisme",
            "ski ", "biathlon", "boxe", "ufc", "mma", "judo", "equitation", "hippisme", "pmu", "quinte", "flechettes", "darts", "snooker",
            "billard", "badminton", "tennis de table", "ping-pong", "hockey", "nfl", "football americain", "baseball", "mlb", "cricket",
            "surf", "voile", "aviron", "escrime", "lutte", "catch", "wwe", "esport", "e-sport"),
        Kind.MOTOR to listOf("formule 1", "f1 ", "grand prix", "moto gp", "motogp", "moto2", "moto3", "rallye", "wrc", "nascar", "indycar",
            "24 heures du mans", "superbike", "endurance", "qualifications f1", "essais libres", "formule e", "dakar"),
        Kind.BASKET to listOf("nba", "basket", "euroleague", "euroligue", "betclic elite", "wnba", "eurocup"),
        Kind.TENNIS to listOf("tennis", "atp", "wta", "roland-garros", "roland garros", "wimbledon", "us open", "open d'australie",
            "masters 1000", "coupe davis", "billie jean king", "rolex paris masters"),
        Kind.RUGBY to listOf("rugby", "top 14", "pro d2", "six nations", "6 nations", "champions cup", "challenge cup", "super rugby", "xv de france"),
        Kind.FOOT to listOf("ligue 1", "ligue 2", "champions league", "ligue des champions", "europa league", "conference league", "premier league",
            "liga", "serie a", "bundesliga", "coupe de france", "football", "foot", "uefa", "fifa", "coupe du monde", "euro 20", "mls", "eredivisie",
            "primeira liga", "saudi pro league", "match", "multiplex", "psg", "olympique", "real madrid", "barcelone", "liverpool", "arsenal",
            "manchester", "chelsea", "juventus", "inter milan", "ac milan", "bayern", "dortmund", "marseille", "lyon", "monaco", "lille", "rennes"),
    ).map { (k, w) -> k to w.map { " " + n(it) + (if (it.endsWith(" ")) " " else "") } }

    /** Discipline d'une émission (titre + résumé), Autres sinon. « match » seul compte pour le foot sauf autre indice. */
    fun kind(title: String, description: String = ""): Kind {
        val t = " " + n("$title $description") + " "
        for ((k, words) in KEYS) if (words.any { w -> w in t }) return k
        return Kind.OTHER
    }

    /** Compétition repérée dans le titre (pour la carte), ou null. */
    fun competition(title: String, description: String = ""): String? {
        val t = " " + n("$title $description") + " "
        return COMPETITIONS.firstOrNull { (k, _) -> " ${n(k)}" in t }?.second
    }
    private val COMPETITIONS = listOf(
        "ligue des champions" to "Ligue des champions", "champions league" to "Ligue des champions", "europa league" to "Europa League",
        "conference league" to "Conference League", "ligue 1" to "Ligue 1", "ligue 2" to "Ligue 2", "premier league" to "Premier League",
        "liga" to "Liga", "serie a" to "Serie A", "bundesliga" to "Bundesliga", "coupe de france" to "Coupe de France",
        "top 14" to "Top 14", "pro d2" to "Pro D2", "six nations" to "Six Nations", "champions cup" to "Champions Cup",
        "nba" to "NBA", "euroleague" to "Euroleague", "betclic elite" to "Betclic Élite", "formule 1" to "Formule 1", "motogp" to "MotoGP",
        "moto gp" to "MotoGP", "grand prix" to "Grand Prix", "atp" to "ATP", "wta" to "WTA", "roland" to "Roland-Garros", "wimbledon" to "Wimbledon",
        "rolex paris masters" to "Rolex Paris Masters", "masters 1000" to "Masters 1000",
    )

    private val VERSUS = Regex("""^(.*?\S)\s+(?:-|–|—|vs\.?|contre|/)\s+(\S.*?)$""", RegexOption.IGNORE_CASE)
    /** « PSG - Marseille » / « Lakers vs Celtics » → « PSG – Marseille » ; null si le titre n'est pas une affiche de match. */
    fun matchup(title: String): Pair<String, String>? {
        // on retire un préfixe de compétition « Ligue 1 : … » / « Football. … »
        val core = title.substringAfter(" : ").substringAfter(". ").trim()
        val m = VERSUS.matchEntire(core) ?: return null
        val a = m.groupValues[1].trim(); val b = m.groupValues[2].trim()
        if (a.length !in 2..32 || b.length !in 2..32) return null
        if (a.count { it == ' ' } > 4 || b.count { it == ' ' } > 4) return null   // une phrase, pas deux équipes
        return a to b
    }
}

/**
 * Rapprochement d'un match du calendrier et d'une émission du guide : mêmes équipes (noms tolérants :
 * « PSG » = « Paris Saint-Germain », « OM » = « Marseille »…) et début à moins de 45 min d'écart. Pur, testé (SportTeamsTest).
 */
object SportTeams {
    private val SPACES = Regex("[^a-z0-9]+")
    private val STOP = setOf("fc", "sc", "ac", "as", "afc", "cf", "ogc", "rc", "sco", "stade", "olympique", "club", "de", "du", "la", "le",
        "les", "football", "fk", "sk", "ssc", "us", "cd", "ud", "sd", "rcd", "vfb", "vfl", "tsg", "bv", "bsc", "sv", "calcio", "1", "1901",
        "29", "04", "05", "hsc", "esp", "fco", "aj", "ca", "sl", "real", "racing")
    /** Abréviations et noms français → nom courant (après normalisation). */
    private val ALIASES = mapOf(
        "psg" to "paris saint germain", "paris sg" to "paris saint germain", "paris saint germain" to "paris saint germain",
        "om" to "marseille", "ol" to "lyon", "olympique lyonnais" to "lyon", "lyonnais" to "lyon", "losc" to "lille",
        "stade rennais" to "rennes", "rennais" to "rennes", "stade brestois" to "brest", "brestois" to "brest",
        "girondins" to "bordeaux", "asse" to "saint etienne", "man utd" to "manchester united", "man united" to "manchester united",
        "man city" to "manchester city", "inter" to "internazionale", "inter milan" to "internazionale", "inter milano" to "internazionale",
        "bayern munich" to "bayern", "bayern munchen" to "bayern", "fc bayern munchen" to "bayern", "barca" to "barcelona", "barcelone" to "barcelona",
        "atletico madrid" to "atletico", "atletico de madrid" to "atletico", "atleti" to "atletico", "juve" to "juventus", "spurs" to "tottenham",
        "naples" to "napoli", "ac milan" to "milan", "milan ac" to "milan", "as rome" to "roma", "rome" to "roma", "seville" to "sevilla",
        "dortmund" to "borussia dortmund", "bvb" to "borussia dortmund", "leverkusen" to "bayer leverkusen", "monchengladbach" to "gladbach",
        "borussia monchengladbach" to "gladbach", "lisbonne" to "lisbon", "benfica lisbonne" to "benfica", "porto" to "porto",
        "psv eindhoven" to "psv", "ajax amsterdam" to "ajax", "celtic glasgow" to "celtic", "rangers glasgow" to "rangers",
        "wolves" to "wolverhampton", "newcastle united" to "newcastle", "west ham united" to "west ham",
        // rugby
        "stade toulousain" to "toulouse", "toulousain" to "toulouse", "clermont auvergne" to "clermont", "asm clermont" to "clermont",
        "asm clermont auvergne" to "clermont", "asm" to "clermont", "section paloise" to "pau", "aviron bayonnais" to "bayonne",
        "stade rochelais" to "la rochelle", "rochelais" to "la rochelle", "union bordeaux begles" to "bordeaux begles", "ubb" to "bordeaux begles",
        "castres olympique" to "castres", "usa perpignan" to "perpignan", "rc toulon" to "toulon", "rct" to "toulon",
        "montpellier herault" to "montpellier", "mhr" to "montpellier", "lou" to "lyon", "lyon ou" to "lyon", "racing 92" to "racing92",
        "stade francais paris" to "stade francais", "paris sg" to "paris saint germain", "paris saint-germain" to "paris saint germain",
        "fiji" to "fidji", "nouvelle zelande" to "new zealand", "all blacks" to "new zealand", "afrique du sud" to "south africa",
        // noms français des clubs étrangers (guide XML TV) ↔ noms d'ESPN
        "breme" to "bremen", "werder breme" to "bremen", "werder bremen" to "bremen", "werder" to "bremen",
        "mayence" to "mainz", "mainz 05" to "mainz", "fsv mainz" to "mainz", "cologne" to "koln", "fc cologne" to "koln", "1 fc koln" to "koln",
        "fribourg" to "freiburg", "sc fribourg" to "freiburg", "hambourg" to "hamburg", "hamburger sv" to "hamburg", "hsv" to "hamburg",
        "francfort" to "frankfurt", "eintracht francfort" to "frankfurt", "eintracht frankfurt" to "frankfurt",
        "augsbourg" to "augsburg", "hanovre" to "hannover", "nuremberg" to "nurnberg", "brunswick" to "braunschweig",
        "bayer leverkusen" to "leverkusen", "borussia monchengladbach" to "gladbach", "m gladbach" to "gladbach", "monchengladbach" to "gladbach",
        "rb leipzig" to "leipzig", "vfb stuttgart" to "stuttgart", "union berlin" to "union berlin", "hoffenheim" to "hoffenheim",
        "tsg hoffenheim" to "hoffenheim", "schalke 04" to "schalke", "st pauli" to "st pauli", "heidenheim" to "heidenheim",
        "bayern" to "bayern", "fc bayern" to "bayern", "bayern munchen" to "bayern",
        "lazio rome" to "lazio", "ss lazio" to "lazio", "as roma" to "roma", "turin" to "torino", "torino fc" to "torino", "juventus turin" to "juventus",
        "genes" to "genoa", "florence" to "fiorentina", "atalanta bergame" to "atalanta", "bergame" to "atalanta", "parme" to "parma",
        "bologne" to "bologna", "udinese calcio" to "udinese", "hellas verone" to "verona", "verone" to "verona", "sassuolo" to "sassuolo",
        "come" to "como", "cagliari" to "cagliari", "lecce" to "lecce", "pise" to "pisa", "cremonese" to "cremonese", "naples" to "napoli", "ssc naples" to "napoli",
        "valence" to "valencia", "fc valence" to "valencia", "seville fc" to "sevilla", "fc seville" to "sevilla", "betis seville" to "betis", "real betis" to "betis",
        "fc barcelone" to "barcelona", "deportivo la corogne" to "deportivo", "la corogne" to "deportivo", "majorque" to "mallorca", "real majorque" to "mallorca",
        "gerone" to "girona", "athletic bilbao" to "athletic", "athletic club" to "athletic", "bilbao" to "athletic", "celta vigo" to "celta", "celta de vigo" to "celta",
        "deportivo alaves" to "alaves", "racing santander" to "racing santander", "racing" to "racing santander", "real sociedad" to "sociedad",
        "rayo vallecano" to "rayo", "real oviedo" to "oviedo", "real saragosse" to "zaragoza", "saragosse" to "zaragoza", "real madrid" to "real madrid",
        "levante ud" to "levante", "elche cf" to "elche", "getafe cf" to "getafe", "villarreal cf" to "villarreal", "espanyol barcelone" to "espanyol", "rcd espanyol" to "espanyol",
        "tottenham hotspur" to "tottenham", "nottingham forest" to "nottingham", "nottm forest" to "nottingham", "brighton hove albion" to "brighton",
        "crystal palace" to "crystal palace", "leeds united" to "leeds", "aston villa" to "aston villa", "sunderland afc" to "sunderland",
    )
    private fun n(s: String) = Search.norm(s).lowercase().replace(SPACES, " ").trim()

    private val memo = java.util.concurrent.ConcurrentHashMap<String, Set<String>>()
    fun tokens(name: String): Set<String> = memo[name] ?: computeTokens(name).also { if (memo.size < 20_000) memo[name] = it }
    private fun computeTokens(name: String): Set<String> {
        var t = n(name)
        ALIASES[t]?.let { t = it }
        // alias contenu dans un nom plus long (« Olympique Lyonnais » → « lyon »)
        for ((k, v) in ALIASES) if (k.length >= 5 && " $t ".contains(" $k ")) { t = " $t ".replace(" $k ", " $v ").trim() }
        return t.split(' ').filter { it.length > 1 && it !in STOP }.toSet()   // initiales seules ignorées (« S Bratislava »)
    }

    /** Mots proches (≥ 6 lettres, même initiale, une lettre de plus, de moins ou de différence). */
    private fun near(x: String, y: String): Boolean {
        if (x == y) return true
        if (x.length < 6 || y.length < 6 || x[0] != y[0] || kotlin.math.abs(x.length - y.length) > 1) return false
        var i = 0; while (i < x.length && i < y.length && x[i] == y[i]) i++
        return when {
            x.length == y.length -> x.substring(i + 1) == y.substring(i + 1)
            x.length > y.length -> x.substring(i + 1) == y.substring(i)
            else -> y.substring(i + 1) == x.substring(i)
        }
    }
    private fun fuzzyContains(big: Set<String>, small: Set<String>) = small.all { w -> w in big || big.any { near(it, w) } }

    fun same(a: String, b: String): Boolean {
        val ta = tokens(a); val tb = tokens(b)
        if (ta.isEmpty() || tb.isEmpty()) return false
        if (ta == tb || ta.containsAll(tb) || tb.containsAll(ta)) return true
        if (fuzzyContains(ta, tb) || fuzzyContains(tb, ta)) return true   // « Shaktar » / « Shakhtar Donetsk » : une lettre d'écart
        val common = ta intersect tb
        return common.any { it.length >= 5 } && common.size * 2 > minOf(ta.size, tb.size)
    }

    /** Les deux équipes d'une affiche du guide sont-elles celles du match (dans un sens ou dans l'autre) ? */
    fun sameMatch(home: String, away: String, epg: Pair<String, String>): Boolean =
        (same(home, epg.first) && same(away, epg.second)) || (same(home, epg.second) && same(away, epg.first))
}

/** Guide des chaînes sport sur le disque : { "id": {"at": ms, "e": [[titre, résumé court, début, fin, replay], …]} }. */
object SportCache {
    fun encode(map: Map<Int, Pair<Long, List<EpgEntry>>>): String = kotlinx.serialization.json.buildJsonObject {
        map.forEach { (id, v) ->
            put(id.toString(), kotlinx.serialization.json.buildJsonObject {
                put("at", kotlinx.serialization.json.JsonPrimitive(v.first))
                put("e", kotlinx.serialization.json.JsonArray(v.second.map { e ->
                    kotlinx.serialization.json.JsonArray(listOf(kotlinx.serialization.json.JsonPrimitive(e.title),
                        kotlinx.serialization.json.JsonPrimitive(e.description.take(160)), kotlinx.serialization.json.JsonPrimitive(e.start),
                        kotlinx.serialization.json.JsonPrimitive(e.stop), kotlinx.serialization.json.JsonPrimitive(e.hasArchive)))
                }))
            })
        }
    }.toString()

    fun decode(text: String): Map<Int, Pair<Long, List<EpgEntry>>> {
        val o = kotlinx.serialization.json.Json.parseToJsonElement(text) as kotlinx.serialization.json.JsonObject
        return o.mapNotNull { (k, v) ->
            val id = k.toIntOrNull() ?: return@mapNotNull null
            val obj = v as? kotlinx.serialization.json.JsonObject ?: return@mapNotNull null
            val at = (obj["at"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toLongOrNull() ?: 0L
            val list = (obj["e"] as? kotlinx.serialization.json.JsonArray).orEmpty().mapNotNull { a ->
                val r = a as? kotlinx.serialization.json.JsonArray ?: return@mapNotNull null
                fun str(i: Int) = (r.getOrNull(i) as? kotlinx.serialization.json.JsonPrimitive)?.content
                EpgEntry(str(0) ?: return@mapNotNull null, str(1).orEmpty(), str(2)?.toLongOrNull() ?: return@mapNotNull null,
                    str(3)?.toLongOrNull() ?: return@mapNotNull null, str(4) == "true")
            }
            id to (at to list)
        }.toMap()
    }
}
