package io.lucarne.tv

import io.lucarne.tv.data.Grouping
import org.junit.Assert.assertTrue
import org.junit.Test

class QualityOrderTest {
    /** Affichage : FHD toujours en tête, avant la 4K. */
    @Test fun fhdEnTete() {
        assertTrue(Grouping.rank("|FR| TF1 FHD", null) > Grouping.rank("|FR| TF1 4K", null))
        assertTrue(Grouping.rank("|FR| TF1 4K", null) > Grouping.rank("|FR| TF1 HD", null))
        assertTrue(Grouping.rank("|FR| TF1 HD", null) > Grouping.rank("|FR| TF1 SD", null))
    }

    /** Qualité automatique : paliers par débit réel, pour descendre vers plus léger et non vers la 4K. */
    @Test fun poidsParDebit() {
        val w = listOf("4K", "FHD", "HD", "SD").map { Grouping.weight("|FR| M6 $it", null) }
        assertTrue(w == w.sortedDescending() && w.distinct().size == 4)
    }

    @Test fun ecran4kQuatreKEnTete() {
        try {
            Grouping.prefer4k = true
            assertTrue(Grouping.rank("|FR| TF1 4K", null) > Grouping.rank("|FR| TF1 FHD", null))
            assertTrue(Grouping.rank("Dune (4K) HDR 2021", null) > Grouping.rank("Dune FHD 2021", null))
            assertTrue(Grouping.rank("|FR| TF1 FHD", null) > Grouping.rank("|FR| TF1 HD", null))
        } finally { Grouping.prefer4k = false }
    }

    /** Choix : Auto suit l'écran, FHD / 4K forcent l'ordre. */
    @Test fun choixParAppareil() {
        val q = io.lucarne.tv.data.QualityOrder
        assertTrue(q.prefer4k(q.AUTO, true) && !q.prefer4k(q.AUTO, false))
        assertTrue(!q.prefer4k(q.FHD, true) && q.prefer4k(q.UHD, false))
    }
}

class RefreshMatchTest {
    private val m = io.lucarne.tv.ui.RefreshMatch
    private fun modes() = listOf(10 to 60.000004f, 11 to 50f, 13 to 59.94f, 5 to 30.000002f, 6 to 25f, 7 to 24.000002f, 8 to 23.976f, 9 to 29.97f)
        .map { io.lucarne.tv.ui.RefreshMatch.Mode(it.first, 1920, 1080, it.second) } + io.lucarne.tv.ui.RefreshMatch.Mode(1, 720, 576, 50f)
    private val at60 get() = modes().first { it.id == 10 }

    /** Direct français (25 ou 50 i/s) : 50 Hz ; film : 24 ou 23,976 Hz ; 30 / 60 i/s : rien à changer. */
    @Test fun choixDuMode() {
        org.junit.Assert.assertEquals(11, m.pick(25f, modes(), at60))
        org.junit.Assert.assertEquals(11, m.pick(50f, modes(), at60))
        org.junit.Assert.assertEquals(7, m.pick(24f, modes(), at60))
        org.junit.Assert.assertEquals(8, m.pick(23.976f, modes(), at60))
        org.junit.Assert.assertNull(m.pick(30f, modes(), at60))
        org.junit.Assert.assertNull(m.pick(60f, modes(), at60))
        org.junit.Assert.assertNull(m.pick(25f, modes(), modes().first { it.id == 11 }))   // déjà à 50 Hz
        org.junit.Assert.assertEquals(10, m.pick(30f, modes(), modes().first { it.id == 11 })?.let { if (it == 13) 10 else it })   // retour vers 60 (ou 59,94)
    }

    @Test fun cadenceMesuree() {
        org.junit.Assert.assertEquals(25f, m.snap(25.003f)); org.junit.Assert.assertEquals(23.976f, m.snap(23.9761f)); org.junit.Assert.assertEquals(24f, m.snap(24.001f))
        org.junit.Assert.assertNull(m.snap(12.5f))
    }
}

class RemainingLabelTest {
    @Test fun tempsRestant() {
        org.junit.Assert.assertEquals("22 min restantes", io.lucarne.tv.ui.remainingLabel(8 * 60_000L, 30 * 60_000L))
        org.junit.Assert.assertEquals("1 h 05 restantes", io.lucarne.tv.ui.remainingLabel(0, 65 * 60_000L))
        org.junit.Assert.assertEquals("1 min restantes", io.lucarne.tv.ui.remainingLabel(29 * 60_000L + 59_000L, 30 * 60_000L))
        org.junit.Assert.assertNull(io.lucarne.tv.ui.remainingLabel(10, 0))
    }
}
