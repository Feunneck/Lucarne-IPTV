package io.lucarne.tv

import io.lucarne.tv.data.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.file.Files
import java.util.zip.GZIPOutputStream

class M3uTest {
    /** Un serveur de quelques lignes : null = 404. */
    private class Serveur(val f: (String) -> ByteArray?) : AutoCloseable {
        private val s = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1")); val base = "http://127.0.0.1:${s.localPort}"
        init { Thread { runCatching { while (true) { val c = s.accept(); Thread { runCatching { c.use { val l = it.getInputStream().bufferedReader(); val p = l.readLine().split(' ')[1]; while (l.readLine().isNotEmpty()) Unit; val b = f(p)
            it.getOutputStream().buffered().let { o -> o.write("HTTP/1.1 ${if (b == null) "404 Non" else "200 OK"}\r\nContent-Length: ${b?.size ?: 0}\r\nConnection: close\r\n\r\n".toByteArray()); b?.let(o::write); o.flush() } } } }.start() } } }.apply { isDaemon = true; start() } }
        override fun close() = s.close()
    }
    private fun liste(s: String) = ArrayList<M3u.Entree>().also { l -> M3u.lire(s.byteInputStream()) { l += it } }
    private fun gz(s: String) = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(s.toByteArray()) } }.toByteArray()

    @Test fun `une virgule entre guillemets ne coupe pas le nom`() {
        val e = liste("\uFEFF#EXTM3U\r\n#EXTINF:-1 tvg-id=\"Un.fr\" group-title=\"Infos, débats\",Chaîne 1, HD\r\n#EXTVLCOPT:http-user-agent=x\r\nhttp://h/a.ts\r\n").single()
        assertEquals("Chaîne 1, HD", e.nom); assertEquals("Infos, débats", e.groupe); assertEquals("Un.fr", e.epg); assertEquals(M3u.Genre.DIRECT, e.genre)
    }
    @Test fun `films, épisodes et chaînes se distinguent`() {
        val l = liste("""#EXTM3U
#EXTINF:-1 group-title="Cinéma",Un film (2020)
http://h/movie/a/b/12.mkv
#EXTINF:-1 group-title="Séries FR",La série S02 E05
http://h/series/a/b/99.mp4
#EXTINF:-1,Autre 1x03
http://h/x.mp4
#EXTINF:-1,Plus S01E01
http://h/live/plus.m3u8
#EXTGRP:Sport
#EXTINF:-1,Chaîne
#EXTGRP:Sport
http://h/123
""")
        assertEquals(listOf(M3u.Genre.FILM, M3u.Genre.EPISODE, M3u.Genre.EPISODE, M3u.Genre.DIRECT, M3u.Genre.DIRECT), l.map { it.genre })
        assertEquals("La série", l[1].serie); assertEquals(2 to 5, l[1].saison to l[1].numero); assertEquals("Autre", l[2].serie); assertEquals("Sport", l[4].groupe); assertEquals("mkv", l[0].ext)
    }
    @Test fun `une page web n'est pas une liste`() { assertThrows(XtreamException::class.java) { liste("<html><body>Erreur</body></html>") } }
    @Test fun `les rediffusions suivent ce que la liste annonce`() {
        fun u(attr: String, url: String) = M3u.rediffusion(M3u.entree("#EXTINF:-1 $attr,A", url, null), 1_700_000_000, 60, 1_700_010_000)
        assertNull(u("", "http://h/a.m3u8"))
        assertEquals("http://h/a.m3u8?utc=1700000000&lutc=1700010000", u("catchup=\"shift\" catchup-days=\"7\"", "http://h/a.m3u8"))
        assertEquals("http://h/a.m3u8?s=1700000000&d=3600", u("catchup=\"append\" catchup-source=\"?s={utc}&d={duration}\"", "http://h/a.m3u8"))
        assertEquals("http://h/r/2023-11-14/60", u("catchup=\"default\" catchup-source=\"http://h/r/{Y}-{m}-{d}/{duration:60}\"", "http://h/a.m3u8"))
        assertEquals("http://h/c/archive-1700000000-3600.m3u8?token=x", u("catchup=\"flussonic\"", "http://h/c/index.m3u8?token=x"))
        assertTrue(u("catchup=\"xc\"", "http://h:80/live/a/b/12.ts")!!.startsWith("http://h:80/timeshift/a/b/60/"))
    }
    @Test fun `un lien avec un compte reste un compte Xtream`() {
        assertNull(M3u.lien("http://h:80/get.php?username=a&password=b&type=m3u_plus")); assertNotNull(M3u.lien("https://h/liste.m3u")); assertNull(M3u.lien("h.tld:8080"))
        assertTrue(M3u.fichier("https://h/liste.m3u8")); assertFalse(M3u.fichier("http://h:8080"))
        assertTrue(M3u.web("http://h:80/xmltv.php?username=a&password=b")); assertFalse(M3u.web("h/xmltv.php")); assertNotNull(io.lucarne.tv.ui.compteDepuis(true, "https://h/l.m3u", "http://h/xmltv.php?username=a&password=b", "", "", "").first)
        val c = M3u.compte("https://h/prive/cle123.m3u", "https://g/g.xml", "")
        assertFalse((c.host + c.user + c.label + c.key).contains("cle123")); assertEquals("https://g/g.xml", M3u.guide(c)); assertTrue(M3u.est(c))
    }
    @Test fun `une liste devient un catalogue entier avec son guide`() = runBlocking {
        val now = System.currentTimeMillis() / 1000; fun h(t: Long) = java.time.Instant.ofEpochSecond(t).atZone(java.time.ZoneOffset.ofHours(1)).format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMddHHmmss")) + " +0100"
        val guide = """<?xml version="1.0"?><!DOCTYPE tv SYSTEM "http://192.0.2.1/xmltv.dtd"><tv><channel id="c1"><display-name>Chaîne Une</display-name></channel><channel id="z"><display-name>Ailleurs</display-name></channel>
<programme start="${h(now - 7200)}" stop="${h(now - 600)}" channel="c1"><title>Avant &amp; après</title></programme><programme start="${h(now - 600)}" stop="${h(now + 3600)}" channel="c1"><title>Maintenant</title><desc>Résumé</desc></programme><programme start="${h(now)}" stop="${h(now + 60)}" channel="z"><title>Non</title></programme></tv>"""
        var demandes = 0; var texte = ""; val s = Serveur { when (it) { "/l.m3u" -> { demandes++; texte.toByteArray() }; "/guide.xml.gz" -> gz(guide); else -> null } }; val base = s.base
        texte = """#EXTM3U url-tvg="$base/guide.xml.gz"
#EXTINF:-1 tvg-logo="$base/l.png" group-title="Général" catchup="shift",Chaîne Une
$base/une.ts|User-Agent=x
#EXTINF:-1 group-title="Général",Chaîne Deux
$base/deux.m3u8
#EXTINF:-1 group-title="Films",Film "A"
$base/movie/1.mkv
#EXTINF:-1 group-title="Séries",Série S01E02
$base/series/2.mkv
#EXTINF:-1 group-title="Séries",Série S01E01
$base/series/1.mkv
"""
        try {
            M3u.dossier = Files.createTempDirectory("m3u").toFile(); val c = XtreamClient(M3u.compte("$base/l.m3u", "", "")); c.authenticate()
            fun <T> lire(a: String, f: (java.io.InputStream) -> T): T { val out = java.io.File.createTempFile("partie", ".gz"); runBlocking { c.downloadTo("&action=$a", out) {} }; return java.util.zip.GZIPInputStream(out.inputStream()).use(f) }
            val live = lire("get_live_streams", CatalogParser::live); val cats = lire("get_live_categories", CatalogParser::categories); val vod = lire("get_vod_streams", CatalogParser::vod); val series = lire("get_series", CatalogParser::series)
            assertEquals("une seule demande pour tout le catalogue, plus la vérification", 2, demandes)
            assertEquals(listOf("Chaîne Une", "Chaîne Deux"), live.map { it.name }); assertEquals("Général", cats.single().name); assertEquals(cats.single().id, live[0].categoryId); assertTrue(live[0].hasArchive); assertFalse(live[1].hasArchive)
            assertEquals("Film \"A\"", vod.single().name); assertEquals("$base/movie/1.mkv", c.vodUrl(vod[0].id, "mkv")); assertEquals("$base/une.ts", c.liveUrl(live[0].id)); assertTrue(c.tamponnable(live[0].id)); assertFalse(c.tamponnable(live[1].id))
            val i = c.seriesInfo(series.single().id); assertEquals(listOf(1, 2), i.seasons[1]!!.map { it.number }); assertEquals("$base/series/1.mkv", c.seriesUrl(i.seasons[1]!![0].id, "mkv"))
            val g = c.fullEpg(live[0].id); assertEquals(listOf("Avant & après", "Maintenant"), g.map { it.title }); assertEquals("Résumé", g[1].description); assertTrue(g[0].hasArchive)
            assertEquals("Maintenant", c.shortEpg(live[0].id).single().title); assertTrue(c.fullEpg(live[1].id).isEmpty())
            assertEquals(1, c.timeshiftCandidates(listOf(live[0].id), now - 7200, 60).distinct().size)
        } finally { s.close() }
    }
    @Test fun `cent mille titres se préparent vite et sans tout garder`() {
        val b = buildString { append("#EXTM3U\n"); for (i in 1..100_000) append("#EXTINF:-1 tvg-id=\"\" tvg-logo=\"http://h/$i.jpg\" group-title=\"Groupe ${i % 90}\",Titre $i\nhttp://h/movie/u/p/$i.mkv\n") }.toByteArray(); val s = Serveur { b }
        try { M3u.dossier = Files.createTempDirectory("m3u").toFile(); val r = M3u.Rangee(M3u.compte("${s.base}/l.m3u", "", "")); val t = System.nanoTime(); r.preparer(true); println("100 000 titres : ${(System.nanoTime() - t) / 1_000_000} ms")
            val u = System.nanoTime(); assertEquals("http://h/movie/u/p/77777.mkv", r.adresse(M3u.numeroDe("http://h/movie/u/p/77777.mkv"))); println("adresse : ${(System.nanoTime() - u) / 1_000_000} ms") } finally { s.close() }
    }
}
