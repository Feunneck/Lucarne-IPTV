package io.lucarne.tv

import io.lucarne.tv.data.*
import org.junit.Assert.*
import org.junit.Test

/** Un fournisseur qui ne nomme rien comme le premier : aucune catégorie ne doit manquer ni changer de place. */
class AutreFournisseurTest {
    private var n = 0
    private fun ch(name: String, cat: String) = LiveChannel(++n, n, name, null, null, cat, false)
    private val noms = listOf("GENERALISTES", "CINEMA", "SPORT", "FRANCE TNT", "ENFANTS", "DOCUMENTAIRES", "4K", "FULL HD", "== VIDE ==", "UK SPORTS", "MAROC", "XXX")
    private val cats = noms.mapIndexed { i, s -> Category("$i", s) }
    private val live = cats.filter { it.name != "== VIDE ==" }.flatMap { c -> listOf(ch("${c.name} Une", c.id), ch("${c.name} Deux", c.id)) }
    private val vc = listOf(Category("p", "PETITE"), Category("g", "GROSSE"), Category("v", "VIDE"), Category("x", "ADULTE +18"))
    private fun film(i: Int, c: String) = VodItem(i, "Film $i", null, "mp4", null, c, added = i.toLong())
    private val vod = listOf(film(1, "p")) + (2..20).map { film(it, "g") } + film(99, "x")
    private val c = Repository.Catalog(cats, live, vc, vod)

    @Test fun directToutMontreDansLOrdre() {
        assertEquals(noms - "== VIDE ==", c.liveColumn.map { it.name })
        assertEquals(c.liveColumn, c.guideColumn.first); assertTrue(c.guideColumn.second.isEmpty())
        c.liveColumn.forEach { assertEquals(it.name, 2, c.liveGroupsIn(it.id).size) }
    }
    @Test fun chainesFrancaisesTrouvees() = assertEquals(setOf("3"), c.liveFrench.flatMap { it.categoryIds }.toSet())
    @Test fun filmsDansLOrdreDuFournisseur() {
        assertEquals(listOf("p", "g", "x"), c.vodColumn.map { it.id })
        assertFalse(c.homeRecentVod.any { "x" in it.categoryIds }); assertEquals(20, c.homeRecentVod.size)
    }
    @Test fun premierFournisseurInchange() {
        assertEquals(0, LiveSections.kind("FR TV HD (France)")); assertEquals(1, LiveSections.kind("|FR| SPORT")); assertEquals(2, LiveSections.kind("ARABES"))
    }
    @Test fun adulte() { assertTrue(Grouping.isAdult("FOR ADULTS")); assertTrue(Grouping.isAdult("VOD +18")); assertFalse(Grouping.isAdult("FILMS 2018")); assertFalse(Grouping.isAdult("ADULTERE")); assertFalse(Grouping.isAdult("ADULT SWIM")) }
}
