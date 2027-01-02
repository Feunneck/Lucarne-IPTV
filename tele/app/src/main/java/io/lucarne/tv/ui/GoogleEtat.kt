package io.lucarne.tv.ui

import androidx.compose.runtime.*
import io.lucarne.tv.data.*
import kotlinx.coroutines.*

/** « Se connecter avec Google », le même déroulé partout : un code à valider sur le téléphone, puis tout revient. */
class GoogleModele(private val suivi: SynchroGoogle?, private val essayer: (suspend (Account) -> Unit)?) {
    enum class Fin { PRET, VIDE }
    var code by mutableStateOf<Google.Code?>(null); var erreur by mutableStateOf<String?>(null); var occupe by mutableStateOf(false); private set

    /** Le code Lucarne à noter (compte neuf), ou à taper (compte qui a déjà quelque chose). */
    var aNoter by mutableStateOf<String?>(null); private set; var aTaper by mutableStateOf(false); private set; var faux by mutableStateOf(false); private set
    private var reponse: CompletableDeferred<String?>? = null
    fun note() { reponse?.complete("") }
    fun taper(c: String) { val x = Coffret.nettoyer(c); if (x == null) faux = true else { faux = false; reponse?.complete(x) } }
    fun perdu() { reponse?.complete(null) }
    private suspend fun attendre() = CompletableDeferred<String?>().also { reponse = it }.await()
    private suspend fun montrer(c: String) { aNoter = c; occupe = false; attendre(); aNoter = null; occupe = true }
    /** Ce que Google garde est chiffré : cet appareil doit connaître le code. */
    private suspend fun deverrouiller(s: SynchroGoogle) { when (s.porte()) { SynchroGoogle.Porte.OUVERTE -> {}; SynchroGoogle.Porte.NEUVE -> montrer(s.neuf())
        SynchroGoogle.Porte.FERMEE -> while (true) { aTaper = true; occupe = false; val c = attendre(); occupe = true; if (c == null) { aTaper = false; montrer(s.recommencer()); return }; if (s.ouvrirAvec(c)) { aTaper = false; faux = false; return }; faux = true } } }

    /** null : rien n'a abouti, [erreur] dit pourquoi. À lancer dans la vie de l'écran : le quitter arrête l'attente. */
    suspend fun entrer(): Fin? { val s = suivi ?: return null; erreur = null; occupe = true
        try {
            if (!s.google.relie) { val c = withContext(Dispatchers.IO) { s.google.demanderCode() } ?: run { erreur = "Google ne répond pas. Vérifie Internet, puis réessaie."; return null }
                code = c; val fin = System.currentTimeMillis() + c.expire * 1000L; var oui = false; var pause = c.pause * 1000L
                while (!oui && System.currentTimeMillis() < fin) { delay(pause); when (withContext(Dispatchers.IO) { s.google.verifier(c) }) { Google.Reponse.RELIE -> oui = true; Google.Reponse.REFUS -> break; Google.Reponse.RALENTIR -> pause += 5000L; else -> {} } }
                code = null; s.rafraichir(); if (!oui) { erreur = "Le code n'a pas été validé. Sur la page de Google, pense à cocher la case des fichiers de Lucarne."; return null } }
            deverrouiller(s)
            // depuis les réglages, l'appareil a déjà son compte : les deux se complètent
            if (essayer == null) return if (s.synchroniser()) Fin.PRET else { erreur = s.etat.value.erreur ?: "La mise à jour n'a pas abouti. Lucarne réessaiera."; null }
            return when (val r = s.recuperer(essayer)) { null -> Fin.PRET; "vide" -> Fin.VIDE; else -> { erreur = "Google est relié, mais : $r"; null } }
        } catch (e: CancellationException) { throw e } catch (e: Exception) { erreur = e.message ?: "Google ne répond pas."; return null } finally { code = null; occupe = false; aNoter = null; aTaper = false }
    }
    companion object { const val VIDE = "Ton compte Google est relié. Il n'a encore rien de Lucarne : remplis ton compte une dernière fois, il le gardera pour tes autres appareils."
        fun detail(e: SynchroGoogle.Etat) = (if (e.enfants.isEmpty()) "" else "Crée un code parental pour recevoir le profil enfant ${e.enfants.joinToString()}  ·  ") + etat(e)
        private fun etat(e: SynchroGoogle.Etat) = e.erreur ?: if (e.travail) "Mise à jour…" else if (e.le > 0) "À jour : ${dateFr(e.le / 1000)} à ${hhmm(e.le / 1000)}" else "Relié" }
}
