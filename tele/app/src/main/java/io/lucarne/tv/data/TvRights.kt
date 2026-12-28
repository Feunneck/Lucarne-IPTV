package io.lucarne.tv.data

object TvRights {
    const val VERIFIED = "2026-11-07"

    /**
     * Un diffuseur. [names] : formes du nom de chaîne (normalisé par [norm]), dans l'ordre de préférence : la 1re chaîne
     * trouvée est la principale. [cats] : mots d'une catégorie du fournisseur qui suffisent (Liga, Serie A sur DAZN).
     */
    enum class Bc(val label: String, val names: List<Regex>, val cats: List<String> = emptyList()) {
        LIGUE1PLUS("Ligue 1+", listOf(Regex("^ligue ?1\\+$"), Regex("^multiplex ligue ?1\\+$"), Regex("^match (\\d+) ligue ?1\\+$"),
            Regex("^match du .* ligue ?1\\+$"), Regex("ligue ?1\\+"))),
        BEIN("beIN SPORTS", listOf(Regex("^bein sports ?1$"), Regex("^bein sports ?2$"), Regex("^bein sports ?3$"),
            Regex("^bein sports max ?(\\d+)$"), Regex("^bein sports"))),
        CANAL("Canal+", listOf(Regex("^canal\\+ foot$"), Regex("^canal\\+ sport 360$"), Regex("^canal\\+ sport$"), Regex("^canal\\+$"),
            Regex("^canal\\+ premier league$"), Regex("^canal\\+ live ?(\\d+)$"))),
        CANAL_F1("Canal+", listOf(Regex("^canal\\+$"), Regex("^canal\\+ sport 360$"), Regex("^canal\\+ sport$"), Regex("^canal\\+ f1$"))),
        DAZN("DAZN", listOf(Regex("^dazn ?(\\d+)$"), Regex("^dazn ppv ?(\\d+)$"), Regex("^dazn(?! le mag)"))),
        DAZN_LIGA("DAZN / Disney+", listOf(Regex("^dazn ?(\\d+)$"), Regex("liga")), listOf("laliga", "la liga")),
        DAZN_SERIEA("DAZN", listOf(Regex("^dazn ?(\\d+)$"), Regex("serie a")), listOf("serie a")),
        EUROSPORT("Eurosport", listOf(Regex("^eurosport ?1$"), Regex("^eurosport ?2$"), Regex("^eurosport"))),
        FRANCETV("France Télévisions", listOf(Regex("^france 2$"), Regex("^france 3$"), Regex("^france 4$"), Regex("^france tv sport"))),
        TF1("TF1", listOf(Regex("^tf1$"))),
        TF1_TMC("TF1 / TMC", listOf(Regex("^tf1$"), Regex("^tmc$"))),
        PRIME("Prime Video", listOf(Regex("prime video"), Regex("^prime ?(\\d+)$"), Regex("^nba ?(\\d+)$"), Regex("^nba tv$"))),
        LEQUIPE("L'Équipe", listOf(Regex("^l ?equipe$"), Regex("^l ?equipe live ?(\\d+)$"))),
    }

    /** Diffuseurs d'une compétition, dans l'ordre où les proposer, et une note sur la répartition. */
    data class Right(val bcs: List<Bc>, val note: String, val only: Regex? = null)

    /** Clé : nom de compétition tel qu'affiché (voir [EspnCalendar.LEAGUES] et [FootballData.compName]). */
    val TABLE: Map<String, Right> = mapOf(
        // ----- football -----
        "Ligue 1" to Right(listOf(Bc.LIGUE1PLUS), "Ligue 1+ diffuse les 9 matchs de chaque journée (beIN n'a plus de match depuis 2026-27)"),
        "Ligue 2" to Right(listOf(Bc.BEIN), "beIN SPORTS : tous les matchs (l'affiche sur beIN SPORTS 1, les autres sur les canaux MAX)"),
        "Coupe de France" to Right(listOf(Bc.BEIN, Bc.FRANCETV), "beIN SPORTS : tous les matchs dès les 32es ; quelques-uns en clair"),
        "Ligue des champions" to Right(listOf(Bc.CANAL), "Canal+ : tous les matchs (CANAL+, CANAL+ FOOT, CANAL+ SPORT, CANAL+ LIVE)"),
        "Europa League" to Right(listOf(Bc.CANAL), "Canal+ : tous les matchs"),
        "Conference League" to Right(listOf(Bc.CANAL), "Canal+ : tous les matchs"),
        "Premier League" to Right(listOf(Bc.CANAL), "Canal+ (CANAL+, CANAL+ FOOT, CANAL+ SPORT 360)",
            only = Regex("^canal\\+( foot| sport 360| premier league)?$")),
        "Liga" to Right(listOf(Bc.DAZN_LIGA), "DAZN et Disney+ (10 matchs par journée chacun)"),
        "Serie A" to Right(listOf(Bc.DAZN_SERIEA), "DAZN : tous les matchs"),
        "Bundesliga" to Right(listOf(Bc.BEIN), "beIN SPORTS"),
        "Ligue des nations" to Right(listOf(Bc.TF1), "Équipe de France : TF1"),
        "Match amical" to Right(listOf(Bc.TF1), "Équipe de France : TF1"),
        // ----- rugby -----
        "Top 14" to Right(listOf(Bc.CANAL), "Canal+ : tous les matchs"),
        "Champions Cup" to Right(listOf(Bc.BEIN, Bc.FRANCETV), "beIN SPORTS : tous les matchs ; une sélection en clair sur France 2 / France 3"),
        "Challenge Cup" to Right(listOf(Bc.BEIN, Bc.FRANCETV), "beIN SPORTS ; quelques matchs sur France Télévisions"),
        "Six Nations" to Right(listOf(Bc.FRANCETV, Bc.TF1), "France Télévisions (en 2026, 9 matchs cédés à TF1)"),
        "Nations Championship" to Right(listOf(Bc.TF1_TMC), "Groupe TF1 (TF1 ou TMC)"),
        // ----- autres sports -----
        "Formule 1" to Right(listOf(Bc.CANAL_F1), "Canal+ (CANAL+ et CANAL+ SPORT 360)"),
        "MotoGP" to Right(listOf(Bc.CANAL_F1), "Canal+ (courses sur CANAL+, essais sur CANAL+ SPORT 360)"),
        "NBA" to Right(listOf(Bc.BEIN, Bc.PRIME), "beIN SPORTS (jusqu'à 9 matchs par semaine) et Prime Video"),
        "Euroleague" to Right(listOf(Bc.BEIN), "beIN SPORTS"),
        "Betclic Élite" to Right(listOf(Bc.DAZN), "DAZN : tous les matchs"),
        // ----- tennis (par tournoi) -----
        "Rolex Paris Masters" to Right(listOf(Bc.EUROSPORT, Bc.FRANCETV), "Eurosport : tout ; France TV : un match par jour et la finale"),
        "ATP Finals" to Right(listOf(Bc.EUROSPORT), "Eurosport (à confirmer)"),
        "Coupe Davis" to Right(listOf(Bc.BEIN), "beIN SPORTS"),
        "Wimbledon" to Right(listOf(Bc.BEIN), "beIN SPORTS"),
        "Roland-Garros" to Right(listOf(Bc.FRANCETV, Bc.PRIME), "France TV en journée, Prime Video en soirée"),
        "Open d'Australie" to Right(listOf(Bc.EUROSPORT), "Eurosport"),
        "US Open" to Right(listOf(Bc.EUROSPORT), "Eurosport"),
        "Tennis" to Right(listOf(Bc.EUROSPORT, Bc.BEIN), "ATP : Eurosport ; WTA et ATP 250 / 500 : beIN SPORTS ou Eurosport"),
    )

    fun forComp(comp: String?): Right? = comp?.let { TABLE[it] }

    /** Nom de chaîne normalisé : minuscules, sans accents, « + » gardé, séparateurs (· | - :) remplacés par des espaces. */
    fun norm(s: String): String {
        val d = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
        return d.replace(Regex("[^a-z0-9+ ]"), " ").replace(Regex("\\s+"), " ").trim()
    }
}

/**
 * Relie un diffuseur aux chaînes du catalogue (pur, testé dans TvRightsTest). Les chaînes d'un autre pays (« … · BE »)
 * sont écartées ; l'ordre suit [TvRights.Bc.names] puis le numéro (« MATCH 2 » avant « MATCH 10 »).
 */
object ChannelFinder {
    private val FOREIGN = Regex(".* · ([A-Z]{2,3})$")

    /** [title] : nom affiché de la chaîne ; [cats] : noms de ses catégories. Rang (plus petit = mieux) ou null. */
    fun rank(bc: TvRights.Bc, title: String, cats: Collection<String>): Int? = rankNorm(bc, title, TvRights.norm(title), cats.map { TvRights.norm(it) })

    /** Même chose avec le nom [n] et les catégories [cats] déjà normalisés (calcul sur tout le catalogue). */
    fun rankNorm(bc: TvRights.Bc, title: String, n: String, cats: Collection<String>): Int? {
        FOREIGN.matchEntire(title)?.let { if (it.groupValues[1] != "FR") return null }
        for ((i, r) in bc.names.withIndex()) {
            val m = r.find(n) ?: continue
            val num = m.groupValues.getOrNull(1)?.toIntOrNull() ?: 0
            return i * 1000 + num
        }
        if (bc.cats.isNotEmpty() && cats.any { c -> bc.cats.any { it in c } }) return 50_000 + n.length
        return null
    }

    /** Chaînes de [all] (titre, catégories) qui portent ce diffuseur, dans l'ordre de préférence. */
    fun <T> find(bc: TvRights.Bc, all: List<T>, title: (T) -> String, cats: (T) -> Collection<String>): List<T> =
        all.mapNotNull { g -> rank(bc, title(g), cats(g))?.let { it to g } }.sortedBy { it.first }.map { it.second }
}
