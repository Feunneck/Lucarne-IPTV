package io.lucarne.tv.data

import kotlinx.coroutines.flow.MutableStateFlow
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
