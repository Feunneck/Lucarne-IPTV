package io.lucarne.tv.ui

import androidx.compose.runtime.*
import io.lucarne.tv.data.*
import kotlinx.coroutines.*

/** « Se connecter avec Google », le même déroulé partout : un code à valider sur le téléphone, puis tout revient. */
class GoogleModele(private val suivi: SynchroGoogle?, private val essayer: (suspend (Account) -> Unit)?) {
    enum class Fin { PRET, VIDE }
    var code by mutableStateOf<Google.Code?>(null); var erreur by mutableStateOf<String?>(null); var occupe by mutableStateOf(false); private set

    /** null : rien n'a abouti, [erreur] dit pourquoi. À lancer dans la vie de l'écran : le quitter arrête l'attente. */
    suspend fun entrer(): Fin? { val s = suivi ?: return null; erreur = null; occupe = true
        try {
            if (!s.google.relie) { val c = withContext(Dispatchers.IO) { s.google.demanderCode() } ?: run { erreur = "Google ne répond pas. Vérifie Internet, puis réessaie."; return null }
                code = c; val fin = System.currentTimeMillis() + c.expire * 1000L; var oui = false
                while (!oui && System.currentTimeMillis() < fin) { delay(c.pause * 1000L); when (withContext(Dispatchers.IO) { s.google.verifier(c) }) { Google.Reponse.RELIE -> oui = true; Google.Reponse.REFUS -> break; else -> {} } }
                code = null; s.rafraichir(); if (!oui) { erreur = "Le code n'a pas été validé. Sur la page de Google, pense à cocher la case des données de Lucarne."; return null } }
            // depuis les réglages, l'appareil a déjà son compte : les deux se complètent
            if (essayer == null) return if (s.synchroniser()) Fin.PRET else { erreur = s.etat.value.erreur ?: "La mise à jour n'a pas abouti. Lucarne réessaiera."; null }
            return when (val r = s.recuperer(essayer)) { null -> Fin.PRET; "vide" -> Fin.VIDE; else -> { erreur = "Google est relié, mais : $r"; null } }
        } catch (e: CancellationException) { throw e } catch (e: Exception) { erreur = e.message ?: "Google ne répond pas."; return null } finally { code = null; occupe = false }
    }
    companion object { const val VIDE = "Ton compte Google est relié. Il n'a encore rien de Lucarne : remplis ton compte une dernière fois, il le gardera pour tes autres appareils."
        fun detail(e: SynchroGoogle.Etat) = e.erreur ?: if (e.travail) "Mise à jour…" else if (e.le > 0) "À jour : ${dateFr(e.le / 1000)} à ${hhmm(e.le / 1000)}" else "Relié" }
}
