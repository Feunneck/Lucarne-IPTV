package io.lucarne.tv.bureau

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp

/** Les petits dessins de l'appli tactile, tracés : nets à toutes les tailles. */
enum class Signe { LECTURE, PAUSE, PLUS, COCHE, CROIX, RETOUR, POINTS, PLEIN, REDUIRE, FENETRE, AVANT, SUIVANT, PRECEDENT, INFO, EPISODES, CADENAS, CHEVRON, TELE, TELECHARGER, MICRO, SON, MUET, LISTE }

@Composable
fun Dessin(s: Signe, couleur: Color, taille: Dp, modifier: Modifier = Modifier) = Canvas(modifier.size(taille)) {
    val w = size.width; val e = w * 0.12f
    fun p(x: Float, y: Float) = Offset(w * x, w * y)
    fun trait(a: Offset, b: Offset) = drawLine(couleur, a, b, e, StrokeCap.Round)
    fun plein(o: List<Offset>) = drawPath(Path().apply { moveTo(o[0].x, o[0].y); o.drop(1).forEach { lineTo(it.x, it.y) }; close() }, couleur)
    fun ligne(o: List<Offset>) = drawPath(Path().apply { moveTo(o[0].x, o[0].y); o.drop(1).forEach { lineTo(it.x, it.y) } }, couleur, style = Stroke(e, cap = StrokeCap.Round, join = StrokeJoin.Round))
    when (s) {
        Signe.LECTURE -> plein(listOf(p(0.2f, 0.06f), p(0.94f, 0.5f), p(0.2f, 0.94f)))
        Signe.PAUSE -> { for (x in listOf(0.16f, 0.58f)) drawRoundRect(couleur, p(x, 0.08f), Size(w * 0.26f, w * 0.84f), CornerRadius(w * 0.07f)) }
        Signe.PLUS -> { trait(p(0.5f, 0.1f), p(0.5f, 0.9f)); trait(p(0.1f, 0.5f), p(0.9f, 0.5f)) }
        Signe.COCHE -> ligne(listOf(p(0.1f, 0.55f), p(0.4f, 0.84f), p(0.92f, 0.2f)))
        Signe.CROIX -> { trait(p(0.14f, 0.14f), p(0.86f, 0.86f)); trait(p(0.86f, 0.14f), p(0.14f, 0.86f)) }
        Signe.RETOUR -> ligne(listOf(p(0.66f, 0.1f), p(0.28f, 0.5f), p(0.66f, 0.9f)))
        Signe.CHEVRON -> ligne(listOf(p(0.34f, 0.1f), p(0.72f, 0.5f), p(0.34f, 0.9f)))
        Signe.POINTS -> for (x in listOf(0.14f, 0.5f, 0.86f)) drawCircle(couleur, w * 0.095f, p(x, 0.5f))
        Signe.PLEIN -> { ligne(listOf(p(0.6f, 0.08f), p(0.92f, 0.08f), p(0.92f, 0.4f))); ligne(listOf(p(0.4f, 0.92f), p(0.08f, 0.92f), p(0.08f, 0.6f))) }
        Signe.REDUIRE -> { ligne(listOf(p(0.58f, 0.1f), p(0.58f, 0.42f), p(0.9f, 0.42f))); ligne(listOf(p(0.42f, 0.9f), p(0.42f, 0.58f), p(0.1f, 0.58f))) }
        Signe.FENETRE -> { drawRoundRect(couleur, p(0.06f, 0.16f), Size(w * 0.88f, w * 0.68f), CornerRadius(w * 0.12f), style = Stroke(e)); drawRoundRect(couleur, p(0.5f, 0.48f), Size(w * 0.32f, w * 0.24f), CornerRadius(w * 0.05f)) }
        Signe.AVANT -> { plein(listOf(p(0.06f, 0.14f), p(0.5f, 0.5f), p(0.06f, 0.86f))); plein(listOf(p(0.5f, 0.14f), p(0.94f, 0.5f), p(0.5f, 0.86f))) }
        Signe.SUIVANT -> { plein(listOf(p(0.1f, 0.1f), p(0.74f, 0.5f), p(0.1f, 0.9f))); trait(p(0.88f, 0.14f), p(0.88f, 0.86f)) }
        Signe.PRECEDENT -> { plein(listOf(p(0.9f, 0.1f), p(0.26f, 0.5f), p(0.9f, 0.9f))); trait(p(0.12f, 0.14f), p(0.12f, 0.86f)) }
        Signe.INFO -> { drawCircle(couleur, w * 0.43f, p(0.5f, 0.5f), style = Stroke(e * 0.8f)); drawCircle(couleur, w * 0.065f, p(0.5f, 0.29f)); trait(p(0.5f, 0.47f), p(0.5f, 0.72f)) }
        Signe.EPISODES -> { drawRoundRect(couleur, p(0.08f, 0.4f), Size(w * 0.84f, w * 0.52f), CornerRadius(w * 0.1f)); trait(p(0.2f, 0.25f), p(0.8f, 0.25f)); trait(p(0.32f, 0.09f), p(0.68f, 0.09f)) }
        Signe.TELE -> { drawPath(Path().apply { moveTo(w * 0.07f, w * 0.34f); lineTo(w * 0.07f, w * 0.2f); lineTo(w * 0.93f, w * 0.2f); lineTo(w * 0.93f, w * 0.82f); lineTo(w * 0.62f, w * 0.82f) }, couleur, style = Stroke(e, cap = StrokeCap.Round, join = StrokeJoin.Round)); for (k in listOf(0.2f, 0.42f)) drawArc(couleur, -90f, 90f, false, p(0.07f - k, 0.84f - k), Size(w * 2 * k, w * 2 * k), style = Stroke(e * 0.9f, cap = StrokeCap.Round)); drawCircle(couleur, w * 0.06f, p(0.08f, 0.83f)) }
        Signe.TELECHARGER -> { trait(p(0.5f, 0.08f), p(0.5f, 0.66f)); ligne(listOf(p(0.26f, 0.44f), p(0.5f, 0.68f), p(0.74f, 0.44f))); trait(p(0.14f, 0.92f), p(0.86f, 0.92f)) }
        Signe.MICRO -> { drawRoundRect(couleur, p(0.34f, 0.04f), Size(w * 0.32f, w * 0.56f), CornerRadius(w * 0.16f)); drawArc(couleur, 0f, 180f, false, p(0.18f, 0.2f), Size(w * 0.64f, w * 0.56f), style = Stroke(e * 0.9f, cap = StrokeCap.Round)); trait(p(0.5f, 0.78f), p(0.5f, 0.94f)) }
        Signe.SON, Signe.MUET -> { plein(listOf(p(0.04f, 0.36f), p(0.22f, 0.36f), p(0.48f, 0.12f), p(0.48f, 0.88f), p(0.22f, 0.64f), p(0.04f, 0.64f)))
            if (s == Signe.MUET) { trait(p(0.64f, 0.38f), p(0.92f, 0.62f)); trait(p(0.92f, 0.38f), p(0.64f, 0.62f)) } else for (r in listOf(0.17f, 0.36f)) drawArc(couleur, -48f, 96f, false, p(0.5f - r, 0.5f - r), Size(w * 2 * r, w * 2 * r), style = Stroke(e * 0.85f, cap = StrokeCap.Round)) }
        Signe.LISTE -> for (y in listOf(0.2f, 0.5f, 0.8f)) { drawCircle(couleur, w * 0.065f, p(0.1f, y)); trait(p(0.32f, y), p(0.94f, y)) }
        Signe.CADENAS -> { drawRoundRect(couleur, p(0.16f, 0.44f), Size(w * 0.68f, w * 0.48f), CornerRadius(w * 0.1f)); drawArc(couleur, 180f, 180f, false, p(0.28f, 0.1f), Size(w * 0.44f, w * 0.6f), style = Stroke(e)) }
    }
}
