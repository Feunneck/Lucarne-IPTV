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
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
import io.lucarne.tv.ui.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Le lecteur est ouvert : quitter l'appli le réduit en fenêtre flottante au lieu de couper. */
object Flottant { val actif = androidx.compose.runtime.mutableStateOf(false) }

/** Les captures mettent ici un lecteur sans décodeur : l'ordinateur de compilation n'a ni son ni vidéo. */
internal var lecteurDeBanc: (() -> Player)? = null

private fun Activity.barres(cachees: Boolean) {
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
fun Lecteur(repo: Repository, cible: PlayerTarget, onSwitch: (PlayerTarget) -> Unit, onExit: () -> Unit) {
    val ctx = LocalContext.current; val act = ctx as? Activity
    val catalog = repo.catalog; val client = repo.client
    if (catalog == null || client == null) { Vide("Catalogue pas encore chargé", "Reviens dans un instant.", Modifier.statusBarsPadding()); return }
    val direct = cible is PlayerTarget.Live
    val scope = rememberCoroutineScope(); val feuille = LocalFeuille.current
    val conf = LocalConfiguration.current
    val couche = conf.screenWidthDp > conf.screenHeightDp && conf.screenHeightDp < 520   // téléphone tenu à l'horizontale
    var plein by rememberSaveable { mutableStateOf(false) }
    val seul = couche || plein || Flottant.actif.value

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

    val proprio = remember { StreamWatch.Owner("lecteur") }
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
    fun jouer(url: String, a: Long = 0) { if (arrete) { enAttente = true; if (a > 0) depart = a; return }; erreur = null; attend = true; fini = false; player.setMediaItem(MediaItem.fromUri(url), if (a > 0) a else C.TIME_UNSET); player.prepare(); player.play() }
    val episode = episodes.firstOrNull { it.id == id }; val suivant = if (cible is PlayerTarget.Episode) episodes.getOrNull(episodes.indexOfFirst { it.id == id }.let { if (it < 0) Int.MAX_VALUE else it + 1 }) else null

    /** Garde la position ; au bout de 94 %, le titre est vu et la suite se propose. */
    fun retenir() {
        val k = cle() ?: return; if (k != cleEnCours || player.duration <= 0) return
        val p = player.currentPosition; val d = player.duration; val t = titre; val s = sous; val im = affiche; val vu = FinDeTitre.atteinte(p, d); val ser = sid
        // relu ici : les rappels du lecteur gardent sinon l'épisode de la première image
        val i = episodes.indexOfFirst { it.id == id }; val ep = episodes.getOrNull(i); val n = if (i < 0) null else episodes.getOrNull(i + 1)
        CoroutineScope(Dispatchers.IO).launch {
            if (vu) { repo.prefs.markWatched(k); repo.prefs.removeContinue(k); if (ep != null) catalog.seriesGroupById[ser]?.key?.let { g -> repo.prefs.markWatched(Prefs.sharedEpisodeKey(g, ep.season, ep.number)) } }
            when { vu && n != null -> repo.prefs.saveNextEpisode("ep:$ser:${n.id}", t, im, "S${n.season} E${n.number} · ${n.title}"); vu -> repo.prefs.removeContinueAll(k); else -> repo.prefs.savePosition(k, p, d, t, im, s) }
        }
    }
    LaunchedEffect(id, sid, relance) {
        StreamWatch.takeOver(proprio)
        when (cible) {
            is PlayerTarget.Live -> {
                val g = catalog.liveGroupById[id]; val ch = catalog.liveById[id] ?: run { erreur = "Cette chaîne n'existe plus chez ton fournisseur."; return@LaunchedEffect }
                titre = g?.title ?: ch.name; affiche = g?.icon ?: ch.icon; secours = secours || repo.prefs.useTs.first()
                jouer(if (secours) client.liveUrlTs(id) else client.liveUrl(id))
                launch { delay(2_500); repo.prefs.setLastLive(id, titre, affiche) }
                epg = runCatching { repo.epg(g?.epgVariant?.id ?: id) }.getOrDefault(emptyList())
            }
            is PlayerTarget.Timeshift -> {
                titre = catalog.liveGroupById[id]?.title ?: "Replay"; affiche = catalog.liveGroupById[id]?.icon
                epg = runCatching { repo.fullEpg(id).ifEmpty { repo.epg(id) } }.getOrDefault(emptyList()); sous = epg.firstOrNull { it.start == cible.startSec }?.title ?: "Depuis ${hhmm(cible.startSec)}"
                val l = client.timeshiftCandidates(listOf(id) + catalog.liveGroupById[id]?.variants.orEmpty().filter { it.id != id && it.hasArchive }.map { it.id }, cible.startSec, cible.durationMin + 30)
                val i = ReplayProbe.pick(l, parallel = 1, timeoutMs = 2_500) { client.probe(it) }
                if (i < 0) erreur = "Ce replay ne répond pas pour le moment. Réessaie dans un instant." else { val d = depart.coerceAtLeast(0); depart = -1; jouer(l[i], d) }
            }
            is PlayerTarget.Vod -> {
                val v = catalog.vodById[id] ?: run { erreur = "Ce film n'existe plus chez ton fournisseur."; return@LaunchedEffect }; val g = catalog.vodGroupById[id]
                titre = stripYear(g?.title ?: v.name); affiche = g?.icon ?: v.icon; sous = catalog.vodLabel(v)
                val a = if (depart >= 0) depart else repo.prefs.getPosition("vod:$id").let { if (it > 15_000) it - 5_000 else it }; depart = -1; cleEnCours = "vod:$id"; jouer(client.vodUrl(v.id, v.ext), a)
            }
            is PlayerTarget.Episode -> {
                if (episodes.isEmpty()) episodes = repo.seriesInfo(sid)?.seasons?.let { s -> saisonsEnOrdre(s.keys).flatMap { s[it].orEmpty() } }.orEmpty()
                val e = episodes.firstOrNull { it.id == id } ?: run { erreur = "Cet épisode est introuvable."; return@LaunchedEffect }
                titre = stripYear(catalog.seriesGroupById[sid]?.title.orEmpty()); affiche = catalog.seriesGroupById[sid]?.cover; sous = "S${e.season} E${e.number} · ${cleanEpisodeTitle(e.title)}"
                val a = if (depart >= 0) depart else repo.prefs.getPosition("ep:$sid:$id").let { if (it > 15_000) it - 5_000 else it }; depart = -1; cleEnCours = "ep:$sid:$id"; jouer(client.seriesUrl(e.id, e.ext), a)
            }
        }
    }
    // passages connus (résumé, générique) et dernière demi-minute d'un épisode
    var passages by remember(id) { mutableStateOf<List<Passage>>(emptyList()) }
    LaunchedEffect(id, duree > 0) {
        val e = episode ?: return@LaunchedEffect; val t = catalog.seriesGroupById[sid]?.variants?.firstOrNull { it.tmdb > 0 }?.tmdb ?: 0
        if (t > 0 && duree > 0) { IntroSkip.load(t, e.season, e.number, duree); passages = IntroSkip.all(t, e.season, e.number) }
    }
    val passage = if (duree <= 0) null else IntroSkip.at(pos, passages, duree)
    val finProche = suivant != null && !fini && (passage?.kind == Passage.Kind.CREDITS || passages.none { it.kind == Passage.Kind.CREDITS } && UpNextRule.show(duree, pos))
    val auto by repo.prefs.autoSkip.collectAsState(false); val enchaine by repo.prefs.autoNext.collectAsState(true)
    val sautes = remember(id) { HashSet<Long>() }
    LaunchedEffect(passage, auto) { val p = passage; if (auto && p != null && p.kind != Passage.Kind.CREDITS && sautes.add(p.start)) p.end?.let { player.seekTo(it); note = if (p.kind == Passage.Kind.RECAP) "Résumé passé" else "Générique passé" } }
    fun aller(e: Episode) { retenir(); fini = false; pos = 0; duree = 0; id = e.id; tick++ }
    fun zapper(n: Int) { retenir(); secours = false; essais = 0; epg = emptyList(); id = n; tick++ }
    var compte by remember { mutableIntStateOf(0) }
    LaunchedEffect(fini) { if (fini && suivant != null && enchaine) { for (n in 8 downTo 1) { compte = n; delay(1000); while (arrete) delay(300) }; aller(suivant) } else if (fini && suivant == null && !direct) commandes = true }

    /** Trois reconnexions, de plus en plus espacées, puis on dit ce qui se passe. */
    fun reconnecter(message: String) { scope.launch {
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
                if (s == Player.STATE_ENDED) { if (cible is PlayerTarget.Timeshift) { onSwitch(PlayerTarget.Live(id, CAT_ALL)); return }; if (direct) { reconnecter("La chaîne s'est arrêtée. Réessaie, ou change de chaîne."); return }; retenir(); fini = true }
            }
            override fun onPlayerError(e: PlaybackException) {
                if (direct && !secours) { secours = true; relance++; return }
                reconnecter(friendlyPlaybackError(e.errorCodeName).substringBefore('\n'))
            }
        }
        player.addListener(l); proprio.stopper = { player.stop() }; StreamWatch.register(proprio); Playback.active++
        onDispose {
            retenir(); player.removeListener(l); StreamWatch.unregister(proprio); player.release(); Playback.active--; feuille.spec = null
            // un autre lecteur a déjà pris la suite (replay, retour au direct) : la fenêtre est à lui
            if (Playback.active == 0) { Flottant.actif.value = false; if (android.os.Build.VERSION.SDK_INT >= 31) runCatching { act?.setPictureInPictureParams(PictureInPictureParams.Builder().setAutoEnterEnabled(false).build()) }; act?.barres(false); act?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
        }
    }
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
        val o = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_STOP) { arrete = true; retenir(); if (direct) player.stop() else player.pause() } else if (e == Lifecycle.Event.ON_START && arrete) { arrete = false; if (direct || enAttente) { enAttente = false; relance++ } } }
        vie.addObserver(o); onDispose { vie.removeObserver(o) }
    }
    fun flotter() { runCatching { act?.enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(ratio).build()) } }
    LaunchedEffect(enLecture, ratio) { if (android.os.Build.VERSION.SDK_INT >= 31) runCatching { act?.setPictureInPictureParams(PictureInPictureParams.Builder().setAspectRatio(ratio).setAutoEnterEnabled(enLecture).build()) } }
    DisposableEffect(act) {
        val ca = act as? androidx.activity.ComponentActivity
        val f = androidx.core.util.Consumer<androidx.core.app.PictureInPictureModeChangedInfo> { Flottant.actif.value = it.isInPictureInPictureMode }
        ca?.addOnPictureInPictureModeChangedListener(f)
        onDispose { ca?.removeOnPictureInPictureModeChangedListener(f) }
    }
    fun pleinEcran(oui: Boolean) {
        plein = oui; tick++
        if (minOf(conf.screenWidthDp, conf.screenHeightDp) < 600) act?.requestedOrientation = if (oui) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    }
    // déplié pendant le plein écran : le grand écran se tient dans le sens qu'on veut
    val deplie = minOf(conf.screenWidthDp, conf.screenHeightDp) >= 600
    LaunchedEffect(deplie) { if (deplie) act?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
    BackHandler { if (verrou) { verrou = false; commandes = true } else if (plein && !Flottant.actif.value) pleinEcran(false) else onExit() }

    // ---- les choix ----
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
            add(MenuAction(if (remplir) "Image entière" else "Remplir l'écran") { remplir = !remplir })
            add(MenuAction("Minuterie", if (finMinuterie > 0) "Arrêt à ${hhmm(finMinuterie / 1000)}" else null) { feuille.spec = MenuSpec("Minuterie", null, Minuterie.CHOIX.map { n -> MenuAction("Arrêter dans $n min") { Minuterie.dans(n); note = "Arrêt à ${hhmm(System.currentTimeMillis() / 1000 + n * 60L)}" } } + listOfNotNull(if (finMinuterie > 0) MenuAction("Annuler l'arrêt") { Minuterie.annuler() } else null)) })
            val now = System.currentTimeMillis() / 1000; val p = epg.firstOrNull { now in it.start until it.stop }; val arch = if (direct) catalog.liveGroupById[id]?.variants?.firstOrNull { it.hasArchive } else null
            if (p != null && arch != null) add(MenuAction("Depuis le début", p.title) { onSwitch(PlayerTarget.Timeshift(arch.id, p.start, ((p.stop - p.start) / 60).toInt().coerceAtLeast(1))) })
            if (cible is PlayerTarget.Timeshift) add(MenuAction("Revenir au direct") { onSwitch(PlayerTarget.Live(id, CAT_ALL)) })
            if (seul) add(MenuAction("Verrouiller l'écran", "Les appuis ne font plus rien, sauf Retour") { verrou = true; commandes = false })
        })
    }

    // ---- l'image et ses commandes ----
    @Composable fun Video(m: Modifier) {
        var large by remember { mutableIntStateOf(1) }; var saut by remember { mutableIntStateOf(0) }
        LaunchedEffect(saut) { if (saut != 0) { delay(700); saut = 0 } }
        Box(m.background(Color.Black).onSizeChanged { large = it.width.coerceAtLeast(1) }) {
            if (!UiMode.preview) AndroidView({ c -> PlayerView(c).apply { useController = false; setShutterBackgroundColor(android.graphics.Color.BLACK); this.player = player } }, Modifier.fillMaxSize(), update = { it.keepScreenOn = enLecture || attend && erreur == null; it.resizeMode = if (remplir) AspectRatioFrameLayout.RESIZE_MODE_ZOOM else AspectRatioFrameLayout.RESIZE_MODE_FIT }, onRelease = { it.player = null })
            if (Flottant.actif.value) return@Box
            Box(Modifier.fillMaxSize().pointerInput(verrou, direct) {
                detectTapGestures(onTap = { if (!verrou) { commandes = !commandes; tick++ } }, onDoubleTap = { o -> if (!verrou && !direct) { val s = if (o.x < large / 2) -1 else 1; saut = if (saut.compareTo(0) == s) saut + s else s; player.seekTo((player.currentPosition + s * 10_000).coerceIn(0, maxOf(0, player.duration))); tick++ } })
            })
            if (saut != 0) Box(Modifier.align(if (saut < 0) Alignment.CenterStart else Alignment.CenterEnd).padding(horizontal = 40.dp).background(Color.Black.copy(alpha = 0.55f), CircleShape).padding(horizontal = 18.dp, vertical = 12.dp)) { Texte("${if (saut < 0) "−" else "+"}${kotlin.math.abs(saut) * 10} s", taille = 18, gras = FontWeight.Bold) }
            val e = erreur
            if (e != null) Column(Modifier.align(Alignment.Center).padding(horizontal = 40.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) { Texte(e, taille = 15, lignes = 4, centre = true); Bouton("Réessayer", principal = true) { essais = 0; erreur = null; relance++ } }
            else if (attend && !fini) Attente(Modifier.align(Alignment.Center))
            note?.let { Box(Modifier.align(Alignment.TopCenter).padding(top = 58.dp).background(Color.Black.copy(alpha = 0.65f), CircleShape).padding(horizontal = 16.dp, vertical = 9.dp)) { Texte(it, taille = 14) } }
            AnimatedVisibility(commandes && !verrou, enter = fadeIn(), exit = fadeOut()) {
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.72f), 0.32f to Color.Transparent, 0.62f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.78f))).then(if (seul) Modifier.windowInsetsPadding(WindowInsets.displayCutout) else Modifier)) {
                    Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Rond("Fermer", fond = Color.Black.copy(alpha = 0.35f), onClick = { if (plein) pleinEcran(false) else onExit() }) { Dessin(Signe.RETOUR, Craie, 16.dp) }
                        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) { Texte(titre, taille = 16, gras = FontWeight.Bold); val now = System.currentTimeMillis() / 1000; Texte(if (direct) epg.firstOrNull { now in it.start until it.stop }?.title ?: "En direct" else sous, taille = 13, couleur = Brume) }
                        Rond("Fenêtre flottante", fond = Color.Black.copy(alpha = 0.35f), onClick = { flotter() }) { Dessin(Signe.FENETRE, Craie, 18.dp) }
                        Spacer(Modifier.width(8.dp)); Rond("Options", fond = Color.Black.copy(alpha = 0.35f), onClick = { options() }) { Dessin(Signe.POINTS, Craie, 18.dp) }
                    }
                    if (e == null) Row(Modifier.align(Alignment.Center), horizontalArrangement = Arrangement.spacedBy(if (seul) 46.dp else 26.dp), verticalAlignment = Alignment.CenterVertically) {
                        val gs = if (direct) voisines(catalog, (cible as PlayerTarget.Live).cat, repo) else emptyList(); val i = gs.indexOfFirst { g -> g.variants.any { it.id == id } }
                        if (direct && gs.size > 1 && i >= 0) Rond("Chaîne précédente", taille = 48.dp, fond = Color.Black.copy(alpha = 0.4f), onClick = { zapper(gs[(i - 1 + gs.size) % gs.size].primary.id) }) { Dessin(Signe.PRECEDENT, Craie, 18.dp) }
                        if (!direct) Rond("Reculer de 10 secondes", taille = 48.dp, fond = Color.Black.copy(alpha = 0.4f), onClick = { player.seekTo((pos - 10_000).coerceAtLeast(0)); tick++ }) { Texte("−10", taille = 14, gras = FontWeight.Bold) }
                        if (!attend || !player.playWhenReady) Rond(if (enLecture) "Pause" else "Lecture", taille = 66.dp, fond = Paille, onClick = { if (fini) { player.seekTo(0); fini = false }; if (player.playWhenReady && enLecture) player.pause() else if (direct && !enLecture) relance++ else player.play(); tick++ }) { Dessin(if (enLecture) Signe.PAUSE else Signe.LECTURE, Nuit, 24.dp) } else Spacer(Modifier.size(66.dp))
                        if (!direct) Rond("Avancer de 10 secondes", taille = 48.dp, fond = Color.Black.copy(alpha = 0.4f), onClick = { player.seekTo((pos + 10_000).coerceAtMost(duree)); tick++ }) { Texte("+10", taille = 14, gras = FontWeight.Bold) }
                        if (direct && gs.size > 1 && i >= 0) Rond("Chaîne suivante", taille = 48.dp, fond = Color.Black.copy(alpha = 0.4f), onClick = { zapper(gs[(i + 1) % gs.size].primary.id) }) { Dessin(Signe.SUIVANT, Craie, 18.dp) }
                    }
                    Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = 16.dp, end = 8.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (direct) { val now = System.currentTimeMillis() / 1000; val p = epg.firstOrNull { now in it.start until it.stop }
                            Box(Modifier.size(8.dp).background(LucarneColors.Live, CircleShape)); Texte(p?.let { hhmm(it.start) } ?: "En direct", Modifier.padding(horizontal = 9.dp), taille = 13)
                            if (p != null) { Barre((now - p.start).toFloat() / (p.stop - p.start).coerceAtLeast(1), Modifier.weight(1f)); Texte(hhmm(p.stop), Modifier.padding(horizontal = 9.dp), taille = 13) } else Spacer(Modifier.weight(1f))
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
            else if (passage != null && passage.kind != Passage.Kind.CREDITS) Bouton(passage.kind.label, Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = bas), true, Signe.AVANT) { passage.end?.let { player.seekTo(it) } }
        }
    }

    if (seul) Box(Modifier.fillMaxSize().background(Color.Black)) { Video(Modifier.fillMaxSize()) }
    else Column(Modifier.fillMaxSize().background(Nuit).statusBarsPadding()) {
        Video(Modifier.fillMaxWidth().aspectRatio(16f / 9f).heightIn(max = (conf.screenHeightDp * 0.62f).dp))
        if (direct) SuiteDirect(repo, catalog, (cible as PlayerTarget.Live).cat, id, titre, epg) { zapper(it) }
        else SuiteTitre(titre, sous, episodes, id, affiche) { aller(it) }
    }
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
private fun Curseur(v: Float, modifier: Modifier, onChange: (Float) -> Unit, onFin: () -> Unit) {
    var w by remember { mutableIntStateOf(1) }; val fin by rememberUpdatedState(onFin); val change by rememberUpdatedState(onChange)
    Box(modifier.height(44.dp).onSizeChanged { w = it.width.coerceAtLeast(1) }
        .pointerInput(Unit) { detectTapGestures { change((it.x / w).coerceIn(0f, 1f)); fin() } }
        .pointerInput(Unit) { detectHorizontalDragGestures(onDragStart = { change((it.x / w).coerceIn(0f, 1f)) }, onDragEnd = { fin() }, onDragCancel = { fin() }) { c, _ -> change((c.position.x / w).coerceIn(0f, 1f)) } }, contentAlignment = Alignment.CenterStart) {
        Barre(v, Modifier.fillMaxWidth(), 5.dp)
        Box(Modifier.fillMaxWidth(v.coerceIn(0.02f, 1f)), contentAlignment = Alignment.CenterEnd) { Box(Modifier.size(15.dp).background(Paille, CircleShape)) }
    }
}
