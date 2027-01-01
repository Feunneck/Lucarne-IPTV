package io.lucarne.tv

import io.lucarne.tv.data.*
import io.lucarne.tv.ui.prettyCat
import org.junit.Assert.*
import org.junit.Test

/** Les mêmes exemples que Tests/ModeleTests.swift : l'iPhone et la télé doivent lire un catalogue de la même façon. */
class CommeSurIphoneTest {
    private fun ch(i: Int, n: String, k: String, guide: Boolean = false, archive: Boolean = false) = LiveChannel(i, i, n, null, if (guide) "x" else null, k, archive)

    @Test fun nomsDesChaines() {
        for ((a, b) in listOf("|FR| TF1 4K HDR UHD (Edition Spéciale)" to "TF1", "|FR| CANAL+ FHD+ (Edition Spéciale)" to "CANAL+", "|FR| CANAL J HD" to "CANAL J", "|AR| STADE_3 HD" to "STADE 3 · AR",
            "|LIGUE 1+| MATCH 2 SD (MULTI AUDIO)" to "MATCH 2 · LIGUE 1+", "|FR| TV5 MONDE SD" to "TV5 MONDE", "RTL 9" to "RTL 9", "HD" to "HD", "|FR| BFM 2 HD" to "BFM 2")) assertEquals(a, b, Grouping.channel(a).first)
        assertNotEquals(Grouping.channel("|FR| CANAL+ HD").second, Grouping.channel("|FR| CANAL HD").second)
    }
    @Test fun titresDesFilms() {
        for ((a, t, y) in listOf(Triple("Avengers : Endgame (MULTI) FHD 2019", "Avengers : Endgame", 2019), Triple("|IMAX UHD| Aquaman (2018)", "Aquaman", 2018), Triple("Superman (4K) HDR10+ 2025", "Superman", 2025),
            Triple("Le Charles (FR)", "Le Charles", null), Triple("1917", "1917", null), Triple("Kin : le commencement 2018", "Kin : le commencement", 2018))) assertEquals(t to y, Grouping.title(a))
        assertTrue(Grouping.isSeparator("■■ CINÉMA ■■")); assertFalse(Grouping.isSeparator("CANAL+"))
    }
    @Test fun categories() {
        assertEquals("Comedie", prettyCat("COMEDIE ( STUDIO A| STUDIO B | STUDIO C )")); assertEquals("Films de Survie", prettyCat("FILMS DE SURVIE"))
        assertTrue(Grouping.isAdult("XXX +18")); assertFalse(Grouping.isAdult("Films 2018"))
    }
    @Test fun uneSeuleCarteParChaine() {
        val cats = listOf(Category("1", "FR TNT SD (FRANCE)"), Category("2", "FR TNT HD (France)"), Category("3", "FR TNT FHD / 4K (France)"), Category("4", "FR STADES (France)"))
        val c = Repository.Catalog(cats, listOf(ch(10, "|FR| TF1 SD", "1"), ch(11, "|FR| TF1 HD", "2"), ch(12, "|FR| TF1 FHD", "3", guide = true), ch(13, "|FR| TF1 4K HDR UHD (Edition Spéciale)", "3"),
            ch(14, "|FR| M6 SD", "1"), ch(15, "|BE| TF1 HD", "4")), emptyList(), emptyList())
        assertEquals(listOf("FR TNT (France)", "FR STADES (France)"), c.liveColumn.map { it.name })
        assertEquals(listOf("TF1", "M6", "TF1 · BE"), c.liveGroups.map { it.title })
        assertEquals(setOf(10, 11, 12, 13), c.liveGroups[0].variants.map { it.id }.toSet()); assertEquals(12, c.liveGroups[0].epgVariant.id)
        assertFalse(Grouping.isFrenchTitle("TF1 · BE")); assertTrue(Grouping.isFrenchTitle("TF1"))
    }
    @Test fun quatreKEtFullHdNeSeConfondentPas() {
        val cats = listOf(Category("1", "4K"), Category("2", "FULL HD"))
        val c = Repository.Catalog(cats, listOf(ch(1, "Un", "1"), ch(2, "Deux", "2")), emptyList(), emptyList())
        assertEquals(listOf("4K", "FULL HD"), c.liveColumn.map { it.name })
    }
    @Test fun versionsDUnFilm() {
        val f = listOf(VodItem(1, "Dune (MULTI) FHD 2021", null, "mp4", null, "", added = 0L, tmdb = 438631), VodItem(2, "Dune (4K) HDR 2021", null, "mp4", null, "", added = 0L, tmdb = 438631), VodItem(3, "Dune (VOSTFR) HD", null, "mp4", null, "", added = 0L),
            VodItem(4, "Alien (FR) 1979", null, "mp4", null, "", added = 0L), VodItem(5, "Alien FHD 2025", null, "mp4", null, "", added = 0L), VodItem(6, "Alien SD", null, "mp4", null, "", added = 0L))
        val g = Repository.Catalog(emptyList(), emptyList(), emptyList(), f).vodGroups
        assertEquals(setOf(setOf(1, 2, 3), setOf(4), setOf(5), setOf(6)), g.map { x -> x.variants.map { it.id }.toSet() }.toSet())
    }
    @Test fun libelles() {
        assertEquals("4K · HDR", Grouping.clearLabel("|FR| Aurore 1 4K HDR UHD (Edition Spéciale)", null)); assertEquals("Full HD", Grouping.clearLabel("|FR| Aurore 1 FHD", null))
        assertEquals("HD", Grouping.clearLabel("Aurore 1 HD", null)); assertEquals("Standard", Grouping.clearLabel("Aurore", null))
    }
    @Test fun triParNote() { assertEquals(0.0, io.lucarne.tv.ui.sortRating("9.9"), 0.0); assertEquals(8.0, io.lucarne.tv.ui.sortRating("8.0"), 0.0) }

    @Test fun passages() {
        val l = IntroSkip.parse("""{"recap":[{"start_ms":0,"end_ms":30000}],"intro":[{"start_ms":30000,"end_ms":95000},{"start_ms":1,"end_ms":3000}],"credits":[{"start_ms":2400000,"end_ms":null}]}""")
        assertEquals(listOf(Passage.Kind.RECAP, Passage.Kind.INTRO, Passage.Kind.CREDITS), l.map { it.kind })
        val d = 2_520_000L
        assertEquals(Passage.Kind.RECAP, IntroSkip.at(10_000, l, d)?.kind); assertNull(IntroSkip.at(94_000, l, d)); assertEquals(Passage.Kind.CREDITS, IntroSkip.at(2_410_000, l, d)?.kind)
        assertNull(IntroSkip.at(2_410_000, l, 5_000_000L))
    }
    @Test fun connexion() {
        assertEquals("http://serveur.tld:8080", LoginLink.host("serveur.tld:8080/")); assertEquals("https://serveur.tld", LoginLink.host("https://serveur.tld")); assertNull(LoginLink.host("  ")); assertNull(LoginLink.host("mon serveur"))
        assertEquals(Triple("http://serveur.tld:8080", "moi", "a b"), LoginLink.read("http://serveur.tld:8080/get.php?username=moi&password=a%20b&type=m3u_plus")); assertNull(LoginLink.read("serveur.tld:8080"))
    }
    @Test fun sousTitresDecales() {
        assertEquals("1\n00:00:02,000 --> 00:01:00,250\n00:00:01,000 dit-il", SrtShift.shift("1\n00:00:01,500 --> 00:00:59,750\n00:00:01,000 dit-il", 500))
        assertEquals("00:00:00,000 --> 00:00:00,500", SrtShift.shift("00:00:00,200 --> 00:00:01,000", -500))
    }
    @Test fun versionsAuMemeLibelle() {
        val vc = listOf(Category("a", "ACTION"), Category("b", "NOUVEAUTES")); val f = listOf(VodItem(1, "Dune 2021", null, "mp4", null, "a", added = 0L), VodItem(2, "Dune 2021", null, "mp4", null, "b", added = 0L))
        val o = io.lucarne.tv.ui.vodOptions(Repository.Catalog(emptyList(), emptyList(), vc, f), f)
        assertEquals(listOf("Standard · Action", "Standard · Nouveautes"), o.map { it.label }); assertTrue(o[1].named("NOUVEAUTES"))
    }
}
