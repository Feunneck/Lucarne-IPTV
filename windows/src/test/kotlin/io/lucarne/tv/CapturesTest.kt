package io.lucarne.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.platform.Configuration
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Density
import io.lucarne.tv.bureau.*
import io.lucarne.tv.data.*
import io.lucarne.tv.ui.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.junit.*
import java.io.File

/** Chaque écran se dessine sans erreur, en mode démo ; avec CAPTURES=dossier, les images sont gardées pour être regardées. */
class CapturesTest {
    companion object { private lateinit var app: LucarneApp
        @BeforeClass @JvmStatic fun debut() = runBlocking { val d = dossierEssai(); app = LucarneApp(d, File(d, "cache"), File(d, "videos")); Lectures.app = app; app.prefs.enterDemo(); withContext(Dispatchers.Main) { app.repo.load() }; withTimeout(20_000) { app.repo.state.first { it is Repository.State.Ready } }; Unit } }
    private val cat get() = app.repo.catalog!!; private val a = Actions({}, {}, {}, {}, { _, _ -> }, { _, _, _ -> }, {}, {}, {}, {}, {}, {})
    private fun image(u: String) = Regex("/(affiche|fond)/(\\d+)").find(u)?.let { Image.makeFromEncoded(DemoDessin.png(it.groupValues[2].toInt(), it.groupValues[1] == "fond")).toComposeImageBitmap() }
    private fun photo(nom: String, l: Int = 1320, h: Int = 800, contenu: @Composable () -> Unit) = runBlocking(Dispatchers.Main) {
        val s = ImageComposeScene(l, h, Density(1f)) { CompositionLocalProvider(LocalContext provides app, LocalConfiguration provides Configuration(l, h), LocalImages provides ::image) { Box(Modifier.fillMaxSize().background(Nuit)) { HoteFeuille(contenu) } } }
        var t = 0L; repeat(60) { s.render(t); t += 50_000_000; delay(20) }; val im = s.render(t); System.getProperty("captures")?.let { File(it).mkdirs(); File(it, "$nom.png").writeBytes(im.encodeToData(EncodedImageFormat.PNG)!!.bytes) }; s.close() }
    @Test fun accueil() = photo("01-accueil") { Onglets(app.repo, cat, a) }
    @Test fun direct() = photo("02-direct") { Onglets(app.repo, cat, a, 1) }
    @Test fun guide() = photo("03-guide") { Onglets(app.repo, cat, a, 1, 1) }
    @Test fun sport() = photo("04-sport") { Onglets(app.repo, cat, a, 1, 2) }
    @Test fun films() = photo("05-films") { Onglets(app.repo, cat, a, 2) }
    @Test fun recherche() = photo("06-recherche") { Onglets(app.repo, cat, a, 4, recherche = "la") }
    @Test fun film() = photo("07-film") { FicheFilm(app.repo, cat, cat.vodGroups[0].primary.id, a) {} }
    @Test fun serie() = photo("08-serie") { FicheSerie(app.repo, cat, cat.seriesGroups[0].primary.id, a) {} }
    @Test fun reglages() = photo("09-reglages") { Reglages(app, app.repo, cat, {}, {}, {}, a) {} }
    @Test fun lecture() = photo("10-lecture") { Reglages(app, app.repo, cat, {}, {}, {}, a, "Lecture") {} }
    @Test fun connexion() = photo("11-connexion") { Connexion(app.prefs, app.repo, false, {}) {} }
    @Test fun petite() = photo("12-petite-fenetre", 820, 560) { Onglets(app.repo, cat, a) }
    @Test fun telechargements() = photo("13-telechargements") { EcranTelechargements(emptyList(), 0, emptyList(), null, {}, {}, {}) {} }
    @Test fun lecteur() { val j = app.joueur; j.pourCapture(cat.liveGroups[0]); photo("14-lecteur") { Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF39586B), Color(0xFF9DB7A5))))) { LecteurVue(app, remember { EtatLecteur() }, false, {}) {} } }
        photo("15-lecteur-liste") { val e = remember { EtatLecteur() }; LaunchedEffect(Unit) { delay(200); e.liste = true }; Box(Modifier.fillMaxSize().background(Color(0xFF39586B))) { LecteurVue(app, e, false, {}) {} } }
        photo("16-lecteur-options") { val e = remember { EtatLecteur() }; LaunchedEffect(Unit) { delay(200); e.menu = 1 }; Box(Modifier.fillMaxSize().background(Color(0xFF39586B))) { LecteurVue(app, e, false, {}) {} } }
        photo("18-flottante", 504, 286) { Box(Modifier.fillMaxSize().background(Color(0xFF39586B))) { LecteurVue(app, remember { EtatLecteur() }, false, {}) {} } }
        photo("17-mini", 384, 62) { MiniVue(j, Modifier.fillMaxSize()) } }
}
