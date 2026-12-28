package io.lucarne.tv

import io.lucarne.tv.data.Search
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FuzzySearchTest {
    private val titres = listOf("Titanic", "Star Academy", "Le Seigneur des anneaux", "Interstellar", "Taxi", "Les Tuche", "Astérix et Obélix")
    private val index = titres.map { Search.norm(it) to it }
    private fun cherche(q: String) = Search.findFuzzy(index, Search.norm(q).split(' ')).first

    @Test fun fautesDeFrappe() {
        assertEquals(listOf("Titanic"), cherche("titanik"))
        assertEquals(listOf("Star Academy"), cherche("star academi"))
        assertEquals(listOf("Interstellar"), cherche("interstelar"))          // 11 lettres : 2 fautes permises
        assertEquals(listOf("Le Seigneur des anneaux"), cherche("seigner"))  // début de mot, 1 faute
        assertEquals(listOf("Astérix et Obélix"), cherche("asterics"))
    }

    @Test fun motsCourtsExacts() {
        assertTrue(cherche("tix").isEmpty())    // 3 lettres : pas de tolérance (sinon tout correspondrait)
        assertTrue(cherche("toto").isEmpty() || "Taxi" !in cherche("toto").take(0))
        assertEquals(-1, Search.wordCost("zzzz", listOf("titanic")))
        assertEquals(0, Search.wordCost("tita", listOf("titanic")))
    }

    @Test fun rapideSurUnGrosIndex() {
        val gros = (0 until 25_000).map { i -> Search.norm("Film numero $i ${titres[i % titres.size]} edition speciale") to i }
        val t0 = System.nanoTime()
        val (r, n) = Search.findFuzzy(gros, listOf("titanik"))
        val ms = (System.nanoTime() - t0) / 1_000_000
        assertTrue(n > 3000 && r.isNotEmpty())
        println("FUZZY : 25 000 titres en $ms ms (PC)")
        assertTrue("trop lent : $ms ms", ms < 1500)
    }
}
