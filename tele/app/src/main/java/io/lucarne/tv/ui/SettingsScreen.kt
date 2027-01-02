package io.lucarne.tv.ui

import androidx.compose.foundation.gestures.scrollBy
import kotlinx.coroutines.flow.first
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import io.lucarne.tv.data.Repository
import kotlinx.coroutines.launch

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun SettingsScreen(repo: Repository, catalog: Repository.Catalog, onAddProfile: () -> Unit, onSwitchProfile: () -> Unit, onLogout: () -> Unit, onQuiRegarde: () -> Unit = {}) {
    val useTs by repo.prefs.useTs.collectAsState(initial = false)
    val preview by repo.prefs.preview.collectAsState(initial = !repo.prefs.lightDevice)
    val livePause by repo.prefs.livePause.collectAsState(initial = true)
    val liveAuto by repo.prefs.liveAutoQuality.collectAsState(initial = true)
    val autoSkip by repo.prefs.autoSkip.collectAsState(initial = false)
    val adult by repo.prefs.showAdult.collectAsState(initial = false)
    val autoNext by repo.prefs.autoNext.collectAsState(initial = true)
    val zapFavs by repo.prefs.zapFavs.collectAsState(initial = false)
    val audioLang by repo.prefs.audioLang.collectAsState(initial = "fr")
    val subLang by repo.prefs.subLang.collectAsState(initial = "off")
    val showHidden by repo.prefs.showHidden.collectAsState(initial = false)
    val hidden by repo.prefs.hiddenCats.collectAsState(initial = emptySet())
    val aspect by repo.prefs.aspect.collectAsState(initial = 0)
    val margin by repo.prefs.screenMargin.collectAsState(initial = 0)
    val homeLayout by repo.prefs.homeLayout.collectAsState(initial = 0)
    val homeRows by repo.prefs.homeRows.collectAsState(initial = io.lucarne.tv.data.HomeRows.DEFAULT)
    val rowsMenu = LocalActionMenu.current
    // une ligne par rangée : le focus la suit quand elle change de place (sinon il se perdait après un déplacement)
    val rowReqs = remember { HashMap<String, androidx.compose.ui.focus.FocusRequester>() }
    val rowScope = rememberCoroutineScope()
    var focusedRow by remember { mutableStateOf<String?>(null) }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    // la ligne peut être remontée hors de l'écran (« Mettre en premier », « Rétablir ») : la liste défile vers le haut jusqu'à elle
    // on attend que le nouvel ordre soit enregistré et affiché (sinon la ligne bougeait après avoir reçu le focus)
    fun focusRow(code: String, expect: String) { rowScope.launch {
        kotlinx.coroutines.withTimeoutOrNull(1500) { repo.prefs.homeRows.first { it == expect } }
        kotlinx.coroutines.delay(120)
        repeat(24) {
            if (focusedRow == code) return@launch
            val shown = listState.layoutInfo.visibleItemsInfo.any { it.key == "rang-$code" }
            if (shown) runCatching { rowReqs[code]!!.requestFocus() } else listState.scrollBy(-220f)
            kotlinx.coroutines.delay(60)
        }
    } }
    val reminders by repo.prefs.reminders.collectAsState(initial = emptyList())
    val remReqs = remember { mutableMapOf<String, androidx.compose.ui.focus.FocusRequester>() }
    val firstPlayReq = remember { androidx.compose.ui.focus.FocusRequester() }
    val account by repo.prefs.account.collectAsState(initial = null)
    val accounts by repo.prefs.accounts.collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    val freshInfo by repo.userInfo.collectAsState()
    val u = freshInfo ?: catalog.userInfo
    // identifiant et serveur masqués (« dupo••• ») : une capture des Réglages ne montre rien de sensible ; le mot de passe n'est jamais affiché
    var reveal by remember { mutableStateOf(false) }
    var delAsk by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(delAsk) { if (delAsk != null) { kotlinx.coroutines.delay(5_000); delAsk = null } }
    fun id(s: String) = if (reveal) s else maskSecret(s)
    fun host(s: String) = if (reveal) s else maskHost(s)
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val backup = remember { io.lucarne.tv.data.PrefsBackup(ctx.applicationContext, repo.prefs) }
    var backupNote by remember { mutableStateOf<String?>(null) }
    var sending by remember { mutableStateOf(false) }
    var receiving by remember { mutableStateOf(false) }
    if (sending) SendPrefsDialog(repo.prefs) { sending = false }
    if (receiving) ReceivePrefsDialog(repo.prefs, onDone = { receiving = false; backupNote = it }) { receiving = false }
    var backups by remember { mutableStateOf(backup.list()) }
    val googleApp = ctx.applicationContext as? io.lucarne.tv.LucarneApp; var google by remember { mutableStateOf(false) }
    val googleEtat = if (googleApp?.google?.google?.possible == true) googleApp.google.etat.collectAsState().value else null
    if (google) GoogleDialog(googleApp?.google, null, { google = false }) { google = false }
    val phone = remember { (ctx.applicationContext as? io.lucarne.tv.LucarneApp)?.phone ?: io.lucarne.tv.data.PhoneLink(ctx, repo.prefs) }
    val phoneState by phone.state.collectAsState()
    var pairing by remember { mutableStateOf(false) }
    if (pairing) PhonePairDialog(phone) { pairing = false }
    var sportKey by remember { mutableStateOf(false) }
    var sportKeySet by remember { mutableStateOf(io.lucarne.tv.data.SportKey.get(ctx) != null) }
    if (sportKey) SportKeyDialog(onDone = { sportKey = false; sportKeySet = io.lucarne.tv.data.SportKey.get(ctx) != null; backupNote = it }) { sportKey = false }
    var tmdbKey by remember { mutableStateOf(false) }
    var tmdbCustom by remember { mutableStateOf(io.lucarne.tv.data.TmdbKey.custom(ctx)) }
    var subsKey by remember { mutableStateOf(false) }
    var subsSet by remember { mutableStateOf(io.lucarne.tv.data.SubsKey.get(ctx) != null) }
    if (subsKey) SubsKeyDialog(onDone = { subsKey = false; subsSet = io.lucarne.tv.data.SubsKey.get(ctx) != null }) { subsKey = false }
    val updates = remember { (ctx.applicationContext as? io.lucarne.tv.LucarneApp)?.updates }
    val upState by (updates?.state ?: remember { kotlinx.coroutines.flow.MutableStateFlow<io.lucarne.tv.data.Updates.State>(io.lucarne.tv.data.Updates.State.None) }).collectAsState()
    if (tmdbKey) TmdbKeyDialog(repo, onDone = { tmdbKey = false; tmdbCustom = io.lucarne.tv.data.TmdbKey.custom(ctx); backupNote = it }) { tmdbKey = false }
    // Fire OS (Android 7) : écrire dans Téléchargements demande l'autorisation de stockage
    val storagePerm = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions()) {
        scope.launch { val r = backup.export(); backupNote = if (r.isEmpty()) "Export impossible" else "Exporté : " + (r.firstOrNull { it.startsWith("Télé") } ?: r.first()) }
    }

    val personnes by repo.prefs.personnes.collectAsState(initial = emptyList()); val personne by repo.prefs.personne.collectAsState(initial = io.lucarne.tv.data.Personne.PRINCIPAL)
    val masques by io.lucarne.tv.data.Menu.caches.collectAsState()
    var fiche by remember { mutableStateOf<Pair<io.lucarne.tv.data.Personne?, Boolean>?>(null) }   // profil à modifier (null : à créer)
    fiche?.let { (p, _) -> PersonneDialog(p, { fiche = null }) { n, e -> fiche = null; scope.launch { repo.prefs.garderPersonne(p?.copy(nom = n, enfant = e) ?: io.lucarne.tv.data.Personne.neuve(personnes, n, e)) } } }
    var aCode by remember(fiche == null) { mutableStateOf(!UiMode.preview && io.lucarne.tv.data.CodeParental.actif(ctx)) }
    var garde by remember { mutableStateOf<(() -> Unit)?>(null) }   // ce qui attend le code
    garde?.let { f -> CodeDialog("Code parental", onClose = { garde = null }) { garde = null; f() } }
    var nouveau by remember { mutableStateOf(false) }; if (nouveau) CodeDialog("Nouveau code parental", creer = true, onClose = { nouveau = false }) { nouveau = false; aCode = true }
    fun avecCode(f: () -> Unit) { if (aCode) garde = f else f() }

    var cat by rememberSaveable { mutableIntStateOf(0) }
    val catReqs = remember { List(7) { androidx.compose.ui.focus.FocusRequester() } }
    val firstReqs = remember { List(7) { androidx.compose.ui.focus.FocusRequester() } }   // 1re ligne de chaque détail (Droite depuis la catégorie)
    // Aide : les touches de la télécommande ont leur propre écran, en grand ; Réglages ne garde que les réglages
    var help by rememberSaveable { mutableStateOf(false) }
    var backFromHelp by remember { mutableStateOf(false) }
    if (help) { HelpScreen { help = false; backFromHelp = true }; return }
    var status by rememberSaveable { mutableStateOf(false) }
    val statusReq = remember { androidx.compose.ui.focus.FocusRequester() }
    var backFromStatus by remember { mutableStateOf(false) }
    LaunchedEffect(backFromStatus) { if (backFromStatus) { kotlinx.coroutines.delay(60); runCatching { statusReq.requestFocus() }; backFromStatus = false } }
    if (status) { StatusScreen(repo, catalog) { status = false; backFromStatus = true }; return }
    val helpReq = remember { androidx.compose.ui.focus.FocusRequester() }
    // retour de l'Aide : le focus revient sur la ligne « Aide » (jamais dans le vide)
    LaunchedEffect(backFromHelp) { if (backFromHelp) { cat = 6; kotlinx.coroutines.delay(120); runCatching { helpReq.requestFocus() }.onFailure { runCatching { catReqs[6].requestFocus() } }; backFromHelp = false } }

    LaunchedEffect(cat) { listState.scrollToItem(0) }
    val cats = listOf("Profil et serveurs", "Lecture", "Accueil", "Affichage", "Contenus", "Sauvegarde", "Aide")
    // Droite depuis le rail : toujours la catégorie courante (sinon le focus tombait sur la ligne la plus proche, ex. « Se déconnecter »)
    val backNavS = LocalBackNav.current
    val catSafe = remember { SafeFocus() }
    DisposableEffect(Unit) { backNavS.downFocus = catSafe; onDispose { if (backNavS.downFocus === catSafe) backNavS.downFocus = null } }
    var detailFocus by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxSize()) {
        Column(Modifier.width(240.dp).padding(top = 6.dp).onPreviewKeyEvent { e ->
            if (e.key == androidx.compose.ui.input.key.Key.DirectionRight) {
                if (e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown) {
                    val first = when (cat) { 0 -> statusReq; 1 -> firstPlayReq; 2 -> rowReqs[io.lucarne.tv.data.HomeRows.parse(homeRows).firstOrNull()?.row?.code]; 6 -> helpReq; else -> firstReqs[cat] }
                    rowScope.launch { listState.scrollToItem(0); kotlinx.coroutines.delay(60); runCatching { first?.requestFocus() } }
                }
                true
            } else false
        }, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            cats.forEachIndexed { i, name ->
                ListRow(name, selected = i == cat && !detailFocus, modifier = (if (i == cat) Modifier.safeFocus(catSafe) else Modifier).focusRequester(catReqs[i]).onFocusChanged { if (it.isFocused) cat = i }) { cat = i }
            }
        }
        Spacer(Modifier.width(24.dp))
        val rowList = remember(homeRows) { io.lucarne.tv.data.HomeRows.parse(homeRows) }   // une seule analyse par changement
        LazyColumn(Modifier.weight(1f).padding(bottom = SafeV).background(Color.White.copy(alpha = 0.045f), androidx.compose.foundation.shape.RoundedCornerShape(20.dp)).onFocusChanged { detailFocus = it.hasFocus }.onPreviewKeyEvent { e ->
            // Gauche depuis le détail : retour à la catégorie courante (sinon le focus filait vers le rail)
            if (e.key == androidx.compose.ui.input.key.Key.DirectionLeft) {
                if (e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown) runCatching { catReqs[cat].requestFocus() }
                true
            } else false
        }, state = listState, verticalArrangement = Arrangement.spacedBy(4.dp), contentPadding = PaddingValues(vertical = 12.dp, horizontal = 12.dp)) {
            if (cat == 6) item { ListRow("Aide : touches de la télécommande", secondary = "Direct, films et séries, listes, guide",
                modifier = Modifier.focusRequester(helpReq)) { help = true } }
            if (cat == 0) item { ListRow("État du service", secondary = "Internet, serveur du fournisseur, abonnement, connexions en cours",
                modifier = Modifier.focusRequester(statusReq)) { status = true } }
            if (cat == 0) {
            item { Spacer(Modifier.height(10.dp)); SetTitle("Serveur en service", Modifier.padding(start = 14.dp)); Spacer(Modifier.height(6.dp)) }
            item { Info("Profil", account?.label?.let(::id) ?: "—") }
            item { Info("Serveur", account?.host?.let(::host) ?: "—") }
            item { ListRow(if (reveal) "Masquer l'identifiant et le serveur" else "Afficher l'identifiant et le serveur", secondary = "Le mot de passe n'est jamais affiché") { reveal = !reveal } }
            item { Info("Statut", when (u?.status?.lowercase()) { "active" -> "Actif"; "expired" -> "Expiré"; "banned" -> "Suspendu"; "disabled" -> "Désactivé"; null -> "—"; else -> u.status }) }
            item { Info("Expiration", u?.expDate?.let { dateFr(it) } ?: "—") }
            item { Info("Connexions", "${u?.activeConnections ?: "?"} / ${u?.maxConnections ?: "?"}") }
            item { Info("Catalogue", "${fmtCount(catalog.liveGroups.size)} chaînes · ${fmtCount(catalog.vodGroups.size)} films · ${fmtCount(catalog.seriesGroups.size)} séries") }

            item { Spacer(Modifier.height(14.dp)); SetTitle("Mes serveurs IPTV", Modifier.padding(start = 14.dp)); Spacer(Modifier.height(6.dp)) }
            items(accounts, key = { it.key }) { a ->
                val active = a.key == account?.key
                // suppression en deux temps (un appui long par mégarde ne doit pas effacer un profil) : 2e appui long dans les 5 s
                val sure = delAsk == a.key
                ListRow((if (active) "● " else "") + id(a.label), secondary = if (sure) "Appui long encore pour SUPPRIMER ce serveur" else "${host(a.host)}  ·  appui long : supprimer", selected = active,
                    onLongClick = { if (sure) { delAsk = null; scope.launch { repo.prefs.removeAccount(a); if (active) onSwitchProfile() } } else delAsk = a.key }) {
                    if (!active) scope.launch { repo.prefs.switchAccount(a); onSwitchProfile() }
                }
            }
            item { ListRow("+ Ajouter un serveur", secondary = "Xtream ou M3U, autant que tu veux") { avecCode(onAddProfile) } }
            googleEtat?.let { g ->
                item { Spacer(Modifier.height(14.dp)); SetTitle("Compte Google", Modifier.padding(start = 14.dp)); Spacer(Modifier.height(6.dp)) }
                if (!g.relie) item { ListRow("Relier mon compte Google", secondary = "Tes comptes, tes clés, tes favoris et tes reprises te suivent sur tous tes appareils") { avecCode { google = true } } }
                else { item { ListRow(g.adresse ?: "Compte Google relié", secondary = GoogleModele.detail(g) + (if (g.code) "  ·  OK : taper le code" else "  ·  OK : mettre à jour")) { if (g.code) avecCode { google = true } else googleApp?.scope?.launch { googleApp.google.synchroniser() } } }
                    item { var vu by remember { mutableStateOf(false) }; ListRow(if (vu) "Code Lucarne : " + (googleApp?.google?.google?.coffret?.let { io.lucarne.tv.data.Coffret.lisible(it.code) } ?: "aucun") else "Voir mon code Lucarne", secondary = "À taper sur un nouvel appareil, après la connexion à Google") { if (vu) vu = false else avecCode { vu = true } } }
                    item { ListRow("Ne plus relier", secondary = "Cet appareil garde tout, mais ne suit plus les autres") { avecCode { rowsMenu(MenuSpec("Ne plus relier Google", "Cet appareil garde ce qu'il a.", listOf(MenuAction("Ne plus relier cet appareil") { googleApp?.scope?.launch { googleApp.google.oublier(false) } },
                        MenuAction("Ne plus relier, et effacer ce que Google garde") { googleApp?.scope?.launch { googleApp.google.oublier(true) } }, MenuAction("Annuler") {}))) } } } }
            }

            item { Spacer(Modifier.height(14.dp)); SetTitle("Profils : qui regarde", Modifier.padding(start = 14.dp)); Spacer(Modifier.height(6.dp)) }
            items(personnes, key = { "qui:" + it.id }) { p ->
                val ici = p.id == personne.id; val req = remember { androidx.compose.ui.focus.FocusRequester() }
                ListRow(p.nom + if (ici) "  ·  en ce moment" else "", secondary = (if (p.enfant) "Enfant : catégories jeunesse seulement" else "Ses favoris, ses reprises, ses menus") + "  ·  OK : options", leading = { PastillePersonne(p, 34.dp) }, modifier = Modifier.focusRequester(req)) {
                    rowsMenu(MenuSpec(p.nom, null, listOfNotNull(
                        if (!ici) MenuAction("Passer sur ce profil") { if (demandeCode(ctx, personnes, p)) garde = { scope.launch { repo.prefs.choisirPersonne(p.id); onSwitchProfile() } } else scope.launch { repo.prefs.choisirPersonne(p.id); onSwitchProfile() } } else null,
                        MenuAction("Modifier") { avecCode { fiche = p to true } },
                        if (p.id.isNotEmpty()) MenuAction("Supprimer ce profil", "Ses favoris et ses reprises sont effacés") { avecCode { scope.launch { repo.prefs.retirerPersonne(p.id); if (ici) onSwitchProfile() } } } else null), back = req))
                }
            }
            if (personnes.size < io.lucarne.tv.data.Personne.MAX) item { ListRow("+ Ajouter un profil", secondary = "Chacun ses favoris et ses reprises, sur les mêmes serveurs") { avecCode { fiche = null to true } } }
            if (personnes.size > 1) item { ListRow("Changer de profil", secondary = "Ouvre « Qui regarde ? »") { onQuiRegarde() } }

            item { Spacer(Modifier.height(14.dp)); SetTitle("Mes rappels", Modifier.padding(start = 14.dp)); Spacer(Modifier.height(6.dp)) }
            if (reminders.isEmpty()) item { Info("Rappels", "aucun · appui long sur une émission") }
            items(reminders, key = { "rappel:" + it.key }) { r ->
                val req = remember { androidx.compose.ui.focus.FocusRequester() }
                DisposableEffect(r.key) { remReqs[r.key] = req; onDispose { remReqs.remove(r.key) } }
                val quand = if (r.repeat > 0) "🔁 ${repeatLabel(r).replaceFirstChar { it.uppercase() }} vers ${hhmm(r.start)}" else "🔔 ${dateFr(r.start)} à ${hhmm(r.start)}"
                ListRow("$quand · ${r.channel}", secondary = "${r.title} · OK : retirer", modifier = Modifier.focusRequester(req)) {
                    // la ligne disparaît : le focus passe au rappel suivant (ou précédent, ou à « Lecture »), jamais dans le vide
                    val i = reminders.indexOfFirst { it.key == r.key }
                    val next = (reminders.getOrNull(i + 1) ?: reminders.getOrNull(i - 1))?.let { remReqs[it.key] } ?: statusReq
                    scope.launch { repo.prefs.removeReminder(r); kotlinx.coroutines.delay(120); runCatching { next.requestFocus() } }
                }
            }

            }

            if (cat == 1) {
            item { Spacer(Modifier.height(14.dp)); SetTitle("Lecture", Modifier.padding(start = 14.dp)); Spacer(Modifier.height(6.dp)) }
            item { ListRow("Format des flux direct : ${if (useTs) "MPEG-TS" else "HLS (m3u8)"}", secondary = "Passe en MPEG-TS si certaines chaînes refusent de démarrer", modifier = Modifier.focusRequester(firstPlayReq)) { scope.launch { repo.prefs.setUseTs(!useTs) } } }
            // langues préférées : version d'un film lancée par défaut, piste d'un flux MULTI
            item {
                val names = mapOf("fr" to "Français", "en" to "Anglais", "orig" to "Version originale")
                ListRow("Langue audio préférée : ${names[audioLang] ?: "Français"}", secondary = "Choisit la version d'un film (VF, VOSTFR, MULTI…) et la piste audio d'un flux MULTI") {
                    scope.launch { repo.prefs.setAudioLang(when (audioLang) { "fr" -> "orig"; "orig" -> "en"; else -> "fr" }) }
                }
            }
            item {
                val names = mapOf("off" to "Aucun", "fr" to "Français", "en" to "Anglais", "auto" to "Auto (ceux du film)")
                ListRow("Sous-titres préférés : ${names[subLang] ?: "Aucun"}", secondary = "Avec l'audio en version originale et des sous-titres français, la VOSTFR passe en premier") {
                    scope.launch { repo.prefs.setSubLang(when (subLang) { "off" -> "fr"; "fr" -> "en"; "en" -> "auto"; else -> "off" }) }
                }
            }
            item { ListRow("Flèches et bandeau des chaînes : ${if (zapFavs) "mes favoris seulement" else "toute la catégorie"}",
                secondary = "En direct, Gauche / Droite et Bas ne parcourent que tes chaînes favorites") { scope.launch { repo.prefs.setZapFavs(!zapFavs) } } }
            item { ListRow("Pause et différé du direct : ${if (livePause) "activés" else "désactivés"}", secondary = "Garde le direct sur l'appareil pour mettre en pause et revenir en arrière") { scope.launch { repo.prefs.setLivePause(!livePause) } } }
            item { ListRow("Qualité automatique du direct : ${if (liveAuto) "activée" else "désactivée"}", secondary = "Passe en HD ou SD si le réseau faiblit, puis remonte") { scope.launch { repo.prefs.setLiveAutoQuality(!liveAuto) } } }
            item {
                var qOrder by remember { mutableStateOf(io.lucarne.tv.data.QualityOrder.mode(ctx)) }
                val screen4k = remember { io.lucarne.tv.data.QualityOrder.display4k(ctx) }
                val names = listOf("Auto (${if (screen4k) "écran 4K : 4K d'abord" else "FHD d'abord"})", "FHD d'abord", "4K d'abord", "Économique (la plus légère, en Direct)")
                ListRow("Qualité préférée des versions : ${names[qOrder.coerceIn(0, 3)]}", secondary = "Choisit la version lancée par défaut ; pris en compte au prochain lancement de Lucarne") {
                    qOrder = (qOrder + 1) % 4; io.lucarne.tv.data.QualityOrder.setMode(ctx, qOrder)
                }
            }
            if (!io.lucarne.tv.BuildConfig.LIGHT) item {
                var hz by remember { mutableStateOf(RefreshMatch.enabled(ctx)) }
                ListRow("Fréquence de l'écran accordée à la vidéo : ${if (hz) "oui" else "non"}", secondary = "Mouvements plus fluides (50 Hz pour le direct, 24 Hz pour un film) ; court écran noir au lancement de la lecture") {
                    hz = !hz; RefreshMatch.setEnabled(ctx, hz)
                }
            }
            item {
                var direct by remember { mutableStateOf(io.lucarne.tv.data.Boitier.sonDirect(ctx)) }
                ListRow("Son Dolby et DTS : ${if (direct) "envoyé tel quel" else "décodé par Lucarne"}", secondary = if (direct) "Pour une barre de son ou un ampli compatible. Pas de son ? Reviens à « décodé par Lucarne »" else "Marche partout. Envoyé tel quel, il garde le Dolby pour une barre de son ou un ampli") {
                    direct = !direct; io.lucarne.tv.data.Boitier.setSonDirect(ctx, direct)
                }
            }
            item { ListRow("Aperçu vidéo dans l'onglet Direct : ${if (preview) "activé" else "désactivé"}", secondary = "Désactive-le si l'appareil manque de souffle") { scope.launch { repo.prefs.setPreview(!preview) } } }
            item { ListRow("Passer les génériques tout seul : ${if (autoSkip) "oui" else "non"}", secondary = "Résumé et générique de début, quand ils sont connus") { scope.launch { repo.prefs.setAutoSkip(!autoSkip) } } }
            item { ListRow("Épisode suivant automatique : ${if (autoNext) "oui" else "non"}") { scope.launch { repo.prefs.setAutoNext(!autoNext) } } }
            }
            if (cat == 3) {
            item { ListRow("Accueil : ${listOf("bandeau réduit", "affiches réduites", "comme avant")[homeLayout.coerceIn(0, 2)]}", modifier = Modifier.focusRequester(firstReqs[3]), secondary = "Change la place du grand bandeau et des rangées de l'accueil") { scope.launch { repo.prefs.setHomeLayout((homeLayout + 1) % 3) } } }
            item { ListRow("Format d'image : ${listOf("Ajusté", "Zoom", "Étiré")[aspect.coerceIn(0, 2)]}", secondary = "Modifiable aussi pendant la lecture (bouton menu)") { scope.launch { repo.prefs.setAspect((aspect + 1) % 3) } } }
            item { ListRow("Marge d'écran : ${listOf("aucune", "2 %", "3 %", "4 %", "5 %")[margin.coerceIn(0, 4)]}", secondary = "Si ta télé coupe les bords de l'image : réduit l'interface et la vidéo, avec de fines bandes noires") { scope.launch { repo.prefs.setScreenMargin((margin + 1) % 5) } } }
            item { ListRow("Catégories adultes : ${if (adult) "affichées" else "cachées"}", secondary = "Cachées partout : Direct, Films, Séries, recherche et accueil") { if (adult) scope.launch { repo.prefs.setShowAdult(false) } else avecCode { scope.launch { repo.prefs.setShowAdult(true) } } } }
            item { ListRow("Code parental : ${if (aCode) "activé" else "désactivé"}", secondary = if (aCode && personnes.any { it.enfant }) "Nécessaire tant qu'un profil enfant existe" else "Quatre chiffres demandés pour les catégories adultes, les comptes et quitter un profil enfant") {
                if (!aCode) nouveau = true else if (personnes.none { it.enfant }) garde = { io.lucarne.tv.data.CodeParental.poser(ctx, null); aCode = false } } }
            item { ListRow("Catégories masquées (${hidden.size}) : ${if (showHidden) "affichées" else "cachées"}", secondary = "Appui long sur OK sur une catégorie pour la masquer") { scope.launch { repo.prefs.setShowHidden(!showHidden) } } }
            if (hidden.isNotEmpty()) item { ListRow("Réafficher toutes les catégories masquées", secondary = "Direct, Films et Séries") { scope.launch { repo.prefs.clearHiddenCats(); repo.prefs.setShowHidden(false) } } }
            item { Spacer(Modifier.height(14.dp)); SetTitle("Menus affichés", Modifier.padding(start = 14.dp)); Spacer(Modifier.height(6.dp)) }
            items(io.lucarne.tv.data.Menu.entries, key = { "menu:" + it.name }) { m -> val vu = m !in masques
                ListRow("${m.nom} : ${if (vu) "affiché" else "masqué"}", secondary = m.detail) { io.lucarne.tv.data.Menu.cacher(ctx, m, vu) } }

            }
            if (cat == 2) {
            item { Spacer(Modifier.height(14.dp)); SetTitle("Rangées de l'accueil", Modifier.padding(start = 14.dp)); Spacer(Modifier.height(6.dp)) }
            rowList.forEachIndexed { i, e ->
                item(key = "rang-" + e.row.code) {
                    val me = rowReqs.getOrPut(e.row.code) { androidx.compose.ui.focus.FocusRequester() }
                    fun save(l: List<io.lucarne.tv.data.HomeRows.Entry>) { val v = io.lucarne.tv.data.HomeRows.encode(l); scope.launch { repo.prefs.setHomeRows(v) }; focusRow(e.row.code, v) }
                    ListRow("${i + 1}.  ${e.row.label}", secondary = (if (e.shown) "Affichée" else "Masquée") + "  ·  OK : déplacer, masquer",
                        modifier = Modifier.focusRequester(me).onFocusChanged { if (it.isFocused) focusedRow = e.row.code else if (focusedRow == e.row.code) focusedRow = null }) {
                        rowsMenu(MenuSpec(e.row.label, if (e.shown) "Rangée n° ${i + 1} de l'accueil" else "Rangée masquée", listOfNotNull(
                            MenuAction(if (e.shown) "Masquer cette rangée" else "Afficher cette rangée") { save(io.lucarne.tv.data.HomeRows.toggle(rowList, e.row)) },
                            if (i > 0) MenuAction("Mettre en premier") { save(io.lucarne.tv.data.HomeRows.first(rowList, e.row)) } else null,
                            if (i > 0) MenuAction("Monter d'un cran") { save(io.lucarne.tv.data.HomeRows.move(rowList, e.row, -1)) } else null,
                            if (i < rowList.lastIndex) MenuAction("Descendre d'un cran") { save(io.lucarne.tv.data.HomeRows.move(rowList, e.row, 1)) } else null,
                        ), back = me))
                    }
                }
            }
            if (homeRows != io.lucarne.tv.data.HomeRows.DEFAULT) item { ListRow("Rétablir l'ordre d'origine des rangées") {
                scope.launch { repo.prefs.setHomeRows(io.lucarne.tv.data.HomeRows.DEFAULT) }; focusRow(io.lucarne.tv.data.HomeRows.DEFAULT.substringBefore(','), io.lucarne.tv.data.HomeRows.DEFAULT) } }
            }
            if (cat == 4) {
            item { Spacer(Modifier.height(14.dp)); SetTitle("Sport", Modifier.padding(start = 14.dp)); Spacer(Modifier.height(6.dp)) }
            item { ListRow("Clé football-data.org : ${if (sportKeySet) "enregistrée" else if (io.lucarne.tv.BuildConfig.FOOTBALLDATA_KEY.isNotBlank()) "intégrée à l'appli" else "non configurée"}",
                modifier = Modifier.focusRequester(firstReqs[4]), secondary = "Football européen sur 15 jours (facultatif : les autres sources continuent sans elle)") { sportKey = true } }
            item {
                var espnOn by remember { mutableStateOf(io.lucarne.tv.data.SportKey.espnOn(ctx)) }
                val hub = repo.sportHub
                val rows = remember(espnOn) { hub?.report().orEmpty() }
                Column {
                    rows.forEach { (src, st) ->
                        if (src == io.lucarne.tv.data.SportSource.ESPN)
                            ListRow("${src.label} : ${st.label}", secondary = "Dernier recours, non officiel · OK pour l'activer ou le désactiver") {
                                espnOn = !espnOn; io.lucarne.tv.data.SportKey.setEspn(ctx, espnOn) }
                        else Info(src.label, st.label + if (src == io.lucarne.tv.data.SportSource.API_SPORTS && hub != null) " · aujourd'hui : ${hub.apiSportsUsage()}" else "")
                    }
                }
            }
            // actualisation à la main du calendrier : la passe quotidienne existante, rien d'autre
            repo.sportHub?.let { hub ->
                item {
                    val forcing by hub.forcing.collectAsState()
                    var refusal by remember { mutableStateOf<String?>(null) }
                    LaunchedEffect(refusal) { if (refusal != null) { kotlinx.coroutines.delay(6_000); refusal = null } }
                    // heure de la dernière mise à jour du calendrier, relue quand une passe se termine
                    var stampAt by remember { mutableStateOf(0L) }
                    LaunchedEffect(forcing) { stampAt = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { hub.knownAt() } }   // lit le disque : hors du fil d'interface
                    val stamp = if (stampAt > 0) "Dernière mise à jour : " + java.text.SimpleDateFormat("HH:mm", java.util.Locale.FRANCE).format(java.util.Date(stampAt)) else "Pas encore mis à jour"
                    ListRow("Actualiser le calendrier maintenant",
                        secondary = if (forcing) "Mise à jour en cours…" else refusal ?: stamp,
                        modifier = if (forcing) Modifier.alpha(0.5f) else Modifier) {
                        if (!forcing) refusal = hub.forceRefresh()
                    }
                }
            }
            item { Spacer(Modifier.height(14.dp)); SetTitle("Fiches des films et séries (TMDB)", Modifier.padding(start = 14.dp)); Spacer(Modifier.height(6.dp)) }
            item { ListRow("Clé TMDB : ${if (tmdbCustom) "personnelle" else if (io.lucarne.tv.BuildConfig.TMDB_API_KEY.isNotBlank()) "intégrée à l'appli" else "absente"}",
                secondary = "Logos, images de fond, distribution, tendances. Facultatif : saisir une autre clé, la tester") { tmdbKey = true } }
            item { var ouvert by remember { mutableStateOf(false) }; val suivi = remember { (ctx.applicationContext as? io.lucarne.tv.LucarneApp)?.trakt }; var relie by remember { mutableStateOf(suivi?.trakt?.relie == true) }
                if (ouvert && suivi != null) TraktDialog(suivi) { ouvert = false; relie = suivi.trakt.relie }
                ListRow("Suivi Trakt : ${if (relie) "relié" else "non relié"}", secondary = "Facultatif : note ce que tu as vu, et reprend ce que tu as vu dans d'autres applis") { ouvert = true } }
            item { Spacer(Modifier.height(14.dp)); SetTitle("Sous-titres", Modifier.padding(start = 14.dp)); Spacer(Modifier.height(6.dp)) }
            item { ListRow("Clé OpenSubtitles : ${if (subsSet) "enregistrée" else "absente"}", secondary = "Pour chercher des sous-titres français pendant un film ou un épisode") { subsKey = true } }
            }
            if (cat == 5) {
            item { Spacer(Modifier.height(14.dp)); SetTitle("Avec ton téléphone", Modifier.padding(start = 14.dp)); Spacer(Modifier.height(6.dp)) }
            item { ListRow(if (phoneState.paired.isEmpty()) "Relier un téléphone" else "Relier un autre téléphone", modifier = Modifier.focusRequester(firstReqs[5]),
                secondary = "Reprises, favoris et épisodes vus partagés sur le même Wi-Fi, et le téléphone sert de télécommande. Jamais le compte.") { pairing = true } }
            items(phoneState.paired, key = { "tel:" + it.id }) { p ->
                ListRow(p.name, secondary = (if (p.lastSync > 0) "Dernier échange : ${dateFr(p.lastSync / 1000)} à ${hhmm(p.lastSync / 1000)}" else "Pas encore d'échange") + "  ·  OK : ne plus le relier") { phone.forget(p.id) }
            }

            item { Spacer(Modifier.height(14.dp)); SetTitle("Sauvegarde", Modifier.padding(start = 14.dp)); Spacer(Modifier.height(6.dp)) }
            item { Info("Copies auto", if (backups.isEmpty()) "aucune pour l'instant" else "${backups.size} · dernière le ${backups.first().name.removePrefix("prefs-").removeSuffix(".json").split("-").reversed().joinToString("/")}") }
            item { ListRow("Exporter mes préférences", secondary = "Reprises, favoris, vus, qualités, catégories masquées (sans le compte) → Téléchargements") {
                if (android.os.Build.VERSION.SDK_INT < 29) storagePerm.launch(arrayOf(android.Manifest.permission.WRITE_EXTERNAL_STORAGE, android.Manifest.permission.READ_EXTERNAL_STORAGE))
                else scope.launch { val r = backup.export(); backupNote = if (r.isEmpty()) "Export impossible" else "Exporté : " + (r.firstOrNull { it.startsWith("Télé") } ?: r.first()) }
            } }
            item { ListRow("Importer mes préférences", secondary = "Lit ${io.lucarne.tv.data.PrefsBackup.FILE} dans Téléchargements (l'état actuel est d'abord sauvegardé)") {
                scope.launch { val p = backup.import(); backups = backup.list(); backupNote = p?.let { "Importé depuis $it" } ?: "Aucun fichier ${io.lucarne.tv.data.PrefsBackup.FILE} trouvé" }
            } }
            item { ListRow("Envoyer vers un autre appareil", secondary = "Par le réseau local, avec un code à 4 chiffres (sans le compte)") { sending = true } }
            item { ListRow("Recevoir d'un autre appareil", secondary = "Reprend ses favoris, ses reprises et ses réglages") { receiving = true } }
            if (backups.isNotEmpty()) item { ListRow("Restaurer la dernière copie automatique", secondary = "Remplace les préférences actuelles par celles du ${backups.first().name.removePrefix("prefs-").removeSuffix(".json")}") {
                scope.launch { backupNote = if (backup.restoreLatest()) "Copie restaurée" else "Copie illisible" }
            } }
            backupNote?.let { n -> item { Text(n, fontSize = LucarneType.Caption, color = LucarneColors.Accent2, modifier = Modifier.padding(start = 14.dp, end = 12.dp, top = 4.dp, bottom = 4.dp)) } }

            }
            if (cat == 6) {
            item { Spacer(Modifier.height(14.dp)); SetTitle("À propos", Modifier.padding(start = 14.dp)); Spacer(Modifier.height(6.dp)) }
            item { Info("Version", "Lucarne ${io.lucarne.tv.BuildConfig.VERSION_NAME} (${io.lucarne.tv.BuildConfig.VERSION_CODE})") }
            if (io.lucarne.tv.data.Boitier.conseillee != io.lucarne.tv.BuildConfig.DEVICE) item { Info("Autre version conseillée", "Celle-ci est réglée pour ${io.lucarne.tv.data.Boitier.nom(io.lucarne.tv.BuildConfig.DEVICE)}. La version ${io.lucarne.tv.data.Boitier.nom(io.lucarne.tv.data.Boitier.conseillee)} convient mieux à cet appareil : cherche une mise à jour pour la recevoir.") }
            updates?.let { u ->
                item {
                    var asked by remember { mutableStateOf(false) }
                    when (val s = upState) {
                        is io.lucarne.tv.data.Updates.State.Available -> ListRow("Installer Lucarne ${s.v.name}", secondary = s.v.notes.ifBlank { "Télécharge la nouvelle version, puis Android demande ton accord" }) { scope.launch { u.install(s.v) } }
                        is io.lucarne.tv.data.Updates.State.Loading -> ListRow("Téléchargement de Lucarne ${s.v.name}…", secondary = "${s.percent} %") {}
                        is io.lucarne.tv.data.Updates.State.Failed -> ListRow("Réessayer la mise à jour ${s.v.name}", secondary = s.why) { scope.launch { u.install(s.v) } }
                        else -> ListRow("Chercher une mise à jour", secondary = if (asked) "Aucune nouvelle version trouvée" else "Sur la page GitHub du projet") { scope.launch { u.check(force = true); asked = true } }
                    }
                }
                item { var on by remember { mutableStateOf(u.enabled) }
                    ListRow("Prévenir des nouvelles versions : ${if (on) "oui" else "non"}", secondary = "Une demande par jour à GitHub, sans rien envoyer sur toi") { on = !on; u.enabled = on } }
            }
            item {
                val ctx = androidx.compose.ui.platform.LocalContext.current
                val m by androidx.compose.runtime.produceState(Mesures.resume()) { while (true) { kotlinx.coroutines.delay(2000); value = Mesures.resume() } }
                ListRow("Fluidité : $m", secondary = "Mesurée sur ce boîtier, OK pour repartir de zéro  ·  Compilation : ${io.lucarne.tv.data.Compilation.etat(ctx)}") { Mesures.remettre() }
            }
            item { Info("Catalogue", repo.catalogUpdatedAt.takeIf { it > 0 }?.let { "mis à jour le ${dateFr(it / 1000)} à ${hhmm(it / 1000)}" } ?: "—") }
            item { Info("Contenu", "${fmtCount(catalog.liveGroups.size)} chaînes · ${fmtCount(catalog.vodGroups.size)} films · ${fmtCount(catalog.seriesGroups.size)} séries") }
            // mention demandée par TMDB à toute appli qui utilise ses données
            item { Info("Données TMDB", "Logos, images, distribution et tendances viennent de TMDB (themoviedb.org). Lucarne utilise l'API TMDB sans être approuvée ni certifiée par TMDB.") }
            item { ListRow("Actualiser le catalogue maintenant", secondary = "Recharge chaînes, films, séries et guide depuis le serveur") { repo.reloadAsync() } }

            }
            if (cat == 0) {
            item { Spacer(Modifier.height(14.dp)); SetTitle("Compte", Modifier.padding(start = 14.dp)); Spacer(Modifier.height(6.dp)) }
            item { ListRow("Se déconnecter de ce profil", secondary = "Les favoris et reprises sont conservés") { scope.launch { repo.prefs.clearActiveAccount(); onLogout() } } }
            item { Spacer(Modifier.height(20.dp)); Text("Lucarne ${io.lucarne.tv.BuildConfig.VERSION_NAME}", fontSize = LucarneType.Caption, color = LucarneColors.Muted) }
            }
        }
    }
}

/** Écran « Aide » : quatre sections lisibles à 3 m (titres 20 sp, texte 16 sp), une touche par ligne. Retour : Réglages. */
@Composable
private fun HelpScreen(onBack: () -> Unit) {
    androidx.activity.compose.BackHandler { onBack() }
    val first = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(60); runCatching { first.requestFocus() } }
    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            LucarneButton("← Réglages", modifier = Modifier.focusRequester(first)) { onBack() }
            Spacer(Modifier.width(16.dp))
            Text("Aide : touches de la télécommande", fontSize = LucarneType.Body, color = LucarneColors.Muted)
        }
        Spacer(Modifier.height(18.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(40.dp)) {
            Column(Modifier.weight(1f)) {
                HelpSection("En direct", listOf(
                    "Gauche / Droite" to "montre la chaîne précédente / suivante ; OK pour y aller",
                    "Bas" to "bandeau de toutes les chaînes",
                    "Haut" to "qualité, langue ; depuis le début",
                    "OK" to "infos du programme",
                    "Pause" to "pause du direct (différé)",
                    "Retour" to "quitter"))
                HelpSection("Guide", listOf(
                    "OK sur un programme" to "fiche, direct ou replay ↺"))
            }
            Column(Modifier.weight(1f)) {
                HelpSection("Films et séries", listOf(
                    "OK" to "lecture / pause",
                    "Gauche / Droite" to "−10 s / +10 s",
                    "Avance / Retour rapide" to "±30 s",
                    "Bas" to "barre de progression",
                    "Haut" to "qualité, langue, sous-titres",
                    "Retour" to "quitter (position gardée)"))
                HelpSection("Listes", listOf(
                    "Appui long sur OK" to "options : favoris, masquer…",
                    "Doublons HD / FHD / 4K" to "regroupés ; qualité retenue"))
            }
        }
    }
}

@Composable private fun HelpSection(title: String, lines: List<Pair<String, String>>) {
    Column(Modifier.padding(bottom = 18.dp)) {
        Text(title, fontSize = LucarneType.Title, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, color = LucarneColors.Accent2)
        Spacer(Modifier.height(8.dp))
        for ((k, v) in lines) Row(Modifier.padding(vertical = 3.dp)) {
            Text(k, fontSize = LucarneType.BodyLarge, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium, modifier = Modifier.width(200.dp))
            Text(v, fontSize = LucarneType.BodyLarge, color = LucarneColors.Text.copy(alpha = 0.82f), lineHeight = 22.sp)
        }
    }
}

/** Titre de section des Réglages : majuscules espacées grises, comme l'Accueil et le Sport. */
@Composable private fun SetTitle(text: String, modifier: Modifier = Modifier) {
    Text(text.uppercase(), fontSize = LucarneType.Label, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, letterSpacing = 1.6.sp,
        color = LucarneColors.Muted, modifier = modifier)
}

@Composable private fun Info(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(start = 14.dp)) {
        Text(label, color = LucarneColors.Muted, fontSize = LucarneType.Caption, maxLines = 1, modifier = Modifier.width(120.dp))
        Text(value, fontSize = LucarneType.Caption, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
}

/** « dupont42 » → « dupo••• » (au moins 3 caractères cachés). */
fun maskSecret(s: String): String = if (s.length <= 3) "•••" else s.take(minOf(4, s.length - 3)) + "•••"
