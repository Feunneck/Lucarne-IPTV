package io.lucarne.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import com.android.resources.ScreenOrientation
import io.lucarne.tv.data.*
import io.lucarne.tv.ui.*
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.*
import java.io.File

/** Les écrans de la 3.0 : connexion au choix, profils, menus masqués, Twitch. Chaînes et directs inventés. */
class NouveautesTest {
    @get:Rule val paparazzi = Paparazzi(deviceConfig = DeviceConfig.NEXUS_5.copy(screenWidth = 1920, screenHeight = 1080, xdpi = 320, ydpi = 320, density = Density.XHIGH, orientation = ScreenOrientation.LANDSCAPE, softButtons = false),
        theme = "android:Theme.Material.NoActionBar", maxPercentDifference = 100.0, snapshotHandler = LastFrame(File("build/ecrans")))
    private val banc = Banc { paparazzi.context }
    private fun shot(nom: String, c: @androidx.compose.runtime.Composable () -> Unit) { UiMode.preview = true; DataMode.offline = true; Ambient.color = null
        paparazzi.gif(androidx.compose.ui.platform.ComposeView(paparazzi.context).apply { setContent { LucarneTheme { CompositionLocalProvider(androidx.compose.ui.platform.LocalContext provides banc.contexte, LocalImages provides banc::image, androidx.activity.compose.LocalActivityResultRegistryOwner provides banc.registre) { ActionMenuHost { Box(Modifier.fillMaxSize().background(LucarneColors.Bg)) { c() } } } } } }, name = nom, start = 0L, end = 1200L, fps = 4) }
    private fun home(nom: String, tab: Int, r: Repository = banc.repo()) = shot(nom) { HomeScreen(r, {}, {}, { _, _ -> }, {}, { _, _ -> }, { _, _, _ -> }, {}, {}, {}, initialTab = tab) }
    @After fun fin() { Menu.poser(emptySet()); TwitchModele.essai = null }
    private fun d(l: String, j: String, t: String, n: Int) = Twitch.Direct(l, l, j, t, n, "https://image.invalid/$l.jpg")

    @Test fun connexion() { val r = banc.repo(); shot("connexion") { LoginScreen(r.prefs, r) {} } }
    @Test fun qui() { val r = banc.repo(); runBlocking { r.prefs.garderPersonne(Personne("", "Camille")); r.prefs.garderPersonne(Personne("ab", "Sacha", 1)); r.prefs.garderPersonne(Personne("cd", "Lou", 3, true)) }; shot("qui") { QuiRegarde(r.prefs) {} } }
    @Test fun enfant() { Menu.poser(setOf(Menu.SPORT, Menu.TWITCH)); val r = banc.repo(); runBlocking { r.prefs.garderPersonne(Personne("cd", "Lou", 3, true)); r.prefs.choisirSansRanger("cd") }; home("enfant", 7, r) }
    @Test fun profils() { UiMode.preview = true; class B(val prefs: Prefs); val r = B(Prefs(paparazzi.context, androidx.datastore.preferences.core.PreferenceDataStoreFactory.create(produceFile = { File.createTempFile("profils", ".preferences_pb").also { it.delete() } }), java.nio.file.Files.createTempDirectory("profils").toFile())); runBlocking { r.prefs.saveAccount(Account("http://h.invalid", "a", "b")); r.prefs.toggleFavLive(7); r.prefs.garderPersonne(Personne("cd", "Lou", 3, true)); r.prefs.choisirPersonne("cd"); Assert.assertTrue(r.prefs.favLive.first().isEmpty()) }
        runBlocking { r.prefs.toggleFavLive(5); r.prefs.choisirPersonne(""); Assert.assertTrue(r.prefs.favLive.first().isNotEmpty()); Assert.assertFalse(5 in r.prefs.favLive.first()); r.prefs.choisirPersonne("cd"); Assert.assertEquals(setOf(5), r.prefs.favLive.first()); r.prefs.retirerPersonne("cd"); Assert.assertEquals("", r.prefs.personne.first().id); Assert.assertEquals(1, r.prefs.personnes.first().size) } }
    @Test fun menusMasques() { Menu.poser(setOf(Menu.SPORT, Menu.TWITCH, Menu.GUIDE)); home("menusMasques", 7) }
    @Test fun twitch() { TwitchModele.essai = TwitchModele(null).apply { nom = "camille"; suivis = listOf(d("atelier_du_bois", "Artisanat", "On termine la bibliothèque", 1840), d("lune_rousse", "Discussion", "Questions du soir", 620), d("petit_robot", "Programmation", "Un bras articulé, partie 3", 212)); tendances = (1..6).map { d("chaine$it", "Jeu $it", "Direct numéro $it", 9000 / it) }; jeux = (1..8).map { Twitch.Jeu("$it", "Jeu $it", "https://image.invalid/j$it.jpg") } }; home("twitch", TAB_TWITCH) }
    @Test fun twitchActiver() { TwitchModele.essai = TwitchModele(null, TwitchModele.Etape.CLIENT); home("twitchActiver", TAB_TWITCH) }
    @Test fun twitchCode() { TwitchModele.essai = TwitchModele(null, TwitchModele.Etape.CODE).apply { code = Twitch.Code("d", "ABCDEFGH", "https://www.twitch.tv/activate?public=true&device-code=ABCDEFGH", 5, 1800) }; home("twitchCode", TAB_TWITCH) }
}
