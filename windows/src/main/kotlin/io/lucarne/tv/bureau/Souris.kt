package io.lucarne.tv.bureau

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** Vrai dès qu'on se déplace au clavier : l'élément choisi s'entoure. Un mouvement de souris l'éteint. */
object Clavier { var actif by mutableStateOf(false) }
/** Passe à l'élément voisin, dans la direction d'une flèche. */
object Fleches { var aller: ((androidx.compose.ui.focus.FocusDirection) -> Boolean)? = null }

/** Un clic : l'élément s'éclaire au survol, s'enfonce un peu, s'entoure au clavier. Le clic droit ouvre les choix. */
@OptIn(ExperimentalFoundationApi::class)
fun Modifier.touche(nom: String? = null, onLong: (() -> Unit)? = null, onClick: () -> Unit): Modifier = composed {
    val source = remember { MutableInteractionSource() }
    val appui by source.collectIsPressedAsState(); val dessus by source.collectIsHoveredAsState(); val choisi by source.collectIsFocusedAsState()
    val p by animateFloatAsState(if (appui) -1f else if (dessus) 1f else 0f, spring(stiffness = 900f), label = "souris"); val long by rememberUpdatedState(onLong)
    graphicsLayer { val ligne = size.width > 360.dp.toPx() && size.height < 110.dp.toPx(); val k = 1f + (if (ligne) minOf(p, 0f) else p) * (if (p < 0) 9.dp.toPx() else 5.dp.toPx()) / size.width.coerceAtLeast(120.dp.toPx()); scaleX = k; scaleY = k; compositingStrategy = if (p != 0f) CompositingStrategy.Offscreen else CompositingStrategy.Auto }
        .drawWithContent {
            val c = CornerRadius(14.dp.toPx())
            if (p > 0f && size.width > 360.dp.toPx() && size.height < 110.dp.toPx()) drawRoundRect(Color.White.copy(alpha = 0.05f * p), cornerRadius = c)
            drawContent(); if (p > 0f) drawRect(Color.White.copy(alpha = 0.07f * p), blendMode = BlendMode.SrcAtop)
            if (choisi && Clavier.actif) drawRoundRect(Paille, cornerRadius = c, style = Stroke(2.dp.toPx()))
        }
        .pointerHoverIcon(PointerIcon.Hand)
        .then(if (nom != null) Modifier.semantics { contentDescription = nom } else Modifier)
        .then(if (onLong != null) Modifier.pointerInput(Unit) { awaitPointerEventScope { while (true) { val e = awaitPointerEvent(); if (e.type == PointerEventType.Press && e.buttons.isSecondaryPressed) { e.changes.forEach { it.consume() }; long?.invoke() } } } } else Modifier)
        .combinedClickable(source, indication = null, role = Role.Button, onLongClick = onLong, onClick = onClick)
}

@Composable
private fun BoxScope.Fleche(cote: Alignment, visible: Boolean, nom: String, signe: Signe, bord: Dp, onClick: () -> Unit) =
    AnimatedVisibility(visible, Modifier.align(cote), enter = fadeIn(), exit = fadeOut()) { Rond(nom, Modifier.padding(horizontal = bord), taille = 44.dp, fond = Color.Black.copy(alpha = 0.72f), onClick = onClick) { Dessin(signe, Craie, 16.dp) } }

/** Une rangée qui défile à la molette inclinée, au pavé tactile, ou par les flèches qui paraissent au survol. */
@Composable
fun LazyRow(modifier: Modifier = Modifier, state: LazyListState = rememberLazyListState(), contentPadding: PaddingValues = PaddingValues(0.dp), horizontalArrangement: Arrangement.Horizontal = Arrangement.Start, verticalAlignment: Alignment.Vertical = Alignment.Top, content: LazyListScope.() -> Unit) {
    val s = remember { MutableInteractionSource() }; val dessus by s.collectIsHoveredAsState(); val scope = rememberCoroutineScope()
    val avant by remember(state) { derivedStateOf { state.canScrollBackward } }; val apres by remember(state) { derivedStateOf { state.canScrollForward } }
    fun aller(k: Int) { scope.launch { state.animateScrollBy(state.layoutInfo.viewportSize.width * 0.82f * k) } }
    Box(modifier.hoverable(s)) {
        androidx.compose.foundation.lazy.LazyRow(Modifier.fillMaxWidth(), state, contentPadding, horizontalArrangement = horizontalArrangement, verticalAlignment = verticalAlignment, content = content)
        Fleche(Alignment.CenterStart, dessus && avant, "Revenir en arrière", Signe.RETOUR, 6.dp) { aller(-1) }; Fleche(Alignment.CenterEnd, dessus && apres, "Voir la suite", Signe.CHEVRON, 6.dp) { aller(1) }
    }
}
private val FILET = ScrollbarStyle(minimalHeight = 40.dp, thickness = 8.dp, shape = CircleShape, hoverDurationMillis = 200, unhoverColor = Color.White.copy(alpha = 0.12f), hoverColor = Color.White.copy(alpha = 0.42f))
@Composable
private fun BoxScope.Filet(a: androidx.compose.foundation.v2.ScrollbarAdapter) = Box(Modifier.matchParentSize()) { VerticalScrollbar(a, Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(vertical = 6.dp, horizontal = 3.dp), style = FILET) }
@Composable
fun LazyColumn(modifier: Modifier = Modifier, state: LazyListState = rememberLazyListState(), contentPadding: PaddingValues = PaddingValues(0.dp), verticalArrangement: Arrangement.Vertical = Arrangement.Top, horizontalAlignment: Alignment.Horizontal = Alignment.Start, content: LazyListScope.() -> Unit) =
    Box(modifier, propagateMinConstraints = true) { androidx.compose.foundation.lazy.LazyColumn(Modifier, state, contentPadding, verticalArrangement = verticalArrangement, horizontalAlignment = horizontalAlignment, content = content); Filet(rememberScrollbarAdapter(state)) }
@Composable
fun LazyVerticalGrid(columns: GridCells, modifier: Modifier = Modifier, state: LazyGridState = rememberLazyGridState(), contentPadding: PaddingValues = PaddingValues(0.dp), verticalArrangement: Arrangement.Vertical = Arrangement.Top, horizontalArrangement: Arrangement.Horizontal = Arrangement.Start, content: LazyGridScope.() -> Unit) =
    Box(modifier, propagateMinConstraints = true) { androidx.compose.foundation.lazy.grid.LazyVerticalGrid(columns, Modifier, state, contentPadding, verticalArrangement = verticalArrangement, horizontalArrangement = horizontalArrangement, content = content); Filet(rememberScrollbarAdapter(state)) }

/** Les pages de la une se tournent par les flèches. */
@Composable
fun AvecFleches(p: PagerState, contenu: @Composable () -> Unit) {
    val s = remember { MutableInteractionSource() }; val dessus by s.collectIsHoveredAsState(); val scope = rememberCoroutineScope(); val n = p.pageCount
    Box(Modifier.hoverable(s)) { contenu(); if (n > 1) { Fleche(Alignment.CenterStart, dessus, "Page précédente", Signe.RETOUR, 3.dp) { scope.launch { p.animateScrollToPage((p.currentPage - 1 + n) % n) } }; Fleche(Alignment.CenterEnd, dessus, "Page suivante", Signe.CHEVRON, 3.dp) { scope.launch { p.animateScrollToPage((p.currentPage + 1) % n) } } } }
}
