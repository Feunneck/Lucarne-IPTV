package io.lucarne.tv.ui

import io.lucarne.tv.data.LiveSession
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import android.view.KeyEvent as AndroidKeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.datasource.DefaultHttpDataSource
import io.lucarne.tv.data.XtreamClient
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import io.lucarne.tv.data.EpgEntry
import io.lucarne.tv.data.Episode
import io.lucarne.tv.data.LiveChannel
import io.lucarne.tv.data.Repository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.Locale

sealed class PlayerTarget {
    data class Live(val id: Int, val cat: String) : PlayerTarget()
    data class Vod(val id: Int) : PlayerTarget()
    data class Episode(val seriesId: Int, val epId: Int) : PlayerTarget()
    data class Timeshift(val channelId: Int, val startSec: Long, val durationMin: Int) : PlayerTarget()
}

private data class TrackOption(val label: String, val group: Tracks.Group?, val index: Int)

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
/** [onSwitch] : remplace ce lecteur par une autre route (direct → replay de l'émission en cours, replay → retour au direct). */
fun PlayerScreen(repo: Repository, target: PlayerTarget, onSwitch: (String) -> Unit = {}, onExit: () -> Unit) {
    androidx.compose.runtime.DisposableEffect(Unit) { io.lucarne.tv.data.Playback.active++; onDispose { io.lucarne.tv.data.Playback.active-- } }
    val ctx = LocalContext.current
    var introTick by remember { mutableIntStateOf(0) }   // générique de l'épisode connu (arrière-plan, jamais bloquant)
    val catalog = repo.catalog
    val client = repo.client
    if (catalog == null || client == null) { CenterMessage("Catalogue non chargé"); return }
    val isLive = target is PlayerTarget.Live

    val flowOwner = remember { io.lucarne.tv.data.StreamWatch.Owner("lecteur") }
    val player = remember {
        ExoPlayer.Builder(ctx, LucarneRenderersFactory(ctx)
                .setExtensionRendererMode(modeSon(ctx))
                .setEnableDecoderFallback(true))
            // Replay : une adresse muette doit vite laisser la place à la suivante (5 s pour se connecter, 1 seule nouvelle tentative).
            // Avant : 3 nouvelles tentatives de 8 s par adresse, un vieux replay pouvait mettre ~1 min à démarrer (« ça charge puis plus rien »).
            .setMediaSourceFactory(DefaultMediaSourceFactory(androidx.media3.datasource.DefaultDataSource.Factory(ctx, DefaultHttpDataSource.Factory().setUserAgent(XtreamClient.USER_AGENT).setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(if (target is PlayerTarget.Timeshift) 5_000 else 8_000)
                .setTransferListener(io.lucarne.tv.data.StreamWatch.listener(flowOwner))))
                .setLoadErrorHandlingPolicy(androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy(if (target is PlayerTarget.Timeshift) 1 else 3)))
            .setLoadControl(androidx.media3.exoplayer.DefaultLoadControl.Builder()
                .setBufferDurationsMs(15_000, io.lucarne.tv.data.Boitier.profil.tamponMs, if (target is PlayerTarget.Live) 800 else 1_500, if (target is PlayerTarget.Live) 2_500 else 3_000)
                .setTargetBufferBytes(io.lucarne.tv.data.Boitier.profil.tampon shl 20)
                .setPrioritizeTimeOverSizeThresholds(false)
                // replay : 20 s gardées derrière la position, un recul de 10 s se fait sans requête au serveur
                // films et épisodes : 4 à 12 s gardées derrière (comptées dans la cible en octets : plus, un film 4K ne se chargerait plus), « « 10 s » ne refait plus de requête
                .setBackBuffer(if (target is PlayerTarget.Timeshift) 20_000 else if (target !is PlayerTarget.Live) io.lucarne.tv.data.Boitier.recul((target as? PlayerTarget.Vod)?.let { catalog.vodById[it.id]?.name }) else 0, true).build())
            .setSeekBackIncrementMs(10_000).setSeekForwardIncrementMs(10_000)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build().apply {
                playWhenReady = true
                // sous-titres : seulement si on les choisit (ou s'ils sont « forcés »), pas parce que le fichier les marque « par défaut »
                trackSelectionParameters = trackSelectionParameters.buildUpon().setIgnoredTextSelectionFlags(C.SELECTION_FLAG_DEFAULT).build()
            }
                .also { if (DEBUG_PLAYER) it.addAnalyticsListener(androidx.media3.exoplayer.util.EventLogger("LucarneExo")) }
                .also { p -> p.addAnalyticsListener(object : androidx.media3.exoplayer.analytics.AnalyticsListener {   // journal : images perdues (50 par 50), sans adresse ni identifiant
                    override fun onDroppedVideoFrames(t: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, count: Int, elapsedMs: Long) { android.util.Log.i("LucarneVideo", "images perdues=$count en $elapsedMs ms") }
                    override fun onVideoDecoderInitialized(t: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, name: String, initializedTimestampMs: Long, initializationDurationMs: Long) { android.util.Log.i("LucarneVideo", "décodeur=$name") }
                    override fun onVideoSizeChanged(t: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, v: androidx.media3.common.VideoSize) { android.util.Log.i("LucarneVideo", "taille=${v.width}x${v.height}") }
                }) }
    }
    // langue audio et sous-titres préférés : piste choisie dans un flux MULTI
    LaunchedEffect(player) {
        val a: String = repo.prefs.audioLang.first(); val s: String = repo.prefs.subLang.first()
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().apply {
            setPreferredAudioLanguage(when (a) { "fr" -> "fr"; "en" -> "en"; else -> null })
            when (s) {
                "fr", "en" -> setPreferredTextLanguage(s)
                "auto" -> setIgnoredTextSelectionFlags(0)   // les sous-titres que le fichier marque « par défaut »
                else -> {}                                   // aucun (sauf sous-titres forcés)
            }
        }.build()
    }

    // ---------- Pause et différé du direct ----------
    val livePause by repo.prefs.livePause.collectAsState(initial = true)
    val liveAutoPref by repo.prefs.liveAutoQuality.collectAsState(initial = true)
    val session = remember {
        if (!isLive || client.demo) null else {
            val dir = java.io.File(ctx.cacheDir, "direct")
            val free = runCatching { ctx.cacheDir.usableSpace }.getOrDefault(0L)
            val max = minOf(io.lucarne.tv.data.Boitier.profil.differe.toLong() shl 20, free * 4 / 10)
            if (max < 150L shl 20) null else LiveSession(dir, max, XtreamClient.USER_AGENT)
        }
    }
    // ---------- Enregistrement ----------
    val recordings = remember { (ctx.applicationContext as? io.lucarne.tv.LucarneApp)?.recordings }
    val recNow by (recordings?.live ?: remember { kotlinx.coroutines.flow.MutableStateFlow<io.lucarne.tv.data.Recordings.Live?>(null) }).collectAsState()
    DisposableEffect(session) {
        session?.tap = recordings?.let { r -> { b, n -> r.write(b, n) } }
        onDispose { session?.tap = null; if (recordings?.finish() == true) android.widget.Toast.makeText(ctx, "Enregistrement gardé : il est sur l'accueil.", android.widget.Toast.LENGTH_LONG).show() }
    }
    LaunchedEffect(recNow) { if (recNow == null) { delay(300); recordings?.note?.let { android.widget.Toast.makeText(ctx, it, android.widget.Toast.LENGTH_LONG).show(); recordings.note = null } } }
    var restartTick by remember { mutableIntStateOf(0) }
    /** La 1re image est-elle affichée ? Avant : couche d'attente (PreRoll). Une chaîne radio n'en a pas : « en lecture » suffit. */
    var firstFrame by remember { mutableStateOf(false) }
    val openedAt = remember { android.os.SystemClock.elapsedRealtime() }
    var loadStat by remember { mutableStateOf<String?>(null) }   // « Ouvert en 0,6 s · 1080p H264 » sous le titre de la barre des films (idée Stremio : statistiques de chargement)
    var frameLogged by remember { mutableStateOf(false) }   // retour de l'arrière-plan : relancer le direct
    var tsActive by remember { mutableStateOf(false) }     // lecture depuis la mémoire tampon
    var srcStart by remember { mutableLongStateOf(0L) }    // heure de réception du début de la source en cours
    var liveDelay by remember { mutableLongStateOf(0L) }   // retard sur le direct (ms)
    // le spectateur a-t-il choisi de rester en différé (pause, recul) ? sinon, après une coupure du réseau, on revient seul au direct
    val shiftIntent = remember { booleanArrayOf(false) }
    var liveWindow by remember { mutableLongStateOf(0L) }  // durée gardée (ms)
    var pendingSeek by remember { mutableLongStateOf(0L) } // appuis ⏪ ⏩ cumulés, appliqués d'un coup
    var seekTick by remember { mutableIntStateOf(0) }

    // ---------- Qualité automatique du direct ----------
    var autoQuality by remember { mutableStateOf(true) }   // coupé dès qu'on choisit une qualité à la main
    /** Qualité choisie pour cette chaîne = plafond : l'automatique peut descendre en dessous si le réseau faiblit, puis remonte jusqu'à elle, jamais au-dessus. -1 = pas de plafond. */
    var capId by remember { mutableIntStateOf(-1) }
    var abrNote by remember { mutableStateOf<String?>(null) }
    val abr = remember { io.lucarne.tv.data.AutoQuality(System.currentTimeMillis()) }   // décisions de la qualité automatique (classe testée)

    var playing by remember { mutableStateOf(true) }
    var buffering by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var triedTsFallback by remember { mutableStateOf(false) }
    // direct : Gauche / Droite ne zappent plus tout de suite ; elles montrent la chaîne
    // précédente / suivante (flèche dans le bandeau + bulle), OK pour y aller. 0 = rien, -1 = précédente, +2 = 2e suivante…
    var zapPeek by remember { mutableIntStateOf(0) }
    var zapT0 by remember { mutableLongStateOf(0L) }
    var peekTick by remember { mutableIntStateOf(0) }
    var overlayPx by remember { mutableIntStateOf(0) }
    var vodTarget by remember { mutableLongStateOf(-1L) }   // saut demandé, pas encore effectué (films / épisodes)
    var vodSeekTick by remember { mutableIntStateOf(0) }
    var vodBurst by remember { mutableIntStateOf(0) }
    var vodBurstDir by remember { mutableIntStateOf(0) }   // hauteur du bandeau du direct (place de la bulle de zapping)
    // coupure du direct : reconnexion automatique (2, 4 puis 8 s) avant d'afficher une erreur
    var retries by remember { mutableIntStateOf(0) }
    var reconnectNote by remember { mutableStateOf<String?>(null) }
    val replayQueue = remember { mutableListOf<Pair<Int, Int>>() }   // replay : (qualité, forme d'adresse) de secours
    var replayNote by remember { mutableStateOf<String?>(null) }   // affiché sous « Chargement… » quand on passe à une adresse de secours
    val scope = rememberCoroutineScope()   // replay : adresses de secours restantes
    // ---------- Replay continu : la chaîne en tranches successives, au-delà de la fin annoncée ----------
    val tl = remember { (target as? PlayerTarget.Timeshift)?.let { io.lucarne.tv.data.ReplayTimeline(it.startSec, it.durationMin) } }
    var tsId by remember { mutableIntStateOf((target as? PlayerTarget.Timeshift)?.channelId ?: -1) }   // qualité de la chaîne qui a répondu
    var tsForm by remember { mutableIntStateOf(1) }          // forme d'adresse qui a répondu (0 HLS, 1 TS, 2 php)
    var lastGoodAbs by remember { mutableLongStateOf(-1L) }  // dernière heure (ms) lue sans problème : point de repli
    var guardTick by remember { mutableIntStateOf(0) }       // saut ou relance en cours : surveillance de 5 s
    var guardRestoring by remember { mutableStateOf(false) }
    var tsNote by remember { mutableStateOf<String?>(null) } // message court (repli, rattrapage du direct)
    var tsAbs by remember { mutableLongStateOf(0L) }         // heure (ms) de l'image affichée
    var tsPending by remember { mutableLongStateOf(-1L) }    // cible d'un saut en cours (ms), pour cumuler les appuis
    var endAsked by remember { mutableStateOf(false) }       // « Émission terminée ? » déjà proposé pour cette émission
    var endPrompt by remember { mutableStateOf(false) }
    var tsEpg by remember { mutableStateOf<List<EpgEntry>>(emptyList()) }
    var tsSeekTick by remember { mutableIntStateOf(0) }
    var seekAt by remember { mutableLongStateOf(0L) }
    var skipTo by remember { mutableLongStateOf(0L) }        // après une relance : position (ms) à atteindre dans la mémoire
    var skipPlay by remember { mutableStateOf(true) }
    var skipTick by remember { mutableIntStateOf(0) }
    var skipDoneAt by remember { mutableLongStateOf(0L) }
    var stallSince by remember { mutableLongStateOf(0L) }
    var frozenAbs by remember { mutableLongStateOf(0L) }     // surveillance de l'image figée
    var frozeAt by remember { mutableLongStateOf(0L) }
    var contigStartAbs by remember { mutableLongStateOf(0L) } // début de la lecture continue en cours (limite de la mémoire arrière)
    var tracks by remember { mutableStateOf<Tracks>(Tracks.EMPTY) }
    var subAuto by remember { mutableStateOf(false) }
    var title by remember { mutableStateOf("") }
    var subtitle by remember { mutableStateOf("") }
    var poster by remember { mutableStateOf<String?>(null) }

    val favs by repo.prefs.favLive.collectAsState(initial = emptySet())
    val useTs by repo.prefs.useTs.collectAsState(initial = false)
    val autoNext by repo.prefs.autoNext.collectAsState(initial = true)
    val aspectPref by repo.prefs.aspect.collectAsState(initial = 0)
    var aspect by remember { mutableIntStateOf(0) }
    LaunchedEffect(aspectPref) { aspect = aspectPref }

    // ---------- Direct ----------
    val zapFavs by repo.prefs.zapFavs.collectAsState(initial = false)
    val zapList = remember(catalog, favs, zapFavs) {
        if (target !is PlayerTarget.Live) emptyList()
        // Réglages › « Flèches et bandeau : mes favoris » (s'il y en a) ; sinon la catégorie d'où l'on vient
        else if (zapFavs && favs.isNotEmpty()) channelsFor(catalog, CAT_FAV, favs)
        else channelsFor(catalog, target.cat, favs).ifEmpty { catalog.live }
    }
    var liveId by rememberSaveable { mutableIntStateOf((target as? PlayerTarget.Live)?.id ?: -1) }
    val channel = catalog.liveById[liveId]
    var epg by remember(liveId) { mutableStateOf<List<EpgEntry>>(emptyList()) }

    // ---------- Séries ----------
    var epId by rememberSaveable { mutableIntStateOf((target as? PlayerTarget.Episode)?.epId ?: -1) }
    var serId by rememberSaveable { mutableIntStateOf((target as? PlayerTarget.Episode)?.seriesId ?: -1) }   // version de la série en cours (change avec le choix de qualité)
    LaunchedEffect(epId) { firstFrame = false }   // épisode suivant : couche d'attente jusqu'à sa 1re image
    var vodId by rememberSaveable { mutableIntStateOf((target as? PlayerTarget.Vod)?.id ?: -1) }
    var vodSwitchAt by remember { mutableLongStateOf(-1L) }   // position gardée quand on change de qualité
    var episodes by remember { mutableStateOf<List<Episode>>(emptyList()) }
    var upNext by remember { mutableStateOf<Episode?>(null) }
    var upNextAuto by remember { mutableStateOf(false) }   // épisode suivant proposé avec un décompte (comme LumenTV)
    var upNextEarly by remember { mutableStateOf(false) }   // carte montrée avant la fin (30 s), pas celle de la fin du fichier
    var upNextDismissed by remember { mutableIntStateOf(-1) }    // « Rester ici » sur cet épisode : on ne le repropose plus

    var subsOpen by remember { mutableStateOf(false) }
    // ---------- Overlays ----------
    var overlayTick by remember { mutableIntStateOf(0) }
    var overlayVisible by remember { mutableStateOf(true) }
    var listVisible by remember { mutableStateOf(false) }
    var optionsVisible by remember { mutableStateOf(false) }
    var pastOpen by remember { mutableStateOf(false) }   // Options → « Émissions passées » : liste des replays au choix
    var pastList by remember { mutableStateOf<List<EpgEntry>?>(null) }
    val rootFocus = remember { FocusRequester() }
    val panelFocus = remember { FocusRequester() }
    LaunchedEffect(overlayTick) { overlayVisible = true; delay(if (isLive) 4000 else 5000); if (playing || isLive) overlayVisible = false }
    /** Barre de lecture (films, épisodes, replays) à l'écran : affichée par une touche, ou toujours en pause. */
    val barShown = overlayVisible || (!playing && !buffering)
    var miniTick by remember { mutableIntStateOf(0) }
    var miniShown by remember { mutableStateOf(false) }
    LaunchedEffect(miniTick) { if (miniTick > 0) { miniShown = true; delay(2000); miniShown = false } }

    // calculée à chaque appel : les rappels créés au début de la lecture (sortie, minuterie) doivent viser l'épisode EN COURS,
    // pas le premier (sinon, après un enchaînement, la position de l'épisode 6 s'enregistrait sous l'épisode 5)
    var playingKey by remember { mutableStateOf<String?>(null) }
    fun resumeKey(): String? = when (target) {
        is PlayerTarget.Vod -> "vod:$vodId"
        is PlayerTarget.Episode -> "ep:$serId:$epId"
        else -> null
    }

    /** Sous-titres cherchés sur OpenSubtitles pour ce titre : (clé de reprise, fichier SRT). */
    var subFile by remember { mutableStateOf<Pair<String, java.io.File>?>(null) }
    /** Décalage (demi-secondes) du fichier trouvé : + les retarde, − les avance. */
    var subShift by remember { mutableIntStateOf(0) }
    var lastUrl by remember { mutableStateOf("") }
    fun play(url: String, startMs: Long = 0L) {
        error = null; buffering = true; lastUrl = url
        val sub = subFile?.takeIf { it.first == resumeKey() }?.second?.let { f ->
            if (subShift == 0) f else runCatching { java.io.File(ctx.cacheDir, "decale-$subShift.srt").apply { writeText(io.lucarne.tv.data.SrtShift.shift(f.readText(), subShift * 500L)) } }.getOrDefault(f) }
        val item = if (sub == null) client.media(url).build() else client.media(url).setSubtitleConfigurations(listOf(MediaItem.SubtitleConfiguration.Builder(android.net.Uri.fromFile(sub))
            .setMimeType(androidx.media3.common.MimeTypes.APPLICATION_SUBRIP).setLanguage("fr").setLabel("OpenSubtitles").setId(SUB_ID).build())).build()
        player.setMediaItem(item, if (startMs > 0) startMs else C.TIME_UNSET)
        player.prepare(); player.play()
    }

    // le décalage s'applique une fois réglé, pas à chaque appui (la lecture repart au même endroit)
    var subApplied by remember { mutableIntStateOf(0) }
    LaunchedEffect(subShift, subFile) {
        if (subFile?.first != resumeKey()) return@LaunchedEffect
        delay(800)
        if (subShift != subApplied) { subApplied = subShift; subAuto = true; play(lastUrl, player.currentPosition) }
    }
    // le fichier trouvé est choisi dès que le lecteur le connaît
    LaunchedEffect(tracks, subFile) {
        if (subFile?.first != resumeKey()) return@LaunchedEffect
        for (g in tracks.groups) if (g.type == C.TRACK_TYPE_TEXT) for (i in 0 until g.length) if (g.getTrackFormat(i).id?.endsWith(SUB_ID) == true && subAuto) {
            subAuto = false
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, i)).build()
        }
    }

    fun playBuffer(offset: Long, start: Boolean = true) {
        val sess = session ?: return
        error = null; buffering = true; abr.onSourceLoaded()
        srcStart = sess.buffer.timeAt(offset)
        player.setMediaSource(sess.source(offset, "$liveId"))
        player.prepare()
        if (start) player.play() else player.pause()   // reculer pendant une pause reste en pause
    }

    /** Déplacement dans la mémoire tampon : [deltaMs] négatif = en arrière. Près du direct, on rejoint le direct. */
    fun applyLiveSeek(deltaMs: Long) {
        val sess = session ?: return
        if (deltaMs < 0) shiftIntent[0] = true
        val now = System.currentTimeMillis()
        val cur = srcStart + player.currentPosition
        val t = cur + deltaMs
        val oldest = sess.buffer.oldestTime() + 1_000
        val keep = player.playWhenReady
        if (t >= now - 10_000) { shiftIntent[0] = false; playBuffer(sess.buffer.offsetAt(now - 3_000)) }   // retour au direct (et la lecture reprend)
        else playBuffer(sess.buffer.offsetAt(maxOf(t, oldest)), start = keep)
    }
    // jamais avant le dernier point de reprise : juste après une coupure, « maintenant − 3 s » tombe dans le vide et ramènerait
    // la lecture sur les dernières données d'avant la coupure (rupture, blocage)
    fun goLive() { val sess = session ?: return; shiftIntent[0] = false; playBuffer(maxOf(sess.gaps.maxOrNull() ?: 0L, sess.buffer.offsetAt(System.currentTimeMillis() - 3_000))) }

    // ---------- Replay continu ----------
    fun tsUrl(s: io.lucarne.tv.data.ReplayTimeline.Seg) = client.timeshiftForm(tsForm, tsId, s.baseSec, s.lenMin)
    /** (Re)lance la liste de lecture du replay à l'heure [absMs] : la tranche qui la contient, puis la suivante d'avance. */
    fun startReplayList(absMs: Long, start: Boolean = true) {
        val t = tl ?: return
        val nowS = System.currentTimeMillis() / 1000
        val at = absMs.coerceAtMost((nowS - io.lucarne.tv.data.ReplayTimeline.LIVE_GAP_SEC) * 1000)
        // plus de 40 s après le début de la minute : on part de la minute suivante (rattraper 40 s et plus dans la mémoire
        // prend trop de temps) ; sinon de la minute, puis avance dans la mémoire
        val atMin = io.lucarne.tv.data.ReplayTimeline.floorMin(at / 1000) * 1000
        val seg = t.startAt((if (at - atMin > 40_000) atMin + 60_000 else at) / 1000, nowS)
        val items = arrayListOf(MediaItem.fromUri(tsUrl(seg)))
        error = null; buffering = true
        tsAbs = at
        val off = (at - seg.baseSec * 1000).coerceAtLeast(0)
        contigStartAbs = seg.baseSec * 1000
        player.setMediaItems(items, 0, 0)
        player.prepare()
        if (off > 1_500) { skipTo = off; skipPlay = start; player.pause(); skipTick++ }
        else { skipTo = 0; if (start) player.play() else player.pause() }
        guardTick++
        runCatching { android.util.Log.i("Lucarne", "Replay : lecture depuis ${hhmm(at / 1000)}, ${items.size} tranche(s)") }
    }
    fun replayFrom(absMs: Long) = startReplayList(absMs, start = if (skipTo > 0) skipPlay else player.playWhenReady || lastGoodAbs < 0)
    /** Repli : un saut ou une relance n'a pas répondu en 5 s → retour à la dernière position qui marchait. */
    fun restoreReplay() {
        val back = lastGoodAbs.takeIf { it > 0 } ?: return
        guardRestoring = true
        tsPending = -1L
        tsNote = "Ce passage ne répond pas : retour à ${hhmm(back / 1000)}"
        startReplayList(back, start = true)
    }
    /** Avance / recul dans le replay, partout (y compris après la fin annoncée). Les appuis rapprochés se cumulent. */
    fun replaySeek(deltaMs: Long) {
        val t = tl ?: return
        val from = if (tsPending > 0) tsPending else tsAbs
        val nowMs = System.currentTimeMillis()
        // jusqu'à 15 min avant le début annoncé : une émission commence parfois plus tôt que l'heure du guide
        val minAbs = (t.progStartSec - EARLY_MAX_SEC) * 1000
        val maxAbs = nowMs - io.lucarne.tv.data.ReplayTimeline.LIVE_GAP_SEC * 1000
        val to = (from + deltaMs).coerceIn(minAbs, maxOf(minAbs, maxAbs))
        tsPending = to; tsAbs = to
        guardRestoring = false
        tsSeekTick++; overlayTick++
    }
    /** Saut effectif, 450 ms après le dernier appui (une seule requête au serveur pour une rafale d'appuis). */
    fun applyReplaySeek() {
        val t = tl ?: return
        val to = tsPending.takeIf { it > 0 } ?: return
        seekAt = android.os.SystemClock.elapsedRealtime()
        val idx = player.currentMediaItemIndex
        val cur = t.absMs(idx, player.currentPosition.coerceAtLeast(0))
        val ahead = (player.bufferedPosition - player.currentPosition).coerceAtLeast(0)
        val backMin = maxOf(contigStartAbs, cur - 18_000)
        val loc = t.locate(to)
        // dans ce qui est en mémoire (20 s derrière, jusqu'à 30 s devant) : saut instantané, sans requête ;
        // ailleurs : relance à la minute visée (≈ 3 s), puis avance dans la mémoire jusqu'à la seconde visée
        val inMem = loc != null && loc.first == idx && to >= backMin && to <= cur + ahead - 500
        if (inMem) { player.seekTo(loc!!.first, loc.second); guardTick++ } else replayFrom(to)
        runCatching { android.util.Log.i("Lucarne", "Replay : saut vers ${hhmmss(to)} ${if (inMem) "(en mémoire)" else "(relance à la minute)"}, mémoire ${(cur - backMin) / 1000} s derrière, ${ahead / 1000} s devant") }
    }

    DisposableEffect(Unit) {
        flowOwner.stopper = { player.stop(); session?.stop() }   // appelé par un autre lecteur qui prend la main
        io.lucarne.tv.data.StreamWatch.register(flowOwner)
        onDispose { io.lucarne.tv.data.StreamWatch.unregister(flowOwner) }
    }

    LaunchedEffect(liveId, epId, serId, vodId, useTs, livePause, restartTick) {
        // un seul flux à la fois : l'aperçu du Direct, ou le lecteur qui s'efface (passage direct ↔ replay), est coupé
        // et ses connexions fermées avant que celui-ci se connecte
        session?.owner = flowOwner
        io.lucarne.tv.data.StreamWatch.takeOver(flowOwner)
        when (target) {
            is PlayerTarget.Live -> {
                // chaîne disparue du catalogue (lien ancien, fournisseur qui a renuméroté) : message clair au lieu d'un
                // « Chargement… » sans fin
                if (channel == null) { error = "Chaîne introuvable : elle n'existe plus chez ton fournisseur, ou le catalogue a changé."; return@LaunchedEffect }
                triedTsFallback = useTs
                title = channel.name
                val sess = session
                // autre chaîne : ce qui était enregistré est gardé, rien de la nouvelle ne s'y ajoute (une autre qualité de la même chaîne, si)
                recordings?.live?.value?.let { if (it.key != (catalog.liveGroupById[liveId]?.key ?: "#$liveId")) recordings.finish() }
                if (livePause && sess != null && client.tamponnable(liveId)) {
                    // une seule connexion : la chaîne s'écrit sur l'appareil, le lecteur la lit de là
                    buffering = true
                    zapT0 = System.currentTimeMillis()
                    shiftIntent[0] = false   // autre chaîne : on repart au direct
                    // l'ancienne chaîne ne lit plus la mémoire tampon (dossier repris par la nouvelle) : arrêt avant le nouvel enregistrement
                    player.stop(); tsActive = false
                    sess.start(client.liveUrlTs(liveId))
                    var firstByte = 0L
                    val ok = kotlinx.coroutines.withTimeoutOrNull(9_000) {
                        while (sess.buffer.writeOffset < ZAP_START_BYTES && sess.failed == null) {
                            if (firstByte == 0L && sess.buffer.writeOffset > 0) firstByte = System.currentTimeMillis() - zapT0
                            delay(20)
                        }
                        sess.failed == null
                    } == true
                    runCatching { android.util.Log.i("Lucarne", "temps : zapping, 1er octet ${firstByte} ms, seuil ${System.currentTimeMillis() - zapT0} ms") }
                    if (ok) { tsActive = true; playBuffer(0) }
                    else { sess.stop(); tsActive = false; play(if (useTs) client.liveUrlTs(liveId) else client.liveUrl(liveId)) }
                } else {
                    tsActive = false
                    play(if (useTs) client.liveUrlTs(liveId) else client.liveUrl(liveId))
                }
                // une fois la chaîne installée : en zappant vite, le fichier des réglages n'est plus réécrit à chaque chaîne
                launch { delay(2_500); repo.prefs.setLastLive(liveId, catalog.liveGroupById[liveId]?.title ?: channel.name, catalog.liveGroupById[liveId]?.icon ?: channel.icon) }
                overlayTick++
                epg = repo.epg(catalog.liveGroupById[liveId]?.epgVariant?.id ?: liveId)
            }
            is PlayerTarget.Timeshift -> {
                val ch = catalog.liveById[target.channelId]
                title = catalog.liveGroupById[target.channelId]?.title ?: ch?.name ?: "Replay"
                tsEpg = repo.fullEpg(target.channelId).ifEmpty { repo.epg(target.channelId) }
                val prog = tsEpg.firstOrNull { it.start == target.startSec }
                subtitle = "↺ Replay · ${prog?.title ?: dateFr(target.startSec)} · depuis ${hhmm(target.startSec)}"
                triedTsFallback = true
                // relance (Réessayer, retour de l'arrière-plan) : on repart de la dernière position lue, adresse déjà connue
                if (lastGoodAbs > 0 && tsId > 0) { replayFrom(lastGoodAbs); overlayTick++; return@LaunchedEffect }
                // 1re tranche : jusqu'à la fin annoncée + 30 min (les émissions débordent souvent)
                val seg0 = tl!!.startAt(target.startSec, System.currentTimeMillis() / 1000)
                // la chaîne demandée d'abord, puis ses autres qualités qui ont un replay
                val others = catalog.liveGroupById[target.channelId]?.variants.orEmpty().filter { it.id != target.channelId && it.hasArchive }.map { it.id }
                replayQueue.clear()
                // par chaîne : HLS, TS, timeshift.php ; la forme qui a marché la dernière fois passe en tête (ce serveur ne
                // répond jamais en HLS : 2,5 s perdues à chaque replay quand on la sondait d'abord)
                val kind = repo.prefs.replayKind().coerceIn(0, 2)
                val ids = listOf(target.channelId) + others
                val cands = client.timeshiftCandidates(ids, seg0.baseSec, seg0.lenMin)
                    .chunked(3).flatMap { t -> if (t.size == 3) listOf(t[kind]) + t.filterIndexed { i, _ -> i != kind } else t }
                val kindOf = { i: Int -> (i % 3).let { if (it == 0) kind else if (it <= kind) it - 1 else it } }
                // sondage en parallèle (par lots de 3) : on lit la première adresse qui répond, pas l'une après l'autre
                replayNote = "Recherche de la meilleure source…"
                error = null; buffering = true
                val slow = scope.launch { delay(4_000); replayNote = "Le serveur de replay est lent…" }
                val t0 = System.currentTimeMillis()
                // une sonde à la fois (abonnement à 1 connexion : jamais deux requêtes de flux ensemble), délai court
                val best = io.lucarne.tv.data.ReplayProbe.pick(cands, parallel = 1, timeoutMs = 2_500) { client.probe(it) }
                slow.cancel()
                android.util.Log.i("Lucarne", "Replay : source ${if (best >= 0) best + 1 else "aucune"} / ${cands.size} en ${System.currentTimeMillis() - t0} ms")
                if (best < 0) { replayNote = null; error = "Ce replay ne répond pas pour le moment. Le serveur est peut-être surchargé : réessaie dans un instant."; return@LaunchedEffect }
                replayNote = null
                kindOf(best).let { if (it != kind) repo.prefs.setReplayKind(it) }
                // si la lecture échoue quand même (liste valide mais morceaux absents…), les autres adresses restent en secours
                replayQueue.addAll(cands.indices.filter { it != best }.map { ids[it / 3] to kindOf(it) })
                tsId = ids[best / 3]; tsForm = kindOf(best)
                startReplayList(target.startSec * 1000L)
                overlayTick++
            }
            is PlayerTarget.Vod -> {
                val v = catalog.vodById[vodId] ?: run { error = "Film introuvable : il n'existe plus chez ton fournisseur, ou le catalogue a changé."; return@LaunchedEffect }
                title = catalog.vodGroupById[v.id]?.title ?: v.name
                poster = catalog.vodGroupById[v.id]?.icon ?: v.icon
                subtitle = catalog.vodLabel(v)
                val start = if (vodSwitchAt >= 0) vodSwitchAt else repo.prefs.getPosition(resumeKey()!!).let { if (it > 15_000) it - 5_000 else it }   // reprise : 5 s avant, pour reprendre le fil
                vodSwitchAt = -1L
                playingKey = resumeKey()
                play(client.vodUrl(v.id, v.ext), start)
                overlayTick++
            }
            is PlayerTarget.Episode -> {
                val info = repo.seriesInfo(serId)
                if (episodes.isEmpty()) episodes = info?.seasons?.entries?.sortedBy { it.key }?.flatMap { it.value }.orEmpty()
                val ep = episodes.firstOrNull { it.id == epId } ?: run { error = "Épisode introuvable"; return@LaunchedEffect }
                title = catalog.seriesGroupById[serId]?.title ?: catalog.seriesById[serId]?.name ?: ""
                poster = catalog.seriesGroupById[serId]?.cover ?: catalog.seriesById[serId]?.cover
                subtitle = "S${ep.season} E${ep.number} · ${cleanEpisodeTitle(ep.title)}"
                val start = if (vodSwitchAt >= 0) vodSwitchAt else repo.prefs.getPosition("ep:$serId:${ep.id}").let { if (it > 15_000) it - 5_000 else it }
                vodSwitchAt = -1L   // (5 s avant la reprise) ; lu avant : l'ancien fichier reste chargé pendant cette lecture
                playingKey = "ep:$serId:${ep.id}"
                play(client.seriesUrl(ep.id, ep.ext), start)
                overlayTick++
            }
        }
    }

    fun introEpOf(id: Int) = episodes.firstOrNull { it.id == id }?.let { e ->
        io.lucarne.tv.data.IntroSkip.all(catalog.seriesGroupById[serId]?.variants?.firstOrNull { it.tmdb > 0 }?.tmdb ?: 0, e.season, e.number) }
    // « Épisode suivant » avant la fin du fichier : 30 s avant la fin réelle ; durée inconnue :
    // pas de carte avant la fin (voir [UpNextRule]). Retour en arrière avant le seuil : la carte se cache.
    LaunchedEffect(epId, autoNext) {
        if (target !is PlayerTarget.Episode) return@LaunchedEffect
        while (true) {
            delay(1000)
            if (resumeKey() != playingKey) continue   // nouvel épisode pas encore chargé : position de l'ancien fichier
            val dur = player.duration; val pos = player.currentPosition
            // dès le début du générique de fin quand il est connu, sinon 30 s avant la fin
            val inCredits = dur > 0 && introEpOf(epId)?.let { io.lucarne.tv.data.IntroSkip.at(pos, it, dur) }?.kind == io.lucarne.tv.data.Passage.Kind.CREDITS
            val inWindow = inCredits || io.lucarne.tv.data.UpNextRule.show(dur, pos)
            if (upNext != null && upNextEarly && !inCredits && io.lucarne.tv.data.UpNextRule.backBefore(dur, pos)) upNext = null
            if (autoNext && upNext == null && upNextDismissed != epId && player.isPlaying && inWindow) {
                val idx = episodes.indexOfFirst { it.id == epId }
                if (idx >= 0 && idx + 1 < episodes.size) { upNextAuto = false; upNextEarly = true; upNext = episodes[idx + 1] }
            }
        }
    }

    fun saveProgress() {
        val key = resumeKey() ?: return
        if (key != playingKey) return   // le lecteur contient encore le titre précédent (voir playingKey)
        if (player.duration <= 0) return
        val pos = player.currentPosition; val dur = player.duration
        val t = title; val img = poster; val sub = subtitle
        val finished = io.lucarne.tv.data.FinDeTitre.atteinte(pos, dur)   // générique compris
        val nextEp = if (finished && target is PlayerTarget.Episode) episodes.getOrNull(episodes.indexOfFirst { it.id == epId } + 1) else null
        val sid = if (target is PlayerTarget.Episode) serId else null
        val ep = if (sid != null) episodes.firstOrNull { it.id == epId } else null
        CoroutineScope(Dispatchers.IO).launch {
            if (finished) { repo.prefs.markWatched(key); repo.prefs.removeContinue(key) }   // ✓ vu, et plus de position « à reprendre » sur cet épisode
            // vu aussi dans les autres versions de la série : clé commune groupe + saison + épisode
            if (finished && sid != null) {
                val gk = catalog.seriesGroupById[sid]?.key
                if (ep != null && gk != null) repo.prefs.markWatched(io.lucarne.tv.data.Prefs.sharedEpisodeKey(gk, ep.season, ep.number))
            }
            when {
                // épisode fini avec une suite : la série reste, sur l'épisode suivant
                nextEp != null && sid != null -> repo.prefs.saveNextEpisode("ep:$sid:${nextEp.id}", t, img, "S${nextEp.season} E${nextEp.number} · ${nextEp.title}")
                // film fini, ou dernier épisode vu : sort de « Reprendre »
                finished -> repo.prefs.removeContinueAll(key)
                else -> repo.prefs.savePosition(key, pos, dur, t, img, sub)
            }
        }
    }

    // Accueil pendant la lecture : on coupe (son compris) ; au retour, le direct reprend en direct, le film là où il était
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        var stoppedOnce = false
        val obs = androidx.lifecycle.LifecycleEventObserver { _, ev ->
            when (ev) {
                androidx.lifecycle.Lifecycle.Event.ON_STOP -> {
                    stoppedOnce = true
                    if (isLive) { player.stop(); recordings?.finish(); session?.stop(); tsActive = false } else { saveProgress(); player.pause() }
                }
                androidx.lifecycle.Lifecycle.Event.ON_START -> if (stoppedOnce && isLive) restartTick++
                else -> {}
            }
        }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs) }
    }

    /**
     * Lecture impossible : 1) le compte est-il déjà utilisé ailleurs (abonnement à 1 connexion) ? message clair tout de
     * suite ; 2) en direct, reconnexion automatique (3 essais : 2, 4, 8 s) ; 3) sinon, le message habituel.
     */
    fun fail(code: String) {
        scope.launch {
            suspend fun check(): Triple<Boolean, Int?, Int?> {
                val u = runCatching { kotlinx.coroutines.withContext(Dispatchers.IO) { client.authenticate() } }.getOrNull()
                val max = u?.maxConnections?.toIntOrNull(); val active = u?.activeConnections?.toIntOrNull()
                return Triple(max != null && active != null && max > 0 && active - io.lucarne.tv.data.StreamWatch.videoOpen() >= max, active, max)
            }
            var (busy, active, max) = check()
            if (busy) { delay(3_000); check().let { busy = it.first; active = it.second; max = it.third } }
            android.util.Log.i("Lucarne", "lecture impossible ($code) : connexions $active/$max${if (busy) " → compte utilisé ailleurs" else ""}")
            when {
                busy -> { reconnectNote = null; error = "Ton compte est déjà utilisé sur un autre appareil " +
                    "(${if (max == 1) "1 seule connexion autorisée" else "$max connexions autorisées, toutes prises"}).\n" +
                    "Arrête la lecture sur l'autre appareil, puis Réessayer." }
                isLive && retries < 3 -> {
                    retries++
                    reconnectNote = "Coupure : reconnexion… ($retries/3)"
                    delay(2_000L shl (retries - 1))
                    if (reconnectNote != null) { triedTsFallback = false; restartTick++ }
                }
                else -> { reconnectNote = null; error = friendlyPlaybackError(code) }
            }
        }
    }
    LaunchedEffect(liveId) { retries = 0; reconnectNote = null; zapPeek = 0 }
    LaunchedEffect(peekTick) { if (zapPeek != 0) { delay(8_000); zapPeek = 0 } }
    fun peek(d: Int) { zapPeek += d; peekTick++; overlayTick++ }

    MatchRefreshRate(player, if (target is PlayerTarget.Live || target is PlayerTarget.Timeshift) 25f else null)   // écran accordé à la vidéo (50 Hz pour le direct, 24 Hz pour un film)
    DisposableEffect(player) {
        var tsErrs = 0; var tsErrAt = 0L
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying; if (isPlaying) firstFrame = true }
            override fun onRenderedFirstFrame() {
                firstFrame = true
                if (zapT0 > 0) { runCatching { android.util.Log.i("Lucarne", "temps : zapping, 1re image ${System.currentTimeMillis() - zapT0} ms") }; zapT0 = 0 }
                retries = 0; reconnectNote = null
                if (!frameLogged) {
                    frameLogged = true; val ms = android.os.SystemClock.elapsedRealtime() - openedAt
                    android.util.Log.i("Lucarne", "temps : première image $ms ms après l'ouverture du lecteur")
                    loadStat = runCatching { val f = player.videoFormat; listOfNotNull("Ouvert en " + String.format(java.util.Locale.FRANCE, "%.1f", ms / 1000.0) + " s",
                        f?.height?.takeIf { it > 0 }?.let { "${it}p" }, f?.sampleMimeType?.substringAfter("video/")?.uppercase()?.takeIf { it.isNotBlank() }).joinToString(" · ") }.getOrNull()
                }
            }
            override fun onTracksChanged(t: Tracks) { tracks = t }
            override fun onPlaybackStateChanged(state: Int) {
                buffering = state == Player.STATE_BUFFERING
                if (isLive) {
                    val now = System.currentTimeMillis()
                    if (state == Player.STATE_READY) {
                        abr.onReady(now)
                    }
                    // une coupure en pleine lecture (pas au démarrage, pas en pause) : le réseau ne suit pas
                    if (state == Player.STATE_BUFFERING) abr.onBuffering(now, player.playWhenReady)
                }
                if (state == Player.STATE_ENDED && tl != null && target is PlayerTarget.Timeshift) {
                    // bout de la liste : tranche suivante si elle est enregistrée, sinon on a rattrapé le direct → la chaîne en direct
                    val n = tl.next(System.currentTimeMillis() / 1000)
                    if (n != null) { player.addMediaItem(MediaItem.fromUri(tsUrl(n))); player.seekTo(player.mediaItemCount - 1, 0); player.play() }
                    else { tsNote = "Tu as rattrapé le direct"; onSwitch(Routes.playLive(target.channelId, CAT_ALL)) }
                    return
                }
                // direct différé : l'enregistrement s'est arrêté (refus du serveur, disque) et la mémoire tampon est épuisée : lecture classique
                // de la chaîne (jamais d'image figée sans message)
                if (state == Player.STATE_ENDED && isLive && tsActive) {
                    val f = session?.failed
                    runCatching { android.util.Log.i("Lucarne", "Direct différé : fin de la mémoire tampon (enregistrement arrêté : ${f ?: "non"}) → lecture classique") }
                    tsActive = false; session?.stop(); triedTsFallback = true
                    play(client.liveUrlTs(liveId))
                    return
                }
                if (state == Player.STATE_ENDED) {
                    saveProgress()
                    if (target is PlayerTarget.Episode) {
                        val idx = episodes.indexOfFirst { it.id == epId }
                        if (idx >= 0 && idx + 1 < episodes.size) { upNextAuto = autoNext; upNextEarly = false; upNext = episodes[idx + 1] }
                        else if (idx >= 0) onExit()   // dernier épisode terminé : retour (avant, l'écran restait figé)
                    }
                }
            }
            override fun onPlayerError(e: PlaybackException) {
                // direct différé : la même erreur 3 fois en 10 s = on quitte la mémoire tampon (lecture classique) au lieu de reboucler
                if (isLive && tsActive) {
                    val nowE = android.os.SystemClock.elapsedRealtime()
                    tsErrs = if (nowE - tsErrAt < 10_000) tsErrs + 1 else 1; tsErrAt = nowE
                    val sess = session
                    // « Passage effacé » (pause trop longue) : seul cas où l'on repart du plus ancien gardé ; toute autre erreur (décodage, rupture
                    // du flux à une reprise) : retour au direct (ou, en différé voulu, reprise là où l'on en était) ; 3e erreur en 10 s : lecture classique
                    val erased = generateSequence<Throwable>(e) { it.cause }.any { it.message?.contains("Passage effacé") == true }
                    runCatching { android.util.Log.i("Lucarne", "Direct différé : erreur ${e.errorCodeName} (effacé=$erased, n°$tsErrs, intention=${shiftIntent[0]})") }
                    if (tsErrs < 3 && sess != null && sess.failed == null && sess.buffer.writeOffset > 0) {
                        if (erased) playBuffer(sess.buffer.offsetAt(sess.buffer.oldestTime() + 2_000))
                        else if (!shiftIntent[0]) goLive()
                        else playBuffer(maxOf(sess.buffer.offsetAt(srcStart + player.currentPosition.coerceAtLeast(0)), sess.buffer.startOffset))
                    } else { tsActive = false; sess?.stop(); triedTsFallback = true; play(client.liveUrlTs(liveId)) }
                    return
                }
                // replay déjà lancé : un saut ou une tranche qui échoue → retour à la dernière position lue (jamais de blocage)
                if (target is PlayerTarget.Timeshift && lastGoodAbs > 0 && !guardRestoring) {
                    android.util.Log.i("Lucarne", "Replay : échec (${e.errorCodeName}) après un saut, retour à la dernière position lue")
                    restoreReplay(); return
                }
                if (target is PlayerTarget.Timeshift && replayQueue.isNotEmpty()) {
                    android.util.Log.i("Lucarne", "Replay : échec (${e.errorCodeName}), essai suivant (${replayQueue.size} restants)")
                    replayNote = "Le serveur tarde à répondre : essai d'une autre source…"
                    val (id, form) = replayQueue.removeAt(0); tsId = id; tsForm = form
                    startReplayList((tsPending.takeIf { it > 0 } ?: lastGoodAbs.takeIf { it > 0 } ?: (target.startSec * 1000L))); return
                }
                if (isLive && !triedTsFallback) { triedTsFallback = true; client.autreLecture(lastUrl); play(client.liveUrlTs(liveId)) }
                else fail(e.errorCodeName)
            }
        }
        player.addListener(listener)
        onDispose {
            saveProgress(); player.removeListener(listener); player.release(); session?.release()
        }
    }

    LaunchedEffect(player) {
        var lastSaveAt = android.os.SystemClock.elapsedRealtime()
        var wasPlaying = false
        var liveStallSince = 0L; var lastAutoLive = 0L; var playedOnce = false; var autoJumps = 0; var lastJumpDelay = 0L
        val liveGapsDone = HashSet<Long>(); var doneBuf: Any? = null
        while (true) {
            delay(500)
            position = player.currentPosition.coerceAtLeast(0) / 1000 * 1000; duration = player.duration.coerceAtLeast(0) / 1000 * 1000
            // position écrite toutes les 60 s de lecture (avant 15 s : chaque écriture réécrit tout le fichier de préférences) ;
            // elle est aussi écrite tout de suite à la pause (y compris celle d'un casque Bluetooth qui se déconnecte), à la sortie,
            // à l'Accueil, à la fin et au changement d'épisode. Repère horaire : une mise en mémoire tampon pile à l'échéance ne la saute pas.
            val nowMs = android.os.SystemClock.elapsedRealtime()
            val playing = player.isPlaying
            if (playing && nowMs - lastSaveAt >= 60_000) { saveProgress(); lastSaveAt = nowMs }
            else if (wasPlaying && !player.playWhenReady) { saveProgress(); lastSaveAt = nowMs }
            wasPlaying = playing && player.playWhenReady
            // Direct enregistré (différé) : après une coupure réseau, le flux reprend plus loin dans la mémoire tampon ; la lecture qui
            // arrive à ce point peut tourner en boucle.
            // Bloquée plus de 4 s en attente alors que des données existent au-delà : saut au point de reprise (ou au direct à défaut).
            session?.let { sx -> if (doneBuf !== sx.buffer) { liveGapsDone.clear(); doneBuf = sx.buffer; playedOnce = false } }   // autre chaîne : nouvelle mémoire tampon
            // lue dans la nouvelle mémoire tampon (au zapping, l'ancienne chaîne joue encore quelques secondes)
            if (isLive && tsActive && player.isPlaying && session?.buffer?.readPos?.let { it > 0 } == true) playedOnce = true
            if (isLive && tsActive && player.playWhenReady && player.playbackState == Player.STATE_BUFFERING) {
                if (liveStallSince == 0L) liveStallSince = nowMs
                // petite coupure : un léger rechargement suffit : lecture déjà lancée, pas de différé voulu,
                // le réseau livre de nouveau → on rejoint le direct après 2 s d'attente au lieu de rester en retard
                else if (!shiftIntent[0] && playedOnce && nowMs - liveStallSince > 2_000 && nowMs - lastAutoLive > 8_000
                    && session?.let { it.failed == null && System.currentTimeMillis() - it.lastByteAt < 2_000 } == true) {
                    runCatching { android.util.Log.i("Lucarne", "Retour auto au direct : attente ${nowMs - liveStallSince} ms (retard ${liveDelay} ms)") }
                    lastAutoLive = nowMs; liveStallSince = 0L; goLive() }
                else if (nowMs - liveStallSince > 4_000) {
                    val sess = session
                    if (sess != null && sess.failed == null) {
                        // le point de reprise le plus récent déjà atteint par la lecture (position lue dans la mémoire tampon, pas une heure)
                        val gap = sess.gaps.filter { g -> g !in liveGapsDone && g <= sess.buffer.readPos }.maxOrNull()
                        // coupure réseau : si le spectateur n'a pas choisi le différé, on rejoint le direct tout de suite (les données d'après la reprise y sont)
                        if (gap != null) { liveGapsDone.add(gap); liveStallSince = 0L; if (!shiftIntent[0]) { runCatching { android.util.Log.i("Lucarne", "Retour auto au direct : point de reprise (retard ${liveDelay} ms)") }; tsNote = "Retour au direct"; shiftIntent[0] = false; playBuffer(maxOf(gap, sess.buffer.offsetAt(System.currentTimeMillis() - 3_000))) } else playBuffer(gap) }
                        // sinon : le réseau livre (octet reçu il y a moins de 3 s) mais la lecture reste bloquée 12 s → retour au direct
                        else if (nowMs - liveStallSince > 12_000 && System.currentTimeMillis() - sess.lastByteAt < 3_000) { liveStallSince = 0L; goLive() }
                    }
                }
            } else {
                liveStallSince = 0L
                // retard laissé par une coupure (la lecture a repris, mais derrière le direct) : retour au direct dès que le réseau livre,
                // sauf différé voulu (pause ou recul) ; au plus une fois toutes les 15 s
                if (isLive && tsActive) {
                    if (!player.playWhenReady) shiftIntent[0] = true
                    val sx = session
                    if (!shiftIntent[0] && player.isPlaying && sx != null && sx.failed == null && liveDelay > 4_000 && System.currentTimeMillis() - sx.lastByteAt < 3_000
                        && nowMs - lastAutoLive > 8_000) {
                        // deux sauts de suite sans réduire le retard : on s'arrête (sinon, boucle de rechargements toutes les 8 s)
                        autoJumps = if (nowMs - lastAutoLive < 30_000 && liveDelay >= lastJumpDelay - 1_000) autoJumps + 1 else 1
                        lastJumpDelay = liveDelay
                        runCatching { android.util.Log.i("Lucarne", "Retour auto au direct : retard ${liveDelay} ms (saut n°$autoJumps)") }
                        lastAutoLive = nowMs
                        if (autoJumps <= 2) { tsNote = "Retour au direct"; goLive() }
                    }
                }
                // lecture qui avance : les points de reprise déjà franchis de plus de 2 Mo sont réglés (jamais de saut en arrière vers eux)
                if (player.isPlaying) session?.let { sess -> sess.gaps.forEach { g -> if (g <= sess.buffer.readPos - 2_000_000) liveGapsDone.add(g) } }
            }
            val t = tl ?: continue
            // replay : heure de l'image, point de repli, tranche suivante ajoutée d'avance, fin annoncée
            val idx = player.currentMediaItemIndex
            if (t.segs.isEmpty() || idx >= t.segs.size) continue
            val abs = t.absMs(idx, player.currentPosition.coerceAtLeast(0))
            if (skipTo > 0) { stallSince = android.os.SystemClock.elapsedRealtime(); continue }
                val absNow = t.absMs(player.currentMediaItemIndex, player.currentPosition.coerceAtLeast(0))
                val nowE = android.os.SystemClock.elapsedRealtime()
                if (!player.playWhenReady || tsPending > 0 || error != null || lastGoodAbs <= 0 || kotlin.math.abs(absNow - frozenAbs) > 300) {
                    frozenAbs = absNow; stallSince = nowE
                } else if (nowE - stallSince > 4_000) {
                    val again = frozeAt > 0 && kotlin.math.abs(absNow - frozeAt) < 90_000
                    val to = if (again) (io.lucarne.tv.data.ReplayTimeline.floorMin(absNow / 1000) + 60) * 1000 else lastGoodAbs
                    runCatching { android.util.Log.i("Lucarne", "Replay : image figée à ${hhmmss(absNow)} depuis 4 s, relance à ${hhmmss(to)}${if (again) " (au-delà de la rupture)" else ""}") }
                    frozeAt = absNow; stallSince = nowE
                    tsNote = if (again) "Coupure dans l'enregistrement : reprise à ${hhmm(to / 1000)}" else "Reprise de la lecture…"
                    startReplayList(to, start = true)
                    continue
                }
            val settled = player.playbackState == Player.STATE_READY && tsPending < 0
            if (settled) {
                tsAbs = abs
                if (player.isPlaying) { lastGoodAbs = abs; guardRestoring = false }
            } else if (tsPending > 0 && player.playbackState == Player.STATE_READY && seekAt > 0 && tsSeekTick > 0) {
                tsPending = -1L; tsAbs = abs
                runCatching { android.util.Log.i("Lucarne", "Replay : saut prêt en ${android.os.SystemClock.elapsedRealtime() - seekAt} ms (${hhmmss(abs)})") }
                seekAt = 0
            }
            val segEnd = t.segs[idx].endSec * 1000
            if (idx >= player.mediaItemCount - 1 && segEnd - abs < 180_000) t.next(System.currentTimeMillis() / 1000)?.let { player.addMediaItem(MediaItem.fromUri(tsUrl(it))) }
            // fin annoncée atteinte en lisant (pas en sautant) : petit encart, sans pause
            val endMs = t.announcedEndSec * 1000
            if (!endAsked && player.isPlaying && abs in endMs..(endMs + 90_000)) { endAsked = true; endPrompt = true }
            if (abs < endMs - 120_000) endAsked = false   // revenu avant la fin : l'encart pourra revenir
        }
    }
    // saut ou relance du replay : si rien n'est prêt en 5 s, retour à la dernière position lue ; si le repli échoue aussi, message
    LaunchedEffect(guardTick) {
        if (tl == null || guardTick == 0) return@LaunchedEffect
        // un saut doit répondre en 4,5 s ; une relance complète (nouvelle connexion) en a 8
        delay(if (guardRestoring) 8_000 else 4_500)
        // avance dans la mémoire en cours (après une relance) : on attend qu'elle finisse, puis 1,5 s pour le saut lui-même
        var waited = 0
        while ((skipTo > 0 || android.os.SystemClock.elapsedRealtime() - skipDoneAt < 1_500) && waited < 8_000) { delay(250); waited += 250 }
        if (player.playbackState == Player.STATE_READY || error != null) return@LaunchedEffect
        if (!guardRestoring && lastGoodAbs > 0) { runCatching { android.util.Log.i("Lucarne", "Replay : rien en 4,5 s, retour à la dernière position lue") }; restoreReplay() }
        else if (guardRestoring) { guardRestoring = false; fail("ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT") }
    }
    // après une relance à la minute : dès que la mémoire contient la seconde visée, on y saute (instantané) puis on lit ;
    // si le serveur est trop lent pour ça (6 s), la lecture part du début de la minute
    LaunchedEffect(skipTick) {
        if (skipTick == 0 || skipTo <= 0) return@LaunchedEffect
        val t0 = android.os.SystemClock.elapsedRealtime()
        var done = false
        while (android.os.SystemClock.elapsedRealtime() - t0 < 6_000) {
            if (player.playbackState == Player.STATE_READY && player.currentMediaItemIndex == 0 && player.bufferedPosition >= skipTo + 400) {
                player.seekTo(0, skipTo); done = true; break
            }
            delay(100)
        }
        runCatching { android.util.Log.i("Lucarne", "Replay : avance de ${skipTo / 1000} s dans la mémoire ${if (done) "en ${android.os.SystemClock.elapsedRealtime() - t0} ms" else "impossible (lecture depuis la minute)"}") }
        if (!done) tsNote = "Lecture depuis ${hhmm(tsAbs / 1000)} (à la minute près)"
        skipTo = 0; skipDoneAt = android.os.SystemClock.elapsedRealtime()
        if (skipPlay) player.play()
    }
    LaunchedEffect(tsSeekTick) { if (tsSeekTick > 0) { delay(450); applyReplaySeek() } }
    // minuterie : prévient une minute avant, puis arrête et quitte le lecteur
    val finMinuterie by Minuterie.fin.collectAsState()
    LaunchedEffect(finMinuterie) {
        val r = Minuterie.reste(finMinuterie) ?: run { if (finMinuterie > 0) Minuterie.annuler(); return@LaunchedEffect }
        if (r > 65_000) { delay(r - 60_000); tsNote = "La lecture s'arrête dans une minute" }
        delay((finMinuterie - System.currentTimeMillis()).coerceAtLeast(0))
        Minuterie.annuler(); saveProgress(); player.pause(); onExit()
    }
    var vitesse by remember { mutableFloatStateOf(1f) }
    LaunchedEffect(tsNote) { if (tsNote != null) { delay(3_500); tsNote = null } }
    LaunchedEffect(endPrompt) { if (endPrompt) { delay(15_000); endPrompt = false } }

    val menu = LocalActionMenu.current
    val reminders = rememberReminders(repo)
    fun remindNext(chId: Int, list: List<EpgEntry>) {
        val nx = list.nextEntry() ?: return
        val r = reminderFor(repo, chId, nx)
        menu(MenuSpec(nx.title, "${r.channel} · ${hhmm(nx.start)} – ${hhmm(nx.stop)}", reminderActions(repo, scope, r, reminders.covering(r)), back = rootFocus))
    }

    /** Appui long sur une vignette du bandeau : favoris en un geste, et rappel de l'émission suivante. */
    fun channelMenu(ch: LiveChannel, list: List<EpgEntry>) {
        val g = catalog.liveGroupById[ch.id]
        val inFav = g?.variants?.filter { it.id in favs }.orEmpty()
        val favAction = if (inFav.isNotEmpty()) MenuAction("♡  Retirer des favoris") { scope.launch { inFav.forEach { repo.prefs.toggleFavLive(it.id) } } }
            else MenuAction("❤  Ajouter aux favoris") { scope.launch { repo.prefs.toggleFavLive(ch.id) } }
        val nx = list.nextEntry()
        val remind = nx?.let { reminderFor(repo, ch.id, it) }
        menu(MenuSpec(g?.title ?: ch.name, nx?.let { "À suivre ${hhmm(it.start)} · ${it.title}" },
            listOf(favAction) + (remind?.let { reminderActions(repo, scope, it, reminders.covering(it)) }.orEmpty()), back = rootFocus))
    }

    // ---------- Télécommande ----------
    // une entrée par chaîne (pas une par qualité : France 2 FHD, HD, UHD… comptent pour une), ouverte dans la qualité retenue
    val zapGroups = remember(zapList) { zapList.distinctBy { catalog.liveGroupById[it.id]?.key ?: "#${it.id}" } }
    fun groupKey(id: Int) = catalog.liveGroupById[id]?.key ?: "#$id"
    fun zapIndex() = zapGroups.indexOfFirst { groupKey(it.id) == groupKey(liveId) }
    fun switchTo(id: Int) {
        val g = catalog.liveGroupById[id]
        scope.launch {
            val q = g?.let { runCatching { repo.prefs.quality("live", it.key) }.getOrNull() }
            liveId = if (g != null && q != null) liveOptions(catalog, g.variants).firstOrNull { it.named(q) }?.id ?: id else id
        }
    }
    // guide des 3 chaînes de chaque côté, demandé 2 s après l'arrivée sur une chaîne (appels courts, pas de flux vidéo) :
    // la bulle ◀ ▶ et le bandeau des chaînes s'affichent ensuite complets tout de suite
    LaunchedEffect(liveId, zapGroups) {
        if (!isLive || zapGroups.size < 2) return@LaunchedEffect
        delay(2_000)
        val i = zapIndex().coerceAtLeast(0)
        for (d in listOf(1, -1, 2, -2, 3, -3)) {
            val ch = zapGroups[((i + d) % zapGroups.size + zapGroups.size) % zapGroups.size]
            runCatching { repo.epg(catalog.liveGroupById[ch.id]?.epgVariant?.id ?: ch.id) }
        }
    }
    fun zap(delta: Int) {
        if (zapGroups.isEmpty()) return
        val idx = zapIndex().coerceAtLeast(0)
        switchTo(zapGroups[(idx + delta + zapGroups.size) % zapGroups.size].id)
    }
    fun seekBy(ms: Long, quiet: Boolean = false) {
        val dir = if (ms < 0) -1 else 1
        if (vodBurst > 0 && dir != vodBurstDir) vodBurst = 0
        vodBurstDir = dir
        val step = when { vodBurst < 3 -> kotlin.math.abs(ms); vodBurst < 6 -> 30_000L; else -> 60_000L } * dir
        vodBurst++
        val from = if (vodTarget >= 0) vodTarget else player.currentPosition
        vodTarget = (from + step).coerceIn(0, maxOf(0, player.duration))
        vodSeekTick++; if (!quiet) overlayTick++   // quiet : saut barre cachée, la fine barre seule s'affiche
    }
    // ----- boutons du lecteur des films et épisodes (Bas depuis la barre de progression) -----
    // générique détecté par le serveur (audio) : le bouton n'apparaît que pendant cet intervalle
    val introEp = if (target is PlayerTarget.Episode) episodes.firstOrNull { it.id == epId } else null
    val introTmdb = remember(serId, catalog) { catalog?.seriesGroupById?.get(serId)?.variants?.firstOrNull { it.tmdb > 0 }?.tmdb ?: 0 }
    // la durée du fichier part avec la demande : la base rend les repères de cette version-là
    LaunchedEffect(introTmdb, introEp?.id) {
        val e = introEp ?: return@LaunchedEffect
        if (introTmdb <= 0) return@LaunchedEffect
        var n = 0; while ((resumeKey() != playingKey || player.duration <= 0) && n++ < 60) delay(500)
        io.lucarne.tv.data.IntroSkip.load(introTmdb, e.season, e.number, player.duration.coerceAtLeast(0)); introTick++
    }
    val passages = introTick.let { introEp }?.let { io.lucarne.tv.data.IntroSkip.all(introTmdb, it.season, it.number) }.orEmpty()
    // lu à la seconde mais ne change que quelques fois par épisode : ne recompose plus tout l'écran à chaque seconde
    val passagesNow by rememberUpdatedState(passages)
    val passage by remember { derivedStateOf { if (duration <= 0) null else io.lucarne.tv.data.IntroSkip.at(position, passagesNow, duration) } }
    // le générique de fin est proposé par la carte « Épisode suivant »
    val skip = passage?.takeIf { it.kind != io.lucarne.tv.data.Passage.Kind.CREDITS }
    val introActive = skip != null
    fun skipPassage() { skip?.end?.let { vodTarget = -1L; player.seekTo(it) } }
    val autoSkip by repo.prefs.autoSkip.collectAsState(initial = false)
    // une seule fois par passage : revenir en arrière dedans le laisse voir
    val skipped = remember(introEp?.id) { HashSet<Long>() }
    LaunchedEffect(skip, autoSkip) { if (autoSkip && skip != null && (skip.end ?: 0L) - skip.start <= 300_000L && resumeKey() == playingKey && skipped.add(skip.start)) { val t = skip.kind; skipPassage(); tsNote = if (t == io.lucarne.tv.data.Passage.Kind.RECAP) "Résumé passé" else "Générique passé" } }
    val nextEpisode = if (target is PlayerTarget.Episode) episodes.getOrNull(episodes.indexOfFirst { it.id == epId }.let { if (it < 0) Int.MAX_VALUE else it + 1 }) else null
    val vodActions = if (isLive) emptyList() else if (tl != null) listOf(VodAction.PLAY, VodAction.BACK10, VodAction.FWD10, VodAction.TRACKS, VodAction.LIVE) else buildList {
        add(VodAction.PLAY); add(VodAction.BACK10); add(VodAction.FWD10)
        if (introActive) add(VodAction.SKIPINTRO)
        add(VodAction.TRACKS)
        if (nextEpisode != null) add(VodAction.NEXT)
        add(VodAction.RESTART)
    }
    // : les flèches n'agissent pas, sauf sur la barre de progression → à l'ouverture de la barre,
    // la sélection est sur Lecture / Pause ; Haut monte sur la barre de progression (Gauche / Droite y avancent et reculent)
    var vodSel by remember { mutableIntStateOf(0) }
    var prevActions by remember { mutableStateOf(vodActions) }
    LaunchedEffect(vodActions) {
        val keep = prevActions.getOrNull(vodSel)
        val at = if (keep != null) vodActions.indexOf(keep) else -1
        vodSel = if (at >= 0) at else vodSel.coerceIn(0, (vodActions.size - 1).coerceAtLeast(0))
        prevActions = vodActions
    }
    var liveScrub by remember { mutableStateOf(false) }
    // la rangée de boutons du direct change avec le différé : sélection et déplacement repartent de zéro
    LaunchedEffect(tsActive) { vodSel = 0; liveScrub = false }
    var vodScrub by remember { mutableStateOf(false) }
    LaunchedEffect(overlayVisible) { if (!overlayVisible) { vodSel = 0; vodScrub = false; liveScrub = false } }
    val liveActs = if (!isLive) emptyList() else buildList {
        if (tsActive) { add("PAUSE"); add("BACK10"); add("FWD10"); add("GOLIVE") }
        add("PREV"); add("NEXT"); add("LIST"); add("OPTIONS")
    }
    fun runVodAction(a: VodAction) {
        when (a) {
            VodAction.PLAY -> if (player.playWhenReady) { player.pause(); saveProgress() } else player.play()
            VodAction.BACK10 -> if (tl != null) replaySeek(-10_000) else seekBy(-10_000)
            VodAction.FWD10 -> if (tl != null) replaySeek(10_000) else seekBy(10_000)
            VodAction.SKIPINTRO -> { skipPassage(); vodSel = 0 }
            VodAction.TRACKS -> optionsVisible = true
            VodAction.NEXT -> nextEpisode?.let { saveProgress(); upNext = null; vodSel = 0; epId = it.id }
            VodAction.RESTART -> { vodTarget = -1L; player.seekTo(0); player.play() }
            VodAction.LIVE -> (target as? PlayerTarget.Timeshift)?.let { onSwitch(Routes.playLive(it.channelId, CAT_ALL)) }
        }
        runCatching { android.util.Log.i("Lucarne", "lecteur : bouton ${a.name}") }
        overlayTick++
    }
    LaunchedEffect(vodSeekTick) {
        if (vodTarget < 0) return@LaunchedEffect
        delay(450)
        player.seekTo(vodTarget); vodTarget = -1L; vodBurst = 0
    }
    /** Films et épisodes : saut dans le fichier ; replay : saut dans la chaîne, même au-delà de la fin annoncée. */
    fun vodSeek(ms: Long, quiet: Boolean = false) { if (tl != null) replaySeek(ms) else seekBy(ms, quiet) }
    /** ⏪ ⏩ dans le direct : les appuis rapprochés se cumulent, puis un seul saut (pas de rechargement à chaque appui). */
    fun liveSeek(ms: Long) { if (!tsActive) return; pendingSeek += ms; seekTick++; overlayTick++ }
    LaunchedEffect(seekTick) { if (pendingSeek != 0L) { delay(650); val d = pendingSeek; pendingSeek = 0; applyLiveSeek(d) } }

    // Retard sur le direct et durée gardée, rafraîchis deux fois par seconde
    LaunchedEffect(tsActive) {
        while (tsActive) {
            val sess = session ?: break
            val now = System.currentTimeMillis()
            liveDelay = (now - (srcStart + player.currentPosition)).coerceAtLeast(0) / 1000 * 1000   // à la seconde : pas de recomposition à vide
            liveWindow = (now - sess.buffer.oldestTime()).coerceAtLeast(0) / 1000 * 1000
            delay(500)
        }
    }

    // ---------- Qualité automatique ----------
    val group = catalog.liveGroupById[liveId]
    // paliers de la plus lourde à la plus légère (4K, FHD, HD, SD), quel que soit l'ordre d'affichage (FHD en tête)
    val levels = remember(group) { group?.variants.orEmpty().sortedByDescending { io.lucarne.tv.data.Grouping.weight(it.name, catalog.liveMergedName[catalog.liveCat(it)]) } }
    LaunchedEffect(group?.key) {
        autoQuality = liveAutoPref; abr.reset(System.currentTimeMillis()); abrNote = null; capId = -1
        // plafond = la qualité retenue pour cette chaîne (si elle en a une)
        val g = group ?: return@LaunchedEffect
        val q = runCatching { repo.prefs.quality("live", g.key) }.getOrNull() ?: return@LaunchedEffect
        capId = liveOptions(catalog, g.variants).firstOrNull { it.named(q) }?.id ?: -1
    }
    LaunchedEffect(abrNote) { if (abrNote != null) { delay(6_000); abrNote = null } }
    fun switchLevel(to: Int, why: String) {
        if (recNow != null) return   // une qualité stable dans le fichier
        val ch = levels.getOrNull(to) ?: return
        abrNote = "Qualité ${catalog.liveLabel(ch).substringBefore(" · ").ifBlank { "auto" }} · $why"
        liveId = ch.id
    }
    // Surveillance : descendre AVANT que l'image ne s'arrête (comme YouTube), remonter prudemment quand le réseau suit
    LaunchedEffect(isLive, group?.key, autoQuality, liveAutoPref) {
        if (!isLive || !autoQuality || !liveAutoPref || levels.size < 2) return@LaunchedEffect
        while (true) {
            delay(1_000)
            val idx = levels.indexOfFirst { it.id == liveId }.takeIf { it >= 0 } ?: break
            // plafond : la qualité choisie ; sans choix, la version par défaut (FHD)
            val ceil = levels.indexOfFirst { it.id == (if (capId >= 0) capId else group?.primary?.id) }.coerceAtLeast(0)
            when (abr.tick(System.currentTimeMillis(), idx, levels.size, ceil, player.isPlaying, player.totalBufferedDuration,
                atEdge = !tsActive || liveDelay < 15_000)) {
                io.lucarne.tv.data.AutoQuality.Decision.DOWN -> switchLevel(idx + 1, "réseau lent")
                io.lucarne.tv.data.AutoQuality.Decision.UP -> switchLevel(idx - 1, "réseau rétabli")
                else -> Unit
            }
        }
    }
    fun closePanels() { listVisible = false; optionsVisible = false; pastOpen = false; rootFocus.requestFocus() }

    BackHandler { runCatching { android.util.Log.i("Lucarne", "retour lecteur : BackHandler, bulle=$zapPeek") }; if (pastOpen) pastOpen = false else if (listVisible || optionsVisible) closePanels() else onExit() }
    LaunchedEffect(Unit) { rootFocus.requestFocus() }
    val reminderRestore by ReminderFocus.restore.collectAsState()
    LaunchedEffect(reminderRestore) { if (reminderRestore > 0) runCatching { rootFocus.requestFocus() } }   // bandeau de rappel fermé
    LaunchedEffect(listVisible, optionsVisible, pastOpen) { if (listVisible || optionsVisible) { delay(50); runCatching { panelFocus.requestFocus() } } }

    Box(
        Modifier.fillMaxSize().background(Color.Black)
            .focusRequester(rootFocus).focusable()
            .onPreviewKeyEvent { ev ->
                if (ev.nativeKeyEvent.keyCode == AndroidKeyEvent.KEYCODE_BACK)
                    runCatching { android.util.Log.i("Lucarne", "retour lecteur : ${ev.type}, bulle=$zapPeek, barre=$overlayVisible") }
                // aperçu de zapping ouvert : OK y va, Retour reste sur la chaîne actuelle
                if (zapPeek != 0 && !listVisible && !optionsVisible) {
                    when (ev.nativeKeyEvent.keyCode) {
                        AndroidKeyEvent.KEYCODE_BACK -> { if (ev.type == KeyEventType.KeyUp) zapPeek = 0; return@onPreviewKeyEvent true }
                        AndroidKeyEvent.KEYCODE_DPAD_CENTER, AndroidKeyEvent.KEYCODE_ENTER -> {
                            if (ev.type == KeyEventType.KeyDown) { val d = zapPeek; zapPeek = 0; zap(d) }
                            return@onPreviewKeyEvent true
                        }
                    }
                }
                // Retour ferme tout de suite un panneau ouvert (sans ce test, le 1er appui ne faisait que retirer le focus)
                if (ev.nativeKeyEvent.keyCode == AndroidKeyEvent.KEYCODE_BACK && (listVisible || optionsVisible || upNext != null)) {
                    // carte fermée par Retour : elle ne revient pas une seconde plus tard (seulement à la vraie fin du fichier)
                    if (ev.type == KeyEventType.KeyUp) { if (upNext != null) { if (upNextEarly) upNextDismissed = epId; upNext = null } else if (pastOpen) pastOpen = false else closePanels() }
                    return@onPreviewKeyEvent true
                }
                // Retour recule d'un cran : barre d'informations affichée pendant la lecture → la cacher ;
                // un 2e Retour quitte le lecteur
                if (ev.nativeKeyEvent.keyCode == AndroidKeyEvent.KEYCODE_BACK && error == null && zapPeek == 0 && overlayVisible) {
                    runCatching { android.util.Log.i("Lucarne", "retour : barre du lecteur cachée") }
                    if (ev.type == KeyEventType.KeyUp) overlayVisible = false
                    return@onPreviewKeyEvent true
                }
                // erreur affichée : Retour quitte au 1er appui (sinon il ne faisait que retirer le focus des boutons)
                if (ev.nativeKeyEvent.keyCode == AndroidKeyEvent.KEYCODE_BACK && error != null) {
                    if (ev.type == KeyEventType.KeyUp) onExit()
                    return@onPreviewKeyEvent true
                }
                // une erreur affichée : les touches vont à ses boutons (Réessayer, Autre qualité)
                // « Émission terminée ? » : sans bloquer les touches — OK continue (ferme l'encart), Haut revient au direct,
                // Gauche / Droite avancent et reculent comme d'habitude
                if (endPrompt && !listVisible && !optionsVisible && error == null && target is PlayerTarget.Timeshift) {
                    when (ev.nativeKeyEvent.keyCode) {
                        AndroidKeyEvent.KEYCODE_DPAD_CENTER, AndroidKeyEvent.KEYCODE_ENTER, AndroidKeyEvent.KEYCODE_BACK -> {
                            if (ev.type == KeyEventType.KeyUp) endPrompt = false
                            return@onPreviewKeyEvent true
                        }
                    }
                }
                if (upNext != null || listVisible || optionsVisible || error != null || ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                // films, épisodes, replays : barre cachée → le 1er appui sur Gauche, Droite ou Bas l'affiche seulement (5 s),
                // sans avancer ni reculer ; les appuis suivants, barre affichée, agissent normalement
                val k = ev.nativeKeyEvent.keyCode
                if (isLive && zapPeek == 0 && liveActs.isNotEmpty()) {
                    val ck = when (k) {
                        AndroidKeyEvent.KEYCODE_DPAD_LEFT -> CtlKey.LEFT; AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> CtlKey.RIGHT
                        AndroidKeyEvent.KEYCODE_DPAD_UP -> CtlKey.UP; AndroidKeyEvent.KEYCODE_DPAD_DOWN -> CtlKey.DOWN
                        AndroidKeyEvent.KEYCODE_DPAD_CENTER, AndroidKeyEvent.KEYCODE_ENTER -> CtlKey.OK; else -> null
                    }
                    if (ck != null) {
                        val (ns, out) = reduce(CtlState(firstFrame && overlayVisible, vodSel, liveScrub), ck, liveActs.size, hasBar = tsActive && liveWindow > 0)
                        vodSel = ns.sel; liveScrub = ns.scrub; overlayTick++
                        when (out) {
                            is CtlOut.Seek -> liveSeek(out.deltaMs)
                            is CtlOut.Press -> when (liveActs.getOrNull(out.index)) {
                                "PAUSE" -> { if (player.playWhenReady) player.pause() else player.play() }
                                "BACK10" -> liveSeek(-10_000); "FWD10" -> liveSeek(10_000); "GOLIVE" -> goLive()
                                "PREV" -> zap(-1); "NEXT" -> zap(+1); "LIST" -> listVisible = true; "OPTIONS" -> optionsVisible = true
                            }
                            else -> {}
                        }
                        return@onPreviewKeyEvent true
                    }
                }
                // générique détecté en cours, barre cachée : OK le passe tout de suite, sans ouvrir la barre
                if (!isLive && !barShown && introActive && (k == AndroidKeyEvent.KEYCODE_DPAD_CENTER || k == AndroidKeyEvent.KEYCODE_ENTER)) {
                    skipPassage(); miniTick++
                    return@onPreviewKeyEvent true
                }
                if (!isLive && vodActions.isNotEmpty()) {
                    val ck = when (k) {
                        AndroidKeyEvent.KEYCODE_DPAD_LEFT -> CtlKey.LEFT; AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> CtlKey.RIGHT
                        AndroidKeyEvent.KEYCODE_DPAD_UP -> CtlKey.UP; AndroidKeyEvent.KEYCODE_DPAD_DOWN -> CtlKey.DOWN
                        AndroidKeyEvent.KEYCODE_DPAD_CENTER, AndroidKeyEvent.KEYCODE_ENTER -> CtlKey.OK; else -> null
                    }
                    if (ck != null) {
                        val (ns, out) = reduce(CtlState(firstFrame && barShown, vodSel, vodScrub), ck, vodActions.size, hasBar = true)
                        vodSel = ns.sel; vodScrub = ns.scrub; overlayTick++
                        when (out) {
                            is CtlOut.Seek -> vodSeek(out.deltaMs)
                            is CtlOut.Press -> vodActions.getOrNull(out.index)?.let { runVodAction(it) }
                            else -> {}
                        }
                        return@onPreviewKeyEvent true
                    }
                }
                if (!isLive && !barShown && (k == AndroidKeyEvent.KEYCODE_DPAD_LEFT || k == AndroidKeyEvent.KEYCODE_DPAD_RIGHT)) {
                    vodSeek(if (k == AndroidKeyEvent.KEYCODE_DPAD_LEFT) -10_000 else 10_000, quiet = true); miniTick++; return@onPreviewKeyEvent true
                }
                if (!isLive && !barShown && (k == AndroidKeyEvent.KEYCODE_DPAD_DOWN ||
                        (k == AndroidKeyEvent.KEYCODE_DPAD_UP && vodActions.isNotEmpty()))) {
                    overlayTick++; return@onPreviewKeyEvent true
                }
                if (!barShown && (k == AndroidKeyEvent.KEYCODE_DPAD_CENTER || k == AndroidKeyEvent.KEYCODE_ENTER)) {
                    overlayTick++; return@onPreviewKeyEvent true
                }
                // films / épisodes, barre affichée : Bas descend sur les boutons ; sur les boutons, Gauche / Droite passent de
                // l'un à l'autre, OK agit, Haut remonte sur la barre de progression
                if (vodActions.isNotEmpty()) {
                    if (vodSel >= 0) {
                        when (k) {
                            AndroidKeyEvent.KEYCODE_DPAD_LEFT -> { vodSel = (vodSel - 1).coerceAtLeast(0); overlayTick++; return@onPreviewKeyEvent true }
                            AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> { vodSel = (vodSel + 1).coerceAtMost(vodActions.size - 1); overlayTick++; return@onPreviewKeyEvent true }
                            AndroidKeyEvent.KEYCODE_DPAD_UP -> { vodSel = -1; runCatching { android.util.Log.i("Lucarne", "lecteur : Haut → barre de progression") }; overlayTick++; return@onPreviewKeyEvent true }
                            AndroidKeyEvent.KEYCODE_DPAD_DOWN -> { overlayTick++; return@onPreviewKeyEvent true }
                            AndroidKeyEvent.KEYCODE_DPAD_CENTER, AndroidKeyEvent.KEYCODE_ENTER -> {
                                vodActions.getOrNull(vodSel)?.let { runVodAction(it) }; return@onPreviewKeyEvent true }
                        }
                    } else when (k) {
                        // sur la barre de progression : Bas redescend sur les boutons, Haut ne fait rien
                        AndroidKeyEvent.KEYCODE_DPAD_DOWN -> { vodSel = 0; overlayTick++; return@onPreviewKeyEvent true }
                        AndroidKeyEvent.KEYCODE_DPAD_UP -> { overlayTick++; return@onPreviewKeyEvent true }
                    }
                }
                when (k) {
                    AndroidKeyEvent.KEYCODE_DPAD_UP -> { optionsVisible = true; true }
                    AndroidKeyEvent.KEYCODE_DPAD_DOWN -> { if (isLive) listVisible = true else overlayTick++; true }
                    // direct : au bord du direct, gauche/droite changent de chaîne ; en différé ou en pause, ils reculent/avancent de 10 s
                    // au bord du direct : la flèche montre la chaîne précédente / suivante (OK pour y aller), sans zapper
                    AndroidKeyEvent.KEYCODE_DPAD_LEFT -> { if (isLive) { if (zapPeek == 0 && tsActive && (liveDelay >= 10_000 || !player.playWhenReady)) liveSeek(-10_000) else peek(-1) } else vodSeek(-10_000); true }
                    AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> { if (isLive) { if (zapPeek == 0 && tsActive && (liveDelay >= 10_000 || !player.playWhenReady)) liveSeek(10_000) else peek(+1) } else vodSeek(10_000); true }
                    AndroidKeyEvent.KEYCODE_CHANNEL_UP -> { if (isLive) zap(+1); true }
                    AndroidKeyEvent.KEYCODE_CHANNEL_DOWN -> { if (isLive) zap(-1); true }
                    AndroidKeyEvent.KEYCODE_MEDIA_REWIND -> { if (isLive) liveSeek(-10_000) else vodSeek(-30_000); true }
                    AndroidKeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { if (isLive) liveSeek(10_000) else vodSeek(30_000); true }
                    AndroidKeyEvent.KEYCODE_DPAD_CENTER, AndroidKeyEvent.KEYCODE_ENTER,
                    AndroidKeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, AndroidKeyEvent.KEYCODE_MEDIA_PLAY, AndroidKeyEvent.KEYCODE_MEDIA_PAUSE -> {
                        // direct avec mémoire tampon : OK met en pause (la chaîne continue de s'enregistrer)
                        if (!isLive || tsActive) { if (player.playWhenReady) { player.pause(); if (!isLive) saveProgress() } else player.play() }
                        overlayTick++; true
                    }
                    AndroidKeyEvent.KEYCODE_MENU -> { optionsVisible = true; true }
                    else -> false
                }
            }
    ) {
        AndroidView(
            factory = { c ->
                PlayerView(c).apply { useController = false; keepScreenOn = true; setKeepContentOnPlayerReset(true); this.player = player }   // dernière image gardée pendant un changement de qualité ou un saut : pas d'écran noir
            },
            update = { v ->
                v.resizeMode = when (aspect) { 1 -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM; 2 -> AspectRatioFrameLayout.RESIZE_MODE_FILL; else -> AspectRatioFrameLayout.RESIZE_MODE_FIT }
            },
            modifier = Modifier.fillMaxSize(),
        )

        // avant la 1re image : jamais d'écran noir — couleurs du titre, affiche (ou logo de la chaîne) nette, titre, « Chargement… »
        androidx.compose.animation.AnimatedVisibility(visible = !firstFrame && error == null, enter = androidx.compose.animation.fadeIn(), exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(250))) {
            PreRoll(title = if (isLive) (channel?.let { catalog.liveGroupById[it.id]?.title ?: it.name } ?: title) else title,
                subtitle = if (isLive) "" else subtitle, image = if (isLive) channel?.icon else poster, logo = isLive, note = replayNote)
        }
        reconnectNote?.takeIf { error == null }?.let { n ->
            Text(n, color = Color.White, modifier = Modifier.align(Alignment.Center)
                .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(8.dp)).padding(14.dp, 8.dp))
        }
        tsNote?.takeIf { error == null }?.let { n ->
            Text(n, color = Color.White, modifier = Modifier.align(Alignment.TopCenter).padding(top = 40.dp)
                .background(Color.Black.copy(alpha = 0.7f), RoundedCornerShape(8.dp)).padding(14.dp, 8.dp))
        }
        if (firstFrame && (buffering || skipTo > 0) && error == null && reconnectNote == null && (player.playWhenReady || skipTo > 0)) {
            Text("Chargement…", color = Color.White, modifier = Modifier.align(Alignment.Center)
                .background(Color.Black.copy(alpha = 0.5f), RoundedCornerShape(8.dp)).padding(14.dp, 8.dp))
        }
        if (error != null) {
            val errFocus = remember { FocusRequester() }
            LaunchedEffect(error) { delay(50); runCatching { errFocus.requestFocus() } }
            Column(Modifier.align(Alignment.Center).width(520.dp).background(Color(0xF016241F), RoundedCornerShape(14.dp)).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(error!!, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Medium, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    LucarneButton("Réessayer", modifier = Modifier.focusRequester(errFocus), primary = true) { error = null; restartTick++ }
                    // « Autre qualité » seulement s'il y a bien quelque chose à lire (pas pour un titre introuvable)
                    if ((isLive && channel != null) || (target is PlayerTarget.Vod && catalog.vodById[vodId] != null))
                        LucarneButton("Autre qualité") { error = null; optionsVisible = true }
                    LucarneButton("Quitter") { onExit() }
                }
            }
        }

        // différé : plus de bloc ni de pastille en haut de l'image. Tout est dans la barre du lecteur en
        // bas (EN PAUSE / DIFFÉRÉ −m:ss, position dans ce qui est gardé), visible pendant une action ou en pause, puis qui disparaît.
        abrNote?.takeIf { !optionsVisible && !listVisible }?.let { n ->
            Text(n, fontSize = LucarneType.Caption, color = Color.White, modifier = Modifier.align(Alignment.TopEnd).padding(28.dp)
                .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(16.dp)).padding(horizontal = 14.dp, vertical = 6.dp))
        }

        if (introActive && !barShown && !isLive && !optionsVisible && error == null) {
            Text("${skip?.kind?.label}  ·  OK", fontSize = LucarneType.Body, fontWeight = FontWeight.SemiBold, color = Color.White,
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = SafeH, bottom = SafeV + 24.dp)
                    .background(Color.Black.copy(alpha = 0.7f), RoundedCornerShape(20.dp)).padding(horizontal = 18.dp, vertical = 10.dp))
        }
        if (miniShown && !barShown && !isLive && duration > 0) { Isole {
            val at = if (vodTarget >= 0) vodTarget else position
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = SafeH, end = SafeH, bottom = SafeV)) {
                Row(Modifier.fillMaxWidth()) {
                    Text(msToClock(at), fontSize = LucarneType.Body, fontWeight = FontWeight.SemiBold, color = Color.White,
                        modifier = Modifier.background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(6.dp)).padding(horizontal = 7.dp, vertical = 1.dp))
                    Spacer(Modifier.weight(1f))
                    Text("−" + msToClock((duration - at).coerceAtLeast(0)), fontSize = LucarneType.Body, color = Color.White.copy(alpha = 0.85f),
                        modifier = Modifier.background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(6.dp)).padding(horizontal = 7.dp, vertical = 1.dp))
                }
                Spacer(Modifier.height(6.dp))
                ProgressBar((at.toFloat() / duration).coerceIn(0f, 1f), Modifier.fillMaxWidth(), Color.White, 4.dp)
            }
        } }

        // pendant la couche d'attente, elle montre déjà le titre : pas de bandeau en double (au zapping, le bandeau reste immédiat)
        if (firstFrame && !(listVisible && isLive) && (overlayVisible || zapPeek != 0 || (!playing && !isLive && !buffering))) {
            if (isLive && channel != null && zapPeek != 0 && zapGroups.isNotEmpty()) {
                val i = ((zapIndex().coerceAtLeast(0) + zapPeek) % zapGroups.size + zapGroups.size) % zapGroups.size
                val lift = with(androidx.compose.ui.platform.LocalDensity.current) { overlayPx.toDp() } - 82.dp
                ZapPeekBubble(repo, zapGroups[i], i + 1, zapPeek, Modifier.align(if (zapPeek < 0) Alignment.BottomStart else Alignment.BottomEnd),
                    bottom = lift.coerceAtLeast(110.dp))
            }
            // isolée : le différé avance chaque seconde, seule la barre se redessine
            if (isLive && channel != null) { Isole {
                val now = epg.nowEntry(); val next = epg.nextEntry()
                val delayed = tsActive && (!player.playWhenReady || liveDelay >= 10_000)
                val num = zapIndex() + 1
                val chTitle = catalog.liveGroupById[channel.id]?.title ?: channel.name
                val quality = io.lucarne.tv.data.Grouping.clearLabel(channel.name, catalog.liveCategoryName[channel.categoryId]).takeIf { it != "Standard" && it.length <= 14 }
                val onBar = tsActive && liveWindow > 0
                PlayerBar(
                    title = (if (num > 0) "$num  " else "") + chTitle,
                    subtitle = listOfNotNull(now?.title, quality).joinToString(" · ").ifEmpty { null },
                    state = if (!player.playWhenReady && tsActive) "EN PAUSE" else if (delayed) "DIFFÉRÉ −" + msToClock(liveDelay) else "EN DIRECT",
                    accent = if (delayed) Color.White else LucarneColors.Live,
                    progress = if (onBar) (1f - liveDelay.toFloat() / liveWindow) else now?.progress(),
                    leftText = if (onBar) (if (delayed) "−" + msToClock(liveDelay) else "En direct") else now?.let { hhmm(it.start) },
                    rightText = if (onBar) "Gardé : " + (liveWindow / 60_000).let { if (it < 1) "moins d'1 min" else "$it min" }
                        else listOfNotNull(now?.let { hhmm(it.stop) }, next?.let { "À suivre " + hhmm(it.start) + " " + it.title }).joinToString("  ·  ").ifEmpty { null },
                    buttons = liveActs.map { a -> when (a) {
                        "PAUSE" -> CtlButton(if (player.playWhenReady) "❚❚" else "▶", round = true)
                        "BACK10" -> CtlButton("« 10 s"); "FWD10" -> CtlButton("10 s »"); "GOLIVE" -> CtlButton("● Direct")
                        "PREV" -> CtlButton("‹ Chaîne"); "NEXT" -> CtlButton("Chaîne ›"); "LIST" -> CtlButton("Chaînes")
                        else -> CtlButton("Options")
                    } },
                    sel = vodSel, scrub = liveScrub, modifier = Modifier.align(Alignment.BottomStart).onSizeChanged { overlayPx = it.height })
            } }
            else if (!isLive && tl != null) {
                // replay : la barre suit l'émission demandée, prolongée au-delà de sa fin annoncée ; 30 min après, l'émission
                // que le guide annonce à cette heure prend le relais (sans coupure : c'est la même lecture)
                val absS = tsAbs / 1000
                val origEnd = tl.announcedEndSec
                val shown = if (absS < origEnd + io.lucarne.tv.data.ReplayTimeline.MARGIN_MIN * 60) null
                    else tsEpg.firstOrNull { absS >= it.start && absS < it.stop }
                val pStart = shown?.start ?: tl.progStartSec
                val pEnd = shown?.stop ?: origEnd
                val raw = tsAbs - pStart * 1000
                val pos = raw.coerceAtLeast(0)
                val ann = (pEnd - pStart) * 1000
                val next = tsEpg.firstOrNull { it.start >= pEnd - 60 }
                val shownDur = io.lucarne.tv.data.ReplayTimeline.shownDurationMs(pos, ann)
                val on = playing
                PlayerBar(
                    title = title, subtitle = shown?.let { "↺ Replay · ${it.title} · depuis ${hhmm(it.start)}" } ?: subtitle,
                    state = "REPLAY", accent = Color.White,
                    progress = if (shownDur > 0) pos.toFloat() / shownDur else 0f,
                    leftText = if (raw < -1_000) "−" + msToClock(-raw) else msToClock(pos),
                    rightText = if (raw < -1_000) "Avant le début annoncé (${hhmm(pStart)})"
                        else if (pos > ann) "Fin annoncée à ${hhmm(pEnd)} : la lecture continue" + (next?.let { " · ensuite ${hhmm(it.start)} ${it.title}" } ?: "")
                        else "−" + msToClock((shownDur - pos).coerceAtLeast(0)),
                    buttons = vodActions.map { a -> when (a) {
                        VodAction.PLAY -> CtlButton(if (on) "❚❚" else "▶", round = true)
                        else -> CtlButton(a.label.replace("  ", " "))
                    } },
                    sel = vodSel, scrub = vodScrub, modifier = Modifier.align(Alignment.BottomCenter))
            }
            // pendant un chargement en lecture : « Lecture » (et non « Pause ») ; pendant un saut en préparation : le curseur visé
            else if (!isLive) { Isole {
                val on = playing || (buffering && player.playWhenReady)
                val at = if (vodTarget >= 0) vodTarget else position
                PlayerBar(
                    title = title, subtitle = subtitle, state = if (on) "" else "EN PAUSE", accent = Color.White, detail = loadStat,
                    progress = if (duration > 0) at.toFloat() / duration else 0f,
                    leftText = msToClock(at),
                    rightText = if (duration > 0) "−" + msToClock((duration - at).coerceAtLeast(0)) + "  ·  fin à " + endClock((duration - at).coerceAtLeast(0)) else null,
                    buttons = vodActions.map { a -> when (a) {
                        VodAction.PLAY -> CtlButton(if (on) "❚❚" else "▶", round = true)
                        else -> CtlButton(a.label.replace("  ", " "))
                    } },
                    sel = vodSel, scrub = vodScrub, modifier = Modifier.align(Alignment.BottomCenter))
            } }
        }

        // ----- Zapping « à la myCanal » : bandeau de chaînes en bas (Bas pour l'ouvrir) -----
        if (listVisible && isLive) {
            ZapStrip(repo, zapGroups, zapGroups.getOrNull(zapIndex())?.id ?: liveId, panelFocus,
                onPick = { id -> if (groupKey(id) != groupKey(liveId)) switchTo(id); closePanels() }, onClose = { closePanels() },
                onLongPick = { ch, list -> closePanels(); channelMenu(ch, list) },
                modifier = Modifier.align(Alignment.BottomCenter))
        }

        // ----- Options : pistes audio, sous-titres, format -----
        val optGuard = remember(optionsVisible, pastOpen) { OkGuard(android.os.SystemClock.uptimeMillis()) }
        if (optionsVisible && pastOpen) {
            val chId = if (target is PlayerTarget.Timeshift) target.channelId else liveId
            val chGroup = catalog.liveGroupById[chId]
            val archCh = chGroup?.variants?.let { v -> v.firstOrNull { it.id == chId && it.hasArchive } ?: v.firstOrNull { it.hasArchive } }
            LaunchedEffect(chId) {
                val nowS = System.currentTimeMillis() / 1000
                val eid = chGroup?.epgVariant?.id ?: chId
                pastList = runCatching { repo.fullEpg(eid).ifEmpty { repo.epg(eid) } }.getOrDefault(emptyList())
                    .filter { it.stop <= nowS }.sortedByDescending { it.start }.take(40)
            }
            SidePanel(Alignment.CenterEnd, optGuard) {
                val list = pastList
                LazyColumn(verticalArrangement = Arrangement.spacedBy(2.dp), contentPadding = PaddingValues(vertical = 8.dp, horizontal = 6.dp)) {
                    item { Text("ÉMISSIONS PASSÉES", fontSize = LucarneType.Caption, color = LucarneColors.Muted, fontWeight = FontWeight.Bold, modifier = Modifier.padding(12.dp, 6.dp)) }
                    if (list == null) item { Text("Chargement…", fontSize = LucarneType.Caption, color = LucarneColors.Muted, modifier = Modifier.padding(12.dp, 4.dp).focusRequester(panelFocus).focusable()) }
                    else if (list.isEmpty() || archCh == null) item { Text("Pas d'émission passée disponible", fontSize = LucarneType.Caption, color = LucarneColors.Muted, modifier = Modifier.padding(12.dp, 4.dp).focusRequester(panelFocus).focusable()) }
                    else itemsIndexed(list) { i, e ->
                        ListRow("${hhmm(e.start)}  ${e.title}", secondary = dateFr(e.start), modifier = if (i == 0) Modifier.focusRequester(panelFocus) else Modifier) {
                            onSwitch(Routes.playTs(archCh.id, e.start, ((e.stop - e.start) / 60).toInt().coerceAtLeast(1)))
                        }
                    }
                }
            }
        } else if (optionsVisible) {
            SidePanel(Alignment.CenterEnd, optGuard) {
                val audio = trackOptions(tracks, C.TRACK_TYPE_AUDIO)
                val text = trackOptions(tracks, C.TRACK_TYPE_TEXT)
                // Qualité : les autres versions de la même chaîne / du même film (le film reprend au même moment)
                val qualities: List<PickOption> = when (target) {
                    is PlayerTarget.Live -> catalog.liveGroupById[liveId]?.variants?.let { liveOptions(catalog, it) }.orEmpty()
                    is PlayerTarget.Vod -> catalog.vodGroupById[vodId]?.variants?.let { vodOptions(catalog, it) }.orEmpty()
                    is PlayerTarget.Episode -> catalog.seriesGroupById[serId]?.variants?.let { seriesOptions(catalog, it) }.orEmpty()
                    else -> emptyList()
                }
                val currentId = if (isLive) liveId else if (target is PlayerTarget.Episode) serId else vodId
                // Replay de l'émission en cours (si la chaîne, ou une autre de ses qualités, a le replay)
                val archiveCh = if (!isLive) null else catalog.liveGroupById[liveId]?.variants?.let { v -> v.firstOrNull { it.id == liveId && it.hasArchive } ?: v.firstOrNull { it.hasArchive } }
                val nowProg = if (isLive) epg.nowEntry() else null
                val canRestart = archiveCh != null && nowProg != null
                val histOk = (isLive && archiveCh != null) || (target is PlayerTarget.Timeshift && catalog.liveGroupById[target.channelId]?.variants?.any { it.hasArchive } == true)
                val topTaken = histOk || canRestart || target is PlayerTarget.Timeshift
                LazyColumn(verticalArrangement = Arrangement.spacedBy(2.dp), contentPadding = PaddingValues(vertical = 8.dp, horizontal = 6.dp)) {
                    if (histOk) item {
                        ListRow("↺  Émissions passées", secondary = "Choisir un replay parmi les émissions précédentes", modifier = Modifier.focusRequester(panelFocus)) { pastList = null; pastOpen = true }
                    }
                    if (canRestart) item {
                        ListRow("↺  Depuis le début de l'émission", secondary = "${nowProg!!.title} · depuis ${hhmm(nowProg.start)}") {
                            onSwitch(Routes.playTs(archiveCh!!.id, nowProg.start, ((nowProg.stop - nowProg.start) / 60).toInt().coerceAtLeast(1)))
                        }
                    }
                    if (target is PlayerTarget.Timeshift) item {
                        ListRow("●  Revenir au direct", secondary = "La chaîne en direct, maintenant", modifier = if (histOk) Modifier else Modifier.focusRequester(panelFocus)) {
                            onSwitch(Routes.playLive(target.channelId, CAT_ALL))
                        }
                    }
                    if (isLive && tsActive && liveDelay >= 10_000) {
                        item { ListRow("●  Revenir au direct", secondary = "−" + msToClock(liveDelay), modifier = if (topTaken) Modifier else Modifier.focusRequester(panelFocus)) { goLive(); closePanels() } }
                    }
                    if (isLive && tsActive && recordings != null) item {
                        val r = recNow
                        if (r != null) ListRow("■  Arrêter l'enregistrement", secondary = "Depuis ${hhmm(r.start / 1000)}" + if (r.until > 0) " · s'arrête à ${hhmm(r.until / 1000)}" else "") { closePanels(); recordings.finish(); android.widget.Toast.makeText(ctx, "Enregistrement gardé : il est sur l'accueil.", android.widget.Toast.LENGTH_LONG).show() }
                        else ListRow("●  Enregistrer", secondary = "Tant que cette chaîne reste à l'écran") {
                            closePanels()
                            val g = catalog.liveGroupById[liveId]; val nowMs = System.currentTimeMillis()
                            fun go(until: Long) { recordings.start(nowProg?.title ?: g?.title ?: title, g?.title ?: title, g?.icon ?: channel?.icon, g?.key ?: "#$liveId", until)?.let { m -> android.widget.Toast.makeText(ctx, m, android.widget.Toast.LENGTH_LONG).show() }; overlayTick++ }
                            menu(MenuSpec("Enregistrer", nowProg?.title ?: g?.title, listOfNotNull(
                                nowProg?.let { p -> MenuAction("Jusqu'à la fin de l'émission", "Vers ${hhmm(p.stop)}, plus 5 minutes") { go(p.stop * 1000 + 5 * 60_000) } },
                                MenuAction("Pendant 30 minutes") { go(nowMs + 30 * 60_000L) }, MenuAction("Pendant 1 heure") { go(nowMs + 60 * 60_000L) }, MenuAction("Pendant 2 heures") { go(nowMs + 120 * 60_000L) },
                                MenuAction("Jusqu'à ce que j'arrête") { go(0) }), back = rootFocus))
                        }
                    }
                    // la suite de la chaîne : rappel en un geste (une fois, tous les jours, chaque semaine)
                    epg.nextEntry()?.takeIf { isLive }?.let { nx ->
                        item {
                            val has = reminders.covering(reminderFor(repo, liveId, nx)) != null
                            ListRow(if (has) "🔔  Rappel prévu" else "🔔  Me prévenir", secondary = "À suivre ${hhmm(nx.start)} · ${nx.title}") {
                                closePanels(); remindNext(liveId, epg)
                            }
                        }
                    }
                    item {
                        val f = finMinuterie
                        ListRow("Minuterie", secondary = if (f > 0) "Arrêt à ${hhmm(f / 1000)}" else "S'endormir devant, sans rater la suite") {
                            closePanels()
                            menu(MenuSpec("Minuterie", if (f > 0) "Arrêt prévu à ${hhmm(f / 1000)}" else null, Minuterie.CHOIX.map { n -> MenuAction("Arrêter dans $n min") { Minuterie.dans(n); tsNote = "La lecture s'arrêtera à ${hhmm(System.currentTimeMillis() / 1000 + n * 60L)}" } } +
                                listOfNotNull(if (f > 0) MenuAction("Annuler l'arrêt") { Minuterie.annuler(); tsNote = "Minuterie annulée" } else null), back = rootFocus))
                        }
                    }
                    if (target is PlayerTarget.Vod || target is PlayerTarget.Episode) item {
                        fun nom(v: Float) = if (v == 1f) "Normale" else v.toString().removeSuffix(".0").replace('.', ',') + "×"
                        ListRow("Vitesse", secondary = nom(vitesse)) {
                            closePanels()
                            menu(MenuSpec("Vitesse", null, listOf(0.75f, 1f, 1.25f, 1.5f, 2f).map { v -> MenuAction((if (v == vitesse) "✓  " else "") + nom(v)) { player.setPlaybackSpeed(v); vitesse = v
                                // un son envoyé tel quel à l'ampli garde sa vitesse : on dit ce qui se passe vraiment
                                scope.launch { delay(900); val reel = player.playbackParameters.speed; if (reel != v) { vitesse = reel; tsNote = "Vitesse indisponible avec ce son" } } } }, back = rootFocus))
                        }
                    }
                    // films : la version (langue et qualité) est toujours visible, même seule
                    if (qualities.size > 1 || (target is PlayerTarget.Vod && qualities.isNotEmpty())) {
                        item { Text(if (target is PlayerTarget.Vod || target is PlayerTarget.Episode) "VERSION · LANGUE ET QUALITÉ" else "QUALITÉ", fontSize = LucarneType.Caption, color = LucarneColors.Muted, fontWeight = FontWeight.Bold, modifier = Modifier.padding(12.dp, 6.dp)) }
                        if (isLive && liveAutoPref) item {
                            ListRow("Auto", secondary = if (autoQuality && capId >= 0) "Actif · baisse si le réseau faiblit, remonte jusqu'à ${qualities.firstOrNull { it.id == capId }?.label ?: "la qualité choisie"}" else "S'adapte au réseau", selected = autoQuality) { autoQuality = true; capId = -1; abr.clearStalls(); closePanels() }
                        }
                        items(qualities, key = { "q" + it.id }) { o ->
                            val mod = if (o.id == currentId && !topTaken && !(isLive && tsActive && liveDelay >= 10_000)) Modifier.focusRequester(panelFocus) else Modifier
                            ListRow(o.label, modifier = mod,
                                secondary = if (isLive && o.id == capId && currentId != capId && autoQuality) "Choisie · baissée pour le moment (réseau lent)" else o.secondary,
                                selected = if (isLive && capId >= 0) o.id == capId else o.id == currentId && !(isLive && autoQuality && liveAutoPref)) {
                                // direct : la qualité choisie devient le plafond ; l'automatique (s'il est activé) peut descendre puis y remonter
                                if (isLive) { capId = o.id; autoQuality = liveAutoPref; abr.clearStalls() }
                                // retenue pour ce titre (et en tête de la fenêtre de choix des autres)
                                val gk = if (isLive) catalog.liveGroupById[liveId]?.key else if (target is PlayerTarget.Episode) catalog.seriesGroupById[serId]?.key else catalog.vodGroupById[vodId]?.key
                                if (gk != null && target !is PlayerTarget.Episode) scope.launch { repo.prefs.setQuality(if (isLive) "live" else "vod", gk, o.label) }   // épisodes : retenue seulement si le changement a lieu (plus bas)
                                if (o.id != currentId) {
                                    if (isLive) liveId = o.id
                                    else if (target is PlayerTarget.Episode) {
                                        // même saison / même épisode dans l'autre version, repris au même moment ; si elle ne l'a pas : on reste
                                        val cur = episodes.firstOrNull { it.id == epId }
                                        val at = player.currentPosition; val oldKey = "ep:$serId:$epId"
                                        scope.launch {
                                            val other = repo.seriesInfo(o.id)?.seasons?.entries?.sortedBy { it.key }?.flatMap { it.value }.orEmpty()
                                            val same = other.firstOrNull { cur != null && it.season == cur.season && it.number == cur.number }
                                            if (same == null) tsNote = "Cet épisode n'existe pas dans cette version"
                                            else if (epId == cur?.id) {   // pas d'« Épisode suivant » pendant le chargement
                                                if (gk != null) repo.prefs.setQuality("series", gk, o.label)
                                                repo.prefs.removeContinue(oldKey)   // plus de carte « Reprendre » sur l'ancienne version
                                                upNext = null; vodSwitchAt = at; episodes = other; serId = o.id; epId = same.id
                                            }
                                        }
                                    }
                                    else { saveProgress(); vodSwitchAt = player.currentPosition; vodId = o.id }
                                }
                                closePanels()
                            }
                        }
                    }
                    item { Text("FORMAT D'IMAGE", fontSize = LucarneType.Caption, color = LucarneColors.Muted, fontWeight = FontWeight.Bold, modifier = Modifier.padding(12.dp, if (qualities.size > 1) 10.dp else 6.dp, 12.dp, 6.dp)) }
                    items(listOf("Ajusté", "Zoom", "Étiré").withIndex().toList()) { (i, label) ->
                        val mod = if (i == 0 && qualities.size <= 1 && !topTaken) Modifier.focusRequester(panelFocus) else Modifier
                        ListRow(label, modifier = mod, selected = aspect == i) { aspect = i; CoroutineScope(Dispatchers.IO).launch { repo.prefs.setAspect(i) } }
                    }
                    item { Text("AUDIO", fontSize = LucarneType.Caption, color = LucarneColors.Muted, fontWeight = FontWeight.Bold, modifier = Modifier.padding(12.dp, 10.dp, 12.dp, 6.dp)) }
                    if (audio.isEmpty()) item { Text("Une seule piste", fontSize = LucarneType.Caption, color = LucarneColors.Muted, modifier = Modifier.padding(12.dp, 4.dp)) }
                    items(audio) { o ->
                        ListRow(o.label, selected = o.group?.isTrackSelected(o.index) == true) {
                            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                                .setOverrideForType(TrackSelectionOverride(o.group!!.mediaTrackGroup, o.index)).build()
                            closePanels()
                        }
                    }
                    item { Text("SOUS-TITRES", fontSize = LucarneType.Caption, color = LucarneColors.Muted, fontWeight = FontWeight.Bold, modifier = Modifier.padding(12.dp, 10.dp, 12.dp, 6.dp)) }
                    item {
                        val off = text.none { it.group?.isSelected == true }
                        ListRow("Désactivés", selected = off) {
                            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
                            closePanels()
                        }
                    }
                    if (target is PlayerTarget.Vod || target is PlayerTarget.Episode) item {
                        ListRow("Chercher des sous-titres", secondary = if (io.lucarne.tv.data.SubsKey.get(ctx) == null) "Avec une clé OpenSubtitles gratuite : Réglages, Contenus" else "Sur OpenSubtitles, en français") {
                            closePanels(); if (io.lucarne.tv.data.SubsKey.get(ctx) == null) tsNote = "Ajoute d'abord ta clé OpenSubtitles : Réglages, Contenus." else { player.pause(); subsOpen = true }
                        }
                    }
                    if (subFile != null && subFile?.first == resumeKey()) item {
                        val v = if (subShift == 0) "aucun" else (if (subShift > 0) "+" else "−") + String.format(java.util.Locale.FRANCE, "%.1f s", kotlin.math.abs(subShift) / 2f)
                        Column {
                            ListRow("Retarder les sous-titres", secondary = "Décalage : $v") { subShift++ }
                            ListRow("Avancer les sous-titres", secondary = "Par demi-seconde") { subShift-- }
                        }
                    }
                    items(text) { o ->
                        ListRow(o.label, selected = o.group?.isTrackSelected(o.index) == true) {
                            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                                .setOverrideForType(TrackSelectionOverride(o.group!!.mediaTrackGroup, o.index)).build()
                            closePanels()
                        }
                    }
                }
            }
        }

        if (subsOpen) {
            val ep = episodes.firstOrNull { it.id == epId }
            val ids = if (target is PlayerTarget.Episode) catalog.seriesGroupById[serId]?.variants?.map { it.tmdb } else catalog.vodGroupById[vodId]?.variants?.map { it.tmdb }
            SubtitlesDialog(stripYear(title), Regex("\\((\\d{4})\\)\\s*$").find(title)?.groupValues?.get(1)?.toIntOrNull(), ids?.firstOrNull { it > 0 } ?: 0, ep?.takeIf { target is PlayerTarget.Episode }?.let { it.season to it.number },
                onPick = { f -> subsOpen = false; resumeKey()?.let { k -> subFile = k to f; subShift = 0; subApplied = 0; subAuto = true; play(lastUrl, player.currentPosition) }; runCatching { rootFocus.requestFocus() } },
                onClose = { subsOpen = false; player.play(); runCatching { rootFocus.requestFocus() } })
        }
        recNow?.takeIf { overlayVisible && !optionsVisible && !listVisible }?.let {
            Text("● Enregistrement", fontSize = LucarneType.Caption, color = Color.White, fontWeight = FontWeight.SemiBold, modifier = Modifier.align(Alignment.TopStart).padding(28.dp)
                .background(LucarneColors.Live, RoundedCornerShape(16.dp)).padding(horizontal = 14.dp, vertical = 6.dp))
        }

        // Replay : « Émission terminée ? » à l'heure de fin annoncée — discret, sans pause ; sans rien toucher, la lecture continue
        if (endPrompt && target is PlayerTarget.Timeshift && error == null) {
            EndPrompt(Modifier.align(Alignment.TopEnd))
        }

        // Épisode suivant : décompte de 10 s, OK pour lancer tout de suite, Retour pour rester
        upNext?.let { nx -> UpNext(nx, poster, countdown = upNextAuto,
            onPlay = { saveProgress(); upNext = null; epId = nx.id },   // lancé pendant le générique : l'épisode compte comme vu
            onCancel = { upNext = null; upNextAuto = false; upNextDismissed = epId },
            modifier = Modifier.align(Alignment.BottomEnd)) }
    }
}

/** Encart de fin annoncée d'un replay : « OK Continuer » (par défaut : sans rien toucher, la lecture continue) ou
 *  « Haut Revenir au direct ». Il ne prend pas le focus : avance et recul restent disponibles. */
/** Panneau des surcouches du lecteur : verre gris, liseré blanc discret (style gris anthracite). */
private fun Modifier.playerPanel(): Modifier = this
    .background(LucarneColors.Panel.copy(alpha = 0.9f), RoundedCornerShape(20.dp))
    .border(1.dp, Color.White.copy(alpha = 0.13f), RoundedCornerShape(20.dp))

@Composable
private fun EndPrompt(modifier: Modifier) {
    Column(modifier.padding(start = 48.dp, end = 48.dp, top = 27.dp).width(400.dp).playerPanel().padding(18.dp)) {
        Text("Émission terminée ?", fontSize = LucarneType.TitleSmall, fontWeight = FontWeight.Bold, color = Color.White)
        Text("L'heure de fin annoncée est passée. La lecture continue.", fontSize = LucarneType.Label, color = LucarneColors.Muted)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            KeyHint("OK", "Continuer", primary = true)
            KeyHint("▲", "Revenir au direct")
        }
    }
}

@Composable
private fun KeyHint(key: String, label: String, primary: Boolean = false) {
    Row(Modifier.background(if (primary) Color.White else Color.White.copy(alpha = 0.14f), RoundedCornerShape(50))
        .padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(key, fontSize = LucarneType.Caption, fontWeight = FontWeight.Bold, color = if (primary) Color.White else LucarneColors.Bg,
            modifier = Modifier.background(if (primary) LucarneColors.Bg else Color.White, RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 1.dp))
        Spacer(Modifier.width(8.dp))
        Text(label, fontSize = LucarneType.Label, fontWeight = FontWeight.SemiBold, color = if (primary) LucarneColors.Bg else Color.White)
    }
}

@Composable
private fun UpNext(ep: Episode, poster: String?, onPlay: () -> Unit, onCancel: () -> Unit, modifier: Modifier, countdown: Boolean = true) {
    var left by remember(ep.id, countdown) { mutableIntStateOf(8) }
    val focus = remember { FocusRequester() }
    androidx.activity.compose.BackHandler { onCancel() }
    LaunchedEffect(ep.id, countdown) {
        runCatching { focus.requestFocus() }
        if (!countdown) return@LaunchedEffect   // pendant le générique : proposé, jamais lancé tout seul
        while (left > 0) { kotlinx.coroutines.delay(1000); left-- }
        onPlay()
    }
    Row(modifier.padding(end = 48.dp, bottom = 27.dp).width(540.dp).background(LucarneColors.Panel, RoundedCornerShape(20.dp)).playerPanel().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(72.dp, 108.dp).clip(RoundedCornerShape(8.dp)).background(posterBrush(ep.title))) {
            if (poster != null) Img(poster, null, Modifier.fillMaxSize(), ContentScale.Crop)
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(if (countdown) "Épisode suivant dans $left s" else "Épisode suivant", fontSize = LucarneType.Label, color = LucarneColors.Muted, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            Text("S${ep.season} E${ep.number} · ${cleanEpisodeTitle(ep.title)}", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LucarneButton("▶  Lire", modifier = Modifier.focusRequester(focus), small = true) { onPlay() }
                LucarneButton("Rester ici", small = true) { onCancel() }
            }
            Spacer(Modifier.height(10.dp))
            if (countdown) ProgressBar(1f - left / 8f, Modifier.fillMaxWidth(), Color.White, 3.dp)
        }
    }
}

private fun trackOptions(tracks: Tracks, type: Int): List<TrackOption> {
    val out = ArrayList<TrackOption>()
    for (g in tracks.groups) {
        if (g.type != type) continue
        for (i in 0 until g.length) {
            if (!g.isTrackSupported(i)) continue
            val f = g.getTrackFormat(i)
            val lang = f.language?.takeIf { it.isNotBlank() && it != "und" && it != "unknown" }
                ?.let { Locale(it).getDisplayLanguage(Locale.FRANCE).replaceFirstChar { c -> c.uppercase() } }
            val label = if (type == C.TRACK_TYPE_AUDIO) {
                // « Français · 5.1 E-AC3 », « Anglais · Stéréo AAC » ; sans langue : « Piste 1 · Stéréo AAC »
                val tech = listOfNotNull(audioChannels(f.channelCount), audioCodec(f.sampleMimeType ?: f.codecs)).joinToString(" ")
                listOfNotNull(lang ?: f.label?.takeIf { it.isNotBlank() } ?: "Piste ${out.size + 1}", tech.ifBlank { null }).joinToString(" · ")
            } else listOfNotNull(f.label, lang).distinct().joinToString(" · ").ifBlank { "Piste ${out.size + 1}" }
            out += TrackOption(label, g, i)
        }
    }
    // langues limitées aux siennes (idée Stremio 6.2) : français et anglais (+ pistes sans langue) ; jamais une liste vide
    val mine = out.filter { o -> val l = o.group?.getTrackFormat(o.index)?.language?.lowercase().orEmpty()
        l.isBlank() || l == "und" || l == "unknown" || l.startsWith("fr") || l.startsWith("en") }
    return if (mine.isNotEmpty() && mine.size < out.size) mine else out
}

@Composable
private fun SidePanel(align: Alignment, guard: OkGuard? = null, content: @Composable BoxScope.() -> Unit) {
    // guard : l'appui sur OK qui a ouvert le panneau (ou la liste) ne doit pas « cliquer » sa 1re ligne au relâchement / en répétition
    Box(Modifier.fillMaxSize().onPreviewKeyEvent { guard?.swallow(it.nativeKeyEvent) ?: false }) {
        // panneau de verre gris dans les marges de sécurité (options, chaînes)
        Box(Modifier.align(align).padding(start = 48.dp, end = 48.dp, top = 27.dp, bottom = 27.dp).fillMaxHeight().width(380.dp)
            .playerPanel().padding(16.dp), content = content)
    }
}

@Composable
/** [title] = nom propre du groupe (« France 4 »), [quality] = petite puce (« FHD »). */
private fun LiveOverlay(ch: LiveChannel, num: Int, epg: List<EpgEntry>, modifier: Modifier, title: String = ch.name, quality: String? = null, restartHint: Boolean = false, peek: Int = 0,
                        /** en pause ou en retard sur le direct : « DIFFÉRÉ » à la place de « EN DIRECT » */ delayed: Boolean = false) {
    val now = epg.nowEntry(); val next = epg.nextEntry()
    val dark = rememberDarkLogo(ch.icon)
    Box(modifier.fillMaxWidth().drawBehind { drawBaked(BakedGradient.vertical(0f to Color.Transparent, 0.12f to Color.Black.copy(alpha = 0.3f), 0.32f to Color.Black.copy(alpha = 0.72f), 1f to Color.Black.copy(alpha = 0.94f))) }
        .padding(start = 48.dp, end = 48.dp, top = 90.dp, bottom = 27.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PeekArrow("◀", active = peek < 0)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ChannelLogoTile(ch.icon, title, 72.dp, 44.dp, dark, 10.dp)
                    Spacer(Modifier.width(12.dp))
                    if (num > 0) { Text("$num", fontSize = LucarneType.TitleSmall, fontWeight = FontWeight.Bold, color = LucarneColors.Muted); Spacer(Modifier.width(8.dp)) }
                    Text(title, color = Color.White, fontSize = LucarneType.Title, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    Spacer(Modifier.width(12.dp)); if (delayed) OutlineBadge("DIFFÉRÉ", 13) else LiveBadgeText()
                    if (quality != null) { Spacer(Modifier.width(8.dp)); OutlineBadge(quality) }
                    Spacer(Modifier.weight(1f))
                    Text(hhmm(System.currentTimeMillis() / 1000), color = Color.White, fontSize = LucarneType.Title, fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.height(8.dp))
                // chaîne sans guide : une mention discrète plutôt qu'un gros « Programme indisponible »
                if (now != null) Text(now.title, color = Color.White, fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                else Text("Pas d'information sur le programme", color = LucarneColors.Muted, fontSize = LucarneType.TitleSmall, maxLines = 1)
                now?.description?.takeIf { it.isNotBlank() }?.let { Text(it, color = Color.White.copy(alpha = 0.82f), fontSize = LucarneType.Body, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                if (now != null) {
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(hhmm(now.start), color = Color.White, fontSize = LucarneType.Label)
                        Spacer(Modifier.width(12.dp))
                        ProgressBar(now.progress(), Modifier.weight(1f), Color.White, 4.dp)
                        Spacer(Modifier.width(12.dp))
                        Text(hhmm(now.stop), color = Color.White, fontSize = LucarneType.Label)
                    }
                }
                Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (next != null) Text("À suivre  ·  ${hhmm(next.start)}  ${next.title}", color = LucarneColors.Muted, fontSize = LucarneType.Label, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    if (restartHint) Text("▲  ↺ depuis le début", color = Color.White.copy(alpha = 0.85f), fontSize = LucarneType.Label, maxLines = 1, softWrap = false)
                }
            }
            Spacer(Modifier.width(16.dp))
            PeekArrow("▶", active = peek > 0)
        }
    }
}

/** Flèche du bandeau de la chaîne : discrète, blanche quand la chaîne de ce côté est montrée. */
@Composable
private fun PeekArrow(glyph: String, active: Boolean) {
    Box(Modifier.size(40.dp).background(if (active) Color.White else Color.White.copy(alpha = 0.12f), RoundedCornerShape(50)), contentAlignment = Alignment.Center) {
        Text(glyph, color = if (active) LucarneColors.Bg else Color.White.copy(alpha = 0.6f), fontSize = LucarneType.BodyLarge)
    }
}

/** Bulle au-dessus de la flèche : la chaîne précédente / suivante et ce qui y passe ; OK pour y aller. */
@Composable
private fun ZapPeekBubble(repo: Repository, ch: LiveChannel, num: Int, peek: Int, modifier: Modifier, bottom: androidx.compose.ui.unit.Dp = 230.dp) {
    val catalog = repo.catalog ?: return
    val eid = catalog.liveGroupById[ch.id]?.epgVariant?.id ?: ch.id
    var now by remember(eid) { mutableStateOf<EpgEntry?>(null) }
    LoadEffect(eid) { now = runCatching { repo.epg(eid) }.getOrDefault(emptyList()).nowEntry() }
    val dark = rememberDarkLogo(ch.icon)
    val label = when (peek) { -1 -> "Chaîne précédente"; 1 -> "Chaîne suivante"; else -> if (peek < 0) "${-peek} chaînes avant" else "$peek chaînes après" }
    Row(modifier.padding(start = 48.dp, end = 48.dp, bottom = bottom).width(440.dp).playerPanel().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
        ChannelLogoTile(ch.icon, ch.name, 84.dp, 52.dp, dark, 10.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(label, fontSize = LucarneType.Caption, fontWeight = FontWeight.SemiBold, color = LucarneColors.Muted)
            Text((if (num > 0) "$num  " else "") + (catalog.liveGroupById[ch.id]?.title ?: ch.name), color = Color.White, fontSize = LucarneType.TitleSmall, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(now?.let { "${hhmm(it.start)}  ${it.title}" } ?: " ", color = Color.White.copy(alpha = 0.8f), fontSize = LucarneType.Label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("OK : regarder  ·  Retour : rester ici", color = LucarneColors.Muted, fontSize = LucarneType.Caption, maxLines = 1, softWrap = false)
        }
    }
}

/**
 * Commandes d'un film, d'un épisode ou d'un replay : titre, barre avec curseur blanc,
 * temps écoulé et restant, gros bouton lecture/pause blanc, heure de fin prévue.
 */
/** Boutons du lecteur des films et épisodes. */
internal enum class VodAction(val label: String) {
    PLAY(""), BACK10("«  10 s"), FWD10("10 s  »"), SKIPINTRO("Passer le générique"), TRACKS("Audio et sous-titres"), NEXT("Épisode suivant  ▶❚"), RESTART("↺  Recommencer"), LIVE("●  Direct")
}

@Composable
private fun VodActionButton(a: VodAction, selected: Boolean, playing: Boolean) {
    val bg = if (selected) Color.White else Color.White.copy(alpha = 0.14f)
    val fg = if (selected) LucarneColors.Bg else Color.White
    if (a == VodAction.PLAY) {
        Box(Modifier.size(56.dp).background(bg, RoundedCornerShape(50)), contentAlignment = Alignment.Center) {
            Text(if (playing) "❚❚" else "▶", color = fg, fontSize = LucarneType.Title, fontWeight = FontWeight.Bold)
        }
    } else {
        Box(Modifier.height(44.dp).background(bg, RoundedCornerShape(50)).padding(horizontal = 20.dp), contentAlignment = Alignment.Center) {
            Text(a.label, color = fg, fontSize = LucarneType.Body, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

@Composable
private fun VodOverlay(title: String, subtitle: String, playing: Boolean, position: Long, duration: Long, modifier: Modifier,
                       overrunMs: Long = 0L, note: String? = null, early: Long = 0L,
                       /** rangée de boutons ; [sel] = bouton sélectionné, -1 = la barre de progression */
                       actions: List<VodAction> = emptyList(), sel: Int = -1) {
    Column(modifier.fillMaxWidth().drawBehind { drawBaked(BakedGradient.vertical(0f to Color.Transparent, 0.12f to Color.Black.copy(alpha = 0.3f), 0.32f to Color.Black.copy(alpha = 0.72f), 1f to Color.Black.copy(alpha = 0.94f))) }
        .padding(start = 48.dp, end = 48.dp, top = 90.dp, bottom = 27.dp)) {
        Text(title, color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (subtitle.isNotBlank()) Text(subtitle, color = Color.White.copy(alpha = 0.75f), fontSize = LucarneType.Body, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(16.dp))
        // barre de lecture : piste blanche à 30 %, partie lue en blanc, curseur rond
        val p = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
        BoxWithConstraints(Modifier.fillMaxWidth().height(14.dp)) {
            Box(Modifier.align(Alignment.CenterStart).fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = 0.3f))) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(p).background(Color.White)) }
            // curseur plus gros quand c'est la barre qui est sélectionnée (Gauche / Droite avancent et reculent)
            val thumb = if (actions.isNotEmpty() && sel < 0) 20.dp else 14.dp
            Box(Modifier.align(Alignment.CenterStart).offset(x = maxWidth * p - thumb / 2).size(thumb).background(Color.White, RoundedCornerShape(50)))
        }
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            // replay avant le début annoncé : temps restant avant l'heure du guide, en négatif
            Text(if (early > 0) "−" + msToClock(early) else msToClock(position), color = Color.White, fontSize = LucarneType.Body, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
            Spacer(Modifier.weight(1f))
            // replay au-delà de la fin annoncée : temps de dépassement (+) au lieu d'un « −00:00 » figé
            if (overrunMs > 0) Text("+" + msToClock(overrunMs), color = Color.White, fontSize = LucarneType.Body, maxLines = 1, softWrap = false)
            else Text(if (duration > 0) "−" + msToClock(duration - position) + (if (actions.isNotEmpty()) "  ·  fin à " + endClock(duration - position) else "") else "",
                color = Color.White.copy(alpha = 0.8f), fontSize = LucarneType.Body, maxLines = 1, softWrap = false)
        }
        Spacer(Modifier.height(12.dp))
        if (actions.isNotEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                actions.forEachIndexed { i, a -> VodActionButton(a, selected = i == sel, playing = playing) }
            }
            return@Column
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(56.dp).background(Color.White, RoundedCornerShape(50)), contentAlignment = Alignment.Center) {
                Text(if (playing) "❚❚" else "▶", color = LucarneColors.Bg, fontSize = LucarneType.Title, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.width(14.dp))
            Text(if (playing) "Lecture" else "Pause", color = LucarneColors.Muted, fontSize = LucarneType.Label, maxLines = 1, softWrap = false)
            Spacer(Modifier.weight(1f))
            if (note != null) Text(note, color = LucarneColors.Muted, fontSize = LucarneType.Label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            else if (duration > 0) {
                val end = java.text.SimpleDateFormat("HH:mm", java.util.Locale.FRANCE).format(java.util.Date(System.currentTimeMillis() + duration - position))
                Text("Se termine à $end", color = LucarneColors.Muted, fontSize = LucarneType.Label, maxLines = 1, softWrap = false)
            }
        }
    }
}

/** Bandeau du différé : EN DIRECT ou le retard, la pause, et la barre de ce qui est gardé sur l'appareil. */
@Composable
internal fun TimeshiftBar(paused: Boolean, delayMs: Long, windowMs: Long, modifier: Modifier) {
    val live = delayMs < 10_000 && !paused
    Column(modifier.width(560.dp).playerPanel().padding(horizontal = 18.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (live) LiveBadgeText() else Text(if (paused) "❚❚  En pause" else "Différé", fontSize = LucarneType.BodyLarge, fontWeight = FontWeight.Bold, color = Color.White)
            if (!live) { Spacer(Modifier.width(12.dp)); OutlineBadge("DIFFÉRÉ −" + msToClock(delayMs)) }
            Spacer(Modifier.weight(1f))
            val kept = (windowMs / 60_000).let { if (it < 1) "moins d'1 min" else "$it min" }
            Text("Gardé : $kept", fontSize = LucarneType.Caption, color = LucarneColors.Muted, maxLines = 1, softWrap = false)
        }
        Spacer(Modifier.height(10.dp))
        // barre : tout ce qui est gardé ; la partie blanche = jusqu'où l'on regarde ; à droite = le direct
        val w = maxOf(windowMs, 1L)
        val at = (1f - delayMs.toFloat() / w).coerceIn(0f, 1f)
        ProgressBar(at, Modifier.fillMaxWidth(), Color.White, 5.dp)
        Spacer(Modifier.height(8.dp))
        Text(if (live) "OK : pause   ·   ◀◀ : revenir en arrière"
            else "OK : ${if (paused) "reprendre" else "pause"}   ·   ◀◀ ▶▶ : 10 s   ·   ▲ : revenir au direct",
            fontSize = LucarneType.Caption, color = LucarneColors.Muted)
    }
}

/** 1 → Mono, 2 → Stéréo, 6 → 5.1, 8 → 7.1 ; inconnu → rien. */
internal fun audioChannels(n: Int): String? = when {
    n <= 0 -> null
    n == 1 -> "Mono"
    n == 2 -> "Stéréo"
    else -> "${n - 1}.1"
}

/** Type MIME ou codec → nom lisible (« audio/eac3 » → « E-AC3 »). */
internal fun audioCodec(mime: String?): String? {
    val m = mime?.lowercase() ?: return null
    return when {
        "eac3-joc" in m -> "E-AC3 Atmos"
        "eac3" in m || "ec-3" in m -> "E-AC3"
        "ac3" in m || "ac-3" in m -> "AC3"
        "true-hd" in m || "truehd" in m -> "TrueHD"
        "dts" in m -> "DTS"
        "mp4a" in m || "aac" in m -> "AAC"
        "mpeg" in m || "mp3" in m -> "MP3"
        "opus" in m -> "Opus"
        "vorbis" in m -> "Vorbis"
        "flac" in m -> "FLAC"
        else -> null
    }
}
/** Couche affichée avant la 1re image : couleurs du titre, affiche (ou logo de chaîne) nette, titre, « Chargement… ». */
@Composable
private fun PreRoll(title: String, subtitle: String, image: String?, logo: Boolean, note: String? = null) {
    Box(Modifier.fillMaxSize().background(LucarneColors.Bg), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (image != null) {
                if (logo) ChannelLogoTile(image, title, 180.dp, 110.dp, rememberDarkLogo(image), 14.dp)
                else Img(image, null, Modifier.height(240.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(12.dp)), ContentScale.Crop)
                Spacer(Modifier.height(18.dp))
            }
            Text(title, color = Color.White, fontSize = LucarneType.Headline, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.widthIn(max = 700.dp))
            if (subtitle.isNotBlank()) Text(subtitle, color = Color.White.copy(alpha = 0.7f), fontSize = LucarneType.Label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(14.dp))
            Text("Chargement…", color = LucarneColors.Muted, fontSize = LucarneType.Body)
            if (note != null) { Spacer(Modifier.height(6.dp)); Text(note, color = Color.White.copy(alpha = 0.7f), fontSize = LucarneType.Caption) }
        }
    }
}

/** Erreur du lecteur → phrase claire (le code technique reste en petit, utile pour un signalement). */
internal fun friendlyPlaybackError(code: String): String {
    val c = code.removePrefix("ERROR_CODE_")
    val msg = when {
        "TIMEOUT" in c || "CONNECTION_FAILED" in c || "NETWORK" in c -> "Le serveur ne répond pas. Vérifie la connexion Internet, puis réessaie."
        "BAD_HTTP_STATUS" in c -> "Le serveur refuse ce flux pour l'instant (indisponible, ou trop de connexions en même temps)."
        "FILE_NOT_FOUND" in c -> "Ce titre n'est plus disponible sur le serveur."
        "PARSING" in c -> "Le flux reçu est illisible. Une autre qualité marche souvent."
        "DECOD" in c || "AUDIO_TRACK" in c -> "Ce format n'est pas lu par cet appareil. Essaie une autre qualité."
        else -> "Lecture impossible pour le moment."
    }
    return "$msg\n($c)"
}
private const val SUB_ID = "lucarne-srt"
private const val ZAP_START_BYTES = 32 * 1024
/** Heure (ms depuis 1970) → « 18:31:05 », pour le journal du replay. */
private fun hhmmss(ms: Long): String = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.FRANCE).format(java.util.Date(ms))

/** Journal détaillé du lecteur (diagnostic seulement). */
private const val DEBUG_PLAYER = false

/** Démonstration de la barre du replay au-delà de la fin annoncée et de l'encart « Émission terminée ? » (ScreensTest). */
@Composable
internal fun ReplayDemo() {
    Box(Modifier.fillMaxSize().background(Color(0xFF1A3029))) {
        EndPrompt(Modifier.align(Alignment.TopEnd))
        VodOverlay("TF1", "↺ Replay · Star Academy, la quotidienne · depuis 17:30", true, 3_852_000L,
            io.lucarne.tv.data.ReplayTimeline.shownDurationMs(3_852_000L, 3_600_000L), Modifier.align(Alignment.BottomCenter),
            overrunMs = 252_000L, note = "Fin annoncée à 18:30 : la lecture continue · ensuite selon le guide : 18:30 Ici tout commence")
    }
}

/** Replay : recul permis avant l'heure de début annoncée. */
private const val EARLY_MAX_SEC = 15 * 60L

@Composable
internal fun PlayerOverlayDemo(repo: Repository, layer: String, frame: String?, ch: LiveChannel, epg: List<EpgEntry>, title: String, others: List<LiveChannel> = emptyList()) {
    val g = repo.catalog?.liveGroupById?.get(ch.id)
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Img(frame, null, Modifier.fillMaxSize(), ContentScale.Crop)
        when (layer) {
            "info" -> LiveOverlay(ch, ch.num, epg, Modifier.align(Alignment.BottomCenter), title = title, quality = "FHD", restartHint = g?.hasArchive == true)
            "voisine" -> { LiveOverlay(ch, ch.num, epg, Modifier.align(Alignment.BottomCenter), title = title, quality = "FHD", peek = 1)
                others.firstOrNull()?.let { ZapPeekBubble(repo, it, it.num, 1, Modifier.align(Alignment.BottomEnd)) } }
            "differe" -> { TimeshiftBar(paused = true, delayMs = 135_000, windowMs = 12 * 60_000L, modifier = Modifier.align(Alignment.TopCenter).padding(top = 27.dp))
                LiveOverlay(ch, ch.num, epg, Modifier.align(Alignment.BottomCenter), title = title, quality = "FHD", delayed = true) }
            "film" -> VodOverlay(title, "2018 · Anthony Russo, Joe Russo", playing = false, position = 252_000, duration = 8_940_000, modifier = Modifier.align(Alignment.BottomCenter),
                actions = listOf(VodAction.PLAY, VodAction.BACK10, VodAction.FWD10, VodAction.TRACKS, VodAction.NEXT, VodAction.RESTART), sel = 0)
            "suivant" -> UpNext(Episode(2, "Ghosts (MULTI) FHD - S01E02 - Y'a quelqu'un ?", 1, 2, "mp4", null, null, "00:22:00"), null, {}, {}, Modifier.align(Alignment.BottomEnd))
            "fin" -> EndPrompt(Modifier.align(Alignment.TopStart))
            "zapping" -> ZapStrip(repo, others, ch.id, remember { FocusRequester() }, {}, {}, modifier = Modifier.align(Alignment.BottomCenter))
        }
    }
}

/** Heure de fin prévue dans [remainingMs] (« 07:25 »). */
private fun endClock(remainingMs: Long): String =
    java.text.SimpleDateFormat("HH:mm", java.util.Locale.FRANCE).format(java.util.Date(System.currentTimeMillis() + remainingMs))

/** Portée à part : ce qui suit la position (chaque seconde) se redessine seul, sans repasser tout l'écran du lecteur. */
@Composable
private fun Isole(content: @Composable () -> Unit) = content()
