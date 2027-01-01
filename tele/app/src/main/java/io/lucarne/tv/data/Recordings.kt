package io.lucarne.tv.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

/** Une émission gardée sur l'appareil. [durationMs] vaut 0 tant que l'enregistrement tourne. */
data class Recording(val id: String, val title: String, val channel: String, val icon: String?, val start: Long, val durationMs: Long, val bytes: Long, val position: Long = 0L)

/**
 * Enregistrement du direct : ce que [LiveSession] reçoit est recopié tel quel dans un fichier, sans deuxième connexion au serveur.
 * Il suit donc la chaîne à l'écran : changer de chaîne ou quitter le lecteur l'arrête, et ce qui est écrit est gardé.
 */
class Recordings(private val dir: File, private val now: () -> Long = System::currentTimeMillis, private val free: () -> Long = { dir.apply { mkdirs() }.usableSpace }) {
    constructor(ctx: Context) : this(File(ctx.noBackupFilesDir, "enregistrements"))
    data class Live(val id: String, val key: String, val title: String, val start: Long, val until: Long)

    private val lock = Any()
    private var out: FileOutputStream? = null
    private var written = 0L
    private var sinceCheck = 0L
    private val _live = MutableStateFlow<Live?>(null)
    /** Enregistrement en cours. */
    val live: StateFlow<Live?> = _live
    private val _list = MutableStateFlow<List<Recording>>(emptyList())
    val list: StateFlow<List<Recording>> = _list
    /** Pourquoi le dernier s'est arrêté tout seul, à dire une fois. */
    @Volatile var note: String? = null

    fun file(id: String) = File(dir, "$id.ts")
    private fun meta(id: String) = File(dir, "$id.json")

    /** Lecture du dossier ; un enregistrement interrompu (appli fermée d'un coup) est gardé, avec sa durée réelle. */
    fun refresh() = synchronized(lock) {
        val cur = _live.value?.id
        _list.value = dir.listFiles { f -> f.name.endsWith(".json") }.orEmpty().mapNotNull { m ->
            val id = m.name.removeSuffix(".json"); val f = file(id)
            if (id == cur) return@mapNotNull null
            if (!f.exists() || f.length() < 188 * 100) { m.delete(); f.delete(); return@mapNotNull null }
            runCatching {
                val o = JSONObject(m.readText())
                Recording(id, o.getString("titre"), o.getString("chaine"), o.optString("logo").ifBlank { null }, o.getLong("debut"),
                    o.optLong("duree").takeIf { it > 0 } ?: maxOf(1_000L, f.lastModified() - o.getLong("debut")), f.length(), o.optLong("position"))
            }.getOrNull()
        }.sortedByDescending { it.start }
    }

    /** [key] : la chaîne, toutes qualités confondues ; [until] : heure d'arrêt en ms, 0 = quand on arrête. Rend un message si c'est impossible. */
    fun start(title: String, channel: String, icon: String?, key: String, until: Long): String? = synchronized(lock) {
        finish()
        dir.mkdirs()
        if (free() < KEEP_FREE + (200L shl 20)) return "Plus assez de place sur l'appareil pour enregistrer."
        val id = "${now()}"
        return try {
            meta(id).writeText(JSONObject().put("titre", title).put("chaine", channel).put("logo", icon ?: "").put("debut", now()).toString())
            out = FileOutputStream(file(id)); written = 0; sinceCheck = 0; note = null
            _live.value = Live(id, key, title, now(), until); null
        } catch (e: java.io.IOException) { meta(id).delete(); out = null; "Impossible d'écrire sur l'appareil." }
    }

    /** Appelé par le fil réseau, à chaque paquet reçu. */
    fun write(b: ByteArray, len: Int) {
        if (_live.value == null) return
        synchronized(lock) {
            val l = _live.value ?: return
            if (l.until in 1..now()) { finish(); note = "Enregistrement terminé : ${l.title}"; return }
            try { out?.write(b, 0, len) } catch (e: java.io.IOException) { finish(); note = "Enregistrement arrêté : l'appareil est plein."; return }
            written += len; sinceCheck += len
            if (sinceCheck > 32L shl 20) { sinceCheck = 0; if (free() < KEEP_FREE) { finish(); note = "Enregistrement arrêté : l'appareil est presque plein." } }
        }
    }

    /** Arrête et garde ce qui est écrit. Sans effet si rien ne tourne. */
    fun finish(): Boolean = synchronized(lock) {
        val l = _live.value ?: return false
        runCatching { out?.fd?.sync() }; runCatching { out?.close() }; out = null
        runCatching { val m = meta(l.id); m.writeText(JSONObject(m.readText()).put("duree", now() - l.start).toString()) }
        _live.value = null
        refresh(); true
    }

    fun savePosition(id: String, ms: Long) { synchronized(lock) { runCatching { val m = meta(id); if (m.exists()) m.writeText(JSONObject(m.readText()).put("position", ms).toString()) }; refresh() } }
    fun delete(id: String) { synchronized(lock) { if (_live.value?.id == id) finish(); file(id).delete(); meta(id).delete(); refresh() } }

    companion object {
        /** Place laissée au système : en dessous, un boîtier Android devient inutilisable. */
        const val KEEP_FREE = 1L shl 30
    }
}
