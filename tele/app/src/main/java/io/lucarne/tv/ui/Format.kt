package io.lucarne.tv.ui

import io.lucarne.tv.data.nombre
import io.lucarne.tv.data.EpgEntry
import java.text.SimpleDateFormat
import java.util.*

private val hm = SimpleDateFormat("HH:mm", Locale.FRANCE)
private val dmy = SimpleDateFormat("dd/MM/yyyy", Locale.FRANCE)

fun hhmm(epochSec: Long): String = hm.format(Date(epochSec * 1000))
fun dateFr(epochSec: Long): String = dmy.format(Date(epochSec * 1000))
private val dLong = SimpleDateFormat("d MMM yyyy", Locale.FRANCE)
fun dateLongFr(epochSec: Long): String = dLong.format(Date(epochSec * 1000))

fun List<EpgEntry>.nowEntry(): EpgEntry? {
    val now = System.currentTimeMillis() / 1000
    // chevauchement dans le guide du fournisseur : l'émission commencée le plus récemment fait foi (comme dans la grille)
    return filter { now in it.start until it.stop }.maxByOrNull { it.start }
}
fun List<EpgEntry>.nextEntry(): EpgEntry? {
    val now = System.currentTimeMillis() / 1000
    return filter { it.start > now }.minByOrNull { it.start }
}
fun EpgEntry.progress(): Float {
    val now = System.currentTimeMillis() / 1000
    val len = (stop - start).coerceAtLeast(1)
    return ((now - start).toFloat() / len).coerceIn(0f, 1f)
}

fun msToClock(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    val h = s / 3600; val m = (s % 3600) / 60; val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%02d:%02d".format(m, sec)
}

/** « 6.813 » → « 6,8 » ; « 7 » → « 7,0 ». */
fun fmtRating(r: String): String = r.replace(',', '.').nombre()?.let { String.format(Locale.FRANCE, "%.1f", it) } ?: r

/** « 850 Mo », « 2,4 Go ». */
fun fmtSize(bytes: Long): String = if (bytes < 1_000_000_000) "${maxOf(1, bytes / 1_000_000)} Mo" else String.format(java.util.Locale.FRANCE, "%.1f Go", bytes / 1e9)
