package io.lucarne.tv.data

data class Account(val host: String, val user: String, val pass: String, val name: String = "") {
    val base: String get() = host.trimEnd('/')
    val key: String get() = "$base|$user"
    val label: String get() = name.ifBlank { user }
}

/** Entrée « Reprendre la lecture ». key = "vod:ID" ou "ep:SERIESID:EPID" */
data class ContinueEntry(
    val key: String, val positionMs: Long, val durationMs: Long, val updated: Long,
    val title: String = "", val image: String? = null, val subtitle: String = "",
    val next: Boolean = false,   // épisode suivant pas encore commencé
) {
    val progress: Float get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
}

data class Category(val id: String, val name: String)

data class LiveChannel(
    val id: Int,
    val num: Int,
    val name: String,
    val icon: String?,
    val epgId: String?,
    val categoryId: String,
    val hasArchive: Boolean,
    /** Date d'ajout chez le fournisseur (secondes) : « Récemment ajoutées » du Direct. 0 si inconnue. */
    val added: Long = 0L,
)

data class VodItem(
    val id: Int,
    val name: String,
    val icon: String?,
    val ext: String,
    val rating: String?,
    val categoryId: String,
    val added: Long,
    val trailer: String? = null,   // certains panels le donnent déjà dans la liste
    val tmdb: Int = 0,             // identifiant TMDB donné par le fournisseur (0 : inconnu)
    /** Année donnée à part du nom. */
    val year: Int? = null,
)

data class VodInfo(
    val plot: String?,
    val cast: String?,
    val director: String?,
    val genre: String?,
    val releaseDate: String?,
    val duration: String?,
    val backdrop: String?,
    val trailer: String?,   // id ou URL YouTube (champ youtube_trailer)
    /** Affiche de la fiche (movie_image / cover_big) : repli quand la liste des films n'en donne pas. */
    val poster: String? = null,
)

data class SeriesItem(
    val id: Int,
    val name: String,
    val cover: String?,
    val plot: String?,
    val rating: String?,
    val categoryId: String,
    val releaseDate: String?,
    val lastModified: Long,
    val tmdb: Int = 0,             // identifiant TMDB donné par le fournisseur (0 : inconnu)
)

data class Episode(
    val id: Int,
    val title: String,
    val season: Int,
    val number: Int,
    val ext: String,
    val image: String?,
    val plot: String?,
    val duration: String?,
)

data class SeriesInfo(
    val plot: String?,
    val cast: String?,
    val genre: String?,
    val backdrop: String?,
    val trailer: String?,
    val seasons: Map<Int, List<Episode>>,
)

data class EpgEntry(
    val title: String,
    val description: String,
    val start: Long,  // epoch seconds
    val stop: Long,
    val hasArchive: Boolean = false,
    /** Identifiant du fournisseur (sert à départager deux versions d'une même émission, voir [EpgClean]). */
    val id: Long = 0,
)

object EpgClean {
    /** Même titre à une heure d'écart (± 5 min), venant de deux séries d'identifiants : on garde la plus récente. */
    fun dedupe(list: List<EpgEntry>): List<EpgEntry> {
        if (list.size < 2) return list
        val drop = HashSet<EpgEntry>()
        val byTitle = list.filter { it.id > 0 }.groupBy { Search.norm(it.title) }
        for ((_, same) in byTitle) {
            if (same.size < 2) continue
            for (a in same) for (b in same) {
                if (a === b || a.id >= b.id) continue                       // a = la plus ancienne des deux
                // une heure d'écart ET des identifiants de séries différentes (une correction du fournisseur est loin dans la
                // numérotation : ~1 million ici) ; les vraies rediffusions d'un même guide ont des identifiants proches
                // (« Petits plats en équilibre » à 12:55 et 13:50 sur TF1 reste)
                if (kotlin.math.abs(kotlin.math.abs(a.start - b.start) - 3600) <= 300 && b.id - a.id > 10_000) drop += a
            }
        }
        return if (drop.isEmpty()) list else list.filter { it !in drop }
    }
}

data class UserInfo(val status: String, val expDate: Long?, val maxConnections: String?, val activeConnections: String?)

object FinDeTitre {
    /** Terminé au-delà de 94 %, la même règle que sur l'iPhone : le générique compte comme vu. */
    fun atteinte(positionMs: Long, durationMs: Long): Boolean = durationMs > 0 && positionMs.toDouble() / durationMs > 0.94
    /** En dessous d'une demi-minute, c'était un coup d'œil, pas une vraie lecture. */
    const val COUP_D_OEIL = 30_000L
}
