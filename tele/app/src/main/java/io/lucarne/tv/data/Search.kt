package io.lucarne.tv.data

import java.text.Normalizer

data class SearchResult(
    val live: List<LiveGroup> = emptyList(), val liveTotal: Int = 0,
    val vod: List<VodGroup> = emptyList(), val vodTotal: Int = 0,
    val series: List<SeriesGroup> = emptyList(), val seriesTotal: Int = 0,
    /** Résultats trouvés malgré une faute de frappe (« titanik » → Titanic) : l'écran le signale. */
    val fuzzy: Boolean = false,
) {
    val total: Int get() = liveTotal + vodTotal + seriesTotal
    val isEmpty: Boolean get() = total == 0
}

object Search {
    /** Minuscules, sans accents ni ponctuation, dans toutes les écritures. Passe sur tout le catalogue : une seule lecture, sans expression. */
    fun norm(s: String): String = fold(s, keepPlus = false)
    internal fun fold(s: String, keepPlus: Boolean): String {
        var ascii = true
        for (c in s) if (c.code >= 128) { ascii = false; break }
        val t = if (ascii) s else Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD)
        val o = StringBuilder(t.length); var gap = false
        var i = 0
        while (i < t.length) {
            val cp = t.codePointAt(i); val n = Character.charCount(cp); i += n
            val keep = if (cp < 128) cp in 97..122 || cp in 48..57 || cp in 65..90 || keepPlus && cp == 43
                else when (Character.getType(cp).toByte()) {
                    Character.NON_SPACING_MARK, Character.ENCLOSING_MARK, Character.COMBINING_SPACING_MARK -> continue
                    Character.UPPERCASE_LETTER, Character.LOWERCASE_LETTER, Character.TITLECASE_LETTER, Character.MODIFIER_LETTER, Character.OTHER_LETTER,
                    Character.DECIMAL_DIGIT_NUMBER, Character.LETTER_NUMBER, Character.OTHER_NUMBER -> true
                    else -> false }
            if (!keep) { gap = true; continue }
            if (gap && o.isNotEmpty()) o.append(' ')
            gap = false
            if (ascii && cp in 65..90) o.append((cp + 32).toChar()) else o.appendCodePoint(cp)
        }
        return o.toString()
    }

    /**
     * Chaque mot tapé doit être le DÉBUT d'un mot du titre (« eric » trouve « Éric » mais pas « America »).
     * Tri : titre qui commence par la recherche, puis le reste ;
     * à égalité `prefer` (chaînes françaises d'abord), puis le plus court pour un début exact, sinon l'ordre de la liste (les plus récents).
     */
    fun <T> find(index: List<Pair<String, T>>, words: List<String>, limit: Int = 60, prefer: (T) -> Boolean = { true }): Pair<List<T>, Int> {
        val joined = words.joinToString(" ")
        val spaced = Array(words.size) { " " + words[it] }
        val jStart = "$joined "
        var keys = LongArray(256); var n = 0
        for (i in index.indices) {
            val t = index[i].first
            var ok = true
            for (k in words.indices) if (!t.startsWith(words[k]) && !t.contains(spaced[k])) { ok = false; break }
            if (!ok) continue
            val rank = when {
                t == joined || t.startsWith(jStart) -> 0        // « star » → « Star », « Star Wars »
                t.startsWith(joined) -> 1                        // « Stardust »
                else -> 2
            }
            val pref = if (prefer(index[i].second)) 0 else 1
            // clé de tri : rang, préférence, longueur du titre, puis position (tri d'entiers, sans comparateur)
            if (n == keys.size) keys = keys.copyOf(n * 2)
            keys[n++] = ((rank * 2L + pref) shl 40) or ((if (rank == 0) minOf(t.length, 0xFFFF).toLong() else 0L) shl 24) or i.toLong()
        }
        val sorted = keys.copyOf(n).also { it.sort() }
        val out = ArrayList<T>(minOf(limit, n))
        for (j in 0 until minOf(limit, n)) out += index[(sorted[j] and 0xFFFFFF).toInt()].second
        return out to n
    }

    /**
     * Tolérance aux fautes de frappe : un mot tapé de 4 à 7 lettres peut avoir 1 faute, 2 au-delà ; il est
     * comparé au début de chaque mot du titre (« titanik » → « titanic », « academi » → « academy »). Les mots de moins de
     * 4 lettres doivent être exacts. Utilisé seulement quand la recherche exacte trouve peu de chose.
     */
    fun <T> findFuzzy(index: List<Pair<String, T>>, words: List<String>, limit: Int = 20, prefer: (T) -> Boolean = { true },
                      /** mots de chaque titre, découpés une fois pour toutes (sinon découpés ici à chaque recherche) */
                      split: List<List<String>>? = null): Pair<List<T>, Int> {
        val hits = ArrayList<Pair<Pair<String, T>, Int>>()   // (entrée, nombre de fautes)
        for ((i, entry) in index.withIndex()) {
            val tw = split?.get(i) ?: entry.first.split(' ')
            var cost = 0
            var ok = true
            for (w in words) {
                val c = wordCost(w, tw)
                if (c < 0) { ok = false; break }
                cost += c
            }
            if (ok && cost > 0) hits += entry to cost
        }
        val sorted = hits.sortedWith(compareBy({ it.second }, { if (prefer(it.first.second)) 0 else 1 }))
        return sorted.take(limit).map { it.first.second } to hits.size
    }

    /** Fautes pour que [w] commence un des mots [tw] : 0 exact, 1-2 approchant, -1 non trouvé. */
    fun wordCost(w: String, tw: List<String>): Int {
        if (tw.any { it.startsWith(w) }) return 0
        val max = when { w.length < 4 -> return -1; w.length <= 7 -> 1; else -> 2 }
        var best = -1
        for (t in tw) {
            if (t.length + max < w.length) continue
            // le début du mot du titre, à la longueur tapée (± les fautes permises)
            for (len in (w.length - max)..(w.length + max)) {
                if (len < 1 || len > t.length) continue
                val d = distance(w, t, len, max)
                if (d in 0..max && (best < 0 || d < best)) best = d
            }
            if (best == 1) break
        }
        return best
    }

    /** Distance d'édition entre [a] et les [len] premiers caractères de [b], arrêtée dès qu'elle dépasse [max] (-1). */
    private fun distance(a: String, b: String, len: Int, max: Int): Int {
        var prev = IntArray(len + 1) { it }
        var cur = IntArray(len + 1)
        for (i in 1..a.length) {
            cur[0] = i
            var rowMin = cur[0]
            for (j in 1..len) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + cost)
                if (cur[j] < rowMin) rowMin = cur[j]
            }
            if (rowMin > max) return -1
            val t = prev; prev = cur; cur = t
        }
        return prev[len].takeIf { it <= max } ?: -1
    }
}
