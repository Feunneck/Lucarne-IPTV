@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package io.lucarne.tv.data

import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import java.util.IdentityHashMap

/** L'adresse d'un flux pour ExoPlayer ; une liste HLS sans extension lui est annoncée. */
fun XtreamClient.media(u: String): MediaItem.Builder = MediaItem.Builder().setUri(u).apply { if (u in M3u.hls) setMimeType(MimeTypes.APPLICATION_M3U8) }

/** À brancher sur la source HTTP d'ExoPlayer : chaque transfert réseau est enregistré. */
fun StreamWatch.listener(owner: StreamWatch.Owner): TransferListener = object : TransferListener {
    private val ids = IdentityHashMap<DataSource, Int>()
    override fun onTransferInitializing(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {}
    override fun onTransferStart(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {
        if (!isNetwork) return
        val path = dataSpec.uri.path.orEmpty()
        val kind = when {
            path.endsWith(".m3u8") || path.endsWith(".m3u") -> StreamWatch.Kind.HLS_LIST
            path.contains("/hls/") || path.endsWith(".ts") && dataSpec.uri.query?.contains("token") == true -> StreamWatch.Kind.HLS_SEGMENT
            path.endsWith(".ts") || path.contains("timeshift") -> StreamWatch.Kind.TS
            else -> StreamWatch.Kind.OTHER
        }
        if (kind == StreamWatch.Kind.OTHER) android.util.Log.i("LucarneFlux", "  (requête courte : ${path.substringAfterLast('/').substringAfterLast('.', "sans extension").take(8)})")   // extension seulement, jamais l'adresse
        synchronized(ids) { ids[source] = opened(owner, kind) }
    }
    override fun onBytesTransferred(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean, bytesTransferred: Int) {}
    override fun onTransferEnd(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {
        if (!isNetwork) return
        synchronized(ids) { ids.remove(source) }?.let(::closed)
    }
}
