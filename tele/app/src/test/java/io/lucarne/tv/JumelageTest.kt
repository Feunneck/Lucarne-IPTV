package io.lucarne.tv

import io.lucarne.tv.data.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.net.HttpURLConnection
import java.net.URL
import java.util.Base64

/** « Se connecter avec mon iPhone » : le même message est relu par l'essai de l'appli iPhone. */
class JumelageTest {
    private val cle = ByteArray(32) { it.toByte() }
    private val message: ByteArray = Base64.getDecoder().decode("AAECAwQFBgcICQoLPCCgfreWq3TjY62rgMVYT+C56kSEHixeAke+/j8Hb98jKo7e/KB+9xqGU82q9E1KmDwV/3jsg/hX415pIszamoYSowK2vFYNeXrMHNW3PtAIqOVCVBYnAZGU7a0Mlcz/6cJ5xMAkpXW8MB6QJRpVO983A9iQoAegbd2UZKnJUz+ZLyzmz/WlPGXDcoEf+GDiFJiKRkF0sXCsfYADjqKa1Ly4+22MkrwSwk27iPDs78jpq+RPuN5RkEX9p7IYodLRKWyo2HCA+ukVNb+DyWPjpJpcjBtZYpjLUbP7pSJq8tZjAbjGg04hH3I8mmvZdF5riLHYF/xS6Md2CQYR6v4j43Wzk/L8uClcFr0TZdZPW2i71quv4engzRBNDDNrltspYGH8ZJrnoHj/HgB6KPzwu/ekPnw0uO817lBxc+JPNsvztQQI7Q8KhMKUWRp98XwX4Xv68Oo59XosxQtEoZFqiTxdirDqOlDxAJ6IA7XRA1zh3yVZ390g4+mEWKm5JHsIhfjiv+ZxjLDIBptdBGBppZYpVpu9UzegHzz+ZDvEgXZCWGBJnqwsD91EtkqIPRTLIbvIr0koj/dU")

    @Test fun message() {
        val r = Jumelage.lire(Jumelage.ouvrir(cle, message)!!)!!
        assertEquals(Account("http://tv.exemple.fr:8080", "demo", "é+/=1", "Salon"), r.comptes[0]); assertTrue(M3u.est(r.comptes[1])); assertEquals("https://exemple.fr/liste.m3u", M3u.liste(r.comptes[1]))
        assertEquals("abc", r.cles["tmdb"]); assertEquals(setOf("7"), r.valeurs["fav_live"]); assertEquals("iPhone", r.lien!!.second)
        assertNull(Jumelage.ouvrir(ByteArray(32), message)); assertNull(Jumelage.ouvrir(cle, message.copyOf().also { it[40] = (it[40] + 1).toByte() })); assertNull(Jumelage.ouvrir(cle, ByteArray(3)))
        assertNull(Jumelage.lire("{}".toByteArray())); assertNull(Jumelage.lire("""{"version":1}""".toByteArray()))
    }
    @Test fun avecGoogle() { val g = Jumelage.lire("""{"version":1,"cles":{"tmdb":"k"},"google":{"relance":"1//abcdefghij","adresse":"a@b.c","code":"K7QM2XHD9FTA","sel":"AAECAwQFBgcICQoLDA0ODw==","tours":300000,"cle":"AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8="}}""".toByteArray())!!.google!!; assertEquals("K7QM2XHD9FTA", g.coffret.code); assertEquals(32, g.coffret.cle.size); assertEquals("a@b.c", g.adresse)
        assertNull(Jumelage.lire("""{"version":1,"cles":{"tmdb":"k"},"google":{"relance":"x"}}""".toByteArray())!!.google) }
    @Test fun rienNeSePerd() {
        val m = Jumelage.melanger(mapOf("fav_vod" to setOf("1"), "langue" to "fr", "continue" to """{"vod:1":{"p":5,"t":10},"vod:2":{"p":9,"t":50}}"""),
            mapOf("fav_vod" to setOf("2"), "langue" to "en", "continue" to """{"vod:1":{"p":7,"t":20},"vod:2":{"p":1,"t":40}}"""))
        assertEquals(setOf("1", "2"), m["fav_vod"]); assertEquals("fr", m["langue"]); val c = JSONObject(m["continue"] as String); assertEquals(7, c.getJSONObject("vod:1").getInt("p")); assertEquals(9, c.getJSONObject("vod:2").getInt("p"))
    }
    @Test fun parLeReseau() {
        var recu: Jumelage.Recu? = null; var refuse = true
        val j = SaisieTel.Jumeau("Salon", "tele") { r -> recu = r; if (refuse) SaisieTel.Jumeau.Reponse("Compte refusé") else SaisieTel.Jumeau.Reponse(null, "x1") }
        SaisieTel("t", "a", listOf(SaisieTel.Champ("lien", "Lien")), j) { null }.use { s ->
            val code = s.code ?: return; val adresse = code.substringBefore('#'); val k = Base64.getUrlDecoder().decode(code.substringAfter('#')); assertEquals(32, k.size); assertNotNull(Qr.coder(code))
            fun poster(b: ByteArray): Pair<Int, String> = (URL("$adresse/lucarne").openConnection() as HttpURLConnection).run { doOutput = true; outputStream.use { it.write(b) }; responseCode to (if (responseCode == 200) inputStream else errorStream).use { it.readBytes().decodeToString() } }
            val page = URL(adresse).readText(); assertTrue("Ouvrir dans Lucarne" in page); assertFalse(code.substringAfter('#') in page)
            assertEquals("Salon", JSONObject(URL("$adresse/qui").readText()).getString("nom")); assertFalse("le formulaire en clair reste ouvert", "<form" in URL(adresse).readText())
            assertEquals(403, poster(message).first); assertNull(recu)
            val bon = Jumelage.fermer(k, Jumelage.ouvrir(cle, message)!!); assertEquals("Compte refusé", JSONObject(poster(bon).second).getString("erreur")); assertEquals("demo", recu!!.comptes[0].user)
            refuse = false; assertEquals("x1", JSONObject(poster(bon).second).getString("id")); Thread.sleep(200); assertTrue(runCatching { poster(bon) }.isFailure)
        }
    }
}
