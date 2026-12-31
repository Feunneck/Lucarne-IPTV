package io.lucarne.tv

import io.lucarne.tv.data.Boitier
import io.lucarne.tv.data.Grouping
import io.lucarne.tv.data.Updates
import org.junit.Assert.*
import org.junit.Test

class BoitierTest {
    @Test fun `la SHIELD tube garde moins en memoire que le Google TV Streamer`() {
        val s = Boitier.choisir("shield", 1960, 512); val g = Boitier.choisir("googletv", 3700, 512)
        assertTrue(s.images < g.images && s.tampon < g.tampon && s.differe < g.differe && s.onglets < g.onglets)
        assertTrue(s.halo); assertFalse(g.halo)
    }
    @Test fun `un Google TV de 2 Go est menage et une SHIELD Pro ne l'est pas`() {
        val p = Boitier.choisir("googletv", 1900, 512); assertEquals(3, p.onglets); assertTrue(p.sobre); assertFalse(Boitier.choisir("googletv", 3700, 512).sobre); assertTrue(Boitier.choisir("googletv", 1900, 128).sobre)
        assertEquals(4, Boitier.choisir("shield", 2900, 512).onglets)
    }
    @Test fun `la reserve de video reste sous le quart du tas`() {
        assertEquals(48, Boitier.choisir("googletv", 3700, 192).tampon)
        assertEquals(24, Boitier.choisir("shield", 1960, 64).tampon)
        assertEquals(80, Boitier.choisir("shield", 1960, 512).tampon)
    }
    @Test fun `un film 4K garde moins derriere lui`() {
        assertEquals(4_000, Boitier.recul("Le Phare 4K HDR")); assertEquals(Boitier.profil.recul, Boitier.recul("Le Phare FHD")); assertEquals(Boitier.profil.recul, Boitier.recul(null))
    }
    @Test fun `chaque appareil recoit sa version`() {
        assertEquals("shield", Boitier.version("NVIDIA")); assertEquals("googletv", Boitier.version("Google")); assertEquals("googletv", Boitier.version(null))
        assertEquals("freebox", Boitier.version("Freebox")); assertEquals("freebox", Boitier.version("SEI Robotics", "Free Freebox Player POP nicepool")); assertEquals("googletv", Boitier.version("Xiaomi", "mibox4"))
        assertTrue(Boitier.choisir("freebox", 1900, 512).sobre); assertEquals(2, Boitier.choisir("freebox", 1900, 512).onglets); assertFalse(Boitier.choisir("mobile", 11000, 512).sobre)
        assertNotEquals(Updates.apk("shield"), Updates.apk("googletv")); assertNotEquals(Updates.fiche("shield"), Updates.fiche("googletv"))
        assertTrue(Updates.utile(4, 3, "shield", "shield")); assertFalse(Updates.utile(3, 3, "shield", "shield"))
        assertTrue("mauvaise version installée", Updates.utile(3, 3, "googletv", "shield")); assertFalse(Updates.utile(2, 3, "googletv", "shield"))
    }
    @Test fun `sans puce AV1 ces versions passent en dernier`() {
        try {
            Grouping.av1 = true; assertTrue(Grouping.rank("Le Phare 4K AV1", null) > Grouping.rank("Le Phare SD", null))
            Grouping.av1 = false; assertTrue(Grouping.rank("Le Phare 4K AV1", null) < Grouping.rank("Le Phare SD", null))
        } finally { Grouping.av1 = true }
    }
}
