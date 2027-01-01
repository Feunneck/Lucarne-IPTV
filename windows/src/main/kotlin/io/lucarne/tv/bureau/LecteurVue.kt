package io.lucarne.tv.bureau

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.lucarne.tv.LucarneApp
import io.lucarne.tv.data.*
import io.lucarne.tv.lecture.Joueur
import io.lucarne.tv.ui.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Ce que le clavier demande au lecteur, que le curseur soit sur la vidéo ou dans la fenêtre. */
class EtatLecteur { /** Retours déjà empilés par les écrans du dessous. */ var fond = 0; var tick by mutableIntStateOf(0); var liste by mutableStateOf(false); var menu by mutableIntStateOf(0); var dit by mutableStateOf<String?>(null); var enregistrer by mutableStateOf(false); /** La vidéo seule, toujours devant les autres fenêtres. */ var flotte by mutableStateOf(false); var basculerFlottante: () -> Unit = {}; fun montrer() { tick++ } }

private val VERRE = Color.Black.copy(alpha = 0.42f)
private val FLECHE_NULLE by lazy { PointerIcon(java.awt.Toolkit.getDefaultToolkit().createCustomCursor(java.awt.image.BufferedImage(16, 16, java.awt.image.BufferedImage.TYPE_INT_ARGB), java.awt.Point(0, 0), "rien")) }

/** La barre d'avancement : on clique ou on glisse, l'heure visée suit la souris. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun Glissiere(v: Float, garde: ClosedFloatingPointRange<Float>, modifier: Modifier, heure: (Float) -> String?, aller: (Float) -> Unit) {
    var w by remember { mutableIntStateOf(1) }; var vise by remember { mutableFloatStateOf(-1f) }; var survol by remember { mutableFloatStateOf(-1f) }; val fin by rememberUpdatedState(aller); val ici = (if (vise >= 0) vise else v).coerceIn(0f, 1f); val gros = survol >= 0 || vise >= 0
    Box(modifier.height(30.dp).onSizeChanged { w = it.width.coerceAtLeast(1) }.pointerHoverIcon(PointerIcon.Hand)
        .onPointerEvent(PointerEventType.Move) { survol = (it.changes.first().position.x / w).coerceIn(0f, 1f) }.onPointerEvent(PointerEventType.Exit) { survol = -1f }
        .pointerInput(Unit) { detectTapGestures { fin((it.x / w).coerceIn(0f, 1f)) } }
        .pointerInput(Unit) { detectDragGestures(onDragStart = { vise = (it.x / w).coerceIn(0f, 1f) }, onDragEnd = { val x = vise; vise = -1f; if (x >= 0) fin(x) }, onDragCancel = { vise = -1f }) { c, _ -> vise = (c.position.x / w).coerceIn(0f, 1f); survol = vise } }, contentAlignment = Alignment.CenterStart) {
        androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(if (gros) 7.dp else 4.dp)) { val r = androidx.compose.ui.geometry.CornerRadius(size.height / 2); fun trait(a: Float, b: Float, c: Color) = drawRoundRect(c, androidx.compose.ui.geometry.Offset(size.width * a, 0f), androidx.compose.ui.geometry.Size(size.width * (b - a).coerceAtLeast(0f), size.height), r)
            trait(0f, 1f, Color.White.copy(alpha = 0.2f)); trait(garde.start.coerceIn(0f, 1f), garde.endInclusive.coerceIn(0f, 1f), Color.White.copy(alpha = 0.22f)); trait(0f, ici, Paille) }
        if (gros) Box(Modifier.offset { IntOffset((w * ici).toInt() - 8.dp.roundToPx(), 0) }.size(16.dp).background(Paille, CircleShape))
        val t = if (vise >= 0) vise else survol; if (t >= 0) heure(t)?.let { h -> Box(Modifier.offset { IntOffset((w * t).toInt() - 32.dp.roundToPx(), -30.dp.roundToPx()) }.width(64.dp).background(Color.Black.copy(alpha = 0.8f), RoundedCornerShape(8.dp)).padding(vertical = 4.dp), contentAlignment = Alignment.Center) { Texte(h, taille = 13, gras = FontWeight.SemiBold) } }
    }
}

@Composable
private fun Cmd(nom: String, signe: Signe?, taille: Dp = 17.dp, actif: Boolean = false, texte: String? = null, onClick: () -> Unit) = Box(Modifier.size(44.dp).touche(nom, onClick = onClick), contentAlignment = Alignment.Center) { if (signe != null) Dessin(signe, if (actif) Paille else Craie, taille) else Texte(texte.orEmpty(), taille = 15, gras = FontWeight.Bold, couleur = if (actif) Paille else Craie) }

/** Les commandes, posées par-dessus la vidéo : elles s'effacent trois secondes après le dernier geste. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun LecteurVue(app: LucarneApp, e: EtatLecteur, plein: Boolean, onPlein: () -> Unit, onReduire: () -> Unit) {
    val j = app.joueur; val repo = app.repo; val catalog = repo.catalog; var visible by remember { mutableStateOf(true) }; val feuille = LocalFeuille.current; val rec by j.rec.collectAsState(); var tientBarre by remember { mutableStateOf(false) }
    LaunchedEffect(e.tick, j.pause, e.liste, tientBarre, feuille.spec == null) { visible = true; if (!UiMode.preview && !j.pause && !e.liste && !tientBarre && feuille.spec == null) { delay(3_000); visible = false } }
    LaunchedEffect(j.note) { if (j.note != null) { delay(3_000); j.note = null } }; LaunchedEffect(e.dit) { if (e.dit != null) { delay(1_200); e.dit = null } }
    val cat = (j.cible as? PlayerTarget.Live)?.cat ?: CAT_ALL; val favs by repo.prefs.favLive.collectAsState(emptySet())
    val voisins = remember(catalog, cat, favs, j.direct) { if (!j.direct || catalog == null) emptyList() else groupsFor(catalog, cat, favs).ifEmpty { catalog.liveGroups } }; SideEffect { j.voisines = voisins }
    val options = optionsLecture(app); LaunchedEffect(e.menu) { if (e.menu > 0) { e.menu = 0; options() } }
    LaunchedEffect(e.enregistrer) { if (!e.enregistrer) return@LaunchedEffect; e.enregistrer = false; if (!j.direct || !j.image || rec != null) return@LaunchedEffect; val t = System.currentTimeMillis() / 1000; val p = j.epg.firstOrNull { t in it.start until it.stop }; val nom = p?.title ?: j.titre
        feuille.spec = MenuSpec("Enregistrer", "$nom, dans Vidéos › Lucarne. La pause et le retour en arrière restent possibles.", listOfNotNull(p?.let { MenuAction("Jusqu'à la fin de l'émission", "Vers ${hhmm(it.stop)}, plus 5 minutes") { j.enregistrer(nom, it.stop * 1000 + 300_000) } }, MenuAction("Pendant 1 heure") { j.enregistrer(nom, (t + 3600) * 1000) }, MenuAction("Pendant 2 heures") { j.enregistrer(nom, (t + 7200) * 1000) }, MenuAction("Jusqu'à ce que j'arrête") { j.enregistrer(nom, 0) })) }
    remember { e.fond = androidx.activity.compose.Retours.pile.size; e.liste = false; e.menu = 0 }
    var haut by remember { mutableIntStateOf(1) }; var bas by remember { mutableIntStateOf(0) }; val montre = visible || j.fini || j.erreur != null; LaunchedEffect(montre, bas, haut) { j.marge(if (montre) bas else 0, haut) }
    val densite = androidx.compose.ui.platform.LocalDensity.current; var large by remember { mutableIntStateOf(1320) }; val etroit = large < 760
    // sans élément choisi, Windows n'envoie les touches à personne
    val cible = remember { androidx.compose.ui.focus.FocusRequester() }; val devant = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused; LaunchedEffect(feuille.spec == null, devant, plein, e.flotte, e.liste) { if (feuille.spec == null) repeat(3) { runCatching { cible.requestFocus() }; delay(200) } }
    Box(Modifier.focusRequester(cible).focusable().fillMaxSize().onSizeChanged { haut = it.height; large = with(densite) { it.width.toDp().value.toInt() } }.background(Color.Black.copy(alpha = 0.004f)).pointerHoverIcon(if (montre) PointerIcon.Default else FLECHE_NULLE)
        .onPointerEvent(PointerEventType.Move) { e.montrer() }.onPointerEvent(PointerEventType.Scroll) { if (!e.liste && feuille.spec == null) { j.regler(j.volume - it.changes.first().scrollDelta.y.toInt().coerceIn(-1, 1) * 5); e.dit = "Volume ${j.volume} %" } }
        .pointerInput(Unit) { awaitPointerEventScope { while (true) { val x = awaitPointerEvent(); if (x.type == PointerEventType.Press && x.buttons.isSecondaryPressed) options() } } }
        .pointerInput(Unit) { detectTapGestures(onDoubleTap = { onPlein() }, onTap = { if (e.liste) e.liste = false else { j.basculer(); e.montrer() } }) }) {
        if (j.attend && j.erreur == null && !j.fini) Attente(Modifier.align(Alignment.Center))
        (e.dit ?: j.note)?.let { Box(Modifier.align(Alignment.TopCenter).padding(top = 64.dp).background(Color.Black.copy(alpha = 0.68f), CircleShape).padding(horizontal = 18.dp, vertical = 10.dp)) { Texte(it, taille = 15, gras = FontWeight.SemiBold) } }
        AnimatedVisibility(montre, enter = fadeIn(), exit = fadeOut()) { Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.66f), 0.24f to Color.Transparent, 0.66f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.8f)))) {
            Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Rond("Réduire la vidéo", fond = VERRE, onClick = { if (plein) onPlein(); onReduire() }) { Dessin(Signe.RETOUR, Craie, 16.dp) }
                if (j.direct) { Spacer(Modifier.width(14.dp)); Logo(j.affiche, j.titre, Modifier.size(70.dp, 48.dp)) }
                Column(Modifier.weight(1f).padding(horizontal = 14.dp)) { Texte(j.titre, taille = 21, titre = true); val vu = heure() - j.retard / 1000; Texte(if (j.direct) listOfNotNull(j.epg.firstOrNull { vu in it.start until it.stop }?.title ?: "En direct", j.sous.ifBlank { null }).joinToString("  ·  ") else j.sous, taille = 14, couleur = Craie.copy(alpha = 0.8f)) }
                if (rec != null) { Box(Modifier.size(10.dp).background(LucarneColors.Live, CircleShape)); Texte("Enregistrement", Modifier.padding(start = 7.dp, end = 16.dp), taille = 13, gras = FontWeight.SemiBold) }
                Rond("Fermer la vidéo", fond = VERRE, onClick = { if (plein) onPlein(); j.fermer() }) { Dessin(Signe.CROIX, Craie, 14.dp) }
            }
            if (j.erreur == null && !j.fini) Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().onSizeChanged { bas = it.height }.onPointerEvent(PointerEventType.Enter) { tientBarre = true }.onPointerEvent(PointerEventType.Exit) { tientBarre = false }.pointerInput(Unit) { detectTapGestures {} }.padding(horizontal = if (etroit) 12.dp else 24.dp, vertical = if (etroit) 4.dp else 12.dp)) { Avancement(j); Commandes(j, e, options, etroit, voisins.size > 1, rec != null, plein, onPlein, onReduire) }
        } }
        j.erreur?.let { Column(Modifier.align(Alignment.Center).widthIn(max = 460.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) { Texte(it, taille = 17, lignes = 5, centre = true); Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Bouton("Réessayer", principal = true) { j.reessayer() }; if (voisins.size > 1) Bouton("Autres chaînes") { e.liste = true } } } }
        val s = j.suivant
        if (j.fini) Column(Modifier.align(Alignment.Center).background(LucarneColors.Panel, RoundedCornerShape(22.dp)).pointerInput(Unit) { detectTapGestures {} }.padding(22.dp).widthIn(max = 380.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (s != null) { Texte(if (j.compte > 0) "Épisode suivant dans ${j.compte} s" else "Épisode suivant", taille = 13, couleur = Brume); Texte("S${s.season} E${s.number} · ${cleanEpisodeTitle(s.title)}", taille = 19, titre = true, lignes = 2); Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Bouton("Lecture", principal = true, icone = Signe.LECTURE) { j.aller(s) }; Bouton("Rester ici") { j.fermer() } } }
            else { Texte("C'est fini", taille = 21, titre = true); Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Bouton("Fermer", principal = true) { if (plein) onPlein(); j.fermer() }; Bouton("Revoir") { j.basculer() } } }
        } else if (j.finProche && s != null) Bouton("Épisode suivant", Modifier.align(Alignment.BottomEnd).padding(end = 24.dp, bottom = if (montre) 120.dp else 30.dp), true, Signe.SUIVANT) { j.aller(s) }
        else j.passage?.takeIf { it.kind != Passage.Kind.CREDITS }?.let { p -> Bouton(p.kind.label, Modifier.align(Alignment.BottomEnd).padding(end = 24.dp, bottom = if (montre) 120.dp else 30.dp), true, Signe.AVANT) { p.end?.let(j::allerA) } }
        AnimatedVisibility(e.liste, Modifier.align(Alignment.CenterEnd), enter = slideInHorizontally { it }, exit = slideOutHorizontally { it }) { Box(Modifier.width(370.dp).fillMaxHeight().background(LucarneColors.Panel).pointerInput(Unit) { detectTapGestures {} }) { if (j.direct) ListeChaines(repo, voisins, j) { e.liste = false } else ListeEpisodes(j) { e.liste = false } } }
    }
}

@Composable
private fun Avancement(j: Joueur) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        val t = heure(); val c = j.cible
        if (j.direct) { val ms = System.currentTimeMillis(); val vu = t - j.retard / 1000; val p = j.epg.firstOrNull { vu in it.start until it.stop }; val debut = ms - j.duree
            val a = p?.start?.times(1000) ?: debut; val z = p?.stop?.times(1000) ?: ms; val d = (z - a).coerceAtLeast(1_000).toFloat()
            Texte(p?.let { hhmm(it.start) } ?: "", Modifier.width(54.dp), taille = 13, gras = FontWeight.SemiBold)
            Glissiere((ms - j.retard - a) / d, ((debut - a) / d)..((ms - a) / d), Modifier.weight(1f), { f -> val h = a + (f * d).toLong(); if (h > ms) null else hhmm(h / 1000) }) { f -> val h = a + (f * d).toLong(); if (h >= ms - 4_000) j.auDirect() else if (h < debut && j.replayPossible && p != null && h < debut - 60_000) j.depuisLeDebut() else j.allerA((h - debut).coerceAtLeast(0)) }
            Texte(p?.let { hhmm(it.stop) } ?: "", Modifier.width(54.dp).padding(start = 14.dp), taille = 13, gras = FontWeight.SemiBold)
        } else if (c is PlayerTarget.Timeshift) { val ici = j.heureReplay; val total = maxOf(c.durationMin * 60L, ici - c.startSec, 60L)
            Texte(hhmm(ici), Modifier.width(54.dp), taille = 13, gras = FontWeight.SemiBold); Glissiere((ici - c.startSec).toFloat() / total, 0f..0f, Modifier.weight(1f), { hhmm(c.startSec + (it * total).toLong()) }) { j.allerReplay(c.startSec + (it * total).toLong()) }; Texte(hhmm(c.startSec + total), Modifier.width(54.dp).padding(start = 14.dp), taille = 13, gras = FontWeight.SemiBold)
        } else { Texte(msToClock(j.pos), Modifier.width(68.dp), taille = 13, gras = FontWeight.SemiBold); Glissiere(if (j.duree > 0) j.pos.toFloat() / j.duree else 0f, 0f..0f, Modifier.weight(1f), { msToClock((it * j.duree).toLong()) }) { j.allerA((it * j.duree).toLong()) }; Texte("−" + msToClock((j.duree - j.pos).coerceAtLeast(0)), Modifier.width(78.dp).padding(start = 14.dp), taille = 13, gras = FontWeight.SemiBold) }
    }
}

@Composable
private fun Commandes(j: Joueur, e: EtatLecteur, options: () -> Unit, etroit: Boolean, zappe: Boolean, rec: Boolean, plein: Boolean, onPlein: () -> Unit, onReduire: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (etroit) 0.dp else 6.dp)) {
        if (zappe) Cmd("Chaîne précédente", Signe.PRECEDENT, 16.dp) { j.zap(-1) }
        if (!etroit || !zappe) Cmd("Reculer de 10 secondes", null, texte = "−10") { j.sauter(-10_000); e.montrer() }
        Box(Modifier.size(56.dp).touche(if (j.pause) "Lecture" else "Pause") { j.basculer(); e.montrer() }.background(Paille, CircleShape), contentAlignment = Alignment.Center) { Dessin(if (j.pause) Signe.LECTURE else Signe.PAUSE, Nuit, 20.dp) }
        if (!etroit || !zappe) Cmd("Avancer de 10 secondes", null, texte = "+10") { j.sauter(10_000); e.montrer() }
        if (zappe) Cmd("Chaîne suivante", Signe.SUIVANT, 16.dp) { j.zap(1) } else j.suivant?.let { s -> Cmd("Épisode suivant", Signe.SUIVANT, 16.dp) { j.aller(s) } }
        Cmd(if (j.muet) "Remettre le son" else "Couper le son", if (j.muet || j.volume == 0) Signe.MUET else Signe.SON, 20.dp) { j.couperSon() }
        if (!etroit) Glissiere(if (j.muet) 0f else j.volume / 100f, 0f..0f, Modifier.width(110.dp), { null }) { j.regler((it * 100).toInt()) }
        if (j.direct) Row(Modifier.padding(start = 10.dp).height(38.dp).touche(if (j.differe) "Revenir au direct" else "En direct") { j.auDirect() }.background(Color.White.copy(alpha = if (j.differe) 0.16f else 0f), CircleShape).padding(horizontal = 13.dp), verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(8.dp).background(if (j.differe) Brume else LucarneColors.Live, CircleShape)); Texte(if (j.differe) "−" + msToClock(j.retard) + if (etroit) "" else "  ·  Revenir au direct" else "En direct", Modifier.padding(start = 9.dp), taille = 13, gras = FontWeight.SemiBold) }
        Spacer(Modifier.weight(1f))
        if (j.direct && !etroit) Pastille(if (rec) "Arrêter l'enregistrement" else "Enregistrer", rec) { if (rec) j.arreterEnregistrement() else e.enregistrer = true }
        if (etroit) Unit else if (zappe) Cmd("Liste des chaînes", Signe.LISTE, 19.dp, e.liste) { e.liste = !e.liste } else if (j.episodes.size > 1) Cmd("Épisodes", Signe.EPISODES, 19.dp, e.liste) { e.liste = !e.liste }
        Cmd("Options", Signe.POINTS, 20.dp) { options() }
        Cmd(if (e.flotte) "Revenir dans Lucarne" else "Fenêtre flottante, toujours devant", Signe.FENETRE, 20.dp, e.flotte) { e.basculerFlottante() }
        Cmd(if (plein) "Quitter le plein écran" else "Plein écran", if (plein) Signe.REDUIRE else Signe.PLEIN, 18.dp) { onPlein() }
    }
}

@Composable
private fun ListeChaines(repo: Repository, l: List<LiveGroup>, j: Joueur, fermer: () -> Unit) {
    val t = heure(); val p = j.epg.firstOrNull { t in it.start until it.stop }; val apres = j.epg.firstOrNull { it.start > t }; val etat = rememberLazyListState(); LaunchedEffect(Unit) { val i = l.indexOfFirst { g -> g.variants.any { it.id == j.id } }; if (i > 2) etat.scrollToItem(i - 1) }
    Column { Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) { Texte(p?.title ?: j.titre, taille = 20, titre = true, lignes = 2); if (p != null) Texte("${j.titre}  ·  ${hhmm(p.start)} – ${hhmm(p.stop)}", taille = 13, couleur = Brume); p?.description?.takeIf { it.isNotBlank() }?.let { Texte(it, taille = 13, gras = FontWeight.Normal, couleur = Craie.copy(alpha = 0.8f), lignes = 4) }; apres?.let { Texte("À suivre ${hhmm(it.start)}  ${it.title}", taille = 13, couleur = LucarneColors.Accent2) } }
        LazyColumn(Modifier.weight(1f), etat, PaddingValues(bottom = 16.dp)) { items(l, key = { it.key }) { g -> val ici = g.variants.any { it.id == j.id }; var e by remember(g.key) { mutableStateOf<List<EpgEntry>>(emptyList()) }
            LoadEffect(g.key) { if (!UiMode.preview) delay(300); e = runCatching { repo.epg(g.epgVariant.id) }.getOrDefault(emptyList()) }
            Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp).touche(g.title) { if (!ici) { j.zapper(g.primary.id); fermer() } }.background(if (ici) Color.White.copy(alpha = 0.10f) else Color.Transparent, RoundedCornerShape(14.dp)).padding(8.dp), verticalAlignment = Alignment.CenterVertically) { Logo(g.icon, g.title, Modifier.size(64.dp, 44.dp)); Spacer(Modifier.width(12.dp)); Column(Modifier.weight(1f)) { Texte(g.title, taille = 12, gras = FontWeight.SemiBold, couleur = if (ici) Paille else Brume); Texte(e.firstOrNull { t in it.start until it.stop }?.title ?: "En direct", taille = 14, gras = FontWeight.SemiBold) } } } } }
}

@Composable
private fun ListeEpisodes(j: Joueur, fermer: () -> Unit) {
    val ici = j.episode; val l = remember(j.episodes, ici?.season) { j.episodes.filter { it.season == ici?.season }.distinctBy { it.id } }; val etat = rememberLazyListState(); LaunchedEffect(Unit) { val i = l.indexOfFirst { it.id == j.id }; if (i > 2) etat.scrollToItem(i - 1) }
    Column { Column(Modifier.padding(18.dp)) { Texte(j.titre, taille = 20, titre = true, lignes = 2); ici?.let { Texte(if (it.season == 0) "Bonus" else "Saison ${it.season}", taille = 13, couleur = Brume) } }
        LazyColumn(Modifier.weight(1f), etat, PaddingValues(bottom = 16.dp)) { items(l, key = { it.id }) { e -> Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp).touche(e.title) { if (e.id != j.id) { j.aller(e); fermer() } }.background(if (e.id == j.id) Color.White.copy(alpha = 0.10f) else Color.Transparent, RoundedCornerShape(14.dp)).padding(horizontal = 12.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) { Texte("${e.number}", Modifier.width(34.dp), taille = 16, titre = true, couleur = Paille); Texte(cleanEpisodeTitle(e.title), Modifier.weight(1f), taille = 14, gras = FontWeight.SemiBold, lignes = 2); prettyDuration(e.duration)?.let { Texte(it, Modifier.padding(start = 8.dp), taille = 12, couleur = Brume) } } } } }
}

/** Le menu d'options, le même au bouton et au clic droit. */
@Composable
private fun optionsLecture(app: LucarneApp): () -> Unit {
    val j = app.joueur; val feuille = LocalFeuille.current; val scope = rememberCoroutineScope(); val repo = app.repo; val fin by Minuterie.fin.collectAsState(); val vit = { v: Float -> if (v == 1f) "Normale" else "${v.toString().removeSuffix(".0").replace('.', ',')}×" }
    fun chercher() { val c = SubsKey.get(app); if (c == null) { feuille.spec = MenuSpec("Sous-titres en ligne", "Il faut une clé OpenSubtitles, gratuite, à saisir dans Réglages.", listOf(MenuAction("Compris") {})); return }
        val k = repo.catalog ?: return; val e = j.episode; val tm = (if (e == null) k.vodGroupById[j.id]?.variants?.firstOrNull { it.tmdb > 0 }?.tmdb else k.seriesGroupById[j.sid]?.variants?.firstOrNull { it.tmdb > 0 }?.tmdb) ?: 0; val api = OpenSubs(c); val attente = MenuSpec("Sous-titres français", "Recherche…", emptyList()); feuille.spec = attente
        scope.launch { val l = runCatching { api.search(j.titre, if (e != null) null else k.vodGroupById[j.id]?.let { yearOf(it.title)?.toIntOrNull() }, tm, e?.let { it.season to it.number }, "fr") }; if (feuille.spec !== attente) return@launch
            feuille.spec = MenuSpec("Sous-titres français", l.exceptionOrNull()?.message ?: if (l.getOrNull().isNullOrEmpty()) "Aucun trouvé pour ce titre." else null, l.getOrNull().orEmpty().take(30).map { x -> MenuAction(x.name, listOfNotNull("${fmtCount(x.downloads)} téléchargements", "sourds et malentendants".takeIf { x.hearing }, "traduction automatique".takeIf { x.machine }).joinToString(" · ")) { j.note = "Téléchargement des sous-titres…"; scope.launch { runCatching { api.download(x) }.onSuccess(j::poserSousTitres).onFailure { j.note = it.message } } } }) } }
    return { val k = repo.catalog; val versions = if (j.enregistrement != null || k == null) emptyList() else if (j.direct) k.liveGroupById[j.id]?.variants?.let { liveOptions(k, it) }.orEmpty() else if (j.cible is PlayerTarget.Vod) k.vodGroupById[j.id]?.variants?.let { vodOptions(k, it) }.orEmpty() else emptyList()
        val sons = j.pistes.filter { it.genre == "audio" }; val textes = j.pistes.filter { it.genre == "sub" }; val titreSeul = j.enregistrement == null && (j.cible is PlayerTarget.Vod || j.cible is PlayerTarget.Episode)
        feuille.spec = MenuSpec(j.titre, listOf(j.sous, j.infos).filter { it.isNotBlank() }.joinToString("\n").ifBlank { null }, buildList {
            if (versions.size > 1) { val n = if (j.direct) "Qualité" else "Version"; add(MenuAction(n, versions.firstOrNull { it.id == j.id }?.label) { feuille.spec = MenuSpec(n, null, versions.map { o -> MenuAction((if (o.id == j.id) "✓  " else "") + o.label, o.secondary) { j.version(o.id, o.label) } }) }) }
            if (sons.size > 1) add(MenuAction("Langue", sons.firstOrNull { it.active }?.nom) { feuille.spec = MenuSpec("Langue", null, sons.map { p -> MenuAction((if (p.active) "✓  " else "") + p.nom) { j.piste("audio", p.id) } }) })
            if (textes.isNotEmpty()) add(MenuAction("Sous-titres", textes.firstOrNull { it.active }?.nom ?: "Aucun") { feuille.spec = MenuSpec("Sous-titres", null, listOf(MenuAction((if (textes.none { it.active }) "✓  " else "") + "Aucun") { j.piste("sub", null) }) + textes.map { p -> MenuAction((if (p.active) "✓  " else "") + p.nom) { j.piste("sub", p.id) } } + if (textes.any { it.active }) listOf(MenuAction("Avancer d'une demi-seconde") { j.decaler(-1) }, MenuAction("Retarder d'une demi-seconde") { j.decaler(1) }) else emptyList()) })
            if (titreSeul) add(MenuAction("Chercher des sous-titres", "En français, sur OpenSubtitles") { chercher() })
            if (!j.direct) add(MenuAction("Vitesse", vit(j.vitesse)) { feuille.spec = MenuSpec("Vitesse", null, listOf(0.75f, 1f, 1.25f, 1.5f, 2f).map { v -> MenuAction((if (v == j.vitesse) "✓  " else "") + vit(v)) { j.allure(v) } }) })
            if (j.replayPossible) j.epg.firstOrNull { System.currentTimeMillis() / 1000 in it.start until it.stop }?.let { p -> add(MenuAction("Depuis le début", p.title) { j.depuisLeDebut() }) }
            if (j.cible is PlayerTarget.Timeshift) add(MenuAction("Revenir au direct") { j.ouvrir(PlayerTarget.Live(j.id, CAT_ALL)) })
            add(MenuAction(if (j.remplir) "Image entière" else "Remplir l'écran", if (j.remplir) null else "Coupe les bandes noires") { j.remplirEcran() })
            add(MenuAction("Minuterie", if (fin > 0) "Arrêt à ${hhmm(fin / 1000)}" else null) { feuille.spec = MenuSpec("Minuterie", null, Minuterie.CHOIX.map { n -> MenuAction("Arrêter dans $n min") { Minuterie.dans(n); j.note = "Arrêt à ${hhmm(System.currentTimeMillis() / 1000 + n * 60L)}" } } + listOfNotNull(if (fin > 0) MenuAction("Annuler l'arrêt") { Minuterie.annuler() } else null)) })
            add(MenuAction("Raccourcis clavier") { feuille.spec = MenuSpec("Raccourcis clavier", null, RACCOURCIS.map { (a, b) -> MenuAction(a, b) {} }) })
        }) }
}
val RACCOURCIS = listOf("Espace" to "Lecture, pause", "← et →" to "10 secondes en arrière, en avant", "↑ et ↓, ou la molette" to "Volume", "M" to "Couper le son", "F ou double clic" to "Plein écran", "Page préc. et Page suiv." to "Chaîne précédente, suivante", "N" to "Épisode suivant", "P" to "Fenêtre flottante, toujours devant", "L" to "Chaînes ou épisodes", "O ou clic droit" to "Options", "Échap" to "Quitter le plein écran, puis réduire", "Ctrl + F" to "Rechercher, partout dans l'appli")

/** La vidéo dans un coin pendant qu'on parcourt l'appli : ses commandes sont sous l'image. */
@Composable
fun MiniVue(j: Joueur, modifier: Modifier) {
    val t = heure() - j.retard / 1000; val p = if (j.direct) j.epg.firstOrNull { t in it.start until it.stop } else null; val rec by j.rec.collectAsState()
    Box(modifier.background(LucarneColors.Panel)) { Row(Modifier.fillMaxSize().padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).touche("Agrandir ${j.titre}") { j.agrandir() }) { Texte(p?.title ?: j.titre, taille = 14, gras = FontWeight.Bold); Texte(j.erreur?.substringBefore('.') ?: if (j.fini && j.compte > 0) "Épisode suivant dans ${j.compte} s" else if (rec != null) "Enregistrement · ${j.titre}" else if (j.direct) (if (j.pause) "Direct en pause" else if (p == null) "En direct" else j.titre) else j.sous, taille = 12, couleur = Brume) }
        Rond(if (j.erreur != null) "Réessayer" else if (j.pause) "Lecture" else "Pause", Modifier.padding(start = 8.dp), taille = 38.dp, fond = Paille, onClick = { j.basculer() }) { Dessin(if (j.pause || j.erreur != null) Signe.LECTURE else Signe.PAUSE, Nuit, 14.dp) }
        Cmd("Agrandir", Signe.PLEIN, 15.dp) { j.agrandir() }; Cmd("Fermer", Signe.CROIX, 13.dp) { j.fermer() } }
        val a = if (p != null) (t - p.start).toFloat() / (p.stop - p.start).coerceAtLeast(1) else if (!j.direct && j.duree > 0) j.pos.toFloat() / j.duree else null; if (a != null) Barre(a, Modifier.align(Alignment.TopCenter).fillMaxWidth(), 3.dp) }
}
