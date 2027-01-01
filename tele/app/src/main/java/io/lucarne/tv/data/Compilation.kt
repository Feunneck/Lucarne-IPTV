package io.lucarne.tv.data

import android.content.Context
import java.util.concurrent.TimeUnit

/**
 * Installée hors du Play Store, l'appli tourne d'abord en code interprété : Android ne la compile que la nuit, appareil au repos.
 * Sur un petit processeur la différence se voit à chaque geste. On demande donc au système de la compiler tout de suite
 * (« cmd package compile », la commande prévue pour), une fois par version, quand rien ne joue. Les Android récents la refusent
 * à une appli : dans ce cas rien ne change, la compilation de nuit reste. Le gain arrive au lancement suivant.
 */
object Compilation {
    private const val FICHIER = "compilation"
    /** Dernière touche pressée, où que ce soit dans l'appli. */
    @Volatile var touche = android.os.SystemClock.uptimeMillis()
    private fun sp(ctx: Context) = ctx.getSharedPreferences(FICHIER, Context.MODE_PRIVATE)
    fun etat(ctx: Context): String = when (sp(ctx).getString("resultat", null)) {
        null -> "à venir (quand tu ne t'en sers pas)"; "ok" -> "faite"; else -> "laissée à Android (la nuit, boîtier allumé)" }

    suspend fun auCalme(ctx: Context) {
        val v = io.lucarne.tv.BuildConfig.VERSION_CODE
        if (io.lucarne.tv.BuildConfig.DEBUG || sp(ctx).getInt("version", 0) == v) return
        // jamais pendant qu'on s'en sert : appli quittée, ou trois minutes sans une touche
        kotlinx.coroutines.delay(20_000)
        while (Playback.active > 0 || ReminderBus.appInFront && android.os.SystemClock.uptimeMillis() - touche < 180_000L) kotlinx.coroutines.delay(5_000)
        // la liste du code utile, livrée avec l'appli, doit être en place avant
        runCatching { androidx.profileinstaller.ProfileInstaller.writeProfile(ctx) }
        val ok = runCatching {
            val p = ProcessBuilder("cmd", "package", "compile", "-m", "speed-profile", "-f", ctx.packageName).redirectErrorStream(true).start()
            val fini = p.waitFor(4, TimeUnit.MINUTES)
            val dit = if (fini) p.inputStream.bufferedReader().readText().trim() else "trop long".also { p.destroy() }
            android.util.Log.i("Lucarne", "compilation : $dit")
            dit.startsWith("Success")
        }.getOrDefault(false)
        sp(ctx).edit().putInt("version", v).putString("resultat", if (ok) "ok" else "non").apply()
    }
}
