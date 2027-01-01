package io.lucarne.tv.mobile

import android.app.Notification
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Ce qui joue, vu par Android : écran verrouillé, casque, voiture, montre. Le lecteur ouvert y branche ses commandes ;
 * la notification n'existe que si le son continue appli quittée.
 */
object Controle {
    class Commandes(val jouer: () -> Unit, val pause: () -> Unit, val avant: (() -> Unit)?, val apres: (() -> Unit)?, val aller: ((Long) -> Unit)?, val arreter: () -> Unit)
    private var session: MediaSession? = null; private var proprio: Any? = null; private var c: Commandes? = null; private var etat = ""
    /** Le son seul, derrière une autre appli ou écran éteint. */
    var enFond by mutableStateOf(false); private set
    var titre = ""; private set; var detail = ""; private set; var joue = false; private set
    fun voulu(ctx: Context) = Telechargements.reglages(ctx).getBoolean("fond", true)

    fun brancher(ctx: Context, qui: Any, x: Commandes) { proprio = qui; c = x; if (session == null) session = runCatching { MediaSession(ctx.applicationContext, "Lucarne").apply {
        setCallback(object : MediaSession.Callback() { override fun onPlay() { c?.jouer?.invoke() }; override fun onPause() { c?.pause?.invoke() }; override fun onStop() { c?.arreter?.invoke() }
            override fun onSkipToNext() { c?.apres?.invoke() }; override fun onSkipToPrevious() { c?.avant?.invoke() }; override fun onSeekTo(p: Long) { c?.aller?.invoke(p) } }); isActive = true } }.getOrNull() }
    fun montrer(ctx: Context, t: String, d: String, oui: Boolean, pos: Long, duree: Long) { val s = session ?: return; titre = t; detail = d; val avant = joue; joue = oui; val x = c
        val cle = "$t|$d|$duree"; if (cle != etat) { etat = cle; s.setMetadata(MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, t).putString(MediaMetadata.METADATA_KEY_ARTIST, d).putLong(MediaMetadata.METADATA_KEY_DURATION, if (x?.aller != null && duree > 0) duree else -1).build()) }
        var a = PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_STOP; if (x?.apres != null) a = a or PlaybackState.ACTION_SKIP_TO_NEXT; if (x?.avant != null) a = a or PlaybackState.ACTION_SKIP_TO_PREVIOUS; if (x?.aller != null) a = a or PlaybackState.ACTION_SEEK_TO
        s.setPlaybackState(PlaybackState.Builder().setActions(a).setState(if (oui) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED, if (x?.aller != null) pos else PlaybackState.PLAYBACK_POSITION_UNKNOWN, if (oui) 1f else 0f).build()); if (enFond && avant != oui) Fond.retyper(ctx) }
    fun derriere(ctx: Context, oui: Boolean) { if (enFond == oui) return; enFond = oui; Fond.retyper(ctx) }
    fun lacher(ctx: Context, qui: Any) { if (proprio !== qui) return; proprio = null; c = null; etat = ""; derriere(ctx, false); session?.isActive = false; session?.release(); session = null }
    fun geste(a: String) { when (a) { "son-pause" -> if (joue) c?.pause?.invoke() else c?.jouer?.invoke(); "son-avant" -> c?.avant?.invoke(); "son-apres" -> c?.apres?.invoke(); "son-stop" -> c?.arreter?.invoke() } }
    /** Les trois boutons sous le titre, comme toute appli de musique. */
    fun habiller(ctx: Context, canal: String, geste: (String) -> android.app.PendingIntent, ouvrir: android.app.PendingIntent): Notification { val b = Notification.Builder(ctx, canal).setSmallIcon(io.lucarne.tv.R.drawable.ic_rail_live).setContentTitle(titre).setContentText(detail).setContentIntent(ouvrir).setOngoing(joue).setShowWhen(false).setVisibility(Notification.VISIBILITY_PUBLIC).setDeleteIntent(geste("son-stop"))
        fun act(i: Int, n: String, g: String) = b.addAction(Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(ctx, i), n, geste(g)).build())
        var n = 0
        if (c?.avant != null) { act(android.R.drawable.ic_media_previous, "Précédent", "son-avant"); n++ }; act(if (joue) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play, if (joue) "Pause" else "Lecture", "son-pause"); n++; if (c?.apres != null) { act(android.R.drawable.ic_media_next, "Suivant", "son-apres"); n++ }
        return b.setStyle(Notification.MediaStyle().setShowActionsInCompactView(*IntArray(n) { it }).also { st -> session?.let { st.setMediaSession(it.sessionToken) } }).build() }
}
