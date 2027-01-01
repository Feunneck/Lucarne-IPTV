package io.lucarne.tv.mobile

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import io.lucarne.tv.MainActivity
import io.lucarne.tv.R
import io.lucarne.tv.mobile.cast.Tele
import io.lucarne.tv.ui.fmtSize

/**
 * Tient l'appli éveillée écran éteint, pour deux choses seulement : servir la vidéo au Chromecast, et finir un téléchargement demandé.
 * La notification dit ce qui tourne et permet de l'arrêter.
 */
class Fond : Service() {
    private var wifi: WifiManager.WifiLock? = null; private var reveil: PowerManager.WakeLock? = null
    override fun onBind(i: Intent?) = null
    @Suppress("DEPRECATION")
    override fun onCreate() {
        super.onCreate(); vivant = true
        wifi = runCatching { getSystemService(WifiManager::class.java).createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "lucarne").apply { setReferenceCounted(false); acquire() } }.getOrNull()
        reveil = runCatching { getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "lucarne:fond").apply { setReferenceCounted(false); acquire(12 * 3_600_000L) } }.getOrNull()
    }
    override fun onDestroy() { vivant = false; runCatching { wifi?.release() }; runCatching { reveil?.release() }; super.onDestroy() }
    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        val d = Telechargements.de(this)
        when (i?.action) {
            "pause" -> Tele.pauseOuLecture(); "arreter" -> Tele.arreter(); "moins" -> Tele.sauter(-10_000); "plus" -> Tele.sauter(10_000)
            "suspendre" -> d?.toutArreter()
            "preparer" -> preparation = android.os.SystemClock.elapsedRealtime() + 15_000
            "son-pause", "son-avant", "son-apres", "son-stop" -> Controle.geste(i.action!!)
            "finenr" -> (application as? io.lucarne.tv.LucarneApp)?.recordings?.finish()
        }
        val n = notification(this)
        // Android exige une notification dans les secondes qui suivent, même pour repartir aussitôt
        val admis = runCatching { ServiceCompat.startForeground(this, 41, n ?: vide(this), if (Build.VERSION.SDK_INT >= 29) (if (Tele.enCours || Controle.enFond) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else 0) }.isSuccess
        if (!admis) { stopSelf(); return START_NOT_STICKY }   // refusé (quota de la journée) : la file reste en place et repart avec l'appli
        if (n == null) { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE); stopSelf() }
        return START_NOT_STICKY
    }
    /** Android 15 limite les téléchargements de fond à six heures par jour : la suite attend que l'appli soit ouverte. */
    override fun onTimeout(startId: Int, fgsType: Int) { if (Tele.enCours || Controle.enFond) runCatching { ServiceCompat.startForeground(this, 41, notification(this) ?: vide(this), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK) }.onFailure { stopSelf() } else { (application as? io.lucarne.tv.LucarneApp)?.recordings?.let { if (it.finish()) it.note = "Enregistrement arrêté : Android limite le travail en fond à six heures par jour." }; ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE); stopSelf() } }

    companion object {
        /** Un enregistrement programmé ouvre la chaîne : le service l'attend. */
        @Volatile private var preparation = 0L
        @Volatile private var vivant = false; private var dernier = 0L
        /** Démarre, met à jour ou arrête selon ce qui tourne. */
        fun ajuster(ctx: Context) {
            val app = ctx.applicationContext
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                val n = notification(app)
                if (!vivant) { if (n != null) runCatching { app.startForegroundService(Intent(app, Fond::class.java)) }; return@post }   // refusé si l'appli est derrière : elle finira à la prochaine ouverture
                if (n == null) { runCatching { app.startService(Intent(app, Fond::class.java)) }; return@post }
                val x = android.os.SystemClock.elapsedRealtime(); if (x - dernier < 900) return@post; dernier = x
                runCatching { app.getSystemService(NotificationManager::class.java).notify(41, n) }
            }
        }
        /** Le type du service change avec ce qui tourne : une diffusion n'est pas un téléchargement. */
        fun retyper(ctx: Context) { val app = ctx.applicationContext; dernier = 0; runCatching { if (notification(app) != null || vivant) app.startForegroundService(Intent(app, Fond::class.java)) } }
        private fun canal(ctx: Context) = ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel("fond", "Diffusion et téléchargements", NotificationManager.IMPORTANCE_LOW))
        private fun geste(ctx: Context, a: String) = PendingIntent.getService(ctx, a.hashCode(), Intent(ctx, Fond::class.java).setAction(a), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        private fun base(ctx: Context) = NotificationCompat.Builder(ctx, "fond").setSmallIcon(R.drawable.ic_rail_live).setOnlyAlertOnce(true).setOngoing(true).setSilent(true).setShowWhen(false).setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(PendingIntent.getActivity(ctx, 41, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        /** Fini pendant qu'on faisait autre chose : on le dit, une fois. */
        fun annoncer(ctx: Context, titre: String, motif: String?) = runCatching { canal(ctx); ctx.getSystemService(NotificationManager::class.java).notify(42, base(ctx).setOngoing(false).setAutoCancel(true).setContentTitle(titre).setContentText(motif ?: "Enregistrement terminé : il est dans Téléchargements").build()) }
        private fun vide(ctx: Context): Notification { canal(ctx); return base(ctx).setContentTitle("Lucarne").build() }
        fun notification(ctx: Context): Notification? {
            val e = Tele.etat.value; val m = e.media
            if (Tele.enCours && m != null) {
                canal(ctx)
                val b = base(ctx).setContentTitle(m.titre).setContentText(listOf(m.sous, "Sur ${e.appareil}").filter { it.isNotBlank() }.joinToString(" · "))
                if (!m.direct) b.addAction(0, "−10 s", geste(ctx, "moins"))
                b.addAction(0, if (e.pause) "Lecture" else "Pause", geste(ctx, "pause"))
                if (!m.direct) b.addAction(0, "+10 s", geste(ctx, "plus")) else b.addAction(0, "Arrêter", geste(ctx, "arreter"))
                if (!m.direct && e.duree > 0) b.setProgress(1000, (e.position * 1000 / e.duree).toInt().coerceIn(0, 1000), false)
                return b.build()
            }
            if (Controle.enFond) { canal(ctx); return Controle.habiller(ctx, "fond", { geste(ctx, it) }, PendingIntent.getActivity(ctx, 41, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)) }
            (ctx.applicationContext as? io.lucarne.tv.LucarneApp)?.recordings?.live?.value?.let { r -> canal(ctx)
                return base(ctx).setContentTitle(r.title).setContentText("Enregistrement en cours" + if (r.until > 0) ", jusqu'à ${io.lucarne.tv.ui.hhmm(r.until / 1000)}" else "").setShowWhen(true).setWhen(r.start).setUsesChronometer(true).addAction(0, "Arrêter et garder", geste(ctx, "finenr")).build() }
            if (android.os.SystemClock.elapsedRealtime() < preparation) { canal(ctx); return base(ctx).setContentTitle("Enregistrement programmé").setContentText("Ouverture de la chaîne…").build() }
            val d = Telechargements.de(ctx) ?: return null; val t = d.liste.value.firstOrNull { it.etat == EtatTelechargement.ENCOURS && !it.auto } ?: return null
            canal(ctx); val reste = d.liste.value.count { it.etat == EtatTelechargement.ATTENTE && !it.auto }
            return base(ctx).setContentTitle(t.titre).setContentText(listOf(t.sous, if (t.total > 0) "${fmtSize(t.octets)} sur ${fmtSize(t.total)}" else fmtSize(t.octets), if (reste > 0) "$reste en attente" else "").filter { it.isNotBlank() }.joinToString(" · "))
                .setProgress(1000, (t.avancement * 1000).toInt(), t.total <= 0).addAction(0, "Mettre en pause", geste(ctx, "suspendre")).build()
        }
    }
}
