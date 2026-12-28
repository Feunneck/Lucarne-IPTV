package io.lucarne.tv

import io.lucarne.tv.data.*
import org.junit.Assert.*
import org.junit.Test

class LiveSectionsTest {
    private var n = 0
    private fun ch(name: String, cat: String) = LiveChannel(++n, n, name, null, null, cat, false)
    private fun grp(vararg v: LiveChannel) = LiveGroup(v.first().name.lowercase(), v.first().name, v.toList(), v.map { it.categoryId }.toSet())
    private fun tier(cat: String, big: Boolean = true): List<LiveChannel> = buildList {
        add(ch("|FR| TF1", cat)); add(ch("|FR| M6", cat)); add(ch("|FR| FRANCE 2", cat)); add(ch("|FR| BFM TV", cat))
        add(ch("▀▄ FR REGIONALES ▄▀", cat)); add(ch("|FR| FRANCE 3 ALSACE", cat)); add(ch("|FR| FRANCE 3 BRETAGNE", cat))
        add(ch("▀▄ FR JEUNESSE ▄▀", cat)); add(ch("|FR| GULLI", cat)); add(ch("|FR| PIWI", cat))
        add(ch("▀▄ FR MUSIQUE ▄▀", cat)); add(ch("|FR| M6 MUSIC", cat))
        add(ch("▀▄ FR CANAL+ ▄▀", cat)); add(ch("|FR| CANAL+", cat))
    }
    private val cats = listOf(Category("1", "FR TV HD (France)"), Category("2", "FR TV SD (FRANCE)"), Category("3", "FR SPORTS (France)"), Category("4", "ARABES"))
    private fun groupsOf(all: List<LiveChannel>): List<LiveGroup> =
        all.filter { !Grouping.isSeparator(it.name) }.groupBy { it.name.replace(Regex("^\\|FR\\| "), "") + if (it.categoryId == "4") "#4" else "" }.values.map { grp(*it.toTypedArray()) }

    @Test fun enTetesEnSectionsEtPartition() {
        val all = tier("1") + tier("2") + listOf(ch("|FR| BEIN SPORTS 1", "3"), ch("|FR| CANAL+ SPORT", "3"), ch("|FR| MAGNUS TV 1 LIVE UNIQUEMENT", "3"), ch("|FR| EUROSPORT 1", "3"), ch("AL JAZEERA", "4"))
        val g = groupsOf(all)
        val r = LiveSections.build(all, cats, g) { if (it == "2") "1" else it }
        val ids = r.sections.map { it.id }
        assertEquals(listOf(LiveSections.GENERAL, LiveSections.SPORT), ids.take(2))
        assertTrue("s_fr_jeunesse" in ids && "s_fr_regions" in ids && "s_fr_musique" in ids)
        assertEquals(setOf("TF1", "M6", "FRANCE 2", "BFM TV"), r.groups(LiveSections.GENERAL)!!.map { it.title.removePrefix("|FR| ") }.toSet())
        // une chaîne dans une seule section, aucune ne disparaît (hors étranger)
        val placed = r.sections.flatMap { s -> s.groups.map { it.key } }
        assertEquals(placed.size, placed.toSet().size)
        assertEquals(g.count { it.variants.none { v -> v.categoryId == "4" } }, placed.size)
        assertEquals(setOf("1", "3"), r.absorbed)
    }
    @Test fun sportRangeParDiffuseurEvenementsEnDernier() {
        val all = tier("1") + listOf(ch("|FR| MAGNUS TV 1 LIVE UNIQUEMENT", "3"), ch("|FR| EUROSPORT 1", "3"), ch("|FR| BEIN SPORTS 1", "3"), ch("|FR| CANAL+ SPORT", "3"))
        val r = LiveSections.build(all, cats, groupsOf(all)) { it }
        val t = r.groups(LiveSections.SPORT)!!.map { it.title.removePrefix("|FR| ") }
        assertEquals("MAGNUS TV 1 LIVE UNIQUEMENT", t.last()); assertTrue(t.indexOf("CANAL+ SPORT") < t.indexOf("BEIN SPORTS 1")); assertTrue(t.indexOf("BEIN SPORTS 1") < t.indexOf("EUROSPORT 1"))
    }
    @Test fun sansEnTetesRienNEstDecoupe() {
        val all = listOf(ch("|FR| TF1", "1"), ch("|FR| M6", "1"), ch("|FR| ARTE", "1"))
        val r = LiveSections.build(all, cats, groupsOf(all)) { it }
        assertTrue(r.sections.isEmpty() && r.absorbed.isEmpty())
    }
    @Test fun enTeteInconnuDevientUneSection() {
        val base = tier("1") + listOf(ch("▀▄ FR SPORT NATURE ▄▀", "1"), ch("|FR| CHASSE", "1"))
        val r = LiveSections.build(base, cats, groupsOf(base)) { it }
        assertTrue(r.sections.any { it.id.startsWith("s_fr_sport_nature") })
        assertTrue(r.sections.all { it.id.matches(Regex("s_[a-z0-9_]+")) })
    }

    @Test fun identifiantsDeSection() { assertTrue(LiveSections.isSection("s_sport")); assertFalse(LiveSections.isSection("12")) }
}
