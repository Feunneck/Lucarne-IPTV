package io.lucarne.tv.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    Row(Modifier.fillMaxSize().padding(horizontal = SafeH + 24.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(64.dp)) {
        Column(Modifier.weight(1f)) {
            LucarneMark(size = 104.dp)
            Spacer(Modifier.height(10.dp))
            Text(if (addMode) "Nouveau profil" else "Lucarne", fontSize = if (addMode) 40.sp else 54.sp, lineHeight = 60.sp, fontFamily = TitleFont, fontWeight = FontWeight.Normal, color = LucarneColors.Text)
            Spacer(Modifier.height(8.dp))
            Text("Tes chaînes, tes films et tes séries, avec l'abonnement que tu as déjà.", color = LucarneColors.Text.copy(alpha = 0.86f), fontSize = LucarneType.TitleSmall, lineHeight = 26.sp)
            Spacer(Modifier.height(14.dp))
            Text("Tu as un lien M3U ? Colle-le en entier dans l'adresse : l'utilisateur et le mot de passe se remplissent tout seuls.", color = LucarneColors.Muted, fontSize = LucarneType.Body, lineHeight = 22.sp)
        }
        Column(Modifier.width(420.dp)) {
            LucarneTextField(name, { name = it }, "Nom du profil (facultatif, ex. Salon)")
            Spacer(Modifier.height(12.dp))
            LucarneTextField(host, { v ->
                // un lien collé d'un coup remplit les trois champs ; tapé lettre à lettre, il est lu à la connexion
                val l = if (v.length - host.length > 8) io.lucarne.tv.data.LoginLink.read(v) else null
                if (l == null) host = v.trim() else { host = l.first; user = l.second; pass = l.third }
            }, "Adresse du serveur, ou lien M3U complet",
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
            Spacer(Modifier.height(12.dp))
            LucarneTextField(user, { user = it.trim() }, "Nom d'utilisateur")
            Spacer(Modifier.height(12.dp))
            LucarneTextField(pass, { pass = it.trim() }, "Mot de passe", password = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
            Spacer(Modifier.height(22.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LucarneButton(if (busy) "Connexion…" else "Se connecter", enabled = !busy) {
                    error = null
                    io.lucarne.tv.data.LoginLink.read(host)?.let { host = it.first; user = it.second; pass = it.third }
                    val h = io.lucarne.tv.data.LoginLink.host(host)
                    if (h == null) { error = "Vérifie l'adresse du serveur, par exemple serveur.tld:8080"; return@LucarneButton }
                    if (user.isBlank() || pass.isBlank()) { error = "Utilisateur et mot de passe obligatoires"; return@LucarneButton }
                    busy = true
                    scope.launch {
                        val account = Account(h, user, pass, name.trim())
                        runCatching { repo.testAccount(account) }
                            .onSuccess { prefs.saveAccount(account); onDone() }
                            .onFailure { error = it.message ?: "Connexion impossible" }
                        busy = false
                    }
                }
                if (!addMode) LucarneButton("Essayer la démo", enabled = !busy) { busy = true; scope.launch { prefs.enterDemo(); onDone() } }
                if (addMode) LucarneButton("Annuler") { onCancel() }
            }
            if (error != null) {
                Spacer(Modifier.height(14.dp))
                Text(error!!, color = LucarneColors.Danger, fontSize = LucarneType.Label)
            }
        }
    }
}
