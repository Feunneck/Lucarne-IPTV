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
import kotlinx.coroutines.launch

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

@Composable
fun Reglages(app: LucarneApp?, repo: Repository, catalog: Repository.Catalog, retour: () -> Unit, onAjout: () -> Unit, onChange: () -> Unit, onSortie: () -> Unit) {
    val p = repo.prefs; val scope = rememberCoroutineScope(); val feuille = LocalFeuille.current; val ctx = LocalContext.current
    val comptes by p.accounts.collectAsState(emptyList()); val compte by p.account.collectAsState(null); val infos by repo.userInfo.collectAsState(); val charge by repo.refreshing.collectAsState()
    val rangees by p.homeRows.collectAsState(HomeRows.DEFAULT); val langue by p.audioLang.collectAsState("fr"); val sous by p.subLang.collectAsState("off"); val suite by p.autoNext.collectAsState(true); val saut by p.autoSkip.collectAsState(false)
    val adulte by p.showAdult.collectAsState(false); val caches by p.hiddenCats.collectAsState(emptySet())
    val maj = app?.updates?.state?.collectAsState()?.value; val tel = app?.phone?.state?.collectAsState()?.value; var cherche by remember { mutableStateOf<String?>(null) }; var cle by remember { mutableStateOf<String?>(null) }; var code by remember { mutableStateOf<String?>(null) }
    val l = remember(rangees) { HomeRows.parse(rangees) }; fun garder(x: List<HomeRows.Entry>) { scope.launch { p.setHomeRows(HomeRows.encode(x)) } }
    LazyColumn(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, contentPadding = PaddingValues(bottom = 40.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()), verticalArrangement = Arrangement.spacedBy(24.dp)) {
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
            Ligne("Épisode suivant automatique", coche = suite) { scope.launch { p.setAutoNext(!suite) } }
            Ligne("Passer les génériques tout seul", "Résumé et générique de début, quand ils sont connus", coche = saut) { scope.launch { p.setAutoSkip(!saut) } }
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
        groupe("À propos") {
            if (app != null) when (maj) {
                is Updates.State.Available -> Ligne("Installer Lucarne ${maj.v.name}", maj.v.notes.ifBlank { null }) { scope.launch { app.updates.install(maj.v) } }
                is Updates.State.Loading -> Ligne("Téléchargement…", "${maj.percent} %")
                is Updates.State.Failed -> Ligne("Réessayer la mise à jour", maj.why) { scope.launch { app.updates.install(maj.v) } }
                else -> Ligne("Chercher une mise à jour", cherche ?: "Sur la page GitHub du projet") { cherche = "Recherche…"; scope.launch { app.updates.check(force = true); cherche = "Aucune nouvelle version" } }
            }
            Ligne("Lucarne ${BuildConfig.VERSION_NAME}", "Images et fiches : TMDB. Lucarne utilise l'API TMDB sans être approuvée ni certifiée par TMDB.")
        }
    }
}
