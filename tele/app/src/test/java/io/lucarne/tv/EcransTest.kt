package io.lucarne.tv

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import com.android.resources.ScreenOrientation
import io.lucarne.tv.data.*
import io.lucarne.tv.ui.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Rule
import org.junit.Test
import java.io.File

/** Les écrans avec un catalogue inventé : titres, chaînes et affiches n'existent pas. Rendus dans build/ecrans. */
class EcransTest {
    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.NEXUS_5.copy(screenWidth = 1920, screenHeight = 1080, xdpi = 320, ydpi = 320,
            density = Density.XHIGH, orientation = ScreenOrientation.LANDSCAPE, softButtons = false),
        theme = "android:Theme.Material.NoActionBar", maxPercentDifference = 100.0,
        snapshotHandler = LastFrame(File("build/ecrans")),
    )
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

    private val films = listOf("La Traversée du Nord", "Lune Froide", "Le Dernier Phare", "Sable et Silence", "Minuit à Lisbonne", "Orbite Neuf", "Les Voisins d'en Haut", "Trois Jours en Mai",
        "Le Signal", "Haute Mer", "Une Valise de Trop", "L'Atelier des Ombres", "Forêt Rouge", "Protocole Zéro", "Mariage en Kit", "Les Heures Claires")
    private val series = listOf("Brigade des Neiges", "Les Marées", "Station Delta", "Rue des Lilas", "Le Dossier Vannier", "Terres Hautes", "Nébuleuse", "Colocs")
    private val chaines = listOf("Aurore 1", "Boréale", "Canal Lune", "Midi 7", "Vivre TV", "Stade Nova", "Vélodrome", "Ciné Comète", "Pellicule", "Planète Bleue", "Archives", "Petit Renard", "Info Continu")
    private val tons = listOf(0xFF1E3A5F to 0xFF7FA6C9, 0xFF4A2C2A to 0xFFD08C60, 0xFF22403A to 0xFF8FC2AB, 0xFF3B2F52 to 0xFFB79CD6, 0xFF5A3A1A to 0xFFE8B861, 0xFF1F3B4D to 0xFF74B3B0, 0xFF532B3A to 0xFFD98B9C)
    private val titres get() = films + series
    private val images = HashMap<String, Bitmap?>()
    /** Affiche inventée : un dégradé, une forme simple et le titre. */
    private fun image(url: String): Bitmap? = images.getOrPut(url) {
        val n = url.substringAfterLast('/').toIntOrNull() ?: return@getOrPut null
        val wide = "/fond/" in url; val w = if (wide) 960 else 342; val h = if (wide) 540 else 513
        Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { b ->
            val c = Canvas(b); val (d, l) = tons[n % tons.size]; val p = Paint(Paint.ANTI_ALIAS_FLAG)
            p.shader = LinearGradient(0f, 0f, w * 0.3f, h.toFloat(), l.toInt(), d.toInt(), Shader.TileMode.CLAMP); c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p); p.shader = null
            p.color = 0x33FFFFFF; c.drawCircle(w * (0.3f + n % 4 * 0.15f), h * 0.32f, w * 0.2f, p)
            p.color = 0x55000000; val m = android.graphics.Path().apply { moveTo(0f, h * 0.72f); lineTo(w * 0.3f, h * 0.5f); lineTo(w * 0.55f, h * 0.68f); lineTo(w * 0.8f, h * 0.45f); lineTo(w.toFloat(), h * 0.62f); lineTo(w.toFloat(), h.toFloat()); lineTo(0f, h.toFloat()); close() }; c.drawPath(m, p)
            if (!wide) { p.color = 0xFFF3EFE6.toInt(); p.textSize = 34f; p.isFakeBoldText = true; val mots = titres[n % titres.size].split(" "); var y = h - 24f - (mots.size.coerceAtMost(4) - 1) * 38f; for (x in mots.take(4)) { c.drawText(x, 20f, y, p); y += 38f } }
        }
    }
    private fun json(vararg p: Pair<String, Any?>) = org.json.JSONObject(p.toMap()).toString()
    private val now = System.currentTimeMillis() / 1000
    private val catalog by lazy {
        fun flux(t: String) = t.byteInputStream()
        val cats = listOf("1" to "|FR| GENERALISTES", "2" to "|FR| SPORT", "3" to "|FR| CINEMA", "4" to "|FR| DECOUVERTE")
        val vc = listOf("10" to "FILMS RECEMMENT AJOUTES", "11" to "AVENTURE", "12" to "SCIENCE-FICTION", "13" to "COMEDIE")
        val live = chaines.flatMapIndexed { i, n -> listOf("FHD", "HD").mapIndexed { q, x -> json("num" to i, "name" to "|FR| $n $x", "stream_type" to "live", "stream_id" to 9000 + i * 10 + q, "stream_icon" to "", "epg_channel_id" to "c$i", "added" to "$now", "category_id" to (if (i in 5..6) "2" else if (i in 7..8) "3" else if (i in 9..10) "4" else "1"), "tv_archive" to 1, "tv_archive_duration" to "7") } }
        val vod = films.mapIndexed { i, n -> json("num" to i, "name" to "$n (${2023 + i % 4})", "stream_type" to "movie", "stream_id" to 100 + i, "stream_icon" to "demo://affiche/$i", "rating" to "${6.4 + i % 5 * 0.5}", "tmdb" to "${1000 + i}", "added" to "${now - i * 86400}", "category_id" to (if (i < 8) "10" else "${11 + i % 3}"), "container_extension" to "mp4") }
        val ser = series.mapIndexed { i, n -> json("num" to i, "name" to n, "series_id" to 500 + i, "cover" to "demo://affiche/${films.size + i}", "plot" to "Un retour au pays, une promesse oubliée et une nuit qui change tout.", "genre" to "Drame", "releaseDate" to "202${3 + i % 4}-03-01", "last_modified" to "${now - i * 86400}", "rating" to "${7 + i % 3 * 0.6}", "backdrop_path" to org.json.JSONArray(listOf("demo://fond/${films.size + i}")), "tmdb" to "${2000 + i}", "category_id" to "20") }
        fun cat(l: List<Pair<String, String>>) = l.joinToString(",", "[", "]") { json("category_id" to it.first, "category_name" to it.second, "parent_id" to 0) }
        Repository.Catalog(
            liveCategories = CatalogParser.categories(flux(cat(cats))), live = CatalogParser.live(flux(live.joinToString(",", "[", "]"))),
            vodCategories = CatalogParser.categories(flux(cat(vc))), vod = CatalogParser.vod(flux(vod.joinToString(",", "[", "]"))),
            seriesCategories = CatalogParser.categories(flux(cat(listOf("20" to "SERIES RECEMMENT AJOUTEES")))), series = CatalogParser.series(flux(ser.joinToString(",", "[", "]"))),
            userInfo = UserInfo("Active", now + 200 * 86400, "1", "0"),
        )
    }
    private fun repo(): Repository {
        UiMode.preview = true; DataMode.offline = true
        val prefs = Prefs(paparazzi.context, PreferenceDataStoreFactory.create(produceFile = { File.createTempFile("ecrans", ".preferences_pb").also { it.delete() } }))
        runBlocking {
            listOf(0, 2, 5).forEach { prefs.toggleFavLive(catalog.liveGroups[it].primary.id) }
            catalog.vodGroups.take(6).forEach { prefs.toggleFavVod(it.primary.id) }; catalog.seriesGroups.take(4).forEach { prefs.toggleFavSeries(it.primary.id) }
            val t = System.currentTimeMillis()
            prefs.importValues(prefs.exportValues() + ("continue" to org.json.JSONObject()
                .put("vod:100", org.json.JSONObject().put("p", 2_520_000).put("d", 6_780_000).put("t", t).put("n", films[0]).put("i", "demo://affiche/0").put("s", "").put("x", false))
                .put("vod:104", org.json.JSONObject().put("p", 4_100_000).put("d", 5_900_000).put("t", t - 9e7.toLong()).put("n", films[4]).put("i", "demo://affiche/4").put("s", "").put("x", false))
                .put("ep:501:7001", org.json.JSONObject().put("p", 0).put("d", 0).put("t", t - 5e7.toLong()).put("n", series[1]).put("i", "demo://affiche/17").put("s", "S1 E4 · La digue").put("x", true)).toString()))
        }
        return Repository(prefs).also { r ->
            r.injectForPreview(catalog, Account("http://127.0.0.1:9", "u", "p"))
            val em = listOf("Le grand direct", "Horizons lointains", "La dernière étape", "Nuit polaire", "Au fil de l'eau", "Le journal", "Les bâtisseurs", "Plein sud")
            catalog.liveGroups.forEachIndexed { i, g ->
                var s = now - 5400 - i % 3 * 900; val l = (0..7).map { k -> val d = listOf(2700L, 5400L, 3600L)[(i + k) % 3]; EpgEntry(em[(i * 3 + k) % em.size], "Un voyage au plus près de ceux qui y vivent.", s, s + d, s + d < now).also { s += d } }
                g.variants.forEach { v -> r.injectEpg(v.id, l) }
            }
        }
    }
    private val registre = object : androidx.activity.result.ActivityResultRegistryOwner { override val activityResultRegistry = object : androidx.activity.result.ActivityResultRegistry() { override fun <I, O> onLaunch(c: Int, k: androidx.activity.result.contract.ActivityResultContract<I, O>, i: I, o: androidx.core.app.ActivityOptionsCompat?) {} } }
    /** Le contexte de Paparazzi n'a pas de dossier de fichiers : l'accueil complet en a besoin. */
    private val contexte by lazy { object : android.content.ContextWrapper(paparazzi.context) { val d = java.nio.file.Files.createTempDirectory("ecrans").toFile(); override fun getFilesDir() = d; override fun getApplicationContext() = this } }
    private fun shot(nom: String, focus: String?, content: @androidx.compose.runtime.Composable () -> Unit) {
        UiMode.preview = true; UiMode.focus = focus; DataMode.offline = true; Ambient.color = null; UiMode.scrollY = 0
        val v = androidx.compose.ui.platform.ComposeView(paparazzi.context).apply {
            setContent { LucarneTheme { CompositionLocalProvider(androidx.compose.ui.platform.LocalContext provides contexte, LocalImages provides ::image, androidx.activity.compose.LocalActivityResultRegistryOwner provides registre) { Box(Modifier.fillMaxSize().background(LucarneColors.Bg)) { content() } } } }
        }
        paparazzi.gif(v, name = nom, start = 0L, end = 1500L, fps = 4)
    }
    @After fun reset() { UiMode.focus = null }
    private fun home(nom: String, tab: Int, focus: String?, query: String = "") { val r = repo(); shot(nom, focus) { HomeScreen(r, {}, {}, { _, _ -> }, {}, { _, _ -> }, { _, _, _ -> }, {}, {}, {}, initialTab = tab, previewQuery = query) } }

    @Test fun accueil() {
        val r = repo(); val cont = runBlocking { r.prefs.continueWatching.first() }; val fav = runBlocking { r.prefs.favLive.first() }
        val rails = io.lucarne.tv.v2.AccueilData.rails(catalog, cont, fav, emptyList(), emptyList(), catalog.vodGroups.takeLast(8).map { "vod" to it.primary.id }, HomeRows.DEFAULT)
        val avec = io.lucarne.tv.v2.AccueilData.rails(catalog, cont, fav, order = "C,R")
        val air = avec.map { r -> if (r.id != "channels") r else r.copy(items = r.items.mapIndexed { k, x -> x.copy(caption = listOf("Horizons lointains", "Le journal", "Nuit polaire")[k % 3], progress = 0.2f + k * 0.25f) }) }
        shot("accueilSuite", null) { CompositionLocalProvider(LocalRailInset provides SafeH) { io.lucarne.tv.v2.AccueilAffiche(air.dropWhile { it.id != "channels" }, io.lucarne.tv.v2.AccueilActions(), Modifier) } }
        shot("accueil", null) { CompositionLocalProvider(LocalRailInset provides SafeH) { io.lucarne.tv.v2.AccueilAffiche(rails, io.lucarne.tv.v2.AccueilActions(), Modifier) } }
        shot("accueilReprendre", null) { CompositionLocalProvider(LocalRailInset provides SafeH) { io.lucarne.tv.v2.AccueilAffiche(rails.drop(1), io.lucarne.tv.v2.AccueilActions(), Modifier) } }
    }
    /** La démo ne touche ni aux favoris ni aux reprises de l'utilisateur. */
    @Test fun demoSansTrace() = runBlocking {
        val p = repo().prefs; val fav = p.favVod.first(); org.junit.Assert.assertTrue(fav.isNotEmpty())
        p.enterDemo(); org.junit.Assert.assertTrue(p.inDemo()); org.junit.Assert.assertTrue(p.favVod.first().isEmpty()); org.junit.Assert.assertTrue(p.accounts.first().isEmpty())
        p.toggleFavVod(103); p.clearActiveAccount(); org.junit.Assert.assertEquals(fav, p.favVod.first()); org.junit.Assert.assertNull(p.account.first())
    }
    @Test fun enregistrements() {
        val r = repo(); val cont = runBlocking { r.prefs.continueWatching.first() }
        val recs = listOf("Le grand direct" to "Aurore 1", "Horizons lointains" to "Planète Bleue", "Le journal" to "Info Continu").mapIndexed { i, (t, c) -> io.lucarne.tv.data.Recording("$i", t, c, null, System.currentTimeMillis() - i * 86_400_000L, 5_400_000, 2_400_000_000, if (i == 0) 1_800_000 else 0) }
        shot("enregistrements", null) { CompositionLocalProvider(LocalRailInset provides SafeH) { io.lucarne.tv.v2.AccueilAffiche(io.lucarne.tv.v2.AccueilData.rails(catalog, cont, emptySet(), order = HomeRows.DEFAULT, recordings = recs).drop(1), io.lucarne.tv.v2.AccueilActions(), Modifier) } }
    }
    @Test fun profilsSepares() = runBlocking {
        UiMode.preview = true
        val p = Prefs(paparazzi.context, PreferenceDataStoreFactory.create(produceFile = { File.createTempFile("profils", ".preferences_pb").also { it.delete() } }), java.nio.file.Files.createTempDirectory("profils").toFile())
        val a = Account("http://un.invalid", "anne", "x", "Un"); val b = Account("http://deux.invalid", "bob", "y", "Deux")
        p.saveAccount(a); p.toggleFavLive(1); p.toggleHiddenCat("live", "5")
        p.saveAccount(b)
        org.junit.Assert.assertTrue(p.favLive.first().isEmpty()); org.junit.Assert.assertTrue(p.hiddenCats.first().isEmpty())
        p.toggleFavLive(2); p.enterDemo(); org.junit.Assert.assertTrue(p.favLive.first().isEmpty())
        p.switchAccount(b); org.junit.Assert.assertEquals(setOf(2), p.favLive.first())
        p.switchAccount(a); org.junit.Assert.assertEquals(setOf(1), p.favLive.first()); org.junit.Assert.assertEquals(setOf("live:5"), p.hiddenCats.first())
        p.clearActiveAccount(); p.saveAccount(b); org.junit.Assert.assertEquals(setOf(2), p.favLive.first())
        p.removeAccount(b); org.junit.Assert.assertEquals(setOf(1), p.favLive.first()); org.junit.Assert.assertEquals("anne", p.account.first()?.user)
        // renouvelé à une autre adresse : tout suit
        p.saveAccount(a.copy(host = "http://trois.invalid")); org.junit.Assert.assertEquals(setOf(1), p.favLive.first())
        // une copie d'un autre fournisseur va dans son profil, pas dans celui en service
        val t = p.exporter(); p.saveAccount(b); p.toggleFavLive(9); p.importer(t); org.junit.Assert.assertEquals(setOf(9), p.favLive.first())
        p.switchAccount(a); org.junit.Assert.assertEquals(setOf(1), p.favLive.first())
        // venant de la 2.2, déconnecté : chacun garde une copie
        p.importValues(mapOf("fav_live" to setOf("4"))); org.junit.Assert.assertEquals(setOf(4), p.favLive.first())
    }
    @Test fun guide() = home("guide", TAB_LIVE, "guide:0:now")
    /** Mise à jour depuis la 2.2 faite déconnecté : les deux profils gardent leurs favoris. */
    @Test fun miseAJourDeconnecte() = runBlocking {
        val d = java.nio.file.Files.createTempDirectory("profils").toFile()
        val ds = PreferenceDataStoreFactory.create(produceFile = { File.createTempFile("maj", ".preferences_pb").also { it.delete() } }); val p = Prefs(paparazzi.context, ds, d)
        val a = Account("http://un.invalid", "anne", "x"); val b = Account("http://deux.invalid", "bob", "y")
        p.saveAccount(a); p.saveAccount(b); p.clearActiveAccount()
        ds.updateData { it.toMutablePreferences().apply { remove(androidx.datastore.preferences.core.stringPreferencesKey(ParCompte.MARQUE)) } }; d.listFiles()!!.forEach { it.delete() }
        p.toggleFavLive(3); p.toggleHiddenCat("live", "5")
        p.saveAccount(b); org.junit.Assert.assertEquals(setOf(3), p.favLive.first()); org.junit.Assert.assertTrue(p.hiddenCats.first().isEmpty())
        p.switchAccount(a); org.junit.Assert.assertEquals(setOf(3), p.favLive.first()); org.junit.Assert.assertEquals(setOf("live:5"), p.hiddenCats.first())
    }
    /** La colonne du Guide avec un fournisseur sans « FR TV » : toutes ses catégories, dans son ordre. */
    @Test fun guideDemain() = home("guideDemain", TAB_LIVE, "moment")
    @Test fun guideCategories() = home("guideCategories", TAB_LIVE, "cat:3")
    @Test fun films() = home("films", TAB_VOD, null)
    private fun vue(nom: String, tab: Int, focus: String?, regler: suspend (Prefs) -> Unit) { val r = repo(); runBlocking { regler(r.prefs) }; shot(nom, focus) { HomeScreen(r, {}, {}, { _, _ -> }, {}, { _, _ -> }, { _, _, _ -> }, {}, {}, {}, initialTab = tab) } }
    /** Sans chaîne favorite, ni rangée ni titre vide ; aucune rangée vide en général. */
    @Test fun accueilSansFavorite() {
        val sans = io.lucarne.tv.v2.AccueilData.rails(catalog, emptyList(), emptySet(), order = HomeRows.DEFAULT)
        org.junit.Assert.assertTrue(sans.none { it.id == "channels" }); org.junit.Assert.assertTrue(sans.all { it.items.isNotEmpty() }); org.junit.Assert.assertEquals("une", sans.first().id)
        org.junit.Assert.assertTrue(io.lucarne.tv.v2.AccueilData.rails(catalog, emptyList(), setOf(catalog.live.first().id)).any { it.id == "channels" })
    }
    @Test fun accueilEntier() = home("accueilEntier", 0, null)
    @Test fun filmsGrille() = vue("filmsGrille", TAB_VOD, "grid:2") { it.setCatalogView(1) }
    @Test fun directUne() = vue("directUne", TAB_LIVE, null) { it.setLiveView(0) }
    @Test fun directListe() = vue("directListe", TAB_LIVE, null) { it.setLiveView(1) }
    @Test fun ficheFilm() { val r = repo(); shot("ficheFilm", null) { VodDetailScreen(r, 103, {}) } }
    @Test fun ficheSerie() { val r = repo(); shot("ficheSerie", null) { SeriesDetailScreen(r, 501, { _, _ -> }) } }
    @Test fun series() = home("series", TAB_SERIES, null)
    @Test fun favoris() = home("favoris", 6, "row:0:0")
    @Test fun recherche() = home("recherche", TAB_SEARCH, "res:vod:0", "le")
    @Test fun reglages() = home("reglages", 7, null)
    @Test fun sport() = home("sport", TAB_SPORT, null)
    @Test fun connexion() { val r = repo(); shot("connexion", null) { LoginScreen(r.prefs, r, addMode = false, onCancel = {}) {} } }
    @Test fun relier() = shot("relier", null) { PhonePairDialog(PhoneLink(paparazzi.context, repo().prefs)) {} }
    @Test fun attente() = shot("attente", null) { LoadingView(Repository.State.Loading("Chargement des films", 0.62f, "18 Mo reçus")) }
    @Test fun marque() = shot("marque", null) { androidx.compose.foundation.layout.Row { CatMood.entries.forEach { LucarneMark(size = 300.dp, mood = it) } } }
}
