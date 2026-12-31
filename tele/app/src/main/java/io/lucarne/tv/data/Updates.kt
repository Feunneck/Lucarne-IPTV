package io.lucarne.tv.data

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import io.lucarne.tv.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * Mises à jour depuis la page GitHub du projet : une demande par jour au plus, sans rien envoyer sur l'utilisateur.
 * L'APK téléchargé doit avoir l'empreinte annoncée, et Android n'installe par-dessus que s'il est signé avec la même clé.
 */
class Updates(private val ctx: Context, private val installed: Int) {
    class Version(val code: Int, val name: String, val notes: String, val sha256: String)
    sealed class State { object None : State(); class Available(val v: Version) : State(); class Loading(val v: Version, val percent: Int) : State(); class Failed(val v: Version, val why: String) : State() }

    private val sp = ctx.getSharedPreferences("mises-a-jour", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow<State>(State.None)
    val state: StateFlow<State> = _state
    var enabled: Boolean
        get() = sp.getBoolean("actif", true)
        set(v) { sp.edit().putBoolean("actif", v).apply(); if (!v) _state.value = State.None }

    /** Rend la version trouvée si elle n'a pas encore été annoncée. */
    suspend fun check(force: Boolean = false): Version? = withContext(Dispatchers.IO) {
        if (!force && (!enabled || System.currentTimeMillis() - sp.getLong("vu", 0) < 20 * 3600_000L)) return@withContext null
        val v = runCatching { http.newCall(okhttp3.Request.Builder().url(BASE + fiche(Boitier.conseillee)).build()).execute().use { r -> if (r.isSuccessful) parse(r.body!!.string()) else null } }.getOrNull() ?: return@withContext null
        sp.edit().putLong("vu", System.currentTimeMillis()).apply()
        if (!utile(v.code, installed, BuildConfig.DEVICE, Boitier.conseillee)) { _state.value = State.None; return@withContext null }
        _state.value = State.Available(v)
        val cle = "${v.code}-${Boitier.conseillee}"
        if (sp.getString("annoncee", "") == cle) null else { sp.edit().putString("annoncee", cle).apply(); v }
    }

    suspend fun install(v: Version) = withContext(Dispatchers.IO) {
        if (_state.value is State.Loading) return@withContext
        _state.value = State.Loading(v, 0)
        val f = File(ctx.cacheDir, "maj.apk")
        try {
            http.newCall(okhttp3.Request.Builder().url(BASE + apk(Boitier.conseillee)).build()).execute().use { r ->
                if (!r.isSuccessful) throw java.io.IOException("GitHub répond ${r.code}")
                val total = r.body!!.contentLength(); val d = MessageDigest.getInstance("SHA-256"); var got = 0L; val b = ByteArray(64 * 1024)
                r.body!!.byteStream().use { i -> f.outputStream().use { o -> while (true) { val n = i.read(b); if (n < 0) break; o.write(b, 0, n); d.update(b, 0, n); got += n
                    if (total > 0) { val p = (got * 100 / total).toInt(); if (p != (_state.value as? State.Loading)?.percent) _state.value = State.Loading(v, p) } } } }
                if (d.digest().joinToString("") { "%02x".format(it) } != v.sha256) throw java.io.IOException("Fichier incomplet ou modifié")
            }
            val pi = ctx.packageManager.packageInstaller
            val id = pi.createSession(PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply { setAppPackageName(ctx.packageName); setSize(f.length()) })
            pi.openSession(id).use { s ->
                s.openWrite("lucarne", 0, f.length()).use { o -> f.inputStream().use { it.copyTo(o) }; s.fsync(o) }
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                s.commit(PendingIntent.getBroadcast(ctx, id, Intent(ctx, UpdateReceiver::class.java), flags).intentSender)
            }
            _state.value = State.Available(v)   // la suite se passe dans la fenêtre d'Android
        } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; _state.value = State.Failed(v, e.message ?: "Téléchargement impossible") }
        finally { f.delete() }
    }

    companion object {
        const val BASE = "https://github.com/Feunneck/Lucarne-IPTV/raw/apk/"
        private val http by lazy { Http.shared.newBuilder().connectTimeout(8, java.util.concurrent.TimeUnit.SECONDS).readTimeout(20, java.util.concurrent.TimeUnit.SECONDS).build() }
        /** Une version par boîtier, chacune avec sa fiche. */
        fun apk(version: String) = when (version) { "shield" -> "Lucarne-SHIELD.apk"; "freebox" -> "Lucarne-FreeboxPop.apk"; "mobile" -> "Lucarne-Fold.apk"; else -> "Lucarne-GoogleTV.apk" }
        fun fiche(version: String) = when (version) { "shield", "freebox", "mobile" -> "version-$version.json"; else -> "version-googletv.json" }
        /** Plus récente, ou faite pour cet appareil alors que l'autre est installée. */
        fun utile(code: Int, installe: Int, version: String, conseillee: String) = code > installe || (code == installe && version != conseillee)
        fun parse(t: String): Version? = runCatching { JSONObject(t).let { o -> Version(o.getInt("code"), o.getString("nom"), o.optString("notes"), o.getString("sha256").lowercase()) } }.getOrNull()?.takeIf { it.sha256.length == 64 }
    }
}

/** Android demande l'accord avant d'installer : on ouvre sa fenêtre. */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        when (i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION") val ask = i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                runCatching { ctx.startActivity(ask.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
            PackageInstaller.STATUS_SUCCESS, PackageInstaller.STATUS_FAILURE_ABORTED -> {}
            else -> android.widget.Toast.makeText(ctx, "La mise à jour n'a pas pu être installée.", android.widget.Toast.LENGTH_LONG).show()
        }
    }
}
