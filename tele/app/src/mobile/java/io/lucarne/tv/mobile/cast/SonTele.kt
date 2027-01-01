package io.lucarne.tv.mobile.cast

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import androidx.media3.decoder.ffmpeg.DecodeurFfmpeg
import kotlin.math.roundToInt

/** Convertit un son que les télés lisent mal (Dolby, DTS…) en AAC stéréo 48 kHz, lisible partout. */
object SonTele : Conversion {
    private val MIMES = listOf("A_EAC3" to "audio/eac3", "A_AC3" to "audio/ac3", "A_DTS" to "audio/vnd.dts", "A_TRUEHD" to "audio/true-hd", "A_MPEG/L2" to "audio/mpeg-L2", "A_MPEG/L3" to "audio/mpeg", "A_FLAC" to "audio/flac", "A_OPUS" to "audio/opus")
    /** Retard de l'encodeur AAC d'Android, en images de 1024 échantillons, et images d'élan jetées pour éviter un clic à la jonction. */
    private const val RETARD = 2; private const val ELAN = 4

    override fun convertir(p: Matroska.Piste, l: List<Paquet>, rangs: LongRange): List<ByteArray>? {
        val n = (rangs.last - rangs.first + 1).toInt(); if (n <= 0) return emptyList(); if (n > 20_000) return null
        val (premier, sons) = stereo(p, l) ?: return null
        val images = n + ELAN + RETARD; val debut = (rangs.first - ELAN + RETARD) * 1024 - premier; val pcm = ShortArray(images * 2048)
        for (i in 0 until images * 1024) { val j = debut + i; if (j >= 0 && j * 2 + 1 < sons.size) { pcm[2 * i] = sons[(2 * j).toInt()]; pcm[2 * i + 1] = sons[(2 * j + 1).toInt()] } }
        val a = encoder(pcm, images) ?: return null
        return if (a.size >= ELAN + n) a.subList(ELAN, ELAN + n) else null
    }
    /** Rend l'instant du premier échantillon obtenu et les échantillons, gauche et droite alternés. */
    private fun stereo(p: Matroska.Piste, l: List<Paquet>): Pair<Long, ShortArray>? {
        val mime = MIMES.firstOrNull { p.codec.startsWith(it.first) }?.second ?: return null
        // FLAC : l'en-tête du MKV commence par « fLaC » et la taille du bloc, que le décodeur n'attend pas.
        val prive = if (mime == "audio/flac" && p.prive.size > 8 && p.prive[0] == 'f'.code.toByte()) p.prive.copyOfRange(8, minOf(p.prive.size, 42)) else p.prive
        val d = DecodeurFfmpeg.ouvrir(mime, p.frequence.toInt(), p.canaux, prive) ?: return null
        try {
            var debut: Long? = null; var o = ShortArray(48_000 * 2 * 10); var n = 0
            fun place(k: Int) { if (n + k > o.size) o = o.copyOf(maxOf(o.size * 2, n + k)) }
            for (x in l) {
                val s = runCatching { d.decoder(x.octets) }.getOrNull() ?: continue; if (s.isEmpty() || d.canaux <= 0) continue
                val m = Mixage.stereo48(s, d.canaux, d.frequence)
                val a = debut
                if (a == null) debut = x.instant ?: 0
                // Les heures du MKV sont arrondies : seul un vrai trou est comblé par du silence.
                else if (x.instant != null) { val e = x.instant - a - n / 2; if (e in 1501 until 48_000 * 60) { place((e * 2).toInt()); n += (e * 2).toInt() } }
                place(m.size); m.copyInto(o, n); n += m.size
            }
            return debut?.let { it to o.copyOf(n) }
        } finally { d.fermer() }
    }
    private fun encoder(pcm: ShortArray, images: Int): List<ByteArray>? = runCatching {
        val f = MediaFormat.createAudioFormat("audio/mp4a-latm", 48_000, 2).apply { setInteger(MediaFormat.KEY_BIT_RATE, 192_000); setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC); setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 4096) }
        // celui d'Android d'abord : son retard est connu, quelle que soit la marque du téléphone
        val nom = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.firstOrNull { it.isEncoder && it.name in setOf("c2.android.aac.encoder", "OMX.google.aac.encoder") }?.name
        val c = if (nom != null) MediaCodec.createByCodecName(nom) else MediaCodec.createEncoderByType("audio/mp4a-latm")
        val l = ArrayList<ByteArray>(images)
        try {
            c.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE); c.start()
            val info = MediaCodec.BufferInfo(); var i = 0; var fini = false; var vide = 0
            while (!fini && vide < 200) {
                if (i <= images) { val k = c.dequeueInputBuffer(2_000); if (k >= 0) {
                    if (i == images) c.queueInputBuffer(k, 0, 0, i * 1024L * 1_000_000 / 48_000, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    else { val b = c.getInputBuffer(k)!!; b.clear(); b.order(java.nio.ByteOrder.nativeOrder()).asShortBuffer().put(pcm, i * 2048, 2048); c.queueInputBuffer(k, 0, 4096, i * 1024L * 1_000_000 / 48_000, 0) }
                    i++
                } }
                val k = c.dequeueOutputBuffer(info, if (i > images) 10_000 else 0)
                if (k >= 0) {
                    vide = 0
                    if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) { val b = c.getOutputBuffer(k)!!; b.position(info.offset); l.add(ByteArray(info.size).also(b::get)) }
                    fini = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0; c.releaseOutputBuffer(k, false)
                } else if (i > images) vide++
            }
        } finally { runCatching { c.stop() }; c.release() }
        l
    }.getOrNull()
}

/** Ramène n'importe quel son à deux voies, 48 000 échantillons par seconde. */
object Mixage {
    fun stereo48(s: ShortArray, canaux: Int, hz: Int): ShortArray {
        val n = s.size / canaux; val o = ShortArray(n * 2)
        if (canaux == 2) s.copyInto(o, 0, 0, n * 2)
        else for (i in 0 until n) {
            fun v(c: Int) = s[i * canaux + c].toFloat()
            val (g, d) = when (canaux) {
                1 -> v(0) to v(0)
                3 -> (v(0) + 0.707f * v(2)) * 0.7f to (v(1) + 0.707f * v(2)) * 0.7f
                4 -> (v(0) + 0.707f * v(2)) * 0.7f to (v(1) + 0.707f * v(3)) * 0.7f
                5 -> (v(0) + 0.707f * v(2) + 0.5f * v(3)) * 0.7f to (v(1) + 0.707f * v(2) + 0.5f * v(4)) * 0.7f
                // avant, centre, grave, puis côtés ; en 7.1 les arrières s'ajoutent
                else -> { val c = 0.707f * v(2); val a = if (canaux >= 8) v(4) + v(6) else v(4); val b = if (canaux >= 8) v(5) + v(7) else v(5); (v(0) + c + 0.5f * a) * 0.7f to (v(1) + c + 0.5f * b) * 0.7f }
            }
            o[2 * i] = g.roundToInt().coerceIn(-32768, 32767).toShort(); o[2 * i + 1] = d.roundToInt().coerceIn(-32768, 32767).toShort()
        }
        if (hz == 48_000 || hz <= 0 || n < 2) return o
        val m = (n * 48_000L / hz).toInt(); val r = ShortArray(m * 2)
        for (i in 0 until m) { val x = i * hz / 48_000.0; val a = x.toInt().coerceAtMost(n - 2); val t = (x - a).coerceIn(0.0, 1.0); for (c in 0..1) r[2 * i + c] = (o[2 * a + c] * (1 - t) + o[2 * a + 2 + c] * t).roundToInt().toShort() }
        return r
    }
}
