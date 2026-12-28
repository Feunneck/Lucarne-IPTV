package io.lucarne.tv.data

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONArray
import org.json.JSONObject

/**
 * Mode démo : un faux serveur Xtream dans l'appli, avec des titres et des chaînes inventés. Rien ne sort de l'appareil, sauf
 * la vidéo d'essai publique d'Apple. Tout le reste de l'appli ignore qu'il s'agit d'une démo.
 */
object Demo : Interceptor {
    const val HOST = "demo.invalid"   // domaine réservé : n'existera jamais
    val account = Account("http://$HOST", "demo", "demo", "Démo")
    fun isDemo(a: Account?) = a?.host == account.host

    private const val APPLE = "https://devstreaming-cdn.apple.com/videos/streaming/examples"
    val LIVE = listOf("$APPLE/bipbop_4x3/bipbop_4x3_variant.m3u8", "$APPLE/bipbop_16x9/bipbop_16x9_variant.m3u8")
    const val VOD = "$APPLE/img_bipbop_adv_example_ts/master.m3u8"

    private val films = listOf("La Traversée du Nord", "Lune Froide", "Le Dernier Phare", "Sable et Silence", "Minuit à Lisbonne", "Orbite Neuf", "Les Voisins d'en Haut", "Trois Jours en Mai",
        "Le Signal", "Haute Mer", "Une Valise de Trop", "L'Atelier des Ombres", "Forêt Rouge", "Protocole Zéro", "Mariage en Kit", "Les Heures Claires")
    private val series = listOf("Brigade des Neiges", "Les Marées", "Station Delta", "Rue des Lilas", "Le Dossier Vannier", "Terres Hautes", "Nébuleuse", "Colocs")
    private val chaines = listOf("Aurore 1", "Boréale", "Canal Lune", "Midi 7", "Vivre TV", "Stade Nova", "Vélodrome", "Ciné Comète", "Pellicule", "Planète Bleue", "Archives", "Petit Renard", "Info Continu")
    private val emissions = listOf("Le grand direct", "Horizons lointains", "La dernière étape", "Nuit polaire", "Au fil de l'eau", "Le journal", "Les bâtisseurs", "Plein sud")
    private val episodes = listOf("Contre-jour", "La ligne", "Retour", "Sans témoin", "Le départ", "Sous la glace")
    private const val RESUME = "Un retour au pays, une promesse oubliée et une nuit qui change tout."

    override fun intercept(chain: Interceptor.Chain): Response {
        val req = chain.request()
        if (req.url.host != HOST) return chain.proceed(req)
        val path = req.url.encodedPath
        val (type, body) = when {
            path == "/player_api.php" -> "application/json" to answer(req.url.queryParameter("action").orEmpty()) { req.url.queryParameter(it)?.toIntOrNull() ?: 0 }.toByteArray()
            path.startsWith("/affiche/") || path.startsWith("/fond/") -> "image/png" to picture(path)
            else -> null to null
        }
        return Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(if (body == null) 404 else 200).message(if (body == null) "Not Found" else "OK")
            .body((body ?: ByteArray(0)).toResponseBody(type?.toMediaType())).build()
    }

    private fun obj(vararg p: Pair<String, Any?>) = JSONObject().apply { p.forEach { put(it.first, it.second) } }
    private fun arr(l: List<Any>) = JSONArray(l)
    private fun cats(vararg p: Pair<String, String>) = arr(p.map { obj("category_id" to it.first, "category_name" to it.second, "parent_id" to 0) }).toString()
    private fun b64(s: String) = java.util.Base64.getEncoder().encodeToString(s.toByteArray())

    /** Partie pure : la réponse d'un serveur Xtream à [action]. Testée. */
    fun answer(action: String, now: Long = System.currentTimeMillis() / 1000, arg: (String) -> Int): String = when (action) {
        "" -> obj("user_info" to obj("auth" to 1, "status" to "Active", "exp_date" to "${now + 200 * 86400}", "max_connections" to "1", "active_cons" to "0"), "server_info" to obj("timezone" to "Europe/Paris")).toString()
        "get_live_categories" -> cats("1" to "|FR| GENERALISTES", "2" to "|FR| SPORT", "3" to "|FR| CINEMA", "4" to "|FR| DECOUVERTE")
        "get_vod_categories" -> cats("10" to "FILMS RECEMMENT AJOUTES", "11" to "AVENTURE", "12" to "SCIENCE-FICTION", "13" to "COMEDIE")
        "get_series_categories" -> cats("20" to "SERIES RECEMMENT AJOUTEES")
        "get_live_streams" -> arr(chaines.flatMapIndexed { i, n -> listOf("FHD", "HD").mapIndexed { q, x ->
            obj("num" to i + 1, "name" to "|FR| $n $x", "stream_type" to "live", "stream_id" to 9000 + i * 10 + q, "stream_icon" to "", "epg_channel_id" to "c$i",
                "category_id" to (if (i in 5..6) "2" else if (i in 7..8) "3" else if (i in 9..10) "4" else "1"), "tv_archive" to 0) } }).toString()
        "get_vod_streams" -> arr(films.mapIndexed { i, n ->
            obj("num" to i + 1, "name" to "$n (${2023 + i % 4})", "stream_type" to "movie", "stream_id" to 100 + i, "stream_icon" to "http://$HOST/affiche/$i", "rating" to "${6.4 + i % 5 * 0.5}",
                "added" to "${now - i * 86400}", "category_id" to (if (i < 8) "10" else "${11 + i % 3}"), "container_extension" to "m3u8") }).toString()
        "get_series" -> arr(series.mapIndexed { i, n ->
            obj("num" to i + 1, "name" to n, "series_id" to 500 + i, "cover" to "http://$HOST/affiche/${films.size + i}", "plot" to RESUME, "genre" to "Drame", "releaseDate" to "202${3 + i % 4}-03-01",
                "last_modified" to "${now - i * 86400}", "rating" to "${7 + i % 3 * 0.6}", "backdrop_path" to arr(listOf("http://$HOST/fond/${films.size + i}")), "category_id" to "20") }).toString()
        "get_vod_info" -> (arg("vod_id") - 100).let { i -> obj("info" to obj("plot" to RESUME, "genre" to "Aventure", "cast" to "Camille Roux, Idris Lenoir, Anna Valcourt", "director" to "Jeanne Astier",
            "releasedate" to "${2023 + i.coerceAtLeast(0) % 4}-05-12", "duration" to "01:53:00", "backdrop_path" to arr(listOf("http://$HOST/fond/$i"))), "movie_data" to obj("stream_id" to 100 + i)).toString() }
        "get_series_info" -> (arg("series_id") - 500).let { i ->
            fun season(s: Int) = arr(episodes.mapIndexed { k, t -> obj("id" to "${50_000 + i * 100 + s * 10 + k}", "episode_num" to k + 1, "title" to t, "season" to s, "container_extension" to "m3u8",
                "info" to obj("plot" to RESUME, "duration" to "00:${48 + k}:00", "movie_image" to "http://$HOST/fond/${i * 7 + s * 3 + k}")) })
            obj("info" to obj("name" to series.getOrElse(i) { "" }, "plot" to RESUME, "genre" to "Drame", "cast" to "Camille Roux, Idris Lenoir", "backdrop_path" to arr(listOf("http://$HOST/fond/${films.size + i}"))),
                "episodes" to obj("1" to season(1), "2" to season(2))).toString() }
        "get_short_epg", "get_simple_data_table" -> ((arg("stream_id") - 9000) / 10).let { i ->
            // Une grille stable : la même émission à la même heure, quel que soit le moment où on la demande.
            val lens = listOf(2700L, 5400L, 3600L); val day = now - now % 86400 - i % 3 * 900
            val out = ArrayList<JSONObject>(); var s = day; var k = 0
            while (s < now + 86400) {
                val e = s + lens[(i + k) % 3].let { if (i < 0) 3600L else it }
                if (e > now - 3 * 3600) out += obj("id" to "$s", "title" to b64(emissions[Math.floorMod(i * 3 + k, emissions.size)]), "description" to b64("Un voyage au plus près de ceux qui y vivent."),
                    "start_timestamp" to "$s", "stop_timestamp" to "$e", "has_archive" to 0)
                s = e; k++
            }
            obj("epg_listings" to arr(if (action == "get_short_epg") out.filter { it.getString("stop_timestamp").toLong() > now }.take(maxOf(1, arg("limit"))) else out)).toString() }
        else -> "[]"
    }

    private val tons = listOf(0xFF1E3A5F to 0xFF7FA6C9, 0xFF4A2C2A to 0xFFD08C60, 0xFF22403A to 0xFF8FC2AB, 0xFF3B2F52 to 0xFFB79CD6, 0xFF5A3A1A to 0xFFE8B861, 0xFF1F3B4D to 0xFF74B3B0, 0xFF532B3A to 0xFFD98B9C)
    /** Affiche inventée : un dégradé, une lune, des montagnes et le titre. */
    fun draw(n: Int, wide: Boolean): Bitmap {
        val w = if (wide) 960 else 342; val h = if (wide) 540 else 513
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val c = Canvas(b); val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val (d, l) = tons[Math.floorMod(n, tons.size)]
        p.shader = LinearGradient(0f, 0f, w * 0.3f, h.toFloat(), l.toInt(), d.toInt(), Shader.TileMode.CLAMP); c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p); p.shader = null
        p.color = 0x33FFFFFF; c.drawCircle(w * (0.3f + Math.floorMod(n, 4) * 0.15f), h * 0.32f, w * 0.2f, p)
        p.color = 0x55000000
        c.drawPath(Path().apply { moveTo(0f, h * 0.72f); lineTo(w * 0.3f, h * 0.5f); lineTo(w * 0.55f, h * 0.68f); lineTo(w * 0.8f, h * 0.45f); lineTo(w.toFloat(), h * 0.62f); lineTo(w.toFloat(), h.toFloat()); lineTo(0f, h.toFloat()); close() }, p)
        if (!wide) {
            p.color = 0xFFF3EFE6.toInt(); p.textSize = 34f; p.isFakeBoldText = true
            val words = (films + series)[Math.floorMod(n, films.size + series.size)].split(" ").take(4); var y = h - 24f - (words.size - 1) * 38f
            for (x in words) { c.drawText(x, 20f, y, p); y += 38f }
        }
        return b
    }
    private fun picture(path: String): ByteArray {
        val b = draw(path.substringAfterLast('/').toIntOrNull() ?: 0, path.startsWith("/fond/"))
        return java.io.ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.PNG, 100, it); b.recycle() }.toByteArray()
    }
}
