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
    var m3u by rememberSaveable { mutableStateOf(false) }
    var tel by remember { mutableStateOf(false) }; var goo by remember { mutableStateOf(false) }; var mot by rememberSaveable { mutableStateOf<String?>(null) }
    val premier = remember { androidx.compose.ui.focus.FocusRequester() }; val ctx = androidx.compose.ui.platform.LocalContext.current
    // D'abord son profil, puis les serveurs qu'on y range. Un profil déjà nommé passe directement à la suite.
    var serveur by rememberSaveable { mutableStateOf(addMode) }; var prenom by rememberSaveable { mutableStateOf("") }; var couleur by rememberSaveable { mutableStateOf(0) }; val saisir = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { if (!addMode) prefs.moi()?.let { prenom = it.nom; couleur = it.couleur; serveur = true } }
    LaunchedEffect(serveur) { kotlinx.coroutines.delay(80); runCatching { premier.requestFocus() } }
    fun entrer(a: Account) { busy = true; error = null; scope.launch { runCatching { repo.testAccount(a) }.onSuccess { prefs.saveAccount(a); onDone() }.onFailure { error = it.message ?: "Connexion impossible" }; busy = false } }
    if (tel) TelephoneDialog("Avec ton téléphone", "Lucarne sur l'iPhone envoie tout d'un coup. Sinon, recopie ce que ton fournisseur t'a donné. Un lien complet suffit aussi, colle-le dans l'adresse.",
        champsConnexion(), { v -> val a = compteSaisi(v, name); if (a.first != null) scope.launch { entrer(a.first!!) }; a.second },
        remember { io.lucarne.tv.data.Jumelage.jumeau(ctx, prefs, "tele", (ctx.applicationContext as? io.lucarne.tv.LucarneApp)?.phone, (ctx.applicationContext as? io.lucarne.tv.LucarneApp)?.google, { repo.testAccount(it) }) { scope.launch { tel = false; onDone() } } }) { tel = false }

    val app = ctx.applicationContext as? io.lucarne.tv.LucarneApp; val google = UiMode.preview || app?.google?.google?.possible == true
    if (goo) GoogleDialog(app?.google, { repo.testAccount(it) }, { goo = false }) { pret -> goo = false; if (pret) onDone() else { mot = GoogleModele.VIDE; scope.launch { prefs.moi()?.let { prenom = it.nom; couleur = it.couleur; serveur = true } } } }

    Row(Modifier.fillMaxSize().padding(horizontal = SafeH + 24.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(64.dp)) {
        Column(Modifier.weight(1f)) {
            LucarneMark(size = 104.dp)
            Spacer(Modifier.height(10.dp))
            Text(if (addMode) "Nouveau serveur" else "Lucarne", fontSize = if (addMode) 40.sp else 54.sp, lineHeight = 60.sp, fontFamily = TitleFont, fontWeight = FontWeight.Normal, color = LucarneColors.Text)
            Spacer(Modifier.height(8.dp))
            Text(if (!serveur) "Crée ton profil. Tu y rangeras tes serveurs IPTV, tes favoris et tes reprises." else if (addMode) "Il rejoint ceux que tu as déjà." else "Bonjour $prenom. Ajoute ton serveur IPTV, tu pourras en mettre d'autres dans les réglages.", color = LucarneColors.Text.copy(alpha = 0.86f), fontSize = LucarneType.TitleSmall, lineHeight = 26.sp)
            Spacer(Modifier.height(14.dp))
            if (serveur) Text("L'adresse du serveur, le nom d'utilisateur et le mot de passe sont dans le message de ton fournisseur. Un lien complet, collé dans l'adresse, remplit tout.", color = LucarneColors.Muted, fontSize = LucarneType.Body, lineHeight = 22.sp)
            mot?.let { Spacer(Modifier.height(14.dp)); Text(it, color = LucarneColors.Accent, fontSize = LucarneType.Body, lineHeight = 22.sp) }
        }
        if (!serveur) Column(Modifier.width(420.dp)) {
            fun creer() { if (prenom.isBlank()) runCatching { saisir.requestFocus() } else scope.launch { prefs.nommer(prenom, couleur); serveur = true } }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) { PastillePersonne(io.lucarne.tv.data.Personne("", prenom, couleur), 58.dp); LucarneTextField(prenom, { prenom = it.take(24) }, "Ton prénom", Modifier.weight(1f).focusRequester(saisir)) }
            ChoixTeinte(couleur, Modifier.padding(vertical = 18.dp)) { couleur = it }
            LucarneButton("Créer mon profil", Modifier.focusRequester(premier), enabled = !busy, primary = true) { creer() }
            Text("J'ai déjà un profil :", Modifier.padding(top = 30.dp, bottom = 9.dp), fontSize = LucarneType.Label, color = LucarneColors.Muted)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { LucarneButton("Avec mon iPhone", enabled = !busy) { tel = true }; if (google) LucarneButton("Avec Google", enabled = !busy) { goo = true } }
            Row(Modifier.padding(top = 30.dp)) { LucarneButton("Essayer la démo", enabled = !busy) { busy = true; scope.launch { prefs.enterDemo(); onDone() } } }
        } else Column(Modifier.width(420.dp)) {
            Row(Modifier.padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Pill("Compte Xtream", null, !m3u) { m3u = false; error = null }; Pill("Lien M3U", null, m3u) { m3u = true; error = null } }
            LucarneTextField(host, { v -> // un lien collé d'un coup remplit les trois champs ; tapé lettre à lettre, il est lu à la connexion
                val l = if (v.length - host.length > 8) io.lucarne.tv.data.LoginLink.read(v) else null
                if (l == null) host = v.trim() else { host = l.first; user = l.second; pass = l.third; m3u = false }
            }, if (m3u) "Lien M3U" else "Adresse du serveur", keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
            Spacer(Modifier.height(9.dp))
            if (m3u) LucarneTextField(guide, { guide = it.trim() }, "Adresse du guide XMLTV (facultatif)", keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri)) else {
                LucarneTextField(user, { user = it.trim() }, "Nom d'utilisateur")
                Spacer(Modifier.height(9.dp))
                LucarneTextField(pass, { pass = it.trim() }, "Mot de passe", password = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
            }
            Spacer(Modifier.height(9.dp))
            LucarneTextField(name, { name = it }, "Nom du serveur (facultatif)")
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LucarneButton(if (busy) "Connexion…" else "Ajouter ce serveur", enabled = !busy, primary = true) { val (c, e) = compteDepuis(m3u, host, guide, user, pass, name); error = e; c?.let(::entrer) }
                if (addMode) LucarneButton("Annuler") { onCancel() } else LucarneButton("Modifier mon profil", enabled = !busy) { serveur = false }
            }
            Text("Ou sans rien taper :", Modifier.padding(top = 14.dp, bottom = 7.dp), fontSize = LucarneType.Caption, color = LucarneColors.Muted)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LucarneButton("Avec mon téléphone", Modifier.focusRequester(premier), enabled = !busy) { tel = true }
                if (!addMode && google && mot == null) LucarneButton("Lier mon compte Google", enabled = !busy) { goo = true }
            }
            if (error != null) {
                Spacer(Modifier.height(14.dp))
                Text(error!!, color = LucarneColors.Danger, fontSize = LucarneType.Label)
            }
        }
    }
}

