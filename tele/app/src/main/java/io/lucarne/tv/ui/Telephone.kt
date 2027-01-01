package io.lucarne.tv.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.Text
import io.lucarne.tv.data.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.input.key.onPreviewKeyEvent

/** Un QR code sur fond clair, marge comprise. */
@Composable
fun CodeQr(texte: String, taille: Dp, modifier: Modifier = Modifier) {
    val m = remember(texte) { Qr.coder(texte) } ?: return
    Canvas(modifier.size(taille).background(Color.White, RoundedCornerShape(12.dp))) { val n = m.size + 6; val c = size.width / n
        // un pixel de recouvrement : aucun filet clair entre deux cases
        for (y in m.indices) for (x in m.indices) if (m[y][x]) drawRect(Color.Black, Offset((x + 3) * c, (y + 3) * c), Size(c + 0.6f, c + 0.6f)) }
}

/** Fenêtre « Depuis ton téléphone » : un QR code à scanner, une page qui s'ouvre sur le téléphone, et le texte arrive ici. */
@Composable
fun TelephoneDialog(titre: String, aide: String, champs: List<SaisieTel.Champ>, recu: (Map<String, String>) -> String?, onClose: () -> Unit) {
    var fini by remember { mutableStateOf<Map<String, String>?>(null) }
    val s = remember { runCatching { SaisieTel(titre, aide, champs) { v -> val e = recu(v); if (e == null) fini = v; e } }.getOrNull() }
    DisposableEffect(Unit) { onDispose { s?.close() } }; LaunchedEffect(fini) { if (fini != null) onClose() }; LaunchedEffect(Unit) { delay(10 * 60_000); onClose() }
    val f = remember { FocusRequester() }; LaunchedEffect(Unit) { delay(80); runCatching { f.requestFocus() } }
    Dialog(onDismissRequest = onClose) {
        Row(Modifier.width(680.dp).background(LucarneColors.Panel.copy(alpha = 0.98f), RoundedCornerShape(20.dp)).border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(20.dp)).padding(26.dp), horizontalArrangement = Arrangement.spacedBy(26.dp)) {
            s?.adresse?.let { CodeQr(it, 220.dp) }
            Column(Modifier.weight(1f)) {
                Text(titre, fontSize = LucarneType.Title, fontWeight = FontWeight.SemiBold); Spacer(Modifier.height(8.dp))
                Text(if (s?.adresse == null) "La télé n'est pas sur un réseau local : tape le texte ici à la place." else "Scanne ce code avec l'appareil photo de ton téléphone, sur le même Wi-Fi. Une page s'ouvre : remplis-la, elle s'envoie ici.", fontSize = LucarneType.Label, color = LucarneColors.Muted)
                s?.adresse?.let { Spacer(Modifier.height(10.dp)); Text("Ou ouvre $it", fontSize = LucarneType.Caption, color = LucarneColors.Muted) }
                Spacer(Modifier.height(20.dp)); LucarneButton("Annuler", Modifier.focusRequester(f)) { onClose() }
            }
        }
    }
}

/** Les quatre chiffres du code parental, au pavé affiché ou aux touches de la télécommande. [creer] le demande deux fois. */
@Composable
fun CodeDialog(titre: String, creer: Boolean = false, onClose: () -> Unit, onOk: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current; val scope = rememberCoroutineScope()
    var v by remember { mutableStateOf("") }; var premier by remember { mutableStateOf<String?>(null) }; var mot by remember { mutableStateOf<String?>(null) }; var occupe by remember { mutableStateOf(false) }
    val f = remember { FocusRequester() }; LaunchedEffect(Unit) { delay(80); runCatching { f.requestFocus() } }
    fun taper(c: Char) { if (occupe || v.length >= 4) return; v += c; if (v.length < 4) return; val x = v
        if (creer) { if (premier == null) { premier = x; v = ""; mot = "Encore une fois, pour être sûr" } else if (premier == x) { CodeParental.poser(ctx, x); onOk() } else { premier = null; v = ""; mot = "Les deux codes sont différents. Recommence." } }
        else { occupe = true; scope.launchBon(ctx, x) { ok -> occupe = false; if (ok) onOk() else { v = ""; val a = CodeParental.attente(ctx); mot = if (a > 0) "Trop d'essais. Réessaie dans $a secondes." else "Code incorrect" } } } }
    Dialog(onDismissRequest = onClose) {
        Column(Modifier.width(340.dp).background(LucarneColors.Panel.copy(alpha = 0.98f), RoundedCornerShape(20.dp)).border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(20.dp)).padding(24.dp)
            .toucheChiffre { taper(it) }, horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
            Text(titre, fontSize = LucarneType.TitleSmall, fontWeight = FontWeight.SemiBold, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            Row(Modifier.padding(vertical = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) { repeat(4) { Box(Modifier.size(14.dp).background(if (it < v.length) LucarneColors.Accent else Color.White.copy(alpha = 0.18f), androidx.compose.foundation.shape.CircleShape)) } }
            for (l in listOf("123", "456", "789", "⌫0×")) Row(Modifier.padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { for (c in l) KeyCap({ when (c) { '⌫' -> v = v.dropLast(1); '×' -> onClose(); else -> taper(c) } }, (if (c == '5') Modifier.focusRequester(f) else Modifier).size(84.dp, 46.dp)) { Text("$c", fontSize = LucarneType.TitleSmall, fontWeight = FontWeight.SemiBold) } }
            Text(mot ?: if (creer) "Choisis quatre chiffres" else " ", fontSize = LucarneType.Caption, color = LucarneColors.Muted, modifier = Modifier.padding(top = 4.dp))
        }
    }
}
private fun kotlinx.coroutines.CoroutineScope.launchBon(ctx: android.content.Context, x: String, f: (Boolean) -> Unit) { launch { f(kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { CodeParental.bon(ctx, x) }) } }
private fun Modifier.toucheChiffre(f: (Char) -> Unit) = onPreviewKeyEvent { e -> val k = e.nativeKeyEvent.keyCode; val n = if (k in 7..16) k - 7 else if (k in 144..153) k - 144 else return@onPreviewKeyEvent false
    if (e.nativeKeyEvent.action == android.view.KeyEvent.ACTION_DOWN && e.nativeKeyEvent.repeatCount == 0) f('0' + n); true }
