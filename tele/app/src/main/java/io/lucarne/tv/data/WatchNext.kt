package io.lucarne.tv.data

import android.content.ContentValues
import android.content.Context
import android.media.tv.TvContract
import android.net.Uri
import android.os.Build
import android.util.Log

object WatchNext {
    private const val TAG = "Lucarne"
    // Colonnes TvContract.WatchNextPrograms (constantes en dur : certaines n'existent qu'à partir d'Android 8/9)
    private const val TYPE_MOVIE = 0
    private const val TYPE_TV_EPISODE = 4
    private const val WN_CONTINUE = 0
    private const val WN_NEXT = 1
    private const val ASPECT_MOVIE_POSTER = 5   // 2:3

    fun sync(ctx: Context, entries: List<ContinueEntry>) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        try {
            val uri = TvContract.WatchNextPrograms.CONTENT_URI
            val cr = ctx.contentResolver
            // nos lignes existantes : internal_provider_id = clé Lucarne (vod:ID, ep:SID:EID)
            val existing = HashMap<String, Long>()
            cr.query(uri, arrayOf("_id", "internal_provider_id"), null, null, null)?.use { c ->
                while (c.moveToNext()) c.getString(1)?.let { existing[it] = c.getLong(0) }
            }
            val wanted = entries.filter { it.title.isNotBlank() }.take(15)
            for (e in wanted) {
                val v = values(e)
                val id = existing.remove(e.key)
                if (id != null) cr.update(TvContract.buildWatchNextProgramUri(id), v, null, null)
                else cr.insert(uri, v)
            }
            for (id in existing.values) cr.delete(TvContract.buildWatchNextProgramUri(id), null, null)   // terminés ou retirés
        } catch (t: Throwable) {
            Log.w(TAG, "watch next: $t")
        }
    }

    private fun values(e: ContinueEntry) = ContentValues().apply {
        val parts = e.key.split(":")
        val isEp = parts[0] == "ep"
        put("type", if (isEp) TYPE_TV_EPISODE else TYPE_MOVIE)
        put("watch_next_type", if (e.next) WN_NEXT else WN_CONTINUE)
        put("title", e.title)
        if (isEp) {
            // « S2 E5 · Titre » → saison / épisode / titre de l'épisode
            Regex("""S(\d+)\s*E(\d+)""").find(e.subtitle)?.let {
                put("season_display_number", it.groupValues[1]); put("episode_display_number", it.groupValues[2])
            }
            e.subtitle.substringAfter(" · ", "").takeIf { it.isNotBlank() }?.let { put("episode_title", it) }
        }
        e.image?.let { put("poster_art_uri", it); put("poster_art_aspect_ratio", ASPECT_MOVIE_POSTER) }
        if (!e.next && e.durationMs > 0) {
            put("last_playback_position_millis", e.positionMs.toInt())
            put("duration_millis", e.durationMs.toInt())
        }
        put("last_engagement_time_utc_millis", e.updated)
        put("internal_provider_id", e.key)
        put("intent_uri", Uri.parse(if (isEp) "lucarne://play/ep/${parts[1]}/${parts[2]}" else "lucarne://play/vod/${parts[1]}").toString())
    }
}
