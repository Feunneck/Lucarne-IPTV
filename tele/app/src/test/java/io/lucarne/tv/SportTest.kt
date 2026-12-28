package io.lucarne.tv

import io.lucarne.tv.data.Sport
import io.lucarne.tv.data.Sport.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SportTest {
    @Test fun disciplines() {
        val cas = mapOf(
            "Ligue 1 : PSG - Marseille" to Kind.FOOT,
            "Football. Ligue des champions : Real Madrid - Liverpool" to Kind.FOOT,
            "Premier League : Arsenal - Chelsea" to Kind.FOOT,
            "Multiplex Ligue 2" to Kind.FOOT,
            "Top 14 : Toulouse - La Rochelle" to Kind.RUGBY,
            "Rugby. Champions Cup" to Kind.RUGBY,
            "Tennis. Rolex Paris Masters, 1/4 de finale" to Kind.TENNIS,
            "ATP 500 Bâle" to Kind.TENNIS,
            "Formule 1. Grand Prix du Brésil" to Kind.MOTOR,
            "MotoGP : Grand Prix de Valence, la course" to Kind.MOTOR,
            "NBA : Lakers - Celtics" to Kind.BASKET,
            "Basket. Euroleague : Monaco - Real Madrid" to Kind.BASKET,
            "Golf. Open de France" to Kind.OTHER,
            "Padel : Coupe du monde" to Kind.OTHER,
            "Handball. Coupe du monde : France - Danemark" to Kind.OTHER,
            "NFL : Chiefs - Eagles" to Kind.OTHER,
            "Football. Coupe du monde : France - Brésil" to Kind.FOOT,
            "L'Équipe d'Estelle" to Kind.OTHER,
        )
        cas.forEach { (titre, attendu) -> assertEquals(titre, attendu, Sport.kind(titre)) }
        // le résumé aide quand le titre est muet
        assertEquals(Kind.RUGBY, Sport.kind("Le grand direct", "Suivez le Top 14 en direct"))
    }

    @Test fun affichesDeMatch() {
        assertEquals("PSG" to "Marseille", Sport.matchup("Ligue 1 : PSG - Marseille"))
        assertEquals("Lakers" to "Celtics", Sport.matchup("NBA : Lakers vs Celtics"))
        assertEquals("Real Madrid" to "Liverpool", Sport.matchup("Football. Ligue des champions : Real Madrid – Liverpool"))
        assertNull(Sport.matchup("Le Journal du sport"))
        assertNull(Sport.matchup("L'After Foot - le débat de la soirée avec toute l'équipe et les invités du jour"))
    }

    @Test fun competitionsEtChaines() {
        assertEquals("Ligue des champions", Sport.competition("Football. Ligue des champions : Real Madrid - Liverpool"))
        assertEquals("Top 14", Sport.competition("Top 14 : Toulouse - La Rochelle"))
        assertTrue(Sport.isSportChannel("FR: CANAL+ SPORT 360 FHD"))
        assertTrue(Sport.isSportChannel("beIN SPORTS 1 HD"))
        assertTrue(Sport.isSportChannel("RMC Sport 1"))
        assertTrue(Sport.isSportChannel("L'Équipe"))
        assertFalse(Sport.isSportChannel("France 2"))
        assertTrue(Sport.isSportCategory("FR SPORTS (France)"))
        assertTrue(Sport.isSportCategory("Ligue 1+ France · DAZN"))
        assertFalse(Sport.isSportCategory("FR TV (France)"))
    }
}

class SportCacheTest {
    @Test fun allerRetourDisque() {
        val m = mapOf(42 to (1_793_880_000_000L to listOf(io.lucarne.tv.data.EpgEntry("Ligue 1 : PSG - Lens", "Le choc", 1793905200, 1793912400, true))))
        assertEquals(m, io.lucarne.tv.data.SportCache.decode(io.lucarne.tv.data.SportCache.encode(m)))
    }
}
