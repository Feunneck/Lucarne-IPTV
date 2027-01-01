package io.lucarne.tv.ui

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot

/**
 * Déplacements Haut / Bas entre rangées de cartes.
 * Règles, comme dans le launcher :
 *  1. Haut et Bas vont à la carte de la rangée voisine la plus proche horizontalement de celle qu'on quitte, parmi les
 *     cartes visibles (pas de défilement horizontal inutile) ;
 *  2. un aller-retour (Bas puis Haut, ou l'inverse) sans bouger dans la rangée d'arrivée ramène toujours à la carte de départ ;
 *  3. chaque rangée retient sa carte sélectionnée ;
 *  4. Haut depuis la 1re rangée → le bandeau du haut ; Bas depuis le bandeau → la 1re carte visible de la 1re rangée.
 * Partie pure, sans Compose (testée dans RowNavTest) ; [RowNav] fait le lien avec le focus.
 */
class RowNavModel {
    class Cell(var left: Float, var right: Float) { val center get() = (left + right) / 2 }
    private val rows = java.util.TreeMap<Int, HashMap<Int, Cell>>()
    /** Bord gauche / droit de la zone visible des rangées (en px, repère de l'écran). */
    var viewLeft = 0f
    var viewRight = Float.MAX_VALUE
    /** Carte retenue par rangée. */
    val selected = HashMap<Int, Int>()
    private var last: IntArray? = null   // dernier déplacement vertical : rangée, carte de départ ; rangée, carte d'arrivée

    fun place(row: Int, idx: Int, left: Float, right: Float) {
        val c = rows.getOrPut(row) { HashMap() }[idx]
        if (c == null) rows[row]!![idx] = Cell(left, right) else { c.left = left; c.right = right }
    }
    fun remove(row: Int, idx: Int) { rows[row]?.remove(idx); if (rows[row]?.isEmpty() == true) rows.remove(row) }

    /** Une carte a reçu le focus : elle devient la carte retenue ; un déplacement dans la rangée oublie l'aller-retour. */
    fun focused(row: Int, idx: Int) {
        selected[row] = idx
        val l = last ?: return
        val onArrival = l[2] == row && l[3] == idx
        val onStart = l[0] == row && l[1] == idx
        if (!onArrival && !onStart) last = null
    }

    /** Rangée voisine (qui a des cartes) dans la direction [down], ou null. */
    fun neighbor(row: Int, down: Boolean): Int? = if (down) rows.higherKey(row) else rows.lowerKey(row)
    fun firstRow(): Int? = if (rows.isEmpty()) null else rows.firstKey()

    private fun visible(c: Cell) = c.right > viewLeft + 1 && c.left < viewRight - 1

    /** Carte à viser dans [toRow] en quittant ([row], [idx]). */
    fun target(row: Int, idx: Int, toRow: Int): Int? {
        last?.let { l -> if (l[2] == row && l[3] == idx && l[0] == toRow && rows[toRow]?.containsKey(l[1]) == true) return l[1] }
        val from = rows[row]?.get(idx) ?: return null
        val cands = rows[toRow] ?: return null
        val vis = cands.filter { visible(it.value) }.ifEmpty { cands }
        return vis.minWithOrNull(compareBy<Map.Entry<Int, Cell>> { kotlin.math.abs(it.value.center - from.center) }.thenBy { it.key })?.key
    }

    /** Le déplacement a eu lieu : retenu pour le retour. */
    fun moved(fromRow: Int, fromIdx: Int, toRow: Int, toIdx: Int) { last = intArrayOf(fromRow, fromIdx, toRow, toIdx) }
    fun forget() { last = null }

    /** 1re carte visible (la plus à gauche) d'une rangée. */
    fun firstVisible(row: Int): Int? {
        val cells = rows[row] ?: return null
        return cells.filter { visible(it.value) }.ifEmpty { cells }.minByOrNull { it.value.left }?.key
    }
}

/** Lien entre [RowNavModel] et le focus de Compose. [hero] : le bouton principal du bandeau du haut, s'il y en a un. */
class RowNav {
    val model = RowNavModel()
    val reqs = HashMap<Long, FocusRequester>()
    var hero: FocusRequester? = null
    private fun key(row: Int, idx: Int) = (row.toLong() shl 32) or (idx.toLong() and 0xffffffffL)

    fun register(row: Int, idx: Int, r: FocusRequester) { reqs[key(row, idx)] = r }
    fun unregister(row: Int, idx: Int, r: FocusRequester) { if (reqs[key(row, idx)] === r) { reqs.remove(key(row, idx)); model.remove(row, idx) } }

    /** Haut / Bas depuis une carte. Vrai si le déplacement est pris en charge. */
    fun move(row: Int, idx: Int, down: Boolean): Boolean {
        val to = model.neighbor(row, down)
        if (to == null) {
            if (!down) hero?.let { h -> model.forget(); return runCatching { h.requestFocus() }.isSuccess }
            return false
        }
        val t = model.target(row, idx, to) ?: return false
        val r = reqs[key(to, t)] ?: return false
        model.moved(row, idx, to, t)
        return runCatching { r.requestFocus() }.isSuccess
    }

    /** Met le focus sur la carte ([row], [idx]) si elle est à l'écran ; faux sinon. */
    fun focusAt(row: Int, idx: Int): Boolean = reqs[key(row, idx)]?.let { runCatching { it.requestFocus() }.isSuccess } ?: false

    /** Bas depuis le bandeau : 1re carte visible de la 1re rangée. */
    fun fromHero(): Boolean {
        val row = model.firstRow() ?: return false
        val idx = model.firstVisible(row) ?: return false
        model.forget()
        return reqs[key(row, idx)]?.let { runCatching { it.requestFocus() }.isSuccess } ?: false
    }
}

@Composable
fun rememberRowNav(): RowNav = remember { RowNav() }

/** Carte d'une rangée : position suivie, focus retenu, Haut / Bas réglés par [nav]. */
fun Modifier.rowCell(nav: RowNav, row: Int, idx: Int): Modifier = composed {
    val req = remember { FocusRequester() }
    DisposableEffect(row, idx) { nav.register(row, idx, req); onDispose { nav.unregister(row, idx, req) } }
    this.focusRequester(req).previewFocus("row:$row:$idx")
        .onGloballyPositioned { c -> val x = c.positionInRoot().x; nav.model.place(row, idx, x, x + c.size.width) }
        .onFocusChanged { if (it.isFocused || it.hasFocus) nav.model.focused(row, idx) }
        .onPreviewKeyEvent { ev ->
            val k = ev.nativeKeyEvent.keyCode
            if (k != AndroidKeyEvent.KEYCODE_DPAD_UP && k != AndroidKeyEvent.KEYCODE_DPAD_DOWN) return@onPreviewKeyEvent false
            if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            nav.move(row, idx, down = k == AndroidKeyEvent.KEYCODE_DPAD_DOWN)
        }
}

/** Zone visible des rangées (bords gauche / droit) : à poser sur la colonne qui les contient. */
fun Modifier.rowViewport(nav: RowNav): Modifier = onGloballyPositioned { c ->
    val x = c.positionInRoot().x; nav.model.viewLeft = x; nav.model.viewRight = x + c.size.width
}

/** Bandeau du haut : Bas mène à la 1re carte visible de la 1re rangée. */
fun Modifier.heroDown(nav: RowNav): Modifier = onPreviewKeyEvent { ev ->
    if (ev.nativeKeyEvent.keyCode == AndroidKeyEvent.KEYCODE_DPAD_DOWN && ev.type == KeyEventType.KeyDown) nav.fromHero() else false
}
