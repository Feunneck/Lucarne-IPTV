package io.lucarne.tv.data

import android.content.Context
import android.hardware.display.DisplayManager
import android.view.Display

object QualityOrder {
    const val AUTO = 0
    const val FHD = 1
    const val UHD = 2
    const val ECO = 3

    private fun sp(ctx: Context) = ctx.getSharedPreferences("lecture", Context.MODE_PRIVATE)
    fun mode(ctx: Context): Int = sp(ctx).getInt("ordre_qualite", AUTO)
    fun setMode(ctx: Context, m: Int) { sp(ctx).edit().putInt("ordre_qualite", m).apply(); apply(ctx) }

    /** L'écran accepte-t-il un mode 2160p (TV 4K) ? */
    fun display4k(ctx: Context): Boolean = runCatching {
        val d = ctx.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY) ?: return false
        d.supportedModes.any { maxOf(it.physicalWidth, it.physicalHeight) >= 3840 }
    }.getOrDefault(false)

    /** 4K en tête pour ce démarrage ? Appelé au lancement, avant le calcul des regroupements. */
    fun prefer4k(mode: Int, screen4k: Boolean): Boolean = when (mode) { UHD -> true; FHD, ECO -> false; else -> screen4k }

    fun apply(ctx: Context) { Grouping.prefer4k = prefer4k(mode(ctx), display4k(ctx)); Grouping.eco = mode(ctx) == ECO; Grouping.av1 = Boitier.av1 }
}
