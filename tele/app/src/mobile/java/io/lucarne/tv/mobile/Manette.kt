package io.lucarne.tv.mobile

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.lucarne.tv.data.Http
import io.lucarne.tv.data.PhoneLink
import io.lucarne.tv.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/** Le téléphone comme télécommande de Lucarne sur la télé : un code à taper une fois, puis des touches par le Wi-Fi de la maison. */
class Manette(ctx: Context) {
    data class Tele(val id: String, val nom: String, val cle: String, val hote: String, val port: Int)
    data class Vue(val nom: String, val hote: String, val port: Int)
    private val app = ctx.applicationContext; private val sp = app.getSharedPreferences("teles", Context.MODE_PRIVATE); private val nsd by lazy { app.getSystemService(Context.NSD_SERVICE) as NsdManager }
    private val http by lazy { Http.shared.newBuilder().connectTimeout(3, java.util.concurrent.TimeUnit.SECONDS).callTimeout(6, java.util.concurrent.TimeUnit.SECONDS).build() }
    var teles by mutableStateOf(lire()); private set; val vues = mutableStateListOf<Vue>(); var mot by mutableStateOf<String?>(null)
    private var ecoute: NsdManager.DiscoveryListener? = null
    private fun lire() = runCatching { JSONArray(sp.getString("liste", "[]")).let { a -> (0 until a.length()).map { a.getJSONObject(it) }.map { Tele(it.getString("i"), it.getString("n"), io.lucarne.tv.data.Secret.open(it.getString("c")).orEmpty(), it.getString("h"), it.getInt("p")) } }.filter { it.cle.isNotEmpty() } }.getOrDefault(emptyList())
    private fun garder(l: List<Tele>) { teles = l; sp.edit().putString("liste", JSONArray(l.map { JSONObject().put("i", it.id).put("n", it.nom).put("c", io.lucarne.tv.data.Secret.seal(it.cle)).put("h", it.hote).put("p", it.port) }).toString()).apply() }
    fun oublier(t: Tele) = garder(teles.filter { it.id != t.id })

    fun chercher(oui: Boolean) { if (!oui) { ecoute?.let { runCatching { nsd.stopServiceDiscovery(it) } }; ecoute = null; return }; if (ecoute != null) return; vues.clear(); val main = android.os.Handler(android.os.Looper.getMainLooper())
        val file = ArrayDeque<NsdServiceInfo>(); var occupe = false
        // Android ne résout qu'une annonce à la fois
        fun suivante() { if (occupe) return; val s = file.removeFirstOrNull() ?: return; occupe = true
            @Suppress("DEPRECATION") runCatching { nsd.resolveService(s, object : NsdManager.ResolveListener { override fun onResolveFailed(i: NsdServiceInfo, e: Int) { main.post { occupe = false; suivante() } }
                override fun onServiceResolved(i: NsdServiceInfo) { main.post { occupe = false; i.host?.hostAddress?.let { h -> val v = Vue(i.serviceName, if (':' in h) "[${h.substringBefore('%')}]" else h, i.port); vues.removeAll { it.nom == v.nom }; vues += v; teles.firstOrNull { it.nom == v.nom && (it.hote != v.hote || it.port != v.port) }?.let { t -> garder(teles.map { x -> if (x.id == t.id) x.copy(hote = v.hote, port = v.port) else x }) } }; suivante() } } }) }.onFailure { occupe = false } }
        val l = object : NsdManager.DiscoveryListener { override fun onDiscoveryStarted(t: String) {}; override fun onDiscoveryStopped(t: String) {}; override fun onStartDiscoveryFailed(t: String, e: Int) { main.post { ecoute = null } }; override fun onStopDiscoveryFailed(t: String, e: Int) {}
            override fun onServiceLost(i: NsdServiceInfo) { main.post { vues.removeAll { it.nom == i.serviceName } } }; override fun onServiceFound(i: NsdServiceInfo) { main.post { file += i; suivante() } } }
        ecoute = l; runCatching { nsd.discoverServices(PhoneLink.SERVICE, NsdManager.PROTOCOL_DNS_SD, l) }.onFailure { ecoute = null } }

    private suspend fun appel(r: Request): Pair<Int, String> = withContext(Dispatchers.IO) { runCatching { http.newCall(r).execute().use { it.code to it.body?.string().orEmpty() } }.getOrDefault(0 to "") }
    /** null : c'est relié. */
    suspend fun relier(v: Vue, code: String): String? { val (c, t) = appel(Request.Builder().url("http://${v.hote}:${v.port}/lier?code=$code&nom=" + java.net.URLEncoder.encode(android.os.Build.MODEL ?: "Téléphone", "UTF-8")).build())
        if (c == 200) { val o = runCatching { JSONObject(t) }.getOrNull() ?: return "Réponse inattendue de la télé."; garder(teles.filter { it.id != o.optString("id") } + Tele(o.optString("id"), v.nom, o.getString("cle"), v.hote, v.port)); return null }
        return when (c) { 403 -> "Ce code n'est pas le bon."; 409 -> "Aucun code n'est affiché sur la télé."; else -> "La télé ne répond pas. Lucarne doit être ouverte dessus." } }
    /** Une fiche à ouvrir part avec l'empreinte du compte : la télé refuse si elle n'a pas le même. */
    suspend fun ouvrir(t: Tele, c: io.lucarne.tv.data.Account, route: String) = envoyer(t, "ouvrir", route, io.lucarne.tv.data.PhoneProtocol.accountMark(c, t.cle))
    suspend fun envoyer(t: Tele, k: String, v: String, compte: String? = null): Boolean { val x = teles.firstOrNull { it.id == t.id } ?: t
        suspend fun vers(h: String, p: Int) = appel(Request.Builder().url("http://$h:$p/commande").header("X-Cle", x.cle).post(JSONObject().put(k, v).apply { if (compte != null) put("compte", compte) }.toString().toRequestBody("application/json".toMediaType())).build()).first
        var c = vers(x.hote, x.port)
        // Son adresse a pu changer, ou deux télés du même modèle échanger la leur.
        if (c == 0 || c == 401) for (v in vues.toList()) if (v.hote != x.hote || v.port != x.port) { val d = vers(v.hote, v.port); if (d != 0 && d != 401) { c = d; garder(teles.map { if (it.id == x.id) it.copy(hote = v.hote, port = v.port) else it }); break } }
        mot = when (c) { 200 -> null; 401 -> "Cette télé ne connaît plus ce téléphone : relie-la à nouveau."; 404 -> "Mets Lucarne à jour sur la télé."; 409 -> "Ouvre Lucarne sur la télé."; 412 -> "La télé n'a pas le même compte."; else -> "La télé ne répond pas. Lucarne doit être ouverte, sur le même Wi-Fi." }; return c == 200 }
    companion object { @Volatile private var unique: Manette? = null; fun de(c: Context) = unique ?: Manette(c).also { unique = it } }
}

/** « Ouvrir sur la télé », dans une fiche : seulement si une télé est reliée. */
@Composable
fun BoutonManette(repo: io.lucarne.tv.data.Repository, route: String, modifier: Modifier = Modifier) { if (UiMode.preview) return; val m = Manette.de(LocalContext.current); val t = m.teles.firstOrNull() ?: return; val scope = rememberCoroutineScope(); val dire = rememberDire()
    Bouton("Ouvrir sur la télé", modifier, icone = Signe.TELE) { repo.compteActif?.let { c -> scope.launch { if (m.ouvrir(t, c, route)) dire("Ouvert sur ${t.nom}") else dire(m.mot.orEmpty()) } } } }

@Composable
fun EcranManette(retour: () -> Unit, m: Manette = Manette.de(LocalContext.current)) {
    val scope = rememberCoroutineScope(); var ici by remember { mutableStateOf(m.teles.firstOrNull()) }; var vers by remember { mutableStateOf<Manette.Vue?>(null) }; var code by remember { mutableStateOf("") }; var erreur by remember { mutableStateOf<String?>(null) }; var q by remember { mutableStateOf("") }
    if (!UiMode.preview) DisposableEffect(Unit) { m.chercher(true); onDispose { m.chercher(false) } }; BackHandler { retour() }
    val t = ici; fun touche(k: String) { if (t != null) scope.launch { m.envoyer(t, "touche", k) } }
    LazyColumn(Modifier.fillMaxSize().background(Nuit), horizontalAlignment = Alignment.CenterHorizontally, contentPadding = PaddingValues(bottom = 40.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding())) { item { Column(Modifier.widthIn(max = 460.dp).fillMaxWidth().statusBarsPadding().padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) { Rond("Retour", onClick = retour) { Dessin(Signe.RETOUR, Craie, 17.dp) }; Texte("Télécommande", Modifier.weight(1f).padding(start = 14.dp), taille = 27, titre = true) }
        if (t != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { for (x in m.teles) Pastille(x.nom, x.id == t.id) { ici = x } }
            m.mot?.let { Texte(it, taille = 14, couleur = LucarneColors.Danger, lignes = 3) }
            // la croix : une grande roue, le centre valide
            Box(Modifier.align(Alignment.CenterHorizontally).padding(vertical = 8.dp).size(270.dp).background(LucarneColors.Card, CircleShape).border(1.dp, Color.White.copy(alpha = 0.10f), CircleShape)) {
                for ((k, a, n) in listOf(Triple("haut", Alignment.TopCenter, "▲"), Triple("bas", Alignment.BottomCenter, "▼"), Triple("gauche", Alignment.CenterStart, "◀"), Triple("droite", Alignment.CenterEnd, "▶"))) Box(Modifier.align(a).size(if (k == "haut" || k == "bas") 130.dp else 78.dp, if (k == "haut" || k == "bas") 78.dp else 130.dp).touche(k) { touche(k) }, contentAlignment = Alignment.Center) { Texte(n, taille = 19, couleur = Craie.copy(alpha = 0.75f)) }
                Box(Modifier.align(Alignment.Center).size(104.dp).touche("Valider") { touche("ok") }.background(Paille, CircleShape), contentAlignment = Alignment.Center) { Texte("OK", taille = 21, gras = FontWeight.Bold, couleur = Nuit) }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) { Bouton("Retour", Modifier.weight(1f)) { touche("retour") }; Bouton("Menu", Modifier.weight(1f)) { touche("menu") }; Bouton("Pause", Modifier.weight(1f)) { touche("lecture") } }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) { Bouton("Chaîne −", Modifier.weight(1f)) { touche("chaine-") }; Bouton("Chaîne +", Modifier.weight(1f)) { touche("chaine+") } }
            Champ(q, { q = it }, "Chercher sur la télé", loupe = true, clavier = KeyboardOptions(imeAction = ImeAction.Search), actions = KeyboardActions(onSearch = { if (q.isNotBlank()) scope.launch { if (m.envoyer(t, "chercher", q.trim())) q = "" } }))
        } else Texte("Pilote Lucarne sur ta télé depuis ce téléphone : touches, recherche au clavier, et « Ouvrir sur la télé » depuis une fiche.", taille = 15, couleur = Brume, lignes = 4)
        val neuves = m.vues.filter { v -> m.teles.none { it.nom == v.nom } }
        Column(Modifier.fillMaxWidth().background(LucarneColors.Card.copy(alpha = 0.72f), RoundedCornerShape(18.dp)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Texte(if (t == null) "Relier une télé" else "Télés reliées", taille = 18, titre = true); if (neuves.isEmpty() && t == null) Texte("Ouvre Lucarne sur la télé, sur le même Wi-Fi. Elle apparaît ici toute seule.", taille = 14, couleur = Brume, lignes = 3)
            for (v in neuves) { Row(Modifier.fillMaxWidth().touche(v.nom) { vers = if (vers == v) null else v; code = ""; erreur = null }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) { Texte(v.nom, Modifier.weight(1f), taille = 16, gras = FontWeight.SemiBold); Texte("Relier", taille = 14, couleur = Paille) }
                if (vers == v) { Texte("Sur la télé : Réglages, Sauvegarde, « Relier un téléphone ». Tape ici le code affiché.", taille = 13, couleur = Brume, lignes = 3); Champ(code, { code = it.filter(Char::isDigit).take(4); if (code.length == 4) scope.launch { erreur = m.relier(v, code); if (erreur == null) { ici = m.teles.lastOrNull(); vers = null } else code = "" } }, "Code à 4 chiffres", clavier = KeyboardOptions(keyboardType = KeyboardType.NumberPassword)); erreur?.let { Texte(it, taille = 14, couleur = LucarneColors.Danger, lignes = 2) } } }
            for (x in m.teles) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Texte(x.nom, Modifier.weight(1f), taille = 16); Texte("Oublier", Modifier.touche("Oublier ${x.nom}") { m.oublier(x); if (ici?.id == x.id) ici = m.teles.firstOrNull() }.padding(10.dp), taille = 14, couleur = Brume) }
        }
    } } }
}
