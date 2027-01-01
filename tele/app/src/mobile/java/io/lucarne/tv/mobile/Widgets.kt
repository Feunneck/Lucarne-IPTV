package io.lucarne.tv.mobile

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import io.lucarne.tv.MainActivity
import io.lucarne.tv.R
import io.lucarne.tv.data.Repository
import io.lucarne.tv.ui.hhmm
import io.lucarne.tv.ui.msToClock
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Ce que les widgets et les raccourcis montrent, écrit par l'appli quand elle est ouverte : ils n'interrogent jamais le serveur. */
object Instantane {
    private fun fichier(ctx: Context) = File(ctx.noBackupFilesDir, "widgets.json")
    fun lire(ctx: Context): JSONObject? = runCatching { JSONObject(fichier(ctx).readText()) }.getOrNull()
    suspend fun ecrire(ctx: Context, repo: Repository, c: Repository.Catalog) {
        val r = JSONArray(); val d = JSONArray(); val demo = repo.prefs.inDemo()
        if (!demo) for (e in repo.prefs.continueWatching.first().take(4)) {
            val p = e.key.split(":"); r.put(JSONObject().put("t", e.title).put("s", e.subtitle).put("p", (e.progress * 1000).toInt()).put("r", if (e.next || e.durationMs <= 0) "" else "Reste " + msToClock(e.durationMs - e.positionMs)).put("l", if (p[0] == "vod") "lucarne://play/vod/${p[1]}" else "lucarne://play/ep/${p[1]}/${p.getOrNull(2)}"))
        }
        val now = System.currentTimeMillis() / 1000; val favs = repo.prefs.favLive.first()
        if (!demo) for (g in c.liveGroups.filter { g -> g.variants.any { it.id in favs } }.take(4)) {
            val e = JSONArray(); for (x in runCatching { repo.fullEpg(g.epgVariant.id).ifEmpty { repo.epg(g.epgVariant.id) } }.getOrDefault(emptyList()).filter { it.stop > now }.take(12)) e.put(JSONObject().put("t", x.title).put("a", x.start).put("b", x.stop))
            d.put(JSONObject().put("n", g.title).put("e", e).put("l", "lucarne://play/live/${g.primary.id}"))
        }
        val t = JSONObject().put("reprendre", r).put("direct", d).toString(); if (runCatching { fichier(ctx).readText() }.getOrNull() == t) return
        fichier(ctx).writeText(t); rafraichir(ctx); raccourcis(ctx, r, d)
    }
    fun rafraichir(ctx: Context) { val m = AppWidgetManager.getInstance(ctx) ?: return; for ((k, reprise) in listOf(WidgetReprendre::class.java to true, WidgetDirect::class.java to false)) m.getAppWidgetIds(ComponentName(ctx, k)).forEach { dessiner(ctx, m, it, reprise) } }
    private fun lien(ctx: Context, u: String?) = Intent(ctx, MainActivity::class.java).setAction(Intent.ACTION_VIEW).apply { if (u != null) data = Uri.parse(u) }
    fun dessiner(ctx: Context, m: AppWidgetManager, id: Int, reprise: Boolean) {
        val v = RemoteViews(ctx.packageName, R.layout.widget); val l = lire(ctx)?.optJSONArray(if (reprise) "reprendre" else "direct"); val n = l?.length() ?: 0
        fun geste(k: Int, u: String?) = PendingIntent.getActivity(ctx, id * 10 + k, lien(ctx, u), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        v.setTextViewText(R.id.titre, if (reprise) "Reprendre" else "En direct"); v.setOnClickPendingIntent(android.R.id.background, geste(0, null))
        v.setViewVisibility(R.id.vide, if (n == 0) View.VISIBLE else View.GONE); v.setTextViewText(R.id.vide, if (reprise) "Tes films et séries en cours apparaîtront ici." else "Ajoute des chaînes en favoris pour les voir ici.")
        // la hauteur choisie décide du nombre de lignes : jamais une ligne coupée
        val h = m.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0).let { if (it <= 0) 150 else it }; val place = ((h - 50) / 54).coerceIn(1, 4); val now = System.currentTimeMillis() / 1000
        val lignes = listOf(listOf(R.id.l1, R.id.t1, R.id.s1, R.id.b1), listOf(R.id.l2, R.id.t2, R.id.s2, R.id.b2), listOf(R.id.l3, R.id.t3, R.id.s3, R.id.b3), listOf(R.id.l4, R.id.t4, R.id.s4, R.id.b4))
        lignes.forEachIndexed { i, (a, t, s, b) ->
            val x = if (i < minOf(n, place)) l!!.getJSONObject(i) else null; v.setViewVisibility(a, if (x == null) View.GONE else View.VISIBLE); if (x == null) return@forEachIndexed
            v.setOnClickPendingIntent(a, geste(i + 1, x.getString("l")))
            if (reprise) { v.setTextViewText(t, x.getString("t")); v.setTextViewText(s, listOf(x.optString("s"), x.optString("r")).filter { it.isNotBlank() }.joinToString(" · ")); v.setProgressBar(b, 1000, x.optInt("p"), false) }
            else { val e = x.getJSONArray("e"); val p = (0 until e.length()).map { e.getJSONObject(it) }.firstOrNull { now in it.getLong("a") until it.getLong("b") }
                v.setTextViewText(t, p?.getString("t") ?: x.getString("n")); v.setTextViewText(s, if (p == null) "En direct" else x.getString("n") + " · jusqu'à " + hhmm(p.getLong("b"))); v.setViewVisibility(b, if (p == null) View.GONE else View.VISIBLE)
                if (p != null) v.setProgressBar(b, 1000, ((now - p.getLong("a")) * 1000 / (p.getLong("b") - p.getLong("a")).coerceAtLeast(1)).toInt(), false) }
        }
        m.updateAppWidget(id, v)
    }
    /** Appui long sur l'icône : la recherche, la reprise et les premières favorites. */
    private fun raccourcis(ctx: Context, r: JSONArray, d: JSONArray) = runCatching {
        fun un(id: String, nom: String, u: String, icone: Int) = ShortcutInfoCompat.Builder(ctx, id).setShortLabel(nom.take(24)).setLongLabel(nom.take(40)).setIcon(IconCompat.createWithResource(ctx, icone)).setIntent(lien(ctx, u)).build()
        val l = arrayListOf(un("recherche", "Recherche", "lucarne://recherche", R.drawable.ic_rail_search)); if (r.length() > 0) r.getJSONObject(0).let { l += un("reprendre", "Reprendre ${it.getString("t")}", it.getString("l"), R.drawable.ic_history) }
        for (i in 0 until minOf(2, d.length())) d.getJSONObject(i).let { l += un("chaine-$i", it.getString("n"), it.getString("l"), R.drawable.ic_rail_live) }
        ShortcutManagerCompat.setDynamicShortcuts(ctx, l)
    }
}

abstract class WidgetLucarne(private val reprise: Boolean) : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, m: AppWidgetManager, ids: IntArray) = ids.forEach { Instantane.dessiner(ctx, m, it, reprise) }
    override fun onAppWidgetOptionsChanged(ctx: Context, m: AppWidgetManager, id: Int, o: Bundle?) = Instantane.dessiner(ctx, m, id, reprise)
}
class WidgetReprendre : WidgetLucarne(true)
class WidgetDirect : WidgetLucarne(false)
