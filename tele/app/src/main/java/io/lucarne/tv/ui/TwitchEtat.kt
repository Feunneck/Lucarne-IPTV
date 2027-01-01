package io.lucarne.tv.ui

import androidx.compose.runtime.*
import io.lucarne.tv.data.Twitch
import kotlinx.coroutines.*

/** Ce que montre l'onglet Twitch, le même sur la télé et sur le téléphone. */
class TwitchModele(val twitch: Twitch?, debut: Etape? = null) {
    enum class Etape { CLIENT, RELIER, CODE, PRET }
    var etape by mutableStateOf(debut ?: depart()); private set
    var suivis by mutableStateOf<List<Twitch.Direct>?>(null); var tendances by mutableStateOf<List<Twitch.Direct>?>(null); var jeux by mutableStateOf<List<Twitch.Jeu>>(emptyList())
    var code by mutableStateOf<Twitch.Code?>(null); var erreur by mutableStateOf<String?>(null); var occupe by mutableStateOf(false); var nom by mutableStateOf(twitch?.nom)
    private var lu = 0L
    private fun depart() = when { twitch == null || twitch.relie -> Etape.PRET; twitch.pret -> Etape.RELIER; else -> Etape.CLIENT }

    fun poserClient(v: String): Boolean { if (!Regex("[a-z0-9]{20,40}").matches(v.trim())) { erreur = "Un Client ID compte environ 30 lettres et chiffres, sans espace."; return false }; twitch?.client = v; erreur = null; etape = Etape.RELIER; return true }
    fun changerClient() { erreur = null; etape = Etape.CLIENT }
    /** Demande un code, puis attend que l'utilisateur l'ait validé chez Twitch. À lancer dans la vie de l'écran : le quitter arrête l'attente. */
    suspend fun relier() { val t = twitch ?: return; occupe = true; erreur = null
        try { val c = withContext(Dispatchers.IO) { t.demanderCode() }; if (c == null) { erreur = "Twitch n'a pas accepté ce Client ID, ou Internet ne répond pas. Vérifie-le, et que l'application créée est bien de type « Public »."; return }
            code = c; etape = Etape.CODE; occupe = false; val fin = System.currentTimeMillis() + c.expire * 1000L
            while (System.currentTimeMillis() < fin) { delay(c.pause * 1000L); when (withContext(Dispatchers.IO) { t.verifier(c) }) { Twitch.Reponse.RELIE -> { nom = t.nom; code = null; etape = Etape.PRET; charger(true); return }; Twitch.Reponse.REFUS -> break; else -> {} } }
            erreur = "Le code n'est plus valable. Demande-en un nouveau."; etape = Etape.RELIER
        } finally { occupe = false; if (etape == Etape.CODE) { code = null; etape = Etape.RELIER } }
    }
    suspend fun charger(force: Boolean = false) { val t = twitch ?: return; if (etape != Etape.PRET || !force && System.currentTimeMillis() - lu < 60_000) return
        coroutineScope { val a = async(Dispatchers.IO) { t.suivis() }; val b = async(Dispatchers.IO) { t.tendances() }; val c = async(Dispatchers.IO) { if (jeux.isEmpty()) t.jeux() else null }; a.await()?.let { suivis = it; lu = System.currentTimeMillis() }; b.await()?.let { tendances = it }; c.await()?.let { jeux = it } }
        if (!t.relie) { etape = depart(); erreur = "Ton compte Twitch n'est plus relié." } else if (suivis == null && tendances == null) erreur = "Twitch ne répond pas pour le moment." else erreur = null; nom = t.nom }
    suspend fun jeu(j: Twitch.Jeu) = withContext(Dispatchers.IO) { twitch?.tendances(null, j.id) }
    suspend fun chercher(q: String) = withContext(Dispatchers.IO) { twitch?.chercher(q) }
    suspend fun oublier() { withContext(Dispatchers.IO) { twitch?.oublier() }; suivis = null; tendances = null; lu = 0; nom = null; etape = depart() }

    companion object {
        const val CREER = "https://dev.twitch.tv/console/apps/create"
        /** Ce qu'il faut remplir chez Twitch, mot pour mot. */
        val ETAPES = listOf("Ouvre la page de Twitch et connecte-toi (Twitch demande d'avoir activé la validation en deux étapes)." to null,
            "Nom" to "Lucarne de (ton pseudo)", "URL de redirection OAuth" to "http://localhost", "Catégorie" to "Application Integration", "Type de client" to "Public", "Clique sur Créer, puis Gérer, et copie l'« ID client ». Ne crée pas de « secret », Lucarne n'en a pas besoin." to null)
        @Volatile private var unique: TwitchModele? = null
        fun de(ctx: android.content.Context) = if (UiMode.preview) essai ?: TwitchModele(null) else unique ?: TwitchModele(Twitch.de(ctx)).also { unique = it }
        /** Captures : un contenu inventé. */
        var essai: TwitchModele? = null
        /** La liste d'où l'on vient : gauche et droite y passent d'une chaîne à l'autre. */
        var file: List<String> = emptyList()
    }
}
