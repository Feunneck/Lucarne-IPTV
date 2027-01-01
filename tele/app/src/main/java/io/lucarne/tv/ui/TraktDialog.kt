package io.lucarne.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.Text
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

@Composable
fun TraktDialog(suivi: TraktSuivi, onClose: () -> Unit) {
    val m = remember { TraktModele(suivi) }; val scope = rememberCoroutineScope(); var tel by remember { mutableStateOf(false) }; val f = remember { FocusRequester() }
    LaunchedEffect(m.etape, m.code == null, tel) { delay(90); runCatching { f.requestFocus() } }
    if (tel) { TelephoneDialog("Tes clés Trakt", "Colle les deux clés affichées sur la page de ton application Trakt.", listOf(SaisieTel.Champ("c", "Client ID"), SaisieTel.Champ("s", "Client Secret", secret = true)), { v -> m.cles(v["c"].orEmpty(), v["s"].orEmpty())?.let { return@TelephoneDialog it }; scope.launch { m.relier() }; null }) { tel = false }; return }
    Dialog(onDismissRequest = onClose) { Row(Modifier.width(700.dp).background(LucarneColors.Panel.copy(alpha = 0.98f), RoundedCornerShape(20.dp)).border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(20.dp)).padding(26.dp), horizontalArrangement = Arrangement.spacedBy(26.dp), verticalAlignment = Alignment.CenterVertically) {
        val c = m.code; (if (c != null) c.adresse.trimEnd('/') + "/" + c.code else if (m.etape == 0) Trakt.CREER else null)?.let { CodeQr(it, 190.dp) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(if (m.etape == 2) "Trakt est relié" else if (c != null) "Valide ce code sur Trakt" else "Relier Trakt", fontSize = LucarneType.Title, fontWeight = FontWeight.SemiBold)
            when { c != null -> { Text("Scanne, ou ouvre ${c.adresse.removePrefix("https://")}", fontSize = LucarneType.Label, color = LucarneColors.Muted); Text(c.code, fontSize = 44.sp, fontWeight = FontWeight.SemiBold, color = LucarneColors.Accent) }
                m.etape == 0 -> { Text("Crée une application gratuite sur la page du code, puis recopie ses deux clés :", fontSize = LucarneType.Label, color = LucarneColors.Muted); TraktModele.ETAPES.forEach { (a, b) -> Row { Text(a, Modifier.width(110.dp), fontSize = LucarneType.Label, color = LucarneColors.Muted); Text(b, fontSize = LucarneType.Label, color = LucarneColors.Accent) } } }
                m.etape == 1 -> Text("Les films et les épisodes vus ici seront notés sur ton compte, et ceux vus ailleurs se cocheront ici.", fontSize = LucarneType.Label, color = LucarneColors.Muted)
                else -> Text("Ce que regarde le profil qui l'a relié est noté tout seul, avec l'endroit où il s'est arrêté.", fontSize = LucarneType.Label, color = LucarneColors.Muted) }
            m.erreur?.let { Text(it, fontSize = LucarneType.Label, color = LucarneColors.Danger) }
            Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) { when { c != null -> LucarneButton("Annuler", Modifier.focusRequester(f)) { onClose() }
                m.etape == 0 -> { LucarneButton("Envoyer les clés depuis mon téléphone", Modifier.focusRequester(f), primary = true) { tel = true } }
                m.etape == 1 -> { LucarneButton("Afficher un code", Modifier.focusRequester(f), primary = true) { scope.launch { m.relier() } }; LucarneButton("Changer les clés") { m.oublier(true) } }
                else -> { LucarneButton("Fermer", Modifier.focusRequester(f), primary = true) { onClose() }; LucarneButton("Ne plus relier") { m.oublier(false) } } } }
        } } }
}
