package io.lucarne.tv.ui

import io.lucarne.tv.data.nombre
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import io.lucarne.tv.data.Repository

/* Petites fonctions partagées (ex-AccueilScreen et Showcase, supprimés : anciens écrans plus utilisés). */

/** Année entre parenthèses dans le nom du fournisseur (« Titre (2024) »), pour la 2e ligne sous l'affiche. */
private val RX_YEAR = Regex("""\((19|20)\d{2}\)""")
fun yearOf(name: String): String? = if ('(' !in name) null else RX_YEAR.find(name)?.value?.trim('(', ')')

/** Note mise en avant seulement si elle sert le titre : à partir de 5,0 sur 10 (un « ★ 4,0 » en vedette le dessert). */
fun usefulRating(r: String): String? = r.replace(',', '.').nombre()?.takeIf { it >= 5.0 }?.let { ratingChip(r) }

/** Formate un nombre (« 12 573 »). */
fun fmtCount(n: Int): String = if (n >= 1000) "%,d".format(n).replace(',', ' ') else n.toString()

/**
 * Défilement vertical d'une page de rangées : rien si l'élément au focus est entièrement visible avec ses marges, sinon le
 * plus petit déplacement qui le montre avec [lead] au-dessus (le titre de sa rangée) et [trail] au-dessous (marge du bas).
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
class RowsBringIntoView(private val lead: Float, private val trail: Float,
                        private val page: androidx.compose.foundation.ScrollState? = null, private val heroPx: Float = 0f) : androidx.compose.foundation.gestures.BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val top = offset - lead; val bottom = offset + size + trail
        val d = when {
            top >= 0f && bottom <= containerSize -> 0f
            top < 0f -> top
            else -> bottom - containerSize
        }
        return if (page == null || heroPx <= 0f) d else snapHero(d, page.value.toFloat(), offset, heroPx)
    }

    companion object {
        fun snapHero(d: Float, scroll: Float, offset: Float, heroPx: Float): Float {
            val target = scroll + d
            if (target <= 0.5f || target >= heroPx - 0.5f) return d
            // un élément sous la vedette (les rangées) : vedette entièrement sortie ; un élément de la vedette : page tout en haut
            return if (scroll + offset >= heroPx - 0.5f) heroPx - scroll else -scroll
        }
    }
}

/** Touche Menu (≡) de la télécommande : changer de vue (comme dans le Direct). */
fun Modifier.menuKey(action: () -> Unit): Modifier = this.onPreviewKeyEvent { ev ->
    if (ev.nativeKeyEvent.keyCode == android.view.KeyEvent.KEYCODE_MENU && ev.type == androidx.compose.ui.input.key.KeyEventType.KeyUp) { action(); true } else false
}

/** Premier genre TMDB d'un titre (lu dans le cache disque de TMDB, après un court délai). */
@Composable
fun rememberGenre(repo: Repository, catalog: Repository.Catalog, kind: String, id: Int): String? {
    if (Gpu.sobre) return null   // une demande et une recomposition par carte : trop pour un petit boîtier, le genre reste dans la fiche
    var g by remember(kind, id) { mutableStateOf<String?>(null) }
    LoadEffect(kind, id) {
        pause(200)
        val tmdbId = if (kind == "vod") catalog.vodById[id]?.tmdb ?: 0 else catalog.seriesById[id]?.tmdb ?: 0
        if (tmdbId > 0) g = runCatching { repo.tmdb?.details(if (kind == "vod") "movie" else "tv", tmdbId)?.genres?.firstOrNull()?.let(::shortGenre) }.getOrNull()
    }
    return g
}

fun shortGenre(g: String): String = when (g) {
    "Science-Fiction", "Science-Fiction & Fantastique", "Sci-Fi & Fantasy" -> "SF"
    "Action & Adventure" -> "Action"; "War & Politics" -> "Guerre"; "Documentaire" -> "Docu"
    "Kids" -> "Jeunesse"; "Reality" -> "Téléréalité"; "Talk" -> "Talk-show"; "Soap" -> "Feuilleton"; "News" -> "Infos"
    else -> g.substringBefore(" & ")
}

@Composable
fun rememberSubLine(repo: Repository, catalog: Repository.Catalog, kind: String, id: Int, year: String?): String? =

    listOfNotNull(year, rememberGenre(repo, catalog, kind, id)).joinToString("  |  ").ifBlank { null }
