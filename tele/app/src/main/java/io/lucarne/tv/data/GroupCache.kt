package io.lucarne.tv.data

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File

class Precomputed(val stamp: String, val live: List<Pre>, val vod: List<Pre>, val series: List<Pre>) {
    /** Un groupe : clé, titre affiché et identifiants des variantes, meilleure d'abord. */
    class Pre(val key: String, val title: String, val ids: IntArray)
}

object ItemCache {
    private const val MAGIC = 0x41555249   // « AURI »
    private const val VERSION = 4   // 4 : année des films ; 2 : identifiant TMDB des films et séries ; 3 : date d'ajout des chaînes

    class Items(val liveCats: List<Category>, val live: List<LiveChannel>, val vodCats: List<Category>, val vod: List<VodItem>,
                val seriesCats: List<Category>, val series: List<SeriesItem>)

    fun read(f: File, stamp: String): Items? = runCatching {
        if (!f.exists()) return null
        DataInputStream(BufferedInputStream(f.inputStream(), 256 * 1024)).use { d ->
            if (d.readInt() != MAGIC || d.readInt() != VERSION || d.readUTF() != stamp) return null
            fun str(): String? = if (d.readBoolean()) d.readUTF() else null
            fun cats() = List(d.readInt()) { Category(d.readUTF().intern(), d.readUTF()) }
            val lc = cats()
            val live = List(d.readInt()) { LiveChannel(d.readInt(), d.readInt(), d.readUTF(), str(), str(), d.readUTF().intern(), d.readBoolean(), d.readLong()) }
            val vc = cats()
            val vod = List(d.readInt()) { VodItem(d.readInt(), d.readUTF(), str(), d.readUTF().intern(), str(), d.readUTF().intern(), d.readLong(), str(), d.readInt(), d.readInt().takeIf { it > 0 }) }
            val sc = cats()
            val series = List(d.readInt()) { SeriesItem(d.readInt(), d.readUTF(), str(), str(), str(), d.readUTF().intern(), str(), d.readLong(), d.readInt()) }
            Items(lc, live, vc, vod, sc, series)
        }
    }.getOrNull()

    fun write(f: File, stamp: String, cat: Repository.Catalog) {
        runCatching {
            val tmp = File(f.parentFile, f.name + ".tmp")
            DataOutputStream(BufferedOutputStream(tmp.outputStream(), 256 * 1024)).use { d ->
                fun s(v: String) = d.writeUTF(if (v.length > 4000) v.take(4000) else v)
                fun str(v: String?) { d.writeBoolean(v != null); if (v != null) s(v) }
                fun cats(l: List<Category>) { d.writeInt(l.size); for (c in l) { s(c.id); s(c.name) } }
                d.writeInt(MAGIC); d.writeInt(VERSION); d.writeUTF(stamp)
                cats(cat.liveCategories)
                d.writeInt(cat.live.size); for (c in cat.live) { d.writeInt(c.id); d.writeInt(c.num); s(c.name); str(c.icon); str(c.epgId); s(c.categoryId); d.writeBoolean(c.hasArchive); d.writeLong(c.added) }
                cats(cat.vodCategories)
                d.writeInt(cat.vod.size); for (v in cat.vod) { d.writeInt(v.id); s(v.name); str(v.icon); s(v.ext); str(v.rating); s(v.categoryId); d.writeLong(v.added); str(v.trailer); d.writeInt(v.tmdb); d.writeInt(v.year ?: 0) }
                cats(cat.seriesCategories)
                d.writeInt(cat.series.size); for (x in cat.series) { d.writeInt(x.id); s(x.name); str(x.cover); str(x.plot); str(x.rating); s(x.categoryId); str(x.releaseDate); d.writeLong(x.lastModified); d.writeInt(x.tmdb) }
            }
            if (!tmp.remplacer(f)) { f.delete(); tmp.remplacer(f) }
        }
    }
}

object GroupCache {
    private const val MAGIC = 0x41555247   // « AURG »

    fun stamp(cache: CatalogCache): String =
        "r${Grouping.RULES}|${if (Grouping.prefer4k) "4k|" else ""}${if (Grouping.eco) "eco|" else ""}${if (Grouping.av1) "" else "sans-av1|"}" + CatalogCache.PARTS.joinToString("|") { p -> cache.file(p).let { "${it.length()}:${it.lastModified()}" } }

    fun read(f: File, stamp: String): Precomputed? = runCatching {
        if (!f.exists()) return null
        DataInputStream(BufferedInputStream(f.inputStream(), 64 * 1024)).use { d ->
            if (d.readInt() != MAGIC) return null
            val s = d.readUTF()
            if (s != stamp) return null
            fun list(): List<Precomputed.Pre> {
                val n = d.readInt()
                val out = ArrayList<Precomputed.Pre>(n)
                repeat(n) {
                    val key = d.readUTF(); val title = d.readUTF()
                    val ids = IntArray(d.readInt()) { d.readInt() }
                    out.add(Precomputed.Pre(key, title, ids))
                }
                return out
            }
            Precomputed(s, list(), list(), list())
        }
    }.getOrNull()

    /** Écrit dans un fichier temporaire puis le renomme : jamais de fichier à moitié écrit. */
    fun write(f: File, stamp: String, cat: Repository.Catalog) {
        runCatching {
            val tmp = File(f.parentFile, f.name + ".tmp")
            DataOutputStream(BufferedOutputStream(tmp.outputStream(), 64 * 1024)).use { d ->
                d.writeInt(MAGIC); d.writeUTF(stamp)
                fun <G> list(groups: List<G>, key: (G) -> String, title: (G) -> String, ids: (G) -> List<Int>) {
                    d.writeInt(groups.size)
                    for (g in groups) {
                        d.writeUTF(key(g).take(4000)); d.writeUTF(title(g).take(4000))
                        val l = ids(g); d.writeInt(l.size); for (i in l) d.writeInt(i)
                    }
                }
                list(cat.liveGroupsAll, { it.key }, { it.title }, { g -> g.variants.map { it.id } })
                list(cat.vodGroupsAll, { it.key }, { it.title }, { g -> g.variants.map { it.id } })
                list(cat.seriesGroupsAll, { it.key }, { it.title }, { g -> g.variants.map { it.id } })
            }
            if (!tmp.remplacer(f)) { f.delete(); tmp.remplacer(f) }
        }
    }
}
