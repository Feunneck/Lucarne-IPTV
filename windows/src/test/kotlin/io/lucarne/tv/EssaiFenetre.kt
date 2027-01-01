package io.lucarne.tv

import io.lucarne.tv.bureau.EssaiReel
import io.lucarne.tv.data.Repository
import io.lucarne.tv.lecture.Taille
import io.lucarne.tv.ui.CAT_ALL
import io.lucarne.tv.ui.PlayerTarget
import kotlinx.coroutines.*
import java.awt.Rectangle
import java.awt.Robot
import java.awt.Toolkit
import java.awt.event.InputEvent
import java.awt.event.KeyEvent
import java.io.File
import javax.imageio.ImageIO
import kotlin.system.exitProcess

/** L'appli entière dans sa vraie fenêtre : souris et clavier envoyés par le système, une photo à chaque étape. */
fun main() {
    val s = Serveur(); val d = dossierEssai(); System.setProperty("lucarne.dossier", d.path); val t0 = System.currentTimeMillis(); val rates = ArrayList<String>()
    EssaiReel.avant = { app -> runBlocking { app.prefs.saveAccount(s.compte) } }
    val reduit = System.getenv("REDUIT") != null
    EssaiReel.scenario = label@{ app, w, _, quitter -> val r = Robot().apply { autoDelay = 40 }; val j = app.joueur
        fun dire(x: String) { println("[%6.1f] %s".format((System.currentTimeMillis() - t0) / 1000.0, x)) }
        fun verif(n: String, ok: Boolean) { dire((if (ok) "ok     " else "RATÉ   ") + n); if (!ok) rates += n }
        fun etat() = dire("   " + java.awt.Window.getWindows().filter { it.isVisible }.joinToString { "${it.javaClass.simpleName} ${it.bounds.let { b -> "${b.x},${b.y} ${b.width}x${b.height}" }} actif=${it.isActive} ${(it as? androidx.compose.ui.awt.ComposeWindow)?.placement ?: ""}" } + " " + EssaiReel.detail())
        suspend fun photo(n: String) = withContext(Dispatchers.IO) { ImageIO.write(r.createScreenCapture(Rectangle(Toolkit.getDefaultToolkit().screenSize)), "png", File("$n.png")); dire("photo $n") }
        suspend fun touche(k: Int, avec: Int? = null) = withContext(Dispatchers.IO) { avec?.let { r.keyPress(it) }; r.keyPress(k); r.keyRelease(k); avec?.let { r.keyRelease(it) }; delay(500) }
        suspend fun souris(x: Double, y: Double, clic: Int? = null) { val b = w.bounds; val px = b.x + (b.width * x).toInt(); val py = b.y + (b.height * y).toInt(); withContext(Dispatchers.IO) { r.mouseMove(px - 6, py); r.mouseMove(px, py); clic?.let { r.mousePress(it); r.mouseRelease(it) }; delay(450) } }
        suspend fun attendre(n: String, ms: Long = 20_000, c: () -> Boolean) = verif(n, withTimeoutOrNull(ms) { while (!c()) delay(50); true } == true)
        if (reduit) { attendre("catalogue") { app.repo.state.value is Repository.State.Ready }; delay(3_000); verif("rien à l'écran", !w.isVisible); photo("20-reduit"); j.ouvrir(PlayerTarget.Live(app.repo.catalog!!.liveGroups[0].primary.id, CAT_ALL), t = Taille.CACHE); attendre("la chaîne s'ouvre sans fenêtre") { j.image }; j.enregistrer("Réduit", 0); delay(27_000); verif("toujours caché", !w.isVisible)
            Thread { println("RÉSULTAT réduit ${if (rates.isEmpty()) "tout est bon" else "raté : $rates"}") }.start(); quitter(); return@label }
        try {
            attendre("catalogue") { app.repo.state.value is Repository.State.Ready }; delay(2_500); dire("fenêtre ${w.bounds}"); w.toFront(); photo("1-accueil"); souris(0.35, 0.82); photo("2-survol")
            val l = app.repo.catalog!!.liveGroups; val t = System.currentTimeMillis(); j.ouvrir(PlayerTarget.Live(l[0].primary.id, CAT_ALL)); attendre("le direct s'affiche") { j.image }; dire("première image en ${System.currentTimeMillis() - t} ms"); souris(0.5, 0.6); delay(600); photo("3-direct"); dire("infos ${j.infos}")
            souris(0.5, 0.55); delay(4_200); photo("4-sans-commandes"); souris(0.45, 0.4); delay(500); photo("4b-revenues"); dire("fenêtres " + java.awt.Window.getWindows().filter { it.isVisible }.joinToString { "${it.javaClass.simpleName} ${it.bounds}" })
            if (System.getenv("COURT") != null) { touche(KeyEvent.VK_F); delay(1500); photo("5"); dire("fenêtres " + java.awt.Window.getWindows().filter { it.isVisible }.joinToString { "${it.javaClass.simpleName} ${it.bounds}" }); quitter(); return@label }
            touche(KeyEvent.VK_F); delay(1_500); photo("5-plein-ecran"); etat(); verif("plein écran sans bord", w.width >= Toolkit.getDefaultToolkit().screenSize.width && w.height >= Toolkit.getDefaultToolkit().screenSize.height && w.insets.top == 0); touche(KeyEvent.VK_F); delay(1_200); etat(); val large0 = w.width; photo("5b-retour"); verif("sortie du plein écran", w.insets.top > 0 || System.getProperty("os.name") == "Linux"); touche(KeyEvent.VK_P); delay(1_200); etat(); photo("5c-flottante"); verif("la fenêtre flotte", w.width < 560 && w.isAlwaysOnTop); touche(KeyEvent.VK_P); delay(1_000); etat(); verif("elle revient", w.width == large0 && !w.isAlwaysOnTop)
            touche(KeyEvent.VK_L); delay(900); photo("6-liste"); touche(KeyEvent.VK_L)
            touche(KeyEvent.VK_PAGE_DOWN); attendre("Page suiv. change de chaîne") { l[1].variants.any { it.id == j.id } && j.image }
            touche(KeyEvent.VK_SPACE); verif("Espace met en pause", j.pause); touche(KeyEvent.VK_SPACE); verif("Espace relance", !j.pause)
            val v = j.volume; touche(KeyEvent.VK_DOWN); verif("↓ baisse le son", j.volume < v); souris(0.5, 0.5, InputEvent.BUTTON3_DOWN_MASK); delay(600); photo("7-options"); touche(KeyEvent.VK_ESCAPE); verif("Échap ferme le menu, pas la vidéo", j.taille == Taille.GRAND)
            souris(0.5, 0.45, InputEvent.BUTTON1_DOWN_MASK); delay(500); verif("un clic met en pause", j.pause); souris(0.5, 0.45, InputEvent.BUTTON1_DOWN_MASK); delay(500); verif("un clic relance", !j.pause)
            touche(KeyEvent.VK_ESCAPE); delay(900); etat(); verif("Échap réduit", j.taille == Taille.PETIT); photo("8-petit"); souris(0.3, 0.8); photo("9-petit-survol")
            souris(0.86, 0.75, InputEvent.BUTTON1_DOWN_MASK); delay(900); verif("un clic sur la petite vidéo l'agrandit", j.taille == Taille.GRAND)
            j.enregistrer("Essai", 0); delay(1_000); souris(0.5, 0.6); etat(); photo("10-enregistre"); j.fermer(); delay(800); photo("11-enregistre-cache"); verif("l'enregistrement continue", app.recordings.live.value != null); delay(27_000); j.fermer(true); delay(1_500); verif("le fichier existe", app.recordings.list.value.firstOrNull()?.let { app.recordings.file(it.id).length() > 200_000 } == true)
            val f = app.repo.catalog!!.vodGroups[0].primary; j.ouvrir(PlayerTarget.Vod(f.id)); attendre("le film") { j.image && j.duree > 0 }; touche(KeyEvent.VK_RIGHT); delay(700); verif("→ avance de 10 s", j.pos > 9_000); j.pistes.firstOrNull { it.genre == "sub" }?.let { j.piste("sub", it.id) }; delay(1_500); souris(0.5, 0.6); photo("12-film-sous-titres"); j.fermer(true); delay(600)
            touche(KeyEvent.VK_F, KeyEvent.VK_CONTROL); delay(900); photo("13-recherche"); w.setSize(840, 600); delay(900); photo("14-petite-fenetre")
            val m = Runtime.getRuntime(); dire("mémoire Java ${(m.totalMemory() - m.freeMemory()) shr 20} Mo sur ${m.totalMemory() shr 20}")
        } catch (e: Throwable) { rates += "$e"; e.printStackTrace() }
        println("RÉSULTAT ${if (rates.isEmpty()) "tout est bon" else "raté : $rates"}"); Thread { Thread.sleep(8_000); println("RÉSULTAT l'appli ne s'est pas fermée"); Runtime.getRuntime().halt(3) }.apply { isDaemon = true }.start(); quitter() }
    Thread { Thread.sleep(240_000); println("RÉSULTAT trop long"); Runtime.getRuntime().halt(2) }.apply { isDaemon = true }.start()
    lancer(if (reduit) arrayOf("--reduit") else emptyArray()); val f = File(d, "videos/Lucarne").listFiles().orEmpty(); println("RÉSULTAT à la sortie : ${f.joinToString { "${it.name} ${it.length()}" }}"); if (reduit && f.none { it.length() > 200_000 }) rates += "fichier"; exitProcess(if (rates.isEmpty()) 0 else 1)
}
