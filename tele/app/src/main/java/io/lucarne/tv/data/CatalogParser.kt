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
                    while (r.hasNext()) { if (r.nextName() == "user_info") refused(r); if (r.peek() == JsonToken.BEGIN_OBJECT) readObject() else r.skipValue() }
                    r.endObject()
                }
                else -> throw XtreamException("Réponse inattendue du serveur")
            }
        }
        out.trimToSize()
        return out
    }

    /** Un compte refusé ou terminé répond par sa fiche au lieu de la liste : on dit laquelle des deux. */
    private fun refused(r: JsonReader): Nothing {
        var auth: String? = null; var status: String? = null
        if (r.peek() == JsonToken.BEGIN_OBJECT) {
            r.beginObject()
            while (r.hasNext()) { val k = r.nextName(); val v = if (r.peek() == JsonToken.STRING || r.peek() == JsonToken.NUMBER) r.nextString() else { r.skipValue(); null }
                if (k == "auth") auth = v else if (k == "status") status = v }
        }
        throw XtreamException(XtreamClient.refusal(auth?.toDoubleOrNull()?.toInt(), status) ?: "Réponse inattendue du serveur")
    }

    private fun Map<String, String?>.image(k: String) = s(k)?.takeIf { it.startsWith("http", true) || it.startsWith("demo:") }
    /** Une note est un nombre au-dessus de zéro ; « 7,5 » est accepté. */
    private fun Map<String, String?>.note() = s("rating")?.replace(',', '.')?.takeIf { (it.toDoubleOrNull() ?: 0.0) > 0 }
    private fun Map<String, String?>.year(vararg k: String) = k.firstNotNullOfOrNull { s(it)?.take(4)?.toIntOrNull()?.takeIf { y -> y in 1900..2100 } }
    private fun <T> List<T>.unique(id: (T) -> Int): List<T> { val seen = HashSet<Int>(size * 2); return filter { seen.add(id(it)) } }

    private fun Map<String, String?>.s(k: String) = this[k]?.trim()?.takeIf { it.isNotEmpty() }
    private fun Map<String, String?>.i(k: String) = this[k]?.trim()?.toDoubleOrNull()?.toInt()
    private fun Map<String, String?>.l(k: String) = this[k]?.trim()?.toDoubleOrNull()?.toLong()
    /** Identifiants de catégorie, extensions… répétés des milliers de fois : une seule copie en mémoire. */
    private fun Map<String, String?>.shared(k: String) = (this[k]?.trim() ?: "").intern()

    fun categories(input: InputStream): List<Category> = each(input) { m ->
        Category(m.s("category_id")?.intern() ?: return@each null, m.s("category_name") ?: "Sans nom")
    }

    fun live(input: InputStream): List<LiveChannel> = each(input) { m ->
        if (m.s("stream_type")?.contains("radio") == true) return@each null
        LiveChannel(
            id = m.i("stream_id") ?: return@each null,
            num = m.i("num") ?: 0,
            name = m.s("name") ?: return@each null,
            icon = m.image("stream_icon"),
            epgId = m.s("epg_channel_id"),
            categoryId = m.shared("category_id"),
            hasArchive = m.i("tv_archive") == 1,
            added = m.l("added") ?: 0L,
        )
    }.unique { it.id }

    fun vod(input: InputStream): List<VodItem> = each(input) { m ->
        VodItem(
            id = m.i("stream_id") ?: return@each null,
            name = m.s("name") ?: return@each null,
            icon = m.image("stream_icon"),
            ext = m.s("container_extension")?.intern() ?: "mp4",
            rating = m.note(),
            categoryId = m.shared("category_id"),
            added = m.l("added") ?: 0L,
            trailer = m.s("trailer") ?: m.s("youtube_trailer"),
            tmdb = m.i("tmdb") ?: m.i("tmdb_id") ?: 0,
            year = m.year("year", "releaseDate", "release_date"),
        )
    }.unique { it.id }

    fun series(input: InputStream): List<SeriesItem> = each(input) { m ->
        SeriesItem(
            id = m.i("series_id") ?: return@each null,
            name = m.s("name") ?: return@each null,
            cover = m.image("cover"),
            plot = m.s("plot"),
            rating = m.note(),
            categoryId = m.shared("category_id"),
            releaseDate = m.year("year", "releaseDate", "release_date")?.toString(),
            lastModified = m.l("last_modified") ?: 0L,
            tmdb = m.i("tmdb") ?: m.i("tmdb_id") ?: 0,
        )
    }.unique { it.id }
}
