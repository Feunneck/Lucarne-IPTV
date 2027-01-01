package io.lucarne.tv.ui

import android.content.Context

/** Ouvre une bande-annonce YouTube dans le navigateur. */
object Trailer {
    fun videoId(raw: String): String { val s = raw.trim()
        for (r in listOf("""[?&]v=([A-Za-z0-9_-]{6,})""", """youtu\.be/([A-Za-z0-9_-]{6,})""", """/embed/([A-Za-z0-9_-]{6,})""")) Regex(r).find(s)?.let { return it.groupValues[1] }
        return s.substringAfterLast('/') }
    fun open(ctx: Context, raw: String) = videoId(raw).let { if (Regex("[A-Za-z0-9_-]{6,20}").matches(it)) io.lucarne.tv.bureau.ouvrirPage("https://www.youtube.com/watch?v=$it") }
}
