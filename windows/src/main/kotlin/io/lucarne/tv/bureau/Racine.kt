package io.lucarne.tv.bureau

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.savedstate.read
import io.lucarne.tv.Dire
import io.lucarne.tv.LucarneApp
import io.lucarne.tv.data.*
import io.lucarne.tv.data.Menu
import io.lucarne.tv.lecture.Taille
import io.lucarne.tv.ui.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first

/** Échap, la touche Retour et le bouton latéral de la souris. */
object Navigation { var retour: () -> Boolean = { false }; fun revenir() = androidx.activity.compose.Retours.revenir() || retour() }

/** Tous les écrans, et ce qui se pose par-dessus. */
@Composable
fun Racine(app: LucarneApp) {
    val nav = rememberNavController(); val repo = app.repo; val prefs = app.prefs; val scope = rememberCoroutineScope(); val etat by repo.state.collectAsState(); val j = app.joueur
    val focus = androidx.compose.ui.platform.LocalFocusManager.current; SideEffect { Fleches.aller = { focus.moveFocus(it) } }
    SideEffect { Navigation.retour = { nav.previousBackStackEntry?.destination?.route.let { it != null && it != "debut" } && nav.popBackStack() } }
    fun accueil() { j.fermer(true); repo.reset(); nav.navigate("accueil") { popUpTo(0) { inclusive = true } } }
    fun chaine(id: Int) { scope.launch { val c = repo.catalog; val g = c?.liveGroupById?.get(id); val caches = prefs.hiddenCats.first(); val fav = g?.variants?.any { it.id in prefs.favLive.first() } == true
        j.ouvrir(PlayerTarget.Live(if (c != null && g != null) rememberedLiveId(repo, c, g) else id, if (fav) CAT_FAV else g?.categoryIds?.firstOrNull()?.let { k -> c.liveColumn.firstOrNull { it.id == k && "live:$k" !in caches }?.id } ?: CAT_ALL)) } }
    val a = remember(nav) { Actions({ nav.navigate("film/$it") }, { nav.navigate("serie/$it") }, ::chaine, { j.ouvrir(PlayerTarget.Vod(it)) }, { s, e -> j.ouvrir(PlayerTarget.Episode(s, e)) }, { c, d, m -> j.ouvrir(PlayerTarget.Timeshift(c, d, m)) }, { nav.navigate("personne/$it") }, { nav.navigate("reglages") }, { nav.navigate("telechargements") },
        { j.ouvrir(PlayerTarget.Vod(-1), it) }, { Onglets.demande.value = 1 to 2; nav.popBackStack("accueil", false) }, { if (it == "direct") Onglets.demande.value = 1 to 0 }, { if (Regex("[A-Za-z0-9_]{2,30}").matches(it)) { if (j.rec.value == null) j.fermer() else if (j.ouvert) j.pausePour(true); ouvrirFenetre("https://www.twitch.tv/$it") } }, { nav.navigate("plateforme/$it") }, { nav.navigate("qui/true") }) }
    val moi by prefs.personne.collectAsState(null); val catalogue = (etat as? Repository.State.Ready)?.catalog
    LaunchedEffect(moi?.id, catalogue) { val c = catalogue ?: return@LaunchedEffect; Telechargements.de(app)?.avancer(); delay(6_000); while (true) { if (Playback.active == 0 && !prefs.inDemo()) withContext(Dispatchers.IO) { runCatching { preparerSeries(app, repo, c) } }; delay(10 * 60_000) } }
    HoteFeuille { Box(Modifier.fillMaxSize().background(Nuit)) {
        NavHost(nav, "debut", Modifier.fillMaxSize(), enterTransition = { fadeIn(tween(160)) }, exitTransition = { fadeOut(tween(120)) }, popEnterTransition = { fadeIn(tween(160)) }, popExitTransition = { fadeOut(tween(120)) }) {
            val oui = { c: String -> navArgument(c) { type = NavType.BoolType } }; val n = { c: String -> navArgument(c) { type = NavType.IntType } }
            composable("debut") { LaunchedEffect(Unit) { nav.navigate(if (prefs.account.first() == null) "compte/false" else if (prefs.personnes.first().size > 1) "qui/false" else "accueil") { popUpTo("debut") { inclusive = true } } }; Attente(Modifier.fillMaxSize()) }
            composable("compte/{ajout}", listOf(oui("ajout"))) { Connexion(prefs, repo, it.arguments!!.read { getBoolean("ajout") }, { nav.popBackStack() }) { accueil() } }
            composable("qui/{retour}", listOf(oui("retour"))) { QuiRegardeMobile(prefs, if (it.arguments!!.read { getBoolean("retour") }) ({ nav.popBackStack(); Unit }) else null) { accueil() } }
            composable("plateforme/{id}") { x -> AvecCatalogue(repo, {}) { c -> Plateforme(repo, c, x.arguments!!.read { getString("id") }, a) { nav.popBackStack() } } }
            composable("accueil") { AvecCatalogue(repo, { nav.navigate("compte/true") }, { nav.navigate("telechargements") }) { c -> Onglets(repo, c, a) } }
            composable("telechargements") {
                // Un profil enfant ne trouve ici que les titres jeunesse, et pas les enregistrements du direct.
                val enfant = moi?.enfant != false; val dl = remember { Telechargements.de(app) }; val m = prefs.compteNow.collectAsState().value.orEmpty(); val file = dl?.liste?.collectAsState()?.value.orEmpty().filter { it.compte == m && (!enfant || catalogue?.let { c -> it.serie?.let { s -> s in c.seriesById } ?: (it.numeroMedia in c.vodById) } == true) }; val v = dl?.vitesse?.collectAsState()?.value ?: 0; val enr by app.recordings.list.collectAsState()
                EcranTelechargements(file, v, if (enfant) emptyList() else enr, dl, { nav.popBackStack() }, { t -> j.ouvrir(t.serie?.let { PlayerTarget.Episode(it, t.numeroMedia) } ?: PlayerTarget.Vod(t.numeroMedia)) }, a.enregistrement) { r -> scope.launch(Dispatchers.IO) { app.recordings.delete(r) } } }
            composable("reglages") { AvecCatalogue(repo, {}) { c -> Reglages(app, repo, c, { nav.popBackStack() }, { nav.navigate("compte/true") }, { accueil() }, a) { j.fermer(true); repo.reset(); nav.navigate("compte/false") { popUpTo(0) { inclusive = true } } } } }
            composable("film/{id}", listOf(n("id"))) { x -> AvecCatalogue(repo, {}) { c -> FicheFilm(repo, c, x.arguments!!.read { getInt("id") }, a) { nav.popBackStack() } } }
            composable("serie/{id}", listOf(n("id"))) { x -> AvecCatalogue(repo, {}) { c -> FicheSerie(repo, c, x.arguments!!.read { getInt("id") }, a) { nav.popBackStack() } } }
            composable("personne/{id}", listOf(n("id"))) { x -> AvecCatalogue(repo, {}) { c -> Personne(repo, c, x.arguments!!.read { getInt("id") }, a) { nav.popBackStack() } } }
        }
        val rec by j.rec.collectAsState(); if (j.taille == Taille.CACHE && j.ouvert) rec?.let { r -> EnregistrementEnCours(r.titre, j, Modifier.align(Alignment.BottomEnd).padding(18.dp)) }
        Rappel { j.ouvrir(PlayerTarget.Live(it, CAT_ALL)) }; Mot(Modifier.align(Alignment.BottomCenter))
    } }
}

/** Une phrase brève : confirmée, puis effacée. */
@Composable
fun Mot(modifier: Modifier = Modifier) { val m by Dire.mot.collectAsState(); var garde by remember { mutableStateOf("") }; m?.let { garde = it }; LaunchedEffect(m) { if (m != null) { delay(4_500); Dire.mot.value = null } }
    AnimatedVisibility(m != null, modifier.padding(bottom = 26.dp), enter = fadeIn(), exit = fadeOut()) { Box(Modifier.background(LucarneColors.Panel, CircleShape).border(1.dp, Color.White.copy(alpha = 0.14f), CircleShape).padding(horizontal = 22.dp, vertical = 13.dp)) { Texte(garde, taille = 14, gras = FontWeight.SemiBold, lignes = 2) } } }

/** Un rappel arrive pendant que Lucarne est ouvert : une carte en haut, vingt secondes. */
@Composable
fun Rappel(onVoir: (Int) -> Unit) {
    val r = ReminderBus.current.collectAsState().value
    LaunchedEffect(r?.key) { if (r != null) { delay(20_000); if (ReminderBus.current.value?.key == r.key) ReminderBus.current.value = null } }
    if (r != null) Column(Modifier.padding(18.dp).width(420.dp).background(LucarneColors.Panel, RoundedCornerShape(22.dp)).border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(22.dp)).padding(18.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Texte("${r.channel} · ${hhmm(r.start)}", taille = 13, couleur = Paille); Texte(r.title, taille = 18, titre = true, lignes = 2)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Bouton("Regarder", principal = true, icone = Signe.LECTURE) { ReminderBus.current.value = null; onVoir(r.channelId) }; Bouton("Plus tard") { ReminderBus.current.value = null } } }
}

@Composable
private fun AvecCatalogue(repo: Repository, onCompte: () -> Unit, horsLigne: (() -> Unit)? = null, contenu: @Composable (Repository.Catalog) -> Unit) {
    val s by repo.state.collectAsState(); LaunchedEffect(s is Repository.State.Idle) { if (s is Repository.State.Idle) repo.loadAsync() }
    when (val x = s) {
        is Repository.State.Ready -> contenu(x.catalog)
        is Repository.State.Error -> Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally) { Vide("Serveur injoignable", x.message); Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { Bouton("Réessayer", principal = true) { repo.reloadAsync() }; if (horsLigne != null) Bouton("Mes téléchargements", icone = Signe.TELECHARGER, onClick = horsLigne); Bouton("Autre compte", onClick = onCompte) } }
        else -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally) { val l = x as? Repository.State.Loading; Attente(Modifier.size(90.dp)); Texte(l?.step ?: "Ouverture de ton catalogue", taille = 15, couleur = Brume); l?.progress?.let { Barre(it, Modifier.width(260.dp)) } }
    }
}

/** Un enregistrement qui continue sans la vidéo. */
@Composable
private fun EnregistrementEnCours(titre: String, j: io.lucarne.tv.lecture.Joueur, modifier: Modifier) { val feuille = LocalFeuille.current
    Row(modifier.width(400.dp).background(LucarneColors.Panel, RoundedCornerShape(18.dp)).border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(18.dp)).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).touche("Regarder ${j.titre}") { j.agrandir() }, verticalAlignment = Alignment.CenterVertically) { Box(Modifier.padding(start = 8.dp).size(11.dp).background(LucarneColors.Live, CircleShape)); Column(Modifier.padding(horizontal = 14.dp)) { Texte(titre, taille = 15, gras = FontWeight.Bold); Texte("Enregistrement · ${j.titre}", taille = 12, couleur = Brume) } }
        Bouton("Arrêter") { feuille.spec = MenuSpec(titre, "Ce qui est enregistré est gardé dans Vidéos › Lucarne", listOf(MenuAction("Arrêter et garder") { j.fermer(true) })) } } }

/** Le menu sur le côté, et l'écran choisi. */
@Composable
fun Onglets(repo: Repository, catalog: Repository.Catalog, a: Actions, initial: Int = 0, vueDirect: Int = 0, recherche: String = "") {
    var i by rememberSaveable { mutableIntStateOf(initial) }; var vue by rememberSaveable { mutableIntStateOf(vueDirect) }; val garde = rememberSaveableStateHolder()
    val d by Onglets.demande.collectAsState(); LaunchedEffect(d) { d?.let { vue = it.second; if (it.first == 1) garde.removeState(1); i = it.first; Onglets.demande.value = null } }
    BackHandler(i != 0 && !Lectures.enGrand) { i = 0 }; val masques by Menu.caches.collectAsState(); val vues = vuesDirect()
    val l = listOf(Triple(0, "Accueil", EntryIcon.Home), Triple(1, if (vues.size == 1) vues[0].second.let { if (it == "Chaînes") "Direct" else it } else "Direct", EntryIcon.Live), Triple(2, "Films", EntryIcon.Film), Triple(3, "Séries", EntryIcon.Series), Triple(4, "Recherche", EntryIcon.Search))
        .filter { (k, _, _) -> when (k) { 1 -> vues.isNotEmpty(); 2 -> Menu.FILMS !in masques; 3 -> Menu.SERIES !in masques; 4 -> Menu.RECHERCHE !in masques; else -> true } }
    LaunchedEffect(l.size, i) { if (l.none { it.first == i }) i = 0 }
    Row(Modifier.fillMaxSize().background(Nuit)) {
        Column(Modifier.width(92.dp).fillMaxHeight().padding(vertical = 14.dp, horizontal = 6.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) { LucarneMark(size = 46.dp); Spacer(Modifier.height(14.dp)); l.forEach { (k, n, ic) -> Onglet(n, ic, k == i) { i = k } }; Spacer(Modifier.weight(1f)); Onglet("Réglages", EntryIcon.Gear, false, a.reglages) }
        Box(Modifier.weight(1f)) { garde.SaveableStateProvider(i) { when (i) { 0 -> Accueil(repo, catalog, a); 1 -> if (vues.isNotEmpty()) Direct(repo, catalog, a, vue); 2 -> Catalogue(repo, catalog, true, a); 3 -> Catalogue(repo, catalog, false, a); else -> Recherche(repo, catalog, a, recherche) } } }
    }
}
@Composable
private fun Onglet(n: String, ic: EntryIcon, actif: Boolean, onClick: () -> Unit) = Column(Modifier.fillMaxWidth().touche(n, onClick = onClick).background(if (actif) Color.White.copy(alpha = 0.10f) else Color.Transparent, RoundedCornerShape(20.dp)).padding(vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) { LucarneIcon(ic, if (actif) Paille else Craie.copy(alpha = 0.7f), size = 22.dp); Texte(n, taille = 12, gras = FontWeight.SemiBold, couleur = if (actif) Paille else Craie.copy(alpha = 0.7f)) }
