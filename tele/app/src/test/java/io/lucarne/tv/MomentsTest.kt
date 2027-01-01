package io.lucarne.tv

import io.lucarne.tv.ui.GuideJours
import io.lucarne.tv.ui.Minuterie
import io.lucarne.tv.ui.saisonsEnOrdre
import org.junit.Assert.*
import org.junit.Test
import java.util.Calendar

class MomentsTest {
    private fun a(h: Int, m: Int = 0) = Calendar.getInstance().apply { clear(); set(2027, Calendar.JANUARY, 4, h, m) }.timeInMillis / 1000   // un lundi

    @Test fun momentsDuGuide() {
        val l = GuideJours.liste(a(15))
        assertEquals(listOf("Maintenant", "Ce soir", "Demain", "Demain soir", "Mercredi", "Mercredi soir", "Jeudi", "Jeudi soir"), l.map { it.nom })
        assertEquals(0L, l[0].debut); assertEquals(a(20), l[1].debut)
        assertEquals(a(20) + 12 * 3600, l[2].debut)   // demain, 8 h
        assertTrue(l.drop(1).zipWithNext().all { (x, y) -> x.debut + x.minutes * 60 <= y.debut })   // rien ne se chevauche
        assertFalse(GuideJours.liste(a(21)).any { it.nom == "Ce soir" })
        assertEquals(l.size, l.map { it.nom }.toSet().size)
    }
    @Test fun minuterie() {
        Minuterie.dans(30, 1_000L); assertEquals(1_801_000L, Minuterie.fin.value)
        assertEquals(1_800_000L, Minuterie.reste(Minuterie.fin.value, 1_000L)); assertNull(Minuterie.reste(Minuterie.fin.value, 2_000_000L)); assertNull(Minuterie.reste(0L, 5L))
        Minuterie.annuler(); assertEquals(0L, Minuterie.fin.value)
    }
    @Test fun bonusEnDernier() = assertEquals(listOf(1, 2, 0), saisonsEnOrdre(listOf(0, 1, 2)))
}
