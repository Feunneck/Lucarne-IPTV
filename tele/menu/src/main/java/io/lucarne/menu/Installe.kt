package io.lucarne.menu

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest

class Parution(val code: Int, val nom: String, val notes: String, val empreinte: String)

/**
 * Le menu se met à jour, et installe l'appli Lucarne, depuis la page GitHub du projet. Le fichier doit avoir l'empreinte annoncée,
 * et Android n'accepte par-dessus que la même signature.
 */
object Installe {
    private const val BASE = "https://github.com/Feunneck/Lucarne-IPTV/raw/apk/"
    /** La version de Lucarne faite pour cet appareil. */
    private val boitier = "${Build.BRAND} ${Build.MANUFACTURER} ${Build.MODEL} ${Build.DEVICE}".lowercase().let { if ("nvidia" in it || "shield" in it) "shield" to "Lucarne-SHIELD.apk" else if (listOf("freebox", "nicepool", "fbx8").any { n -> n in it }) "freebox" to "Lucarne-FreeboxPop.apk" else "googletv" to "Lucarne-GoogleTV.apk" }
    fun fiche(t: String): Parution? = runCatching { JSONObject(t).let { o -> Parution(o.getInt("code"), o.getString("nom"), o.optString("notes"), o.getString("sha256").lowercase()) } }.getOrNull()?.takeIf { it.empreinte.length == 64 }
    private fun lire(nom: String) = runCatching { Reseau.http.newCall(okhttp3.Request.Builder().url("$BASE$nom").build()).execute().use { r -> if (r.isSuccessful) fiche(r.body!!.string()) else null } }.getOrNull()
    fun menu() = lire("version-menu.json")
    fun poserMenu(ctx: Context, v: Parution, avance: (Int) -> Unit) = poser(ctx, "Lucarne-Menu.apk", v, ctx.packageName, avance)
    fun poserLucarne(ctx: Context, avance: (Int) -> Unit) = poser(ctx, boitier.second, lire("version-${boitier.first}.json") ?: throw IOException("GitHub ne répond pas"), Applis.LUCARNE, avance)

    private fun poser(ctx: Context, nom: String, v: Parution, paquet: String, avance: (Int) -> Unit) {
        val f = File(ctx.cacheDir, "pose.apk")
        try {
            Reseau.http.newCall(okhttp3.Request.Builder().url(BASE + nom).build()).execute().use { r ->
                if (!r.isSuccessful) throw IOException("GitHub répond ${r.code}")
                val total = r.body!!.contentLength(); val d = MessageDigest.getInstance("SHA-256"); var lu = 0L; var dit = -1; val b = ByteArray(64 * 1024)
                r.body!!.byteStream().use { i -> f.outputStream().use { o -> while (true) { val n = i.read(b); if (n < 0) break; o.write(b, 0, n); d.update(b, 0, n); lu += n; val p = if (total > 0) (lu * 100 / total).toInt() else 0; if (p != dit) { dit = p; avance(p) } } } }
                if (d.digest().joinToString("") { "%02x".format(it) } != v.empreinte) throw IOException("fichier incomplet")
            }
            val pi = ctx.packageManager.packageInstaller
            val id = pi.createSession(PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply { setAppPackageName(paquet); setSize(f.length()) })
            pi.openSession(id).use { s ->
                s.openWrite("lucarne", 0, f.length()).use { o -> f.inputStream().use { it.copyTo(o) }; s.fsync(o) }
                s.commit(PendingIntent.getBroadcast(ctx, id, Intent(ctx, PoseRecue::class.java), PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)).intentSender)
            }
        } finally { f.delete() }
    }
}

/** Android demande l'accord avant d'installer : on ouvre sa fenêtre. */
class PoseRecue : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        when (i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> { @Suppress("DEPRECATION") val w = i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return; runCatching { ctx.startActivity(w.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
            PackageInstaller.STATUS_SUCCESS, PackageInstaller.STATUS_FAILURE_ABORTED -> {}
            else -> android.widget.Toast.makeText(ctx, "L'installation a échoué. Vérifie la place libre sur la télé.", android.widget.Toast.LENGTH_LONG).show()
        }
    }
}
