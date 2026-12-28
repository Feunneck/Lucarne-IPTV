package io.lucarne.tv.data

import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull

object ReplayProbe {
    /**
     * @param parallel taille d'un lot sondé en même temps (petit : l'abonnement peut limiter les connexions)
     * @param timeoutMs délai de chaque sonde
     * @param graceMs une fois une adresse valide trouvée, temps laissé aux adresses préférées encore en attente
     * @return l'index (dans [cands]) de l'adresse à lire, ou -1 si aucune n'a répondu
     */
    suspend fun pick(cands: List<String>, parallel: Int = 3, timeoutMs: Long = 3_500, graceMs: Long = 600,
                     probe: suspend (String) -> Boolean): Int {
        for (from in cands.indices step parallel) {
            val batch = cands.subList(from, minOf(cands.size, from + parallel))
            val best = pickBatch(batch, timeoutMs, graceMs, probe)
            if (best >= 0) return from + best
        }
        return -1
    }

    private suspend fun pickBatch(batch: List<String>, timeoutMs: Long, graceMs: Long, probe: suspend (String) -> Boolean): Int = coroutineScope {
        val done = Channel<Pair<Int, Boolean>>(batch.size)
        val jobs = batch.mapIndexed { i, u ->
            async { done.send(i to (withTimeoutOrNull(timeoutMs) { runCatching { probe(u) }.getOrDefault(false) } ?: false)) }
        }
        val result = arrayOfNulls<Boolean>(batch.size)
        var received = 0
        var best = -1
        while (received < batch.size) {
            // une réponse valide est là : on n'attend plus que les adresses préférées, au plus graceMs
            val next = if (best < 0) done.receive() else withTimeoutOrNull(graceMs) { done.receive() } ?: break
            received++
            result[next.first] = next.second
            if (next.second && (best < 0 || next.first < best)) best = next.first
            if (best >= 0 && (0 until best).all { result[it] != null }) break   // toutes les préférées ont répondu (non)
        }
        jobs.forEach { it.cancel() }
        best
    }
}
