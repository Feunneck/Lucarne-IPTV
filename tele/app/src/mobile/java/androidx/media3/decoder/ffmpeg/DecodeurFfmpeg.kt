@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package androidx.media3.decoder.ffmpeg

import androidx.media3.common.Format

/** Ouvre au reste de l'appli le décodeur de son FFmpeg de la bibliothèque Jellyfin, réservé à son propre paquet. */
class DecodeurFfmpeg private constructor(private val d: FfmpegAudioDecoder) {
    val canaux get() = d.channelCount
    val frequence get() = d.sampleRate
    /** Décode un paquet et rend ses échantillons 16 bits entrelacés ; vide s'il n'a rien donné. */
    fun decoder(paquet: ByteArray): ShortArray {
        val e = attendre { d.dequeueInputBuffer() } ?: return ShortArray(0)
        e.clear(); e.ensureSpaceForWrite(paquet.size); e.data!!.put(paquet); e.flip(); d.queueInputBuffer(e)
        var sortie = ShortArray(0)
        val limite = System.nanoTime() + 2_000_000_000L
        while (System.nanoTime() < limite) {
            val libre = d.dequeueInputBuffer()
            d.dequeueOutputBuffer()?.let { o -> o.data?.let { b -> val s = b.order(java.nio.ByteOrder.nativeOrder()).asShortBuffer(); sortie = ShortArray(s.remaining()).also(s::get) }; o.release(); libre?.let(::rendre); return sortie }
            // l'entrée est rendue et rien n'est sorti : ce paquet n'a pas donné de son
            if (libre != null) { rendre(libre); return sortie }
            Thread.sleep(0, 200_000)
        }
        return sortie
    }
    private var garde: androidx.media3.decoder.DecoderInputBuffer? = null
    private fun rendre(b: androidx.media3.decoder.DecoderInputBuffer) { garde = b }
    private fun attendre(f: () -> androidx.media3.decoder.DecoderInputBuffer?): androidx.media3.decoder.DecoderInputBuffer? {
        garde?.let { garde = null; return it }
        val limite = System.nanoTime() + 2_000_000_000L; while (System.nanoTime() < limite) { f()?.let { return it }; Thread.sleep(0, 200_000) }; return null
    }
    fun fermer() = d.release()
    companion object {
        fun ouvrir(mime: String, frequence: Int, canaux: Int, prive: ByteArray): DecodeurFfmpeg? = runCatching {
            val f = Format.Builder().setSampleMimeType(mime).setSampleRate(frequence).setChannelCount(canaux).setInitializationData(if (prive.isEmpty()) emptyList() else listOf(prive)).build()
            if (!FfmpegLibrary.isAvailable() || !FfmpegLibrary.supportsFormat(mime)) return null
            // deux entrées : pendant qu'une est décodée, l'autre dit quand c'est fini
            DecodeurFfmpeg(FfmpegAudioDecoder(f, 1, 2, 64 * 1024, false))
        }.getOrNull()
    }
}
