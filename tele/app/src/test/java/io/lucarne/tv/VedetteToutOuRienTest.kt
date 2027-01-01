package io.lucarne.tv

import io.lucarne.tv.ui.RowsBringIntoView
import org.junit.Assert.assertEquals
import org.junit.Test

class VedetteToutOuRienTest {
    private val hero = 600f

    @Test fun descenteVersLaPremiereRangeeSortLaVedetteEntiere() {
        // page en haut, 1re rangée en 640 : le calcul simple défilerait de 180 (vedette coupée) → on va jusqu'à 600
        assertEquals(600f, RowsBringIntoView.snapHero(180f, 0f, 640f, hero), 0.01f)
    }

    @Test fun remonteeVersLaVedetteRemetLaPageEnHaut() {
        // page défilée de 700, bouton de la vedette en -400 (contenu 300) : le calcul simple s'arrêterait à 260 → 0
        assertEquals(-700f, RowsBringIntoView.snapHero(-440f, 700f, -400f, hero), 0.01f)
    }

    @Test fun remonteeVersLaPremiereRangeeGardeLaVedetteSortie() {
        // page à 900, 1re rangée en -260 (contenu 640) : le calcul simple s'arrêterait à 596 → 600
        assertEquals(-300f, RowsBringIntoView.snapHero(-304f, 900f, -260f, hero), 0.01f)
    }

    @Test fun horsDeLaVedetteRienNeChange() {
        assertEquals(250f, RowsBringIntoView.snapHero(250f, 700f, 900f, hero), 0.01f)
        assertEquals(0f, RowsBringIntoView.snapHero(0f, 0f, 200f, hero), 0.01f)
        assertEquals(-100f, RowsBringIntoView.snapHero(-100f, 100f, -50f, hero), 0.01f)
    }
}
