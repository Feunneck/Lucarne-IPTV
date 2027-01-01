package io.lucarne.tv.data

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object CrashLog {
    private const val KEEP = 5
    private val ADDRESS = Regex("""(https?://\S+|\b\d{1,3}(\.\d{1,3}){3}(:\d+)?\b)""")

    fun install(ctx: Context) {
        val app = ctx.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching { write(app, t, e) }
            previous?.uncaughtException(t, e)
        }
    }

    fun dir(ctx: Context) = File(ctx.filesDir, "plantages").apply { mkdirs() }

    /** Texte du plantage, sans adresse ni compte. */
    fun format(thread: String, e: Throwable, device: String, version: String): String {
        val sw = java.io.StringWriter(); e.printStackTrace(java.io.PrintWriter(sw))
        return "Lucarne $version · $device · fil « $thread »\n\n" + ADDRESS.replace(sw.toString(), "<adresse>")
    }

    private fun write(ctx: Context, t: Thread, e: Throwable) {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.FRANCE).format(Date())
        val text = format(t.name, e, "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL} (API ${android.os.Build.VERSION.SDK_INT})",
            io.lucarne.tv.BuildConfig.VERSION_NAME)
        val d = dir(ctx)
        File(d, "plantage-$stamp.txt").writeText(text)
        runCatching { ctx.getExternalFilesDir("plantages")?.let { File(it, "plantage-$stamp.txt").writeText(text) } }
        d.listFiles()?.sortedByDescending { it.name }?.drop(KEEP)?.forEach { it.delete() }
    }

    /** Les plantages gardés, du plus récent au plus ancien. */
    fun list(ctx: Context): List<File> = dir(ctx).listFiles()?.sortedByDescending { it.name }.orEmpty()
}
