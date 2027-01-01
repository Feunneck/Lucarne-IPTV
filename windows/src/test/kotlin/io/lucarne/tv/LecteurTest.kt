package io.lucarne.tv

import io.lucarne.tv.bureau.*
import io.lucarne.tv.data.*
import io.lucarne.tv.lecture.*
import io.lucarne.tv.ui.PlayerTarget
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*

/** Le lecteur entier, avec mpv, contre le faux fournisseur : sans fenêtre, mais avec de vrais flux. */
class LecteurTest {
    private lateinit var s: Serveur; private lateinit var app: LucarneApp; private val j get() = app.joueur
    @Before fun debut() = runBlocking { Assume.assumeTrue(Mpv.present); s = Serveur(); val d = dossierEssai(); app = LucarneApp(d, java.io.File(d, "cache"), java.io.File(d, "videos")); Lectures.app = app; app.prefs.saveAccount(s.compte)
        withContext(Dispatchers.Main) { app.repo.load(); j.fenetre(0L); j.regler(0) }; attendre("catalogue") { app.repo.state.value is Repository.State.Ready } }
    @After fun fin() = runBlocking { if (::app.isInitialized) { withContext(Dispatchers.Main) { j.fermer(true); j.sansFenetre() }; app.scope.cancel(); s.arreter() } }
    private suspend fun attendre(quoi: String, ms: Long = 25_000, c: () -> Boolean) { val ok = withTimeoutOrNull(ms) { while (!withContext(Dispatchers.Main) { c() }) delay(60); true }; if (ok == null) fail("$quoi n'arrive pas ; image=${j.image} attend=${j.attend} erreur=${j.erreur} pos=${j.pos} durée=${j.duree} retard=${j.retard} vus=${s.vus.takeLast(6)}") }
    private suspend fun faire(f: suspend () -> Unit) = withContext(Dispatchers.Main) { f() }
    private val chaines get() = app.repo.catalog!!.liveGroups

    @Test fun direct() = runBlocking {
        j.let { faire { it.voisines = chaines; it.ouvrir(PlayerTarget.Live(chaines[0].primary.id, io.lucarne.tv.ui.CAT_ALL)) } }; attendre("le direct") { j.image && j.pos > 7_000 }; assertNull(j.erreur); assertTrue(j.epg.isNotEmpty())
        faire { j.basculer() }; attendre("la pause") { j.pause }; val p = j.pos; delay(6_000); assertTrue("le retard grandit pendant la pause : ${j.retard}", j.retard > 4_000); assertTrue(kotlin.math.abs(j.pos - p) < 800)
        faire { j.basculer() }; attendre("la reprise") { !j.pause && j.pos > p + 500 }; val r = j.retard; faire { j.sauter(-5_000) }; attendre("le retour en arrière") { j.retard > r + 3_000 }
        faire { j.auDirect() }; attendre("le retour au direct") { j.retard < 3_000 }
        // enregistrer, réduire, fermer : l'écriture continue
        faire { j.enregistrer("Essai : 1/2", 0) }; assertNotNull(app.recordings.live.value); delay(3_000); faire { j.fermer() }; assertEquals(Taille.CACHE, j.taille); assertTrue(j.ouvert); delay(20_000)
        faire { j.fermer(true) }; assertFalse(j.ouvert); val e = app.recordings.list.value.single(); val f = app.recordings.file(e.id); assertTrue("${f.length()} octets", f.length() > 200_000); assertTrue(f.name, f.name.startsWith("Essai 1 2 - ")); assertTrue(e.durationMs > 15_000)
        attendre("la connexion rendue") { s.ouverts.get() == 0 }; assertEquals("une seule connexion à la fois", 1, s.maxOuverts.get())
        faire { j.ouvrir(PlayerTarget.Vod(-1), e.id) }; attendre("la relecture") { j.image && j.duree > 10_000 }; assertEquals("Essai : 1/2", j.titre)
    }
    @Test fun zapping() = runBlocking { faire { j.voisines = chaines; j.ouvrir(PlayerTarget.Live(chaines[0].primary.id, io.lucarne.tv.ui.CAT_ALL)) }; attendre("la chaîne") { j.image }; faire { delay(400); j.zap(1) }; assertTrue(chaines[1].variants.any { it.id == j.id }); attendre("la suivante") { j.image }; faire { j.zap(-1); j.zap(-1) }; assertTrue(chaines.last().variants.any { it.id == j.id }); attendre("la dernière") { j.image }; assertEquals(chaines.last().title, j.titre); assertEquals(1, s.maxOuverts.get()) }
    @Test fun film() = runBlocking {
        val v = app.repo.catalog!!.vodGroups[0].primary; faire { j.ouvrir(PlayerTarget.Vod(v.id)) }; attendre("le film") { j.image && j.duree > 590_000 && j.pos > 300 }; attendre("les pistes") { j.pistes.count { it.genre == "audio" } == 2 }
        assertEquals("le français d'abord", "Français", j.pistes.first { it.genre == "audio" && it.active }.nom.substringBefore(" ·")); assertTrue("sous-titres éteints", j.pistes.none { it.genre == "sub" && it.active }); val st = j.pistes.first { it.genre == "sub" }; faire { j.piste("sub", st.id) }; attendre("les sous-titres") { j.pistes.any { it.genre == "sub" && it.active } }
        faire { j.allerA(300_000) }; attendre("le saut") { j.pos in 299_000..307_000 && !j.attend }; faire { j.fermer() }; delay(500); val g = app.prefs.getPosition("vod:${v.id}"); assertTrue("position gardée : $g", g in 299_000..309_000)
        faire { j.ouvrir(PlayerTarget.Vod(v.id)) }; attendre("la reprise") { j.image && j.pos > g - 6_000 }; faire { j.allure(2f); j.allerA(596_000) }; attendre("la fin") { j.fini }; delay(400); assertEquals(0L, app.prefs.getPosition("vod:${v.id}"))
    }
    @Test fun episodes() = runBlocking {
        val g = app.repo.catalog!!.seriesGroups[0]; val eps = episodesDe(app, app.repo, g.primary.id); faire { j.ouvrir(PlayerTarget.Episode(g.primary.id, eps[0].id)) }; attendre("l'épisode") { j.image && j.duree > 590_000 }; assertEquals(eps[1].id, j.suivant?.id)
        faire { j.allerA(594_000) }; attendre("le bouton suivant ou la fin") { j.finProche || j.fini }; attendre("le compte à rebours") { j.compte > 0 }; attendre("l'épisode suivant tout seul", 20_000) { j.id == eps[1].id && j.image }
    }
    @Test fun replay() = runBlocking { val g = chaines.first { it.variants.any { v -> v.hasArchive } }; val t = System.currentTimeMillis() / 1000 / 60 * 60 - 7200; faire { j.ouvrir(PlayerTarget.Timeshift(g.variants.first { it.hasArchive }.id, t, 60)) }; attendre("le replay") { j.image && j.pos > 300 }; assertTrue(j.heureReplay in t..t + 30); faire { j.allerReplay(t + 1800) }; attendre("plus loin") { j.image && j.heureReplay in t + 1790..t + 1830 } }
    @Test fun panne() = runBlocking { faire { j.ouvrir(PlayerTarget.Live(chaines[0].primary.id, io.lucarne.tv.ui.CAT_ALL)) }; attendre("le direct") { j.image }; faire { j.enregistrer("Coupé", 0) }; delay(32_000); val n = s.vus.size; s.coupe = true; delay(1_500); s.coupe = false; attendre("la reconnexion") { s.vus.size > n && j.image && !j.attend && j.erreur == null }
        assertNotNull("l'enregistrement continue", app.recordings.live.value); val avant = app.recordings.dossier.listFiles()!!.sumOf { it.length() }; delay(12_000); println("avant " + app.recordings.dossier.listFiles()!!.joinToString { it.name + " " + it.length() }); faire { j.fermer(true) }; attendre("le fichier") { app.recordings.list.value.isNotEmpty() }; val f = app.recordings.dossier.listFiles()!!; assertEquals(f.joinToString { it.name }, 1, f.size); assertTrue("tout est recollé : ${f[0].length()} après $avant", f[0].length() > avant && avant > 200_000) }
}
