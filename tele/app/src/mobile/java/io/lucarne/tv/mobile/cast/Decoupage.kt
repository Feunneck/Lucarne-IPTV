package io.lucarne.tv.mobile.cast

import java.io.ByteArrayOutputStream
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToLong

/** Un paquet de son et, s'il est connu, l'instant de son premier échantillon (à 48 kHz). */
class Paquet(val octets: ByteArray, val instant: Long?)
/** Convertit des paquets en AAC stéréo 48 kHz et rend les images AAC de [rangs] ; null si c'est impossible. */
fun interface Conversion { fun convertir(p: Matroska.Piste, l: List<Paquet>, rangs: LongRange): List<ByteArray>? }

/**
 * Présente un MKV comme une vidéo HLS : la télé le lit par morceaux de quelques secondes, fabriqués à la demande.
 * Les images ne sont pas retouchées ; seul un son que le Chromecast ne lit pas toujours (Dolby, DTS) est converti. Portage de l'appli iPhone.
 */
class Decoupage private constructor(private val mkv: Matroska, private val video: Matroska.Piste, private val sons: List<Son>, private val bornes: List<Borne>, private val fin: Double,
    private val conversion: Conversion, private val choisi: Int, /** Faux si la télé ne pourra ni avancer ni reprendre au milieu du film. */ val reprises: Boolean) {
    private class Son(val piste: Matroska.Piste, val converti: Boolean, val nom: String, val langue: String, val origine: Long, val frequence: Long)
    private class Borne(val temps: Double, val groupe: Long)
    /** Sous-titres ajoutés par Lucarne, déjà au format WebVTT. */
    @Volatile var ajout: String? = null
    val sonsCourants get() = sons.all { sonCourant(it.piste.codec) }
    val nombre get() = bornes.size
    val flot get() = mkv.distant
    fun fermer() = mkv.fermer()
    /** Tous les sons à convertir passent-ils ? Vérifié une fois, sur le premier morceau. */
    val pret get() = sons.all { !it.converti || (morceau(it, 0)?.size ?: 0) > 200 }

    // ---- ce que la télé demande ----
    class Reponse(val type: String, val corps: ByteArray)
    /** [voulu] devient faux quand la télé a raccroché. */
    fun reponse(nom: String, voulu: () -> Boolean): Reponse? {
        val f = flot ?: return reponse(nom)
        f.recommencer(); f.voulu = voulu
        val r = reponse(nom)
        // Un morceau fabriqué avec des octets manquants serait pire que pas de morceau : la télé redemandera.
        return if (f.perdu) null else r
    }
    fun reponse(nom: String): Reponse? {
        val aj = ajout
        when (nom) { "film.m3u8" -> return Reponse(LISTE, maitre().toByteArray()); "v.m3u8" -> return Reponse(LISTE, playlist("v").toByteArray()); "v.mp4" -> return Reponse("video/mp4", Boites.debutVideo(video)) }
        if (aj != null && nom == "sous.vtt") return Reponse("text/vtt", aj.toByteArray())
        if (nom == "sous.m3u8") return Reponse(LISTE, "#EXTM3U\n#EXT-X-VERSION:7\n#EXT-X-TARGETDURATION:${fin.toInt() + 1}\n#EXT-X-PLAYLIST-TYPE:VOD\n#EXTINF:${n(fin)},\nsous.vtt\n#EXT-X-ENDLIST\n".toByteArray())
        val p = nom.split('-', '.'); val tete = p[0]; val ext = p.last(); val k = if (p.size == 3) p[1].toIntOrNull()?.takeIf { it in bornes.indices } else null
        if (tete == "v" && ext == "m4s" && k != null) return images(k)?.let { Reponse("video/mp4", it) }
        val i = tete.drop(1).toIntOrNull() ?: return null
        if (tete[0] == 'a' && i in sons.indices) { val s = sons[i]; return when {
            ext == "m3u8" -> Reponse(LISTE, playlist(tete).toByteArray())
            ext == "mp4" -> Reponse("audio/mp4", Boites.debutSon(asc(s.piste, s.converti), s.frequence.toInt(), if (s.converti) 2 else s.piste.canaux))
            ext == "m4s" && k != null -> morceau(s, k)?.let { Reponse("audio/mp4", it) }
            else -> null
        } }
        if (tete[0] == 't' && i in mkv.textes.indices) return when { ext == "m3u8" -> Reponse(LISTE, playlist(tete).toByteArray()); ext == "vtt" && k != null -> Reponse("text/vtt", soustitres(mkv.textes[i], k).toByteArray()); else -> null }
        return null
    }
    private fun maitre(): String = buildString {
        append("#EXTM3U\n#EXT-X-VERSION:7\n#EXT-X-INDEPENDENT-SEGMENTS\n")
        fun propre(t: String) = t.filter { it != '"' && it != '\n' && it != '\r' }
        sons.forEachIndexed { i, a -> append("#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"son\",NAME=\"${propre(if (sons.take(i).any { it.nom == a.nom }) "${a.nom} ${i + 1}" else a.nom)}\",${if (a.langue.isEmpty()) "" else "LANGUAGE=\"${propre(a.langue)}\","}DEFAULT=${if (i == choisi) "YES" else "NO"},AUTOSELECT=YES,CHANNELS=\"${if (a.converti) 2 else maxOf(1, a.piste.canaux)}\",URI=\"a$i.m3u8\"\n") }
        val textes = mkv.textes
        if (ajout != null) append("#EXT-X-MEDIA:TYPE=SUBTITLES,GROUP-ID=\"texte\",NAME=\"$AJOUTES\",LANGUAGE=\"fr\",DEFAULT=NO,AUTOSELECT=NO,FORCED=NO,URI=\"sous.m3u8\"\n")
        textes.forEachIndexed { i, t -> val l = code(t.langue); append("#EXT-X-MEDIA:TYPE=SUBTITLES,GROUP-ID=\"texte\",NAME=\"${propre(nomLangue(l) ?: "Sous-titres")}${if (t.nom.isEmpty()) "" else " · " + propre(t.nom)} ${i + 1}\",LANGUAGE=\"${propre(l)}\",DEFAULT=NO,AUTOSELECT=NO,FORCED=${if (t.force) "YES" else "NO"},URI=\"t$i.m3u8\"\n") }
        val codecs = listOf(Boites.codec(video)) + sons.map { if (it.converti) "mp4a.40.2" else Boites.codecAAC(asc(it.piste, false)) }.distinct().sorted()
        val debit = (mkv.taille * 8 / maxOf(1.0, fin)).toLong()
        append("#EXT-X-STREAM-INF:BANDWIDTH=${debit * 3 / 2},AVERAGE-BANDWIDTH=$debit,CODECS=\"${codecs.joinToString(",")}\"${if (video.largeur > 0) ",RESOLUTION=${video.largeur}x${video.hauteur}" else ""}${if (sons.isEmpty()) "" else ",AUDIO=\"son\""}${if (textes.isEmpty() && ajout == null) "" else ",SUBTITLES=\"texte\""}\nv.m3u8\n")
    }
    private fun limite(k: Int) = if (k < bornes.size) bornes[k].temps else fin
    private fun playlist(p: String): String = buildString {
        val texte = p.startsWith("t"); val d = bornes.indices.map { limite(it + 1) - bornes[it].temps }
        append("#EXTM3U\n#EXT-X-VERSION:7\n#EXT-X-TARGETDURATION:${ceil(d.maxOrNull() ?: 6.0).toInt()}\n#EXT-X-MEDIA-SEQUENCE:0\n#EXT-X-PLAYLIST-TYPE:VOD\n")
        if (!texte) append("#EXT-X-INDEPENDENT-SEGMENTS\n#EXT-X-MAP:URI=\"$p.mp4\"\n")
        d.forEachIndexed { k, x -> append("#EXTINF:${n(x)},\n$p-$k.${if (texte) "vtt" else "m4s"}\n") }
        append("#EXT-X-ENDLIST\n")
    }

    // ---- images ----
    /** Le son demande un peu de ce qui précède : partir de là évite de revenir en arrière chez le fournisseur. */
    private fun viser(k: Int) = mkv.viser(bornes[maxOf(0, k - 1)].groupe)
    private class Image(val pts: Long, val cle: Boolean, val zone: Zone)
    private fun images(k: Int): ByteArray? {
        val a = bornes[k].temps; val b = limite(k + 1); val dernier = k + 1 == bornes.size; val l = ArrayList<Image>(); var dedans = false
        viser(k)
        mkv.parcourir(bornes[k].groupe) { x, _ ->
            val z = x.images.firstOrNull(); if (x.piste != video.numero || z == null) return@parcourir true
            val t = mkv.secondes(x.temps)
            if (x.cle && !dedans && abs(t - a) < 0.0015) dedans = true else if (x.cle && dedans && !dernier && t > b - 0.0015) return@parcourir false
            if (dedans) l.add(Image((t * HORLOGE).roundToLong(), x.cle, z)); true
        }
        // Le MKV ne dit que l'heure d'affichage ; l'ordre de décodage suit la même suite d'instants.
        val inst = LongArray(l.size) { l[it].pts }.also { it.sort() }
        val pas = if (video.duree > 0) (video.duree * HORLOGE / 1e9).roundToLong() else if (inst.size > 1) (inst.last() - inst[0]) / (inst.size - 1) else 3600
        val e = l.mapIndexed { i, x -> Boites.Echantillon((if (i + 1 < l.size) inst[i + 1] - inst[i] else maxOf(1, pas)).coerceAtLeast(0), x.zone.n + video.entete.size, x.cle, (x.pts - inst[i]).toInt()) }
        return Boites.morceau(k + 1, maxOf(0, inst.firstOrNull() ?: 0), e) { d, o -> var p = o; for (x in l) { video.entete.copyInto(d, p); p += video.entete.size; if (!mkv.copier(x.zone, d, p)) return@morceau false; p += x.zone.n }; true }
    }

    // ---- son ----
    private class Bout(val t: Double?, val z: Zone)
    private fun morceau(s: Son, k: Int): ByteArray? {
        val f = s.frequence.toDouble()
        // Les images de son tombent sur une grille fixe, la même pour tous les morceaux : aucun trou d'un morceau à l'autre.
        fun rang(t: Double) = maxOf(0L, ceil((t * f - s.origine) / 1024).toLong())
        val n0 = if (k == 0) 0 else rang(bornes[k].temps); val n1 = maxOf(n0, rang(limite(k + 1)))
        val paquet = 1024 / f; val marge = if (s.converti) 0.2 else 0.05
        val t0 = (s.origine + n0 * 1024.0) / f - marge; val t1 = (s.origine + n1 * 1024.0) / f + marge
        // L'heure n'est sûre que pour la première image d'un bloc ; les autres la suivent.
        val l = ArrayList<Bout>()
        viser(k)
        mkv.parcourir(bornes[maxOf(0, k - 1)].groupe) { x, _ ->
            val t = mkv.secondes(x.temps)
            // Le son et l'image sont entrelacés à peu près : on lit un peu au-delà.
            if (t > t1 + 3) return@parcourir false
            if (x.piste == s.piste.numero) { if (s.converti) { if (t >= t0 - 0.2 && t <= t1) x.images.forEachIndexed { i, z -> l.add(Bout(if (i == 0) t else null, z)) } } else x.images.forEachIndexed { i, z -> val u = t + i * paquet; if (u >= t0 - paquet && u <= t1) l.add(Bout(u, z)) } }
            true
        }
        val tete = s.piste.entete; fun donnees(z: Zone) = if (tete.isEmpty()) mkv.octets(z) else tete + mkv.octets(z)
        var e: List<ByteArray>; var debut = n0; val vide = { Boites.morceau(k + 1, maxOf(0, s.origine + n0 * 1024), emptyList()) { _, _ -> true } }
        if (s.converti) {
            if (l.isEmpty() || n1 == n0) return vide()
            // Un passage abîmé reste muet ; seul le tout premier morceau décide si ce son est lisible.
            e = conversion.convertir(s.piste, l.map { p -> Paquet(donnees(p.z), p.t?.let { (it * f).roundToLong() - s.origine }) }, n0 until n1) ?: return if (k == 0) null else vide()
        } else {
            val r = ArrayList<ByteArray>(); var suivant = n0; var premier = true
            for (p in l) {
                val n = (((p.t ?: continue) * f - s.origine) / 1024).roundToLong(); if (n < n0 || n >= n1) continue
                if (premier) { debut = n; suivant = n; premier = false }
                // Les heures du MKV sont arrondies à la milliseconde : les images se suivent, sauf vrai trou.
                if (n > suivant + 1 && r.isNotEmpty()) while (suivant < n) { r.add(r.last()); suivant++ }
                r.add(donnees(p.z)); suivant++
            }
            e = r
        }
        return Boites.morceau(k + 1, maxOf(0, s.origine + debut * 1024), e.map { Boites.Echantillon(1024, it.size, true, 0) }) { d, o -> var p = o; for (x in e) { x.copyInto(d, p); p += x.size }; true }
    }

    // ---- sous-titres ----
    private fun soustitres(p: Matroska.Piste, k: Int): String {
        val debut = if (k == 0) Double.NEGATIVE_INFINITY else bornes[k].temps; val lim = if (k + 1 == bornes.size) Double.POSITIVE_INFINITY else bornes[k + 1].temps
        val s = StringBuilder("WEBVTT\nX-TIMESTAMP-MAP=LOCAL:00:00:00.000,MPEGTS:0\n\n"); val ass = p.codec.startsWith("S_TEXT/ASS") || p.codec.startsWith("S_TEXT/SSA")
        viser(k)
        mkv.parcourir(bornes[maxOf(0, k - 1)].groupe) { b, _ ->
            val u = mkv.secondes(b.temps); if (u > lim + 1) return@parcourir false
            val z = b.images.firstOrNull(); if (b.piste != p.numero || u < debut || u >= lim || z == null) return@parcourir true
            var t = String(p.entete + mkv.octets(z), Charsets.UTF_8)
            if (ass) t = t.split(",", limit = 9).last().replace("\\N", "\n").replace(Regex("\\{[^}]*\\}"), "")
            t = t.replace(Regex("</?font[^>]*>"), "").replace("-->", "→").lines().filter { it.isNotBlank() }.joinToString("\n")
            if (t.isNotEmpty()) s.append("${heure(u)} --> ${heure(u + (b.duree?.let(mkv::secondes) ?: 3.0))}\n$t\n\n"); true
        }
        return s.toString()
    }

    companion object {
        const val LISTE = "application/x-mpegURL"; const val AJOUTES = "Ajoutés dans Lucarne"; private const val HORLOGE = 90_000.0
        private fun n(d: Double) = String.format(Locale.ROOT, "%.5f", d)
        fun heure(t: Double): String { val m = (maxOf(0.0, t) * 1000).roundToLong(); return String.format(Locale.ROOT, "%02d:%02d:%02d.%03d", m / 3_600_000, m / 60_000 % 60, m / 1000 % 60, m % 1000) }
        /** Son que le Chromecast lit partout, tel quel dans le MKV. */
        fun sonCourant(c: String) = c.startsWith("A_AAC") || c.startsWith("A_MPEG/L3") || c == "A_OPUS" || c == "A_VORBIS"
        fun convertible(c: String) = listOf("A_AC3", "A_EAC3", "A_DTS", "A_TRUEHD", "A_MPEG/L2", "A_MPEG/L3", "A_FLAC", "A_OPUS").any { c.startsWith(it) }
        private val CODES = mapOf("fre" to "fr", "fra" to "fr", "vff" to "fr", "eng" to "en", "ger" to "de", "deu" to "de", "spa" to "es", "ita" to "it", "por" to "pt", "jpn" to "ja", "ara" to "ar", "rus" to "ru", "dut" to "nl", "nld" to "nl", "kor" to "ko", "chi" to "zh", "zho" to "zh", "tur" to "tr", "pol" to "pl")
        fun code(l: String): String { val c = l.lowercase().substringBefore('-'); return CODES[c] ?: c }
        fun nomLangue(c: String): String? = if (c.isEmpty() || c == "und") null else Locale(c).getDisplayLanguage(Locale.FRENCH).takeIf { it.isNotBlank() && it != c }?.replaceFirstChar { it.uppercase() }
        fun asc(p: Matroska.Piste, converti: Boolean): ByteArray {
            if (converti) return byteArrayOf(0x11, 0x90.toByte())
            if (p.prive.size in 2..64) return p.prive
            val f = listOf(96000, 88200, 64000, 48000, 44100, 32000, 24000, 22050, 16000, 12000, 11025, 8000).indexOf(p.frequence.toInt()).let { if (it < 0) 3 else it }
            val v = (2 shl 11) or (f shl 7) or (minOf(7, p.canaux) shl 3); return byteArrayOf((v shr 8).toByte(), v.toByte())
        }
        fun creer(m: Matroska, francais: Boolean, conversion: Conversion): Decoupage? {
            val v = m.video ?: return null; val avc = v.codec == "V_MPEG4/ISO/AVC"
            if (!(avc && v.prive.size > 6 || v.codec == "V_MPEGH/ISO/HEVC" && v.prive.size > 22)) return null
            if (m.reperes.size < 2) m.indexer()
            val r0 = m.reperes.firstOrNull() ?: return null; val f = m.distant
            if (f != null) { if (m.reperes.size < 2) return null; f.debit(m.taille / maxOf(60.0, m.duree)); m.viser(r0.groupe); f.continu = true }
            // Premier instant de chaque piste de son : il cale la grille des images AAC.
            val premiers = HashMap<Int, Long>(); val voulus = m.sons.map { it.numero }.toSet(); var vus = 0
            m.parcourir(r0.groupe) { b, _ -> if (b.piste in voulus && b.piste !in premiers) premiers[b.piste] = b.temps; vus++; premiers.size < voulus.size && vus < (if (f == null) 4000 else 1500) }
            val l = ArrayList<Son>()
            for (p in m.sons) {
                val t = premiers[p.numero] ?: continue; val aac = p.codec.startsWith("A_AAC"); if (!aac && !convertible(p.codec)) continue
                val hz = if (aac) p.frequence.toLong() else 48_000L; val c = code(p.langue); val langue = nomLangue(c) ?: "Piste ${l.size + 1}"
                l.add(Son(p, !aac, if (p.nom.isEmpty()) langue else "$langue · ${p.nom}", c, (m.secondes(t) * hz).roundToLong(), hz))
            }
            if (l.isEmpty() && m.sons.isNotEmpty()) return null
            var rep = m.reperes; var reprises = true
            // La télé n'accepte de reprendre une vidéo H.264 que sur une image qui remet tout à zéro (IDR). D'autres images complètes portent la même marque
            // dans le MKV : on les évite, sauf si le film n'a presque que ça.
            if (avc) {
                val n = (v.prive[4].toInt() and 3) + 1
                // À distance, seul le début est vérifié : il montre déjà comment le film a été fabriqué.
                val vues = if (f == null) rep else rep.filter { m.secondes(it.temps - r0.temps) < 7 }
                val francs = vues.filter { franche(m, v, it, n) } + if (f == null) emptyList() else rep.drop(vues.size)
                val inst = francs.map { m.secondes(it.temps) } + maxOf(m.duree, m.secondes(rep.last().temps))
                val ecart = inst.zipWithNext { x, y -> y - x }.maxOrNull() ?: Double.POSITIVE_INFINITY
                // Un enregistrement coupé n'importe où commence quelques secondes plus loin, sur une image propre.
                val tete = francs.firstOrNull()?.let { m.secondes(it.temps) - m.secondes(rep[0].temps) } ?: Double.POSITIVE_INFINITY
                reprises = francs.size == rep.size || f == null && ecart < 40 && tete < 15
                if (reprises) rep = francs else if (tete > 0) return null
            }
            val b = ArrayList<Borne>(); for (r in rep) { val t = m.secondes(r.temps); if (b.isEmpty() || t - b.last().temps >= 6) b.add(Borne(t, r.groupe)) }
            val fin = maxOf(m.duree, b.last().temps + 1)
            // Un dernier morceau minuscule se joint au précédent.
            if (b.size > 1 && fin - b.last().temps < 1) b.removeAt(b.size - 1)
            val choisi = l.indexOfFirst { (it.langue == "fr") == francais }.takeIf { it >= 0 } ?: l.indexOfFirst { it.piste.defaut }.coerceAtLeast(0)
            return Decoupage(m, v, l, b, fin, conversion, choisi, reprises)
        }
        private fun franche(m: Matroska, v: Matroska.Piste, r: Matroska.Repere, n: Int): Boolean {
            var idr = false; var vus = 0
            m.parcourir(r.groupe) { b, _ ->
                vus++; val z = b.images.firstOrNull(); if (b.piste != v.numero || b.temps != r.temps || z == null) return@parcourir vus < 2000
                // Tête de l'image : réglages éventuels, puis la première tranche dit tout.
                val d = v.entete + m.octets(Zone(z.a, minOf(z.b, z.a + 4096))); var i = 0
                while (i + n < d.size) { var t = 0; for (x in 0 until n) t = (t shl 8) or (d[i + x].toInt() and 255); val g = d[i + n].toInt() and 31; if (g == 5) { idr = true; break }; if (g == 1 || t <= 0) break; i += n + t }
                false
            }
            return idr
        }
    }
}

/** Les boîtes d'un fichier MP4 en morceaux. */
object Boites {
    class Echantillon(val duree: Long, val taille: Int, val cle: Boolean, val ecart: Int)
    private fun u16(v: Int) = byteArrayOf((v shr 8).toByte(), v.toByte())
    private fun u32(v: Long) = byteArrayOf((v shr 24).toByte(), (v shr 16).toByte(), (v shr 8).toByte(), v.toByte())
    private fun u32(v: Int) = u32(v.toLong())
    private fun u64(v: Long) = u32(v ushr 32) + u32(v)
    private fun joindre(vararg l: ByteArray): ByteArray { val o = ByteArrayOutputStream(l.sumOf { it.size }); l.forEach { o.write(it) }; return o.toByteArray() }
    private fun b(n: String, vararg l: ByteArray) = joindre(u32(l.sumOf { it.size } + 8), n.toByteArray(Charsets.US_ASCII), *l)
    private fun plein(version: Int, marques: Int) = u32((version shl 24) or marques)
    private fun z(n: Int) = ByteArray(n)
    private val matrice = joindre(u32(0x10000), z(12), u32(0x10000), z(12), u32(0x40000000))

    fun debutVideo(p: Matroska.Piste): ByteArray {
        val avc = p.codec == "V_MPEG4/ISO/AVC"
        val e = b(if (avc) "avc1" else "hvc1", z(6), u16(1), z(16), u16(p.largeur), u16(p.hauteur), u32(0x480000), u32(0x480000), u32(0), u16(1), z(32), u16(24), u16(0xFFFF), b(if (avc) "avcC" else "hvcC", p.prive))
        return debut(90_000, "vide", "Video", b("vmhd", plein(0, 1), z(8)), e, p.largeur, p.hauteur)
    }
    fun debutSon(asc: ByteArray, frequence: Int, canaux: Int): ByteArray {
        fun desc(t: Int, d: ByteArray) = byteArrayOf(t.toByte(), d.size.toByte()) + d
        val es = desc(3, joindre(u16(1), byteArrayOf(0), desc(4, joindre(byteArrayOf(0x40, 0x15, 0, 0, 0), u32(256_000), u32(192_000), desc(5, asc))), desc(6, byteArrayOf(2))))
        val e = b("mp4a", z(6), u16(1), z(8), u16(canaux), u16(16), u32(0), u32(minOf(frequence, 65_535).toLong() shl 16), b("esds", plein(0, 0), es))
        return debut(frequence, "soun", "Son", b("smhd", plein(0, 0), z(4)), e, 0, 0)
    }
    private fun debut(horloge: Int, genre: String, nom: String, tete: ByteArray, entree: ByteArray, l: Int, h: Int): ByteArray {
        val v = plein(0, 0)
        val stbl = b("stbl", b("stsd", v, u32(1), entree), b("stts", v, u32(0)), b("stsc", v, u32(0)), b("stsz", v, u32(0), u32(0)), b("stco", v, u32(0)))
        val minf = b("minf", tete, b("dinf", b("dref", v, u32(1), b("url ", plein(0, 1)))), stbl)
        val mdia = b("mdia", b("mdhd", v, z(8), u32(horloge), u32(0), u16(0x55C4), u16(0)), b("hdlr", v, u32(0), genre.toByteArray(), z(12), nom.toByteArray(), z(1)), minf)
        val tkhd = b("tkhd", plein(0, 7), z(8), u32(1), u32(0), u32(0), z(8), u16(0), u16(0), u16(if (genre == "soun") 0x100 else 0), u16(0), matrice, u32(l.toLong() shl 16), u32(h.toLong() shl 16))
        val mvhd = b("mvhd", v, z(8), u32(1000), u32(0), u32(0x10000), u16(0x100), z(10), matrice, z(24), u32(2))
        return joindre(b("ftyp", "iso6".toByteArray(), u32(1), "iso6cmfcmp41".toByteArray()), b("moov", mvhd, b("trak", tkhd, mdia), b("mvex", b("trex", v, u32(1), u32(1), u32(0), u32(0), u32(0)))))
    }
    /** [remplir] écrit les images à partir de l'endroit donné ; faux : le morceau est abandonné. */
    fun morceau(n: Int, base: Long, l: List<Echantillon>, remplir: (ByteArray, Int) -> Boolean): ByteArray? {
        val octets = l.sumOf { it.taille }
        // Durée, taille, marques et décalage signé pour chaque image.
        val t = java.nio.ByteBuffer.allocate(l.size * 16); for (e in l) { t.putInt(e.duree.toInt()); t.putInt(e.taille); t.putInt(if (e.cle) 0x02000000 else 0x01010000); t.putInt(e.ecart) }
        fun moof(place: Int) = b("moof", b("mfhd", plein(0, 0), u32(n)), b("traf", b("tfhd", plein(0, 0x020000), u32(1)), b("tfdt", plein(1, 0), u64(base)), b("trun", plein(1, 0xF01), u32(l.size), u32(place), t.array())))
        val tete = joindre(b("styp", "msdh".toByteArray(), u32(0), "msdhcmfc".toByteArray()), moof(moof(0).size + 8), u32(octets + 8), "mdat".toByteArray())
        val d = tete.copyOf(tete.size + octets)
        return if (remplir(d, tete.size)) d else null
    }
    fun codec(p: Matroska.Piste): String {
        val c = p.prive; fun o(i: Int) = c[i].toInt() and 255
        if (p.codec == "V_MPEG4/ISO/AVC") return "avc1." + (1..3).joinToString("") { String.format(Locale.ROOT, "%02X", o(it)) }
        // Profil, compatibilités (bits retournés), niveau, contraintes sans les zéros de la fin.
        val compat = Integer.reverse((o(2) shl 24) or (o(3) shl 16) or (o(4) shl 8) or o(5)).toLong() and 0xFFFFFFFFL
        val contraintes = (6..11).map { o(it) }.dropLastWhile { it == 0 }
        return "hvc1." + listOf("", "A", "B", "C")[o(1) shr 6] + "${o(1) and 31}." + compat.toString(16).uppercase() + "." + (if (o(1) and 32 != 0) "H" else "L") + "${o(12)}" + contraintes.joinToString("") { "." + it.toString(16).uppercase() }
    }
    fun codecAAC(asc: ByteArray) = "mp4a.40.${maxOf(1, (asc.firstOrNull()?.toInt()?.and(255) ?: 0x10) shr 3)}"
}
