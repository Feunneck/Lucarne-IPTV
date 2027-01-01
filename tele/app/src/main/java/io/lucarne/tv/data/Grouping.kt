package io.lucarne.tv.data

// expressions préparées une fois
private val RX_SEP = Regex("[|/&]+")
private val RX_EMPTY_PAR = Regex("\\(\\s*\\)")
private val RX_NOT_WORD = Regex("[^\\p{L}\\p{N}()+ ]")
private val RX_SPACES = Regex("\\s+")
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
    /** Les mêmes mots, rangés par première lettre dans l'ordre de la liste (le premier qui convient l'emporte). */
    private val tagsBy: Array<Array<String>?> = arrayOfNulls<Array<String>>(128).also { a ->
        TAGS.map { it.replace("\\", "") }.groupBy { it[0] }.forEach { (c, l) -> a[c.code] = l.toTypedArray() } }
    private fun wordChar(c: Char): Boolean = if (c.code < 128) c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' else when (Character.getType(c).toByte()) {
        Character.UPPERCASE_LETTER, Character.LOWERCASE_LETTER, Character.TITLECASE_LETTER, Character.MODIFIER_LETTER, Character.OTHER_LETTER,
        Character.DECIMAL_DIGIT_NUMBER, Character.LETTER_NUMBER, Character.OTHER_NUMBER -> true
        else -> false }
    private fun low(c: Char) = if (c in 'A'..'Z') c + 32 else c
    private fun at(s: String, i: Int, w: String): Boolean {
        if (i + w.length > s.length) return false
        for (k in w.indices) if (low(s[i + k]) != w[k]) return false
        return true
    }
    /** Le mot [w] (en minuscules) figure-t-il en entier dans [t] ? */
    private fun word(t: String, w: String): Boolean {
        var i = t.indexOf(w)
        while (i >= 0) {
            val e = i + w.length
            if ((i == 0 || !wordChar(t[i - 1])) && (e == t.length || !wordChar(t[e]))) return true
            i = t.indexOf(w, i + 1)
        }
        return false
    }
    /** Remplace chaque mot de qualité par une espace. */
    private fun dropTags(s: String): String {
        var out: StringBuilder? = null; var from = 0; var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c.code < 128 && (i == 0 || !wordChar(s[i - 1]))) {
                val hit = tagsBy[low(c).code]?.firstOrNull { w -> at(s, i, w) && (i + w.length == s.length || !wordChar(s[i + w.length])) }
                if (hit != null) {
                    val o = out ?: StringBuilder(s.length).also { out = it }
                    o.append(s, from, i).append(' '); i += hit.length; from = i; continue
                }
            }
            i++
        }
        return out?.append(s, from, s.length)?.toString() ?: s
    }
    private val yearRegex = Regex("""(?<!\d)(19|20)\d{2}(?!\d)""")
    /** "|FR| ", "FR| ", "FR - ", "FR: " → groupe 1 = code pays */
    private val prefixRegex = Regex("""^\s*\|?\s*([A-Za-z]{2,3})\s*\|\s*|^\s*([A-Z]{2,3})\s*(?:-\s|:)\s*""")   // en majuscules : « Kin : le commencement » n'est pas un pays
    private val bracketsRegex = Regex("""[\[\(\{][^\]\)\}]*[\]\)\}]""")
    private val pipeBlockRegex = Regex("""^\s*\|([^|]{2,20})\|\s*""")      // "|IMAX UHD| Titre"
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
    private val jeunesse = Regex("""\b(enfants?|jeunesse|kids?|child(ren)?|junior|dessins?[ -]anim\p{L}*|cartoons?|famil\w+|disney( ?\+)?|pixar|nickelodeon|anim[eé]s? enfants?|animation)\b""", RegexOption.IGNORE_CASE)
    fun isJeunesse(cat: String) = !isAdult(cat) && jeunesse.containsMatchIn(cat)
    fun isAdult(cat: String) = adult.containsMatchIn(cat)

    private val french = Regex("^(fr|france|french|francais|francaises?)\\b|\\b(france|francaises?|francais|french|tnt)\\b")
    fun isFrenchCategory(cat: String) = french.containsMatchIn(Search.norm(cat))

    /** Entrées "■ FR ■ CANAL+ ■" : en-têtes décoratifs du fournisseur, pas des chaînes. */
    fun isSeparator(name: String): Boolean = separatorRegex.containsMatchIn(name)

    /** Code pays du préfixe ("FR", "DE"…), ou null. */
    fun country(name: String): String? = if (name.none { it == '|' || it == ':' || it == '-' }) null else prefixRegex.find(name)?.let { (it.groupValues[1].ifBlank { it.groupValues[2] }).uppercase().ifBlank { null } }

    // Ces règles passent sur chaque titre du catalogue (des dizaines de milliers) : une expression n'est lancée que si le nom peut lui correspondre.
    private fun strip(name: String): String {
        var s = if (name.any { it == '|' || it == ':' || it == '-' }) prefixRegex.replace(name, "") else name
        if ('|' in s) s = pipeBlockRegex.replace(s, " ")
        if (s.any { it == '(' || it == '[' || it == '{' }) s = bracketsRegex.replace(s, " ")
        return dropTags(s)
    }
    /** Première année écrite dans le nom, seule (« 1998 », pas « 11998 ») : sa position, ou -1. */
    private fun yearAt(s: String, from: Int = 0): Int {
        var i = from
        while (i + 4 <= s.length) {
            val a = s[i]; val b = s[i + 1]
            if ((a == '1' && b == '9' || a == '2' && b == '0') && s[i + 2] in '0'..'9' && s[i + 3] in '0'..'9' &&
                (i == 0 || s[i - 1] !in '0'..'9') && (i + 4 == s.length || s[i + 4] !in '0'..'9')) return i
            i++
        }
        return -1
    }
    private fun dropYears(s: String): String {
        var i = yearAt(s); if (i < 0) return s
        val o = StringBuilder(s.length); var from = 0
        while (i >= 0) { o.append(s, from, i).append(' '); from = i + 4; i = yearAt(s, from) }
        return o.append(s, from, s.length).toString()
    }
    private fun space(c: Char) = c == ' ' || c in '\t'..'\r'
    private fun edge(c: Char) = space(c) || c == '-' || c == '_' || c == ':' || c == '|' || c == '.'
    /** Bords débarrassés des espaces et tirets, espaces doublées réduites à une. */
    private fun tidy(t: String): String {
        var a = 0; var b = t.length
        while (b > 0 && edge(t[b - 1])) b--
        while (a < b && edge(t[a])) a++
        var twice = false
        for (i in a + 1 until b) if (space(t[i]) && space(t[i - 1])) { twice = true; break }
        if (!twice) return t.substring(a, b).trim()
        val o = StringBuilder(b - a); var i = a
        while (i < b) {
            if (space(t[i])) { var j = i + 1; while (j < b && space(t[j])) j++; if (j - i >= 2) o.append(' ') else o.append(t[i]); i = j } else { o.append(t[i]); i++ }
        }
        return o.toString().trim()
    }

    /** Titre propre, année à part (nulle si le nom n'en a pas). Un titre fait seulement d'une année (« 1917 ») reste un titre. Mêmes règles que l'iPhone. */
    fun title(name: String): Pair<String, Int?> {
        val bare = strip(name)
        val s = tidy(dropYears(bare))
        if (s.isNotEmpty()) return s to yearAt(name).let { if (it < 0) null else name.substring(it, it + 4).toInt() }
        return tidy(bare).ifEmpty { name.trim() } to null
    }
    fun withYear(title: String, year: Int?) = if (year == null) title else "$title ($year)"
    /** Clé d'un film ou d'une série : sans accents ni ponctuation, année comprise. */
    fun key(name: String, year: Int? = null): String { val (t, y) = title(name); return Search.norm(t) + ((y ?: year)?.let { " $it" } ?: "") }

    /** Nom affiché d'une chaîne, son pays s'il est étranger, et sa clé : « Canal+ » et « Canal » sont deux chaînes. */
    fun channel(name: String): Pair<String, String> {
        val s = tidy(strip(name.replace('_', ' '))).ifEmpty { name.trim() }
        val p = country(name) ?: (if ('|' in name) pipeBlockRegex.find(name) else null)?.groupValues?.get(1)?.trim().orEmpty()
        val k = Search.fold(s, keepPlus = true)
        return (if (p.isEmpty() || p == "FR") s else "$s · $p") to p.lowercase() + "|" + k
    }
    /** Une chaîne étrangère porte son pays : « beIN SPORTS 1 · AR ». */
    fun isFrenchTitle(title: String): Boolean = title.substringAfterLast(" · ", "").let { p -> !(p.length in 2..3 && p.all { it in 'A'..'Z' }) }

    /** Les clés d'avant la 2.4, pour retrouver les épisodes vus et les qualités choisies. */
    private val oldPrefix = Regex("""^\s*\|?\s*([A-Za-z]{2,3})\s*\|\s*|^\s*([A-Za-z]{2,3})\s*[-:]\s*""")
    private val oldJunk = Regex("""[^\p{L}\p{N}]+""")
    fun oldKey(name: String, channel: Boolean): String {
        var s = pipeBlockRegex.replace(oldPrefix.replace(name, ""), " ")
        s = dropTags(bracketsRegex.replace(s, " ")).lowercase()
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
    private val qualityWords: Array<Pair<String, Int>> = QUALITY_RANK.map { (k, v) -> k.replace("\\", "") to v }.sortedByDescending { it.second }.toTypedArray()
    private val plusRegex = Regex("(?<![\\p{L}\\p{N}])(fhd|hd|4k|uhd)(\\++)")
    private val codecWords = arrayOf("hdr", "dolby vision", "hevc", "h265", "h.265", "x265", "imax")
    private val vfWords = arrayOf("vf", "vff", "vfq", "french", "truefrench", "multi")

    // du meilleur au moins bon : le premier mot trouvé suffit
    private fun quality(t: String): Int { for ((w, v) in qualityWords) if (word(t, w)) return v; return 0 }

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
        if ('+' in n) plusRegex.find(n)?.let { score += it.groupValues[2].length }
        if (codecWords.any { it in txt }) score += 1
        if (vfWords.any { word(txt, it) }) score += 5
        if ((word(n, "bkp") || word(n, "backup"))) score -= 3   // flux de secours après le principal
        if (!av1 && word(txt, "av1")) score -= 60
        if (word(txt, "3d")) score -= 20   // la 3D n'est jamais le meilleur choix par défaut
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
