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

class PrefsBackup(private val ctx: Context, private val prefs: Prefs) {
    private val racine = File(ctx.filesDir, "sauvegardes")
    private val marker = File(racine, ".restauree")
    private val day = SimpleDateFormat("yyyy-MM-dd", Locale.US)

    private fun dossier(marque: String?) = (marque?.let { File(racine, ParCompte.service(it)) } ?: racine).apply { mkdirs() }
    private fun copies(d: File) = d.listFiles { f -> f.name.startsWith("prefs-") && f.name.endsWith(".json") }.orEmpty().sortedByDescending { it.name }
    /** Copies du profil en service : celles d'un autre fournisseur parleraient d'autres chaînes. */
    fun list(): List<File> = copies(dossier(prefs.marqueNow.value))

    suspend fun atStartup(): String? {
        if (prefs.inDemo()) return null   // rien à garder d'une démo
        prefs.separerComptes()
        val perdu = Prefs.wasCorrupted
        if (perdu || !PrefsCodec.hasUserData(prefs.exportValues())) {
            // fichier illisible : on ne sait plus quel profil servait ; la copie le dit, quel que soit son dossier
            val l = if (perdu) (listOf(racine) + racine.listFiles { f -> f.isDirectory }.orEmpty()).flatMap(::copies).sortedByDescending { it.lastModified() } else copies(dossier(prefs.marqueEnPlace()))
            val b = l.firstOrNull { f -> PrefsCodec.decode(f.readText())?.let(PrefsCodec::hasUserData) == true }
            val nom = b?.relativeTo(racine)?.path
            if (b != null && marker.takeIf { it.exists() }?.readText() != nom) {
                prefs.importer(b.readText())
                marker.writeText(nom!!)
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
        val m = prefs.marqueEnPlace(); val d = dossier(m)
        File(d, "prefs-${day.format(Date())}.json").writeText(PrefsCodec.encode(current, profil = m))
        copies(d).drop(7).forEach { it.delete() }
    }

    suspend fun restoreLatest(): Boolean = list().firstOrNull()?.let { prefs.importer(it.readText()) } ?: false

    // ---------- export / import ----------

    /** Où l'export est écrit (dans l'ordre) ; renvoie les emplacements réussis. */
    suspend fun export(): List<String> {
        val text = prefs.exporter()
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
            val t = runCatching { f.readText() }.getOrNull()?.takeIf { PrefsCodec.decode(it) != null } ?: continue
            saveNow()   // l'état actuel est gardé avant d'être remplacé
            prefs.importer(t)
            return if (f.parentFile?.name == Environment.DIRECTORY_DOWNLOADS) "Téléchargements › $FILE" else "dossier de Lucarne › $FILE"
        }
        if (Build.VERSION.SDK_INT >= 29) runCatching {
            ctx.contentResolver.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.MediaColumns._ID),
                "${MediaStore.MediaColumns.DISPLAY_NAME}=?", arrayOf(FILE), null)?.use { c ->
                if (c.moveToFirst()) {
                    val uri = android.content.ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, c.getLong(0))
                    val t = ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() }
                    if (PrefsCodec.decode(t) != null) { saveNow(); prefs.importer(t); return "Téléchargements › $FILE" }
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
