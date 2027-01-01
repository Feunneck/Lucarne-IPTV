package io.lucarne.tv.data

object Xmltv {
    const val URL = "https://xmltvfr.fr/xmltv/xmltv_fr.xml.gz"

    /** Une émission : nom de la chaîne (tel que dans le guide XML TV), titre, début et fin (s depuis 1970). */
    data class Prog(val ch: String, val title: String, val start: Long, val stop: Long)

    /** Chaînes gardées : celles qui diffusent du sport (nom normalisé par [TvRights.norm]). */
    private val SPORT = Regex("ligue ?1|bein|canal\\+|eurosport|rmc sport|dazn|equipe|^tf1$|^tmc$|^france [2345]$|^m6$|^w9$|^arte$|^c8$|^nrj ?12$|^gulli$|^6ter$|^tfx$|^cstar$|^cherie 25$|^lci$|^bfm ?tv$|^cnews$|^franceinfo$|sport|^l ?equipe")
    fun keep(name: String) = SPORT.containsMatchIn(TvRights.norm(name))

    private val CH = Regex("""<channel id="([^"]+)">""")
    private val NAME = Regex("""<display-name[^>]*>([^<]*)</display-name>""")
    private val PROG = Regex("""<programme start="(\d{14}) ?([+-]\d{4})?" stop="(\d{14}) ?([+-]\d{4})?" channel="([^"]+)"""")
    private val TITLE = Regex("""<title[^>]*>([^<]*)</title>""")
    private val SUB = Regex("""<sub-title[^>]*>([^<]*)</sub-title>""")

    /** « 20261107185200 » + « +0100 » → secondes depuis 1970 (sans java.time, absent de Fire OS 7). */
    fun time(v: String, tz: String?): Long {
        val c = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC"))
        c.clear()
        c.set(v.substring(0, 4).toInt(), v.substring(4, 6).toInt() - 1, v.substring(6, 8).toInt(), v.substring(8, 10).toInt(), v.substring(10, 12).toInt(), v.substring(12, 14).toInt())
        val off = tz?.let { (if (it[0] == '-') -1 else 1) * (it.substring(1, 3).toInt() * 3600 + it.substring(3, 5).toInt() * 60) } ?: 0
        return c.timeInMillis / 1000 - off
    }

    fun unescape(s: String) = s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'").replace("&amp;", "&")

    /**
     * Lit le guide ligne par ligne : chaînes de sport ([keep]) et leurs émissions entre [from] et [to].
     * Le titre gardé est « titre | sous-titre » (le sous-titre porte souvent l'affiche : « Ligue 1 McDonald's | Auxerre / Paris FC »).
     */
    fun parse(lines: Iterator<String>, from: Long, to: Long): List<Prog> {
        val names = HashMap<String, String>()
        val out = ArrayList<Prog>()
        var chId: String? = null
        var cur: Array<Any?>? = null   // ch, start, stop, title, sub
        while (lines.hasNext()) {
            val l = lines.next()
            if (cur != null) {
                if (cur[3] == null) TITLE.find(l)?.let { cur!![3] = unescape(it.groupValues[1]) }
                if (cur[4] == null) SUB.find(l)?.let { cur!![4] = unescape(it.groupValues[1]) }
                if ("</programme>" in l) {
                    val t = (cur[3] as String?).orEmpty()
                    val sub = cur[4] as String?
                    out += Prog(cur[0] as String, if (sub.isNullOrBlank()) t else "$t | $sub", cur[1] as Long, cur[2] as Long)
                    cur = null
                }
                continue
            }
            if (chId != null) {
                NAME.find(l)?.let { val n = unescape(it.groupValues[1]); if (keep(n)) names[chId!!] = n; chId = null }
                continue
            }
            if (l.contains("<programme ")) {
                val m = PROG.find(l) ?: continue
                val name = names[m.groupValues[5]] ?: continue   // chaîne qui n'est pas du sport : ignorée
                val start = time(m.groupValues[1], m.groupValues[2].ifEmpty { null })
                val stop = time(m.groupValues[3], m.groupValues[4].ifEmpty { null })
                if (stop < from || start > to) continue
                cur = arrayOf(name, start, stop, null, null)
                continue
            }
            if (l.contains("<channel ")) {
                val id = CH.find(l)?.groupValues?.get(1) ?: continue
                chId = id
                // nom sur la même ligne ou la suivante
                NAME.find(l)?.let { val n = unescape(it.groupValues[1]); if (keep(n)) names[id] = n; chId = null }
            }
        }
        return out
    }

    /** Index par heure de début (recherche d'un match : quelques dizaines d'émissions examinées, pas des milliers). */
    class Index(progs: List<Prog>) {
        /** Programme d'une chaîne (nom normalisé par [TvRights.norm]), dans l'ordre. Calculé à la première demande. */
        private val byChannel: Map<String, List<Prog>> by lazy {
            val out = HashMap<String, MutableList<Prog>>()
            for ((name, l) in progs.groupBy { it.ch }) out.getOrPut(TvRights.norm(name)) { ArrayList() } += l
            out.mapValues { (_, l) -> l.sortedBy { it.start } }
        }
        fun channel(normName: String): List<Prog> = byChannel[normName].orEmpty()
        private val byHour = HashMap<Long, MutableList<Pair<Prog, EpgEntry>>>()
        /** Texte normalisé et affiche (« A / B ») de chaque émission, calculés une seule fois. */
        val norm = HashMap<EpgEntry, String>()
        val versus = HashMap<EpgEntry, Pair<String, String>?>()
        init {
            for (p in progs) {
                val e = EpgEntry(p.title, "", p.start, p.stop, false)
                byHour.getOrPut(p.start / 3600) { ArrayList() } += p to e
            }
        }
        /** Prépare les textes (à faire hors du fil de l'interface, une fois). */
        @Volatile private var prepared = false
        @Synchronized fun prepare() {
            if (prepared) return
            for (l in byHour.values) for ((_, e) in l) { norm[e] = Search.norm(e.title); versus[e] = Sport.matchup(e.title.substringAfterLast(" | ")) }
            prepared = true
        }
        val size = progs.size
        /** Émissions qui commencent entre [from] et [to]. */
        fun around(from: Long, to: Long): List<Pair<Prog, EpgEntry>> =
            (from / 3600..to / 3600).flatMap { byHour[it].orEmpty() }.filter { it.first.start in from..to }
    }

    /**
     * Nom de chaîne du guide XML TV → formes possibles du nom chez le fournisseur IPTV (normalisées). Ligue 1+ : le guide dit
     * « Ligue 1+ », « Ligue 1+ 2 » … « Ligue 1+ 10 » ; le fournisseur « MATCH 1 · LIGUE 1+ » … « MATCH 10 · LIGUE 1+ »
     * (10 canaux des deux côtés : MATCH 1 = Ligue 1+, MATCH n = Ligue 1+ n).
     */
    fun providerNames(xmltvName: String): List<String> {
        val n = TvRights.norm(xmltvName)
        Regex("^ligue ?1\\+ ?(\\d+)$").find(n)?.let { return listOf("match ${it.groupValues[1]} ligue 1+", n) }
        if (Regex("^ligue ?1\\+$").matches(n)) return listOf(n, "ligue 1+", "match 1 ligue 1+")
        Regex("^eurosport 360 (\\d+)$").find(n)?.let { return listOf(n) }
        return listOf(n, n.replace("sports", "sport"))
    }
}

/** Téléchargement et cache disque du guide XML TV (sport seulement). Appelé seulement pendant que l'écran Sport est affiché. */
class XmltvGuide(private val dir: java.io.File) {
    private val file get() = java.io.File(dir, "sport-xmltv.json")
    @Volatile private var mem: Pair<Long, Xmltv.Index>? = null
    private val http by lazy {
        Http.shared.newBuilder().connectTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(20, java.util.concurrent.TimeUnit.SECONDS).build()
    }

    /** Ce qui est sur le disque (même ancien), indexé ; null si rien. À appeler hors du fil de l'interface. */
    fun known(): Pair<Long, Xmltv.Index>? {
        mem?.let { return it }
        return synchronized(this) { knownLocked() }
    }

    /** Pour l'écran Sport : l'index avec les textes de recherche de matchs prêts (à appeler hors du fil de l'interface). */
    fun knownPrepared(): Pair<Long, Xmltv.Index>? = known()?.also { it.second.prepare() }

    private fun knownLocked(): Pair<Long, Xmltv.Index>? {
        mem?.let { return it }
        val t0 = System.currentTimeMillis()
        val txt = runCatching { file.readText() }.getOrNull() ?: return null
        val t1 = System.currentTimeMillis()
        val d = runCatching { decode(txt) }.getOrNull() ?: return null
        val t2 = System.currentTimeMillis()
        mem = d.first to Xmltv.Index(d.second)
        android.util.Log.i("LucarneGuide", "guide libre lu : fichier ${txt.length / 1024} Ko, lecture ${t1 - t0} ms, décodage ${t2 - t1} ms, index ${System.currentTimeMillis() - t2} ms, ${d.second.size} émissions")
        return mem
    }

    /** Nouveau guide si le dernier a plus de [maxAgeMs] (12 h) ; renvoie vrai s'il a changé. */
    fun refresh(maxAgeMs: Long = 12 * 3600_000L): Boolean {
        val k = known()
        if (k != null && System.currentTimeMillis() - k.first < maxAgeMs) return false
        // un seul téléchargement à la fois (Sport gardé composé : un retour sur l'onglet relançait un 2e téléchargement)
        if (!busy.compareAndSet(false, true)) return false
        try { return download() } finally { busy.set(false) }
    }

    private val busy = java.util.concurrent.atomic.AtomicBoolean(false)
    /** Vrai pendant un téléchargement. */
    val downloading: Boolean get() = busy.get()

    private fun download(): Boolean {
        // fil de priorité basse : l'interface reste prioritaire pendant la lecture du fichier (≈ 1 million de lignes) ;
        // la priorité est rendue au fil (partagé avec tout le reste des E/S) à la fin
        val old = runCatching { android.os.Process.getThreadPriority(android.os.Process.myTid()) }.getOrDefault(android.os.Process.THREAD_PRIORITY_DEFAULT)
        runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND) }
        try { return downloadInner() } finally { runCatching { android.os.Process.setThreadPriority(old) } }
    }

    private fun downloadInner(): Boolean {
        val now = System.currentTimeMillis() / 1000
        val progs = runCatching {
            http.newCall(okhttp3.Request.Builder().url(Xmltv.URL).header("User-Agent", "Lucarne").build()).execute().use { r ->
                if (r.code != 200) return@use null
                val rd = java.io.BufferedReader(java.io.InputStreamReader(java.util.zip.GZIPInputStream(r.body!!.byteStream()), Charsets.UTF_8), 1 shl 16)
                Xmltv.parse(rd.lineSequence().iterator(), now - 6 * 3600, now + 4 * 86400)
            }
        }.getOrNull() ?: return false
        if (progs.isEmpty()) return false
        val at = System.currentTimeMillis()
        runCatching { val tmp = java.io.File(file.path + ".tmp"); tmp.writeText(encode(at, progs)); tmp.remplacer(file) }
        mem = at to Xmltv.Index(progs)
        return true
    }

    private fun encode(at: Long, l: List<Xmltv.Prog>): String {
        val chans = l.map { it.ch }.distinct()
        val idx = chans.withIndex().associate { it.value to it.index }
        return kotlinx.serialization.json.buildJsonObject {
            put("at", kotlinx.serialization.json.JsonPrimitive(at))
            put("c", kotlinx.serialization.json.JsonArray(chans.map { kotlinx.serialization.json.JsonPrimitive(it) }))
            put("p", kotlinx.serialization.json.JsonArray(l.map { p ->
                kotlinx.serialization.json.JsonArray(listOf(kotlinx.serialization.json.JsonPrimitive(idx[p.ch]), kotlinx.serialization.json.JsonPrimitive(p.title),
                    kotlinx.serialization.json.JsonPrimitive(p.start), kotlinx.serialization.json.JsonPrimitive(p.stop)))
            }))
        }.toString()
    }

    private fun decode(t: String): Pair<Long, List<Xmltv.Prog>> {
        val o = kotlinx.serialization.json.Json.parseToJsonElement(t) as kotlinx.serialization.json.JsonObject
        fun prim(e: kotlinx.serialization.json.JsonElement?) = (e as kotlinx.serialization.json.JsonPrimitive).content
        val at = prim(o["at"]).toLong()
        val chans = (o["c"] as kotlinx.serialization.json.JsonArray).map { prim(it) }
        val progs = (o["p"] as kotlinx.serialization.json.JsonArray).map { a ->
            val r = a as kotlinx.serialization.json.JsonArray
            Xmltv.Prog(chans[prim(r[0]).toInt()], prim(r[1]), prim(r[2]).toLong(), prim(r[3]).toLong())
        }
        return at to progs
    }
}
