package io.lucarne.tv.data

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import kotlinx.serialization.json.*
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object PrefsCodec {
    const val FORMAT = "aura-tv-prefs"
    /** Clés jamais sauvegardées ni restaurées : le compte actif et la liste des profils. */
    val EXCLUDED = setOf("host", "user", "pass", "name", "accounts")
    fun isUserData(key: String) = key == "continue" || key == ReminderCodec.KEY || key == "watched" || key == "hidden_cats" || key.startsWith("fav_") || key.startsWith("q:")

    fun hasUserData(values: Map<String, Any>) = values.any { (k, v) ->
        isUserData(k) && when (v) { is String -> v.isNotBlank() && v != "{}"; is Set<*> -> v.isNotEmpty(); else -> true }
    }

    fun encode(values: Map<String, Any>, date: Long = System.currentTimeMillis()): String {
        val out = values.filterKeys { it !in EXCLUDED }.mapNotNull { (k, v) ->
            val e: JsonObject? = when (v) {
                is String -> obj("s", JsonPrimitive(v))
                is Boolean -> obj("b", JsonPrimitive(v))
                is Int -> obj("i", JsonPrimitive(v))
                is Long -> obj("l", JsonPrimitive(v))
                is Float -> obj("f", JsonPrimitive(v))
                is Double -> obj("d", JsonPrimitive(v))
                is Set<*> -> obj("set", JsonArray(v.map { JsonPrimitive(it.toString()) }))
                else -> null
            }
            e?.let { k to it }
        }.toMap()
        return JsonObject(mapOf("format" to JsonPrimitive(FORMAT), "version" to JsonPrimitive(1), "date" to JsonPrimitive(date),
            "values" to JsonObject(out))).toString()
    }

    private fun obj(t: String, v: JsonElement) = JsonObject(mapOf("t" to JsonPrimitive(t), "v" to v))

    /** Valeurs lues ; null si ce n'est pas une sauvegarde Lucarne. Les clés exclues sont ignorées même si présentes. */
    fun decode(text: String): Map<String, Any>? = runCatching {
        val root = Json.parseToJsonElement(text).jsonObject
        if (root["format"]?.jsonPrimitive?.content != FORMAT) return null
        root["values"]!!.jsonObject.mapNotNull { (k, e) ->
            if (k in EXCLUDED) return@mapNotNull null
            runCatching {
                val o = e.jsonObject; val v = o["v"]!!
                k to when (o["t"]!!.jsonPrimitive.content) {
                    "s" -> v.jsonPrimitive.content
                    "b" -> v.jsonPrimitive.boolean
                    "i" -> v.jsonPrimitive.int
                    "l" -> v.jsonPrimitive.long
                    "f" -> v.jsonPrimitive.float
                    "d" -> v.jsonPrimitive.double
                    "set" -> v.jsonArray.map { it.jsonPrimitive.content }.toSet()
                    else -> error("type")
                }
            }.getOrNull()
        }.toMap()
    }.getOrNull()

    fun date(text: String): Long = runCatching { Json.parseToJsonElement(text).jsonObject["date"]!!.jsonPrimitive.long }.getOrDefault(0L)
}

class PrefsBackup(private val ctx: Context, private val prefs: Prefs) {
    private val dir = File(ctx.filesDir, "sauvegardes").apply { mkdirs() }
    private val marker = File(dir, ".restauree")
    private val day = SimpleDateFormat("yyyy-MM-dd", Locale.US)

    fun list(): List<File> = dir.listFiles { f -> f.name.startsWith("prefs-") && f.name.endsWith(".json") }.orEmpty().sortedByDescending { it.name }

    suspend fun atStartup(): String? {
        if (prefs.inDemo()) return null   // rien à garder d'une démo
        val current = prefs.exportValues()
        if (!PrefsCodec.hasUserData(current) || Prefs.wasCorrupted) {
            val b = list().firstOrNull { f -> PrefsCodec.decode(f.readText())?.let(PrefsCodec::hasUserData) == true }
            if (b != null && marker.takeIf { it.exists() }?.readText() != b.name) {
                prefs.importValues(PrefsCodec.decode(b.readText())!!)
                marker.writeText(b.name)
                Log.i(TAG, "Préférences vides ou illisibles : restaurées depuis ${b.name}")
                return "Préférences restaurées depuis la sauvegarde du ${b.name.removePrefix("prefs-").removeSuffix(".json")}"
            }
            return null
        }
        saveNow()
        return null
    }

    /** Copie du jour (remplacée à chaque démarrage du même jour : elle reflète l'état le plus récent de la journée). */
    suspend fun saveNow() {
        if (prefs.inDemo()) return
        val current = prefs.exportValues()
        if (!PrefsCodec.hasUserData(current)) return
        File(dir, "prefs-${day.format(Date())}.json").writeText(PrefsCodec.encode(current))
        list().drop(7).forEach { it.delete() }
    }

    suspend fun restoreLatest(): Boolean {
        val b = list().firstOrNull() ?: return false
        val v = PrefsCodec.decode(b.readText()) ?: return false
        prefs.importValues(v); return true
    }

    // ---------- export / import ----------

    /** Où l'export est écrit (dans l'ordre) ; renvoie les emplacements réussis. */
    suspend fun export(): List<String> {
        val text = PrefsCodec.encode(prefs.exportValues())
        val done = ArrayList<String>()
        // 1) dossier de l'appli sur le stockage partagé : toujours possible, lisible par adb
        runCatching { ctx.getExternalFilesDir(null)?.let { File(it, FILE).writeText(text); done += "dossier de Lucarne › $FILE" } }
        // 2) Téléchargements
        runCatching {
            if (Build.VERSION.SDK_INT >= 29) {
                val r = ctx.contentResolver
                r.delete(MediaStore.Downloads.EXTERNAL_CONTENT_URI, "${MediaStore.MediaColumns.DISPLAY_NAME}=?", arrayOf(FILE))
                val uri = r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, FILE); put(MediaStore.MediaColumns.MIME_TYPE, "application/json")
                })!!
                r.openOutputStream(uri)!!.use { it.write(text.toByteArray()) }
                done += "Téléchargements › $FILE"
            } else {
                val f = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), FILE)
                f.writeText(text); done += "Téléchargements › $FILE"
            }
        }.onFailure { Log.w(TAG, "export Téléchargements : $it") }
        return done
    }

    /** Import : le premier fichier trouvé (Téléchargements, puis dossier de l'appli). null si rien de lisible. */
    suspend fun import(): String? {
        val candidates = buildList {
            if (Build.VERSION.SDK_INT < 29) add(File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), FILE))
            ctx.getExternalFilesDir(null)?.let { add(File(it, FILE)) }
        }
        for (f in candidates) {
            val v = runCatching { PrefsCodec.decode(f.readText()) }.getOrNull() ?: continue
            saveNow()   // l'état actuel est gardé avant d'être remplacé
            prefs.importValues(v)
            return if (f.parentFile?.name == Environment.DIRECTORY_DOWNLOADS) "Téléchargements › $FILE" else "dossier de Lucarne › $FILE"
        }
        if (Build.VERSION.SDK_INT >= 29) runCatching {
            ctx.contentResolver.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.MediaColumns._ID),
                "${MediaStore.MediaColumns.DISPLAY_NAME}=?", arrayOf(FILE), null)?.use { c ->
                if (c.moveToFirst()) {
                    val uri = android.content.ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, c.getLong(0))
                    val v = PrefsCodec.decode(ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() })
                    if (v != null) { saveNow(); prefs.importValues(v); return "Téléchargements › $FILE" }
                }
            }
        }
        return null
    }

    companion object {
        const val FILE = "lucarne-preferences.json"
        private const val TAG = "Lucarne"
    }
}
