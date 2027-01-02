package io.lucarne.tv.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.lucarne.tv.data.EpgEntry
import io.lucarne.tv.data.LiveGroup
import io.lucarne.tv.data.Repository
import io.lucarne.tv.data.SportBoard
import io.lucarne.tv.data.SportPicks
import io.lucarne.tv.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** L'heure, une fois par demi-minute : les barres d'avancement la suivent sans rien relire. */
@Composable
fun heure(): Long = produceState(System.currentTimeMillis() / 1000) { while (true) { delay(30_000); value = System.currentTimeMillis() / 1000 } }.value

/** Choix entre deux ou trois vues. */
@Composable
fun Selecteur(choix: List<String>, actif: Int, modifier: Modifier = Modifier, onChange: (Int) -> Unit) {
    Row(modifier.background(Color.White.copy(alpha = 0.08f), CircleShape).padding(3.dp)) {
        choix.forEachIndexed { i, t -> Box(Modifier.height(38.dp).touche { onChange(i) }.background(if (i == actif) Paille else Color.Transparent, CircleShape).padding(horizontal = 16.dp), contentAlignment = Alignment.Center) { Texte(t, taille = 14, gras = FontWeight.SemiBold, couleur = if (i == actif) Nuit else Brume) } }
    }
}

/** Les vues de l'onglet Direct : celles que l'utilisateur garde et qui n'ont pas leur propre onglet. Numéro et nom. */
@Composable
fun vuesDirect(): List<Pair<Int, String>> { val m by io.lucarne.tv.data.Menu.caches.collectAsState(); val b by io.lucarne.tv.data.Menu.barre.collectAsState()
    return remember(m, b) { io.lucarne.tv.data.Menu.vuesDirect(b, m).map { VUES_DIRECT.indexOf(it) to if (it == io.lucarne.tv.data.Menu.DIRECT) "Chaînes" else it.nom } } }
val VUES_DIRECT = listOf(io.lucarne.tv.data.Menu.DIRECT, io.lucarne.tv.data.Menu.GUIDE, io.lucarne.tv.data.Menu.SPORT, io.lucarne.tv.data.Menu.TWITCH)

@Composable
fun Direct(repo: Repository, catalog: Repository.Catalog, a: Actions, vueInitiale: Int = 0, fixe: Boolean = false) {
    var vue by rememberSaveable { mutableIntStateOf(vueInitiale) }
    val favs by repo.prefs.favLive.collectAsState(null)
    val recents by repo.prefs.recentLive.collectAsState(emptyList())
    val caches by repo.prefs.hiddenCats.collectAsState(emptySet())
    var cat by rememberSaveable { mutableStateOf<String?>(null) }
    val f = favs ?: if (UiMode.preview) emptySet() else return
    val cats = remember(catalog, caches) { catalog.liveColumn.filter { "live:${it.id}" !in caches } }
    val choix = cat?.takeIf { "live:$it" !in caches } ?: if (f.isNotEmpty()) CAT_FAV else cats.firstOrNull()?.id ?: CAT_ALL
    val figes = remember(choix, recents.isEmpty()) { recents }
    val chaines = remember(catalog, choix, f, figes) { groupsFor(catalog, choix, f, figes).take(600) }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        val vues = if (fixe) emptyList() else vuesDirect(); if (!fixe && vues.none { it.first == vue }) { if (vues.isNotEmpty()) SideEffect { vue = vues.first().first }; return@Column }
        if (vues.size > 1) Selecteur(vues.map { it.second }, vues.indexOfFirst { it.first == vue }, Modifier.align(Alignment.CenterHorizontally).padding(top = 6.dp, bottom = 4.dp)) { vue = vues[it].first }
        if (vue == 2) { Sport(repo, catalog, a); return@Column }
        if (vue == 3) { TwitchMobile(a.twitch); return@Column }
        val noms = remember(cats, recents.isEmpty()) { listOf(CAT_FAV to "Favoris") + (if (recents.isEmpty()) emptyList() else listOf(CAT_RECENT to "Récentes")) + cats.map { it.id to prettyCat(it.name) } }
        if (large()) Row(Modifier.fillMaxSize()) {
            LazyColumn(Modifier.width(230.dp).fillMaxHeight(), contentPadding = PaddingValues(start = marge() - 8.dp, end = 8.dp, top = 8.dp, bottom = 24.dp + basEcran()), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                items(noms, key = { it.first }) { (id, n) ->
                    Row(Modifier.fillMaxWidth().heightIn(min = 46.dp).touche(onLong = if (id == CAT_FAV || id == CAT_RECENT) null else ({})) { cat = id }.background(if (id == choix) Color.White.copy(alpha = 0.14f) else Color.Transparent, RoundedCornerShape(13.dp)).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Texte(n, Modifier.weight(1f), taille = 15, gras = if (id == choix) FontWeight.Bold else FontWeight.Medium, couleur = if (id == choix) Craie else Brume)
                        catalog.liveColumnCount[id]?.let { Texte("$it", taille = 12, couleur = Brume) }
                    }
                }
            }
            Box(Modifier.weight(1f)) { if (vue == 0) ListeChaines(repo, catalog, chaines, choix, f, a) else Guide(repo, catalog, chaines, a) }
        } else {
            val r = rememberLazyListState()
            LaunchedEffect(choix) { val i = noms.indexOfFirst { it.first == choix }; if (i >= 0) r.animateScrollToItem(i, -120) }
            LazyRow(state = r, contentPadding = PaddingValues(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { items(noms, key = { it.first }) { (id, n) -> Pastille(n, id == choix) { cat = id } } }
            if (vue == 0) ListeChaines(repo, catalog, chaines, choix, f, a) else Guide(repo, catalog, chaines, a)
        }
    }
}

@Composable
private fun ListeChaines(repo: Repository, catalog: Repository.Catalog, l: List<LiveGroup>, cat: String, favs: Set<Int>, a: Actions) {
    if (l.isEmpty()) { if (cat == CAT_FAV) Vide("Pas encore de favori", "Un appui long sur une chaîne l'ajoute ici et sur l'accueil.") else Vide("Aucune chaîne ici", "Cette catégorie est vide chez ton fournisseur."); return }
    val t = heure()
    val fiche = ficheChaine(repo, catalog, a, favs)
    LazyVerticalGrid(GridCells.Adaptive(if (large()) 330.dp else 300.dp), contentPadding = PaddingValues(start = if (large()) 6.dp else 14.dp, end = if (large()) marge() else 14.dp, top = 8.dp, bottom = 24.dp + basEcran()), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items(l, key = { it.key }) { g ->
            var epg by remember(g.key) { mutableStateOf<List<EpgEntry>?>(null) }
            LoadEffect(g.key, t / 900) { if (!UiMode.preview) delay(200); epg = runCatching { repo.epg(g.epgVariant.id) }.getOrDefault(emptyList()) }
            val p = epg?.firstOrNull { t in it.start until it.stop }
            Row(Modifier.fillMaxWidth().touche(g.title, onLong = { fiche(g, epg.orEmpty()) }) { a.chaine(g.primary.id) }.background(LucarneColors.Card.copy(alpha = 0.72f), RoundedCornerShape(18.dp)).border(1.dp, Color.White.copy(alpha = 0.09f), RoundedCornerShape(18.dp)).padding(start = 11.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Logo(g.icon, g.title, Modifier.size(84.dp, 58.dp)); Spacer(Modifier.width(13.dp))
                Column(Modifier.weight(1f).heightIn(min = 62.dp), verticalArrangement = Arrangement.Center) {
                    Texte(g.title, taille = 12, gras = FontWeight.SemiBold, couleur = Brume)
                    Texte(p?.title ?: "En direct", taille = 15, gras = FontWeight.Bold)
                    if (p != null) { Barre((t - p.start).toFloat() / (p.stop - p.start).coerceAtLeast(1), Modifier.padding(vertical = 5.dp).fillMaxWidth()); Texte("jusqu'à ${hhmm(p.stop)}", taille = 12, couleur = Brume) }
                }
                Box(Modifier.size(48.dp, 58.dp).touche("Programme de ${g.title}") { fiche(g, epg.orEmpty()) }, contentAlignment = Alignment.Center) { Dessin(Signe.INFO, Brume, 20.dp) }
            }
        }
    }
}

/** Les choix d'une chaîne : regarder, revoir depuis le début, favori, qualité, et la suite avec un rappel. */
@Composable
fun ficheChaine(repo: Repository, catalog: Repository.Catalog, a: Actions, favs: Set<Int>): (LiveGroup, List<EpgEntry>) -> Unit {
    val feuille = LocalFeuille.current; val scope = rememberCoroutineScope(); val rappels = rememberReminders(repo); val droit = demandeNotifications(); val ctxF = androidx.compose.ui.platform.LocalContext.current; val dire = rememberDire()
    return { g, epg ->
        val now = System.currentTimeMillis() / 1000; val p = epg.firstOrNull { now in it.start until it.stop }; val arch = g.variants.firstOrNull { it.hasArchive }; val fav = g.variants.filter { it.id in favs }
        feuille.spec = MenuSpec(g.title, p?.let { "${it.title} · ${hhmm(it.start)} – ${hhmm(it.stop)}" }, buildList {
            add(MenuAction("Regarder") { a.chaine(g.primary.id) })
            if (p != null && arch != null) add(MenuAction("Depuis le début", p.title) { a.replay(arch.id, p.start, ((p.stop - p.start) / 60).toInt().coerceAtLeast(1)) })
            add(MenuAction(if (fav.isEmpty()) "Ajouter aux favoris" else "Retirer des favoris") { scope.launch { if (fav.isEmpty()) repo.prefs.toggleFavLive(g.primary.id) else fav.forEach { repo.prefs.toggleFavLive(it.id) } } })
            for (e in epg.filter { it.start > now }.take(4)) add(MenuAction("${hhmm(e.start)}  ${e.title}", if (rappels.covering(reminderFor(repo, g.primary.id, e)) != null) "Rappel prévu" else "Me prévenir, enregistrer") {
                droit(); val r = reminderFor(repo, g.primary.id, e); feuille.spec = MenuSpec(e.title, "${g.title} · ${hhmm(e.start)}", reminderActions(repo, scope, r, rappels.covering(r)) + Programmes.actions(ctxF, repo, g, e, droit, dire)) })
        })
    }
}

@Composable
fun rememberDire(): (String) -> Unit { val c = androidx.compose.ui.platform.LocalContext.current.applicationContext; return remember { { m -> android.widget.Toast.makeText(c, m, android.widget.Toast.LENGTH_LONG).show() } } }

/** Android demande une fois l'accord pour les notifications, au premier rappel seulement. */
@Composable
fun demandeNotifications(): () -> Unit {
    if (UiMode.preview || android.os.Build.VERSION.SDK_INT < 33) return {}
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val l = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { oui -> if (!oui) android.widget.Toast.makeText(ctx, "Sans les notifications, le rappel ne s'affichera que dans l'appli.", android.widget.Toast.LENGTH_LONG).show() }
    return { if (ctx.checkSelfPermission("android.permission.POST_NOTIFICATIONS") != android.content.pm.PackageManager.PERMISSION_GRANTED) l.launch("android.permission.POST_NOTIFICATIONS") }
}

/** Le guide au doigt : une ligne par chaîne, ses programmes à la suite, pour le moment choisi. */
@Composable
private fun Guide(repo: Repository, catalog: Repository.Catalog, l: List<LiveGroup>, a: Actions) {
    val demi = heure() / 1800; val moments = remember(demi) { GuideJours.liste(System.currentTimeMillis() / 1000) }
    var i by rememberSaveable { mutableIntStateOf(0) }
    val ctxF = androidx.compose.ui.platform.LocalContext.current; val dire = rememberDire(); val prevus = if (UiMode.preview) emptyList() else remember { Programmes.liste(ctxF) }.collectAsState().value
    val m = moments[i.coerceIn(moments.indices)]; val t = heure()
    val feuille = LocalFeuille.current; val scope = rememberCoroutineScope(); val rappels = rememberReminders(repo); val droit = demandeNotifications()
    Column {
        LazyRow(Modifier.padding(top = 2.dp), contentPadding = PaddingValues(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { itemsIndexed(moments) { k, x -> Pastille(x.nom, k == i) { i = k } } }
        if (l.isEmpty()) { Vide("Aucune chaîne ici", "Choisis une autre catégorie."); return@Column }
        LazyColumn(contentPadding = PaddingValues(top = 6.dp, bottom = 24.dp + basEcran()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(l, key = { it.key }) { g ->
                var epg by remember(g.key) { mutableStateOf<List<EpgEntry>?>(null) }
                LoadEffect(g.key) { if (!UiMode.preview) delay(250); epg = runCatching { repo.fullEpg(g.epgVariant.id).ifEmpty { repo.epg(g.epgVariant.id) } }.getOrDefault(emptyList()) }
                val debut = if (m.debut == 0L) t else m.debut
                val progs = remember(epg, m, t / 60) { epg.orEmpty().filter { it.stop > debut && it.start < debut + m.minutes * 60L } }
                Row(Modifier.height(74.dp), verticalAlignment = Alignment.CenterVertically) {
                    Logo(g.icon, g.title, Modifier.padding(start = 14.dp).size(66.dp, 58.dp).touche(g.title) { a.chaine(g.primary.id) })
                    LazyRow(Modifier.weight(1f).padding(start = 8.dp), contentPadding = PaddingValues(end = 14.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (progs.isEmpty()) item { Box(Modifier.width(230.dp).fillMaxHeight().background(LucarneColors.Card.copy(alpha = 0.4f), RoundedCornerShape(12.dp)).padding(horizontal = 14.dp), contentAlignment = Alignment.CenterStart) { Column { Texte(g.title, taille = 13); Texte(if (epg == null) "…" else "Pas de programme", taille = 12, couleur = Brume) } } }
                        items(progs.distinctBy { it.start to it.title }, key = { "${it.start}-${it.title}" }) { p ->
                            val direct = t in p.start until p.stop
                            Column(Modifier.width((((p.stop - maxOf(p.start, debut)) / 60f) * 2.6f).coerceIn(118f, 340f).dp).fillMaxHeight().touche(p.title) {
                                if (direct) a.chaine(g.primary.id) else { droit(); val r = reminderFor(repo, g.primary.id, p); feuille.spec = MenuSpec(p.title, "${g.title} · ${hhmm(p.start)} – ${hhmm(p.stop)}" + p.description.take(220).let { if (it.isBlank()) "" else "\n$it" }, reminderActions(repo, scope, r, rappels.covering(r)) + Programmes.actions(ctxF, repo, g, p, droit, dire) + MenuAction("Regarder la chaîne maintenant") { a.chaine(g.primary.id) }) }
                            }.background(if (direct) LucarneColors.Shutter.copy(alpha = 0.62f) else LucarneColors.Card, RoundedCornerShape(12.dp)).border(1.dp, Color.White.copy(alpha = if (direct) 0.18f else 0.07f), RoundedCornerShape(12.dp)).padding(horizontal = 11.dp), verticalArrangement = Arrangement.Center) {
                                Texte(p.title, taille = 14, gras = if (direct) FontWeight.Bold else FontWeight.SemiBold)
                                Row(verticalAlignment = Alignment.CenterVertically) { if (prevus.any { it.cle == g.key && it.debut == p.start }) Box(Modifier.padding(end = 6.dp).size(8.dp).background(LucarneColors.Live, CircleShape)); Texte("${hhmm(p.start)} – ${hhmm(p.stop)}", taille = 12, couleur = Brume) }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Les matchs, du direct aux prochains jours ; un appui donne les chaînes. */
@Composable
private fun Sport(repo: Repository, catalog: Repository.Catalog, a: Actions) {
    var genre by rememberSaveable { mutableStateOf("ALL") }
    val t = heure()
    val cartes by produceState<List<SportBoard.Card>?>(null, catalog, t / 60) {
        val hub = repo.sportHub ?: run { value = emptyList(); return@produceState }
        if (value == null) launch(Dispatchers.IO) { runCatching { hub.refresh() } }
        value = withContext(Dispatchers.Default) { runCatching { SportBoard.build(hub.known(), catalog.sportChannels, { g -> repo.sportEpgKnown(g.epgVariant.id)?.second }, t, t + 86_400, t + 2 * 86_400, "", null, byName = { catalog.sportByName[it] }).cards
            .filter { it.liveAt(t) || !it.ev.finished && it.start > t && it.start < t + 8 * 86_400 }.sortedWith(compareBy({ if (it.liveAt(t)) 0 else 1 }, { it.start }, { SportBoard.compRank(it.comp) })) }.getOrDefault(emptyList()) }
    }
    val feuille = LocalFeuille.current; val scope = rememberCoroutineScope(); val rappels = rememberReminders(repo); val droit = demandeNotifications()
    val l = cartes
    if (l == null) { Attente(Modifier.fillMaxSize()); return }
    val genres = remember(l) { SportPicks.KINDS.filter { k -> l.any { it.kind == k } } }
    val vus = remember(l, genre) { l.filter { genre == "ALL" || it.kind.name == genre } }
    val groupes = remember(vus, t / 3600) { vus.groupBy { c -> if (c.liveAt(t)) "En direct" else jourNom(c.start) } }
    LazyVerticalGrid(GridCells.Adaptive(300.dp), contentPadding = PaddingValues(start = marge(), end = marge(), top = 4.dp, bottom = 24.dp + basEcran()), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (genres.size > 1) item(span = { GridItemSpan(maxLineSpan) }) { LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { item { Pastille("Tous", genre == "ALL") { genre = "ALL" } }; items(genres) { k -> Pastille(SportPicks.chip(k), genre == k.name) { genre = k.name } } } }
        if (vus.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { Vide("Pas de match prévu", "Rien d'annoncé dans les prochains jours.") }
        for ((jour, cs) in groupes) {
            item(key = "j-$jour", span = { GridItemSpan(maxLineSpan) }) { Texte(jour, Modifier.padding(top = 10.dp), taille = 21, titre = true) }
            items(cs, key = { it.key }) { c ->
                Column(Modifier.fillMaxWidth().touche(c.title) {
                    val g = c.sure ?: c.channels.firstOrNull()
                    feuille.spec = MenuSpec(c.title, listOf(c.comp, "${dateFr(c.start)} ${hhmm(c.start)}", c.bcLabel).filter { it.isNotBlank() }.joinToString(" · "), buildList {
                        for (x in (listOfNotNull(c.sure) + c.channels).distinctBy { it.key }.take(10)) add(MenuAction(x.title, if (x === c.sure) "Diffuse ce match" else "Chaîne possible") { a.chaine(x.primary.id) })
                        if (!c.liveAt(t) && g != null) { val e = c.entry ?: EpgEntry(c.title, "", c.start, c.stop); val r = reminderFor(repo, g.primary.id, e); addAll(reminderActions(repo, scope, r, rappels.covering(r)).map { m -> MenuAction(m.label, m.secondary) { droit(); m.run() } }) }
                        if (isEmpty()) add(MenuAction("Fermer", "Aucune chaîne connue pour ce match") {})
                    })
                }.background(LucarneColors.Card.copy(alpha = 0.72f), RoundedCornerShape(18.dp)).border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(18.dp)).padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Row { Texte(c.comp, Modifier.weight(1f), taille = 12, couleur = Brume); Texte(if (c.liveAt(t)) c.ev.clock ?: "En direct" else hhmm(c.start), taille = 12, gras = FontWeight.Bold, couleur = if (c.liveAt(t)) LucarneColors.Live else Brume) }
                    if (c.home != null && c.away != null) for ((n, u, s) in listOf(Triple(c.home, c.homeCrest, c.ev.scoreHome), Triple(c.away, c.awayCrest, c.ev.scoreAway))) Row(verticalAlignment = Alignment.CenterVertically) { Blason(u, n, 28.dp); Spacer(Modifier.width(10.dp)); Texte(n, Modifier.weight(1f), taille = 16, gras = FontWeight.SemiBold); if (s != null && (c.liveAt(t) || c.ev.finished)) Texte("$s", taille = 19, gras = FontWeight.Black) }
                    else Texte(c.title, taille = 16, gras = FontWeight.SemiBold, lignes = 2)
                    if (c.bcLabel.isNotBlank()) Texte(c.bcLabel, taille = 12, couleur = Brume)
                }
            }
        }
    }
}

fun jourNom(sec: Long): String {
    val z = java.time.ZoneId.systemDefault(); val j = java.time.Instant.ofEpochSecond(sec).atZone(z).toLocalDate(); val d = java.time.temporal.ChronoUnit.DAYS.between(java.time.LocalDate.now(), j)
    return when (d) { 0L -> "Aujourd'hui"; 1L -> "Demain"; else -> j.format(java.time.format.DateTimeFormatter.ofPattern("EEEE d MMMM", java.util.Locale.FRENCH)).replaceFirstChar { it.uppercase() } }
}
