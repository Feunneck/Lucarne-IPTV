package io.lucarne.tv.ui

import android.os.Build

object Gpu {
    /** Petit boîtier (2 Go, processeur lent) : l'essentiel seulement. */
    val sobre: Boolean get() = io.lucarne.tv.data.Boitier.profil.sobre
    val light: Boolean get() = faible
    private val faible by lazy { !io.lucarne.tv.data.Boitier.profil.halo || weakSoc() }

    private fun weakSoc(): Boolean = runCatching {
        val soc = if (Build.VERSION.SDK_INT >= 31) Build.SOC_MODEL else ""
        listOf(soc, Build.HARDWARE, Build.BOARD).any { it.lowercase().let { s -> s.contains("mt8696") || s.contains("mt8695") } }
    }.getOrDefault(false)
}
