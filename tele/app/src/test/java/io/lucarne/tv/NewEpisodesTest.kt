package io.lucarne.tv

import io.lucarne.tv.data.Episode
import io.lucarne.tv.data.NewEpisodes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NewEpisodesTest {
    private fun ep(id: Int, s: Int, n: Int) = Episode(id, "E$n", s, n, "mkv", null, null, null)
    private val seasons = mapOf(1 to listOf(ep(11, 1, 1), ep(12, 1, 2)), 2 to listOf(ep(22, 2, 2), ep(21, 2, 1)))

    @Test fun premierEpisodeApresLeDernierVu() {
        val n = NewEpisodes.next(7, seasons, setOf("ep:7:11", "ep:7:12"))!!
        assertEquals(21, n.episode.id); assertEquals(2, n.unseen)
    }
    @Test fun serieAJourOuJamaisVue() {
        assertNull(NewEpisodes.next(7, seasons, setOf("ep:7:22")))
        assertNull(NewEpisodes.next(7, seasons, setOf("ep:8:11")))
    }
    @Test fun seriesSuivies() {
        assertEquals(listOf(7, 9), NewEpisodes.followed(setOf("ep:7:11", "ep:7:12", "ep:9:1", "vod:3")))
    }
}
