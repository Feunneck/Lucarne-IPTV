package io.lucarne.tv

import io.lucarne.tv.data.FootballData
import io.lucarne.tv.data.SportTeams
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SportTeamsTest {
    @org.junit.Before fun horlogeFigee() { io.lucarne.tv.data.SportEvent.nowSec = { 0L } }
    @Test fun directPerimeEstTermine() {
        val e = io.lucarne.tv.data.SportEvent("1", 1000L, "A", "B", null, null, null, null, "EL", "PAUSED", 3, 0)
        io.lucarne.tv.data.SportEvent.nowSec = { 1000L + 3600 }
        assertTrue(e.live && e.paused && !e.finished)
        io.lucarne.tv.data.SportEvent.nowSec = { 1000L + 5 * 3600 }
        assertTrue(!e.live && !e.paused && e.finished)
    }
    @Test fun aliasFrancais() {
        assertTrue(SportTeams.same("PSG", "Paris Saint-Germain FC"))
        assertTrue(SportTeams.same("OM", "Olympique de Marseille"))
        assertTrue(SportTeams.same("Lyon", "Olympique Lyonnais"))
        assertTrue(SportTeams.same("Rennes", "Stade Rennais FC 1901"))
        assertTrue(SportTeams.same("Lens", "RC Lens"))
        assertTrue(SportTeams.same("Bayern Munich", "FC Bayern München"))
        assertTrue(SportTeams.same("Inter Milan", "FC Internazionale Milano"))
        assertTrue(SportTeams.same("Man City", "Manchester City FC"))
    }

    @Test fun equipesDifferentes() {
        assertFalse(SportTeams.same("Manchester United", "Manchester City"))
        assertFalse(SportTeams.same("Lens", "Lille"))
        assertFalse(SportTeams.same("Real Madrid", "Atlético de Madrid"))
    }

    @Test fun afficheDansLesDeuxSens() {
        assertTrue(SportTeams.sameMatch("Paris Saint-Germain", "Lens", "Lens" to "PSG"))
        assertFalse(SportTeams.sameMatch("Paris Saint-Germain", "Lens", "PSG" to "Lille"))
    }

    @Test fun lectureDuCalendrier() {
        val json = """{"matches":[{"id":1,"utcDate":"2026-11-07T19:45:00Z","status":"IN_PLAY",
            "competition":{"name":"Ligue 1","code":"FL1"},
            "homeTeam":{"name":"Paris Saint-Germain FC","shortName":"PSG","tla":"PSG","crest":"https://crests.football-data.org/524.svg"},
            "awayTeam":{"name":"ES Troyes AC","shortName":"Troyes","tla":"ETR","crest":"https://crests.football-data.org/531.png"},
            "score":{"fullTime":{"home":2,"away":0},"halfTime":{"home":1,"away":0}}},
            {"id":2,"utcDate":"2026-11-08T20:00:00Z","status":"TIMED","competition":{"name":"UEFA Champions League","code":"CL"},
            "homeTeam":{"name":null},"awayTeam":{"name":null},"score":{}}]}"""
        val l = FootballData.parse(json)
        assertEquals(1, l.size)
        val e = l[0]
        assertEquals("PSG", e.home); assertEquals("Ligue 1", e.comp)
        assertEquals("https://crests.football-data.org/524.png", e.homeCrest)
        assertEquals(2, e.scoreHome); assertEquals("EN DIRECT · 2e mi-temps", e.liveLabel())
        // aller-retour par le cache disque
        assertEquals(l, FootballData.decode(FootballData.encode(5L, l)).second)
    }

    @Test fun ecussonParNom() {
        val json = """{"teams":[{"strTeam":"Juventus","strTeamShort":"JUV","strTeamAlternate":"Juventus FC, Juve","strSport":"Soccer",
            "strBadge":"https://r2.thesportsdb.com/images/media/team/badge/abc.png"}]}"""
        assertEquals("https://r2.thesportsdb.com/images/media/team/badge/abc.png/small", io.lucarne.tv.data.TeamBadges.pick("Juventus Turin", json))
        assertEquals(null, io.lucarne.tv.data.TeamBadges.pick("Torino", json))
        assertEquals(null, io.lucarne.tv.data.TeamBadges.pick("PSG", """{"teams":null}"""))
        val usa = """{"teams":[{"strTeam":"USA","strSport":"Soccer","strBadge":"https://x/usa.png"},
            {"strTeam":"USA Perpignan","strSport":"Rugby","strBadge":"https://x/usap.png"}]}"""
        assertEquals("https://x/usap.png/small", io.lucarne.tv.data.TeamBadges.pick("USA Perpignan", usa, "Rugby"))
        assertEquals(null, io.lucarne.tv.data.TeamBadges.pick("Perpignan", """{"teams":[{"strTeam":"USA","strSport":"Soccer","strBadge":"https://x/usa.png"}]}"""))
        assertEquals(null, io.lucarne.tv.data.TeamBadges.pick("USA Perpignan", usa.replace("Rugby", "Soccer"), "Rugby"))
    }

    /** ESPN : un drapeau donné à un club (Perpignan « USA », Vannes « VAN ») est écarté ; gardé pour une sélection. */
    @Test fun drapeauEspnPourUnClub() {
        val flag = "https://a.espncdn.com/i/teamlogos/countries/500/usa.png"
        assertEquals(null, io.lucarne.tv.data.Espn.clubLogo(flag, "Perpignan"))
        assertEquals(null, io.lucarne.tv.data.Espn.clubLogo("https://a.espncdn.com/i/teamlogos/countries/500/van.png", "Vannes"))
        assertEquals(flag, io.lucarne.tv.data.Espn.clubLogo(flag, "États-Unis"))
        assertEquals("https://a.espncdn.com/i/teamlogos/rugby/teams/500/25921.png",
            io.lucarne.tv.data.Espn.clubLogo("https://a.espncdn.com/i/teamlogos/rugby/teams/500/25921.png", "Stade Francais Paris"))
    }

    /** Série 14 : noms français du guide XML TV ↔ noms d'ESPN. */
    @Test fun nomsFrancaisDesClubsEtrangers() {
        assertTrue(SportTeams.sameMatch("Stuttgart", "Bremen", "Stuttgart" to "Werder Brême"))
        assertTrue(SportTeams.sameMatch("Mainz", "Bayern Munich", "Mayence" to "Bayern Munich"))
        assertTrue(SportTeams.sameMatch("Köln", "Leverkusen", "Cologne" to "Bayer Leverkusen"))
        assertTrue(SportTeams.sameMatch("Napoli", "Lazio", "Naples" to "Lazio Rome"))
        assertTrue(SportTeams.sameMatch("Atlético Madrid", "Barcelona", "Atlético Madrid" to "FC Barcelone"))
        assertTrue(SportTeams.sameMatch("Racing", "Real Madrid", "Racing Santander" to "Real Madrid"))
        assertTrue(SportTeams.sameMatch("Stade Toulousain", "Clermont Auvergne", "Toulouse" to "ASM Clermont"))
        assertFalse(SportTeams.same("Real Madrid", "Racing Santander"))
    }
    @Test fun orthographesProches() {
        assertTrue(SportTeams.same("Shaktar", "Shakhtar Donetsk"))
        assertTrue(SportTeams.same("Sl. Bratislava", "Slovan Bratislava"))
        assertTrue(SportTeams.same("S Bratislava", "Slovan Bratislava"))
        assertFalse(SportTeams.same("Lyon", "Lille"))
    }
}
