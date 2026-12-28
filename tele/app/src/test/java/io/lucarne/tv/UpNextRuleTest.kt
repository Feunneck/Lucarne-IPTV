package io.lucarne.tv

import io.lucarne.tv.data.UpNextRule
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Carte « Épisode suivant » : 30 s avant la fin réelle du fichier, jamais avant. */
class UpNextRuleTest {
    private val ep = 42 * 60_000L   // épisode de 42 min

    @Test fun seuilA30s() {
        assertFalse(UpNextRule.show(ep, ep - 90_000))   // l'ancien seuil (90 s) : plus de carte
        assertFalse(UpNextRule.show(ep, ep - 30_001))
        assertTrue(UpNextRule.show(ep, ep - 30_000))
        assertTrue(UpNextRule.show(ep, ep - 1_000))
        assertTrue(UpNextRule.show(ep, ep))
    }

    @Test fun dureeInconnueOuFausse() {
        assertFalse(UpNextRule.show(Long.MIN_VALUE + 1, 10_000))   // C.TIME_UNSET de Media3
        assertFalse(UpNextRule.show(0, 0))
        assertFalse(UpNextRule.show(-1, 5_000))
        assertFalse(UpNextRule.show(ep, ep + 5_000))   // position au-delà de la durée
        assertFalse(UpNextRule.show(ep, -1))
    }

    @Test fun episodeTresCourt() {
        assertFalse(UpNextRule.show(50_000, 40_000))   // moins d'une minute : seulement la carte de la fin du fichier
        assertFalse(UpNextRule.show(60_000, 45_000))
        assertTrue(UpNextRule.show(61_000, 31_000))
    }

    @Test fun sautDansLes30DernieresSecondes() {
        assertTrue(UpNextRule.show(ep, ep - 12_000))   // saut direct depuis le début
    }

    @Test fun retourEnArriereCacheLaCarte() {
        assertTrue(UpNextRule.backBefore(ep, ep - 45_000))
        assertFalse(UpNextRule.backBefore(ep, ep - 20_000))
        assertFalse(UpNextRule.backBefore(ep, ep))         // fin du fichier : la carte de la fin reste
        assertFalse(UpNextRule.backBefore(Long.MIN_VALUE + 1, 0))
    }
}
