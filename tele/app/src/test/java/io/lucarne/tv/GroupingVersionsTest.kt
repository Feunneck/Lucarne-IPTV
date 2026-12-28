package io.lucarne.tv

import io.lucarne.tv.data.Grouping
import org.junit.Assert.assertEquals
import org.junit.Test

/** Versions d'un même titre réunies en une carte, sans fusionner les remakes. */
class GroupingVersionsTest {
    private data class It(val name: String, val tmdb: Int = 0)

    private fun groups(vararg items: It): List<List<String>> =
        Grouping.versions(items.toList(), { it.name }, { it.tmdb }).values.map { l -> l.map { it.name }.sorted() }.sortedBy { it.first() }

    @Test fun languesEtQualitesDUnMemeFilm() {
        val g = groups(It("Avengers : Endgame (MULTI) FHD 2019"), It("Avengers : Endgame VOSTFR 2019"), It("|FR| Avengers : Endgame 4K 2019"),
            It("Avengers : Endgame [EN] 2019"), It("EN - Avengers : Endgame (2019)"), It("Avengers: Endgame - VF 2019"))
        assertEquals(1, g.size)
        assertEquals(6, g[0].size)
    }

    @Test fun memeIdentifiantTmdbMalgreTitresDifferents() {
        val g = groups(It("Le Seigneur des anneaux : La Communauté de l'anneau 2001", 120), It("The Lord of the Rings: The Fellowship of the Ring ENG 2001", 120))
        assertEquals(1, g.size)
    }

    @Test fun tmdbErroneAnneesDifferentesSepares() {
        val g = groups(It("Halloween 1978", 948), It("Halloween 2018 MULTI", 948))
        assertEquals(2, g.size)
    }

    @Test fun titreSansAnneeRattacheALaSeuleVersionDatee() {
        val g = groups(It("Oppenheimer (MULTI) FHD"), It("Oppenheimer 2023 VOSTFR"))
        assertEquals(1, g.size)
    }

    @Test fun remakesSepares() {
        val g = groups(It("Dune 1984"), It("Dune (2021) MULTI"), It("Dune VF"))
        // deux années : « Dune » sans année reste à part (impossible de choisir), les deux films restent séparés
        assertEquals(3, g.size)
    }

    @Test fun memeTitreAnneesDifferentesSepares() {
        val g = groups(It("Halloween 1978"), It("Halloween 2018 MULTI"))
        assertEquals(2, g.size)
    }

    @Test fun sansAnneeMaisTmdbDifferentSepare() {
        val g = groups(It("Le Roi lion", 420818), It("Le Roi lion 1994", 8587))
        assertEquals(2, g.size)
    }

    @Test fun motEnDansLeTitreConserve() {
        // « en » n'est pas une étiquette de langue (titres français) : deux films distincts
        val g = groups(It("Mort en direct 1980"), It("Mort direct 1980"))
        assertEquals(2, g.size)
    }

    @Test fun versionPrefereeSelonLesLangues() {
        val v = listOf("Dune (MULTI) FHD 2021", "Dune VOSTFR FHD 2021", "EN - Dune FHD 2021", "|FR| Dune HD 2021")
        fun pick(a: String, s: String) = v[Grouping.preferredIndex(v, { it }, { null }, a, s)]
        assertEquals("|FR| Dune HD 2021", pick("fr", "off"))
        assertEquals("Dune VOSTFR FHD 2021", pick("orig", "fr"))
        assertEquals("EN - Dune FHD 2021", pick("en", "off"))
        // une seule version : rien à choisir
        assertEquals(0, Grouping.preferredIndex(listOf("Dune 2021"), { it }, { null }, "en", "off"))
    }

    @Test fun langueEtQualiteLisibles() {
        assertEquals("VOSTFR", Grouping.language("Dune VOSTFR 2021", null))
        assertEquals("MULTI", Grouping.language("Dune (MULTI) FHD 2021", null))
        assertEquals("Français", Grouping.language("|FR| Dune 2021", null))
        assertEquals("Anglais", Grouping.language("EN - Dune 2021", null))
        assertEquals("FHD", Grouping.qualityLabel("Dune (MULTI) FHD 2021", null))
        assertEquals("4K", Grouping.qualityLabel("Dune 4K HDR 2021", null))
    }
}
