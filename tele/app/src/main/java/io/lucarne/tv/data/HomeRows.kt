package io.lucarne.tv.data

object HomeRows {
    enum class Row(val code: String, val label: String, val seeAll: Boolean) {
        RESUME("R", "Reprendre", false),
        NEW_EPISODES("N", "Nouveaux épisodes", false),
        UPCOMING("V", "À venir", false),
        TRENDING("T", "Top 10 de la semaine", true),
        FILMS("F", "Nouveaux films", true),
        SERIES("S", "Nouvelles séries", true),
        CHANNELS("C", "Tes chaînes favorites", false),
        SPORT("P", "Sport du jour", false),
        LIST("L", "Ma liste", false),
        BEST_FILMS("B", "Films les mieux notés", false),
        BEST_SERIES("D", "Séries les mieux notées", false),
        SHELVES("G", "Rayons de films", false),
    }
    data class Entry(val row: Row, val shown: Boolean)

    /** « À la une » est toujours en tête, puis ce qu'on regarde et les films et séries ; les chaînes favorites et le sport ensuite. */
    const val DEFAULT = "R,N,V,L,T,F,S,C,P,B,D,G"
    /** Anciens ordres par défaut : encore enregistrés tels quels chez qui n'a jamais rien changé, ils passent au nouveau. */
    val OLD_DEFAULTS = setOf("R,C,P,N,V,L,T,F,S,B,D,G", "R,F,N,V,T,S,C", "R,N,V,T,F,S,C", "R,N,T,F,S,C", "F,R,N,V,T,S,C")

    fun byCode(c: String): Row? = Row.entries.firstOrNull { it.code == c }

    /** Lecture tolérante : codes inconnus ignorés, doublons retirés, rangées absentes ajoutées à la fin (affichées). */
    fun parse(s: String?): List<Entry> {
        val out = ArrayList<Entry>()
        for (t in (s ?: DEFAULT).split(',').map { it.trim() }.filter { it.isNotEmpty() }) {
            val hidden = t.startsWith("-")
            val r = byCode(t.removePrefix("-")) ?: continue
            if (out.none { it.row == r }) out += Entry(r, !hidden)
        }
        for (r in Row.entries) if (out.none { it.row == r }) {
            // rangée ajoutée après coup (« À venir ») : juste après « Nouveaux épisodes » plutôt qu'au bout de l'accueil
            val at = if (r == Row.UPCOMING) out.indexOfFirst { it.row == Row.NEW_EPISODES }.let { if (it < 0) out.size else it + 1 } else out.size
            out.add(at, Entry(r, true))
        }
        return out
    }

    fun encode(l: List<Entry>): String = l.joinToString(",") { (if (it.shown) "" else "-") + it.row.code }

    fun toggle(l: List<Entry>, r: Row): List<Entry> = l.map { if (it.row == r) it.copy(shown = !it.shown) else it }

    /** Déplace [r] de [delta] places (bornes respectées). */
    fun move(l: List<Entry>, r: Row, delta: Int): List<Entry> {
        val i = l.indexOfFirst { it.row == r }; if (i < 0) return l
        val j = (i + delta).coerceIn(0, l.lastIndex); if (i == j) return l
        val m = l.toMutableList(); val e = m.removeAt(i); m.add(j, e); return m
    }

    fun first(l: List<Entry>, r: Row): List<Entry> = move(l, r, -l.size)
}
