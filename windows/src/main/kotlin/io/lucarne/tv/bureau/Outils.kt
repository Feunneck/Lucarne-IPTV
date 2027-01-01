package io.lucarne.tv.bureau

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import io.lucarne.tv.Dire
import io.lucarne.tv.LucarneApp
import io.lucarne.tv.data.*
import io.lucarne.tv.lecture.Taille
import io.lucarne.tv.ui.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

@Composable
fun Text(t: String, modifier: Modifier = Modifier, color: Color = Craie, fontSize: TextUnit = 15.sp, lineHeight: TextUnit = TextUnit.Unspecified, fontFamily: FontFamily = Outfit, fontWeight: FontWeight = FontWeight.Normal, maxLines: Int = Int.MAX_VALUE, overflow: TextOverflow = TextOverflow.Clip, textAlign: TextAlign? = null) =
    BasicText(t, modifier, TextStyle(color = color, fontSize = fontSize, lineHeight = lineHeight, fontFamily = fontFamily, fontWeight = fontWeight, textAlign = textAlign ?: TextAlign.Unspecified), maxLines = maxLines, overflow = overflow)

@Composable
fun PastillePersonne(p: Personne, taille: Dp, modifier: Modifier = Modifier) = Box(modifier.size(taille).background(Color(Personne.TEINTES[Math.floorMod(p.couleur, Personne.TEINTES.size)]), CircleShape), contentAlignment = Alignment.Center) { Text(p.initiale, fontSize = (taille.value * 0.44f).sp, fontFamily = TitleFont, color = Nuit) }

@Composable fun rememberDire(): (String) -> Unit = remember { { Dire.mot.value = it } }
val Context.lucarne get() = applicationContext as? LucarneApp

/** Ouvre une page dans le navigateur de l'ordinateur. */
fun ouvrirPage(u: String) { if (!u.startsWith("https://")) return; CoroutineScope(Dispatchers.IO).launch { runCatching { java.awt.Desktop.getDesktop().browse(java.net.URI(u)) }.onFailure { Dire.mot.value = "Le navigateur ne s'est pas ouvert." } } }

/** Une page sans barre d'adresse, pour Twitch : Edge est sur tous les Windows récents. */
fun ouvrirFenetre(u: String) { CoroutineScope(Dispatchers.IO).launch {
    val l = listOfNotNull(System.getenv("ProgramFiles(x86)"), System.getenv("ProgramFiles"), System.getenv("LOCALAPPDATA")).flatMap { listOf("$it\\Microsoft\\Edge\\Application\\msedge.exe", "$it\\Google\\Chrome\\Application\\chrome.exe") }.firstOrNull { java.io.File(it).exists() }
    if (l == null || runCatching { ProcessBuilder(l, "--app=$u", "--window-size=1280,800").start() }.isFailure) ouvrirPage(u) } }

/** Ce que les écrans demandent du lecteur : sa taille, pour lui laisser la place. */
object Lectures { lateinit var app: LucarneApp; private val j get() = if (::app.isInitialized) app.joueur else null
    val enPetit get() = j?.let { it.ouvert && it.taille == Taille.PETIT } == true; val enGrand get() = j?.let { it.ouvert && it.taille == Taille.GRAND } == true }

object Onglets { val demande = MutableStateFlow<Pair<Int, Int>?>(null) }

/** Enregistrer plus tard, depuis le guide. À l'heure dite, Lucarne ouvre la chaîne sans l'afficher et l'écrit sur le disque. */
object Programmes {
    data class Prevu(val chaine: Int, val cle: String, val nom: String, val icone: String?, val titre: String, val debut: Long, val fin: Long, val compte: String) { val id get() = "$chaine-$debut" }
    private const val MARGE = 60L; private const val APRES = 300L
    private val _liste = MutableStateFlow<List<Prevu>>(emptyList()); private var lu = false
    private fun sp(c: Context) = c.getSharedPreferences("programmes", 0)
    fun liste(c: Context): StateFlow<List<Prevu>> { if (!lu) { lu = true; _liste.value = runCatching { lire(sp(c).getString("liste", "[]")!!) }.getOrDefault(emptyList()) }; return _liste }
    fun lire(t: String): List<Prevu> = JSONArray(t).let { a -> (0 until a.length()).map { a.getJSONObject(it) }.map { o -> Prevu(o.getInt("c"), o.getString("k"), o.getString("n"), o.optString("i").ifEmpty { null }, o.getString("t"), o.getLong("d"), o.getLong("f"), o.optString("m")) } }
    fun ecrire(l: List<Prevu>) = JSONArray(l.map { JSONObject().put("c", it.chaine).put("k", it.cle).put("n", it.nom).put("i", it.icone ?: "").put("t", it.titre).put("d", it.debut).put("f", it.fin).put("m", it.compte) }).toString()
    private fun garder(c: Context, l: List<Prevu>) { _liste.value = l.sortedBy { it.debut }; sp(c).edit().putString("liste", ecrire(_liste.value)).apply() }
    /** Ce qui se chevauche ne peut pas être enregistré ensemble : rend l'autre programme, sinon null. */
    fun conflit(l: List<Prevu>, p: Prevu) = l.firstOrNull { it.id != p.id && it.debut - MARGE < p.fin + APRES && p.debut - MARGE < it.fin + APRES }
    fun ajouter(c: Context, p: Prevu) = garder(c, liste(c).value.filter { it.id != p.id } + p)
    fun retirer(c: Context, p: Prevu) = garder(c, liste(c).value.filter { it.id != p.id })

    /** Un regard toutes les dix secondes : la sortie de veille de l'ordinateur ne fait rien manquer. */
    private val prevenus = HashSet<String>()
    suspend fun veiller(app: LucarneApp) { while (true) { val t = System.currentTimeMillis() / 1000
        // la chaîne prend la place de ce qu'on regarde : on le dit une minute avant
        liste(app).value.firstOrNull { it.debut - MARGE - 60 <= t && t < it.fin }?.let { p -> if (app.joueur.ouvert && app.recordings.live.value == null && !app.joueur.memeQue(PlayerTarget.Live(p.chaine, CAT_ALL), null) && prevenus.add(p.id)) Avis.montrer("Dans une minute", "Lucarne passe sur ${p.nom} pour enregistrer « ${p.titre} ». Réglages, Programmes pour annuler") }
        liste(app).value.firstOrNull { it.debut - MARGE <= t }?.let { p -> if (t >= p.fin) { retirer(app, p); Avis.montrer(p.titre, "Pas enregistré : l'ordinateur ou Lucarne était éteint.") } else if (app.repo.catalog != null) { retirer(app, p); lancer(app, p) } }; delay(10_000) } }
    private suspend fun lancer(app: LucarneApp, p: Prevu) { val j = app.joueur; fun echec(m: String) = Avis.montrer(p.titre, "Pas enregistré : $m")
        if (app.prefs.compteEnPlace().orEmpty() != p.compte) return echec("ce programme est sur un autre compte.")
        if (app.recordings.live.value != null) return echec("un autre enregistrement est en cours.")
        val cible = PlayerTarget.Live(p.chaine, CAT_ALL); val deja = j.memeQue(cible, null); if (!deja) j.ouvrir(cible, t = Taille.CACHE)
        if (withTimeoutOrNull(45_000) { while (!j.image) { if (j.erreur != null) return@withTimeoutOrNull null; delay(300) }; true } == null) { if (!deja) j.fermer(true); return echec("la chaîne n'a pas répondu.") }
        j.enregistrer(p.titre, (p.fin + APRES) * 1000); if (app.recordings.live.value != null) Avis.montrer("Enregistrement en cours", "${p.titre}, sur ${p.nom}") else echec("la chaîne ne s'y prête pas.") }

    /** Les lignes de menu d'un programme à venir ; vide s'il est commencé. */
    fun actions(c: Context, repo: Repository, g: LiveGroup, e: EpgEntry, dire: (String) -> Unit): List<MenuAction> {
        if (e.start <= System.currentTimeMillis() / 1000 || UiMode.preview || repo.client == null) return emptyList()
        val p = Prevu(g.primary.id, g.key, g.title, g.icon, e.title, e.start, e.stop, repo.prefs.compteNow.value.orEmpty()); val l = liste(c).value
        if (l.any { it.id == p.id }) return listOf(MenuAction("Ne plus enregistrer", "Prévu de ${hhmm(p.debut)} à ${hhmm(p.fin)}") { retirer(c, p) })
        val x = conflit(l, p)
        return listOf(MenuAction("Enregistrer", if (x != null) "Remplace « ${x.titre} », à la même heure" else "Lucarne doit rester ouvert, même réduit, et l'ordinateur allumé") { if (x != null) retirer(c, x); ajouter(c, p); dire("Enregistrement prévu à ${hhmm(p.debut)}") })
    }
}

/** Une notification de Windows, près de l'horloge. */
object Avis { var montrer: (String, String) -> Unit = { a, b -> Dire.mot.value = "$a : $b" } }

/** La fenêtre : devant ou non, et comment quitter pour de bon. */
object Presence { var active by mutableStateOf(true); var quitter: () -> Unit = {}; var fenetre: java.awt.Window? = null }
fun reglagesPc(c: Context) = c.getSharedPreferences("bureau", 0)

/** Le choix d'un fichier, avec la fenêtre de Windows. */
suspend fun choisirFichier(titre: String, ecrire: Boolean): java.io.File? = withContext(Dispatchers.Main) {
    val d = java.awt.FileDialog(Presence.fenetre as? java.awt.Frame, titre, if (ecrire) java.awt.FileDialog.SAVE else java.awt.FileDialog.LOAD); d.file = if (ecrire) "Lucarne-preferences.json" else "*.json"; d.isVisible = true
    d.files.firstOrNull()?.let { if (ecrire && it.extension.isEmpty()) java.io.File(it.path + ".json") else it } }

/** L'ouverture avec la session Windows, réduite près de l'horloge. */
object Demarrage { private const val CLE = "Software\\Microsoft\\Windows\\CurrentVersion\\Run"; private val exe = ProcessHandle.current().info().command().orElse("").takeIf { it.endsWith("Lucarne.exe", true) }
    private val racine get() = com.sun.jna.platform.win32.WinReg.HKEY_CURRENT_USER
    val possible get() = exe != null
    val actif: Boolean get() = possible && runCatching { com.sun.jna.platform.win32.Advapi32Util.registryValueExists(racine, CLE, "Lucarne") }.getOrDefault(false)
    fun poser(oui: Boolean) { runCatching { if (oui) com.sun.jna.platform.win32.Advapi32Util.registrySetStringValue(racine, CLE, "Lucarne", "\"$exe\" --reduit") else com.sun.jna.platform.win32.Advapi32Util.registryDeleteValue(racine, CLE, "Lucarne") } } }
