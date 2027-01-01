package io.lucarne.tv.ui

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/** Les moments que la grille du Guide sait montrer : maintenant, ce soir, puis chaque jour et chaque soirée des trois jours suivants. */
object GuideJours {
    /** [debut] en secondes, 0 : maintenant. */
    data class Moment(val nom: String, val debut: Long, val minutes: Int)
    const val SOIR = 20; const val MATIN = 8

    fun liste(now: Long): List<Moment> {
        fun a(jour: Int, heure: Int) = Calendar.getInstance().apply { timeInMillis = now * 1000; add(Calendar.DAY_OF_YEAR, jour); set(Calendar.HOUR_OF_DAY, heure); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis / 1000
        val l = arrayListOf(Moment("Maintenant", 0, 6 * 60))
        if (now < a(0, SOIR) - 1800) l += Moment("Ce soir", a(0, SOIR), 6 * 60)
        for (j in 1..3) {
            val nom = if (j == 1) "Demain" else SimpleDateFormat("EEEE", Locale.FRANCE).format(java.util.Date(a(j, 12) * 1000)).replaceFirstChar { it.uppercase() }
            l += Moment(nom, a(j, MATIN), 12 * 60); l += Moment("$nom soir", a(j, SOIR), 6 * 60)
        }
        return l
    }
}
