package io.lucarne.tv.data

// expressions préparées une fois
private val RX_SEP = Regex("[|/&]+")
private val RX_EMPTY_PAR = Regex("\\(\\s*\\)")
private val RX_NOT_WORD = Regex("[^\\p{L}\\p{N}()+ ]")
private val RX_SPACES = Regex("\\s+")
private val RX_TRAIL = Regex("""[\s\-_:|.]+$""")
private val RX_LEAD = Regex("""^[\s\-_:|.]+""")
private val RX_MULTI_SPACE = Regex("""\s{2,}""")
private val RX_BRACKETS = Regex("""[\[\]\(\)\{\}|]""")
private val RX_DOTS = Regex("""(\s*·\s*)+""")

/**
 * Regroupe les doublons d'un même titre (chaîne, film, série) sous une seule entrée.
 * Exemples de noms à regrouper : "|FR| TF1 FHD+ (Edition Spéciale)", "Avengers : Endgame (MULTI) FHD 2019",
 * "|IMAX UHD| Aquaman (2018)", "Superman (4K) HDR10+ 2025", "Le Charles (FR)"…
 */
object Grouping {
    /** Version des règles de regroupement : à augmenter à chaque changement ici (les regroupements enregistrés sont alors recalculés). */
    /** 4K avant FHD ; fixé au lancement, avant les regroupements. */
    @Volatile var prefer4k = false
    /** Chaînes : la version la plus légère d'abord. */
    @Volatile var eco = false
    /** L'appareil décode-t-il l'AV1 avec sa puce ? Sinon ces versions passent en dernier. */
    @Volatile var av1 = true

    const val RULES = 7

    private val TAGS = listOf(
        "fhd\\+\\+", "fhd\\+", "hd\\+", "4k\\+", "uhd\\+", "4k", "uhd", "2160p", "1080p", "1080i", "720p", "576p", "480p", "fhd", "full hd", "fullhd", "hd", "sd", "hq", "lq",
        "hdr10\\+", "hdr10", "hdr", "dolby vision", "dv", "hevc", "av1", "h265", "h\\.265", "x265", "h264", "h\\.264", "x264", "10bit", "10 bit",
        "multi", "vf", "vff", "vfq", "vfi", "vo", "vost", "vostfr", "vostf", "vosta", "subfrench", "truefrench", "true fr", "french", "fr",
        "eng", "english", "dubbed",
        "bluray", "blu-ray", "brrip", "bdrip", "webrip", "web-dl", "webdl", "hdtv", "dvdrip", "hdrip", "hdlight",
        "low", "bkp", "backup", "remux", "imax", "3d", "extended", "unrated", "director's cut", "atmos", "ddp5\\.1", "5\\.1", "7\\.1", "aac", "ac3", "dts",
    )
    private val QUALITY_RANK = mapOf(
        // FHD en tête, puis 4K, HD, SD
        "4k" to 4, "uhd" to 4, "2160p" to 4, "fhd" to 5, "full hd" to 5, "fullhd" to 5, "1080p" to 5, "1080i" to 5,
        "hd" to 2, "720p" to 2, "hq" to 2, "sd" to 1, "576p" to 1, "480p" to 1, "lq" to 1, "low" to 1,
        "dolby vision" to 4, "hdr10\\+" to 4, "hdr10" to 4, "hdr" to 4,   // un flux HDR / Dolby Vision est en pratique un flux UHD
    )
    private val tagRegex = Regex("(?i)(?<![\\p{L}\\p{N}])(" + TAGS.joinToString("|") + ")(?![\\p{L}\\p{N}])")
    private val yearRegex = Regex("""(?<!\d)(19|20)\d{2}(?!\d)""")
    /** "|FR| ", "FR| ", "FR - ", "FR: " → groupe 1 = code pays */
    private val prefixRegex = Regex("""^\s*\|?\s*([A-Za-z]{2,3})\s*\|\s*|^\s*([A-Z]{2,3})\s*(?:-\s|:)\s*""")   // en majuscules : « Kin : le commencement » n'est pas un pays
    private val bracketsRegex = Regex("""[\[\(\{][^\]\)\}]*[\]\)\}]""")
    private val pipeBlockRegex = Regex("""^\s*\|([^|]{2,20})\|\s*""")      // "|IMAX UHD| Titre"
    private val channelJunk = Regex("""[^\p{L}\p{N}+]+""")
    private val accents = Regex("\\p{M}+")
    private val separatorRegex = Regex("""[▀▄█■●◆═━]|^\s*[#=\-*•_]{2,}""")

    private val catQuality = Regex("(?i)(?<![\\p{L}\\p{N}])(full\\s*hd|fhd\\+*|uhd|4k|hd\\+*|sd|hevc|h265|hdr|low|50\\s*fps)(?![\\p{L}\\p{N}])")

    /** Nom de catégorie sans les mots de qualité : « FR TV FULL HD|4K  (France) » → « fr tv (france) ». */
    fun categoryKey(name: String): String {
        var s = catQuality.replace(name.lowercase(), " ")
        s = s.replace(RX_SEP, " ").replace(RX_EMPTY_PAR, " ")
        s = s.replace(RX_NOT_WORD, " ").replace(RX_SPACES, " ").trim()
        return s.replace("( ", "(").replace(" )", ")")
    }

    /** Même nettoyage en gardant la casse, pour l'affichage. */
    fun categoryTitle(name: String): String {
        var s = catQuality.replace(name, " ")
        s = s.replace(RX_SEP, " ").replace(RX_EMPTY_PAR, " ").replace(RX_SPACES, " ").trim()
        return s.replace("( ", "(").replace(" )", ")")
    }

    private val adult = Regex("""\b(xxx|adultes?|adults?(?! swim)|porn\w*)\b|\+\s*18|18\s*\+""", RegexOption.IGNORE_CASE)
    fun isAdult(cat: String) = adult.containsMatchIn(cat)

    private val french = Regex("^(fr|france|french|francais|francaises?)\\b|\\b(france|francaises?|francais|french|tnt)\\b")
    fun isFrenchCategory(cat: String) = french.containsMatchIn(Search.norm(cat))

    /** Entrées "■ FR ■ CANAL+ ■" : en-têtes décoratifs du fournisseur, pas des chaînes. */
    fun isSeparator(name: String): Boolean = separatorRegex.containsMatchIn(name)

    /** Code pays du préfixe ("FR", "DE"…), ou null. */
    fun country(name: String): String? = prefixRegex.find(name)?.let { (it.groupValues[1].ifBlank { it.groupValues[2] }).uppercase().ifBlank { null } }

    private fun strip(name: String): String {
        var s = prefixRegex.replace(name, "")
        s = pipeBlockRegex.replace(s, " ")
        s = bracketsRegex.replace(s, " ")
        s = tagRegex.replace(s, " ")
        return s
    }

    /** Titre propre, année à part (nulle si le nom n'en a pas). Un titre fait seulement d'une année (« 1917 ») reste un titre. Mêmes règles que l'iPhone. */
    fun title(name: String): Pair<String, Int?> {
        val bare = strip(name)
        fun tidy(t: String) = t.replace(RX_TRAIL, "").replace(RX_LEAD, "").replace(RX_MULTI_SPACE, " ").trim()
        val s = tidy(yearRegex.replace(bare, " "))
        if (s.isNotEmpty()) return s to yearRegex.find(name)?.value?.toInt()
        return tidy(bare).ifEmpty { name.trim() } to null
    }
    fun withYear(title: String, year: Int?) = if (year == null) title else "$title ($year)"
    /** Clé d'un film ou d'une série : sans accents ni ponctuation, année comprise. */
    fun key(name: String, year: Int? = null): String { val (t, y) = title(name); return Search.norm(t) + ((y ?: year)?.let { " $it" } ?: "") }

    /** Nom affiché d'une chaîne, son pays s'il est étranger, et sa clé : « Canal+ » et « Canal » sont deux chaînes. */
    fun channel(name: String): Pair<String, String> {
        val s = strip(name.replace('_', ' ')).replace(RX_TRAIL, "").replace(RX_LEAD, "").replace(RX_MULTI_SPACE, " ").trim().ifEmpty { name.trim() }
        val p = country(name) ?: pipeBlockRegex.find(name)?.groupValues?.get(1)?.trim().orEmpty()
        val k = channelJunk.replace(accents.replace(java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD), ""), " ").trim()
        return (if (p.isEmpty() || p == "FR") s else "$s · $p") to p.lowercase() + "|" + k
    }
    /** Une chaîne étrangère porte son pays : « beIN SPORTS 1 · AR ». */
    fun isFrenchTitle(title: String): Boolean = title.substringAfterLast(" · ", "").let { p -> !(p.length in 2..3 && p.all { it in 'A'..'Z' }) }

    /** Les clés d'avant la 2.4, pour retrouver les épisodes vus et les qualités choisies. */
    private val oldPrefix = Regex("""^\s*\|?\s*([A-Za-z]{2,3})\s*\|\s*|^\s*([A-Za-z]{2,3})\s*[-:]\s*""")
    private val oldJunk = Regex("""[^\p{L}\p{N}]+""")
    fun oldKey(name: String, channel: Boolean): String {
        var s = pipeBlockRegex.replace(oldPrefix.replace(name, ""), " ")
        s = tagRegex.replace(bracketsRegex.replace(s, " "), " ").lowercase()
        s = oldJunk.replace(yearRegex.replace(s, " "), " ").trim()
        val base = yearRegex.find(name)?.value?.let { "$s $it" } ?: s
        val origin = oldPrefix.find(name)?.let { (it.groupValues[1].ifBlank { it.groupValues[2] }).uppercase().ifBlank { null } } ?: pipeBlockRegex.find(name)?.groupValues?.get(1)?.trim()?.lowercase() ?: ""
        return if (channel) "$origin $base".trim() else base
    }

    /** Ce qui distingue une version : « FHD+ · Edition Spéciale », « 4K HDR », « MULTI · FHD » ; à défaut sa qualité, sinon « Standard ». */
    fun label(name: String, category: String?, title: String = title(name).first): String {
        var r = prefixRegex.replace(name, "")
        if (title.isNotBlank()) r = r.replaceFirst(title, " ", ignoreCase = true)
        r = yearRegex.replace(r, " ")
        r = r.replace(RX_BRACKETS, " · ").replace(RX_DOTS, " · ")
        r = r.replace(RX_MULTI_SPACE, " ").trim(' ', '·', '-', ':', '.')
        return r.ifBlank { qualityLabel(name, category) ?: "Standard" }
    }
    private val details = listOf("hdr|dolby vision" to "HDR", "hevc|h\\.?265|x265" to "HEVC", "50\\s*fps" to "50 images/s", "bkp|backup" to "secours", "low" to "léger")
        .map { (r, l) -> Regex("(?i)(?<![\\p{L}\\p{N}])(?:$r)(?![\\p{L}\\p{N}])") to l }
    /** Nom clair d'une qualité, le même pour toutes les chaînes : « Full HD », « 4K · HDR », « HD · secours ». */
    fun clearLabel(name: String, category: String?): String {
        val base = when (weight(name, category)) { 4 -> "4K"; 3 -> "Full HD"; 2 -> "HD"; 1 -> "SD"; else -> "Standard" }
        val plus = plusRegex.find(name.lowercase())?.groupValues?.get(2).orEmpty()
        return (listOf(if (plus.isEmpty()) base else "$base $plus") + details.filter { it.first.containsMatchIn(name) }.map { it.second }).joinToString(" · ")
    }

    /** Score pour trier les variantes : FHD++ > FHD+ > FHD > 4K > HD > SD ; HEVC et VF/MULTI en bonus ; la 4K devant sur un écran 4K. */
    private val qualityRegexes: List<Pair<Regex, Int>> by lazy {
        QUALITY_RANK.map { (k, v) -> Regex("(?<![\\p{L}\\p{N}])$k(?![\\p{L}\\p{N}])") to v }
    }
    private val plusRegex = Regex("(?<![\\p{L}\\p{N}])(fhd|hd|4k|uhd)(\\++)")
    private val codecRegex = Regex("hdr|dolby vision|hevc|h265|h\\.265|x265|imax")
    private val vfRegex = Regex("(?<![\\p{L}\\p{N}])(vf|vff|vfq|french|truefrench|multi)(?![\\p{L}\\p{N}])")
    private val backupRegex = Regex("(?<![\\p{L}\\p{N}])(bkp|backup)(?![\\p{L}\\p{N}])")
    private val av1Regex = Regex("(?<![\\p{L}\\p{N}])av1(?![\\p{L}\\p{N}])")
    private val threeDRegex = Regex("(?<![\\p{L}\\p{N}])3d(?![\\p{L}\\p{N}])")

    private fun quality(t: String): Int {
        var b = 0
        for ((r, v) in qualityRegexes) if (v > b && r.containsMatchIn(t)) b = v
        return b
    }

    /** Poids du flux (débit) : 4K 4 > FHD 3 > HD 2 > SD 1, 0 inconnu. Sert à la qualité automatique, indépendamment de l'ordre d'affichage. */
    fun weight(name: String, category: String?): Int {
        val q = quality(name.lowercase()).takeIf { it > 0 } ?: quality(category?.lowercase() ?: "")
        return when (q) { 5 -> 3; 4 -> 4; else -> q }
    }

    /** Score pour trier les variantes : FHD++ > FHD+ > FHD > 4K > HD > SD ; HEVC et VF/MULTI en bonus ; la 4K devant sur un écran 4K. */
    fun rank(name: String, category: String?): Int {
        val n = name.lowercase()
        val c = category?.lowercase() ?: ""
        val txt = "$n $c"
        val best = (quality(n).takeIf { it > 0 } ?: quality(c)).let { if (prefer4k && it == 4) 6 else it }   // 6 : 4K devant FHD (5)
        var score = best * 10
        plusRegex.find(n)?.let { score += it.groupValues[2].length }
        if (codecRegex.containsMatchIn(txt)) score += 1
        if (vfRegex.containsMatchIn(txt)) score += 5
        if (backupRegex.containsMatchIn(n)) score -= 3   // flux de secours après le principal
        if (!av1 && av1Regex.containsMatchIn(txt)) score -= 60
        if (threeDRegex.containsMatchIn(txt)) score -= 20   // la 3D n'est jamais le meilleur choix par défaut
        return score
    }
    /** [year] : l'année donnée à part par le fournisseur, quand le nom n'en a pas. */
    fun <T> versions(items: List<T>, name: (T) -> String, tmdb: (T) -> Int, year: (T) -> Int? = { null }): Map<String, List<T>> {
        val buckets = LinkedHashMap<String, MutableList<T>>()
        // la clé finit par une année seulement si c'en est une : « 1917 » ou « Blade Runner 2049 » sans date restent des titres
        val years = HashMap<String, String?>(); val titles = HashMap<String, String>()
        for (it in items) {
            val (t, y0) = title(name(it)); val y = y0 ?: year(it); val n = Search.norm(t)
            val k = if (y == null) n else "$n $y"
            if (k !in years) { years[k] = y?.toString(); titles[k] = n } else if (years[k] == null && y != null) years[k] = y.toString()
            buckets.getOrPut(k) { ArrayList() }.add(it)
        }
        val parent = HashMap<String, String>()
        fun find(k: String): String { var x = k; while (true) { val p = parent[x] ?: return x; x = p } }
        fun ids(k: String): Set<Int> = buckets[k].orEmpty().map(tmdb).filter { it > 0 }.toSet()
        fun union(a: String, b: String) { val ra = find(a); val rb = find(b); if (ra != rb) parent[rb] = ra }
        // 1. même identifiant TMDB
        val byTmdb = HashMap<Int, String>()
        // (sauf si les deux années diffèrent : identifiant TMDB erroné chez le fournisseur)
        fun yearOf(k: String) = years[k]
        for ((k, list) in buckets) for (x in list) {
            val id = tmdb(x); if (id <= 0) continue
            val first = byTmdb[id]
            if (first == null) byTmdb[id] = k
            else { val y1 = yearOf(first); val y2 = yearOf(k); if (y1 == null || y2 == null || y1 == y2) union(first, k) }
        }
        // 2. titre sans année → la seule version datée du même titre
        val dated = HashMap<String, MutableList<String>>()
        for (k in buckets.keys) if (years[k] != null) dated.getOrPut(titles.getValue(k)) { ArrayList() }.add(k)
        for (k in buckets.keys) {
            if (years[k] != null) continue
            val cands = dated[k] ?: continue
            if (cands.size != 1) continue
            val a = ids(k); val b = ids(cands[0])
            if (a.isNotEmpty() && b.isNotEmpty() && a.intersect(b).isEmpty()) continue
            union(cands[0], k)
        }
        val out = LinkedHashMap<String, MutableList<T>>()
        for ((k, list) in buckets) out.getOrPut(find(k)) { ArrayList() }.addAll(list)
        return out
    }

    private val langRules = listOf(
        "VOSTFR" to Regex("(?i)(?<![\\p{L}\\p{N}])(vostfr|vostf|vost|subfrench)(?![\\p{L}\\p{N}])"),
        "MULTI" to Regex("(?i)(?<![\\p{L}\\p{N}])multi(?![\\p{L}\\p{N}])"),
        "Français" to Regex("(?i)(?<![\\p{L}\\p{N}])(vf|vff|vfq|vfi|truefrench|true fr|french|fr)(?![\\p{L}\\p{N}])"),
        "Anglais" to Regex("(?i)(?<![\\p{L}\\p{N}])(eng|english|vo|vosta)(?![\\p{L}\\p{N}])"),
    )

    /** Langue d'une version d'après son nom et sa catégorie : « Français », « VOSTFR », « MULTI », « Anglais », ou null. */
    fun language(name: String, category: String?): String? {
        for ((l, r) in langRules) if (r.containsMatchIn(name)) return l
        country(name)?.let { return when (it) { "FR" -> "Français"; "EN", "UK", "US" -> "Anglais"; else -> null } }
        for ((l, r) in langRules) if (category != null && r.containsMatchIn(category)) return l
        return null
    }

    /**
     * Version à lancer par défaut parmi [variants] (déjà triées par qualité). En français, une version MULTI vaut une VF : elle contient
     * les deux, la qualité départage. En version originale, MULTI, VOSTFR et anglais se valent. À langue égale, l'ordre est gardé.
     */
    fun <T> preferredIndex(variants: List<T>, name: (T) -> String, category: (T) -> String?, audioLang: String): Int {
        fun order(l: String?) = if (audioLang == "fr") when (l) { "MULTI", "Français" -> 0; null -> 1; "VOSTFR" -> 2; else -> 3 }
            else when (l) { "MULTI", "VOSTFR", "Anglais" -> 0; null -> 1; else -> 2 }
        return variants.indices.minByOrNull { order(language(name(variants[it]), category(variants[it]))) } ?: 0
    }

    /** Qualité lisible d'une version : « 4K », « FHD », « HD », « SD » ou null. */
    fun qualityLabel(name: String, category: String?): String? = when (weight(name, category)) { 4 -> "4K"; 3 -> "FHD"; 2 -> "HD"; 1 -> "SD"; else -> null }
}

/** Même chaîne en plusieurs qualités / catégories (TF1 SD, HD, FHD, 4K…). */
data class LiveGroup(val key: String, val title: String, val variants: List<LiveChannel>, val categoryIds: Set<String>) {
    val primary: LiveChannel get() = variants.first()
    val icon: String? get() = variants.firstNotNullOfOrNull { it.icon }
    val hasArchive: Boolean get() = variants.any { it.hasArchive }
    /** Le programme est lu sur la version qui garde les rediffusions, souvent une seule des qualités. */
    val epgVariant: LiveChannel get() = variants.firstOrNull { it.epgId != null && it.hasArchive } ?: variants.firstOrNull { it.epgId != null } ?: primary
}

data class VodGroup(val key: String, val title: String, val variants: List<VodItem>, val categoryIds: Set<String>) {
    val primary: VodItem get() = variants.first()
    val added: Long get() = variants.maxOf { it.added }
    val rating: String? get() = variants.firstNotNullOfOrNull { it.rating }
    val icon: String? get() = variants.firstNotNullOfOrNull { it.icon }
    val trailer: String? get() = variants.firstNotNullOfOrNull { it.trailer }
}

data class SeriesGroup(val key: String, val title: String, val variants: List<SeriesItem>, val categoryIds: Set<String>) {
    val primary: SeriesItem get() = variants.first()
    val lastModified: Long get() = variants.maxOf { it.lastModified }
    val rating: String? get() = variants.firstNotNullOfOrNull { it.rating }
    val cover: String? get() = variants.firstNotNullOfOrNull { it.cover }
}
