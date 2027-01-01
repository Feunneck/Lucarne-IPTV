package io.lucarne.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.datasource.DefaultHttpDataSource
import io.lucarne.tv.data.listener
import io.lucarne.tv.data.XtreamClient
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay

/** Aperçu vidéo (muet) de la chaîne sélectionnée dans l'onglet Direct. Buffer réduit pour ménager la RAM. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
fun ChannelPreview(url: String?, modifier: Modifier = Modifier, fill: Boolean = false) {
    val ctx = LocalContext.current
    val owner = remember { io.lucarne.tv.data.StreamWatch.Owner("aperçu du Direct") }
    val player = remember {
        ExoPlayer.Builder(ctx)
            .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultHttpDataSource.Factory().setUserAgent(XtreamClient.USER_AGENT).setAllowCrossProtocolRedirects(true)
                .setTransferListener(io.lucarne.tv.data.StreamWatch.listener(owner))))
            .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(3000, 8000, 1000, 1500).build())
            .setWakeMode(C.WAKE_MODE_NONE)
            .build().apply { volume = 0f; playWhenReady = true }
    }
    // le lecteur plein écran qui s'ouvre coupe l'aperçu AVANT de se connecter (StreamWatch.takeOver)
    DisposableEffect(Unit) {
        owner.stopper = { player.stop(); player.clearMediaItems() }
        io.lucarne.tv.data.StreamWatch.register(owner)
        onDispose { io.lucarne.tv.data.StreamWatch.unregister(owner); player.release() }
    }
    LaunchedEffect(url) {
        player.stop(); player.clearMediaItems()
        if (url == null) return@LaunchedEffect
        delay(900)   // on attend que la sélection se stabilise avant de charger le flux
        player.setMediaItem(MediaItem.fromUri(url)); player.prepare()
    }
    AndroidView(
        factory = { c -> PlayerView(c).apply { useController = false; resizeMode = if (fill) AspectRatioFrameLayout.RESIZE_MODE_ZOOM else AspectRatioFrameLayout.RESIZE_MODE_FIT; this.player = player } },
        modifier = if (fill) modifier.background(Color.Black) else modifier.clip(RoundedCornerShape(8.dp)).background(Color.Black),
    )
}
