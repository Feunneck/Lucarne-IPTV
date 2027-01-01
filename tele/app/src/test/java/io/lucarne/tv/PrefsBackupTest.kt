package io.lucarne.tv

import io.lucarne.tv.data.PrefsCodec
import io.lucarne.tv.ui.maskHost
import io.lucarne.tv.ui.maskSecret
import org.junit.Assert.*
import org.junit.Test

class PrefsBackupTest {
    private val sample: Map<String, Any> = mapOf(
        "continue" to """{"ep:1:2":{"p":120000}}""",
        "fav_live" to setOf("12", "34"),
        "watched" to setOf("ep:1:1"),
        "q:live:tf1" to "FHD",
        "last_live" to 42,
        "use_ts" to true,
        // le compte ne doit JAMAIS sortir de l'appli
        "host" to "http://serveur.exemple:8080", "user" to "identifiant", "pass" to "motdepasse", "accounts" to "[...]",
    )

    @Test fun allerRetour_sansLeCompte() {
        val text = PrefsCodec.encode(sample)
        assertFalse(text.contains("identifiant")); assertFalse(text.contains("motdepasse")); assertFalse(text.contains("serveur.exemple"))
        val back = PrefsCodec.decode(text)!!
        assertEquals(sample - PrefsCodec.EXCLUDED, back)
    }

    @Test fun importIgnoreUnCompteGlisseDansLeFichier() {
        val text = """{"format":"aura-tv-prefs","version":1,"date":1,"values":{"pass":{"t":"s","v":"x"},"fav_vod":{"t":"set","v":["7"]}}}"""
        assertEquals(mapOf("fav_vod" to setOf("7")), PrefsCodec.decode(text))
    }

    @Test fun fichierEtrangerOuAbime() {
        assertNull(PrefsCodec.decode("{}"))
        assertNull(PrefsCodec.decode("pas du json"))
    }

    @Test fun preferencesVides() {
        assertFalse(PrefsCodec.hasUserData(mapOf("use_ts" to true, "continue" to "{}")))
        assertTrue(PrefsCodec.hasUserData(mapOf("fav_live" to setOf("1"))))
    }

    @Test fun transfertReseau_codeExige() {
        val body = { "{}" }
        assertEquals(200, io.lucarne.tv.data.PrefsTransfer.answer("GET /prefs?code=4821 HTTP/1.1", "4821", body).first)
        assertEquals(403, io.lucarne.tv.data.PrefsTransfer.answer("GET /prefs?code=1111 HTTP/1.1", "4821", body).first)
        assertEquals(404, io.lucarne.tv.data.PrefsTransfer.answer("GET /autre HTTP/1.1", "4821", body).first)
        assertEquals(404, io.lucarne.tv.data.PrefsTransfer.answer("GET /prefs HTTP/1.1", "4821", body).first)
    }

    @Test fun masquage() {
        assertEquals("dupo•••", maskSecret("dupont42"))
        assertEquals("•••", maskSecret("abc"))
        assertEquals("http://ipt•••", maskHost("http://iptv.exemple.fr:8080"))
    }
}
