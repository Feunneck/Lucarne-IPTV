package io.lucarne.tv.mobile

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.lucarne.tv.data.*
import io.lucarne.tv.mobile.cast.*
import io.lucarne.tv.ui.*
import kotlinx.coroutines.launch

/** Choisir la télé, ou la quitter. N'apparaît que si les services Google sont là. */
@Composable
fun BoutonTele(fond: Color = Color.White.copy(alpha = 0.09f)) {
    val e by Tele.etat.collectAsState(); val l by Tele.appareils.collectAsState(); val feuille = LocalFeuille.current
    if (!Tele.possible && !UiMode.preview) return
    val titre = "Regarder sur la télé"
    // la liste se complète pendant qu'elle est ouverte : un Chromecast met quelques secondes à répondre
    fun menu() = if (e.connecte) MenuSpec(e.appareil, e.media?.titre ?: "Connecté", listOfNotNull(if (e.media != null) MenuAction("Ouvrir la télécommande") { Tele.ouvrir.value = true } else null, MenuAction("Se déconnecter") { Tele.deconnecter() }))
        else MenuSpec(titre, if (l.isEmpty()) "Recherche des Chromecast sur ton Wi-Fi…" else "Le téléphone sert la vidéo : garde-le sur le même Wi-Fi", l.map { (id, n) -> MenuAction(n) { Tele.connecter(id) } })
    LaunchedEffect(l) { if (feuille.spec?.title == titre) feuille.spec = menu() }
    Rond("Regarder sur la télé", fond = fond, onClick = { Tele.chercher(true); feuille.spec = menu() }) { Dessin(Signe.TELE, if (e.connecte) Paille else Craie, 19.dp) }
}

/** Ce que joue la télé, au-dessus des onglets. */
@Composable
fun MiniTele(modifier: Modifier = Modifier) {
    val e by Tele.etat.collectAsState(); val m = e.media ?: return
    Row(modifier.fillMaxWidth().padding(horizontal = 12.dp).background(LucarneColors.Panel, RoundedCornerShape(18.dp)).border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(18.dp)).touche("Télécommande") { Tele.ouvrir.value = true }.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (m.direct) Logo(m.image, m.titre, Modifier.size(58.dp, 44.dp)) else Affiche(m.image, m.titre, Modifier.width(32.dp).aspectRatio(2f / 3f), 7.dp, nom = false)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) { Texte(m.titre, taille = 15, gras = FontWeight.Bold); Texte(e.erreur ?: "Sur ${e.appareil}", taille = 12, couleur = if (e.erreur != null) LucarneColors.Danger else Brume) }
        Rond(if (e.pause) "Lecture" else "Pause", onClick = { Tele.pauseOuLecture() }) { Dessin(if (e.pause || e.fini || e.erreur != null) Signe.LECTURE else Signe.PAUSE, Craie, 16.dp) }
    }
}

/** Une chaîne s'enregistre alors que son lecteur est fermé. */
@Composable
fun MiniEnregistrement(titre: String, chaine: String, arreter: () -> Unit, modifier: Modifier = Modifier, ouvrir: () -> Unit) {
    val feuille = LocalFeuille.current
    Row(modifier.fillMaxWidth().padding(horizontal = 12.dp).background(LucarneColors.Panel, RoundedCornerShape(18.dp)).border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(18.dp)).touche("Revoir $chaine", onClick = ouvrir).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.padding(start = 10.dp).size(11.dp).background(LucarneColors.Danger, androidx.compose.foundation.shape.CircleShape))
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) { Texte(titre, taille = 15, gras = FontWeight.Bold); Texte("Enregistrement · $chaine", taille = 12, couleur = Brume) }
        Bouton("Arrêter") { feuille.spec = MenuSpec(titre, "Ce qui est enregistré est gardé dans Téléchargements", listOf(MenuAction("Arrêter et garder") { arreter() })) }
    }
}

/** Le téléphone devient la télécommande. */
@Composable
fun Telecommande(fermer: () -> Unit) {
    val e by Tele.etat.collectAsState(); val m = e.media; val feuille = LocalFeuille.current; var vise by remember { mutableLongStateOf(-1L) }; var vol by remember { mutableFloatStateOf(-1f) }
    BackHandler { fermer() }
    if (m == null) { LaunchedEffect(Unit) { fermer() }; return }
    fun choix(nom: String, l: List<PisteTele>, aucun: Boolean) = MenuSpec(nom, null, listOfNotNull(if (aucun) MenuAction((if (l.none { it.active }) "✓  " else "") + "Aucun") { Tele.piste(null, l) } else null) + l.map { p -> MenuAction((if (p.active) "✓  " else "") + p.nom) { Tele.piste(p.id, l) } })
    Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(LucarneColors.Shutter.copy(alpha = 0.5f), Nuit, Nuit))).background(Nuit.copy(alpha = 0.35f)).systemBarsPadding().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) { Rond("Réduire", onClick = fermer) { Dessin(Signe.RETOUR, Craie, 16.dp) }; Texte("Sur ${e.appareil}", Modifier.weight(1f).padding(horizontal = 12.dp), taille = 15, couleur = Brume, centre = true); BoutonTele() }
        Column(Modifier.widthIn(max = 460.dp).padding(horizontal = 26.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Spacer(Modifier.height(4.dp))
            if (m.direct) Logo(m.image, m.titre, Modifier.fillMaxWidth(0.62f).aspectRatio(1.5f)) else Affiche(m.image, m.titre, Modifier.width(200.dp).aspectRatio(2f / 3f), 18.dp, nom = false)
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) { Texte(m.titre, taille = 26, titre = true, lignes = 2, centre = true); if (m.sous.isNotBlank()) Texte(m.sous, taille = 15, couleur = Brume, lignes = 2, centre = true) }
            val err = e.erreur
            if (err != null) Texte(err, taille = 15, couleur = LucarneColors.Danger, lignes = 4, centre = true)
            else if (e.fini && m.suivant != null) { Texte(if (e.compte > 0) "Épisode suivant dans ${e.compte} s" else "Épisode terminé", taille = 15, couleur = Brume); Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Bouton("Épisode suivant", principal = true, icone = Signe.SUIVANT) { Tele.suivantMaintenant() }; if (e.compte > 0) Bouton("Rester ici") { Tele.resterIci() } } }
            else if (!m.direct && e.duree > 0) { val ici = if (vise >= 0) vise else e.position
                Column { Curseur(ici.toFloat() / e.duree, Modifier.fillMaxWidth(), { vise = (it * e.duree).toLong() }) { if (vise >= 0) Tele.allerA(vise); vise = -1 }; Row { Texte(msToClock(ici), Modifier.weight(1f), taille = 13, gras = FontWeight.SemiBold); Texte("−" + msToClock((e.duree - ici).coerceAtLeast(0)), taille = 13, gras = FontWeight.SemiBold) } } }
            else Texte(e.debit ?: if (e.charge) "Connexion à la télé…" else "En direct", taille = 14, couleur = Brume)
            Row(horizontalArrangement = Arrangement.spacedBy(26.dp), verticalAlignment = Alignment.CenterVertically) {
                if (!m.direct) Rond("Reculer de 10 secondes", taille = 54.dp, onClick = { Tele.sauter(-10_000) }) { Texte("−10", taille = 15, gras = FontWeight.Bold) }
                Rond(if (e.pause) "Lecture" else "Pause", taille = 76.dp, fond = Paille, onClick = { Tele.pauseOuLecture() }) { if (e.charge && err == null) Attente(Modifier.size(46.dp)) else Dessin(if (e.pause || e.fini || err != null) Signe.LECTURE else Signe.PAUSE, Nuit, 26.dp) }
                if (!m.direct) Rond("Avancer de 10 secondes", taille = 54.dp, onClick = { Tele.sauter(10_000) }) { Texte("+10", taille = 15, gras = FontWeight.Bold) }
            }
            Row(verticalAlignment = Alignment.CenterVertically) { Texte("Volume", taille = 14, couleur = Brume); Curseur(if (vol >= 0) vol else e.volume, Modifier.weight(1f).padding(start = 14.dp), { vol = it }) { if (vol >= 0) Tele.regler(vol); vol = -1f } }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (e.sons.size > 1) Bouton("Langue", Modifier.weight(1f)) { feuille.spec = choix("Langue", e.sons, false) }
                if (e.textes.isNotEmpty()) Bouton("Sous-titres", Modifier.weight(1f)) { feuille.spec = choix("Sous-titres", e.textes, true) }
            }
            Bouton("Arrêter la diffusion", Modifier.fillMaxWidth()) { Tele.arreter() }
            Texte("La vidéo passe par ton téléphone : il peut rester verrouillé, mais garde-le allumé et sur le Wi-Fi.", Modifier.padding(bottom = 24.dp), taille = 12, couleur = Brume, lignes = 3, centre = true)
        }
    }
}

/** L'état d'un téléchargement, en un rond qu'on touche. */
@Composable
fun BoutonTelecharger(t: Telecharge?, nom: String, lancer: () -> Unit) {
    val feuille = LocalFeuille.current; val ctx = LocalContext.current; val dl = remember { if (UiMode.preview) null else Telechargements.de(ctx) }
    Box(Modifier.size(48.dp).touche(when (t?.etat) { null -> "Télécharger $nom"; EtatTelechargement.FINI -> "$nom téléchargé"; else -> "Téléchargement de $nom" }) { if (t == null) lancer() else if (dl != null) feuille.spec = menuTelecharge(t, dl) }, contentAlignment = Alignment.Center) {
        when (t?.etat) {
            null -> Dessin(Signe.TELECHARGER, Craie.copy(alpha = 0.75f), 20.dp); EtatTelechargement.FINI -> Dessin(Signe.COCHE, LucarneColors.Accent2, 18.dp); EtatTelechargement.ERREUR -> Dessin(Signe.CROIX, LucarneColors.Danger, 15.dp)
            else -> { Anneau(t.avancement); Dessin(if (t.etat == EtatTelechargement.PAUSE) Signe.PAUSE else Signe.TELECHARGER, Craie, 11.dp) }
        }
    }
}
@Composable
private fun Anneau(v: Float) = androidx.compose.foundation.Canvas(Modifier.size(30.dp)) { val e = androidx.compose.ui.graphics.drawscope.Stroke(size.width * 0.09f, cap = androidx.compose.ui.graphics.StrokeCap.Round); drawArc(Color.White.copy(alpha = 0.18f), 0f, 360f, false, style = e); drawArc(Paille, -90f, 360f * v.coerceIn(0.02f, 1f), false, style = e) }

fun menuTelecharge(t: Telecharge, dl: Telechargements, lire: (() -> Unit)? = null) = MenuSpec(t.titre, listOf(t.sous, detail(t)).filter { it.isNotBlank() }.joinToString(" · "), listOfNotNull(
    if (lire != null && t.etat == EtatTelechargement.FINI) MenuAction("Lecture") { lire() } else null,
    when (t.etat) { EtatTelechargement.ENCOURS, EtatTelechargement.ATTENTE -> MenuAction("Mettre en pause") { dl.basculer(t) }; EtatTelechargement.PAUSE, EtatTelechargement.ERREUR -> MenuAction(if (t.etat == EtatTelechargement.PAUSE) "Reprendre" else "Réessayer") { dl.basculer(t) }; else -> null },
    if (t.auto) MenuAction("Garder", "Sinon, il s'efface une fois vu") { dl.ajouter(t.copy(auto = false)) } else null,
    MenuAction("Supprimer", if (t.octets > 0) "Libère ${fmtSize(t.octets)}" else null) { dl.retirer(t) }))
fun detail(t: Telecharge) = when (t.etat) { EtatTelechargement.FINI -> fmtSize(t.octets) + if (t.auto) " · préparé" else ""; EtatTelechargement.ENCOURS -> if (t.total > 0) "${fmtSize(t.octets)} sur ${fmtSize(t.total)}" else fmtSize(t.octets); EtatTelechargement.ATTENTE -> "En attente"; EtatTelechargement.PAUSE -> "En pause"; EtatTelechargement.ERREUR -> t.motif ?: "Échec" }

/** Ce qui se regarde sans réseau : films et épisodes téléchargés, et émissions enregistrées. */
@Composable
fun EcranTelechargements(l: List<Telecharge>, vitesse: Long, enregistrements: List<Recording>, dl: Telechargements?, retour: () -> Unit, onLire: (Telecharge) -> Unit, onEnregistrement: (String) -> Unit, onSupprimer: (String) -> Unit) {
    val feuille = LocalFeuille.current
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + if (Lectures.enPetit) 80.dp else 0.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        item { Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 12.dp, top = 6.dp, end = 14.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) { Rond("Retour", onClick = retour) { Dessin(Signe.RETOUR, Craie, 17.dp) }; Column(Modifier.weight(1f).padding(start = 14.dp)) { Texte("Téléchargements", taille = 28, titre = true); val n = l.sumOf { it.octets } + enregistrements.sumOf { it.bytes }; if (n > 0) Texte(fmtSize(n) + " sur ce téléphone", taille = 13, couleur = Brume) } } }
        if (l.isEmpty() && enregistrements.isEmpty()) item { Vide("Rien pour l'instant", "Touche la flèche sur un film ou un épisode pour le regarder sans réseau. Les émissions enregistrées arrivent ici aussi.") }
        if (dl?.attendWifi == true) item { Texte("En attente du Wi-Fi. Réglages, Téléchargements pour utiliser les données mobiles.", Modifier.fillMaxWidth().padding(horizontal = marge(), vertical = 8.dp), taille = 13, couleur = Paille, lignes = 2) }
        items(l.sortedWith(compareBy({ it.etat == EtatTelechargement.FINI }, { -it.ajout })), key = { it.compte + it.id }) { t ->
            Row(Modifier.fillMaxWidth().touche(t.titre, onLong = { dl?.let { feuille.spec = menuTelecharge(t, it) { onLire(t) } } }) { if (t.etat == EtatTelechargement.FINI) onLire(t) else dl?.let { feuille.spec = menuTelecharge(t, it) } }.padding(horizontal = marge(), vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Affiche(t.image, t.titre, Modifier.width(52.dp).aspectRatio(2f / 3f), 9.dp, nom = false)
                Column(Modifier.weight(1f).padding(horizontal = 13.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) { Texte(t.titre, taille = 16, gras = FontWeight.Bold); if (t.sous.isNotBlank()) Texte(t.sous, taille = 13, couleur = Brume); Texte(detail(t) + if (t.etat == EtatTelechargement.ENCOURS && vitesse > 0) " · ${String.format(java.util.Locale.FRANCE, "%.1f", vitesse / 1e6)} Mo/s" else "", taille = 13, couleur = if (t.etat == EtatTelechargement.ERREUR) LucarneColors.Danger else Brume)
                    if (t.etat != EtatTelechargement.FINI && t.octets > 0) Barre(t.avancement, Modifier.padding(top = 4.dp).fillMaxWidth()) }
                Box(Modifier.size(44.dp).touche("Options de ${t.titre}") { dl?.let { feuille.spec = menuTelecharge(t, it) { onLire(t) } } }, contentAlignment = Alignment.Center) { Dessin(Signe.POINTS, Brume, 18.dp) }
            }
        }
        if (enregistrements.isNotEmpty()) item { TitreRangee("Enregistrements") }
        items(enregistrements, key = { "rec" + it.id }) { r ->
            fun menu() = MenuSpec(r.title, "${r.channel} · ${dateFr(r.start / 1000)} à ${hhmm(r.start / 1000)}", listOf(MenuAction("Lecture") { onEnregistrement(r.id) }, MenuAction("Supprimer", "Libère ${fmtSize(r.bytes)}") { onSupprimer(r.id) }))
            Row(Modifier.fillMaxWidth().touche(r.title, onLong = { feuille.spec = menu() }) { onEnregistrement(r.id) }.padding(horizontal = marge(), vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Logo(r.icon, r.channel, Modifier.size(72.dp, 50.dp))
                Column(Modifier.weight(1f).padding(horizontal = 13.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) { Texte(r.title, taille = 16, gras = FontWeight.Bold); Texte("${dateFr(r.start / 1000)} à ${hhmm(r.start / 1000)} · ${maxOf(1, r.durationMs / 60_000)} min · ${fmtSize(r.bytes)}", taille = 13, couleur = Brume) }
                Box(Modifier.size(44.dp).touche("Options de ${r.title}") { feuille.spec = menu() }, contentAlignment = Alignment.Center) { Dessin(Signe.POINTS, Brume, 18.dp) }
            }
        }
    }
}
