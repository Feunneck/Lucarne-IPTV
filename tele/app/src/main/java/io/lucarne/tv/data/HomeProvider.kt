package io.lucarne.tv.data

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import io.lucarne.tv.ui.msToClock
import kotlinx.coroutines.flow.first

/**
 * Colonne « Reprendre » du launcher :
 *   content://io.lucarne.tv.provider/home            → lignes
 *   delete content://io.lucarne.tv.provider/home/KEY → retire un film / une série
 * colonnes : key, kind (vod|ep), title, subtitle, image, progress (0-100, -1 = aucune), next (0/1), uri (lien lucarne://)
 */
/** Les préférences de l'appli (un seul jeu de collecteurs permanents) ; repli si le processus est réveillé sans l'Application. */
private fun appPrefs(ctx: android.content.Context): Prefs = runCatching { (ctx.applicationContext as? io.lucarne.tv.LucarneApp)?.prefs }.getOrNull() ?: Prefs(ctx)

class HomeProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    /** L'appli elle-même, ou le menu Lucarne : une appli signée avec une autre clé ne reçoit rien. */
    private fun trusted(): Boolean {
        val ctx = context ?: return false
        val uid = android.os.Binder.getCallingUid(); val moi = android.os.Process.myUid()
        return uid == moi || ctx.packageManager.checkSignatures(uid, moi) == android.content.pm.PackageManager.SIGNATURE_MATCH
    }

    override fun query(uri: Uri, projection: Array<String>?, selection: String?, selectionArgs: Array<String>?, sortOrder: String?): Cursor {
        val cursor = MatrixCursor(arrayOf("key", "kind", "title", "subtitle", "image", "progress", "next", "uri"))
        val ctx = context ?: return cursor
        if (!trusted()) return cursor
        if (uri.pathSegments.firstOrNull() == "new") return newCursor(ctx)
        if (uri.pathSegments.firstOrNull() != "home") return cursor
        val (_, cont) = runCatching { appPrefs(ctx).snapshotForProvider() }.getOrNull() ?: return cursor
        for (e in cont.take(12)) {
            if (e.title.isBlank()) continue
            val parts = e.key.split(":")
            val link = when (parts[0]) {
                "vod" -> "lucarne://play/vod/${parts.getOrNull(1)}"
                "ep" -> "lucarne://play/ep/${parts.getOrNull(1)}/${parts.getOrNull(2)}"
                else -> continue
            }
            val sub = when {
                e.next -> e.subtitle
                parts[0] == "ep" -> listOf(e.subtitle.substringBefore(" · "), msToClock(e.positionMs), remaining(e)).filter { it.isNotBlank() }.joinToString(" · ")
                else -> listOf(msToClock(e.positionMs), remaining(e), e.subtitle).filter { it.isNotBlank() }.joinToString(" · ")
            }
            val progress = if (e.next || e.durationMs <= 0) -1 else (e.progress * 100).toInt().coerceIn(1, 99)
            cursor.addRow(arrayOf(e.key, parts[0], e.title, sub, e.image, progress, if (e.next) 1 else 0, link))
        }
        return cursor
    }

    /**
     * content://io.lucarne.tv.provider/new : films récemment ajoutés (catégorie « Films récemment ajoutés » du compte,
     * sinon les plus récents de tout le catalogue), regroupés par titre. Mis en cache 30 min.
     * Colonnes : title, subtitle, image, uri.
     */
    private fun newCursor(ctx: android.content.Context): Cursor {
        val out = MatrixCursor(arrayOf("title", "subtitle", "image", "uri"))
        val list = synchronized(Companion) {
            val now = System.currentTimeMillis()
            if (newCache == null || now - newAt > 30 * 60_000) runCatching { fetchNew(ctx) }.getOrNull()?.let { newCache = it; newAt = now }
            newCache
        } ?: return out
        val df = java.text.SimpleDateFormat("d MMM", java.util.Locale.FRANCE)
        val repo = (ctx.applicationContext as? io.lucarne.tv.LucarneApp)?.repo
        for (v in list) out.addRow(arrayOf(v.title, if (v.added > 0) "Ajouté le " + df.format(java.util.Date(v.added * 1000)) else "Nouveau",
            v.icon ?: repo?.knownPoster(v.primary.id), "lucarne://vod/${v.primary.id}"))
        return out
    }

    /**
     * Les 15 premiers films de la catégorie « Films récemment ajoutés » du fournisseur (comme l'accueil de Lucarne ;
     * avant : les 15 derniers ajouts de tout le catalogue), regroupés par titre. Sans réseau dès que possible :
     * 1. catalogue déjà chargé par l'appli (même processus) ; 2. copie du catalogue sur le disque ;
     * 3. à défaut seulement, la catégorie « récemment ajoutés » demandée au serveur.
     */
    private fun fetchNew(ctx: android.content.Context): List<VodGroup>? {
        (ctx.applicationContext as? io.lucarne.tv.LucarneApp)?.repo?.catalog?.let { return it.homeRecentVod.take(15) }
        return kotlinx.coroutines.runBlocking {
            val account = appPrefs(ctx).account.first() ?: return@runBlocking null
            val cache = CatalogCache(ctx.filesDir, account)
            val recentCat = if (cache.file("vod_cat").exists()) cache.open(cache.file("vod_cat")).use { CatalogParser.categories(it) }
                .firstOrNull { c -> Search.norm(c.name).let { n -> "recemment ajout" in n || "recently added" in n || "derniers ajout" in n } } else null
            val items = if (cache.file("vod").exists()) cache.open(cache.file("vod")).use { CatalogParser.vod(it) }
                .let { all -> recentCat?.let { c -> all.filter { it.categoryId == c.id }.takeIf { l -> l.isNotEmpty() } } ?: all }
            else {
                val client = XtreamClient(account)
                val recent = client.vodCategories().firstOrNull { Search.norm(it.name).let { n -> n.contains("recemment") || n.contains("nouveaute") || n.contains("ajout") } }
                client.vodStreams(recent?.id)
            }
            items.sortedByDescending { it.added }.take(300).groupBy { Grouping.key(it.name) }.map { (k, v) ->
                val sorted = v.sortedByDescending { Grouping.rank(it.name, null) }
                VodGroup(k, Grouping.cleanTitle(sorted.first().name), sorted, emptySet())
            }.sortedByDescending { it.added }.take(15)
        }
    }

    companion object {
        @Volatile private var newCache: List<VodGroup>? = null
        @Volatile private var newAt = 0L
        /** Nouveau catalogue : le widget Nouveautés du launcher recevra la nouvelle liste à sa prochaine demande. */
        fun invalidate() { newCache = null; newAt = 0L }
    }

    private fun remaining(e: ContinueEntry): String {
        if (e.durationMs <= 0) return ""
        val min = ((e.durationMs - e.positionMs) / 60_000).coerceAtLeast(1)
        return if (min >= 60) "encore ${min / 60} h ${"%02d".format(min % 60)}" else "encore $min min"
    }

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?): Int {
        val ctx = context ?: return 0
        if (!trusted()) return 0
        val key = uri.pathSegments.getOrNull(1) ?: return 0
        appPrefs(ctx).removeContinueBlocking(key)
        return 1
    }

    override fun getType(uri: Uri): String = "vnd.android.cursor.dir/vnd.io.lucarne.tv.home"
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<String>?): Int = 0
}
