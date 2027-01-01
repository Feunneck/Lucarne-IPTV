package io.lucarne.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.Text
import io.lucarne.tv.data.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** La pastille d'une personne : son initiale sur sa teinte. */
@Composable
fun PastillePersonne(p: Personne, taille: Dp, modifier: Modifier = Modifier) = Box(modifier.size(taille).background(Color(Personne.TEINTES[Math.floorMod(p.couleur, Personne.TEINTES.size)]), CircleShape), contentAlignment = Alignment.Center) {
    Text(p.initiale, fontSize = (taille.value * 0.44f).sp, fontFamily = TitleFont, color = LucarneColors.Bg)
}

/** Passer d'un profil enfant, ou d'un foyer qui en a un, à un profil d'adulte demande le code s'il existe. */
fun demandeCode(ctx: android.content.Context, tous: List<Personne>, vers: Personne) = !vers.enfant && tous.any { it.enfant } && CodeParental.actif(ctx)

/** « Qui regarde ? » : à l'ouverture dès qu'il y a deux profils, et depuis les Réglages. */
@Composable
fun QuiRegarde(prefs: Prefs, onDone: () -> Unit) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope(); val tous by prefs.personnes.collectAsState(emptyList()); val ici by prefs.personne.collectAsState(null); var code by remember { mutableStateOf<Personne?>(null) }
    val f = remember { FocusRequester() }; LaunchedEffect(tous.isNotEmpty() && ici != null) { if (tous.isNotEmpty()) { delay(120); runCatching { f.requestFocus() } } }
    fun choisir(p: Personne) { scope.launch { prefs.choisirPersonne(p.id); onDone() } }
    code?.let { p -> CodeDialog("Code parental", onClose = { code = null }) { code = null; choisir(p) } }
    Column(Modifier.fillMaxSize().background(LucarneColors.Bg), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        LucarneMark(size = 62.dp); Text("Qui regarde ?", Modifier.padding(top = 10.dp, bottom = 34.dp), fontSize = 40.sp, fontFamily = TitleFont)
        Row(horizontalArrangement = Arrangement.spacedBy(30.dp)) { for (p in tous) Column(horizontalAlignment = Alignment.CenterHorizontally) {
            FocusCard({ if (demandeCode(ctx, tous, p)) code = p else choisir(p) }, (if (p.id == (ici?.id ?: "")) Modifier.focusRequester(f) else Modifier).size(124.dp), radius = 62.dp) { PastillePersonne(p, 124.dp) }
            Text(p.nom, Modifier.padding(top = 16.dp).widthIn(max = 140.dp), fontSize = LucarneType.BodyLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(if (p.enfant) "Enfant" else " ", fontSize = LucarneType.Caption, color = LucarneColors.Muted) } }
    }
}

/** Créer un profil ou le renommer. */
@Composable
fun PersonneDialog(p: Personne?, onClose: () -> Unit, onOk: (String, Boolean) -> Unit) {
    var nom by remember { mutableStateOf(p?.nom.orEmpty()) }; var enfant by remember { mutableStateOf(p?.enfant == true) }; val f = remember { FocusRequester() }; LaunchedEffect(Unit) { delay(80); runCatching { f.requestFocus() } }
    // Sans code, l'enfant n'aurait qu'à choisir un autre profil : il se crée ici, une fois.
    val ctx = LocalContext.current; var code by remember { mutableStateOf(false) }; if (code) { CodeDialog("Un code pour quitter le profil enfant", creer = true, onClose = { code = false }) { code = false; enfant = true }; return }
    Dialog(onDismissRequest = onClose) { Column(Modifier.width(470.dp).background(LucarneColors.Panel.copy(alpha = 0.98f), RoundedCornerShape(20.dp)).border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(20.dp)).padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(if (p == null) "Nouveau profil" else "Modifier le profil", fontSize = LucarneType.Title, fontWeight = FontWeight.SemiBold)
        LucarneTextField(nom, { nom = it.take(24) }, "Prénom", Modifier.focusRequester(f))
        if (p?.id != "") ListRow("Profil enfant : ${if (enfant) "oui" else "non"}", secondary = "Seulement les catégories jeunesse, et pas de réglages") { if (!enfant && !CodeParental.actif(ctx)) code = true else enfant = !enfant }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { LucarneButton("Enregistrer", enabled = nom.isNotBlank(), primary = true) { onOk(nom.trim(), enfant) }; LucarneButton("Annuler") { onClose() } }
    } }
}

/** Ce qu'un profil enfant voit à la place des Réglages. */
@Composable
fun ReglagesEnfant(p: Personne, onQuiRegarde: () -> Unit) {
    val nav = LocalBackNav.current; val e = remember { SafeFocus() }; DisposableEffect(Unit) { nav.downFocus = e; onDispose { if (nav.downFocus === e) nav.downFocus = null } }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center) { PastillePersonne(p, 84.dp); Text(p.nom, Modifier.padding(top = 14.dp), fontSize = 34.sp, fontFamily = TitleFont); Text("Ce profil ne montre que les programmes pour enfants.", Modifier.padding(top = 4.dp, bottom = 20.dp), fontSize = LucarneType.Body, color = LucarneColors.Muted); LucarneButton("Changer de profil", Modifier.safeFocus(e), primary = true) { onQuiRegarde() } }
}
