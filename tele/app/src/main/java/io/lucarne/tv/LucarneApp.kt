package io.lucarne.tv

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import io.lucarne.tv.data.Prefs
import io.lucarne.tv.data.Repository
import kotlinx.coroutines.launch

class LucarneApp : Application(), ImageLoaderFactory {

    lateinit var prefs: Prefs
        private set
    lateinit var repo: Repository
        private set
    /** Émissions enregistrées, et enregistrement en cours. */
    val recordings by lazy { io.lucarne.tv.data.Recordings(this).also { r -> scope.launch(kotlinx.coroutines.Dispatchers.IO) { r.refresh() } } }
    val updates by lazy { io.lucarne.tv.data.Updates(this, BuildConfig.VERSION_CODE) }
    /** Échange automatique avec l'iPhone, sur le Wi-Fi (voir PhoneLink). */
    val phone by lazy { io.lucarne.tv.data.PhoneLink(this, prefs) }
    /** « Se connecter avec Google » : l'appareil et le fichier du Drive restent pareils. */
    val google by lazy { io.lucarne.tv.data.SynchroGoogle(this, prefs) }
    /** Tâches de fond de l'appli (synchro après la lecture…), qui survivent à un écran. */
    lateinit var trakt: io.lucarne.tv.data.TraktSuivi
    val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main)

    override fun onCreate() {
        super.onCreate()
        if (BuildConfig.DEBUG) {
            android.os.StrictMode.setThreadPolicy(android.os.StrictMode.ThreadPolicy.Builder().detectDiskReads().detectDiskWrites().detectNetwork().penaltyLog().build())
            android.os.StrictMode.setVmPolicy(android.os.StrictMode.VmPolicy.Builder().detectLeakedClosableObjects().detectActivityLeaks().penaltyLog().build())
        }
        io.lucarne.tv.data.CrashLog.install(this)   // plantages gardés sur l'appareil (5 derniers), sans adresse ni compte
        io.lucarne.tv.data.Boitier.init(this)
        io.lucarne.tv.data.Jumelage.nom = runCatching { android.provider.Settings.Global.getString(contentResolver, "device_name") }.getOrNull()
        prefs = Prefs(this)
        Thread { io.lucarne.tv.ui.HeroCache.init(this) }.start()   // vedette de l'accueil gardée sur le disque : changement de film immédiat
        io.lucarne.tv.data.QualityOrder.apply(this)   // ordre des qualités selon l'écran, avant les regroupements
        scope.launch { prefs.personne.collect { io.lucarne.tv.data.Menu.profil(this@LucarneApp, it) } }
        io.lucarne.tv.data.M3u.dossier = java.io.File(noBackupFilesDir, "m3u")
        repo = Repository(prefs, filesDir)
        getSharedPreferences("trakt", MODE_PRIVATE).let { sp -> trakt = io.lucarne.tv.data.TraktSuivi(sp, io.lucarne.tv.data.Trakt(sp), repo, scope); prefs.suivi = trakt::noter }
        scope.launch { repo.state.collect { if (it is Repository.State.Ready) { kotlinx.coroutines.delay(20_000); runCatching { trakt.actualiser() } } } }
        // calendrier sportif : lu seulement par l'écran Sport ; la clé reste dans le fichier « sport » (SportKey)
        repo.sportsCal = io.lucarne.tv.data.SportsCalendar(filesDir) { io.lucarne.tv.data.SportKey.get(this) ?: BuildConfig.FOOTBALLDATA_KEY.ifBlank { null } }
        repo.teamBadges = io.lucarne.tv.data.TeamBadges(filesDir)
        repo.espn = io.lucarne.tv.data.EspnCalendar(filesDir)
        val sportSp = getSharedPreferences("sport-quota", MODE_PRIVATE)
        repo.sportHub = io.lucarne.tv.data.SportHub(filesDir, repo.sportsCal, repo.espn, { BuildConfig.APISPORTS_KEY },
            { io.lucarne.tv.data.SportKey.espnOn(this) },
            io.lucarne.tv.data.SportBudget({ sportSp.getInt(it, 0) }, { k, v -> sportSp.edit().putInt(k, v).apply() },
                { io.lucarne.tv.data.SportHub.dayKey() }))
        repo.sportHub?.badges = repo.teamBadges
        repo.xmltv = io.lucarne.tv.data.XmltvGuide(filesDir)
        repo.tmdb = io.lucarne.tv.data.TmdbClient(filesDir, { io.lucarne.tv.data.TmdbKey.get(this) }, prefs.lightDevice)
        scope.launch { runCatching { prefs.tidyReminders() } }
        if (google.google.possible) scope.launch { google.guetter() }
        scope.launch(kotlinx.coroutines.Dispatchers.IO) { io.lucarne.tv.data.Compilation.auCalme(this@LucarneApp) }
        // compte Xtream : mots de passe en clair des anciennes versions chiffrés (Secret) ; jamais de valeur dans le journal
        scope.launch { runCatching { prefs.separerComptes() }.onFailure { runCatching { android.util.Log.w("Lucarne", "données par profil : $it") } } }
        scope.launch(kotlinx.coroutines.Dispatchers.IO) { runCatching { prefs.migrateSecrets() }.onSuccess { n -> if (n > 0) runCatching { android.util.Log.i("Lucarne", "compte : $n mot(s) de passe chiffré(s)") } } }
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
            val note = runCatching { io.lucarne.tv.data.PrefsBackup(this@LucarneApp, prefs).atStartup() }
                .onFailure { android.util.Log.w("Lucarne", "sauvegarde des préférences : $it") }.getOrNull()
            if (note != null) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                android.widget.Toast.makeText(this@LucarneApp, note, android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        val limit = if (io.lucarne.tv.data.Boitier.profil.onglets <= 2) android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN else android.content.ComponentCallbacks2.TRIM_MEMORY_MODERATE
        // Au-delà de UI_HIDDEN l'appli est derrière : on rend tout. À l'écran, Coil réduit déjà son cache ; le vider ferait saccader.
        if (level >= limit) coil.Coil.imageLoader(this).memoryCache?.clear()
    }

    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .okHttpClient { io.lucarne.tv.data.Http.shared }   // le mode démo y dessine ses affiches
        .memoryCache { MemoryCache.Builder(this).maxSizeBytes(minOf(io.lucarne.tv.data.Boitier.profil.images.toLong() shl 20, Runtime.getRuntime().maxMemory() * 3 / 10).toInt()).build() }
        .diskCache { DiskCache.Builder().directory(cacheDir.resolve("img")).maxSizeBytes(io.lucarne.tv.data.Boitier.profil.imagesDisque.toLong() shl 20).build() }
        .allowRgb565(prefs.lightDevice)
        .crossfade(if (io.lucarne.tv.data.Boitier.profil.sobre) 0 else 150)
        .components { add(PosterSize) }
        .build()
}

object PosterSize : coil.map.Mapper<String, String> {
    private const val BIG = "/t/p/w600_and_h900_bestv2/"
    override fun map(data: String, options: coil.request.Options): String? = small(data).takeIf { it != data }
    fun small(url: String): String = when {
        "image.tmdb.org" !in url -> url
        BIG in url -> url.replace(BIG, "/t/p/w342/")
        "/t/p/original/" in url -> url.replace("/t/p/original/", "/t/p/w1280/")
        else -> url
    }
}
