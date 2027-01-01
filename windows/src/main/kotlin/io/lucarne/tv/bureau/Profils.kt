package io.lucarne.tv.bureau

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.foundation.focusable
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.*
import io.lucarne.tv.data.*
import io.lucarne.tv.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** « Qui regarde ? » */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun QuiRegardeMobile(prefs: Prefs, retour: (() -> Unit)? = null, fait: () -> Unit) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope(); val tous by prefs.personnes.collectAsState(emptyList()); var code by remember { mutableStateOf<Personne?>(null) }
    fun choisir(p: Personne) { scope.launch { prefs.choisirPersonne(p.id); fait() } }
    code?.let { p -> CodeTactile("Code parental", fermer = { code = null }) { code = null; choisir(p) } }
    if (retour != null) BackHandler { retour() }
    Column(Modifier.fillMaxSize().background(Nuit).padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        LucarneMark(size = 70.dp); Texte("Qui regarde ?", Modifier.padding(top = 10.dp, bottom = 30.dp), taille = 34, titre = true)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(26.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(24.dp), maxItemsInEachRow = if (large()) 6 else 2) { for (p in tous) Column(Modifier.touche(p.nom) { if (demandeCode(ctx, tous, p)) code = p else choisir(p) }, horizontalAlignment = Alignment.CenterHorizontally) { PastillePersonne(p, 104.dp); Texte(p.nom, Modifier.padding(top = 12.dp).widthIn(max = 130.dp), taille = 17, gras = FontWeight.SemiBold); Texte(if (p.enfant) "Enfant" else " ", taille = 12, couleur = Brume) } }
        if (retour != null) Bouton("Annuler", Modifier.padding(top = 24.dp), onClick = retour)
    }
}

/** Les quatre chiffres, à la souris ou au clavier. */
@Composable
fun CodeTactile(titre: String, creer: Boolean = false, fermer: () -> Unit, bon: () -> Unit) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope(); var v by remember { mutableStateOf("") }; var premier by remember { mutableStateOf<String?>(null) }; var mot by remember { mutableStateOf<String?>(null) }; var occupe by remember { mutableStateOf(false) }
    fun taper(c: Char) { if (occupe || v.length >= 4) return; v += c; if (v.length < 4) return; val x = v
        if (creer) { if (premier == null) { premier = x; v = ""; mot = "Encore une fois, pour être sûr" } else if (premier == x) { CodeParental.poser(ctx, x); bon() } else { premier = null; v = ""; mot = "Les deux codes sont différents. Recommence." } }
        else { occupe = true; scope.launch { val ok = withContext(Dispatchers.Default) { CodeParental.bon(ctx, x) }; occupe = false; if (ok) bon() else { v = ""; val a = CodeParental.attente(ctx); mot = if (a > 0) "Trop d'essais. Réessaie dans $a secondes." else "Code incorrect" } } } }
    val f = remember { androidx.compose.ui.focus.FocusRequester() }; LaunchedEffect(Unit) { runCatching { f.requestFocus() } }
    Dialog(onDismissRequest = fermer) { Column(Modifier.focusRequester(f).onPreviewKeyEvent { k -> if (k.type != KeyEventType.KeyDown) false else if (k.key == Key.Backspace) { v = v.dropLast(1); true } else k.utf16CodePoint.toChar().takeIf { it in '0'..'9' }?.let { taper(it); true } ?: false }.focusable().widthIn(max = 340.dp).background(LucarneColors.Panel, RoundedCornerShape(26.dp)).border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(26.dp)).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Texte(titre, taille = 21, titre = true); Row(Modifier.padding(vertical = 18.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) { repeat(4) { Box(Modifier.size(14.dp).background(if (it < v.length) Paille else Color.White.copy(alpha = 0.18f), CircleShape)) } }
        for (l in listOf("123", "456", "789", "×0⌫")) Row(Modifier.padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) { for (c in l) Box(Modifier.size(68.dp).touche(if (c == '×') "Fermer" else if (c == '⌫') "Effacer" else "$c") { when (c) { '⌫' -> v = v.dropLast(1); '×' -> fermer(); else -> taper(c) } }.background(Color.White.copy(alpha = if (c.isDigit()) 0.10f else 0f), CircleShape), contentAlignment = Alignment.Center) { Texte("$c", taille = 24, gras = FontWeight.SemiBold) } }
        Texte(mot ?: if (creer) "Choisis quatre chiffres" else " ", taille = 13, couleur = Brume, lignes = 2, centre = true)
    } }
}

/** Créer un profil, ou modifier celui-ci. */
@Composable
fun PersonneTactile(p: Personne?, fermer: () -> Unit, garder: (String, Boolean) -> Unit) {
    var nom by remember { mutableStateOf(p?.nom.orEmpty()) }; var enfant by remember { mutableStateOf(p?.enfant == true) }
    // Sans code, l'enfant n'aurait qu'à choisir un autre profil : il se crée ici, une fois.
    val ctx = LocalContext.current; var code by remember { mutableStateOf(false) }; if (code) CodeTactile("Un code pour quitter le profil enfant", creer = true, fermer = { code = false }) { code = false; enfant = true }
    Dialog(onDismissRequest = fermer) { Column(Modifier.widthIn(max = 420.dp).background(LucarneColors.Panel, RoundedCornerShape(26.dp)).border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(26.dp)).padding(22.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Texte(if (p == null) "Nouveau profil" else "Modifier le profil", taille = 22, titre = true); Champ(nom, { nom = it.take(24) }, "Prénom")
        if (p?.id != "") Row(Modifier.fillMaxWidth().touche("Profil enfant") { if (!enfant && !CodeParental.actif(ctx)) code = true else enfant = !enfant }, verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Texte("Profil enfant", taille = 16, gras = FontWeight.SemiBold); Texte("Seulement les catégories jeunesse, et pas de réglages", taille = 13, couleur = Brume, lignes = 2) }; Interrupteur(enfant) }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Bouton("Enregistrer", principal = true, actif = nom.isNotBlank()) { garder(nom.trim(), enfant) }; Bouton("Annuler", onClick = fermer) }
    } }
}
@Composable
fun Interrupteur(oui: Boolean) = Box(Modifier.padding(start = 12.dp).size(50.dp, 30.dp).background(if (oui) LucarneColors.Shutter else Color.White.copy(alpha = 0.16f), CircleShape).padding(3.dp), contentAlignment = if (oui) Alignment.CenterEnd else Alignment.CenterStart) { Box(Modifier.size(24.dp).background(Color.White, CircleShape)) }
