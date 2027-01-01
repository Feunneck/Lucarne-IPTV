package io.lucarne.menu

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.net.Uri

class Film(val titre: String, val detail: String, val image: String?, val lien: String)

/** Les nouveautés viennent de l'appli Lucarne, installée sur la même télé. null : elle est absente ou n'a pas encore de compte. */
object Nouveautes {
    private val ADRESSE: Uri = Uri.parse("content://io.lucarne.tv.provider/new")
    /** Les deux applis doivent venir de la même source, sinon Lucarne ne répond pas au menu. */
    fun etrangere(ctx: Context) = ctx.packageManager.checkSignatures(ctx.packageName, Applis.LUCARNE) == android.content.pm.PackageManager.SIGNATURE_NO_MATCH
    fun lire(ctx: Context): List<Film>? = runCatching {
        ctx.contentResolver.query(ADRESSE, null, null, null, null)?.use { c ->
            buildList { while (c.moveToNext()) add(Film(c.getString(0).orEmpty(), c.getString(1).orEmpty(), c.getString(2), c.getString(3).orEmpty())) }.filter { it.titre.isNotBlank() }.distinctBy { it.lien }
        }
    }.getOrNull()?.takeIf { it.isNotEmpty() }
}

class Appli(val paquet: String, val nom: String, val image: Bitmap?, val large: Boolean, val fond: Int)

class Applis(private val ctx: Context) {
    /** Toutes les applis faites pour la télé, puis celles de téléphone qu'on a quand même installées. */
    private var vues = emptyList<Pair<String, String>>(); private var gardees = emptyList<Appli>()
    @Synchronized
    fun toutes(): List<Appli> {
        val pm = ctx.packageManager
        fun qui(cat: String) = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(cat), 0).map { it.activityInfo }
        val l = (qui(Intent.CATEGORY_LEANBACK_LAUNCHER) + qui(Intent.CATEGORY_LAUNCHER)).distinctBy { it.packageName }.filter { it.packageName != ctx.packageName }
        val v = l.map { it.packageName to it.applicationInfo.sourceDir.orEmpty() }   // l'adresse change à chaque mise à jour
        if (v == vues) return gardees
        gardees = l.map { a ->
            val b = runCatching { a.loadBanner(pm) ?: a.applicationInfo.loadBanner(pm) }.getOrNull()
            val image = runCatching { if (b != null) dessiner(b, 356, 200) else dessiner(a.loadIcon(pm), 144, 144) }.getOrNull()
            Appli(a.packageName, a.loadLabel(pm).toString(), image, b != null, if (b != null && image != null) bord(image) else 0xFF1A2824.toInt())
        }.sortedBy { it.nom.lowercase() }
        vues = v; return gardees
    }
    private fun dessiner(d: Drawable, l: Int, h: Int): Bitmap = Bitmap.createBitmap(l, h, if (l > h) Bitmap.Config.RGB_565 else Bitmap.Config.ARGB_8888).also { if (l > h) it.eraseColor(0xFF1A2824.toInt()); d.setBounds(0, 0, l, h); d.draw(Canvas(it)) }

    fun ouvrir(paquet: String): Boolean {
        val pm = ctx.packageManager
        val i = pm.getLeanbackLaunchIntentForPackage(paquet) ?: pm.getLaunchIntentForPackage(paquet) ?: return false
        return runCatching { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
    }

    companion object {
        const val LUCARNE = "io.lucarne.tv"
        /** Les applis les plus courantes d'abord, tant que rien n'est choisi. */
        private val CONNUES = listOf(LUCARNE, "com.canal.android.canal", "com.google.android.youtube.tv", "tv.twitch.android.app", "com.netflix.ninja", "com.disney.disneyplus", "com.amazon.amazonvideo.livingroom", "com.plexapp.android", "com.spotify.tv.android")
        fun accueil(choix: List<String>?, toutes: List<String>): List<String> = (choix ?: CONNUES.filter { it in toutes }.ifEmpty { toutes }.take(6)).filter { it in toutes }.distinct()
        fun deplacer(l: List<String>, p: String, de: Int): List<String> { val i = l.indexOf(p); val j = i + de; if (i < 0 || j !in l.indices) return l; return l.toMutableList().apply { add(j, removeAt(i)) } }

        /** Couleur des bords de la bannière, pour prolonger la tuile sans couture. */
        fun bord(b: Bitmap): Int {
            var r = 0; var v = 0; var bl = 0; var n = 0
            for (y in 0 until b.height step 8) for (x in intArrayOf(1, 3, b.width - 4, b.width - 2)) { val c = b.getPixel(x, y); if (c ushr 24 < 200) continue; r += c shr 16 and 255; v += c shr 8 and 255; bl += c and 255; n++ }
            return if (n < 12) 0xFF1A2824.toInt() else 0xFF000000.toInt() or (r / n shl 16) or (v / n shl 8) or (bl / n)
        }
        fun chaineTwitch(ctx: Context, login: String): Boolean = listOf("twitch://stream/$login", "https://www.twitch.tv/$login").any { u ->
            runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess }
        fun garde(ctx: Context) = ComponentName(ctx, GardeAccueil::class.java)
    }
}

/** Une prise HDMI ou l'antenne. Vide sur un boîtier ; sur une télé, c'est ce qui manque le plus à un accueil venu d'ailleurs. */
class Prise(val nom: String, val detail: String, val intent: Intent)
object Prises {
    fun lire(ctx: Context): List<Prise> = runCatching {
        val tv = ctx.getSystemService(android.media.tv.TvInputManager::class.java) ?: return emptyList()
        val l = tv.tvInputList.filter { !it.isHidden(ctx) && (it.isPassthroughInput && it.type != android.media.tv.TvInputInfo.TYPE_TUNER) && it.parentId == null }
        fun nom(i: android.media.tv.TvInputInfo) = (i.loadCustomLabel(ctx) ?: i.loadLabel(ctx))?.toString().orEmpty().ifBlank { "Entrée" }
        val prises = l.map { i -> val branche = tv.tvInputList.firstOrNull { it.parentId == i.id }   // un appareil HDMI annonce son nom
            Prise(nom(i), branche?.let(::nom) ?: if (runCatching { tv.getInputState(i.id) }.getOrNull() == android.media.tv.TvInputManager.INPUT_STATE_CONNECTED) "Branché" else "",
                Intent(Intent.ACTION_VIEW, android.media.tv.TvContract.buildChannelUriForPassthroughInput(i.id))) }.sortedBy { it.nom }
        val antenne = tv.tvInputList.any { it.type == android.media.tv.TvInputInfo.TYPE_TUNER && ctx.packageManager.getApplicationInfo(it.serviceInfo.packageName, 0).flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM != 0 }
        prises + if (antenne && prises.isNotEmpty()) listOf(Prise("Antenne TV", "", Intent(Intent.ACTION_VIEW, android.media.tv.TvContract.Channels.CONTENT_URI))) else emptyList()
    }.getOrDefault(emptyList())
}
