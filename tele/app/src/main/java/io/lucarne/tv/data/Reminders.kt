package io.lucarne.tv.data

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.serialization.json.*

object ReminderAlarms {
    private const val ACTION = "io.lucarne.tv.RAPPEL"
    /** Deux minutes avant le début, comme sur l'iPhone. */
    const val LEAD_SEC = 120L

    private fun pending(ctx: Context, r: Reminder, flags: Int): PendingIntent? =
        PendingIntent.getBroadcast(ctx, r.key.hashCode(), Intent(ctx, ReminderReceiver::class.java).setAction(ACTION).setData(Uri.parse("lucarne-rappel://" + Uri.encode(r.key))),
            flags or PendingIntent.FLAG_IMMUTABLE)

    // canScheduleExactAlarms() est vérifié juste dessous : l'alarme exacte n'est posée que si elle est permise (alerte du lint à tort)
    @android.annotation.SuppressLint("MissingPermission")
    fun schedule(ctx: Context, r: Reminder, fresh: Boolean = false) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        val now = System.currentTimeMillis()
        if (r.start * 1000 <= now) return
        // posé à moins de deux minutes du début : il sonne tout de suite ; déjà passé lors d'une remise à jour : il a sonné
        val due = (r.start - LEAD_SEC) * 1000
        if (due <= now && !fresh) return
        val at = maxOf(due, now + 5_000)
        val pi = pending(ctx, r, PendingIntent.FLAG_UPDATE_CURRENT) ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            else am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }
    }

    fun cancel(ctx: Context, r: Reminder) {
        val pi = pending(ctx, r, PendingIntent.FLAG_NO_CREATE) ?: return
        ctx.getSystemService(AlarmManager::class.java)?.cancel(pi); pi.cancel()
    }

    /** Toutes les alarmes à jour (démarrage de l'appli, redémarrage du boîtier, préférences importées). */
    fun rescheduleAll(ctx: Context, list: List<Reminder>) { list.forEach { schedule(ctx, it) } }

    /** « dans 2 min », ou ce qu'il reste vraiment. */
    fun soon(r: Reminder): String = ((r.start - System.currentTimeMillis() / 1000 + 30) / 60).let { if (it >= 1) "dans $it min" else "maintenant" }

    const val CHANNEL = "rappels"
    fun notify(ctx: Context, r: Reminder) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel(CHANNEL, "Rappels de programmes", NotificationManager.IMPORTANCE_HIGH))
        val open = PendingIntent.getActivity(ctx, r.key.hashCode(),
            Intent(Intent.ACTION_VIEW, Uri.parse("lucarne://play/live/${r.channelId}")).setPackage(ctx.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        @Suppress("DEPRECATION")
        val b = (if (Build.VERSION.SDK_INT >= 26) android.app.Notification.Builder(ctx, CHANNEL) else android.app.Notification.Builder(ctx).setPriority(android.app.Notification.PRIORITY_HIGH))
            .setSmallIcon(io.lucarne.tv.R.drawable.ic_rail_live)
            .setContentTitle("${r.title} commence ${soon(r)}")
            .setContentText("Sur ${r.channel}" + if (io.lucarne.tv.BuildConfig.DEVICE == "mobile") "" else " · OK pour regarder")
            .setContentIntent(open).setAutoCancel(true)
            .setCategory(android.app.Notification.CATEGORY_REMINDER)
        runCatching { nm.notify(r.key.hashCode(), b.build()) }
        val msg = "🔔 ${r.title} commence ${soon(r)} sur ${r.channel}"
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        main.post { android.widget.Toast.makeText(ctx.applicationContext, msg, android.widget.Toast.LENGTH_LONG).show() }
        main.postDelayed({ android.widget.Toast.makeText(ctx.applicationContext, msg, android.widget.Toast.LENGTH_LONG).show() }, 3_600)
    }
}

/** Alarme d'un rappel (et redémarrage du boîtier : les alarmes sont reprogrammées). */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val prefs = (ctx.applicationContext as? io.lucarne.tv.LucarneApp)?.prefs ?: Prefs(ctx)
        val result = goAsync()
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default).launch {
            try {
                val now = System.currentTimeMillis() / 1000
                val list = prefs.remindersNow()
                if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == "android.intent.action.QUICKBOOT_POWERON") {
                    ReminderAlarms.rescheduleAll(ctx, ReminderCodec.clean(list, now)); return@launch
                }
                val key = intent.data?.toString()?.removePrefix("lucarne-rappel://")?.let { Uri.decode(it) } ?: return@launch
                var r = list.firstOrNull { it.key == key } ?: return@launch   // retiré entre-temps
                if (r.repeat > 0) {
                    // récurrent : l'heure réelle dans le guide (les horaires bougent de quelques minutes)
                    val guide = runCatching { prefs.account.first()?.let { XtreamClient(it).shortEpg(r.channelId, 12) } }.getOrNull().orEmpty()
                    val real = ReminderCodec.findInGuide(r, guide)
                    if (real != null && real.start - ReminderAlarms.LEAD_SEC > now + 30) {
                        // plus tard que prévu : on attend la bonne heure, sans prévenir maintenant
                        prefs.replaceReminder(r.copy(start = real.start, stop = real.stop)); return@launch
                    }
                    if (real != null) r = r.copy(start = real.start, stop = real.stop)
                }
                android.util.Log.i("Lucarne", "rappel : ${r.title} (${if (ReminderBus.appInFront) "bandeau" else "notification"})")
                if (ReminderBus.appInFront) ReminderBus.current.value = r else ReminderAlarms.notify(ctx, r)
                // récurrent : la prochaine diffusion (même heure, demain ou dans une semaine)
                if (r.repeat > 0) prefs.replaceReminder(r.copy(start = r.start + r.repeat * 86_400L, stop = r.stop + r.repeat * 86_400L))
            } finally { result.finish() }
        }
    }
}
