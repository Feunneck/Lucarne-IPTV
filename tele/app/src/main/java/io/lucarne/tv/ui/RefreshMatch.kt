@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package io.lucarne.tv.ui

import android.app.Activity
import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Display
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext
import androidx.media3.exoplayer.ExoPlayer
import kotlin.math.abs

object RefreshMatch {
    class Mode(val id: Int, val w: Int, val h: Int, val rate: Float)

    private val STANDARD = floatArrayOf(23.976f, 24f, 25f, 29.97f, 30f, 50f, 59.94f, 60f)

    fun snap(fps: Float): Float? = STANDARD.minByOrNull { abs(it - fps) }?.takeIf { abs(it - fps) < 0.25f }

    /**
     * Mode d'écran à demander pour une vidéo à [fps], parmi [modes], l'écran étant en [cur] ; null s'il n'y a rien à
     * changer. Même définition que [cur] ; fréquence multiple entier de la cadence (50 Hz pour 25 i/s), la plus haute
     * jusqu'à 60 Hz. 24 et 23,976 (ou 60 et 59,94) se valent : pas d'écran noir pour 0,1 %.
     */
    fun pick(fps: Float, modes: List<Mode>, cur: Mode): Int? {
        fun fit(rate: Float): Float { // écart relatif au multiple entier le plus proche (0 = parfait)
            val k = Math.round(rate / fps).coerceAtLeast(1)
            return abs(rate - k * fps) / rate
        }
        if (fit(cur.rate) < 0.0015f) return null
        val same = modes.filter { it.w == cur.w && it.h == cur.h && it.rate <= 60.5f }
        val ok = same.filter { fit(it.rate) < 0.0015f }
        val top = ok.maxOfOrNull { it.rate } ?: return null
        val best = ok.filter { it.rate >= top * 0.998f }.minByOrNull { fit(it.rate) } ?: return null   // entre 24 et 23,976 : l'exact
        return best.id.takeIf { it != cur.id }
    }

    private fun sp(ctx: Context) = ctx.getSharedPreferences("lecture", Context.MODE_PRIVATE)
    fun enabled(ctx: Context): Boolean = sp(ctx).getBoolean("frequence_auto", true)
    fun setEnabled(ctx: Context, on: Boolean) = sp(ctx).edit().putBoolean("frequence_auto", on).apply()

    /** Le boîtier interdit-il tout changement (Paramètres › Affichage › Adapter la fréquence : Jamais) ? */
    private fun forbidden(ctx: Context): Boolean = Build.VERSION.SDK_INT >= 31 &&
        runCatching { ctx.getSystemService(DisplayManager::class.java).matchContentFrameRateUserPreference == DisplayManager.MATCH_CONTENT_FRAMERATE_NEVER }.getOrDefault(false)

    fun apply(activity: Activity, fps: Float): Boolean = runCatching {
        if (io.lucarne.tv.BuildConfig.LIGHT || !enabled(activity) || forbidden(activity)) return false
        val d: Display = activity.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY) ?: return false
        val cur = d.mode.let { Mode(it.modeId, it.physicalWidth, it.physicalHeight, it.refreshRate) }
        val id = pick(fps, d.supportedModes.map { Mode(it.modeId, it.physicalWidth, it.physicalHeight, it.refreshRate) }, cur) ?: return false
        activity.window.attributes = activity.window.attributes.apply { preferredDisplayModeId = id }
        runCatching { android.util.Log.i("Lucarne", "écran : mode $id demandé pour une vidéo à $fps i/s (écran à ${cur.rate} Hz)") }
        true
    }.getOrDefault(false)

    fun reset(activity: Activity) = runCatching {
        if (activity.window.attributes.preferredDisplayModeId != 0) activity.window.attributes = activity.window.attributes.apply { preferredDisplayModeId = 0 }
    }
}

@Composable
fun MatchRefreshRate(player: ExoPlayer, guess: Float?) {
    val activity = LocalContext.current as? Activity ?: return
    DisposableEffect(player) {
        val main = Handler(Looper.getMainLooper())
        if (guess != null) RefreshMatch.apply(activity, guess)
        val stamps = ArrayList<Long>(48)
        var done = false
        val listener = androidx.media3.exoplayer.video.VideoFrameMetadataListener { presentationTimeUs, _, _, _ ->
            val all = synchronized(stamps) {
                if (done) return@VideoFrameMetadataListener
                stamps.add(presentationTimeUs)
                if (stamps.size < 48) null else { done = true; stamps.sorted() }
            }
            if (all != null) {
                val gaps = all.zipWithNext { a, b -> b - a }.filter { it > 0 }.sorted()
                val fps = gaps.getOrNull(gaps.size / 2)?.let { 1_000_000f / it }?.let(RefreshMatch::snap)
                if (fps != null) main.post { RefreshMatch.apply(activity, fps) }
            }
        }
        player.setVideoFrameMetadataListener(listener)
        val l = object : androidx.media3.common.Player.Listener {
            override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) { synchronized(stamps) { stamps.clear(); done = false } }
        }
        player.addListener(l)
        onDispose {
            player.removeListener(l)
            runCatching { player.clearVideoFrameMetadataListener(listener) }
            RefreshMatch.reset(activity)
        }
    }
}
