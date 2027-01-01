package io.lucarne.tv.data

/** Décale toutes les heures d'un fichier SRT ; une réplique qui commencerait avant zéro démarre à zéro. */
object SrtShift {
    private val TIME = Regex("""(\d{1,2}):(\d{2}):(\d{2})[,.](\d{3})""")
    fun shift(srt: String, ms: Long): String = srt.lineSequence().joinToString("\n") { l ->
        if ("-->" !in l) l else TIME.replace(l) { m ->
            val (h, mi, s, x) = m.destructured
            val t = (((h.toLong() * 60 + mi.toLong()) * 60 + s.toLong()) * 1000 + x.toLong() + ms).coerceAtLeast(0)
            String.format(java.util.Locale.ROOT, "%02d:%02d:%02d,%03d", t / 3_600_000, t / 60_000 % 60, t / 1000 % 60, t % 1000)
        }
    }
}
