package io.lucarne.tv

import io.lucarne.tv.data.*
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class ParCompteTest {
    private val a = Account("http://un.invalid:80", "anne", "x"); private val b = Account("http://deux.invalid", "bob", "y")
    private val d = Files.createTempDirectory("comptes").toFile()
    private val v: Map<String, Any> = mapOf("fav_live" to setOf("1", "2"), "hidden_cats" to setOf("live:5"), "continue" to "{}", "last_live" to 7, "aspect" to 2, "q:live:tf1" to "FHD", "pass" to "secret")

    @Test fun memeAbonnement() {
        val m = { x: Account -> ParCompte.marque(x) }
        assertFalse(ParCompte.memeService(m(a), m(b)))
        assertTrue(ParCompte.memeService(m(a), m(a.copy(user = "renouvele"))))
        val ailleurs = m(a.copy(host = "http://autre.invalid")); assertFalse(ParCompte.memeService(m(a), ailleurs)); assertTrue(ParCompte.memeNom(m(a), ailleurs))
    }
    @Test fun rangeEtRetrouveSansCompteNiReglage() {
        ParCompte.ranger(d, ParCompte.marque(a), v)
        assertEquals(setOf("fav_live", "hidden_cats", "continue", "last_live"), ParCompte.retrouver(d, ParCompte.marque(a)).keys)
        assertTrue(ParCompte.retrouver(d, ParCompte.marque(b)).isEmpty())
        assertTrue(d.listFiles()!!.none { "secret" in it.readText() || "anne" in it.readText() || "un.invalid" in it.readText() || it.name.endsWith(".neuf") })
    }
    @Test fun premiereSeparationNePerdRien() {
        // b est actif, a est le plus ancien : les catégories masquées retournent chez a, tout le reste est gardé des deux côtés
        assertFalse(ParCompte.separer(d, b, listOf(a, b), v))
        assertEquals(setOf("live:5"), ParCompte.retrouver(d, ParCompte.marque(a))["hidden_cats"])
        assertEquals(setOf("1", "2"), ParCompte.retrouver(d, ParCompte.marque(a))["fav_live"])
        assertTrue(ParCompte.separer(d, a, listOf(a, b), v))
        assertNull(ParCompte.retrouver(d, ParCompte.marque(b))["hidden_cats"])
        assertTrue(ParCompte.separer(d, a, listOf(a), v))
    }
    @Test fun sauvegardeCompleteParProfil() {
        ParCompte.ranger(d, ParCompte.marque(b), v)
        val t = PrefsCodec.encode(v, profil = ParCompte.marque(a), autres = ParCompte.autres(d, ParCompte.marque(a)))
        assertEquals(ParCompte.marque(a), PrefsCodec.profil(t)); assertEquals(v - "pass", PrefsCodec.decode(t))
        assertEquals(setOf(ParCompte.service(ParCompte.marque(b))), PrefsCodec.autres(t).keys)
        assertEquals(setOf("1", "2"), PrefsCodec.autres(t).values.first()["fav_live"])
        assertNull(PrefsCodec.profil(t.replace(ParCompte.marque(a), "../../fuite"))); assertTrue(PrefsCodec.autres(PrefsCodec.encode(v)).isEmpty())
    }
    @Test fun `chaque personne a ses données, les téléchargements restent au compte`() {
        val a = Account("http://h:80", "u", "p"); val m = ParCompte.marque(a); val lea = ParCompte.marque(a, "ab12cd")
        assertFalse(ParCompte.memeService(m, lea)); assertTrue(ParCompte.memeNom(m, lea)); assertEquals(m, ParCompte.sansPersonne(lea)); assertEquals("ab12cd", ParCompte.personne(lea)); assertEquals("", ParCompte.personne(m))
        val t = PrefsCodec.encode(mapOf("fav_live" to setOf("1")), profil = lea, autres = mapOf(ParCompte.service(m) to mapOf("fav_live" to setOf("2")))); assertEquals(lea, PrefsCodec.profil(t)); assertEquals(1, PrefsCodec.autres(t).size)
        val l = Personne.lire(null); assertEquals(listOf(""), l.map { it.id }); val deux = l + Personne.neuve(l, " Léa ", true); assertEquals(deux, Personne.lire(Personne.ecrire(deux))); assertEquals("Léa", deux[1].nom); assertEquals(l[0], Personne.active(deux, "parti"))
        assertTrue(Grouping.isJeunesse("FR| ENFANTS HD")); assertTrue(Grouping.isJeunesse("Dessins animés")); assertFalse(Grouping.isJeunesse("Adultes animation")); assertFalse(Grouping.isJeunesse("Policier"))
    }
}
