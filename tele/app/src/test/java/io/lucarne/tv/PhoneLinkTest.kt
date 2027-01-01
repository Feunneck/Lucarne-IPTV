package io.lucarne.tv

import io.lucarne.tv.data.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PhoneLinkTest {
    private fun req(t: String) = PhoneProtocol.read(t.toByteArray().inputStream())

    @Test fun demande() {
        val q = req("PUT /etat?a=b%20c HTTP/1.1\r\nX-Cle: abc\r\nIf-Match: \"t\"\r\nContent-Length: 3\r\n\r\nété")!!   // 3 octets seulement
        assertEquals("PUT", q.method); assertEquals("/etat", q.path); assertEquals("b c", q.query["a"]); assertEquals("abc", q.headers["x-cle"]); assertEquals("\"t\"", q.headers["if-match"])
        assertNull(req("GET /etat")); assertNull(req("PUT /etat HTTP/1.1\r\nContent-Length: 99\r\n\r\ncourt")); assertNull(req("PUT / HTTP/1.1\r\nContent-Length: 99999999\r\n\r\n")); assertNull(req("X".repeat(20_000)))
    }
    @Test fun code() {
        val p = PhoneProtocol.Pairing("1234", 1000)
        assertFalse(p.accepts("0000", 10)); assertTrue(p.accepts("1234", 10)); assertFalse(p.accepts("1234", 2000))
        repeat(4) { p.accepts("9", 10) }; assertTrue(p.dead); assertFalse(p.accepts("1234", 10))
    }
    @Test fun partage() {
        val tv = mapOf<String, Any>("fav_vod" to setOf("1", "2"), "audio" to "fr", "continue" to "{}")
        val r = PhoneProtocol.apply(tv, mapOf("fav_vod" to setOf("2", "3"), "audio" to "vo", "watched" to setOf("vod:9"), "host" to "x"))
        assertEquals(setOf("2", "3"), r["fav_vod"]); assertEquals("fr", r["audio"]); assertEquals(setOf("vod:9"), r["watched"]); assertFalse("host" in r)
        assertEquals(PhoneProtocol.tag(tv), PhoneProtocol.tag(mapOf("continue" to "{}", "fav_vod" to setOf("2", "1"), "audio" to "vo"))); assertNotEquals(PhoneProtocol.tag(tv), PhoneProtocol.tag(r))
    }
    @Test fun generique() {
        assertEquals(listOf(Passage(Passage.Kind.INTRO, 30_000L, 95_000L)), IntroSkip.parse("""{"intro":[{"start_ms":30000,"end_ms":95000}],"recap":[]}"""))
        assertEquals(listOf(Passage(Passage.Kind.INTRO, 0L, 60_000L)), IntroSkip.parse("""{"intro":[{"start_ms":null,"end_ms":60000}]}""")); assertTrue(IntroSkip.parse("""{"intro":[]}""").isEmpty()); assertTrue(IntroSkip.parse("non").isEmpty())
    }
    @Test fun etageres() {
        val vus = ArrayList<String>()
        val t = Decouvrir.build(5) { u -> vus += u; if ("/watch/providers" in u) JSONObject("""{"results":[{"provider_id":8,"logo_path":"/n.jpg"}]}""") else if ("with_watch_providers=337" in u) JSONObject("""{"results":[]}""") else JSONObject("""{"results":[{"id":${vus.size}},{"id":7}]}""") }
        val s = Decouvrir.parse(t); val p = Decouvrir.parseProviders(t)
        assertEquals("top-films", s.first().id); assertTrue(s.first().rank); assertTrue(s.first().ids.all { it[0] == 'm' }); assertTrue(s.first { it.id == "plat-8" }.ids.any { it[0] == 't' })
        assertFalse(p.any { it.name == "Disney+" }); assertEquals("/n.jpg", p.first { it.id == 8 }.logo); assertTrue(vus.none { "api_key" in it })
    }

    @Test fun seulLeReseauLocal() {
        fun ip(s: String) = java.net.InetAddress.getByName(s)
        val tv = ip("2001:db8:1:2::10")
        assertTrue(PhoneProtocol.nearby(ip("192.168.1.8"), ip("192.168.1.9")))
        assertTrue(PhoneProtocol.nearby(ip("fe80::1"), tv)); assertTrue(PhoneProtocol.nearby(ip("fd00::1"), tv))
        assertTrue(PhoneProtocol.nearby(ip("2001:db8:1:2:aaaa::5"), tv))
        org.junit.Assert.assertFalse(PhoneProtocol.nearby(ip("2001:db8:1:3::5"), tv)); org.junit.Assert.assertFalse(PhoneProtocol.nearby(ip("8.8.8.8"), ip("192.168.1.9")))
    }

    /** Les deux applis doivent calculer la même marque, sinon rien ne s'échange (même valeur que dans les tests de l'iPhone). */
    @Test fun memeAbonnement() {
        val a = io.lucarne.tv.data.Account("http://Serveur.exemple:8080/", "Nom", "x")
        org.junit.Assert.assertEquals("8147f0b7759791de.74049fe7f39b4530", PhoneProtocol.accountMark(a, "cle"))
    }
}
