package io.lucarne.tv

import android.content.Context
import io.lucarne.tv.data.*
import io.lucarne.tv.lecture.Enregistrements
import io.lucarne.tv.lecture.Joueur
import kotlinx.coroutines.*
import java.io.File

/** Les services de l'appli, les mêmes que sur Android, rangés dans le dossier de l'utilisateur. */
class LucarneApp(racine: File, cache: File, videos: File) : Context() {
    override val filesDir = racine.apply { mkdirs() }
    override val cacheDir = cache.apply { mkdirs() }
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    val prefs: Prefs; val repo: Repository; val trakt: TraktSuivi
    val recordings = Enregistrements(File(videos, "Lucarne"), File(filesDir, "enregistrements.json"))
    val updates by lazy { Updates(this) }
    val phone by lazy { PhoneLink(this, prefs) }
    val google by lazy { SynchroGoogle(this, prefs) }
    val joueur by lazy { Joueur(this) }

    @Volatile var rappels: List<Reminder> = emptyList(); private set

    init {
        Secret.dossier = noBackupFilesDir
        prefs = Prefs(this); QualityOrder.apply(this); M3u.dossier = File(noBackupFilesDir, "m3u")
        scope.launch { prefs.personne.collect { Menu.profil(this@LucarneApp, it) } }
        repo = Repository(prefs, filesDir)
        getSharedPreferences("trakt", MODE_PRIVATE).let { sp -> trakt = TraktSuivi(sp, Trakt(sp), repo, scope); prefs.suivi = trakt::noter }
        scope.launch { repo.state.collect { if (it is Repository.State.Ready) { delay(20_000); runCatching { trakt.actualiser() } } } }
        repo.sportsCal = SportsCalendar(filesDir) { SportKey.get(this) }; repo.teamBadges = TeamBadges(filesDir); repo.espn = EspnCalendar(filesDir)
        val q = getSharedPreferences("sport-quota", MODE_PRIVATE)
        repo.sportHub = SportHub(filesDir, repo.sportsCal, repo.espn, { BuildConfig.APISPORTS_KEY }, { SportKey.espnOn(this) }, SportBudget({ q.getInt(it, 0) }, { k, v -> q.edit().putInt(k, v).apply() }, { SportHub.dayKey() })).also { it.badges = repo.teamBadges }
        if (google.google.possible) scope.launch { google.guetter() }
        repo.xmltv = XmltvGuide(filesDir); repo.tmdb = TmdbClient(filesDir, { TmdbKey.get(this) }, false)
        scope.launch(Dispatchers.IO) { recordings.charger(); runCatching { PrefsBackup(this@LucarneApp, prefs).atStartup() }.getOrNull()?.let { Dire.mot.value = it }; runCatching { prefs.tidyReminders() }; prefs.reminders.collect { rappels = it; ReminderAlarms.rescheduleAll(this@LucarneApp, it) } }
    }
}

/** Une phrase brève en bas de la fenêtre. */
object Dire { val mot = kotlinx.coroutines.flow.MutableStateFlow<String?>(null) }
