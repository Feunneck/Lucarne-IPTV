package io.lucarne.tv.bureau

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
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
import io.lucarne.tv.ui.*
import kotlinx.coroutines.launch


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
    MenuAction("Supprimer", if (t.octets > 0) "Libère ${fmtSize(t.octets)}" else null) { if (LectureEnCours.id == t.id) Lectures.app.joueur.fermer(true); dl.retirer(t) }))
fun detail(t: Telecharge) = when (t.etat) { EtatTelechargement.FINI -> fmtSize(t.octets) + if (t.auto) " · préparé" else ""; EtatTelechargement.ENCOURS -> if (t.total > 0) "${fmtSize(t.octets)} sur ${fmtSize(t.total)}" else fmtSize(t.octets); EtatTelechargement.ATTENTE -> "En attente"; EtatTelechargement.PAUSE -> "En pause"; EtatTelechargement.ERREUR -> t.motif ?: "Échec" }

/** Ce qui se regarde sans réseau : films et épisodes téléchargés, et émissions enregistrées. */
@Composable
fun EcranTelechargements(l: List<Telecharge>, vitesse: Long, enregistrements: List<Recording>, dl: Telechargements?, retour: () -> Unit, onLire: (Telecharge) -> Unit, onEnregistrement: (String) -> Unit, onSupprimer: (String) -> Unit) {
    val feuille = LocalFeuille.current
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + if (Lectures.enPetit) 80.dp else 0.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        item { Row(Modifier.fillMaxWidth().padding(top = 12.dp).padding(start = 12.dp, top = 6.dp, end = 14.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) { Rond("Retour", onClick = retour) { Dessin(Signe.RETOUR, Craie, 17.dp) }; Column(Modifier.weight(1f).padding(start = 14.dp)) { Texte("Téléchargements", taille = 28, titre = true); val n = l.sumOf { it.octets } + enregistrements.sumOf { it.bytes }; if (n > 0) Texte(fmtSize(n) + " sur ce téléphone", taille = 13, couleur = Brume) } } }
        if (l.isEmpty() && enregistrements.isEmpty()) item { Vide("Rien pour l'instant", "Clique sur la flèche d'un film ou d'un épisode pour le regarder sans réseau. Les émissions enregistrées arrivent ici aussi.") }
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
