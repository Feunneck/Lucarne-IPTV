package io.lucarne.tv.bureau

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.lucarne.tv.BuildConfig
import io.lucarne.tv.LucarneApp
import io.lucarne.tv.data.*
import io.lucarne.tv.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun Connexion(prefs: Prefs, repo: Repository, ajout: Boolean, onCancel: () -> Unit, onDone: () -> Unit) {
    var nom by rememberSaveable { mutableStateOf("") }; var hote by rememberSaveable { mutableStateOf("") }; var user by rememberSaveable { mutableStateOf("") }; var mdp by remember { mutableStateOf("") }
    var guide by rememberSaveable { mutableStateOf("") }; var occupe by remember { mutableStateOf(false) }; var erreur by remember { mutableStateOf<String?>(null) }; val scope = rememberCoroutineScope()
    var m3u by rememberSaveable { mutableStateOf(false) }; var tel by remember { mutableStateOf(false) }; var goo by remember { mutableStateOf(false) }; var mot by rememberSaveable { mutableStateOf<String?>(null) }; val ctx = LocalContext.current; BackHandler(tel || goo) { tel = false; goo = false }
    var serveur by rememberSaveable { mutableStateOf(ajout) }; var prenom by rememberSaveable { mutableStateOf("") }; var couleur by rememberSaveable { mutableStateOf(0) }
    LaunchedEffect(Unit) { if (!ajout) prefs.moi()?.let { prenom = it.nom; couleur = it.couleur; serveur = true } }
    fun entrer(c: Account) { occupe = true; scope.launch { runCatching { repo.testAccount(c) }.onSuccess { prefs.saveAccount(c); onDone() }.onFailure { erreur = it.message ?: "Connexion impossible" }; occupe = false } }
    fun lire(v: String) { val l = LoginLink.read(v); if (l == null) hote = v.trim() else { hote = l.first; user = l.second; mdp = l.third; m3u = false } }
    Column(Modifier.fillMaxSize().padding(top = 12.dp).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.widthIn(max = 460.dp).padding(vertical = 34.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            LucarneMark(Modifier.align(Alignment.CenterHorizontally), size = 104.dp)
            Texte(if (ajout) "Nouveau serveur" else "Lucarne", Modifier.fillMaxWidth(), taille = 40, titre = true, centre = true)
            Texte(if (!serveur) "Crée ton profil. Tu y rangeras tes serveurs IPTV, tes favoris et tes reprises." else if (ajout) "Il rejoint ceux que tu as déjà." else "Bonjour $prenom. Ajoute ton serveur IPTV, tu pourras en mettre d'autres dans les réglages.", Modifier.fillMaxWidth().padding(bottom = 10.dp), taille = 15, couleur = Brume, lignes = 3, centre = true)
            if (tel) { CodeIphone(prefs, repo, (ctx.applicationContext as? LucarneApp)?.phone, { tel = false }, { c -> tel = false; entrer(c) }) { tel = false; onDone() }; return@Column }
            val app = ctx.applicationContext as? LucarneApp
            if (goo) { CodeGoogle(app?.google, { repo.testAccount(it) }, { goo = false }) { pret -> goo = false; if (pret) onDone() else { mot = GoogleModele.VIDE; scope.launch { prefs.moi()?.let { prenom = it.nom; couleur = it.couleur; serveur = true } } } }; return@Column }
            mot?.let { Texte(it, Modifier.fillMaxWidth(), taille = 15, couleur = Paille, lignes = 5, centre = true) }
            // D'abord son profil, puis les serveurs qu'on y range.
            if (!serveur) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) { PastillePersonne(Personne("", prenom, couleur), 52.dp); Box(Modifier.weight(1f)) { Champ(prenom, { prenom = it.take(24) }, "Ton prénom") } }
                ChoixTeinte(couleur, Modifier.align(Alignment.CenterHorizontally).padding(vertical = 6.dp), 32) { couleur = it }
                Bouton("Créer mon profil", Modifier.fillMaxWidth(), true, actif = prenom.isNotBlank()) { scope.launch { prefs.nommer(prenom, couleur); serveur = true } }
                Texte("J'ai déjà un profil", Modifier.fillMaxWidth().padding(top = 12.dp), taille = 14, couleur = Brume, centre = true)
                Bouton("Le retrouver avec mon iPhone", Modifier.fillMaxWidth(), actif = !occupe) { tel = true }
                if (UiMode.preview || app?.google?.google?.possible == true) Bouton("Le retrouver avec Google", Modifier.fillMaxWidth(), actif = !occupe) { goo = true }
                Bouton("Essayer la démo", Modifier.fillMaxWidth(), actif = !occupe) { occupe = true; scope.launch { prefs.enterDemo(); onDone() } }
                return@Column
            }
            Row(Modifier.fillMaxWidth().background(Color.White.copy(alpha = 0.07f), RoundedCornerShape(15.dp)).padding(4.dp)) { for ((i, x) in listOf("Compte Xtream", "Lien M3U").withIndex()) { val oui = m3u == (i == 1)
                Box(Modifier.weight(1f).heightIn(min = 44.dp).touche(x) { m3u = i == 1; erreur = null }.background(if (oui) LucarneColors.Shutter else Color.Transparent, RoundedCornerShape(12.dp)), Alignment.Center) { Texte(x, taille = 15, gras = FontWeight.SemiBold, couleur = if (oui) Craie else Brume) } } }
            Champ(hote, { v -> if (v.length - hote.length > 8) lire(v) else hote = v.trim() }, if (m3u) "Lien M3U" else "Adresse du serveur, ou lien complet", clavier = KeyboardOptions(keyboardType = KeyboardType.Uri))
            if (m3u) Champ(guide, { guide = it.trim() }, "Adresse du guide XMLTV (facultatif)", clavier = KeyboardOptions(keyboardType = KeyboardType.Uri)) else { Champ(user, { user = it.trim() }, "Nom d'utilisateur"); Champ(mdp, { mdp = it.trim() }, "Mot de passe", secret = true, clavier = KeyboardOptions(keyboardType = KeyboardType.Password)) }
            Champ(nom, { nom = it }, "Nom du serveur (facultatif)")
            erreur?.let { Texte(it, taille = 14, couleur = LucarneColors.Danger, lignes = 4) }
            Bouton(if (occupe) "Connexion…" else "Ajouter ce serveur", Modifier.fillMaxWidth(), true, actif = !occupe) { val (c, e) = compteDepuis(m3u, hote, guide, user, mdp, nom); erreur = e; c?.let(::entrer) }
            if (!ajout) Bouton("Avec mon iPhone", Modifier.fillMaxWidth(), actif = !occupe) { tel = true }
            if (ajout) Bouton("Annuler", Modifier.fillMaxWidth(), onClick = onCancel) else Bouton("Modifier mon profil", Modifier.fillMaxWidth(), actif = !occupe) { serveur = false }
        }
    }
}

/** Le code à valider chez Google, sur cet appareil ou un autre. */
@Composable
private fun CodeGoogle(suivi: SynchroGoogle?, essayer: (suspend (Account) -> Unit)?, fermer: () -> Unit, fin: (Boolean) -> Unit) {
    val m = remember { GoogleModele(suivi, essayer) }; var tour by remember { mutableIntStateOf(0) }; var perdu by remember { mutableStateOf(false) }; var saisie by remember { mutableStateOf("") }; val ctx = LocalContext.current; val presse = androidx.compose.ui.platform.LocalClipboardManager.current; LaunchedEffect(tour) { m.entrer()?.let { fin(it == GoogleModele.Fin.PRET) } }
    fun aller(u: String) { runCatching { java.awt.Desktop.getDesktop().browse(java.net.URI(u)) } }
    Column(Modifier.fillMaxWidth().background(LucarneColors.Card, RoundedCornerShape(20.dp)).padding(18.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) { val c = m.code
        Texte("Se connecter avec Google", taille = 21, titre = true)
        if (c != null) { Texte("Copie ce code, colle-le sur la page de Google et choisis ton compte. Si Google montre une case pour les fichiers de Lucarne, coche-la. Ne valide jamais un code que quelqu'un t'envoie.", taille = 14, couleur = Brume, lignes = 4, centre = true); Texte(c.code, taille = 32, gras = FontWeight.Bold, couleur = Paille, centre = true)
            Bouton("Copier et ouvrir Google", Modifier.fillMaxWidth(), true) { presse.setText(androidx.compose.ui.text.AnnotatedString(c.code)); aller(c.adresse) } }
        else if (m.aNoter != null) { val n = m.aNoter.orEmpty(); Texte("Voici ton code Lucarne. Note-le : il ouvre tes affaires sur chaque nouvel appareil.", taille = 14, couleur = Brume, lignes = 3, centre = true); Texte(Coffret.lisible(n), taille = 28, gras = FontWeight.Bold, couleur = Paille, centre = true)
            Texte("Tout est chiffré avec lui : ni Google, ni personne d'autre ne peut lire ton fichier. Tu le retrouveras dans les réglages de tes appareils connectés.", taille = 13, couleur = Brume, lignes = 4, centre = true)
            Bouton("Copier le code", Modifier.fillMaxWidth()) { presse.setText(androidx.compose.ui.text.AnnotatedString(Coffret.lisible(n))) }; Bouton("C'est noté", Modifier.fillMaxWidth(), true) { m.note() }; return@Column }
        else if (m.aTaper && perdu) { Texte("Sans ce code, personne ne peut ouvrir ce que Google garde. Recommencer efface ce fichier : tu rempliras ton serveur une nouvelle fois, et tu auras un nouveau code. Tes appareils déjà connectés gardent leurs affaires, et te demanderont le nouveau code.", taille = 14, couleur = Brume, lignes = 7, centre = true)
            Bouton("Garder le code", Modifier.fillMaxWidth(), true) { perdu = false }; Bouton("Effacer et recommencer", Modifier.fillMaxWidth()) { perdu = false; m.perdu() }; return@Column }
        else if (m.aTaper) { Texte("Tape ton code Lucarne. Il est dans les réglages de tes appareils déjà connectés, à « Compte Google ».", taille = 14, couleur = Brume, lignes = 3, centre = true); Champ(saisie, { saisie = it.uppercase() }, "Code Lucarne, 12 caractères")
            if (m.faux) Texte("Ce n'est pas le bon code.", taille = 14, couleur = LucarneColors.Danger); Bouton(if (m.occupe) "Vérification…" else "Valider", Modifier.fillMaxWidth(), true, actif = !m.occupe) { m.taper(saisie) }; Bouton("Code perdu", Modifier.fillMaxWidth()) { perdu = true } }
        else { Texte(m.erreur ?: "Un instant…", taille = 14, couleur = if (m.erreur != null) LucarneColors.Danger else Brume, lignes = 5, centre = true); if (m.erreur != null) Bouton("Réessayer", Modifier.fillMaxWidth(), true) { tour++ } }
        Bouton("Fermer", Modifier.fillMaxWidth(), onClick = fermer)
    }
}

/** Le QR code que lit Lucarne sur l'iPhone : le compte, les clés et les favoris arrivent d'un coup, chiffrés. */
@Composable
private fun CodeIphone(prefs: Prefs, repo: Repository, telephone: PhoneLink?, fermer: () -> Unit, saisi: (Account) -> Unit, fini: () -> Unit) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    val s = remember { runCatching { SaisieTel("Ton compte", "Recopie ce que ton fournisseur t'a donné.", champsConnexion(), Jumelage.jumeau(ctx, prefs, "ordinateur", telephone, (ctx.applicationContext as? LucarneApp)?.google, { repo.testAccount(it) }) { scope.launch { fini() } }) { v -> val a = compteSaisi(v, ""); a.first?.let { c -> scope.launch { saisi(c) } }; a.second } }.getOrNull() }
    DisposableEffect(Unit) { onDispose { s?.close() } }; LaunchedEffect(Unit) { kotlinx.coroutines.delay(10 * 60_000); fermer() }
    Column(Modifier.fillMaxWidth().background(LucarneColors.Card, RoundedCornerShape(20.dp)).padding(18.dp), Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally) {
        val c = s?.code
        if (c != null) CodeQr(c, 240.dp)
        Texte(if (c == null) "Cet appareil n'est pas sur un réseau local. Connecte-le au même Wi-Fi que ton iPhone, puis réessaie." else "Sur ton iPhone, ouvre Lucarne, puis Réglages et « Connecter un autre appareil ». Scanne ce code et confirme, sur le même réseau. Si Windows demande l'autorisation, accepte.", taille = 14, couleur = Brume, lignes = 6, centre = true)
        Bouton("Fermer", Modifier.fillMaxWidth(), onClick = fermer)
    }
}

@Composable
private fun Ligne(t: String, sous: String? = null, coche: Boolean? = null, chevron: Boolean = false, onClick: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().then(if (onClick != null) Modifier.touche(t, onClick = onClick) else Modifier).heightIn(min = 56.dp).padding(horizontal = 18.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Texte(t, taille = 16, gras = FontWeight.SemiBold, lignes = 2); sous?.let { Texte(it, taille = 13, couleur = Brume, lignes = 3) } }
        if (coche != null) Box(Modifier.padding(start = 12.dp).size(50.dp, 30.dp).background(if (coche) LucarneColors.Shutter else Color.White.copy(alpha = 0.16f), CircleShape).padding(3.dp), contentAlignment = if (coche) Alignment.CenterEnd else Alignment.CenterStart) { Box(Modifier.size(24.dp).background(Color.White, CircleShape)) }
        else if (chevron) Dessin(Signe.CHEVRON, Brume, 13.dp)
    }
}
private fun LazyListScope.groupe(titre: String, contenu: @Composable ColumnScope.() -> Unit) = item(key = titre) {
    Column(Modifier.widthIn(max = 640.dp).padding(horizontal = 16.dp)) { Texte(titre, Modifier.padding(start = 6.dp, bottom = 8.dp), taille = 19, titre = true); Column(Modifier.background(LucarneColors.Card.copy(alpha = 0.72f), RoundedCornerShape(18.dp)), content = contenu) }
}

/** Les appareils qui envoient se trouvent tout seuls sur le réseau ; l'adresse se tape si le réseau les cache. */
@Composable
private fun Recevoir(app: io.lucarne.tv.LucarneApp, p: Prefs, fait: (String) -> Unit) {
    val scope = rememberCoroutineScope(); val trouves = remember { mutableStateListOf<PrefsTransfer.Found>() }; var hote by remember { mutableStateOf("") }; var port by remember { mutableIntStateOf(PrefsTransfer.PORT) }; var code by remember { mutableStateOf("") }; var etat by remember { mutableStateOf<String?>(null) }
    DisposableEffect(Unit) { val f = PrefsTransfer.Finder(app) { x -> scope.launch { if (trouves.none { it.host == x.host && it.port == x.port }) { trouves += x; if (hote.isBlank()) { hote = x.host; port = x.port } } } }; f.start(); onDispose { f.stop() } }
    Column(Modifier.padding(horizontal = 14.dp).padding(bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Texte(etat ?: if (trouves.isEmpty()) "Clique sur « Envoyer vers un autre appareil » sur l'autre appareil. Recherche…" else "Trouvé : " + trouves.joinToString { it.name }, taille = 13, couleur = Brume, lignes = 3)
        Champ(hote, { hote = it.trim(); port = PrefsTransfer.PORT }, "Adresse de l'autre appareil"); Champ(code, { code = it.filter(Char::isDigit).take(4) }, "Code à 4 chiffres")
        Bouton("Recevoir", principal = true) { if (hote.isNotBlank() && code.length == 4) { etat = "Réception…"; scope.launch { val h = hote.substringBefore(':'); val e = PrefsTransfer.receive(app, p, h, hote.substringAfter(':', "").toIntOrNull() ?: port, code); if (e == null) fait("Préférences reçues") else etat = e } } else etat = "Il manque l'adresse ou le code" }
    }
}

/** Internet, puis le serveur : dit d'où vient la panne. Jamais d'adresse à l'écran. */
private suspend fun etatService(repo: Repository): String = withContext(Dispatchers.IO) {
    fun chrono(f: () -> Unit): Long? { val t = System.currentTimeMillis(); return runCatching(f).getOrNull()?.let { System.currentTimeMillis() - t } }
    val net = chrono { Http.shared.newCall(okhttp3.Request.Builder().url("https://connectivitycheck.gstatic.com/generate_204").build()).execute().use { check(it.code == 204) } }
    val t = System.currentTimeMillis(); val u = runCatching { repo.client?.authenticate() }.getOrNull(); val v = ServiceStatus.verdict(net, u?.let { System.currentTimeMillis() - t }, u?.activeConnections?.toIntOrNull(), u?.maxConnections?.toIntOrNull(), StreamWatch.videoOpen(), u?.status)
    v.text + if (u?.maxConnections != null) " Connexions : ${u.activeConnections ?: "?"} sur ${u.maxConnections}." else ""
}

@Composable
fun Reglages(app: LucarneApp?, repo: Repository, catalog: Repository.Catalog, retour: () -> Unit, onAjout: () -> Unit, onChange: () -> Unit, a: Actions, depart: String = "", onSortie: () -> Unit) {
    val p = repo.prefs; val scope = rememberCoroutineScope(); val feuille = LocalFeuille.current; val ctx = LocalContext.current
    val comptes by p.accounts.collectAsState(emptyList()); val compte by p.account.collectAsState(null); val infos by repo.userInfo.collectAsState(); val charge by repo.refreshing.collectAsState()
    val rangees by p.homeRows.collectAsState(HomeRows.DEFAULT); val langue by p.audioLang.collectAsState("fr"); val sous by p.subLang.collectAsState("off"); val suite by p.autoNext.collectAsState(true); val saut by p.autoSkip.collectAsState(false)
    val adulte by p.showAdult.collectAsState(false); val caches by p.hiddenCats.collectAsState(emptySet())
    val maj = app?.updates?.state?.collectAsState()?.value; val tel = app?.phone?.state?.collectAsState()?.value; var cherche by remember { mutableStateOf<String?>(null) }; var cle by remember { mutableStateOf<String?>(null) }; var code by remember { mutableStateOf<String?>(null) }
    val l = remember(rangees) { HomeRows.parse(rangees) }; fun garder(x: List<HomeRows.Entry>) { scope.launch { p.setHomeRows(HomeRows.encode(x)) } }
    // gardé ici : défiler dans la page ne coupe pas un envoi en cours
    var envoi by remember { mutableStateOf<PrefsTransfer.Sender?>(null) }; var dit by remember { mutableStateOf<String?>(null) }; DisposableEffect(Unit) { onDispose { envoi?.stop() } }
    var recoit by remember { mutableStateOf(false) }
    val rappels by p.reminders.collectAsState(emptyList()); val personnes by p.personnes.collectAsState(emptyList()); val moi by p.personne.collectAsState(Personne.PRINCIPAL); val masques by Menu.caches.collectAsState(); val apercu = UiMode.preview
    var page by rememberSaveable { mutableStateOf(depart) }; BackHandler(page.isNotEmpty() && !Lectures.enGrand) { page = "" }
    var garde by remember { mutableStateOf<(() -> Unit)?>(null) }; var nouveau by remember { mutableStateOf(false) }; var fiche by remember { mutableStateOf<Personne?>(null) }; var creer by remember { mutableStateOf(false) }; var aCode by remember(creer || fiche != null) { mutableStateOf(!apercu && CodeParental.actif(ctx)) }
    garde?.let { f -> CodeTactile("Code parental", fermer = { garde = null }) { garde = null; f() } }; if (nouveau) CodeTactile("Nouveau code parental", true, { nouveau = false }) { nouveau = false; aCode = true }
    fun avecCode(f: () -> Unit) { if (aCode) garde = f else f() }
    if (creer || fiche != null) PersonneTactile(fiche, { creer = false; fiche = null }) { n, e -> val x = fiche; creer = false; fiche = null; scope.launch { p.garderPersonne(x?.copy(nom = n, enfant = e) ?: Personne.neuve(personnes, n, e)) } }
    fun passer(x: Personne) { val f = { scope.launch { p.choisirPersonne(x.id); onChange() }; Unit }; if (demandeCode(ctx, personnes, x)) garde = f else f() }
    if (moi.enfant) { Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally) { PastillePersonne(moi, 96.dp); Texte(moi.nom, taille = 30, titre = true); Texte("Ce profil ne montre que les programmes pour enfants.", taille = 15, couleur = Brume, lignes = 3, centre = true); Bouton("Changer de profil", principal = true, onClick = a.qui); Bouton("Retour", onClick = retour) }; return }
    val etatL = androidx.compose.foundation.lazy.rememberLazyListState(); LaunchedEffect(page) { etatL.scrollToItem(0) }
    LazyColumn(Modifier.fillMaxSize(), etatL, horizontalAlignment = Alignment.CenterHorizontally, contentPadding = PaddingValues(bottom = 40.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + if (Lectures.enPetit) 80.dp else 0.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
        item { Row(Modifier.fillMaxWidth().padding(top = 12.dp).padding(start = 12.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) { Rond("Retour", onClick = { if (page.isEmpty()) retour() else page = "" }) { Dessin(Signe.RETOUR, Craie, 17.dp) }; Texte(page.ifEmpty { "Réglages" }, Modifier.padding(start = 14.dp), taille = 28, titre = true) } }
        if (page.isEmpty()) {
            groupe("Toi") {
                Ligne("Profils et serveurs", listOfNotNull(compte?.label, moi.nom.takeIf { personnes.size > 1 }).joinToString(" · ").ifEmpty { null }, chevron = true) { page = "Profils et serveurs" }
                Ligne("Appareils", "iPhone relié, autres appareils", chevron = true) { page = "Appareils" }
                Ligne("Programmes", "Enregistrements prévus et rappels", chevron = true) { page = "Programmes" }
            }
            groupe("L'appli") {
                Ligne("Accueil et menus", if (masques.isEmpty()) "Tous les menus sont affichés" else masques.joinToString(", ") { it.nom } + if (masques.size > 1) " masqués" else " masqué", chevron = true) { page = "Accueil et menus" }
                Ligne("Lecture", "Langue, qualité, lecture en petit", chevron = true) { page = "Lecture" }
                Ligne("Contenus", "Catégories, code parental", chevron = true) { page = "Contenus" }
                Ligne("Services", "Twitch, Trakt, TMDB, sport, sous-titres", chevron = true) { page = "Services" }
            }
            groupe("Le reste") {
                Ligne("Téléchargements", "Épisodes préparés d'avance, émissions enregistrées", chevron = true) { page = "Téléchargements" }
                if (app != null || apercu) Ligne("Sauvegarde", "Exporter, importer, envoyer", chevron = true) { page = "Sauvegarde" }
                Ligne("Aide", "État du service, mises à jour", chevron = true) { page = "Aide" }
            }
        }
        if (page == "Profils et serveurs") groupe("Profils : qui regarde") {
            for (x in personnes) Row(verticalAlignment = Alignment.CenterVertically) { PastillePersonne(x, 36.dp, Modifier.padding(start = 16.dp)); Ligne(x.nom, if (x.id == moi.id) "En ce moment" + if (x.enfant) " · enfant" else "" else if (x.enfant) "Enfant : catégories jeunesse seulement" else "Ses favoris, ses reprises, ses menus") {
                feuille.spec = MenuSpec(x.nom, null, listOfNotNull(if (x.id != moi.id) MenuAction("Passer sur ce profil") { passer(x) } else null, MenuAction("Modifier") { avecCode { fiche = x } }, if (x.id.isNotEmpty()) MenuAction("Supprimer ce profil", "Ses favoris et ses reprises sont effacés") { avecCode { scope.launch { p.retirerPersonne(x.id); if (x.id == moi.id) onChange() } } } else null)) } }
            if (personnes.size < Personne.MAX) Ligne("Ajouter un profil", "Chacun ses favoris et ses reprises, sur les mêmes serveurs", chevron = true) { avecCode { creer = true } }
        }
        if (page == "Programmes") groupe("Enregistrements prévus") {
            val l = if (apercu) emptyList() else remember { Programmes.liste(ctx) }.collectAsState().value
            if (l.isEmpty()) Ligne("Aucun pour l'instant", "Dans le guide, clique sur une émission à venir, puis « Enregistrer »")
            for (x in l) Ligne(x.titre, "${x.nom} · ${jourNom(x.debut)}, ${hhmm(x.debut)} à ${hhmm(x.fin)}") { feuille.spec = MenuSpec(x.titre, x.nom, listOf(MenuAction("Ne plus enregistrer") { Programmes.retirer(ctx, x) })) }
        }
        if (page == "Accueil et menus" && (Demarrage.possible || apercu)) groupe("Avec Windows") { var on by remember { mutableStateOf(Demarrage.actif) }
            Ligne("Ouvrir Lucarne au démarrage", "Réduit près de l'horloge : les rappels et les enregistrements prévus partent tout seuls", coche = on) { Demarrage.poser(!on); on = Demarrage.actif } }
        if (page == "Accueil et menus") groupe("Menus affichés") {
            for (x in Menu.entries.filter { it != Menu.FAVORIS }) { val vu = x !in masques; Ligne(x.nom, x.detail, coche = vu) { Menu.cacher(ctx, x, vu) } }
        }
        if (page == "Services") groupe("Twitch") {
            val t = remember { TwitchModele.de(ctx) }; Ligne("Compte Twitch", if (t.nom != null) "Relié : ${t.nom}" else "Chaînes suivies, directs et tchat, dans l'onglet Direct", chevron = true) { if (t.nom != null) feuille.spec = MenuSpec("Twitch", t.nom, listOf(MenuAction("Ne plus relier ce compte") { scope.launch { t.oublier() } })) else { if (Menu.TWITCH in masques) Menu.cacher(ctx, Menu.TWITCH, false); Onglets.demande.value = 1 to 3; retour() } }
        }
        if (page == "Services") groupe("Trakt") { ReglageTrakt(app) }
        if (page == "Profils et serveurs") groupe("Mes serveurs IPTV") {
            for (c in comptes) Ligne(c.label, if (c.key == compte?.key) listOfNotNull("Actif", infos?.expDate?.let { "jusqu'au ${dateFr(it)}" }, infos?.maxConnections?.let { "$it connexion" + if (it == "1") "" else "s" }).joinToString(" · ") else "Clique pour y passer, ou le retirer") {
                feuille.spec = MenuSpec(c.label, maskHost(c.host), listOfNotNull(if (c.key != compte?.key) MenuAction("Utiliser ce serveur") { scope.launch { p.switchAccount(c); onChange() } } else null, MenuAction("Retirer ce serveur", "Ses favoris et ses reprises sont gardés") { scope.launch { p.removeAccount(c); if (c.key == compte?.key) { if (comptes.size > 1) onChange() else onSortie() } } })) }
            Ligne("Ajouter un serveur", "Xtream ou M3U, autant que tu veux", chevron = true) { avecCode(onAjout) }
            Ligne(if (charge) "Actualisation…" else "Actualiser le catalogue", "${catalog.liveGroups.size} chaînes · ${catalog.vodGroups.size} films · ${catalog.seriesGroups.size} séries") { repo.reloadAsync() }
        }
        if (page == "Profils et serveurs" && app?.google?.google?.possible == true) groupe("Compte Google") { val g = app.google.etat.collectAsState().value; var ouvert by remember { mutableStateOf(false) }
            if (ouvert) CodeGoogle(app.google, null, { ouvert = false }) { ouvert = false }
            else if (!g.relie) Ligne("Relier mon compte Google", "Tes comptes, tes clés, tes favoris et tes reprises te suivent sur tous tes appareils", chevron = true) { avecCode { ouvert = true } }
            else { Ligne(g.adresse ?: "Compte Google relié", GoogleModele.detail(g) + if (g.code) " Clique pour taper le code" else " · Clique pour mettre à jour") { if (g.code) avecCode { ouvert = true } else app.scope.launch { app.google.synchroniser() } }
                var vu by remember { mutableStateOf(false) }; Ligne(if (vu) "Code Lucarne : " + (app.google.google.coffret?.let { Coffret.lisible(it.code) } ?: "aucun") else "Voir mon code Lucarne", "À taper sur un nouvel appareil, après la connexion à Google") { if (vu) vu = false else avecCode { vu = true } }
                Ligne("Ne plus relier", "Cet appareil garde tout, mais ne suit plus les autres") { avecCode { app.scope.launch { app.google.oublier(false) } } }
                Ligne("Effacer ce que Google garde", "Supprime le fichier de Lucarne dans ton Drive, et ne relie plus cet appareil") { avecCode { app.scope.launch { app.google.oublier(true) } } } } }
        if (page == "Lecture") groupe("Lecture") {
            val noms = listOf("fr" to "Français", "en" to "Anglais", "auto" to "Celle du fichier"); Ligne("Langue", noms.firstOrNull { it.first == langue }?.second ?: "Français", chevron = true) { feuille.spec = MenuSpec("Langue", null, noms.map { (k, n) -> MenuAction((if (k == langue) "✓  " else "") + n) { scope.launch { p.setAudioLang(k) } } }) }
            val st = listOf("off" to "Aucun", "fr" to "Français", "en" to "Anglais", "auto" to "Ceux du fichier"); Ligne("Sous-titres", st.firstOrNull { it.first == sous }?.second ?: "Aucun", chevron = true) { feuille.spec = MenuSpec("Sous-titres", null, st.map { (k, n) -> MenuAction((if (k == sous) "✓  " else "") + n) { scope.launch { p.setSubLang(k) } } }) }
            var mini by remember { mutableStateOf(UiMode.preview || reglagesPc(ctx).getBoolean("mini", true)) }; Ligne("Continuer en petit à la fermeture", "La vidéo reste dans un coin pendant que tu parcours l'appli", coche = mini) { mini = !mini; reglagesPc(ctx).edit().putBoolean("mini", mini).apply() }
            Ligne("Épisode suivant automatique", coche = suite) { scope.launch { p.setAutoNext(!suite) } }
            Ligne("Passer les génériques tout seul", "Résumé et générique de début, quand ils sont connus", coche = saut) { scope.launch { p.setAutoSkip(!saut) } }
        }
        if (page == "Lecture") groupe("Direct et image") {
            val pause by p.livePause.collectAsState(true); val auto by p.liveAutoQuality.collectAsState(true); val ts by p.useTs.collectAsState(false); var ordre by remember { mutableIntStateOf(QualityOrder.mode(ctx)) }; var son by remember { mutableStateOf(reglagesPc(ctx).getBoolean("passthrough", false)) }
            Ligne("Pause et retour en arrière", "Garde le direct sur l'ordinateur, le temps de le regarder", coche = pause) { scope.launch { p.setLivePause(!pause) } }
            Ligne("Qualité automatique", "Passe en HD ou SD si le réseau faiblit, puis remonte", coche = auto) { scope.launch { p.setLiveAutoQuality(!auto) } }
            val q = listOf("Automatique", "FHD d'abord", "4K d'abord", "La plus légère"); Ligne("Qualité préférée", q[ordre.coerceIn(0, 3)], chevron = true) { feuille.spec = MenuSpec("Qualité préférée", "Prise en compte au prochain lancement", q.mapIndexed { i, n -> MenuAction((if (i == ordre) "✓  " else "") + n) { ordre = i; QualityOrder.setMode(ctx, i) } }) }
            Ligne("Flux MPEG-TS", "À essayer si des chaînes ne démarrent pas", coche = ts) { scope.launch { p.setUseTs(!ts) } }
            Ligne("Dolby et DTS tels quels", "Pour un ampli branché en HDMI ou en optique, au prochain lancement. Éteint, Lucarne les décode", coche = son) { son = !son; reglagesPc(ctx).edit().putBoolean("passthrough", son).apply() }
        }
        val dl = if (UiMode.preview) null else Telechargements.de(ctx)
        if (page == "Téléchargements") groupe("Téléchargements") {
            if (app != null) Ligne("Émissions enregistrées", "Dans Vidéos › Lucarne, lisibles aussi par une autre appli", chevron = true) { scope.launch(Dispatchers.IO) { runCatching { app.recordings.dossier.mkdirs(); java.awt.Desktop.getDesktop().open(app.recordings.dossier) } } }
            var avance by remember { mutableIntStateOf(if (UiMode.preview) 1 else Telechargements.avance(ctx)) }
            fun mot(n: Int) = if (n == 0) "Non" else if (n == 1) "Le prochain épisode" else "Les $n prochains épisodes"
            Ligne("Préparer mes séries en cours", mot(avance) + if (avance > 0) ", effacé une fois vu" else "", chevron = true) { feuille.spec = MenuSpec("Préparer mes séries en cours", "S'il reste au moins 6 Go sur le disque", (0..3).map { n -> MenuAction((if (n == avance) "✓  " else "") + mot(n)) { avance = n; Telechargements.reglages(ctx).edit().putInt("avance", n).apply() } }) }
        }
        if (page == "Accueil et menus") groupe("Accueil") {
            l.forEachIndexed { i, e -> Ligne(e.row.label, if (e.shown) null else "Masquée", chevron = true) { feuille.spec = MenuSpec(e.row.label, null, listOfNotNull(MenuAction(if (e.shown) "Masquer" else "Afficher") { garder(HomeRows.toggle(l, e.row)) }, if (i > 0) MenuAction("Mettre en premier") { garder(HomeRows.first(l, e.row)) } else null, if (i > 0) MenuAction("Monter") { garder(HomeRows.move(l, e.row, -1)) } else null, if (i < l.lastIndex) MenuAction("Descendre") { garder(HomeRows.move(l, e.row, 1)) } else null)) } }
            if (rangees != HomeRows.DEFAULT) Ligne("Rétablir l'ordre d'origine") { scope.launch { p.setHomeRows(HomeRows.DEFAULT) } }
        }
        if (page == "Contenus") groupe("Catégories") {
            for ((k, n, cs) in listOf(Triple("live", "Chaînes", catalog.liveColumn), Triple("vod", "Films", catalog.vodColumn), Triple("series", "Séries", catalog.seriesColumn))) { val m = cs.count { "$k:${it.id}" in caches }
                Ligne(n, if (m == 0) "Toutes affichées" else "$m masquée" + if (m > 1) "s" else "", chevron = true) { fun ouvrir(x: Set<String>) { feuille.spec = MenuSpec(n, "Clique pour masquer ou réafficher", cs.map { c -> val id = "$k:${c.id}"; MenuAction((if (id in x) "○  " else "✓  ") + prettyCat(c.name)) { scope.launch { p.toggleHiddenCat(k, c.id) }; ouvrir(if (id in x) x - id else x + id) } }) }; ouvrir(caches) } }
            Ligne("Catégories adultes", "Cachées partout quand c'est éteint", coche = adulte) { if (adulte) scope.launch { p.setShowAdult(false) } else avecCode { scope.launch { p.setShowAdult(true) } } }
            Ligne("Code parental", if (aCode && personnes.any { it.enfant }) "Nécessaire tant qu'un profil enfant existe" else "Quatre chiffres demandés pour les catégories adultes, les comptes et quitter un profil enfant", coche = aCode) { if (!aCode) nouveau = true else if (personnes.none { it.enfant }) garde = { CodeParental.poser(ctx, null); aCode = false } }
        }
        if (page == "Appareils" && app != null) groupe("Avec ton iPhone") {
            Ligne(if (code == null) "Relier un iPhone" else tel?.justPaired?.let { "$it est relié" } ?: "Code : $code", if (code == null) "Reprises, favoris et épisodes vus partagés, sur le même réseau. Jamais le compte. Si Windows demande d'autoriser Lucarne sur le réseau, accepte." else "Sur l'iPhone : Réglages, « Lucarne sur la télé »") { code = if (code == null) app.phone.openPairing() else { app.phone.closePairing(); null } }
            for (x in tel?.paired.orEmpty()) Ligne(x.name, if (x.lastSync > 0) "Dernier échange à ${hhmm(x.lastSync / 1000)}" else "Pas encore d'échange") { feuille.spec = MenuSpec(x.name, null, listOf(MenuAction("Ne plus relier cet iPhone") { app.phone.forget(x.id) })) }
        }
        if (page == "Services") groupe("Fiches TMDB") {
            Ligne("Clé TMDB", if (TmdbKey.custom(ctx)) "Enregistrée" else "Facultative : images, distribution, Top 10, épisodes à venir", chevron = true) { cle = if (cle == null) "" else null }
            cle?.let { v -> Column(Modifier.padding(horizontal = 14.dp).padding(bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { Champ(v, { cle = it.trim() }, "Clé d'API de 32 caractères", secret = true); Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Bouton("Enregistrer", principal = true) { TmdbKey.set(ctx, v); cle = null; onChange() }; if (TmdbKey.custom(ctx)) Bouton("Retirer") { TmdbKey.set(ctx, null); cle = null; onChange() } } } }
        }
        if (page == "Services") groupe("Sport") {
            var a by remember { mutableStateOf(!UiMode.preview && SportKey.get(ctx) != null) }; var v by remember { mutableStateOf<String?>(null) }; var espn by remember { mutableStateOf(UiMode.preview || SportKey.espnOn(ctx)) }
            Ligne("Clé football-data.org", if (a) "Enregistrée" else "Gratuite et facultative : matchs, écussons et scores du football", chevron = true) { v = if (v == null) "" else null }
            v?.let { x -> Column(Modifier.padding(horizontal = 14.dp).padding(bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { Champ(x, { v = it.trim() }, "Clé reçue par e-mail", secret = true); Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Bouton("Enregistrer", principal = true) { if (x.length >= 16) { SportKey.set(ctx, x); a = true; v = null } }; if (a) Bouton("Retirer") { SportKey.set(ctx, null); a = false; v = null } } } }
            Ligne("Compléter avec ESPN", "Source de secours, quand les autres n'ont pas le match", coche = espn) { espn = !espn; SportKey.setEspn(ctx, espn) }
        }
        if (page == "Services") groupe("Sous-titres en ligne") {
            var a by remember { mutableStateOf(!UiMode.preview && SubsKey.get(ctx) != null) }; var v by remember { mutableStateOf<String?>(null) }
            Ligne("Clé OpenSubtitles", if (a) "Enregistrée" else "Gratuite, pour chercher des sous-titres français pendant un film", chevron = true) { v = if (v == null) "" else null }
            v?.let { x -> Column(Modifier.padding(horizontal = 14.dp).padding(bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { Champ(x, { v = it.trim() }, "Clé d'API", secret = true); Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Bouton("Enregistrer", principal = true) { SubsKey.set(ctx, x); a = x.isNotBlank(); v = null }; if (a) Bouton("Retirer") { SubsKey.set(ctx, null); a = false; v = null } } } }
        }
        if (page == "Programmes" && rappels.isNotEmpty()) groupe("Mes rappels") { for (r in rappels) Ligne(r.title, "${r.channel} · " + if (r.repeat > 0) "${repeatLabel(r)} vers ${hhmm(r.start)}" else "${dateFr(r.start)} à ${hhmm(r.start)}") { feuille.spec = MenuSpec(r.title, r.channel, listOf(MenuAction("Retirer le rappel") { scope.launch { p.removeReminder(r) } })) } }
        if (page == "Sauvegarde" && app != null) groupe("Sauvegarde") {
            val b = remember { PrefsBackup(app, p) }; var n by remember { mutableStateOf<String?>(null) }
            Ligne("Exporter mes préférences", n ?: "Reprises, favoris, vus et réglages, sans le compte") { scope.launch { choisirFichier("Exporter mes préférences", true)?.let { f -> n = if (withContext(Dispatchers.IO) { b.exporter(f) }) "Exporté dans ${f.name}" else "Export impossible" } } }
            Ligne("Importer mes préférences", "Un fichier exporté par Lucarne, d'ici ou d'un autre appareil") { scope.launch { choisirFichier("Importer mes préférences", false)?.let { f -> n = if (withContext(Dispatchers.IO) { b.importer(f) }) "Importé depuis ${f.name}" else "Ce fichier n'est pas une sauvegarde de Lucarne" } } }
            Ligne(envoi?.let { "Code : ${it.code}" } ?: "Envoyer vers un autre appareil", dit ?: if (envoi != null) "Sur l'autre appareil : Réglages, Sauvegarde, Recevoir d'un autre appareil. Adresse : ${PrefsTransfer.localIp() ?: "?"}" else "Sur le même réseau, sans le compte") {
                val e = envoi; if (e != null) { e.stop(); envoi = null; dit = null } else { val x = PrefsTransfer.Sender(app, p) { t -> scope.launch { dit = t } }; if (x.start()) { envoi = x; dit = null } else dit = "Impossible d'ouvrir l'envoi sur ce réseau" } }
            Ligne("Recevoir d'un autre appareil", "Reprises, favoris et réglages d'une télé, d'un téléphone ou d'un autre ordinateur", chevron = true) { recoit = !recoit }
            if (recoit) Recevoir(app, p) { n = it; recoit = false }
            Ligne("Restaurer la dernière copie automatique", "Une copie est gardée chaque jour sur l'ordinateur") { feuille.spec = MenuSpec("Restaurer la dernière copie ?", "Elle remplace les préférences actuelles", listOf(MenuAction("Restaurer") { scope.launch { n = if (withContext(Dispatchers.IO) { b.restoreLatest() }) "Copie restaurée" else "Aucune copie lisible" } })) }
        }
        if (page == "Aide") groupe("À propos") {
            var service by remember { mutableStateOf<String?>(null) }
            Ligne("État du service", service ?: "Internet, serveur du fournisseur et connexions en cours") { service = "Vérification…"; scope.launch { service = etatService(repo) } }
            if (app != null) when (maj) {
                is Updates.State.Available -> Ligne("Installer Lucarne ${maj.v.name}", maj.v.notes.ifBlank { null }) { fun faire() { scope.launch { app.updates.install(maj.v, Presence.quitter) } }; if (app.recordings.live.value == null) faire() else feuille.spec = MenuSpec("Un enregistrement est en cours", "L'installation l'arrête. Ce qui est déjà écrit est gardé.", listOf(MenuAction("Installer maintenant") { faire() }, MenuAction("Plus tard") {})) }
                is Updates.State.Loading -> Ligne("Téléchargement…", "${maj.percent} %")
                is Updates.State.Failed -> Ligne("Réessayer la mise à jour", maj.why) { scope.launch { app.updates.install(maj.v, Presence.quitter) } }
                else -> Ligne("Chercher une mise à jour", cherche ?: "Sur la page GitHub du projet") { cherche = "Recherche…"; scope.launch { app.updates.check(force = true); cherche = "Aucune nouvelle version" } }
            }
            if (app != null) { var on by remember { mutableStateOf(app.updates.enabled) }; Ligne("Prévenir des nouvelles versions", "Une demande par jour à GitHub, sans rien envoyer sur toi", coche = on) { on = !on; app.updates.enabled = on } }
            Ligne("Lucarne ${BuildConfig.VERSION_NAME}", "Images et fiches : TMDB. Lucarne utilise l'API TMDB sans être approuvée ni certifiée par TMDB.")
        }
    }
}

/** Trakt : deux clés à coller une fois, puis un code à valider sur leur page. */
@Composable
private fun ColumnScope.ReglageTrakt(app: io.lucarne.tv.LucarneApp?) {
    val s = app?.trakt ?: run { Ligne("Suivi Trakt", "Facultatif : note ce que tu as vu", chevron = true); return }; val m = remember { TraktModele(s) }; val scope = rememberCoroutineScope(); val ctx = LocalContext.current; var ouvert by remember { mutableStateOf(false) }; var c by remember { mutableStateOf("") }; var x by remember { mutableStateOf("") }
    Ligne("Suivi Trakt", if (m.etape == 2) "Relié : ce que tu regardes est noté tout seul" else "Facultatif : note ce que tu as vu, et reprend ce que tu as vu dans d'autres applis", chevron = true) { ouvert = !ouvert }
    if (ouvert) Column(Modifier.padding(horizontal = 14.dp).padding(bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { val k = m.code
        if (k != null) { Texte(k.code, Modifier.fillMaxWidth(), taille = 36, gras = FontWeight.Bold, couleur = Paille, centre = true); Bouton("Valider ce code sur Trakt", Modifier.fillMaxWidth(), true) { ouvrirPage(k.adresse.trimEnd('/') + "/" + k.code) } }
        else if (m.etape == 0) { Texte("Crée une application gratuite sur Trakt, puis colle ici ses deux clés.", taille = 14, couleur = Brume, lignes = 3); TraktModele.ETAPES.forEach { (a, b) -> Texte("$a : $b", taille = 14, lignes = 2) }; Bouton("Ouvrir la page de Trakt", Modifier.fillMaxWidth(), true) { ouvrirPage(Trakt.CREER) }
            Champ(c, { c = it.trim() }, "Client ID"); Champ(x, { x = it.trim() }, "Client Secret", secret = true); Bouton("Enregistrer les clés", Modifier.fillMaxWidth(), actif = c.isNotEmpty() && x.isNotEmpty()) { m.erreur = m.cles(c, x); if (m.erreur == null) scope.launch { m.relier() } } }
        else if (m.etape == 1) { Bouton("Relier mon compte", Modifier.fillMaxWidth(), true) { scope.launch { m.relier() } }; Bouton("Changer les clés", Modifier.fillMaxWidth()) { m.oublier(true) } } else Bouton("Ne plus relier", Modifier.fillMaxWidth()) { m.oublier(false) }
        m.erreur?.let { Texte(it, taille = 14, couleur = LucarneColors.Danger, lignes = 4) } }
}
