package io.lucarne.tv

import io.lucarne.tv.data.Reminder
import io.lucarne.tv.data.ReminderCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReminderCodecTest {
    private val now = 1_000_000L
    private fun r(ch: Int, start: Long, title: String = "Match") = Reminder(ch, "Canal+ Sport", null, title, start, start + 7200)

    @Test fun allerRetourJson() {
        val list = listOf(r(1, now + 600), r(2, now + 60, "Journal").copy(icon = "http://logo"))
        assertEquals(list, ReminderCodec.decode(ReminderCodec.encode(list)))
    }

    @Test fun ajoutRemplaceLeMemeEtTrie() {
        var l = ReminderCodec.add(emptyList(), r(1, now + 600), now)
        l = ReminderCodec.add(l, r(2, now + 300), now)
        l = ReminderCodec.add(l, r(1, now + 600, "Titre corrigé"), now)   // même chaîne, même heure : remplacé
        assertEquals(listOf(now + 300, now + 600), l.map { it.start })
        assertEquals("Titre corrigé", l.last().title)
    }

    @Test fun lesRappelsPassesSontRetires() {
        val fini = Reminder(3, "x", null, "fini", now - 9000, now - 10)
        val enCours = Reminder(4, "x", null, "en cours", now - 600, now + 600)   // gardé : « Regarder » reste possible
        val l = ReminderCodec.clean(listOf(fini, enCours, r(5, now + 60)), now)
        assertEquals(listOf(4, 5), l.map { it.channelId })
        assertTrue(ReminderCodec.decode("pas du json").isEmpty())
        assertEquals("5:${now + 60}", r(5, now + 60).key)
    }
}
