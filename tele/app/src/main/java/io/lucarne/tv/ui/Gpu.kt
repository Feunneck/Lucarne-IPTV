package io.lucarne.tv.ui

import android.os.Build

object Gpu {
    val light: Boolean get() = faible
    private val faible by lazy { !io.lucarne.tv.data.Boitier.profil.halo || weakSoc() }

    private fun weakSoc(): Boolean = runCatching {
        val soc = if (Build.VERSION.SDK_INT >= 31) Build.SOC_MODEL else ""
        listOf(soc, Build.HARDWARE, Build.BOARD).any { it.lowercase().let { s -> s.contains("mt8696") || s.contains("mt8695") } }
    }.getOrDefault(false)
}
