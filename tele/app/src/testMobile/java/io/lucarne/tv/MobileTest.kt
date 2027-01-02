package io.lucarne.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import com.android.resources.ScreenOrientation
import io.lucarne.tv.data.*
import io.lucarne.tv.mobile.*
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.*
import io.lucarne.tv.mobile.cast.*
import io.lucarne.tv.ui.*
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import java.io.File

/** L'appli tactile sur le Galaxy Z Fold 8 Ultra : l'écran de couverture (21:9) et le grand écran, presque carré. */
@RunWith(Parameterized::class)
class MobileTest(private val pose: String) {
    companion object { @JvmStatic @Parameterized.Parameters(name = "{0}") fun poses() = listOf("ferme", "ouvert") }
    private val ouvert = pose == "ouvert"
    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = if (ouvert) DeviceConfig.NEXUS_5.copy(screenWidth = 1504, screenHeight = 1670, xdpi = 320, ydpi = 320, density = Density.XHIGH, orientation = ScreenOrientation.PORTRAIT, softButtons = false)
            else DeviceConfig.NEXUS_5.copy(screenWidth = 772, screenHeight = 1800, xdpi = 320, ydpi = 320, density = Density.XHIGH, orientation = ScreenOrientation.PORTRAIT, softButtons = false),
        theme = "android:Theme.Material.NoActionBar", maxPercentDifference = 100.0, snapshotHandler = LastFrame(File("build/ecrans")),
    )
    private val banc = Banc { paparazzi.context }
    private val rien = Actions({}, {}, {}, {}, { _, _ -> }, { _, _, _ -> }, {}, {}, {}, {}, {}, {})
    private fun photo(nom: String, c: @Composable (Repository) -> Unit) {
        val r = banc.repo(); r.injectForPreview(banc.catalog, Account("http://exemple.tld", "u", "p")); UiMode.preview = true; UiMode.focus = null; DataMode.offline = true
        lecteurDeBanc = { LecteurFactice() }
        val v = androidx.compose.ui.platform.ComposeView(paparazzi.context).apply {
            setContent { LucarneTheme { CompositionLocalProvider(androidx.compose.ui.platform.LocalContext provides banc.contexte, LocalImages provides banc::image, androidx.activity.compose.LocalActivityResultRegistryOwner provides banc.registre) { HoteFeuille { Box(Modifier.fillMaxSize().background(LucarneColors.Bg)) { c(r) } } } } }
        }
        paparazzi.gif(v, name = "$pose-$nom", start = 0L, end = 3500L, fps = 2)
    }
    private fun onglet(nom: String, i: Int, vue: Int = 0, q: String = "") = photo(nom) { Onglets(it, banc.catalog, rien, i, vue, q) }

    @Test fun accueil() = onglet("accueil", 0)
    @Test fun direct() = onglet("direct", 1)
    @Test fun guide() = onglet("guide", 1, 1)
    @Test fun sport() = onglet("sport", 1, 2)
    @Test fun films() = onglet("films", 2)
    @Test fun recherche() = onglet("recherche", 4, q = "le")
    @Test fun grille() = photo("grille") { Catalogue(it, banc.catalog, true, rien, CAT_ALL) }
    @Test fun ficheFilm() = photo("ficheFilm") { FicheFilm(it, banc.catalog, 103, rien) {} }
    @Test fun ficheSerie() = photo("ficheSerie") { r -> r.injectSeriesInfo(501, SeriesInfo("Un retour au pays, une promesse oubliée et une nuit qui change tout.", null, "Drame", null, null, mapOf(1 to (1..6).map { Episode(7000 + it, "Les Marées - S01E0$it - La digue", 1, it, "mkv", null, "Elle pensait passer trois jours au calme.", "00:49:00") }, 2 to listOf(Episode(7100, "Retour", 2, 1, "mkv", null, null, null))))); FicheSerie(r, banc.catalog, 501, rien) {} }
    @Test fun reglages() { for (p in listOf("", "Lecture", "Contenus", "Services", "Accueil et menus", "Comptes et profils", "Programmes")) photo("reglages" + p.take(4)) { Reglages(null, it, banc.catalog, {}, {}, {}, rien, p) {} } }
    private fun d(l: String, j: String, t: String, n: Int) = Twitch.Direct(l, l, j, t, n, "https://image.invalid/$l.jpg")
    @Test fun twitch() { TwitchModele.essai = TwitchModele(null).apply { nom = "camille"; suivis = listOf(d("atelier_du_bois", "Artisanat", "On termine la bibliothèque", 1840), d("lune_rousse", "Discussion", "Questions du soir", 620)); tendances = (1..6).map { d("chaine$it", "Jeu $it", "Direct numéro $it", 9000 / it) }; jeux = (1..8).map { Twitch.Jeu("$it", "Jeu $it", "https://image.invalid/j$it.jpg") } }; photo("twitch") { Onglets(it, banc.catalog, rien, 1, 3) } }
    @Test fun twitchActiver() { TwitchModele.essai = TwitchModele(null, TwitchModele.Etape.CLIENT); photo("twitchActiver") { Onglets(it, banc.catalog, rien, 1, 3) } }
    @Test fun qui() = photo("qui") { kotlinx.coroutines.runBlocking { it.prefs.garderPersonne(Personne("", "Camille")); it.prefs.garderPersonne(Personne("ab", "Sacha", 1)); it.prefs.garderPersonne(Personne("cd", "Lou", 3, true)) }; QuiRegardeMobile(it.prefs) {} }
    @Test fun connexion() = photo("connexion") { Connexion(it.prefs, it, false, {}) {} }
    @Test fun manette() = photo("manette") { val m = Manette(banc.contexte).apply { vues += Manette.Vue("Salon", "h", 1) }; EcranManette({}, m) }
    @Test fun barreChoisie() { Menu.poser(emptySet(), listOf(Menu.TWITCH, Menu.DIRECT, Menu.SPORT)); photo("barreChoisie") { Onglets(it, banc.catalog, rien, 0) }; Menu.poser(emptySet()) }
    @Test fun barreRegles() { val b = listOf(Menu.DIRECT, Menu.TWITCH, Menu.FILMS); val v = emptySet<Menu>()
        assertEquals(listOf(Menu.DIRECT, Menu.GUIDE, Menu.SPORT), Menu.vuesDirect(b, v)); assertEquals(listOf(Menu.SERIES), Menu.raccourcis(b, v)); assertEquals(listOf(Menu.DIRECT, Menu.TWITCH, Menu.FILMS, Menu.SPORT), Menu.visibles(b + Menu.SPORT, setOf(Menu.RECHERCHE)))
        assertEquals(listOf(Menu.TWITCH), Menu.visibles(listOf(Menu.DIRECT, Menu.TWITCH), setOf(Menu.DIRECT, Menu.GUIDE, Menu.SPORT))); assertFalse(Menu.DIRECT in Menu.raccourcis(listOf(Menu.DIRECT, Menu.TWITCH), setOf(Menu.DIRECT, Menu.GUIDE, Menu.SPORT))) }
    @Test fun menusMasques() { Menu.poser(setOf(Menu.SPORT, Menu.TWITCH, Menu.SERIES)); photo("menusMasques") { Onglets(it, banc.catalog, rien, 1) }; Menu.poser(emptySet()) }
    @Test fun programmes() { val p = Programmes.Prevu(1, "a", "Un", null, "Film", 1000, 2000, "x"); org.junit.Assert.assertEquals(listOf(p), Programmes.lire(Programmes.ecrire(listOf(p)))); org.junit.Assert.assertNotNull(Programmes.conflit(listOf(p), p.copy(chaine = 2, debut = 2200, fin = 3000))); org.junit.Assert.assertNull(Programmes.conflit(listOf(p), p.copy(chaine = 2, debut = 2400, fin = 3000))); org.junit.Assert.assertNull(Programmes.conflit(listOf(p), p)) }
    @Test fun lecteurDirect() = photo("lecteurDirect") { Lecteur(it, PlayerTarget.Live(9000, CAT_ALL), {}, null) {} }
    @Test fun miniLecteur() = photo("miniLecteur") { r -> Onglets(r, banc.catalog, rien, 2); Lecteur(r, PlayerTarget.Live(9000, CAT_ALL), {}, null, true, if (large()) 12.dp else 82.dp, if (large()) 88.dp else 0.dp, {}) {} }
    @Test fun lecteurSerie() = photo("lecteurSerie") { r -> r.injectSeriesInfo(501, SeriesInfo(null, null, null, null, null, mapOf(1 to (1..9).map { Episode(7000 + it, "Les Marées - S01E0$it - La digue", 1, it, "mkv", null, null, "00:49:00") }))); Lecteur(r, PlayerTarget.Episode(501, 7003), {}, null) {} }
    private val go = 1L shl 30
    @Test fun telechargements() = photo("telechargements") { val t = System.currentTimeMillis()
        EcranTelechargements(listOf(Telecharge("ep:501:7003", "", "Les Marées", "S1 E3 · La digue", "demo://affiche/3", "mkv", t, go / 3, go, EtatTelechargement.ENCOURS), Telecharge("vod:101", "", "Lune Froide", "FHD · MULTI", "demo://affiche/1", "mkv", t, 5 * go, 5 * go, EtatTelechargement.FINI),
            Telecharge("ep:501:7004", "", "Les Marées", "S1 E4 · La digue", "demo://affiche/3", "mkv", t, go, go, EtatTelechargement.FINI, auto = true), Telecharge("vod:104", "", "Minuit à Lisbonne", "", "demo://affiche/4", "mp4", t, 0, 0, EtatTelechargement.ERREUR, "Accès refusé par le serveur")), 14_200_000,
            listOf(Recording("1", "Le grand direct", "Canal Lune", null, t - 86_400_000, 5_400_000, 2 * go)), null, {}, {}, {}) {} }
    @Test fun telecommande() = photo("telecommande") { Tele.montrerPourCapture(EtatTele(true, "Salon", MediaTele(PlayerTarget.Vod(103), null, "Sable et Silence", "FHD · MULTI", "demo://affiche/3", false, "vod:103"), position = 2_520_000, duree = 6_780_000, volume = 0.6f, sons = listOf(PisteTele(1, "Français", "fr", true), PisteTele(2, "Anglais", "en", false)), textes = listOf(PisteTele(3, "Français", "fr", false)))); Telecommande {} }
    @Test fun miniTele() { Tele.montrerPourCapture(EtatTele(true, "Salon", MediaTele(PlayerTarget.Vod(103), null, "Sable et Silence", "", "demo://affiche/3", false, "vod:103"))); onglet("miniTele", 2); Tele.montrerPourCapture(EtatTele()) }
    @Test fun miniEnregistrement() = photo("miniEnregistrement") { Column(Modifier.padding(top = 60.dp)) { MiniEnregistrement("Le grand direct", "Canal Lune", {}) {} } }
    @Test fun widgets() = photo("widgets") { Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        for ((nom, h, l) in listOf(Triple("Reprendre", 180, listOf(Triple("Les Marées", "S1 E3 · La digue · Reste 36:29", 250), Triple("La Traversée du Nord", "Reste 1:11:00", 400))), Triple("En direct", 240, listOf(Triple("Horizons lointains", "Aurore 1 · jusqu'à 00:32", 480), Triple("Le grand direct", "Canal Lune · jusqu'à 23:50", 800), Triple("Midi 7", "En direct", -1)))))
            androidx.compose.ui.viewinterop.AndroidView({ c -> android.view.LayoutInflater.from(c).inflate(R.layout.widget, null).apply { findViewById<android.widget.TextView>(R.id.titre).text = nom
                val v = listOf(listOf(R.id.l1, R.id.t1, R.id.s1, R.id.b1), listOf(R.id.l2, R.id.t2, R.id.s2, R.id.b2), listOf(R.id.l3, R.id.t3, R.id.s3, R.id.b3))
                l.forEachIndexed { i, (a, b, p) -> findViewById<android.view.View>(v[i][0]).visibility = 0; findViewById<android.widget.TextView>(v[i][1]).text = a; findViewById<android.widget.TextView>(v[i][2]).text = b; findViewById<android.widget.ProgressBar>(v[i][3]).apply { progress = p; if (p < 0) visibility = 8 } } } }, Modifier.width(350.dp).height(h.dp)) } }
    @Test fun feuille() = photo("feuille") { r -> val f = LocalFeuille.current; androidx.compose.runtime.LaunchedEffect(Unit) { f.spec = MenuSpec("Aurore 1", "Horizons lointains · 19:00 – 20:30", listOf(MenuAction("Regarder") {}, MenuAction("Depuis le début", "Horizons lointains") {}, MenuAction("Ajouter aux favoris") {})) }; Onglets(r, banc.catalog, rien, 1) }

    /** Le découpage en deux colonnes ne tient qu'à la largeur. */
    @Test fun jours() { org.junit.Assert.assertEquals("Aujourd'hui", jourNom(System.currentTimeMillis() / 1000)); org.junit.Assert.assertEquals("Demain", jourNom(System.currentTimeMillis() / 1000 + 86_400)) }
}

/** Un épisode en cours, à la douzième minute sur quarante-neuf. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private class LecteurFactice : androidx.media3.common.SimpleBasePlayer(android.os.Looper.getMainLooper()) {
    override fun getState(): State = State.Builder()
        .setAvailableCommands(androidx.media3.common.Player.Commands.Builder().addAll(androidx.media3.common.Player.COMMAND_GET_CURRENT_MEDIA_ITEM, androidx.media3.common.Player.COMMAND_GET_TIMELINE, androidx.media3.common.Player.COMMAND_RELEASE).build())
        .setPlaylist(listOf(MediaItemData.Builder("a").setDurationUs(2_940_000_000).setIsSeekable(true).build())).setCurrentMediaItemIndex(0).setContentPositionMs(747_000)
        .setPlayWhenReady(true, androidx.media3.common.Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST).setPlaybackState(androidx.media3.common.Player.STATE_READY).build()
    override fun handleRelease() = com.google.common.util.concurrent.Futures.immediateVoidFuture()
}
