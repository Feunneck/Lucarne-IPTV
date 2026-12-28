package io.lucarne.tv.v2

import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

const val REFONTE = true

object T {
    // marges et gouttières
    val MarginH = 48.dp
    val Gutter = 18.dp
    // formats de cartes
    val WideW = 196.dp; val WideH = 110.dp          // 16:9 (reprise, épisodes, chaînes)
    val PosterW = 124.dp; val PosterH = 186.dp      // 2:3 (films, séries)
    val Corner = 10.dp
    // texte : titre vedette / rangée / méta
    val HeroTitle = 40.sp; val RowTitle = 20.sp; val Meta = 16.sp
    // focus : échelle et liseré (un seul langage)
    const val FocusScale = 1.10f
    val FocusRing = 3.dp
    // durées (ms)
    const val FocusMs = 160; const val ScrollMs = 280; const val FadeMs = 450
    // la vedette suit le focus seulement après un focus stable (évite les chargements pendant un défilement)
    const val HeroSettleMs = 280L
    const val HeroRotateMs = 0L
    // hauteur de la vedette : ~55 % de l'écran, 2 rangées et demie visibles dessous
    const val HeroFraction = 0.60f
}
