package io.lucarne.tv

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import io.lucarne.tv.ui.*
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Blasons sombres du Sport : contour clair derrière eux, rien pour un blason
 * clair. Images de test dessinées ici (pas de réseau sur PC).
 */
class CrestContourTest {
    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = DeviceConfig.NEXUS_5.copy(screenWidth = 1400, screenHeight = 360, xdpi = 320, ydpi = 320,
            density = com.android.resources.Density.XHIGH, orientation = com.android.resources.ScreenOrientation.LANDSCAPE, softButtons = false),
        theme = "android:Theme.Material.NoActionBar")

    /** Blason de 96 px : un rond de [fill] avec un anneau [ring], fond transparent. */
    private fun crest(fill: Int, ring: Int): Bitmap = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888).also { b ->
        val c = Canvas(b); val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = ring; c.drawCircle(48f, 48f, 44f, p)
        p.color = fill; c.drawCircle(48f, 48f, 34f, p)
        p.color = ring; c.drawRect(40f, 20f, 56f, 76f, p)
    }

    private val images by lazy { mapOf(   // créées une fois le moteur de rendu prêt (pas à la construction du test)
        "dark" to crest(0xFF0B1A33.toInt(), 0xFF1D1140.toInt()),    // bleu nuit / violet foncé (Utah Jazz)
        "light" to crest(0xFFF4C430.toInt(), 0xFFFFFFFF.toInt()),   // jaune et blanc
    ) }

    @Test fun clarteDesBlasons() {
        fun px(b: Bitmap) = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }
        assertTrue(isDarkImage(px(images["dark"]!!), 96, 96))
        assertFalse(isDarkImage(px(images["light"]!!), 96, 96))
        assertFalse(isDarkImage(IntArray(16), 4, 4))   // tout transparent : pas sombre
    }

    @Test fun blasonSombreSurViolet() {
        Ambient.dark.clear(); UiMode.preview = true
        paparazzi.snapshot {
            LucarneTheme {
                CompositionLocalProvider(LocalImages provides { u: String -> images[u] }) {
                    Row(Modifier.fillMaxSize().background(LucarneColors.Bg).padding(24.dp), horizontalArrangement = Arrangement.spacedBy(24.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        for ((u, bg) in listOf("dark" to Color(0xFF3B2160), "light" to Color(0xFF3B2160), "dark" to Color(0xFF1E2A44))) {
                            Box(Modifier.size(196.dp, 110.dp).background(bg, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                                SportCrest(u, "Utah Jazz", 54.dp)
                            }
                        }
                    }
                }
            }
        }
    }
}
