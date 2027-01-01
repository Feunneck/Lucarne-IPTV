package io.lucarne.tv

import io.lucarne.tv.data.EpgEntry
import io.lucarne.tv.data.Reminder
import io.lucarne.tv.data.ReminderCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Rappels récurrents. */
class ReminderRepeatTest {
    private val day = 86_400L
    private val now = 1_000_000L
    private val quoti = Reminder(1, "TF1", null, "Star Academy, la quotidienne", now - 3600, now - 600, repeat = 1)

    @Test fun recurrentAvanceAuLendemain() {
        val l = ReminderCodec.clean(listOf(quoti), now)
        assertEquals(1, l.size)
        assertEquals(quoti.start + day, l[0].start)
        assertEquals(quoti.key, l[0].key)   // même rappel d'un jour à l'autre : la clé ne dépend pas de l'heure
    }

    @Test fun hebdoAvanceDUneSemaineEtSuitLeTitre() {
        val hebdo = quoti.copy(title = "L'amour est dans le pré", repeat = 7)
        val next = ReminderCodec.clean(listOf(hebdo), now)[0]
        assertEquals(hebdo.start + 7 * day, next.start)
        assertTrue(next.matches(1, "L'AMOUR EST DANS LE PRE", now + 12345))   // même titre, n'importe quelle date
        assertFalse(next.matches(2, "L'amour est dans le pré", now))           // autre chaîne
        assertEquals(next, ReminderCodec.decode(ReminderCodec.encode(listOf(next)))[0])
    }

    @Test fun heureReelleDansLeGuide() {
        val r = quoti.copy(start = now + 600, stop = now + 3000)
        val guide = listOf(
            EpgEntry("Le journal", "", now, now + 900, false),
            EpgEntry("Star Academy, la quotidienne", "", now + 1080, now + 3500, false),   // 8 min plus tard que prévu
            EpgEntry("Star Academy, la quotidienne", "", now + day, now + day + 2400, false))
        assertEquals(now + 1080, ReminderCodec.findInGuide(r, guide)!!.start)
        assertNull(ReminderCodec.findInGuide(r, guide.take(1)))
    }
}
