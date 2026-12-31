package io.lucarne.tv.v2

/** Un titre affichable : identifiant stable (clé de liste), jamais l'objet du catalogue (état immuable, comparable). */
@androidx.compose.runtime.Immutable
data class Item(
    val id: String, val title: String, val sub: String? = null, val image: String? = null,
    val progress: Float? = null, val badge: String? = null, val overview: String? = null, val rank: Int? = null, val logo: String? = null,
    /** Match de Sport : couleur (ARGB) de la compétition, écussons, noms, score ou heure ; remplace l'image de la carte. */
    val tint: Int? = null, val crestA: String? = null, val crestB: String? = null, val nameA: String? = null, val nameB: String? = null,
    val score: String? = null, val live: Boolean = false,
    /** Match de Sport : compétition et chaîne (tableau du haut). */
    val comp: String? = null, val chan: String? = null,
    /** Coup d'envoi (s, epoch) et durée du match en minutes (barre de progression en direct). */
    val at: Long? = null, val span: Int? = null,
    val caption: String? = null,
    /** Image du grand fond si elle diffère de celle de la tuile (plus grande, ou fond pour une tuile sans image). */
    val backdrop: String? = null,
)

enum class Shape { WIDE, POSTER, MATCH, /** « À la une » : le grand tableau et ses boutons. */ UNE }

/** Une rangée de l'Accueil (`play` : OK lance la lecture au lieu d'ouvrir la fiche). `id` unique entre rangées ; les clés d'items sont préfixées par la rangée (un titre peut figurer dans plusieurs). */
@androidx.compose.runtime.Immutable
data class Rail(val id: String, val title: String, val shape: Shape, val items: List<Item>, val play: Boolean = false)
