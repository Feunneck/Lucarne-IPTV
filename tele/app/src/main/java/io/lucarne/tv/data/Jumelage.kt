package io.lucarne.tv.data

import android.content.Context
import android.os.Build
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * « Se connecter avec mon iPhone » : cet appareil affiche un QR code avec son adresse et une clé neuve ; Lucarne sur l'iPhone le lit, demande
 * confirmation, puis envoie le compte, les clés et les favoris, chiffrés avec cette clé (AES-GCM). La clé n'existe que dans l'image : elle ne passe jamais par le réseau.
 */
object Jumelage {
    private const val SCEAU = "lucarne-1"
    /** Le nom que l'utilisateur a donné à l'appareil ; à défaut, son modèle. */
    @Volatile var nom: String? = null
    val appareil get() = (nom?.takeIf { it.isNotBlank() } ?: Build.MODEL ?: "Lucarne").take(40)
    class Recu(val comptes: List<Account>, val cles: Map<String, String>, val valeurs: Map<String, Any>, val lien: Pair<String, String>?, val google: Google.Acces? = null,
        /** Le compte auquel les favoris et les reprises appartiennent ; chez un autre fournisseur, les numéros désignent d'autres titres. */ val marque: String? = null, /** Le prénom du profil, pour un appareil neuf. */ val moi: Personne? = null)

    fun cle(): ByteArray = ByteArray(32).also { java.security.SecureRandom().nextBytes(it) }
    fun texte(k: ByteArray): String = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(k)
    private fun machine(mode: Int, k: ByteArray, sel: ByteArray) = Cipher.getInstance("AES/GCM/NoPadding").apply { init(mode, SecretKeySpec(k, "AES"), GCMParameterSpec(128, sel)); updateAAD(SCEAU.toByteArray()) }
    fun fermer(k: ByteArray, t: ByteArray): ByteArray { val sel = ByteArray(12).also { java.security.SecureRandom().nextBytes(it) }; return sel + machine(Cipher.ENCRYPT_MODE, k, sel).doFinal(t) }
    /** null : autre clé, ou envoi abîmé. */
    fun ouvrir(k: ByteArray, d: ByteArray): ByteArray? = if (d.size < 29) null else runCatching { machine(Cipher.DECRYPT_MODE, k, d.copyOf(12)).doFinal(d, 12, d.size - 12) }.getOrNull()

    fun lire(d: ByteArray): Recu? = runCatching {
        val o = JSONObject(d.decodeToString()); require(o.getInt("version") == 1)
        val c = o.optJSONArray("comptes") ?: JSONArray(); val k = o.optJSONObject("cles") ?: JSONObject(); val l = o.optJSONObject("lien")
        Recu((0 until minOf(c.length(), 20)).mapNotNull { compte(c.getJSONObject(it)) }, k.keys().asSequence().associateWith { k.getString(it).trim() }.filterValues { it.isNotEmpty() },
            o.optJSONObject("valeurs")?.let { PrefsCodec.decode(it.toString()) }.orEmpty().filterKeys { it in PhoneProtocol.SHARED },
            l?.let { it.getString("cle") to it.getString("nom") }?.takeIf { Regex("[0-9a-f]{48}").matches(it.first) }, o.optJSONObject("google")?.let(Google.Acces::lire), o.optString("marque").ifBlank { null }, Personne.moi(o.optJSONObject("moi")))
    }.getOrNull()?.takeIf { it.comptes.isNotEmpty() || it.cles.isNotEmpty() || it.valeurs.isNotEmpty() || it.lien != null }
    fun objet(a: Account): JSONObject = if (M3u.est(a)) JSONObject().put("nom", a.name).put("liste", M3u.liste(a)).put("guide", M3u.guide(a)) else JSONObject().put("nom", a.name).put("serveur", a.host).put("utilisateur", a.user).put("motDePasse", a.pass)
    fun compte(o: JSONObject): Account? { val nom = o.optString("nom").trim().take(40)
        M3u.lien(o.optString("liste"))?.let { return M3u.compte(it, o.optString("guide").trim(), nom) }
        val h = LoginLink.host(o.optString("serveur")) ?: return null; val u = o.optString("utilisateur").trim(); val p = o.optString("motDePasse").trim()
        return if (u.isEmpty() || p.isEmpty()) null else Account(h, u, p, nom) }

    /** Ce que l'appareil avait, plus ce qui arrive : rien ne se perd, et la reprise la plus récente gagne. */
    fun melanger(ici: Map<String, Any>, la: Map<String, Any>): Map<String, Any> = ici + la.filterKeys { it in PhoneProtocol.SHARED }.mapValues { (k, v) -> val a = ici[k]
        if (v is Set<*> && a is Set<*>) a + v else if (k == "continue" && v is String && a is String) reprises(a, v) else v }
    private fun reprises(a: String, b: String): String = runCatching { val x = JSONObject(a); val y = JSONObject(b)
        for (k in y.keys()) { val n = y.getJSONObject(k); if (x.optJSONObject(k)?.optLong("t") ?: 0 < n.optLong("t")) x.put(k, n) }; x.toString() }.getOrDefault(b)

    /** Rien n'est gardé tant que le serveur n'a pas dit oui depuis cet appareil. Rend ce qui ne va pas, ou null. */
    suspend fun poser(ctx: Context, prefs: Prefs, r: Recu, essayer: suspend (Account) -> Unit): String? {
        r.comptes.firstOrNull()?.let { a ->
            try { essayer(a) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { return e.message ?: "Ton serveur ne répond pas depuis cet appareil." }
            r.comptes.drop(1).reversed().forEach { prefs.saveAccount(it) }; prefs.saveAccount(a)
        }
        r.moi?.let { if (prefs.moi() == null) prefs.nommer(it.nom, it.couleur) }; poserCles(ctx, r.cles)
        if (r.valeurs.isNotEmpty() && !prefs.inDemo() && (r.marque == null || prefs.account.first()?.let { Nuage.marque(it) } == r.marque)) { val ici = prefs.exportValues(); prefs.importValues(melanger(ici, r.valeurs)) }
        return null
    }
    private fun trakt(ctx: Context) = Trakt(ctx.getSharedPreferences("trakt", Context.MODE_PRIVATE))
    /** Les clés que l'utilisateur a saisies lui-même. Les jetons Trakt et Twitch restent sur l'appareil : ils ne servent qu'à un seul à la fois. */
    fun cles(ctx: Context): Map<String, String> = mapOf("tmdb" to (if (TmdbKey.custom(ctx)) TmdbKey.get(ctx) else null), "opensubtitles" to SubsKey.get(ctx), "twitch" to Twitch.de(ctx).let { t -> t.client.takeIf { it != Twitch.CLIENT } }, "trakt" to trakt(ctx).cles)
        .mapNotNull { (k, v) -> v?.takeIf { it.isNotBlank() }?.let { k to it } }.toMap()
    fun poserCles(ctx: Context, c: Map<String, String>) { c["tmdb"]?.let { TmdbKey.set(ctx, it) }; c["opensubtitles"]?.let { SubsKey.set(ctx, it) }; c["twitch"]?.let { Twitch.de(ctx).client = it }
        c["trakt"]?.split(' ')?.takeIf { it.size == 2 }?.let { (a, b) -> val t = trakt(ctx); if (!t.pret) t.poserCles(a, b) } }
    fun retirerCles(ctx: Context, k: Set<String>) { if ("tmdb" in k) TmdbKey.set(ctx, null); if ("opensubtitles" in k) SubsKey.set(ctx, null); if ("twitch" in k) Twitch.de(ctx).let { it.oublier(); it.client = "" }; if ("trakt" in k) trakt(ctx).oublier(true) }
    /** Ce que l'écran de connexion donne à [SaisieTel]. [fini] est appelé une fois le compte en place ; [telephone] relie aussi l'iPhone pour la suite. */
    fun jumeau(ctx: Context, prefs: Prefs, genre: String, telephone: PhoneLink?, google: SynchroGoogle?, essayer: suspend (Account) -> Unit, fini: () -> Unit) = SaisieTel.Jumeau(appareil, genre) { r ->
        val e = runCatching { kotlinx.coroutines.runBlocking { kotlinx.coroutines.withTimeoutOrNull(40_000) { poser(ctx, prefs, r, essayer).orEmpty() } ?: "Ton serveur met trop de temps à répondre depuis cet appareil." } }.getOrElse { "Rien n'a été changé : ${it.message ?: "erreur inconnue"}" }
        if (e.isNotEmpty()) SaisieTel.Jumeau.Reponse(e) else { val id = r.lien?.let { (c, n) -> telephone?.adopter(c, n) }; r.google?.let { g -> google?.adopter(g) }; fini(); SaisieTel.Jumeau.Reponse(null, id) }
    }
}
