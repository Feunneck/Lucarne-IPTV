package io.lucarne.menu

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue

/**
 * Éteindre la télé dans un moment. Seul un service d'accessibilité peut la mettre en veille : celui du bouton Accueil s'en charge.
 * Une minute avant, un petit message propose de continuer ; il s'affiche par-dessus le film sans l'arrêter.
 */
object Minuterie {
    val possible get() = Build.VERSION.SDK_INT >= 28
    /** Fin prévue, en temps écoulé depuis le démarrage ; 0 : aucune. */
    var fin by mutableLongStateOf(0L); private set
    private val main = Handler(Looper.getMainLooper())
    private var service: AccessibilityService? = null
    private var mot: View? = null
    private val previent = Runnable { montrer() }
    private val eteint = Runnable { val s = service; arreter(); if (Build.VERSION.SDK_INT >= 28) s?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN) }
    /** La télé éteinte à la main : la minuterie n'a plus de raison d'être. */
    private val noir = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) = arreter() }

    val prete get() = service != null
    fun brancher(s: AccessibilityService) { service = s; runCatching { s.registerReceiver(noir, IntentFilter(Intent.ACTION_SCREEN_OFF)) }; reprendre(s) }
    /** Le menu s'est mis à jour, ou Android l'a relancé : la minuterie en cours continue, sauf si la télé a redémarré entre-temps. */
    private fun carnet(c: Context) = c.getSharedPreferences("minuterie", Context.MODE_PRIVATE)
    private fun demarrage(c: Context) = android.provider.Settings.Global.getInt(c.contentResolver, android.provider.Settings.Global.BOOT_COUNT, -1)
    private fun reprendre(c: Context) { val f = carnet(c).getLong("fin", 0); val reste = f - SystemClock.elapsedRealtime(); if (fin == 0L && reste in 1..121 * 60_000L && carnet(c).getInt("demarrage", -2) == demarrage(c)) armer(reste) }
    fun debrancher(s: AccessibilityService) { if (service !== s) return
        // Android relance parfois la garde : ce qui est noté reste, [brancher] reprendra là où on en était
        main.removeCallbacks(previent); main.removeCallbacks(eteint); fin = 0; cacher(); runCatching { s.unregisterReceiver(noir) }; service = null }

    fun regler(minutes: Int) { arreter(); armer(minutes * 60_000L); service?.let { carnet(it).edit().putLong("fin", fin).putInt("demarrage", demarrage(it)).apply() } }
    private fun armer(ms: Long) { fin = SystemClock.elapsedRealtime() + ms; main.postDelayed(previent, ms - 60_000); main.postDelayed(eteint, ms) }
    fun arreter() { main.removeCallbacks(previent); main.removeCallbacks(eteint); if (fin != 0L) service?.let { carnet(it).edit().clear().apply() }; fin = 0; cacher() }
    fun reste(t: Long = SystemClock.elapsedRealtime()) = if (fin == 0L) 0 else ((fin - t + 59_999) / 60_000).toInt().coerceAtLeast(1)
    private fun cacher() { mot?.let { v -> runCatching { service?.getSystemService(WindowManager::class.java)?.removeView(v) } }; mot = null }

    private fun montrer() {
        val s = service ?: return; cacher(); val e = s.resources.displayMetrics.widthPixels / 1920f; fun n(v: Int) = (v * e).toInt()
        fun fond(c: Int, r: Int) = GradientDrawable().apply { setColor(c); cornerRadius = r * e }
        fun texte(t: String, taille: Int, police: Int) = TextView(s).apply { text = t; setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, taille * e); setTextColor(0xFFF3EFE6.toInt()); typeface = resources.getFont(police) }
        fun bouton(t: String, ok: () -> Unit) = texte(t, 26, R.font.inter_semibold).apply {
            isFocusable = true; isClickable = true; setPadding(n(28), n(18), n(28), n(18)); background = fond(0xFF2C3D37.toInt(), 14)
            setOnFocusChangeListener { _, f -> background = fond(if (f) 0xFFF8D987.toInt() else 0xFF2C3D37.toInt(), 14); setTextColor(if (f) 0xFF0F1A17.toInt() else 0xFFF3EFE6.toInt()) }; setOnClickListener { ok() } }
        val debut = SystemClock.elapsedRealtime()
        val rester = bouton("Encore 15 minutes") { regler(16) }
        val v = object : LinearLayout(s) { override fun dispatchKeyEvent(k: KeyEvent): Boolean { if (SystemClock.elapsedRealtime() - debut < 700) return true   // un appui destiné au film
            if (k.keyCode == KeyEvent.KEYCODE_BACK) { if (k.action == KeyEvent.ACTION_UP) cacher(); return true }; return super.dispatchKeyEvent(k) } }.apply {
            orientation = LinearLayout.VERTICAL; background = fond(0xF216241F.toInt(), 24); setPadding(n(40), n(34), n(40), n(36))
            addView(texte("La télé s'éteint dans une minute", 32, R.font.young_serif))
            addView(LinearLayout(s).apply { setPadding(0, n(26), 0, 0); addView(rester); addView(View(s), LinearLayout.LayoutParams(n(16), 1)); addView(bouton("Éteindre maintenant") { main.removeCallbacks(eteint); eteint.run() }) }) }
        val p = WindowManager.LayoutParams(-2, -2, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL, PixelFormat.TRANSLUCENT).apply { gravity = Gravity.BOTTOM or Gravity.END; x = n(70); y = n(64) }
        if (runCatching { s.getSystemService(WindowManager::class.java).addView(v, p) }.isSuccess) { mot = v; rester.requestFocus() }
    }
}
