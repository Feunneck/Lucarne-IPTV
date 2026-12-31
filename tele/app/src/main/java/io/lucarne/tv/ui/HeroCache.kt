package io.lucarne.tv.ui

import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import coil.imageLoader
import coil.request.CachePolicy
import coil.request.ImageRequest
import io.lucarne.tv.data.Repository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

object HeroCache {
    class Data(val plot: String?, val meta: List<String>, val backdrop: String?, val logo: String?, val poster: String?)

    private const val MAX = 600
    private val data = LinkedHashMap<String, Data>(64, 0.75f, true)
    private val looks = LinkedHashMap<String, BackLook>(64, 0.75f, true)
    private var file: File? = null
    @Volatile private var dirty = false

    /** Lecture du fichier au lancement (quelques dizaines de Ko). */
    fun init(ctx: Context) {
        if (file != null) return
        val f = File(ctx.filesDir, "vedette-cache.json"); file = f
        runCatching {
            if (!f.exists()) return
            val o = JSONObject(f.readText())
            synchronized(data) { o.optJSONObject("d")?.let { d -> d.keys().forEach { k -> val e = d.getJSONObject(k)
                data[k] = Data(e.optStr("p"), e.optJSONArray("m")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList(),
                    e.optStr("b"), e.optStr("l")?.let(::logoW500), e.optStr("a")) } } }
            synchronized(looks) { o.optJSONObject("v")?.let { v -> v.keys().forEach { k -> val e = v.getJSONArray(k)
                looks[k] = BackLook(e.getDouble(0).toFloat(), Color(e.getInt(1)), e.getBoolean(2)) } } }
        }
    }

    private fun JSONObject.optStr(k: String): String? = if (isNull(k) || !has(k)) null else getString(k)

    fun key(kind: String, id: Int) = "$kind:$id"
    fun get(kind: String, id: Int): Data? = if (UiMode.preview) null else synchronized(data) { data[key(kind, id)] }
    fun look(url: String?): BackLook? = url?.let { synchronized(looks) { looks[it] } }

    fun putLook(url: String, l: BackLook) { synchronized(looks) { looks[url] = l; trim(looks) }; dirty = true }

    private fun <V> trim(m: LinkedHashMap<String, V>) { while (m.size > MAX) m.remove(m.keys.first()) }

    /** Fiche du fournisseur + TMDB, comme le bandeau l'affichait ; mise en cache. */
    suspend fun load(repo: Repository, catalog: Repository.Catalog, kind: String, id: Int): Data? {
        get(kind, id)?.let { return it }
        var plot: String? = null; var meta: List<String> = emptyList(); var backdrop: String? = null; var logo: String? = null; var poster: String? = null
        val tmdbId = if (kind == "vod") catalog.vodById[id]?.tmdb ?: 0 else catalog.seriesById[id]?.tmdb ?: 0
        var answered = false
        // TMDB en parallèle de la fiche du fournisseur (avant : l'une puis l'autre = deux allers-retours de suite à chaque première visite)
        return kotlinx.coroutines.coroutineScope {
        val tmdbDef = if (tmdbId > 0) async { repo.tmdb?.details(if (kind == "vod") "movie" else "tv", tmdbId) } else null
        if (kind == "vod") repo.vodInfo(id)?.let { i ->
            answered = true
            plot = i.plot; backdrop = i.backdrop?.takeIf { it.startsWith("http") }; poster = i.poster
            meta = listOfNotNull(i.releaseDate?.take(4)?.takeIf { it.length == 4 }, catalog.vodGroupById[id]?.rating?.let(::usefulRating), prettyDuration(i.duration), mainGenre(i.genre))
        } else repo.seriesInfo(id)?.let { i ->
            answered = true
            plot = i.plot ?: catalog.seriesById[id]?.plot; backdrop = i.backdrop?.takeIf { it.startsWith("http") }
            meta = listOfNotNull(catalog.seriesById[id]?.releaseDate?.take(4)?.takeIf { it.length == 4 }, catalog.seriesGroupById[id]?.rating?.let(::usefulRating),
                "${i.seasons.size} saison" + if (i.seasons.size > 1) "s" else "", mainGenre(i.genre))
        }
        tmdbDef?.await()?.let { t ->
            answered = true
            logo = t.logo; t.backdrop?.let { backdrop = it }
            if (plot.isNullOrBlank()) plot = t.overview
            // fiche du fournisseur absente ou incomplète : les puces viennent de TMDB
            if (meta.size < 2) meta = listOfNotNull(t.year, (if (kind == "vod") catalog.vodGroupById[id]?.rating else catalog.seriesGroupById[id]?.rating)?.let(::usefulRating),
                if (kind == "vod") t.runtimeMin?.let { if (it >= 60) "${it / 60} h ${"%02d".format(it % 60)}" else "$it min" } else t.seasons?.let { "$it saison" + if (it > 1) "s" else "" },
                t.genres.firstOrNull())
        }
        val d = Data(plot, meta, backdrop, logo, poster)
        // réseau en panne : rien à retenir, on réessaiera
        if (answered && !UiMode.preview) { synchronized(data) { data[key(kind, id)] = d; trim(data) }; dirty = true }
        d
        }
    }

    suspend fun measure(ctx: Context, url: String): BackLook? {
        look(url)?.let { return it }
        val r = runCatching { ctx.imageLoader.execute(ImageRequest.Builder(ctx).data(url).size(192, 108).allowHardware(false).build()) }.getOrNull()
        val bmp = (r?.drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap ?: return null
        val l = withContext(Dispatchers.Default) {
            runCatching { val ib = bmp.asImageBitmap(); val s = backdropScrim(ib); BackLook(s.coerceAtLeast(0f), sobreTint(dominantColor(ib)), s < 0f) }.getOrNull()
        } ?: return null
        putLook(url, l)
        return l
    }

    suspend fun prefetch(ctx: Context, repo: Repository, catalog: Repository.Catalog, items: List<Pair<String, Int>>) {
        order = items.distinct()
        var n = 0
        for ((kind, id) in order) {
            val d = runCatching { load(repo, catalog, kind, id) }.getOrNull() ?: continue
            for (u in listOfNotNull(d.backdrop, d.logo)) runCatching {
                ctx.imageLoader.execute(ImageRequest.Builder(ctx).data(u).size(64, 64).memoryCachePolicy(CachePolicy.DISABLED).build())
            }
            d.backdrop?.let { runCatching { measure(ctx, it) } }
            if (++n % 10 == 0) save()   // avant : tout le fichier (jusqu'à 600 titres) réécrit après chaque titre
        }
        save()
    }

    /** Ordre des titres préchargés (rangées de l'accueil, dans l'ordre) : sert à trouver les voisins du titre en vedette. */
    @Volatile var order: List<Pair<String, Int>> = emptyList()

    /**
     * Comme Netflix : les fonds des voisins du titre en vedette (±[span] dans l'ordre des rangées) sont décodés en mémoire
     * à l'avance, à la taille de l'écran ; quand le focus y arrive, l'image est déjà prête.
     */
    suspend fun warmAround(ctx: Context, kind: String, id: Int, span: Int = 3) {
        val o = order; val i = o.indexOf(kind to id); if (i < 0) return
        val w = ctx.resources.displayMetrics.widthPixels; val h = ctx.resources.displayMetrics.heightPixels
        for (d in 1..span) for (j in listOf(i + d, i - d)) {
            val (k, n) = o.getOrNull(j) ?: continue
            val b = get(k, n)?.backdrop ?: continue
            runCatching { ctx.imageLoader.execute(ImageRequest.Builder(ctx).data(b).size(w, h).build()) }
        }
    }

    /** Écriture du fichier si quelque chose a changé (atomique). */
    fun save() {
        if (!dirty) return
        val f = file ?: return
        dirty = false
        runCatching {
            val o = JSONObject()
            val d = JSONObject()
            synchronized(data) { data.forEach { (k, v) -> d.put(k, JSONObject().apply {
                put("p", v.plot ?: JSONObject.NULL); put("m", JSONArray(v.meta)); put("b", v.backdrop ?: JSONObject.NULL)
                put("l", v.logo ?: JSONObject.NULL); put("a", v.poster ?: JSONObject.NULL) }) } }
            val v = JSONObject()
            synchronized(looks) { looks.forEach { (k, l) -> v.put(k, JSONArray().put(l.scrim.toDouble()).put(l.tint.toArgb()).put(l.hide)) } }
            o.put("d", d); o.put("v", v)
            val tmp = File(f.path + ".tmp"); tmp.writeText(o.toString()); tmp.renameTo(f)
        }
    }
}

/** Logos gardés par une version précédente (« original », w780, w1280 réécrit) : ramenés à w500, la taille des logos TMDB. */
private fun logoW500(u: String): String = u.replace(Regex("""/t/p/(original|w\d+)/"""), "/t/p/w500/")
