package io.lucarne.tv

import io.lucarne.tv.data.FinDeTitre
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FinDeTitreTest {
    private val min = 60_000L

    @Test fun unFilmArreteAuGeneriqueEstVu() {
        // Hérédité : 2 h 07, arrêté à 2 h 03 (encore 4 min) : le générique
        assertTrue(FinDeTitre.atteinte(123 * min + 24_000, 127 * min, episode = false))
    }


    @Test fun unFilmEnCoursNEstPasVu() {
        assertFalse(FinDeTitre.atteinte(100 * min, 127 * min, episode = false))
        assertFalse(FinDeTitre.atteinte(115 * min, 127 * min, episode = false))   // encore 12 min
    }

    @Test fun lesMargesSontBornees() {
        assertTrue(FinDeTitre.marge(20 * min, episode = true) == 90_000L)     // court : au moins 1 min 30
        assertTrue(FinDeTitre.marge(300 * min, episode = false) == 600_000L)  // très long : au plus 10 min
        assertTrue(FinDeTitre.marge(60 * min, episode = true) == 180_000L)    // épisode d'une heure : 3 min
        assertFalse(FinDeTitre.atteinte(10 * min, 0L, episode = false))       // durée inconnue : jamais vu
    }
}
