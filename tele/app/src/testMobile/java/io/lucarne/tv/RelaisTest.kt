package io.lucarne.tv

import io.lucarne.tv.mobile.cast.*
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.net.ServerSocket
import java.nio.file.Files

/** Le chemin complet vers la télé : un fichier fabriqué par ffmpeg passe par le relais, et ffmpeg le relit comme le ferait un Chromecast. */
class RelaisTest {
    private val dossier = Files.createTempDirectory("relais").toFile()
    private val client = OkHttpClient()
    private fun lancer(vararg c: String): Pair<Int, String> { val p = ProcessBuilder(*c).redirectErrorStream(true).directory(dossier).start(); val t = p.inputStream.bufferedReader().readText(); return p.waitFor() to t }
    private fun ffmpeg(vararg c: String): String { val (r, t) = lancer("ffmpeg", "-hide_banner", "-loglevel", "error", "-y", *c); assertEquals(t, 0, r); return t }
    private fun sonder(u: String, vararg c: String) = lancer("ffprobe", "-v", "error", *c, u).second.trim()
    private fun pret() = assumeTrue(runCatching { lancer("ffmpeg", "-version").first == 0 && lancer("ffprobe", "-version").first == 0 }.getOrDefault(false))
    private val muet = Conversion { _, _, r -> r.map { byteArrayOf(0x21, 0x10, 0x04, 0x60, 0x8C.toByte(), 0x1C) } }
    private fun relais() = Relais(File(dossier, "avance"), client, "essai", muet)
    private fun film(nom: String, vararg codecs: String): File {
        File(dossier, "s.srt").writeText("1\n00:00:02,000 --> 00:00:04,000\nBonjour <b>toi</b>\n\n2\n00:00:15,000 --> 00:00:16,500\nEncore\n")
        ffmpeg("-f", "lavfi", "-i", "testsrc2=size=320x180:rate=25:duration=31", "-f", "lavfi", "-i", "sine=frequency=440:sample_rate=48000:duration=31", "-i", "s.srt", "-map", "0", "-map", "1", "-map", "2", *codecs, "-c:s", "srt", "-metadata:s:a:0", "language=fre", nom)
        return File(dossier, nom)
    }
    private fun images(u: String) = sonder(u, "-count_frames", "-select_streams", "v:0", "-show_entries", "stream=nb_read_frames", "-of", "csv=p=0", "-allowed_extensions", "ALL").lines().last { it.isNotBlank() }.trim(',').toInt()

    @Test fun mkvH264() {
        pret(); val f = film("a.mkv", "-c:v", "libx264", "-g", "50", "-bf", "2", "-pix_fmt", "yuv420p", "-c:a", "aac", "-ac", "2")
        val r = relais(); val u = r.decouper(SourceFichier(f), true, "WEBVTT\n\n00:00:01.000 --> 00:00:02.000\nSalut\n", "127.0.0.1")!!
        val m = client.newCall(Request.Builder().url(u).build()).execute().use { assertEquals("*", it.header("Access-Control-Allow-Origin")); it.body!!.string() }
        assertTrue(m, "avc1.64" in m && "mp4a.40.2" in m && "NAME=\"Français\"" in m && Decoupage.AJOUTES in m)
        assertEquals(31 * 25, images(u))
        assertEquals("", ffmpeg("-allowed_extensions", "ALL", "-i", u, "-map", "0:v:0", "-map", "0:a:0", "-f", "null", "-"))
        // le son ne dérive pas : même durée que l'image, sans trou
        val d = sonder(u, "-allowed_extensions", "ALL", "-select_streams", "a:0", "-show_entries", "packet=pts_time", "-of", "csv=p=0").lines().mapNotNull { it.trim(',').toDoubleOrNull() }
        assertTrue(d.zipWithNext { a, b -> b - a }.all { it in 0.015..0.03 }); assertTrue("${d.last()}", d.last() in 30.5..31.2)
        val t = client.newCall(Request.Builder().url(u.replace("film.m3u8", "t0-0.vtt")).build()).execute().use { it.body!!.string() }
        assertTrue(t, "00:00:02.000 --> 00:00:04.000\nBonjour <b>toi</b>" in t && "Encore" !in t)
        // sans le jeton, rien
        assertEquals(404, client.newCall(Request.Builder().url(u.replace(Regex("/[0-9a-f]{32}/"), "/x/")).build()).execute().use { it.code })
        r.arreter()
    }
    @Test fun mkvHevcEtDolby() {
        pret(); val f = film("b.mkv", "-c:v", "libx265", "-x265-params", "log-level=error:keyint=50", "-pix_fmt", "yuv420p10le", "-c:a", "ac3")
        var demandes = 0L; val r = Relais(File(dossier, "avance"), client, "essai") { p, l, rangs -> assertEquals("A_AC3", p.codec); assertTrue(l.isNotEmpty()); demandes += rangs.last - rangs.first + 1; muet.convertir(p, l, rangs) }
        val u = r.decouper(SourceFichier(f), true, null, "127.0.0.1")!!
        val m = client.newCall(Request.Builder().url(u).build()).execute().use { it.body!!.string() }; assertTrue(m, "hvc1.2.4.L" in m)
        assertEquals(31 * 25, images(u)); r.arreter()
    }
    /** Un serveur qui ne prend qu'une connexion à la fois, comme beaucoup d'abonnements, et la coupe deux fois. */
    private class Fournisseur(val f: File) {
        val s = ServerSocket(0); @Volatile var ensemble = 0; @Volatile var maximum = 0; @Volatile var coupures = 2; @Volatile var servis = 0L; val url = "http://127.0.0.1:${s.localPort}/movie/u/p/1.${f.extension}"
        init { Thread { while (true) { val c = runCatching { s.accept() }.getOrNull() ?: break; Thread { c.use { x -> runCatching {
            val t = StringBuilder(); val e = x.getInputStream(); while (!t.endsWith("\r\n\r\n")) t.append(e.read().toChar())
            synchronized(this) { ensemble++; maximum = maxOf(maximum, ensemble) }
            try {
                val a = Regex("bytes=(\\d+)-").find(t)?.groupValues?.get(1)?.toLong() ?: 0; val n = f.length(); val o = x.getOutputStream()
                o.write("HTTP/1.1 206 Partial Content\r\nContent-Type: application/octet-stream\r\nContent-Range: bytes $a-${n - 1}/$n\r\nContent-Length: ${n - a}\r\n\r\n".toByteArray())
                f.inputStream().use { i -> i.skip(a); val b = ByteArray(32_768); var k = 0L; while (true) { val r = i.read(b); if (r < 0) break; o.write(b, 0, r); k += r; servis += r; if (coupures > 0 && k > 1_500_000) { coupures--; break } } }
            } finally { synchronized(this) { ensemble-- } }
        } } }.start() } }.start() }
    }
    @Test fun mkvChezLeFournisseur() {
        pret(); val f = film("c.mkv", "-c:v", "libx264", "-g", "50", "-b:v", "3M", "-minrate", "3M", "-maxrate", "3M", "-bufsize", "3M", "-x264-params", "nal-hrd=cbr", "-pix_fmt", "yuv420p", "-c:a", "aac")
        val p = Fournisseur(f); val r = relais(); val s = r.distant(p.url) { true }!!
        val u = r.decouper(s, true, null, "127.0.0.1"); assertNotNull(u); assertFalse("L'adresse du fournisseur ne sort pas", "movie" in u!!)
        assertEquals(31 * 25, images(u)); assertTrue("connexions : ${p.maximum}", p.maximum <= 2); assertTrue("servi ${p.servis} pour ${f.length()}", p.servis < f.length() * 3); r.arreter(); p.s.close()
    }
    @Test fun mp4EtPlages() {
        pret(); ffmpeg("-f", "lavfi", "-i", "testsrc2=size=640x360:rate=25:duration=20", "-c:v", "libx264", "-b:v", "3M", "-pix_fmt", "yuv420p", "d.mp4"); val f = File(dossier, "d.mp4")
        val p = Fournisseur(f); val r = relais(); val u = r.devancer(p.url, "127.0.0.1") { true }!!; assertEquals(500, images(u))
        val b = client.newCall(Request.Builder().url(u).header("Range", "bytes=1000-1999").build()).execute().use { assertEquals(206, it.code); assertEquals("bytes 1000-1999/${f.length()}", it.header("Content-Range")); it.body!!.bytes() }
        assertArrayEquals(f.readBytes().copyOfRange(1000, 2000), b); r.couper()
        val v = r.servir(f, "127.0.0.1"); assertEquals(500, images(v)); r.arreter(); p.s.close()
    }
    @Test fun enregistrement() {
        pret(); ffmpeg("-f", "lavfi", "-i", "testsrc2=size=320x180:rate=25:duration=30", "-f", "lavfi", "-i", "sine=duration=30", "-c:v", "libx264", "-g", "50", "-pix_fmt", "yuv420p", "-c:a", "aac", "e.ts")
        val b = Bande.lire(File(dossier, "e.ts"))!!; assertTrue("${b.nombre}", b.nombre in 4..6); assertEquals(30.0, b.duree, 0.3)
        val r = relais(); val u = r.enregistrement(File(dossier, "e.ts"), "127.0.0.1")!!; assertEquals(750, images(u)); r.arreter()
    }
    /** Un replay donné en flux continu : coupé au vol, puis relu en entier par la télé. */
    @Test fun replayAuVol() {
        pret(); ffmpeg("-f", "lavfi", "-i", "testsrc2=size=320x180:rate=25:duration=40", "-f", "lavfi", "-i", "sine=duration=40", "-c:v", "libx264", "-g", "50", "-pix_fmt", "yuv420p", "-c:a", "aac", "r.ts")
        val p = Fournisseur(File(dossier, "r.ts")).apply { coupures = 0 }; val r = relais(); val u = r.couperAuVol(p.url, false, "127.0.0.1") { true }!!
        for (i in 0 until 50) { if ("ENDLIST" in client.newCall(Request.Builder().url(u).build()).execute().use { it.body!!.string() }) break; Thread.sleep(100) }
        assertEquals(1000, images(u)); r.arreter(); p.s.close()
    }
    @Test fun manifeste() {
        val t = Manifeste.recrire("#EXTM3U\n#EXT-X-KEY:METHOD=AES-128,URI=\"cle.bin\"\n#EXTINF:10,\n/hls/1.ts?a=b\nhttps://x.y/2.ts", "http://s.tld:80/live/u/p/9.m3u8") { "<$it>" }
        assertEquals("#EXTM3U\n#EXT-X-KEY:METHOD=AES-128,URI=\"<http://s.tld:80/live/u/p/cle.bin>\"\n#EXTINF:10,\n<http://s.tld:80/hls/1.ts?a=b>\n<https://x.y/2.ts>", t)
        assertEquals(5L..9L, Relais.bornes("bytes=5-", 10)); assertEquals(7L..9L, Relais.bornes("bytes=-3", 10)); assertNull(Relais.bornes("bytes=10-", 10))
    }
    @Test fun mixage() { val s = ShortArray(6 * 4410) { if (it % 6 == 2) 10_000 else 0 }; val m = Mixage.stereo48(s, 6, 44_100); assertEquals(4800 * 2, m.size); assertEquals(4949, m[100].toInt()); assertEquals(m[100], m[101]) }
}
