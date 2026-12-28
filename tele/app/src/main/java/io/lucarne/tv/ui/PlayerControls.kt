package io.lucarne.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text

internal enum class CtlKey { LEFT, RIGHT, UP, DOWN, OK }

/** [shown] : barre affichée ; [sel] : -1 = barre de progression, 0.. = bouton ; [scrub] : déplacement dans la barre actif (après OK sur la barre). */
internal data class CtlState(val shown: Boolean = false, val sel: Int = 0, val scrub: Boolean = false)

internal sealed class CtlOut {
    object None : CtlOut()
    /** Avance ou recule la lecture ; émis seulement barre de progression sélectionnée. */
    class Seek(val deltaMs: Long) : CtlOut()
    /** Appui sur le bouton [index]. Émis seulement par OK. */
    class Press(val index: Int) : CtlOut()
}

internal const val CTL_SEEK_MS = 10_000L

/** Couleur de la barre de progression quand elle est sélectionnée. */
private val BAR_ON = LucarneColors.Accent

/**
 * @param buttons nombre de boutons de la rangée ; @param hasBar la barre de progression est sélectionnable (sinon la rangée seule).
 * Barre masquée : toute touche de direction ou OK l'affiche, sélection sur le 1er bouton, sans aucune action.
 */
internal fun reduce(s: CtlState, key: CtlKey, buttons: Int, hasBar: Boolean): Pair<CtlState, CtlOut> {
    val none = CtlOut.None
    if (!s.shown) return CtlState(shown = true, sel = 0, scrub = false) to none
    val last = (buttons - 1).coerceAtLeast(0)
    return when (key) {
        CtlKey.LEFT -> if (s.sel < 0) (s to CtlOut.Seek(-CTL_SEEK_MS)) else s.copy(sel = (s.sel - 1).coerceAtLeast(0)) to none
        CtlKey.RIGHT -> if (s.sel < 0) (s to CtlOut.Seek(CTL_SEEK_MS)) else s.copy(sel = (s.sel + 1).coerceAtMost(last)) to none
        CtlKey.UP -> s.copy(scrub = hasBar, sel = if (hasBar) -1 else s.sel) to none
        CtlKey.DOWN -> s.copy(scrub = false, sel = if (s.sel < 0) 0 else s.sel) to none
        CtlKey.OK -> if (s.sel < 0) s to none else s to CtlOut.Press(s.sel)
    }
}

/** Un bouton de la rangée : [round] = pastille ronde (Lecture / Pause). */
internal class CtlButton(val label: String, val round: Boolean = false)

/**
 * Barre du bas, minimaliste : une ligne de titre, une fine barre, une rangée de petits boutons.
 * [progress] null = pas de barre (direct sans retard gardé) ; [accent] colore la barre ; [hint] s'affiche seulement sous la barre sélectionnée.
 */
@Composable
internal fun PlayerBar(
    title: String, subtitle: String?, state: String, accent: Color,
    progress: Float?, leftText: String?, rightText: String?,
    buttons: List<CtlButton>, sel: Int, scrub: Boolean, modifier: Modifier = Modifier, detail: String? = null,
) {
    Column(modifier.fillMaxWidth().background(Brush.verticalGradient(0f to Color.Transparent, 0.4f to Color(0x99000000), 1f to Color(0xD9000000)))
        .padding(start = 40.dp, end = 40.dp, top = 44.dp, bottom = 18.dp)) {
        // titre entier (jamais coupé : 2 lignes au besoin), épisode / année en dessous, état à droite
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f)) {
                Text(title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (!subtitle.isNullOrEmpty()) Text(subtitle, color = Color.White.copy(alpha = 0.7f), fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (state.isNotEmpty()) Text(state, color = accent, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp, maxLines = 1,
                modifier = Modifier.padding(top = 6.dp))
        }
        if (!detail.isNullOrEmpty()) Text(detail, color = Color.White.copy(alpha = 0.85f), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 2.dp))
        if (progress != null) {
            Spacer(Modifier.height(8.dp))
            val p = progress.coerceIn(0f, 1f)
            BoxWithConstraints(Modifier.fillMaxWidth().height(12.dp)) {
                // barre sélectionnée : couleur ambre, plus épaisse, curseur plus gros (on voit tout de suite que ◀ ▶ la commandent)
                val on = sel == -1
                val col = if (on) BAR_ON else accent
                Box(Modifier.align(Alignment.CenterStart).fillMaxWidth().height(if (on) 7.dp else 3.dp).clip(RoundedCornerShape(4.dp))
                    .background(Color.White.copy(alpha = if (on) 0.35f else 0.25f))) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(p).background(col))
                }
                val thumb = if (on) 18.dp else 8.dp
                Box(Modifier.align(Alignment.CenterStart).offset(x = maxWidth * p - thumb / 2).size(thumb).background(col, RoundedCornerShape(50)))
            }
            if (leftText != null || rightText != null) Row {
                Text(leftText.orEmpty(), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                Spacer(Modifier.weight(1f))
                Text(rightText.orEmpty(), color = Color.White.copy(alpha = 0.8f), fontSize = 13.sp, maxLines = 1)
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            buttons.forEachIndexed { i, b -> CtlButtonView(b, i == sel) }
            // indication seulement quand la barre est sélectionnée : sans elle, on croirait que ◀ ▶ avancent tout de suite
            if (sel == -1) Text("◀ ▶ : reculer / avancer de 10 s", color = BAR_ON, fontSize = 12.sp,
                modifier = Modifier.padding(start = 10.dp))
        }
    }
}

@Composable
private fun CtlButtonView(b: CtlButton, selected: Boolean) {
    val bg = if (selected) Color.White else Color.White.copy(alpha = 0.12f)
    val fg = if (selected) Color.Black else Color.White
    if (b.round) Box(Modifier.size(34.dp).background(bg, RoundedCornerShape(50)), contentAlignment = Alignment.Center) {
        Text(b.label, color = fg, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    } else Box(Modifier.height(30.dp).background(bg, RoundedCornerShape(50)).padding(horizontal = 13.dp), contentAlignment = Alignment.Center) {
        Text(b.label, color = fg, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}
