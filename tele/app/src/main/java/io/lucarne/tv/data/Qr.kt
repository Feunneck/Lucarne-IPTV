package io.lucarne.tv.data

/** Un QR code pour une adresse courte (octets, correction L, versions 1 à 10), sans bibliothèque. Rend la grille : vrai = noir. */
object Qr {
    private val DONNEES = intArrayOf(19, 34, 55, 80, 108, 136, 156, 194, 232, 274)
    private val CORRECTION = intArrayOf(7, 10, 15, 20, 26, 18, 20, 24, 30, 18)
    private val BLOCS = intArrayOf(1, 1, 1, 1, 1, 2, 2, 2, 2, 4)
    private val REPERES = arrayOf(intArrayOf(), intArrayOf(6, 18), intArrayOf(6, 22), intArrayOf(6, 26), intArrayOf(6, 30), intArrayOf(6, 34), intArrayOf(6, 22, 38), intArrayOf(6, 24, 42), intArrayOf(6, 26, 46), intArrayOf(6, 28, 50))
    private val EXP = IntArray(512); private val LOG = IntArray(256)
    init { var x = 1; for (i in 0 until 255) { EXP[i] = x; LOG[x] = i; x = x shl 1; if (x > 255) x = x xor 0x11d }; for (i in 255 until 512) EXP[i] = EXP[i - 255] }
    private fun fois(a: Int, b: Int) = if (a == 0 || b == 0) 0 else EXP[LOG[a] + LOG[b]]
    private fun correction(d: IntArray, n: Int): IntArray {
        var g = intArrayOf(1); for (i in 0 until n) { val r = IntArray(g.size + 1); for (j in g.indices) { r[j] = r[j] xor g[j]; r[j + 1] = r[j + 1] xor fois(g[j], EXP[i]) }; g = r }
        val r = d.copyOf(d.size + n); for (i in d.indices) { val c = r[i]; if (c != 0) for (j in g.indices) r[i + j] = r[i + j] xor fois(g[j], c) }; return r.copyOfRange(d.size, d.size + n)
    }

    fun coder(t: String): Array<BooleanArray>? {
        val o = t.toByteArray(); val v = DONNEES.indices.firstOrNull { o.size + (if (it >= 9) 3 else 2) <= DONNEES[it] } ?: return null
        val bits = ArrayList<Int>(); fun mettre(x: Int, n: Int) { for (i in n - 1 downTo 0) bits += x shr i and 1 }
        mettre(4, 4); mettre(o.size, if (v >= 9) 16 else 8); o.forEach { mettre(it.toInt() and 255, 8) }
        val cap = DONNEES[v] * 8; repeat(minOf(4, cap - bits.size)) { bits += 0 }; while (bits.size % 8 != 0) bits += 0; var bourre = 0xEC; while (bits.size < cap) { mettre(bourre, 8); bourre = bourre xor 0xFD }
        val d = IntArray(DONNEES[v]) { i -> (0 until 8).fold(0) { a, b -> a shl 1 or bits[i * 8 + b] } }
        val nb = BLOCS[v]; val court = d.size / nb; val longs = d.size % nb; var p = 0
        val blocs = List(nb) { i -> val n = court + if (i >= nb - longs) 1 else 0; d.copyOfRange(p, p + n).also { p += n } }; val corr = blocs.map { correction(it, CORRECTION[v]) }
        val suite = ArrayList<Int>(); for (i in 0..court) blocs.forEach { if (i < it.size) suite += it[i] }; for (i in 0 until CORRECTION[v]) corr.forEach { suite += it[i] }

        val n = 21 + 4 * v; val m = Array(n) { BooleanArray(n) }; val pris = Array(n) { BooleanArray(n) }
        fun poser(x: Int, y: Int, b: Boolean) { if (x in 0 until n && y in 0 until n) { m[y][x] = b; pris[y][x] = true } }
        for ((cx, cy) in listOf(3 to 3, n - 4 to 3, 3 to n - 4)) for (dy in -4..4) for (dx in -4..4) { val k = maxOf(Math.abs(dx), Math.abs(dy)); poser(cx + dx, cy + dy, k != 2 && k != 4) }
        val r = REPERES[v]; for (a in r) for (b in r) if (!pris[b][a]) for (dy in -2..2) for (dx in -2..2) poser(a + dx, b + dy, maxOf(Math.abs(dx), Math.abs(dy)) != 1)
        for (i in 8 until n - 8) { poser(i, 6, i % 2 == 0); poser(6, i, i % 2 == 0) }
        fun format(masque: Int) { val x = 1 shl 3 or masque; var q = x; repeat(10) { q = q shl 1 xor (q ushr 9) * 0x537 }; val b = (x shl 10 or q) xor 0x5412; fun f(i: Int) = b ushr i and 1 == 1
            for (i in 0..5) poser(8, i, f(i)); poser(8, 7, f(6)); poser(8, 8, f(7)); poser(7, 8, f(8)); for (i in 9..14) poser(14 - i, 8, f(i)); for (i in 0..7) poser(n - 1 - i, 8, f(i)); for (i in 8..14) poser(8, n - 15 + i, f(i)); poser(8, n - 8, true) }
        format(0)
        if (v >= 6) { val x = v + 1; var q = x; repeat(12) { q = q shl 1 xor (q ushr 11) * 0x1F25 }; val b = x shl 12 or q; for (i in 0 until 18) { val s = b ushr i and 1 == 1; val a = n - 11 + i % 3; poser(a, i / 3, s); poser(i / 3, a, s) } }
        var i = 0; var x = n - 1; while (x >= 1) { if (x == 6) x = 5; for (k in 0 until n) for (j in 0..1) { val cx = x - j; val y = if ((x + 1) and 2 == 0) n - 1 - k else k; if (!pris[y][cx]) { m[y][cx] = i < suite.size * 8 && suite[i / 8] ushr (7 - i % 8) and 1 == 1; i++ } }; x -= 2 }
        fun masque(k: Int, x: Int, y: Int) = when (k) { 0 -> (x + y) % 2; 1 -> y % 2; 2 -> x % 3; 3 -> (x + y) % 3; 4 -> (x / 3 + y / 2) % 2; 5 -> x * y % 2 + x * y % 3; 6 -> (x * y % 2 + x * y % 3) % 2; else -> ((x + y) % 2 + x * y % 3) % 2 } == 0
        fun appliquer(k: Int) { for (y in 0 until n) for (x2 in 0 until n) if (!pris[y][x2] && masque(k, x2, y)) m[y][x2] = !m[y][x2] }
        fun gene(): Int { var s = 0
            for (sens in 0..1) for (a in 0 until n) { var suiteN = 0; var avant = false; var l = 0; for (b in 0 until n) { val c = if (sens == 0) m[a][b] else m[b][a]; if (b > 0 && c == avant) { suiteN++; if (suiteN == 5) s += 3 else if (suiteN > 5) s++ } else suiteN = 1; avant = c; l = (l shl 1 or if (c) 1 else 0) and 0x7ff; if (b >= 10 && (l == 0x5d0 || l == 0x05d)) s += 40 } }
            for (y in 0 until n - 1) for (x2 in 0 until n - 1) if (m[y][x2] == m[y][x2 + 1] && m[y][x2] == m[y + 1][x2] && m[y][x2] == m[y + 1][x2 + 1]) s += 3
            return s + Math.abs(m.sumOf { l -> l.count { it } } * 20 - n * n * 10) / (n * n) * 10 }
        val k = (0..7).minBy { appliquer(it); format(it); val g = gene(); appliquer(it); g }; appliquer(k); format(k); return m
    }
}
