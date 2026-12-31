package io.lucarne.tv

import io.lucarne.tv.mobile.*
import kotlinx.coroutines.*
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.net.ServerSocket
import java.nio.file.Files

class TelechargementsTest {
    private val dossier = Files.createTempDirectory("dl").toFile(); private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @After fun fin() { scope.cancel(); dossier.deleteRecursively() }
    private val contenu = ByteArray(3_000_000) { (it * 31 + it / 977).toByte() }
    /** Coupe au milieu, une fois sur [coupures]. */
    private inner class Serveur(@Volatile var coupures: Int = 0, @Volatile var debit: Long = 0, val code: Int = 206, val reprend: Boolean = true) {
        val s = ServerSocket(0); val demandes = java.util.concurrent.CopyOnWriteArrayList<Long>(); @Volatile var ouverts = 0; @Volatile var maximum = 0; val url = "http://127.0.0.1:${s.localPort}/x"
        init { Thread { while (true) { val c = runCatching { s.accept() }.getOrNull() ?: break; Thread { c.use { x -> runCatching {
            val t = StringBuilder(); val e = x.getInputStream(); while (!t.endsWith("\r\n\r\n")) t.append(e.read().toChar())
            val a = (if (reprend) Regex("bytes=(\\d+)-").find(t) else null)?.groupValues?.get(1)?.toLong() ?: 0L; demandes += a; synchronized(this) { ouverts++; maximum = maxOf(maximum, ouverts) }
            try { val o = x.getOutputStream()
                if (code >= 400) { o.write("HTTP/1.1 $code X\r\nContent-Length: 0\r\n\r\n".toByteArray()); return@runCatching }
                o.write((if (a > 0) "HTTP/1.1 206 P\r\nContent-Range: bytes $a-${contenu.size - 1}/${contenu.size}\r\n" else "HTTP/1.1 200 OK\r\n").toByteArray() + "Content-Length: ${contenu.size - a}\r\n\r\n".toByteArray())
                var p = a.toInt(); while (p < contenu.size) { val k = minOf(50_000, contenu.size - p); o.write(contenu, p, k); p += k; if (debit > 0) Thread.sleep(debit); if (coupures > 0 && p - a > 1_200_000) { coupures--; return@runCatching } } } finally { synchronized(this) { ouverts-- } }
        } } }.start() } }.start() }
    }
    private fun file(s: Serveur, libre: Long = 100L shl 30, wifi: () -> Boolean? = { true }) = Telechargements(dossier, OkHttpClient(), scope, { s.url }, { libre }, wifi, attente = 20).also { it.charger() }
    private fun t(id: String, auto: Boolean = false) = Telecharge(id, "c", "Titre", "", null, "mkv", 0, auto = auto)
    private fun attendre(f: () -> Boolean) { val x = System.nanoTime() + 15_000_000_000L; while (!f()) { assertTrue("trop long", System.nanoTime() < x); Thread.sleep(10) } }
    private fun Telechargements.etat(id: String) = liste.value.first { it.id == id }.etat

    @Test fun reprendAuMilieu() { val s = Serveur(coupures = 2); val d = file(s); d.ajouter(t("vod:1")); attendre { d.etat("vod:1") == EtatTelechargement.FINI }
        assertArrayEquals(contenu, d.local("vod:1", "c")!!.readBytes()); assertEquals(3, s.demandes.size); assertTrue(s.demandes[1] > 0); assertNull("autre compte", d.local("vod:1", "d"))
        // relue au démarrage suivant
        assertEquals(EtatTelechargement.FINI, file(s).etat("vod:1")) }
    @Test fun unALaFoisEtCedeALaLecture() { val s = Serveur(debit = 20); val d = file(s); d.ajouter(t("vod:1")); d.ajouter(t("vod:2")); attendre { d.liste.value[0].octets > 0 || s.demandes.size > 0 }; Thread.sleep(300)
        d.bloquer(true); attendre { s.ouverts == 0 && d.etat("vod:1") == EtatTelechargement.ATTENTE }; val n = s.demandes.size; Thread.sleep(200); assertEquals("rien ne part pendant une lecture", n, s.demandes.size)
        s.debit = 0; d.bloquer(false); attendre { d.liste.value.all { it.etat == EtatTelechargement.FINI } }; assertTrue(s.maximum <= 2); assertTrue(s.demandes[n] > 0); assertArrayEquals(contenu, d.local("vod:1", "c")!!.readBytes()) }
    @Test fun pauseSuppressionEtRefus() { val s = Serveur(debit = 20); val d = file(s); d.ajouter(t("ep:1:2", auto = true)); attendre { d.etat("ep:1:2") == EtatTelechargement.ENCOURS }
        d.basculer(d.trouve("ep:1:2")); attendre { s.ouverts == 0 && d.etat("ep:1:2") == EtatTelechargement.PAUSE }; d.retirer(d.trouve("ep:1:2")); assertTrue(d.liste.value.isEmpty())
        d.ajouter(t("ep:1:2", auto = true)); assertTrue("supprimé à la main : on ne le remet pas", d.liste.value.isEmpty()); d.ajouter(t("ep:1:2")); assertEquals(1, d.liste.value.size) }
    @Test fun wifiSeulement() { var w: Boolean? = false; val s = Serveur(); val d = file(s, wifi = { w }); d.ajouter(t("vod:1")); Thread.sleep(200); assertEquals(0, s.demandes.size); assertTrue(d.attendWifi); w = true; d.reseauChange(); attendre { d.etat("vod:1") == EtatTelechargement.FINI } }
    @Test fun pannes() { val d = file(Serveur(code = 403)); d.ajouter(t("vod:1")); attendre { d.etat("vod:1") == EtatTelechargement.ERREUR }; assertEquals("Accès refusé par le serveur", d.liste.value[0].motif)
        val p = Telechargements(File(dossier, "b"), OkHttpClient(), scope, { "http://127.0.0.1:1/x" }, { 100L shl 20 }, { true }, 10).also { it.charger() }; p.ajouter(t("vod:2")); attendre { p.etat("vod:2") == EtatTelechargement.ERREUR }; assertEquals("Plus assez de place", p.liste.value[0].motif) }
    @Test fun menage() { val s = Serveur(); val d = file(s); d.ajouter(t("ep:1:2", auto = true)); d.ajouter(t("ep:1:3", auto = true)); d.ajouter(t("ep:1:4")); attendre { d.liste.value.all { it.etat == EtatTelechargement.FINI } }
        d.menage("c", setOf("ep:1:3"), { it.id == "ep:1:2" || it.id == "ep:1:4" }); assertEquals("un épisode demandé reste, même vu", listOf("ep:1:4", "ep:1:3").toSet(), d.liste.value.map { it.id }.toSet()) }
    @Test fun memeNumeroDeuxComptes() { val s = Serveur(); val d = file(s); d.ajouter(t("vod:1")); d.ajouter(t("vod:1").copy(compte = "autre")); attendre { d.liste.value.size == 2 && d.liste.value.all { it.etat == EtatTelechargement.FINI } }
        d.retirer(d.liste.value.first { it.compte == "c" }); Thread.sleep(200); assertEquals(listOf("autre"), d.liste.value.map { it.compte }); assertArrayEquals(contenu, d.local("vod:1", "autre")!!.readBytes()) }
    @Test fun serveurSansReprise() { val s = Serveur(coupures = 50, reprend = false); val d = file(s); d.ajouter(t("vod:1")); attendre { d.etat("vod:1") == EtatTelechargement.ERREUR }; assertEquals("Le serveur coupe avant la fin", d.liste.value[0].motif); assertEquals(4, s.demandes.size) }
    private fun Telechargements.trouve(id: String) = liste.value.first { it.id == id }
}
