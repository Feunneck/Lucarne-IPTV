package io.lucarne.tv

import io.lucarne.tv.data.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

/** Un gros catalogue inventé (12 000 chaînes, 45 000 films, 12 000 séries) : où part le temps d'une ouverture. */
class ChargeTest {
    private val a = listOf("Aurore", "Nuit", "Phare", "Orbite", "Rivage", "Signal", "Boréal", "Marée", "Lune", "Jardin", "Ligne", "Verre", "Sable", "Hiver", "Orage", "Écho")
    @Test fun ouverture() {
        val r = Random(5); fun t() = a.random(r) + " " + a.random(r) + " " + r.nextInt(900)
        val lc = List(120) { Category("l$it", "FR ${a.random(r)} $it") }; val vc = List(90) { Category("v$it", "FILMS ${a.random(r)} $it") }; val sc = List(60) { Category("s$it", "SERIES ${a.random(r)} $it") }
        val live = List(12_000) { LiveChannel(it, it, "|FR| ${t()} ${listOf("HD", "FHD", "SD", "4K").random(r)}", null, "x", "l" + r.nextInt(120), false) }
        val vod = List(45_000) { VodItem(it, "${t()} (MULTI) FHD ${1990 + r.nextInt(36)}", "http://i/$it", "mkv", "${r.nextInt(100) / 10.0}", "v" + r.nextInt(90), added = it.toLong(), tmdb = r.nextInt(30_000)) }
        val ser = List(12_000) { SeriesItem(it, "${t()} (${1990 + r.nextInt(36)})", "http://i/$it", null, "8.1", "s" + r.nextInt(60), "2020-01-01", it.toLong(), r.nextInt(9000)) }
        repeat(3) { tour ->
            fun ms(n: String, b: () -> Any?) { val t0 = System.nanoTime(); b(); if (tour == 2) println("CHARGE $n : ${(System.nanoTime() - t0) / 1_000_000} ms") }
            val c = Repository.Catalog(lc, live, vc, vod, sc, ser)
            ms("chaînes") { c.liveGroupsAll }; ms("films") { c.vodGroupsAll }; ms("séries") { c.seriesGroupsAll }
            val v = c.view(emptySet(), false)
            ms("filtre") { v.liveGroups; v.vodGroups; v.seriesGroups }
            ms("tri ajouts") { v.vodByAdded; v.seriesByModified }; ms("récents") { v.homeRecentVod; v.homeRecentSeries }; ms("notés") { v.vodRated; v.seriesRated }
            ms("par id") { v.liveGroupById; v.vodGroupById; v.seriesGroupById }; ms("par catégorie") { v.liveGroupsByCat; v.vodGroupsByCat; v.seriesGroupsByCat; v.liveColumn; v.vodColumn; v.seriesColumn }
            ms("A-Z") { v.vodAzRank; v.seriesAzRank }; ms("recherche") { v.warmSearch() }; ms("anciennes clés") { v.oldKeys() }; ms("tmdb") { v.vodGroupByTmdb; v.seriesGroupByTmdb }
            ms("rangées accueil") { io.lucarne.tv.v2.AccueilData.rails(v, emptyList(), setOf(1, 2), emptyList(), emptyList(), emptyList(), HomeRows.DEFAULT) }
            ms("catégories nom") { v.liveCategoriesMerged.map { io.lucarne.tv.ui.prettyCat(it.name) } }
            assertTrue(v.vodGroups.isNotEmpty())
        }
    }
}
