package io.lucarne.tv.data

import android.content.Context
import android.content.SharedPreferences
import io.lucarne.tv.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/**
 * « Se connecter avec Google » : chacun avec son propre compte. Comptes IPTV, clés, favoris et reprises tiennent dans un seul fichier de
 * son Drive, chiffré par un code que Google ne connaît pas ([Coffret]). L'accès demandé se limite aux fichiers créés par Lucarne : elle ne voit rien d'autre, et rien ne passe par un autre serveur.
 */
class Google(private val p: SharedPreferences, private val id: String = BuildConfig.GOOGLE_ID, private val secret: String = BuildConfig.GOOGLE_SECRET, private val demander: (Request) -> Pair<Int, String> = ::envoyer) {
    class Code(val appareil: String, val code: String, val adresse: String, val pause: Int, val expire: Int)
    enum class Reponse { ATTENTE, RALENTIR, RELIE, REFUS }
    class Panne(val code: Int) : java.io.IOException(if (code == 401) "Ton compte Google n'est plus relié." else if (code == 0) "Google ne répond pas. Vérifie Internet." else "Google a répondu $code.")
    /** Un boîtier au magasin de clés cassé garderait la connexion en clair : elle n'y est pas proposée. */
    val possible get() = id.isNotBlank() && scelle; val relie get() = !p.getString("relance", null).isNullOrEmpty(); val adresse: String? get() = Secret.open(p.getString("adresse", null))
    /** Change à chaque liaison : ce que l'appareil a retenu d'une liaison d'avant ne vaut plus rien. */
    val lien: String get() = p.getString("lien", null).orEmpty()
    @Volatile private var jeton: String? = null; @Volatile private var jusque = 0L

    private fun objet(t: String) = runCatching { JSONObject(t) }.getOrDefault(JSONObject())
    private fun poster(chemin: String, vararg v: Pair<String, String>) = demander(Request.Builder().url("https://oauth2.googleapis.com/$chemin").post(FormBody.Builder().apply { v.forEach { add(it.first, it.second) } }.build()).build())
    fun demanderCode(): Code? { val (c, t) = poster("device/code", "client_id" to id, "scope" to DROITS); val o = objet(t)
        return if (c != 200 || o.optString("user_code").isEmpty()) null else Code(o.getString("device_code"), o.getString("user_code"), o.optString("verification_url").ifBlank { "https://www.google.com/device" }, maxOf(3, o.optInt("interval", 5)), o.optInt("expires_in", 1800)) }
    fun verifier(d: Code): Reponse { val (c, t) = poster("token", "client_id" to id, "client_secret" to secret, "device_code" to d.appareil, "grant_type" to "urn:ietf:params:oauth:grant-type:device_code"); val o = objet(t)
        if (c == 200) { val r = o.optString("refresh_token"); if (r.isEmpty()) return Reponse.REFUS
            // sans cette case, Google relie le compte mais refuse le fichier. Rien à révoquer : Google délierait aussi les autres appareils
            if (DOSSIER !in o.optString("scope")) return Reponse.REFUS
            garder(o); p.edit().putString("relance", Secret.seal(r)).putString("lien", java.util.UUID.randomUUID().toString()).putString("adresse", courriel(o.optString("id_token"))?.let(Secret::seal)).apply(); return Reponse.RELIE }
        return if (o.optString("error") == "slow_down") Reponse.RALENTIR else if (c == 0 || c >= 500 || o.optString("error") == "authorization_pending") Reponse.ATTENTE else Reponse.REFUS }
    private fun garder(o: JSONObject) { jeton = o.optString("access_token").ifBlank { null }; jusque = System.currentTimeMillis() + (o.optLong("expires_in", 3600) - 120) * 1000 }
    private fun courriel(t: String) = runCatching { JSONObject(String(java.util.Base64.getUrlDecoder().decode(t.split('.')[1]))).optString("email").ifBlank { null } }.getOrNull()
    @Synchronized private fun acces(force: Boolean = false): String { jeton?.takeIf { !force && System.currentTimeMillis() < jusque }?.let { return it }
        val (c, t) = poster("token", "client_id" to id, "client_secret" to secret, "refresh_token" to (Secret.open(p.getString("relance", null)) ?: run { delier(); throw Panne(401) }), "grant_type" to "refresh_token"); val o = objet(t)
        if (c == 400 && o.optString("error") == "invalid_grant") { delier(); throw Panne(401) }; if (c != 200) throw Panne(c); garder(o); return jeton ?: throw Panne(c) }
    /** Le code Lucarne et sa clé, scellés sur cet appareil. */
    var coffret: Coffret.Cle?
        get() = runCatching { val o = JSONObject(Secret.open(p.getString("coffret", null))!!); val d = java.util.Base64.getDecoder(); Coffret.Cle(o.getString("code"), d.decode(o.getString("sel")), o.getInt("tours"), d.decode(o.getString("cle"))) }.getOrNull()
        set(k) { val e = java.util.Base64.getEncoder(); p.edit().apply { if (k == null) remove("coffret") else putString("coffret", Secret.seal(JSONObject().put("code", k.code).put("sel", e.encodeToString(k.sel)).put("tours", k.tours).put("cle", e.encodeToString(k.cle)).toString())) }.apply() }
    /** La connexion entière, donnée par l'iPhone dans le même envoi chiffré que le compte : rien à valider ni à taper ici. */
    class Acces(val relance: String, val adresse: String?, val coffret: Coffret.Cle) { companion object { fun lire(o: JSONObject): Acces? = runCatching { val d = java.util.Base64.getDecoder()
        Acces(o.getString("relance").also { require(it.length in 10..2000) }, o.optString("adresse").ifBlank { null }, Coffret.Cle(o.getString("code").also { require(Coffret.nettoyer(it) == it) }, d.decode(o.getString("sel")).also { require(it.size == 16) }, o.getInt("tours"), d.decode(o.getString("cle")).also { require(it.size == 32) })) }.getOrNull() } }
    fun adopter(a: Acces) { jeton = null; p.edit().clear().putString("relance", Secret.seal(a.relance)).putString("lien", java.util.UUID.randomUUID().toString()).putString("adresse", a.adresse?.let(Secret::seal)).apply(); coffret = a.coffret }
    /** Google ne reconnaît plus cet appareil : il faudra le relier, mais son code Lucarne reste bon. */
    private fun delier() { jeton = null; p.edit().remove("relance").remove("lien").remove("adresse").apply() }
    /** Délie cet appareil ; les autres restent reliés (l'accès de chacun a été donné à part). */
    fun oublier() { jeton = null; p.edit().clear().apply() }

    private fun drive(r: Request.Builder): String { for (i in 0..1) { val (c, t) = demander(r.header("Authorization", "Bearer " + acces(i == 1)).build()); if (c in 200..299) return t; if (c != 401 || i == 1) throw Panne(c) }; throw Panne(401) }
    /** Le fichier (numéro, marque de version), ou null s'il n'existe pas encore. */
    private fun fiche(): Pair<String, String>? { val l = objet(drive(Request.Builder().url("$DRIVE/files".toHttpUrl().newBuilder().addQueryParameter("spaces", "drive").addQueryParameter("q", "appProperties has { key='lucarne' and value='1' } and trashed = false")
        .addQueryParameter("orderBy", "createdTime").addQueryParameter("fields", "files(id,headRevisionId,modifiedTime)").build()))).optJSONArray("files") ?: return null
        return l.optJSONObject(0)?.let { it.getString("id") to it.optString("headRevisionId") + it.optString("modifiedTime") } }
    fun lire(): Triple<String, String, String>? = fiche()?.let { (n, v) -> Triple(n, v, drive(Request.Builder().url("$DRIVE/files/$n?alt=media"))) }
    fun ecrire(n: String?, t: String) { val json = "application/json; charset=utf-8".toMediaType()
        if (n != null) drive(Request.Builder().url("$ENVOI/files/$n?uploadType=media&fields=id").patch(t.toRequestBody(json)))
        else drive(Request.Builder().url("$ENVOI/files?uploadType=multipart&fields=id").post(MultipartBody.Builder().setType("multipart/related".toMediaType()).addPart("""{"name":"$NOM","mimeType":"application/json","appProperties":{"lucarne":"1"}}""".toRequestBody(json)).addPart(t.toRequestBody(json)).build())) }
    fun effacer() { while (true) { val n = fiche()?.first ?: return; drive(Request.Builder().url("$DRIVE/files/$n").delete()) } }

    companion object {
        private const val DOSSIER = "https://www.googleapis.com/auth/drive.file"; private const val DROITS = "openid email $DOSSIER"; private const val NOM = "Lucarne - ne pas supprimer.json"
        private const val DRIVE = "https://www.googleapis.com/drive/v3"; private const val ENVOI = "https://www.googleapis.com/upload/drive/v3"
        private val scelle by lazy { runCatching { Secret.isSealed(Secret.seal("essai")) }.getOrDefault(false) }
        private val http by lazy { Http.shared.newBuilder().cache(null).callTimeout(40, java.util.concurrent.TimeUnit.SECONDS).build() }
        private fun envoyer(r: Request): Pair<Int, String> = runCatching { http.newCall(r).execute().use { it.code to it.body?.string().orEmpty() } }.getOrDefault(0 to "")
    }
}

/** Le contenu du fichier, le même sur toutes les versions de Lucarne. Partie pure, testée. */
object Nuage {
    class Contenu(val comptes: List<Account>, val cles: Map<String, String>, val valeurs: Map<String, Map<String, Any>>, val personnes: List<Personne> = emptyList(),
        /** Écrits par une autre version, illisibles ici : gardés tels quels, jamais pris pour des retraits. */ val autres: List<JSONObject> = emptyList(),
        /** Combien de fois chaque appareil a écrit : s'il manque une écriture, une autre l'a recouverte. */ val appareils: Map<String, Int> = emptyMap(),
        /** Le profil principal, dès qu'il a un prénom. */ val moi: Personne? = null)
    /** Sous quel nom ranger ce que l'on regarde avec ce compte ; n'en dit rien. La même personne se reconnaît à son prénom. */
    fun marque(a: Account, personne: String = ""): String { val x = if (M3u.est(a)) "m3u|" + M3u.liste(a) else "xtream|" + (M3u.hote(a.host) ?: a.host).lowercase() + "|" + a.user.lowercase()
        return PhoneProtocol.hash(x).take(16) + personne }

    fun lire(t: String): Contenu? = runCatching { val o = JSONObject(t); require(o.getString("format") == "lucarne-nuage" && o.getInt("version") == 1); val c = o.optJSONArray("comptes") ?: JSONArray(); val k = o.optJSONObject("cles") ?: JSONObject(); val v = o.optJSONObject("valeurs") ?: JSONObject()
        val lus = (0 until c.length()).map { c.getJSONObject(it) }.map { it to Jumelage.compte(it) }; val e = o.optJSONObject("appareils") ?: JSONObject()
        Contenu(lus.mapNotNull { it.second }, k.keys().asSequence().associateWith { k.getString(it) }, v.keys().asSequence().associateWith { m -> PrefsCodec.decode(v.getJSONObject(m).toString()).orEmpty().filterKeys { it in PhoneProtocol.SHARED } },
            (o.optJSONArray("personnes") ?: JSONArray()).let { l -> (0 until l.length()).map { l.getJSONObject(it) }.map { x -> Personne("", x.getString("nom").trim().take(24), x.optInt("couleur").coerceIn(0, Personne.TEINTES.size - 1), x.optBoolean("enfant")) } }.filter { it.nom.isNotEmpty() }, lus.filter { it.second == null }.map { it.first }, e.keys().asSequence().associateWith { e.getInt(it) }, Personne.moi(o.optJSONObject("moi"))) }.getOrNull()
    fun ecrire(c: Contenu): String = ranger(JSONObject().put("format", "lucarne-nuage").put("version", 1).put("comptes", JSONArray(c.comptes.map(Jumelage::objet) + c.autres)).put("appareils", JSONObject(c.appareils)).apply { c.moi?.let { put("moi", JSONObject().put("nom", it.nom).put("couleur", it.couleur)) } }.put("cles", JSONObject(c.cles))
        .put("personnes", JSONArray(c.personnes.map { JSONObject().put("nom", it.nom).put("couleur", it.couleur).put("enfant", it.enfant) }))
        // toujours dans le même ordre : un fichier identique n'est pas renvoyé
        .put("valeurs", JSONObject(c.valeurs.mapValues { (_, v) -> JSONObject(PrefsCodec.encode(v.mapValues { (_, x) -> if (x is Set<*>) textes(x).toSortedSet() else x }, 0)) })))
    fun pareil(a: String, b: String) = runCatching { memes(a) == memes(b) }.getOrDefault(false)
    private fun memes(t: String): String { val o = JSONObject(t); val c = o.optJSONArray("comptes") ?: JSONArray(); o.put("comptes", (0 until c.length()).map { ranger(c.get(it), true) }.sorted().joinToString("\n")); return ranger(o, true) }
    private fun ranger(x: Any?, simple: Boolean = false): String = when (x) { is JSONObject -> if (simple && x.optString("t") == "s" && x.optString("v").startsWith("{")) runCatching { suivi(JSONObject(x.getString("v"))) }.getOrDefault("?") else x.keys().asSequence().sorted().joinToString(",", "{", "}") { JSONObject.quote(it) + ":" + ranger(x.get(it), simple) }; is JSONArray -> (0 until x.length()).joinToString(",", "[", "]") { ranger(x.get(it), simple) }; is String -> JSONObject.quote(x); else -> x.toString() }
    /** Chaque appli écrit ses reprises à sa façon : seuls comptent le titre, la position et la date. */
    private fun suivi(o: JSONObject) = o.keys().asSequence().sorted().joinToString(",", "{", "}") { k -> val e = o.getJSONObject(k); "$k ${e.optLong("p")} ${e.optLong("t")}" }
    /** Une valeur de chaque côté, et l'empreinte de la dernière connue : celle qui a changé gagne ; null, elle a été retirée. Première rencontre : le fichier a raison, il sert déjà ailleurs. */
    fun trancher(ici: String?, la: String?, avant: String?, h: (String) -> String = PhoneProtocol::hash): String? = when { ici == la -> ici; avant == null -> la ?: ici; ici == null -> la?.takeIf { h(it) != avant }; la == null -> ici.takeIf { h(it) != avant }; h(ici) == avant -> la; else -> ici }
    /** Un profil enfant ne cesse jamais de l'être par accident. [connu] : les deux côtés étaient d'accord un jour ; [change] : c'est ici que cela a changé depuis, et [code] dit qu'un code parental y veille. */
    fun enfant(ici: Boolean, la: Boolean, connu: Boolean, change: Boolean, code: Boolean): Boolean = if (ici == la) ici else if (!connu) true else if (ici) change else !change || !code
    fun ensembles(x: Set<String>, y: Set<String>, z: Set<String>?): Set<String> = (x + y) - (z.orEmpty() - x) - (z.orEmpty() - y)

    /** Ce qui a été retiré d'un côté depuis [avant] l'est des deux ; la reprise la plus récente gagne. */
    fun fusionner(ici: Map<String, Any>, la: Map<String, Any>, avant: Map<String, Any>?): Map<String, Any> = (ici.keys + la.keys).filter { it in PhoneProtocol.SHARED }.associateWith { k -> val a = ici[k]; val b = la[k]; val v = avant?.get(k)
        if (k == "continue") reprises(a as? String, b as? String, v as? String) else { ensembles(textes(a), textes(b), avant?.let { textes(v) }) } }
    /** Le compte regardé en dernier, où que ce soit : c'est lui qui s'ouvre sur un appareil neuf. */
    fun dernier(c: Contenu): Account? = c.comptes.maxByOrNull { a -> val m = marque(a); c.valeurs.filterKeys { it.startsWith(m) }.values.maxOfOrNull { v -> runCatching { JSONObject(v["continue"] as String).let { o -> o.keys().asSequence().maxOfOrNull { o.getJSONObject(it).optLong("t") } } }.getOrNull() ?: 0L } ?: 0L }
    private fun textes(x: Any?) = (x as? Set<*>)?.map { it.toString() }?.toSet().orEmpty()
    private fun reprises(a: String?, b: String?, avant: String?): String {
        fun o(t: String?) = runCatching { JSONObject(t ?: "{}") }.getOrDefault(JSONObject())
        val x = o(a); val y = o(b); val z = o(avant); val r = JSONObject()
        for (k in x.keys().asSequence().toSet() + y.keys().asSequence().toSet()) { val i = x.optJSONObject(k); val j = y.optJSONObject(k); val seul = i ?: j!!
            // absente d'un côté : retirée là-bas si on la connaissait déjà et qu'elle n'a pas été relancée depuis
            if (i == null || j == null) { if (z.optJSONObject(k).let { it == null || seul.optLong("t") > it.optLong("t") }) r.put(k, seul) } else r.put(k, if (i.optLong("t") >= j.optLong("t")) i else j) }
        // comme partout : une seule reprise par série, quarante au plus
        val series = HashSet<String>(); val l = r.keys().asSequence().map { it to r.getJSONObject(it) }.sortedByDescending { it.second.optLong("t") }.filter { (k, _) -> series.add(if (k.startsWith("ep:")) k.substringBeforeLast(':') else k) }.take(40).toList(); return JSONObject(l.toMap()).toString() }
}

/** Garde cet appareil et le fichier Google à jour l'un avec l'autre : à l'ouverture, toutes les quelques minutes, et en quittant. */
class SynchroGoogle(private val ctx: Context, private val prefs: Prefs, val google: Google = Google(ctx.getSharedPreferences("google", Context.MODE_PRIVATE))) {
    class Etat(val relie: Boolean, val adresse: String?, val le: Long, val erreur: String? = null, val travail: Boolean = false, val code: Boolean = false, val enfants: List<String> = emptyList())
    private val sp = ctx.getSharedPreferences("google-suivi", Context.MODE_PRIVATE); private val tour = Mutex()
    private val _etat = MutableStateFlow(lu()); val etat: StateFlow<Etat> = _etat
    private fun lu(erreur: String? = null, travail: Boolean = false, code: Boolean = false) = Etat(google.relie, google.adresse, sp.getLong("le", 0), erreur, travail, code, sp.getString("enfants", "").orEmpty().split('\n').filter { it.isNotEmpty() })
    fun rafraichir() { _etat.value = lu() }
    /** Un compte vient d'arriver, ou Google d'être relié : la première mise à jour n'attend pas. */
    suspend fun guetter() = kotlinx.coroutines.flow.combine(prefs.account, etat) { a, e -> if (a != null && e.relie && !e.code) a.key else null }.let { f -> var vu: String? = null; f.collect { k -> if (k != vu) { vu = k; if (k != null) { kotlinx.coroutines.delay(3000); synchroniser() } } } }
    fun adopter(a: Google.Acces) { if (!google.possible) return; raz(); google.adopter(a); rafraichir() }
    /** Oublie ce qui a été échangé, pas ce que l'appareil a : au prochain passage, tout se complète et rien n'est pris pour un retrait. */
    private fun raz() { sp.edit().clear().apply(); java.io.File(ctx.noBackupFilesDir, "google").deleteRecursively() }
    private fun memoire(m: String) = java.io.File(java.io.File(ctx.noBackupFilesDir, "google").apply { mkdirs() }, "$m.json")

    /** Le fichier demande un code que cet appareil n'a pas, ou n'a plus. */
    open class CodeVoulu(t: String = "Le code Lucarne a changé, ou n'est pas connu de cet appareil.") : java.io.IOException(t)
    /** Effacé depuis un autre appareil, ou à la main : le recréer tout seul trahirait ce choix. */
    class Parti : CodeVoulu("Lucarne n'a plus rien dans ton Google Drive : le fichier a été effacé. Relie à nouveau cet appareil si tu veux le recréer.")
    enum class Porte { NEUVE, OUVERTE, FERMEE }
    /** Le fichier existe-t-il, et cet appareil sait-il l'ouvrir ? */
    suspend fun porte(): Porte = withContext(Dispatchers.IO) { val t = google.lire()?.third ?: return@withContext Porte.NEUVE; val f = Coffret.lire(t) ?: throw java.io.IOException(ILLISIBLE)
        if (google.coffret?.let { f.pour(it) && f.ouvrir(it) != null } == true) Porte.OUVERTE else Porte.FERMEE }
    /** Un code neuf, pour un compte Google qui n'a encore rien ; il ne sert vraiment qu'au premier envoi. */
    suspend fun neuf(): String = withContext(Dispatchers.Default) { raz(); (google.coffret ?: Coffret.cle(Coffret.code()).also { google.coffret = it }).code }
    /** Faux : ce n'est pas le bon code. */
    suspend fun ouvrirAvec(code: String): Boolean = withContext(Dispatchers.IO) { val f = google.lire()?.third?.let(Coffret::lire) ?: throw java.io.IOException(ILLISIBLE); val k = withContext(Dispatchers.Default) { Coffret.cle(code, f.sel, f.tours) }
        if (f.ouvrir(k) == null) false else { raz(); google.coffret = k; true } }
    /** Code perdu : ce que Google gardait est effacé, et un nouveau code le remplace. */
    suspend fun recommencer(): String { withContext(Dispatchers.IO) { google.effacer() }; google.coffret = null; return neuf() }
    private fun lireClair(): Triple<String, String, String>? = google.lire()?.let { (n, v, t) -> val f = Coffret.lire(t) ?: throw java.io.IOException(ILLISIBLE); val k = google.coffret ?: throw CodeVoulu(); Triple(n, v, f.ouvrir(k) ?: throw CodeVoulu()) }

    /** Juste après la connexion. Rend « prêt » si un compte IPTV est arrivé, « vide » si ce compte Google n'a encore rien. */
    suspend fun recuperer(essayer: suspend (Account) -> Unit): String? = withContext(Dispatchers.IO) { tour.withLock {
        val c = lireClair()?.third?.let { Nuage.lire(it) ?: throw java.io.IOException(ILLISIBLE) }
        if (c == null || c.comptes.isEmpty()) return@withLock "vide"
        val a = Nuage.dernier(c)!!; Jumelage.poser(ctx, prefs, Jumelage.Recu(listOf(a) + (c.comptes - a), c.cles, c.valeurs[Nuage.marque(a)].orEmpty(), null, moi = c.moi), essayer)
    } }

    /** Rend vrai si tout est à jour des deux côtés. */
    suspend fun synchroniser(): Boolean = withContext(Dispatchers.IO) {
        if (!google.relie) return@withContext false
        tour.withLock { _etat.value = lu(travail = true)
            try { repeat(3) { if (passer()) { sp.edit().putLong("le", System.currentTimeMillis()).apply(); _etat.value = lu(); return@withLock true } }; _etat.value = lu(); false }
            catch (e: kotlinx.coroutines.CancellationException) { _etat.value = lu(); throw e } catch (e: Exception) { _etat.value = lu(e.message ?: "Google ne répond pas.", code = e is CodeVoulu); false } } }
    private suspend fun passer(): Boolean {
        val actif = prefs.account.first()?.takeIf { !Demo.isDemo(it) } ?: return true; val qui = Personne.cle(prefs.personne.first()); val m = Nuage.marque(actif, qui)
        if (sp.getString("lien", null) != google.lien) { raz(); sp.edit().putString("lien", google.lien).apply() }
        val memo = JSONObject(sp.getString("memo", null) ?: "{}")
        fun su(k: String) = memo.optString(k).ifEmpty { null }
        fun liste(k: String) = if (memo.length() == 0) null else memo.optString(k).split('\n').filter { it.isNotEmpty() }.toSet()
        val f = lireClair(); if (f == null && memo.length() > 0) throw Parti()
        val la = f?.third?.let { Nuage.lire(it) ?: throw java.io.IOException(ILLISIBLE) }; val neuf = HashMap<String, String>()
        // deux appareils ont écrit au même instant et le nôtre a perdu : ce qui manque là-bas n'a pas été retiré
        val rang = la?.appareils?.get(google.lien) ?: 0; if (rang < memo.optInt("rang")) { raz(); return false }
        val sel = (google.coffret ?: throw CodeVoulu()).cle.joinToString("") { "%02x".format(it) }; fun h(x: String) = PhoneProtocol.hash("$sel|$x")
        val ici = prefs.exportValues(); val tag = PhoneProtocol.tag(ici); val miennes = ici.filterKeys { it in PhoneProtocol.SHARED }
        val avant = runCatching { PrefsCodec.decode(memoire(m).readText()) }.getOrNull()
        val tout = Nuage.fusionner(miennes, la?.valeurs?.get(m).orEmpty(), avant.takeIf { la?.valeurs?.containsKey(m) == true })
        // un film en cours écrit sa position sans arrêt : on la remplacera plus tard, mais on l'envoie déjà
        val film = Playback.active > 0; if (!film && PhoneProtocol.tag(tout) != tag && !prefs.mergeShared(tout, tag)) return false

        // comptes, mots de passe, clés et profils : ce qui a changé depuis le dernier passage gagne, d'où que cela vienne
        val miens = prefs.accounts.first().filter { !Demo.isDemo(it) }.associateBy { Nuage.marque(it) }; val leurs = la?.comptes.orEmpty().associateBy { Nuage.marque(it) }
        val gardes = (Nuage.ensembles(miens.keys, leurs.keys, liste("comptes")) + Nuage.marque(actif)).sorted()
        val comptes = gardes.mapNotNull { x -> val a = miens[x]; val b = leurs[x]; val c = b ?: a ?: return@mapNotNull null; val mdp = Nuage.trancher(a?.pass, b?.pass, su("c:$x"), ::h) ?: c.pass; neuf["c:$x"] = h(mdp)
            if (a == null) prefs.poserCompte(c.copy(pass = mdp)) else if (a.pass != mdp) prefs.poserCompte(a.copy(pass = mdp)); c.copy(pass = mdp, name = c.name.ifBlank { a?.name.orEmpty() }) }
        miens.filterKeys { it !in gardes }.values.forEach { prefs.retirerCompte(it) }
        val a = Jumelage.cles(ctx); val b = la?.cles.orEmpty(); val cles = HashMap<String, String>()
        for (k in a.keys + b.keys) { val x = a[k]; val y = b[k]
            // en changer ferait perdre la liaison Trakt ou Twitch de cet appareil : il garde la sienne
            val v = (if (x != null && y != null && (k == "trakt" || k == "twitch")) y else Nuage.trancher(x, y, su("k:$k"), ::h)) ?: continue
            cles[k] = v; neuf["k:$k"] = h(v) }
        Jumelage.poserCles(ctx, cles.filter { (k, v) -> a[k] != v && (a[k] == null || k != "trakt" && k != "twitch") }); Jumelage.retirerCles(ctx, a.keys - cles.keys)

        val moi = prefs.personnes.first().filter { it.id.isNotEmpty() }.associateBy { Personne.cle(it) }; val eux = la?.personnes.orEmpty().associateBy { Personne.cle(it.copy(id = "x")) }; val code = CodeParental.actif(ctx)
        val noms = (Nuage.ensembles(moi.keys, eux.keys, liste("personnes")) + setOf(qui).filter { it.isNotEmpty() }).sorted(); val attente = ArrayList<String>(); val places = ArrayList<String>()
        fun fiche(p: Personne) = "${p.couleur}|${p.enfant}"
        val personnes = noms.mapNotNull { x -> val i = moi[x]; val j = eux[x]; val w = Nuage.trancher(i?.let(::fiche), j?.let(::fiche), su("p:$x"), ::h) ?: (j ?: i)?.let(::fiche) ?: return@mapNotNull null
            val enfant = if (i != null && j != null) Nuage.enfant(i.enfant, j.enfant, su("p:$x") != null, su("p:$x") != h(fiche(i)), code) else w.endsWith("true")
            val p = (j ?: i)!!.copy(couleur = w.substringBefore('|').toInt(), enfant = enfant); val v = fiche(p)
            // sans code parental, on sortirait d'un profil enfant d'un simple appui : il attend dans le fichier
            if (p.enfant && !code && i?.enfant != true) { attente += p.nom; if (i != null) { places += x; su("p:$x")?.let { neuf["p:$x"] = it } }; return@mapNotNull p }
            if (i != null) { if (fiche(i) != v) prefs.garderPersonne(i.copy(couleur = p.couleur, enfant = p.enfant)); places += x }
            else { val l = prefs.personnes.first(); if (l.size >= Personne.MAX) return@mapNotNull p; prefs.garderPersonne(Personne.neuve(l, p.nom, p.enfant).copy(couleur = p.couleur)); places += x }
            neuf["p:$x"] = h(v); p }
        (moi - noms.toSet()).values.forEach { prefs.retirerPersonne(it.id) }

        // le prénom et la couleur du profil principal
        fun trait(p: Personne) = "${p.couleur}|${p.nom}"
        val mien = prefs.moi(); val sien = la?.moi; val w = Nuage.trancher(mien?.let(::trait), sien?.let(::trait), su("moi"), ::h); val fin = if (sien != null && trait(sien) == w) sien else mien ?: sien
        if (fin != null) { if (mien?.let(::trait) != trait(fin)) prefs.nommer(fin.nom, fin.couleur); neuf["moi"] = h(trait(fin)) }

        fun contenu(r: Int) = Nuage.ecrire(Nuage.Contenu(comptes, cles, la?.valeurs.orEmpty() + (m to tout), personnes, la?.autres.orEmpty(), la?.appareils.orEmpty() + if (r > 0) mapOf(google.lien to r) else emptyMap(), fin))
        var tour = rang; if (f == null || !Nuage.pareil(contenu(rang), f.third)) { tour++ // quelqu'un d'autre a écrit entre-temps : on reprend depuis ce qu'il a mis
            if (google.lire()?.second != f?.second) return false; google.ecrire(f?.first, Coffret.fermer(contenu(tour), google.coffret ?: throw CodeVoulu())) }
        // pendant un film, ce qui vient d'ailleurs n'est pas encore ici : le noter ferait croire à un retrait
        if (!film) memoire(m).writeText(PrefsCodec.encode(tout, 0))
        neuf["comptes"] = gardes.joinToString("\n"); neuf["personnes"] = places.joinToString("\n"); neuf["lien"] = google.lien; neuf["rang"] = "$tour"
        sp.edit().putString("memo", JSONObject(neuf as Map<*, *>).toString()).putString("enfants", attente.joinToString("\n")).apply(); return true
    }
    suspend fun oublier(effacer: Boolean) = withContext(Dispatchers.IO) { tour.withLock { val e = if (effacer) runCatching { google.effacer() }.exceptionOrNull()?.message else null
        if (e == null) { google.oublier(); raz() }; _etat.value = lu(e); e } }
    private companion object { const val ILLISIBLE = "Le fichier de Lucarne dans ce Google Drive est illisible. Mets Lucarne à jour." }
}
