package io.lucarne.tv.data

import android.util.JsonReader
import android.util.JsonToken
import java.io.InputStream
import java.io.InputStreamReader

/**
 * Lecture en flux des listes Xtream (chaînes, films, séries, catégories), objet par objet, directement depuis le
 * fichier compressé : ni texte complet de 5 Mo en mémoire, ni arbre JSON de dizaines de milliers de nœuds.
 * C'était la cause des plantages par manque de mémoire au chargement du catalogue.
 */
object CatalogParser {

    /** Chaque objet du tableau (ou de l'objet indexé, selon le panel) en petite table champ → texte ; les sous-objets sont sautés. */
    private fun <T> each(input: InputStream, map: (Map<String, String?>) -> T?): List<T> {
        val out = ArrayList<T>()
        JsonReader(InputStreamReader(input, Charsets.UTF_8)).use { r ->
            r.isLenient = true
            fun readObject() {
                val m = HashMap<String, String?>(24)
                r.beginObject()
                while (r.hasNext()) {
                    val k = r.nextName()
                    when (r.peek()) {
                        JsonToken.STRING, JsonToken.NUMBER -> m[k] = r.nextString()
                        JsonToken.BOOLEAN -> m[k] = r.nextBoolean().toString()
                        JsonToken.NULL -> { r.nextNull(); m[k] = null }
                        else -> r.skipValue()
                    }
                }
                r.endObject()
                map(m)?.let { out.add(it) }
            }
            when (r.peek()) {
                JsonToken.BEGIN_ARRAY -> {
                    r.beginArray()
                    while (r.hasNext()) if (r.peek() == JsonToken.BEGIN_OBJECT) readObject() else r.skipValue()
                    r.endArray()
                }
                JsonToken.BEGIN_OBJECT -> { // {"0":{…},"1":{…}}
                    r.beginObject()
                    while (r.hasNext()) { r.nextName(); if (r.peek() == JsonToken.BEGIN_OBJECT) readObject() else r.skipValue() }
                    r.endObject()
                }
                else -> throw XtreamException("Réponse inattendue du serveur")
            }
        }
        out.trimToSize()
        return out
    }

    private fun Map<String, String?>.s(k: String) = this[k]?.trim()?.takeIf { it.isNotEmpty() }
    private fun Map<String, String?>.i(k: String) = this[k]?.trim()?.toDoubleOrNull()?.toInt()
    private fun Map<String, String?>.l(k: String) = this[k]?.trim()?.toDoubleOrNull()?.toLong()
    /** Identifiants de catégorie, extensions… répétés des milliers de fois : une seule copie en mémoire. */
    private fun Map<String, String?>.shared(k: String) = (this[k]?.trim() ?: "").intern()

    fun categories(input: InputStream): List<Category> = each(input) { m ->
        Category(m.s("category_id")?.intern() ?: return@each null, m.s("category_name") ?: "Sans nom")
    }

    fun live(input: InputStream): List<LiveChannel> = each(input) { m ->
        LiveChannel(
            id = m.i("stream_id") ?: return@each null,
            num = m.i("num") ?: 0,
            name = m.s("name") ?: "Sans nom",
            icon = m.s("stream_icon"),
            epgId = m.s("epg_channel_id"),
            categoryId = m.shared("category_id"),
            hasArchive = m.i("tv_archive") == 1,
            added = m.l("added") ?: 0L,
        )
    }

    fun vod(input: InputStream): List<VodItem> = each(input) { m ->
        VodItem(
            id = m.i("stream_id") ?: return@each null,
            name = m.s("name") ?: "Sans nom",
            icon = m.s("stream_icon"),
            ext = m.s("container_extension")?.intern() ?: "mp4",
            rating = m.s("rating")?.takeIf { it != "0" },
            categoryId = m.shared("category_id"),
            added = m.l("added") ?: 0L,
            trailer = m.s("trailer") ?: m.s("youtube_trailer"),
            tmdb = m.i("tmdb") ?: m.i("tmdb_id") ?: 0,
        )
    }

    fun series(input: InputStream): List<SeriesItem> = each(input) { m ->
        SeriesItem(
            id = m.i("series_id") ?: return@each null,
            name = m.s("name") ?: "Sans nom",
            cover = m.s("cover"),
            plot = m.s("plot"),
            rating = m.s("rating")?.takeIf { it != "0" },
            categoryId = m.shared("category_id"),
            releaseDate = m.s("releaseDate") ?: m.s("release_date"),
            lastModified = m.l("last_modified") ?: 0L,
            tmdb = m.i("tmdb") ?: m.i("tmdb_id") ?: 0,
        )
    }
}
