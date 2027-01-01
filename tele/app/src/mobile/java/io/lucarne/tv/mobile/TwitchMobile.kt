package io.lucarne.tv.mobile

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import io.lucarne.tv.data.Twitch
import io.lucarne.tv.ui.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

fun android.content.Context.ouvrirPage(u: String) { runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }

/** Twitch au doigt : le même contenu que sur la télé. */
@Composable
fun TwitchMobile(ouvrir: (String) -> Unit, m: TwitchModele = TwitchModele.de(LocalContext.current)) {
    LaunchedEffect(m.etape) { while (m.etape == TwitchModele.Etape.PRET) { m.charger(); delay(90_000) } }
    if (m.etape != TwitchModele.Etape.PRET) { RelierTwitch(m); return }
    val scope = rememberCoroutineScope(); val feuille = LocalFeuille.current; var q by remember { mutableStateOf("") }; var trouves by remember { mutableStateOf<List<Twitch.Chaine>?>(null) }; var jeu by remember { mutableStateOf<Pair<String, List<Twitch.Direct>>?>(null) }
    LaunchedEffect(q) { if (q.trim().length < 2) { trouves = null; return@LaunchedEffect }; delay(450); trouves = m.chercher(q.trim()).orEmpty() }
    BackHandler(jeu != null || q.isNotEmpty()) { if (jeu != null) jeu = null else q = "" }
    fun lire(l: List<Twitch.Direct>, d: Twitch.Direct) { TwitchModele.file = l.map { it.login }; ouvrir(d.login) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 6.dp, bottom = 24.dp + basEcran()), verticalArrangement = Arrangement.spacedBy(22.dp)) {
        item { Row(Modifier.padding(horizontal = marge()), verticalAlignment = Alignment.CenterVertically) { Champ(q, { q = it }, "Chercher une chaîne Twitch", Modifier.weight(1f), loupe = true, clavier = KeyboardOptions(imeAction = ImeAction.Search), actions = KeyboardActions()); Spacer(Modifier.width(10.dp))
            Rond("Compte Twitch", onClick = { feuille.spec = MenuSpec("Twitch", m.nom?.let { "Relié au compte $it" }, listOf(MenuAction("Actualiser") { scope.launch { m.charger(true) } }, MenuAction("Ne plus relier ce compte", "Lucarne oublie l'accès, ton compte Twitch ne change pas") { scope.launch { m.oublier() } })) }) { Dessin(Signe.POINTS, Craie, 18.dp) } } }
        m.erreur?.let { item { Texte(it, Modifier.padding(horizontal = marge()), taille = 14, couleur = Brume, lignes = 3) } }
        trouves?.let { l -> item(key = "t") { Groupe("Résultats", if (l.isEmpty()) "Aucune chaîne de ce nom" else null) { items(l, key = { it.login }) { c -> CarteChaine(c) { TwitchModele.file = listOf(c.login); ouvrir(c.login) } } } } }
        jeu?.let { (n, l) -> item(key = "j") { Groupe(n, if (l.isEmpty()) "Aucun direct" else null) { items(l, key = { it.login }) { d -> CarteDirect(d) { lire(l, d) } } } } }
        val s = m.suivis; item(key = "s") { Groupe("Tes chaînes en direct", if (s == null) "Chargement…" else if (s.isEmpty()) "Aucune des chaînes que tu suis n'est en direct" else null) { items(s.orEmpty(), key = { it.login }) { d -> CarteDirect(d) { lire(s!!, d) } } } }
        val t = m.tendances; if (!t.isNullOrEmpty()) item(key = "v") { Groupe("Les plus regardés en français") { items(t, key = { it.login }) { d -> CarteDirect(d) { lire(t, d) } } } }
        if (m.jeux.isNotEmpty()) item(key = "x") { Groupe("Par jeu") { items(m.jeux, key = { it.id }) { j -> Column(Modifier.width(112.dp).touche(j.nom) { scope.launch { jeu = j.nom to m.jeu(j).orEmpty() } }) { Affiche(j.affiche, j.nom, Modifier.fillMaxWidth().aspectRatio(3f / 4f)); Texte(j.nom, Modifier.padding(top = 7.dp), taille = 13, gras = FontWeight.SemiBold) } } } }
    }
}
@Composable
private fun Groupe(t: String, vide: String? = null, c: LazyListScope.() -> Unit) = Column { TitreRangee(t); if (vide != null) Texte(vide, Modifier.padding(horizontal = marge()), taille = 14, couleur = Brume) else LazyRow(contentPadding = PaddingValues(horizontal = marge()), horizontalArrangement = Arrangement.spacedBy(12.dp), content = c) }
@Composable
private fun CarteDirect(d: Twitch.Direct, onClick: () -> Unit) = Column(Modifier.width(238.dp).touche(d.nom, onClick = onClick)) {
    Box { Affiche(d.apercu, d.nom, Modifier.fillMaxWidth().aspectRatio(16f / 9f), 15.dp, nom = false); Row(Modifier.align(Alignment.BottomStart).padding(8.dp).background(Color.Black.copy(alpha = 0.6f), CircleShape).padding(horizontal = 9.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(7.dp).background(LucarneColors.Live, CircleShape)); Texte(Twitch.compte(d.spectateurs), Modifier.padding(start = 6.dp), taille = 12, gras = FontWeight.Bold) } }
    Texte(d.nom, Modifier.padding(top = 8.dp), taille = 15, gras = FontWeight.Bold); Texte(d.titre.ifBlank { d.jeu }, taille = 13, couleur = Brume); if (d.titre.isNotBlank()) Texte(d.jeu, taille = 12, couleur = Brume)
}
@Composable
private fun CarteChaine(c: Twitch.Chaine, onClick: () -> Unit) = Column(Modifier.width(98.dp).touche(c.nom, onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) { Affiche(c.avatar, c.nom, Modifier.size(92.dp).clip(CircleShape).then(if (c.enDirect) Modifier.border(3.dp, LucarneColors.Live, CircleShape) else Modifier), 46.dp, nom = false); Texte(c.nom, Modifier.padding(top = 7.dp), taille = 13, gras = FontWeight.SemiBold); Texte(if (c.enDirect) "En direct" else "Hors ligne", taille = 11, couleur = if (c.enDirect) LucarneColors.Live else Brume) }

@Composable
private fun RelierTwitch(m: TwitchModele) {
    val scope = rememberCoroutineScope(); val ctx = LocalContext.current; val presse = LocalClipboardManager.current; var id by remember { mutableStateOf("") }; var copie by remember { mutableStateOf<String?>(null) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = marge(), end = marge(), top = 14.dp, bottom = 24.dp + basEcran()), horizontalAlignment = Alignment.CenterHorizontally) { item { Column(Modifier.widthIn(max = 560.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        when (m.etape) {
            TwitchModele.Etape.CODE -> { val c = m.code; Texte("Valide le code chez Twitch", taille = 27, titre = true, lignes = 2); Texte("La page de Twitch affiche ce même code. Vérifie qu'il est identique, puis autorise.", taille = 15, couleur = Brume, lignes = 4)
                Texte(c?.code.orEmpty(), Modifier.fillMaxWidth().padding(vertical = 8.dp), taille = 42, gras = FontWeight.Bold, couleur = Paille, centre = true)
                Bouton("Ouvrir Twitch", Modifier.fillMaxWidth(), true) { c?.let { ctx.ouvrirPage(it.adresse) } }; Texte("Reviens ici ensuite, la suite est automatique. Ton mot de passe ne passe jamais par Lucarne.", taille = 13, couleur = Brume, lignes = 3) }
            TwitchModele.Etape.RELIER -> { Texte("Relie ton compte Twitch", taille = 27, titre = true, lignes = 2); Texte("Lucarne pourra seulement lire la liste des chaînes que tu suis.", taille = 15, couleur = Brume, lignes = 3); m.erreur?.let { Texte(it, taille = 14, couleur = LucarneColors.Danger, lignes = 5) }
                Bouton(if (m.occupe) "Un instant…" else "Relier mon compte", Modifier.fillMaxWidth(), true, actif = !m.occupe) { scope.launch { m.relier() } }; if (m.twitch?.fourni != true) Bouton("Changer l'ID client", Modifier.fillMaxWidth()) { m.changerClient() } }
            else -> { Texte("Activer Twitch", taille = 27, titre = true); Texte("À faire une seule fois. Touche une ligne jaune pour la copier, puis colle-la sur la page de Twitch.", taille = 15, couleur = Brume, lignes = 3)
                Bouton("Ouvrir la page de Twitch", Modifier.fillMaxWidth(), true) { ctx.ouvrirPage(TwitchModele.CREER) }
                TwitchModele.ETAPES.forEach { (a, b) -> if (b == null) Texte(a, taille = 14, lignes = 5) else Row(Modifier.fillMaxWidth().touche("Copier $a") { presse.setText(AnnotatedString(if (a == "Nom") "Lucarne de " else b)); copie = a }.background(LucarneColors.Card, RoundedCornerShape(13.dp)).padding(horizontal = 14.dp, vertical = 11.dp)) { Column(Modifier.weight(1f)) { Texte(a, taille = 12, couleur = Brume); Texte(b, taille = 16, gras = FontWeight.SemiBold, couleur = Paille) }; if (copie == a) Texte("Copié", taille = 12, couleur = LucarneColors.Accent2) } }
                Champ(id, { id = it.trim() }, "Colle ici l'ID client"); m.erreur?.let { Texte(it, taille = 14, couleur = LucarneColors.Danger, lignes = 3) }; Bouton("Valider", Modifier.fillMaxWidth(), actif = id.length >= 20) { if (m.poserClient(id)) scope.launch { m.relier() } } }
        }
    } } }
}

/** Le direct : l'image en haut et le tchat dessous, ou côte à côte quand il y a la place. */
@Composable
fun LecteurTwitch(depart: String, sortir: () -> Unit) {
    val ctx = LocalContext.current; var login by remember { mutableStateOf(depart) }; val page = remember { PageTwitch() }; val tchat = remember { PageTwitch() }; var avecTchat by remember { mutableStateOf(true) }
    val conf = androidx.compose.ui.platform.LocalConfiguration.current; val cote = conf.screenWidthDp > conf.screenHeightDp || large(); val act = ctx as? android.app.Activity; val couche = conf.screenWidthDp > conf.screenHeightDp && conf.screenHeightDp < 520
    DisposableEffect(Unit) { act?.window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); onDispose { act?.window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); act?.barres(false) } }
    LaunchedEffect(couche) { act?.barres(couche) }; BackHandler { sortir() }; val l = TwitchModele.file; val i = l.indexOf(login)
    val entete: @Composable () -> Unit = { Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) { Rond("Fermer", onClick = sortir) { Dessin(Signe.RETOUR, Craie, 16.dp) }; Texte(login, Modifier.weight(1f).padding(horizontal = 12.dp), taille = 18, titre = true)
        if (l.size > 1 && i >= 0) { Rond("Chaîne précédente", onClick = { login = l[(i - 1 + l.size) % l.size] }) { Dessin(Signe.PRECEDENT, Craie, 15.dp) }; Spacer(Modifier.width(8.dp)); Rond("Chaîne suivante", onClick = { login = l[(i + 1) % l.size] }) { Dessin(Signe.SUIVANT, Craie, 15.dp) }; Spacer(Modifier.width(8.dp)) }
        Pastille("Tchat", avecTchat) { avecTchat = !avecTchat } } }
    Column(Modifier.fillMaxSize().background(Nuit).then(if (couche) Modifier.windowInsetsPadding(WindowInsets.displayCutout) else Modifier.systemBarsPadding()).imePadding()) {
        if (!couche) entete()
        // une seule arborescence : tourner le téléphone ne recharge ni l'image ni le tchat
        val video = remember { movableContentOf { m: Modifier, n: String -> VueTwitch(n, page, m, commandes = true) } }; val bulles = remember { movableContentOf { m: Modifier, n: String -> VueTwitch(n, tchat, m, chat = true) } }
        if (cote) Row(Modifier.weight(1f)) { video(Modifier.weight(1f).fillMaxHeight(), login); if (avecTchat) Column(Modifier.width(if (couche) 280.dp else 330.dp).fillMaxHeight()) { if (couche) entete(); bulles(Modifier.fillMaxWidth().weight(1f), login) } }
        else { video(Modifier.fillMaxWidth().heightIn(min = 300.dp).aspectRatio(4f / 3f, matchHeightConstraintsFirst = false), login); if (avecTchat) bulles(Modifier.fillMaxWidth().weight(1f), login) }
    }
}
