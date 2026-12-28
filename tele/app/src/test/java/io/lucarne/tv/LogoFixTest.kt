package io.lucarne.tv

import androidx.compose.ui.graphics.Color
import io.lucarne.tv.ui.LogoFix
import io.lucarne.tv.ui.logoFix
import org.junit.Assert.assertEquals
import org.junit.Test

/** Logo de titre sans transparence → titre en texte. */
class LogoFixTest {
    private fun px(w: Int, h: Int, fill: (Int, Int) -> Int) = IntArray(w * h) { i -> fill(i % w, i / w) }

    @Test fun logoOpaqueSombreEnTexte() {
        // image pleine et sombre : passée en blanc, elle devenait un rectangle blanc
        assertEquals(LogoFix.TEXT, logoFix(px(60, 20) { _, _ -> 0xFF202020.toInt() }, 60, 20, Color(0xFF15151A)))
    }

    @Test fun logoTransparentSombreEnBlanc() {
        // lettres sombres sur fond transparent (une colonne sur trois) : passées en blanc
        assertEquals(LogoFix.WHITE, logoFix(px(60, 20) { x, _ -> if (x % 3 == 0) 0xFF202020.toInt() else 0 }, 60, 20, Color(0xFF15151A)))
    }

    @Test fun logoTransparentClairTelQuel() {
        assertEquals(LogoFix.OK, logoFix(px(60, 20) { x, _ -> if (x % 3 == 0) 0xFFF0F0F0.toInt() else 0 }, 60, 20, Color(0xFF15151A)))
    }
}