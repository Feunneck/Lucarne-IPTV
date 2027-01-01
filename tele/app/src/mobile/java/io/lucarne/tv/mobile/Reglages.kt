package io.lucarne.tv.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
    var occupe by remember { mutableStateOf(false) }; var erreur by remember { mutableStateOf<String?>(null) }; val scope = rememberCoroutineScope()
    fun lire(v: String) { val l = LoginLink.read(v); if (l == null) hote = v.trim() else { hote = l.first; user = l.second; mdp = l.third } }
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.widthIn(max = 460.dp).padding(vertical = 34.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            LucarneMark(Modifier.align(Alignment.CenterHorizontally), size = 104.dp)
            Texte(if (ajout) "Nouveau compte" else "Lucarne", Modifier.fillMaxWidth(), taille = 40, titre = true, centre = true)
            Texte("Tes chaînes, tes films et tes séries, avec l'abonnement que tu as déjà.", Modifier.fillMaxWidth().padding(bottom = 10.dp), taille = 15, couleur = Brume, lignes = 3, centre = true)
            Champ(hote, { v -> if (v.length - hote.length > 8) lire(v) else hote = v.trim() }, "Adresse du serveur, ou lien M3U", clavier = KeyboardOptions(keyboardType = KeyboardType.Uri))
            Champ(user, { user = it.trim() }, "Nom d'utilisateur")
            Champ(mdp, { mdp = it.trim() }, "Mot de passe", secret = true, clavier = KeyboardOptions(keyboardType = KeyboardType.Password))
            Champ(nom, { nom = it }, "Nom du compte (facultatif)")
            erreur?.let { Texte(it, taille = 14, couleur = LucarneColors.Danger, lignes = 4) }
            Bouton(if (occupe) "Connexion…" else "Se connecter", Modifier.fillMaxWidth(), true, actif = !occupe) {
                erreur = null; lire(hote); val h = LoginLink.host(hote)
                if (h == null) { erreur = "Vérifie l'adresse du serveur, par exemple serveur.tld:8080"; return@Bouton }
                if (user.isBlank() || mdp.isBlank()) { erreur = "Utilisateur et mot de passe obligatoires"; return@Bouton }
                occupe = true; scope.launch { val c = Account(h, user, mdp, nom.trim()); runCatching { repo.testAccount(c) }.onSuccess { prefs.saveAccount(c); onDone() }.onFailure { erreur = it.message ?: "Connexion impossible" }; occupe = false }
            }
            if (ajout) Bouton("Annuler", Modifier.fillMaxWidth(), onClick = onCancel) else Bouton("Essayer la démo", Modifier.fillMaxWidth(), actif = !occupe) { occupe = true; scope.launch { prefs.enterDemo(); onDone() } }
        }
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

/** Les appareils qui envoient se trouvent tout seuls sur le Wi-Fi ; l'adresse se tape si le réseau les cache. */
@Composable
private fun Recevoir(app: io.lucarne.tv.LucarneApp, p: Prefs, fait: (String) -> Unit) {
    val scope = rememberCoroutineScope(); val trouves = remember { mutableStateListOf<PrefsTransfer.Found>() }; var hote by remember { mutableStateOf("") }; var port by remember { mutableIntStateOf(PrefsTransfer.PORT) }; var code by remember { mutableStateOf("") }; var etat by remember { mutableStateOf<String?>(null) }
    DisposableEffect(Unit) { val f = PrefsTransfer.Finder(app) { x -> scope.launch { if (trouves.none { it.host == x.host && it.port == x.port }) { trouves += x; if (hote.isBlank()) { hote = x.host; port = x.port } } } }; f.start(); onDispose { f.stop() } }
    Column(Modifier.padding(horizontal = 14.dp).padding(bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Texte(etat ?: if (trouves.isEmpty()) "Touche « Envoyer vers un autre appareil » sur l'autre appareil. Recherche…" else "Trouvé : " + trouves.joinToString { it.name }, taille = 13, couleur = Brume, lignes = 3)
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
fun Reglages(app: LucarneApp?, repo: Repository, catalog: Repository.Catalog, retour: () -> Unit, onAjout: () -> Unit, onChange: () -> Unit, onSortie: () -> Unit) {
    val p = repo.prefs; val scope = rememberCoroutineScope(); val feuille = LocalFeuille.current; val ctx = LocalContext.current
    val comptes by p.accounts.collectAsState(emptyList()); val compte by p.account.collectAsState(null); val infos by repo.userInfo.collectAsState(); val charge by repo.refreshing.collectAsState()
    val rangees by p.homeRows.collectAsState(HomeRows.DEFAULT); val langue by p.audioLang.collectAsState("fr"); val sous by p.subLang.collectAsState("off"); val suite by p.autoNext.collectAsState(true); val saut by p.autoSkip.collectAsState(false)
    val adulte by p.showAdult.collectAsState(false); val caches by p.hiddenCats.collectAsState(emptySet())
    val maj = app?.updates?.state?.collectAsState()?.value; val tel = app?.phone?.state?.collectAsState()?.value; var cherche by remember { mutableStateOf<String?>(null) }; var cle by remember { mutableStateOf<String?>(null) }; var code by remember { mutableStateOf<String?>(null) }
    val l = remember(rangees) { HomeRows.parse(rangees) }; fun garder(x: List<HomeRows.Entry>) { scope.launch { p.setHomeRows(HomeRows.encode(x)) } }
    // gardé ici : défiler dans la page ne coupe pas un envoi en cours
    var envoi by remember { mutableStateOf<PrefsTransfer.Sender?>(null) }; var dit by remember { mutableStateOf<String?>(null) }; DisposableEffect(Unit) { onDispose { envoi?.stop() } }
    var recoit by remember { mutableStateOf(false) }
    val rappels by p.reminders.collectAsState(emptyList())
    LazyColumn(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, contentPadding = PaddingValues(bottom = 40.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + if (Lectures.enPetit) 80.dp else 0.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
        item { Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 12.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) { Rond("Retour", onClick = retour) { Dessin(Signe.RETOUR, Craie, 17.dp) }; Texte("Réglages", Modifier.padding(start = 14.dp), taille = 28, titre = true) } }
        groupe("Compte") {
            for (c in comptes) Ligne(c.label, if (c.key == compte?.key) listOfNotNull("Actif", infos?.expDate?.let { "jusqu'au ${dateFr(it)}" }, infos?.maxConnections?.let { "$it connexion" + if (it == "1") "" else "s" }).joinToString(" · ") else "Appuie pour passer sur ce compte") {
                feuille.spec = MenuSpec(c.label, maskHost(c.host), listOfNotNull(if (c.key != compte?.key) MenuAction("Utiliser ce compte") { scope.launch { p.switchAccount(c); onChange() } } else null, MenuAction("Retirer ce compte", "Ses favoris et ses reprises sont gardés") { scope.launch { p.removeAccount(c); if (c.key == compte?.key) { if (comptes.size > 1) onChange() else onSortie() } } })) }
            Ligne("Ajouter un compte", chevron = true, onClick = onAjout)
            Ligne(if (charge) "Actualisation…" else "Actualiser le catalogue", "${catalog.liveGroups.size} chaînes · ${catalog.vodGroups.size} films · ${catalog.seriesGroups.size} séries") { repo.reloadAsync() }
        }
        groupe("Lecture") {
            val noms = listOf("fr" to "Français", "en" to "Anglais", "auto" to "Celle du fichier"); Ligne("Langue", noms.firstOrNull { it.first == langue }?.second ?: "Français", chevron = true) { feuille.spec = MenuSpec("Langue", null, noms.map { (k, n) -> MenuAction((if (k == langue) "✓  " else "") + n) { scope.launch { p.setAudioLang(k) } } }) }
            val st = listOf("off" to "Aucun", "fr" to "Français", "en" to "Anglais", "auto" to "Ceux du fichier"); Ligne("Sous-titres", st.firstOrNull { it.first == sous }?.second ?: "Aucun", chevron = true) { feuille.spec = MenuSpec("Sous-titres", null, st.map { (k, n) -> MenuAction((if (k == sous) "✓  " else "") + n) { scope.launch { p.setSubLang(k) } } }) }
            var mini by remember { mutableStateOf(UiMode.preview || Lectures.voulu(ctx)) }; Ligne("Continuer en petit à la fermeture", "La vidéo reste en bas de l'écran pendant que tu parcours l'appli", coche = mini) { mini = !mini; Telechargements.reglages(ctx).edit().putBoolean("mini", mini).apply() }
            Ligne("Épisode suivant automatique", coche = suite) { scope.launch { p.setAutoNext(!suite) } }
            Ligne("Passer les génériques tout seul", "Résumé et générique de début, quand ils sont connus", coche = saut) { scope.launch { p.setAutoSkip(!saut) } }
        }
        groupe("Direct et image") {
            val pause by p.livePause.collectAsState(true); val auto by p.liveAutoQuality.collectAsState(true); val ts by p.useTs.collectAsState(false); var ordre by remember { mutableIntStateOf(QualityOrder.mode(ctx)) }; var son by remember { mutableStateOf(Boitier.sonDirect(ctx)) }
            Ligne("Pause et retour en arrière", "Garde le direct sur le téléphone, le temps de le regarder", coche = pause) { scope.launch { p.setLivePause(!pause) } }
            Ligne("Qualité automatique", "Passe en HD ou SD si le réseau faiblit, puis remonte", coche = auto) { scope.launch { p.setLiveAutoQuality(!auto) } }
            val q = listOf("Automatique", "FHD d'abord", "4K d'abord", "La plus légère"); Ligne("Qualité préférée", q[ordre.coerceIn(0, 3)], chevron = true) { feuille.spec = MenuSpec("Qualité préférée", "Prise en compte au prochain lancement", q.mapIndexed { i, n -> MenuAction((if (i == ordre) "✓  " else "") + n) { ordre = i; QualityOrder.setMode(ctx, i) } }) }
            Ligne("Flux MPEG-TS", "À essayer si des chaînes ne démarrent pas", coche = ts) { scope.launch { p.setUseTs(!ts) } }
            Ligne("Dolby et DTS tels quels", "Pour un casque ou un ampli compatible. Éteint, Lucarne les décode", coche = son) { son = !son; Boitier.setSonDirect(ctx, son) }
        }
        val dl = if (UiMode.preview) null else Telechargements.de(ctx)
        groupe("Téléchargements") {
            var wifi by remember { mutableStateOf(dl?.wifiSeul ?: true) }; var avance by remember { mutableIntStateOf(if (UiMode.preview) 1 else Telechargements.avance(ctx)) }
            Ligne("En Wi-Fi seulement", "Éteint, les données mobiles servent aussi", coche = wifi) { wifi = !wifi; dl?.wifiSeul = wifi; Telechargements.reglages(ctx).edit().putBoolean("wifi", wifi).apply(); dl?.reseauChange() }
            fun mot(n: Int) = if (n == 0) "Non" else if (n == 1) "Le prochain épisode" else "Les $n prochains épisodes"
            Ligne("Préparer mes séries en cours", mot(avance) + if (avance > 0) ", en Wi-Fi, effacé une fois vu" else "", chevron = true) { feuille.spec = MenuSpec("Préparer mes séries en cours", "En Wi-Fi seulement, et s'il reste au moins 6 Go", (0..3).map { n -> MenuAction((if (n == avance) "✓  " else "") + mot(n)) { avance = n; Telechargements.reglages(ctx).edit().putInt("avance", n).apply() } }) }
        }
        groupe("Accueil") {
            l.forEachIndexed { i, e -> Ligne(e.row.label, if (e.shown) null else "Masquée", chevron = true) { feuille.spec = MenuSpec(e.row.label, null, listOfNotNull(MenuAction(if (e.shown) "Masquer" else "Afficher") { garder(HomeRows.toggle(l, e.row)) }, if (i > 0) MenuAction("Mettre en premier") { garder(HomeRows.first(l, e.row)) } else null, if (i > 0) MenuAction("Monter") { garder(HomeRows.move(l, e.row, -1)) } else null, if (i < l.lastIndex) MenuAction("Descendre") { garder(HomeRows.move(l, e.row, 1)) } else null)) } }
            if (rangees != HomeRows.DEFAULT) Ligne("Rétablir l'ordre d'origine") { scope.launch { p.setHomeRows(HomeRows.DEFAULT) } }
        }
        groupe("Catégories") {
            for ((k, n, cs) in listOf(Triple("live", "Chaînes", catalog.liveColumn), Triple("vod", "Films", catalog.vodColumn), Triple("series", "Séries", catalog.seriesColumn))) { val m = cs.count { "$k:${it.id}" in caches }
                Ligne(n, if (m == 0) "Toutes affichées" else "$m masquée" + if (m > 1) "s" else "", chevron = true) { fun ouvrir(x: Set<String>) { feuille.spec = MenuSpec(n, "Appuie pour masquer ou réafficher", cs.map { c -> val id = "$k:${c.id}"; MenuAction((if (id in x) "○  " else "✓  ") + prettyCat(c.name)) { scope.launch { p.toggleHiddenCat(k, c.id) }; ouvrir(if (id in x) x - id else x + id) } }) }; ouvrir(caches) } }
            Ligne("Catégories adultes", "Cachées partout quand c'est éteint", coche = adulte) { scope.launch { p.setShowAdult(!adulte) } }
        }
        if (app != null) groupe("Avec ton iPhone") {
            Ligne(if (code == null) "Relier un iPhone" else tel?.justPaired?.let { "$it est relié" } ?: "Code : $code", if (code == null) "Reprises, favoris et épisodes vus partagés, sur le même Wi-Fi. Jamais le compte." else "Sur l'iPhone : Réglages, « Lucarne sur la télé »") { code = if (code == null) app.phone.openPairing() else { app.phone.closePairing(); null } }
            for (x in tel?.paired.orEmpty()) Ligne(x.name, if (x.lastSync > 0) "Dernier échange à ${hhmm(x.lastSync / 1000)}" else "Pas encore d'échange") { feuille.spec = MenuSpec(x.name, null, listOf(MenuAction("Ne plus relier cet iPhone") { app.phone.forget(x.id) })) }
        }
        groupe("Fiches TMDB") {
            Ligne("Clé TMDB", if (TmdbKey.custom(ctx)) "Enregistrée" else "Facultative : images, distribution, Top 10, épisodes à venir", chevron = true) { cle = if (cle == null) "" else null }
            cle?.let { v -> Column(Modifier.padding(horizontal = 14.dp).padding(bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { Champ(v, { cle = it.trim() }, "Clé d'API de 32 caractères", secret = true); Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Bouton("Enregistrer", principal = true) { TmdbKey.set(ctx, v); cle = null; onChange() }; if (TmdbKey.custom(ctx)) Bouton("Retirer") { TmdbKey.set(ctx, null); cle = null; onChange() } } } }
        }
        groupe("Sport") {
            var a by remember { mutableStateOf(!UiMode.preview && SportKey.get(ctx) != null) }; var v by remember { mutableStateOf<String?>(null) }; var espn by remember { mutableStateOf(UiMode.preview || SportKey.espnOn(ctx)) }
            Ligne("Clé football-data.org", if (a) "Enregistrée" else "Gratuite et facultative : matchs, écussons et scores du football", chevron = true) { v = if (v == null) "" else null }
            v?.let { x -> Column(Modifier.padding(horizontal = 14.dp).padding(bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { Champ(x, { v = it.trim() }, "Clé reçue par e-mail", secret = true); Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Bouton("Enregistrer", principal = true) { if (x.length >= 16) { SportKey.set(ctx, x); a = true; v = null } }; if (a) Bouton("Retirer") { SportKey.set(ctx, null); a = false; v = null } } } }
            Ligne("Compléter avec ESPN", "Source de secours, quand les autres n'ont pas le match", coche = espn) { espn = !espn; SportKey.setEspn(ctx, espn) }
        }
        groupe("Sous-titres en ligne") {
            var a by remember { mutableStateOf(!UiMode.preview && SubsKey.get(ctx) != null) }; var v by remember { mutableStateOf<String?>(null) }
            Ligne("Clé OpenSubtitles", if (a) "Enregistrée" else "Gratuite, pour chercher des sous-titres français pendant un film", chevron = true) { v = if (v == null) "" else null }
            v?.let { x -> Column(Modifier.padding(horizontal = 14.dp).padding(bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { Champ(x, { v = it.trim() }, "Clé d'API", secret = true); Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Bouton("Enregistrer", principal = true) { SubsKey.set(ctx, x); a = x.isNotBlank(); v = null }; if (a) Bouton("Retirer") { SubsKey.set(ctx, null); a = false; v = null } } } }
        }
        if (rappels.isNotEmpty()) groupe("Mes rappels") { for (r in rappels) Ligne(r.title, "${r.channel} · " + if (r.repeat > 0) "${repeatLabel(r)} vers ${hhmm(r.start)}" else "${dateFr(r.start)} à ${hhmm(r.start)}") { feuille.spec = MenuSpec(r.title, r.channel, listOf(MenuAction("Retirer le rappel") { scope.launch { p.removeReminder(r) } })) } }
        if (app != null) groupe("Sauvegarde") {
            val b = remember { PrefsBackup(app, p) }; var n by remember { mutableStateOf<String?>(null) }
            Ligne("Exporter mes préférences", n ?: "Reprises, favoris, vus et réglages, sans le compte, dans Téléchargements") { scope.launch { n = withContext(Dispatchers.IO) { b.export() }.let { l -> if (l.isEmpty()) "Export impossible" else "Exporté : " + (l.firstOrNull { it.startsWith("Télé") } ?: l.first()) } } }
            Ligne("Importer mes préférences", "Lit ${PrefsBackup.FILE} dans Téléchargements") { scope.launch { n = withContext(Dispatchers.IO) { b.import() }?.let { "Importé depuis $it" } ?: "Aucun fichier ${PrefsBackup.FILE} trouvé" } }
            Ligne(envoi?.let { "Code : ${it.code}" } ?: "Envoyer vers un autre appareil", dit ?: if (envoi != null) "Sur l'autre appareil : Réglages, Sauvegarde, Recevoir d'un autre appareil. Adresse : ${PrefsTransfer.localIp() ?: "?"}" else "Sur le même Wi-Fi, sans le compte") {
                val e = envoi; if (e != null) { e.stop(); envoi = null; dit = null } else { val x = PrefsTransfer.Sender(app, p) { t -> scope.launch { dit = t } }; if (x.start()) { envoi = x; dit = null } else dit = "Impossible d'ouvrir l'envoi sur ce réseau" } }
            Ligne("Recevoir d'un autre appareil", "Reprises, favoris et réglages d'une télé ou d'un autre téléphone", chevron = true) { recoit = !recoit }
            if (recoit) Recevoir(app, p) { n = it; recoit = false }
            Ligne("Restaurer la dernière copie automatique", "Une copie est gardée chaque jour sur le téléphone") { feuille.spec = MenuSpec("Restaurer la dernière copie ?", "Elle remplace les préférences actuelles", listOf(MenuAction("Restaurer") { scope.launch { n = if (withContext(Dispatchers.IO) { b.restoreLatest() }) "Copie restaurée" else "Aucune copie lisible" } })) }
        }
        groupe("À propos") {
            var service by remember { mutableStateOf<String?>(null) }
            Ligne("État du service", service ?: "Internet, serveur du fournisseur et connexions en cours") { service = "Vérification…"; scope.launch { service = etatService(repo) } }
            if (app != null) when (maj) {
                is Updates.State.Available -> Ligne("Installer Lucarne ${maj.v.name}", maj.v.notes.ifBlank { null }) { scope.launch { app.updates.install(maj.v) } }
                is Updates.State.Loading -> Ligne("Téléchargement…", "${maj.percent} %")
                is Updates.State.Failed -> Ligne("Réessayer la mise à jour", maj.why) { scope.launch { app.updates.install(maj.v) } }
                else -> Ligne("Chercher une mise à jour", cherche ?: "Sur la page GitHub du projet") { cherche = "Recherche…"; scope.launch { app.updates.check(force = true); cherche = "Aucune nouvelle version" } }
            }
            if (app != null) { var on by remember { mutableStateOf(app.updates.enabled) }; Ligne("Prévenir des nouvelles versions", "Une demande par jour à GitHub, sans rien envoyer sur toi", coche = on) { on = !on; app.updates.enabled = on } }
            Ligne("Lucarne ${BuildConfig.VERSION_NAME}", "Images et fiches : TMDB. Lucarne utilise l'API TMDB sans être approuvée ni certifiée par TMDB.")
        }
    }
}
