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
    private val banc = Banc { paparazzi.context }
    private val catalog get() = banc.catalog
    private fun repo() = banc.repo()
    private fun image(url: String) = banc.image(url)
    private val registre get() = banc.registre
    private val contexte get() = banc.contexte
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
    @Test fun googleCode() = shot("googleCode", null) { GoogleDialog(null, null, {}, apercu = io.lucarne.tv.data.Google.Code("", "ABCD-EFGH", "https://www.google.com/device", 5, 60)) {} }
    @Test fun googleNote() = shot("googleNote", null) { GoogleDialog(null, null, {}, apercuNote = "K7QM2XHD9FTA") {} }
    @Test fun googleTaper() = shot("googleTaper", null) { GoogleDialog(null, null, {}, apercuTaper = true) {} }
    @Test fun relier() = shot("relier", null) { PhonePairDialog(PhoneLink(paparazzi.context, repo().prefs)) {} }
    @Test fun attente() = shot("attente", null) { LoadingView(Repository.State.Loading("Chargement des films", 0.62f, "18 Mo reçus")) }
    @Test fun marque() = shot("marque", null) { androidx.compose.foundation.layout.Row { CatMood.entries.forEach { LucarneMark(size = 300.dp, mood = it) } } }
}
