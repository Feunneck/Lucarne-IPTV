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

/**
 * Rappels de programmes : « 🔔 Me prévenir » sur une émission à venir. Deux minutes avant le début :
 * - Lucarne ouverte : bandeau en surimpression ([ReminderBus], affiché par l'activité, quel que soit l'écran) ;
 * - sinon : notification Android avec un lien vers la chaîne.
 * Une alarme (AlarmManager) par rappel, aucun service permanent. Rappels gardés dans les préférences (clé « reminders »,
 * donc sauvegardés et transférés avec elles), nettoyés une fois passés.
 */
data class Reminder(val channelId: Int, val channel: String, val icon: String?, val title: String, val start: Long, val stop: Long,
                    /** 0 = une fois ; 1 = tous les jours ; 7 = chaque semaine */
                    val repeat: Int = 0) {
    /** Identifiant stable : la chaîne et l'heure (une fois), ou la chaîne et le titre (récurrent : il suit l'émission). */
    val key: String get() = if (repeat == 0) "$channelId:$start" else "r$repeat:$channelId:${Search.norm(title)}"
    /** Ce rappel concerne-t-il cette émission ? (récurrent : même chaîne et même titre, à n'importe quelle date) */
    fun matches(channelId: Int, title: String, start: Long): Boolean =
        this.channelId == channelId && if (repeat == 0) this.start == start else Search.norm(this.title) == Search.norm(title)
}

object ReminderCodec {
    const val KEY = "reminders"
    /** Un rappel est gardé jusqu'à la fin de l'émission (on peut encore « Regarder » depuis le bandeau) ; récurrent : toujours. */
    fun alive(r: Reminder, nowSec: Long) = r.repeat > 0 || r.stop > nowSec

    /** Récurrent dont l'émission est passée : la prochaine (même heure, le lendemain ou la semaine suivante). */
    fun advance(r: Reminder, nowSec: Long): Reminder {
        if (r.repeat <= 0 || r.stop > nowSec) return r
        val period = r.repeat * 86_400L
        val n = (nowSec - r.stop) / period + 1
        return r.copy(start = r.start + n * period, stop = r.stop + n * period)
    }

    fun encode(list: List<Reminder>): String = JsonArray(list.map { r ->
        buildJsonObject {
            put("c", r.channelId); put("n", r.channel); r.icon?.let { put("i", it) }; put("t", r.title); put("s", r.start); put("e", r.stop)
            if (r.repeat > 0) put("r", r.repeat)
        }
    }).toString()

    fun decode(text: String?): List<Reminder> = runCatching {
        Json.parseToJsonElement(text ?: return emptyList()).jsonArray.mapNotNull { e ->
            runCatching {
                val o = e.jsonObject
                Reminder(o["c"]!!.jsonPrimitive.int, o["n"]?.jsonPrimitive?.content ?: "", o["i"]?.jsonPrimitive?.contentOrNull,
                    o["t"]?.jsonPrimitive?.content ?: "", o["s"]!!.jsonPrimitive.long, o["e"]?.jsonPrimitive?.long ?: 0L, o["r"]?.jsonPrimitive?.int ?: 0)
            }.getOrNull()
        }
    }.getOrDefault(emptyList())

    /** Ajoute (ou remplace) [r], retire les rappels passés, trie par heure. */
    fun add(list: List<Reminder>, r: Reminder, nowSec: Long) = clean(list.filter { it.key != r.key } + r, nowSec)
    fun remove(list: List<Reminder>, key: String) = list.filter { it.key != key }
    /** Passés retirés, récurrents avancés à leur prochaine diffusion, triés par heure. */
    fun clean(list: List<Reminder>, nowSec: Long) = list.filter { alive(it, nowSec) }.map { advance(it, nowSec) }.sortedBy { it.start }

    /**
     * Récurrent, à l'échéance : l'émission du guide qui correspond (même titre, début à ±3 h de l'heure prévue), pour
     * suivre les horaires qui bougent. null si le guide ne la montre pas (on prévient quand même, à l'heure prévue).
     */
    fun findInGuide(r: Reminder, guide: List<EpgEntry>): EpgEntry? =
        guide.filter { Search.norm(it.title) == Search.norm(r.title) && kotlin.math.abs(it.start - r.start) <= 3 * 3600 }
            .minByOrNull { kotlin.math.abs(it.start - r.start) }
}

/** Bandeau de rappel à afficher dans Lucarne (null = rien). */
object ReminderBus {
    val current = MutableStateFlow<Reminder?>(null)
    /** Lucarne au premier plan (mis à jour par l'activité) : le récepteur choisit bandeau ou notification. */
    @Volatile var appInFront = false
}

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
