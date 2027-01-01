package io.lucarne.tv.data

import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class Repository(val prefs: Prefs, private val cacheRoot: java.io.File? = null) {
    /** TMDB (logos, fonds, distribution, tendances, acteurs, sagas) ; posé par l'appli, absent dans les tests. */
    var tmdb: TmdbClient? = null

    // classe simple : égalité par identité ; une data class comparait deux catalogues élément par élément
    // à chaque mise à jour (collectAsState, remember(catalog)), sur le fil principal
    class Catalog(
        val liveCategories: List<Category> = emptyList(),
        val live: List<LiveChannel> = emptyList(),
        val vodCategories: List<Category> = emptyList(),
        val vod: List<VodItem> = emptyList(),
        val seriesCategories: List<Category> = emptyList(),
        val series: List<SeriesItem> = emptyList(),
        val userInfo: UserInfo? = null,
        /** Regroupements relus du disque (voir [GroupCache]) : évite de tout recalculer à chaque ouverture. */
        val pre: Precomputed? = null,
        /** Relu depuis le binaire ([ItemCache]) : inutile de le réenregistrer. */
        val fromItems: Boolean = false,
        /** Le catalogue entier, quand celui-ci n'en est qu'une vue (catégories masquées, adultes). */
        private val base: Catalog? = null,
        /** « live:ID », « vod:ID », « series:ID ». */
        private val masked: Set<String> = emptySet(),
        private val adult: Boolean = true,
        /** Profil enfant : seulement les catégories jeunesse. */
        private val enfant: Boolean = false,
        /** Profil enfant : le catalogue entier, pour y revenir. */
        private val entier: Catalog? = null,
    ) {
        /** Une vue réduite : rien de ce qu'elle calcule ne doit être gardé pour les autres profils. */
        val partiel get() = entier != null
        /**
         * Le même catalogue sans ce qui est masqué, comme sur l'iPhone : accueil, nouveautés, recherche et « tout » n'en tiennent plus
         * compte. Les reprises et les favoris, eux, gardent leurs titres.
         */
        fun view(masked: Set<String>, adult: Boolean, enfant: Boolean = false): Catalog = (base ?: entier ?: this).let { b ->
            // Un catalogue à part : un numéro (lien, widget, télécommande, favori) n'y mène à rien d'autre non plus.
            if (enfant) {
                val (lc, vc, sc) = listOf(b.liveCategories, b.vodCategories, b.seriesCategories).map { l -> l.filter { c -> Grouping.isJeunesse(c.name) && !Grouping.isAdult(c.name) } }
                val (l, v, s) = listOf(lc, vc, sc).map { x -> x.mapTo(HashSet<String>()) { it.id } }
                return@let Catalog(lc, b.live.filter { it.categoryId in l }, vc, b.vod.filter { it.categoryId in v }, sc, b.series.filter { it.categoryId in s }, b.userInfo, null, true, null, masked, false, true, b)
            }
            Catalog(b.liveCategories, b.live, b.vodCategories, b.vod, b.seriesCategories, b.series, b.userInfo, b.pre, b.fromItems, b, masked, adult, enfant) }
        private fun offered(name: String) = (adult || !Grouping.isAdult(name)) && (!enfant || Grouping.isJeunesse(name))
        private fun <G> visible(l: List<G>, kind: String, cats: List<Category>, of: (G) -> Set<String>): List<G> {
            val out = cats.filter { "$kind:${it.id}" in masked || !offered(it.name) }.map { it.id }.toSet()
            return if (out.isEmpty()) l else l.filter { g -> of(g).any { it !in out } }
        }

        /** Groupes reconstruits à partir des identifiants enregistrés (null si une variante a disparu : on recalcule). */
        private fun <T, G> fromPre(pre: List<Precomputed.Pre>?, byId: Map<Int, T>, make: (Precomputed.Pre, List<T>) -> G): List<G>? {
            if (pre == null) return null
            val out = ArrayList<G>(pre.size)
            for (p in pre) {
                val items = ArrayList<T>(p.ids.size)
                for (id in p.ids) items.add(byId[id] ?: return null)
                out.add(make(p, items))
            }
            return out
        }
        val liveById: Map<Int, LiveChannel> by lazy { base?.liveById ?: live.associateBy { it.id } }
        val vodById: Map<Int, VodItem> by lazy { base?.vodById ?: vod.associateBy { it.id } }
        val seriesById: Map<Int, SeriesItem> by lazy { base?.seriesById ?: series.associateBy { it.id } }
        val liveCategoryName by lazy { liveCategories.associate { it.id to it.name } }

        /**
         * Catégories du direct qui ne diffèrent que par la qualité, fusionnées :
         * « FR TV SD (FRANCE) », « FR TV HD (France) », « FR TV FULL HD|4K (France) » → « FR TV (France) ».
         * La qualité se choisit ensuite dans la fenêtre de la chaîne. Identifiant fusionné = celui de la 1re catégorie.
         */
        val liveCatMerge: Map<String, String> by lazy {
            base?.let { return@lazy it.liveCatMerge }
            val m = HashMap<String, String>()
            for (grp in liveCategories.groupBy(::mergeKey).values) for (c in grp) m[c.id] = grp.first().id
            m
        }
        /** « 4K » ou « FULL HD » tout court : rien ne reste une fois la qualité ôtée, la catégorie garde alors son identité. */
        private fun mergeKey(c: Category) = Grouping.categoryKey(c.name).ifEmpty { "#" + c.id }
        val liveCategoriesMerged: List<Category> by lazy {
            liveCategories.groupBy(::mergeKey).values.map { grp ->
                if (grp.size == 1) grp.first()
                else Category(grp.first().id, Grouping.categoryTitle((grp.firstOrNull { c -> c.name.any { it.isLowerCase() } } ?: grp.first()).name))
            }
        }
        val liveMergedName by lazy { liveCategoriesMerged.associate { it.id to it.name } }
        /** Colonne du Direct : les catégories du fournisseur, dans son ordre ; un titre de rubrique sans chaîne n'en est pas une. */
        val liveColumn: List<Category> by lazy { liveCategoriesMerged.filter { (liveCatCount[it.id] ?: 0) > 0 && offered(it.name) } }
        /** Grandes chaînes françaises : « FR TV », sinon les catégories françaises hors sport du fournisseur. */
        val liveFrench: List<LiveGroup> by lazy {
            liveColumn.firstOrNull { Search.norm(it.name).startsWith("fr tv") }?.let { liveGroupsByCat[it.id] }
                ?: liveColumn.filter { Grouping.isFrenchCategory(it.name) && !Sport.isSportCategory(it.name) }.flatMap { liveGroupsByCat[it.id].orEmpty() }.distinctBy { it.key }
        }
        val vodColumn: List<Category> by lazy { vodCategories.filter { (vodCatCount[it.id] ?: 0) > 0 && offered(it.name) } }
        val seriesColumn: List<Category> by lazy { seriesCategories.filter { (seriesCatCount[it.id] ?: 0) > 0 && offered(it.name) } }
        fun liveGroupsIn(cat: String): List<LiveGroup> = liveGroupsByCat[cat].orEmpty()
        fun liveColumnTitle(cat: String): String? = liveMergedName[cat]
        val liveColumnCount: Map<String, Int> get() = liveCatCount
        fun liveCat(ch: LiveChannel): String = liveCatMerge[ch.categoryId] ?: ch.categoryId
        val vodCategoryName by lazy { vodCategories.associate { it.id to it.name } }

        /** Chaînes regroupées par nom nettoyé, dans l'ordre d'apparition, meilleure qualité en premier. */
        val liveGroupsAll: List<LiveGroup> by lazy {
            base?.let { return@lazy it.liveGroupsAll }
            fromPre(pre?.live, liveById) { p, items -> LiveGroup(p.key, p.title, items, items.map { liveCat(it) }.toSet()) }?.let { return@lazy it }
            val order = LinkedHashMap<String, MutableList<LiveChannel>>(); val names = HashMap<String, String>()
            for (ch in live) {
                if (Grouping.isSeparator(ch.name)) continue      // en-têtes décoratifs "■ FR ■ CANAL+ ■"
                val (name, k) = Grouping.channel(ch.name)
                order.getOrPut(k) { names[k] = name; ArrayList() }.add(ch)
            }
            order.map { (k, items) ->
                var sorted: List<LiveChannel> = items.sortedByDescending { Grouping.rank(it.name, liveCategoryName[it.categoryId]) }
                if (Grouping.eco) sorted.map { Grouping.weight(it.name, liveCategoryName[it.categoryId]) }.let { w ->
                    w.filter { it > 0 }.minOrNull()?.let { m -> sorted = sorted.filterIndexed { i, _ -> w[i] == m } + sorted.filterIndexed { i, _ -> w[i] != m } } }
                LiveGroup(k, names.getValue(k), sorted, items.map { liveCat(it) }.toSet())
            }
        }
        val liveGroups: List<LiveGroup> by lazy { visible(liveGroupsAll, "live", liveCategoriesMerged) { it.categoryIds } }
        /**
         * Écran Sport : chaînes de sport qui ont un guide (chaînes connues d'abord, puis celles des catégories sport
         * françaises), 60 au plus, pour ne charger le guide que de celles-là.
         */
        val sportGroups: List<LiveGroup> by lazy {
            val known = liveGroups.filter { Sport.isSportChannel(it.title) }
            val byCat = liveGroups.filter { g ->
                g.categoryIds.any { c -> (liveMergedName[c] ?: liveCategoryName[c] ?: "").let { n -> Sport.isSportCategory(n) && Search.norm(n).let { "fr" in it.split(' ') || "france" in it } } }
            }
            (known + byCat).distinctBy { it.key }.filter { g -> g.variants.any { it.epgId != null } }.take(60)
        }
        val sportChannels: Map<TvRights.Bc, List<LiveGroup>> by lazy {
            val quick = listOf("bein", "canal", "ligue", "dazn", "eurosport", "france", "tf1", "tmc", "prime", "nba", "equipe", "équipe", "liga", "serie", "disney")
            val catWords = TvRights.Bc.values().flatMap { it.cats }.distinct()
            val catNorm = HashMap<String, String>()
            for ((id, name) in liveCategoryName) { val n = TvRights.norm(name); if (catWords.any { it in n }) catNorm[id] = n }
            val cands = ArrayList<Triple<LiveGroup, String, List<String>>>()
            for (g in liveGroups) {
                val low = g.title.lowercase()
                val cats = g.categoryIds.mapNotNull { catNorm[it] }
                if (cats.isEmpty() && quick.none { it in low }) continue
                cands += Triple(g, TvRights.norm(g.title), cats)
            }
            TvRights.Bc.values().associateWith { bc ->
                cands.mapNotNull { (g, n, cats) -> ChannelFinder.rankNorm(bc, g.title, n, cats)?.let { it to g } }.sortedBy { it.first }.map { it.second }
            }
        }
        val sportByName: Map<String, LiveGroup> by lazy {
            HashMap<String, LiveGroup>().also { m -> sportChannels.values.flatten().forEach { g -> m.putIfAbsent(TvRights.norm(g.title), g) } }
        }
        val liveGroupById: Map<Int, LiveGroup> by lazy { base?.liveGroupById ?: HashMap<Int, LiveGroup>().also { m -> liveGroupsAll.forEach { g -> g.variants.forEach { m[it.id] = g } } } }
        fun liveLabel(ch: LiveChannel): String {
            val cat = liveCategoryName[ch.categoryId]
            val q = Grouping.clearLabel(ch.name, cat)
            return listOfNotNull(cat, q.takeIf { it != "Standard" }).distinct().joinToString("  ·  ").ifBlank { ch.name }
        }
        val seriesCategoryName by lazy { seriesCategories.associate { it.id to it.name } }

        /** Films regroupés par titre (toutes qualités confondues), meilleure qualité en premier. */
        val vodGroupsAll: List<VodGroup> by lazy {
            base?.let { return@lazy it.vodGroupsAll }
            fromPre(pre?.vod, vodById) { p, items -> VodGroup(p.key, p.title, items, items.map { it.categoryId }.toSet()) }?.let { return@lazy it }
            Grouping.versions(vod, { it.name }, { it.tmdb }, { it.year }).also { m ->
                runCatching { android.util.Log.i("Lucarne", "films : ${vod.size} entrées → ${m.size} cartes") }
            }.map { (k, items) ->
                val sorted = items.sortedByDescending { Grouping.rank(it.name, vodCategoryName[it.categoryId]) }
                val (t, y) = Grouping.title(sorted.first().name)
                VodGroup(k, Grouping.withYear(t, y ?: sorted.firstNotNullOfOrNull { Grouping.title(it.name).second ?: it.year }), sorted, items.map { it.categoryId }.toSet())
            }
        }
        val vodGroups: List<VodGroup> by lazy { visible(vodGroupsAll, "vod", vodCategories) { it.categoryIds } }
        val vodGroupById: Map<Int, VodGroup> by lazy { base?.vodGroupById ?: HashMap<Int, VodGroup>().also { m -> vodGroupsAll.forEach { g -> g.variants.forEach { m[it.id] = g } } } }
        /** Films par identifiant TMDB (Tendances, page acteur, « La saga » : seulement ce qui est dans le catalogue). */
        val vodGroupByTmdb by lazy { HashMap<Int, VodGroup>().also { m -> vodGroups.forEach { g -> g.variants.forEach { if (it.tmdb > 0) m.putIfAbsent(it.tmdb, g) } } } }

        val seriesGroupsAll: List<SeriesGroup> by lazy {
            base?.let { return@lazy it.seriesGroupsAll }
            fromPre(pre?.series, seriesById) { p, items -> SeriesGroup(p.key, p.title, items, items.map { it.categoryId }.toSet()) }?.let { return@lazy it }
            fun year(x: SeriesItem) = x.releaseDate?.take(4)?.toIntOrNull()
            Grouping.versions(series, { it.name }, { it.tmdb }, ::year).also { m ->
                runCatching { android.util.Log.i("Lucarne", "séries : ${series.size} entrées → ${m.size} cartes") }
            }.map { (k, items) ->
                val sorted = items.sortedByDescending { Grouping.rank(it.name, seriesCategoryName[it.categoryId]) }
                val (t, y) = Grouping.title(sorted.first().name)
                SeriesGroup(k, Grouping.withYear(t, y ?: sorted.firstNotNullOfOrNull { Grouping.title(it.name).second ?: year(it) }), sorted, items.map { it.categoryId }.toSet())
            }
        }
        val seriesGroups: List<SeriesGroup> by lazy { visible(seriesGroupsAll, "series", seriesCategories) { it.categoryIds } }
        val seriesGroupById: Map<Int, SeriesGroup> by lazy { base?.seriesGroupById ?: HashMap<Int, SeriesGroup>().also { m -> seriesGroupsAll.forEach { g -> g.variants.forEach { m[it.id] = g } } } }
        val seriesGroupByTmdb by lazy { HashMap<Int, SeriesGroup>().also { m -> seriesGroups.forEach { g -> g.variants.forEach { if (it.tmdb > 0) m.putIfAbsent(it.tmdb, g) } } } }

        // ---------- Listes par catégorie, triées une fois pour toutes (ouverture d'une catégorie instantanée) ----------
        private fun <G> byCat(groups: List<G>, cats: (G) -> Set<String>): Map<String, List<G>> {
            val m = HashMap<String, ArrayList<G>>()
            for (g in groups) for (c in cats(g)) m.getOrPut(c) { ArrayList() }.add(g)
            return m
        }
        val liveGroupsByCat: Map<String, List<LiveGroup>> by lazy { base?.liveGroupsByCat ?: byCat(liveGroupsAll) { it.categoryIds } }
        val vodByAdded: List<VodGroup> by lazy { vodGroups.sortedByDescending { it.added } }
        val vodGroupsByCat: Map<String, List<VodGroup>> by lazy { base?.vodGroupsByCat ?: byCat(vodByAdded) { it.categoryIds } }
        val seriesByModified: List<SeriesGroup> by lazy { seriesGroups.sortedByDescending { it.lastModified } }
        /** Les derniers ajouts, un titre une seule fois. */
        private fun <G> recent(l: List<G>, title: (G) -> String): List<G> { val seen = HashSet<String>(); return l.asSequence().filter { seen.add(Search.norm(bare(title(it)))) }.take(300).toList() }
        /** Mieux notés : de 7 à 9,6 (un 10 isolé est presque toujours une note fantaisiste), avec une affiche. */
        private fun <G> rated(l: List<G>, title: (G) -> String, rating: (G) -> String?, poster: (G) -> String?): List<G> { val seen = HashSet<String>()
            return l.mapNotNull { g -> rating(g)?.nombre()?.takeIf { it in 7.0..9.6 && poster(g) != null }?.let { g to it } }.sortedByDescending { it.second }
                .asSequence().map { it.first }.filter { seen.add(Search.norm(bare(title(it)))) }.take(24).toList() }
        private fun bare(t: String) = if (t.endsWith(')')) t.substringBeforeLast(" (") else t
        val homeRecentVod: List<VodGroup> by lazy { recent(vodByAdded) { it.title } }
        val homeRecentSeries: List<SeriesGroup> by lazy { recent(seriesByModified) { it.title } }
        val vodRated: List<VodGroup> by lazy { rated(vodByAdded, { it.title }, { it.rating }, { it.icon }) }
        val seriesRated: List<SeriesGroup> by lazy { rated(seriesByModified, { it.title }, { it.rating }, { it.cover }) }
        /** Favoris dans l'ordre choisi (les chaînes), ou le dernier ajouté d'abord (films et séries), même d'une catégorie masquée. */
        fun favLive(ids: Set<Int>): List<LiveGroup> = ids.mapNotNull { liveGroupById[it] }.distinctBy { it.key }
        fun favVod(ids: Set<Int>): List<VodGroup> = ids.reversed().mapNotNull { vodGroupById[it] }.distinctBy { it.key }
        fun favSeries(ids: Set<Int>): List<SeriesGroup> = ids.reversed().mapNotNull { seriesGroupById[it] }.distinctBy { it.key }
        /** « Récemment ajoutés » du fournisseur : sert seulement à voir, sans tout télécharger, si le catalogue a bougé. */
        val vodRecentCategory: Category? by lazy { vodCategories.firstOrNull { added(it.name) } }
        val seriesRecentCategory: Category? by lazy { seriesCategories.firstOrNull { added(it.name) } }
        private fun added(name: String) = Search.norm(name).let { n -> "recemment ajout" in n || "recently added" in n || "derniers ajout" in n }
        /** Clés d'avant la 2.4 vers les nouvelles, quand elles diffèrent (épisodes vus, qualités choisies). */
        fun oldKeys(): Map<String, String> = HashMap<String, String>().also { m ->
            for (g in seriesGroupsAll) for (v in g.variants) Grouping.oldKey(v.name, false).let { if (it != g.key) m["series:$it"] = g.key }
            for (g in vodGroupsAll) for (v in g.variants) Grouping.oldKey(v.name, false).let { if (it != g.key) m["vod:$it"] = g.key }
            for (g in liveGroupsAll) for (v in g.variants) Grouping.oldKey(v.name, true).let { if (it != g.key) m["live:$it"] = g.key }
        }
        /** Rang A→Z de chaque film / série (ordre français : accents et casse ignorés), calculé une fois en arrière-plan :
         *  trier une catégorie revient ensuite à comparer des entiers (avant : lowercase() à chaque comparaison, pendant l'affichage). */
        /** Le classement est-il déjà prêt ? Sinon les grilles l'attendent hors du fil de l'écran. */
        @Volatile var azReady = false
            get() = field || base?.azReady == true
        val vodAzRank: java.util.IdentityHashMap<VodGroup, Int> by lazy { base?.vodAzRank ?: azRank(vodGroupsAll) { it.title } }
        val seriesAzRank: java.util.IdentityHashMap<SeriesGroup, Int> by lazy { base?.seriesAzRank ?: azRank(seriesGroupsAll) { it.title } }
        val seriesGroupsByCat: Map<String, List<SeriesGroup>> by lazy { base?.seriesGroupsByCat ?: byCat(seriesByModified) { it.categoryIds } }

        // ---------- Compteurs par catégorie (titres regroupés) ----------
        val liveCatCount: Map<String, Int> by lazy { base?.liveCatCount ?: countBy(liveGroupsAll.map { it.categoryIds }) }
        val vodCatCount: Map<String, Int> by lazy { base?.vodCatCount ?: countBy(vodGroupsAll.map { it.categoryIds }) }
        val seriesCatCount: Map<String, Int> by lazy { base?.seriesCatCount ?: countBy(seriesGroupsAll.map { it.categoryIds }) }
        private fun countBy(sets: List<Set<String>>): Map<String, Int> {
            val m = HashMap<String, Int>()
            for (set in sets) for (id in set) m[id] = (m[id] ?: 0) + 1
            return m
        }

        // ---------- Recherche globale (sans accents, tous les mots) ----------
        private val liveIndex by lazy { liveGroups.map { Search.norm(it.title) to it } }
        private val vodIndex by lazy { vodByAdded.map { Search.norm(it.title) to it } }
        private val seriesIndex by lazy { seriesByModified.map { Search.norm(it.title) to it } }
        // mots de chaque titre, pour la tolérance aux fautes (préparés en arrière-plan avec les index)
        private val liveSplit by lazy { liveIndex.map { it.first.split(' ') } }
        private val vodSplit by lazy { vodIndex.map { it.first.split(' ') } }
        private val seriesSplit by lazy { seriesIndex.map { it.first.split(' ') } }
        /** Prépare tout ce que la recherche utilise (appelé en arrière-plan au démarrage). */
        fun warmSearch() { search("zz"); liveSplit; vodSplit; seriesSplit }

        fun search(query: String): SearchResult {
            val words = Search.norm(query).split(' ').filter { it.isNotBlank() }
            if (words.isEmpty()) return SearchResult()
            val (l, lt) = Search.find(liveIndex, words, prefer = { g -> Grouping.isFrenchTitle(g.title) })
            val (v, vt) = Search.find(vodIndex, words)
            val (s, st) = Search.find(seriesIndex, words)
            // une faute de frappe n'est cherchée que si rien ne correspond : sinon les approchants noieraient les bons
            if (lt + vt + st > 0 || words.none { it.length >= 4 }) return SearchResult(l, lt, v, vt, s, st)
            val (fl, flt) = Search.findFuzzy(liveIndex, words, prefer = { g -> Grouping.isFrenchTitle(g.title) }, split = liveSplit)
            val (fv, fvt) = Search.findFuzzy(vodIndex, words, split = vodSplit)
            val (fs, fst) = Search.findFuzzy(seriesIndex, words, split = seriesSplit)
            if (flt + fvt + fst == 0) return SearchResult(l, lt, v, vt, s, st)
            return SearchResult(fl, fl.size, fv, fv.size, fs, fs.size, fuzzy = true)
        }

        fun vodLabel(v: VodItem) = Grouping.label(v.name, vodCategoryName[v.categoryId])
        fun seriesLabel(s: SeriesItem) = Grouping.label(s.name, seriesCategoryName[s.categoryId])
    }

    sealed class State {
        object Idle : State()
        /** [progress] de 0 à 1, null = indéterminé ; [detail] = « 4,2 / 11,5 Mo ». */
        data class Loading(val step: String, val progress: Float? = null, val detail: String = "") : State()
        data class Ready(val catalog: Catalog) : State()
        data class Error(val message: String) : State()
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state

    /** Calendrier sportif (football-data.org), si l'appli l'a créé ; null dans les tests. */
    @Volatile var sportsCal: SportsCalendar? = null
    /** Écussons des équipes hors calendrier (TheSportsDB), si l'appli l'a créé. */
    @Volatile var teamBadges: TeamBadges? = null
    /** Calendrier multi-sports (ESPN), si l'appli l'a créé. */
    @Volatile var espn: EspnCalendar? = null
    /** Calendrier à sources multiples (fusion), si l'appli l'a créé. */
    @Volatile var sportHub: SportHub? = null
    /** Guide TV français XML TV Fr (chaînes de sport), si l'appli l'a créé. */
    @Volatile var xmltv: XmltvGuide? = null
    @Volatile var client: XtreamClient? = null
        private set

    private val loadMutex = Mutex()
    // caches bornés : ~200 Ko par chaîne avec replay, ils grossissaient sans fin en parcourant le Guide
    // (≈ 20 Mo après 100 chaînes sur un appareil 32 bits) ; les chaînes les moins récemment vues sortent d'abord
    private val epgCache = lru<Int, Pair<Long, List<EpgEntry>>>(120)
    private val fullEpgCache = lru<Int, Pair<Long, List<EpgEntry>>>(40)
    /** 4 requêtes de guide à la fois au plus (le Guide en lançait une par ligne visible, jusqu'à 12 ensemble). */
    private val epgGate = kotlinx.coroutines.sync.Semaphore(4)
    private val vodInfoCache = lru<Int, VodInfo>(80)   // bornés : une fiche série pèse 100 Ko à 1 Mo
    private val seriesInfoCache = lru<Int, SeriesInfo>(40)

    /** La vue sur le catalogue suit les réglages « catégories masquées » et « adultes ». */
    private suspend fun viewed(c: Catalog): Catalog = prefs.personne.first().enfant.let { e -> c.view(prefs.hiddenCats.first(), prefs.showAdult.first() && !e, e) }
    private suspend fun followFilters() = kotlinx.coroutines.flow.combine(prefs.hiddenCats, prefs.showAdult, prefs.personne) { h, a, p -> Triple(h, a && !p.enfant, p.enfant) }.distinctUntilChanged().drop(1).collectLatest { (h, a, e) ->
        val from = catalog ?: return@collectLatest
        val v = from.view(h, a, e); warm(v)
        // un nouveau catalogue est arrivé pendant ce temps : il a déjà lu les réglages à jour
        _state.compareAndSet(State.Ready(from), State.Ready(v))
    }

    val compteActif: Account? get() = client?.account
    val catalog: Catalog? get() = (_state.value as? State.Ready)?.catalog

    /** Teste les identifiants sans charger le catalogue. */
    suspend fun testAccount(a: Account): UserInfo = XtreamClient(a).authenticate()

    /** Vrai pendant une mise à jour du catalogue en arrière-plan (petite icône dans la barre du haut). */
    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing
    private val bg = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    init { if (!DataMode.offline) bg.launch { runCatching { followFilters() } } }
    /** Heure (ms) de la dernière mise à jour du catalogue depuis le serveur (Réglages › À propos) ; 0 si inconnue. */
    @Volatile var catalogUpdatedAt: Long = 0L; private set

    /**
     * 1. Catalogue sur le disque → affiché tout de suite (1 à 2 s), puis mis à jour en arrière-plan s'il a plus de 6 h.
     * 2. Sinon (1re fois, ou « Actualiser » dans les réglages) → téléchargement des 6 listes en parallèle avec
     *    progression en %, préparation (regroupements, index de recherche) hors du fil de l'interface, puis copie sur disque.
     */
    /** Recharge complète lancée hors de l'écran appelant : celui-ci disparaît pendant le chargement et annulerait la tâche. */
    fun reloadAsync() { if (loadMutex.isLocked || _refreshing.value) return; bg.launch { load(force = true) } }

    /** À l'ouverture : continue même si l'écran qui le demande se redessine ou se ferme. */
    fun loadAsync() { if (!loadMutex.isLocked) bg.launch { load() } }
    suspend fun load(force: Boolean = false) = loadMutex.withLock {
        prefs.favLiveNow   // prêt avant l'ouverture du Direct, qui s'ouvre sur les favoris
        if (!force && _state.value is State.Ready) return@withLock
        val account = prefs.account.first() ?: run { _state.value = State.Idle; return@withLock }
        val c = XtreamClient(account)
        client = c
        val cache = CatalogCache(cacheRoot ?: java.io.File(System.getProperty("java.io.tmpdir") ?: "/tmp"), account)
        lastCache = cache
        val prevReady = _state.value as? State.Ready   // état affiché avant ce chargement : rendu si une actualisation échoue
        try {
            if (!force && cache.complete()) {
                _state.value = State.Loading("Ouverture du catalogue…", 0.3f)
                val t0 = System.currentTimeMillis()
                val cat = runCatching { withContext(Dispatchers.IO) { viewed(build(cache, null, pending = false)) } }.getOrNull()
                if (cat != null) {
                    timing("lecture des 6 fichiers", t0)
                    _state.value = State.Loading("Ouverture du catalogue…", 0.9f)
                    val t1 = System.currentTimeMillis()
                    warm(cat, cache)
                    timing("préparation de l'accueil (warm)", t1)
                    clearCaches()
                    catalogUpdatedAt = System.currentTimeMillis() - cache.ageMs()
                    _state.value = State.Ready(cat)
                    timing("catalogue prêt (total)", t0)
                    if (cache.checkAgeMs() > CatalogCache.REFRESH_MS) bg.launch { refreshInBackground(c, cache) }
                    else bg.launch { runCatching { val u = c.authenticate(); _userInfo.value = u } }   // à part : un nouveau Catalog relançait tous ses calculs (regroupements, index) quelques secondes après l'accueil
                    return@withLock
                }
            }
            _state.value = State.Loading("Connexion…", 0f)
            val user = c.authenticate()
            val sizes = download(c, cache) { got, expected ->
                _state.value = State.Loading("Chargement des chaînes, films et séries…", 0.85f * (got.toFloat() / expected).coerceIn(0f, 1f),
                    "${mo(got)} / ${mo(maxOf(got, expected))} Mo")
            }
            _state.value = State.Loading("Préparation du catalogue…", 0.88f)
            val cat = withContext(Dispatchers.IO) { viewed(build(cache, user, pending = true)) }
            // une liste vide là où il y avait des titres : une panne du serveur, pas un abonnement vidé
            prevReady?.catalog?.let { o -> if (o.live.isNotEmpty() && cat.live.isEmpty() || o.vod.isNotEmpty() && cat.vod.isEmpty() || o.series.isNotEmpty() && cat.series.isEmpty()) throw XtreamException("Le serveur a renvoyé une liste vide") }
            cache.commit(sizes)
            _state.value = State.Loading("Préparation du catalogue…", 0.95f)
            warm(cat, cache)
            clearCaches()
            catalogUpdatedAt = System.currentTimeMillis()
            _state.value = State.Ready(cat)
        } catch (e: Throwable) {
            cache.discardPending()
            if (e is kotlinx.coroutines.CancellationException) throw e   // écran quitté pendant le chargement : pas une erreur
            // actualisation ratée alors que le catalogue du disque est affiché : on le garde (pas d'écran d'erreur)
            if (prevReady != null) { _state.value = prevReady; return@withLock }
            _state.value = State.Error(when (e) {
                is OutOfMemoryError -> "Mémoire insuffisante pour charger le catalogue"
                else -> e.message ?: "Erreur inconnue"
            })
        }
    }

    private fun mo(b: Long) = String.format(java.util.Locale.FRANCE, "%.1f", b / 1_000_000f)

    private fun timing(what: String, since: Long) {
        runCatching { android.util.Log.i("Lucarne", "temps : $what = ${System.currentTimeMillis() - since} ms") }
    }
    private inline fun <T> timed(what: String, block: () -> T): T {
        val t = System.currentTimeMillis()
        return block().also { if (t > 0) timing(what, t) }
    }

    /** Les 6 listes en parallèle, écrites sur le disque ; [onProgress](octets reçus, octets attendus). Renvoie les tailles. */
    private suspend fun download(c: XtreamClient, cache: CatalogCache, onProgress: (Long, Long) -> Unit): Map<String, Long> = coroutineScope {
        val expected = CatalogCache.PARTS.sumOf { p -> cache.size(p).takeIf { it > 0 } ?: CatalogCache.DEFAULT_SIZES.getValue(p) }
        val got = java.util.concurrent.ConcurrentHashMap<String, Long>()
        CatalogCache.PARTS.map { p ->
            async {
                p to c.downloadTo("&action=" + CatalogCache.ACTIONS.getValue(p), cache.pending(p)) { n -> got[p] = n; onProgress(got.values.sum(), expected) }
            }
        }.awaitAll().toMap()
    }

    /** Lecture en flux des 6 fichiers (les petits en parallèle, les trois gros l'un après l'autre pour limiter la mémoire). */
    private suspend fun build(cache: CatalogCache, user: UserInfo?, pending: Boolean): Catalog = coroutineScope {
        fun f(p: String) = if (pending) cache.pending(p) else cache.file(p)
        if (!pending) {
            // catalogue déjà enregistré en binaire (et ses regroupements) : bien plus rapide que de relire le JSON
            val stamp = GroupCache.stamp(cache)
            val pr = async { timed("lecture des regroupements enregistrés") { GroupCache.read(cache.groupsFile(), stamp) } }
            val items = timed("lecture du catalogue enregistré (binaire)") { ItemCache.read(cache.itemsFile(), stamp) }
            if (items != null) {
                val pre = pr.await()
                runCatching { android.util.Log.i("Lucarne", "catalogue binaire : oui ; regroupements enregistrés : " + if (pre != null) "oui" else "non") }
                return@coroutineScope Catalog(items.liveCats, items.live, items.vodCats, items.vod, items.seriesCats, items.series, user, pre, fromItems = true)
            }
            pr.cancel()
        }
        val lc = async { cache.open(f("live_cat")).use { CatalogParser.categories(it) } }
        val vc = async { cache.open(f("vod_cat")).use { CatalogParser.categories(it) } }
        val sc = async { cache.open(f("series_cat")).use { CatalogParser.categories(it) } }
        val ls = async { timed("lecture live") { cache.open(f("live")).use { CatalogParser.live(it) } } }
        val vs = async { timed("lecture vod") { cache.open(f("vod")).use { CatalogParser.vod(it) } } }
        val ss = async { timed("lecture series") { cache.open(f("series")).use { CatalogParser.series(it) } } }
        // catalogue déjà sur le disque : ses regroupements ont peut-être déjà été calculés et enregistrés
        val pr = async { if (pending) null else timed("lecture des regroupements enregistrés") { GroupCache.read(cache.groupsFile(), GroupCache.stamp(cache)) } }
        val pre = pr.await()
        runCatching { android.util.Log.i("Lucarne", "regroupements enregistrés : " + if (pre != null) "oui" else "non (calcul complet)") }
        Catalog(lc.await(), ls.await(), vc.await(), vs.await(), sc.await(), ss.await(), user, pre)
    }

    /** Calcule à l'avance, hors du fil de l'interface, ce que les écrans demandent dès l'ouverture. */
    private suspend fun warm(cat: Catalog, cache: CatalogCache? = null, first: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.Default) {
        // empreinte prise AVANT les calculs : si le catalogue du disque change pendant ce temps, les regroupements enregistrés gardent l'ancienne empreinte (donc refusés à la lecture) au lieu d'être pris pour ceux du nouveau catalogue
        val stampAtStart = cache?.let { GroupCache.stamp(it) }
        withContext(first) {
            coroutineScope {   // ce qu'il faut pour l'accueil
                launch { timed("regroupement films (vodByAdded + catégorie de l'accueil)") { cat.vodByAdded; cat.homeRecentVod } }
                launch { timed("regroupement séries (seriesByModified)") { cat.seriesByModified } }
                launch { timed("regroupement chaînes (liveGroupById)") { cat.liveGroupById } }
            }
        }
        bg.launch(lowPrio) {
            timed("arrière-plan : catégories, compteurs, index") {
                cat.liveCatCount; cat.liveCategoriesMerged; cat.liveGroupsByCat; cat.liveColumnCount
                cat.vodGroupById; cat.vodCatCount; cat.vodGroupsByCat
                cat.seriesGroupById; cat.seriesCatCount; cat.seriesGroupsByCat
                // petit boîtier : le tri A à Z et la recherche se préparent une fois l'accueil en place
                if (Boitier.profil.sobre) kotlinx.coroutines.delay(12_000)
                cat.vodAzRank; cat.seriesAzRank; cat.azReady = true
                cat.warmSearch()
            }
            if (cache != null && !cat.partiel) runCatching { prefs.renameKeysOnce(cat::oldKeys) }
            // regroupements calculés : on les garde sur le disque pour les prochaines ouvertures
            if (cat.pre == null && cache != null && !cat.partiel) timed("enregistrement des regroupements") { GroupCache.write(cache.groupsFile(), stampAtStart ?: GroupCache.stamp(cache), cat) }
            if (!cat.fromItems && cache != null && !cat.partiel) timed("enregistrement du catalogue binaire") { ItemCache.write(cache.itemsFile(), stampAtStart ?: GroupCache.stamp(cache), cat) }
            // widget « Nouveautés » du launcher : affiches des 15 films récents prises dans leur fiche si la liste n'en a pas
            // (une seule demande par film, gardée sur le disque), puis le widget est prévenu
            val missing = cat.homeRecentVod.take(15).filter { it.icon == null && knownPoster(it.primary.id) == null }
            if (missing.isNotEmpty()) {
                for (g in missing) runCatching { vodPoster(g.primary.id) }
                HomeProvider.invalidate()
                runCatching { android.util.Log.i("Lucarne", "widget Nouveautés : ${missing.size} affiche(s) prise(s) dans les fiches") }
            }
        }
    }

    @Volatile private var lastCache: CatalogCache? = null
    /** Fil de priorité basse pour la mise à jour silencieuse : elle ne doit pas ralentir l'appli pendant qu'on navigue. */
    private val lowPrio by lazy {
        java.util.concurrent.Executors.newSingleThreadExecutor { r ->
            Thread({ android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND); r.run() }, "lucarne-maj")
        }.asCoroutineDispatcher()
    }

    /** À chaque retour dans l'appli : mise à jour silencieuse du catalogue si la dernière a plus de 20 min. */
    fun refreshIfStale() {
        val c = client ?: return; val cache = lastCache ?: return
        if (Playback.active > 0) return   // jamais pendant une lecture : un nouveau catalogue recalcule tout
        if (_state.value !is State.Ready || _refreshing.value || cache.checkAgeMs() < CatalogCache.REFRESH_MS) return
        bg.launch { refreshInBackground(c, cache) }
    }

    /** Empreinte légère du catalogue (voir refreshInBackground) et nombre d'octets reçus ; null si le serveur ne répond pas. */
    private suspend fun lightSignature(c: XtreamClient): Pair<String, Long>? = runCatching {
        val cat = (_state.value as? State.Ready)?.catalog
        val seriesRecent = cat?.seriesRecentCategory
        val queries = listOfNotNull("&action=get_live_categories", "&action=get_vod_categories", "&action=get_series_categories",
            cat?.vodRecentCategory?.let { "&action=get_vod_streams&category_id=${it.id}" },
            seriesRecent?.let { "&action=get_series&category_id=${it.id}" })
        val md = java.security.MessageDigest.getInstance("MD5"); var bytes = 0L
        for (q in queries) { val t = c.raw(q).toByteArray(); bytes += t.size; md.update(t); md.update(0) }
        md.digest().joinToString("") { "%02x".format(it) } to bytes
    }.getOrNull()

    private suspend fun refreshInBackground(c: XtreamClient, cache: CatalogCache) {
        if (_refreshing.value) return
        _refreshing.value = true
        try {
            val user = c.authenticate()
            _userInfo.value = user
            val light = withContext(lowPrio) { lightSignature(c) }
            val sigFile = cache.signatureFile()
            val old = runCatching { sigFile.readText() }.getOrNull()
            val fullDue = cache.ageMs() > CatalogCache.MAX_AGE_MS
            if (light == null && !fullDue) return   // vérification légère impossible (une requête a échoué) : pas de téléchargement de 11 Mo pour autant
            if (light != null && !fullDue && (old == light.first || old == null)) {
                sigFile.writeText(light.first)   // date = heure de cette vérification
                android.util.Log.i("Lucarne", "vérification légère : ${light.second / 1024} Ko, ${if (old == null) "empreinte enregistrée" else "rien de nouveau"}")
                return
            }
            android.util.Log.i("Lucarne", "vérification légère : ${(light?.second ?: 0) / 1024} Ko, " +
                (if (fullDue) "dernier téléchargement complet de plus de 6 h" else "changement détecté") + " → téléchargement complet")
            val sizes = withContext(lowPrio) { download(c, cache) { _, _ -> } }
            // rien de nouveau chez le fournisseur : on garde le catalogue affiché (rien ne bouge à l'écran)
            if (withContext(lowPrio) { cache.pendingSameAsCurrent() }) {
                light?.let { runCatching { sigFile.writeText(it.first) } }
                cache.discardPending(); cache.touch(); catalogUpdatedAt = System.currentTimeMillis()
                android.util.Log.i("Lucarne", "mise à jour silencieuse : catalogue inchangé")
                return
            }
            val cat = withContext(lowPrio) { viewed(build(cache, user, pending = true)) }
            withContext(lowPrio) { cat.liveGroupsAll.size; cat.vodGroupsAll.size; cat.seriesGroupsAll.size }   // regroupements complets en priorité basse, pas sur le fil de l'écran
            // réponse du fournisseur absurde (liste vide, objet d'erreur lu comme un catalogue vide) : on garde le catalogue affiché
            (_state.value as? State.Ready)?.catalog?.let { old ->
                fun bad(n: Int, o: Int) = o >= 20 && n < o / 2
                if (bad(cat.liveGroupsAll.size, old.liveGroupsAll.size) || bad(cat.vodGroupsAll.size, old.vodGroupsAll.size) || bad(cat.seriesGroupsAll.size, old.seriesGroupsAll.size)) {
                    android.util.Log.w("Lucarne", "mise à jour silencieuse refusée : catalogue réduit de moitié (chaînes ${old.liveGroupsAll.size}→${cat.liveGroupsAll.size}, films ${old.vodGroupsAll.size}→${cat.vodGroupsAll.size}, séries ${old.seriesGroupsAll.size}→${cat.seriesGroupsAll.size})")
                    cache.discardPending()
                    return
                }
            }
            (_state.value as? State.Ready)?.catalog?.let { old -> withContext(lowPrio) { keepPosters(old, cat) } }
            cache.commit(sizes)
            light?.let { runCatching { sigFile.writeText(it.first) } }   // l'empreinte seulement une fois le catalogue en place : sinon un échec masquerait le changement 6 h
            HomeProvider.invalidate()
            android.util.Log.i("Lucarne", "mise à jour silencieuse : nouveau catalogue (${cat.vod.size} films, ${cat.series.size} séries, ${cat.live.size} chaînes)")
            warm(cat, cache, lowPrio)
            catalogUpdatedAt = System.currentTimeMillis()
            if (_state.value is State.Ready && client === c) _state.value = State.Ready(cat)
        } catch (_: Throwable) {
            cache.discardPending()   // pas de réseau ou serveur lent : on garde le catalogue du disque
        } finally {
            _refreshing.value = false
        }
    }

    private fun clearCaches() { epgCache.clear(); fullEpgCache.clear(); vodInfoCache.clear(); seriesInfoCache.clear() }

    /** Captures d'écran automatiques (tests) : catalogue déjà chargé, sans réseau. */
    fun injectForPreview(catalog: Catalog, account: Account) { client = XtreamClient(account); _state.value = State.Ready(catalog) }
    fun injectEpg(streamId: Int, list: List<EpgEntry>) { synchronized(epgCache) { epgCache[streamId] = System.currentTimeMillis() to list } }
    fun injectSeriesInfo(id: Int, info: SeriesInfo) { synchronized(seriesInfoCache) { seriesInfoCache[id] = info } }
    fun injectVodInfo(id: Int, info: VodInfo) { synchronized(vodInfoCache) { vodInfoCache[id] = info } }

    private val _userInfo = kotlinx.coroutines.flow.MutableStateFlow<UserInfo?>(null)
    /** Infos d'abonnement rafraîchies en arrière-plan (statut, expiration, connexions). */
    val userInfo: kotlinx.coroutines.flow.StateFlow<UserInfo?> = _userInfo

    fun reset() { _state.value = State.Idle; client = null }

    private val NATIONAL = setOf("tf1", "france 2", "france 3", "france 4", "france 5", "m6", "w9", "tmc", "arte", "c8", "nrj 12", "nrj12",
        "gulli", "6ter", "tfx", "cstar", "cherie 25", "lci", "bfm tv", "bfmtv", "cnews", "franceinfo")
    @Volatile private var xmltvTriggered = 0L
    private fun withXmltv(streamId: Int, provider: List<EpgEntry>, from: Long, to: Long): List<EpgEntry> {
        val g = xmltv ?: return provider
        val now = System.currentTimeMillis()
        // téléchargement du guide libre en tâche de fond (au plus tous les 30 min ; il ne se refait que s'il a plus de 12 h)
        if (now - xmltvTriggered > 30 * 60_000) { xmltvTriggered = now; bg.launch { runCatching { g.refresh(4 * 3600_000L) } } }
        val t0 = System.currentTimeMillis()
        val idx = g.known()?.second ?: return provider
        val tk = System.currentTimeMillis() - t0
        if (tk > 50) android.util.Log.i("LucarneGuide", "attente du guide libre : $tk ms (chaîne $streamId)")
        val name = (state.value as? State.Ready)?.catalog?.liveGroupById?.get(streamId)?.title?.let { TvRights.norm(it) } ?: return provider
        if (name !in NATIONAL) return provider
        val progs = idx.channel(name).filter { it.stop > from && it.start < to }
        if (progs.isEmpty()) return provider
        val mapped = progs.map { p ->
            val title = p.title.substringBefore(" | ")
            // émission du fournisseur qui recouvre au moins la moitié de celle-ci
            val ov = provider.filter { e -> minOf(e.stop, p.stop) - maxOf(e.start, p.start) >= (p.stop - p.start) / 2 }
            val same = ov.firstOrNull { e -> Search.norm(e.title).let { a -> a.isNotEmpty() && (a in Search.norm(title) || Search.norm(title) in a) } }
            EpgEntry(title, same?.description.orEmpty(), p.start, p.stop, ov.any { it.hasArchive } || provider.any { it.hasArchive && it.start <= p.start && it.stop >= p.stop }, same?.id ?: 0L)
        }
        // ce que le fournisseur sait d'avant le début du guide libre (passé récent, replay) est gardé
        return provider.filter { it.stop > from && it.stop <= progs.first().start } + mapped
    }

    /** EPG court avec cache de 5 min par chaîne. */
    suspend fun epg(streamId: Int): List<EpgEntry> {
        if (DataMode.offline) return synchronized(epgCache) { epgCache[streamId]?.second }.orEmpty()
        val now = System.currentTimeMillis()
        synchronized(epgCache) { epgCache[streamId]?.let { if (now - it.first < (if (it.second.isEmpty()) 30_000 else 5 * 60_000)) return it.second } }
        val raw = epgGate.withPermit { client?.shortEpg(streamId) } ?: emptyList()
        val list = withContext(Dispatchers.IO) {
            withXmltv(streamId, raw, now / 1000 - 2 * 3600, now / 1000 + 30 * 3600)
        }.let { if (it === raw) raw else it.take(20) }
        // réponse vide (serveur occupé, refus passager) : gardée 30 s seulement, sinon « Programme indisponible » restait 5 min
        synchronized(epgCache) { epgCache[streamId] = now to list }
        return list
    }

    /** Écran Sport : les ~30 prochaines émissions d'une chaîne (en cours, ce soir, demain), cache de 30 min. */
    private val sportEpgCache = HashMap<Int, Pair<Long, List<EpgEntry>>>()
    suspend fun sportEpg(streamId: Int): List<EpgEntry> {
        val now = System.currentTimeMillis()
        synchronized(sportEpgCache) { sportEpgCache[streamId]?.let { if (now - it.first < 30 * 60_000) return it.second } }
        val list = client?.shortEpg(streamId, 30) ?: emptyList()
        if (list.isNotEmpty()) { synchronized(sportEpgCache) { sportEpgCache[streamId] = now to list }; sportDirty = true }
        return list
    }

    // ---------- guide des chaînes sport gardé sur le disque ----------
    @Volatile private var sportDirty = false
    private val sportFile get() = java.io.File(cacheRoot ?: java.io.File(System.getProperty("java.io.tmpdir") ?: "/tmp"), "sport-epg.json")
    /** Guide sport déjà connu (mémoire, sinon disque), sans réseau, quel que soit son âge : (heure en ms, émissions). */
    fun sportEpgKnown(streamId: Int): Pair<Long, List<EpgEntry>>? = synchronized(sportEpgCache) { sportEpgCache[streamId] }
    /** Relit le guide sport du disque (au premier affichage de l'écran Sport). */
    suspend fun loadSportCache() = withContext(Dispatchers.IO) {
        if (synchronized(sportEpgCache) { sportEpgCache.isNotEmpty() }) return@withContext
        val map = runCatching { SportCache.decode(sportFile.readText()) }.getOrNull() ?: return@withContext
        synchronized(sportEpgCache) { map.forEach { (id, v) -> sportEpgCache.putIfAbsent(id, v) } }
    }
    /** Enregistre le guide sport s'il a changé (à la fin de chaque passe de l'écran Sport). */
    suspend fun saveSportCache() = withContext(Dispatchers.IO) {
        if (!sportDirty) return@withContext
        sportDirty = false
        val copy = synchronized(sportEpgCache) { HashMap(sportEpgCache) }
        runCatching { val tmp = java.io.File(sportFile.path + ".tmp"); tmp.writeText(SportCache.encode(copy)); tmp.remplacer(sportFile) }
    }

    /** EPG complet (passé + futur) avec cache de 30 min, pour le guide et le replay. */
    suspend fun fullEpg(streamId: Int): List<EpgEntry> {
        if (DataMode.offline) return emptyList()
        val now = System.currentTimeMillis()
        synchronized(fullEpgCache) { fullEpgCache[streamId]?.let { if (now - it.first < 30 * 60_000) return it.second } }
        val raw = epgGate.withPermit { client?.fullEpg(streamId) } ?: emptyList()
        val list = withContext(Dispatchers.IO) {
            withXmltv(streamId, raw, now / 1000 - 6 * 3600, now / 1000 + 4 * 86400)
        }
        // vide (erreur passagère) : pas gardé 30 min, on redemandera la prochaine fois
        if (list.isNotEmpty()) synchronized(fullEpgCache) { fullEpgCache[streamId] = now to list }
        return list
    }

    private val posterFile get() = java.io.File(cacheRoot ?: java.io.File(System.getProperty("java.io.tmpdir") ?: "/tmp"), "affiches-films.json")
    private val posters: HashMap<Int, String> by lazy {
        HashMap<Int, String>().also { m ->
            runCatching {
                (kotlinx.serialization.json.Json.parseToJsonElement(posterFile.readText()) as kotlinx.serialization.json.JsonObject).forEach { (k, v) ->
                    k.toIntOrNull()?.let { id -> m[id] = (v as kotlinx.serialization.json.JsonPrimitive).content }
                }
            }
        }
    }
    private val posterGate = kotlinx.coroutines.sync.Semaphore(2)
    @Volatile private var postersDirty = 0
    private fun keepPosters(old: Catalog, new: Catalog) {
        val before = old.vod.count { it.icon != null }; val after = new.vod.count { it.icon != null }
        if (before < 100 || after * 2 > before) return
        val oldIcons = old.vod.mapNotNull { v -> v.icon?.let { v.id to it } }.toMap()
        var n = 0
        synchronized(posters) { for (v in new.vod) if (v.icon == null) oldIcons[v.id]?.let { if (posters.put(v.id, it) == null) n++ } }
        runCatching {
            val txt = synchronized(posters) { kotlinx.serialization.json.buildJsonObject { posters.forEach { (k, v) -> put(k.toString(), kotlinx.serialization.json.JsonPrimitive(v)) } }.toString() }
            val tmp = java.io.File(posterFile.path + ".tmp"); tmp.writeText(txt); tmp.remplacer(posterFile)
        }
        runCatching { android.util.Log.i("Lucarne", "mise à jour : affiches de films $after / ${new.vod.size} (avant $before) → $n anciennes adresses gardées") }
    }

    /** Affiche déjà connue d'un film (sans réseau). */
    fun knownPoster(id: Int): String? = synchronized(posters) { posters[id] }
    /** Affiche d'un film depuis sa fiche (réseau, 2 demandes à la fois), gardée sur le disque. */
    suspend fun vodPoster(id: Int): String? {
        knownPoster(id)?.let { return it }
        val p = posterGate.withPermit { knownPoster(id) ?: vodInfo(id)?.poster } ?: return null
        val save = synchronized(posters) { posters[id] = p; ++postersDirty >= 8 }
        if (save) withContext(Dispatchers.IO) {
            val txt = synchronized(posters) { postersDirty = 0
                kotlinx.serialization.json.buildJsonObject { posters.forEach { (k, v) -> put(k.toString(), kotlinx.serialization.json.JsonPrimitive(v)) } }.toString() }
            runCatching { val tmp = java.io.File(posterFile.path + ".tmp"); tmp.writeText(txt); tmp.remplacer(posterFile) }
        }
        return p
    }

    suspend fun vodInfo(id: Int): VodInfo? {
        synchronized(vodInfoCache) { vodInfoCache[id]?.let { return it } }
        if (DataMode.offline) return null
        val info = runCatching { client?.vodInfo(id) }.getOrNull() ?: return null
        synchronized(vodInfoCache) { vodInfoCache[id] = info }
        return info
    }

    /**
     * Épisodes d'une série pour « Nouveaux épisodes » de l'accueil : gardés sur le disque avec la date de
     * modification annoncée par le catalogue. Au démarrage, une série n'est redemandée que si elle a changé (ou après 24 h) ;
     * avant, jusqu'à 15 fiches complètes (100 Ko à 1 Mo chacune) étaient redemandées à chaque ouverture de l'appli.
     */
    suspend fun seriesEpisodes(id: Int, lastModified: Long): Map<Int, List<Episode>>? = withContext(Dispatchers.IO) {
        val f = java.io.File(java.io.File(cacheRoot ?: java.io.File(System.getProperty("java.io.tmpdir") ?: "/tmp"), "episodes"), "$id.json")
        runCatching {
            val o = kotlinx.serialization.json.Json.parseToJsonElement(f.readText()) as kotlinx.serialization.json.JsonObject
            fun p(k: String) = (o[k] as kotlinx.serialization.json.JsonPrimitive).content
            if (p("m").toLong() == lastModified && System.currentTimeMillis() - p("at").toLong() < 24 * 3600_000L) {
                return@withContext (o["e"] as kotlinx.serialization.json.JsonArray).map { a ->
                    val r = a as kotlinx.serialization.json.JsonArray
                    fun s(i: Int) = (r[i] as kotlinx.serialization.json.JsonPrimitive).content
                    Episode(s(0).toInt(), s(3), s(1).toInt(), s(2).toInt(), s(4), null, null, null)
                }.groupBy { it.season }
            }
        }
        val info = seriesInfo(id) ?: return@withContext null
        runCatching {
            f.parentFile?.mkdirs()
            val txt = kotlinx.serialization.json.buildJsonObject {
                put("m", kotlinx.serialization.json.JsonPrimitive(lastModified)); put("at", kotlinx.serialization.json.JsonPrimitive(System.currentTimeMillis()))
                put("e", kotlinx.serialization.json.JsonArray(info.seasons.values.flatten().map { e ->
                    kotlinx.serialization.json.JsonArray(listOf(e.id, e.season, e.number).map { kotlinx.serialization.json.JsonPrimitive(it) } +
                        listOf(kotlinx.serialization.json.JsonPrimitive(e.title), kotlinx.serialization.json.JsonPrimitive(e.ext)))
                }))
            }.toString()
            val tmp = java.io.File(f.path + ".tmp"); tmp.writeText(txt); tmp.remplacer(f)
        }
        info.seasons
    }

    suspend fun seriesInfo(id: Int): SeriesInfo? {
        synchronized(seriesInfoCache) { seriesInfoCache[id]?.let { return it } }
        if (DataMode.offline) return null
        val info = runCatching { client?.seriesInfo(id) }.getOrNull() ?: return null
        synchronized(seriesInfoCache) { seriesInfoCache[id] = info }
        return info
    }
}

/** Rang alphabétique (français, sans tenir compte des accents ni de la casse) de chaque élément. */
internal fun <T> azRank(items: List<T>, title: (T) -> String): java.util.IdentityHashMap<T, Int> {
    // les titres sans accents ni ponctuation se comparent directement ; le comparateur de langue d'Android coûtait des secondes sur un petit boîtier
    val sorted = items.map { it to Search.norm(title(it)) }.sortedBy { it.second }
    return java.util.IdentityHashMap<T, Int>(items.size * 2).also { m -> sorted.forEachIndexed { i, (g, _) -> m[g] = i } }
}

/** Table limitée à [max] entrées, la moins récemment lue sort la première. À protéger par synchronized, comme avant. */
private fun <K, V> lru(max: Int): java.util.LinkedHashMap<K, V> = object : java.util.LinkedHashMap<K, V>(max + 1, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>?) = size > max
}
