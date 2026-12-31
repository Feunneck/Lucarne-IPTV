package io.lucarne.tv.ui

import android.app.Activity
import android.os.Handler
import android.os.HandlerThread
import android.view.FrameMetrics

/** Fluidité mesurée sur l'appareil lui-même (Réglages, À propos). Rien ne quitte le boîtier. */
object Mesures {
    @Volatile var images = 0; private set
    @Volatile var enRetard = 0; private set
    @Volatile var figees = 0; private set
    /** Du lancement au catalogue affiché, en ms. */
    @Volatile var ouverture = 0L; private set
    private val fil by lazy { Handler(HandlerThread("mesures", android.os.Process.THREAD_PRIORITY_BACKGROUND).apply { start() }.looper) }

    fun suivre(a: Activity) {
        a.window.addOnFrameMetricsAvailableListener({ _, m, _ ->
            compter(m.getMetric(FrameMetrics.TOTAL_DURATION) / 1_000_000)
        }, fil)
    }
    /** Une image à temps tient en 17 ms ; au-delà de 34 ms l'œil voit un accroc, au-delà de 300 ms l'écran semble figé. */
    internal fun compter(ms: Long) { images++; if (ms > 34) enRetard++; if (ms > 300) figees++ }
    fun pret() { if (ouverture == 0L) ouverture = runCatching { android.os.SystemClock.elapsedRealtime() - android.os.Process.getStartElapsedRealtime() }.getOrDefault(0L) }
    fun remettre() { images = 0; enRetard = 0; figees = 0 }
    fun resume(): String = if (images < 30) "pas encore assez d'images" else
        "${(images - enRetard) * 100 / images} % d'images à l'heure · $enRetard en retard · $figees figées" + if (ouverture > 0) " · ouverture en ${String.format(java.util.Locale.FRANCE, "%.1f", ouverture / 1000f)} s" else ""
}
