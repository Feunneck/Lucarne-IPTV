package io.lucarne.tv.ui

import android.view.KeyEvent as AndroidKeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import io.lucarne.tv.data.Recordings
import kotlinx.coroutines.delay

/** Relecture d'une émission enregistrée : un fichier de l'appareil, sans connexion au serveur. Mêmes touches que les autres lecteurs. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
fun RecordingPlayer(recordings: Recordings, id: String, onExit: () -> Unit) {
    val ctx = LocalContext.current
    val rec = remember { recordings.list.value.firstOrNull { it.id == id } }
    if (rec == null) { BackHandler(onBack = onExit); CenterMessage("Cet enregistrement n'existe plus."); return }
    var state by remember { mutableStateOf(CtlState(shown = true)) }
    var tick by remember { mutableIntStateOf(0) }
    var position by remember { mutableLongStateOf(rec.position) }
    var duration by remember { mutableLongStateOf(rec.durationMs) }
    var playing by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf(false) }
    val player = remember {
        ExoPlayer.Builder(ctx, LucarneRenderersFactory(ctx).setExtensionRendererMode(androidx.media3.exoplayer.DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER).setEnableDecoderFallback(true))
            .setHandleAudioBecomingNoisy(true).build().apply {
                setMediaItem(MediaItem.fromUri(android.net.Uri.fromFile(recordings.file(id))), if (rec.position in 15_000..(rec.durationMs - 30_000)) rec.position - 5_000 else 0L)
                prepare(); playWhenReady = true
            }
    }
    DisposableEffect(player) {
        io.lucarne.tv.data.Playback.active++
        val l = object : Player.Listener {
            override fun onIsPlayingChanged(p: Boolean) { playing = p }
            override fun onPlayerError(e: PlaybackException) { error = true }
            override fun onPlaybackStateChanged(s: Int) { if (s == Player.STATE_ENDED) { position = 0L; onExit() } }
        }
        player.addListener(l)
        onDispose { recordings.savePosition(id, position); player.removeListener(l); player.release(); io.lucarne.tv.data.Playback.active-- }
    }
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val o = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_PAUSE) player.pause() }
        owner.lifecycle.addObserver(o); onDispose { owner.lifecycle.removeObserver(o) }
    }
    LaunchedEffect(player) { while (true) { if (player.playbackState != Player.STATE_ENDED) position = player.currentPosition; player.duration.let { if (it > 0) duration = it }; delay(500) } }
    LaunchedEffect(tick, playing) { delay(5_000); if (playing) state = state.copy(shown = false) }
    val buttons = listOf(CtlButton(if (playing) "Pause" else "Lecture", round = true), CtlButton("− 10 s"), CtlButton("+ 10 s"), CtlButton("Depuis le début"))
    fun seek(d: Long) { val t = (player.currentPosition + d).coerceIn(0, maxOf(0, duration - 1_000)); player.seekTo(t); position = t }
    fun toggle() { if (player.playWhenReady) player.pause() else player.play() }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(60); runCatching { focus.requestFocus() } }
    BackHandler { if (state.shown && playing && !error) state = state.copy(shown = false) else onExit() }
    Box(Modifier.fillMaxSize().background(Color.Black).focusRequester(focus).onPreviewKeyEvent { ev ->
        val e = ev.nativeKeyEvent
        val key = when (e.keyCode) {
            AndroidKeyEvent.KEYCODE_DPAD_LEFT -> CtlKey.LEFT; AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> CtlKey.RIGHT
            AndroidKeyEvent.KEYCODE_DPAD_UP -> CtlKey.UP; AndroidKeyEvent.KEYCODE_DPAD_DOWN -> CtlKey.DOWN
            AndroidKeyEvent.KEYCODE_DPAD_CENTER, AndroidKeyEvent.KEYCODE_ENTER -> CtlKey.OK
            else -> null
        }
        if (key == null) {
            val media = when (e.keyCode) {
                AndroidKeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, AndroidKeyEvent.KEYCODE_SPACE -> ({ toggle() })
                AndroidKeyEvent.KEYCODE_MEDIA_PLAY -> ({ player.play() }); AndroidKeyEvent.KEYCODE_MEDIA_PAUSE -> ({ player.pause() })
                AndroidKeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> ({ seek(30_000) }); AndroidKeyEvent.KEYCODE_MEDIA_REWIND -> ({ seek(-30_000) })
                else -> null
            } ?: return@onPreviewKeyEvent false
            if (e.action == AndroidKeyEvent.ACTION_DOWN) { media(); state = state.copy(shown = true); tick++ }
            return@onPreviewKeyEvent true
        }
        if (e.action != AndroidKeyEvent.ACTION_DOWN) return@onPreviewKeyEvent true
        val (next, out) = reduce(state, key, buttons.size, hasBar = true)
        state = next; tick++
        when (out) {
            is CtlOut.Seek -> seek(out.deltaMs)
            is CtlOut.Press -> if (e.repeatCount == 0) when (out.index) { 0 -> toggle(); 1 -> seek(-10_000); 2 -> seek(10_000); 3 -> { player.seekTo(0); player.play() } }
            CtlOut.None -> {}
        }
        true
    }.focusable()) {
        AndroidView({ c -> PlayerView(c).apply { useController = false; keepScreenOn = true; this.player = player } }, Modifier.fillMaxSize())
        if (error) CenterMessage("Cet enregistrement ne se relit pas.", LucarneColors.Danger)
        if (state.shown || !playing) PlayerBar(title = rec.title, subtitle = rec.channel + " · " + dateFr(rec.start / 1000) + " à " + hhmm(rec.start / 1000), state = if (playing) "" else "EN PAUSE", accent = Color.White,
            progress = if (duration > 0) position.toFloat() / duration else 0f, leftText = msToClock(position), rightText = "− " + msToClock(maxOf(0, duration - position)),
            buttons = buttons, sel = state.sel, scrub = state.scrub, modifier = Modifier.align(Alignment.BottomCenter))
    }
}
