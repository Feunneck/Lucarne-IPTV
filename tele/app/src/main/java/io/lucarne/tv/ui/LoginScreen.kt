package io.lucarne.tv.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import io.lucarne.tv.data.Account
import io.lucarne.tv.data.Prefs
import io.lucarne.tv.data.Repository
import kotlinx.coroutines.launch

@Composable
fun LoginScreen(prefs: Prefs, repo: Repository, addMode: Boolean = false, onCancel: () -> Unit = {}, onDone: () -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var host by rememberSaveable { mutableStateOf("") }
    var user by rememberSaveable { mutableStateOf("") }
    var pass by rememberSaveable { mutableStateOf("") }
    var guide by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    var choix by rememberSaveable { mutableIntStateOf(0) }   // 0 : à choisir, 1 : Xtream, 2 : M3U
    var tel by remember { mutableStateOf(false) }
    val premier = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(choix) { kotlinx.coroutines.delay(80); runCatching { premier.requestFocus() } }
    androidx.activity.compose.BackHandler(choix != 0) { choix = 0; error = null }
    fun entrer(a: Account) { busy = true; error = null; scope.launch { runCatching { repo.testAccount(a) }.onSuccess { prefs.saveAccount(a); onDone() }.onFailure { error = it.message ?: "Connexion impossible" }; busy = false } }
    if (tel) TelephoneDialog(if (choix == 2) "Ton lien M3U" else "Ton compte", if (choix == 2) "Colle le lien de ta liste." else "Recopie ce que ton fournisseur t'a donné. Un lien complet suffit aussi, colle-le dans l'adresse.",
        if (choix == 2) listOf(champ("lien", "Lien M3U"), champ("guide", "Adresse du guide XMLTV (facultatif)", libre = true)) else listOf(champ("lien", "Adresse du serveur"), champ("user", "Nom d'utilisateur", libre = true), champ("pass", "Mot de passe", secret = true, libre = true)),
        { v -> val a = compteDepuis(choix == 2, v["lien"].orEmpty(), v["guide"].orEmpty(), v["user"].orEmpty(), v["pass"].orEmpty(), name); if (a.first != null) scope.launch { entrer(a.first!!) }; a.second }) { tel = false }

    Row(Modifier.fillMaxSize().padding(horizontal = SafeH + 24.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(64.dp)) {
        Column(Modifier.weight(1f)) {
            LucarneMark(size = 104.dp)
            Spacer(Modifier.height(10.dp))
            Text(if (addMode) "Nouveau profil" else "Lucarne", fontSize = if (addMode) 40.sp else 54.sp, lineHeight = 60.sp, fontFamily = TitleFont, fontWeight = FontWeight.Normal, color = LucarneColors.Text)
            Spacer(Modifier.height(8.dp))
            Text("Tes chaînes, tes films et tes séries, avec l'abonnement que tu as déjà.", color = LucarneColors.Text.copy(alpha = 0.86f), fontSize = LucarneType.TitleSmall, lineHeight = 26.sp)
            Spacer(Modifier.height(14.dp))
Text(when (choix) { 0 -> "Comment te connectes-tu ?"; 1 -> "L'adresse du serveur, le nom d'utilisateur et le mot de passe sont dans le message de ton fournisseur. Un lien complet, collé dans l'adresse, remplit tout."; else -> "Le lien se termine souvent par .m3u ou .m3u8. Le guide des programmes est lu dans la liste quand elle l'annonce." }, color = LucarneColors.Muted, fontSize = LucarneType.Body, lineHeight = 22.sp)
        }
        Column(Modifier.width(420.dp)) {
            if (choix == 0) Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                ListRow("Compte Xtream", Modifier.focusRequester(premier), secondary = "Serveur, utilisateur et mot de passe") { choix = 1 }
                ListRow("Lien M3U", secondary = "L'adresse d'une liste de chaînes, avec ou sans guide") { choix = 2 }
                if (addMode) ListRow("Annuler") { onCancel() } else ListRow("Essayer la démo", secondary = "Un catalogue inventé, sans compte") { if (!busy) { busy = true; scope.launch { prefs.enterDemo(); onDone() } } }
            } else {
            LucarneButton("Remplir depuis mon téléphone", Modifier.focusRequester(premier), enabled = !busy) { tel = true }
            Spacer(Modifier.height(16.dp))
            LucarneTextField(host, { v -> // un lien collé d'un coup remplit les trois champs ; tapé lettre à lettre, il est lu à la connexion
                val l = if (v.length - host.length > 8) io.lucarne.tv.data.LoginLink.read(v) else null
                if (l == null) host = v.trim() else { host = l.first; user = l.second; pass = l.third; choix = 1 }
            }, if (choix == 2) "Lien M3U" else "Adresse du serveur", keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
            Spacer(Modifier.height(12.dp))
            if (choix == 2) LucarneTextField(guide, { guide = it.trim() }, "Adresse du guide XMLTV (facultatif)", keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri)) else {
                LucarneTextField(user, { user = it.trim() }, "Nom d'utilisateur")
                Spacer(Modifier.height(12.dp))
                LucarneTextField(pass, { pass = it.trim() }, "Mot de passe", password = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
            }
            Spacer(Modifier.height(12.dp))
            LucarneTextField(name, { name = it }, "Nom du compte (facultatif, ex. Salon)")
            Spacer(Modifier.height(22.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LucarneButton(if (busy) "Connexion…" else "Se connecter", enabled = !busy, primary = true) { val (c, e) = compteDepuis(choix == 2, host, guide, user, pass, name); error = e; c?.let(::entrer) }
                LucarneButton("Retour") { choix = 0; error = null }
            }
            }
            if (error != null) {
                Spacer(Modifier.height(14.dp))
                Text(error!!, color = LucarneColors.Danger, fontSize = LucarneType.Label)
            }
        }
    }
}

private fun champ(cle: String, nom: String, secret: Boolean = false, libre: Boolean = false) = io.lucarne.tv.data.SaisieTel.Champ(cle, nom, secret, libre)
/** Le compte tel qu'il a été saisi, ou ce qui ne va pas. Un lien Xtream collé côté M3U est reconnu, et l'inverse aussi. */
fun compteDepuis(m3u: Boolean, lien: String, guide: String, user: String, pass: String, nom: String): Pair<Account?, String?> {
    io.lucarne.tv.data.LoginLink.read(lien)?.let { return Account(it.first, it.second, it.third, nom.trim()) to null }
    if (m3u || io.lucarne.tv.data.M3u.fichier(lien) && user.isBlank()) { val l = io.lucarne.tv.data.M3u.lien(lien) ?: return null to "Colle le lien en entier, avec http:// ou https://"
        if (guide.isNotBlank() && !io.lucarne.tv.data.M3u.web(guide)) return null to "L'adresse du guide doit commencer par http:// ou https://"; return io.lucarne.tv.data.M3u.compte(l, guide.trim(), nom.trim()) to null }
    val h = io.lucarne.tv.data.LoginLink.host(lien) ?: return null to "Vérifie l'adresse du serveur, par exemple serveur.tld:8080"
    return if (user.isBlank() || pass.isBlank()) null to "Utilisateur et mot de passe obligatoires" else Account(h, user.trim(), pass.trim(), nom.trim()) to null
}
