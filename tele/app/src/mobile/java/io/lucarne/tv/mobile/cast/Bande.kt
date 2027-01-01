package io.lucarne.tv.mobile.cast

import java.io.File
import java.io.RandomAccessFile
import java.util.Locale
import kotlin.math.ceil

/** Une émission enregistrée (flux TS), présentée à la télé comme une vidéo HLS : on coupe sur des images complètes, sans rien convertir. */
class Bande private constructor(private val f: File, private val tete: ByteArray, private val l: List<Morceau>) {
    class Morceau(val debut: Long, val taille: Int, val duree: Double)
    val duree get() = l.sumOf { it.duree }
    val nombre get() = l.size
    fun liste() = buildString {
        append("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:${ceil(l.maxOf { it.duree }).toInt()}\n#EXT-X-MEDIA-SEQUENCE:0\n#EXT-X-PLAYLIST-TYPE:VOD\n")
        l.forEachIndexed { i, m -> append(String.format(Locale.ROOT, "#EXTINF:%.3f,\n%d.ts\n", m.duree, i)) }; append("#EXT-X-ENDLIST\n")
    }
    fun morceau(i: Int): ByteArray? = l.getOrNull(i)?.let { m -> runCatching { val b = tete.copyOf(tete.size + m.taille); RandomAccessFile(f, "r").use { it.seek(m.debut); it.readFully(b, tete.size, m.taille) }; b }.getOrNull() }

    companion object {
        /** Parcourt le fichier une fois. Les tables du flux (PAT, PMT) sont remises devant chaque morceau. */
        fun lire(f: File, cible: Double = 6.0): Bande? {
            val c = Coupeur(cible); val coupes = ArrayList<Pair<Long, Long>>(); var pos = 0L
            f.inputStream().buffered(1 shl 20).use { e -> val b = ByteArray(1 shl 16); while (true) { val k = e.read(b); if (k < 0) break; c.lire(b, k) { _, o, coupe -> if (coupe) coupes.add(o to c.pts); pos = o + Coupeur.P } } }
            val tete = c.tete ?: return null; if (coupes.isEmpty()) return null
            val l = coupes.mapIndexed { i, (o, t) -> val fin = coupes.getOrNull(i + 1); val d = Coupeur.ecart(t, fin?.second ?: c.pts); Morceau(o, ((fin?.first ?: pos) - o).coerceAtMost(Int.MAX_VALUE.toLong() / 2).toInt(), if (d in 0.1..60.0) d else cible) }
            return Bande(f, tete, l)
        }
    }
}

/** Lit un flux TS paquet par paquet et dit où l'on peut le couper : sur une image complète, au moins [cible] secondes après la coupe d'avant. */
class Coupeur(private val cible: Double) {
    private var pmt = -1; private var video = -1; private var hevc = false; private var pat: ByteArray? = null; private var table: ByteArray? = null
    private val p = ByteArray(P); private var n = 0; private var pos = 0L; private var derniere = -1L
    /** Heure de la dernière image vue, en 90 000es de seconde. */
    var pts = -1L; private set
    val tete: ByteArray? get() { val a = pat; val b = table; return if (a == null || b == null) null else a + b }
    /** Rend chaque paquet complet, sa place dans le flux, et vrai s'il ouvre un nouveau morceau. */
    fun lire(b: ByteArray, len: Int, f: (ByteArray, Long, Boolean) -> Unit) {
        var i = 0
        while (i < len) {
            // recalage après une coupure : on cherche le prochain octet de synchronisation
            if (n == 0 && b[i] != SYNC) { i++; pos++; continue }
            val k = minOf(P - n, len - i); b.copyInto(p, n, i, i + k); n += k; i += k
            if (n == P) { f(p, pos, examiner()); n = 0; pos += P }
        }
    }
    private fun examiner(): Boolean {
        val pid = (p[1].toInt() and 31 shl 8) or o(2); val debut = p[1].toInt() and 64 != 0; val ad = p[3].toInt() shr 4 and 3
        var i = 4; var acces = false; if (ad and 2 != 0) { val k = o(4); if (k > 0) acces = p[5].toInt() and 64 != 0; i = 5 + k }
        if (!debut || ad and 1 == 0 || i >= P - 12) return false
        if (pid == 0) { val s = i + 1 + o(i); val t = douze(s + 1); var k = s + 8; while (k + 4 <= minOf(P, s + 3 + t - 4)) { if ((o(k) shl 8 or o(k + 1)) != 0) { pmt = (o(k + 2) and 31 shl 8) or o(k + 3); break }; k += 4 }; pat = p.copyOf() }
        else if (pid == pmt) { val s = i + 1 + o(i); if (s + 12 < P) { val t = douze(s + 1); var k = s + 12 + douze(s + 10); while (k + 5 <= minOf(P, s + 3 + t - 4)) { val g = o(k); if (g == 0x1B || g == 0x24 || g == 0x02) { video = (o(k + 1) and 31 shl 8) or o(k + 2); hevc = g == 0x24; break }; k += 5 + douze(k + 3) }; if (video >= 0) table = p.copyOf() } }
        else if (pid == video && o(i) == 0 && o(i + 1) == 0 && o(i + 2) == 1 && o(i + 7) and 128 != 0 && i + 14 <= P) {
            fun l(k: Int) = o(i + k).toLong()
            pts = (l(9) shr 1 and 7 shl 30) or (l(10) shl 22) or (l(11) shr 1 shl 15) or (l(12) shl 7) or (l(13) shr 1)
            if (acces || complete(i + 9 + o(i + 8))) { val d = if (derniere < 0) Double.MAX_VALUE else ecart(derniere, pts); if (d >= cible || d < 0) { derniere = pts; return true } }
        }
        return false
    }
    private fun o(i: Int) = if (i in 0 until P) p[i].toInt() and 255 else 0
    private fun douze(i: Int) = (o(i) and 15 shl 8) or o(i + 1)
    /** Sans marque d'accès dans le flux : l'image commence-t-elle par ses réglages ou une image complète ? */
    private fun complete(depart: Int): Boolean { var i = depart; while (i + 3 < P) { if (o(i) == 0 && o(i + 1) == 0 && o(i + 2) == 1) { val k = o(i + 3); if (hevc) { val t = k shr 1 and 63; if (t in 16..21 || t in 32..34) return true } else { val t = k and 31; if (t == 5 || t == 7) return true }; i += 4 } else i++ }; return false }
    companion object { const val P = 188; private const val SYNC = 0x47.toByte(); fun ecart(a: Long, b: Long): Double { var d = b - a; if (d < -(1L shl 32)) d += 1L shl 33; return d / 90_000.0 } }
}

/**
 * Un flux TS du fournisseur (chaîne ou replay sans liste HLS), coupé en morceaux au fil de l'eau : beaucoup de serveurs ne donnent un replay que sous cette forme.
 * [direct] : seuls les derniers morceaux comptent ; sinon on garde ce qui a été vu, et on s'arrête de lire quand la télé a assez d'avance.
 */
class BandeVive(private val url: String, private val dossier: File, client: okhttp3.OkHttpClient, private val agent: String, private val direct: Boolean) {
    private class M(val n: Int, val taille: Int, val duree: Double, val rupture: Boolean)
    private val http = client.newBuilder().readTimeout(15, java.util.concurrent.TimeUnit.SECONDS).callTimeout(0, java.util.concurrent.TimeUnit.SECONDS).build()
    private val verrou = Object(); private val l = ArrayList<M>(); private var demande = 0; private var fini = false; @Volatile private var ferme = false; @Volatile private var appel: okhttp3.Call? = null
    @Volatile var recus = 0L; private set
    private val fil: Thread
    init { dossier.deleteRecursively(); dossier.mkdirs(); fil = Thread({ travailler() }, "lucarne-bande").apply { isDaemon = true; start() } }
    private fun fichier(n: Int) = File(dossier, "$n.ts")
    /** Attend de quoi commencer ; faux si rien de lisible n'arrive. */
    fun prete(voulu: () -> Boolean, limite: Long = 20_000): Boolean { val t = System.nanoTime() + limite * 1_000_000; synchronized(verrou) { while (l.size < 2 && !fini && !ferme && voulu() && System.nanoTime() < t) verrou.wait(100); return l.isNotEmpty() && !ferme } }
    fun liste(): String = synchronized(verrou) {
        val v = if (direct) l.takeLast(6) else l
        buildString {
            append("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:${ceil(maxOf(6.0, l.maxOfOrNull { it.duree } ?: 6.0)).toInt()}\n#EXT-X-MEDIA-SEQUENCE:${v.firstOrNull()?.n ?: 0}\n"); if (!direct) append("#EXT-X-PLAYLIST-TYPE:EVENT\n")
            for (m in v) { if (m.rupture) append("#EXT-X-DISCONTINUITY\n"); append(String.format(Locale.ROOT, "#EXTINF:%.3f,\n%d.ts\n", m.duree, m.n)) }
            if (fini) append("#EXT-X-ENDLIST\n")
        }
    }
    fun morceau(n: Int): ByteArray? { synchronized(verrou) { demande = maxOf(demande, n); verrou.notifyAll() }; return runCatching { fichier(n).readBytes() }.getOrNull() }
    fun fermer() { ferme = true; appel?.cancel(); synchronized(verrou) { verrou.notifyAll() }; Thread { runCatching { fil.join(3_000) }; dossier.deleteRecursively() }.start() }

    private fun travailler() {
        var n = 0; var echecs = 0; var rupture = false
        while (!ferme) {
            val c = Coupeur(6.0); var sortie: java.io.OutputStream? = null; var debut = -1L; var taille = 0
            fun clore() { val o = sortie ?: return; o.close(); sortie = null; val d = Coupeur.ecart(debut, c.pts); synchronized(verrou) { l.add(M(n, taille, if (d in 0.1..60.0) d else 6.0, rupture)); rupture = false; if (direct) while (l.size > 30) fichier(l.removeAt(0).n).delete(); verrou.notifyAll() }; n++ }
            try {
                val a = http.newCall(okhttp3.Request.Builder().url(url).header("User-Agent", agent).build()); appel = a
                a.execute().use { r ->
                    if (!r.isSuccessful) throw java.io.IOException("HTTP ${r.code}")
                    val e = r.body!!.byteStream(); val b = ByteArray(1 shl 16)
                    while (!ferme) {
                        val k = e.read(b); if (k < 0) break; recus += k; echecs = 0
                        c.lire(b, k) { p, _, coupe -> if (coupe && c.tete != null) { clore(); debut = c.pts; taille = 0; sortie = fichier(n).outputStream().buffered(1 shl 16).also { it.write(c.tete!!) } }; sortie?.let { it.write(p, 0, Coupeur.P); taille += Coupeur.P } }
                        if (!direct) synchronized(verrou) { while (!ferme && (n - demande > 20 || dossier.usableSpace < 300L shl 20)) { while (l.isNotEmpty() && l[0].n < demande - 100 && dossier.usableSpace < 300L shl 20) fichier(l.removeAt(0).n).delete(); verrou.wait(500) } }
                    }
                }
                clore(); if (!direct) { synchronized(verrou) { fini = true; verrou.notifyAll() }; return }
            } catch (e: java.io.IOException) { clore(); echecs++ }
            rupture = true
            // un replay coupé ne se reprend pas au même endroit : la télé finit ce qui est arrivé
            if (echecs >= 5 || !direct && n > 0) { synchronized(verrou) { fini = true; verrou.notifyAll() }; return }
            Thread.sleep(700L * maxOf(1, echecs))
        }
    }
}
