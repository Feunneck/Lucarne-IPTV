package io.lucarne.tv

import android.content.SharedPreferences
import io.lucarne.tv.data.Menu
import io.lucarne.tv.data.Twitch
import org.junit.Assert.*
import org.junit.Test

class TwitchTest {
    private class Memoire : SharedPreferences {
        val m = HashMap<String, Any?>()
        override fun getAll() = m; override fun getString(k: String, d: String?) = m[k] as String? ?: d; override fun getStringSet(k: String, d: MutableSet<String>?) = d; override fun getInt(k: String, d: Int) = d; override fun getLong(k: String, d: Long) = d; override fun getFloat(k: String, d: Float) = d; override fun getBoolean(k: String, d: Boolean) = d; override fun contains(k: String) = k in m
        override fun edit() = object : SharedPreferences.Editor { override fun putString(k: String, v: String?) = also { m[k] = v }; override fun remove(k: String) = also { m.remove(k) }; override fun clear() = also { m.clear() }; override fun commit() = true; override fun apply() {}
            override fun putStringSet(k: String, v: MutableSet<String>?) = this; override fun putInt(k: String, v: Int) = this; override fun putLong(k: String, v: Long) = this; override fun putFloat(k: String, v: Float) = this; override fun putBoolean(k: String, v: Boolean) = this }
        override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}; override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}
    }
    private fun corps(r: okhttp3.Request) = okio.Buffer().also { r.body?.writeTo(it) }.readUtf8()

    @Test fun `connexion par code, puis renouvellement du jeton`() {
        var autorise = false; var jeton = "a1"; val vus = ArrayList<String>()
        val t = Twitch(Memoire()) { r -> val p = r.url.encodedPath; vus += p; when {
            p.endsWith("/device") -> 200 to """{"device_code":"D","user_code":"ABCDEFGH","verification_uri":"https://www.twitch.tv/activate?x=1","interval":5,"expires_in":1800}"""
            p.endsWith("/token") && "refresh_token=" in corps(r) -> { assertFalse("client_secret" in corps(r)); jeton = "a2"; 200 to """{"access_token":"a2","refresh_token":"r2"}""" }
            p.endsWith("/token") -> if (!autorise) 400 to """{"status":400,"message":"authorization_pending"}""" else 200 to """{"access_token":"a1","refresh_token":"r1"}"""
            p.endsWith("/validate") -> 200 to """{"login":"moi","user_id":"42"}"""
            p.endsWith("/streams/followed") -> if (r.header("Authorization") == "Bearer a1") { 401 to "{}" } else { assertEquals("42", r.url.queryParameter("user_id")); 200 to """{"data":[{"user_login":"a","user_name":"A","game_name":"J","title":"T","viewer_count":5,"thumbnail_url":"https://x/{width}x{height}.jpg","started_at":"2026-01-01T00:00:00Z"},{"user_login":"b","user_name":"B","viewer_count":9}]}""" }
            else -> 404 to "" } }
        t.client = " cle "; assertEquals("cle", t.client); val d = t.demanderCode()!!; assertEquals("ABCDEFGH", d.code); assertEquals(Twitch.Reponse.ATTENTE, t.verifier(d)); assertFalse(t.relie)
        autorise = true; assertEquals(Twitch.Reponse.RELIE, t.verifier(d)); assertEquals("moi", t.nom); assertTrue(t.relie)
        val l = t.suivis()!!; assertEquals(listOf("b", "a"), l.map { it.login }); assertTrue(l[1].apercu!!.startsWith("https://x/440x248.jpg")); assertEquals("a2", jeton)
        t.oublier(); assertFalse(t.relie); assertNull(t.suivis()); assertEquals("cle", t.client)
    }
    @Test fun `une panne ne délie pas le compte, un accès retiré si`() {
        var code = 0; val m = Memoire(); m.m["jeton"] = "a"; m.m["relance"] = "r"; m.m["user"] = "1"
        val t = Twitch(m) { r -> if (r.url.encodedPath.endsWith("/token")) code to (if (code == 400) """{"message":"Invalid refresh token"}""" else "") else 401 to "" }
        assertNull(t.suivis()); assertTrue(t.relie); code = 400; assertNull(t.suivis()); assertFalse(t.relie)
    }
    @Test fun `noms et nombres`() {
        assertEquals("monstercat", Twitch.nomDe("https://www.twitch.tv/Monstercat?x=1")); assertEquals("a_b", Twitch.nomDe("@a_b")); assertNull(Twitch.nomDe("a b\"<")); assertEquals("1,5 k", Twitch.compte(1534)); assertEquals("2 k", Twitch.compte(2010)); assertEquals("12 k", Twitch.compte(12_300)); assertEquals("999", Twitch.compte(999))
        assertEquals(setOf(Menu.SPORT, Menu.TWITCH), Menu.lire("SPORT,ANCIEN,TWITCH")); assertTrue(Menu.lire(null).isEmpty())
    }
    @Test fun `Trakt note un film et un épisode, et relit ce qui a été vu ailleurs`() {
        val envois = ArrayList<String>(); var j = "a1"
        val t = io.lucarne.tv.data.Trakt(Memoire()) { r -> val p = r.url.encodedPath; if (r.body != null) envois += p + " " + corps(r); when {
            p.endsWith("device/code") -> 200 to """{"device_code":"D","user_code":"AB12","verification_url":"https://trakt.tv/activate","interval":5,"expires_in":600}"""
            p.endsWith("device/token") -> 200 to """{"access_token":"a1","refresh_token":"r1"}"""
            p.endsWith("oauth/token") -> { j = "a2"; 200 to """{"access_token":"a2","refresh_token":"r2"}""" }
            r.header("Authorization") != "Bearer a2" -> 401 to ""
            p.endsWith("watched/movies") -> 200 to """[{"movie":{"ids":{"tmdb":603}}},{"movie":{"ids":{"tmdb":null}}}]"""
            p.endsWith("watched/shows") -> 200 to """[{"show":{"ids":{"tmdb":10}},"seasons":[{"number":1,"episodes":[{"number":1},{"number":2}]}]}]"""
            else -> 201 to "{}" } }
        assertFalse(t.poserCles("court", "court")); assertTrue(t.poserCles("c".repeat(64), "s".repeat(64))); assertFalse(t.relie); assertEquals(io.lucarne.tv.data.Trakt.Reponse.RELIE, t.verifier(t.demanderCode()!!))
        assertTrue(t.noterVu(io.lucarne.tv.data.Trakt.Titre(603), 0)); assertTrue(envois.last() == """/sync/history {"movies":[{"ids":{"tmdb":603},"watched_at":"1970-01-01T00:00:00Z"}]}"""); assertEquals("a2", j)
        assertTrue(t.noterVu(io.lucarne.tv.data.Trakt.Titre(10, 2, 3), 0)); assertTrue(""""seasons":[{"number":2,"episodes":[{"number":3""" in envois.last()); assertTrue(t.noterPause(io.lucarne.tv.data.Trakt.Titre(10, 2, 3), 41.26)); assertTrue(""""progress":41.3""" in envois.last())
        assertEquals(setOf(603), t.filmsVus()); assertEquals(2, t.episodesVus()!!.size)
    }
    @Test fun `la télécommande n'accepte que ce qu'elle connaît`() {
        val c = io.lucarne.tv.data.Commande; assertEquals("touche" to "haut", c.lire("""{"touche":"haut"}""")); assertEquals("ouvrir" to "play/ep/1/22", c.lire("""{"ouvrir":"play/ep/1/22"}"""))
        assertNull(c.lire("""{"ouvrir":"login?add=true"}""")); assertNull(c.lire("""{"touche":"power"}""")); assertNull(c.lire("x")); assertEquals(80, c.lire("""{"chercher":"${"a".repeat(200)}"}""")!!.second.length)
    }
    @Test fun `un profil enfant n'atteint rien d'autre, même par numéro`() {
        val c = io.lucarne.tv.data.Repository.Catalog(vodCategories = listOf(io.lucarne.tv.data.Category("1", "Action"), io.lucarne.tv.data.Category("2", "FR - Enfants")), vod = listOf(1, 2).map { io.lucarne.tv.data.VodItem(it, "Film $it", null, "mkv", null, "$it", 0) })
        val e = c.view(emptySet(), true, true); assertNull(e.vodById[1]); assertNull(e.vodGroupById[1]); assertNotNull(e.vodById[2]); assertEquals(1, e.vodColumn.size); assertTrue(e.partiel); assertFalse(c.view(emptySet(), false).partiel)
        val a = e.view(emptySet(), true, false); assertNotNull("le catalogue entier revient", a.vodById[1]); assertNotNull(a.view(emptySet(), false, true).view(emptySet(), false).vodById[1])
    }
}
