package io.lucarne.tv.data

import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

/**
 * Registre des connexions de lecture vers le serveur IPTV.
 *
 * - Chaque ouverture et fermeture est notée au journal (étiquette LucarneFlux), sans adresse (elle contient le compte).
 * - Deux flux vidéo ouverts en même temps : « CHEVAUCHEMENT » au journal (ne doit jamais arriver).
 * - [takeOver] : avant de se connecter, un lecteur arrête les autres (aperçu du Direct, lecteur qui s'efface pendant
 *   le fondu d'un passage direct ↔ replay) et attend que leurs connexions soient vraiment fermées.
 *
 * Les appels courts (guide, fiches, logos) passent par d'autres clients et ne sont pas des flux : non comptés ici.
 */
object StreamWatch {
    class Owner(val name: String) { @Volatile var stopper: (() -> Unit)? = null }

    enum class Kind(val label: String, val video: Boolean) {
        RECORD("direct (enregistrement sur l'appareil)", true),
        TS("flux TS", true),
        HLS_SEGMENT("morceau HLS", true),
        HLS_LIST("liste HLS (courte)", false),
        PROBE("sonde de replay (1 Ko)", false),
        OTHER("requête courte", false),
    }

    private data class Open(val owner: Owner?, val kind: Kind, val at: Long)
    private val open = ConcurrentHashMap<Int, Open>()
    private val owners = CopyOnWriteArrayList<Owner>()
    private val seq = AtomicInteger()
    @Volatile var maxVideo = 0; private set

    /** Le journal ne doit jamais pouvoir arrêter un flux (hors appareil, Log lève une erreur). */
    private fun log(msg: String) { try { android.util.Log.i("LucarneFlux", msg) } catch (_: Throwable) {} }

    /** Flux vidéo ouverts en ce moment par l'appli (écran « État du service »). */
    fun videoOpen(): Int = open.values.count { it.kind.video }

    fun register(o: Owner) { owners += o }
    fun unregister(o: Owner) { owners -= o }

    fun opened(owner: Owner?, kind: Kind): Int {
        val id = seq.incrementAndGet()
        open[id] = Open(owner, kind, System.currentTimeMillis())
        val videos = open.values.filter { it.kind.video }
        if (videos.size > maxVideo) maxVideo = videos.size
        val warn = if (kind.video && videos.size > 1) "  ⚠ CHEVAUCHEMENT : " + videos.joinToString { "${it.owner?.name ?: "?"}/${it.kind.label}" } else ""
        log("+ ${owner?.name ?: "?"} : ${kind.label} (#$id) → ${videos.size} flux vidéo ouvert(s)$warn")
        return id
    }

    fun closed(id: Int) {
        val o = open.remove(id) ?: return
        log("- ${o.owner?.name ?: "?"} : ${o.kind.label} (#$id, ${System.currentTimeMillis() - o.at} ms) → ${open.values.count { it.kind.video }} flux vidéo ouvert(s)")
    }

    /** Arrête les autres lecteurs et attend (1,5 s au plus) que leurs flux soient fermés, avant que [me] se connecte. */
    suspend fun takeOver(me: Owner) {
        owners.filter { it !== me }.forEach { runCatching { it.stopper?.invoke() } }
        val ok = withTimeoutOrNull(1_500) { while (open.values.any { it.owner !== me && it.kind.video }) delay(15) } != null
        if (!ok) log("prise de main : un flux d'un autre lecteur est resté ouvert plus d'1,5 s")
    }
}
