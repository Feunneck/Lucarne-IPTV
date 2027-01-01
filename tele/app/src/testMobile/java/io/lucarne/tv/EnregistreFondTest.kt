package io.lucarne.tv

import io.lucarne.tv.data.*
import io.lucarne.tv.mobile.EnregistreFond
import kotlinx.coroutines.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.net.ServerSocket
import java.nio.file.Files

/** Une chaîne qui coule sans fin, un enregistrement, et un lecteur qui se ferme. */
class EnregistreFondTest {
    private val dossier = Files.createTempDirectory("ef").toFile(); private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default); private val s = ServerSocket(0)
    @Volatile private var ouverts = 0; @Volatile private var demandes = 0; @Volatile private var libere = 0; @Volatile private var coupe = 0
    init { Thread { while (true) { val c = runCatching { s.accept() }.getOrNull() ?: break; Thread { c.use { x -> demandes++; ouverts++; runCatching {
        val t = StringBuilder(); while (!t.endsWith("\r\n\r\n")) t.append(x.getInputStream().read().toChar())
        val o = x.getOutputStream(); o.write("HTTP/1.1 200 OK\r\nContent-Type: video/mp2t\r\n\r\n".toByteArray()); val p = ByteArray(188 * 50) { if (it % 188 == 0) 0x47 else 1 }; while (true) { o.write(p); o.flush(); Thread.sleep(10) } }; ouverts-- } }.start() } }.start() }
    @After fun fin() { scope.cancel(); s.close(); dossier.deleteRecursively() }
    private fun attendre(quoi: String, f: () -> Boolean) { val x = System.nanoTime() + 10_000_000_000L; while (!f()) { assertTrue(quoi, System.nanoTime() < x); Thread.sleep(10) } }
    private val enr = Recordings(dossier.resolve("e"), free = { 100L shl 30 }); private val fond = EnregistreFond(scope, enr, { libere++ }) { coupe++ }; private val moi = StreamWatch.Owner("lecteur")
    private fun lancer(): LiveSession { val x = LiveSession(dossier.resolve("d"), 200L shl 20, "essai"); x.owner = moi; x.tap = { b, n -> enr.write(b, n) }; StreamWatch.register(moi); x.start("http://127.0.0.1:${s.localPort}/x.ts"); attendre("rien n'arrive") { x.buffer.writeOffset > 50_000 }; assertNull(enr.start("Titre", "Chaîne", null, "c1", 0)); return x }
    private val taille get() = enr.live.value?.let { enr.file(it.id).length() } ?: 0L

    @Test fun continueSansLecteurPuisRendLaConnexion() { val x = lancer(); fond.garder(x, moi, 7); val a = taille; attendre("le fichier ne grandit plus") { taille > a + 200_000 }; assertEquals(7, fond.chaine.value); assertEquals("une seule connexion, jamais refaite", 1, demandes)
        assertNull("autre chaîne", fond.reprendre("c2")); assertSame(x, fond.reprendre("c1")!!.first); assertFalse(fond.actif); val b = taille; attendre("coupé au retour") { taille > b + 100_000 }; assertEquals(1, demandes); assertEquals(0, libere)
        fond.garder(x, moi, 7); enr.finish(); attendre("connexion pas rendue") { ouverts == 0 && !fond.actif }; assertEquals(1, libere); assertEquals(1, enr.list.value.size); assertEquals(0, coupe) }
    @Test fun cedeAUneAutreLecture() { val x = lancer(); fond.garder(x, moi, 7); attendre("rien écrit") { taille > 100_000 }; runBlocking { StreamWatch.takeOver(StreamWatch.Owner("autre")) }; assertNull(enr.live.value); assertFalse(fond.actif); assertEquals(1, coupe); assertEquals(1, enr.list.value.size); attendre("encore ouverte") { ouverts == 0 } }
}
