package io.lucarne.tv.data

import java.awt.*
import java.awt.geom.Path2D
import java.awt.image.BufferedImage

/** Les affiches du mode démo, dessinées sur place. */
object DemoDessin {
    private val tons = listOf(0x1E3A5F to 0x7FA6C9, 0x4A2C2A to 0xD08C60, 0x22403A to 0x8FC2AB, 0x3B2F52 to 0xB79CD6, 0x5A3A1A to 0xE8B861, 0x1F3B4D to 0x74B3B0, 0x532B3A to 0xD98B9C)
    private val police by lazy { runCatching { Font.createFont(Font.TRUETYPE_FONT, javaClass.getResourceAsStream("/fonts/young_serif.ttf")) }.getOrNull() ?: Font(Font.SERIF, Font.PLAIN, 12) }
    fun png(n: Int, wide: Boolean): ByteArray {
        val w = if (wide) 960 else 342; val h = if (wide) 540 else 513; val b = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB); val g = b.createGraphics(); val (d, l) = tons[Math.floorMod(n, tons.size)]
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON); g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.paint = GradientPaint(0f, 0f, Color(l), w * 0.3f, h.toFloat(), Color(d)); g.fillRect(0, 0, w, h); g.color = Color(255, 255, 255, 60); val r = (w * 0.2f).toInt(); g.fillOval((w * (0.3f + Math.floorMod(n, 4) * 0.15f)).toInt() - r, (h * 0.32f).toInt() - r, 2 * r, 2 * r)
        g.color = Color(0, 0, 0, 85); g.fill(Path2D.Float().apply { moveTo(0f, h * 0.72f); lineTo(w * 0.3f, h * 0.5f); lineTo(w * 0.55f, h * 0.68f); lineTo(w * 0.8f, h * 0.45f); lineTo(w.toFloat(), h * 0.62f); lineTo(w.toFloat(), h.toFloat()); lineTo(0f, h.toFloat()); closePath() })
        if (!wide) { g.color = Color(0xF3EFE6); g.font = police.deriveFont(36f); val m = Demo.titre(n).split(" ").take(4); var y = h - 24 - (m.size - 1) * 40; for (x in m) { g.drawString(x, 20, y); y += 40 } }
        g.dispose(); return java.io.ByteArrayOutputStream().also { javax.imageio.ImageIO.write(b, "png", it) }.toByteArray()
    }
}
