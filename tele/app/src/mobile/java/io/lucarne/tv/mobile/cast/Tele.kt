package io.lucarne.tv.mobile.cast

import android.content.Context
import android.net.Uri
import androidx.mediarouter.media.MediaRouteSelector
import androidx.mediarouter.media.MediaRouter
import com.google.android.gms.cast.*
import com.google.android.gms.cast.framework.*
import com.google.android.gms.cast.framework.media.CastMediaOptions
import com.google.android.gms.cast.framework.media.RemoteMediaClient
import com.google.android.gms.common.images.WebImage
import io.lucarne.tv.data.*
import io.lucarne.tv.mobile.*
import io.lucarne.tv.ui.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import java.io.File

/** Lu par la bibliothèque de Google au démarrage : le lecteur par défaut du Chromecast, sans sa notification (Lucarne a la sienne). */
class OptionsTele : OptionsProvider {
    override fun getCastOptions(c: Context): CastOptions = CastOptions.Builder().setReceiverApplicationId(CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID).setStopReceiverApplicationWhenEndingSession(true)
        .setCastMediaOptions(CastMediaOptions.Builder().setNotificationOptions(null).setMediaSessionEnabled(false).build()).build()
    override fun getAdditionalSessionProviders(c: Context): List<SessionProvider>? = null
}

/** Ce qu'on envoie à la télé : la cible du lecteur, son titre, et de quoi garder la position. */
class MediaTele(val cible: PlayerTarget, val enregistrement: String?, val titre: String, val sous: String, val image: String?, val direct: Boolean, val cle: String?, val sid: Int = -1, val episode: Episode? = null, val suivant: Episode? = null, val source: Int = -1, val debutReplay: Long = 0)
class PisteTele(val id: Long, val nom: String, val langue: String, val active: Boolean)
data class EtatTele(
    val connecte: Boolean = false, val appareil: String = "", val media: MediaTele? = null, val charge: Boolean = false, val pause: Boolean = false, val fini: Boolean = false, val erreur: String? = null,
    val position: Long = 0, val duree: Long = 0, val volume: Float = 0.5f, val sons: List<PisteTele> = emptyList(), val textes: List<PisteTele> = emptyList(), val compte: Int = 0,
    /** Pendant un chargement qui dure : ce qui traîne, et à quelle vitesse. */ val debit: String? = null,
)

/** Lecture sur un Chromecast : le téléphone devient la télécommande et, par le [Relais], le serveur de la vidéo. Tout se fait sur le fil de l'écran, sauf la préparation. */
object Tele {
    private val _etat = MutableStateFlow(EtatTele()); val etat: StateFlow<EtatTele> = _etat
    /** Appareils trouvés sur le Wi-Fi : identifiant et nom. */
    private val _appareils = MutableStateFlow(emptyList<Pair<String, String>>()); val appareils: StateFlow<List<Pair<String, String>>> = _appareils
    /** La télécommande doit s'ouvrir. */
    val ouvrir = MutableStateFlow(false)
    val enCours: Boolean get() = _etat.value.let { it.connecte && it.media != null && !it.fini && it.erreur == null }
    private var ctx: Context? = null; private var cast: CastContext? = null; private var routeur: MediaRouter? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val proprio = StreamWatch.Owner("Chromecast").also { it.stopper = { scope.launch { if (_etat.value.media != null) arreter() } } }
    private var relais: Relais? = null; private var repo: Repository? = null
    private var plan: List<Envoi> = emptyList(); private var rang = 0; private var depart = 0L; private var aLu = false; private var numero = 0
    private var envoi: Job? = null; private var garde: Job? = null; private var horloge: Job? = null; private var suite: Job? = null; private var saut = 0L; private var note = 0L; private var langueReglee = false

    private fun changer(f: (EtatTele) -> EtatTele) { val a = _etat.value; val b = f(a); _etat.value = b; ctx?.let { c -> if ((a.media == null) != (b.media == null) || a.connecte != b.connecte || (a.erreur == null) != (b.erreur == null) || a.fini != b.fini) Fond.retyper(c) else if (a.pause != b.pause || a.media !== b.media || b.position / 5000 != a.position / 5000) Fond.ajuster(c) } }

    internal fun montrerPourCapture(e: EtatTele) { _etat.value = e }
    /** Sans les services Google, la fonction reste simplement absente. */
    fun preparer(c: Context, r: Repository) {
        repo = r; if (ctx != null) return; ctx = c.applicationContext
        if (runCatching { com.google.android.gms.common.GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(c) }.getOrDefault(1) != 0) return
        runCatching { CastContext.getSharedInstance(c.applicationContext, java.util.concurrent.Executors.newSingleThreadExecutor()).addOnSuccessListener { brancher(it) } }
    }
    val possible get() = cast != null
    private fun brancher(x: CastContext) {
        cast = x; val c = ctx ?: return
        x.sessionManager.addSessionManagerListener(ecoute, CastSession::class.java)
        routeur = MediaRouter.getInstance(c); x.sessionManager.currentCastSession?.takeIf { it.isConnected }?.let(::ouverte); chercher(true)
    }
    private val selecteur by lazy { MediaRouteSelector.Builder().addControlCategory(CastMediaControlIntent.categoryForCast(CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID)).build() }
    private val routes = object : MediaRouter.Callback() {
        override fun onRouteAdded(r: MediaRouter, x: MediaRouter.RouteInfo) = relire(); override fun onRouteRemoved(r: MediaRouter, x: MediaRouter.RouteInfo) = relire(); override fun onRouteChanged(r: MediaRouter, x: MediaRouter.RouteInfo) = relire()
    }
    private fun relire() { _appareils.value = routeur?.routes.orEmpty().filter { !it.isDefault && it.isEnabled && it.matchesSelector(selecteur) }.map { it.id to it.name }.sortedBy { it.second } }
    /** Recherche active seulement quand l'appli est à l'écran : elle coûte de la batterie. */
    fun chercher(oui: Boolean) { val r = routeur ?: return; r.removeCallback(routes); if (oui) { r.addCallback(selecteur, routes, MediaRouter.CALLBACK_FLAG_REQUEST_DISCOVERY); relire() } else r.addCallback(selecteur, routes) }
    fun connecter(id: String) { routeur?.routes?.firstOrNull { it.id == id }?.let { r -> changer { it.copy(appareil = r.name) }; runCatching { routeur?.selectRoute(r) } } }
    fun deconnecter() { cast?.sessionManager?.endCurrentSession(true); if (cast == null) fermee() }

    private val session get() = cast?.sessionManager?.currentCastSession
    private val client: RemoteMediaClient? get() = session?.remoteMediaClient
    private val ecoute = object : SessionManagerListener<CastSession> {
        override fun onSessionStarted(s: CastSession, id: String) = ouverte(s); override fun onSessionResumed(s: CastSession, b: Boolean) = ouverte(s)
        override fun onSessionEnded(s: CastSession, e: Int) = fermee(); override fun onSessionStartFailed(s: CastSession, e: Int) { fermee() }; override fun onSessionResumeFailed(s: CastSession, e: Int) = fermee()
        // Micro-coupure du Wi-Fi : la télé lit encore à travers le téléphone, qui continue de la servir.
        override fun onSessionSuspended(s: CastSession, r: Int) = changer { it.copy(charge = true) }
        override fun onSessionStarting(s: CastSession) {}; override fun onSessionEnding(s: CastSession) = noter(); override fun onSessionResuming(s: CastSession, id: String) {}
    }
    private val volume = object : Cast.Listener() { override fun onVolumeChanged() { session?.let { s -> changer { it.copy(volume = runCatching { s.volume.toFloat() }.getOrDefault(it.volume)) } } } }
    private val suivi = object : RemoteMediaClient.Callback() { override fun onStatusUpdated() = statut(); override fun onMetadataUpdated() = statut() }
    private fun ouverte(s: CastSession) {
        s.removeCastListener(volume); s.addCastListener(volume); s.remoteMediaClient?.let { it.unregisterCallback(suivi); it.registerCallback(suivi) }
        changer { it.copy(connecte = true, appareil = s.castDevice?.friendlyName ?: it.appareil.ifBlank { "la télé" }, volume = runCatching { s.volume.toFloat() }.getOrDefault(0.5f), charge = it.media != null) }
        statut()
    }
    private fun fermee() {
        noter(); envoi?.cancel(); garde?.cancel(); horloge?.cancel(); annulerSuite(); numero++; val r = relais; if (r != null) scope.launch(Dispatchers.IO) { r.arreter() }
        StreamWatch.unregister(proprio); plan = emptyList(); ouvrir.value = false
        changer { EtatTele(appareil = it.appareil) }; ctx?.let { Telechargements.rendre(it) }
    }

    // ---- envoyer ----
    private enum class Mode { LISTE, AVANCE, MORCEAUX, FICHIER, BANDE, AU_VOL, TEL_QUEL }
    private class Envoi(val mode: Mode, val adresse: String, val fichier: File? = null) { val local get() = fichier != null }
    /** Du plus sûr au plus simple. L'adresse du fournisseur n'est jamais donnée à la télé : tout passe par le téléphone. */
    private fun plan(m: MediaTele, c: XtreamClient?, r: Repository, app: Context): List<Envoi> {
        m.enregistrement?.let { id -> return listOf(Envoi(Mode.BANDE, "", (app as io.lucarne.tv.LucarneApp).recordings.file(id))) }
        val cat = r.catalog; val local = m.cle?.let { Telechargements.de(app)?.local(it, r.prefs.compteNow.value.orEmpty()) }; val l = ArrayList<Envoi>()
        if (local != null) { if (local.extension.equals("mkv", true)) { l += Envoi(Mode.MORCEAUX, "", local); l += Envoi(Mode.FICHIER, "", local) } else l += if (local.extension.equals("ts", true)) Envoi(Mode.BANDE, "", local) else Envoi(Mode.FICHIER, "", local) }
        if (c == null) return l
        when (val t = m.cible) {
            is PlayerTarget.Live -> if (c.parListe && c.tamponnable(m.source)) { l += Envoi(Mode.AU_VOL, c.liveUrlTs(m.source)); l += Envoi(Mode.LISTE, c.liveUrl(m.source)) } else { l += Envoi(Mode.LISTE, c.liveUrl(m.source)); l += Envoi(Mode.AU_VOL, c.liveUrlTs(m.source)) }
            is PlayerTarget.Timeshift -> c.timeshiftCandidates(listOf(t.channelId), t.startSec, t.durationMin + 30).let { x -> l += Envoi(Mode.AU_VOL, x[1]); l += Envoi(Mode.AU_VOL, x[2]); l += Envoi(Mode.LISTE, x[0]) }
            else -> {
                val (ext, u) = if (t is PlayerTarget.Vod) (cat?.vodById?.get(m.source)?.ext ?: "mp4").let { it to c.vodUrl(m.source, it) } else (m.episode?.ext ?: "mp4").let { it to c.seriesUrl(m.source, it) }
                val hls = if (t is PlayerTarget.Vod) c.vodUrl(m.source, "m3u8") else c.seriesUrl(m.source, "m3u8")
                if (ext.equals("mkv", true)) { l += Envoi(Mode.MORCEAUX, u); l += Envoi(Mode.LISTE, hls); l += Envoi(Mode.TEL_QUEL, u) } else { l += Envoi(Mode.AVANCE, u); l += Envoi(Mode.TEL_QUEL, u); l += Envoi(Mode.LISTE, hls) }
            }
        }
        return l
    }
    fun envoyer(m: MediaTele, position: Long = 0) {
        val c = ctx ?: return; val r = repo ?: return; noter(); annulerSuite()
        plan = plan(m, r.client, r, c); rang = 0; reprises = 0; reprise?.cancel(); depart = position; note = position
        changer { it.copy(media = m, charge = true, pause = false, fini = false, erreur = null, position = position, duree = 0, sons = emptyList(), textes = emptyList(), debit = null) }
        ouvrir.value = true; StreamWatch.register(proprio); essayer()
    }
    /** La télé lisait puis s'est arrêtée : on relance, de moins en moins vite ; au bout de trois fois de suite, on change de méthode. */
    private var reprises = 0; private var luDepuis = 0L; private var reprise: Job? = null
    private fun relancer() {
        if (reprise?.isActive == true) return; val now = android.os.SystemClock.elapsedRealtime(); if (now - luDepuis > 30_000) reprises = 0; reprises++; val n = numero
        changer { it.copy(charge = true) }; if (reprises > 3) { reprises = 0; rang++ }
        reprise = scope.launch { delay(1_000L * reprises); if (n != numero || _etat.value.media == null) return@launch; reprise = null; essayer() }
    }
    /** Plus rien ne vient du fournisseur : les téléchargements repartent. */
    private fun liberer() { val n = numero; val r = relais; scope.launch { withContext(Dispatchers.IO) { r?.couper() }; if (n == numero) ctx?.let { Telechargements.rendre(it) } } }
    fun resterIci() { annulerSuite(); liberer() }
    private fun essayer() {
        envoi?.cancel(); garde?.cancel(); aLu = false; langueReglee = false; val n = ++numero; val m = _etat.value.media ?: return; val app = ctx ?: return; val rp = repo ?: return
        changer { it.copy(charge = true, erreur = null) }
        val e = plan.getOrNull(rang)
        if (e == null) {
            val msg = if (Relais.adresseWifi() == null) "Ton téléphone n'est pas sur un Wi-Fi : connecte-le au même réseau que la télé." else if (m.direct) "La télé n'arrive pas à lire cette chaîne." else "La télé n'arrive pas à lire ce format."
            changer { it.copy(charge = false, erreur = msg) }; liberer()
            // Le fournisseur sait peut-être pourquoi : un abonnement déjà utilisé n'a rien à voir avec la télé.
            if (plan.any { !it.local }) scope.launch { delay(4_000); val u = withContext(Dispatchers.IO) { runCatching { rp.client?.authenticate() }.getOrNull() }; val max = u?.maxConnections?.toIntOrNull() ?: 0; val pris = u?.activeConnections?.toIntOrNull() ?: 0; if (n == numero && max in 1..pris) changer { it.copy(erreur = "Ton compte est déjà utilisé sur un autre appareil. Arrête la lecture là-bas, puis réessaie.") } }
            return
        }
        val r = relais ?: Relais(File(app.cacheDir, "tele").also { d -> val restes = d.listFiles(); if (!restes.isNullOrEmpty()) Thread { restes.forEach { it.deleteRecursively() } }.start() }, Http.shared, XtreamClient.USER_AGENT, SonTele).also { relais = it }
        envoi = scope.launch {
            if (!e.local) StreamWatch.takeOver(proprio)
            val fr = rp.prefs.audioLang.first() != "en"; val ajout = m.cle?.let { SousTitres.vtt(app, it) }; val voulu = { n == numero }
            // La préparation bloque (réseau, disque) : elle a son propre fil, et s'arrête si l'on change d'avis.
            val pret = withContext(Dispatchers.IO) { runCatching {
                r.couper(); if (rang > 0 && !e.local) Thread.sleep(800)
                val h = Relais.adresseWifi() ?: return@runCatching null
                val u = when (e.mode) {
                    Mode.LISTE, Mode.TEL_QUEL -> r.servir(e.adresse, h)
                    Mode.AVANCE -> r.devancer(e.adresse, h, voulu)
                    Mode.MORCEAUX -> (if (e.fichier != null) SourceFichier(e.fichier) else r.distant(e.adresse, voulu))?.let { r.decouper(it, fr, ajout, h) }
                    Mode.FICHIER -> r.servir(e.fichier!!, h); Mode.BANDE -> r.enregistrement(e.fichier!!, h); Mode.AU_VOL -> r.couperAuVol(e.adresse, m.direct, h, voulu)
                }
                u?.let { it to if (ajout != null && e.mode in setOf(Mode.AVANCE, Mode.FICHIER, Mode.TEL_QUEL)) r.poser(ajout, h) else null }
            }.getOrNull() }
            if (n != numero) return@launch
            val cl = client; if (pret == null || cl == null) { suivant(n); return@launch }
            val (u, texte) = pret; val hls = e.mode in setOf(Mode.LISTE, Mode.MORCEAUX, Mode.BANDE, Mode.AU_VOL)
            val d = MediaMetadata(MediaMetadata.MEDIA_TYPE_GENERIC).apply { putString(MediaMetadata.KEY_TITLE, m.titre); putString(MediaMetadata.KEY_SUBTITLE, m.sous)
                // Une affiche venue du serveur de l'abonnement donnerait son adresse à la télé.
                m.image?.let(Uri::parse)?.takeIf { it.scheme == "https" && it.host?.endsWith(".tmdb.org") == true }?.let { addImage(WebImage(it)) } }
            val i = MediaInfo.Builder(u).setContentUrl(u).setContentType(if (hls) Decoupage.LISTE else Relais.type(null, u)).setStreamType(if (m.direct) MediaInfo.STREAM_TYPE_LIVE else MediaInfo.STREAM_TYPE_BUFFERED).setMetadata(d)
            if (hls) { val f = e.mode == Mode.MORCEAUX; i.setHlsSegmentFormat(if (f) HlsSegmentFormat.FMP4 else HlsSegmentFormat.TS); i.setHlsVideoSegmentFormat(if (f) HlsVideoSegmentFormat.FMP4 else HlsVideoSegmentFormat.MPEG2_TS) }
            if (texte != null) i.setMediaTracks(listOf(MediaTrack.Builder(900, MediaTrack.TYPE_TEXT).setContentId(texte).setContentType("text/vtt").setSubtype(MediaTrack.SUBTYPE_SUBTITLES).setName(Decoupage.AJOUTES).setLanguage("fr").build()))
            val q = MediaLoadRequestData.Builder().setMediaInfo(i.build()).setAutoplay(true); if (!m.direct && depart > 0) q.setCurrentTime(depart); if (texte != null) q.setActiveTrackIds(longArrayOf(900))
            cl.load(q.build()).setResultCallback { x -> if (!x.status.isSuccess) suivant(n) }
            garde = scope.launch {
                // Connexion lente : tant que la vidéo continue d'arriver, on laisse à la télé le temps de remplir sa réserve.
                var vu = r.avance; for (tour in 0 until 4) { delay(if (tour == 0) 20_000 else 15_000); val a = r.avance; if (a - vu < 500_000) break; vu = a }
                suivant(n)
            }
        }
        suivre()
    }
    /** Un même échec arrive parfois deux fois : le numéro évite de sauter un essai. */
    private fun suivant(n: Int) { if (aLu || n != numero) return; rang++; essayer() }

    // ---- ce que dit la télé ----
    private fun statut() {
        val c = client ?: return; val s = c.mediaStatus ?: return; val m = _etat.value.media ?: return; if (m.cible is PlayerTarget.Live && s.mediaInfo == null && s.playerState != MediaStatus.PLAYER_STATE_IDLE) return
        when (s.playerState) {
            MediaStatus.PLAYER_STATE_PLAYING -> { garde?.cancel(); if (!aLu) luDepuis = android.os.SystemClock.elapsedRealtime(); aLu = true; changer { it.copy(charge = false, pause = false, fini = false, debit = null) } }
            MediaStatus.PLAYER_STATE_PAUSED -> { garde?.cancel(); if (!aLu) luDepuis = android.os.SystemClock.elapsedRealtime(); aLu = true; changer { it.copy(charge = false, pause = true, debit = null) } }
            MediaStatus.PLAYER_STATE_BUFFERING, MediaStatus.PLAYER_STATE_LOADING -> changer { it.copy(charge = true) }
            MediaStatus.PLAYER_STATE_IDLE -> if (aLu) when (s.idleReason) {
                MediaStatus.IDLE_REASON_FINISHED -> if (m.direct) relancer() else terminer()
                MediaStatus.IDLE_REASON_ERROR -> { if (!m.direct) depart = _etat.value.position; relancer() }
                MediaStatus.IDLE_REASON_CANCELED -> arreter(false)
            } else if (s.idleReason == MediaStatus.IDLE_REASON_ERROR) suivant(numero)
        }
        val actives = s.activeTrackIds?.toSet().orEmpty()
        fun pistes(t: Int) = s.mediaInfo?.mediaTracks.orEmpty().filter { it.type == t }.map { PisteTele(it.id, it.name ?: Decoupage.nomLangue(Decoupage.code(it.language.orEmpty())) ?: "Piste ${it.id}", Decoupage.code(it.language.orEmpty()), it.id in actives) }
        val d = c.streamDuration; changer { it.copy(duree = if (!m.direct && d > 0) d else it.duree, sons = pistes(MediaTrack.TYPE_AUDIO), textes = pistes(MediaTrack.TYPE_TEXT)) }
        reglerLangue()
    }
    /** Comme sur le téléphone : la langue et les sous-titres préférés, une fois par lecture. */
    private fun reglerLangue() {
        val e = _etat.value; if (langueReglee || !aLu || e.charge || e.sons.isEmpty() && e.textes.isEmpty()) return; langueReglee = true
        scope.launch { val a = repo?.prefs?.audioLang?.first() ?: "fr"; val t = repo?.prefs?.subLang?.first() ?: "off"
            val son = e.sons.takeIf { it.size > 1 }?.firstOrNull { it.langue == a }; val texte = e.textes.firstOrNull { it.nom.startsWith("Ajoutés") } ?: if (t == "fr" || t == "en") e.textes.firstOrNull { it.langue == t } else null
            val l = listOfNotNull(son?.id ?: e.sons.firstOrNull { it.active }?.id, texte?.id); if (l.isNotEmpty() && l.toSet() != (e.sons + e.textes).filter { it.active }.map { it.id }.toSet()) client?.setActiveMediaTracks(l.toLongArray()) }
    }
    private fun suivre() {
        horloge?.cancel(); horloge = scope.launch {
            var recus = 0L; var lent = 0
            while (isActive) {
                delay(1_000); val e = _etat.value
                lent = if (e.charge) lent + 1 else 0; val a = relais?.avance ?: 0
                if (lent >= 5) changer { it.copy(debit = "Connexion lente : ${fmtSize(maxOf(0, a - recus))}/s") }; recus = a
                if (e.charge || e.pause || e.fini || !aLu) continue
                val p = client?.approximateStreamPosition ?: continue
                // Après une avance, la télé annonce encore l'ancien endroit : la barre ne revient pas en arrière.
                if (kotlin.math.abs(p - e.position) < 6_000 || System.currentTimeMillis() >= saut) changer { it.copy(position = p) }
                if (kotlin.math.abs(e.position - note) > 60_000) noter()
            }
        }
    }
    private fun noter(fin: Boolean = false) { val e = _etat.value; val m = e.media ?: return; val r = repo ?: return; if (!aLu || e.duree <= 0 || m.cle == null) return; note = e.position; garderPosition(r, m.cle, m.sid, m.episode, m.suivant, if (fin) e.duree else e.position, e.duree, m.titre, m.sous, m.image) }

    // ---- fin et suite ----
    private fun terminer() {
        if (_etat.value.fini) return; noter(true); val m = _etat.value.media ?: return; changer { it.copy(fini = true, pause = false, charge = false) }
        val n = m.suivant ?: return liberer(); val r = repo ?: return
        suite = scope.launch { if (!r.prefs.autoNext.first()) { liberer(); return@launch }; for (i in 6 downTo 1) { changer { it.copy(compte = i) }; delay(1_000) }; changer { it.copy(compte = 0) }; suite = null; lireSuivant(m, n) }
    }
    private fun lireSuivant(m: MediaTele, n: Episode) { val r = repo ?: return; val c = ctx ?: return; scope.launch { val l = episodesDe(c, r, m.sid); envoyer(mediaEpisode(r, m.sid, n, l)) } }
    fun suivantMaintenant() { val m = _etat.value.media ?: return; m.suivant?.let { annulerSuite(); lireSuivant(m, it) } }
    fun annulerSuite() { suite?.cancel(); suite = null; if (_etat.value.compte > 0) changer { it.copy(compte = 0) } }

    // ---- commandes ----
    fun pauseOuLecture() {
        val e = _etat.value; val c = client
        if (e.fini) { annulerSuite(); depart = 0; rang = 0; changer { it.copy(fini = false, position = 0) }; essayer(); return }
        if (e.erreur != null) { rang = 0; essayer(); return }
        if (e.pause) { if (c?.mediaStatus?.playerState == MediaStatus.PLAYER_STATE_IDLE) { depart = e.position; rang = 0; essayer() } else c?.play(); changer { it.copy(pause = false) } } else { c?.pause(); changer { it.copy(pause = true) }; noter() }
    }
    fun allerA(ms: Long) { val e = _etat.value; if (e.media?.direct != false) return; val p = ms.coerceIn(0, maxOf(0, e.duree - 2_000)); saut = System.currentTimeMillis() + 4_000; changer { it.copy(position = p) }; client?.seek(MediaSeekOptions.Builder().setPosition(p).build()) }
    fun sauter(ms: Long) = allerA(_etat.value.position + ms)
    fun regler(v: Float) { changer { it.copy(volume = v.coerceIn(0f, 1f)) }; runCatching { session?.volume = v.coerceIn(0f, 1f).toDouble() } }
    fun piste(id: Long?, parmi: List<PisteTele>) { val e = _etat.value; val l = (e.sons + e.textes).filter { it.active && parmi.none { p -> p.id == it.id } }.map { it.id } + listOfNotNull(id); client?.setActiveMediaTracks(l.toLongArray()) }
    /** Arrête la lecture en gardant la liaison avec la télé. */
    fun arreter(prevenir: Boolean = true) {
        noter(); annulerSuite(); envoi?.cancel(); garde?.cancel(); horloge?.cancel(); numero++; if (prevenir) client?.stop(); val r = relais; if (r != null) scope.launch(Dispatchers.IO) { r.arreter() }
        StreamWatch.unregister(proprio); ouvrir.value = false; plan = emptyList(); changer { EtatTele(it.connecte, it.appareil, volume = it.volume) }; ctx?.let { Telechargements.rendre(it) }
    }
}

/** Garde la position ; au bout de 94 %, le titre est vu et la suite se propose. Commun au lecteur et à la télé. */
fun garderPosition(repo: Repository, cle: String, sid: Int, ep: Episode?, suivant: Episode?, p: Long, d: Long, titre: String, sous: String, image: String?) {
    val vu = FinDeTitre.atteinte(p, d); val g = repo.catalog?.seriesGroupById?.get(sid)?.key
    CoroutineScope(Dispatchers.IO).launch {
        if (vu) { repo.prefs.markWatched(cle); repo.prefs.removeContinue(cle); if (ep != null && g != null) repo.prefs.markWatched(Prefs.sharedEpisodeKey(g, ep.season, ep.number)) }
        when { vu && suivant != null -> repo.prefs.saveNextEpisode("ep:$sid:${suivant.id}", titre, image, "S${suivant.season} E${suivant.number} · ${suivant.title}"); vu -> repo.prefs.removeContinueAll(cle); else -> repo.prefs.savePosition(cle, p, d, titre, image, sous) }
    }
}
fun mediaEpisode(r: Repository, sid: Int, e: Episode, l: List<Episode>): MediaTele {
    val g = r.catalog?.seriesGroupById?.get(sid); val i = l.indexOfFirst { it.id == e.id }
    return MediaTele(PlayerTarget.Episode(sid, e.id), null, stripYear(g?.title.orEmpty()), "S${e.season} E${e.number} · ${cleanEpisodeTitle(e.title)}", g?.cover, false, "ep:$sid:${e.id}", sid, e, if (i < 0) null else l.getOrNull(i + 1), e.id)
}
/** Ce que la télé doit jouer pour une cible du lecteur ; null si le titre n'existe plus. */
suspend fun mediaTele(ctx: Context, r: Repository, t: PlayerTarget): MediaTele? { val c = r.catalog ?: return null
    return when (t) {
        is PlayerTarget.Live -> c.liveById[t.id]?.let { ch -> val g = c.liveGroupById[t.id]; val now = System.currentTimeMillis() / 1000; val p = runCatching { r.epg(g?.epgVariant?.id ?: t.id) }.getOrNull()?.firstOrNull { now in it.start until it.stop }; MediaTele(t, null, g?.title ?: ch.name, p?.title.orEmpty(), g?.icon ?: ch.icon, true, null, source = t.id) }
        is PlayerTarget.Timeshift -> MediaTele(t, null, c.liveGroupById[t.channelId]?.title ?: "Replay", "Depuis ${hhmm(t.startSec)}", c.liveGroupById[t.channelId]?.icon, false, null, source = t.channelId, debutReplay = t.startSec)
        is PlayerTarget.Vod -> c.vodById[t.id]?.let { v -> val g = c.vodGroupById[t.id]; MediaTele(t, null, stripYear(g?.title ?: v.name), c.vodLabel(v), g?.icon ?: v.icon, false, "vod:${t.id}", source = t.id) }
        is PlayerTarget.Episode -> { val l = episodesDe(ctx, r, t.seriesId); l.firstOrNull { it.id == t.epId }?.let { mediaEpisode(r, t.seriesId, it, l) } }
    }
}
/** Envoie une cible sur la télé, à l'endroit où l'on s'était arrêté. */
suspend fun envoyerTele(ctx: Context, r: Repository, t: PlayerTarget, position: Long? = null) { val m = mediaTele(ctx, r, t) ?: return; val p = position ?: m.cle?.let { r.prefs.getPosition(it) }?.let { if (it > 15_000) it - 5_000 else 0 } ?: 0; Tele.envoyer(m, p) }

/** Sous-titres ajoutés depuis OpenSubtitles, gardés à côté de l'appli : un fichier par titre, et son décalage. */
object SousTitres {
    private fun dossier(ctx: Context) = File(ctx.filesDir, "sous-titres").apply { mkdirs() }
    private fun fichier(ctx: Context, cle: String) = File(dossier(ctx), cle.replace(':', '-') + ".srt")
    fun srt(ctx: Context, cle: String): File? = fichier(ctx, cle).takeIf { it.exists() }
    fun decalage(ctx: Context, cle: String) = ctx.getSharedPreferences("sous-titres", 0).getInt(cle, 0)
    fun decaler(ctx: Context, cle: String, demi: Int) = ctx.getSharedPreferences("sous-titres", 0).edit().putInt(cle, demi).apply()
    fun poser(ctx: Context, cle: String, srt: String) { fichier(ctx, cle).writeText(srt); decaler(ctx, cle, 0); dossier(ctx).listFiles().orEmpty().sortedByDescending { it.lastModified() }.drop(200).forEach { it.delete() } }
    fun oter(ctx: Context, cle: String) { fichier(ctx, cle).delete() }
    /** Le fichier à lire, décalé si besoin. */
    fun pret(ctx: Context, cle: String): File? { val f = srt(ctx, cle) ?: return null; val d = decalage(ctx, cle); return if (d == 0) f else File(ctx.cacheDir, "decale.srt").apply { writeText(SrtShift.shift(f.readText(), d * 500L)) } }
    fun vtt(ctx: Context, cle: String): String? = pret(ctx, cle)?.readText()?.let(::versVtt)
    /** SRT vers WebVTT, le format des télés. */
    fun versVtt(srt: String) = "WEBVTT\n\n" + srt.replace("\r", "").lines().joinToString("\n") { if ("-->" in it) it.replace(',', '.') else it.replace(Regex("</?font[^>]*>|\\{\\\\[^}]*\\}"), "") } + "\n"
}
