package io.lucarne.tv

import io.lucarne.tv.data.*
import okhttp3.Request
import okio.Buffer
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** Le fichier gardé chez Google, et la conversation avec lui. Mêmes règles que sur iPhone. */
class NuageTest {
    private fun r(vararg p: Pair<String, Pair<Int, Int>>) = JSONObject(p.associate { (k, x) -> k to mapOf("p" to x.first, "t" to x.second) }).toString()
    private fun pos(m: Map<String, Any>, k: String) = JSONObject(m["continue"] as String).optJSONObject(k)?.getInt("p")

    @Test fun fusion() {
        val avant = mapOf("fav_vod" to setOf("1", "2", "3"), "continue" to r("a" to (1 to 10), "b" to (1 to 10)))
        val m = Nuage.fusionner(mapOf("fav_vod" to setOf("1", "2", "4"), "continue" to r("a" to (5 to 30), "c" to (1 to 20)), "langue" to "fr"), mapOf("fav_vod" to setOf("2", "3", "5"), "continue" to r("a" to (3 to 20), "b" to (1 to 10))), avant)
        assertEquals(setOf("2", "4", "5"), m["fav_vod"]); assertEquals(5, pos(m, "a")); assertNull("retirée ici", pos(m, "b")); assertEquals(1, pos(m, "c")); assertNull(m["langue"])
        // première rencontre : rien ne se perd
        assertEquals(setOf("1", "2"), Nuage.fusionner(mapOf("fav_vod" to setOf("1")), mapOf("fav_vod" to setOf("2")), null)["fav_vod"])
        // retirée ici puis relancée là-bas : elle revient
        assertEquals(9, pos(Nuage.fusionner(mapOf("continue" to "{}"), mapOf("continue" to r("b" to (9 to 99))), avant), "b"))
    }
    @Test fun trancher() { fun h(s: String) = PhoneProtocol.hash(s)
        assertEquals("neuf", Nuage.trancher("vieux", "neuf", h("vieux"))); assertEquals("neuf", Nuage.trancher("neuf", "vieux", h("vieux"))); assertNull(Nuage.trancher(null, "x", h("x"))); assertNull(Nuage.trancher("x", null, h("x")))
        assertEquals("x", Nuage.trancher(null, "x", null)); assertEquals("x", Nuage.trancher("x", null, null)); assertEquals("le fichier sert déjà ailleurs", "la", Nuage.trancher("ici", "la", null)) }
    @Test fun enfant() { fun e(i: Boolean, l: Boolean, connu: Boolean = true, change: Boolean = false, code: Boolean = true) = Nuage.enfant(i, l, connu, change, code)
        for (c in listOf(true, false)) { assertTrue("première rencontre", e(false, true, connu = false, change = true, code = c)); assertTrue(e(true, false, connu = false, change = true, code = c)) }
        assertFalse("levé ailleurs", e(true, false)); assertTrue("posé ici", e(true, false, change = true)); assertTrue("posé ailleurs", e(false, true)); assertFalse("levé ici, avec le code", e(false, true, change = true)); assertTrue("levé ici sans code", e(false, true, change = true, code = false)) }
    /** Les mêmes valeurs sont vérifiées par les essais de l'appli iPhone. */
    @Test fun vecteurs() {
        fun x(h: String, u: String) = Nuage.marque(Account(LoginLink.host(h)!!, u, "p"))
        fun l(u: String) = Nuage.marque(M3u.compte(M3u.lien(u)!!, "", ""))
        fun p(n: String) = Personne.cle(Personne("x", n, 0))
        assertEquals(listOf("b2d124d3b27bdef7", "bab636986345fe79", "903020f2f3dc5e2a", "ddb9577833a491d9", "4cfdd019f3294938", "~elodie", "~jean paul", "~zoe 2", "~strasse", "~max", "~œuvre", "~øyvind", "~иван"), listOf(x("http://mon_serveur.exemple.fr:8080", "Demo"), x("https://Exemple.FR/chemin/", "ÉLODIE"), x("192.168.1.9:80", "a b"), l("http://mon_hote.exemple.fr/l.m3u?t={x}"), l("https://exemple.fr/été.m3u"), p("Élodie"), p("Jean-Paul"), p("Zoé 2"), p("Straße"), p("🦊 Max"), p("Œuvre"), p("Øyvind"), p("Иван")))
        val inconnu = """{"nom":"","serveur":"","utilisateur":"","motDePasse":"","futur":1}"""; val t = """{"format":"lucarne-nuage","version":1,"comptes":[$inconnu,{"nom":"Salon","serveur":"http://mon_serveur.exemple.fr:8080","utilisateur":"Demo","motDePasse":"p"}],"cles":{},"valeurs":{},"personnes":[],"appareils":{"a":3}}"""
        val c = Nuage.lire(t)!!; assertEquals(1, c.comptes.size); assertEquals(1, c.autres.size); assertEquals(3, c.appareils["a"]); assertTrue("l'inconnu est gardé, dans n'importe quel ordre", Nuage.pareil(t, Nuage.ecrire(c))) }
    @Test fun allerRetour() {
        val x = Account("http://tv.exemple.fr:8080", "Demo", "é+/", "Salon"); val l = M3u.compte("https://exemple.fr/l.m3u", "https://exemple.fr/g.xml", "Liste"); val m = Nuage.marque(x, "~lea")
        val c = Nuage.Contenu(listOf(x, l), mapOf("tmdb" to "k"), mapOf(m to mapOf("fav_live" to setOf("9", "1"), "continue" to r("a" to (1 to 2)))), listOf(Personne("ab", "Léa", 2, true)))
        val t = Nuage.ecrire(c); val d = Nuage.lire(t)!!; assertTrue(Nuage.pareil(t, Nuage.ecrire(d))); assertEquals(x, d.comptes[0]); assertEquals(l, d.comptes[1]); assertEquals(setOf("1", "9"), d.valeurs[m]!!["fav_live"]); assertTrue(d.personnes[0].enfant)
        // ces empreintes sont les mêmes dans l'appli iPhone
        assertEquals(Nuage.marque(Account("http://TV.exemple.fr", "demo", "")), Nuage.marque(x)); assertEquals("6beddb04a0430576", Nuage.marque(x)); assertEquals("37ec6243ea80b117", Nuage.marque(l)); assertNull(Nuage.lire("{}")); assertNull(Nuage.lire("oups")) }

    @Test fun coffret() {
        val f = Coffret.lire("""{"format": "lucarne-coffre", "version": 1, "tours": 200000, "sel": "AAECAwQFBgcICQoLDA0ODw==", "boite": "AAECAwQFBgcICQoLRTOOlyk9YCP+s/hO305akKfJM2L/DqECOMM="}""")!!; val k = Coffret.cle("K7QM2XHD9FTA", f.sel, f.tours); assertEquals("bonjour é", f.ouvrir(k)); assertNull(f.ouvrir(Coffret.cle("K7QM2XHD9FTB", f.sel, f.tours)))
        val n = Coffret.cle(Coffret.code()); val t = Coffret.fermer("secret", n); assertFalse("secret" in t); assertFalse(n.code in t); assertEquals("secret", Coffret.lire(t)!!.ouvrir(n)); assertNotEquals("jamais deux fois pareil", t, Coffret.fermer("secret", n)); assertFalse(f.pour(n))
        assertEquals("K7QM2XHD9FTA", Coffret.nettoyer(" k7qm-2xhd-9fta ")); assertEquals("K7QM-2XHD-9FTA", Coffret.lisible("K7QM2XHD9FTA")); assertNull(Coffret.nettoyer("K7QM-2XHD-9FT")); assertNull(Coffret.nettoyer("K7QM-2XHD-9FTAB")); assertNull(Coffret.nettoyer("K7QM-2XHD-9FT0"))
        // affaibli exprès : refusé
        assertNull(Coffret.lire("""{"format": "lucarne-coffre", "version": 1, "tours": 1000, "sel": "AAECAwQFBgcICQoLDA0ODw==", "boite": "AAECAwQFBgcICQoLRTOOlyk9YCP+s/hO305akKfJM2L/DqECOMM="}""")); assertNull(Coffret.lire("{}")); assertNull(Coffret.lire("oups"))
    }
    @Test fun conversation() {
        val p = Memoire(); var fichier: String? = null; var version = 0; var refuse = false; val vus = ArrayList<String>()
        val g = Google(p, "id", "secret") { q: Request -> val u = q.url.toString(); vus += q.method + " " + u.substringBefore('?'); val corps = q.body?.let { Buffer().also(it::writeTo).readUtf8() }.orEmpty()
            when { u.endsWith("device/code") -> 200 to """{"device_code":"d","user_code":"ABCD-EFGH","verification_url":"https://www.google.com/device","interval":1,"expires_in":60}"""
                u.endsWith("/token") && "device_code=d" in corps -> if (version++ == 0) 428 to """{"error":"authorization_pending"}""" else 200 to """{"access_token":"a1","refresh_token":"r1","expires_in":3600,"scope":"${if (refuse) "openid" else "openid https://www.googleapis.com/auth/drive.file"}"}"""
                u.endsWith("/token") -> 200 to """{"access_token":"a2","expires_in":3600}"""; u.endsWith("revoke") -> 200 to ""
                q.header("Authorization") == "Bearer a1" -> 401 to ""
                "/upload/" in u -> { fichier = if (q.method == "PATCH") corps else corps.substringAfterLast("\r\n\r\n").substringBefore("\r\n--"); 200 to "{}" }
                "alt=media" in u -> 200 to fichier!!; q.method == "DELETE" -> { fichier = null; 204 to "" }
                else -> 200 to if (fichier == null) """{"files":[]}""" else """{"files":[{"id":"f","headRevisionId":"1"}]}""" } }
        val c = g.demanderCode()!!; assertEquals(Google.Reponse.ATTENTE, g.verifier(c)); assertEquals(Google.Reponse.RELIE, g.verifier(c)); assertTrue(g.relie)
        assertNull("jeton périmé, renouvelé tout seul", g.lire()); g.ecrire(null, "un"); assertEquals("un", g.lire()!!.third); g.ecrire("f", "deux"); assertEquals("deux", g.lire()!!.third); g.effacer(); assertNull(g.lire())
        g.oublier(); assertFalse(g.relie); refuse = true; assertEquals("sans la case cochée", Google.Reponse.REFUS, g.verifier(c)); assertFalse(g.relie)
    }
    private class Memoire : android.content.SharedPreferences { val m = HashMap<String, Any?>()
        override fun getAll() = m; override fun getString(k: String, d: String?) = m[k] as String? ?: d; @Suppress("UNCHECKED_CAST") override fun getStringSet(k: String, d: MutableSet<String>?) = m[k] as MutableSet<String>? ?: d
        override fun getInt(k: String, d: Int) = d; override fun getLong(k: String, d: Long) = d; override fun getFloat(k: String, d: Float) = d; override fun getBoolean(k: String, d: Boolean) = d; override fun contains(k: String) = k in m
        override fun registerOnSharedPreferenceChangeListener(l: android.content.SharedPreferences.OnSharedPreferenceChangeListener?) {}; override fun unregisterOnSharedPreferenceChangeListener(l: android.content.SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun edit() = object : android.content.SharedPreferences.Editor { override fun putString(k: String, v: String?) = apply { m[k] = v }; override fun putStringSet(k: String, v: MutableSet<String>?) = apply { m[k] = v }; override fun putInt(k: String, v: Int) = apply { m[k] = v }
            override fun putLong(k: String, v: Long) = apply { m[k] = v }; override fun putFloat(k: String, v: Float) = apply { m[k] = v }; override fun putBoolean(k: String, v: Boolean) = apply { m[k] = v }; override fun remove(k: String) = apply { m.remove(k) }; override fun clear() = apply { m.clear() }; override fun commit() = true; override fun apply() {} } }
}
