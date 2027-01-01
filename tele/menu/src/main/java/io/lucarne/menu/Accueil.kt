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

enum class Page { ACCUEIL, APPLIS, REGLAGES, VILLE, TWITCH, VEILLE }

class AccueilActivity : ComponentActivity() {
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
    private var filmsLus = 0L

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
                launch { while (true) { lireFilms(); delay(if (films == null) 20_000 else 15 * 60_000L) } }
                launch { while (true) { lireMeteo(); delay(20 * 60_000L) } }
                launch { while (true) { lireDirects(); delay(75_000) } }
            }
        }
    }
    override fun onNewIntent(i: Intent) { super.onNewIntent(i); if (i.hasCategory(Intent.CATEGORY_HOME) || page != Page.ACCUEIL) { page = Page.ACCUEIL; menuDe = null; retour++ } }
    override fun onResume() { super.onResume(); A11yTrim.refresh(this) }
    override fun onTrimMemory(n: Int) { super.onTrimMemory(n); if (n >= TRIM_MEMORY_BACKGROUND) coil.Coil.imageLoader(this).memoryCache?.clear() }

    private fun tic() { val n = LocalTime.now(); heure = n.format(DateTimeFormatter.ofPattern("HH:mm")); minute = n.hour * 60 + n.minute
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

    private fun dire(t: String) = Toast.makeText(this, t, Toast.LENGTH_LONG).show()
    private fun ouvrir(i: Intent): Boolean = runCatching { startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
    private fun lien(u: String) = ouvrir(Intent(Intent.ACTION_VIEW, Uri.parse(u)).setPackage(Applis.LUCARNE))
    private fun gardeActive() = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty().split(":").any { it.startsWith("$packageName/") }
    private fun accueilParDefaut() = packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName == packageName
    private fun ranger(l: List<String>) { m.applis = l; choix = l }

    @Composable
    private fun Contenu() {
        val premier = remember { FocusRequester() }
        val ciel = remember(version, minute, meteo) { m.ciel ?: Ciel.choisir(minute, meteo?.lever ?: 450, meteo?.coucher ?: 1170, meteo?.code) }
        when (page) {
            Page.ACCUEIL -> {
                BackHandler { retour++ }   // on ne quitte pas un accueil : Retour ramène au début
                EcranAccueil(Etat(heure, remember(version) { m.ville?.nom }, meteo, ciel, films, choix.mapNotNull { p -> toutes.firstOrNull { it.paquet == p } }, suivis, coupe, films == null && toutes.any { it.paquet == Applis.LUCARNE } && Nouveautes.etrangere(this)), Actions(
                    film = { if (!lien(it.lien)) dire("Lucarne n'est pas installée sur cette télé.") },
                    appli = { if (!applis.ouvrir(it.paquet)) dire("${it.nom} ne s'ouvre pas.") }, appliLong = { menuDe = it }, toutes = { page = Page.APPLIS },
                    direct = { if (!Applis.chaineTwitch(this, it.login)) dire("Installe l'appli Twitch pour regarder cette chaîne.") }, relier = { page = Page.TWITCH },
                    chercher = { if (!lien("lucarne://recherche") && !ouvrir(Intent("android.search.action.GLOBAL_SEARCH"))) dire("Aucune recherche disponible.") },
                    regler = { page = Page.REGLAGES }, veiller = { page = Page.VEILLE },
                    lucarne = { if (!applis.ouvrir(Applis.LUCARNE)) dire("Installe d'abord l'appli Lucarne.") }), premier, retour, souvenir)
            }
            Page.APPLIS -> PageApplis(toutes, choix, { if (!applis.ouvrir(it.paquet)) dire("${it.nom} ne s'ouvre pas.") }, { menuDe = it }) { page = Page.ACCUEIL }
            Page.REGLAGES -> Reglages()
            Page.VILLE -> PageVille({ v -> m.ville = v; m.meteo = null; meteo = null; version++; page = Page.REGLAGES; lifecycleScope.launch { lireMeteo(true) } }) { page = Page.REGLAGES }
            Page.TWITCH -> PageTwitch(m, twitch) { page = Page.ACCUEIL; lifecycleScope.launch { lireDirects() } }
            Page.VEILLE -> { BackHandler { page = Page.ACCUEIL }; androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.touche({ page = Page.ACCUEIL })) { AndroidView({ VueVeille(it) }) } }
        }
        menuDe?.let { p ->
            val dedans = p.paquet in choix; val i = choix.indexOf(p.paquet)
            fun fait(f: () -> Unit): () -> Unit = { f(); menuDe = null }
            Choix(p.nom, listOfNotNull(
                Ligne("Ouvrir", ok = fait { applis.ouvrir(p.paquet) }),
                if (dedans && i > 0) Ligne("Déplacer à gauche") { ranger(Applis.deplacer(choix, p.paquet, -1)) } else null,
                if (dedans && i < choix.lastIndex) Ligne("Déplacer à droite") { ranger(Applis.deplacer(choix, p.paquet, 1)) } else null,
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
        PageReglages("Réglages du menu", remember(v, accueil) { listOf(
            Ligne("Ville", m.ville?.nom ?: "À choisir, pour la météo") { page = Page.VILLE },
            Ligne("Lumière de la lucarne", noms[m.ciel?.let { it.ordinal + 1 } ?: 0]) { val s = (m.ciel?.ordinal ?: -1) + 1; m.ciel = Ciel.entries.getOrNull(s); version++ },
            Ligne("Rangée Twitch", if (m.montrerTwitch) "Affichée" else "Masquée") { m.montrerTwitch = !m.montrerTwitch; version++; lifecycleScope.launch { lireDirects() } },
            if (twitch.relie) Ligne("Oublier le compte Twitch", m.twitchNom.orEmpty()) { twitch.oublier(); version++; lifecycleScope.launch { lireDirects() } } else Ligne("Relier Twitch", "Tes chaînes suivies en direct") { page = Page.TWITCH },
            Ligne("Bouton Accueil de la télécommande", if (accueil) "Ouvre ce menu" else "À activer : Accessibilité, Menu Lucarne") {
                if (!ouvrir(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))) dire("Ouvre Paramètres, Système, Accessibilité.") },
            Ligne("Accueil de Google", "L'ouvrir une fois") { GardeAccueil.laissezPasser = android.os.SystemClock.elapsedRealtime() + 60_000
                if (!listOf("com.google.android.apps.tv.launcherx", "com.google.android.tvlauncher").any { p -> ouvrir(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setPackage(p)) }) dire("Introuvable sur cette télé.") },
            Ligne("Écran de veille", "Choisir « La lucarne »") { if (!ouvrir(Intent(Settings.ACTION_DREAM_SETTINGS))) dire("Ouvre Paramètres, Système, Écran de veille.") },
            Ligne("Réglages de la télé") { ouvrir(Intent(Settings.ACTION_SETTINGS)) },
            Ligne("Version", listOfNotNull(BuildConfig.VERSION_NAME, m.fenetre?.substringAfterLast("tv.")?.let { "accueil vu : $it" }).joinToString(" · ")) {},
        ) }, "La météo vient d'Open-Meteo, qui reçoit la position de ta ville et rien d'autre.") { page = Page.ACCUEIL }
    }
}
