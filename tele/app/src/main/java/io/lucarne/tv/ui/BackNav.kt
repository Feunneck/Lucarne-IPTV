package io.lucarne.tv.ui

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

class BackNav {
    var categoryFocus: SafeFocus? = null
    /** Bas depuis la capsule : cet élément s'il est affiché (Guide : le programme en cours de la 1re chaîne), sinon la catégorie. */
    var downFocus: SafeFocus? = null
    /** La catégorie sélectionnée, seulement si elle est affichée. */
    val category: FocusRequester? get() = categoryFocus?.orNull()
    /**
     * Donne le focus à la catégorie sélectionnée, en faisant d'abord défiler la colonne jusqu'à elle si elle n'est pas
     * affichée (une LazyColumn ne compose que ce qui est visible). Renvoie false s'il n'y a pas de colonne de catégories.
     */
    var focusCategory: (() -> Boolean)? = null
    var inCategory = false
    /** Le focus est dans la barre d'onglets : un onglet survolé ne doit pas lui voler le focus. */
    var inRail = false
    /** Augmenté à chaque Retour vers la capsule : les écrans remontent alors tout en haut. */
    var toTop by androidx.compose.runtime.mutableIntStateOf(0)
}

/** [action] à chaque Retour vers la capsule (pas à l'arrivée sur l'écran) : remonter la page, la grille… */
@androidx.compose.runtime.Composable
fun OnBackToTop(action: suspend () -> Unit) {
    val nav = LocalBackNav.current
    val seen = androidx.compose.runtime.remember { nav.toTop }
    androidx.compose.runtime.LaunchedEffect(nav.toTop) { if (nav.toTop != seen) runCatching { action() } }
}

/** FocusRequester qui sait s'il est accroché à un élément affiché ; [orNull] ne le rend que dans ce cas. */
class SafeFocus {
    val req = FocusRequester()
    var attached = 0
    fun orNull(): FocusRequester? = if (attached > 0) req else null
}

/** Accroche [f] à cet élément et tient le compte de sa présence à l'écran. */
@androidx.compose.runtime.Composable
fun androidx.compose.ui.Modifier.safeFocus(f: SafeFocus): androidx.compose.ui.Modifier {
    androidx.compose.runtime.DisposableEffect(f) { f.attached++; onDispose { f.attached-- } }
    return this.then(androidx.compose.ui.Modifier.focusRequester(f.req))
}

val LocalBackNav = staticCompositionLocalOf { BackNav() }
