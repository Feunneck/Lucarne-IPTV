package io.lucarne.tv.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast

/** Ouvre une bande-annonce YouTube dans l'appli YouTube du Fire TV (ou le navigateur à défaut). */
object Trailer {
    fun videoId(raw: String): String {
        val s = raw.trim()
        Regex("""[?&]v=([A-Za-z0-9_-]{6,})""").find(s)?.let { return it.groupValues[1] }
        Regex("""youtu\.be/([A-Za-z0-9_-]{6,})""").find(s)?.let { return it.groupValues[1] }
        Regex("""/embed/([A-Za-z0-9_-]{6,})""").find(s)?.let { return it.groupValues[1] }
        return s.substringAfterLast('/')
    }

    fun open(ctx: Context, raw: String) {
        val id = videoId(raw)
        val attempts = listOf(
            Intent(Intent.ACTION_VIEW, Uri.parse("vnd.youtube:$id")),
            Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/watch?v=$id")).setPackage("com.amazon.firetv.youtube"),
            Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/watch?v=$id")).setPackage("com.google.android.youtube.tv"),
            Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/watch?v=$id")),
        )
        for (i in attempts) {
            try {
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                ctx.startActivity(i)
                return
            } catch (_: ActivityNotFoundException) { }
        }
        Toast.makeText(ctx, "Aucune appli YouTube trouvée sur ce Fire TV", Toast.LENGTH_SHORT).show()
    }
}
