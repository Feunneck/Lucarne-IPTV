package io.lucarne.menu

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.runtime.*
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalTime
import java.time.format.DateTimeFormatter

class MenuApp : Application(), ImageLoaderFactory {
    // Un accueil reste en mémoire derrière chaque film : on lui en laisse peu.
    override fun newImageLoader() = ImageLoader.Builder(this).okHttpClient { Reseau.http }.memoryCache { MemoryCache.Builder(this).maxSizeBytes(24 shl 20).build() }
        .diskCache { DiskCache.Builder().directory(cacheDir.resolve("img")).maxSizeBytes(60L shl 20).build() }.crossfade(150).build()
}

enum class Page { ACCUEIL, APPLIS, REGLAGES, VILLE, TWITCH, VEILLE, MENAGE }

class AccueilActivity : ComponentActivity() {
    companion object { /** Le menu est à l'écran : la garde n'a rien à ouvrir. */ @Volatile var devant = false }
    private lateinit var m: Memoire
    private lateinit var twitch: Twitch
    private lateinit var applis: Applis

    private var heure by mutableStateOf(""); private var minute by mutableIntStateOf(0)
    private var films by mutableStateOf<List<Film>?>(null)
    private var toutes by mutableStateOf<List<Appli>>(emptyList())
    private var choix by mutableStateOf<List<String>>(emptyList())
    private var meteo by mutableStateOf<Meteo?>(null)
    private var suivis by mutableStateOf<Suivis?>(null)
    private var page by mutableStateOf(Page.ACCUEIL)
    private var menuDe by mutableStateOf<Appli?>(null)
    /** Change à chaque réglage, pour relire la mémoire. */
    private var version by mutableIntStateOf(0)
    private var retour by mutableIntStateOf(0)
    private var coupe by mutableStateOf(false)
    private val souvenir = Souvenir()
    private var prises by mutableStateOf<List<Prise>>(emptyList()); private var choisirPrise by mutableStateOf(false)
    private var parution by mutableStateOf<Parution?>(null); private var pose by mutableStateOf<Int?>(null)
    private val chef by lazy { ChefMenage(applicationContext, m) }
    private var filmsLus = 0L
    private var jour by mutableStateOf(""); private var volet by mutableStateOf(false); private var dormir by mutableStateOf(false)
    /** L'appli qu'on est en train de déplacer sur l'accueil. */
    private var enMain by mutableStateOf<String?>(null)
    private var revenues by mutableIntStateOf(0)

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        m = Memoire(this); twitch = Twitch(m); applis = Applis(this)
        meteo = garde(m.meteo)
        suivis = if (!m.montrerTwitch) null else if (twitch.relie) Suivis.Chargement else Suivis.ARelier
        tic()
        setContent { Contenu() }
        A11yTrim.install(this)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                launch { while (true) { tic(); delay(60_000 - System.currentTimeMillis() % 60_000 + 20) } }
                launch { lireApplis() }
                launch { prises = withContext(Dispatchers.IO) { Prises.lire(this@AccueilActivity) } }
                launch { delay(8000); if (System.currentTimeMillis() - m.vu > 20 * 3600_000L) chercherVersion() }
                launch { revenues = m.revenues; delay(12_000); withContext(Dispatchers.IO) { chef.controler() }; revenues = m.revenues }
                launch { if (page == Page.MENAGE && chef.etape is Etape.Guide) chef.voir() }   // de retour des réglages de la télé
                launch { while (true) { lireFilms(); delay(if (films == null) 20_000 else 15 * 60_000L) } }
                launch { while (true) { lireMeteo(); delay(20 * 60_000L) } }
                launch { while (true) { lireDirects(); delay(75_000) } }
            }
        }
    }
    override fun onNewIntent(i: Intent) { super.onNewIntent(i); if (i.hasCategory(Intent.CATEGORY_HOME) || page != Page.ACCUEIL) { if (page == Page.MENAGE) chef.renoncer(); page = Page.ACCUEIL; menuDe = null; choisirPrise = false; volet = false; dormir = false; enMain = null; retour++ } }
    override fun onStop() { super.onStop(); if (page == Page.MENAGE) chef.renoncer() }
    override fun onResume() { super.onResume(); devant = true; A11yTrim.refresh(this) }
    override fun onPause() { super.onPause(); devant = false }
    override fun onTrimMemory(n: Int) { super.onTrimMemory(n); if (n >= TRIM_MEMORY_BACKGROUND) coil.Coil.imageLoader(this).memoryCache?.clear() }

    private fun tic() { val n = LocalTime.now(); heure = n.format(DateTimeFormatter.ofPattern("HH:mm")); minute = n.hour * 60 + n.minute
        jour = java.time.LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE d MMMM", java.util.Locale.FRANCE)).replaceFirstChar { it.uppercase() }
        coupe = getSystemService(android.net.ConnectivityManager::class.java).activeNetwork == null }
    private fun garde(t: String?): Meteo? = t?.substringBefore('\n')?.toLongOrNull()?.let { a -> Previsions.lire(t.substringAfter('\n'), a) }?.takeIf { System.currentTimeMillis() - it.a < 3 * 3600_000L }
    private suspend fun lireApplis() {
        val l = withContext(Dispatchers.IO) { applis.toutes() }
        toutes = l; choix = Applis.accueil(m.applis, l.map { it.paquet })
    }
    private suspend fun lireFilms(force: Boolean = false) {
        if (!force && films != null && System.currentTimeMillis() - filmsLus < 10 * 60_000L) return
        withContext(Dispatchers.IO) { Nouveautes.lire(this@AccueilActivity) }?.let { l -> filmsLus = System.currentTimeMillis(); if (l.map { it.lien to it.image } != films?.map { it.lien to it.image }) films = l }
    }
    private suspend fun lireMeteo(force: Boolean = false) {
        val v = m.ville ?: run { meteo = null; return }
        val vieux = meteo
        if (!force && vieux != null && System.currentTimeMillis() - vieux.a < 18 * 60_000L) return
        withContext(Dispatchers.IO) { Previsions.chercher(v) }?.let { t -> val a = System.currentTimeMillis(); m.meteo = "$a\n$t"; meteo = Previsions.lire(t, a) } ?: run { meteo = garde(m.meteo) }
    }
    private suspend fun lireDirects() {
        if (!m.montrerTwitch) { suivis = null; return }
        if (!twitch.relie) { suivis = Suivis.ARelier; return }
        val l = withContext(Dispatchers.IO) { twitch.directs() }
        suivis = if (l != null) Suivis.Liste(l) else if (!twitch.relie) Suivis.ARelier else suivis.takeIf { it is Suivis.Liste } ?: Suivis.Liste(emptyList())
    }

    private suspend fun chercherVersion() { withContext(Dispatchers.IO) { Installe.menu() }?.let { m.vu = System.currentTimeMillis(); parution = it.takeIf { v -> v.code > BuildConfig.VERSION_CODE } } }
    private fun poser(quoi: (( (Int) -> Unit) -> Unit)) { if (pose != null) return; pose = 0
        lifecycleScope.launch { try { withContext(Dispatchers.IO) { quoi { n -> pose = n } } } catch (e: java.io.IOException) { dire("Téléchargement impossible : ${e.message}") } finally { pose = null } } }
    private fun dire(t: String) = Toast.makeText(this, t, Toast.LENGTH_LONG).show()
    private fun ouvrir(i: Intent): Boolean = runCatching { startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
    private fun lien(u: String) = ouvrir(Intent(Intent.ACTION_VIEW, Uri.parse(u)).setPackage(Applis.LUCARNE))
    private fun gardeActive() = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty().split(":").any { it.startsWith("$packageName/") }
    private fun accueilParDefaut() = packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName == packageName
    private fun reseau(): String { val c = getSystemService(android.net.ConnectivityManager::class.java); val n = c.getNetworkCapabilities(c.activeNetwork) ?: return "Pas de connexion"
        return if (n.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET)) "Câble" else if (n.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI)) "Wi-Fi" else "Connecté" }
    private fun ranger(l: List<String>) { m.applis = l; choix = l }

    @Composable
    private fun Contenu() {
        val premier = remember { FocusRequester() }
        val ciel = remember(version, minute, meteo) { m.ciel ?: Ciel.choisir(minute, meteo?.lever ?: 450, meteo?.coucher ?: 1170, meteo?.code) }
        when (page) {
            Page.ACCUEIL -> {
                BackHandler { if (enMain != null) enMain = null else retour++ }   // on ne quitte pas un accueil : Retour ramène au début
                EcranAccueil(Etat(heure, remember(version) { m.ville?.nom }, meteo, ciel, films, choix.mapNotNull { p -> toutes.firstOrNull { it.paquet == p } }, suivis, coupe, films == null && toutes.any { it.paquet == Applis.LUCARNE } && Nouveautes.etrangere(this),
                    prises.isNotEmpty(), toutes.isNotEmpty() && toutes.none { it.paquet == Applis.LUCARNE }, jour, remember(version) { m.sobre }, remember(version) { m.montrerFilms },
                    if (revenues > 0) (if (revenues == 1) "1 appli coupée est revenue" else "$revenues applis coupées sont revenues") + ". Ouvre Réglages, Ménage." else null, revenues > 0 || parution != null, enMain), Actions(
                    film = { if (!lien(it.lien)) dire("Lucarne n'est pas installée sur cette télé.") },
                    appli = { if (!applis.ouvrir(it.paquet)) dire("${it.nom} ne s'ouvre pas.") }, appliLong = { menuDe = it }, toutes = { page = Page.APPLIS },
                    direct = { if (!Applis.chaineTwitch(this, it.login)) dire("Installe l'appli Twitch pour regarder cette chaîne.") }, relier = { page = Page.TWITCH },
                    chercher = { if (!lien("lucarne://recherche") && !ouvrir(Intent("android.search.action.GLOBAL_SEARCH"))) dire("Aucune recherche disponible.") },
                    regler = { volet = true }, deplacer = { n -> enMain?.let { p -> ranger(Applis.deplacer(choix, p, n)) } }, lacher = { enMain = null },
                    lucarne = { if (!applis.ouvrir(Applis.LUCARNE)) { dire("Téléchargement de Lucarne…"); poser { Installe.poserLucarne(applicationContext, it) } } }, sources = { choisirPrise = true }), premier, retour, souvenir)
            }
            Page.APPLIS -> PageApplis(toutes, choix, { if (!applis.ouvrir(it.paquet)) dire("${it.nom} ne s'ouvre pas.") }, { menuDe = it }) { page = Page.ACCUEIL }
            Page.REGLAGES -> Reglages()
            Page.VILLE -> PageVille({ v -> m.ville = v; m.meteo = null; meteo = null; version++; page = Page.REGLAGES; lifecycleScope.launch { lireMeteo(true) } }) { page = Page.REGLAGES }
            Page.TWITCH -> PageTwitch(m, twitch) { page = Page.ACCUEIL; lifecycleScope.launch { lireDirects() } }
            Page.MENAGE -> {}
            Page.VEILLE -> { BackHandler { page = Page.ACCUEIL }; androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.touche({ page = Page.ACCUEIL })) { AndroidView({ VueVeille(it) }) } }
        }
        if (page == Page.MENAGE) { val e = chef.etape
            PageMenage(e, chef::cochee, remember(e) { m.coupees }, remember(e) { gardeActive() }, remember(e) { Settings.Secure.getString(contentResolver, "screensaver_components").orEmpty().startsWith("$packageName/") }, GestesMenage({ chef.renoncer(); page = Page.ACCUEIL; revenues = m.revenues }, { chef.voir(true) },
                { if (!ouvrir(Intent(Settings.ACTION_DEVICE_INFO_SETTINGS))) ouvrir(Intent(Settings.ACTION_SETTINGS)) }, { if (!ouvrir(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))) { dire("Fais d'abord l'étape 1."); ouvrir(Intent(Settings.ACTION_SETTINGS)) } },
                chef::couper, chef::cocher, chef::remettre, chef::animations, chef::filtre, chef::accueil, chef::veille, chef::caches, chef::redemarrer, chef::cocherTout, chef::retenir), toutes.associate { it.paquet to it.nom }, remember(e) { chef.aRedemarrer }) }
        if (choisirPrise) Choix("Sources", prises.map { p -> Ligne(p.nom, p.detail) { choisirPrise = false; if (!ouvrir(p.intent)) dire("${p.nom} ne s'ouvre pas.") } }) { choisirPrise = false }
        if (volet) { fun va(f: () -> Unit): () -> Unit = { volet = false; f() }
            Volet(listOfNotNull(
                parution?.let { n -> Ligne("Mettre à jour le menu", pose?.let { "$it %" } ?: "Version ${n.nom}") { poser { Installe.poserMenu(applicationContext, n, it) } } },
                Ligne("Ménage", if (revenues > 0) "À refaire" else "Pubs, mesures, inutiles", ok = va { page = Page.MENAGE; chef.voir(true) }),
                if (Minuterie.possible) Ligne("Éteindre dans…", if (Minuterie.fin != 0L) "${Minuterie.reste()} min" else "", ok = va { if (Minuterie.prete) dormir = true else dire(if (gardeActive()) "Le menu démarre encore, réessaie dans un instant." else "Active d'abord « Bouton Accueil » dans Ménage : c'est lui qui peut éteindre la télé.") }) else null,
                Ligne("Écran de veille", ok = va { page = Page.VEILLE }),
                Ligne("Réseau", reseau(), ok = va { if (!ouvrir(Intent(Settings.ACTION_WIFI_SETTINGS))) ouvrir(Intent(Settings.ACTION_SETTINGS)) }),
                Ligne("Réglages de la télé", ok = va { ouvrir(Intent(Settings.ACTION_SETTINGS)) }),
                Ligne("Réglages du menu", ok = va { page = Page.REGLAGES }))) { volet = false } }
        if (dormir) Choix("Éteindre la télé", listOfNotNull(if (Minuterie.fin != 0L) Ligne("Annuler la minuterie", "${Minuterie.reste()} min") { Minuterie.arreter(); dormir = false } else null) +
            listOf(15, 30, 60, 90, 120).map { n -> Ligne(if (n < 60) "Dans $n minutes" else "Dans ${n / 60} h${if (n % 60 > 0) " ${n % 60}" else ""}") { Minuterie.regler(n); dormir = false; dire("La télé s'éteindra dans $n minutes.") } }) { dormir = false }
        menuDe?.let { p ->
            val dedans = p.paquet in choix
            fun fait(f: () -> Unit): () -> Unit = { f(); menuDe = null }
            Choix(p.nom, listOfNotNull(
                Ligne("Ouvrir", ok = fait { applis.ouvrir(p.paquet) }),
                if (dedans && choix.size > 1) Ligne("Déplacer", ok = fait { page = Page.ACCUEIL; souvenir.cle = p.paquet; enMain = p.paquet }) else null,
                if (dedans) Ligne("Retirer de l'accueil", ok = fait { ranger(choix - p.paquet) }) else Ligne("Mettre à l'accueil", ok = fait { ranger(choix + p.paquet) }),
                Ligne("Infos et désinstallation", ok = fait { ouvrir(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${p.paquet}"))) }),
            )) { menuDe = null }
        }
    }

    @Composable
    private fun Reglages() {
        val v = version
        val noms = listOf("Selon l'heure et la météo", "Toujours la nuit", "Toujours l'aube", "Toujours le jour", "Toujours le soir", "Toujours la pluie", "Toujours la neige")
        val accueil = remember(v, page) { gardeActive() || accueilParDefaut() }
        PageReglages("Réglages du menu", remember(v, accueil, parution) { listOfNotNull(
            Ligne("Ville", m.ville?.nom ?: "À choisir, pour la météo") { page = Page.VILLE },
            Ligne("Lumière de la lucarne", noms[m.ciel?.let { it.ordinal + 1 } ?: 0]) { val s = (m.ciel?.ordinal ?: -1) + 1; m.ciel = Ciel.entries.getOrNull(s); version++ },
            Ligne("Décor", if (m.sobre) "Sobre, sans image" else "La lucarne") { m.sobre = !m.sobre; version++ },
            Ligne("Rangée Nouveautés films", if (m.montrerFilms) "Affichée" else "Masquée") { m.montrerFilms = !m.montrerFilms; version++ },
            Ligne("Rangée Twitch", if (m.montrerTwitch) "Affichée" else "Masquée") { m.montrerTwitch = !m.montrerTwitch; version++; lifecycleScope.launch { lireDirects() } },
            if (twitch.relie) Ligne("Oublier le compte Twitch", m.twitchNom.orEmpty()) { twitch.oublier(); version++; lifecycleScope.launch { lireDirects() } } else Ligne("Relier Twitch", "Tes chaînes suivies en direct") { page = Page.TWITCH },
            Ligne("Bouton Accueil de la télécommande", if (accueil) "Ouvre ce menu" else "À activer : Accessibilité, Menu Lucarne") {
                if (!ouvrir(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))) dire("Ouvre Paramètres, Système, Accessibilité.") },
            Ligne("Accueil de Google", "L'ouvrir une fois") { GardeAccueil.laissezPasser = android.os.SystemClock.elapsedRealtime() + 60_000
                if (!listOf("com.google.android.apps.tv.launcherx", "com.google.android.tvlauncher").any { p -> ouvrir(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setPackage(p)) }) dire("Introuvable sur cette télé.") },
            Ligne("Écran de veille", "Choisir « La lucarne »") { if (!ouvrir(Intent(Settings.ACTION_DREAM_SETTINGS))) dire("Ouvre Paramètres, Système, Écran de veille.") },
            Ligne("Version", listOfNotNull(BuildConfig.VERSION_NAME, m.fenetre?.substringAfterLast("tv.")?.let { "accueil vu : $it" }).joinToString(" · ")) { lifecycleScope.launch { chercherVersion(); dire(parution?.let { "Version ${it.nom} disponible." } ?: "Le menu est à jour.") } },
        ) }, "La météo vient d'Open-Meteo, qui reçoit la position de ta ville et rien d'autre. Le menu demande une fois par jour à GitHub s'il existe une nouvelle version.") { page = Page.ACCUEIL }
    }
}
