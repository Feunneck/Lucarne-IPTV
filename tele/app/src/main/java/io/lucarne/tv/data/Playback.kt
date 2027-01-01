package io.lucarne.tv.data

/** Nombre de lecteurs ouverts : aucune mise à jour du catalogue pendant une lecture. */
object Playback { @Volatile var active = 0 }
