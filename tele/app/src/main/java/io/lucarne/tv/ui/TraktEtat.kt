package io.lucarne.tv.ui

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import io.lucarne.tv.data.*
import kotlinx.coroutines.*

/** Relier Trakt, le même déroulé partout : deux clés à créer une fois, puis un code à valider. */
class TraktModele(val suivi: TraktSuivi) {
    var etape by mutableIntStateOf(if (suivi.trakt.relie) 2 else if (suivi.trakt.pret) 1 else 0); private set   // 0 : clés, 1 : à relier, 2 : relié
    var code by mutableStateOf<Trakt.Code?>(null); var erreur by mutableStateOf<String?>(null)
    fun cles(c: String, s: String): String? = if (suivi.trakt.poserCles(c, s)) { etape = 1; erreur = null; null } else "Les deux clés comptent 64 lettres et chiffres. Recopie-les en entier."
    suspend fun relier() { erreur = null; val t = suivi.trakt; val c = withContext(Dispatchers.IO) { t.demanderCode() } ?: run { erreur = "Trakt n'a pas accepté ces clés, ou Internet ne répond pas."; return }
        code = c; try { val fin = System.currentTimeMillis() + c.expire * 1000L
            while (System.currentTimeMillis() < fin) { delay(c.pause * 1000L); when (withContext(Dispatchers.IO) { t.verifier(c) }) { Trakt.Reponse.RELIE -> { suivi.appartenir(); etape = 2; suivi.actualiser(true); return }; Trakt.Reponse.REFUS -> break; else -> {} } }
            erreur = "Le code n'est plus valable. Demande-en un nouveau." } finally { code = null } }
    fun oublier(tout: Boolean) { suivi.trakt.oublier(tout); etape = if (tout) 0 else 1 }
    companion object { val ETAPES = listOf("Name" to "Lucarne", "Redirect uri" to "urn:ietf:wg:oauth:2.0:oob", "Le reste" to "à laisser vide, sauf « scrobble » à cocher") }
}
