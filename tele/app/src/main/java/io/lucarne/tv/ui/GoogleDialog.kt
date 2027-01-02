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

/** Le code à valider chez Google. [onFin] : vrai si le compte IPTV est arrivé, faux si ce compte Google est encore vide. */
@Composable
fun GoogleDialog(suivi: SynchroGoogle?, essayer: (suspend (Account) -> Unit)?, onClose: () -> Unit, apercu: Google.Code? = null, apercuNote: String? = null, apercuTaper: Boolean = false, onFin: (Boolean) -> Unit) {
    val m = remember { GoogleModele(suivi, essayer) }; var tour by remember { mutableIntStateOf(0) }; val f = remember { FocusRequester() }
    LaunchedEffect(tour) { m.entrer()?.let { onFin(it == GoogleModele.Fin.PRET) } }; var perdu by remember { mutableStateOf(false) }; var saisie by remember { mutableStateOf("") }; val note = m.aNoter ?: apercuNote; val taper = m.aTaper || apercuTaper
    LaunchedEffect(m.code == null, m.erreur, note, taper, perdu) { delay(90); runCatching { f.requestFocus() } }
    val c = m.code ?: apercu
    Dialog(onDismissRequest = onClose, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) { Row(Modifier.width(700.dp).background(LucarneColors.Panel.copy(alpha = 0.98f), RoundedCornerShape(20.dp)).border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(20.dp)).padding(26.dp), horizontalArrangement = Arrangement.spacedBy(26.dp), verticalAlignment = Alignment.CenterVertically) {
        if (c != null) CodeQr(c.adresse, 190.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Se connecter avec Google", fontSize = LucarneType.Title, fontWeight = FontWeight.SemiBold)
            if (c != null) { Text("Avec ton téléphone, scanne ou ouvre ${c.adresse.removePrefix("https://").removePrefix("www.")}, tape ce code et choisis ton compte :", fontSize = LucarneType.Label, color = LucarneColors.Muted); Text(c.code, fontSize = 40.sp, lineHeight = 48.sp, maxLines = 1, softWrap = false, fontWeight = FontWeight.SemiBold, color = LucarneColors.Accent)
                Text("Si Google montre une case pour les fichiers de Lucarne, coche-la : tes comptes, tes favoris et tes reprises y sont gardés, chiffrés, dans ton Drive. Ne valide jamais un code que quelqu'un t'envoie.", fontSize = LucarneType.Caption, color = LucarneColors.Muted) }
            else if (note != null) { Text("Voici ton code Lucarne. Note-le : il ouvre tes affaires sur chaque nouvel appareil.", fontSize = LucarneType.Label, color = LucarneColors.Muted); Text(Coffret.lisible(note), fontSize = 40.sp, lineHeight = 48.sp, maxLines = 1, softWrap = false, fontWeight = FontWeight.SemiBold, color = LucarneColors.Accent)
                Text("Tout est chiffré avec lui : ni Google, ni personne d'autre ne peut lire ton fichier. Tu le retrouveras dans les réglages de tes appareils connectés.", fontSize = LucarneType.Caption, color = LucarneColors.Muted) }
            else if (taper && perdu) Text("Sans ce code, personne ne peut ouvrir ce que Google garde. Recommencer efface ce fichier : tu rempliras ton serveur une nouvelle fois, et tu auras un nouveau code. Tes appareils déjà connectés gardent leurs affaires, et te demanderont le nouveau code.", fontSize = LucarneType.Label, color = LucarneColors.Muted)
            else if (taper) { Text("Tape ton code Lucarne. Il est dans les réglages de tes appareils déjà connectés, à « Compte Google ».", fontSize = LucarneType.Label, color = LucarneColors.Muted)
                LucarneTextField(saisie, { saisie = it.uppercase() }, "Code Lucarne, 12 caractères", Modifier.focusRequester(f)); if (m.faux) Text("Ce n'est pas le bon code.", fontSize = LucarneType.Label, color = LucarneColors.Danger); if (m.occupe) Text("Vérification…", fontSize = LucarneType.Label, color = LucarneColors.Muted) }
            else Text(m.erreur ?: "Un instant…", fontSize = LucarneType.Label, color = if (m.erreur != null) LucarneColors.Danger else LucarneColors.Muted)
            Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) { if (note != null) { LucarneButton("C'est noté", Modifier.focusRequester(f), primary = true) { m.note() }; return@Row }
                if (taper && perdu) { LucarneButton("Garder le code", Modifier.focusRequester(f), primary = true) { perdu = false }; LucarneButton("Effacer et recommencer") { perdu = false; m.perdu() }; return@Row }
                if (taper) { LucarneButton("Valider", primary = true, enabled = !m.occupe) { m.taper(saisie) }; LucarneButton("Code perdu") { perdu = true }; LucarneButton("Annuler") { onClose() }; return@Row }
                if (m.erreur != null) LucarneButton("Réessayer", Modifier.focusRequester(f), primary = true) { tour++ }; LucarneButton(if (m.erreur != null) "Fermer" else "Annuler", if (m.erreur != null) Modifier else Modifier.focusRequester(f)) { onClose() } }
        } } }
}
