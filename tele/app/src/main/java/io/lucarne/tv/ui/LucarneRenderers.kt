package io.lucarne.tv.ui

import android.content.Context
import android.media.MediaCrypto
import android.media.MediaFormat
import android.os.Handler
import android.util.Log
import androidx.media3.common.Format
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import androidx.media3.exoplayer.video.VideoRendererEventListener

class LucarneRenderersFactory(context: Context) : DefaultRenderersFactory(context) {
    override fun buildVideoRenderers(context: Context, extensionRendererMode: Int, mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean, eventHandler: Handler, eventListener: VideoRendererEventListener, allowedVideoJoiningTimeMs: Long, out: ArrayList<Renderer>) {
        super.buildVideoRenderers(context, extensionRendererMode, mediaCodecSelector, enableDecoderFallback, eventHandler, eventListener, allowedVideoJoiningTimeMs, out)
        if (io.lucarne.tv.BuildConfig.DEVICE != "googletv" && io.lucarne.tv.BuildConfig.DEVICE != "freebox") return
        // le rendu vidéo d'origine (premier de la liste) est remplacé par le nôtre
        val i = out.indexOfFirst { it is MediaCodecVideoRenderer }
        val ours = object : MediaCodecVideoRenderer(context, mediaCodecSelector, allowedVideoJoiningTimeMs, enableDecoderFallback, eventHandler, eventListener, 50) {
            override fun getMediaCodecConfiguration(codecInfo: MediaCodecInfo, format: Format, crypto: MediaCrypto?, codecOperatingRate: Float): MediaCodecAdapter.Configuration {
                val c = super.getMediaCodecConfiguration(codecInfo, format, crypto, codecOperatingRate)
                if (format.frameRate <= 0f) runCatching {
                    c.mediaFormat.setInteger(MediaFormat.KEY_OPERATING_RATE, 60)
                    c.mediaFormat.setInteger(MediaFormat.KEY_PRIORITY, 0)
                    Log.i("LucarneVideo", "décodeur configuré : cadence 60, priorité temps réel")
                }
                return c
            }
        }
        if (i >= 0) out[i] = ours else out.add(0, ours)
    }
}

/** Son décodé par l'appli d'abord ; ou l'appareil d'abord, qui laisse passer le Dolby tel quel si la télé ou la barre l'accepte. */
fun modeSon(ctx: Context): Int = if (io.lucarne.tv.data.Boitier.sonDirect(ctx)) DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON else DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
