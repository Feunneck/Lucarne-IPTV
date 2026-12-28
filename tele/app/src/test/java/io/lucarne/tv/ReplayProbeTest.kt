package io.lucarne.tv

import io.lucarne.tv.data.ReplayProbe
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplayProbeTest {
    /** Sonde factice : délai et réponse par adresse ; null = ne répond jamais. */
    private fun fake(vararg spec: Pair<String, Pair<Long, Boolean>?>): suspend (String) -> Boolean {
        val m = spec.toMap()
        return { u -> val s = m[u]; if (s == null) { delay(60_000); false } else { delay(s.first); s.second } }
    }

    @Test fun premiereQuiRepondGagneSiLesPrefereesEchouent() = runBlocking {
        val p = fake("hls" to (50L to false), "ts" to (100L to true), "php" to (30L to false))
        assertEquals(1, ReplayProbe.pick(listOf("hls", "ts", "php"), probe = p))
    }

    @Test fun lOrdreDePreferenceLEmporteDansLeDelaiDeGrace() = runBlocking {
        // TS répond en premier, HLS 200 ms plus tard : HLS est préféré
        val p = fake("hls" to (300L to true), "ts" to (100L to true), "php" to (50L to false))
        assertEquals(0, ReplayProbe.pick(listOf("hls", "ts", "php"), graceMs = 600, probe = p))
    }

    @Test fun uneAdresseMuetteNeBloquePasAuDelaDuDelai() = runBlocking {
        val p = fake("hls" to null, "ts" to (80L to true), "php" to (40L to false))
        val t0 = System.currentTimeMillis()
        assertEquals(1, ReplayProbe.pick(listOf("hls", "ts", "php"), timeoutMs = 3_000, graceMs = 400, probe = p))
        assertTrue("trop long : ${System.currentTimeMillis() - t0} ms", System.currentTimeMillis() - t0 < 1_000)
    }

    @Test fun lotSuivantSiLePremierEchoue() = runBlocking {
        val p = fake("a" to (10L to false), "b" to null, "c" to (10L to false), "d" to (20L to true))
        assertEquals(3, ReplayProbe.pick(listOf("a", "b", "c", "d"), parallel = 3, timeoutMs = 300, probe = p))
    }

    @Test fun aucuneAdresse() = runBlocking {
        val p = fake("a" to (10L to false), "b" to null)
        val t0 = System.currentTimeMillis()
        assertEquals(-1, ReplayProbe.pick(listOf("a", "b"), timeoutMs = 300, probe = p))
        assertTrue(System.currentTimeMillis() - t0 < 1_000)
    }
}
