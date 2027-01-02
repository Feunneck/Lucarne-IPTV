package io.lucarne.menu

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

sealed class Etape {
    object Cherche : Etape()
    class Guide(val refus: Adb.Refus) : Etape()
    class Pret(val b: Bilan, val fait: String? = null) : Etape()
    class Travail(val titre: String, val nom: String, val i: Int, val sur: Int) : Etape()
}

/** Le ménage continue si l'on quitte la page : couper vingt applis ne s'arrête pas au milieu. */
class ChefMenage(private val ctx: Context, private val m: Memoire) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val cle = CleTele(ctx.filesDir)
    private val tous by lazy { Menage.catalogue(ctx.assets.open("menage.json").bufferedReader().readText()) }
    private var fixes: Set<String>? = null
    private var travail: Job? = null; private var lourd = false
    var etape by mutableStateOf<Etape>(Etape.Cherche); private set
    /** Ce qu'on a coché ou décoché soi-même. */
    var cochees by mutableStateOf<Map<String, Boolean>>(emptyMap()); private set
    /** Une appli qu'on avait coupée et qui est revenue est recochée d'office. */
    fun cochee(x: Inutile) = cochees[x.paquet] ?: (x.cocher || x.paquet in m.coupees)
    fun cocherTout(l: List<Inutile>, oui: Boolean) { cochees = cochees + l.associate { it.paquet to oui } }
    fun cocher(x: Inutile) { cochees = cochees + (x.paquet to !cochee(x)) }

    /** [demander] : l'utilisateur est devant la télé et peut répondre à sa question. */
    fun voir(demander: Boolean = false) { this.demander = demander; faire { ecran(it, null) } }
    /** La page n'est plus à l'écran : un redémarrage qui attendait son heure n'aura pas lieu au milieu d'un film. */
    fun renoncer() { renonce = true }
    @Volatile private var renonce = false
    @Volatile private var demander = false
    private fun ecran(a: Adb, fait: String?) { val (b, f) = Menage.regarder(a, tous, fixes); fixes = f; noterControle(b.la.map { it.paquet }.toSet(), b.coupes); etape = Etape.Pret(b, fait) }
    private fun noterControle(la: Set<String>, coupes: Set<String>) { m.revenues = m.coupees.count { it in la && it !in coupes }; m.controle = System.currentTimeMillis(); m.systeme = android.os.Build.FINGERPRINT }
    /** Sans rien demander à personne : après une mise à jour de la télé, ou une fois par semaine, ce qu'on avait coupé l'est-il toujours ? */
    fun controler() {
        if (m.coupees.isEmpty()) { m.revenues = 0; return }
        if ((m.systeme == android.os.Build.FINGERPRINT && System.currentTimeMillis() - m.controle < 7 * 86_400_000L)) return
        if (!tour.tryLock()) return
        try { Adb.ouvrir(cle, false).use { a -> val (off, la) = Menage.coupees(a); noterControle(la, off) } } catch (e: Exception) { /* débogage fermé, clé illisible : on réessaiera */ } finally { tour.unlock() }
    }
    private val demarrage = android.provider.Settings.Global.getInt(ctx.contentResolver, android.provider.Settings.Global.BOOT_COUNT, -1)
    /** Gardé sur la télé : si le menu est relancé entre-temps, elle aura quand même le temps d'enregistrer. */
    private var dernier = m.change(demarrage).takeIf { it <= android.os.SystemClock.elapsedRealtime() } ?: 0L
    /** Des applis ont changé depuis le dernier démarrage : redémarrer finit le travail. */
    val aRedemarrer get() = dernier > 0
    private fun change() { dernier = android.os.SystemClock.elapsedRealtime(); m.noterChange(demarrage, dernier) }
    /** Une seule conversation à la fois avec la télé. */
    private val tour = Mutex()
    private suspend fun parler(f: (Adb) -> Unit) = tour.withLock {
        try { Adb.ouvrir(cle, demander).use(f) }
        catch (e: Adb.Echec) { etape = Etape.Guide(e.refus) }
        catch (e: Exception) { etape = Etape.Guide(Adb.Refus.AUTRE) }
    }
    /** Un long travail : [titre] remplace la liste tout de suite, aucun appui ne se perd. */
    private fun faire(titre: String? = null, f: (Adb) -> Unit) {
        if (travail?.isActive == true && (titre == null || lourd)) return
        lourd = titre != null
        if (titre != null) etape = Etape.Travail(titre, "", 0, 0) else if (etape !is Etape.Pret) etape = Etape.Cherche
        travail = scope.launch { parler(f) }
    }
    /** Un petit réglage : la ligne change aussitôt, la télé suit dans l'ordre des appuis. [f] dit si la télé a accepté. */
    private fun vite(vu: (Bilan) -> Bilan, rendu: (Bilan) -> Bilan, f: (Adb) -> Boolean) {
        maj(vu); scope.launch { parler { maj(if (f(it)) vu else rendu) } }
    }
    @Synchronized private fun maj(f: (Bilan) -> Bilan) { (etape as? Etape.Pret)?.let { etape = Etape.Pret(f(it.b), it.fait) } }
    fun couper() { val b = (etape as? Etape.Pret)?.b ?: return; val l = b.la.filter { cochee(it) && it.paquet !in b.coupes && it.paquet !in b.proteges }; if (l.isEmpty()) return
        faire("Je coupe") { a -> val faites = try { Menage.couper(a, l, { i, x -> etape = Etape.Travail("Je coupe", x.nom, i, l.size) }, { p -> m.coupees = m.coupees + p; change() }) } catch (e: java.io.IOException) { etape = Etape.Guide(Adb.Refus.AUTRE); return@faire }
            Thread.sleep(1500); val (n, _) = Menage.regarder(a, tous, fixes); noterControle(n.la.map { it.paquet }.toSet(), n.coupes)
            etape = Etape.Pret(n, if (faites.isEmpty()) "La télé a refusé : elle protège ces applis." else "${compte(faites.size)}. Mémoire libre : ${taille(b.libre)} avant, ${taille(n.libre)} maintenant.") } }
    fun remettre(p: Collection<String>) { cochees = cochees + p.associateWith { false }; val rendue = { x: String -> m.coupees = m.coupees - x; change() }
        if (p.size == 1) { val x = p.first(); vite({ it.copy(coupes = it.coupes - x) }, { it.copy(coupes = it.coupes + x) }) { a -> Menage.remettre(a, p, fait = rendue); x !in m.coupees } }
        else faire("Je remets") { a -> Menage.remettre(a, p, { i, x -> etape = Etape.Travail("Je remets", tous.firstOrNull { it.paquet == x }?.nom ?: x, i, p.size) }, rendue); ecran(a, if (p.none { it in m.coupees }) "Tout est comme avant." else "Certaines applis ne sont pas revenues. Réessaie.") } }
    fun animations(oui: Boolean) = vite({ it.copy(rapide = oui) }, { it }) { Menage.animations(it, oui); true }
    fun accueil() = faire("J'active le bouton Accueil") { Menage.accueil(it); Thread.sleep(600); ecran(it, "Le bouton Accueil ouvre maintenant ce menu.") }
    fun veille() = faire("J'installe l'écran de veille") { Menage.veille(it); ecran(it, "La lucarne est ton écran de veille.") }
    fun caches() { val avant = (etape as? Etape.Pret)?.b?.place ?: 0; faire("Je vide les fichiers temporaires") { a -> Menage.caches(a); val (n, _) = Menage.regarder(a, tous, fixes)
        etape = Etape.Pret(n, if (n.place > avant) "${taille(n.place - avant)} de place retrouvée." else "Il n'y avait rien à vider.") } }
    /** Si plus rien ne répond avec le filtre, on revient aussitôt en arrière. */
    fun filtre(oui: Boolean) = faire(if (oui) "J'essaie le filtre" else "Je retire le filtre") { a -> Menage.filtre(a, oui); Thread.sleep(3000)
        val marche = !oui || (1..3).any { runCatching { java.net.InetAddress.getAllByName("${System.currentTimeMillis()}.github.io"); true }.getOrDefault(false).also { ok -> if (!ok) Thread.sleep(1500) } }
        if (!marche) Menage.filtre(a, false); ecran(a, if (!marche) "Ta connexion n'accepte pas ce filtre : je l'ai retiré." else if (oui) "Le filtre est en place. Une appli ne s'ouvre plus ? Retire-le ici." else "Le filtre est retiré.") }
    fun retenir(p: String, oui: Boolean) { fun Bilan.avec(r: Boolean) = copy(retenues = if (r) retenues + p else retenues - p)
        vite({ it.avec(oui) }, { it.avec(!oui) }) { a -> change(); Menage.retenir(a, p, oui) == oui } }
    /** Android note ses changements avec retard : on lui laisse le temps, sinon le ménage serait oublié au démarrage. */
    fun redemarrer() { renonce = false; faire("La télé enregistre les changements") { a ->
        val sur = Menage.patience("${android.os.Build.BRAND} ${android.os.Build.MANUFACTURER}"); var fait = ((android.os.SystemClock.elapsedRealtime() - dernier) / 1000).toInt().coerceIn(0, sur - 5)   // cinq secondes au moins pour changer d'avis
        while (fait < sur && !renonce) { etape = Etape.Travail("La télé enregistre les changements", "Redémarrage dans ${sur - fait} s. Retour pour annuler.", fait, sur); Thread.sleep(1000); fait++ }
        if (renonce) ecran(a, "Redémarrage annulé. Tu peux le faire plus tard.") else { runCatching { a.faire("reboot", 5000) }; Thread.sleep(20_000)
            // toujours là : la télé a refusé
            ecran(a, "La télé n'a pas voulu redémarrer. Débranche-la dix secondes : le ménage tiendra.") } } }

    companion object {
        fun taille(mo: Int) = if (mo >= 1024) "%.1f\u00a0Go".format(java.util.Locale.FRANCE, mo / 1024f) else "$mo\u00a0Mo"
        fun compte(n: Int) = if (n == 1) "1 appli coupée" else "$n applis coupées"
    }
}

class GestesMenage(val fermer: () -> Unit = {}, val reessayer: () -> Unit = {}, val aPropos: () -> Unit = {}, val developpeur: () -> Unit = {}, val couper: () -> Unit = {}, val cocher: (Inutile) -> Unit = {}, val remettre: (Collection<String>) -> Unit = {},
    val animations: (Boolean) -> Unit = {}, val filtre: (Boolean) -> Unit = {}, val accueil: () -> Unit = {}, val veille: () -> Unit = {}, val caches: () -> Unit = {}, val redemarrer: () -> Unit = {}, val cocherTout: (List<Inutile>, Boolean) -> Unit = { _, _ -> }, val retenir: (String, Boolean) -> Unit = { _, _ -> })

@Composable
fun PageMenage(e: Etape, cochee: (Inutile) -> Boolean, siennes: Set<String>, accueilFait: Boolean, veilleFaite: Boolean, g: GestesMenage, noms: Map<String, String> = emptyMap(), aRedemarrer: Boolean = false) {
    BackHandler(onBack = g.fermer)
    Row(Modifier.fillMaxSize().background(Teinte.Nuit).padding(start = 96.px, end = 96.px, top = 80.px)) {
        Column(Modifier.width(560.px).padding(end = 60.px)) {
            Mot("Ménage", 56, police = Titre); Spacer(Modifier.height(24.px))
            when (e) {
                is Etape.Pret -> {
                    val reste = e.b.la.filter { it.genre != Genre.CHOIX && it.paquet !in e.b.coupes && it.paquet !in e.b.proteges }
                    val revenues = siennes.count { p -> p !in e.b.coupes && e.b.la.any { it.paquet == p } }
                    Mot(e.fait ?: if (revenues > 0) if (revenues == 1) "1 appli que tu avais coupée est revenue, sans doute après une mise à jour. Elle est déjà cochée." else "$revenues applis que tu avais coupées sont revenues, sans doute après une mise à jour. Elles sont déjà cochées." else if (e.b.la.isEmpty()) "Cette télé n'a aucune appli inutile connue." else if (reste.isEmpty()) "Il n'y a plus rien d'inutile à couper." else if (reste.size == 1) "1 appli de cette télé ne te sert sans doute pas." else "${reste.size} applis de cette télé ne te servent sans doute pas.", 28, lignes = 5, interligne = 40)
                    Spacer(Modifier.height(36.px)); Jauge("Mémoire libre", e.b.libre, e.b.total); Spacer(Modifier.height(30.px))
                    Mot("Place libre : ${ChefMenage.taille(e.b.place)}", 24, couleur = Teinte.Doux); Spacer(Modifier.height(36.px))
                    Mot("Rien n'est supprimé. Une appli coupée revient d'un appui, avec ses réglages. L'accueil de Google, le Play Store, le son et les prises HDMI ne sont jamais proposés.", 23, couleur = Teinte.Brume, lignes = 9, interligne = 33)
                }
                is Etape.Guide -> Mot("Les fabricants ne laissent pas couper leurs applis. Le débogage d'Android le permet, et tout se passe dans la télé : aucun ordinateur, aucune clé USB.", 25, couleur = Teinte.Doux, lignes = 9, interligne = 36)
                is Etape.Travail -> Mot(if (e.nom.startsWith("Redémarrage")) "Retour annule le redémarrage. Les applis restent coupées." else if (e.titre != "Je coupe") "Un instant." else "Chaque appli est coupée puis vérifiée. Si la télé réagit mal, l'appli revient toute seule au bout d'une minute.", 25, couleur = Teinte.Doux, lignes = 7, interligne = 36)
                Etape.Cherche -> Mot("Je regarde ce qui tourne sur cette télé. Si elle demande d'autoriser le débogage, coche « Toujours autoriser » puis accepte.", 25, couleur = Teinte.Doux, lignes = 7, interligne = 36)
            }
        }
        Box(Modifier.weight(1f).fillMaxHeight()) { when (e) { is Etape.Pret -> Liste(e.b, cochee, siennes, accueilFait, veilleFaite, e.fait != null, aRedemarrer, g, noms); is Etape.Guide -> Guide(e.refus, g); is Etape.Travail -> Avance(e); Etape.Cherche -> Avance(null) } }
    }
}

@Composable
private fun Jauge(nom: String, libre: Int, total: Int) {
    Row(Modifier.fillMaxWidth()) { Mot(nom, 24, Modifier.weight(1f), Teinte.Doux); Mot("${ChefMenage.taille(libre)} sur ${ChefMenage.taille(total)}", 24, gras = FontWeight.SemiBold) }
    val k by animateFloatAsState(if (total > 0) libre / total.toFloat() else 0f, label = "mémoire")
    Box(Modifier.padding(top = 14.px).fillMaxWidth().height(10.px).drawBehind { val r = CornerRadius(size.height / 2); drawRoundRect(Teinte.Choisi, cornerRadius = r); drawRoundRect(Teinte.Paille, size = Size(size.width * k, size.height), cornerRadius = r) })
}

/** Le foyer reste quelque part pendant le travail : sans cela, la touche Retour n'irait nulle part. */
@Composable
private fun Avance(t: Etape.Travail?) {
    val f = remember { FocusRequester() }; LaunchedEffect(Unit) { f.poser() }
    Column(Modifier.fillMaxSize().padding(top = 8.px).focusRequester(f).touche({})) {
        Mot(t?.titre ?: "Je regarde…", 30, couleur = Teinte.Doux); Spacer(Modifier.height(12.px))
        Mot(t?.nom.orEmpty(), 44, police = Titre, lignes = 2, interligne = 54); Spacer(Modifier.height(36.px))
        if (t != null && t.sur > 0) {
            val k by animateFloatAsState((t.i + 1f) / t.sur, label = "avance")
            Box(Modifier.widthIn(max = 900.px).fillMaxWidth().height(10.px).drawBehind { val r = CornerRadius(size.height / 2); drawRoundRect(Teinte.Choisi, cornerRadius = r); drawRoundRect(Teinte.Paille, size = Size(size.width * k, size.height), cornerRadius = r) })
            if (t.nom.startsWith("Redémarrage").not()) Mot("${t.i + 1} sur ${t.sur}", 24, Modifier.padding(top = 18.px), Teinte.Brume)
        }
    }
}

@Composable
private fun Guide(r: Adb.Refus, g: GestesMenage) {
    val f = remember { FocusRequester() }; LaunchedEffect(r) { f.poser() }
    Column(Modifier.fillMaxSize()) {
        when (r) {
            Adb.Refus.ATTEND -> { Pas("1", "Une fenêtre demande d'autoriser le débogage", "Coche « Toujours autoriser », puis choisis Autoriser."); Pas("2", "Elle n'est plus là ?", "Choisis Réessayer, elle revient. Sur certaines télés, il faut d'abord couper puis remettre « Débogage USB ».") }
            Adb.Refus.AUTRE -> { Pas("1", "La télé a coupé la conversation", "Choisis Réessayer."); Pas("2", "Toujours rien ?", "Redémarre la télé. Une appli coupée à moitié s'est déjà remise toute seule.") }
            else -> { Pas("1", "Ouvre À propos, et descends jusqu'à « Build »", "Appuie sept fois dessus avec OK : la télé dit que tu es développeur."); Pas("2", "Ouvre les Options pour les développeurs", "Active « Débogage USB », ou « Débogage réseau » s'il existe. Si la télé n'a que « Débogage sans fil », elle n'est pas compatible."); Pas("3", "Reviens ici et choisis Réessayer", "La télé demande une fois ton accord : coche « Toujours autoriser ».") }
        }
        Spacer(Modifier.height(26.px))
        Row(horizontalArrangement = Arrangement.spacedBy(16.px)) {
            val ferme = r == Adb.Refus.FERME || r == Adb.Refus.CHIFFRE
            if (ferme) { Bouton("Ouvrir À propos", Modifier.focusRequester(f), ok = g.aPropos); Bouton("Options développeur", ok = g.developpeur); Bouton("Réessayer", ok = g.reessayer) }
            else { Bouton("Réessayer", Modifier.focusRequester(f), ok = g.reessayer); Bouton("Options développeur", ok = g.developpeur) }
        }
    }
}
@Composable
private fun Pas(n: String, titre: String, detail: String) = Row(Modifier.padding(bottom = 34.px), Arrangement.spacedBy(28.px)) {
    Box(Modifier.size(58.px).border(2.px, Teinte.Paille, CircleShape), Alignment.Center) { Mot(n, 28, couleur = Teinte.Paille, police = Titre) }
    Column { Mot(titre, 32, police = Titre, lignes = 2, interligne = 42); Mot(detail, 25, Modifier.padding(top = 8.px), Teinte.Doux, lignes = 4, interligne = 36) }
}
@Composable
private fun Bouton(t: String, modifier: Modifier = Modifier, fort: Boolean = false, ok: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    Box(modifier.onFocusChanged { f = it.isFocused }.touche(ok).background(if (f) Teinte.Paille else if (fort) Teinte.Choisi else Teinte.Carte, RoundedCornerShape(14.px)).padding(30.px, 20.px)) { Mot(t, 27, couleur = if (f) Teinte.Nuit else Teinte.Craie, gras = FontWeight.SemiBold) }
}

@Composable
private fun Liste(b: Bilan, cochee: (Inutile) -> Boolean, siennes: Set<String>, accueilFait: Boolean, veilleFaite: Boolean, fini: Boolean, aRedemarrer: Boolean, g: GestesMenage, noms: Map<String, String>) {
    val gardees = remember(b, noms) { b.miennes.mapNotNull { p -> noms[p]?.let { p to it } }.filter { (p, _) -> !Regex("lucarne|vpn|wireguard|zerotier|tailscale").containsMatchIn(p) }.sortedByDescending { (p, _) -> b.memoire[p] ?: 0 } }
    val f = remember { FocusRequester() }; val etat = rememberLazyListState()
    LaunchedEffect(Unit) { f.poser() }
    val n = b.la.count { cochee(it) && it.paquet !in b.coupes && it.paquet !in b.proteges }
    val miennes = siennes.filter { it in b.coupes }
    val parGenre = remember(b) { Genre.entries.mapNotNull { k -> b.la.filter { it.genre == k }.sortedWith(compareByDescending<Inutile> { b.memoire[it.paquet] ?: 0 }.thenBy { it.nom }).takeIf { it.isNotEmpty() }?.let { k to it } } }
    LazyColumn(Modifier.fillMaxSize(), etat, contentPadding = PaddingValues(bottom = 70.px), verticalArrangement = Arrangement.spacedBy(6.px)) {
        item("actions") { Row(Modifier.padding(bottom = 18.px), Arrangement.spacedBy(16.px)) {
            if (fini) Bouton("Redémarrer la télé", Modifier.focusRequester(f), ok = g.redemarrer)
            if (n > 0) Bouton(if (n == 1) "Couper l'appli cochée" else "Couper les $n applis cochées", if (fini) Modifier else Modifier.focusRequester(f), true, g.couper)
            if (miennes.isNotEmpty()) Bouton("Tout remettre", if (fini || n > 0) Modifier else Modifier.focusRequester(f)) { g.remettre(miennes) }
            if (!fini && aRedemarrer) Bouton("Redémarrer la télé", if (n > 0 || miennes.isNotEmpty()) Modifier else Modifier.focusRequester(f), ok = g.redemarrer)
            if (!aRedemarrer && !fini && n == 0 && miennes.isEmpty()) Bouton("Retour", Modifier.focusRequester(f), ok = g.fermer)
        } }
        item("t0") { Mot("Plus vive, plus discrète", 27, Modifier.padding(26.px, 14.px, 0.px, 6.px), Teinte.Paille, police = Titre) }
        if (!accueilFait) item("accueil") { Rangee("Bouton Accueil", "Ouvre ce menu à la place de l'accueil de Google, et peut éteindre la télé à l'heure dite", "Activer", false, g.accueil) }
        if (!veilleFaite) item("veille") { Rangee("Écran de veille", "Mettre la lucarne, sans passer par les réglages", "Activer", false, g.veille) }
        item("anim") { Rangee("Animations deux fois plus courtes", "Les menus de la télé répondent plus vite", if (b.rapide) "Oui" else "Non", b.rapide) { g.animations(!b.rapide) } }
        if (android.os.Build.VERSION.SDK_INT >= 28) item("dns") { val autre = b.dns != null && b.dns != Menage.FILTRE
            Rangee("Bloquer pubs et pisteurs", if (autre) "Cette télé utilise déjà ${b.dns}" else "Par le DNS gratuit d'AdGuard, qui voit alors les noms des sites demandés", if (autre) "Déjà réglé" else if (b.dns != null) "Oui" else "Non", b.dns != null) { if (!autre) g.filtre(b.dns == null) } }
        item("caches") { Rangee("Vider les fichiers temporaires", "Comptes et réglages ne bougent pas", "", false, g.caches) }
        for ((k, l) in parGenre) {
            val libres = l.filter { it.paquet !in b.coupes && it.paquet !in b.proteges }; val tout = libres.isNotEmpty() && libres.all(cochee)
            item(k.code) { if (k == Genre.CHOIX || libres.size < 2) Mot(k.titre, 27, Modifier.padding(26.px, 30.px, 0.px, 6.px), Teinte.Paille, police = Titre) else Groupe(k.titre, if (tout) "Tout garder" else "Tout cocher") { g.cocherTout(libres, !tout) } }
            items(l, key = { it.paquet }) { x ->
                val coupee = x.paquet in b.coupes; val protege = x.paquet in b.proteges && !coupee; val c = !coupee && !protege && cochee(x)
                Rangee(x.nom, listOfNotNull(x.detail.takeIf { it.isNotBlank() }, b.memoire[x.paquet]?.takeIf { it > 0 && !coupee }?.let { "$it Mo en mémoire" }, x.modeles.takeIf { it >= 10 && !coupee }?.let { "coupée sur $it modèles testés" }).joinToString(" · ").ifBlank { x.paquet },
                    when { coupee -> "Coupée"; protege -> "Protégée par la télé"; c -> "À couper"; else -> "Gardée" }, c) { if (coupee) g.remettre(listOf(x.paquet)) else if (!protege) g.cocher(x) }
            }
        }
        if (gardees.isNotEmpty() && android.os.Build.VERSION.SDK_INT >= 28) {
            item("fond") { Column(Modifier.padding(26.px, 30.px, 0.px, 6.px)) { Mot("Tes applis, quand tu ne les regardes pas", 27, couleur = Teinte.Paille, police = Titre); Mot("Une appli au repos s'ouvre comme avant, mais s'arrête dès qu'elle quitte l'écran. Laisse libre celle qui joue de la musique.", 22, Modifier.padding(top = 4.px), Teinte.Brume, lignes = 2, interligne = 30) } }
            items(gardees, key = { "f" + it.first }) { (p, nom) -> val r = p in b.retenues
                Rangee(nom, if (r) "S'arrête dès qu'elle quitte l'écran" else b.memoire[p]?.takeIf { it > 0 }?.let { "$it Mo en mémoire" } ?: "Ne tourne pas en ce moment", if (r) "Au repos" else "Libre", r) { g.retenir(p, !r) } }
        }
    }
}
@Composable
private fun Groupe(titre: String, action: String, ok: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    Row(Modifier.padding(top = 20.px).fillMaxWidth().onFocusChanged { f = it.isFocused }.touche(ok).semantics { contentDescription = "$titre, $action" }.background(if (f) Teinte.Paille else Color.Transparent, RoundedCornerShape(14.px)).padding(26.px, 12.px), verticalAlignment = Alignment.CenterVertically) {
        Mot(titre, 27, Modifier.weight(1f), if (f) Teinte.Nuit else Teinte.Paille, police = Titre); Mot(action, 22, couleur = if (f) Teinte.Nuit else Teinte.Brume)
    }
}
@Composable
private fun Rangee(nom: String, detail: String, etat: String, oui: Boolean, ok: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().onFocusChanged { f = it.isFocused }.touche(ok).semantics { contentDescription = "$nom, $etat" }.background(if (f) Teinte.Paille else Color.Transparent, RoundedCornerShape(14.px)).padding(26.px, 15.px), Arrangement.spacedBy(30.px), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Mot(nom, 27, couleur = if (f) Teinte.Nuit else Teinte.Craie, gras = FontWeight.SemiBold); if (detail.isNotBlank()) Mot(detail, 22, Modifier.padding(top = 4.px), if (f) Color(0xFF3A3A24) else Teinte.Brume, lignes = 2, interligne = 30) }
        if (etat.isNotEmpty()) { Mot(etat, 24, couleur = if (f) Teinte.Nuit else if (oui) Teinte.Paille else Teinte.Brume, gras = if (oui) FontWeight.SemiBold else FontWeight.Normal) }
    }
}
