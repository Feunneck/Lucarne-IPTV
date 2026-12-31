package io.lucarne.tv

import io.lucarne.tv.data.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

/** La lecture rapide des noms donne exactement le même résultat que les règles écrites en expressions. */
class VitesseTest {
    private val mots = listOf("TF1", "Dune", "Aurore", "1917", "Blade Runner 2049", "Kin", "L'Été", "Ça", "Größe", "Noël", "ΑΒΓ", "العربية", "Кино", "½", "Ⅳ", "Canal+", "CANAL", "J", "Spider-Man", "Vol.", "2", "11998", "20230", "hdx", "xhd",
        "multiple", "French", "Le", "FR", "vost", "İstanbul", "ß", "한국", "日本", "🎬", "A.B.C", "S01", "e02", "x")
    private val tags = listOf("4K", "UHD", "FHD", "FHD+", "FHD++", "HD+", "4k+", "Full HD", "FULLHD", "hd", "SD", "HDR10+", "HDR10", "HDR", "Dolby Vision", "HEVC", "h.265", "x265", "AV1", "MULTI", "VOSTFR", "VF", "true fr", "BKP", "3D", "IMAX", "5.1",
        "(MULTI)", "[HD]", "(Edition Spéciale)", "{x}", "(2021)", "2021", "1999", "director's cut", "LOW", "DDP5.1", "web-dl", "10 bit", "1080p", "720p")
    private val debuts = listOf("", "", "", "|FR| ", "FR| ", "FR - ", "FR: ", "fr: ", "Kin : ", "|IMAX UHD| ", "|AR| ", " | EN | ", "|LIGUE 1+| ", "BE -", "- ", "■ ", "__")
    private val seps = listOf(" ", " ", " ", "  ", "_", " - ", " | ", ".", ":", "", "\t", " / ", "-", "+")
    private fun nom(r: Random) = buildString {
        append(debuts.random(r)); repeat(1 + r.nextInt(5)) { append(if (r.nextInt(5) < 3) mots.random(r) else tags.random(r)); append(seps.random(r)) } }

    @Test fun memesResultats() {
        val r = Random(7); val cats = listOf(null, "FR TV FHD", "4K HDR", "FILMS (MULTI)", "SPORT |BE|", "ANIMATION")
        repeat(120_000) {
            val n = nom(r); val c = cats.random(r)
            assertEquals(n, SearchRef.norm(n), Search.norm(n))
            assertEquals(n, GroupingRef.title(n), Grouping.title(n)); assertEquals(n, GroupingRef.channel(n), Grouping.channel(n))
            assertEquals(n, GroupingRef.weight(n, c), Grouping.weight(n, c)); assertEquals(n, GroupingRef.rank(n, c), Grouping.rank(n, c))
            assertEquals(n, GroupingRef.country(n), Grouping.country(n)); assertEquals(n, GroupingRef.oldKey(n, true), Grouping.oldKey(n, true)); assertEquals(n, GroupingRef.clearLabel(n, c), Grouping.clearLabel(n, c))
        }
    }
    @Test fun duree() {
        val r = Random(3); val l = List(60_000) { nom(r) }
        fun ms(b: () -> Unit): Long { repeat(2) { b() }; val t = System.nanoTime(); b(); return (System.nanoTime() - t) / 1_000_000 }
        val a = ms { l.forEach { GroupingRef.key(it); GroupingRef.rank(it, "FILMS HD") } }; val b = ms { l.forEach { Grouping.key(it); Grouping.rank(it, "FILMS HD") } }
        println("VITESSE noms : avant $a ms, maintenant $b ms"); assertTrue("avant $a, maintenant $b", b * 2 < a)
    }
    @Test fun nombres() {
        for (t in listOf("0", "7", "7.5", "-3", "-0.25", "1700000000", "007", "8.", ".5", "", "-", ".", "1e3", "7,5", " 7", "NaN", "abc", "1.2.3", "9.876543", "123456789012345678", "0x10", "7f"))
            assertEquals(t, t.toDoubleOrNull(), t.nombre())
    }
    @Test fun alphabet() {
        val l = listOf("Zèbre", "écho", "Eden", "L'Été", "Le Phare", "1917", "Ça", "Cabane")
        assertEquals(listOf("1917", "Ça", "Cabane", "écho", "Eden", "L'Été", "Le Phare", "Zèbre"), azRank(l) { it }.entries.sortedBy { it.value }.map { it.key })
    }
}
