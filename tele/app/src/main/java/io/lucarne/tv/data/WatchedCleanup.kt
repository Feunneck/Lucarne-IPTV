package io.lucarne.tv.data

object WatchedCleanup {
    private val RX = Regex("""S(\d+)\s*E(\d+)""")

    /** [resolve] : identifiant de série → (clé du groupe, une seule version ?), ou null si la série est introuvable au catalogue. */
    fun suspects(watched: Set<String>, pending: List<ContinueEntry>, resolve: (Int) -> Pair<String, Boolean>?): List<String> {
        val out = LinkedHashSet<String>()
        for (e in pending) {
            if (!e.next) continue
            val p = e.key.split(":")
            if (p.size != 3 || p[0] != "ep") continue
            val sid = p[1].toIntOrNull() ?: continue
            val m = RX.find(e.subtitle) ?: continue
            val (group, single) = resolve(sid) ?: continue
            if (!single) continue
            val shared = Prefs.sharedEpisodeKey(group, m.groupValues[1].toInt(), m.groupValues[2].toInt())
            if (shared in watched && e.key !in watched) out += shared
        }
        return out.toList()
    }

    /** Vrai si toutes les séries en attente ont pu être examinées (sinon on réessaie au prochain lancement). */
    fun complete(pending: List<ContinueEntry>, resolve: (Int) -> Pair<String, Boolean>?): Boolean =
        pending.filter { it.next && it.key.startsWith("ep:") }.all { e -> e.key.split(":").getOrNull(1)?.toIntOrNull()?.let(resolve) != null }
}
