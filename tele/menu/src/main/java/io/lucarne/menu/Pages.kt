package io.lucarne.menu

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

class Ligne(val nom: String, val valeur: String = "", val ok: () -> Unit)

@Composable
private fun Rang(l: Ligne, modifier: Modifier = Modifier, large: Boolean = true) {
    var f by remember { mutableStateOf(false) }
    Row(modifier.then(if (large) Modifier.fillMaxWidth() else Modifier).onFocusChanged { f = it.isFocused }.touche(l.ok).background(if (f) Teinte.Paille else Color.Transparent, RoundedCornerShape(14.px)).padding(horizontal = 26.px, vertical = 20.px),
        Arrangement.spacedBy(30.px), Alignment.CenterVertically) {
        Mot(l.nom, 27, if (large) Modifier.weight(1f) else Modifier, if (f) Teinte.Nuit else Teinte.Craie, FontWeight.SemiBold)
        if (l.valeur.isNotBlank()) Mot(l.valeur, 24, Modifier.widthIn(max = 700.px), if (f) Color(0xFF3A3A24) else Teinte.Brume, lignes = 2)
    }
}

@Composable
fun PageReglages(titre: String, lignes: List<Ligne>, note: String? = null, fermer: () -> Unit) {
    BackHandler(onBack = fermer)
    val premier = remember { FocusRequester() }
    LaunchedEffect(titre) { premier.poser() }
    Row(Modifier.fillMaxSize().background(Teinte.Nuit).padding(96.px, 80.px)) {
        Column(Modifier.width(520.px)) { Mot(titre, 56, police = Titre, lignes = 2, interligne = 64); if (note != null) { Spacer(Modifier.height(24.px)); Mot(note, 24, Modifier.padding(end = 40.px), Teinte.Doux, lignes = 12, interligne = 34) } }
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.px)) { itemsIndexed(lignes) { i, l -> Rang(l, if (i == 0) Modifier.focusRequester(premier) else Modifier) } }
    }
}

@Composable
fun PageApplis(applis: List<Appli>, accueil: List<String>, ouvrir: (Appli) -> Unit, menu: (Appli) -> Unit, fermer: () -> Unit) {
    BackHandler(onBack = fermer)
    val premier = remember { FocusRequester() }
    LaunchedEffect(Unit) { premier.poser() }
    Column(Modifier.fillMaxSize().background(Teinte.Nuit).padding(top = 70.px)) {
        Mot("Toutes les applis", 56, Modifier.padding(start = 96.px), police = Titre)
        Mot("Reste appuyé sur OK pour mettre une appli à l'accueil, la ranger ou la retirer.", 24, Modifier.padding(start = 98.px, top = 14.px), Teinte.Doux)
        LazyVerticalGrid(GridCells.Fixed(5), Modifier.fillMaxSize().padding(top = 26.px), contentPadding = PaddingValues(96.px, 20.px, 96.px, 60.px), horizontalArrangement = Arrangement.spacedBy(24.px), verticalArrangement = Arrangement.spacedBy(24.px)) {
            itemsIndexed(applis, key = { _, p -> p.paquet }) { i, p ->
                Carte(p.nom, { ouvrir(p) }, Modifier.height(112.px).then(if (i == 0) Modifier.focusRequester(premier) else Modifier), long = { menu(p) }, zoom = 1.06f) {
                    Tuile(p)
                    if (p.paquet in accueil) Box(Modifier.align(Alignment.TopEnd).padding(10.px).size(14.px).background(Teinte.Paille, androidx.compose.foundation.shape.CircleShape))
                }
            }
        }
    }
}

/** Le volet de droite : ce qu'on règle souvent, sans quitter l'accueil. */
@Composable
fun Volet(lignes: List<Ligne>, fermer: () -> Unit) = Dialog(fermer, DialogProperties(usePlatformDefaultWidth = false)) { VoletContenu(lignes) }
@Composable
fun VoletContenu(lignes: List<Ligne>) {
    val premier = remember { FocusRequester() }
    LaunchedEffect(Unit) { premier.poser() }
    Box(Modifier.fillMaxSize().padding(48.px), Alignment.TopEnd) {
        Column(Modifier.width(680.px).clip(RoundedCornerShape(28.px)).background(Teinte.Panneau).padding(34.px, 40.px), Arrangement.spacedBy(4.px)) {
            Mot("Réglages", 44, Modifier.padding(start = 26.px, bottom = 24.px), police = Titre)
            lignes.forEachIndexed { i, l -> Rang(l, if (i == 0) Modifier.focusRequester(premier) else Modifier) }
        }
    }
}

@Composable
fun Choix(titre: String, lignes: List<Ligne>, fermer: () -> Unit) = Dialog(fermer, DialogProperties(usePlatformDefaultWidth = false)) {
    val premier = remember { FocusRequester() }
    LaunchedEffect(Unit) { premier.poser() }
    // Ouvert par un appui long : OK est encore enfoncé, on attend un appui neuf.
    val arme = remember { booleanArrayOf(false) }
    Column(Modifier.onPreviewKeyEvent { ev -> val e = ev.nativeKeyEvent; if (e.action == android.view.KeyEvent.ACTION_DOWN && e.repeatCount == 0) arme[0] = true; !arme[0] }.width(760.px).clip(RoundedCornerShape(24.px)).background(Teinte.Panneau).padding(30.px)) {
        Mot(titre, 36, Modifier.padding(start = 26.px, bottom = 18.px, top = 6.px), police = Titre)
        lignes.forEachIndexed { i, l -> Rang(l, if (i == 0) Modifier.focusRequester(premier) else Modifier) }
    }
}

@Composable
private fun Champ(valeur: String, change: (String) -> Unit, indice: String, modifier: Modifier, valider: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    BasicTextField(valeur, change, modifier.fillMaxWidth().onFocusChanged { f = it.isFocused }, singleLine = true, textStyle = TextStyle(color = Teinte.Craie, fontSize = 30.tx, fontFamily = Texte), cursorBrush = SolidColor(Teinte.Paille),
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { valider() }),
        decorationBox = { champ -> Box(Modifier.background(if (f) Teinte.Choisi else Teinte.Carte, RoundedCornerShape(14.px)).padding(26.px, 22.px)) { if (valeur.isEmpty()) Mot(indice, 30, couleur = Teinte.Brume); champ() } })
}

@Composable
fun PageVille(choisir: (Ville) -> Unit, fermer: () -> Unit) {
    BackHandler(onBack = fermer)
    var nom by remember { mutableStateOf("") }; var liste by remember { mutableStateOf<List<Ville>?>(null) }; var mot by remember { mutableStateOf("") }; var demande by remember { mutableIntStateOf(0) }
    val champ = remember { FocusRequester() }; val premier = remember { FocusRequester() }
    LaunchedEffect(Unit) { champ.poser() }
    LaunchedEffect(demande) {
        if (demande == 0 || nom.isBlank()) return@LaunchedEffect
        mot = "Recherche…"; val r = withContext(Dispatchers.IO) { Previsions.villes(nom) }
        liste = r; mot = if (r == null) "Pas de réponse. Vérifie la connexion de la télé." else if (r.isEmpty()) "Aucune ville à ce nom." else ""
        if (!r.isNullOrEmpty()) { delay(80); premier.poser() }
    }
    Column(Modifier.fillMaxSize().background(Teinte.Nuit).padding(96.px, 80.px)) {
        Mot("Ta ville", 56, police = Titre); Spacer(Modifier.height(30.px))
        Champ(nom, { nom = it }, "Nom de la ville", Modifier.focusRequester(champ).widthIn(max = 1000.px)) { demande++ }
        if (mot.isNotEmpty()) Mot(mot, 24, Modifier.padding(top = 22.px), Teinte.Doux)
        LazyColumn(Modifier.padding(top = 22.px).widthIn(max = 1000.px)) { itemsIndexed(liste.orEmpty()) { i, v -> Rang(Ligne(v.nom, v.region) { choisir(v) }, if (i == 0) Modifier.focusRequester(premier) else Modifier) } }
    }
}

/** L'identifiant d'une appli Twitch d'abord, si le menu n'en a pas ; puis un code à valider sur le téléphone. */
@Composable
fun PageTwitch(m: Memoire, twitch: Twitch, fini: () -> Unit) {
    BackHandler(onBack = fini)
    var id by remember { mutableStateOf(m.twitchId) }; var pret by remember { mutableStateOf(twitch.pret) }
    var code by remember { mutableStateOf<Twitch.Code?>(null) }; var mot by remember { mutableStateOf("") }; var essai by remember { mutableIntStateOf(0) }
    val f = remember { FocusRequester() }
    LaunchedEffect(pret, essai) {
        f.poser()
        if (!pret) return@LaunchedEffect
        code = null; mot = "Demande d'un code à Twitch…"
        val c = withContext(Dispatchers.IO) { twitch.demanderCode() }
        if (c == null) { mot = "Twitch n'a pas donné de code : identifiant refusé, ou pas de connexion."; return@LaunchedEffect }
        code = c; mot = ""
        val fin = System.currentTimeMillis() + c.expire * 1000L
        while (System.currentTimeMillis() < fin) { delay(c.pause * 1000L); when (withContext(Dispatchers.IO) { twitch.verifier(c) }) {
            Twitch.Reponse.RELIE -> { fini(); return@LaunchedEffect }
            Twitch.Reponse.REFUS -> { code = null; mot = "Twitch a refusé ce code. Demande-en un nouveau."; return@LaunchedEffect }
            Twitch.Reponse.ATTENTE -> {}
        } }
        code = null; mot = "Le code a expiré."
    }
    Column(Modifier.fillMaxSize().background(Teinte.Nuit).padding(96.px, 80.px)) {
        Mot("Relier Twitch", 56, police = Titre); Spacer(Modifier.height(30.px))
        if (!pret) {
            Mot("Twitch demande un identifiant d'appli. Il est gratuit : crée une appli de type « Public » sur dev.twitch.tv/console, puis recopie ici son Client ID. L'appli Google TV de ton téléphone peut servir de clavier.", 26, Modifier.widthIn(max = 1300.px), Teinte.Doux, lignes = 5, interligne = 38)
            Spacer(Modifier.height(30.px)); Champ(id, { id = it }, "Client ID", Modifier.focusRequester(f).widthIn(max = 1000.px)) { if (id.isNotBlank()) { m.twitchId = id; pret = true } }
        } else {
            code?.let { c ->
                Mot("Sur ton téléphone, ouvre twitch.tv/activate et entre ce code :", 28, couleur = Teinte.Doux)
                Mot(c.code, 120, Modifier.padding(vertical = 40.px), Teinte.Paille, police = Titre)
                Mot("Lucarne pourra seulement lire la liste des chaînes que tu suis.", 24, couleur = Teinte.Brume)
            }
            if (mot.isNotEmpty()) Mot(mot, 28, couleur = Teinte.Doux)
            Spacer(Modifier.height(30.px))
            Row(Modifier.width(IntrinsicSize.Max)) {
                Rang(Ligne("Nouveau code") { essai++ }, Modifier.focusRequester(f), false)
                Rang(Ligne("Changer d'identifiant") { pret = false; code = null }, large = false); Rang(Ligne("Annuler") { fini() }, large = false)
            }
        }
    }
}
