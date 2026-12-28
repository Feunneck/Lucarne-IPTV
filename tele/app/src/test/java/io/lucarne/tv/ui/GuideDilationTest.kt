package io.lucarne.tv.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GuideDilationTest {
    private val min = GuideDilation.MIN_DP
    private fun start(w: FloatArray, k: Int) = w.take(k).sum()

    @Test fun uneCaseCourteAtteintLeMinimumEtLaSuivanteResteAlignee() {
        val base = listOf(400f, 20f, 400f)   // météo de 5 min entre deux émissions
        val w = GuideDilation.widths(base)
        assertEquals(min, w[1], 0.01f)
        assertEquals(base.sum(), w.sum(), 0.01f)
        assertEquals(start(base.toFloatArray(), 2), start(w, 2), 0.01f)   // début de la 3e émission inchangé
        assertEquals(400f, w[2], 0.01f)
    }

    @Test fun casDeLaStarAcademy() {
        // TF1 : Demain nous appartient 45 min, Météo 5, JT 45, My Million 10, Météo 10, Canteloup 5, puis Star Academy 80 (4 dp/min)
        val base = listOf(180f, 20f, 180f, 40f, 40f, 20f, 320f)
        val w = GuideDilation.widths(base)
        for (k in listOf(1, 3, 4, 5)) assertEquals(min, w[k], 0.01f)
        assertEquals(start(base.toFloatArray(), 6), start(w, 6), 0.01f)   // la Star Academy commence toujours à 21 h 10
        assertEquals(320f, w[6], 0.01f)
        assertEquals(base.sum(), w.sum(), 0.01f)
    }

    @Test fun gaucheTropPetite_laStarAcademyNeBougeJamais() {
        val base = listOf(180f, 40f, 40f, 20f, 320f)   // une seule émission à gauche : 102 dp à prendre au plus sur 134
        val w = GuideDilation.widths(base)
        assertEquals(base.sum(), w.sum(), 0.01f)
        assertEquals(start(base.toFloatArray(), 4), start(w, 4), 0.01f)   // l'émission suivante reste sous son heure
        assertEquals(320f, w[4], 0.01f)
        assertTrue(w[1] > 40f)   // les cases courtes gagnent ce qu'on a pu prendre
    }

    @Test fun groupeAuBordGaucheSansDonneuse_rienNeBouge() {
        val base = listOf(20f, 20f, 400f)   // début de la fenêtre : rien à gauche
        assertEquals(base, GuideDilation.widths(base).toList())
    }

    @Test fun plusieursDonneusesAGauche() {
        val base = listOf(150f, 150f, 20f, 24f, 300f)
        val w = GuideDilation.widths(base)
        assertEquals(min, w[2], 0.01f); assertEquals(min, w[3], 0.01f)
        assertEquals(300f, w[4], 0.01f)
        assertTrue(w[0] >= min && w[1] >= min)
        assertEquals(base.sum(), w.sum(), 0.01f)
    }

    @Test fun gaucheInsuffisante_pasDeComplementADroite() {
        val w = GuideDilation.widths(listOf(100f, 20f, 400f))   // la 1re ne peut donner que 22 dp
        assertEquals(78f, w[0], 0.01f); assertEquals(42f, w[1], 0.01f)
        assertEquals(400f, w[2], 0.01f)
    }

    @Test fun ligneDePetitesCases_rienNeSePerd() {
        val base = listOf(30f, 40f, 50f)
        val w = GuideDilation.widths(base)
        assertEquals(base.sum(), w.sum(), 0.01f)
        assertTrue(w.all { it > 0f })
    }

    @Test fun lesCasesDejaLargesNeBougentPas() {
        val base = listOf(120f, 200f, 90f)
        assertEquals(base, GuideDilation.widths(base).toList())
    }
}
