package io.lucarne.tv

import androidx.activity.compose.BackHandler
import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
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
import io.lucarne.tv.data.ReminderBus
import io.lucarne.tv.data.Menu
import io.lucarne.tv.data.Repository
import io.lucarne.tv.mobile.*
import io.lucarne.tv.mobile.cast.*
import io.lucarne.tv.data.Playback
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import io.lucarne.tv.ui.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** L'interface tactile : un pouce sur l'écran fermé, deux colonnes sur le pliant ouvert. */
@Composable
fun Racine(app: LucarneApp) {
    val act = LocalContext.current as? androidx.activity.ComponentActivity
    LaunchedEffect(Unit) { act?.enableEdgeToEdge(SystemBarStyle.dark(android.graphics.Color.TRANSPARENT), SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)) }
    val nav = rememberNavController(); val repo = app.repo; val prefs = app.prefs; val scope = rememberCoroutineScope()
    val etat by repo.state.collectAsState(); val lien by DeepLink.pending.collectAsState()
    val ici by nav.currentBackStackEntryAsState(); val onglet by DeepLink.homeTab.collectAsState()
    LaunchedEffect(onglet) { if (onglet == TAB_SEARCH) { DeepLink.homeTab.value = null; Onglets.demande.value = 4 to 0 } }
    /** Une seule lecture à la fois, posée par-dessus la navigation : on peut la réduire et continuer à parcourir l'appli. */
    fun lancer(t: PlayerTarget, enr: String? = null) = Lectures.ouvrir(t, enr, if (enr != null) "rec:$enr" else when (t) { is PlayerTarget.Live -> "live:" + (repo.catalog?.liveGroupById?.get(t.id)?.key ?: "${t.id}"); is PlayerTarget.Vod -> "vod:${t.id}"; is PlayerTarget.Episode -> "ep:${t.seriesId}:${t.epId}"; is PlayerTarget.Timeshift -> "ts:${t.channelId}:${t.startSec}" })
    DisposableEffect(act) { onDispose { if (act?.isFinishing == true) Lectures.fermer() } }
    LaunchedEffect(lien, etat, ici?.destination?.route) { val r = lien ?: return@LaunchedEffect; if (etat !is Repository.State.Ready || nav.currentDestination?.route.let { it == null || it == "debut" || it.startsWith("compte") || it.startsWith("qui") }) return@LaunchedEffect; DeepLink.pending.value = null; if (!r.startsWith("play")) Lectures.reduite = Lectures.ouverte != null; nav.popBackStack("accueil", false); nav.navigate(r) }
    fun accueil() { Lectures.fermer(); repo.reset(); nav.navigate("accueil") { popUpTo(0) { inclusive = true } } }
    val a = remember(nav) { Actions({ nav.navigate(Routes.vod(it)) }, { nav.navigate(Routes.series(it)) }, { id -> scope.launch { val c = repo.catalog; val g = c?.liveGroupById?.get(id); val caches = prefs.hiddenCats.first(); val fav = g?.variants?.any { it.id in prefs.favLive.first() } == true
        nav.navigate(Routes.playLive(if (c != null && g != null) rememberedLiveId(repo, c, g) else id, if (fav) CAT_FAV else g?.categoryIds?.firstOrNull()?.let { k -> c.liveColumn.firstOrNull { it.id == k && "live:$k" !in caches }?.id } ?: CAT_ALL)) } }, { nav.navigate(Routes.playVod(it)) }, { s, e -> nav.navigate(Routes.playEp(s, e)) },
        { c, d, m -> nav.navigate(Routes.playTs(c, d, m)) }, { nav.navigate(Routes.person(it)) }, { nav.navigate("reglages") }, { nav.navigate("telechargements") }, { nav.navigate("enregistrement/$it") }, { Onglets.demande.value = 1 to 2 }, { if (it == "direct") Onglets.demande.value = 1 to 0 }, { Lectures.fermer(); nav.navigate("twitch/$it") }, { nav.navigate("plateforme/$it") }, { nav.navigate("qui/true") }, { nav.navigate("manette") }) }
    val ctx = LocalContext.current; val tele by Tele.etat.collectAsState(); val telecommande by Tele.ouvrir.collectAsState(); val vie = androidx.lifecycle.compose.LocalLifecycleOwner.current
    LaunchedEffect(Unit) { Tele.preparer(ctx, repo); Telechargements.de(ctx) }
    LaunchedEffect(vie) { vie.repeatOnLifecycle(Lifecycle.State.STARTED) { try { while (true) { Tele.chercher(true); delay(5 * 60_000) } } finally { Tele.chercher(false) } } }
    // Appli ouverte : la file repart, les séries en cours se préparent, les widgets se mettent à jour.
    val qui by prefs.personne.collectAsState(null)
    LaunchedEffect(vie, qui?.id, (etat as? Repository.State.Ready)?.catalog) { val c = (etat as? Repository.State.Ready)?.catalog ?: return@LaunchedEffect; Telechargements.de(ctx)?.avancer()
        vie.repeatOnLifecycle(Lifecycle.State.STARTED) { delay(6_000); while (true) { withContext(Dispatchers.IO) { runCatching { Instantane.ecrire(ctx, repo, c) }; if (Playback.active == 0 && !repo.prefs.inDemo()) runCatching { preparerSeries(ctx, repo, c) } }; delay(10 * 60_000) } } }
    HoteFeuille {
        NavHost(nav, "debut", Modifier.fillMaxSize().background(Nuit), enterTransition = { fadeIn(tween(180)) }, exitTransition = { fadeOut(tween(140)) }, popEnterTransition = { fadeIn(tween(180)) }, popExitTransition = { fadeOut(tween(140)) }) {
            composable("debut") { LaunchedEffect(Unit) { nav.navigate(if (prefs.account.first() == null) "compte/false" else if (prefs.personnes.first().size > 1) "qui/false" else "accueil") { popUpTo("debut") { inclusive = true } } }; Attente(Modifier.fillMaxSize()) }
            composable("compte/{ajout}", listOf(navArgument("ajout") { type = NavType.BoolType })) { Connexion(prefs, repo, it.arguments!!.getBoolean("ajout"), { nav.popBackStack() }) { accueil() } }
            composable("qui/{retour}", listOf(navArgument("retour") { type = NavType.BoolType })) { QuiRegardeMobile(prefs, if (it.arguments!!.getBoolean("retour")) ({ nav.popBackStack(); Unit }) else null) { accueil() } }
            composable("twitch/{login}") { LecteurTwitch(it.arguments!!.getString("login").orEmpty()) { nav.popBackStack() } }
            composable("plateforme/{id}") { x -> AvecCatalogue(repo, {}) { c -> Plateforme(repo, c, x.arguments!!.getString("id").orEmpty(), a) { nav.popBackStack() } } }
            composable("manette") { EcranManette({ nav.popBackStack() }) }
            composable("accueil") { AvecCatalogue(repo, { nav.navigate("compte/true") }, { nav.navigate("telechargements") }) { c -> Onglets(repo, c, a) } }
            composable("telechargements") {
                // Un profil enfant ne trouve ici que les titres jeunesse, et pas les enregistrements du direct.
                val enfant = prefs.personne.collectAsState(null).value?.enfant != false; val dl = remember { Telechargements.de(ctx) }; val m = prefs.compteNow.collectAsState().value.orEmpty(); val file = dl?.liste?.collectAsState()?.value.orEmpty().filter { it.compte == m && (!enfant || (etat as? Repository.State.Ready)?.catalog?.let { c -> it.serie?.let { s -> s in c.seriesById } ?: (it.numeroMedia in c.vodById) } == true) }; val v = dl?.vitesse?.collectAsState()?.value ?: 0; val enr by app.recordings.list.collectAsState()
                EcranTelechargements(file, v, enr, dl, { nav.popBackStack() }, { t -> nav.navigate(t.serie?.let { Routes.playEp(it, t.numeroMedia) } ?: Routes.playVod(t.numeroMedia)) }, { nav.navigate("enregistrement/$it") }) { r -> scope.launch(Dispatchers.IO) { app.recordings.delete(r) } }
            }
            composable("enregistrement/{id}") { x -> val r = x.arguments!!.getString("id").orEmpty(); val surTele = remember { tele.connecte }
                LaunchedEffect(Unit) { if (!surTele) lancer(PlayerTarget.Vod(-1), r) else app.recordings.list.value.firstOrNull { it.id == r }?.let { e -> Tele.envoyer(MediaTele(PlayerTarget.Vod(-1), r, e.title, e.channel, e.icon, false, null)) }; nav.popBackStack() }
            }
            composable("reglages") { AvecCatalogue(repo, {}) { c -> Reglages(app, repo, c, { nav.popBackStack() }, { nav.navigate("compte/true") }, { accueil() }, a) { Lectures.fermer(); repo.reset(); nav.navigate("compte/false") { popUpTo(0) { inclusive = true } } } } }
            val n = { c: String -> navArgument(c) { type = NavType.IntType } }
            composable(Routes.VOD_DETAIL, listOf(n("id"))) { x -> AvecCatalogue(repo, {}) { c -> FicheFilm(repo, c, x.arguments!!.getInt("id"), a) { nav.popBackStack() } } }
            composable(Routes.SERIES_DETAIL, listOf(n("id"))) { x -> AvecCatalogue(repo, {}) { c -> FicheSerie(repo, c, x.arguments!!.getInt("id"), a) { nav.popBackStack() } } }
            composable(Routes.PERSON, listOf(n("id"))) { x -> AvecCatalogue(repo, {}) { c -> Personne(repo, c, x.arguments!!.getInt("id"), a) { nav.popBackStack() } } }
            val lire: @Composable (PlayerTarget) -> Unit = { t -> AvecCatalogue(repo, {}) { _ -> LaunchedEffect(Unit) { if (tele.connecte) { Lectures.fermer(); envoyerTele(ctx, repo, t) } else lancer(t); nav.popBackStack() } } }
            composable(Routes.PLAYER_LIVE, listOf(n("id"), navArgument("cat") { type = NavType.StringType; defaultValue = CAT_ALL })) { lire(PlayerTarget.Live(it.arguments!!.getInt("id"), it.arguments!!.getString("cat") ?: CAT_ALL)) }
            composable(Routes.PLAYER_VOD, listOf(n("id"))) { lire(PlayerTarget.Vod(it.arguments!!.getInt("id"))) }
            composable(Routes.PLAYER_EP, listOf(n("seriesId"), n("epId"))) { lire(PlayerTarget.Episode(it.arguments!!.getInt("seriesId"), it.arguments!!.getInt("epId"))) }
            composable(Routes.PLAYER_TS, listOf(n("id"), navArgument("start") { type = NavType.IntType }, n("duration"))) { lire(PlayerTarget.Timeshift(it.arguments!!.getInt("id"), it.arguments!!.getInt("start").toLong(), it.arguments!!.getInt("duration"))) }
        }
        Lectures.ouverte?.let { o -> key(o.n) {
            val onglets = ici?.destination?.route == "accueil" && !large()
            // sans attendre le catalogue : il est là quand une lecture commence, et son actualisation ne doit pas la couper
            Lecteur(repo, o.cible, { Lectures.remplacer(it) }, o.enregistrement, Lectures.reduite, if (onglets) 82.dp else 12.dp, if (ici?.destination?.route == "accueil" && large()) 88.dp else 0.dp, { Lectures.reduite = it }) { if (Lectures.ouverte === o) Lectures.fermer() }
        } }
        androidx.compose.animation.AnimatedVisibility(telecommande && tele.media != null, enter = androidx.compose.animation.slideInVertically { it }, exit = androidx.compose.animation.slideOutVertically { it }) { Telecommande { Tele.ouvrir.value = false } }
        Rappel { nav.navigate(Routes.playLive(it, CAT_ALL)) }
    }
}

/** Un rappel arrive pendant qu'on est dans l'appli : une carte en haut, vingt secondes. */
@Composable
private fun Rappel(onVoir: (Int) -> Unit) {
    val r = ReminderBus.current.collectAsState().value
    DisposableEffect(r != null) { ReminderFocus.inBanner = r != null; onDispose { ReminderFocus.inBanner = false } }
    LaunchedEffect(r?.key) { if (r != null) { delay(20_000); if (ReminderBus.current.value?.key == r.key) ReminderBus.current.value = null } }
    if (r != null) Column(Modifier.statusBarsPadding().padding(12.dp).widthIn(max = 460.dp).fillMaxWidth().background(LucarneColors.Panel, RoundedCornerShape(22.dp)).border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(22.dp)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Texte("Commence ${io.lucarne.tv.data.ReminderAlarms.soon(r)} · ${r.channel}", taille = 13, couleur = Paille); Texte(r.title, taille = 18, titre = true, lignes = 2)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Bouton("Regarder", principal = true, icone = Signe.LECTURE) { ReminderBus.current.value = null; onVoir(r.channelId) }; Bouton("Plus tard") { ReminderBus.current.value = null } }
    }
}

@Composable
private fun AvecCatalogue(repo: Repository, onCompte: () -> Unit, horsLigne: (() -> Unit)? = null, contenu: @Composable (Repository.Catalog) -> Unit) {
    val s by repo.state.collectAsState()
    LaunchedEffect(s is Repository.State.Idle) { if (s is Repository.State.Idle) repo.loadAsync() }
    when (val x = s) {
        is Repository.State.Ready -> contenu(x.catalog)
        is Repository.State.Error -> Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally) { Vide("Serveur injoignable", x.message); Bouton("Réessayer", principal = true) { repo.reloadAsync() }; if (horsLigne != null) Bouton("Mes téléchargements", icone = Signe.TELECHARGER, onClick = horsLigne); Bouton("Autre compte", onClick = onCompte) }
        else -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally) { val l = x as? Repository.State.Loading; Attente(Modifier.size(90.dp)); Texte(l?.step ?: "Ouverture de ton catalogue", taille = 15, couleur = Brume); l?.progress?.let { Barre(it, Modifier.width(220.dp)) } }
    }
}

/** La barre d'un enregistrement qui continue sans lecteur ouvert. */
@Composable
private fun EnCours(repo: Repository, a: Actions, modifier: Modifier) {
    val app = LocalContext.current.applicationContext as? io.lucarne.tv.LucarneApp ?: return; val id = remember { EnregistreFond.de(app) }.chaine.collectAsState().value ?: return; val r = app.recordings.live.collectAsState().value ?: return
    MiniEnregistrement(r.title, repo.catalog?.liveGroupById?.get(id)?.title ?: "direct", { app.recordings.finish() }, modifier) { a.chaine(id) }
}

object Onglets { val demande = kotlinx.coroutines.flow.MutableStateFlow<Pair<Int, Int>?>(null) }

/** Le numéro d'onglet et l'icône de chaque menu. */
val Menu.onglet get() = when (this) { Menu.DIRECT -> 1; Menu.FILMS -> 2; Menu.SERIES -> 3; Menu.GUIDE -> 5; Menu.SPORT -> 6; Menu.TWITCH -> 7; else -> 4 }
val Menu.icone get() = when (this) { Menu.DIRECT -> EntryIcon.Live; Menu.FILMS -> EntryIcon.Film; Menu.SERIES -> EntryIcon.Series; Menu.GUIDE -> EntryIcon.Guide; Menu.SPORT -> EntryIcon.Sport; Menu.TWITCH -> EntryIcon.Twitch; else -> EntryIcon.Search }

/** L'accueil, les menus choisis, la loupe : en bas sous le pouce, ou sur le côté quand le pliant est ouvert. */
@Composable
fun Onglets(repo: Repository, catalog: Repository.Catalog, a: Actions, initial: Int = 0, vueDirect: Int = 0, recherche: String = "") {
    var i by rememberSaveable { mutableIntStateOf(initial) }; var vue by rememberSaveable { mutableIntStateOf(vueDirect) }; val garde = rememberSaveableStateHolder()
    val leve = if (Lectures.enPetit) 80.dp else 0.dp
    BackHandler(i != 0 && !Lectures.enGrand) { i = 0 }
    val masques by Menu.caches.collectAsState(); val barre by Menu.barre.collectAsState(); val vues = vuesDirect()
    val nomDirect = if (vues.size == 1) vues[0].second.let { if (it == "Chaînes") "Direct" else it } else "Direct"
    val milieu = remember(barre, masques) { Menu.visibles(barre, masques) }; val ailleurs = remember(barre, masques) { Menu.raccourcis(barre, masques) }
    val l = listOf(Triple(0, "Accueil", EntryIcon.Home)) + milieu.map { Triple(it.onglet, if (it == Menu.DIRECT) nomDirect else it.nom, it.icone) } + (if (Menu.RECHERCHE in masques) emptyList() else listOf(Triple(4, "Recherche", EntryIcon.Search)))
    // Un menu demandé d'ailleurs s'ouvre dans son onglet s'il en a un, sinon dans Direct ou par-dessus l'accueil.
    val d by Onglets.demande.collectAsState(); LaunchedEffect(d) { d?.let { (k, v) -> val seul = VUES_DIRECT.getOrNull(v)?.takeIf { k == 1 && v > 0 && it in milieu }; if (seul != null) i = seul.onglet else { vue = v; if (k == 1) garde.removeState(1); i = k }; Onglets.demande.value = null } }
    LaunchedEffect(l, ailleurs, i) { if (l.none { it.first == i } && ailleurs.none { it.onglet == i }) i = 0 }
    val page: @Composable () -> Unit = { garde.SaveableStateProvider(i) { when (i) { 0 -> Accueil(repo, catalog, a, ailleurs.map { it.onglet to if (it == Menu.DIRECT) nomDirect else it.nom }) { i = it }; 1 -> if (vues.isNotEmpty()) Direct(repo, catalog, a, vue); 2 -> Catalogue(repo, catalog, true, a); 3 -> Catalogue(repo, catalog, false, a); 5, 6, 7 -> Direct(repo, catalog, a, i - 4, true); else -> Recherche(repo, catalog, a, recherche) } } }
    val allume = if (l.any { it.first == i }) i else 0
    if (large()) Row(Modifier.fillMaxSize().background(Nuit)) {
        Column(Modifier.width(88.dp).fillMaxHeight().systemBarsPadding().padding(vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            LucarneMark(size = 44.dp); Spacer(Modifier.height(14.dp)); l.forEach { (k, n, ic) -> Onglet(n, ic, k == allume, Modifier.fillMaxWidth()) { i = k } }
        }
        Box(Modifier.weight(1f)) { page(); MiniTele(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 12.dp + leve).widthIn(max = 460.dp)); EnCours(repo, a, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 12.dp + leve).widthIn(max = 460.dp)) }
    } else Box(Modifier.fillMaxSize().background(Nuit)) {
        page()
        MiniTele(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 82.dp + leve)); EnCours(repo, a, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 82.dp + leve))
        Row(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp).fillMaxWidth().background(LucarneColors.Panel.copy(alpha = 0.97f), RoundedCornerShape(30.dp)).border(1.dp, Color.White.copy(alpha = 0.11f), RoundedCornerShape(30.dp)).padding(horizontal = 6.dp, vertical = 5.dp)) { l.forEach { (k, n, ic) -> Onglet(n, ic, k == allume, Modifier.weight(1f)) { i = k } } }
    }
}

@Composable
private fun Onglet(n: String, ic: EntryIcon, actif: Boolean, m: Modifier, onClick: () -> Unit) {
    Column(m.heightIn(min = 54.dp).touche(n, onClick = onClick).background(if (actif) Color.White.copy(alpha = 0.10f) else Color.Transparent, RoundedCornerShape(24.dp)).padding(vertical = 7.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        LucarneIcon(ic, if (actif) Paille else Craie.copy(alpha = 0.7f), size = 22.dp); Texte(n, taille = 11, gras = FontWeight.SemiBold, couleur = if (actif) Paille else Craie.copy(alpha = 0.7f))
    }
}
