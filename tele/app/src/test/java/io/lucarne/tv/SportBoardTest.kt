package io.lucarne.tv

import io.lucarne.tv.data.ChannelFinder
import io.lucarne.tv.data.EpgEntry
import io.lucarne.tv.data.Espn
import io.lucarne.tv.data.FootballData
import io.lucarne.tv.data.LiveChannel
import io.lucarne.tv.data.LiveGroup
import io.lucarne.tv.data.Sport
import io.lucarne.tv.data.SportBoard
import io.lucarne.tv.data.SportEvent
import io.lucarne.tv.data.TvRights
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SportBoardTest {
    @org.junit.Before fun horlogeFigee() { io.lucarne.tv.data.SportEvent.nowSec = { 0L } }
    private fun ch(id: Int, name: String) = LiveGroup(name.lowercase(), name, listOf(LiveChannel(id, id, name, null, "e$id", "1", true)), setOf("1"))

    private val ligue1 = """{"events":[{"id":"401","date":"2026-11-07T20:05Z","name":"Troyes at Paris Saint-Germain",
      "competitions":[{"date":"2026-11-07T20:05Z","status":{"period":2,"displayClock":"67'","type":{"name":"STATUS_SECOND_HALF","state":"in"}},
      "competitors":[{"homeAway":"home","score":"2","team":{"displayName":"Paris Saint-Germain","shortDisplayName":"Paris SG","abbreviation":"PSG","logo":"https://a.espncdn.com/i/teamlogos/soccer/500/160.png"}},
                     {"homeAway":"away","score":"0","team":{"displayName":"Troyes","shortDisplayName":"Troyes","abbreviation":"TRO","logo":"https://a.espncdn.com/i/teamlogos/soccer/500/3.png"}}]}]},
      {"id":"402","date":"2026-11-08T19:45Z","name":"Marseille at Lens","competitions":[{"date":"2026-11-08T19:45Z","status":{"type":{"name":"STATUS_SCHEDULED","state":"pre"}},
      "competitors":[{"homeAway":"home","score":"0","team":{"displayName":"Lens","shortDisplayName":"Lens"}},{"homeAway":"away","score":"0","team":{"displayName":"Marseille","shortDisplayName":"Marseille"}}]}]}]}"""

    @Test fun espnFoot() {
        val l = Espn.parse(ligue1, Espn.LEAGUES.first { it.comp == "Ligue 1" })
        assertEquals(2, l.size)
        val psg = l[0]
        assertEquals("Paris SG", psg.home); assertEquals("Troyes", psg.away)
        assertEquals(2, psg.scoreHome); assertEquals(0, psg.scoreAway)
        assertTrue(psg.live)
        assertEquals("EN DIRECT · 67'", psg.liveLabel())
        assertEquals(FootballData.parseUtc("2026-11-07T20:05:00Z"), psg.startSec)
        // avant le match : pas de score « 0 – 0 » trompeur
        assertNull(l[1].scoreHome)
    }

    @Test fun espnBleusSeulement() {
        val j = """{"events":[{"id":"1","date":"2026-11-12T17:00Z","competitions":[{"status":{"type":{"state":"pre"}},"competitors":[
            {"homeAway":"home","team":{"displayName":"Armenia","shortDisplayName":"Armenia"}},{"homeAway":"away","team":{"displayName":"Cyprus","shortDisplayName":"Cyprus"}}]}]},
            {"id":"2","date":"2026-11-12T19:45Z","competitions":[{"status":{"type":{"state":"pre"}},"competitors":[
            {"homeAway":"home","team":{"displayName":"Italy","shortDisplayName":"Italy"}},{"homeAway":"away","team":{"displayName":"France","shortDisplayName":"France"}}]}]}]}"""
        val l = Espn.parse(j, Espn.LEAGUES.first { it.comp == "Match amical" })
        assertEquals(1, l.size)
        assertEquals("Italie", l[0].home); assertEquals("France", l[0].away)
    }

    @Test fun espnF1ParSeance() {
        val j = """{"events":[{"id":"9","name":"MSC Cruises São Paulo Grand Prix","date":"2026-11-06T15:30Z","competitions":[
            {"id":"91","date":"2026-11-07T14:30Z","type":{"abbreviation":"Qual"},"status":{"type":{"state":"pre"}}},
            {"id":"92","date":"2026-11-08T17:00Z","type":{"abbreviation":"Race"},"status":{"type":{"state":"pre"}}}]}]}"""
        val l = Espn.parse(j, Espn.LEAGUES.first { it.comp == "Formule 1" })
        assertEquals(listOf("GP de São Paulo · Qualifications", "GP de São Paulo · Course"), l.map { it.title })
        assertEquals(Sport.Kind.MOTOR, l[0].kind)
    }

    @Test fun diffuseursEtChaines() {
        val all = listOf("MATCH DU DIMANCHE SOIR · LIGUE 1+", "MATCH 10 · LIGUE 1+", "MATCH 2 · LIGUE 1+", "MULTIPLEX · LIGUE 1+", "LIGUE 1+",
            "DAZN LE MAG DIMANCHE SOIR · LIGUE 1", "beIN SPORTS MAX 4", "beIN SPORTS 1", "BEIN SPORTS 2", "CANAL+", "CANAL+ FOOT", "CANAL+ CINEMA",
            "CANAL+ LIVE 3", "CANAL+ SPORT 360", "PLAY SPORT 1 · BE", "PICKX+ SPORTS 1 · BE", "TF1", "TMC", "FRANCE 2", "FRANCE 3 ALSACE")
        fun find(bc: TvRights.Bc) = ChannelFinder.find(bc, all, { it }, { emptyList() })
        assertEquals(listOf("LIGUE 1+", "MULTIPLEX · LIGUE 1+", "MATCH 2 · LIGUE 1+", "MATCH 10 · LIGUE 1+", "MATCH DU DIMANCHE SOIR · LIGUE 1+"),
            find(TvRights.Bc.LIGUE1PLUS))
        assertEquals(listOf("beIN SPORTS 1", "BEIN SPORTS 2", "beIN SPORTS MAX 4"), find(TvRights.Bc.BEIN))
        assertEquals(listOf("CANAL+ FOOT", "CANAL+ SPORT 360", "CANAL+", "CANAL+ LIVE 3"), find(TvRights.Bc.CANAL))
        assertEquals(listOf("TF1", "TMC"), find(TvRights.Bc.TF1_TMC))
        assertEquals(listOf("FRANCE 2"), find(TvRights.Bc.FRANCETV))
    }

    @Test fun chaineChoisieParLeGuide() {
        val m1 = ch(1, "MATCH 1 · LIGUE 1+"); val m2 = ch(2, "MATCH 2 · LIGUE 1+")
        val ev = SportEvent("x", 1_000_000L, "Lens", "Marseille", null, null, null, null, "Ligue 1", "SCHEDULED", null, null)
        val guide = mapOf(m2.key to listOf(EpgEntry("Ligue 1 : RC Lens / Olympique de Marseille", "", 1_000_000L - 15 * 60, 1_000_000L + 120 * 60, true)))
        val c = SportBoard.card(ev, mapOf(TvRights.Bc.LIGUE1PLUS to listOf(m1, m2)), { guide[it.key] })
        assertEquals(m2, c.sure)
        // sans guide : deux chaînes possibles, pas de chaîne sûre, mais jamais « aucune chaîne »
        val c2 = SportBoard.card(ev, mapOf(TvRights.Bc.LIGUE1PLUS to listOf(m1, m2)), { null })
        assertNull(c2.sure); assertEquals(2, c2.channels.size); assertTrue(c2.canWatch)
        // une émission d'une autre heure ne compte pas
        val late = mapOf(m1.key to listOf(EpgEntry("Lens - Marseille", "", 1_000_000L + 5 * 3600, 1_000_000L + 7 * 3600, true)))
        assertNull(SportBoard.card(ev, mapOf(TvRights.Bc.LIGUE1PLUS to listOf(m1, m2)), { late[it.key] }).sure)
    }

    @Test fun rangeesStables() {
        val now = 2_000_000L
        val evs = listOf(
            SportEvent("a", now - 600, "Paris SG", "Troyes", null, null, null, null, "Ligue 1", "IN_PLAY", 1, 0),
            SportEvent("b", now + 3600, "Toulouse", "Clermont", null, null, null, null, "Top 14", "SCHEDULED", null, null, kind = Sport.Kind.RUGBY),
        )
        val b = SportBoard.build(evs, emptyMap(), { null }, now, now + 86400, now + 2 * 86400, "Ce soir", null)
        assertEquals(listOf("Football", "Rugby"), b.rows.map { it.title })
        assertEquals("ev:a", b.hero?.key)
        // l'identifiant d'une rangée ne dépend pas des autres rangées (le focus retenu ne change pas de rangée)
        val b2 = SportBoard.build(evs.drop(1), emptyMap(), { null }, now, now + 86400, now + 2 * 86400, "Ce soir", null)
        assertEquals(b.rows.first { it.title == "Rugby" }.id, b2.rows.first { it.title == "Rugby" }.id)
    }

    /** Liga : « DAZN LALIGA n » = n-ième match du jour. */
    @Test fun ligaParOrdreDuJour() {
        val l1 = ch(1, "DAZN LALIGA 1"); val l2 = ch(2, "DAZN LALIGA 2"); val d1 = ch(3, "DISNEY+ 1")
        val t = FootballData.parseUtc("2026-11-07T13:00:00Z")!!
        fun ev(id: String, at: Long, h: String, a: String) = SportEvent(id, at, h, a, null, null, null, null, "Liga", "SCHEDULED", null, null)
        val evs = listOf(ev("b", t + 8100, "Espanyol", "Deportivo"), ev("a", t, "Málaga", "Racing"))
        val b = SportBoard.build(evs, mapOf(TvRights.Bc.DAZN_LIGA to listOf(l1, l2, d1)), { null }, t - 3600, t + 86400, t + 2 * 86400, "Ce soir", null)
        assertEquals(l1, b.cards.first { it.ev.id == "a" }.sure)
        assertEquals(l2, b.cards.first { it.ev.id == "b" }.sure)
    }
}
