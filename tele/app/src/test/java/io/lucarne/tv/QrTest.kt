package io.lucarne.tv

import io.lucarne.tv.data.*
import org.junit.Assert.*
import org.junit.Test

class QrTest {
    @Test fun `des codes de toutes les tailles sont écrits pour être relus`() {
        val d = java.io.File("build/qr").apply { deleteRecursively(); mkdirs() }
        for (n in listOf(10, 30, 50, 75, 100, 130, 150, 190, 225, 268)) { val t = ("http://192.168.1.20:40123/".repeat(20)).take(n); val m = Qr.coder(t)!!
            java.io.File(d, "$n.txt").writeText(t + "\n" + m.joinToString("\n") { l -> l.joinToString("") { if (it) "1" else "0" } }) }
        assertNull(Qr.coder("x".repeat(300)))
    }
    @Test fun `la page du téléphone refuse les adresses inconnues et rend le texte collé`() {
        var vu: Map<String, String>? = null; SaisieTel("Twitch", "Colle", listOf(SaisieTel.Champ("id", "Client ID"))) { if (it["id"]!!.length < 5) "Trop court" else { vu = it; null } }.use { s ->
            val u = (s.adresse ?: return).replace(Regex("//[^:]+"), "//127.0.0.1"); fun appel(a: String, corps: String? = null) = (java.net.URL(a).openConnection() as java.net.HttpURLConnection).let { c -> if (corps != null) { c.doOutput = true; c.outputStream.use { it.write(corps.toByteArray()) } }; c.responseCode to (c.errorStream ?: c.inputStream).bufferedReader().readText() }
            assertEquals(404, appel(u.dropLast(1) + "!").first); assertTrue("Client ID" in appel(u).second); assertTrue("Trop court" in appel(u, "id=ab&x=1").second); assertNull(vu); assertTrue("envoyé" in appel(u, "id=abc%26def+g").second); assertEquals(mapOf("id" to "abc&def g"), vu) }
    }
}
