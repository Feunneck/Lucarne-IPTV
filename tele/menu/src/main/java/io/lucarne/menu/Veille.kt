package io.lucarne.menu

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.os.SystemClock
import android.service.dreams.DreamService
import android.view.View
import android.view.accessibility.AccessibilityEvent
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** La lucarne en grand, l'heure et la météo. L'heure se déplace de quelques pixels chaque minute : rien ne marque la dalle. */
class VueVeille(ctx: Context) : View(ctx) {
    private val m = Memoire(ctx)
    private var ciel: Ciel? = null
    private var image: Bitmap? = null
    private val p = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val heure = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFF3EFE6.toInt(); typeface = resources.getFont(R.font.young_serif) }
    private val detail = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFD5D3C8.toInt(); typeface = resources.getFont(R.font.inter_regular) }
    private val tic = object : Runnable { override fun run() { invalidate(); postDelayed(this, 60_000 - System.currentTimeMillis() % 60_000 + 50) } }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); post(tic) }
    override fun onDetachedFromWindow() { removeCallbacks(tic); image = null; ciel = null; super.onDetachedFromWindow() }
    override fun onDraw(c: Canvas) {
        val n = LocalDateTime.now(); val me = m.meteo?.let { t -> t.substringBefore('\n').toLongOrNull()?.let { Previsions.lire(t.substringAfter('\n'), it) } }?.takeIf { System.currentTimeMillis() - it.a < 3 * 3600_000L }
        val v = m.ciel ?: Ciel.choisir(n.hour * 60 + n.minute, me?.lever ?: 450, me?.coucher ?: 1170, me?.code)
        if (v != ciel || image == null) { ciel = v; image = BitmapFactory.decodeResource(resources, v.plein, BitmapFactory.Options().apply { inScaled = false }) }
        val e = width / 1920f
        image?.let { c.drawBitmap(it, null, Rect(0, 0, width, height), p) }
        val k = n.hour * 60 + n.minute; val dx = (k % 7 - 3) * 6 * e; val dy = (k % 5 - 2) * 5 * e
        heure.textSize = 190 * e; detail.textSize = 36 * e
        c.drawText(n.format(DateTimeFormatter.ofPattern("HH:mm")), 104 * e + dx, 930 * e + dy, heure)
        val jour = n.format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.FRANCE)).replaceFirstChar { it.uppercase() }
        c.drawText(listOfNotNull(jour, me?.let { "${it.degres}°, ${Temps.mot(it.code)}" }).joinToString("  ·  "), 110 * e + dx, 1012 * e + dy, detail)
    }
}

class Veille : DreamService() {
    override fun onAttachedToWindow() { super.onAttachedToWindow(); isInteractive = false; isFullscreen = true; isScreenBright = false; setContentView(VueVeille(this)) }
}

/** Voir garde.xml : prévenu quand l'accueil de Google s'affiche, il ouvre le nôtre. L'accueil de Google reste actif derrière, il ne faut jamais le désactiver. */
class GardeAccueil : AccessibilityService() {
    private val relances = ArrayDeque<Long>()
    override fun onServiceConnected() {
        super.onServiceConnected(); Minuterie.brancher(this)
        // Au démarrage de la télé, l'accueil de Google s'est affiché avant nous.
        if (SystemClock.elapsedRealtime() < 120_000 && !AccueilActivity.devant) ouvrir()
    }
    override fun onAccessibilityEvent(e: AccessibilityEvent?) {
        val classe = e?.className?.toString().orEmpty()
        if (classe.startsWith("com.google")) Memoire(this).fenetre = classe
        if (accueilGoogle(classe)) ouvrir()
    }
    private fun ouvrir() {
        val t = SystemClock.elapsedRealtime()
        if (t < laissezPasser || !permis(relances, t)) return
        runCatching { startActivity(Intent(this, AccueilActivity::class.java).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)) }
    }
    override fun onInterrupt() {}
    override fun onDestroy() { Minuterie.debrancher(this); super.onDestroy() }
    companion object {
        /** « Accueil de Google » dans les réglages : la garde se tait une minute. */
        @Volatile var laissezPasser = 0L
        /** Seulement son écran d'accueil : la recherche, les profils ou la première installation doivent pouvoir s'ouvrir. */
        private val ACCUEILS = setOf("com.google.android.apps.tv.launcherx.home.HomeActivity", "com.google.android.apps.tv.launcherx.MainActivity", "com.google.android.tvlauncher.MainActivity")
        fun accueilGoogle(classe: String) = classe in ACCUEILS
        /** Si le menu plante en boucle, on rend la télé : quatre relances en dix secondes, puis deux minutes de silence. */
        fun permis(r: ArrayDeque<Long>, t: Long): Boolean {
            while (r.isNotEmpty() && t - r.first() > (if (r.size >= 4) 120_000 else 10_000)) r.removeFirst()
            if (r.size >= 4 || (r.isNotEmpty() && t - r.last() < 400)) return false
            r.addLast(t); return true
        }
    }
}
