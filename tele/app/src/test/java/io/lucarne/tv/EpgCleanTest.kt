package io.lucarne.tv

import io.lucarne.tv.data.EpgClean
import io.lucarne.tv.data.EpgEntry
import org.junit.Assert.assertEquals
import org.junit.Test

class EpgCleanTest {
    private fun e(id: Long, hhmm: String, title: String): EpgEntry {
        val (h, m) = hhmm.split(':').map { it.toInt() }
        val start = 1793833200L + h * 3600 + m * 60
        return EpgEntry(title, "", start, start + 600, false, id)
    }

    @Test fun lesJournauxFantomesDeFrance2SontRetires() {
        val guide = listOf(
            e(377841501, "12:00", "Journal 13h00"), e(377841502, "12:45", "La minute des Maternelles"),
            e(377841503, "12:55", "Journal Météo Climat"), e(378926560, "13:00", "Journal 13h00"),
            e(377841504, "13:40", "Journal Météo Climat"), e(377841505, "13:45", "La p'tite librairie"),
            e(377841512, "19:00", "Journal 20h00"), e(377841513, "19:10", "N'oubliez pas les paroles"),
            e(377841514, "19:55", "Journal Météo Climat"), e(378926571, "20:00", "Journal 20h00"),
        )
        val clean = EpgClean.dedupe(guide)
        assertEquals(listOf("13:00"), clean.filter { it.title == "Journal 13h00" }.map { hhmm(it.start) })
        assertEquals(listOf("20:00"), clean.filter { it.title == "Journal 20h00" }.map { hhmm(it.start) })
        // les vraies répétitions (Météo à 12:55, 13:40 et 19:55) ne sont pas touchées
        assertEquals(3, clean.count { it.title == "Journal Météo Climat" })
        assertEquals(8, clean.size)
    }

    @Test fun lesVraiesRediffusionsRestent() {
        val guide = listOf(e(377900101, "12:55", "Petits plats en équilibre"), e(377900103, "13:50", "Petits plats en équilibre"),
            e(377900110, "20:45", "Petits plats en équilibre"), e(377900111, "21:05", "Petits plats en équilibre"))
        assertEquals(guide, EpgClean.dedupe(guide))
    }

    @Test fun sansIdentifiantRienNeChange() {
        val guide = listOf(e(0, "12:00", "Journal"), e(0, "13:00", "Journal"))
        assertEquals(guide, EpgClean.dedupe(guide))
    }

    private fun hhmm(s: Long): String { val m = (s - 1793833200L) / 60; return "%02d:%02d".format(m / 60, m % 60) }
}
