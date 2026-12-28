package io.lucarne.tv.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** : les flèches déplacent la sélection, seul OK déclenche (et seulement barre sélectionnée + déplacement actif pour avancer / reculer). */
class PlayerControlsTest {
    private val keys = CtlKey.values()

    @Test fun barreMasquee_toucheAfficheSansAction() {
        for (k in keys) {
            val (s, out) = reduce(CtlState(), k, buttons = 5, hasBar = true)
            assertTrue(s.shown); assertEquals(0, s.sel); assertTrue(out is CtlOut.None)
        }
    }

    @Test fun aucuneFlecheNeDeclenche_surTousLesEtats() {
        for (sel in -1..4) for (scrub in listOf(false, true)) for (hasBar in listOf(true, false)) {
            val st = CtlState(shown = true, sel = if (!hasBar && sel < 0) 0 else sel, scrub = scrub && sel < 0)
            for (k in listOf(CtlKey.UP, CtlKey.DOWN, CtlKey.LEFT, CtlKey.RIGHT)) {
                val (_, out) = reduce(st, k, 5, hasBar)
                val allowed = st.sel < 0 && (k == CtlKey.LEFT || k == CtlKey.RIGHT)
                assertTrue("$st $k", allowed || out is CtlOut.None)
                assertTrue("$st $k", out !is CtlOut.Press)
            }
        }
    }

    @Test fun seulOkAppuieSurUnBouton() {
        val (_, out) = reduce(CtlState(shown = true, sel = 3), CtlKey.OK, 5, true)
        assertEquals(3, (out as CtlOut.Press).index)
    }

    @Test fun surLaBarre_lesFlechesAvancentSansOk() {
        val st = CtlState(shown = true, sel = -1)
        assertEquals(-CTL_SEEK_MS, (reduce(st, CtlKey.LEFT, 5, true).second as CtlOut.Seek).deltaMs)
        assertEquals(CTL_SEEK_MS, (reduce(st, CtlKey.RIGHT, 5, true).second as CtlOut.Seek).deltaMs)
        assertTrue(reduce(st, CtlKey.OK, 5, true).second is CtlOut.None)   // OK sur la barre ne déclenche rien
        assertEquals(-1, reduce(st, CtlKey.LEFT, 5, true).first.sel)       // et la sélection reste sur la barre
    }

    @Test fun deplacementEntreBoutonsBorne() {
        var st = CtlState(shown = true, sel = 0)
        st = reduce(st, CtlKey.LEFT, 3, true).first; assertEquals(0, st.sel)
        repeat(5) { st = reduce(st, CtlKey.RIGHT, 3, true).first }; assertEquals(2, st.sel)
        st = reduce(st, CtlKey.UP, 3, true).first; assertEquals(-1, st.sel)
        st = reduce(st, CtlKey.DOWN, 3, true).first; assertEquals(0, st.sel)
    }

    @Test fun sansBarre_hautResteSurLesBoutons() {
        val st = reduce(CtlState(shown = true, sel = 2), CtlKey.UP, 5, hasBar = false).first
        assertEquals(2, st.sel)
    }
}
