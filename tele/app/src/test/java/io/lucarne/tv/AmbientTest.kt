package io.lucarne.tv

import io.lucarne.tv.ui.ambientHue
import org.junit.Assert.*
import org.junit.Test

/** Teinte du halo d'ambiance : couleur dominante franche, jamais le mélange de deux couleurs, rien pour une image grise. */
class AmbientTest {
    private fun img(vararg parts: Pair<Int, Int>): Triple<IntArray, Int, Int> {
        val px = parts.flatMap { (c, n) -> List(n) { c } }.toIntArray()
        return Triple(px, px.size, 1)
    }
    private fun hue(t: Triple<IntArray, Int, Int>) = ambientHue(t.first, t.second, t.third)

    @Test fun orange_d_un_feu() {
        val c = hue(img(0xFFFF7A1A.toInt() to 60, 0xFF201008.toInt() to 40))!!
        assertTrue(c.red > c.green && c.green > c.blue)
        assertEquals(0.85f, maxOf(c.red, c.green, c.blue), 0.01f)
    }

    @Test fun logo_bicolore_garde_la_couleur_majoritaire() {
        // 60 % bleu, 40 % rouge : bleu, pas violet
        val c = hue(img(0xFF1030E0.toInt() to 60, 0xFFE01020.toInt() to 40))!!
        assertTrue(c.blue > 0.8f && c.red < 0.2f)
    }

    @Test fun image_grise_ou_transparente_sans_teinte() {
        assertNull(hue(img(0xFF808080.toInt() to 50, 0xFFFFFFFF.toInt() to 50)))
        assertNull(hue(img(0x00FF0000 to 100)))
    }
}
