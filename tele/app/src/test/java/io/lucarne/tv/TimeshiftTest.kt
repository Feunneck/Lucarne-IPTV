package io.lucarne.tv

import io.lucarne.tv.data.TimeshiftBuffer
import org.junit.Test
import java.io.File
import kotlin.concurrent.thread

/** Mémoire tampon du direct : écriture en continu, lecture qui attend le direct, retour en arrière, anneau. */
class TimeshiftTest {
    @Test fun buffer() {
        val dir = File(System.getProperty("java.io.tmpdir"), "lucarne-ts-test")
        val max = 3L * TimeshiftBuffer.CHUNK                 // 24 Mo gardés
        val b = TimeshiftBuffer(dir, max)
        val chunk = ByteArray(64 * 1024) { (it % 251).toByte() }
        val t0 = 1_000_000L
        // 40 Mo « reçus » sur 40 s simulées
        var total = 0L
        for (i in 0 until 640) { b.append(chunk, 0, chunk.size, t0 + i * 62L); total += chunk.size }
        check(b.writeOffset == total) { "écrit ${b.writeOffset}" }
        check(b.writeOffset - b.startOffset <= max) { "anneau non respecté : ${b.writeOffset - b.startOffset}" }
        check(b.startOffset > 0) { "rien d'effacé" }
        // lecture exacte d'un passage gardé
        val out = ByteArray(1000)
        val pos = b.startOffset + 12345
        val n = b.read(pos, out, 0, out.size)
        check(n == 1000 && (0 until n).all { out[it] == ((pos + it) % (64 * 1024) % 251).toByte() }) { "contenu faux" }
        // retour dans le temps : offsetAt / timeAt cohérents
        val tMid = t0 + 30_000
        val o = b.offsetAt(tMid)
        check(o >= b.startOffset && kotlin.math.abs(b.timeAt(o) - tMid) <= 300) { "index : ${b.timeAt(o) - tMid} ms" }
        // un passage effacé est refusé
        check(runCatching { b.read(0, out, 0, 10) }.isFailure) { "lecture d'un passage effacé" }
        // au bout : la lecture attend les nouvelles données (direct)
        var got = -2
        val reader = thread { got = b.read(b.writeOffset, out, 0, 100) }
        Thread.sleep(300); check(got == -2) { "n'a pas attendu le direct" }
        b.append(chunk, 0, 500, t0 + 41_000)
        reader.join(2_000); check(got == 100) { "lecture du direct : $got" }
        // chaîne arrêtée : fin de flux
        b.close(); check(b.read(b.writeOffset, out, 0, 10) == -1)
        println("TIMESHIFT ok : gardé ${(b.writeOffset - b.startOffset) shr 20} Mo sur ${total shr 20} Mo écrits, du ${(b.oldestTime() - t0) / 1000} s au ${(b.timeAt(b.writeOffset - 1) - t0) / 1000} s")
        b.delete()
    }
}

/** Chaîne simulée : un petit serveur HTTP envoie un flux en continu, coupe la connexion, et la session se reconnecte. */
class LiveSessionTest {
    @Test fun recordReconnectAndRead() {
        val server = java.net.ServerSocket(0, 50, java.net.InetAddress.getByName("127.0.0.1"))
        var connections = 0
        thread(isDaemon = true) {
            while (!server.isClosed) {
                val sock = runCatching { server.accept() }.getOrNull() ?: break
                connections++
                val first = connections == 1
                thread(isDaemon = true) {
                    runCatching {
                        val inp = sock.getInputStream().bufferedReader()
                        while (inp.readLine()?.isNotEmpty() == true) {}
                        val out = sock.getOutputStream()
                        out.write("HTTP/1.1 200 OK\r\nContent-Type: video/mp2t\r\nConnection: close\r\n\r\n".toByteArray())
                        val packet = ByteArray(188) { if (it == 0) 0x47 else (it % 200).toByte() }
                        // 1re connexion : coupée après ~1 s (coupure réseau) ; ensuite : flux continu
                        val end = System.currentTimeMillis() + if (first) 1_000 else 60_000
                        while (System.currentTimeMillis() < end) { repeat(50) { out.write(packet) }; out.flush(); Thread.sleep(20) }
                    }
                    runCatching { sock.close() }
                }
            }
        }
        val dir = File(System.getProperty("java.io.tmpdir"), "lucarne-live-test")
        val s = io.lucarne.tv.data.LiveSession(dir, 64L shl 20, "test")
        s.start("http://127.0.0.1:${server.localPort}/live.ts")
        Thread.sleep(3_500)
        val written = s.buffer.writeOffset
        check(s.failed == null) { "échec : ${s.failed}" }
        check(connections >= 2) { "pas de reconnexion ($connections)" }
        check(written > 100_000) { "trop peu reçu : $written" }
        // le lecteur lit depuis le début, puis attend le direct
        val ds = io.lucarne.tv.data.TimeshiftDataSource(s.buffer, 0)
        ds.open(androidx.media3.datasource.DataSpec(android.net.Uri.EMPTY))
        val buf = ByteArray(32 * 1024); var read = 0L
        val until = System.currentTimeMillis() + 1_500
        while (System.currentTimeMillis() < until) { val n = ds.read(buf, 0, buf.size); if (n < 0) break; read += n }
        ds.close()
        check(read > written) { "lecture en retard sur l'écriture : lu $read, écrit au départ $written" }
        println("LIVESESSION ok : ${connections} connexions, ${written / 1024} Ko en 3,5 s, ${s.recentBytesPerSec / 1024} Ko/s, lecture qui suit le direct ($read octets)")
        s.release(); server.close()
    }

    /** Lecteur gardant le fichier ouvert : lectures à cheval sur deux morceaux, puis morceau effacé pendant la lecture. */
    @Test fun lecteurGardeLeFichierOuvert() {
        val dir = File(System.getProperty("java.io.tmpdir"), "lucarne-ts-reader")
        val b = TimeshiftBuffer(dir, 3L * TimeshiftBuffer.CHUNK)
        val blk = ByteArray(64 * 1024) { (it % 251).toByte() }
        var total = 0L
        while (total < 2L * TimeshiftBuffer.CHUNK + 1_000_000) { b.append(blk, 0, blk.size, 1_000_000L + total / 100); total += blk.size }
        val r = TimeshiftBuffer.Reader()
        val out = ByteArray(100_000)
        // lecture à cheval sur la frontière du 1er morceau : même résultat avec et sans Reader
        val pos = TimeshiftBuffer.CHUNK.toLong() - 40_000
        var p = pos; var read = 0
        while (read < out.size) { val n = b.read(p, out, read, out.size - read, r); check(n > 0); p += n; read += n }
        check((0 until out.size).all { out[it] == ((pos + it) % (64 * 1024) % 251).toByte() }) { "contenu faux à travers deux morceaux" }
        // beaucoup plus de données : le plus ancien morceau est effacé alors que le Reader le tient encore
        while (total < 5L * TimeshiftBuffer.CHUNK) { b.append(blk, 0, blk.size, 1_000_000L + total / 100); total += blk.size }
        check(b.startOffset > 0)
        check(runCatching { b.read(0, out, 0, 10, r) }.isFailure) { "passage effacé accepté" }
        // le Reader reprend ensuite normalement dans un morceau gardé
        val q = b.startOffset + 5_000
        check(b.read(q, out, 0, 1000, r) == 1000 && out[0] == (q % (64 * 1024) % 251).toByte())
        r.close(); r.close()
        b.close()
    }
}
