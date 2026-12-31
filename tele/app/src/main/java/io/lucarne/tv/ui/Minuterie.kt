package io.lucarne.tv.ui

import kotlinx.coroutines.flow.MutableStateFlow

/** Arrêt programmé de la lecture (« Minuterie ») : gardé hors du lecteur, il survit au zapping et au passage à l'épisode suivant. */
object Minuterie {
    /** Heure de l'arrêt (ms), 0 : aucun. */
    val fin = MutableStateFlow(0L)
    val CHOIX = listOf(15, 30, 60, 90)
    fun dans(minutes: Int, now: Long = System.currentTimeMillis()) { fin.value = now + minutes * 60_000L }
    fun annuler() { fin.value = 0L }
    /** Temps restant ; null sans arrêt prévu, ou si l'heure est passée pendant que rien ne jouait. */
    fun reste(fin: Long, now: Long = System.currentTimeMillis()): Long? = (fin - now).takeIf { fin > 0 && it > 0 }
}
