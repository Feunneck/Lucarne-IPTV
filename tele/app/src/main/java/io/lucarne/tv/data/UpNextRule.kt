package io.lucarne.tv.data

/**
 * Carte « Épisode suivant » avant la fin du fichier.
 * - montrée quand il reste 30 s ou moins de la durée réelle du fichier ;
 * - durée inconnue (flux sans durée, valeur négative) ou épisode d'une minute ou moins : pas de carte avant la fin
 *   (celle de la fin du fichier, STATE_ENDED, reste inchangée) ;
 * - position au-delà de la durée (durée fausse) : pas de carte.
 * Partie pure, testée (UpNextRuleTest).
 */
object UpNextRule {
    const val BEFORE_END_MS = 30_000L
    const val MIN_DURATION_MS = 60_000L

    fun show(durationMs: Long, positionMs: Long): Boolean =
        durationMs > MIN_DURATION_MS && positionMs in 0..durationMs && durationMs - positionMs <= BEFORE_END_MS

    /** Retour en arrière avant le seuil : la carte montrée avant la fin se cache. */
    fun backBefore(durationMs: Long, positionMs: Long): Boolean =
        durationMs > 0 && positionMs >= 0 && durationMs - positionMs > BEFORE_END_MS
}
