package io.lucarne.tv

import io.lucarne.tv.data.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class AjoutsTest {
    private fun dir() = File.createTempFile("lucarne-rec", "").let { it.delete(); it.mkdirs(); it }

    @Test fun demoRepond() {
        val c = XtreamClient(Demo.account); val now = 1_800_000_000L
        val live = c.parseLive(Demo.answer("get_live_streams", now) { 0 }); val vod = c.parseVod(Demo.answer("get_vod_streams", now) { 0 }); val ser = c.parseSeries(Demo.answer("get_series", now) { 0 })
        assertEquals(26, live.size); assertEquals(16, vod.size); assertEquals(8, ser.size)
        assertEquals(4, c.parseCategories(Demo.answer("get_live_categories", now) { 0 }).size)
        val epg = org.json.JSONObject(Demo.answer("get_short_epg", now) { if (it == "limit") 6 else 9010 }).getJSONArray("epg_listings")
        assertEquals(6, epg.length()); val e = epg.getJSONObject(0); assertTrue(e.getString("start_timestamp").toLong() <= now && e.getString("stop_timestamp").toLong() > now)
        // la même émission, demandée plus tard ou par le guide complet
        val full = org.json.JSONObject(Demo.answer("get_simple_data_table", now + 60) { 9010 }).getJSONArray("epg_listings")
        assertTrue((0 until full.length()).any { full.getJSONObject(it).getString("id") == e.getString("id") && full.getJSONObject(it).getString("title") == e.getString("title") })
        assertTrue(Demo.answer("get_series_info", now) { 500 }.contains("Contre-jour")); assertEquals("[]", Demo.answer("inconnu", now) { 0 })
        assertTrue(c.liveUrl(9001).startsWith("https://devstreaming")); assertFalse(XtreamClient(Account("http://serveur.exemple", "u", "p")).demo)
        // toutes les réponses passent aussi par le même analyseur qu'un vrai compte
        assertEquals(16, CatalogParser.vod(Demo.answer("get_vod_streams", now) { 0 }.byteInputStream()).size)
    }
    @Test fun demoParLeReseau() {
        val r = Http.shared.newCall(okhttp3.Request.Builder().url("http://${Demo.HOST}/player_api.php?username=demo&password=demo").build()).execute()
        assertTrue(r.body!!.string().contains("\"auth\":1"))
        assertEquals(404, Http.shared.newCall(okhttp3.Request.Builder().url("http://${Demo.HOST}/autre").build()).execute().code)
    }
    @Test fun enregistrement() {
        val d = dir(); var t = 1_000_000L; var libre = 50L shl 30; val r = Recordings(d, { t }, { libre }); val b = ByteArray(188 * 200) { 0x47 }
        r.write(b, b.size); assertTrue(r.list.value.isEmpty())
        assertNull(r.start("Le journal", "Aurore 1", null, "aurore1", 0)); r.write(b, b.size); t += 60_000; r.write(b, 188)
        assertNotNull(r.live.value); r.refresh(); assertTrue("en cours : pas encore dans la liste", r.list.value.isEmpty())
        assertTrue(r.finish()); assertFalse(r.finish())
        val x = r.list.value.single(); assertEquals("Le journal", x.title); assertEquals(60_000L, x.durationMs); assertEquals(b.size + 188L, r.file(x.id).length())
        r.savePosition(x.id, 30_000); assertEquals(30_000L, r.list.value.single().position)
        // heure d'arrêt atteinte, puis appareil presque plein
        t += 1000; r.start("Film", "Ciné", null, "cine", t + 5_000); r.write(b, b.size); t += 6_000; r.write(b, b.size); assertNull(r.live.value); assertTrue(r.note!!.contains("Film")); assertEquals(2, r.list.value.size)
        libre = 1L shl 29; assertNotNull(r.start("Non", "x", null, "x", 0)); assertNull(r.live.value)
        // appli fermée d'un coup : gardé, avec la durée connue ; un fichier vide est effacé
        libre = 50L shl 30; t += 1000; r.start("Coupé", "Aurore 1", null, "a", 0); r.write(b, b.size)
        val r2 = Recordings(d, { t }, { libre }); r2.refresh(); assertTrue(r2.list.value.any { it.title == "Coupé" && it.durationMs > 0 })
        r2.list.value.forEach { r2.delete(it.id) }; assertTrue(d.listFiles()!!.isEmpty()); d.deleteRecursively()
    }
    @Test fun sousTitres() {
        assertEquals("https://api.opensubtitles.com/api/v1/subtitles?episode_number=3&languages=fr&order_by=download_count&parent_tmdb_id=42&season_number=2", OpenSubs.url("X", null, 42, 2 to 3, "fr"))
        assertEquals("https://api.opensubtitles.com/api/v1/subtitles?languages=fr&order_by=download_count&query=le+signal&year=2024", OpenSubs.url("Le Signal", 2024, 0, null, "fr"))
        val l = OpenSubs.parse("""{"data":[{"attributes":{"release":"auto","ai_translated":true,"files":[{"file_id":1}]}},{"attributes":{"release":"","download_count":12,"hearing_impaired":true,"files":[{"file_id":2,"file_name":"b.srt"}]}},{"attributes":{"files":[]}}]}""")
        assertEquals(listOf(2, 1), l.map { it.id }); assertEquals("b.srt", l[0].name); assertTrue(OpenSubs.parse("<html>").isEmpty())
        assertEquals("déjà vu", OpenSubs.text("déjà vu".toByteArray(charset("windows-1252")))); assertEquals("déjà vu", OpenSubs.text("\uFEFFdéjà vu".toByteArray()))
    }
    @Test fun miseAJour() {
        assertEquals(3, Updates.parse("""{"code":3,"nom":"2.2","notes":"","sha256":"${"a".repeat(64)}"}""")!!.code)
        assertNull(Updates.parse("""{"code":3,"nom":"2.2","sha256":"court"}""")); assertNull(Updates.parse("Not Found"))
    }
}
