package io.lucarne.tv.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.lucarne.tv.data.Qr

/** Un QR code sur fond clair, marge comprise. */
@Composable
fun CodeQr(texte: String, taille: Dp, modifier: Modifier = Modifier) {
    val m = remember(texte) { Qr.coder(texte) } ?: return
    Canvas(modifier.size(taille).background(Color.White, RoundedCornerShape(12.dp))) { val n = m.size + 6; val c = size.width / n
        // un pixel de recouvrement : aucun filet clair entre deux cases
        for (y in m.indices) for (x in m.indices) if (m[y][x]) drawRect(Color.Black, Offset((x + 3) * c, (y + 3) * c), Size(c + 0.6f, c + 0.6f)) }
}
