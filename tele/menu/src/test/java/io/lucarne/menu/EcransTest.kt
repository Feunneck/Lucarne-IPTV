package io.lucarne.menu

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import coil.ImageLoader
import coil.decode.DataSource
import coil.request.SuccessResult
import com.android.resources.Density
import com.android.resources.ScreenOrientation
import org.junit.Rule
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import org.junit.Test
import java.io.File

/** Films, applis et chaînes inventés. Rendus dans build/ecrans. */
class EcransTest {
    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.NEXUS_5.copy(screenWidth = 1920, screenHeight = 1080, xdpi = 320, ydpi = 320, density = Density.XHIGH, orientation = ScreenOrientation.LANDSCAPE, softButtons = false),
        theme = "android:Theme.Material.NoActionBar", maxPercentDifference = 100.0, snapshotHandler = LastFrame(File("build/ecrans")))
    /** Garde la dernière image d'une suite : le focus d'une liste n'aboutit qu'au rendu suivant. java.awt n'est visible que par réflexion. */
    private class LastFrame(private val dir: File) : app.cash.paparazzi.SnapshotHandler {
        override fun newFrameHandler(snapshot: app.cash.paparazzi.Snapshot, frameCount: Int, fps: Int): app.cash.paparazzi.SnapshotHandler.FrameHandler {
            var last: Any? = null
            val itf = app.cash.paparazzi.SnapshotHandler.FrameHandler::class.java
            return java.lang.reflect.Proxy.newProxyInstance(itf.classLoader, arrayOf(itf)) { _, m, args ->
                when (m.name) {
                    "handle" -> { last = args[0]; null }
                    "close" -> {
                        val t = snapshot.testName
                        val f = File(dir, "${t.packageName}_${t.className}_${t.methodName}" + (snapshot.name?.let { "_$it" } ?: "") + ".png")
                        f.parentFile.mkdirs()
                        last?.let { img -> Class.forName("javax.imageio.ImageIO").getMethod("write", Class.forName("java.awt.image.RenderedImage"),
                            String::class.java, File::class.java).invoke(null, img, "png", f) }
                        null
                    }
                    "hashCode" -> 0
                    "equals" -> false
                    "toString" -> "LastFrame"
                    else -> null
                }
            } as app.cash.paparazzi.SnapshotHandler.FrameHandler
        }
        override fun close() {}
    }


    private val tons = listOf(0xFF1D3A5C to 0xFF7FB0D6, 0xFF4A1518 to 0xFFE0603C, 0xFF17233F to 0xFFF2C14E, 0xFF0D3B46 to 0xFF58B7B0, 0xFF6B3F1A to 0xFFEFB766, 0xFF2A1F4A to 0xFFC08BE0, 0xFF7A2745 to 0xFFF5A6B8)
    private fun image(u: String): Bitmap { val n = u.substringAfterLast('/').toInt(); val w = if ("direct" in u) 440 else 342; val h = if ("direct" in u) 248 else 513
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { b -> val c = Canvas(b); val (d, l) = tons[n % tons.size]; val p = Paint(Paint.ANTI_ALIAS_FLAG)
            p.shader = LinearGradient(0f, 0f, w * .3f, h.toFloat(), l.toInt(), d.toInt(), Shader.TileMode.CLAMP); c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p); p.shader = null; p.color = 0x55FFFFFF; c.drawCircle(w * (.3f + n % 4 * .13f), h * .33f, w * .19f, p) } }
    private val films = listOf("Lune Froide", "Forêt Rouge", "Le Signal", "Haute Mer", "Sable et Silence", "Orbite Neuf", "Mariage en Kit", "Le Dernier Phare", "Trois Jours en Mai", "Protocole Zéro", "Une Valise de Trop").mapIndexed { i, t -> Film(t, "Ajouté le 28 déc.", if (i == 5) null else "https://x/film/$i", "lucarne://vod/$i") }
    private fun appli(n: String, fond: Long, encre: Int, large: Boolean = true): Appli { val b = Bitmap.createBitmap(if (large) 356 else 144, if (large) 200 else 144, Bitmap.Config.ARGB_8888); val c = Canvas(b); c.drawColor(fond.toInt()); val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = encre; textSize = 48f; textAlign = Paint.Align.CENTER }
        if (large) c.drawText(n, 178f, 116f, p) else c.drawCircle(72f, 72f, 40f, p); return Appli("p.$n", n, b, large, fond.toInt()) }
    private val applis by lazy { listOf(appli("Lucarne", 0xFF2C5A4A, 0xFFF8D987.toInt()), appli("Zénith", 0xFF101010, -1), appli("Vidéo", 0xFFF4F1EA, 0xFFC4251C.toInt()), appli("Radio des Toits", 0xFF1A2824, 0xFF8FC2AB.toInt(), false), appli("Cinélune", 0xFF5B36A8, -1)) }
    private val directs = listOf(Direct("a", "Mirabelle", "Jeu de plateforme", "", 12400, "https://x/direct/0"), Direct("b", "LeGrenier", "Cuisine et bavardage", "", 3149, "https://x/direct/1"), Direct("c", "Pixelune", "Course", "", 8700, "https://x/direct/3"), Direct("d", "Tonton Vis", "Bricolage", "", 940, null), Direct("e", "Nox", "Stratégie", "", 21000, "https://x/direct/5"), Direct("f", "Azur", "Aventure", "", 5000, "https://x/direct/6"))
    private fun montrer(nom: String, e: Etat, touches: List<Int> = emptyList()) {
        val ctx = paparazzi.context
        coil.Coil.setImageLoader(ImageLoader.Builder(ctx).dispatcher(kotlinx.coroutines.Dispatchers.Unconfined).components { add(coil.intercept.Interceptor { c -> SuccessResult(android.graphics.drawable.BitmapDrawable(ctx.resources, image(c.request.data.toString())), c.request, DataSource.MEMORY) }) }.build())
        val v = androidx.compose.ui.platform.ComposeView(ctx).apply { setContent {
            val f = androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() }
            val fm = androidx.compose.ui.platform.LocalFocusManager.current
            EcranAccueil(e, Actions(), f)
            androidx.compose.runtime.LaunchedEffect(Unit) { androidx.compose.runtime.withFrameNanos { }; f.requestFocus(); for (t in touches) { repeat(6) { androidx.compose.runtime.withFrameNanos { } }; fm.moveFocus(when (t) { 0 -> androidx.compose.ui.focus.FocusDirection.Right; 1 -> androidx.compose.ui.focus.FocusDirection.Down; else -> androidx.compose.ui.focus.FocusDirection.Up }) } }
        } }
        paparazzi.gif(v, nom, 0, 3000, 30)
    }
    private val nuit = Meteo(17, 0, false, 420, 1260, 0)
    private fun etat(h: String = "21:30", m: Meteo? = nuit, c: Ciel = Ciel.NUIT, f: List<Film>? = films, l: List<Appli> = applis, t: Suivis? = Suivis.Liste(directs), prises: Boolean = false, sans: Boolean = false, sobre: Boolean = false, mf: Boolean = true, mot: String? = null, main: String? = null, ville: String = "Rivebelle") =
        Etat(h, ville, m, c, f, l, t, prises = prises, sansLucarne = sans, jour = "Samedi 2 janvier", sobre = sobre, montrerFilms = mf, mot = mot, alerte = mot != null, enMain = main)
    @Test fun accueil() = montrer("nuit", etat(), listOf(0, 0, 0, 0))
    @Test fun aube() = montrer("aube", etat("07:10", Meteo(11, 2, true, 420, 1260, 0), Ciel.AUBE), listOf(0, 0))
    @Test fun pluie() = montrer("pluie", etat("22:15", Meteo(12, 61, false, 420, 1260, 0), Ciel.PLUIE), listOf(0, 0, 0))
    @Test fun surFilm() = montrer("film", etat("07:10", Meteo(11, 2, true, 420, 1260, 0), Ciel.AUBE), listOf(1) + List(3) { 0 })
    @Test fun finDeRangee() = montrer("fin", etat("07:10", Meteo(11, 2, true, 420, 1260, 0), Ciel.AUBE), listOf(1) + List(10) { 0 })
    @Test fun surDirect() = montrer("direct", etat("22:15", Meteo(12, 61, false, 420, 1260, 0), Ciel.PLUIE), listOf(1, 1, 0))
    @Test fun enHaut() = montrer("haut", etat("14:05", Meteo(19, 3, true, 420, 1260, 0), Ciel.JOUR, prises = true, mot = "6 applis coupées sont revenues, sans doute après une mise à jour de la télé.", ville = "Saint-Jean-de-la-Montagne-aux-Bois"), listOf(0, 0, 0, 0, 2))
    @Test fun deplacement() = montrer("main", etat(main = "p.Lucarne", c = Ciel.SOIR, h = "19:45"))
    @Test fun sobre() = montrer("sobre", etat(sobre = true, l = applis + (1..4).map { appli("Appli $it", 0xFF24443A + it * 30L, -1) }), listOf(0))
    @Test fun sansFilms() = montrer("sansfilms", etat(mf = false), listOf(1, 0))
    @Test fun premierJour() = montrer("vide", Etat("14:05", null, null, Ciel.JOUR, null, applis.take(2), Suivis.ARelier, sansLucarne = true), listOf(1))
    @Test fun volet() = page("volet") { VoletContenu(listOf(Ligne("Ménage", "À refaire") {}, Ligne("Éteindre dans…", "42 min") {}, Ligne("Écran de veille") {}, Ligne("Réseau", "Wi-Fi") {}, Ligne("Réglages de la télé") {}, Ligne("Réglages du menu") {})) }
    private fun page(nom: String, c: @androidx.compose.runtime.Composable () -> Unit) = paparazzi.gif(androidx.compose.ui.platform.ComposeView(paparazzi.context).apply { setContent {
        androidx.compose.runtime.CompositionLocalProvider(androidx.activity.compose.LocalOnBackPressedDispatcherOwner provides object : androidx.activity.OnBackPressedDispatcherOwner {
            override val onBackPressedDispatcher = androidx.activity.OnBackPressedDispatcher(); override val lifecycle get() = androidx.lifecycle.LifecycleRegistry.createUnsafe(this) }) { c() } } }, nom, 0, 900, 30)
    @Test fun reglages() = page("r") { PageReglages("Réglages du menu", listOf(Ligne("Ville", "Rivebelle") {}, Ligne("Lumière de la lucarne", "Selon l'heure et la météo") {}, Ligne("Rangée Twitch", "Affichée") {}, Ligne("Relier Twitch", "Tes chaînes suivies en direct") {}, Ligne("Bouton Accueil de la télécommande", "À activer : Accessibilité, Menu Lucarne") {}, Ligne("Écran de veille", "Choisir « La lucarne »") {}, Ligne("Réglages de la télé") {}, Ligne("Version", "1.0") {}), "La météo vient d'Open-Meteo, qui reçoit la position de ta ville et rien d'autre.") {} }
    private val inutiles = Menage.catalogue(File("src/main/assets/menage.json").readText()).filter { it.paquet in setOf("com.google.android.feedback", "com.tcl.bi", "tv.samba.ssm", "com.tcl.messagebox", "com.tcl.waterfall.overseas", "com.tcl.esticker", "com.android.printspooler", "com.google.android.videos", "com.google.android.katniss", "com.tcl.channelplus") }
    private val bilan = Bilan(inutiles, setOf("com.tcl.bi"), setOf("com.tcl.messagebox"), mapOf("p.Cinélune" to 188, "tv.samba.ssm" to 43, "com.tcl.messagebox" to 61, "com.google.android.feedback" to 18, "com.google.android.katniss" to 142), 612, 1965, 2380, true, null, setOf("p.Cinélune", "p.Radio"), setOf("p.Radio"))
    @Test fun menage() = page("m1") { PageMenage(Etape.Pret(bilan), { it.cocher }, setOf("com.tcl.bi", "tv.samba.ssm"), false, true, GestesMenage()) }
    @Test fun menageBas() = page("m6") { val l = Bilan(inutiles.filter { it.genre == Genre.CHOIX }, emptySet(), emptySet(), bilan.memoire, 612, 1965, 2380, true, null, bilan.miennes, bilan.retenues); PageMenage(Etape.Pret(l), { it.cocher }, emptySet(), true, true, GestesMenage(), mapOf("p.Cinélune" to "Cinélune", "p.Radio" to "Radio des Toits")) }
    @Test fun menageFini() = page("m2") { PageMenage(Etape.Pret(Bilan(inutiles, inutiles.filter { it.cocher }.map { it.paquet }.toSet(), emptySet(), emptyMap(), 871, 1965, 2380, false, Menage.FILTRE), "7 applis coupées. Mémoire libre : 612 Mo avant, 871 Mo maintenant."), { it.cocher }, setOf("com.tcl.bi"), true, true, GestesMenage()) }
    @Test fun menageGuide() = page("m3") { PageMenage(Etape.Guide(Adb.Refus.FERME), { true }, emptySet(), false, false, GestesMenage()) }
    @Test fun menageAttend() = page("m4") { PageMenage(Etape.Guide(Adb.Refus.ATTEND), { true }, emptySet(), false, false, GestesMenage()) }
    @Test fun menageTravail() = page("m5") { PageMenage(Etape.Travail("Je coupe", "Commentaires envoyés à Google", 6, 24), { true }, emptySet(), false, false, GestesMenage()) }
    @Test fun grille() = page("g") { PageApplis(applis + (1..9).map { appli("Appli $it", 0xFF24443A + it * 9L, -1, it % 3 != 0) }, listOf("p.Lucarne", "p.Vidéo"), {}, {}) {} }
    @Test fun veille() { paparazzi.context.getSharedPreferences("menu", 0); paparazzi.snapshot(VueVeille(paparazzi.context), "v") }
    /** Le direct choisi se termine : le choix doit revenir quelque part. Puis on revient d'une autre page : même carte. */
    @Test fun directTermine() {
        val v = androidx.compose.ui.platform.ComposeView(paparazzi.context).apply { setContent {
            val s = androidx.compose.runtime.remember { Souvenir() }; val fm = androidx.compose.ui.platform.LocalFocusManager.current
            var l by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<Suivis>(Suivis.Liste(directs.take(1))) }; var ici by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(true) }
            if (ici) EcranAccueil(Etat("20:40", "Rivebelle", Meteo(-1, 73, false, 420, 1260, 0), Ciel.NEIGE, films.map { Film(it.titre, it.detail, null, it.lien) }, applis, l), Actions(), souvenir = s)
            androidx.compose.runtime.LaunchedEffect(Unit) {
                kotlinx.coroutines.delay(500); check(s.cle == "p.Lucarne") { "départ : ${s.cle}" }; repeat(2) { fm.moveFocus(androidx.compose.ui.focus.FocusDirection.Down); kotlinx.coroutines.delay(100) }
                check(s.cle == "a") { "pas sur le direct : ${s.cle}" }
                l = Suivis.Liste(emptyList()); kotlinx.coroutines.delay(500); check(s.cle == "p.Lucarne") { "choix perdu : ${s.cle}" }
                fm.moveFocus(androidx.compose.ui.focus.FocusDirection.Right); kotlinx.coroutines.delay(100)
                ici = false; kotlinx.coroutines.delay(200); ici = true; kotlinx.coroutines.delay(500); check(s.cle == "p.Zénith") { "retour perdu : ${s.cle}" }; fini = true
            } } }
        paparazzi.gif(v, "neige", 0, 4000, 30); org.junit.Assert.assertTrue("le parcours n'est pas allé au bout", fini)
    }
    private var fini = false
    /** Les applis arrivent après l'écran : le choix ne doit pas rester sur la loupe. */
    @Test fun ouverture() {
        val s = Souvenir(); val v = androidx.compose.ui.platform.ComposeView(paparazzi.context).apply { setContent {
            var l by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(emptyList<Appli>()) }
            EcranAccueil(etat(l = l), Actions(), souvenir = s); androidx.compose.runtime.LaunchedEffect(Unit) { kotlinx.coroutines.delay(600); l = applis } } }
        paparazzi.gif(v, "o", 0, 2000, 30); org.junit.Assert.assertEquals("p.Lucarne", s.cle)
    }
}
