package io.lucarne.tv.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EndAtTest {
    private val now = java.util.Calendar.getInstance().apply { set(2026, 10, 16, 21, 0, 0); set(java.util.Calendar.MILLISECOND, 0) }.timeInMillis

    @Test fun dureeInconnue() { assertNull(endAt(null, null, now)); assertNull(endAt(0, null, now)) }
    @Test fun lancement() = assertEquals("fin à 22:53", endAt(113, null, now))
    @Test fun reprise() = assertEquals("fin à 21:13", endAt(113, 100 * 60_000L, now))
    @Test fun presqueFini() = assertNull(endAt(113, 112 * 60_000L + 30_000L, now))
    @Test fun durees() {
        assertEquals(113, durationMinutes("01:53:20")); assertEquals(113, durationMinutes("113:20"))
        assertNull(durationMinutes("")); assertNull(durationMinutes(null)); assertNull(durationMinutes("00:00:00"))
    }
}
