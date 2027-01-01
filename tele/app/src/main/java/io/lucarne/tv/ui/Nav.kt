package io.lucarne.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import io.lucarne.tv.data.Prefs
import io.lucarne.tv.data.Repository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

object Routes {
    const val LOGIN = "login?add={add}"
    const val HOME = "home"
    const val VOD_DETAIL = "vod/{id}"
    const val SERIES_DETAIL = "series/{id}"
    const val PLAYER_LIVE = "play/live/{id}?cat={cat}"
    const val PLAYER_VOD = "play/vod/{id}"
    const val PLAYER_EP = "play/ep/{seriesId}/{epId}"
    const val PLAYER_TS = "play/ts/{id}/{start}/{duration}"
    const val PLAYER_REC = "play/rec/{id}"
    const val QUI = "qui"
    const val TWITCH = "twitch/{login}"
    const val PERSON = "person/{id}"
    const val SEE_ALL = "all/{code}"
    const val PLATFORM = "plat/{id}"

    fun login(add: Boolean = false) = "login?add=$add"
    fun vod(id: Int) = "vod/$id"
    fun series(id: Int) = "series/$id"
    fun playLive(id: Int, cat: String) = "play/live/$id?cat=$cat"
    fun playVod(id: Int) = "play/vod/$id"
    fun playEp(seriesId: Int, epId: Int) = "play/ep/$seriesId/$epId"
    fun playTs(id: Int, startSec: Long, durationMin: Int) = "play/ts/$id/$startSec/$durationMin"
    fun playRec(id: String) = "play/rec/$id"
    fun twitch(login: String) = "twitch/$login"
    fun person(id: Int) = "person/$id"
    fun seeAll(code: String) = "all/$code"
    fun platform(id: String) = "plat/$id"
}

@Composable
fun AppNav(prefs: Prefs, repo: Repository) {
    val nav = rememberNavController()

    // Lien lucarne:// reçu du launcher : on attend d'être sur l'accueil avec le catalogue chargé, puis on navigue
    val pending by DeepLink.pending.collectAsState()
    val repoState by repo.state.collectAsState()
    LaunchedEffect(pending, repoState) {
        val route = pending ?: return@LaunchedEffect
        if (repoState !is Repository.State.Ready) return@LaunchedEffect
        if (nav.currentDestination?.route.let { it == "boot" || it == Routes.QUI } || nav.currentDestination?.route?.startsWith("login") == true) return@LaunchedEffect
        DeepLink.pending.value = null
        DeepLink.openedExternally = true
        // Retour cohérent : on repart de l'accueil. Sinon la page en cours (fiche d'une série, lecteur…) reste sous le direct et Retour y ramène
        // au lieu de l'onglet du contenu regardé.
        nav.popBackStack(Routes.HOME, inclusive = false)
        nav.navigate(route)
    }

    // Loupe du menu : on remonte à l'accueil, qui ouvre la recherche
    LaunchedEffect(nav) { DeepLink.homeTab.collect { if (it != null && nav.currentDestination?.route.let { r -> r != null && r != Routes.HOME && r != "boot" && r != Routes.QUI && !r.startsWith("login") }) { DeepLink.openedExternally = false; nav.popBackStack(Routes.HOME, inclusive = false) } } }

    // Ouvert depuis le launcher : quand on revient sur l'accueil de Lucarne, on rend la main au launcher (un seul Retour)
    val activity = androidx.compose.ui.platform.LocalContext.current as? android.app.Activity
    DisposableEffect(nav) {
        val l = androidx.navigation.NavController.OnDestinationChangedListener { _, dest, _ ->
            if (dest.route == Routes.HOME && DeepLink.openedExternally) {
                DeepLink.openedExternally = false
                activity?.moveTaskToBack(true)
            }
        }
        nav.addOnDestinationChangedListener(l)
        onDispose { nav.removeOnDestinationChangedListener(l) }
    }

    val scope = rememberCoroutineScope()
    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
    ActionMenuHost {   // menus d'appui long partout, lecteur compris (« Me prévenir » depuis le direct)
    NavHost(
        navController = nav,
        startDestination = "boot",
        modifier = Modifier.fillMaxSize().background(LucarneColors.Bg),
        // fondu court entre écrans (Navigation Compose fait 700 ms par défaut : trop lent à la télécommande)
        enterTransition = { androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(150)) },
        exitTransition = { androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(150)) },
        popEnterTransition = { androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(150)) },
        popExitTransition = { androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(150)) },
    ) {
        composable("boot") {
            LaunchedEffect(Unit) {
                val target = if (prefs.account.first() == null) Routes.login() else if (prefs.personnes.first().size > 1) Routes.QUI else Routes.HOME
                nav.navigate(target) { popUpTo("boot") { inclusive = true } }
            }
            CenterMessage("Lucarne", LucarneColors.Accent)
        }
        composable(Routes.LOGIN, arguments = listOf(navArgument("add") { type = NavType.BoolType; defaultValue = false })) {
            val add = it.arguments?.getBoolean("add") ?: false
            LoginScreen(prefs, repo, addMode = add, onCancel = { nav.popBackStack() }) {
                repo.reset()
                nav.navigate(Routes.HOME) { popUpTo(0) { inclusive = true } }
            }
        }
        composable(Routes.QUI) { QuiRegarde(prefs) { repo.reset(); nav.navigate(Routes.HOME) { popUpTo(0) { inclusive = true } } } }
        composable(Routes.TWITCH, arguments = listOf(navArgument("login") { type = NavType.StringType })) { TwitchPlayer(it.arguments?.getString("login").orEmpty()) { nav.popBackStack() } }
        composable(Routes.HOME) {
            HomeScreen(
                repo = repo,
                onOpenVod = { nav.navigate(Routes.vod(it)) },
                onOpenSeries = { nav.navigate(Routes.series(it)) },
                onPlayLive = { id, cat -> nav.navigate(Routes.playLive(id, cat)) },
                onPlayVod = { nav.navigate(Routes.playVod(it)) },
                onPlayEp = { s, e -> nav.navigate(Routes.playEp(s, e)) },
                onPlayTimeshift = { id, start, dur -> nav.navigate(Routes.playTs(id, start, dur)) },
                onAddProfile = { nav.navigate(Routes.login(add = true)) },
                onSwitchProfile = { repo.reset(); nav.navigate(Routes.HOME) { popUpTo(0) { inclusive = true } } },
                onLogout = { repo.reset(); nav.navigate(Routes.login()) { popUpTo(0) { inclusive = true } } },
                onSeeAll = { nav.navigate(Routes.seeAll(it)) },
                onOpenPlatform = { nav.navigate(Routes.platform(it)) },
                onPlayTwitch = { nav.navigate(Routes.twitch(it)) },
                onQuiRegarde = { nav.navigate(Routes.QUI) },
                onPlayRec = { nav.navigate(Routes.playRec(it)) },
            )
        }
        composable(Routes.VOD_DETAIL, arguments = listOf(navArgument("id") { type = NavType.IntType })) {
            val id = it.arguments!!.getInt("id")
            WithCatalog(repo) {
                VodDetailScreen(repo, id, onPlay = { vid -> nav.navigate(Routes.playVod(vid)) }, onOpenVod = { nav.navigate(Routes.vod(it)) },
                    onOpenPerson = { nav.navigate(Routes.person(it)) })
            }
        }
        composable(Routes.SERIES_DETAIL, arguments = listOf(navArgument("id") { type = NavType.IntType })) {
            val id = it.arguments!!.getInt("id")
            WithCatalog(repo) {
                SeriesDetailScreen(repo, id, onPlay = { sid, ep -> nav.navigate(Routes.playEp(sid, ep)) }, onOpenPerson = { nav.navigate(Routes.person(it)) }, onOpenSeries = { nav.navigate(Routes.series(it)) })
            }
        }
        composable(Routes.SEE_ALL, arguments = listOf(navArgument("code") { type = NavType.StringType })) {
            WithCatalog(repo) { SeeAllScreen(repo, it.arguments?.getString("code") ?: "F", onOpenVod = { v -> nav.navigate(Routes.vod(v)) }, onOpenSeries = { s -> nav.navigate(Routes.series(s)) }) }
        }
        // page d'une plateforme (OK sur son logo dans Découvrir) : ses films et séries du catalogue
        composable(Routes.PLATFORM, arguments = listOf(navArgument("id") { type = NavType.StringType })) {
            val sid = it.arguments?.getString("id").orEmpty()
            WithCatalog(repo) { io.lucarne.tv.v2.PlateformeScreen(repo, repo.catalog!!, sid, onOpenVod = { v -> nav.navigate(Routes.vod(v)) }, onOpenSeries = { s -> nav.navigate(Routes.series(s)) }) }
        }
        // page acteur : sa photo, son nom, ses films et séries présents dans le catalogue
        composable(Routes.PERSON, arguments = listOf(navArgument("id") { type = NavType.IntType })) {
            val id = it.arguments!!.getInt("id")
            WithCatalog(repo) { PersonScreen(repo, id, onOpenVod = { v -> nav.navigate(Routes.vod(v)) }, onOpenSeries = { s -> nav.navigate(Routes.series(s)) }) }
        }
        composable(
            Routes.PLAYER_LIVE,
            arguments = listOf(navArgument("id") { type = NavType.IntType }, navArgument("cat") { type = NavType.StringType; defaultValue = "all" })
        ) {
            WithCatalog(repo) { PlayerScreen(repo, PlayerTarget.Live(it.arguments!!.getInt("id"), it.arguments!!.getString("cat") ?: "all"), onSwitch = { r -> nav.replaceTop(r) }) { nav.popBackStack() } }
        }
        composable(Routes.PLAYER_REC, arguments = listOf(navArgument("id") { type = NavType.StringType })) {
            val app = androidx.compose.ui.platform.LocalContext.current.applicationContext as io.lucarne.tv.LucarneApp
            RecordingPlayer(app.recordings, it.arguments?.getString("id").orEmpty()) { nav.popBackStack() }
        }
        composable(Routes.PLAYER_VOD, arguments = listOf(navArgument("id") { type = NavType.IntType })) {
            WithCatalog(repo) { PlayerScreen(repo, PlayerTarget.Vod(it.arguments!!.getInt("id"))) { nav.popBackStack() } }
        }
        composable(
            Routes.PLAYER_EP,
            arguments = listOf(navArgument("seriesId") { type = NavType.IntType }, navArgument("epId") { type = NavType.IntType })
        ) {
            WithCatalog(repo) { PlayerScreen(repo, PlayerTarget.Episode(it.arguments!!.getInt("seriesId"), it.arguments!!.getInt("epId"))) { nav.popBackStack() } }
        }
        composable(
            Routes.PLAYER_TS,
            arguments = listOf(navArgument("id") { type = NavType.IntType }, navArgument("start") { type = NavType.LongType }, navArgument("duration") { type = NavType.IntType })
        ) {
            WithCatalog(repo) { PlayerScreen(repo, PlayerTarget.Timeshift(it.arguments!!.getInt("id"), it.arguments!!.getLong("start"), it.arguments!!.getInt("duration")), onSwitch = { r -> nav.replaceTop(r) }) { nav.popBackStack() } }
        }
    }
    }
    // rappel de programme : bandeau par-dessus tous les écrans ; « Regarder » ouvre la chaîne dans la qualité retenue
    // (et remplace le lecteur en cours, s'il y en a un : un seul flux à la fois)
    ReminderBanner { r ->
        scope.launch {
            val catalog = repo.catalog ?: return@launch
            val g = catalog.liveGroupById[r.channelId]
            val q = g?.let { runCatching { prefs.quality("live", it.key) }.getOrNull() }
            val id = if (g != null && q != null) liveOptions(catalog, g.variants).firstOrNull { o -> o.named(q) }?.id ?: r.channelId else r.channelId
            val route = Routes.playLive(id, "all")
            // en direct / replay : la chaîne remplace le lecteur ; pendant un film ou un épisode : elle s'ouvre par-dessus,
            // et Retour ramène au film, qui reprend à sa position enregistrée
            val cur = nav.currentDestination?.route.orEmpty()
            if (cur.startsWith("play/live") || cur.startsWith("play/ts")) nav.replaceTop(route) else nav.navigate(route)
        }
    }
    }
}

/**
 * Fiches et lecteur ont besoin du catalogue. Après un arrêt de l'appli par Fire OS en arrière-plan, Android rouvre
 * directement l'écran où l'on était : le catalogue est alors relu depuis le cache de l'appareil (pas de téléchargement),
 * puis l'écran s'affiche. Avant : « Catalogue non chargé » ou « Film introuvable ».
 */
@Composable
private fun WithCatalog(repo: Repository, content: @Composable () -> Unit) {
    val st by repo.state.collectAsState()
    LaunchedEffect(Unit) { repo.load() }   // sans effet si le catalogue est déjà là
    when (val s = st) {
        is Repository.State.Ready -> content()
        is Repository.State.Error -> CenterMessage(s.message, LucarneColors.Danger)
        else -> CenterMessage("Ouverture du catalogue…")
    }
}

/** Remplace l'écran du dessus (lecteur direct ↔ replay) : Retour ramène là d'où le lecteur avait été ouvert. */
private fun androidx.navigation.NavHostController.replaceTop(route: String) {
    val top = currentBackStackEntry?.destination?.id
    navigate(route) { if (top != null) popUpTo(top) { inclusive = true } }
}