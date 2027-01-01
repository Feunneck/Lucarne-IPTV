package io.lucarne.tv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import io.lucarne.tv.data.SaisieTel
import io.lucarne.tv.data.Twitch
import kotlinx.coroutines.*

/** L'onglet Twitch de la télé : relier son compte, puis les chaînes suivies, les directs les plus regardés, les jeux. */
@Composable
fun TwitchScreen(onPlay: (String) -> Unit, m: TwitchModele = TwitchModele.de(LocalContext.current)) {
    LaunchedEffect(m.etape) { while (m.etape == TwitchModele.Etape.PRET) { m.charger(); delay(90_000) } }
    if (m.etape != TwitchModele.Etape.PRET) { Relier(m); return }
    val scope = rememberCoroutineScope(); val menu = LocalActionMenu.current; var chercher by remember { mutableStateOf(false) }; var trouves by remember { mutableStateOf<Pair<String, List<Twitch.Chaine>>?>(null) }; var jeu by remember { mutableStateOf<Pair<String, List<Twitch.Direct>>?>(null) }
    val nav = LocalBackNav.current; val entree = remember { SafeFocus() }; DisposableEffect(Unit) { nav.downFocus = entree; onDispose { if (nav.downFocus === entree) nav.downFocus = null } }
    BackHandler(jeu != null || trouves != null) { if (jeu != null) jeu = null else trouves = null; runCatching { entree.req.requestFocus() } }
    fun lire(l: List<Twitch.Direct>, d: Twitch.Direct) { TwitchModele.file = l.map { it.login }; onPlay(d.login) }
    if (chercher) ChercheDialog({ chercher = false }) { q -> chercher = false; scope.launch { trouves = q to m.chercher(q).orEmpty(); jeu = null } }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 60.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        item { Row(verticalAlignment = Alignment.CenterVertically) { Text("Twitch", fontSize = 30.sp, fontFamily = TitleFont); Spacer(Modifier.width(20.dp))
            LucarneButton("Chercher une chaîne", Modifier.safeFocus(entree), small = true) { chercher = true }; Spacer(Modifier.width(10.dp))
            LucarneButton(m.nom ?: "Mon compte", small = true) { menu(MenuSpec("Twitch", m.nom?.let { "Relié au compte $it" }, listOf(MenuAction("Actualiser") { scope.launch { m.charger(true) } }, MenuAction("Ne plus relier ce compte", "Lucarne oublie l'accès, ton compte Twitch ne change pas") { scope.launch { m.oublier() } }), back = entree.req)) } } }
        m.erreur?.let { item { Text(it, fontSize = LucarneType.Label, color = LucarneColors.Muted) } }
        trouves?.let { (q, l) -> item(key = "trouves") { Rangee("Résultats pour « $q »", if (l.isEmpty()) "Aucune chaîne de ce nom" else null) { items(l, key = { it.login }) { c -> CarteChaine(c) { TwitchModele.file = listOf(c.login); onPlay(c.login) } } } } }
        jeu?.let { (n, l) -> item(key = "jeu") { Rangee(n, if (l.isEmpty()) "Aucun direct" else null) { items(l, key = { it.login }) { d -> CarteDirect(d) { lire(l, d) } } } } }
        val s = m.suivis
        item(key = "suivis") { Rangee("Tes chaînes en direct", if (s == null) "Chargement…" else if (s.isEmpty()) "Aucune des chaînes que tu suis n'est en direct" else null) { items(s.orEmpty(), key = { it.login }) { d -> CarteDirect(d) { lire(s!!, d) } } } }
        val t = m.tendances; if (!t.isNullOrEmpty()) item(key = "tendances") { Rangee("Les plus regardés en français") { items(t, key = { it.login }) { d -> CarteDirect(d) { lire(t, d) } } } }
        if (m.jeux.isNotEmpty()) item(key = "jeux") { Rangee("Par jeu") { items(m.jeux, key = { it.id }) { j -> PosterCard(j.nom, j.affiche, width = 120.dp, onClick = { scope.launch { jeu = j.nom to m.jeu(j).orEmpty(); trouves = null; delay(80); runCatching { entree.req.requestFocus() } } }) } } }
    }
}

@Composable
private fun Rangee(titre: String, vide: String? = null, contenu: LazyListScope.() -> Unit) = Column {
    SectionHeader(titre); Spacer(Modifier.height(8.dp))
    if (vide != null) Text(vide, fontSize = LucarneType.Label, color = LucarneColors.Muted) else LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(start = 6.dp, end = 48.dp, top = 6.dp, bottom = 6.dp), content = contenu)
}
@Composable
private fun CarteDirect(d: Twitch.Direct, onClick: () -> Unit) = Column(Modifier.width(248.dp)) {
    FocusCard(onClick, Modifier.fillMaxWidth().aspectRatio(16f / 9f)) { Apercu(d.apercu); Spectateurs(d.spectateurs, Modifier.align(Alignment.BottomStart).padding(8.dp)) }
    Text(d.nom, Modifier.padding(top = 9.dp, start = 2.dp), fontSize = LucarneType.Label, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    Text(d.titre.ifBlank { d.jeu }, Modifier.padding(start = 2.dp), fontSize = LucarneType.Caption, color = LucarneColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(d.jeu, Modifier.padding(start = 2.dp), fontSize = LucarneType.Caption, color = LucarneColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
}
@Composable
private fun CarteChaine(c: Twitch.Chaine, onClick: () -> Unit) = Column(Modifier.width(150.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    FocusCard(onClick, Modifier.size(150.dp)) { Apercu(c.avatar); if (c.enDirect) Text("EN DIRECT", Modifier.align(Alignment.BottomStart).padding(8.dp).background(LucarneColors.Live, RoundedCornerShape(5.dp)).padding(horizontal = 6.dp, vertical = 2.dp), fontSize = LucarneType.Caption, fontWeight = FontWeight.Bold) }
    Text(c.nom, Modifier.padding(top = 9.dp), fontSize = LucarneType.Label, maxLines = 1, overflow = TextOverflow.Ellipsis)
}
@Composable
private fun Apercu(u: String?) { Img(u, null, Modifier.fillMaxSize())
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.6f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.55f)))) }
@Composable
private fun Spectateurs(n: Int, m: Modifier) = Row(m, verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(8.dp).background(LucarneColors.Live, androidx.compose.foundation.shape.CircleShape)); Text(Twitch.compte(n), Modifier.padding(start = 6.dp), fontSize = LucarneType.Caption, fontWeight = FontWeight.SemiBold) }

@Composable
private fun ChercheDialog(onClose: () -> Unit, onOk: (String) -> Unit) {
    var q by remember { mutableStateOf("") }; val f = remember { FocusRequester() }; LaunchedEffect(Unit) { delay(80); runCatching { f.requestFocus() } }
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose) { Column(Modifier.width(460.dp).background(LucarneColors.Panel, RoundedCornerShape(20.dp)).padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        LucarneTextField(q, { q = it }, "Nom de la chaîne", Modifier.focusRequester(f)); Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { LucarneButton("Chercher", enabled = q.trim().length >= 2, primary = true) { onOk(q.trim()) }; LucarneButton("Annuler") { onClose() } } } }
}

/** Les manipulations à faire une seule fois, guidées à l'écran. */
@Composable
private fun Relier(m: TwitchModele) {
    val scope = rememberCoroutineScope(); val nav = LocalBackNav.current; val entree = remember { SafeFocus() }; DisposableEffect(Unit) { nav.downFocus = entree; onDispose { if (nav.downFocus === entree) nav.downFocus = null } }
    var tel by remember { mutableStateOf(false) }; var taper by remember { mutableStateOf(false) }; var id by remember { mutableStateOf("") }
    if (tel) TelephoneDialog("Ton ID client Twitch", "Colle l'ID client de l'application que tu viens de créer sur Twitch.", listOf(SaisieTel.Champ("id", "ID client")), { v -> var e: String? = null; val x = v["id"].orEmpty(); if (!Regex("[a-z0-9]{20,40}").matches(x)) e = "Un ID client compte environ 30 lettres et chiffres, sans espace." else scope.launch { if (m.poserClient(x)) m.relier() }; e }) { tel = false }
    BackHandler(m.etape == TwitchModele.Etape.CLIENT && m.twitch?.pret == true) { m.twitch?.client?.let(m::poserClient) }
    Column(Modifier.fillMaxSize().padding(bottom = 30.dp), verticalArrangement = Arrangement.Center) {
        when (m.etape) {
            TwitchModele.Etape.CODE -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(40.dp)) { val c = m.code
                c?.let { CodeQr(it.adresse, 230.dp) }
                Column { Text("Relie ton compte Twitch", fontSize = 30.sp, fontFamily = TitleFont); Spacer(Modifier.height(10.dp)); Text("Scanne ce code, ou ouvre twitch.tv/activate, puis vérifie que le même code s'affiche :", fontSize = LucarneType.Body, color = LucarneColors.Muted)
                    Text(c?.code.orEmpty(), Modifier.padding(vertical = 12.dp), fontSize = 50.sp, fontWeight = FontWeight.SemiBold, color = LucarneColors.Accent); Text("En attente de Twitch… Ton mot de passe ne passe jamais par Lucarne.", fontSize = LucarneType.Label, color = LucarneColors.Muted) }
            }
            TwitchModele.Etape.RELIER -> Column { Text("Relie ton compte Twitch", fontSize = 30.sp, fontFamily = TitleFont); Spacer(Modifier.height(10.dp)); Text("Un code s'affiche ici, tu le valides sur ton téléphone. Lucarne pourra seulement lire la liste des chaînes que tu suis.", Modifier.widthIn(max = 640.dp), fontSize = LucarneType.Body, color = LucarneColors.Muted)
                m.erreur?.let { Text(it, Modifier.padding(top = 12.dp).widthIn(max = 640.dp), fontSize = LucarneType.Label, color = LucarneColors.Danger) }
                Row(Modifier.padding(top = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) { LucarneButton(if (m.occupe) "Un instant…" else "Relier mon compte", Modifier.safeFocus(entree), enabled = !m.occupe, primary = true) { scope.launch { m.relier() } }; if (m.twitch?.fourni != true) LucarneButton("Changer l'ID client") { m.changerClient() } } }
            else -> Row(horizontalArrangement = Arrangement.spacedBy(36.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Text("Activer Twitch", fontSize = 30.sp, fontFamily = TitleFont); Text("À faire une seule fois, en cinq minutes, sur un ordinateur ou un téléphone.", Modifier.padding(top = 4.dp, bottom = 12.dp), fontSize = LucarneType.Body, color = LucarneColors.Muted)
                    TwitchModele.ETAPES.forEach { (a, b) -> if (b == null) Text(a, Modifier.padding(vertical = 5.dp), fontSize = LucarneType.Label) else Row(Modifier.padding(start = 16.dp, top = 2.dp, bottom = 2.dp)) { Text(a, Modifier.width(210.dp), fontSize = LucarneType.Label, color = LucarneColors.Muted); Text(b, fontSize = LucarneType.Label, fontWeight = FontWeight.SemiBold, color = LucarneColors.Accent) } }
                    m.erreur?.let { Text(it, Modifier.padding(top = 8.dp), fontSize = LucarneType.Label, color = LucarneColors.Danger) }
                    if (taper) Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) { LucarneTextField(id, { id = it.trim() }, "ID client", Modifier.width(360.dp)); LucarneButton("Valider", primary = true) { if (m.poserClient(id)) scope.launch { m.relier() } } }
                    else Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) { LucarneButton("Envoyer l'ID depuis mon téléphone", Modifier.safeFocus(entree), primary = true) { tel = true }; LucarneButton("Le taper ici") { taper = true } } }
                Column(horizontalAlignment = Alignment.CenterHorizontally) { CodeQr(TwitchModele.CREER, 190.dp); Text("Page de création", Modifier.padding(top = 8.dp), fontSize = LucarneType.Caption, color = LucarneColors.Muted); Text("dev.twitch.tv/console", fontSize = LucarneType.Caption, color = LucarneColors.Muted) }
            }
        }
    }
}

/** Le direct en plein écran. OK : pause. Gauche et droite : chaîne voisine. Haut ou Menu : options. */
@Composable
fun TwitchPlayer(depart: String, onExit: () -> Unit) {
    val ctx = LocalContext.current; var login by remember { mutableStateOf(depart) }; val page = remember { PageTwitch() }; val menu = LocalActionMenu.current; val f = remember { FocusRequester() }
    var tchat by remember { mutableStateOf(false) }; var main by remember { mutableStateOf(false) }; var bandeau by remember { mutableStateOf(true) }; val tchatPage = remember { PageTwitch() }
    LaunchedEffect(main) { if (!main) { delay(60); runCatching { f.requestFocus() } } }; LaunchedEffect(login) { bandeau = true; delay(5_000); bandeau = false }
    DisposableEffect(Unit) { val w = (ctx as? android.app.Activity)?.window; w?.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); onDispose { w?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) } }
    val fini = page.etat == "fini"; var lent by remember { mutableStateOf(false) }; LaunchedEffect(login, page.etat) { lent = false; if (page.etat != "lecture" && page.etat != "pause") { delay(12_000); lent = true } }
    fun voisine(n: Int) { val l = TwitchModele.file; val i = l.indexOf(login); if (l.size > 1 && i >= 0) login = l[(i + n + l.size) % l.size] }
    BackHandler { if (main) { page.donnerLaMain(false); main = false } else onExit() }
    val appli = remember { listOf("tv.twitch.android.app", "tv.twitch.android.viewer").firstNotNullOfOrNull { p -> ctx.packageManager.getLeanbackLaunchIntentForPackage(p) ?: ctx.packageManager.getLaunchIntentForPackage(p) } }
    fun options() { page.qualites { q, ici -> menu(MenuSpec(login, "Direct Twitch", listOfNotNull(MenuAction(if (tchat) "Masquer le tchat" else "Afficher le tchat") { tchat = !tchat },
        if (q.size > 1) MenuAction("Qualité", q.firstOrNull { it.first == ici }?.second ?: ici) { menu(MenuSpec("Qualité", null, q.map { (g, n) -> MenuAction((if (g == ici) "✓  " else "") + n) { page.qualite(g) } }, f)) } else null,
        MenuAction("Commandes de Twitch", "Pour valider un avertissement ; Retour pour en sortir") { main = true; page.donnerLaMain(true) }, appli?.let { a -> MenuAction("Ouvrir dans l'appli Twitch") { runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("twitch://stream/$login")).setPackage(a.`package` ?: a.component?.packageName)) }.onFailure { ctx.startActivity(a) } } }), f)) }
        if (page.vue == null) onExit() }
    Box(Modifier.fillMaxSize().background(Color.Black).focusRequester(f).onPreviewKeyEvent { e -> if (main) return@onPreviewKeyEvent false; val k = e.nativeKeyEvent; val bas = k.action == android.view.KeyEvent.ACTION_DOWN && k.repeatCount == 0
        when (k.keyCode) { 23, 66, 85, 126, 127 -> { if (bas) { page.basculer(); bandeau = true }; true }; 21 -> { if (bas) voisine(-1); true }; 22 -> { if (bas) voisine(1); true }; 19, 82 -> { if (bas) options(); true }; 20 -> { if (bas) bandeau = !bandeau; true }; else -> false } }.focusable()) {
        Row(Modifier.fillMaxSize()) { VueTwitch(login, page, Modifier.weight(1f).fillMaxHeight(), focalisable = main); if (tchat) VueTwitch(login, tchatPage, Modifier.width(340.dp).fillMaxHeight(), chat = true, focalisable = false) }
        if (bandeau || page.etat == "pause") Row(Modifier.align(Alignment.BottomStart).fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.8f)))).padding(horizontal = SafeH, vertical = SafeV), verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) { Text(login, fontSize = 30.sp, fontFamily = TitleFont); Text("OK : pause  ·  Gauche et droite : autre chaîne  ·  Haut : tchat et qualité", fontSize = LucarneType.Label, color = LucarneColors.Muted) } }
        if (fini || page.etat == "erreur" || lent && !main) Column(Modifier.align(Alignment.Center).clip(RoundedCornerShape(18.dp)).background(LucarneColors.Panel.copy(alpha = 0.95f)).padding(24.dp).widthIn(max = 460.dp)) {
            Text(if (fini) "Cette chaîne n'est plus en direct" else if (page.etat == "erreur") "Le lecteur Twitch ne s'ouvre pas" else "Twitch attend peut-être une réponse", fontSize = LucarneType.TitleSmall, fontWeight = FontWeight.SemiBold)
            Text(if (fini) "Retour pour choisir une autre chaîne." else if (page.etat == "erreur") "Vérifie Internet, puis réessaie." else "Haut, puis « Commandes de Twitch », pour valider un avertissement.", Modifier.padding(top = 6.dp), fontSize = LucarneType.Label, color = LucarneColors.Muted) }
    }
}
