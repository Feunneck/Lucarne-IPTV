package io.lucarne.tv

import io.lucarne.tv.data.PrefsCodec
import io.lucarne.tv.data.PrefsTransfer
import org.junit.Assert.*
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

/** Envoi / réception de bout en bout, sur 127.0.0.1 uniquement (rien n'est exposé sur le réseau). */
class PrefsTransferTest {
    private val sample: Map<String, Any> = mapOf("fav_live" to setOf("12"), "watched" to setOf("ep:1:1"), "q:live:*" to "FHD",
        "user" to "identifiant", "pass" to "motdepasse")

    private fun server(code: String, statuses: MutableList<Int>): Pair<ServerSocket, Thread> {
        val s = ServerSocket(0, 5, InetAddress.getLoopbackAddress())
        val t = thread { PrefsTransfer.serve(s, code, System.currentTimeMillis() + 10_000, body = { PrefsCodec.encode(sample) }) { statuses += it } }
        return s to t
    }

    @Test fun bonCode_recoitLesPreferences_sansLeCompte_puisLEnvoiSArrete() {
        val st = mutableListOf<Int>()
        val (s, t) = server("4821", st)
        val got = PrefsTransfer.fetch("127.0.0.1", s.localPort, "4821").getOrThrow()
        assertEquals(sample - PrefsCodec.EXCLUDED, got)
        t.join(3_000)
        assertTrue(s.isClosed)                                     // arrêt après un envoi réussi
        assertTrue(PrefsTransfer.fetch("127.0.0.1", s.localPort, "4821").isFailure)
    }

    @Test fun codeFaux_refuse_et5CodesFaux_arretent() {
        val st = mutableListOf<Int>()
        val (s, t) = server("4821", st)
        val r = PrefsTransfer.fetch("127.0.0.1", s.localPort, "1111")
        assertEquals("Code faux", r.exceptionOrNull()?.message)
        repeat(4) { PrefsTransfer.fetch("127.0.0.1", s.localPort, "0000") }
        t.join(3_000)
        assertTrue(s.isClosed)
        assertEquals(List(5) { 403 }, st)
    }

    @Test fun appareilAbsent_messageClair() {
        val free = ServerSocket(0).use { it.localPort }
        val r = PrefsTransfer.fetch("127.0.0.1", free, "4821")
        assertTrue(r.exceptionOrNull()!!.message!!.startsWith("Appareil injoignable"))
    }
}
