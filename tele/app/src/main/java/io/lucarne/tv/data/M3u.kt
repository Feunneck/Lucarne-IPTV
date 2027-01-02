package io.lucarne.tv.data

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.InputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Les listes M3U sans compte Xtream. La liste est gardée telle quelle sur l'appareil, puis traduite dans les mêmes
 * fichiers que ceux d'un serveur Xtream : tout le reste de l'appli n'a pas à savoir d'où vient le catalogue.
 */
object M3u {
    const val UTILISATEUR = "#m3u"
    /** Dossier privé des listes (jamais sauvegardé : les adresses valent des identifiants). Posé au démarrage. */
    @Volatile var dossier: File = File(System.getProperty("java.io.tmpdir") ?: "/tmp", "lucarne-m3u")

    fun est(a: Account?) = a?.user?.startsWith(UTILISATEUR) == true
    /** Adresses sans extension qui se sont révélées être des listes HLS : le lecteur doit le savoir d'avance. */
    val hls: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    fun sansExtension(u: String) = u.substringBefore('?').substringAfterLast('/').let { '.' !in it || it.substringAfterLast('.').length !in 2..5 }
    /** L'adresse de la liste va avec le guide dans le champ chiffré ; l'hôte affiché n'en dit rien. */
    fun compte(liste: String, guide: String, nom: String): Account {
        val h = hote(liste) ?: "liste"
        val m = PhoneProtocol.hash(liste).take(10)
        return Account("m3u://$h/$m", "$UTILISATEUR-$m", liste + "\n" + guide, nom.ifBlank { "Liste M3U" })
    }
    fun liste(a: Account) = a.pass.substringBefore('\n')
    fun guide(a: Account) = a.pass.substringAfter('\n', "")

    /** Une adresse web entière. Celle d'un guide porte souvent un utilisateur et un mot de passe. */
    fun web(s: String) = s.trim().let { (it.startsWith("http://", true) || it.startsWith("https://", true)) && hote(it) != null }
    /** Le nom du serveur, même quand il porte un _ ou que la suite contient des accolades : java.net.URI les refuse, l'iPhone les accepte. */
    fun hote(s: String): String? = s.substringBefore('|').toHttpUrlOrNull()?.host?.ifBlank { null }

    /** Une adresse web qui n'est pas un compte Xtream déguisé. */
    fun lien(s: String): String? = s.trim().takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }?.takeIf { LoginLink.read(it) == null && hote(it) != null }

    /** L'adresse ressemble-t-elle à une liste, plutôt qu'à un serveur ? Le formulaire s'y adapte pendant la saisie. */
    fun fichier(s: String) = lien(s) != null && s.substringBefore('|').lowercase().let { it.contains(".m3u") || it.contains("type=m3u") || it.contains("/playlist") }

    enum class Genre { DIRECT, FILM, EPISODE }
    class Entree(val nom: String, val url: String, val groupe: String, val logo: String?, val epg: String?, val rattrapage: String?, val source: String?, val genre: Genre, val serie: String, val saison: Int, val numero: Int) {
        val id get() = numeroDe(url.substringBefore('|'))
        val ext get() = url.substringBefore('|').substringBefore('?').substringAfterLast('/').substringAfterLast('.', "").lowercase().takeIf { it.length in 2..4 } ?: "mp4"
    }
    /** Le même numéro d'une mise à jour à l'autre : favoris et reprises tiennent. */
    fun numeroDe(s: String): Int { var h = -0x7ee3623b; for (c in s) { h = h xor c.code; h *= 16777619 }; h = h xor (h ushr 15); return (h and 0x7fffffff).coerceAtLeast(1) }

    private val ATTRIBUT = Regex("""([A-Za-z0-9_-]+)="([^"]*)"""")
    private val EPISODE = Regex("""^(.*?)[\s._-]*\bS(\d{1,2})[\s._-]*E(\d{1,4})\b""", RegexOption.IGNORE_CASE)
    private val EPISODE_X = Regex("""^(.*?)[\s._-]+(\d{1,2})x(\d{1,3})\b""", RegexOption.IGNORE_CASE)
    private val VIDEOS = setOf("mp4", "mkv", "avi", "mov", "m4v", "wmv", "flv", "mpg", "mpeg", "webm")

    fun attributs(l: String): Map<String, String> = ATTRIBUT.findAll(l).associate { it.groupValues[1].lowercase() to it.groupValues[2].trim() }
    /** Le nom suit la virgule qui ferme les attributs ; une virgule entre guillemets n'en est pas une. */
    fun nom(l: String): String { var g = false; for (i in l.indices) { if (l[i] == '"') g = !g else if (l[i] == ',' && !g) return l.substring(i + 1).trim() }; return "" }

    fun entree(info: String, url: String, groupe: String?): Entree {
        val a = attributs(info); val n = nom(info).ifBlank { a["tvg-name"].orEmpty() }.ifBlank { url.substringAfterLast('/') }
        val chemin = url.substringBefore('|').substringBefore('?').lowercase(); val ext = chemin.substringAfterLast('/').substringAfterLast('.', "")
        val fichier = ext in VIDEOS || "/movie/" in chemin || "/series/" in chemin
        val m = if (fichier) EPISODE.find(n) ?: EPISODE_X.find(n) else null
        val genre = if (m != null) Genre.EPISODE else if (fichier) Genre.FILM else Genre.DIRECT
        val g = a["group-title"]?.ifBlank { null } ?: groupe ?: if (genre == Genre.DIRECT) "Chaînes" else if (genre == Genre.FILM) "Films" else "Séries"
        return Entree(n, url, g.substringBefore(';').trim(), (a["tvg-logo"] ?: a["logo"])?.takeIf { it.startsWith("http", true) }, a["tvg-id"]?.ifBlank { null } ?: a["tvg-name"]?.ifBlank { null },
            (a["catchup"] ?: a["catchup-type"] ?: a["timeshift"]?.takeIf { (it.toIntOrNull() ?: 0) > 0 }?.let { "shift" })?.lowercase()?.takeIf { it != "none" && it != "0" }, a["catchup-source"]?.ifBlank { null },
            genre, m?.groupValues?.get(1)?.trim(' ', '-', '.', '_')?.ifBlank { null } ?: if (genre == Genre.EPISODE) g else "", m?.groupValues?.get(2)?.toIntOrNull() ?: 0, m?.groupValues?.get(3)?.toIntOrNull() ?: 0)
    }

    /** Lit une liste ligne à ligne : cent mille titres ne tiennent pas en mémoire sur une télé. Rend les guides annoncés en tête. */
    fun lire(entree: InputStream, f: (Entree) -> Unit): List<String> {
        val guides = ArrayList<String>(); var info: String? = null; var groupe: String? = null; var vue = false
        entree.bufferedReader(Charsets.UTF_8).useLines { l -> for (brut in l) {
            val s = brut.trim().removePrefix("\uFEFF"); if (s.isEmpty()) continue
            if (s.startsWith("#EXTM3U", true)) { vue = true; attributs(s).let { a -> (a["url-tvg"] ?: a["x-tvg-url"] ?: a["tvg-url"])?.split(',')?.map(String::trim)?.filterTo(guides) { it.startsWith("http", true) } } }
            else if (s.startsWith("#EXTINF", true)) { info = s; groupe = null; vue = true }
            else if (s.startsWith("#EXTGRP:", true)) groupe = s.substring(8).trim().ifBlank { null }
            else if (s[0] != '#') { val i = info; info = null; if ("://" in s) f(entree(i ?: "#EXTINF:-1,", s, groupe)) else if (!vue) throw XtreamException("Ce lien ne contient pas de liste M3U") }
        } }
        if (!vue) throw XtreamException("Ce lien ne contient pas de liste M3U")
        return guides
    }

    /** L'adresse d'une rediffusion, selon ce que la liste annonce ; null si la chaîne n'en a pas. */
    fun rediffusion(e: Entree, debut: Long, dureeMin: Int, maintenant: Long = System.currentTimeMillis() / 1000): String? {
        val t = e.rattrapage ?: return null; val fin = debut + dureeMin * 60L
        fun remplir(s: String): String {
            val z = java.time.Instant.ofEpochSecond(debut).atZone(java.time.ZoneOffset.UTC); fun d(n: Int, l: Int) = "$n".padStart(l, '0')
            var r = s
            for ((k, v) in listOf("utc" to debut, "start" to debut, "utcend" to fin, "end" to fin, "lutc" to maintenant, "now" to maintenant, "timestamp" to maintenant, "duration" to dureeMin * 60L, "offset" to maintenant - debut)) r = r.replace("\${$k}", "$v").replace("{$k}", "$v")
            for ((k, v) in listOf("Y" to d(z.year, 4), "m" to d(z.monthValue, 2), "d" to d(z.dayOfMonth, 2), "H" to d(z.hour, 2), "M" to d(z.minute, 2), "S" to d(z.second, 2))) r = r.replace("{$k}", v)
            return Regex("""\$?\{duration:(\d+)\}""").replace(r) { "${dureeMin * 60L / maxOf(1, it.groupValues[1].toLong())}" }
        }
        val u = e.url.substringBefore('|'); val s = e.source
        return when {
            s != null -> if (s.startsWith("http", true)) remplir(s) else u + remplir(s)
            t.startsWith("flussonic") || t == "fs" -> Regex("""/(video|index|mono)?[^/]*\.m3u8""").let { r -> if (r.containsMatchIn(u)) r.replace(u) { "/archive-$debut-${dureeMin * 60}.m3u8" } else u.substringBeforeLast('/') + "/archive-$debut-${dureeMin * 60}.ts" }
            t == "xc" -> Regex("""^(https?://[^/]+)/(?:live/)?([^/]+)/([^/]+)/(\d+)(?:\.(\w+))?$""").find(u)?.let { m -> val (h, a, b, n, x) = m.destructured; val z = java.time.Instant.ofEpochSecond(debut).atZone(java.time.ZoneId.systemDefault()).format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd:HH-mm", java.util.Locale.US)); "$h/timeshift/$a/$b/$dureeMin/$z/$n.${x.ifBlank { "ts" }}" }
            else -> u + (if ('?' in u) "&" else "?") + "utc=$debut&lutc=$maintenant"
        }
    }

    // ---------- une liste rangée sur l'appareil ----------
    class Rangee(private val compte: Account) {
        private val dir get() = File(dossier, compte.key.hashCode().toUInt().toString(16)).also { it.mkdirs() }
        private val brut get() = File(dir, "liste.gz")
        private val http by lazy { Http.shared.newBuilder().connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS).readTimeout(60, java.util.concurrent.TimeUnit.SECONDS).build() }
        private fun demander(u: String) = okhttp3.Request.Builder().url(u.substringBefore('|')).header("User-Agent", XtreamClient.USER_AGENT).build()
        private fun ouvrir(s: InputStream): InputStream { val b = s.buffered(1 shl 16); b.mark(2); val gz = b.read() == 0x1f && b.read() == 0x8b; b.reset(); return if (gz) GZIPInputStream(b, 1 shl 16) else b }

        /** Le début de la liste suffit à savoir si l'adresse est bonne. */
        fun verifier() { http.newCall(demander(liste(compte))).execute().use { r -> if (!r.isSuccessful) throw XtreamException(XtreamClient.httpError(r.code))
            val t = ouvrir(r.body!!.byteStream()).let { s -> val b = ByteArray(8192); var n = 0; while (n < b.size) { val k = s.read(b, n, b.size - n); if (k < 0) break; n += k }; String(b, 0, n) }
            if ("#EXTINF" !in t && "#EXTM3U" !in t) throw XtreamException("Ce lien ne contient pas de liste M3U") } }

        /** Télécharge la liste une fois pour les six parties du catalogue, et la traduit. */
        @Synchronized fun preparer(force: Boolean, recu: (Long) -> Unit = {}) {
            if (!force && File(dir, "live.gz").exists() || File(dir, "live.gz").let { it.exists() && System.currentTimeMillis() - it.lastModified() < 120_000 }) return
            val neuf = File(dir, "liste.new")
            http.newCall(demander(liste(compte))).execute().use { r ->
                if (!r.isSuccessful) throw XtreamException(XtreamClient.httpError(r.code))
                GZIPOutputStream(neuf.outputStream().buffered(1 shl 16), 1 shl 16).use { o -> ouvrir(r.body!!.byteStream()).use { i -> val b = ByteArray(1 shl 16); var t = 0L; while (true) { val n = i.read(b); if (n < 0) break; o.write(b, 0, n); t += n; recu(t) } } }
            }
            traduire(neuf); neuf.remplacer(brut)
        }

        private class Parties(dir: File, noms: List<String>) { val f = noms.associateWith { File(dir, "$it.gz.new") }; val o = f.mapValues { (_, x) -> GZIPOutputStream(x.outputStream().buffered(1 shl 16), 1 shl 16).bufferedWriter() }; val n = HashMap<String, Int>()
            fun ajouter(p: String, s: String) { val w = o.getValue(p); w.write(if (n.merge(p, 1, Int::plus) == 1) "[" else ","); w.write(s) }
            fun fermer() { o.forEach { (p, w) -> w.write(if ((n[p] ?: 0) == 0) "[]" else "]"); w.close() } } }
        private fun q(s: String?) = if (s == null) "null" else kotlinx.serialization.json.JsonPrimitive(s).toString()

        private fun traduire(f: File) {
            val p = Parties(dir, listOf("live_cat", "vod_cat", "series_cat", "live", "vod", "series")); val cats = HashMap<String, MutableMap<String, Int>>(); val series = LinkedHashMap<String, Array<String?>>(); val vus = HashSet<Int>(); var rang = 0
            val fiches = File(dir, "adresses.new"); val sortie = DataOutputStream(java.io.BufferedOutputStream(fiches.outputStream(), 1 shl 16)); var index = LongArray(4096); var nb = 0
            fun noter(e: Entree, id: Int) { if (nb == index.size) index = index.copyOf(nb * 2); index[nb++] = id.toLong() shl 32 or (sortie.size().toLong() and 0xffffffffL)
                for (x in listOf(e.url.substringBefore('|'), e.nom.take(300), e.epg.orEmpty(), e.rattrapage.orEmpty(), e.source.orEmpty())) sortie.writeUTF(x.take(8000)) }
            fun cat(k: String, g: String) = cats.getOrPut(k) { LinkedHashMap() }.getOrPut(g) { numeroDe("$k:$g") }
            val ids = HashSet<String>()
            val guides = lire(GZIPInputStream(f.inputStream(), 1 shl 16)) { e -> when (e.genre) {
                Genre.DIRECT -> if (vus.add(e.id)) { noter(e, e.id); e.epg?.let { ids += cleGuide(it) }; ids += cleGuide(e.nom); p.ajouter("live", """{"stream_id":${e.id},"num":${++rang},"name":${q(e.nom)},"stream_icon":${q(e.logo)},"epg_channel_id":${q(e.epg ?: e.nom)},"category_id":"${cat("live_cat", e.groupe)}","tv_archive":${if (e.rattrapage != null) 1 else 0}}""") }
                Genre.FILM -> if (vus.add(e.id)) { noter(e, e.id); p.ajouter("vod", """{"stream_id":${e.id},"name":${q(e.nom)},"stream_icon":${q(e.logo)},"category_id":"${cat("vod_cat", e.groupe)}","container_extension":${q(e.ext)}}""") }
                Genre.EPISODE -> { if (vus.add(e.id)) noter(e, e.id); val k = e.groupe + "\u0000" + e.serie.lowercase(); val x = series[k]; if (x == null) series[k] = arrayOf(e.serie, e.logo, "${cat("series_cat", e.groupe)}") else if (x[1] == null) x[1] = e.logo }
            } }
            for ((k, s) in series) p.ajouter("series", """{"series_id":${numeroDe(k)},"name":${q(s[0])},"cover":${q(s[1])},"category_id":"${s[2]}"}""")
            for ((k, l) in cats) for ((g, n) in l) p.ajouter(k, """{"category_id":"$n","category_name":${q(g)}}""")
            sortie.close(); java.util.Arrays.sort(index, 0, nb); DataOutputStream(java.io.BufferedOutputStream(File(dir, "index.new").outputStream())).use { o -> for (i in 0 until nb) o.writeLong(index[i]) }
            synchronized(verrou) { fiches.remplacer(File(dir, "adresses.bin")); File(dir, "index.new").remplacer(File(dir, "index.bin")); index0 = null }
            p.fermer(); p.f.forEach { (n, x) -> x.remplacer(File(dir, "$n.gz")) }
            File(dir, "guides.txt").writeText((listOf(guide(compte)) + guides).filter { it.isNotBlank() }.distinct().joinToString("\n")); File(dir, "chaines.txt").writeText(ids.joinToString("\n"))
        }
        fun partie(action: String): File { preparer(false); return File(dir, when (action) { "get_live_categories" -> "live_cat"; "get_vod_categories" -> "vod_cat"; "get_series_categories" -> "series_cat"; "get_live_streams" -> "live"; "get_vod_streams" -> "vod"; else -> "series" } + ".gz") }

        // ---- adresses de lecture ----
        /** Une table triée sur le disque : l'adresse d'un titre se trouve en une lecture, sans garder cent mille liens en mémoire. */
        private val verrou = Any(); private var index0: LongArray? = null
        private fun parcourir(f: (Entree) -> Unit) { if (brut.exists()) runCatching { lire(GZIPInputStream(brut.inputStream(), 1 shl 16), f) } }
        fun chaine(id: Int): Entree? = synchronized(verrou) { runCatching {
            val t = index0 ?: File(dir, "index.bin").readBytes().let { b -> LongArray(b.size / 8).also { java.nio.ByteBuffer.wrap(b).asLongBuffer().get(it) } }.also { index0 = it }
            var i = java.util.Arrays.binarySearch(t, id.toLong() shl 32); if (i < 0) i = -i - 1
            if (i >= t.size || (t[i] shr 32).toInt() != id) null else java.io.RandomAccessFile(File(dir, "adresses.bin"), "r").use { f -> f.seek(t[i] and 0xffffffffL); val u = f.readUTF(); val n = f.readUTF(); val g = f.readUTF(); val r = f.readUTF(); val s = f.readUTF()
                Entree(n, u, "", null, g.ifEmpty { null }, r.ifEmpty { null }, s.ifEmpty { null }, Genre.DIRECT, "", 0, 0) }
        }.getOrNull() }
        fun adresse(id: Int): String = chaine(id)?.url ?: "https://localhost/introuvable"

        /** La fiche d'une série, dans la forme d'un serveur Xtream. */
        fun serie(id: Int): String { val s = sortedMapOf<Int, MutableList<String>>(); val vus = HashSet<Int>()
            parcourir { e -> if (e.genre == Genre.EPISODE && numeroDe(e.groupe + "\u0000" + e.serie.lowercase()) == id && vus.add(e.id)) { s.getOrPut(e.saison) { ArrayList() } += """{"id":"${e.id}","title":${q(e.nom)},"season":${e.saison},"episode_num":${e.numero},"container_extension":${q(e.ext)},"info":{"movie_image":${q(e.logo)}}}""" } }
            return """{"info":{},"episodes":{${s.entries.joinToString(",") { (k, l) -> "\"$k\":[${l.joinToString(",")}]" }}}}""" }

        // ---- guide XMLTV ----
        private val guideFichier get() = File(dir, "guide.bin"); @Volatile private var index: Pair<Long, Map<String, IntArray>>? = null; private val travail = java.util.concurrent.atomic.AtomicBoolean(false)
        val guideEnCours get() = travail.get()
        /** Le programme d'une chaîne ; le premier guide se télécharge ici, les suivants en coulisse toutes les douze heures. */
        fun programme(id: Int): List<EpgEntry> {
            val c = chaine(id) ?: return emptyList(); val age = System.currentTimeMillis() - guideFichier.lastModified()
            if (!guideFichier.exists() || age > 12 * 3600_000L) { Thread { runCatching { actualiserGuide() } }.apply { priority = Thread.MIN_PRIORITY; isDaemon = true }.start()
                if (!guideFichier.exists()) { var n = 0; do { Thread.sleep(250) } while (travail.get() && n++ < 80 && !guideFichier.exists()); if (!guideFichier.exists() && travail.get()) throw XtreamException("Guide en cours de téléchargement") } }
            val i = lireIndex() ?: return emptyList(); val p = (c.epg?.let { i[cleGuide(it)] } ?: i[cleGuide(c.nom)]) ?: return emptyList()
            return runCatching { java.io.RandomAccessFile(guideFichier, "r").use { f -> f.seek(p[0].toLong()); val b = ByteArray(p[1]); f.readFully(b); DataInputStream(b.inputStream()).let { d -> val l = ArrayList<EpgEntry>(); while (d.available() > 0) { val s = d.readInt().toLong(); val e = d.readInt().toLong(); l += EpgEntry(d.readUTF(), d.readUTF(), s, e, c.rattrapage != null && s < System.currentTimeMillis() / 1000) }; l } } }.getOrDefault(emptyList()).sortedBy { it.start }.let(EpgClean::dedupe)
        }
        private fun lireIndex(): Map<String, IntArray>? { val t = guideFichier.lastModified(); index?.let { if (it.first == t) return it.second }
            return runCatching { java.io.RandomAccessFile(guideFichier, "r").use { f -> f.seek(f.length() - 4); val n = f.readInt(); f.seek(f.length() - 4 - n); val b = ByteArray(n); f.readFully(b); val d = DataInputStream(b.inputStream()); HashMap<String, IntArray>().also { m -> while (d.available() > 0) m[d.readUTF()] = intArrayOf(d.readInt(), d.readInt()) } } }.getOrNull()?.also { index = t to it } }
        fun actualiserGuide() {
            if (!travail.compareAndSet(false, true)) return
            try {
                val voulues = File(dir, "chaines.txt").takeIf { it.exists() }?.readLines()?.toHashSet() ?: return; val m = HashMap<String, ByteArrayOutputStream>(); val now = System.currentTimeMillis() / 1000
                for (u in File(dir, "guides.txt").takeIf { it.exists() }?.readLines().orEmpty().filter { it.isNotBlank() }.take(4)) runCatching { http.newCall(demander(u)).execute().use { r -> if (r.isSuccessful) lireGuide(ouvrir(r.body!!.byteStream()), voulues, now - 3 * 86_400, now + 4 * 86_400, m) } }
                val tmp = File(dir, "guide.new"); val idx = ByteArrayOutputStream(); val di = DataOutputStream(idx); var pos = 0
                DataOutputStream(tmp.outputStream().buffered(1 shl 16)).use { o -> for ((k, b) in m) { o.write(b.toByteArray()); di.writeUTF(k); di.writeInt(pos); di.writeInt(b.size()); pos += b.size() }; o.write(idx.toByteArray()); o.writeInt(idx.size()) }
                // un guide injoignable ne remplace pas celui qu'on a
                if (m.isNotEmpty() || !guideFichier.exists()) tmp.remplacer(guideFichier) else tmp.delete()
            } finally { travail.set(false) }
        }
    }
    fun cleGuide(s: String) = Search.norm(s).filter(Char::isLetterOrDigit)

    /** Lit un guide XMLTV en flux et ne garde que les chaînes de la liste, sur la période utile. */
    fun lireGuide(s: InputStream, voulues: Set<String>, de: Long, a: Long, dans: HashMap<String, ByteArrayOutputStream>) {
        val noms = HashMap<String, MutableList<String>>()   // identifiant du guide → clés de la liste
        val f = javax.xml.parsers.SAXParserFactory.newInstance()
        f.newSAXParser().parse(org.xml.sax.InputSource(s), object : org.xml.sax.helpers.DefaultHandler() {
            private val t = StringBuilder(); private var id = ""; private var cles: List<String>? = null; private var debut = 0L; private var fin = 0L; private var titre = ""; private var texte = ""; private var lit = false
            override fun resolveEntity(p: String?, q: String?) = org.xml.sax.InputSource(java.io.StringReader(""))   // la DTD ne se télécharge pas
            private fun heure(v: String?): Long = v?.let { runCatching { Xmltv.time(it.take(14).padEnd(14, '0'), it.substring(14).trim().takeIf { z -> z.length == 5 }) }.getOrNull() } ?: 0
            override fun startElement(u: String?, l: String?, n: String, x: org.xml.sax.Attributes) { t.setLength(0); lit = false; when (n) {
                "channel" -> { id = x.getValue("id").orEmpty(); cleGuide(id).let { if (it in voulues) noms.getOrPut(id) { ArrayList() } += it } }
                "display-name" -> lit = true
                "programme" -> { val c = x.getValue("channel").orEmpty(); cles = noms[c] ?: cleGuide(c).takeIf { it in voulues }?.let { listOf(it) }; debut = heure(x.getValue("start")); fin = heure(x.getValue("stop")); titre = ""; texte = ""; if (fin < de || debut > a || debut == 0L || fin <= debut) cles = null }
                "title", "desc", "sub-title" -> lit = cles != null
            } }
            override fun characters(c: CharArray, d: Int, n: Int) { if (lit && t.length < 600) t.append(c, d, n) }
            override fun endElement(u: String?, l: String?, n: String) { when (n) {
                "display-name" -> cleGuide(t.toString()).let { if (it in voulues) noms.getOrPut(id) { ArrayList() }.let { l -> if (it !in l) l += it } }
                "title" -> if (titre.isEmpty()) titre = t.toString().trim()
                "sub-title" -> if (texte.isEmpty()) texte = t.toString().trim()
                "desc" -> t.toString().trim().let { if (it.isNotEmpty()) texte = it.take(400) }
                "programme" -> cles?.let { l -> if (titre.isNotEmpty()) for (k in l) DataOutputStream(dans.getOrPut(k) { ByteArrayOutputStream(2048) }).let { o -> o.writeInt(debut.toInt()); o.writeInt(fin.toInt()); o.writeUTF(titre.take(300)); o.writeUTF(texte) } }
            }; lit = false }
        })
    }
}
