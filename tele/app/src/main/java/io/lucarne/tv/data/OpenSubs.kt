package io.lucarne.tv.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction

/** OpenSubtitles, avec la clé personnelle saisie dans les réglages. La clé n'est jamais écrite dans un journal ni sauvegardée. */
class OpenSubs(private val key: String) {
    class Choice(val id: Int, val name: String, val downloads: Int, val hearing: Boolean, val machine: Boolean)
    class Failure(message: String) : Exception(message)

    private val http = Http.shared.newBuilder().callTimeout(15, java.util.concurrent.TimeUnit.SECONDS).build()

    suspend fun search(title: String, year: Int?, tmdb: Int, episode: Pair<Int, Int>?, lang: String): List<Choice> = parse(ask(Request.Builder().url(url(title, year, tmdb, episode, lang))))
    /** Le fichier SRT, toujours rendu en UTF-8. */
    suspend fun download(c: Choice): String {
        val link = runCatching { JSONObject(ask(Request.Builder().url(BASE + "download").post(JSONObject().put("file_id", c.id).put("sub_format", "srt").toString().toRequestBody("application/json".toMediaType())))).getString("link") }
            .getOrElse { if (it is Failure) throw it else throw Failure("OpenSubtitles n'a pas donné ce fichier.") }
        return withContext(Dispatchers.IO) { try { http.newCall(Request.Builder().url(link).build()).execute().use { r -> if (!r.isSuccessful) throw Failure("OpenSubtitles répond ${r.code}."); text(r.body!!.bytes()) } } catch (e: java.io.IOException) { throw Failure("OpenSubtitles est injoignable.") } }
    }
    private suspend fun ask(b: Request.Builder): String = withContext(Dispatchers.IO) {
        try {
            http.newCall(b.header("Api-Key", key).header("User-Agent", "Lucarne v2").header("Accept", "application/json").build()).execute().use { r ->
                val t = r.body?.string().orEmpty()
                when (r.code) {
                    in 200..299 -> t
                    401, 403 -> throw Failure("OpenSubtitles refuse cette clé.")
                    406, 429 -> throw Failure("Nombre de téléchargements du jour atteint." + (runCatching { JSONObject(t).optString("reset_time") }.getOrNull()?.takeIf { it.isNotBlank() }?.let { " Retour dans $it." } ?: ""))
                    else -> throw Failure("OpenSubtitles répond ${r.code}.")
                }
            }
        } catch (e: java.io.IOException) { throw Failure("OpenSubtitles est injoignable.") }
    }

    companion object {
        private const val BASE = "https://api.opensubtitles.com/api/v1/"
        /** Le service redirige les demandes dont les paramètres ne sont pas triés et en minuscules. */
        fun url(title: String, year: Int?, tmdb: Int, episode: Pair<Int, Int>?, lang: String): String {
            val q = java.util.TreeMap<String, String>(mapOf("languages" to lang, "order_by" to "download_count"))
            if (tmdb > 0) q[if (episode == null) "tmdb_id" else "parent_tmdb_id"] = "$tmdb"
            else { q["query"] = title.lowercase(); if (episode == null && year != null) q["year"] = "$year" }
            episode?.let { q["season_number"] = "${it.first}"; q["episode_number"] = "${it.second}" }
            return BASE + "subtitles?" + q.entries.joinToString("&") { it.key + "=" + java.net.URLEncoder.encode(it.value, "UTF-8") }
        }
        fun parse(json: String): List<Choice> {
            val d = runCatching { JSONObject(json).optJSONArray("data") }.getOrNull() ?: return emptyList()
            return (0 until d.length()).mapNotNull { i ->
                val a = d.optJSONObject(i)?.optJSONObject("attributes") ?: return@mapNotNull null
                val f = a.optJSONArray("files")?.optJSONObject(0) ?: return@mapNotNull null
                val id = f.optInt("file_id"); if (id <= 0) return@mapNotNull null
                Choice(id, listOf(a.optString("release"), f.optString("file_name")).firstOrNull { it.isNotBlank() && it != "null" } ?: "Sous-titres", a.optInt("download_count"),
                    a.optBoolean("hearing_impaired"), a.optBoolean("ai_translated") || a.optBoolean("machine_translated"))
            }.sortedBy { it.machine }
        }
        /** Beaucoup de vieux fichiers français sont en Windows-1252. */
        fun text(b: ByteArray): String = runCatching { Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(b)).toString() }
            .getOrElse { String(b, charset("windows-1252")) }.removePrefix("\uFEFF")
    }
}

/** Clé OpenSubtitles : saisie sur cet appareil, hors des sauvegardes et des transferts. */
object SubsKey {
    private fun sp(ctx: android.content.Context) = ctx.applicationContext.getSharedPreferences("opensubtitles", android.content.Context.MODE_PRIVATE)
    fun get(ctx: android.content.Context): String? = sp(ctx).getString("cle", null)?.takeIf { it.isNotBlank() }
    fun set(ctx: android.content.Context, v: String?) { sp(ctx).edit().apply { if (v.isNullOrBlank()) remove("cle") else putString("cle", v.trim()) }.apply() }
}
