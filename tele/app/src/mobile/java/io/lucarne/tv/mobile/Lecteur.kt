package io.lucarne.tv.mobile

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.pm.ActivityInfo
import android.util.Rational
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import io.lucarne.tv.data.*
import io.lucarne.tv.mobile.cast.*
import io.lucarne.tv.ui.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Le lecteur est ouvert : quitter l'appli le réduit en fenêtre flottante au lieu de couper. */
object Flottant { val actif = androidx.compose.runtime.mutableStateOf(false); /** Quand la fenêtre flottante s'est refermée : juste avant l'arrêt de l'appli, c'est que l'utilisateur l'a fermée. */ @Volatile var sortie = 0L }

private const val AJOUT = "lucarne-srt"

/** Les captures mettent ici un lecteur sans décodeur : l'ordinateur de compilation n'a ni son ni vidéo. */
internal var lecteurDeBanc: (() -> Player)? = null

fun Activity.barres(cachees: Boolean) {
    val c = WindowCompat.getInsetsController(window, window.decorView)
    c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    if (cachees) c.hide(WindowInsetsCompat.Type.systemBars()) else c.show(WindowInsetsCompat.Type.systemBars())
}

/**
 * Le lecteur tactile. Debout ou pliant ouvert : la vidéo en haut, la suite dessous (chaînes ou épisodes). Couché ou plein écran : la vidéo seule.
 * Appui : les commandes ; deux appuis à gauche ou à droite : dix secondes ; glisser sur la barre : aller à un moment.
 */
@OptIn(UnstableApi::class)
@Composable
fun Lecteur(repo: Repository, cible: PlayerTarget, onSwitch: (PlayerTarget) -> Unit, enregistrement: String? = null, mini: Boolean = false, bas: androidx.compose.ui.unit.Dp = 12.dp, cote: androidx.compose.ui.unit.Dp = 0.dp, onReduire: ((Boolean) -> Unit)? = null, onExit: () -> Unit) {
    val ctx = LocalContext.current; val act = ctx as? Activity
    val catalog = remember { repo.catalog }; val client = remember { repo.client }
    if (catalog == null || client == null) { Vide("Catalogue pas encore chargé", "Reviens dans un instant.", Modifier.statusBarsPadding()); return }
    val direct = cible is PlayerTarget.Live
    val scope = rememberCoroutineScope(); val feuille = LocalFeuille.current
    val conf = LocalConfiguration.current
    val couche = conf.screenWidthDp > conf.screenHeightDp && conf.screenHeightDp < 520   // téléphone tenu à l'horizontale
    var plein by rememberSaveable { mutableStateOf(false) }
    val petit = mini && !Flottant.actif.value; val seul = !petit && (couche || plein || Flottant.actif.value)

    // ---- ce qui joue ----
    var id by rememberSaveable { mutableIntStateOf(when (cible) { is PlayerTarget.Live -> cible.id; is PlayerTarget.Vod -> cible.id; is PlayerTarget.Episode -> cible.epId; is PlayerTarget.Timeshift -> cible.channelId }) }
    var sid by rememberSaveable { mutableIntStateOf((cible as? PlayerTarget.Episode)?.seriesId ?: -1) }
    var titre by remember { mutableStateOf("") }; var sous by remember { mutableStateOf("") }; var affiche by remember { mutableStateOf<String?>(null) }
    var episodes by remember { mutableStateOf<List<Episode>>(emptyList()) }; var epg by remember { mutableStateOf<List<EpgEntry>>(emptyList()) }
    var enLecture by remember { mutableStateOf(false) }; var attend by remember { mutableStateOf(true) }; var erreur by remember { mutableStateOf<String?>(null) }; var note by remember { mutableStateOf<String?>(null) }
    var pos by remember { mutableLongStateOf(0L) }; var duree by remember { mutableLongStateOf(0L) }; var vise by remember { mutableLongStateOf(-1L) }
    var pistes by remember { mutableStateOf(Tracks.EMPTY) }; var vitesse by remember { mutableFloatStateOf(1f) }; var remplir by rememberSaveable { mutableStateOf(false) }
    var commandes by remember { mutableStateOf(true) }; var tick by remember { mutableIntStateOf(0) }; var verrou by remember { mutableStateOf(false) }
    var fini by remember { mutableStateOf(false) }; var essais by remember { mutableIntStateOf(0) }; var relance by remember { mutableIntStateOf(0) }; var secours by remember { mutableStateOf(false) }
    var depart by remember { mutableLongStateOf(-1L) }; var cleEnCours by remember { mutableStateOf<String?>(null) }; var ratio by remember { mutableStateOf(Rational(16, 9)) }

    val fond = remember { if (UiMode.preview) null else (ctx.applicationContext as? io.lucarne.tv.LucarneApp)?.let { EnregistreFond.de(it) } }
    /** Cette chaîne s'enregistrait sans lecteur ouvert : on reprend sa connexion, le fichier n'a pas de trou. */
    val tenue = remember { if (direct) fond?.reprendre(catalog.liveGroupById[id]?.key ?: "#$id") else null }; val adopter = remember { booleanArrayOf(tenue != null) }
    val proprio = remember { tenue?.second ?: StreamWatch.Owner("lecteur") }; val droitNotif = demandeNotifications()
    // ---- pause du direct, enregistrement, téléchargements, télé ----
    val app = ctx.applicationContext as? io.lucarne.tv.LucarneApp; val dl = remember { if (UiMode.preview) null else Telechargements.de(ctx) }; val tele by Tele.etat.collectAsState()
    val enregistreur = remember { if (UiMode.preview) null else app?.recordings }; val rec by (enregistreur?.live ?: remember { kotlinx.coroutines.flow.MutableStateFlow<Recordings.Live?>(null) }).collectAsState()
    /** Le direct s'écrit sur le téléphone et le lecteur le lit de là : une seule connexion, et on peut mettre en pause ou revenir en arrière. */
    val session = remember { if (tenue != null) tenue.first else if (!direct || client.demo || UiMode.preview) null else minOf(Boitier.profil.differe.toLong() shl 20, ctx.cacheDir.usableSpace * 4 / 10).let { if (it < 150L shl 20) null else LiveSession(java.io.File(ctx.cacheDir, "direct").also { d -> if (Playback.active == 0 && fond?.actif != true) d.deleteRecursively() }.resolve("${System.nanoTime()}"), it, XtreamClient.USER_AGENT) } }
    var tampon by remember { mutableStateOf(false) }; var debutSource by remember { mutableLongStateOf(0L) }; var differe by remember { mutableStateOf(false) }; var retard by remember { mutableLongStateOf(0L) }
    /** Replay : heure de début de ce qui joue, et forme d'adresse qui a répondu. */
    var base by remember { mutableLongStateOf(0L) }; var forme by remember { mutableIntStateOf(-1) }; var baseVoulue by remember { mutableLongStateOf(0L) }
    var local by remember { mutableStateOf(false) }; var ajoutAuto by remember { mutableStateOf(true) }
    val abr = remember { AutoQuality(System.currentTimeMillis()) }
    val player: Player = remember {
        lecteurDeBanc?.invoke() ?: ExoPlayer.Builder(ctx, LucarneRenderersFactory(ctx).setExtensionRendererMode(modeSon(ctx)).setEnableDecoderFallback(true))
            .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(ctx, DefaultHttpDataSource.Factory().setUserAgent(XtreamClient.USER_AGENT).setAllowCrossProtocolRedirects(true).setConnectTimeoutMs(8_000).setTransferListener(StreamWatch.listener(proprio)))))
            .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(15_000, Boitier.profil.tamponMs, if (direct) 800 else 1_500, if (direct) 2_500 else 3_000).setTargetBufferBytes(Boitier.profil.tampon shl 20).setBackBuffer(if (direct) 0 else Boitier.profil.recul, true).build())
            .setAudioAttributes(androidx.media3.common.AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
            .setHandleAudioBecomingNoisy(true).setWakeMode(C.WAKE_MODE_NETWORK).build().apply { playWhenReady = true; trackSelectionParameters = trackSelectionParameters.buildUpon().setIgnoredTextSelectionFlags(C.SELECTION_FLAG_DEFAULT).build() }
    }
    LaunchedEffect(player) {
        val a = repo.prefs.audioLang.first(); val s = repo.prefs.subLang.first()
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().apply { setPreferredAudioLanguage(a.takeIf { it == "fr" || it == "en" }); if (s == "fr" || s == "en") setPreferredTextLanguage(s) else if (s == "auto") setIgnoredTextSelectionFlags(0) }.build()
    }
    fun cle(): String? = when (cible) { is PlayerTarget.Vod -> "vod:$id"; is PlayerTarget.Episode -> "ep:$sid:$id"; else -> null }
    var arrete by remember { mutableStateOf(false) }; var enAttente by remember { mutableStateOf(false) }
    fun jouer(url: String, a: Long = 0) { if (arrete) { enAttente = true; if (a > 0) depart = a; return }; erreur = null; attend = true; fini = false; abr.onSourceLoaded()
        val st = cle()?.let { SousTitres.pret(ctx, it) }; if (st != null) ajoutAuto = true
        val m = if (st == null) client.media(url).build() else client.media(url).setSubtitleConfigurations(listOf(MediaItem.SubtitleConfiguration.Builder(android.net.Uri.fromFile(st)).setMimeType(androidx.media3.common.MimeTypes.APPLICATION_SUBRIP).setLanguage("fr").setLabel("Ajoutés dans Lucarne").setId(AJOUT).build())).build()
        player.setMediaItem(m, if (a > 0) a else C.TIME_UNSET); player.prepare(); player.play()
    }
    // les sous-titres ajoutés s'affichent dès que le lecteur les connaît
    LaunchedEffect(pistes) { if (ajoutAuto) for (g in pistes.groups) if (g.type == C.TRACK_TYPE_TEXT) for (i in 0 until g.length) if (g.getTrackFormat(i).id?.endsWith(AJOUT) == true) { ajoutAuto = false; player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, i)).build() } }
    fun lireTampon(offset: Long, lancer: Boolean = true) { val x = session ?: return; val p = player as? ExoPlayer ?: return; erreur = null; attend = true; abr.onSourceLoaded(); debutSource = x.buffer.timeAt(offset); p.setMediaSource(x.source(offset, "$id")); p.prepare(); if (lancer) p.play() else p.pause() }
    // jamais avant le dernier point de reprise : juste après une coupure, « maintenant − 3 s » tombe dans le vide
    fun auDirect() { val x = session ?: return; differe = false; lireTampon(maxOf(x.gaps.maxOrNull() ?: 0L, x.buffer.offsetAt(System.currentTimeMillis() - 3_000))) }
    /** Se place à une heure du direct gardé ; près du présent, on rejoint le direct. */
    fun allerDirect(t: Long) { val x = session ?: return; val now = System.currentTimeMillis(); if (t >= now - 10_000) auDirect() else { differe = true; lireTampon(x.buffer.offsetAt(maxOf(t, x.buffer.oldestTime() + 1_000)), player.playWhenReady) } }
    /** Replay : dans ce qui est chargé si c'est possible, sinon le serveur repart de cette minute. */
    fun allerReplay(sec: Long) { val t = (cible as? PlayerTarget.Timeshift) ?: return; val v = sec.coerceIn(t.startSec, System.currentTimeMillis() / 1000 - 60); val ici = (v - base) * 1000; if (ici >= 0 && player.isCurrentMediaItemSeekable && duree > ici) player.seekTo(ici) else { baseVoulue = v / 60 * 60; relance++ } }
    fun sauter(ms: Long) { if (direct) { if (tampon) allerDirect(debutSource + player.currentPosition + ms) } else if (cible is PlayerTarget.Timeshift) allerReplay(base + (player.currentPosition + ms) / 1000) else player.seekTo((player.currentPosition + ms).coerceIn(0, maxOf(0, player.duration))) }
    if (onReduire != null) SideEffect { Lectures.cle = if (enregistrement != null) "rec:$enregistrement" else when (cible) { is PlayerTarget.Live -> "live:" + (catalog.liveGroupById[id]?.key ?: "$id"); is PlayerTarget.Timeshift -> "ts:${cible.channelId}:${cible.startSec}"; else -> cle() } }
    val episode = episodes.firstOrNull { it.id == id }; val suivant = if (cible is PlayerTarget.Episode) episodes.getOrNull(episodes.indexOfFirst { it.id == id }.let { if (it < 0) Int.MAX_VALUE else it + 1 }) else null

    /** Garde la position ; au bout de 94 %, le titre est vu et la suite se propose. */
    fun retenir() {
        if (enregistrement != null) { if (player.currentPosition > 0) enregistreur?.savePosition(enregistrement, if (fini) 0 else player.currentPosition); return }
        val k = cle() ?: return; if (k != cleEnCours || player.duration <= 0) return
        // relu ici : les rappels du lecteur gardent sinon l'épisode de la première image
        val i = episodes.indexOfFirst { it.id == id }
        garderPosition(repo, k, sid, episodes.getOrNull(i), if (i < 0) null else episodes.getOrNull(i + 1), player.currentPosition, player.duration, titre, sous, affiche)
    }
    LaunchedEffect(id, sid, relance) {
        val fichier = cle()?.let { dl?.local(it, repo.prefs.compteEnPlace().orEmpty()) }; local = fichier != null || enregistrement != null; LectureEnCours.id = cle()
        // un fichier du téléphone ne prend pas la connexion de l'abonnement : les téléchargements continuent
        if (!local) { StreamWatch.takeOver(proprio); dl?.bloquer(true) }
        if (enregistrement != null) {
            val x = enregistreur?.list?.value?.firstOrNull { it.id == enregistrement } ?: run { erreur = "Cet enregistrement n'existe plus."; return@LaunchedEffect }
            titre = x.title; affiche = x.icon; sous = "${x.channel} · ${dateFr(x.start / 1000)} à ${hhmm(x.start / 1000)}"
            jouer(android.net.Uri.fromFile(enregistreur.file(enregistrement)).toString(), if (x.position in 15_000..(x.durationMs - 30_000)) x.position - 5_000 else 0); return@LaunchedEffect
        }
        val local = fichier?.let { android.net.Uri.fromFile(it).toString() }
        when (cible) {
            is PlayerTarget.Live -> {
                val g = catalog.liveGroupById[id]; val ch = catalog.liveById[id] ?: run { erreur = "Cette chaîne n'existe plus chez ton fournisseur."; return@LaunchedEffect }
                titre = g?.title ?: ch.name; affiche = g?.icon ?: ch.icon; secours = secours || repo.prefs.useTs.first()
                enregistreur?.live?.value?.let { if (it.key != (g?.key ?: "#$id")) enregistreur.finish() }
                val x = session?.takeIf { !secours && client.tamponnable(id) && repo.prefs.livePause.first() }; tampon = false; differe = false; retard = 0
                if (arrete) { enAttente = true; return@LaunchedEffect }
                if (x != null && adopter[0]) { adopter[0] = false; erreur = null; tampon = true; auDirect() }
                else if (x != null) {
                    x.owner = proprio; attend = true; erreur = null; player.stop(); x.start(client.liveUrlTs(id))
                    val ok = kotlinx.coroutines.withTimeoutOrNull(9_000) { while (x.buffer.writeOffset < 32 * 1024 && x.failed == null) delay(20); x.failed == null } == true
                    if (ok) { tampon = true; lireTampon(0) } else { x.stop(); jouer(client.liveUrl(id)) }
                } else { session?.stop(); jouer(if (secours) client.liveUrlTs(id) else client.liveUrl(id)) }
                launch { delay(2_500); repo.prefs.setLastLive(id, titre, affiche) }
                epg = runCatching { repo.epg(g?.epgVariant?.id ?: id) }.getOrDefault(emptyList())
            }
            is PlayerTarget.Timeshift -> {
                titre = catalog.liveGroupById[id]?.title ?: "Replay"; affiche = catalog.liveGroupById[id]?.icon
                epg = runCatching { repo.fullEpg(id).ifEmpty { repo.epg(id) } }.getOrDefault(emptyList()); sous = epg.firstOrNull { it.start == cible.startSec }?.title ?: "Depuis ${hhmm(cible.startSec)}"
                val debut = if (baseVoulue > 0) baseVoulue else cible.startSec; val duree = (cible.durationMin + 30 - ((debut - cible.startSec) / 60).toInt()).coerceAtLeast(30)
                if (forme >= 0) { val d = depart.coerceAtLeast(0); depart = -1; base = debut; jouer(client.timeshiftForm(forme, id, debut, duree), d); return@LaunchedEffect }
                // la forme qui a marché la dernière fois passe en tête : certains serveurs ne répondent jamais en HLS
                val k = repo.prefs.replayKind().coerceIn(0, 2); val ordre = listOf(k) + (0..2).filter { it != k }; val ids = listOf(id) + catalog.liveGroupById[id]?.variants.orEmpty().filter { it.id != id && it.hasArchive }.map { it.id }
                val essais = ids.flatMap { x -> ordre.map { x to it } }
                val i = ReplayProbe.pick(essais.map { (x, f) -> client.timeshiftForm(f, x, debut, duree) }, parallel = 1, timeoutMs = 2_500) { client.probe(it) }
                if (i < 0) erreur = "Ce replay ne répond pas pour le moment. Réessaie dans un instant." else { base = debut; forme = essais[i].second; id = essais[i].first; if (essais[i].first == ids[0]) jouer(client.timeshiftForm(forme, id, debut, duree)) }
            }
            is PlayerTarget.Vod -> {
                val gardeFilm = dl?.trouver("vod:$id", repo.prefs.compteEnPlace().orEmpty())
                val v = catalog.vodById[id] ?: run { if (local != null && gardeFilm != null) { titre = gardeFilm.titre; affiche = gardeFilm.image; sous = gardeFilm.sous; cleEnCours = "vod:$id"; jouer(local, repo.prefs.getPosition("vod:$id")) } else erreur = "Ce film n'existe plus chez ton fournisseur."; return@LaunchedEffect }; val g = catalog.vodGroupById[id]
                titre = stripYear(g?.title ?: v.name); affiche = g?.icon ?: v.icon; sous = catalog.vodLabel(v)
                val a = if (depart >= 0) depart else repo.prefs.getPosition("vod:$id").let { if (it > 15_000) it - 5_000 else it }; depart = -1; cleEnCours = "vod:$id"; jouer(local ?: client.vodUrl(v.id, v.ext), a)
            }
            is PlayerTarget.Episode -> {
                if (episodes.isEmpty()) episodes = episodesDe(ctx, repo, sid)
                val e = episodes.firstOrNull { it.id == id } ?: run { erreur = "Cet épisode est introuvable."; return@LaunchedEffect }
                titre = stripYear(catalog.seriesGroupById[sid]?.title ?: dl?.trouver("ep:$sid:$id", repo.prefs.compteEnPlace().orEmpty())?.titre.orEmpty()); affiche = catalog.seriesGroupById[sid]?.cover; sous = "S${e.season} E${e.number} · ${cleanEpisodeTitle(e.title)}"
                val a = if (depart >= 0) depart else repo.prefs.getPosition("ep:$sid:$id").let { if (it > 15_000) it - 5_000 else it }; depart = -1; cleEnCours = "ep:$sid:$id"; jouer(local ?: client.seriesUrl(e.id, e.ext), a)
            }
        }
    }
    // passages connus (résumé, générique) et dernière demi-minute d'un épisode
    var passages by remember { mutableStateOf<List<Passage>>(emptyList()) }; LaunchedEffect(id) { passages = emptyList() }
    LaunchedEffect(id, duree > 0) {
        val e = episode ?: return@LaunchedEffect; val t = catalog.seriesGroupById[sid]?.variants?.firstOrNull { it.tmdb > 0 }?.tmdb ?: 0
        if (t > 0 && duree > 0) { IntroSkip.load(t, e.season, e.number, duree); passages = IntroSkip.all(t, e.season, e.number) }
    }
    // dérivés : la position change deux fois par seconde, le lecteur entier ne se redessine que si la réponse change
    val passage by remember { derivedStateOf { if (duree <= 0) null else IntroSkip.at(pos, passages, duree) } }
    val suivantIci by rememberUpdatedState(suivant)
    val finProche by remember { derivedStateOf { suivantIci != null && !fini && (passage?.kind == Passage.Kind.CREDITS || passages.none { it.kind == Passage.Kind.CREDITS } && UpNextRule.show(duree, pos)) } }
    val avanceMini by remember { derivedStateOf { if (duree > 0) (pos * 300 / duree) / 300f else null } }
    val auto by repo.prefs.autoSkip.collectAsState(false); val enchaine by repo.prefs.autoNext.collectAsState(true)
    val sautes = remember(id) { HashSet<Long>() }
    LaunchedEffect(passage, auto) { val p = passage; if (auto && p != null && p.kind != Passage.Kind.CREDITS && sautes.add(p.start)) p.end?.let { player.seekTo(it); note = if (p.kind == Passage.Kind.RECAP) "Résumé passé" else "Générique passé" } }
    fun aller(e: Episode) { retenir(); fini = false; pos = 0; duree = 0; id = e.id; tick++ }
    var bandeau by remember { mutableIntStateOf(0) }; LaunchedEffect(bandeau) { if (bandeau > 0) { delay(3_500); bandeau = 0 } }
    fun zapper(n: Int) { bandeau++; retenir(); secours = false; essais = 0; epg = emptyList(); id = n; tick++ }
    var compte by remember { mutableIntStateOf(0) }
    LaunchedEffect(fini) { if (fini && suivant != null && enchaine) { for (n in 8 downTo 1) { compte = n; delay(1000); while (arrete) delay(300) }; aller(suivant) } else if (fini && suivant == null && !direct) commandes = true }

    /** Trois reconnexions, de plus en plus espacées, puis on dit ce qui se passe. */
    fun reconnecter(message: String) { if (local) { erreur = "Ce fichier ne se lit pas."; return }; scope.launch {
        val u = withContext(Dispatchers.IO) { runCatching { client.authenticate() }.getOrNull() }; val max = u?.maxConnections?.toIntOrNull(); val n = u?.activeConnections?.toIntOrNull()
        if (max != null && n != null && max > 0 && n - StreamWatch.videoOpen() >= max) erreur = "Ton compte est déjà utilisé sur un autre appareil. Arrête la lecture là-bas, puis réessaie."
        else if (essais < 3) { essais++; if (!direct) depart = player.currentPosition; note = "Coupure : reconnexion…"; delay(2_000L shl (essais - 1)); while (arrete) delay(300); if (direct) secours = !secours; relance++ }
        else erreur = message
    } }
    // une image qui tient quinze secondes efface les essais ; un flux qui se referme aussitôt ne tourne pas en rond
    LaunchedEffect(enLecture) { if (enLecture) { delay(15_000); essais = 0 } }
    DisposableEffect(player) {
        val l = object : Player.Listener {
            override fun onIsPlayingChanged(x: Boolean) { enLecture = x; if (x) attend = false }
            override fun onTracksChanged(t: Tracks) { pistes = t }
            override fun onVideoSizeChanged(v: androidx.media3.common.VideoSize) { if (v.width > 0 && v.height > 0) ratio = Rational(v.width.coerceIn(v.height / 2, v.height * 2), v.height) }
            override fun onPlaybackStateChanged(s: Int) {
                attend = s == Player.STATE_BUFFERING
                val now = System.currentTimeMillis(); if (direct && s == Player.STATE_READY) abr.onReady(now); if (direct && s == Player.STATE_BUFFERING) abr.onBuffering(now, player.playWhenReady)
                // la mémoire du direct est épuisée (refus du serveur, disque) : lecture ordinaire de la chaîne
                if (s == Player.STATE_ENDED && tampon) { tampon = false; session?.stop(); jouer(client.liveUrlTs(id)); return }
                if (s == Player.STATE_ENDED) { if (cible is PlayerTarget.Timeshift) { onSwitch(PlayerTarget.Live(id, CAT_ALL)); return }; if (direct) { reconnecter("La chaîne s'est arrêtée. Réessaie, ou change de chaîne."); return }; retenir(); fini = true }
            }
            private var erreurs = 0; private var derniere = 0L
            override fun onPlayerError(e: PlaybackException) {
                val x = session
                if (tampon && x != null) {
                    val t = android.os.SystemClock.elapsedRealtime(); erreurs = if (t - derniere < 10_000) erreurs + 1 else 1; derniere = t
                    // pause trop longue : le passage a été effacé, on repart du plus ancien gardé ; trois erreurs en dix secondes : lecture ordinaire
                    if (erreurs < 3 && x.failed == null && x.buffer.writeOffset > 0) { if (generateSequence<Throwable>(e) { it.cause }.any { it.message?.contains("Passage effacé") == true }) lireTampon(x.buffer.offsetAt(x.buffer.oldestTime() + 2_000)) else if (!differe) auDirect() else lireTampon(maxOf(x.buffer.offsetAt(debutSource + player.currentPosition.coerceAtLeast(0)), x.buffer.startOffset)) }
                    else { tampon = false; x.stop(); jouer(client.liveUrlTs(id)) }
                    return
                }
                if (direct && !secours) { client.autreLecture(client.liveUrl(id)); secours = true; relance++; return }
                reconnecter(friendlyPlaybackError(e.errorCodeName).substringBefore('\n'))
            }
        }
        player.addListener(l); proprio.stopper = { player.stop(); if (session != null) enregistreur?.finish(); session?.stop() }; session?.tap = enregistreur?.let { x -> { b, n -> x.write(b, n) } }; StreamWatch.register(proprio); Playback.active++
        onDispose {
            retenir(); player.removeListener(l); player.release()
            if (session != null && tampon && fond?.garder(session, proprio, id) == true) { android.widget.Toast.makeText(ctx, "L'enregistrement continue.", android.widget.Toast.LENGTH_SHORT).show() }
            else { session?.tap = null; enregistreur?.finish(); StreamWatch.unregister(proprio); session?.release() }
             Playback.active--; feuille.spec = null; if (LectureEnCours.id == cle()) LectureEnCours.id = null
            if (dl != null) Telechargements.rendre(ctx)
            // un autre lecteur a déjà pris la suite (replay, retour au direct) : la fenêtre est à lui
            if (Playback.active == 0) { Flottant.actif.value = false; if (android.os.Build.VERSION.SDK_INT >= 31) runCatching { act?.setPictureInPictureParams(PictureInPictureParams.Builder().setAutoEnterEnabled(false).build()) }; act?.barres(false); act?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
        }
    }
    LaunchedEffect(rec) { if (rec == null) { delay(300); enregistreur?.note?.let { android.widget.Toast.makeText(ctx, it, android.widget.Toast.LENGTH_LONG).show(); enregistreur.note = null } } }
    // La mémoire du direct : après une coupure, la lecture peut rester bloquée au point de reprise ; on saute plus loin, ou l'on rejoint le direct.
    LaunchedEffect(session) { val x = session ?: return@LaunchedEffect; var bloque = 0L; var dernierSaut = 0L; val faits = HashSet<Long>(); var tamponVu: Any? = null; var joue = false
        while (true) {
            delay(500); if (!tampon) { bloque = 0; continue }; val now = System.currentTimeMillis(); val t = android.os.SystemClock.elapsedRealtime()
            if (tamponVu !== x.buffer) { tamponVu = x.buffer; faits.clear(); joue = false }
            retard = if (player.playbackState == Player.STATE_IDLE) retard else (now - debutSource - player.currentPosition).coerceAtLeast(0); if (player.isPlaying) joue = true; if (!player.playWhenReady) differe = true
            if (player.playWhenReady && player.playbackState == Player.STATE_BUFFERING) {
                if (bloque == 0L) bloque = t
                else if (!differe && joue && t - bloque > 2_000 && t - dernierSaut > 8_000 && x.failed == null && now - x.lastByteAt < 2_000) { dernierSaut = t; bloque = 0; auDirect() }
                else if (t - bloque > 4_000 && x.failed == null) { val g = x.gaps.filter { it !in faits && it <= x.buffer.readPos }.maxOrNull(); if (g != null) { faits.add(g); bloque = 0; if (differe) lireTampon(g) else auDirect() } else if (t - bloque > 12_000 && now - x.lastByteAt < 3_000) { bloque = 0; auDirect() } }
            } else { bloque = 0; if (!differe && joue && retard > 20_000 && t - dernierSaut > 15_000 && now - x.lastByteAt < 2_000) { dernierSaut = t; auDirect() } }
        }
    }
    // Qualité automatique : descendre avant que l'image ne s'arrête, remonter prudemment ; jamais pendant un enregistrement.
    val autoDirect by repo.prefs.liveAutoQuality.collectAsState(true)
    LaunchedEffect(direct, catalog.liveGroupById[id]?.key, autoDirect) {
        val g = catalog.liveGroupById[id]; if (!direct || !autoDirect || g == null || g.variants.size < 2) return@LaunchedEffect
        val l = g.variants.sortedByDescending { Grouping.weight(it.name, catalog.liveMergedName[catalog.liveCat(it)]) }; val q = runCatching { repo.prefs.quality("live", g.key) }.getOrNull(); val haut = q?.let { n -> liveOptions(catalog, g.variants).firstOrNull { it.named(n) }?.id } ?: g.primary.id
        abr.reset(System.currentTimeMillis())
        while (true) {
            delay(1_000); val i = l.indexOfFirst { it.id == id }; if (i < 0) break; if (rec != null || arrete) continue
            val vers = when (abr.tick(System.currentTimeMillis(), i, l.size, l.indexOfFirst { it.id == haut }.coerceAtLeast(0), player.isPlaying, player.totalBufferedDuration, atEdge = !tampon || retard < 15_000)) { AutoQuality.Decision.DOWN -> i + 1; AutoQuality.Decision.UP -> i - 1; else -> i }
            if (vers != i) l.getOrNull(vers)?.let { note = "Qualité ${catalog.liveLabel(it).substringBefore(" · ").ifBlank { "auto" }} · " + if (vers > i) "réseau lent" else "réseau rétabli"; id = it.id }
        }
    }
    // Une télé vient d'être choisie : elle prend la suite, au même endroit.
    LaunchedEffect(tele.connecte) { if (tele.connecte && !UiMode.preview) {
        val p = player.currentPosition; retenir(); player.stop(); if (session != null) enregistreur?.finish(); session?.stop()
        val m = if (enregistrement != null) MediaTele(cible, enregistrement, titre, sous, affiche, false, null) else mediaTele(ctx, repo, when (cible) { is PlayerTarget.Live -> PlayerTarget.Live(id, cible.cat); is PlayerTarget.Vod -> PlayerTarget.Vod(id); is PlayerTarget.Episode -> PlayerTarget.Episode(sid, id); is PlayerTarget.Timeshift -> PlayerTarget.Timeshift(id, if (base > 0) (base + p / 1000) / 60 * 60 else cible.startSec, cible.durationMin) })
        if (m != null) Tele.envoyer(m, if (direct || cible is PlayerTarget.Timeshift) 0 else p); onExit()
    } }
    LaunchedEffect(player) { var garde = 0; while (true) { delay(500); pos = player.currentPosition.coerceAtLeast(0); duree = player.duration.coerceAtLeast(0); if (player.isPlaying && ++garde >= 120) { garde = 0; retenir() } } }
    LaunchedEffect(enLecture) { if (!enLecture) retenir() }
    LaunchedEffect(note) { if (note != null) { delay(3_000); note = null } }
    LaunchedEffect(tick, commandes, enLecture, vise) { if (commandes && enLecture && vise < 0 && !UiMode.preview) { delay(4_000); commandes = false } }
    LaunchedEffect(seul) { act?.barres(seul) }
    // minuterie : la même que sur la télé
    val finMinuterie by Minuterie.fin.collectAsState()
    LaunchedEffect(finMinuterie) { val r = Minuterie.reste(finMinuterie) ?: run { if (finMinuterie > 0) Minuterie.annuler(); return@LaunchedEffect }; if (r > 65_000) { delay(r - 60_000); note = "La lecture s'arrête dans une minute" }; delay((finMinuterie - System.currentTimeMillis()).coerceAtLeast(0)); Minuterie.annuler(); retenir(); if (Flottant.actif.value) act?.moveTaskToBack(true); onExit() }
    // appli quittée : la fenêtre flottante prend la suite ; fermée ou écran éteint, on s'arrête et le direct repart au retour
    val vie = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(vie) {
        // En pause derrière une autre appli : au bout d'une minute, la connexion est rendue et les téléchargements repartent.
        var repos: kotlinx.coroutines.Job? = null; var rendu = false; var garde = false
        val o = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_START) { repos?.cancel(); if (rendu) { rendu = false; scope.launch { StreamWatch.takeOver(proprio); dl?.bloquer(true); player.prepare() } } }
            if (e == Lifecycle.Event.ON_START) Controle.derriere(ctx, false)
            val fermee = android.os.SystemClock.elapsedRealtime() - Flottant.sortie < 1_500 && ctx.getSystemService(android.os.PowerManager::class.java)?.isInteractive != false
            // le son continue appli quittée ou écran éteint, sauf si l'on vient de fermer la fenêtre flottante
            if (e == Lifecycle.Event.ON_STOP && Controle.voulu(ctx) && !UiMode.preview && !fermee && player.playWhenReady && erreur == null && !fini) { retenir(); Controle.derriere(ctx, true) }
            else if (e == Lifecycle.Event.ON_STOP) { arrete = true; retenir(); if (direct && tampon && enregistreur?.live?.value != null) {
                // l'enregistrement continue derrière, seule la lecture s'arrête ; une fois fini, la connexion est rendue
                player.stop(); garde = true; repos = scope.launch { while (enregistreur.live.value != null) { if (session?.failed != null) enregistreur.finish(); delay(500) }; garde = false; session?.stop(); tampon = false; dl?.bloquer(false) }
            } else if (direct) { player.stop(); session?.stop(); tampon = false } else { player.pause(); if (!local) repos = scope.launch { delay(60_000); if (!Tele.enCours) { rendu = true; player.stop(); dl?.bloquer(false) } } } } else if (e == Lifecycle.Event.ON_START && arrete) { arrete = false; if (garde) { garde = false; auDirect() } else if (direct || enAttente) { enAttente = false; relance++ } } }
        vie.addObserver(o); onDispose { repos?.cancel(); vie.removeObserver(o) }
    }
    fun flotter() { runCatching { act?.enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(ratio).build()) } }
    LaunchedEffect(enLecture, ratio) { if (android.os.Build.VERSION.SDK_INT >= 31) runCatching { act?.setPictureInPictureParams(PictureInPictureParams.Builder().setAspectRatio(ratio).setAutoEnterEnabled(enLecture).build()) } }
    DisposableEffect(act) {
        val ca = act as? androidx.activity.ComponentActivity
        val f = androidx.core.util.Consumer<androidx.core.app.PictureInPictureModeChangedInfo> { if (Flottant.actif.value && !it.isInPictureInPictureMode) Flottant.sortie = android.os.SystemClock.elapsedRealtime(); Flottant.actif.value = it.isInPictureInPictureMode }
        ca?.addOnPictureInPictureModeChangedListener(f)
        onDispose { ca?.removeOnPictureInPictureModeChangedListener(f) }
    }
    // écran verrouillé, casque, montre : les mêmes commandes que dans l'appli
    val voisins = if (direct) voisines(catalog, (cible as PlayerTarget.Live).cat, repo) else emptyList()
    fun zap(n: Int) { val i = voisins.indexOfFirst { g -> g.variants.any { it.id == id } }; if (i >= 0 && voisins.size > 1) zapper(voisins[(i + n + voisins.size) % voisins.size].primary.id) }
    fun basculer(oui: Boolean) { if (!oui) player.pause() else if (direct && !tampon && !enLecture) relance++ else { if (fini) { player.seekTo(0); fini = false }; player.play() } }
    val zapIci by rememberUpdatedState<(Int) -> Unit> { zap(it) }; val basculeIci by rememberUpdatedState<(Boolean) -> Unit> { basculer(it) }; val suiteIci by rememberUpdatedState { suivant?.let { aller(it) } }; val sortieIci by rememberUpdatedState(onExit)
    if (!UiMode.preview) {
        DisposableEffect(direct, voisins.size > 1, suivant != null) { Controle.brancher(ctx, proprio, Controle.Commandes({ basculeIci(true) }, { basculeIci(false) }, if (direct && voisins.size > 1) ({ zapIci(-1) }) else if (!direct) ({ sauter(-10_000) }) else null, if (direct && voisins.size > 1) ({ zapIci(1) }) else if (suivant != null) ({ suiteIci(); Unit }) else null, if (direct || cible is PlayerTarget.Timeshift) null else ({ player.seekTo(it) }), { sortieIci() })); onDispose { } }
        DisposableEffect(Unit) { onDispose { Controle.lacher(ctx, proprio) } }
        LaunchedEffect(titre, sous, epg, enLecture, duree / 1000, id) { val t = System.currentTimeMillis() / 1000; val p = if (direct) epg.firstOrNull { t in it.start until it.stop } else null; Controle.montrer(ctx, p?.title ?: titre, if (direct) (if (p != null) titre else "En direct") else sous, enLecture, player.currentPosition.coerceAtLeast(0), duree) }
    }
    fun pleinEcran(oui: Boolean) {
        plein = oui; tick++
        if (minOf(conf.screenWidthDp, conf.screenHeightDp) < 600) act?.requestedOrientation = if (oui) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    }
    // déplié pendant le plein écran : le grand écran se tient dans le sens qu'on veut
    val deplie = minOf(conf.screenWidthDp, conf.screenHeightDp) >= 600
    LaunchedEffect(deplie) { if (deplie) act?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
    /** Fermer garde la lecture en petit, sauf si elle est finie ou en panne. */
    fun quitter() { if (onReduire != null && Lectures.voulu(ctx) && erreur == null && !fini) onReduire(true) else onExit() }
    LaunchedEffect(petit) { if (petit) { plein = false; verrou = false; feuille.spec = null; act?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED } else { commandes = true; tick++ } }
    // Un mini-lecteur oublié garderait la seule connexion de l'abonnement.
    LaunchedEffect(petit, enLecture, erreur, fini, rec == null) { if (!petit || enLecture || rec != null) return@LaunchedEffect
        if (fini) { if (suivant == null) { delay(4_000); onExit() } } else { delay(if (erreur != null) 120_000L else if (direct && tampon) 5_400_000L else 600_000L); onExit() } }
    BackHandler(!petit) { if (verrou) { verrou = false; commandes = true } else if (plein && !Flottant.actif.value) pleinEcran(false) else quitter() }

    // ---- les choix ----
    fun chercher() {
        val k = cle() ?: return; val c = SubsKey.get(ctx); if (c == null) { feuille.spec = MenuSpec("Sous-titres en ligne", "Il faut une clé OpenSubtitles, gratuite, à saisir dans Réglages.", listOf(MenuAction("Compris") {})); return }
        fun recharger() { retenir(); depart = player.currentPosition; relance++ }
        val e = episodes.firstOrNull { it.id == id }; val tm = if (e == null) catalog.vodGroupById[id]?.variants?.firstOrNull { it.tmdb > 0 }?.tmdb ?: 0 else catalog.seriesGroupById[sid]?.variants?.firstOrNull { it.tmdb > 0 }?.tmdb ?: 0; val api = OpenSubs(c)
        val deja = if (SousTitres.srt(ctx, k) == null) emptyList() else listOf(MenuAction("Avancer d'une demi-seconde", "Décalage : ${SousTitres.decalage(ctx, k) * 0.5f} s") { SousTitres.decaler(ctx, k, SousTitres.decalage(ctx, k) - 1); recharger() }, MenuAction("Retarder d'une demi-seconde") { SousTitres.decaler(ctx, k, SousTitres.decalage(ctx, k) + 1); recharger() }, MenuAction("Retirer les sous-titres ajoutés") { SousTitres.oter(ctx, k); recharger() })
        val attente = MenuSpec("Sous-titres français", "Recherche…", deja); feuille.spec = attente
        scope.launch { val l = runCatching { api.search(titre, e?.let { null } ?: catalog.vodGroupById[id]?.let { yearOf(it.title)?.toIntOrNull() }, tm, e?.let { it.season to it.number }, "fr") }; if (feuille.spec !== attente) return@launch
            feuille.spec = MenuSpec("Sous-titres français", l.exceptionOrNull()?.message ?: if (l.getOrNull().isNullOrEmpty()) "Aucun trouvé pour ce titre." else null, deja + l.getOrNull().orEmpty().take(30).map { x -> MenuAction(x.name, listOfNotNull("${fmtCount(x.downloads)} téléchargements", "sourds et malentendants".takeIf { x.hearing }, "traduction automatique".takeIf { x.machine }).joinToString(" · ")) {
                note = "Téléchargement des sous-titres…"; scope.launch { runCatching { api.download(x) }.onSuccess { t -> withContext(Dispatchers.IO) { SousTitres.poser(ctx, k, t) }; note = "Sous-titres ajoutés"; recharger() }.onFailure { note = it.message } } } }) }
    }
    fun options() {
        fun pisteMenu(type: Int, nom: String) = MenuSpec(nom, null, buildList {
            if (type == C.TRACK_TYPE_TEXT) add(MenuAction("Aucun") { player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(type, true).build() })
            for (g in pistes.groups) if (g.type == type) for (i in 0 until g.length) if (g.isTrackSupported(i)) { val f = g.getTrackFormat(i)
                val n = f.label ?: f.language?.takeIf { it != "und" }?.let { java.util.Locale(it).getDisplayLanguage(java.util.Locale.FRENCH).replaceFirstChar { c -> c.uppercase() } } ?: "Piste ${size + if (type == C.TRACK_TYPE_TEXT) 0 else 1}"
                add(MenuAction((if (g.isTrackSelected(i)) "✓  " else "") + n) { player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(type, false).setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, i)).build() }) }
        })
        val versions = when (cible) { is PlayerTarget.Live -> catalog.liveGroupById[id]?.variants?.let { liveOptions(catalog, it) }; is PlayerTarget.Vod -> catalog.vodGroupById[id]?.variants?.let { vodOptions(catalog, it) }; else -> null }.orEmpty()
        val son = pistes.groups.filter { it.type == C.TRACK_TYPE_AUDIO }.sumOf { it.length }; val textes = pistes.groups.filter { it.type == C.TRACK_TYPE_TEXT }.sumOf { it.length }
        feuille.spec = MenuSpec(titre, sous.ifBlank { null }, buildList {
            if (versions.size > 1) add(MenuAction(if (direct) "Qualité" else "Version", versions.firstOrNull { it.id == id }?.label) { feuille.spec = MenuSpec(if (direct) "Qualité" else "Version", null, versions.map { o -> MenuAction((if (o.id == id) "✓  " else "") + o.label, o.secondary) {
                val k = if (direct) catalog.liveGroupById[id]?.key else catalog.vodGroupById[id]?.key; if (k != null) scope.launch { repo.prefs.setQuality(if (direct) "live" else "vod", k, o.label) }
                if (o.id != id) { if (direct) zapper(o.id) else { retenir(); depart = player.currentPosition; id = o.id } } } }) })
            if (son > 1) add(MenuAction("Langue") { feuille.spec = pisteMenu(C.TRACK_TYPE_AUDIO, "Langue") })
            if (textes > 0) add(MenuAction("Sous-titres") { feuille.spec = pisteMenu(C.TRACK_TYPE_TEXT, "Sous-titres") })
            if (!direct) add(MenuAction("Vitesse", if (vitesse == 1f) "Normale" else "${vitesse.toString().removeSuffix(".0").replace('.', ',')}×") { feuille.spec = MenuSpec("Vitesse", null, listOf(0.75f, 1f, 1.25f, 1.5f, 2f).map { v -> MenuAction((if (v == vitesse) "✓  " else "") + if (v == 1f) "Normale" else "${v.toString().removeSuffix(".0").replace('.', ',')}×") { player.setPlaybackSpeed(v); vitesse = v } }) })
            if (cle() != null) add(MenuAction("Chercher des sous-titres", if (SousTitres.srt(ctx, cle()!!) != null) "Déjà ajoutés à ce titre" else "En français, sur OpenSubtitles") { chercher() })
            if (direct && tampon && enregistreur != null) { val x = rec
                if (x != null) add(MenuAction("Arrêter l'enregistrement", "Depuis ${hhmm(x.start / 1000)}" + if (x.until > 0) " · s'arrête à ${hhmm(x.until / 1000)}" else "") { enregistreur.finish(); note = "Enregistrement gardé dans Téléchargements" })
                else add(MenuAction("Enregistrer", "Continue même si tu quittes l'appli ou verrouilles le téléphone") {
                    droitNotif()
                    val nowS = System.currentTimeMillis() / 1000; val prog = epg.firstOrNull { nowS in it.start until it.stop }; val g = catalog.liveGroupById[id]
                    fun go(fin: Long) { note = enregistreur.start(prog?.title ?: titre, titre, affiche, g?.key ?: "#$id", fin) ?: "Enregistrement en cours" }
                    feuille.spec = MenuSpec("Enregistrer", prog?.title ?: titre, listOfNotNull(prog?.let { p -> MenuAction("Jusqu'à la fin de l'émission", "Vers ${hhmm(p.stop)}, plus 5 minutes") { go(p.stop * 1000 + 300_000) } }, MenuAction("Pendant 1 heure") { go((nowS + 3600) * 1000) }, MenuAction("Pendant 2 heures") { go((nowS + 7200) * 1000) }, MenuAction("Jusqu'à ce que j'arrête") { go(0) }))
                }) }
            add(MenuAction(if (remplir) "Image entière" else "Remplir l'écran") { remplir = !remplir })
            add(MenuAction("Minuterie", if (finMinuterie > 0) "Arrêt à ${hhmm(finMinuterie / 1000)}" else null) { feuille.spec = MenuSpec("Minuterie", null, Minuterie.CHOIX.map { n -> MenuAction("Arrêter dans $n min") { Minuterie.dans(n); note = "Arrêt à ${hhmm(System.currentTimeMillis() / 1000 + n * 60L)}" } } + listOfNotNull(if (finMinuterie > 0) MenuAction("Annuler l'arrêt") { Minuterie.annuler() } else null)) })
            val now = System.currentTimeMillis() / 1000; val p = epg.firstOrNull { now in it.start until it.stop }; val arch = if (direct) catalog.liveGroupById[id]?.variants?.firstOrNull { it.hasArchive } else null
            if (p != null && arch != null) add(MenuAction("Depuis le début", p.title) { onSwitch(PlayerTarget.Timeshift(arch.id, p.start, ((p.stop - p.start) / 60).toInt().coerceAtLeast(1))) })
            if (cible is PlayerTarget.Timeshift) add(MenuAction("Revenir au direct") { onSwitch(PlayerTarget.Live(id, CAT_ALL)) })
            if (onReduire != null) add(MenuAction("Arrêter la lecture", if (rec != null) "L'enregistrement continue" else null) { onExit() })
            if (seul) add(MenuAction("Verrouiller l'écran", "Les appuis ne font plus rien, sauf Retour") { verrou = true; commandes = false })
        })
    }

    // ---- l'image et ses commandes ----
    @Composable fun Video(m: Modifier) {
        var large by remember { mutableIntStateOf(1) }; var saut by remember { mutableIntStateOf(0) }
        LaunchedEffect(saut) { if (saut != 0) { delay(700); saut = 0 } }
        var niveau by remember { mutableStateOf<String?>(null) }; var glisse by remember { mutableFloatStateOf(0f) }; val zappe = direct && voisins.size > 1
        DisposableEffect(Unit) { onDispose { act?.window?.let { w -> w.attributes = w.attributes.apply { screenBrightness = -1f } } } }
        Box(m.background(Color.Black).onSizeChanged { large = it.width.coerceAtLeast(1) }) {
            if (!UiMode.preview) AndroidView({ c -> PlayerView(c).apply { useController = false; setShutterBackgroundColor(android.graphics.Color.BLACK); this.player = player } }, Modifier.fillMaxSize(), update = { it.keepScreenOn = enLecture || attend && erreur == null; it.resizeMode = if (remplir) AspectRatioFrameLayout.RESIZE_MODE_ZOOM else AspectRatioFrameLayout.RESIZE_MODE_FIT }, onRelease = { it.player = null })
            if (Flottant.actif.value) return@Box
            // au doigt : de côté pour changer de chaîne ; en plein écran, à gauche la luminosité, à droite le volume ; vers le bas pour réduire
            Box(Modifier.fillMaxSize().pointerInput(verrou, seul, zappe) { if (verrou) return@pointerInput
                var mode = 0; var sx = 0f; var sy = 0f; var gauche = false; var fin = 0f; val son = ctx.getSystemService(android.media.AudioManager::class.java)
                detectDragGestures(onDragStart = { o -> sx = 0f; sy = 0f; gauche = o.x < size.width / 2; mode = if (o.y < size.height * 0.08f || o.y > size.height * 0.84f) -1 else 0 }, onDragCancel = { niveau = null; glisse = 0f },
                    onDragEnd = { if (mode == 2 && kotlin.math.abs(sx) > size.width * 0.18f) zapIci(if (sx < 0) 1 else -1) else if (mode == 3 && sy > size.height * 0.3f) quitter(); niveau = null; glisse = 0f }) { c, d ->
                    sx += d.x; sy += d.y; if (mode < 0) return@detectDragGestures
                    if (mode == 0) { mode = if (kotlin.math.abs(sx) > kotlin.math.abs(sy)) (if (zappe) 2 else -1) else if (seul) 1 else if (sy > 0) 3 else -1
                        if (mode == 1) fin = if (gauche) act?.window?.attributes?.screenBrightness?.takeIf { it >= 0 } ?: runCatching { android.provider.Settings.System.getInt(ctx.contentResolver, android.provider.Settings.System.SCREEN_BRIGHTNESS) / 255f }.getOrDefault(0.5f) else son?.let { it.getStreamVolume(3).toFloat() / it.getStreamMaxVolume(3) } ?: 0f }
                    c.consume(); if (mode == 2) glisse = sx * 0.35f
                    if (mode == 1) { fin = (fin - d.y / (size.height * 0.75f)).coerceIn(0f, 1f); if (gauche) act?.window?.let { w -> w.attributes = w.attributes.apply { screenBrightness = fin.coerceAtLeast(0.02f) } } else son?.setStreamVolume(3, Math.round(fin * son.getStreamMaxVolume(3)), 0); niveau = (if (gauche) "Luminosité " else "Volume ") + "${Math.round(fin * 100)} %" }
                } }.pointerInput(verrou, direct, tampon) { detectTapGestures(onTap = { if (!verrou) { commandes = !commandes; tick++ } }, onDoubleTap = { o -> if (!verrou && (!direct || tampon)) { val s = if (o.x < large / 2) -1 else 1; saut = if (saut.compareTo(0) == s) saut + s else s; sauter(s * 10_000L); tick++ } }) })
            if (glisse != 0f) Box(Modifier.align(if (glisse > 0) Alignment.CenterStart else Alignment.CenterEnd).padding(horizontal = 26.dp).size(58.dp).graphicsLayer { alpha = (kotlin.math.abs(glisse) / 60f).coerceIn(0f, 1f) }.background(Color.Black.copy(alpha = 0.6f), CircleShape), contentAlignment = Alignment.Center) { Dessin(if (glisse > 0) Signe.PRECEDENT else Signe.SUIVANT, Craie, 20.dp) }
            niveau?.let { Box(Modifier.align(Alignment.TopCenter).padding(top = 58.dp).background(Color.Black.copy(alpha = 0.65f), CircleShape).padding(horizontal = 18.dp, vertical = 10.dp)) { Texte(it, taille = 15, gras = FontWeight.SemiBold) } }
            if (bandeau > 0 && !commandes && direct && erreur == null) { val n = System.currentTimeMillis() / 1000; Row(Modifier.align(Alignment.BottomStart).padding(14.dp).background(Color.Black.copy(alpha = 0.72f), RoundedCornerShape(18.dp)).padding(10.dp), verticalAlignment = Alignment.CenterVertically) { Logo(affiche, titre, Modifier.size(66.dp, 46.dp)); Column(Modifier.padding(horizontal = 12.dp).widthIn(max = 300.dp)) { Texte(titre, taille = 13, gras = FontWeight.SemiBold, couleur = Brume); Texte(epg.firstOrNull { n in it.start until it.stop }?.title ?: "En direct", taille = 16, gras = FontWeight.Bold) } } }
            if (saut != 0) Box(Modifier.align(if (saut < 0) Alignment.CenterStart else Alignment.CenterEnd).padding(horizontal = 40.dp).background(Color.Black.copy(alpha = 0.55f), CircleShape).padding(horizontal = 18.dp, vertical = 12.dp)) { Texte("${if (saut < 0) "−" else "+"}${kotlin.math.abs(saut) * 10} s", taille = 18, gras = FontWeight.Bold) }
            val e = erreur
            if (e != null) Column(Modifier.align(Alignment.Center).padding(horizontal = 40.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) { Texte(e, taille = 15, lignes = 4, centre = true); Bouton("Réessayer", principal = true) { essais = 0; erreur = null; relance++ } }
            else if (attend && !fini) Attente(Modifier.align(Alignment.Center))
            note?.let { Box(Modifier.align(Alignment.TopCenter).padding(top = 58.dp).background(Color.Black.copy(alpha = 0.65f), CircleShape).padding(horizontal = 16.dp, vertical = 9.dp)) { Texte(it, taille = 14) } }
            AnimatedVisibility(commandes && !verrou, enter = fadeIn(), exit = fadeOut()) {
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.72f), 0.32f to Color.Transparent, 0.62f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.78f))).then(if (seul) Modifier.windowInsetsPadding(WindowInsets.displayCutout) else Modifier)) {
                    Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Rond("Fermer", fond = Color.Black.copy(alpha = 0.35f), onClick = { if (plein) pleinEcran(false) else quitter() }) { Dessin(Signe.RETOUR, Craie, 16.dp) }
                        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) { Texte(titre, taille = 16, gras = FontWeight.Bold); val now = System.currentTimeMillis() / 1000; Texte(if (direct) epg.firstOrNull { now in it.start until it.stop }?.title ?: "En direct" else sous, taille = 13, couleur = Brume) }
                        BoutonTele(Color.Black.copy(alpha = 0.35f)); if (Tele.possible) Spacer(Modifier.width(8.dp))
                        Rond("Fenêtre flottante", fond = Color.Black.copy(alpha = 0.35f), onClick = { flotter() }) { Dessin(Signe.FENETRE, Craie, 18.dp) }
                        Spacer(Modifier.width(8.dp)); Rond("Options", fond = Color.Black.copy(alpha = 0.35f), onClick = { options() }) { Dessin(Signe.POINTS, Craie, 18.dp) }
                    }
                    if (e == null) Row(Modifier.align(Alignment.Center), horizontalArrangement = Arrangement.spacedBy(if (seul) 46.dp else 26.dp), verticalAlignment = Alignment.CenterVertically) {
                        val gs = voisins; val i = gs.indexOfFirst { g -> g.variants.any { it.id == id } }
                        if (direct && gs.size > 1 && i >= 0) Rond("Chaîne précédente", taille = 48.dp, fond = Color.Black.copy(alpha = 0.4f), onClick = { zapper(gs[(i - 1 + gs.size) % gs.size].primary.id) }) { Dessin(Signe.PRECEDENT, Craie, 18.dp) }
                        if (!direct) Rond("Reculer de 10 secondes", taille = 48.dp, fond = Color.Black.copy(alpha = 0.4f), onClick = { sauter(-10_000); tick++ }) { Texte("−10", taille = 14, gras = FontWeight.Bold) }
                        if (!attend || !player.playWhenReady) Rond(if (enLecture) "Pause" else "Lecture", taille = 66.dp, fond = Paille, onClick = { if (fini) { player.seekTo(0); fini = false }; if (player.playWhenReady && enLecture) player.pause() else if (direct && !enLecture && !tampon) relance++ else player.play(); tick++ }) { Dessin(if (enLecture) Signe.PAUSE else Signe.LECTURE, Nuit, 24.dp) } else Spacer(Modifier.size(66.dp))
                        if (!direct) Rond("Avancer de 10 secondes", taille = 48.dp, fond = Color.Black.copy(alpha = 0.4f), onClick = { sauter(10_000); tick++ }) { Texte("+10", taille = 14, gras = FontWeight.Bold) }
                        if (direct && gs.size > 1 && i >= 0) Rond("Chaîne suivante", taille = 48.dp, fond = Color.Black.copy(alpha = 0.4f), onClick = { zapper(gs[(i + 1) % gs.size].primary.id) }) { Dessin(Signe.SUIVANT, Craie, 18.dp) }
                    }
                    Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = 16.dp, end = 8.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (direct) { val now = System.currentTimeMillis() / 1000; val vu = now - retard / 1000; val p = epg.firstOrNull { vu in it.start until it.stop }; val loin = tampon && retard >= 10_000
                            if (rec != null) { Box(Modifier.size(9.dp).background(LucarneColors.Live, RoundedCornerShape(2.dp))); Texte("REC", Modifier.padding(start = 5.dp, end = 10.dp), taille = 12, gras = FontWeight.Bold) }
                            Row(Modifier.heightIn(min = 40.dp).touche(if (loin) "Revenir au direct" else "En direct") { if (loin) { auDirect(); tick++ } }, verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(8.dp).background(if (loin) Brume else LucarneColors.Live, CircleShape)); Texte(if (loin) "−" + msToClock(retard) else p?.let { hhmm(it.start) } ?: "En direct", Modifier.padding(horizontal = 9.dp), taille = 13, gras = if (loin) FontWeight.Bold else FontWeight.SemiBold) }
                            if (p != null) { val d = (p.stop - p.start).coerceAtLeast(1); val ici = (if (vise >= 0) vise / 1000 else vu) - p.start
                                if (tampon) Curseur(ici.toFloat() / d, Modifier.weight(1f), { vise = (p.start + (it * d).toLong()) * 1000 }) { val v = vise; vise = -1; if (v >= 0) allerDirect(v); tick++ } else Barre(ici.toFloat() / d, Modifier.weight(1f)); Texte(hhmm(p.stop), Modifier.padding(horizontal = 9.dp), taille = 13) } else Spacer(Modifier.weight(1f))
                        } else if (cible is PlayerTarget.Timeshift) {
                            val fin = cible.startSec + cible.durationMin * 60L; val total = (maxOf(fin, base + pos / 1000) - cible.startSec).coerceAtLeast(60); val ici = if (vise >= 0) vise / 1000 else base + pos / 1000
                            Texte(hhmm(ici), taille = 13, gras = FontWeight.SemiBold); Curseur((ici - cible.startSec).toFloat() / total, Modifier.weight(1f).padding(horizontal = 10.dp), { vise = (cible.startSec + (it * total).toLong()) * 1000 }) { val v = vise; vise = -1; if (v >= 0) allerReplay(v / 1000); tick++ }; Texte(hhmm(cible.startSec + total), taille = 13, gras = FontWeight.SemiBold)
                        } else {
                            val ici = if (vise >= 0) vise else pos
                            Texte(msToClock(ici), taille = 13, gras = FontWeight.SemiBold)
                            Curseur(if (duree > 0) ici.toFloat() / duree else 0f, Modifier.weight(1f).padding(horizontal = 10.dp), { vise = (it * duree).toLong() }) { if (vise >= 0) player.seekTo(vise); pos = maxOf(vise, 0); vise = -1; tick++ }
                            Texte("−" + msToClock((duree - ici).coerceAtLeast(0)), taille = 13, gras = FontWeight.SemiBold)
                        }
                        Box(Modifier.size(46.dp).touche(if (seul) "Réduire" else "Plein écran") { pleinEcran(!seul) }, contentAlignment = Alignment.Center) { Dessin(if (seul) Signe.REDUIRE else Signe.PLEIN, Craie, 17.dp) }
                    }
                }
            }
            val bas = if (commandes) 58.dp else 16.dp
            if (fini && suivant != null) Column(Modifier.align(Alignment.Center).background(LucarneColors.Panel, RoundedCornerShape(20.dp)).padding(18.dp).widthIn(max = 320.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Texte(if (enchaine) "Épisode suivant dans $compte s" else "Épisode suivant", taille = 13, couleur = Brume); Texte("S${suivant.season} E${suivant.number} · ${cleanEpisodeTitle(suivant.title)}", taille = 17, titre = true, lignes = 2)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Bouton("Lecture", principal = true, icone = Signe.LECTURE) { aller(suivant) }; Bouton("Rester ici") { fini = false; commandes = true } }
            } else if (finProche) Bouton("Épisode suivant", Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = bas), true, Signe.SUIVANT) { player.seekTo(duree - 1); aller(suivant!!) }
            else passage?.takeIf { it.kind != Passage.Kind.CREDITS }?.let { p -> Bouton(p.kind.label, Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = bas), true, Signe.AVANT) { p.end?.let { player.seekTo(it) } } }
        }
    }

    if (petit) Box(Modifier.fillMaxSize().padding(start = cote)) {
        val now = heure() - if (tampon) retard / 1000 else 0; val p = if (direct) epg.firstOrNull { now in it.start until it.stop } else null
        MiniLecteur(player, ratio.toFloat(), p?.title ?: titre, erreur?.substringBefore('.') ?: if (fini && suivant != null && enchaine) "Épisode suivant dans $compte s" else if (rec != null) "Enregistrement · $titre" else if (direct) (if (!enLecture && !attend) "Direct en pause" else if (p == null) "En direct" else titre) else sous, direct && erreur == null, 
            if (p != null) ((now - p.start).toFloat() / (p.stop - p.start).coerceAtLeast(1)).coerceIn(0f, 1f) else if (!direct) avanceMini else null, enLecture || attend && player.playWhenReady, attend && player.playWhenReady, erreur != null, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = bas),
            { if (erreur != null) { essais = 0; erreur = null; relance++ } else if (enLecture || attend && player.playWhenReady) player.pause() else if (direct && !tampon) relance++ else { if (fini) { player.seekTo(0); fini = false }; player.play() } }, { onExit() }) { onReduire?.invoke(false) }
    } else Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures {} }) { if (seul) Box(Modifier.fillMaxSize().background(Color.Black)) { Video(Modifier.fillMaxSize()) }
    else Column(Modifier.fillMaxSize().background(Nuit).statusBarsPadding()) {
        Video(Modifier.fillMaxWidth().aspectRatio(16f / 9f).heightIn(max = (conf.screenHeightDp * 0.62f).dp))
        if (direct) SuiteDirect(repo, catalog, (cible as PlayerTarget.Live).cat, id, titre, epg) { zapper(it) }
        else SuiteTitre(titre, sous, episodes, id, affiche) { aller(it) }
    } }
}

@Composable
private fun voisines(catalog: Repository.Catalog, cat: String, repo: Repository): List<LiveGroup> {
    val favs by repo.prefs.favLive.collectAsState(emptySet())
    return remember(catalog, cat, favs) { groupsFor(catalog, cat, favs).ifEmpty { catalog.liveGroups }.take(600) }
}

/** Sous la vidéo d'une chaîne : ce qui passe, puis les autres chaînes de la même catégorie. */
@Composable
private fun SuiteDirect(repo: Repository, catalog: Repository.Catalog, cat: String, id: Int, titre: String, epg: List<EpgEntry>, onZap: (Int) -> Unit) {
    val l = voisines(catalog, cat, repo); val t = heure(); val p = epg.firstOrNull { t in it.start until it.stop }; val apres = epg.firstOrNull { it.start > t }
    val etat = rememberLazyListState(); LaunchedEffect(l.size) { val i = l.indexOfFirst { g -> g.variants.any { it.id == id } }; if (i > 1) etat.scrollToItem(i) }
    LazyColumn(state = etat, contentPadding = PaddingValues(bottom = 20.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding())) {
        item { Column(Modifier.padding(horizontal = marge(), vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Texte(p?.title ?: titre, taille = 22, titre = true, lignes = 2)
            if (p != null) Texte("$titre  ·  ${hhmm(p.start)} – ${hhmm(p.stop)}", taille = 13, couleur = Brume)
            p?.description?.takeIf { it.isNotBlank() }?.let { Texte(it, taille = 14, gras = FontWeight.Normal, couleur = Craie.copy(alpha = 0.8f), lignes = 3) }
            apres?.let { Texte("À suivre ${hhmm(it.start)}  ${it.title}", taille = 13, couleur = LucarneColors.Accent2) }
        } }
        items(l, key = { it.key }) { g ->
            val ici = g.variants.any { it.id == id }; var e by remember(g.key) { mutableStateOf<List<EpgEntry>>(emptyList()) }
            LoadEffect(g.key) { if (!UiMode.preview) delay(300); e = runCatching { repo.epg(g.epgVariant.id) }.getOrDefault(emptyList()) }
            Row(Modifier.fillMaxWidth().touche(g.title) { if (!ici) onZap(g.primary.id) }.padding(horizontal = marge() - 8.dp).background(if (ici) Color.White.copy(alpha = 0.10f) else Color.Transparent, RoundedCornerShape(14.dp)).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Logo(g.icon, g.title, Modifier.size(64.dp, 44.dp)); Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) { Texte(g.title, taille = 12, gras = FontWeight.SemiBold, couleur = if (ici) Paille else Brume); Texte(e.firstOrNull { t in it.start until it.stop }?.title ?: "En direct", taille = 15, gras = FontWeight.SemiBold) }
            }
        }
    }
}

/** Sous un film : son titre ; sous un épisode : les épisodes de la saison. */
@Composable
private fun SuiteTitre(titre: String, sous: String, eps: List<Episode>, id: Int, affiche: String?, onEpisode: (Episode) -> Unit) {
    val ici = eps.firstOrNull { it.id == id }; val l = remember(eps, ici?.season) { eps.filter { it.season == ici?.season } }
    val etat = rememberLazyListState(); LaunchedEffect(l.size) { val i = l.indexOfFirst { it.id == id }; if (i > 0) etat.scrollToItem(i) }
    LazyColumn(state = etat, contentPadding = PaddingValues(bottom = 20.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding())) {
        item { Row(Modifier.padding(horizontal = marge(), vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) { Affiche(affiche, titre, Modifier.width(64.dp).aspectRatio(2f / 3f), 10.dp, nom = false); Column(Modifier.padding(start = 14.dp)) { Texte(titre, taille = 22, titre = true, lignes = 2); Texte(sous, taille = 14, couleur = Brume, lignes = 2) } } }
        items(l.distinctBy { it.id }, key = { it.id }) { e -> Row(Modifier.fillMaxWidth().touche(e.title) { if (e.id != id) onEpisode(e) }.padding(horizontal = marge() - 8.dp).background(if (e.id == id) Color.White.copy(alpha = 0.10f) else Color.Transparent, RoundedCornerShape(14.dp)).padding(horizontal = 12.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
            Texte("${e.number}", Modifier.width(34.dp), taille = 16, titre = true, couleur = Paille); Texte(cleanEpisodeTitle(e.title), Modifier.weight(1f), taille = 15, gras = FontWeight.SemiBold, lignes = 2); prettyDuration(e.duration)?.let { Texte(it, taille = 12, couleur = Brume) } } }
    }
}

/** La barre d'un film : on la touche ou on la glisse, le saut part quand on lâche. */
@Composable
fun Curseur(v: Float, modifier: Modifier, onChange: (Float) -> Unit, onFin: () -> Unit) {
    var w by remember { mutableIntStateOf(1) }; val fin by rememberUpdatedState(onFin); val change by rememberUpdatedState(onChange)
    Box(modifier.height(44.dp).onSizeChanged { w = it.width.coerceAtLeast(1) }
        .pointerInput(Unit) { detectTapGestures { change((it.x / w).coerceIn(0f, 1f)); fin() } }
        .pointerInput(Unit) { detectHorizontalDragGestures(onDragStart = { change((it.x / w).coerceIn(0f, 1f)) }, onDragEnd = { fin() }, onDragCancel = { fin() }) { c, _ -> change((c.position.x / w).coerceIn(0f, 1f)) } }, contentAlignment = Alignment.CenterStart) {
        Barre(v, Modifier.fillMaxWidth(), 5.dp)
        Box(Modifier.fillMaxWidth(v.coerceIn(0.02f, 1f)), contentAlignment = Alignment.CenterEnd) { Box(Modifier.size(15.dp).background(Paille, CircleShape)) }
    }
}
