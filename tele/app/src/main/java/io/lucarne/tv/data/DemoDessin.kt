package io.lucarne.tv.data

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader

/** Les affiches du mode démo, dessinées sur place. */
object DemoDessin {
    private val tons = listOf(0xFF1E3A5F to 0xFF7FA6C9, 0xFF4A2C2A to 0xFFD08C60, 0xFF22403A to 0xFF8FC2AB, 0xFF3B2F52 to 0xFFB79CD6, 0xFF5A3A1A to 0xFFE8B861, 0xFF1F3B4D to 0xFF74B3B0, 0xFF532B3A to 0xFFD98B9C)
    /** Affiche inventée : un dégradé, une lune, des montagnes et le titre. */
    fun draw(n: Int, wide: Boolean): Bitmap {
        val w = if (wide) 960 else 342; val h = if (wide) 540 else 513
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val c = Canvas(b); val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val (d, l) = tons[Math.floorMod(n, tons.size)]
        p.shader = LinearGradient(0f, 0f, w * 0.3f, h.toFloat(), l.toInt(), d.toInt(), Shader.TileMode.CLAMP); c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p); p.shader = null
        p.color = 0x33FFFFFF; c.drawCircle(w * (0.3f + Math.floorMod(n, 4) * 0.15f), h * 0.32f, w * 0.2f, p)
        p.color = 0x55000000
        c.drawPath(Path().apply { moveTo(0f, h * 0.72f); lineTo(w * 0.3f, h * 0.5f); lineTo(w * 0.55f, h * 0.68f); lineTo(w * 0.8f, h * 0.45f); lineTo(w.toFloat(), h * 0.62f); lineTo(w.toFloat(), h.toFloat()); lineTo(0f, h.toFloat()); close() }, p)
        if (!wide) {
            p.color = 0xFFF3EFE6.toInt(); p.textSize = 34f; p.isFakeBoldText = true
            val words = Demo.titre(n).split(" ").take(4); var y = h - 24f - (words.size - 1) * 38f
            for (x in words) { c.drawText(x, 20f, y, p); y += 38f }
        }
        return b
    }
    fun png(n: Int, wide: Boolean): ByteArray { val b = draw(n, wide); return java.io.ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.PNG, 100, it); b.recycle() }.toByteArray() }
}
