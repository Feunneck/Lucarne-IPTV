package io.lucarne.menu

import org.junit.Assert.*
import org.junit.Test

class MenuTest {
    private fun ciel(h: Int, m: Int, code: Int? = 0) = Ciel.choisir(h * 60 + m, 8 * 60 + 20, 17 * 60 + 5, code)
    @Test fun `la lumiere suit le soleil`() {
        assertEquals(Ciel.NUIT, ciel(3, 0)); assertEquals(Ciel.AUBE, ciel(8, 0)); assertEquals(Ciel.JOUR, ciel(13, 0)); assertEquals(Ciel.SOIR, ciel(17, 0)); assertEquals(Ciel.NUIT, ciel(22, 0)); assertEquals(Ciel.JOUR, ciel(13, 0, null))
    }
    @Test fun `pluie et neige passent devant, sauf en plein jour`() {
        assertEquals(Ciel.PLUIE, ciel(22, 0, 61)); assertEquals(Ciel.NEIGE, ciel(8, 0, 73)); assertEquals(Ciel.PLUIE, ciel(17, 0, 95)); assertEquals(Ciel.JOUR, ciel(13, 0, 61)); assertEquals(Ciel.NEIGE, ciel(23, 0, 86))
    }
    @Test fun `meteo lue, reponse abimee ignoree`() {
        val m = Previsions.lire("""{"current":{"temperature_2m":-1.6,"weather_code":71,"is_day":0},"daily":{"sunrise":["2026-12-28T08:21"],"sunset":["2026-12-28T17:03"]}}""", 5)!!
        assertEquals(-2, m.degres); assertEquals(501, m.lever); assertEquals(1023, m.coucher); assertFalse(m.jour)
        assertNull(Previsions.lire("""{"error":true}""", 5)); assertNull(Previsions.lire("<html>", 5))
        assertEquals(0, Previsions.lireVilles("""{"generationtime_ms":0.3}""").size)
        assertEquals("Loire-Atlantique, Pays de la Loire", Previsions.lireVilles("""{"results":[{"name":"Nantes","latitude":47.2,"longitude":-1.6,"admin1":"Pays de la Loire","admin2":"Loire-Atlantique","country":"France"}]}""")[0].region)
    }
    @Test fun `directs tries, sans doublon, apercu a la bonne taille`() {
        val t = """{"data":[{"user_login":"a","user_name":"A","game_name":"Jeu","viewer_count":940,"thumbnail_url":"https://x/a-{width}x{height}.jpg"},{"user_login":"b","user_name":"","game_name":"","viewer_count":12400,"thumbnail_url":""},{"user_login":"a","user_name":"A","viewer_count":940}]}"""
        val l = Twitch.lire(t, 600_000); assertEquals(listOf("b", "a"), l.map { it.login }); assertEquals("b", l[0].nom); assertNull(l[0].image); assertEquals("https://x/a-440x248.jpg?t=2", l[1].image)
        assertEquals("940", Twitch.compte(940)); assertEquals("3,1 k", Twitch.compte(3149)); assertEquals("5 k", Twitch.compte(5040)); assertEquals("12 k", Twitch.compte(12400))
    }
    @Test fun `applis de l'accueil`() {
        val la = listOf("z.z", "io.lucarne.tv", "com.netflix.ninja")
        assertEquals(listOf("io.lucarne.tv", "com.netflix.ninja"), Applis.accueil(null, la)); assertEquals(listOf("z.z"), Applis.accueil(listOf("z.z", "partie"), la)); assertEquals(emptyList<String>(), Applis.accueil(emptyList(), la)); assertEquals(listOf("a", "b"), Applis.accueil(null, listOf("a", "b")))
        assertEquals(listOf("b", "a", "c"), Applis.deplacer(listOf("a", "b", "c"), "a", 1)); assertEquals(listOf("a", "b"), Applis.deplacer(listOf("a", "b"), "a", -1))
    }
    @Test fun `seul l'accueil de Google est remplace`() {
        assertTrue(GardeAccueil.accueilGoogle("com.google.android.apps.tv.launcherx.home.HomeActivity")); assertTrue(GardeAccueil.accueilGoogle("com.google.android.tvlauncher.MainActivity"))
        assertFalse(GardeAccueil.accueilGoogle("com.google.android.apps.tv.launcherx.profile.ProfileActivity")); assertFalse(GardeAccueil.accueilGoogle(""))
    }
    @Test fun `un menu qui plante rend la tele`() {
        val r = ArrayDeque<Long>(); assertEquals(listOf(true, false, true, true, true, false), listOf(1000L, 1100, 2000, 3000, 4000, 5000).map { GardeAccueil.permis(r, it) })
        assertFalse(GardeAccueil.permis(r, 60_000)); assertTrue(GardeAccueil.permis(r, 130_000))
        val n = ArrayDeque<Long>(); assertTrue((1..20).all { GardeAccueil.permis(n, it * 5_000L) })
    }
    @Test fun `une panne ne delie pas Twitch`() {
        assertTrue(Twitch.refuse(400, """{"status":400,"message":"Invalid refresh token"}""")); assertFalse(Twitch.refuse(503, "Invalid refresh token")); assertFalse(Twitch.refuse(0, "")); assertFalse(Twitch.refuse(400, "missing client id"))
        assertTrue(Twitch.enAttente(400, """{"message":"authorization_pending"}""")); assertFalse(Twitch.enAttente(400, """{"message":"invalid device code"}""")); assertTrue(Twitch.enAttente(0, ""))
    }
}
