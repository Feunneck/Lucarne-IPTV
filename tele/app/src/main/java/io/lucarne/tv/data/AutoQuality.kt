package io.lucarne.tv.data

/**
 * Décision de la qualité automatique du direct, sans Android ni lecteur : testable avec des scénarios simulés.
 *
 * Paliers indexés de la plus lourde (0 = 4K) à la plus légère (SD). Règles :
 * - **descendre** d'un cran avant que l'image ne s'arrête : 2 coupures en 1 min, une coupure de plus de 2,5 s,
 *   ou la réserve d'image sous 0,9 s pendant plus de 2 s ; jamais deux changements à moins de 8 s ;
 * - **remonter** d'un cran après [upWait] sans coupure et avec plus de 2 s de réserve, au plus jusqu'au plafond [ceil]
 * ;
 * - remonté depuis moins de 90 s et ça recoince : l'attente avant de réessayer double (3 min → 6 → 12 → 20 min maximum) ;
 * - en différé (loin du direct) on ne change rien : l'image vient de l'appareil, pas du réseau.
 */
class AutoQuality(now: Long) {
    enum class Decision { STAY, DOWN, UP }

    var upWait = FIRST_UP_WAIT; private set
    private var lastSwitch = now
    private var lastUp = 0L
    private var lowSince = 0L
    private val stalls = ArrayList<Long>()
    private var stallStart = 0L
    private var hadPlayed = false

    /** Nouvelle chaîne (ou nouveau départ) : tout repart de zéro. */
    fun reset(now: Long) { upWait = FIRST_UP_WAIT; lastSwitch = now; lastUp = 0; lowSince = 0; stalls.clear(); stallStart = 0; hadPlayed = false }
    /** Nouvelle source chargée (changement de qualité, saut) : sa mise en route n'est pas une coupure. */
    fun onSourceLoaded() { hadPlayed = false; stallStart = 0 }
    fun clearStalls() = stalls.clear()

    fun onReady(now: Long) {
        if (stallStart > 0) { if (now - stallStart > 2_500) stalls.add(now); stallStart = 0 }
        hadPlayed = true
    }
    /** Mise en mémoire tampon : une coupure seulement en pleine lecture (pas au démarrage, pas en pause). */
    fun onBuffering(now: Long, playWhenReady: Boolean) {
        if (hadPlayed && playWhenReady) { stalls.add(now); stallStart = now }
    }

    /**
     * Une décision par seconde. [idx] = palier en cours, [count] = nombre de paliers, [ceil] = palier le plus lourd autorisé,
     * [aheadMs] = réserve d'image, [atEdge] = au bord du direct (pas en différé).
     */
    fun tick(now: Long, idx: Int, count: Int, ceil: Int, playing: Boolean, aheadMs: Long, atEdge: Boolean): Decision {
        stalls.removeAll { now - it > 60_000 }
        lowSince = if (playing && atEdge && aheadMs in 1..900) (if (lowSince == 0L) now else lowSince) else 0L
        if (!atEdge) { lowSince = 0; return Decision.STAY }
        val struggling = stalls.size >= 2 || (stallStart > 0 && now - stallStart > 2_500) || (lowSince > 0 && now - lowSince > 2_000)
        if (struggling && idx < count - 1 && now - lastSwitch > 8_000) {
            if (now - lastUp < 90_000) upWait = minOf(upWait * 2, MAX_UP_WAIT)
            switched(now); lowSince = 0
            return Decision.DOWN
        }
        if (idx > ceil.coerceAtLeast(0) && stalls.isEmpty() && stallStart == 0L && now - lastSwitch > upWait && playing && aheadMs > 2_000) {
            lastUp = now; switched(now)
            return Decision.UP
        }
        return Decision.STAY
    }

    private fun switched(now: Long) { lastSwitch = now; stalls.clear(); stallStart = 0; hadPlayed = false }

    companion object {
        const val FIRST_UP_WAIT = 3 * 60_000L
        const val MAX_UP_WAIT = 20 * 60_000L
    }
}
