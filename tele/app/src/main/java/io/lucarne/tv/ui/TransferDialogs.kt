package io.lucarne.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.Text
import io.lucarne.tv.data.Prefs
import io.lucarne.tv.data.PrefsTransfer
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
private fun DialogBox(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.width(560.dp).background(LucarneColors.Panel.copy(alpha = 0.97f), RoundedCornerShape(20.dp))
        .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(20.dp)).padding(24.dp), content = content)
}

/** Envoi : code à 4 chiffres en grand + adresse, tant que la fenêtre est ouverte (5 min au plus). */
@Composable
fun SendPrefsDialog(prefs: Prefs, onClose: () -> Unit) {
    val ctx = LocalContext.current
    var status by remember { mutableStateOf<String?>(null) }
    val sender = remember { PrefsTransfer.Sender(ctx.applicationContext, prefs) { status = it } }
    var ok by remember { mutableStateOf(true) }
    DisposableEffect(Unit) { ok = sender.start(); onDispose { sender.stop() } }
    val close = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(80); runCatching { close.requestFocus() } }
    Dialog(onDismissRequest = onClose) {
        DialogBox {
            Text("Envoyer mes préférences", fontSize = LucarneType.Title, fontWeight = FontWeight.SemiBold)
            Text("Reprises, favoris, vus, qualités, catégories masquées — jamais le compte", fontSize = LucarneType.Caption, color = LucarneColors.Muted)
            Spacer(Modifier.height(18.dp))
            if (!ok) Text("Impossible d'ouvrir l'envoi sur ce réseau.", color = LucarneColors.Danger)
            else {
                Text("Sur l'autre appareil : Réglages › Sauvegarde › Recevoir d'un autre appareil, puis ce code :", fontSize = LucarneType.Label)
                Spacer(Modifier.height(12.dp))
                Text(sender.code.toCharArray().joinToString("  "), fontSize = 44.sp, fontWeight = FontWeight.SemiBold, color = LucarneColors.Accent2,
                    modifier = Modifier.align(Alignment.CenterHorizontally))
                Spacer(Modifier.height(10.dp))
                Text("Adresse de cet appareil : ${PrefsTransfer.localIp() ?: "?"}" + if (sender.port != PrefsTransfer.PORT) " (port ${sender.port})" else "",
                    fontSize = LucarneType.Caption, color = LucarneColors.Muted)
                Text("L'envoi s'arrête dans 5 minutes, ou après un envoi réussi.", fontSize = LucarneType.Caption, color = LucarneColors.Muted)
            }
            status?.let { Spacer(Modifier.height(10.dp)); Text(it, fontSize = LucarneType.Body, color = LucarneColors.Accent2) }
            Spacer(Modifier.height(18.dp))
            LucarneButton("Fermer", modifier = Modifier.focusRequester(close)) { onClose() }
        }
    }
}

/** Réception : appareils trouvés sur le réseau (ou adresse tapée), puis le code. */
@Composable
fun ReceivePrefsDialog(prefs: Prefs, onDone: (String) -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val found = remember { mutableStateListOf<PrefsTransfer.Found>() }
    DisposableEffect(Unit) {
        val f = PrefsTransfer.Finder(ctx.applicationContext) { x -> scope.launch { if (found.none { it.host == x.host && it.port == x.port }) found += x } }
        f.start(); onDispose { f.stop() }
    }
    var host by remember { mutableStateOf("") }
    var port by remember { mutableIntStateOf(PrefsTransfer.PORT) }
    var code by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    // focus de départ sur un bouton (sur un champ, le clavier Fire TV s'ouvrait d'office) ; puis sur le 1er appareil trouvé
    val startFocus = remember { FocusRequester() }
    val firstFound = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(80); runCatching { startFocus.requestFocus() } }
    LaunchedEffect(found.isNotEmpty()) { if (found.isNotEmpty()) { delay(50); runCatching { firstFound.requestFocus() } } }
    Dialog(onDismissRequest = onClose) {
        DialogBox {
            Text("Recevoir d'un autre appareil", fontSize = LucarneType.Title, fontWeight = FontWeight.SemiBold)
            Text("Ouvre d'abord « Envoyer mes préférences » sur l'autre appareil", fontSize = LucarneType.Caption, color = LucarneColors.Muted)
            Spacer(Modifier.height(14.dp))
            if (found.isEmpty()) Text("Recherche des appareils sur le réseau…", fontSize = LucarneType.Label, color = LucarneColors.Muted)
            found.forEachIndexed { i, f -> ListRow(f.name, secondary = f.host, selected = host == f.host && port == f.port,
                modifier = if (i == 0) Modifier.focusRequester(firstFound) else Modifier) { host = f.host; port = f.port } }
            Spacer(Modifier.height(8.dp))
            LucarneTextField(host, { host = it.trim() }, "Ou adresse de l'autre appareil (ex. 192.168.1.20)", keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
            Spacer(Modifier.height(8.dp))
            LucarneTextField(code, { code = it.filter(Char::isDigit).take(4) }, "Code affiché sur l'autre appareil", keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
            error?.let { Spacer(Modifier.height(8.dp)); Text(it, color = LucarneColors.Danger, fontSize = LucarneType.Label) }
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LucarneButton(if (busy) "Réception…" else "Recevoir", enabled = !busy && host.isNotBlank() && code.length == 4, primary = true) {
                    busy = true; error = null
                    scope.launch {
                        val h = host.substringBefore(':'); val p = host.substringAfter(':', "").toIntOrNull() ?: port
                        val e = PrefsTransfer.receive(ctx.applicationContext, prefs, h, p, code)
                        busy = false
                        if (e == null) onDone("Préférences reçues de $h") else error = e
                    }
                }
                LucarneButton("Annuler", modifier = Modifier.focusRequester(startFocus)) { onClose() }
            }
        }
    }
}

/**
 * Réglages › TMDB : la clé intégrée sert par défaut ; on peut en saisir une autre (télécommande), la tester avant de
 * l'enregistrer, ou revenir à la clé intégrée. La clé n'est jamais affichée en clair ni écrite dans un journal.
 */
@Composable
fun TmdbKeyDialog(repo: io.lucarne.tv.data.Repository, onDone: (String) -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val custom = remember { io.lucarne.tv.data.TmdbKey.custom(ctx) }
    val builtIn = io.lucarne.tv.BuildConfig.TMDB_API_KEY.isNotBlank()
    var key by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val start = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(80); runCatching { start.requestFocus() } }
    fun test(candidate: String) { result = "Test en cours…"; scope.launch { result = repo.tmdb?.test(candidate) ?: "TMDB indisponible" } }
    Dialog(onDismissRequest = onClose) {
        DialogBox {
            Text("Fiches TMDB", fontSize = LucarneType.Title, fontWeight = FontWeight.Bold)
            Text("Logos des titres, images de fond, distribution, épisodes, tendances et sagas. " +
                (if (custom) "Une clé personnelle est enregistrée sur cet appareil." else if (builtIn) "La clé intégrée à l'appli est utilisée." else "Aucune clé pour l'instant."),
                fontSize = LucarneType.Label, color = LucarneColors.Muted)
            Spacer(Modifier.height(12.dp))
            LucarneTextField(key, { key = it.trim() }, "Autre clé API TMDB (v3, 32 caractères)", password = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
            result?.let { Spacer(Modifier.height(8.dp)); Text(it, fontSize = LucarneType.Label, color = Color.White) }
            Spacer(Modifier.height(16.dp))
            ButtonRow {
                LucarneButton("Tester la clé", modifier = Modifier.focusRequester(start)) { test(key.ifBlank { io.lucarne.tv.data.TmdbKey.get(ctx) }) }
                LucarneButton("Enregistrer", enabled = key.length == 32, primary = true) { io.lucarne.tv.data.TmdbKey.set(ctx, key); onDone("Clé TMDB personnelle enregistrée") }
                if (custom) LucarneButton("Revenir à la clé intégrée") { io.lucarne.tv.data.TmdbKey.set(ctx, null); onDone("Clé TMDB intégrée rétablie") }
                LucarneButton("Fermer") { onClose() }
            }
        }
    }
}

@Composable
fun SportKeyDialog(onDone: (String) -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val has = remember { io.lucarne.tv.data.SportKey.get(ctx) != null }
    var key by remember { mutableStateOf("") }
    val start = remember { FocusRequester() }
    // focus de départ sur un bouton : sur le champ, le clavier Fire TV s'ouvrait d'office
    LaunchedEffect(Unit) { delay(80); runCatching { start.requestFocus() } }
    Dialog(onDismissRequest = onClose) {
        DialogBox {
            Text("Calendrier sportif", fontSize = LucarneType.Title, fontWeight = FontWeight.SemiBold)
            Text("Matchs, écussons et scores du football (Ligue 1, Ligue des champions, Premier League, Liga, Serie A, Bundesliga…). " +
                "Crée une clé gratuite sur football-data.org (« Register »), elle arrive par e-mail ; tape-la ici.",
                fontSize = LucarneType.Caption, color = LucarneColors.Muted)
            Spacer(Modifier.height(12.dp))
            Text(if (has) "Une clé est enregistrée sur cet appareil." else "Aucune clé pour l'instant : l'écran Sport utilise le guide des chaînes seulement.",
                fontSize = LucarneType.Label, color = if (has) LucarneColors.Accent2 else LucarneColors.Text)
            Spacer(Modifier.height(8.dp))
            LucarneTextField(key, { key = it.trim() }, if (has) "Nouvelle clé (remplace l'ancienne)" else "Clé football-data.org", password = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LucarneButton("Enregistrer", enabled = key.length >= 16, primary = true) {
                    io.lucarne.tv.data.SportKey.set(ctx, key); onDone("Clé du calendrier sportif enregistrée")
                }
                if (has) LucarneButton("Effacer la clé") { io.lucarne.tv.data.SportKey.set(ctx, null); onDone("Clé du calendrier sportif effacée") }
                LucarneButton("Annuler", modifier = Modifier.focusRequester(start)) { onClose() }
            }
        }
    }
}

/** Le code à taper une seule fois sur l'iPhone ; la fenêtre dit quand c'est fait. */
@Composable
fun PhonePairDialog(phone: io.lucarne.tv.data.PhoneLink, onClose: () -> Unit) {
    val code = remember { phone.openPairing() }
    val state by phone.state.collectAsState()
    DisposableEffect(Unit) { onDispose { phone.closePairing() } }
    val close = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(80); runCatching { close.requestFocus() } }
    Dialog(onDismissRequest = onClose) {
        DialogBox {
            val done = state.justPaired
            Text(if (done == null) "Relier ton téléphone" else "C'est relié", fontSize = LucarneType.Title, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(10.dp))
            if (done == null) {
                Text("Sur le téléphone, ouvre Lucarne, puis Réglages et « Lucarne sur la télé ». Il doit être sur le même Wi-Fi.", fontSize = LucarneType.Label, color = LucarneColors.Muted)
                Spacer(Modifier.height(16.dp))
                Text(code, fontSize = 52.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 10.sp, color = LucarneColors.Accent, modifier = Modifier.align(Alignment.CenterHorizontally))
            } else Text("$done et cette télé partagent maintenant tes reprises, tes favoris et tes épisodes vus.", fontSize = LucarneType.Label, color = LucarneColors.Muted)
            Spacer(Modifier.height(18.dp))
            LucarneButton(if (done == null) "Annuler" else "Fermer", modifier = Modifier.focusRequester(close)) { onClose() }
        }
    }
}

/** Clé OpenSubtitles : gratuite, personnelle, gardée sur cet appareil seulement. */
@Composable
fun SubsKeyDialog(onDone: (String) -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val has = remember { io.lucarne.tv.data.SubsKey.get(ctx) != null }
    var key by remember { mutableStateOf("") }
    val start = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(80); runCatching { start.requestFocus() } }
    Dialog(onDismissRequest = onClose) {
        DialogBox {
            Text("Sous-titres OpenSubtitles", fontSize = LucarneType.Title, fontWeight = FontWeight.SemiBold)
            Text("Crée un compte gratuit sur opensubtitles.com, puis une clé (« API consumers »), et tape-la ici. Pendant un film ou un épisode : Options, « Chercher des sous-titres ».", fontSize = LucarneType.Caption, color = LucarneColors.Muted)
            Spacer(Modifier.height(12.dp))
            LucarneTextField(key, { key = it.trim() }, if (has) "Nouvelle clé (remplace l'ancienne)" else "Clé OpenSubtitles", password = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LucarneButton("Enregistrer", enabled = key.length >= 16, primary = true) { io.lucarne.tv.data.SubsKey.set(ctx, key); onDone("Clé OpenSubtitles enregistrée") }
                if (has) LucarneButton("Effacer la clé") { io.lucarne.tv.data.SubsKey.set(ctx, null); onDone("Clé OpenSubtitles effacée") }
                LucarneButton("Annuler", modifier = Modifier.focusRequester(start)) { onClose() }
            }
        }
    }
}

/** Choix d'un fichier de sous-titres français pour le titre en cours. */
@Composable
fun SubtitlesDialog(title: String, year: Int?, tmdb: Int, episode: Pair<Int, Int>?, onPick: (java.io.File) -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val api = remember { io.lucarne.tv.data.OpenSubs(io.lucarne.tv.data.SubsKey.get(ctx).orEmpty()) }
    var list by remember { mutableStateOf<List<io.lucarne.tv.data.OpenSubs.Choice>?>(null) }
    var note by remember { mutableStateOf<String?>("Recherche…") }
    var busy by remember { mutableStateOf(false) }
    val close = remember { FocusRequester() }; val first = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(80); runCatching { close.requestFocus() }
        try { val l = api.search(title, year, tmdb, episode, "fr"); list = l; note = if (l.isEmpty()) "Aucun sous-titre français trouvé." else null; if (l.isNotEmpty()) { delay(60); runCatching { first.requestFocus() } } }
        catch (e: io.lucarne.tv.data.OpenSubs.Failure) { note = e.message }
    }
    Dialog(onDismissRequest = onClose) {
        DialogBox {
            Text("Sous-titres français", fontSize = LucarneType.Title, fontWeight = FontWeight.SemiBold)
            Text(title + (episode?.let { " · S${it.first} E${it.second}" } ?: ""), fontSize = LucarneType.Caption, color = LucarneColors.Muted, maxLines = 1)
            Spacer(Modifier.height(12.dp))
            note?.let { Text(it, fontSize = LucarneType.Label, color = LucarneColors.Muted) }
            list?.take(30)?.let { l -> androidx.compose.foundation.lazy.LazyColumn(Modifier.heightIn(max = 260.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                items(l.size) { i -> val c = l[i]
                    ListRow(c.name, secondary = listOfNotNull("${fmtCount(c.downloads)} téléchargements", "sourds et malentendants".takeIf { c.hearing }, "traduction automatique".takeIf { c.machine }).joinToString(" · "),
                        modifier = if (i == 0) Modifier.focusRequester(first) else Modifier) {
                        if (!busy) { busy = true; note = "Téléchargement…"; scope.launch {
                            try { val t = api.download(c); val f = java.io.File(ctx.cacheDir, "sous-titres-${c.id}.srt"); kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { ctx.cacheDir.listFiles { x -> x.name.startsWith("sous-titres-") }?.forEach { it.delete() }; f.writeText(t) }; onPick(f) }
                            catch (e: io.lucarne.tv.data.OpenSubs.Failure) { note = e.message; busy = false } } }
                    } }
            } }
            Spacer(Modifier.height(16.dp))
            LucarneButton("Fermer", modifier = Modifier.focusRequester(close)) { onClose() }
        }
    }
}
