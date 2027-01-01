package io.lucarne.tv.ui

import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.ui.layout.layout
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import io.lucarne.tv.data.Repository
import kotlinx.coroutines.launch

private val TABS = listOf("Accueil", "Direct", "Guide", "Films", "Séries", "Recherche", "Favoris", "Réglages", "Sport", "Twitch", "Découvrir")
const val TAB_LIVE = 1
const val TAB_VOD = 3
const val TAB_SERIES = 4
const val TAB_SEARCH = 5
const val TAB_DISCOVER = 10
const val TAB_TWITCH = 9
const val TAB_SPORT = 8   // ajouté en dernier : les numéros des autres onglets (gardés d'une ouverture à l'autre) ne bougent pas

/** Marges de sécurité TV (5 %) : 48 dp sur les côtés, 27 dp en haut et en bas. */
val SafeH = 48.dp
val SafeV = 27.dp
/** Rail de navigation à gauche : colonne réservée de 76 dp, icônes seules ; le libellé de l'entrée au focus s'affiche à côté. */
val RailW = 76.dp
val TopInset = SafeV + 8.dp
/** Retrait à gauche que l'écran doit réserver pour le rail quand il dessine lui-même sous le rail (Accueil : l'image passe dessous). */
val LocalRailInset = androidx.compose.runtime.compositionLocalOf { 0.dp }
/** Écrans à fond plein écran (image) : ils se placent eux-mêmes sous la capsule ([TopInset]). */
private val FULL_BLEED = setOf(0, TAB_LIVE)

/** Ordre du rail (affichage seulement : les numéros d'onglet restent ceux d'avant, ils sont gardés d'une ouverture à l'autre). */
private val RAIL = listOf(0 to EntryIcon.Home, TAB_LIVE to EntryIcon.Live, TAB_VOD to EntryIcon.Film, TAB_SERIES to EntryIcon.Series,
    TAB_SPORT to EntryIcon.Sport, TAB_TWITCH to EntryIcon.Twitch, 6 to EntryIcon.Heart, TAB_SEARCH to EntryIcon.Search, 7 to EntryIcon.Gear)

private val MENUS = mapOf(TAB_LIVE to io.lucarne.tv.data.Menu.DIRECT, 2 to io.lucarne.tv.data.Menu.GUIDE, TAB_VOD to io.lucarne.tv.data.Menu.FILMS, TAB_SERIES to io.lucarne.tv.data.Menu.SERIES, TAB_SPORT to io.lucarne.tv.data.Menu.SPORT,
    TAB_TWITCH to io.lucarne.tv.data.Menu.TWITCH, 6 to io.lucarne.tv.data.Menu.FAVORIS, TAB_SEARCH to io.lucarne.tv.data.Menu.RECHERCHE)

@Composable
fun HomeScreen(
    repo: Repository,
    onOpenVod: (Int) -> Unit,
    onOpenSeries: (Int) -> Unit,
    onPlayLive: (Int, String) -> Unit,
    onPlayVod: (Int) -> Unit,
    onPlayEp: (Int, Int) -> Unit,
    onPlayTimeshift: (Int, Long, Int) -> Unit,
    onAddProfile: () -> Unit,
    onSwitchProfile: () -> Unit,
    onLogout: () -> Unit,
    onOpenPerson: (Int) -> Unit = {},
    onSeeAll: (String) -> Unit = {},
    onOpenPlatform: (String) -> Unit = {},
    onPlayRec: (String) -> Unit = {},
    onPlayTwitch: (String) -> Unit = {},
    onQuiRegarde: () -> Unit = {},
    initialTab: Int = 0,
    previewQuery: String = "",
) {
    val state by repo.state.collectAsState()
    var tab by rememberSaveable { mutableIntStateOf(initialTab) }
    val masques by io.lucarne.tv.data.Menu.caches.collectAsState(); val rail = remember(masques) { RAIL.filter { MENUS[it.first] !in masques } }
    val personne by repo.prefs.personne.collectAsState(io.lucarne.tv.data.Personne.PRINCIPAL)
    // onglet masqué (gardé d'une ouverture à l'autre, ou demandé d'ailleurs) : l'accueil
    LaunchedEffect(tab, masques) { if (MENUS[tab] in masques) tab = 0 }
    // ancien onglet Guide (numéro 2, gardé d'une ouverture à l'autre ou demandé) : le Direct en vue Guide
    LaunchedEffect(tab) { if (tab == 2) { if (io.lucarne.tv.data.Menu.GUIDE !in masques) repo.prefs.setLiveView(2); tab = TAB_LIVE }; if (tab == TAB_DISCOVER) tab = 0 }
    val alive = remember { mutableSetOf<Int>() }
    var hoverTab by remember { mutableIntStateOf(-1) }
    LaunchedEffect(hoverTab) { if (hoverTab >= 0 && hoverTab != tab) { kotlinx.coroutines.delay(if (hoverTab in alive) 60 else if (Gpu.sobre) 380 else 150); tab = hoverTab } }
    var sportFirst by remember { mutableStateOf(false) }   // 1re ouverture du Sport en cours (le squelette tient jusqu'à la fin du fondu)
    val switching = !Gpu.sobre && hoverTab >= 0 && hoverTab != tab
    // l'ancien écran s'estompe aussitôt (à moitié si le suivant est déjà composé, tout à fait sinon) : plus de coupure brute
    val contentAlpha by androidx.compose.animation.core.animateFloatAsState(if (!switching) 1f else if (hoverTab in alive) 0.55f else 0f,
        androidx.compose.animation.core.tween(if (switching) (if (hoverTab in alive) 70 else 110) else 260), label = "onglet")
    // onglet déjà en mémoire : il ne claque plus d'un coup, il apparaît en 200 ms
    val swapAlpha = remember { androidx.compose.animation.core.Animatable(1f) }
    LaunchedEffect(tab) { if (Gpu.sobre) return@LaunchedEffect; swapAlpha.snapTo(0.5f); swapAlpha.animateTo(1f, androidx.compose.animation.core.tween(240, easing = androidx.compose.animation.core.LinearOutSlowInEasing)) }
    val scope = rememberCoroutineScope()
    val tabFocus = remember { List(TABS.size) { FocusRequester() } }
    var searchAutoFocus by remember { mutableStateOf(false) }
    var focusTab by remember { mutableIntStateOf(-1) }
    // Ouverture d'un onglet depuis l'accueil : on pose le focus sur l'onglet (ou directement sur le clavier pour Recherche)
    // pour que la télécommande ne se retrouve jamais « dans le vide ».
    val goTab: (Int) -> Unit = { i ->
        tab = i
        if (i == TAB_SEARCH) searchAutoFocus = true else focusTab = i
    }
    LaunchedEffect(Unit) { DeepLink.homeTab.collect { it?.let { t -> goTab(t); DeepLink.homeTab.value = null } } }
    val reminderRestore by ReminderFocus.restore.collectAsState()
    // seulement quand la valeur change (avant : aussi à chaque retour sur l'écran, si un rappel avait été fermé dans la session)
    val restoreSeen = remember { reminderRestore }
    LaunchedEffect(reminderRestore) { if (reminderRestore > restoreSeen) { runCatching { android.util.Log.i("Lucarne", "focus : capsule (rappel fermé)") }; runCatching { tabFocus[tab].requestFocus() } } }   // bandeau de rappel fermé
    LaunchedEffect(focusTab) { if (focusTab >= 0) { kotlinx.coroutines.delay(60); runCatching { tabFocus[focusTab].requestFocus() }; focusTab = -1 } }
    LaunchedEffect(tab) { if (tab != TAB_SEARCH) searchAutoFocus = false }

    LaunchedEffect(Unit) { repo.load(); if (repo.catalog != null) androidx.compose.runtime.withFrameNanos { Mesures.pret() } }

    // ---------- Retour : contenu → capsule de navigation (page remontée) → Accueil → quitter (deux appuis) ----------
    // un BackNav par onglet : les onglets gardés en mémoire ne se disputent pas la cible de Bas depuis la capsule
    val backNavs = remember { HashMap<Int, BackNav>() }
    // lu seulement par le voile du menu : ouvrir le menu ne recompose pas l'écran
    val railOpen = remember { mutableStateOf(false) }
    fun navOf(t: Int) = backNavs.getOrPut(t) { BackNav().also { it.inRail = railOpen.value } }
    val backNav = navOf(tab)
    var inContent by remember { mutableStateOf(false) }
    var exitArmed by remember { mutableStateOf(false) }
    val activity = androidx.compose.ui.platform.LocalContext.current as? android.app.Activity
    LaunchedEffect(exitArmed) { if (exitArmed) { kotlinx.coroutines.delay(2500); exitArmed = false } }
    val shownAt = remember { android.os.SystemClock.uptimeMillis() }
    androidx.activity.compose.BackHandler(enabled = state is Repository.State.Ready) {
        if (android.os.SystemClock.uptimeMillis() - shownAt < 600) { runCatching { android.util.Log.i("Lucarne", "retour : ignoré (arrivée sur l'écran)") }; return@BackHandler }
        when {
            // : Retour dans un menu remonte à la capsule du haut, et l'écran remonte tout en haut
            inContent -> { backNav.toTop++; runCatching { tabFocus[tab].requestFocus() } }
            tab != 0 -> { tab = 0; focusTab = 0 }
            exitArmed -> activity?.moveTaskToBack(true)
            else -> exitArmed = true
        }
    }
    LaunchedEffect(tab) { backNav.inCategory = false }
    val tabStates = androidx.compose.runtime.saveable.rememberSaveableStateHolder()

    ActionMenuHost {
    val liveViewNow by repo.prefs.liveViewNow.collectAsState()
    val catalogViewNow by repo.prefs.catalogView.collectAsState(initial = 0)
    val loading = state !is Repository.State.Ready
    val failed = state is Repository.State.Error
    LaunchedEffect(loading, failed) {
        if (failed) StartKeys.touched = false
        else if (loading) { kotlinx.coroutines.delay(30); runCatching { tabFocus[tab].requestFocus() } }
    }
    // filet de sécurité : si plus aucun élément n'a le focus alors que
    // la fenêtre l'a (appli remise au premier plan, élément disparu…), il revient dans le rail après un court délai
    var rootFocused by remember { mutableStateOf(true) }
    val windowFocused = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(rootFocused, windowFocused, loading, failed, tab) {
        if (rootFocused || !windowFocused || loading || failed) return@LaunchedEffect
        kotlinx.coroutines.delay(500)
        var n = 0
        while (n++ < 10 && !rootFocused) { runCatching { tabFocus[tab].requestFocus() }; kotlinx.coroutines.delay(150) }
    }
    Box(Modifier.fillMaxSize().background(LucarneColors.Bg).onFocusChanged { rootFocused = it.hasFocus }.onPreviewKeyEvent { ev ->
        if (ev.type == androidx.compose.ui.input.key.KeyEventType.KeyDown) StartKeys.lastKey = android.os.SystemClock.uptimeMillis()
        if (loading && !failed && ev.type == androidx.compose.ui.input.key.KeyEventType.KeyDown) StartKeys.touched = true
        if (ev.nativeKeyEvent.keyCode != android.view.KeyEvent.KEYCODE_MENU || inContent) return@onPreviewKeyEvent false
        if (ev.type != androidx.compose.ui.input.key.KeyEventType.KeyUp) return@onPreviewKeyEvent tab == TAB_LIVE || tab == TAB_VOD || tab == TAB_SERIES
        when (tab) {
            TAB_LIVE -> { scope.launch { repo.prefs.setLiveView((liveViewNow.coerceAtLeast(0) + 1) % if (io.lucarne.tv.data.Menu.GUIDE in masques) 2 else 3) }; true }
            TAB_VOD, TAB_SERIES -> { scope.launch { repo.prefs.setCatalogView(if (catalogViewNow == 0) 1 else 0) }; true }
            else -> false
        }
    }) {
        // lumière d'ambiance teintée par le contenu en focus (les écrans à image plein écran la recouvrent)
        AmbientHalo()
        val unfold = (state as? Repository.State.Ready)?.catalog?.let { c -> remember(c) { UnfoldState(repo, c) } }
        CompositionLocalProvider(LocalUnfold provides unfold) {
        // le contenu occupe tout l'écran ; la capsule est posée par-dessus. Les écrans à fond plein écran (Accueil, Direct)
        // gèrent eux-mêmes la place de la capsule, les autres reçoivent leurs marges ici.
        // Films et Séries en vue « À la une » (style streaming) : image plein écran, comme l'accueil
        val catalogView = repo.prefs.catalogViewNow.collectAsState().value ?: 0
        fun fullBleed(t: Int) = t in FULL_BLEED || (t == TAB_VOD || t == TAB_SERIES) && catalogView == 0
        // Accueil, Films et Séries en « Affiche » : l'image passe sous le rail, l'écran se décale lui-même
        fun bleed(t: Int) = t == 0 || t == 6 || t == TAB_SPORT || t == TAB_LIVE && liveViewNow == 0 ||  (t == TAB_VOD || t == TAB_SERIES) && catalogView == 0
        val pad = PaddingValues(start = RailW + 20.dp, end = SafeH, top = TopInset)
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = contentAlpha * swapAlpha.value; translationX = (1f - swapAlpha.value) * 64f }.onFocusChanged { inContent = it.hasFocus }) {
            when (val s = state) {
                is Repository.State.Loading -> Box(Modifier.padding(pad)) { LoadingView(s) }
                is Repository.State.Error -> Box(Modifier.padding(pad)) { ErrorView(s.message, onRetry = { scope.launch { repo.load(force = true) } }, onAccount = onLogout) }
                // chaque onglet garde son état (catégorie choisie, place dans les listes) quand on passe à un autre ;
                // Accueil, Films et Séries restent composés une fois ouverts, mais non placés (ni dessinés, ni focalisables)
                is Repository.State.Ready -> {
                    if (tab in KEEP_ALIVE) {
                        // du plus ancien au plus récent ; l'accueil ne part jamais, il rouvre à chaque retour
                        alive -= tab; alive += tab
                        while (alive.size > io.lucarne.tv.data.Boitier.profil.onglets) alive -= alive.firstOrNull { it != 0 && it != tab } ?: break
                    }
                    val shown = (alive.filter { it in KEEP_ALIVE } + tab).distinct().sorted()
                    for (t in shown) androidx.compose.runtime.key(t) {
                        val active = t == tab
                        Box(Modifier.fillMaxSize().shownIf(active).padding(if (bleed(t)) PaddingValues(0.dp) else if (fullBleed(t)) PaddingValues(start = RailW) else pad)) {
                        CompositionLocalProvider(LocalBackNav provides navOf(t), LocalTabActive provides active, LocalRailInset provides (if (bleed(t)) RailW else 0.dp)) {
                        tabStates.SaveableStateProvider(t) { when (t) {
                    0 -> io.lucarne.tv.v2.AccueilV2Screen(repo, s.catalog, onPlayLive, onOpenVod, onOpenSeries, onPlayVod, onPlayEp, onSeeAll, onOpenPlatform, onPlayRec, onSport = { tab = TAB_SPORT }, sportVoulu = io.lucarne.tv.data.Menu.SPORT !in masques)
                    1 -> LiveScreen(repo, s.catalog, onPlayLive, onPlayTimeshift)
                    2 -> GuideScreen(repo, s.catalog, onPlayLive, onPlayTimeshift)
                    3 -> VodScreen(repo, s.catalog, onOpenVod, onPlayVod)
                    4 -> SeriesScreen(repo, s.catalog, onOpenSeries)
                    TAB_SEARCH -> SearchScreen(repo, s.catalog, searchAutoFocus, onPlayLive, onOpenVod, onPlayVod, onOpenSeries, previewQuery)
                    6 -> io.lucarne.tv.v2.FavorisAffiche(repo, s.catalog, onPlayLive, onOpenVod, onOpenSeries)
                    TAB_SPORT -> SportScreen(repo, s.catalog, onPlayLive, onPlayTimeshift)
                    TAB_DISCOVER -> {}   // supprimé : redirigé vers l'Accueil ci-dessus
                    TAB_TWITCH -> TwitchScreen(onPlayTwitch)
                    else -> if (personne.enfant) ReglagesEnfant(personne, onQuiRegarde) else SettingsScreen(repo, s.catalog, onAddProfile, onSwitchProfile, onLogout, onQuiRegarde)
                } }
                        }
                        }
                    }
                }
                Repository.State.Idle -> CenterMessage("Initialisation…")
            }
        }
        // booléen dérivé : l'opacité animée n'est plus lue en composition (le contenu ne se recompose pas à chaque image du fondu)
        val faded by remember { derivedStateOf { contentAlpha >= 0.999f } }
        LaunchedEffect(switching, hoverTab, faded) {
            if (switching && hoverTab == TAB_SPORT) sportFirst = true else if (!switching && faded) sportFirst = false
        }
        if ((switching || sportFirst && !faded) && !UiMode.preview && hoverTab == TAB_SPORT)
            Box(Modifier.fillMaxSize().background(LucarneColors.Bg).padding(pad)) { TabSkeleton() }
        }
        Box(Modifier.fillMaxSize().drawBehind { if (railOpen.value) drawRect(LucarneColors.Bg.copy(alpha = 0.5f)) })   // menu ouvert : le contenu s'efface derrière
        LeftRail(rail, tab, tabFocus, onHover = { hoverTab = it }, onPick = { hoverTab = it; tab = it },
            rightTarget = { backNav.downFocus?.orNull() ?: backNav.category }, onNavFocus = { v -> railOpen.value = v; if (!v) hoverTab = tab; backNavs.values.forEach { it.inRail = v } })
        if (exitArmed) Text("Appuie encore sur Retour pour quitter", fontSize = LucarneType.Body, color = Color.White,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = SafeV)
                .background(LucarneColors.Panel.copy(alpha = 0.92f), RoundedCornerShape(22.dp)).border(BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)), RoundedCornerShape(22.dp))
                .padding(horizontal = 20.dp, vertical = 9.dp))
    }
    }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun LeftRail(rail: List<Pair<Int, EntryIcon>>, tab: Int, focus: List<FocusRequester>, onHover: (Int) -> Unit, onPick: (Int) -> Unit, rightTarget: () -> FocusRequester?, onNavFocus: (Boolean) -> Unit) {
    val scrim = remember { BakedGradient.horizontal(0f to LucarneColors.Bg.copy(alpha = 0.92f), 0.6f to LucarneColors.Bg.copy(alpha = 0.7f), 1f to Color.Transparent) }
    val drawer = remember { BakedGradient.horizontal(0f to LucarneColors.Bg, 0.64f to LucarneColors.Bg, 1f to Color.Transparent) }
    // au focus, le menu s'ouvre avec le nom de chaque onglet ; il se referme dès qu'on revient au contenu, qui n'a pas bougé
    var open by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxHeight().width(if (open) RAIL_OPEN + 110.dp else RailW).drawBehind { drawBaked(if (open) drawer else scrim) }
        .onFocusChanged { onNavFocus(it.hasFocus); open = it.hasFocus }
        .exitOnlyRight { rightTarget() }
        // on n'entre dans le rail que par Gauche, Retour ou une demande explicite : Bas/Haut au bord du contenu n'y sautent pas
        .focusProperties { enter = { d -> if (d == androidx.compose.ui.focus.FocusDirection.Left || d == androidx.compose.ui.focus.FocusDirection.Enter) focus[tab] else FocusRequester.Cancel } }
        .focusGroup()) {
        Column(Modifier.fillMaxHeight().padding(start = 12.dp, top = if (rail.size > 8) 64.dp else SafeV, bottom = if (rail.size > 8) 14.dp else SafeV), verticalArrangement = Arrangement.Center) {
            for ((i, ic) in rail) RailItem(i, ic, tab == i, open, focus[i], onHover, onPick)
        }
        Column(Modifier.align(Alignment.TopStart).padding(start = 12.dp, top = 12.dp).width(RailW - 24.dp), horizontalAlignment = Alignment.CenterHorizontally) { LucarneMark(size = 34.dp); Spacer(Modifier.height(4.dp)); Clock() }
    }
}
private val RAIL_OPEN = 196.dp

/** Icône seule au repos ; menu ouvert : icône et nom, l'entrée au focus sur fond clair. */
@Composable
private fun RailItem(i: Int, ic: EntryIcon, selected: Boolean, open: Boolean, req: FocusRequester, onHover: (Int) -> Unit, onPick: (Int) -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(14.dp)
    val fg = if (focused) LucarneColors.Bg else if (selected) LucarneColors.Accent else LucarneColors.Text.copy(alpha = if (open) 0.82f else 0.62f)
    Box(Modifier.height(48.dp).padding(vertical = 2.dp)) {
        Row(Modifier.height(46.dp).width(if (open) RAIL_OPEN - 24.dp else RailW - 24.dp)
            .background(if (focused) LucarneColors.Text else Color.Transparent, shape)
            .focusRequester(req).onFocusChanged { focused = it.isFocused; if (it.isFocused) onHover(i) }
            .clickable { onPick(i) }.padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            LucarneIcon(ic, fg, size = 24.dp)
            if (open) Text(TABS[i], Modifier.padding(start = 16.dp), fontSize = 17.sp, fontWeight = if (selected || focused) FontWeight.SemiBold else FontWeight.Medium, color = fg, maxLines = 1, softWrap = false)
        }
        if (selected) Box(Modifier.align(Alignment.CenterStart).offset(x = (-9).dp).width(4.dp).height(22.dp).background(LucarneColors.Accent, RoundedCornerShape(2.dp)))
    }
}

@Composable
private fun Clock(modifier: Modifier = Modifier) {
    var now by remember { mutableStateOf(System.currentTimeMillis() / 1000) }
    // calée sur le changement de minute (avant : toutes les 15 s, l'heure pouvait retarder d'une minute pendant 15 s)
    LaunchedEffect(Unit) { while (true) { val ms = System.currentTimeMillis(); kotlinx.coroutines.delay(60_000 - ms % 60_000 + 50); now = System.currentTimeMillis() / 1000 } }
    Text(if (androidx.compose.ui.platform.LocalInspectionMode.current) "09:41" else hhmm(now), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color.White.copy(alpha = 0.7f), maxLines = 1, softWrap = false, modifier = modifier)
}

/** Écran de chargement : étape, barre blanche et pourcentage, mégaoctets reçus. */
@Composable
fun LoadingView(s: Repository.State.Loading) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(Modifier.width(480.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            BreathingMark(96.dp)
            Spacer(Modifier.height(18.dp))
            Text(s.step, fontSize = LucarneType.Title, fontWeight = FontWeight.SemiBold, color = Color.White)
            Spacer(Modifier.height(16.dp))
            val p = s.progress
            if (p != null) {
                val anim by androidx.compose.animation.core.animateFloatAsState(p, label = "chargement")
                ProgressBar(anim, Modifier.fillMaxWidth(), Color.White, 5.dp)
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth()) {
                    Text(s.detail, fontSize = LucarneType.Label, color = LucarneColors.Muted, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    Spacer(Modifier.weight(1f))
                    Text("${(anim * 100).toInt()} %", fontSize = LucarneType.Label, fontWeight = FontWeight.SemiBold, color = Color.White)
                }
            }
        }
    }
}

/** Écran d'erreur : message en clair, « Réessayer » (focus d'entrée) et « Changer de compte ». */
@Composable
fun ErrorView(message: String, onRetry: () -> Unit, onAccount: (() -> Unit)? = null) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(80); runCatching { first.requestFocus() } }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 560.dp).background(LucarneColors.Panel.copy(alpha = 0.9f), RoundedCornerShape(20.dp))
            .border(BorderStroke(1.dp, Color.White.copy(alpha = 0.13f)), RoundedCornerShape(20.dp)).padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Oups", fontSize = LucarneType.Caption, fontWeight = FontWeight.Bold, letterSpacing = 2.sp, color = LucarneColors.Muted)
            Spacer(Modifier.height(6.dp))
            Text(message, fontSize = LucarneType.TitleSmall, fontWeight = FontWeight.SemiBold, color = Color.White, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            Spacer(Modifier.height(20.dp))
            ButtonRow {
                LucarneButton("Réessayer", Modifier.focusRequester(first), primary = true, onClick = onRetry)
                if (onAccount != null) LucarneButton("Changer de compte", onClick = onAccount)
            }
        }
    }
}

/** En entrant dans ce groupe (depuis n'importe quelle direction), le focus va sur [target] au lieu de l'élément le plus proche. */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
fun Modifier.enterOn(target: () -> FocusRequester): Modifier = this
    .focusProperties { enter = { target() } }
    .focusGroup()

/** En sortant de ce groupe dans la direction [dir], le focus va sur [target] (s'il existe) au lieu de l'élément le plus proche. */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
fun Modifier.exitTo(dir: androidx.compose.ui.focus.FocusDirection, target: () -> FocusRequester?): Modifier = this
    .focusProperties { exit = { d -> if (d == dir) target() ?: FocusRequester.Default else FocusRequester.Default } }

/** Seule la direction [dir] sort du groupe (vers [target]) ; les autres directions restent dans le groupe. */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
fun Modifier.exitOnly(dir: androidx.compose.ui.focus.FocusDirection, target: () -> FocusRequester?): Modifier = this
    .focusProperties { exit = { d -> if (d == dir) target() ?: FocusRequester.Default else FocusRequester.Cancel } }

/** Rail : seule Droite sort du groupe (vers [target]) ; Haut, Bas et Gauche restent dans le rail. */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
fun Modifier.exitOnlyRight(target: () -> FocusRequester?): Modifier = this
    .focusProperties { exit = { d -> if (d == androidx.compose.ui.focus.FocusDirection.Right) target() ?: FocusRequester.Default else FocusRequester.Cancel } }

/** Une touche a été pressée pendant le chargement du catalogue : le focus de départ ne doit plus être déplacé. */
object StartKeys { @Volatile var touched = false; /** Dernière touche pressée (uptimeMillis) : arrête la prise de focus automatique de l'Accueil. */ @Volatile var lastKey = 0L }

/** Onglets gardés en mémoire une fois ouverts : Accueil, Films, Séries (aucun lecteur ni réseau en continu). */
private val KEEP_ALIVE = setOf(0, 3, 4, TAB_SPORT)

/** L'onglet est-il celui affiché ? (les onglets gardés en mémoire restent composés en coulisse) */
val LocalTabActive = androidx.compose.runtime.compositionLocalOf { true }

private fun Modifier.shownIf(active: Boolean): Modifier = if (active) this else this.layout { m, c ->
    val p = m.measure(c)
    layout(p.width, p.height) {}
}
