package io.lucarne.tv

import io.lucarne.tv.data.FinDeTitre
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FinDeTitreTest {
    private val min = 60_000L

    @Test fun unFilmArreteAuGeneriqueEstVu() {
        // Hérédité : 2 h 07, arrêté à 2 h 03 (encore 4 min) : le générique
        assertTrue(FinDeTitre.atteinte(123 * min + 24_000, 127 * min))
    }


    @Test fun unFilmEnCoursNEstPasVu() {
        assertFalse(FinDeTitre.atteinte(100 * min, 127 * min))
        assertFalse(FinDeTitre.atteinte(115 * min, 127 * min))   // encore 12 min
    }

    @Test fun lesSixDerniersPourCent() {
        assertTrue(FinDeTitre.atteinte(95 * min, 100 * min)); assertFalse(FinDeTitre.atteinte(94 * min, 100 * min))
        assertFalse(FinDeTitre.atteinte(10 * min, 0L))   // durée inconnue : jamais vu
    }
}
