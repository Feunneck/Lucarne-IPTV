package io.lucarne.tv

import io.lucarne.tv.data.ReplayTimeline
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReplayTimelineTest {
    private val start = 1_762_363_800L          // 17:30:00
    private val now = start + 3 * 3600          // 20:30, bien après la fin annoncée (18:30)

    @Test fun premiereTrancheAvecMarge() {
        val t = ReplayTimeline(start, 60)
        val s = t.startAt(start, now)
        assertEquals(start, s.baseSec)
        assertEquals(60, s.lenMin)               // la durée annoncée ; la marge vient des tranches suivantes
    }

    @Test fun tranchesSuivantesJusquAuDirect() {
        val t = ReplayTimeline(start, 60)
        t.startAt(start, now)
        val n = t.next(now)!!
        assertEquals(start + 60 * 60, n.baseSec); assertEquals(30, n.lenMin)
        t.next(now)!!; t.next(now)!!; t.next(now)   // 19:00, 19:30, 20:00 → 20:30
        // la suivante commencerait à 20:30 = maintenant : pas encore enregistrée
        assertNull(t.next(now))
    }

    @Test fun positionAbsolueEtRecherche() {
        val t = ReplayTimeline(start, 60)
        t.startAt(start, now); t.next(now)
        assertEquals(start + 61, t.absSec(0, 61_000))
        // 18:35 : dans la 2e tranche (qui commence à 18:30), 5 min dedans
        assertEquals(1 to 300_000L, t.locate((start + 65 * 60) * 1000))
        assertNull(t.locate((start + 200 * 60) * 1000))
    }

    @Test fun relanceAuMilieuALaMinute() {
        val t = ReplayTimeline(start, 60)
        val s = t.startAt(start + 125 * 60 + 42, now)   // 19:35:42
        assertEquals(start + 125 * 60, s.baseSec)
        assertEquals(30, s.lenMin)                      // au-delà de la fin + marge : une tranche normale
    }

    @Test fun depuisLeDebutPendantLEmission() {
        val nowLive = start + 20 * 60                   // 17:50, l'émission est en cours
        val t = ReplayTimeline(start, 60)
        t.startAt(start, nowLive)
        assertNull(t.next(nowLive))                     // rien après : la 1re tranche dépasse déjà le direct
    }

    @Test fun dureeAfficheeSEtend() {
        assertEquals(3_600_000L, ReplayTimeline.shownDurationMs(3_000_000L, 3_600_000L))
        assertEquals(3_725_000L, ReplayTimeline.shownDurationMs(3_665_000L, 3_600_000L))
    }
}
