package io.lucarne.menu

import org.junit.Assert.*
import org.junit.Test
import java.io.DataInputStream
import java.io.File
import java.math.BigInteger
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.interfaces.RSAPublicKey
import kotlin.concurrent.thread

class MenageTest {
    private val tous = Menage.catalogue(File("src/main/assets/menage.json").readText())

    @Test fun catalogueSansDanger() {
        val brut = org.json.JSONArray(File("src/main/assets/menage.json").readText())
        assertEquals("le filtre de sécurité a retiré des lignes : elles n'ont rien à faire dans le catalogue", brut.length(), tous.size)
        assertEquals(tous.size, tous.map { it.paquet }.toSet().size)
        val p = tous.map { it.paquet }.toSet()
        for (x in listOf("com.google.android.apps.tv.launcherx", "com.google.android.tungsten.setupwraith", "com.google.android.tvlauncher", "com.google.android.gms", "com.android.vending", "com.tcl.tv", "com.tcl.tvinput", "com.tcl.suspension", "com.sony.dtv.tvx", "org.droidtv.playtv", "org.droidtv.eum",
            "com.google.android.apps.mediashell", "com.google.android.inputmethod.latin", "com.netflix.ninja", "com.mediatek.wwtv.tvcenter", "com.mediatek.tvinput")) assertFalse(x, x in p)
        assertTrue(tous.all { it.nom.isNotBlank() && it.nom.length < 60 })
        // ce qui peut servir à quelqu'un n'est jamais coché d'avance
        assertTrue(tous.filter { it.genre == Genre.CHOIX }.none { it.cocher })
    }

    @Test fun lecture() {
        val b = Menage.lire(listOf("package:com.tcl.bi\npackage:com.google.android.feedback\npackage:com.android.tv.settings", "package:com.tcl.bi", "   RSS NAME\n 20480 com.google.android.feedback\n10240 com.google.android.feedback:push\n 999 [kworker]",
            "MemTotal:        2014208 kB\nMemFree:  10 kB\nMemAvailable:     614400 kB", "0.5", "cname=com.google.android.feedback\ncname=android.uid.system:1000", "/dev/block/dm-5 5000000 2000000 2437120 45% /data", "hostname\ndns.adguard-dns.com", "package:tv.exemple.cine\npackage:com.tailscale.ipn", "tv.exemple.cine\n"), tous)
        assertEquals(setOf("com.tcl.bi", "com.google.android.feedback"), b.la.map { it.paquet }.toSet()); assertEquals(setOf("com.tcl.bi"), b.coupes)
        assertEquals(30, b.memoire["com.google.android.feedback"]); assertEquals(600, b.libre); assertEquals(1967, b.total); assertEquals(2380, b.place)
        assertTrue(b.rapide); assertTrue("com.google.android.feedback" in b.proteges); assertEquals(Menage.FILTRE, b.dns)
        assertEquals(setOf("tv.exemple.cine", "com.tailscale.ipn"), b.miennes); assertEquals(setOf("tv.exemple.cine"), b.retenues); assertTrue(b.la.first { it.paquet == "com.google.android.feedback" }.modeles > 50)
        assertTrue(Menage.lire(List(9) { "" } + "No operations.", tous).retenues.isEmpty())
        val vide = Menage.lire(listOf("error"), tous); assertTrue(vide.la.isEmpty()); assertNull(vide.dns)
        assertNull(Menage.lire(List(7) { "" } + "opportunistic\ndns.ancien.fr", tous).dns)
    }

    private val paire = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
    private val cle = object : Cle { override fun publique() = paire.public as RSAPublicKey; override fun signer(jeton: ByteArray) = Signature.getInstance("NONEwithRSA").run { initSign(paire.private); update(Adb.SHA1 + jeton); sign() } }
    private fun nom(s: String) = s[0].code or (s[1].code shl 8) or (s[2].code shl 16) or (s[3].code shl 24)

    /** Une télé de poche : elle vérifie la signature comme la vraie, sinon demande la clé, et tient un petit shell. */
    private inner class Tele(val connait: Boolean, val accepte: Boolean = true, val muette: Int = Int.MAX_VALUE) : AutoCloseable {
        val s = ServerSocket(0, 5, InetAddress.getLoopbackAddress()); val port get() = s.localPort; val ordres = ArrayList<String>(); var carte: ByteArray? = null
        val jeton = ByteArray(20) { (it * 7).toByte() }
        init { thread(isDaemon = true) { runCatching { while (true) servir(s.accept()) } } }
        private fun servir(c: java.net.Socket) { val e = DataInputStream(c.getInputStream()); val o = c.getOutputStream(); var su = false
            fun dire(k: String, a: Int, b: Int, t: ByteArray = ByteArray(0)) = Adb.ecrire(o, nom(k), a, b, t)
            while (true) { val m = runCatching { Adb.recevoir(e, 1 shl 20) }.getOrNull() ?: return
                when (m.cmd) {
                    nom("CNXN") -> dire("AUTH", 1, 0, jeton)
                    nom("AUTH") -> if (m.a == 2) { val v = javax.crypto.Cipher.getInstance("RSA/ECB/PKCS1Padding").run { init(javax.crypto.Cipher.DECRYPT_MODE, paire.public); doFinal(m.corps) }; su = connait && v.takeLast(20) == jeton.toList() && v.size == 35
                        if (su) dire("CNXN", 0x01000001, 262144, "device::".toByteArray()) else dire("AUTH", 1, 0, jeton) } else { carte = m.corps; if (accepte) dire("CNXN", 0x01000001, 262144, "device::".toByteArray()) }
                    nom("OPEN") -> { val t = String(m.corps).trim('\u0000').removePrefix("shell:"); ordres += t; if (ordres.size > muette) return c.close(); dire("OKAY", 40, m.a)
                        val r = when { "echo la" in t -> "la"; t.startsWith("pm disable-user") -> if ("tcl.guard" in t) "Error: java.lang.SecurityException" else "Package ${t.substringAfterLast(' ')} new state: disabled-user"; "screensaver_components" in t && "get" in t -> "com.google.android.backdrop/.x"; "enabled_accessibility" in t && "get" in t -> "a.b/a.b.C"; else -> "" }
                        if (r.isNotEmpty()) { dire("WRTE", 40, m.a, "$r\r\n".toByteArray()); check(Adb.recevoir(e, 1 shl 20).cmd == nom("OKAY")) }; dire("CLSE", 40, m.a) }
                } } }
        override fun close() = s.close()
    }
    private fun x(p: String) = Inutile(p, p, "", Genre.PUB, true)

    @Test fun cleConnue() = Tele(true).use { t -> Adb.ouvrir(cle, false, port = t.port).use { a -> assertEquals("la", a.faire("echo la")); assertEquals("", a.faire("rien")); assertEquals("la", a.faire("echo la")) }; assertNull(t.carte) }
    @Test fun demandeLAccord() {
        Tele(false).use { t -> try { Adb.ouvrir(cle, false, port = t.port); fail() } catch (e: Adb.Echec) { assertEquals(Adb.Refus.ATTEND, e.refus) }; assertNull("sans l'utilisateur devant, on ne demande rien", t.carte)
            Adb.ouvrir(cle, true, port = t.port).use { assertEquals("la", it.faire("echo la")) }
            // la clé envoyée, relue comme adbd la relit
            val s = String(t.carte!!).trim('\u0000'); assertTrue(s.endsWith(" lucarne@tele")); val b = ByteBuffer.wrap(java.util.Base64.getDecoder().decode(s.substringBefore(' '))).order(ByteOrder.LITTLE_ENDIAN)
            assertEquals(524, b.remaining()); assertEquals(64, b.int); val n0 = b.int; fun gros(): BigInteger { var v = BigInteger.ZERO; repeat(64) { i -> v = v.or(BigInteger.valueOf(b.int.toLong() and 0xffffffffL).shiftLeft(32 * i)) }; return v }
            val n = gros(); val rr = gros(); assertEquals((paire.public as RSAPublicKey).modulus, n); assertEquals(65537, b.int); assertEquals(-1, n0 * n.toInt()); assertEquals(BigInteger.ONE.shiftLeft(4096).mod(n), rr) }
    }
    @Test fun ferme() { val p = ServerSocket(0).use { it.localPort }; try { Adb.ouvrir(cle, false, port = p); fail() } catch (e: Adb.Echec) { assertEquals(Adb.Refus.FERME, e.refus) } }
    @Test fun coupeAvecFilet() = Tele(true).use { t -> Adb.ouvrir(cle, false, port = t.port).use { a ->
        val vus = ArrayList<String>()
        assertEquals(listOf("com.google.android.backdrop", "com.tcl.bi"), Menage.couper(a, listOf(x("com.google.android.backdrop"), x("com.tcl.guard"), x("com.tcl.bi")), { _, _ -> }) { vus += it })
        assertEquals("chaque coupure confirmée est signalée aussitôt", listOf("com.google.android.backdrop", "com.tcl.bi"), vus)
        val o = t.ordres; val filet = o.indexOfFirst { "sleep 60" in it && "com.tcl.bi" in it }; val coupe = o.indexOfFirst { it.startsWith("pm disable-user") && "com.tcl.bi" in it }; assertTrue(filet in 0 until coupe)
        assertTrue("l'écran de veille coupé est remplacé", o.any { "screensaver_components io.lucarne.menu" in it }); assertFalse(o.any { "uninstall" in it })
        Menage.accueil(a); assertTrue(o.last().contains("'a.b/a.b.C:io.lucarne.menu/io.lucarne.menu.GardeAccueil'"))
        Menage.remettre(a, listOf("com.tcl.bi", "x; rm -rf /")); assertEquals("pm enable --user 0 com.tcl.bi", o.last()) } }
    /** La télé se tait juste après une coupure : on ne confirme pas, et son filet rallumera l'appli. */
    @Test fun silence() = Tele(true, muette = 3).use { t -> Adb.ouvrir(cle, false, port = t.port).use { a ->
        try { Menage.couper(a, listOf(x("com.tcl.bi"), x("com.tcl.logkit")), { _, _ -> }) { }; fail() } catch (e: java.io.IOException) {}
        assertTrue(t.ordres.any { "sleep 60" in it }); assertFalse(t.ordres.any { it.startsWith("touch") || "logkit" in it }) } }
    /** Le cœur d'Android ne passe pas, même si quelqu'un l'ajoutait au catalogue. */
    @Test fun coeur() { for (p in listOf("com.android.shell", "com.android.providers.settings", "com.google.android.permissioncontroller", "com.google.android.ext.services", "com.google.android.modulemetadata", "com.google.android.overlay.modules.ext.services", "com.android.networkstack.tethering", "com.cltv.mal", "com.android.tv.settings", "com.google.android.webview", "android.ext.shared"))
        assertTrue(p, Menage.catalogue("""[{"p":"$p","n":"x","d":"","c":"S","o":1}]""").isEmpty())
        assertEquals(3, Menage.catalogue("""[{"p":"com.google.android.ext.adservices.api","n":"x","d":"","c":"P","o":1,"v":3}]""").single().modeles) }
    @Test fun repos() = Tele(true).use { t -> Adb.ouvrir(cle, false, port = t.port).use { a -> Menage.retenir(a, "tv.exemple.cine", true); assertTrue("RUN_ANY_IN_BACKGROUND ignore; cmd appops write-settings" in t.ordres.joinToString("\n")); val n = t.ordres.size; Menage.retenir(a, "x; reboot", true); assertEquals(n, t.ordres.size) }; assertEquals(90, Menage.patience("TCL TCL")); assertEquals(25, Menage.patience("google Google")) }
    @Test fun fiche() { assertEquals(2, Installe.fiche("""{"code":2,"nom":"2.0","notes":"n","sha256":"${"a".repeat(64)}"}""")!!.code); assertNull(Installe.fiche("{}")); assertNull(Installe.fiche("""{"code":2,"nom":"2.0","sha256":"abc"}""")) }
}
