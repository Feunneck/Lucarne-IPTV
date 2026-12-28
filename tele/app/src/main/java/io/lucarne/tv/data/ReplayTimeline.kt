package io.lucarne.tv.data

class ReplayTimeline(val progStartSec: Long, val announcedMin: Int) {
    data class Seg(val baseSec: Long, val lenMin: Int) { val endSec get() = baseSec + lenMin * 60L }

    /** Tranches de la liste de lecture, dans l'ordre (index = index dans la liste du lecteur). */
    val segs = ArrayList<Seg>()

    val announcedEndSec get() = progStartSec + announcedMin * 60L

    /** Liste de départ (ou relance) : une tranche qui contient [atSec]. */
    fun startAt(atSec: Long, nowSec: Long): Seg {
        segs.clear()
        val base = floorMin(minOf(atSec, nowSec - LIVE_GAP_SEC))
        val end = if (announcedEndSec - base >= 5 * 60) announcedEndSec else base + NEXT_MIN * 60L
        val seg = Seg(base, ((end - base + 59) / 60).toInt())
        segs += seg
        return seg
    }

    /** Tranche à ajouter après la dernière, ou null si elle commencerait au direct (rien d'enregistré encore). */
    fun next(nowSec: Long): Seg? {
        val last = segs.lastOrNull() ?: return null
        if (last.endSec > nowSec - LIVE_GAP_SEC) return null
        return Seg(last.endSec, NEXT_MIN).also { segs += it }
    }

    /** Heure absolue (s) de la position du lecteur. */
    fun absSec(index: Int, posMs: Long): Long = (segs.getOrNull(index)?.baseSec ?: progStartSec) + posMs / 1000
    fun absMs(index: Int, posMs: Long): Long = (segs.getOrNull(index)?.baseSec ?: progStartSec) * 1000 + posMs

    /** Tranche et position (ms) dans la tranche pour l'heure absolue [absMs], ou null si elle n'est pas dans la liste. */
    fun locate(absMs: Long): Pair<Int, Long>? {
        for ((i, s) in segs.withIndex()) if (absMs >= s.baseSec * 1000 && absMs < s.endSec * 1000) return i to (absMs - s.baseSec * 1000)
        return null
    }

    companion object {
        /** Marge demandée après la fin annoncée (le serveur accepte n'importe quelle durée en minutes). */
        const val MARGIN_MIN = 30
        const val NEXT_MIN = 30
        /** Pas de tranche qui commence à moins de 2 min du direct : elle ne serait pas encore enregistrée. */
        const val LIVE_GAP_SEC = 120L
        fun floorMin(sec: Long) = sec - Math.floorMod(sec, 60L)

        fun shownDurationMs(posMs: Long, announcedMs: Long): Long = if (posMs < announcedMs) announcedMs else posMs + 60_000L
    }
}
