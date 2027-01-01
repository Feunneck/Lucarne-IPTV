package io.lucarne.tv.data

import android.content.Context
import io.lucarne.tv.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/** Une fois par jour, demande à GitHub s'il existe une version plus récente ; l'installateur reçu doit avoir l'empreinte annoncée. */
class Updates(private val ctx: Context, private val installed: Int = BuildConfig.VERSION_CODE) {
    class Version(val code: Int, val name: String, val notes: String, val sha256: String, val fichier: String)
    sealed class State { object None : State(); class Available(val v: Version) : State(); class Loading(val v: Version, val percent: Int) : State(); class Failed(val v: Version, val why: String) : State() }
    private val sp = ctx.getSharedPreferences("mises-a-jour", Context.MODE_PRIVATE); private val _state = MutableStateFlow<State>(State.None); val state: StateFlow<State> = _state
    var enabled: Boolean get() = sp.getBoolean("actif", true); set(v) { sp.edit().putBoolean("actif", v).apply(); if (!v) _state.value = State.None }
    private val http by lazy { Http.shared.newBuilder().connectTimeout(8, java.util.concurrent.TimeUnit.SECONDS).readTimeout(30, java.util.concurrent.TimeUnit.SECONDS).build() }
    private fun get(f: String) = http.newCall(okhttp3.Request.Builder().url(BASE + f).build()).execute()

    suspend fun check(force: Boolean = false): Version? = withContext(Dispatchers.IO) {
        if (!force && (!enabled || System.currentTimeMillis() - sp.getLong("vu", 0) < 20 * 3600_000L)) return@withContext null
        val v = runCatching { get("version-windows.json").use { r -> if (r.isSuccessful) parse(r.body!!.string()) else null } }.getOrNull() ?: return@withContext null
        sp.edit().putLong("vu", System.currentTimeMillis()).apply(); _state.value = if (v.code > installed) State.Available(v) else State.None
        if (v.code <= installed || sp.getInt("annoncee", 0) == v.code) null else { sp.edit().putInt("annoncee", v.code).apply(); v }
    }
    /** Télécharge, vérifie, puis ferme Lucarne pour laisser la place à l'installateur. */
    private var pret: File? = null
    init { ctx.cacheDir.listFiles { f -> f.name.startsWith("Lucarne") && f.name.endsWith(".exe") }?.forEach { it.delete() } }
    /** En tout dernier, une fois les enregistrements écrits : l'installateur remplace Lucarne puis le rouvre. */
    fun lancer() { pret?.let { runCatching { ProcessBuilder(it.path, "/SILENT", "/SUPPRESSMSGBOXES", "/NORESTART").start() } } }
    suspend fun install(v: Version, quitter: () -> Unit) = withContext(Dispatchers.IO) {
        if (_state.value is State.Loading) return@withContext; _state.value = State.Loading(v, 0); val f = File(ctx.cacheDir, v.fichier)
        try {
            val d = java.security.MessageDigest.getInstance("SHA-256")
            get(v.fichier).use { r -> check(r.isSuccessful) { "Le fichier n'est pas disponible" }; val n = r.body!!.contentLength(); var lu = 0L
                f.outputStream().use { o -> r.body!!.byteStream().use { e -> val b = ByteArray(1 shl 16); while (true) { val k = e.read(b); if (k < 0) break; o.write(b, 0, k); d.update(b, 0, k); lu += k; if (n > 0) { val p = (lu * 100 / n).toInt(); if ((_state.value as? State.Loading)?.percent != p) _state.value = State.Loading(v, p) } } } } }
            check(d.digest().joinToString("") { "%02x".format(it) } == v.sha256) { "Le fichier reçu n'est pas le bon" }
            pret = f; _state.value = State.None; quitter()
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { f.delete(); _state.value = State.Failed(v, e.message ?: "Téléchargement impossible") }
    }
    companion object { const val BASE = "https://github.com/Feunneck/Lucarne-IPTV/raw/apk/"
        fun parse(t: String): Version? = runCatching { JSONObject(t).let { o -> Version(o.getInt("code"), o.getString("nom"), o.optString("notes"), o.getString("sha256").lowercase(), o.getString("fichier")) } }.getOrNull()?.takeIf { it.sha256.length == 64 && Regex("[A-Za-z0-9._-]{1,60}\\.exe").matches(it.fichier) } }
}
