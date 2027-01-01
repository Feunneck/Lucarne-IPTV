package io.lucarne.tv

import io.lucarne.tv.ui.RowNavModel
import org.junit.Assert.assertEquals
import org.junit.Test

class RowNavTest {
    /** Rangée 0 : cartes larges (330) ; rangée 1 : cartes étroites (260) ; rangée 2 : affiches (128). */
    private fun model(): RowNavModel = RowNavModel().apply {
        viewLeft = 100f; viewRight = 1820f
        for (i in 0 until 8) place(0, i, 100f + i * 342f, 100f + i * 342f + 330f)
        for (i in 0 until 10) place(1, i, 100f + i * 272f, 100f + i * 272f + 260f)
        for (i in 0 until 14) place(2, i, 100f + i * 142f, 100f + i * 142f + 128f)
    }

    @Test fun basVaALaCarteLaPlusProche() {
        val m = model()
        // carte 2 de la rangée 0 : centre 949 ; rangée 1 : centres 230, 502, 774, 1046… → 1046 (index 3)
        assertEquals(3, m.target(0, 2, 1))
        // carte 3 de la rangée 1 : centre 1046 ; affiches : centres 164 + 142 i → i = 6 (1016)
        assertEquals(6, m.target(1, 3, 2))
    }

    @Test fun allerRetourRevientAuDepart() {
        val m = model()
        m.focused(0, 4)
        val t = m.target(0, 4, 1)!!; m.moved(0, 4, 1, t); m.focused(1, t)
        assertEquals(4, m.target(1, t, 0))
        // et dans l'autre sens, depuis la rangée 2
        m.focused(2, 9)
        val u = m.target(2, 9, 1)!!; m.moved(2, 9, 1, u); m.focused(1, u)
        assertEquals(9, m.target(1, u, 2))
    }

    @Test fun bougerDansLaRangeeOublieLAllerRetour() {
        val m = model()
        m.moved(0, 4, 1, 5); m.focused(1, 5)
        m.focused(1, 6)                         // Droite dans la rangée d'arrivée
        // retour : la plus proche de la carte 6 (centre 1862) parmi les cartes visibles de la rangée 0 (la 5, entamée, compte)
        assertEquals(5, m.target(1, 6, 0))
    }

    @Test fun cartesHorsEcranIgnorees() {
        val m = model()
        // rangée 1 défilée : la carte 0 est hors écran à gauche
        m.place(1, 0, -200f, 60f)
        assertEquals(1, m.target(0, 0, 1).let { if (it == 0) -1 else it })
    }

    @Test fun bandeauVersPremiereCarteVisible() {
        val m = model()
        m.place(0, 0, -300f, 30f)               // défilée : la 1re visible est la 1
        assertEquals(1, m.firstVisible(0))
        assertEquals(0, m.firstRow())
        assertEquals(1, m.neighbor(0, true)); assertEquals(null, m.neighbor(0, false))
    }
}
