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
    var host by rememberSaveable { mutableStateOf("http://") }
    var user by rememberSaveable { mutableStateOf("") }
    var pass by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(Modifier.width(520.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            LucarneMark(size = 60.dp)
            Spacer(Modifier.height(4.dp))
            Text("Lucarne", fontSize = 40.sp, fontFamily = TitleFont, fontWeight = FontWeight.Normal, color = LucarneColors.Text)
            Text(if (addMode) "Nouveau profil Xtream Codes" else "Connexion Xtream Codes", color = LucarneColors.Muted, fontSize = LucarneType.Label)
            Spacer(Modifier.height(16.dp))

            LucarneTextField(name, { name = it }, "Nom du profil (facultatif, ex. Salon)")
            Spacer(Modifier.height(12.dp))
            LucarneTextField(host, { host = it.trim() }, "Adresse du serveur (ex. http://serveur.tld:8080)",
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
                    val h = host.trim().trimEnd('/')
                    if (!h.startsWith("http")) { error = "L'adresse doit commencer par http:// ou https://"; return@LucarneButton }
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
                if (!addMode) LucarneButton("Essayer la démo", enabled = !busy) { busy = true; scope.launch { prefs.saveAccount(io.lucarne.tv.data.Demo.account); onDone() } }
                if (addMode) LucarneButton("Annuler") { onCancel() }
            }
            if (error != null) {
                Spacer(Modifier.height(14.dp))
                Text(error!!, color = LucarneColors.Danger, fontSize = LucarneType.Label)
            }
        }
    }
}
