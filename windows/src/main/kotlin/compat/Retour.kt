package androidx.activity.compose

import androidx.compose.runtime.*

/** Échap et le bouton « précédent » de la souris : le dernier écran qui sait quoi en faire répond, les autres attendent. */
object Retours { val pile = mutableStateListOf<Pair<Any, () -> Unit>>(); fun revenir(): Boolean { val d = pile.lastOrNull() ?: return false; d.second(); return true } }
@Composable fun BackHandler(enabled: Boolean = true, onBack: () -> Unit) { val f by rememberUpdatedState(onBack); DisposableEffect(enabled) { val e = Any() to { f() }; if (enabled) Retours.pile += e; onDispose { Retours.pile.remove(e) } } }
