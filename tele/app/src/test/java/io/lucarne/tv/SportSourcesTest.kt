package io.lucarne.tv

import io.lucarne.tv.data.ApiSports
import io.lucarne.tv.data.Jolpica
import io.lucarne.tv.data.Sport
import io.lucarne.tv.data.SportBudget
import io.lucarne.tv.data.SportEvent
import io.lucarne.tv.data.SportMerge
import io.lucarne.tv.data.SportPicks
import io.lucarne.tv.data.TheSportsDb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SportSourcesTest {
    @org.junit.Before fun horlogeFigee() { io.lucarne.tv.data.SportEvent.nowSec = { 0L } }
    private fun res(n: String) = javaClass.classLoader!!.getResource("sport/$n")!!.readText()

    private fun ev(id: String, start: Long, h: String, a: String, kind: Sport.Kind = Sport.Kind.FOOT, comp: String = "Ligue 1", status: String = "SCHEDULED",
                   crest: String? = null, title: String? = null) =
        SportEvent(id, start, h, a, null, null, crest, null, comp, status, null, null, kind = kind, title = title)

    @Test fun apiSportsFootballNeGardeQueLesLiguesSuivies() {
        val l = ApiSports.parse(res("apisports-football.json"), Sport.Kind.FOOT)
        // 204 matchs ce jour-là, presque tous des petites ligues : seules les compétitions suivies restent
        assertTrue(l.size < 30)
        assertTrue(l.all { it.comp in setOf("Ligue 1", "Ligue 2", "Coupe de France", "Ligue des champions", "Europa League", "Conference League",
            "Premier League", "Liga", "Serie A", "Bundesliga", "Ligue des nations", "Match amical", "Coupe du monde", "Euro", "Qualifications Coupe du monde") })
        // matchs amicaux : seulement ceux de la France
        assertTrue(l.filter { it.comp == "Match amical" }.all { it.home == "France" || it.away == "France" })
    }

    @Test fun apiSportsBasketNbaEtEuroleague() {
        val l = ApiSports.parse(res("apisports-basketball.json"), Sport.Kind.BASKET)
        assertTrue(l.any { it.comp == "NBA" })
        assertTrue(l.none { it.comp == "NCAA" })
        val e = l.first { it.comp == "NBA" }
        assertNotNull(e.homeCrest); assertTrue(e.id.startsWith("as:basket:"))
        assertEquals(Sport.Kind.BASKET, e.kind)
    }

    @Test fun apiSportsHeureEnSecondesUtc() {
        val l = ApiSports.parse(res("apisports-basketball.json"), Sport.Kind.BASKET)
        val all = l + ApiSports.parse(res("apisports-football.json"), Sport.Kind.FOOT)
        assertTrue(all.all { it.startSec in 1794268800L..1794441600L })
    }

    @Test fun apiSportsEtats() {
        assertEquals("IN_PLAY", ApiSports.status("2H", 67, Sport.Kind.FOOT).first)
        assertEquals("67'", ApiSports.status("2H", 67, Sport.Kind.FOOT).third)
        assertEquals("PAUSED", ApiSports.status("HT", null, Sport.Kind.RUGBY).first)
        assertEquals("3e quart-temps", ApiSports.status("Q3", null, Sport.Kind.BASKET).third)
        assertEquals("FINISHED", ApiSports.status("FT", null, Sport.Kind.FOOT).first)
        assertEquals("POSTPONED", ApiSports.status("PST", null, Sport.Kind.FOOT).first)
        assertEquals("SCHEDULED", ApiSports.status("NS", null, Sport.Kind.FOOT).first)
    }

    @Test fun apiSportsErreurDePlan() {
        assertEquals("Free plans do not have access to this date", ApiSports.error("""{"errors":{"plan":"Free plans do not have access to this date"},"response":[]}"""))
        assertNull(ApiSports.error("""{"errors":[],"response":[]}"""))
    }

    @Test fun rugbyParLeNomDeLaLigue() {
        assertEquals("Top 14", ApiSports.rugbyComp("Top 14"))
        assertEquals("Champions Cup", ApiSports.rugbyComp("European Rugby Champions Cup"))
        assertEquals("Nations Championship", ApiSports.rugbyComp("Autumn Nations Series"))
        assertNull(ApiSports.rugbyComp("Super Rugby Women"))
    }

    @Test fun jolpicaUneCarteParSeance() {
        val l = Jolpica.parse(res("jolpica-2026.json"))
        val vegas = l.filter { it.title?.startsWith("GP de Las Vegas") == true }
        assertTrue(vegas.any { it.title!!.endsWith("Course") })
        assertTrue(vegas.any { it.title!!.endsWith("Qualifications") })
        assertEquals(1795320000L, vegas.first { it.title!!.endsWith("Course") }.startSec)
        assertTrue(l.all { it.kind == Sport.Kind.MOTOR && it.comp == "Formule 1" })
    }

    @Test fun theSportsDbProchainMatch() {
        val l = TheSportsDb.parse(res("tsdb-top14.json"), "Top 14", Sport.Kind.RUGBY)
        assertEquals(1, l.size)
        assertEquals("Top 14", l[0].comp)
        assertNotNull(l[0].homeCrest)
    }

    @Test fun theSportsDbProgrammeDuJour() {
        val l = TheSportsDb.parse(res("tsdb-jour-rugby.json"), null, Sport.Kind.RUGBY)
        assertEquals(3, l.size)
        assertTrue(l.all { it.comp == "Nations Championship" })
        assertEquals("Pays de Galles", l[0].home)
    }

    @Test fun fusionMemeMatchDeuxSources() {
        val a = ev("fd:1", 1_000_000, "Paris Saint-Germain", "Olympique de Marseille")
        val b = ev("as:1", 1_000_000 + 600, "Paris Saint Germain", "Marseille", crest = "https://x/psg.png")
        val m = SportMerge.merge(listOf(listOf(a), listOf(b)))
        assertEquals(1, m.size)
        assertEquals("fd:1", m[0].id)                      // la source prioritaire garde son match
        assertEquals("https://x/psg.png", m[0].homeCrest)  // l'autre complète le blason
    }

    @Test fun fusionEquipesInversees() {
        val a = ev("x", 0, "Toulouse", "La Rochelle", Sport.Kind.RUGBY, "Top 14")
        val b = ev("y", 300, "La Rochelle", "Toulouse", Sport.Kind.RUGBY, "Top 14")
        assertEquals(1, SportMerge.merge(listOf(listOf(a), listOf(b))).size)
    }

    @Test fun fusionPasAuDelaDe15Minutes() {
        val a = ev("x", 0, "Lyon", "Nice"); val b = ev("y", 16 * 60, "Lyon", "Nice")
        assertEquals(2, SportMerge.merge(listOf(listOf(a), listOf(b))).size)
    }

    @Test fun fusionPasEntreDeuxSports() {
        val a = ev("x", 0, "Monaco", "Paris", Sport.Kind.FOOT); val b = ev("y", 0, "Monaco", "Paris", Sport.Kind.BASKET, "Betclic Élite")
        assertEquals(2, SportMerge.merge(listOf(listOf(a), listOf(b))).size)
    }

    @Test fun fusionF1ParSeance() {
        val c = ev("j", 100, "", "", Sport.Kind.MOTOR, "Formule 1", title = "GP de Las Vegas · Course")
        val e = ev("e", 400, "", "", Sport.Kind.MOTOR, "Formule 1", title = "GP de Las Vegas · Course")
        val q = ev("q", 200, "", "", Sport.Kind.MOTOR, "Formule 1", title = "GP de Las Vegas · Qualifications")
        assertEquals(2, SportMerge.merge(listOf(listOf(c), listOf(e, q))).size)
    }

    @Test fun fusionPrendLEtatEnDirectDUneAutreSource() {
        val a = ev("fd", 0, "Lens", "Lille")
        val b = ev("espn", 60, "Lens", "Lille", status = "IN_PLAY").copy(scoreHome = 1, scoreAway = 0, clock = "12'")
        val m = SportMerge.merge(listOf(listOf(a), listOf(b))).single()
        assertTrue(m.live); assertEquals(1, m.scoreHome); assertEquals("12'", m.clock)
    }

    @Test fun fusionNeRevientJamaisEnArriere() {
        val fini = ev("a", 0, "Lens", "Lille", status = "FINISHED").copy(scoreHome = 2, scoreAway = 1)
        val vieux = ev("b", 60, "Lens", "Lille", status = "SCHEDULED")
        val m = SportMerge.merge(listOf(listOf(fini), listOf(vieux))).single()
        assertTrue(m.finished); assertEquals(2, m.scoreHome)
        val fige = ev("c", 0, "Lens", "Lille", status = "PAUSED").copy(scoreHome = 3, scoreAway = 0)
        SportEvent.nowSec = { 6 * 3600L }
        val m2 = SportMerge.merge(listOf(listOf(fige), listOf(fini.copy(id = "d")))).single()
        assertEquals(2, m2.scoreHome); assertEquals(1, m2.scoreAway)
    }

    @Test fun choixSports() {
        assertTrue(SportPicks.wanted(ev("1", 0, "Lens", "Lille")))
        assertFalse(SportPicks.wanted(ev("2", 0, "Laval", "Caen", comp = "Ligue 2")))
        assertTrue(SportPicks.wanted(ev("2b", 0, "Italie", "France", comp = "Match amical")))
        assertTrue(SportPicks.wanted(ev("2c", 0, "Espagne", "Portugal", comp = "Ligue des nations")))
        assertTrue(SportPicks.wanted(ev("2d", 0, "Brésil", "Japon", comp = "Coupe du monde")))
        assertTrue(SportPicks.wanted(ev("3", 0, "Toulouse", "Pau", Sport.Kind.RUGBY, "Top 14")))
        assertTrue(SportPicks.wanted(ev("4", 0, "France", "Afrique du Sud", Sport.Kind.RUGBY, "Nations Championship")))
        assertFalse(SportPicks.wanted(ev("5", 0, "Pays de Galles", "Nouvelle-Zélande", Sport.Kind.RUGBY, "Nations Championship")))
        assertTrue(SportPicks.wanted(ev("6", 0, "Knicks", "Bucks", Sport.Kind.BASKET, "NBA")))
        assertFalse(SportPicks.wanted(ev("7", 0, "Monaco", "Paris", Sport.Kind.BASKET, "Euroleague")))
    }

    @Test fun jolpicaDrapeauDuPays() {
        val vegas = Jolpica.parse(res("jolpica-2026.json")).first { it.title!!.startsWith("GP de Las Vegas") }
        assertEquals("https://flagcdn.com/w160/us.png", vegas.homeCrest)
    }

    @Test fun quotaRespecte() {
        val store = HashMap<String, Int>()
        var day = "2026-11-10"
        val b = SportBudget({ store[it] ?: 0 }, { k, v -> store[k] = v }, { day })
        repeat(3) { assertTrue(b.take("as:FOOT", 3)) }
        assertFalse(b.take("as:FOOT", 3))
        assertTrue(b.take("as:RUGBY", 3))       // quota par sport
        day = "2026-11-11"
        assertTrue(b.take("as:FOOT", 3))        // remis à zéro le lendemain
    }

    @Test fun actualisationALaMainRefuseeSiLeQuotaNeLaissePasLaPlace() {
        val store = HashMap<String, Int>()
        val b = SportBudget({ store[it] ?: 0 }, { k, v -> store[k] = v }, { "2026-11-16" })
        val keys = listOf("as:FOOT", "as:RUGBY")
        assertTrue(b.enough(keys, 22, 90))            // journée vierge
        repeat(68) { b.take("as:RUGBY", 90) }
        assertTrue(b.enough(keys, 22, 90))            // 68 + 22 = 90 : encore possible
        b.take("as:RUGBY", 90)
        assertFalse(b.enough(keys, 22, 90))           // 69 : la réserve du direct de ce soir serait entamée
        assertTrue(b.enough(listOf("as:FOOT"), 22, 90)) // quota par sport : le football a toute sa marge
    }
}
