package io.lucarne.menu

import androidx.annotation.DrawableRes

/** Les six lumières de la lucarne. */
enum class Ciel(@DrawableRes val haut: Int, @DrawableRes val plein: Int) {
    NUIT(R.drawable.ciel_nuit, R.drawable.veille_nuit), AUBE(R.drawable.ciel_aube, R.drawable.veille_aube), JOUR(R.drawable.ciel_jour, R.drawable.veille_jour),
    SOIR(R.drawable.ciel_soir, R.drawable.veille_soir), PLUIE(R.drawable.ciel_pluie, R.drawable.veille_pluie), NEIGE(R.drawable.ciel_neige, R.drawable.veille_neige);

    companion object {
        /** [minute] de la journée ; [lever] et [coucher] aussi. La pluie et la neige l'emportent, sauf en plein jour où leur image est nocturne. */
        fun choisir(minute: Int, lever: Int, coucher: Int, code: Int?): Ciel {
            val lumiere = when (minute) {
                in (lever - 45)..(lever + 50) -> AUBE
                in (coucher - 50)..(coucher + 40) -> SOIR
                in lever..coucher -> JOUR
                else -> NUIT
            }
            return when {
                lumiere == JOUR || code == null -> lumiere
                Temps.neige(code) -> NEIGE
                Temps.pluie(code) -> PLUIE
                else -> lumiere
            }
        }
    }
}

/** Codes météo de l'OMM, comme les donne Open-Meteo. */
object Temps {
    fun neige(c: Int) = c in 71..77 || c == 85 || c == 86
    fun pluie(c: Int) = c in 51..67 || c in 80..82 || c in 95..99
    fun nuage(c: Int) = c == 3 || c == 45 || c == 48
    fun mot(c: Int) = when { neige(c) -> "neige"; c >= 95 -> "orage"; pluie(c) -> "pluie"; c == 45 || c == 48 -> "brouillard"; nuage(c) -> "nuages"; c == 0 -> "ciel clair"; else -> "éclaircies" }
}
