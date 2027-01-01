package io.lucarne.tv

import io.lucarne.tv.data.GroupCache
import io.lucarne.tv.data.LiveChannel
import io.lucarne.tv.data.Repository
import io.lucarne.tv.data.SeriesItem
import io.lucarne.tv.data.VodItem
import org.junit.Test
import java.io.File

/** Regroupements enregistrés : relus à l'identique, ignorés si l'empreinte du catalogue a changé. */
class GroupCacheTest {
    private fun vod(id: Int, name: String, added: Long) = VodItem(id, name, null, "mkv", null, "1", added)

    @Test fun allerRetour() {
        val cat = Repository.Catalog(
            live = listOf(
                LiveChannel(1, 1, "|FR| TF1 HD", null, null, "10", false),
                LiveChannel(2, 2, "|FR| TF1 4K", null, null, "10", false),
                LiveChannel(3, 3, "|FR| France 2 FHD", null, null, "10", false),
            ),
            vod = listOf(vod(10, "Avengers : Endgame (MULTI) FHD 2019", 5), vod(11, "Avengers : Endgame 4K 2019", 7), vod(12, "Night Call (2014)", 9)),
            series = listOf(SeriesItem(20, "Stick (MULTI) FHD", null, null, null, "3", null, 1)),
        )
        val f = File(System.getProperty("java.io.tmpdir"), "lucarne-groups-test.bin")
        GroupCache.write(f, "empreinte-1", cat)

        val pre = GroupCache.read(f, "empreinte-1") ?: error("regroupements non relus")
        val again = Repository.Catalog(liveCategories = cat.liveCategories, live = cat.live, vodCategories = cat.vodCategories, vod = cat.vod,
            seriesCategories = cat.seriesCategories, series = cat.series, pre = pre)   // Catalog n'est plus une data class
        check(again.vodGroups.map { it.title to it.variants.map { v -> v.id } } == cat.vodGroups.map { it.title to it.variants.map { v -> v.id } }) { "films différents" }
        check(again.liveGroups.map { it.key to it.variants.map { v -> v.id } } == cat.liveGroups.map { it.key to it.variants.map { v -> v.id } }) { "chaînes différentes" }
        check(again.seriesGroups.size == 1)
        check(again.vodGroups.size == 2) { "Avengers devait regrouper ses deux versions" }

        check(GroupCache.read(f, "empreinte-2") == null) { "une autre empreinte doit faire recalculer" }

        // une variante disparue du catalogue : on recalcule au lieu de montrer un groupe incomplet
        val fewer = Repository.Catalog(vod = listOf(vod(10, "Avengers : Endgame (MULTI) FHD 2019", 5)), pre = pre)
        check(fewer.vodGroups.size == 1 && fewer.vodGroups[0].variants.size == 1)
        f.delete()
    }

    @Test fun catalogueBinaire() {
        val cat = Repository.Catalog(
            liveCategories = listOf(io.lucarne.tv.data.Category("10", "FR TV (France)")),
            live = listOf(LiveChannel(1, 1, "|FR| TF1 HD", "http://x/tf1.png", "tf1.fr", "10", true), LiveChannel(2, 2, "Sans logo", null, null, "10", false)),
            vodCategories = listOf(io.lucarne.tv.data.Category("1", "FILMS RÉCEMMENT AJOUTÉS")),
            vod = listOf(VodItem(10, "Night Call (2014)", null, "mkv", "7.7", "1", 1700000000L, "abc"), vod(11, "Été", 3)),
            seriesCategories = listOf(io.lucarne.tv.data.Category("3", "Séries")),
            series = listOf(SeriesItem(20, "Stick", "http://x/c.jpg", "x".repeat(9000), null, "3", "2025", 5)),
        )
        val f = File(System.getProperty("java.io.tmpdir"), "lucarne-items-test.bin")
        io.lucarne.tv.data.ItemCache.write(f, "e1", cat)
        val it = io.lucarne.tv.data.ItemCache.read(f, "e1") ?: error("catalogue non relu")
        check(it.live == cat.live) { "chaînes différentes" }
        check(it.vod == cat.vod) { "films différents" }
        check(it.vodCats == cat.vodCategories && it.liveCats == cat.liveCategories)
        check(it.series[0].plot!!.length == 4000 && it.series[0].cover == "http://x/c.jpg") { "série mal relue" }
        check(io.lucarne.tv.data.ItemCache.read(f, "e2") == null)
        check(Repository.Catalog(vodCategories = it.vodCats, vod = it.vod).vodRecentCategory?.id == "1") { "catégorie de l'accueil non trouvée" }
        f.delete()
    }
}
