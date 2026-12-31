package io.lucarne.tv.data

/**
 * Découpage du Direct français en sections courtes, au-dessus des catégories du fournisseur (qui ne changent pas).
 *  - « FR TV » (3 qualités fusionnées) : le fournisseur y glisse des en-têtes « ■ FR JEUNESSE ■ » : la section d'une chaîne
 *    est le dernier en-tête vu avant elle (état par catégorie brute : chaque qualité répète les en-têtes) ;
 *  - le sport français (5 catégories) : une seule entrée « Sport », rangée par diffuseur ;
 *  - tout le reste (étranger, Pluto, Rakuten, Belgique, Suisse…) reste en catégories.
 * Sans en-têtes exploitables, rien n'est découpé : le Direct garde ses catégories d'origine.
 */
object LiveSections {
    const val SPORT = "s_sport"
    const val GENERAL = "s_fr_general"
    const val CINEMA = "s_fr_cinema"
    fun isSection(id: String) = id.startsWith("s_")
    private val FRENCH = Regex("^(fr|france|french|francais|francaises?)\\b|\\b(france|francaises?|francais|french|tnt)\\b")
    fun isFrench(cat: String) = FRENCH.containsMatchIn(Search.norm(cat))
    /** 0 : France ; 1 : sport ; 2 : reste du monde. */
    fun kind(name: String): Int {
        val n = Search.norm(name)
        val sport = listOf("sport", "dazn", "bein", "nba", "mls", "league", "liga", "serie a", "dstv", "infinity", "paramount", "stc", "ligue 1")
        return when {
            n.startsWith("fr ") || n.startsWith("fr-") || "(france)" in n || n.startsWith("canalsat") || n.startsWith("pluto") || n.startsWith("rakuten") -> if (sport.any { it in n }) 1 else 0
            sport.any { it in n } -> 1
            else -> 2
        }
    }

    class Section(val id: String, val title: String, val groups: List<LiveGroup>)
    class Result(
        val sections: List<Section>,
        /** Catégories fusionnées (id [Repository.Catalog.liveCat]) remplacées par les sections : à retirer de la colonne. */
        val absorbed: Set<String>,
    ) {
        private val byId = sections.associateBy { it.id }
        fun groups(id: String): List<LiveGroup>? = byId[id]?.groups
        fun title(id: String): String? = byId[id]?.title
        companion object { val EMPTY = Result(emptyList(), emptySet()) }
    }

    private val ALIAS = listOf(
        "regionales" to ("s_fr_regions" to "Régions"),
        "outre mer" to ("s_fr_outremer" to "Outre-mer"),
        "canal" to (CINEMA to "Cinéma & Canal+"),
        "box office" to (CINEMA to "Cinéma & Canal+"),
        "cinema" to (CINEMA to "Cinéma & Canal+"),
        "divertissement" to ("s_fr_divertissement" to "Divertissement"),
        "decouverte" to ("s_fr_decouverte" to "Découverte"),
        "musique" to ("s_fr_musique" to "Musique"),
        "jeunesse" to ("s_fr_jeunesse" to "Jeunesse"),
    )
    private val ORDER = listOf(GENERAL, "s_fr_regions", "s_fr_outremer", "s_fr_divertissement", "s_fr_decouverte", "s_fr_musique", "s_fr_jeunesse", CINEMA)

    /** Ordre du sport : premier motif gagnant (le plus précis d'abord) ; les flux « live uniquement » en dernier. */
    private val SPORT_BUCKETS = listOf(
        "ligue 1", "canal", "bein", "eurosport", "rmc", "dazn", "f1", "moto", "nba", "basket", "lnb", "prime",
        "equipe", "france tv", "tf1", "liga", "serie a",
    )
    private val EVENT = Regex("live uniquement|direct uniquement|live only|live match only|match only|event|evenement|canal live|^canal\\+? live \\d|fanseat|ppv")

    /** [normName] : titre nettoyé ; [rawNames] : noms bruts des variantes (« (LIVE UNIQUEMENT) » est retiré du titre nettoyé). */
    internal fun sportRank(normName: String, rawNames: List<String> = emptyList()): Int {
        if (EVENT.containsMatchIn(normName) || rawNames.any { EVENT.containsMatchIn(Search.norm(it)) }) return SPORT_BUCKETS.size + 1
        val i = SPORT_BUCKETS.indexOfFirst { it in normName }
        return if (i >= 0) i else SPORT_BUCKETS.size
    }

    private fun headerSlug(header: String): Pair<String, String> {
        val n = Search.norm(header).removePrefix("fr ").trim()
        ALIAS.firstOrNull { (k, _) -> k in n }?.let { return it.second }
        val slug = n.replace(' ', '_').filter { it in 'a'..'z' || it in '0'..'9' || it == '_' }.take(24).ifEmpty { "autres" }
        return "s_fr_$slug" to n.replaceFirstChar { it.uppercase() }
    }

    private fun isFrTv(catName: String): Boolean = Grouping.categoryKey(catName).let { it.startsWith("fr tv") }
    private fun isSportFr(catName: String): Boolean = Search.norm(catName).let { n ->
        (n.startsWith("fr ") || n.startsWith("ligue 1") || "france" in n.split(' ')) &&
            listOf("sport", "ligue 1", "canal live", "canal+ live", "laliga", "dazn").any { it in n }
    }

    /**
     * [live] : toutes les chaînes ; [cats] : catégories brutes ; [groups] : cartes (chaînes regroupées par nom) ;
     * [merged] : id brut → id fusionné (qualités réunies).
     */
    fun build(live: List<LiveChannel>, cats: List<Category>, groups: List<LiveGroup>, merged: (String) -> String): Result {
        val frTv = cats.filter { isFrTv(it.name) }.map { it.id }.toSet()
        val sportCats = cats.filter { !isFrTv(it.name) && isSportFr(it.name) }.map { it.id }.toSet()
        if (frTv.isEmpty()) return Result.EMPTY

        // section par chaîne : dernier en-tête vu, dans l'ordre du fournisseur, séparément pour chaque catégorie brute
        val secOf = HashMap<Int, Pair<String, String>>()
        val headers = HashSet<String>()
        val cinemaCats = cats.filter { Search.norm(it.name).startsWith("fr tv cinema") }.map { it.id }.toSet()
        val byCat = live.filter { it.categoryId in frTv && it.categoryId !in cinemaCats }.groupBy { it.categoryId }
        for ((_, list) in byCat) {
            var cur = GENERAL to "Généralistes & Info"
            for (c in list.sortedBy { it.num }) {
                if (Grouping.isSeparator(c.name)) { cur = headerSlug(c.name.filterNot { Grouping.isSeparator(it.toString()) }); headers += cur.first; continue }
                secOf[c.id] = cur
            }
        }
        val sizes = secOf.values.groupingBy { it.first }.eachCount()
        val total = sizes.values.sum()
        if (headers.size < 3 || total == 0 || sizes.values.max() * 100 > total * 60) return Result.EMPTY

        val titles = HashMap<String, String>().apply { secOf.values.forEach { put(it.first, it.second) }; put(CINEMA, "Cinéma & Canal+") }
        val sportGroups = ArrayList<Pair<Int, LiveGroup>>()
        val bySec = LinkedHashMap<String, MutableList<LiveGroup>>()
        for (g in groups) {
            if (g.variants.any { Grouping.isSeparator(it.name) }) continue
            val inSport = g.variants.any { it.categoryId in sportCats }
            val sec = g.variants.firstNotNullOfOrNull { v -> secOf[v.id]?.first ?: if (v.categoryId in cinemaCats) CINEMA else null }
            when {
                inSport && (sec == null || g.primary.categoryId in sportCats) -> sportGroups += sportRank(Search.norm(g.title), g.variants.map { it.name }) to g
                sec != null -> bySec.getOrPut(sec) { ArrayList() } += g
            }
        }
        val out = ArrayList<Section>()
        val known = ORDER.filter { it in bySec }
        for (id in known + (bySec.keys - known.toSet()).sorted()) out += Section(id, titles[id] ?: id, bySec.getValue(id))
        if (sportGroups.isNotEmpty()) out.add(minOf(1, out.size), Section(SPORT, "Sport", sportGroups.sortedBy { it.first }.map { it.second }))
        val absorbed = (frTv + cinemaCats + sportCats).map(merged).toSet()
        return Result(out, absorbed)
    }
}
