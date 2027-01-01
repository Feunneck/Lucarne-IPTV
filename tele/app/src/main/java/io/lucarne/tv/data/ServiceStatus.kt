package io.lucarne.tv.data

object ServiceStatus {
    enum class Level { OK, WARN, ERROR }
    data class Verdict(val level: Level, val text: String)

    /**
     * [internetMs] / [serverMs] : temps de réponse, null si pas de réponse. [active] / [max] : connexions annoncées par le
     * serveur pour le compte (null si inconnues). [mine] : flux vidéo ouverts par Lucarne sur ce boîtier.
     */
    fun verdict(internetMs: Long?, serverMs: Long?, active: Int?, max: Int?, mine: Int, status: String? = null): Verdict = when {
        internetMs == null && serverMs == null -> Verdict(Level.ERROR, "Pas d'accès à Internet : vérifier la box ou le Wi-Fi.")
        serverMs == null -> Verdict(Level.ERROR, "Internet fonctionne, mais le serveur du fournisseur ne répond pas : la coupure vient de lui, pas de l'appli.")
        status != null && !status.equals("Active", ignoreCase = true) -> Verdict(Level.ERROR, "Le fournisseur indique l'abonnement « $status ».")
        active != null && max != null && max > 0 && active - mine >= max ->
            Verdict(Level.WARN, "Toutes les connexions du compte sont prises ($active/$max) : un autre appareil regarde peut-être en ce moment.")
        serverMs > 3_000 -> Verdict(Level.WARN, "Le serveur du fournisseur répond lentement (${serverMs / 1000} s) : coupures possibles.")
        else -> Verdict(Level.OK, "Tout fonctionne.")
    }
}
