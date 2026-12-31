package io.lucarne.tv.v2

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import io.lucarne.tv.ui.drawBaked
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.imageLoader
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import io.lucarne.tv.ui.LucarneColors
import io.lucarne.tv.ui.LocalRailInset
import io.lucarne.tv.ui.Outfit
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.collectLatest

object AF {
    val PosterW = 118.dp; val PosterH = 177.dp
    val WideW = 220.dp; val WideH = 124.dp
    val MatchW = 232.dp; val MatchH = 130.dp
    /** Haut de l'étagère suivante, visible en bas : on voit qu'il y a une suite. */
    val Peek = 44.dp
    fun slot(s: Shape) = when (s) { Shape.POSTER -> Slot; Shape.UNE -> 98.dp; else -> 232.dp }
    val Slot = 274.dp   // hauteur de l'étagère (titre d'étagère + cartes + titre dessous sur 2 lignes + marges de l'agrandissement)
    val Corner = 14.dp
    val TextW = 640.dp
    const val SettleMs = 320L
}

/**
 * Accueil « Affiche ». Une affiche plein écran (le titre au focus), son titre, ses infos, son synopsis, sa progression ; dessous une
 * seule étagère à la fois d'affiches SANS titre ni bouton. OK lit / ouvre, OK maintenu : options (fiche, favori). Bas : étagère suivante,
 * qui vient prendre la même place (l'affiche du haut ne bouge jamais). Gauche au bord : le rail.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AccueilAffiche(
    rails: List<Rail>, actions: AccueilActions, modifier: Modifier = Modifier,
    restoreKeyOf: () -> String? = { null }, restoreTick: Int = 0, userMoved: () -> Boolean = { false },
    /** Haut depuis la 1re étagère (toujours absorbé) : permet à l'appelant d'y réagir (ex. remonter au champ de recherche). */
    onUpFromFirst: (() -> Unit)? = null,
) {
    // retour de fiche : on repart de l'élément restauré (pas du 1er, qui s'afficherait une demi-seconde)
    var hero by remember { mutableStateOf<Item?>(restoreKeyOf()?.split("|")?.let { rk -> rails.firstOrNull { it.id == rk[0] }?.items?.firstOrNull { it.id == rk.getOrNull(1) } }) }
    // vedette retirée des rangées (dernier favori ôté, filtre changé) : on revient au premier élément au lieu de garder un titre disparu
    LaunchedEffect(rails) { val h = hero; if (h == null || rails.none { r -> r.items.any { it.id == h.id } }) hero = rails.firstOrNull()?.items?.firstOrNull() }
    val tabActive = io.lucarne.tv.ui.LocalTabActive.current
    var raw by remember { mutableStateOf<Item?>(null) }
    LaunchedEffect(Unit) { snapshotFlow { raw }.collectLatest { v -> if (v != null) { delay(AF.SettleMs); if (raw == v) hero = v } } }
    val onFocus = remember { { it: Item -> if (!it.id.startsWith("all:")) raw = it } }
    val entry = remember { io.lucarne.tv.ui.SafeFocus() }
    val backNav = io.lucarne.tv.ui.LocalBackNav.current
    DisposableEffect(Unit) {
        backNav.downFocus = entry
        onDispose { if (backNav.downFocus === entry) backNav.downFocus = null }
    }
    val colState = rememberLazyListState()
    val unePos = remember { arrayOfNulls<String>(1) }   // titre de la une où on en était, quand elle sort de l'écran
    io.lucarne.tv.ui.OnBackToTop { colState.scrollToItem(0) }
    var contentFocused by remember { mutableStateOf(false) }
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val rowStates = remember { HashMap<String, LazyListState>() }
    val cardReqs = remember { HashMap<String, FocusRequester>() }

    LaunchedEffect(rails.isNotEmpty(), restoreTick, tabActive) {
        if (rails.isEmpty() || !tabActive) return@LaunchedEffect
        val t0 = android.os.SystemClock.uptimeMillis()
        snapshotFlow { hero != null }.first { it }; delay(120)
        val restoreKey = restoreKeyOf()
        if (restoreKey == null && (userMoved() || backNav.inRail && io.lucarne.tv.ui.StartKeys.lastKey > 0L)) return@LaunchedEffect
        val rk = restoreKey?.split("|")
        val ri = rk?.let { k -> rails.indexOfFirst { it.id == k[0] } } ?: -1
        val ii = if (ri >= 0) rails[ri].items.distinctBy { it.id }.indexOfFirst { it.id == rk!![1] } else -1   // la rangée affiche la liste dédoublonnée
        if (ri >= 0 && ii >= 0) {
            colState.scrollToItem(ri)
            if (rails[ri].shape != Shape.UNE) rowStates.getOrPut(rails[ri].id) { LazyListState() }.scrollToItem(ii)
            delay(60)
            val ok = cardReqs[restoreKey]?.let { runCatching { it.requestFocus() }.isSuccess } == true
            if (!ok) { colState.scrollToItem(0); runCatching { entry.req.requestFocus() } }
        } else {
            if (!contentFocused) colState.scrollToItem(0)   // un retour au premier plan ne ramène pas à la 1re étagère si le focus est déjà dans le contenu
            var tries = 0
            while (!contentFocused && tries < 40 && !(restoreKey == null && (userMoved() || backNav.inRail && io.lucarne.tv.ui.StartKeys.lastKey > 0L)) && io.lucarne.tv.ui.StartKeys.lastKey < t0) {
                delay(150)
                if (!contentFocused) runCatching { focusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Right) }; delay(100); tries++
            }
        }
        actions.leave(null)
    }

    val railInset = LocalRailInset.current
    BoxWithConstraints(modifier.fillMaxSize().background(LucarneColors.Bg).onFocusChanged { contentFocused = it.hasFocus }) {
        val slotTop = maxHeight - AF.Slot - AF.Peek            // haut de l'étagère (titre d'étagère compris) : toujours au même endroit
        val density = androidx.compose.ui.platform.LocalDensity.current
        val tvSpec = LocalBringIntoViewSpec.current
        // l'étagère qui prend le focus vient se poser à la place de la précédente : l'affiche du haut ne bouge jamais
        val cardTopPx = with(density) { 40.dp.toPx() }   // haut de la carte dans son étagère (titre + marges)
        val colSpec = remember(cardTopPx) { object : BringIntoViewSpec { override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) = offset - cardTopPx } }
        // le haut suit les rangées à jour (score et minute d'un match en direct), pas la copie prise au moment du focus
        Billboard({ hero ?: rails.firstOrNull()?.items?.firstOrNull() }, rails, actions, railInset, slotTop)
        CompositionLocalProvider(LocalBringIntoViewSpec provides colSpec) {
            LazyColumn(Modifier.fillMaxSize().padding(start = railInset, top = slotTop).clipToBounds(), state = colState, contentPadding = PaddingValues(bottom = AF.Peek + 60.dp)) {
                items(rails, key = { it.id }, contentType = { it.shape }) { rail ->
                    if (rail.shape == Shape.UNE) {
                        DisposableEffect(rail.items) { for (x in rail.items) cardReqs[rail.id + "|" + x.id] = entry.req; entry.attached++; onDispose { entry.attached--; for (x in rail.items) cardReqs.remove(rail.id + "|" + x.id) } }
                        Box(Modifier.height(AF.slot(Shape.UNE))) {
                            UneShelf(rail.items, restoreKeyOf()?.takeIf { it.startsWith("une|") }?.substringAfter('|') ?: unePos[0] ?: hero?.id, entry.req, actions, contentFocused, onUpFromFirst) { x -> unePos[0] = x.id; raw = x; hero = x }
                        }
                        return@items
                    }
                    val uniq = remember(rail) { rail.items.distinctBy { it.id } }   // liste stable : la rangée n'est pas recomposée sans raison
                    Column(Modifier.height(AF.slot(rail.shape))) {
                        Row(Modifier.height(30.dp).padding(start = 28.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (rail.id == "channels") Box(Modifier.padding(end = 9.dp).size(9.dp).background(LucarneColors.Live, androidx.compose.foundation.shape.CircleShape))
                            BasicText(rail.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                style = TextStyle(color = LucarneColors.Text, fontSize = 21.sp, fontFamily = io.lucarne.tv.ui.TitleFont, fontWeight = FontWeight.Normal))
                        }
                        CompositionLocalProvider(LocalBringIntoViewSpec provides tvSpec) {
                            LazyRow(state = rowStates.getOrPut(rail.id) { LazyListState() },
                                contentPadding = PaddingValues(start = 28.dp, end = 48.dp, top = 10.dp, bottom = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                                items(uniq, key = { rail.id + ":" + it.id }) { item ->
                                    val k = rail.id + "|" + item.id
                                    val first = rail === rails.first() && item === rail.items.first()
                                    val req = remember(k, first) { if (first) entry.req else FocusRequester() }
                                    DisposableEffect(k, first) { cardReqs[k] = req; if (first) entry.attached++; onDispose { cardReqs.remove(k); if (first) entry.attached-- } }
                                    AfficheCard(item, rail.shape, requester = req,
                                        // Haut depuis la 1re étagère : rien au-dessus (pas de saut vers le rail)
                                        modifier = if (rail === rails.first()) Modifier.onPreviewKeyEvent { e -> if (e.key == Key.DirectionUp) { if (e.type == KeyEventType.KeyDown) onUpFromFirst?.invoke(); true } else false } else Modifier,
                                        onFocus = onFocus,
                                        onLongClick = { actions.leave(k); actions.menu(item, rail.id, req) },
                                        onClick = { actions.leave(k); actions.withBack?.invoke(item, req) ?: if (rail.play) actions.play(item) else actions.open(item) })
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Règles de bascule du titre du grand fond : un seul changement visible par élément, jamais « texte puis logo ».
 * Le logo n'est gardé que s'il est déjà chargé (cache Coil) au moment de la bascule ; sinon l'élément s'affiche en texte et le reste (synopsis,
 * fond) se complète ensuite sans jamais remplacer le texte par le logo.
 */
internal object TitleCommit {
    const val ENRICH_CAP_MS = 450L; const val FIRST_CAP_MS = 150L   // attente de l'enrichissement (fournisseur + TMDB) avant de montrer le titre seul
    const val LOGO_CAP_MS = 250L     // attente supplémentaire du logo (préchargé)
    fun commit(base: Item, enriched: Item?, logoReady: Boolean): Item = when {
        enriched == null -> base.copy(logo = null)
        logoReady -> enriched
        else -> enriched.copy(logo = null)
    }
    /** Résultat arrivé après la bascule en texte : on complète sans jamais passer au logo. */
    fun late(enriched: Item): Item = enriched.copy(logo = null)
}

private fun logoRequest(ctx: android.content.Context, url: String, w: Int, h: Int) =
    coil.request.ImageRequest.Builder(ctx).data(url).size(w, h).crossfade(false).build()

/**
 * L'affiche du haut : image plein cadre (sous le rail), titre, infos, synopsis, progression. Seule à lire `hero`.
 * Elle montre toujours un élément COMPLET et validé : le précédent reste à l'écran jusqu'à ce que le suivant soit prêt (enrichi, logo en cache),
 * puis une seule bascule avec fondu court. Texte, fond et emplacements (titre, infos, progression, synopsis) viennent du même élément et ont des hauteurs fixes.
 */
@Composable
private fun Billboard(hero: () -> Item?, rails: List<Rail>, actions: AccueilActions, railInset: androidx.compose.ui.unit.Dp, slotTop: androidx.compose.ui.unit.Dp) {
    val picked = hero()
    // un match : la valeur du jour (score, minute) prise dans les rangées à jour ; les autres titres gardent la copie du focus (même id dans plusieurs rangées)
    val base = if (picked?.tint != null) remember(rails, picked) { rails.firstNotNullOfOrNull { r -> r.items.firstOrNull { it.id == picked.id } } ?: picked } else picked
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch { io.lucarne.tv.ui.HeroCache.save() } } }   // la vedette se garde sur le disque : le prochain lancement n'est pas à froid
    val dens = androidx.compose.ui.platform.LocalDensity.current
    val lw = with(dens) { 460.dp.roundToPx() }; val lh = with(dens) { 64.dp.roundToPx() }
    // enrichissements lancés dans la portée de l'écran : déplacer le focus n'en annule aucun (le cache se remplit même en parcourant vite)
    val jobs = remember { HashMap<String, kotlinx.coroutines.Deferred<Item?>>() }
    var shown by remember { mutableStateOf<Item?>(null) }   // l'élément validé : texte ET fond
    LaunchedEffect(base?.id) {
        val b = base ?: run { shown = null; return@LaunchedEffect }   // rangées vides : on ne garde pas le titre d'avant
        if (b.tint != null || b.id.startsWith("plat:") || b.id.startsWith("all:")) { shown = b; return@LaunchedEffect }
        val job = jobs.getOrPut(b.id) {
            scope.async { try { actions.enrich(b) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null } }
                .also { j -> j.invokeOnCompletion { jobs.remove(b.id) } }
        }
        val first = kotlinx.coroutines.withTimeoutOrNull(if (shown == null) TitleCommit.FIRST_CAP_MS else TitleCommit.ENRICH_CAP_MS) { job.await() }   // 1er affichage : pas d'écran vide
        if (first != null) {
            // le préchargement tourne dans l'écran : la limite n'annule pas le téléchargement, le cache se remplit pour la prochaine fois
            val pre = first.logo?.let { u -> scope.async { ctx.imageLoader.execute(logoRequest(ctx, u, lw, lh)) is coil.request.SuccessResult } }
            val ready = pre == null || kotlinx.coroutines.withTimeoutOrNull(TitleCommit.LOGO_CAP_MS) { pre.await() } == true
            shown = TitleCommit.commit(b, first, ready)
        } else {
            shown = TitleCommit.commit(b, null, false)
            job.await()?.let { late ->
                late.logo?.let { u -> scope.launch { ctx.imageLoader.execute(logoRequest(ctx, u, lw, lh)) } }   // cache rempli pour la prochaine visite
                if (shown?.id == b.id) shown = TitleCommit.late(late) }   // annulé si le focus repart
        }
    }
    val h = if (base?.tint != null) base else shown
    // fond : celui de l'élément validé (même instantané que le titre) ; une chaîne en direct ou une tuile plateforme n'a pas de fond (le précédent reste)
    val want = h?.backdrop ?: if (h != null && !h.id.startsWith("live:") && !h.id.startsWith("rec:") && !h.id.startsWith("plat:")) h.image else null
    var lastBg by remember { mutableStateOf<String?>(null) }
    // plateforme ou chaîne : fond neutre, pas l'image du film d'avant
    val bgUrl = if (h != null && (h.id.startsWith("plat:") || h.id.startsWith("live:") || h.id.startsWith("rec:"))) null else want ?: lastBg
    SideEffect { if (want != null) lastBg = want }   // match : pas d'enrichissement, la valeur du jour (score) prime
    val fade = remember(h?.id) { androidx.compose.animation.core.Animatable(if (io.lucarne.tv.ui.Gpu.sobre) 1f else 0.4f) }   // part bas dès la 1re image du nouvel élément
    LaunchedEffect(fade) { if (io.lucarne.tv.ui.Gpu.sobre) fade.snapTo(1f) else fade.animateTo(1f, tween(160)) }   // une seule bascule par élément ; relancé à zéro s'il est interrompu
    Box(Modifier.fillMaxSize()) {
        if (io.lucarne.tv.ui.LocalTabActive.current) androidx.compose.runtime.DisposableEffect(Unit) { io.lucarne.tv.ui.Ambient.covered++; onDispose { io.lucarne.tv.ui.Ambient.covered-- } }
        if (io.lucarne.tv.ui.LocalTabActive.current && h?.tint == null) Box(Modifier.fillMaxSize()) { io.lucarne.tv.ui.PageBackdrop(bgUrl, LucarneColors.Bg, bottomFrom = 0.50f, left = 0.9f) }
        if (h?.tint != null) { MatchHero(h, railInset, slotTop); return@Box }
        var logoOk by remember(h?.logo) { mutableStateOf(h?.logo != null) }
        Column(Modifier.align(Alignment.BottomStart).padding(start = railInset + 28.dp, bottom = AF.Slot + AF.Peek + 6.dp).widthIn(max = AF.TextW).graphicsLayer { alpha = fade.value; compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha }) {
            // titre : logo (déjà chargé) OU texte, dans un emplacement de hauteur fixe (2 lignes de texte) : rien ne bouge d'un titre à l'autre
            Box(Modifier.height(88.dp), contentAlignment = Alignment.BottomStart) {
                if (h?.logo != null && logoOk) {
                    val model = remember(h.logo, lw, lh) { logoRequest(ctx, h.logo, lw, lh) }
                    AsyncImage(model, h.title,
                        Modifier.layout { m, _ -> val p = m.measure(androidx.compose.ui.unit.Constraints(maxWidth = lw, maxHeight = lh)); layout(p.width, lh) { p.place(0, 0) } },
                        contentScale = ContentScale.Fit, alignment = Alignment.CenterStart, onError = { logoOk = false })
                } else BasicText(h?.title.orEmpty(), maxLines = 2, overflow = TextOverflow.Ellipsis,
                    style = TextStyle(color = Color.White, fontSize = 38.sp, lineHeight = 44.sp, fontFamily = io.lucarne.tv.ui.TitleFont, fontWeight = FontWeight.Normal))
            }
            // infos : emplacement toujours réservé (une ligne)
            Spacer(Modifier.height(10.dp))
            Box(Modifier.height(20.dp)) {
                listOfNotNull(h?.badge?.uppercase()?.takeIf { h.sub?.contains(h.badge, ignoreCase = true) != true }, h?.sub).takeIf { it.isNotEmpty() }?.joinToString("  ·  ")?.let {
                    BasicText(it, maxLines = 1, overflow = TextOverflow.Ellipsis, style = TextStyle(color = Color.White.copy(alpha = 0.85f), fontSize = 15.sp, fontFamily = Outfit, fontWeight = FontWeight.Medium, shadow = androidx.compose.ui.graphics.Shadow(Color.Black.copy(alpha = 0.75f), Offset(0f, 2f), 8f))) }
            }
            // progression : emplacement toujours réservé
            Spacer(Modifier.height(8.dp))
            Box(Modifier.width(260.dp).height(4.dp)) {
                h?.progress?.let { p ->
                    Box(Modifier.fillMaxSize().background(Color.White.copy(alpha = 0.25f), RoundedCornerShape(2.dp))) {
                        Box(Modifier.fillMaxWidth(p.coerceIn(0f, 1f)).fillMaxHeight().background(LucarneColors.Accent, RoundedCornerShape(2.dp))) }
                }
            }
            // synopsis : deux lignes réservées
            Spacer(Modifier.height(12.dp))
            Box(Modifier.height(46.dp)) {
                h?.overview?.let { BasicText(synopsisCut(it), maxLines = 2, overflow = TextOverflow.Ellipsis,
                    // ombre portée : lisible sur les visages clairs sans voile de plus (un dégradé de plus coûte du GPU)
                    style = TextStyle(color = Color.White.copy(alpha = 0.9f), fontSize = 16.sp, lineHeight = 22.sp, fontFamily = Outfit, shadow = androidx.compose.ui.graphics.Shadow(Color.Black.copy(alpha = 0.75f), Offset(0f, 2f), 8f))) }
            }
        }
    }
}

/** Synopsis coupé à une fin de phrase (≈ 2 lignes) plutôt qu'en plein mot ; sinon laissé tel quel. */
private fun synopsisCut(s: String, max: Int = 150): String {
    if (s.length <= max) return s
    val cut = s.lastIndexOfAny(charArrayOf('.', '!', '?'), max - 1)
    return if (cut >= 70 && !(s[cut] == '.' && cut > 0 && (s[cut - 1].isDigit() || cut + 1 < s.length && s[cut + 1].isLetterOrDigit() || cut >= 1 && s.getOrNull(cut - 2)?.let { c -> c == ' ' } == true))) s.substring(0, cut + 1) else s
}

private val rr = RoundedCornerShape(AF.Corner)

/** Affiche avec son titre dessous : agrandie et cerclée de blanc au focus (lus en phase dessin, aucune recomposition des voisines). */
@Composable
private fun AfficheCard(item: Item, shape: Shape, requester: FocusRequester, modifier: Modifier, onFocus: (Item) -> Unit, onLongClick: () -> Unit, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    var longFired by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.08f else 1f, tween(if (io.lucarne.tv.ui.Gpu.sobre) 90 else 150), label = "scale")
    val w = when (shape) { Shape.WIDE -> AF.WideW; Shape.MATCH -> AF.MatchW; else -> AF.PosterW }
    val h = when (shape) { Shape.WIDE -> AF.WideH; Shape.MATCH -> AF.MatchH; else -> AF.PosterH }
    Column(Modifier.width(w)) {
    Box(modifier.size(w, h).graphicsLayer { scaleX = scale; scaleY = scale; this.shape = rr; clip = true }.background(LucarneColors.Card)
        .drawWithContent { drawContent(); if (focused) drawRoundRect(LucarneColors.GlassBorder, cornerRadius = CornerRadius(AF.Corner.toPx()), style = Stroke(3.dp.toPx())) }
        .focusRequester(requester)
        .onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocus(item) }
        .focusable()
        .onKeyEvent { ev ->
            val k = ev.nativeKeyEvent
            if (k.keyCode != android.view.KeyEvent.KEYCODE_DPAD_CENTER && k.keyCode != android.view.KeyEvent.KEYCODE_ENTER && k.keyCode != android.view.KeyEvent.KEYCODE_NUMPAD_ENTER) false
            else when (ev.type) {
                KeyEventType.KeyDown -> { if (k.repeatCount == 0 && !k.isLongPress) longFired = false else if (!longFired) { longFired = true; onLongClick() }; true }
                KeyEventType.KeyUp -> { if (!longFired) onClick(); longFired = false; true }
                else -> false
            }
        }) {
        var missing by remember(item.image) { mutableStateOf(false) }
        if (item.tint != null) MatchArt(item)
        else if (item.image != null) {
            // image introuvable : une affiche à son nom ; en attendant l'image, sa couleur seule (le nom est déjà dessous)
            if (missing) NameCard(item.title, shape)
            io.lucarne.tv.ui.Img(item.image, null, if (item.id.startsWith("plat:")) Modifier.fillMaxSize().padding(8.dp).clip(RoundedCornerShape(14.dp)) else Modifier.fillMaxSize(), contentScale = if (item.id.startsWith("live:") || item.id.startsWith("rec:") || item.id.startsWith("plat:")) ContentScale.Fit else ContentScale.Crop, onFailed = { missing = true })
        }
        else if (item.sub != null && !item.id.startsWith("live:")) BasicText(item.sub, Modifier.align(Alignment.Center).padding(12.dp), maxLines = 3, overflow = TextOverflow.Ellipsis,
            style = TextStyle(color = Color.White.copy(alpha = 0.8f), fontSize = 16.sp, fontFamily = Outfit, fontWeight = FontWeight.Medium))
        else NameCard(item.title, shape)
        item.rank?.let { BasicText("$it", Modifier.align(Alignment.BottomStart).padding(start = 8.dp, bottom = 0.dp),
            style = TextStyle(color = Color.White, fontSize = 54.sp, lineHeight = 54.sp, fontFamily = Outfit, fontWeight = FontWeight.Bold, letterSpacing = (-2).sp,
                shadow = androidx.compose.ui.graphics.Shadow(Color.Black.copy(alpha = 0.85f), Offset(0f, 3f), 12f))) }
        if (shape == Shape.WIDE && item.progress != null && (item.id.startsWith("vod:") || item.id.startsWith("ep:")))
            Box(Modifier.align(Alignment.Center).size(42.dp).background(Color.Black.copy(alpha = 0.5f), androidx.compose.foundation.shape.CircleShape).border(1.5.dp, LucarneColors.Text.copy(alpha = 0.85f), androidx.compose.foundation.shape.CircleShape),
                contentAlignment = Alignment.Center) { Box(Modifier.padding(start = 2.dp)) { GlyphIcon(Glyph.PLAY, LucarneColors.Text, 15.dp) } }
        item.progress?.let { p ->
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = 9.dp, vertical = 9.dp).height(5.dp).background(Color.White.copy(alpha = 0.32f), RoundedCornerShape(3.dp))) {
                Box(Modifier.fillMaxWidth(p.coerceIn(0f, 1f)).fillMaxHeight().background(LucarneColors.Accent, RoundedCornerShape(3.dp))) }
        }
    }
    // le titre sous l'affiche ; blanc franc au focus
    BasicText(item.title, Modifier.padding(top = 10.dp, start = 2.dp, end = 2.dp), maxLines = if (item.caption != null || shape != Shape.POSTER) 1 else 2, overflow = TextOverflow.Ellipsis,
        style = TextStyle(color = Color.White.copy(alpha = if (focused) 1f else 0.72f), fontSize = 13.sp, lineHeight = 16.sp, fontFamily = Outfit, fontWeight = FontWeight.Medium))
    item.caption?.let { BasicText(it, Modifier.padding(top = 2.dp, start = 2.dp, end = 2.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
        style = TextStyle(color = Color.White.copy(alpha = if (focused) 0.85f else 0.5f), fontSize = 12.sp, lineHeight = 15.sp, fontFamily = Outfit)) }
    }
}


/** Affiche dessinée avec le nom du titre ou de la chaîne. */
@Composable
private fun BoxScope.NameCard(title: String, shape: Shape) {
    Box(Modifier.fillMaxSize().background(io.lucarne.tv.ui.posterBrush(title)))
    BasicText(title, Modifier.align(Alignment.Center).padding(12.dp), maxLines = if (shape == Shape.POSTER) 4 else 2, overflow = TextOverflow.Ellipsis,
        style = TextStyle(color = LucarneColors.Text, fontSize = if (shape == Shape.POSTER) 17.sp else 19.sp, lineHeight = 22.sp, fontFamily = io.lucarne.tv.ui.TitleFont, textAlign = androidx.compose.ui.text.style.TextAlign.Center))
}

/** Carte de match : teinte de la compétition, nom de la compétition, les deux écussons, le score ou l'heure, pastille de direct. */
@Composable
private fun MatchArt(item: Item) {
    val tint = Color(item.tint ?: 0)
    Box(Modifier.fillMaxSize().background(tint.copy(alpha = 0.26f))) {
        Box(Modifier.fillMaxHeight().width(4.dp).background(tint))
        item.comp?.let { BasicText(it.uppercase(), Modifier.align(Alignment.TopStart).padding(start = 14.dp, top = 9.dp, end = 70.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = TextStyle(color = Color.White.copy(alpha = 0.85f), fontSize = 11.sp, fontFamily = Outfit, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp)) }
        if (item.live) BasicText(item.badge?.substringAfter("· ", "")?.takeIf { it.endsWith("'") } ?: if (item.badge?.contains("MI-TEMPS") == true) "MI-TEMPS" else "DIRECT", Modifier.align(Alignment.TopEnd).padding(9.dp).background(LucarneColors.Live, RoundedCornerShape(5.dp)).padding(horizontal = 7.dp, vertical = 2.dp),
            maxLines = 1, style = TextStyle(color = Color.White, fontSize = 11.sp, fontFamily = Outfit, fontWeight = FontWeight.Bold))
        Row(Modifier.align(Alignment.Center).padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Crest(item.crestA, item.nameA, 44.dp)
            BasicText(item.score ?: "–", Modifier.widthIn(min = 76.dp).padding(horizontal = 4.dp), maxLines = 1, softWrap = false,
                style = TextStyle(color = Color.White, fontSize = if (item.live) 26.sp else 22.sp, fontFamily = Outfit, fontWeight = FontWeight.Bold, textAlign = androidx.compose.ui.text.style.TextAlign.Center))
            Crest(item.crestB, item.nameB, 44.dp)
        }
    }
}

/** « 67' » → 67 ; null si l'état n'est pas une minute (mi-temps, quart-temps…). */
private fun minuteOf(label: String?): Int? = label?.let { Regex("(\\d{1,3})'").find(it)?.groupValues?.get(1)?.toIntOrNull() }

/**
 * Tableau du haut pour un match, vivant : fond aux couleurs des deux clubs (teinte de leur écusson) avec leurs écussons en filigrane,
 * score qui « pulse » quand il change, point rouge qui bat, barre de la minute de jeu, compte à rebours avant le coup d'envoi, entrée en
 * fondu à chaque changement de match ; la chaîne pour lancer d'un OK. Les animations ne lisent leur valeur qu'en phase dessin.
 */
@Composable
private fun MatchHero(h: Item, railInset: androidx.compose.ui.unit.Dp, slotTop: androidx.compose.ui.unit.Dp) {
    val tint = Color(h.tint ?: 0)
    fun st(sz: Int, w: FontWeight, a: Float = 1f, ls: Float = 0f) = TextStyle(color = Color.White.copy(alpha = a), fontSize = sz.sp, fontFamily = Outfit, fontWeight = w, letterSpacing = ls.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    fun club(c: Color?, n: String?) = c ?: Color.hsv(((n ?: "?").hashCode() and 0x7fffffff) % 360f, 0.55f, 0.6f)
    val ca = club(io.lucarne.tv.ui.rememberImageHue(h.crestA?.let { crestUrl(it, 192) }), h.nameA)
    val cb = club(io.lucarne.tv.ui.rememberImageHue(h.crestB?.let { crestUrl(it, 192) }), h.nameB)
    // entrée : le tableau apparaît en fondu et glisse un peu quand on change de match (lu en phase dessin)
    val still = io.lucarne.tv.ui.UiMode.preview   // aperçu / capture : image finale
    val enter = remember(h.id) { androidx.compose.animation.core.Animatable(if (still) 1f else 0f) }
    LaunchedEffect(h.id) { enter.animateTo(1f, tween(320)) }
    // but / point : le score grossit puis revient, et une lueur de la couleur de la compétition passe
    val pop = remember(h.id) { androidx.compose.animation.core.Animatable(0f) }
    var lastScore by remember(h.id) { mutableStateOf(h.score) }
    LaunchedEffect(h.score) { if (h.live && lastScore != h.score) { lastScore = h.score; pop.snapTo(1f); pop.animateTo(0f, tween(1400)) } }
    val tabOn = io.lucarne.tv.ui.LocalTabActive.current
    // horloge du compte à rebours : relue toutes les 30 s, seulement tant que l'onglet est affiché
    val clock by produceState(System.currentTimeMillis() / 1000, tabOn) { while (tabOn) { value = System.currentTimeMillis() / 1000; delay(30_000L) } }
    val pulse = if (h.live && tabOn) androidx.compose.animation.core.rememberInfiniteTransition(label = "live").animateFloat(0.35f, 1f,
        androidx.compose.animation.core.infiniteRepeatable(tween(900), androidx.compose.animation.core.RepeatMode.Reverse), label = "dot") else null
    Box(Modifier.fillMaxSize().padding(start = railInset, bottom = AF.Slot + AF.Peek + 14.dp).drawBehind {
        drawBaked(io.lucarne.tv.ui.BakedGradient.horizontal(0f to ca.copy(alpha = 0.50f), 0.5f to Color.Transparent, 1f to cb.copy(alpha = 0.50f)))
        if (pop.value > 0f) drawRect(tint.copy(alpha = 0.30f * pop.value))
        drawBaked(io.lucarne.tv.ui.BakedGradient.vertical(0f to Color.Transparent, 1f to LucarneColors.Bg),
            topLeft = Offset(0f, size.height * 0.45f), size = Size(size.width, size.height * 0.55f))
    }) {
        // écussons géants en filigrane, rognés sur les bords
        if (h.nameA != null && h.nameB != null) {
            Box(Modifier.align(Alignment.CenterStart).offset(x = (-90).dp).graphicsLayer { alpha = 0.10f * enter.value; compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha }) { Crest(h.crestA, h.nameA, 340.dp, disc = false) }
            Box(Modifier.align(Alignment.CenterEnd).offset(x = 90.dp).graphicsLayer { alpha = 0.10f * enter.value; compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha }) { Crest(h.crestB, h.nameB, 340.dp, disc = false) }
        }
        Row(Modifier.align(Alignment.TopStart).padding(start = 28.dp, top = 34.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(width = 4.dp, height = 18.dp).background(tint)); Spacer(Modifier.width(10.dp))
            BasicText((h.comp ?: "").uppercase(), maxLines = 1, style = st(15, FontWeight.SemiBold, 0.9f, 1.6f))
            if (h.live) {
                Spacer(Modifier.width(14.dp))
                Row(Modifier.background(LucarneColors.Live, RoundedCornerShape(6.dp)).padding(horizontal = 10.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).graphicsLayer { alpha = pulse?.value ?: 1f }.background(Color.White, androidx.compose.foundation.shape.CircleShape)); Spacer(Modifier.width(7.dp))
                    BasicText((h.badge ?: "En direct").uppercase(), maxLines = 1, style = st(14, FontWeight.Bold)) }
            } else if (h.badge == "Terminé") BasicText("TERMINÉ", maxLines = 1, style = st(14, FontWeight.SemiBold, 0.7f, 1.4f))
        }
        if (h.nameA == null || h.nameB == null) {
            // épreuve sans deux équipes (F1, tennis) : le titre en grand, à la place des écussons
            BasicText(h.title, Modifier.align(Alignment.Center).padding(horizontal = 60.dp).graphicsLayer { alpha = 0.3f + 0.7f * enter.value }, maxLines = 2, overflow = TextOverflow.Ellipsis, style = st(44, FontWeight.Bold))
        } else
        Row(Modifier.align(Alignment.Center).padding(top = 18.dp).graphicsLayer { alpha = 0.3f + 0.7f * enter.value; translationY = (1f - enter.value) * 14f }, verticalAlignment = Alignment.Top) {
            Column(Modifier.width(210.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Crest(h.crestA, h.nameA, 92.dp); Spacer(Modifier.height(8.dp)); BasicText(h.nameA ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis, style = st(24, FontWeight.Bold)) }
            Column(Modifier.width(280.dp).padding(top = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                BasicText(h.score ?: "–", Modifier.graphicsLayer { val k = 1f + 0.22f * pop.value; scaleX = k; scaleY = k }, maxLines = 1, softWrap = false, style = st(if ((h.score?.length ?: 0) > 8) 46 else 60, FontWeight.Bold))
                val min = minuteOf(h.badge); val span = h.span
                if (h.live && min != null && span != null) {
                    Spacer(Modifier.height(6.dp))
                    Box(Modifier.width(150.dp).height(4.dp).background(Color.White.copy(alpha = 0.22f), RoundedCornerShape(2.dp))) {
                        Box(Modifier.fillMaxWidth((min / span.toFloat()).coerceIn(0.02f, 1f)).fillMaxHeight().background(LucarneColors.Live, RoundedCornerShape(2.dp))) }
                } else if (!h.live && h.badge != "Terminé") {
                    val mins = h.at?.let { (it - clock) / 60 }
                    if (mins == null || mins > 0) BasicText(when { mins == null -> "Coup d'envoi"; mins < 60 -> "Coup d'envoi dans $mins min"
                        mins < 24 * 60 -> "Coup d'envoi dans ${mins / 60} h ${"%02d".format(mins % 60)}"; else -> "Coup d'envoi" }, style = st(14, FontWeight.Normal, 0.75f))
                }
            }
            Column(Modifier.width(210.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Crest(h.crestB, h.nameB, 92.dp); Spacer(Modifier.height(8.dp)); BasicText(h.nameB ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis, style = st(24, FontWeight.Bold)) }
        }
        h.chan?.let { ch ->
            Row(Modifier.align(Alignment.BottomStart).padding(start = 28.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.padding(vertical = 6.dp)) {   // texte simple : ce n'est pas un bouton (il ne prend pas le focus)
                    BasicText("▶  $ch", maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 420.dp), style = st(16, FontWeight.SemiBold).copy(textAlign = androidx.compose.ui.text.style.TextAlign.Start)) }
                Spacer(Modifier.width(12.dp)); BasicText("OK pour regarder  ·  OK maintenu : options", maxLines = 1, style = st(14, FontWeight.Normal, 0.6f))
            }
        }
    }
}

private fun crestUrl(it: String, px: Int) = if (it.startsWith("https://a.espncdn.com/i/")) "https://a.espncdn.com/combiner/i?img=" + it.removePrefix("https://a.espncdn.com") + "&w=$px&h=$px" else it

@Composable
private fun Crest(url: String?, name: String?, size: androidx.compose.ui.unit.Dp, disc: Boolean = true) {
    val initials = name.orEmpty().split(' ', '-').filter { it.isNotBlank() && it[0].isLetter() }.take(3).joinToString("") { it.take(1).uppercase() }.ifBlank { "?" }
    // disc = false (filigrane) : le logo seul, sans disque blanc à bord net
    val shell = if (disc) Modifier.size(size).clip(androidx.compose.foundation.shape.CircleShape).background(if (url != null) Color.White.copy(alpha = 0.94f) else Color(0xFF2C5A4A)) else Modifier.size(size)
    Box(shell, contentAlignment = Alignment.Center) {
        if (url != null) AsyncImage(url.let { val px = 192;
             if (it.startsWith("https://a.espncdn.com/i/")) "https://a.espncdn.com/combiner/i?img=" + it.removePrefix("https://a.espncdn.com") + "&w=$px&h=$px" else it }, name,
            Modifier.fillMaxSize().padding(if (disc) size / 8 else 0.dp), contentScale = ContentScale.Fit)
        else BasicText(initials, maxLines = 1, style = TextStyle(color = Color.White, fontSize = (size.value * 0.34f).sp, fontFamily = Outfit, fontWeight = FontWeight.Bold))
    }
}
