package io.lucarne.tv

import io.lucarne.tv.data.AutoQuality
import io.lucarne.tv.data.AutoQuality.Decision.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoQualityTest {
    private val COUNT = 4
    private val FHD = 1

    /** Simulation : une décision par seconde ; [state] donne (lecture en cours, réserve d'image) à chaque seconde. */
    private class Sim(var t: Long = 1_000_000L, var idx: Int = 1) {
        val abr = AutoQuality(t)
        val log = ArrayList<Pair<Long, AutoQuality.Decision>>()
        fun run(seconds: Int, ceil: Int = 1, atEdge: Boolean = true, state: (Long) -> Pair<Boolean, Long>) {
            repeat(seconds) {
                t += 1_000
                val (playing, ahead) = state(t)
                val d = abr.tick(t, idx, 4, ceil, playing, ahead, atEdge)
                if (d == DOWN) idx++
                if (d == UP) idx--
                if (d != STAY) { log += t to d; abr.onReady(t) }   // la nouvelle qualité démarre
            }
        }
    }

    @Test fun reseauStable_resteEnFhd() {
        val s = Sim(); s.abr.onReady(s.t)
        s.run(600) { true to 8_000L }
        assertEquals(FHD, s.idx); assertTrue(s.log.isEmpty())
    }

    @Test fun reserveQuiFond_descendAvantLaCoupure_puisRemonteJusquAuPlafond() {
        val s = Sim(); s.abr.onReady(s.t)
        s.run(20) { true to 6_000L }                 // tout va bien
        s.run(5) { true to 500L }                    // la réserve fond : on descend en HD (puis elle se reconstitue)
        assertEquals(2, s.idx)
        s.run(60) { true to 6_000L }                 // le réseau suit de nouveau, mais on attend 3 min avant de remonter
        assertEquals(2, s.idx)
        s.run(200) { true to 6_000L }
        assertEquals(FHD, s.idx)                     // remonté jusqu'à FHD…
        s.run(1200) { true to 9_000L }
        assertEquals(FHD, s.idx)                     // … et jamais au-dessus (pas de 4K)
    }

    @Test fun deuxCoupuresEnUneMinute_descend() {
        val s = Sim(); s.abr.onReady(s.t)
        s.run(10) { true to 5_000L }
        s.abr.onBuffering(s.t, true); s.t += 1_000; s.abr.onReady(s.t)
        s.run(10) { true to 5_000L }
        s.abr.onBuffering(s.t, true); s.t += 1_000; s.abr.onReady(s.t)
        s.run(2) { true to 5_000L }
        assertEquals(2, s.idx)
    }

    @Test fun longueCoupure_descendDUnCranToutes8s_jusquEnSd() {
        val s = Sim(); s.abr.onReady(s.t)
        s.run(10) { true to 5_000L }
        s.abr.onBuffering(s.t, true)                 // l'image s'arrête et ne repart pas
        s.run(4) { false to 0L }
        assertEquals(2, s.idx)
        s.abr.onBuffering(s.t, true)
        s.run(12) { false to 0L }
        assertEquals(3, s.idx)                       // SD
        s.run(30) { false to 0L }
        assertEquals(3, s.idx)                       // rien en dessous de SD
        val gaps = s.log.zipWithNext { a, b -> b.first - a.first }
        assertTrue(gaps.all { it > 8_000 })          // jamais deux changements à moins de 8 s
    }

    @Test fun rechuteJusteApresRemontee_attenteDoublee() {
        val s = Sim(idx = 2); s.abr.onReady(s.t)
        s.run(200) { true to 6_000L }                // remonte en FHD après 3 min
        assertEquals(FHD, s.idx)
        s.run(5) { true to 400L }                    // ça recoince aussitôt : redescend, attente doublée
        assertEquals(2, s.idx)
        assertEquals(6 * 60_000L, s.abr.upWait)
        s.run(300) { true to 6_000L }
        assertEquals(2, s.idx)                       // 5 min plus tard, toujours en HD (il faut 6 min)
        s.run(80) { true to 6_000L }
        assertEquals(FHD, s.idx)
    }

    @Test fun attenteMaximum20Minutes() {
        val s = Sim(idx = 2); s.abr.onReady(s.t)
        repeat(6) {
            s.run((s.abr.upWait / 1000 + 5).toInt()) { true to 6_000L }   // remonte
            s.run(5) { true to 300L }                                      // retombe aussitôt
        }
        assertEquals(AutoQuality.MAX_UP_WAIT, s.abr.upWait)
    }

    @Test fun enDiffere_onNeChangeRien() {
        val s = Sim(); s.abr.onReady(s.t)
        s.run(60, atEdge = false) { true to 300L }
        assertEquals(FHD, s.idx)
    }

    @Test fun plafondHd_neRemontePasEnFhd() {
        val s = Sim(idx = 3); s.abr.onReady(s.t)
        s.run(1200, ceil = 2) { true to 9_000L }
        assertEquals(2, s.idx)
    }

    @Test fun mauvaisePasEnLecture_pauseNestPasUneCoupure() {
        val s = Sim(); s.abr.onReady(s.t)
        s.abr.onBuffering(s.t, playWhenReady = false)   // mise en pause : pas une coupure réseau
        s.run(30) { false to 0L }
        assertEquals(FHD, s.idx)
    }
}
