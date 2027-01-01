package io.lucarne.tv

import io.lucarne.tv.data.LiveChannel
import io.lucarne.tv.data.LiveGroup
import io.lucarne.tv.data.SportBoard
import io.lucarne.tv.data.SportEvent
import io.lucarne.tv.data.Sport
import io.lucarne.tv.data.TvRights
import io.lucarne.tv.data.Xmltv
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Guide XML TV Fr : lecture en flux, chaînes de sport seulement, chaîne exacte d'un match. */
class XmltvTest {
    private val xml = """<?xml version="1.0" encoding="UTF-8"?>
<tv>
  <channel id="Ligue1Plus2.fr">
    <display-name>Ligue 1+ 2</display-name>
  </channel>
  <channel id="CanalPlusLive1.fr">
    <display-name>Canal+ Live 1</display-name>
  </channel>
  <channel id="Mangas.fr">
    <display-name>Mangas</display-name>
  </channel>
  <programme start="20261107185200 +0100" stop="20261107210000 +0100" channel="Ligue1Plus2.fr">
    <title lang="fr">Football : Ligue 1 McDonald's</title>
    <sub-title lang="fr">Auxerre / Paris FC</sub-title>
  </programme>
  <programme start="20261107143000 +0100" stop="20261107163000 +0100" channel="CanalPlusLive1.fr">
    <title lang="fr">Toulouse / ASM Clermont</title>
  </programme>
  <programme start="20261107185000 +0100" stop="20261107200000 +0100" channel="Mangas.fr">
    <title lang="fr">Mangas matin</title>
  </programme>
</tv>""".lines()

    private fun ch(id: Int, name: String) = LiveGroup(name.lowercase(), name, listOf(LiveChannel(id, id, name, null, "e$id", "1", true)), setOf("1"))

    @Test fun lecture() {
        val p = Xmltv.parse(xml.iterator(), 0, Long.MAX_VALUE)
        assertEquals(listOf("Ligue 1+ 2", "Canal+ Live 1"), p.map { it.ch })   // Mangas n est pas gardée
        assertEquals("Football : Ligue 1 McDonald's | Auxerre / Paris FC", p[0].title)
        // 18:52 à Paris (UTC+1) = 17:52 UTC
        assertEquals(io.lucarne.tv.data.FootballData.parseUtc("2026-11-07T17:52:00Z"), p[0].start)
    }

    @Test fun nomsFournisseur() {
        assertEquals("match 2 ligue 1+", Xmltv.providerNames("Ligue 1+ 2")[0])
        assertEquals("match 1 ligue 1+", Xmltv.providerNames("Ligue 1+").last())
        assertEquals("canal+ live 1", Xmltv.providerNames("Canal+ Live 1")[0])
    }

    @Test fun chaineExacteDuMatch() {
        val idx = Xmltv.Index(Xmltv.parse(xml.iterator(), 0, Long.MAX_VALUE))
        val m1 = ch(1, "MATCH 1 · LIGUE 1+"); val m2 = ch(2, "MATCH 2 · LIGUE 1+"); val live1 = ch(3, "CANAL+ LIVE 1"); val cp = ch(4, "CANAL+")
        val byName = listOf(m1, m2, live1, cp).associateBy { TvRights.norm(it.title) }
        val byBc = mapOf(TvRights.Bc.LIGUE1PLUS to listOf(m1, m2), TvRights.Bc.CANAL to listOf(cp, live1))
        val aux = SportEvent("a", io.lucarne.tv.data.FootballData.parseUtc("2026-11-07T18:00:00Z")!!, "Auxerre", "Paris FC", null, null, null, null, "Ligue 1", "SCHEDULED", null, null)
        val c = SportBoard.card(aux, byBc, { null }, idx, { byName[it] })
        assertEquals(m2, c.sure); assertEquals("Ligue 1+ 2", c.tvName)
        val rug = SportEvent("r", io.lucarne.tv.data.FootballData.parseUtc("2026-11-07T13:30:00Z")!!, "Stade Toulousain", "Clermont Auvergne", null, null, null, null,
            "Top 14", "SCHEDULED", null, null, kind = Sport.Kind.RUGBY)
        assertEquals(live1, SportBoard.card(rug, byBc, { null }, idx, { byName[it] }).sure)
        // match absent du guide : pas de chaîne inventée
        val other = aux.copy(home = "Lens", away = "Marseille")
        assertNull(SportBoard.card(other, byBc, { null }, idx, { byName[it] }).tvName)
    }
}
