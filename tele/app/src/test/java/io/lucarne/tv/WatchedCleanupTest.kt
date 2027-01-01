package io.lucarne.tv

import io.lucarne.tv.data.ContinueEntry
import io.lucarne.tv.data.Prefs
import io.lucarne.tv.data.WatchedCleanup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchedCleanupTest {
    private fun next(sid: Int, eid: Int, s: Int, n: Int, isNext: Boolean = true) =
        ContinueEntry("ep:$sid:$eid", 0L, 0L, 1L, "FBI", null, "S$s E$n · Titre", isNext)
    private val one: (Int) -> Pair<String, Boolean>? = { if (it == 5) "grp" to true else null }
    private fun epn(s: Int, n: Int) = Prefs.sharedEpisodeKey("grp", s, n)

    @Test fun cleSeuleSansEpisodeEstEnTrop() {
        val watched = setOf("ep:5:100", epn(1, 3), epn(1, 4))   // E3 vu normalement, E4 seulement par la clé commune
        assertEquals(listOf(epn(1, 4)), WatchedCleanup.suspects(watched, listOf(next(5, 104, 1, 4)), one))
    }

    @Test fun episodeVuNormalementResteVu() {
        val watched = setOf("ep:5:104", epn(1, 4))
        assertTrue(WatchedCleanup.suspects(watched, listOf(next(5, 104, 1, 4)), one).isEmpty())
    }

    @Test fun plusieursVersionsOnNeTouchePas() {
        val watched = setOf(epn(1, 4))
        assertTrue(WatchedCleanup.suspects(watched, listOf(next(5, 104, 1, 4)), { "grp" to false }).isEmpty())
    }

    @Test fun seulementLesEpisodesEnAttente() {
        val watched = setOf(epn(1, 4))
        assertTrue(WatchedCleanup.suspects(watched, listOf(next(5, 104, 1, 4, isNext = false)), one).isEmpty())
        assertTrue(WatchedCleanup.suspects(watched, listOf(ContinueEntry("vod:9", 10L, 20L, 1L, "Film", null, "", true)), one).isEmpty())
    }

    @Test fun sansSousTitreLisibleOuSerieIntrouvable() {
        val watched = setOf(epn(1, 4))
        assertTrue(WatchedCleanup.suspects(watched, listOf(ContinueEntry("ep:5:104", 0L, 0L, 1L, "FBI", null, "Épisode suivant", true)), one).isEmpty())
        assertTrue(WatchedCleanup.suspects(watched, listOf(next(7, 104, 1, 4)), one).isEmpty())   // série 7 inconnue
    }

    @Test fun nettoyageCompletSeulementSiToutEstExamine() {
        assertTrue(WatchedCleanup.complete(listOf(next(5, 104, 1, 4)), one))
        assertFalse(WatchedCleanup.complete(listOf(next(5, 104, 1, 4), next(7, 204, 2, 1)), one))
        assertTrue(WatchedCleanup.complete(emptyList(), one))
    }
}
