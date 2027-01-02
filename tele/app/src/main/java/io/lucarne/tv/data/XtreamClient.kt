package io.lucarne.tv.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Client Xtream Codes (player_api.php).
 * Le JSON des panels Xtream est très hétérogène (nombres en string, champs absents,
 * objets à la place de tableaux…) : on parse en JsonElement et on lit chaque champ
 * de façon tolérante plutôt que de se reposer sur des data classes strictes.
 */
class XtreamClient(internal val account: Account) {

    private val http = Http.shared.newBuilder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    /** Compte sans serveur Xtream : une liste M3U traduite sur l'appareil. */
    private val m3u = if (M3u.est(account)) M3u.Rangee(account) else null
    val parListe get() = m3u != null

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private val apiBase = "${account.base}/player_api.php?username=${enc(account.user)}&password=${enc(account.pass)}"

    // ---------- URLs de lecture ----------

    val demo = Demo.isDemo(account)
    fun liveUrl(id: Int): String = if (m3u != null) m3u.adresse(id) else if (demo) Demo.LIVE[id / 10 % 2] else "${account.base}/live/${account.user}/${account.pass}/$id.m3u8"
    fun liveUrlTs(id: Int): String = if (m3u != null) m3u.adresse(id) else if (demo) liveUrl(id) else "${account.base}/live/${account.user}/${account.pass}/$id.ts"
    /** Le direct arrive-t-il d'un seul tenant (TS) ? Une liste HLS ne se garde pas pour la pause ni l'enregistrement. */
    fun tamponnable(id: Int) = m3u == null || m3u.adresse(id).let { u -> u !in M3u.hls && u.lowercase().let { ".m3u8" !in it && ".mpd" !in it && it.startsWith("http") } }
    /** Une adresse sans extension a échoué : était-ce une liste HLS ? On essaie l'autre lecture. */
    fun autreLecture(u: String) { if (m3u != null && M3u.sansExtension(u) && !M3u.hls.remove(u)) M3u.hls += u }
    fun vodUrl(id: Int, ext: String): String = if (m3u != null) m3u.adresse(id) else if (demo) Demo.VOD else "${account.base}/movie/${account.user}/${account.pass}/$id.${ext.ifBlank { "mp4" }}"
    fun seriesUrl(episodeId: Int, ext: String): String = if (m3u != null) m3u.adresse(episodeId) else if (demo) Demo.VOD else "${account.base}/series/${account.user}/${account.pass}/$episodeId.${ext.ifBlank { "mp4" }}"

    /** Heure du serveur : les adresses de rediffusion sont à la sienne, pas à celle de la télé. L'écart lu dans le guide passe avant le fuseau annoncé. */
    @Volatile private var zone: java.time.ZoneId? = null
    @Volatile private var shift: Long? = null
    internal fun serverStart(sec: Long): String {
        val off = shift?.let { java.time.ZoneOffset.ofTotalSeconds(it.toInt()) } ?: zone ?: java.time.ZoneId.systemDefault()
        return java.time.Instant.ofEpochSecond(sec).atZone(off).format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd:HH-mm", java.util.Locale.US))
    }
    /** « 2026-12-24 20:05:00 » comparé à l'instant réel : l'écart du serveur, au quart d'heure. */
    internal fun learnShift(start: String?, sec: Long) {
        val t = runCatching { java.time.LocalDateTime.parse(start!!.trim().take(19).replace(' ', 'T')).toEpochSecond(java.time.ZoneOffset.UTC) }.getOrNull() ?: return
        val d = t - sec; if (d % 900 == 0L && d in -14 * 3600L..14 * 3600L) shift = d
    }

    /** Replay (catch-up) : début au format yyyy-MM-dd:HH-mm, durée en minutes. */
    fun timeshiftUrl(streamId: Int, startEpochSec: Long, durationMin: Int, ext: String = "m3u8"): String {
        val start = serverStart(startEpochSec)
        return "${account.base}/timeshift/${account.user}/${account.pass}/$durationMin/$start/$streamId.$ext"
    }

    /** Même replay par l'autre point d'entrée des serveurs Xtream (flux TS direct). */
    fun timeshiftPhpUrl(streamId: Int, startEpochSec: Long, durationMin: Int): String {
        val start = serverStart(startEpochSec)
        return "${account.base}/streaming/timeshift.php?username=${enc(account.user)}&password=${enc(account.pass)}&stream=$streamId&start=$start&duration=$durationMin"
    }

    /**
     * Adresses à essayer dans l'ordre pour un replay : HLS, puis TS, puis timeshift.php, puis les mêmes pour les autres
     * qualités de la chaîne qui ont un replay (certains serveurs renvoient une liste HLS mal formée pour la 4K).
     */
    fun timeshiftCandidates(streamIds: List<Int>, startEpochSec: Long, durationMin: Int): List<String> = streamIds.flatMap { id ->
        if (m3u != null) timeshiftForm(0, id, startEpochSec, durationMin).let { listOf(it, it, it) } else listOf(timeshiftUrl(id, startEpochSec, durationMin), timeshiftUrl(id, startEpochSec, durationMin, "ts"), timeshiftPhpUrl(id, startEpochSec, durationMin))
    }

    /** Une forme d'adresse de replay précise : 0 = HLS, 1 = TS, 2 = timeshift.php (même ordre que [timeshiftCandidates]). */
    fun timeshiftForm(form: Int, streamId: Int, startEpochSec: Long, durationMin: Int): String = when {
        m3u != null -> m3u.chaine(streamId)?.let { M3u.rediffusion(it, startEpochSec, durationMin) } ?: m3u.adresse(streamId)
        else -> xtreamForm(form, streamId, startEpochSec, durationMin)
    }
    private fun xtreamForm(form: Int, streamId: Int, startEpochSec: Long, durationMin: Int): String = when (form) {
        0 -> timeshiftUrl(streamId, startEpochSec, durationMin)
        1 -> timeshiftUrl(streamId, startEpochSec, durationMin, "ts")
        else -> timeshiftPhpUrl(streamId, startEpochSec, durationMin)
    }

    /** Sonde courte d'une adresse de replay : répond-elle vite avec un début de flux plausible ? (voir [ReplayProbe]) */
    private val probeHttp by lazy {
        http.newBuilder().connectTimeout(3, TimeUnit.SECONDS).readTimeout(3, TimeUnit.SECONDS).callTimeout(4, TimeUnit.SECONDS).build()
    }
    suspend fun probe(url: String): Boolean = kotlinx.coroutines.suspendCancellableCoroutine { cont ->
        val call = probeHttp.newCall(Request.Builder().url(url).header("Range", "bytes=0-1023").build())
        val fid = StreamWatch.opened(null, StreamWatch.Kind.PROBE)
        val done = java.util.concurrent.atomic.AtomicBoolean(false)
        fun end() { if (done.compareAndSet(false, true)) StreamWatch.closed(fid) }
        cont.invokeOnCancellation { call.cancel(); end() }   // sonde devenue inutile : la connexion est fermée tout de suite
        call.enqueue(object : okhttp3.Callback {
            override fun onFailure(call: okhttp3.Call, e: java.io.IOException) { end(); if (cont.isActive) cont.resumeWith(Result.success(false)) }
            override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
                val ok = runCatching {
                    response.use { r ->
                        if (!r.isSuccessful) return@use false
                        val src = r.body?.source() ?: return@use false
                        src.request(256)
                        val head = src.buffer.snapshot().toByteArray()
                        if (url.contains(".m3u8")) String(head, Charsets.UTF_8).trimStart().startsWith("#EXTM3U")
                        else head.isNotEmpty() && (head[0] == 0x47.toByte() || head.size >= 64)   // TS : octet de synchro 0x47
                    }
                }.getOrDefault(false)
                end()
                if (cont.isActive) cont.resumeWith(Result.success(ok))
            }
        })
    }

    // ---------- Appels API ----------

    suspend fun authenticate(): UserInfo {
        if (m3u != null) { withContext(Dispatchers.IO) { m3u.verifier() }; return UserInfo("Active", null, null, null) }
        val root = get("")
        val ui = root.jsonObject["user_info"]?.jsonObject ?: throw XtreamException("Réponse invalide du serveur")
        refusal(ui.int("auth"), ui.str("status"))?.let { throw XtreamException(it) }
        (root.jsonObject["server_info"] as? JsonObject)?.str("timezone")?.let { z -> runCatching { java.time.ZoneId.of(z) }.getOrNull()?.let { zone = it } }
        return UserInfo(
            status = ui.str("status") ?: "?",
            expDate = ui.long("exp_date"),
            maxConnections = ui.str("max_connections"),
            activeConnections = ui.str("active_cons"),
        )
    }

    suspend fun liveCategories(): List<Category> = categories("get_live_categories")
    suspend fun vodCategories(): List<Category> = categories("get_vod_categories")
    suspend fun seriesCategories(): List<Category> = categories("get_series_categories")

    private suspend fun categories(action: String): List<Category> = parseCategories(raw("&action=$action"))

    fun parseCategories(text: String): List<Category> =
        parse(text).arr().mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            Category(o.str("category_id") ?: return@mapNotNull null, o.str("category_name") ?: "Sans nom")
        }

    suspend fun liveStreams(): List<LiveChannel> = parseLive(raw("&action=get_live_streams"))

    fun parseLive(text: String): List<LiveChannel> =
        parse(text).arr().mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            LiveChannel(
                id = o.int("stream_id") ?: return@mapNotNull null,
                num = o.int("num") ?: 0,
                name = o.str("name")?.trim() ?: "Sans nom",
                icon = o.str("stream_icon")?.takeIf { it.isNotBlank() },
                epgId = o.str("epg_channel_id")?.takeIf { it.isNotBlank() },
                categoryId = o.str("category_id") ?: "",
                hasArchive = (o.int("tv_archive") ?: 0) == 1,
            )
        }

    suspend fun vodStreams(categoryId: String? = null): List<VodItem> =
        parseVod(raw("&action=get_vod_streams" + (categoryId?.let { "&category_id=$it" } ?: "")))

    fun parseVod(text: String): List<VodItem> =
        parse(text).arr().mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            VodItem(
                id = o.int("stream_id") ?: return@mapNotNull null,
                name = o.str("name")?.trim() ?: "Sans nom",
                icon = o.str("stream_icon")?.takeIf { it.isNotBlank() },
                ext = o.str("container_extension") ?: "mp4",
                rating = o.str("rating")?.takeIf { it.isNotBlank() && it != "0" },
                categoryId = o.str("category_id") ?: "",
                added = o.long("added") ?: 0L,
                trailer = (o.str("trailer") ?: o.str("youtube_trailer"))?.takeIf { it.isNotBlank() },
                tmdb = (o.str("tmdb") ?: o.str("tmdb_id"))?.trim()?.toIntOrNull() ?: 0,
            )
        }

    suspend fun vodInfo(id: Int): VodInfo {
        val info = get("&action=get_vod_info&vod_id=$id").jsonObject["info"] as? JsonObject
        return VodInfo(
            plot = info?.str("plot"),
            cast = info?.str("cast") ?: info?.str("actors"),
            director = info?.str("director"),
            genre = info?.str("genre"),
            releaseDate = info?.str("releasedate") ?: info?.str("release_date"),
            duration = info?.str("duration"),
            backdrop = (info?.get("backdrop_path") as? JsonArray)?.firstOrNull()?.jsonPrimitive?.contentOrNull,
            trailer = info?.str("youtube_trailer")?.takeIf { it.isNotBlank() },
            poster = (info?.str("movie_image") ?: info?.str("cover_big"))?.takeIf { it.startsWith("http") },
        )
    }

    suspend fun series(): List<SeriesItem> = parseSeries(raw("&action=get_series"))

    fun parseSeries(text: String): List<SeriesItem> =
        parse(text).arr().mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            SeriesItem(
                id = o.int("series_id") ?: return@mapNotNull null,
                name = o.str("name")?.trim() ?: "Sans nom",
                cover = o.str("cover")?.takeIf { it.isNotBlank() },
                plot = o.str("plot"),
                rating = o.str("rating")?.takeIf { it.isNotBlank() && it != "0" },
                categoryId = o.str("category_id") ?: "",
                releaseDate = o.str("releaseDate") ?: o.str("release_date"),
                lastModified = o.long("last_modified") ?: 0L,
                tmdb = (o.str("tmdb") ?: o.str("tmdb_id"))?.trim()?.toIntOrNull() ?: 0,
            )
        }

    suspend fun seriesInfo(id: Int): SeriesInfo {
        val root = get("&action=get_series_info&series_id=$id").jsonObject
        val info = root["info"] as? JsonObject
        val episodesEl = root["episodes"]
        val seasons = sortedMapOf<Int, List<Episode>>(); val seen = HashSet<Int>()

        // "episodes" peut être un objet {"1":[...],"2":[...]} ou un tableau [[...],[...]]
        val seasonLists: List<Pair<Int?, JsonArray>> = when (episodesEl) {
            is JsonObject -> episodesEl.entries.map { (k, v) -> k.toIntOrNull() to (v as? JsonArray ?: JsonArray(emptyList())) }
            // une saison par tableau, ou tous les épisodes à plat
            is JsonArray -> if (episodesEl.all { it is JsonObject }) listOf(null to episodesEl) else episodesEl.mapIndexed { i, v -> (i + 1) to (v as? JsonArray ?: JsonArray(emptyList())) }
            else -> emptyList()
        }
        for ((seasonKey, arr) in seasonLists) {
            val eps = arr.withIndex().mapNotNull { (rank, e) ->
                val o = e as? JsonObject ?: return@mapNotNull null
                val epInfo = o["info"] as? JsonObject
                val season = o.int("season") ?: seasonKey ?: 1
                Episode(
                    id = o.int("id")?.takeIf(seen::add) ?: return@mapNotNull null,
                    title = o.str("title")?.trim() ?: "Épisode",
                    season = season,
                    number = o.int("episode_num") ?: (rank + 1),
                    ext = o.str("container_extension") ?: "mp4",
                    image = epInfo?.str("movie_image")?.takeIf { it.isNotBlank() },
                    plot = epInfo?.str("plot"),
                    duration = epInfo?.str("duration"),
                )
            }
            for ((s, list) in eps.groupBy { it.season }) {
                seasons[s] = (seasons[s] ?: emptyList()) + list.sortedBy { it.number }
            }
        }
        return SeriesInfo(
            plot = info?.str("plot"),
            cast = info?.str("cast"),
            genre = info?.str("genre"),
            backdrop = (info?.get("backdrop_path") as? JsonArray)?.firstOrNull()?.jsonPrimitive?.contentOrNull,
            trailer = info?.str("youtube_trailer")?.takeIf { it.isNotBlank() },
            seasons = seasons,
        )
    }

    suspend fun shortEpg(streamId: Int, limit: Int = 6): List<EpgEntry> = if (m3u != null) programme(streamId).let { l -> val t = System.currentTimeMillis() / 1000; l.filter { it.stop > t }.take(limit) } else
        epgOrNull { get("&action=get_short_epg&stream_id=$streamId&limit=$limit") }.let { withContext(Dispatchers.Default) { parseEpg(it) } }

    private suspend fun programme(id: Int): List<EpgEntry> = withContext(Dispatchers.IO) { runCatching { m3u!!.programme(id) }.getOrDefault(emptyList()) }

    /** EPG complet d'une chaîne (passé + futur), avec le drapeau replay par programme. */
    suspend fun fullEpg(streamId: Int): List<EpgEntry> = if (m3u != null) programme(streamId) else
        epgOrNull { get("&action=get_simple_data_table&stream_id=$streamId") }.let { withContext(Dispatchers.Default) { parseEpg(it) } }

    /** Erreur réseau → null ; mais une annulation (on a quitté la chaîne) remonte : sinon la liste vide était mise en
     *  cache comme une vraie réponse (le guide d'une chaîne survolée vite restait vide jusqu'à 30 min). */
    private suspend fun epgOrNull(block: suspend () -> JsonElement): JsonElement? =
        try { block() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }

    private fun parseEpg(root: JsonElement?): List<EpgEntry> {
        val list = (root as? JsonObject)?.get("epg_listings") as? JsonArray ?: return emptyList()
        return list.mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            o.long("start_timestamp")?.let { learnShift(o.str("start"), it) }
            EpgEntry(
                title = b64(o.str("title")),
                description = b64(o.str("description")),
                start = o.long("start_timestamp") ?: return@mapNotNull null,
                stop = o.long("stop_timestamp") ?: return@mapNotNull null,
                hasArchive = (o.int("has_archive") ?: 0) == 1,
                id = o.long("id") ?: 0,
            )
        }.sortedBy { it.start }.let(EpgClean::dedupe)
    }

    // ---------- Plomberie ----------

    // l'analyse du JSON (guide complet : des centaines d'entrées) se fait hors du fil de l'interface
    private suspend fun get(query: String): JsonElement { val text = raw(query); return withContext(Dispatchers.Default) { parse(text) } }

    private fun parse(text: String): JsonElement =
        runCatching { json.parseToJsonElement(text) }.getOrElse { throw XtreamException("Réponse non JSON (mauvaise URL ?)") }

    /**
     * Télécharge un appel API directement dans [out] (compressé), sans le garder en mémoire.
     * [onBytes] reçoit le nombre d'octets reçus (décompressés), pour la barre de progression. Renvoie ce total.
     */
    suspend fun downloadTo(query: String, out: java.io.File, onBytes: (Long) -> Unit): Long = withContext(Dispatchers.IO) {
        if (m3u != null) { m3u.preparer(true, onBytes); val f = m3u.partie(query.substringAfter("action=")); f.copyTo(out, true); return@withContext f.length().also(onBytes) }
        val req = Request.Builder().url(apiBase + query).header("User-Agent", USER_AGENT).build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw XtreamException(httpError(resp.code))
            val body = resp.body ?: throw XtreamException("Réponse vide")
            var total = 0L
            var last = 0L
            val buf = ByteArray(64 * 1024)
            java.util.zip.GZIPOutputStream(out.outputStream().buffered(64 * 1024), 64 * 1024).use { gz ->
                body.byteStream().use { input ->
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        gz.write(buf, 0, n)
                        total += n
                        if (total - last >= 128 * 1024) { onBytes(total); last = total }
                    }
                }
            }
            onBytes(total)
            total
        }
    }

    /**
     * Texte brut d'un appel API. [onBytes] reçoit le nombre d'octets déjà reçus (décompressés), pour la barre de
     * progression du chargement. OkHttp demande la compression gzip au serveur tout seul.
     */
    suspend fun raw(query: String, onBytes: ((Long) -> Unit)? = null): String = withContext(Dispatchers.IO) {
        if (m3u != null) { val a = query.substringAfter("action=", "").substringBefore('&')
            return@withContext when (a) { "get_series_info" -> m3u.serie(query.substringAfter("series_id=").toInt()); "get_vod_info", "" -> "{}"; else -> if ("category_id=" in query) "[]" else java.util.zip.GZIPInputStream(m3u.partie(a).inputStream()).bufferedReader().readText() } }
        val req = Request.Builder().url(apiBase + query)
            .header("User-Agent", USER_AGENT)
            .build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw XtreamException(httpError(resp.code))
            val body = resp.body ?: throw XtreamException("Réponse vide")
            if (onBytes == null) return@use body.string()
            val out = java.io.ByteArrayOutputStream(maxOf(64 * 1024, body.contentLength().toInt()))
            val buf = ByteArray(64 * 1024)
            var total = 0L
            var last = 0L
            body.byteStream().use { input ->
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    total += n
                    if (total - last >= 128 * 1024) { onBytes(total); last = total }
                }
            }
            onBytes(total)
            out.toString("UTF-8")
        }
    }

    private fun JsonElement.arr(): JsonArray = when (this) {
        is JsonArray -> this
        is JsonObject -> JsonArray(values.toList())   // certains panels renvoient un objet indexé
        else -> JsonArray(emptyList())
    }

    private fun b64(s: String?): String {
        if (s.isNullOrBlank()) return ""
        // normalement en base64, mais pas chez tous les fournisseurs : un titre en clair n'est pas décodé de travers
        if (s.length % 4 == 0 && s.none { it == ' ' }) runCatching { Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(java.util.Base64.getDecoder().decode(s))).toString().trim() }.getOrNull()?.let { return it }
        return s.trim()
    }

    private fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8")

    companion object {
        const val USER_AGENT = "Dalvik/2.1.0 (Linux; U; Android 7.1.2; AFTMM Build/NS6711)"
        /** Pourquoi le serveur refuse ce compte ; null s'il l'accepte. Un champ absent ne vaut pas un refus. */
        fun refusal(auth: Int?, status: String?): String? = when {
            auth == 0 -> "Identifiants refusés par le serveur"
            status.isNullOrBlank() || status.equals("active", true) || status == "?" -> null
            else -> "Ton abonnement n'est pas actif (${when (status.lowercase()) { "expired" -> "expiré"; "banned" -> "bloqué"; "disabled" -> "désactivé"; else -> status }})"
        }
        fun httpError(code: Int) = if (code == 401 || code == 403) "Ton fournisseur refuse la connexion (erreur $code). Si tu utilises un VPN, coupe-le. Sinon, vérifie ton nom d'utilisateur et ton mot de passe." else if (code >= 500) "Le serveur de ton fournisseur est en panne (erreur $code). Réessaie dans quelques minutes." else "Erreur serveur HTTP $code"
        fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
        fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.let { it.intOrNull ?: it.contentOrNull?.trim()?.nombre()?.toInt() }
        fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.let { it.longOrNull ?: it.contentOrNull?.trim()?.nombre()?.toLong() }
    }
}

class XtreamException(message: String) : Exception(message)
