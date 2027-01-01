package io.lucarne.tv.data

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.extractor.DefaultExtractorsFactory
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.io.RandomAccessFile
import java.util.concurrent.TimeUnit

/**
 * Mémoire tampon du direct, sur le disque, en anneau : le flux MPEG-TS de la chaîne y est écrit au fil de l'eau par
 * [LiveSession], et le lecteur le lit depuis là. Mettre en pause ne coupe pas la chaîne : elle continue de s'écrire,
 * et on reprend là où on s'était arrêté, ou plus loin en arrière tant que les données sont gardées.
 *
 * Découpé en morceaux de [CHUNK] octets : quand la taille dépasse [maxBytes], le plus ancien morceau est effacé.
 * Un index (heure de réception → position) permet de retrouver « il y a 2 min 30 ».
 */
class TimeshiftBuffer(private val dir: File, private val maxBytes: Long) {
    private val lock = Object()
    @Volatile var writeOffset = 0L; private set
    /** Dernière position lue par le lecteur (sert à repérer un blocage juste après un point de reprise du flux). */
    @Volatile var readPos = 0L
    @Volatile var startOffset = 0L; private set
    @Volatile var closed = false; private set
    private var writer: RandomAccessFile? = null
    private var writerChunk = -1L
    /** (heure de réception en ms, position) environ toutes les 250 ms. */
    private val index = ArrayList<LongArray>()

    // vider 700 Mo à 2,5 Go de morceaux prenait du temps sur le fil de l'interface à chaque zapping : le dossier est mis de côté d'un coup
    // (renommage), puis supprimé en arrière-plan
    init { trash(dir); dir.mkdirs() }

    private fun chunkFile(c: Long) = File(dir, "c$c.ts")

    fun append(b: ByteArray, off: Int, len: Int, now: Long = System.currentTimeMillis()) {
        synchronized(lock) {
            if (closed) throw IOException("Mémoire tampon fermée")   // session arrêtée : l'enregistrement doit s'arrêter
            var o = off; var n = len
            while (n > 0) {
                val c = writeOffset / CHUNK
                if (c != writerChunk) { writer?.close(); writer = RandomAccessFile(chunkFile(c), "rw"); writerChunk = c }
                val inChunk = (writeOffset % CHUNK).toInt()
                val k = minOf(n, CHUNK - inChunk)
                writer!!.seek(inChunk.toLong()); writer!!.write(b, o, k)
                o += k; n -= k; writeOffset += k
            }
            if (index.isEmpty() || now - index.last()[0] >= 250) index.add(longArrayOf(now, writeOffset - len))
            // anneau : on efface le plus ancien morceau quand on dépasse la taille permise
            while (writeOffset - startOffset > maxBytes) {
                val c = startOffset / CHUNK
                chunkFile(c).delete()
                startOffset = (c + 1) * CHUNK
                while (index.size > 1 && index[1][1] <= startOffset) index.removeAt(0)
            }
            lock.notifyAll()
        }
    }

    /** Lit à partir de [pos] ; attend les données si on est au bout (direct). -1 = fin (chaîne arrêtée). */
    /** Fichier de morceau gardé ouvert entre deux lectures (une ouverture par lecture = plus de cent par seconde en FHD). */
    class Reader {
        internal var chunk = -1L; internal var file: RandomAccessFile? = null
        fun close() { runCatching { file?.close() }; file = null; chunk = -1L }
    }

    fun read(pos: Long, b: ByteArray, off: Int, len: Int, reader: Reader? = null): Int {
        val avail: Long
        synchronized(lock) {
            // tampon fermé (autre chaîne, zapping) : fin de lecture ; ses fichiers sont déjà mis de côté, le dossier porte maintenant ceux de la nouvelle chaîne
            if (closed) return -1
            while (pos >= writeOffset && !closed) {
                try { lock.wait(250) } catch (e: InterruptedException) { throw InterruptedIOException() }
                if (Thread.currentThread().isInterrupted) throw InterruptedIOException()
            }
            if (pos < startOffset) throw IOException("Passage effacé de la mémoire tampon")
            if (pos >= writeOffset) return -1
            avail = writeOffset - pos
        }
        val c = pos / CHUNK
        val inChunk = (pos % CHUNK).toInt()
        val k = minOf(len.toLong(), avail, (CHUNK - inChunk).toLong()).toInt()
        if (reader == null) { RandomAccessFile(chunkFile(c), "r").use { f -> f.seek(inChunk.toLong()); f.readFully(b, off, k) }; return k }
        if (reader.chunk != c || reader.file == null) { reader.close(); reader.file = RandomAccessFile(chunkFile(c), "r"); reader.chunk = c }
        try { reader.file!!.seek(inChunk.toLong()); reader.file!!.readFully(b, off, k) } catch (e: IOException) { reader.close(); throw e }
        return k
    }

    /** Position correspondant à l'heure de réception [t] (ms), bornée à ce qui est encore gardé. */
    fun offsetAt(t: Long): Long = synchronized(lock) {
        if (index.isEmpty()) return startOffset
        var lo = 0; var hi = index.size - 1
        while (lo < hi) { val m = (lo + hi + 1) / 2; if (index[m][0] <= t) lo = m else hi = m - 1 }
        maxOf(startOffset, index[lo][1])
    }

    /** Heure de réception (ms) de l'octet à la position [o]. */
    fun timeAt(o: Long): Long = synchronized(lock) {
        if (index.isEmpty()) return System.currentTimeMillis()
        var lo = 0; var hi = index.size - 1
        while (lo < hi) { val m = (lo + hi + 1) / 2; if (index[m][1] <= o) lo = m else hi = m - 1 }
        index[lo][0]
    }

    /** Heure de réception du plus ancien passage encore gardé. */
    fun oldestTime(): Long = synchronized(lock) { index.firstOrNull { it[1] >= startOffset }?.get(0) ?: index.firstOrNull()?.get(0) ?: System.currentTimeMillis() }

    fun close() { synchronized(lock) { closed = true; writer?.close(); writer = null; lock.notifyAll() } }

    fun delete() { close(); trash(dir) }

    private val deleting: MutableSet<String> get() = DELETING
    private fun trash(d: File) {
        // restes d'une suppression interrompue (appli arrêtée) : repris ici
        d.parentFile?.listFiles { f -> f.name.startsWith(d.name + ".old") }?.forEach { f -> if (deleting.add(f.name)) Thread({ runCatching { f.deleteRecursively() }; deleting.remove(f.name) }, "timeshift-reste").apply { priority = Thread.MIN_PRIORITY }.start() }
        if (!d.exists()) return
        val old = File(d.parentFile, d.name + ".old" + System.nanoTime())
        if (d.renameTo(old)) { deleting.add(old.name); Thread({ runCatching { old.deleteRecursively() }; deleting.remove(old.name) }, "timeshift-nettoyage").apply { priority = Thread.MIN_PRIORITY }.start() }
        else d.deleteRecursively()
    }

    companion object { const val CHUNK = 8 shl 20 }   // 8 Mo par morceau
}

/** Le lecteur lit la mémoire tampon comme un flux réseau, à partir de [start]. */
@androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
class TimeshiftDataSource(private val buf: TimeshiftBuffer, private val start: Long) : BaseDataSource(true) {
    private var pos = 0L
    private var uri: Uri? = null
    private val reader = TimeshiftBuffer.Reader()
    override fun open(dataSpec: DataSpec): Long {
        uri = dataSpec.uri
        transferInitializing(dataSpec)
        pos = start + dataSpec.position
        transferStarted(dataSpec)
        return C.LENGTH_UNSET.toLong()
    }
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        val n = buf.read(pos, buffer, offset, length, reader)
        if (n < 0) return C.RESULT_END_OF_INPUT
        pos += n; buf.readPos = pos
        bytesTransferred(n)
        return n
    }
    override fun getUri(): Uri? = uri
    override fun close() { reader.close(); if (uri != null) { uri = null; transferEnded() } }
}

/**
 * Une chaîne en cours : téléchargement continu du flux TS dans la mémoire tampon (avec reconnexion), et sources de
 * lecture à n'importe quel moment gardé. Une seule connexion au serveur : le lecteur ne lit que la mémoire tampon,
 * ce qui respecte les abonnements limités à un écran.
 */
@androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
class LiveSession(private val dir: File, private val maxBytes: Long, private val userAgent: String) {
    @Volatile var buffer: TimeshiftBuffer = TimeshiftBuffer(dir, maxBytes); private set
    @Volatile var failed: String? = null; private set
    /** Positions de la mémoire tampon où une NOUVELLE connexion a repris après une coupure : le flux y est discontinu (la lecture peut
     *  s'y bloquer en boucle, voir PlayerScreen : saut automatique au point de reprise). */
    val gaps = java.util.concurrent.CopyOnWriteArrayList<Long>()
    /** Octets reçus sur les 10 dernières secondes (débit réel du réseau pour ce flux). */
    @Volatile var recentBytesPerSec = 0L; private set
    /** Heure du dernier octet reçu (le réseau livre-t-il encore ?). */
    @Volatile var lastByteAt = 0L; private set
    @Volatile private var thread: Thread? = null
    /** Arrêt propre à CHAQUE enregistrement : avant, un drapeau commun était remis à zéro par le start() suivant, et
     *  l'ancien fil, bloqué dans une lecture réseau, repartait se reconnecter à l'ancienne chaîne toutes les 3 s
     *  (connexions fantômes, à chaque zapping, sur des abonnements souvent limités à une connexion). */
    private class Rec { @Volatile var stopped = false; @Volatile var call: okhttp3.Call? = null }
    @Volatile private var rec: Rec? = null
    /** Reçoit une copie de tout ce qui arrive (enregistrement en cours). */
    @Volatile var tap: ((ByteArray, Int) -> Unit)? = null
    /** Lecteur propriétaire, pour le registre des flux ([StreamWatch]). */
    var owner: StreamWatch.Owner? = null
    private val http = Http.shared.newBuilder().connectTimeout(8, TimeUnit.SECONDS).readTimeout(9, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true).build()

    fun start(url: String) {
        stop()
        buffer = TimeshiftBuffer(dir, maxBytes)
        failed = null
        gaps.clear()
        val buf = buffer
        val r = Rec(); rec = r
        val prev = thread
        // le nouvel enregistrement attend que l'ancien soit vraiment fermé : jamais deux flux en même temps
        thread = Thread({ runCatching { prev?.join(2_000) }; record(url, buf, r) }, "lucarne-direct").apply { isDaemon = true; start() }
    }

    private fun record(url: String, buf: TimeshiftBuffer, r: Rec) {
        var failures = 0
        var httpFails = 0
        var cut = false   // une coupure a eu lieu : le prochain octet reçu ouvre une reprise
        val chunk = ByteArray(64 * 1024)
        val window = ArrayDeque<LongArray>()   // (heure, octets) pour le débit
        while (!r.stopped && !buf.closed) {
            try {
                val req = Request.Builder().url(url).header("User-Agent", userAgent).build()
                val call = http.newCall(req)
                r.call = call
                if (r.stopped) { call.cancel(); break }
                val fid = StreamWatch.opened(owner, StreamWatch.Kind.RECORD)
                try { call.execute().use { resp ->
                    if (!resp.isSuccessful) {
                        // refus du serveur (identifiants, limite de connexions…) : on n'insiste pas sans fin
                        httpFails++
                        if (resp.code == 404 || ((resp.code == 401 || resp.code == 403) && httpFails >= 3) || httpFails >= 40) { failed = "Le serveur refuse la connexion (HTTP ${resp.code})"; r.stopped = true }
                        throw IOException("HTTP ${resp.code}")
                    }
                    httpFails = 0
                    val input = resp.body!!.byteStream()
                    while (!r.stopped) {
                        val n = input.read(chunk)
                        if (n < 0) throw IOException("Flux terminé")
                        // une liste HLS à une adresse sans extension : rien à garder, le lecteur la lit lui-même
                        if (buf.writeOffset == 0L && n >= 7 && String(chunk, 0, minOf(n, 16), Charsets.ISO_8859_1).removePrefix("\u00EF\u00BB\u00BF").startsWith("#EXTM3U")) { M3u.hls += url; failed = "Liste HLS"; r.stopped = true; break }
                        val now = System.currentTimeMillis()
                        if (cut) { if (!r.stopped && !buf.closed) gaps.add(buf.writeOffset); cut = false }
                        lastByteAt = now
                        try { buf.append(chunk, 0, n, now) } catch (e: IOException) {
                            // disque plein ou dossier disparu : ce n'est pas le réseau, inutile de se reconnecter en boucle
                            if (!r.stopped && !buf.closed) { failed = "Écriture impossible sur l'appareil"; r.stopped = true }
                            throw e
                        }
                        tap?.let { t -> runCatching { t(chunk, n) } }
                        failures = 0
                        window.addLast(longArrayOf(now, n.toLong()))
                        while (window.isNotEmpty() && now - window.first()[0] > 10_000) window.removeFirst()
                        recentBytesPerSec = window.sumOf { it[1] } / 10
                    }
                } } finally { StreamWatch.closed(fid) }
            } catch (e: Exception) {
                if (r.stopped || buf.closed) break
                cut = buf.writeOffset > 0   // pas de point de reprise si rien n'a encore été reçu
                failures++
                if (buf.writeOffset == 0L && failures >= 3) { failed = e.message ?: "Connexion impossible"; break }
                try { Thread.sleep(minOf(500L * failures, 3000L)) } catch (_: InterruptedException) { break }
            }
        }
        buf.close()
    }

    fun stop() {
        rec?.let { it.stopped = true; it.call?.cancel() }   // coupe aussi une lecture réseau bloquée
        rec = null
        thread?.interrupt()   // gardé : le prochain start() attend sa fin
        buffer.close()
    }

    fun release() { stop(); buffer.delete() }

    /** Source de lecture qui commence à la position [offset] de la mémoire tampon. */
    fun source(offset: Long, tag: String): MediaSource {
        val buf = buffer
        return ProgressiveMediaSource.Factory({ TimeshiftDataSource(buf, offset) }, DefaultExtractorsFactory())
            .createMediaSource(MediaItem.fromUri("lucarne-direct://$tag/$offset"))
    }
}

/** Dossiers « .old » en cours de suppression (un seul fil par dossier, même en zappant vite). */
private val DELETING: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
