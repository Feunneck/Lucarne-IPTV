package io.lucarne.tv

import android.content.Context
import io.lucarne.tv.data.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.Request
import okio.Buffer
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.File

/** Plusieurs appareils complets autour d'un même Google Drive, inventé : rien ne doit se perdre, revenir ni tourner en rond. */
class SynchroTest {
    /** Le Drive d'une personne. */
    private class Drive { var fichier: String? = null; var version = 0; var ecrits = 0; var entre: (() -> Unit)? = null; var pendant: (() -> Unit)? = null; var refus = false
        fun repondre(q: Request): Pair<Int, String> { val u = q.url.toString(); val corps = q.body?.let { Buffer().also(it::writeTo).readUtf8() }.orEmpty()
            return when { u.endsWith("/token") && refus -> 400 to """{"error":"invalid_grant"}"""; u.endsWith("/token") -> 200 to """{"access_token":"a","expires_in":3600}"""
                "/upload/" in u -> { pendant?.let { f -> pendant = null; f() }; fichier = if (q.method == "PATCH") corps else corps.substringAfterLast("\r\n\r\n").substringBefore("\r\n--"); version++; ecrits++; 200 to "{}" }
                "alt=media" in u -> (200 to fichier!!).also { entre?.let { f -> entre = null; f() } }
                q.method == "DELETE" -> { fichier = null; 204 to "" }; else -> 200 to if (fichier == null) """{"files":[]}""" else """{"files":[{"id":"f","headRevisionId":"$version"}]}""" } } }
    private val cle = Coffret.cle("K7QM2XHD9FTA", ByteArray(16))
    private inner class Appareil(val drive: Drive, relie: Boolean = true) : Context() {
        override val filesDir: File = java.nio.file.Files.createTempDirectory("appareil").toFile(); override val cacheDir = filesDir
        val prefs = Prefs(this); val google = Google(getSharedPreferences("google", 0), "id", "s", drive::repondre); val suivi = SynchroGoogle(this, prefs, google)
        init { if (relie) relier() }
        fun relier() = suivi.adopter(Google.Acces("1//jeton-de-relance", "a@b.c", cle))
        fun passer() = runBlocking { assertTrue(suivi.etat.value.erreur ?: "pas abouti", suivi.synchroniser().also { if (!it) println(suivi.etat.value.erreur) }) }
        fun compte(a: Account) = runBlocking { prefs.saveAccount(a) }; fun comptes() = runBlocking { prefs.accounts.first().map { it.user }.sorted() }
        fun favoris(vararg i: String) = runBlocking { prefs.importValues(prefs.exportValues() + ("fav_vod" to i.toSet())) }; fun favoris() = runBlocking { prefs.exportValues()["fav_vod"].let { (it as? Set<*>)?.map { x -> "$x" }?.sorted().orEmpty() } }
        fun reprise(k: String, p: Int, t: Long) = runBlocking { val v = prefs.exportValues(); prefs.importValues(v + ("continue" to JSONObject((v["continue"] as String?) ?: "{}").put(k, JSONObject().put("p", p).put("d", 9000).put("t", t).put("n", "Titre")).toString())) }
        fun retirer(k: String) = runBlocking { prefs.removeContinue(k) }; fun reprises() = runBlocking { JSONObject(prefs.exportValues()["continue"] as String? ?: "{}").let { o -> o.keys().asSequence().associateWith { o.getJSONObject(it).getInt("p") } } }
        fun personnes() = runBlocking { prefs.personnes.first().filter { it.id.isNotEmpty() }.map { it.nom }.sorted() }
    }
    private val un = Account("http://un.exemple:80", "anne", "motdepasse-un", "Salon"); private val deux = Account("http://deux.exemple:80/chemin", "bob", "b1")
    @Before fun debut() { Secret.dossier = java.nio.file.Files.createTempDirectory("cle").toFile(); Playback.active = 0 }

    @Test fun unAppareilNeufRetrouveTout() { val d = Drive(); val a = Appareil(d); a.compte(deux); a.compte(un); a.favoris("1", "2"); a.reprise("vod:7", 50, 1000); TmdbKey.set(a, "cle-tmdb"); a.passer()
        for (x in listOf("anne", "motdepasse-un", "exemple", "cle-tmdb", "vod")) assertFalse("$x lisible chez Google", x in d.fichier!!)
        val b = Appareil(d); assertNull(runBlocking { b.suivi.recuperer {} }); assertEquals(listOf("anne", "bob"), b.comptes()); assertEquals("le compte regardé en dernier s'ouvre", "anne", runBlocking { b.prefs.account.first()!!.user }); b.passer()
        assertEquals(listOf("1", "2"), b.favoris()); assertEquals(mapOf("vod:7" to 50), b.reprises()); assertEquals("cle-tmdb", TmdbKey.get(b)); assertEquals("le chemin du serveur reste", "http://deux.exemple/chemin", runBlocking { b.prefs.accounts.first().first { it.user == "bob" }.host })
    }
    @Test fun unAppareilVideNEffaceRien() { val d = Drive(); val a = Appareil(d); a.compte(un); a.favoris("1"); a.passer(); val b = Appareil(d); b.compte(deux); b.passer(); a.passer(); assertEquals(listOf("anne", "bob"), a.comptes()); assertEquals(listOf("anne", "bob"), b.comptes()); assertEquals(listOf("1"), a.favoris()); assertEquals("pas chez un autre fournisseur", emptyList<String>(), b.favoris()) }

    @Test fun ajoutsEtRetraitsCirculent() { val d = Drive(); val a = Appareil(d); a.compte(un); a.favoris("1", "2"); a.reprise("vod:7", 50, 1000); a.reprise("vod:8", 10, 1000); a.passer(); val b = Appareil(d); b.compte(un); b.passer()
        a.favoris("2", "3"); b.favoris("1", "2", "4"); a.retirer("vod:7"); b.reprise("vod:8", 99, 2000); a.passer(); b.passer(); a.passer()
        for (x in listOf(a, b)) { assertEquals(listOf("2", "3", "4"), x.favoris()); assertEquals(mapOf("vod:8" to 99), x.reprises()) }
    }
    @Test fun pasDePingPong() { val d = Drive(); val a = Appareil(d); a.compte(un); a.compte(deux); a.reprise("vod:7", 50, 1000); a.passer(); val b = Appareil(d); b.compte(un.copy(name = "")); b.reprise("ep:3:5", 4, 3000); b.reprise("ep:3:6", 4, 4000); repeat(2) { a.passer(); b.passer() }
        val n = d.ecrits; repeat(4) { a.passer(); b.passer() }; assertEquals("le fichier est récrit sans raison", n, d.ecrits) }

    @Test fun pendantUnFilm() { val d = Drive(); val tele = Appareil(d); tele.compte(un); tele.favoris("1"); tele.passer(); val tel = Appareil(d); tel.compte(un); tel.passer()
        Playback.active = 1; tel.favoris("1", "9"); Playback.active = 0; tel.passer(); Playback.active = 1; tele.passer(); tele.passer(); assertEquals(listOf("1"), tele.favoris()); Playback.active = 0; tele.passer(); tel.passer()
        assertEquals(listOf("1", "9"), tele.favoris()); assertEquals(listOf("1", "9"), tel.favoris()) }

    @Test fun compteRetireEtMotDePasse() { val d = Drive(); val a = Appareil(d); a.compte(deux); a.compte(un); a.passer(); val b = Appareil(d); b.compte(un); b.passer(); assertEquals(listOf("anne", "bob"), b.comptes())
        runBlocking { a.prefs.removeAccount(deux.copy(host = a.prefs.accounts.first().first { it.user == "bob" }.host)) }; a.compte(un.copy(pass = "neuf")); a.passer(); b.passer(); a.passer(); assertEquals(listOf("anne"), a.comptes()); assertEquals(listOf("anne"), b.comptes()); assertEquals("neuf", runBlocking { b.prefs.account.first()!!.pass }) }

    /** Relié à nouveau, ou restauré d'une sauvegarde : ce qui manque ici n'a pas été « retiré ». */
    @Test fun nouvelleLiaison() { val d = Drive(); val a = Appareil(d); a.compte(deux); a.compte(un); a.favoris("1", "2"); TmdbKey.set(a, "k"); a.passer(); val b = Appareil(d); b.compte(un); b.passer()
        runBlocking { b.prefs.accounts.first().filter { it.user == "bob" }.forEach { b.prefs.removeAccount(it) } }; b.favoris(); TmdbKey.set(b, null); b.relier(); b.passer(); a.passer()
        assertEquals(listOf("anne", "bob"), a.comptes()); assertEquals(listOf("anne", "bob"), b.comptes()); assertEquals(listOf("1", "2"), a.favoris()); assertEquals("k", TmdbKey.get(a)); assertEquals("k", TmdbKey.get(b)) }

    @Test fun effaceChezGoogle() { val d = Drive(); val a = Appareil(d); a.compte(un); a.passer(); val b = Appareil(d); b.compte(un); b.passer(); runBlocking { assertNull(a.suivi.oublier(true)) }; assertNull(d.fichier)
        assertFalse("recréé tout seul", runBlocking { b.suivi.synchroniser() }); assertNull(d.fichier); assertTrue(b.suivi.etat.value.code); assertEquals(listOf("anne"), b.comptes()); runBlocking { assertEquals(SynchroGoogle.Porte.NEUVE, b.suivi.porte()); b.suivi.neuf() }; b.passer(); assertNotNull(d.fichier) }

    @Test fun codePerduPuisNouveauCode() { val d = Drive(); val a = Appareil(d); a.compte(un); a.compte(deux); a.passer(); val b = Appareil(d); b.compte(un); val code = runBlocking { b.suivi.recommencer() }; b.passer(); assertFalse(runBlocking { a.suivi.synchroniser() }); assertTrue(a.suivi.etat.value.code)
        runBlocking { assertEquals(SynchroGoogle.Porte.FERMEE, a.suivi.porte()); assertFalse(a.suivi.ouvrirAvec("K7QM2XHD9FTA")); assertTrue(a.suivi.ouvrirAvec(code)) }; a.passer(); b.passer(); assertEquals(listOf("anne", "bob"), a.comptes()); assertEquals(listOf("anne", "bob"), b.comptes()) }

    @Test fun deuxEnMemeTemps() { val d = Drive(); val a = Appareil(d); a.compte(un); a.passer(); val b = Appareil(d); b.compte(un); b.passer(); a.favoris("1"); b.favoris("2"); d.entre = { b.passer() }; a.passer(); b.passer(); assertEquals(listOf("1", "2"), a.favoris()); assertEquals(listOf("1", "2"), b.favoris()) }

    @Test fun profils() { val d = Drive(); val a = Appareil(d); a.compte(un); CodeParental.poser(a, "1234"); runBlocking { a.prefs.garderPersonne(Personne("ab", "Léa", 2)); a.prefs.garderPersonne(Personne("cd", "Tom", 3, true)) }; a.passer(); val b = Appareil(d); b.compte(un); b.passer()
        assertEquals("sans code parental, le profil enfant attend", listOf("Léa"), b.personnes()); assertEquals(listOf("Tom"), b.suivi.etat.value.enfants); a.passer(); b.passer(); assertEquals(listOf("Léa", "Tom"), a.personnes())
        CodeParental.poser(b, "4321"); b.passer(); assertEquals(listOf("Léa", "Tom"), b.personnes()); assertTrue(runBlocking { b.prefs.personnes.first().first { it.nom == "Tom" }.enfant }); assertTrue(b.suivi.etat.value.enfants.isEmpty())
        runBlocking { a.prefs.retirerPersonne("ab") }; a.passer(); b.passer(); a.passer(); assertEquals(listOf("Tom"), a.personnes()); assertEquals(listOf("Tom"), b.personnes()); val n = d.ecrits; repeat(3) { a.passer(); b.passer() }; assertEquals(n, d.ecrits) }

    /** Sur l'autre appareil, le même prénom n'est pas un profil enfant : le relier ne doit pas lever la protection. */
    @Test fun enfantProtege() { val d = Drive(); val a = Appareil(d); a.compte(un); CodeParental.poser(a, "1234"); runBlocking { a.prefs.garderPersonne(Personne("cd", "Tom", 3, true)) }; a.passer(); val b = Appareil(d); b.compte(un); runBlocking { b.prefs.garderPersonne(Personne("zz", "Tom", 1)) }
        fun enfant(x: Appareil) = runBlocking { x.prefs.personnes.first().first { it.nom == "Tom" }.enfant }
        repeat(2) { b.passer(); a.passer() }; assertTrue("la télé garde son profil enfant", enfant(a)); assertEquals(listOf("Tom"), b.suivi.etat.value.enfants); val n = d.ecrits; repeat(3) { a.passer(); b.passer() }; assertEquals(n, d.ecrits)
        CodeParental.poser(b, "9999"); b.passer(); assertTrue(enfant(b)); b.relier(); b.passer(); a.passer(); assertTrue(enfant(a))
        // levé exprès, là où un code parental veille : cela suit
        runBlocking { a.prefs.garderPersonne(a.prefs.personnes.first().first { it.nom == "Tom" }.copy(enfant = false)) }; a.passer(); b.passer(); a.passer(); assertFalse(enfant(a)); assertFalse(enfant(b)) }

    /** Le prénom du profil suit : un appareil neuf le reçoit, et le dernier changement gagne. */
    @Test fun prenom() { val d = Drive(); val a = Appareil(d); a.compte(un); runBlocking { a.prefs.nommer("Camille", 3) }; a.passer(); assertFalse("Camille" in d.fichier!!); val b = Appareil(d); assertNull(runBlocking { b.suivi.recuperer {} }); assertEquals("Camille", runBlocking { b.prefs.moi() }!!.nom); b.passer()
        runBlocking { b.prefs.nommer("Cam", 4) }; b.passer(); a.passer(); for (x in listOf(a, b)) assertEquals(Personne("", "Cam", 4), runBlocking { x.prefs.moi() }); val n = d.ecrits; repeat(3) { a.passer(); b.passer() }; assertEquals(n, d.ecrits) }

    @Test fun vieuxMotDePasse() { val d = Drive(); val a = Appareil(d); a.compte(un.copy(pass = "bon")); a.passer(); val b = Appareil(d); b.compte(un.copy(pass = "perime")); b.passer(); a.passer(); for (x in listOf(a, b)) assertEquals("bon", runBlocking { x.prefs.account.first()!!.pass }) }

    /** Deux écritures au même instant : Google garde la dernière, l'autre ne doit pas se croire retirée. */
    @Test fun ecritureRecouverte() { val d = Drive(); val a = Appareil(d); a.compte(un); a.favoris("0"); a.passer(); val b = Appareil(d); b.compte(un); b.passer(); a.passer(); a.favoris("0", "1"); b.favoris("0", "2"); d.pendant = { a.passer() }; b.passer(); repeat(2) { a.passer(); b.passer() }
        assertEquals(listOf("0", "1", "2"), a.favoris()); assertEquals(listOf("0", "1", "2"), b.favoris()); val n = d.ecrits; repeat(3) { a.passer(); b.passer() }; assertEquals(n, d.ecrits) }

    /** Un compte écrit par une version plus récente reste dans le fichier, même si on ne sait pas le lire. */
    @Test fun compteIllisible() { val d = Drive(); val a = Appareil(d); a.compte(un); a.passer(); fun clair(): String { return Coffret.lire(d.fichier!!)!!.ouvrir(cle)!! }; val o = JSONObject(clair()); o.getJSONArray("comptes").put(JSONObject().put("futur", "abc")); d.fichier = Coffret.fermer(o.toString(), cle); d.version++
        a.passer(); val b = Appareil(d); b.compte(deux); repeat(2) { b.passer(); a.passer() }; assertTrue("futur" in clair()); assertEquals(listOf("anne", "bob"), a.comptes()); val n = d.ecrits; repeat(3) { a.passer(); b.passer() }; assertEquals(n, d.ecrits) }

    /** L'accès est retiré chez Google : il faut relier, mais le code Lucarne reste connu ici. */
    @Test fun accesRetire() { val d = Drive(); val a = Appareil(d); a.compte(un); a.passer(); val b = Appareil(d); b.compte(un); d.refus = true; assertFalse(runBlocking { b.suivi.synchroniser() }); assertFalse(b.google.relie); assertNotNull("le code est perdu", b.google.coffret); assertEquals(listOf("anne"), b.comptes()) }

    @Test fun qrCodeEtGoogle() { val d = Drive(); val a = Appareil(d); a.compte(un); a.passer(); val b = Appareil(Drive(), relie = false); val m = JSONObject().put("version", 1).put("marque", Nuage.marque(un)).put("comptes", org.json.JSONArray(listOf(Jumelage.objet(un)))).put("valeurs", JSONObject(PrefsCodec.encode(mapOf("fav_vod" to setOf("5")))))
        assertNull(runBlocking { Jumelage.poser(b, b.prefs, Jumelage.lire(m.toString().toByteArray())!!) {} }); assertEquals(listOf("5"), b.favoris()); assertEquals(listOf("anne"), b.comptes())
        m.put("comptes", org.json.JSONArray()).put("marque", Nuage.marque(deux)).put("valeurs", JSONObject(PrefsCodec.encode(mapOf("fav_vod" to setOf("6"))))); runBlocking { Jumelage.poser(b, b.prefs, Jumelage.lire(m.toString().toByteArray())!!) {} }; assertEquals("favoris d'un autre fournisseur refusés", listOf("5"), b.favoris()) }
}
