package io.lucarne.tv.mobile.cast

import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.RandomAccessFile
import java.util.TreeMap

/** Les octets d'un film, sur l'appareil ou chez le fournisseur. Un seul lecteur à la fois. */
interface Source {
    val taille: Long
    /** Copie [n] octets ; faux si la lecture a échoué. */
    fun lire(pos: Long, b: ByteArray, off: Int, n: Int): Boolean
    /** La lecture continue d'ici : utile pour ne pas revenir en arrière chez le fournisseur. */
    fun viser(pos: Long) {}
    val perdu: Boolean get() = false
    fun recommencer() {}
    fun fermer()
}

class SourceFichier(f: File) : Source {
    private val r = RandomAccessFile(f, "r")
    override val taille = r.length()
    override fun lire(pos: Long, b: ByteArray, off: Int, n: Int): Boolean = synchronized(r) { runCatching { r.seek(pos); r.readFully(b, off, n) }.isSuccess }
    override fun fermer() { runCatching { r.close() } }
}

/**
 * Un film chez le fournisseur, lu comme s'il était déjà là : ce qui manque arrive par une seule connexion (beaucoup d'abonnements n'en acceptent qu'une),
 * puis quelques minutes d'avance s'accumulent sur le disque pour absorber les trous du réseau. Des blocs de 1 Mo, effacés une fois loin derrière.
 */
class Flot(private val url: String, private val dossier: File, client: OkHttpClient, private val agent: String, @Volatile var voulu: () -> Boolean = { true }) : Source {
    private val http = client.newBuilder().readTimeout(20, java.util.concurrent.TimeUnit.SECONDS).callTimeout(0, java.util.concurrent.TimeUnit.SECONDS).build()
    private val verrou = Object()
    @Volatile override var taille = 0L; private set
    @Volatile override var perdu = false; private set
    /** Octets reçus depuis le début. */
    @Volatile var recus = 0L; private set
    /** Le lecteur attend le fournisseur : le retard ne vient pas de la télé. */
    @Volatile var aSec = false; private set
    /** La lecture a commencé : on prend de l'avance au lieu de lire par petits bouts. */
    @Volatile var continu = false; set(v) { field = v; synchronized(verrou) { verrou.notifyAll() } }
    /** Blocs présents : numéro → octets écrits (le dernier du fichier est plus court). */
    private val blocs = TreeMap<Long, Int>()
    private var lecture = 0L; private var haut = 200L shl 20; private var echecs = 0; private var pasAvant = 0L
    @Volatile private var ferme = false; private var mort = false
    private var appel: Call? = null; private var position = 0L; private var enCours = false
    private val fil: Thread

    init {
        dossier.deleteRecursively(); dossier.mkdirs()
        fil = Thread({ travailler() }, "lucarne-flot").apply { isDaemon = true; start() }
    }
    /** Attend la première réponse ; faux si le serveur ne sait pas reprendre au milieu d'un fichier. */
    fun ouvrir(): Boolean = exiger(0, 64) && taille > 64
    fun debit(parSeconde: Double) = synchronized(verrou) { haut = minOf((parSeconde.coerceIn(0.0, 1e8) * 180).toLong(), 400L shl 20, dossier.usableSpace / 4).coerceAtLeast(24L shl 20) }
    override fun recommencer() = synchronized(verrou) { perdu = false; echecs = 0 }
    override fun fermer() { synchronized(verrou) { ferme = true; appel?.cancel(); verrou.notifyAll() }; Thread { runCatching { fil.join(3_000) }; dossier.deleteRecursively() }.start() }

    private fun fichier(b: Long) = File(dossier, "$b")
    private fun longueur(b: Long) = if (taille > 0) minOf(BLOC.toLong(), taille - b * BLOC).toInt() else BLOC
    private fun plein(b: Long) = blocs[b]?.let { it >= longueur(b) } == true
    /** Premier octet manquant à partir de [i]. */
    private fun manque(i: Long): Long { var p = i; while (taille == 0L || p < taille) { val b = p / BLOC; val n = blocs[b] ?: return p; val f = b * BLOC + n; if (f <= p) return p; p = f; if (n < longueur(b)) return p }; return p }

    private fun exiger(pos: Long, n: Int): Boolean = synchronized(verrou) {
        if (perdu) return false
        lecture = pos; val limite = System.nanoTime(); var dernier = recus; var depuis = limite
        while (!(taille > 0 && manque(pos) >= minOf(pos + n, taille))) {
            aSec = true
            if (recus != dernier) { dernier = recus; depuis = System.nanoTime() }
            if (ferme || mort || echecs >= 6 || !voulu() || System.nanoTime() - depuis > 25_000_000_000L) { perdu = true; aSec = false; return false }
            verrou.notifyAll(); verrou.wait(100)
        }
        aSec = false; true
    }
    override fun viser(pos: Long) { exiger(pos, 1) }
    override fun lire(pos: Long, b: ByteArray, off: Int, n: Int): Boolean {
        if (n == 0) return true
        if (pos < 0 || taille > 0 && pos + n > taille || !exiger(pos, n)) return false
        var p = pos; var o = off; var reste = n
        while (reste > 0) {
            val bl = p / BLOC; val i = (p % BLOC).toInt(); val k = minOf(reste, BLOC - i)
            if (runCatching { RandomAccessFile(fichier(bl), "r").use { it.seek(i.toLong()); it.readFully(b, o, k) } }.isFailure) { perdu = true; return false }
            p += k; o += k; reste -= k
        }
        return true
    }

    /** Où reprendre le téléchargement ; -1 s'il n'y a rien à faire. */
    private fun suite(): Long { val m = manque(lecture); return if (taille > 0 && (m >= taille || m - lecture > (if (continu) haut * 2 / 3 else 0L) )) -1 else m }
    /** La connexion en cours sert-elle encore ? */
    private fun utile(): Boolean { val m = manque(lecture); return !ferme && (m >= taille || m >= position - BLOC && m <= position + SAUT || m > position && m - position <= SAUT) && position - lecture <= maxOf(haut, 2L * BLOC) && (continu || position - lecture <= 2L * BLOC) }

    private fun travailler() {
        val tampon = ByteArray(64 * 1024)
        while (true) {
            val debut = synchronized(verrou) {
                while (!ferme && !mort && (suite() < 0 || System.currentTimeMillis() < pasAvant || echecs >= 6)) verrou.wait(100)
                if (ferme || mort) return
                position = suite() / BLOC * BLOC; blocs.remove(position / BLOC); enCours = true; position
            }
            try {
                val c = http.newCall(Request.Builder().url(url).header("User-Agent", agent).header("Accept-Encoding", "identity").header("Range", "bytes=$debut-").build())
                synchronized(verrou) { appel = c }
                c.execute().use { r ->
                    val cr = r.header("Content-Range"); val n = cr?.substringAfterLast('/')?.toLongOrNull()
                    if (r.code != 206 || n == null || n <= 64 || taille > 0 && n != taille || cr.substringAfter(' ').substringBefore('-').trim().toLongOrNull() != debut) {
                        // Abonnement encore compté sur la connexion d'avant, ou serveur débordé : cela passe souvent tout seul.
                        if (r.code in setOf(401, 403, 429, 458) || r.code in 500..599) throw java.io.IOException("HTTP ${r.code}")
                        synchronized(verrou) { mort = true; verrou.notifyAll() }; return
                    }
                    synchronized(verrou) { taille = n; verrou.notifyAll() }
                    val e = r.body!!.byteStream(); var sortie: RandomAccessFile? = null; var bloc = -1L
                    try {
                        while (true) {
                            if (synchronized(verrou) { !utile() || blocs[position / BLOC]?.let { position % BLOC == 0L } == true }) break
                            val i = (position % BLOC).toInt(); val k = e.read(tampon, 0, minOf(tampon.size, BLOC - i)); if (k < 0) { if (position < taille) throw java.io.IOException("coupé"); break }
                            val b = position / BLOC
                            if (b != bloc) { sortie?.close(); sortie = RandomAccessFile(fichier(b), "rw"); bloc = b }
                            sortie!!.seek(i.toLong()); sortie!!.write(tampon, 0, k)
                            synchronized(verrou) { position += k; blocs[b] = i + k; recus += k; echecs = 0; if (i + k == BLOC) menage(); verrou.notifyAll() }
                        }
                    } finally { sortie?.close(); c.cancel() }
                }
                synchronized(verrou) { pasAvant = System.currentTimeMillis() + 150 }
            } catch (e: java.io.IOException) {
                synchronized(verrou) { if (!ferme) { echecs++; pasAvant = System.currentTimeMillis() + 500L * echecs; if (dossier.usableSpace < 50L shl 20) { haut = 24L shl 20; menage() } }; verrou.notifyAll() }
            } finally { synchronized(verrou) { enCours = false; appel = null } }
        }
    }
    /** Rend la place des passages déjà vus, et de ce qui est trop loin devant. */
    private fun menage() {
        val bas = (lecture - minOf(120L shl 20, haut)) / BLOC; val loin = (lecture + haut + (40L shl 20)) / BLOC
        val l = blocs.keys.filter { it < bas || it > loin }; for (b in l) { blocs.remove(b); fichier(b).delete() }
    }
    companion object { const val BLOC = 1 shl 20; private const val SAUT = 6L shl 20 }
}
