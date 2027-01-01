package io.lucarne.tv.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.serialization.json.*
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request

/**
 * Twitch par son API officielle : connexion par code (le mot de passe ne passe jamais par Lucarne), chaînes suivies, directs
 * les plus regardés, recherche. Droit demandé : lire la liste des chaînes suivies, rien d'autre.
 */
class Twitch(private val p: SharedPreferences, private val demander: (Request) -> Pair<Int, String> = ::envoyer) {
    class Code(val appareil: String, val code: String, val adresse: String, val pause: Int, val expire: Int)
    data class Direct(val login: String, val nom: String, val jeu: String, val titre: String, val spectateurs: Int, val apercu: String?, val depuis: Long = 0, val langue: String = "")
    data class Chaine(val login: String, val nom: String, val avatar: String?, val enDirect: Boolean, val jeu: String)
    data class Jeu(val id: String, val nom: String, val affiche: String?)
    enum class Reponse { ATTENTE, RELIE, REFUS }

    var client: String get() = p.getString("client", null)?.takeIf { it.isNotBlank() } ?: CLIENT; set(v) { p.edit().putString("client", v.trim()).apply() }
    val pret get() = client.isNotBlank()
    /** L'appli a son propre identifiant : l'utilisateur n'a rien à créer. */
    val fourni get() = CLIENT.isNotBlank()
    private var jeton: String? get() = Secret.open(p.getString("jeton", null)); set(v) = p.edit().putString("jeton", v?.let(Secret::seal)).apply()
    private var relance: String? get() = Secret.open(p.getString("relance", null)); set(v) = p.edit().putString("relance", v?.let(Secret::seal)).apply()
    private var user: String? get() = p.getString("user", null); set(v) = p.edit().putString("user", v).apply()
    var nom: String? get() = p.getString("nom", null); private set(v) = p.edit().putString("nom", v).apply()
    val relie get() = !p.getString("jeton", null).isNullOrEmpty()
    fun oublier() { val j = jeton; p.edit().remove("jeton").remove("relance").remove("user").remove("nom").apply(); if (j != null) runCatching { demander(Request.Builder().url("$ID/revoke").post(FormBody.Builder().add("client_id", client).add("token", j).build()).build()) } }

    private fun poster(u: String, vararg v: Pair<String, String>) = demander(Request.Builder().url(u).post(FormBody.Builder().apply { v.forEach { add(it.first, it.second) } }.build()).build())
    private fun objet(t: String) = runCatching { Json.parseToJsonElement(t).jsonObject }.getOrNull()
    private fun JsonObject.s(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull.orEmpty()
    private fun JsonObject.n(k: String) = (this[k] as? JsonPrimitive)?.intOrNull ?: 0

    /** null : identifiant refusé, ou pas de réseau. */
    fun demanderCode(): Code? { val (c, t) = poster("$ID/device", "client_id" to client, "scopes" to DROITS); if (c != 200) return null
        return objet(t)?.let { Code(it.s("device_code"), it.s("user_code"), it.s("verification_uri").ifBlank { "https://www.twitch.tv/activate" }, maxOf(3, it.n("interval")), it.n("expires_in").takeIf { n -> n > 0 } ?: 1800) }?.takeIf { it.code.isNotBlank() } }
    fun verifier(d: Code): Reponse {
        val (c, t) = poster("$ID/token", "client_id" to client, "scopes" to DROITS, "device_code" to d.appareil, "grant_type" to "urn:ietf:params:oauth:grant-type:device_code")
        if (c != 200) return if (c == 0 || c == 429 || c >= 500 || "authorization_pending" in t || "slow_down" in t) Reponse.ATTENTE else Reponse.REFUS
        val o = objet(t) ?: return Reponse.REFUS; val j = o.s("access_token").ifBlank { return Reponse.REFUS }
        // le code ne sert qu'une fois : le jeton est gardé tout de suite, le nom du compte vient après
        jeton = j; relance = o.s("refresh_token"); user = null; nom = null; quiEstCe(); return Reponse.RELIE
    }
    private fun quiEstCe(): String? { user?.let { return it }
        val (c, t) = demander(Request.Builder().url("$ID/validate").header("Authorization", "OAuth ${jeton ?: return null}").build()); if (c == 401) return if (renouveler()) quiEstCe() else null
        val o = if (c == 200) objet(t) else null; user = o?.s("user_id")?.ifBlank { null }; nom = o?.s("login")?.ifBlank { null }; return user }
    /** Un jeton de relance ne sert qu'une fois : jamais deux renouvellements à la fois. */
    @Synchronized private fun renouveler(avant: String? = jeton): Boolean { if (jeton != avant) return jeton != null
        val (c, t) = poster("$ID/token", "grant_type" to "refresh_token", "client_id" to client, "refresh_token" to relance.orEmpty())
        // accès retiré par l'utilisateur ; une simple panne ne délie pas le compte
        if ((c == 400 || c == 401) && t.contains("refresh token", true)) p.edit().remove("jeton").remove("relance").remove("user").remove("nom").apply()
        if (c != 200) return false; val o = objet(t) ?: return false; jeton = o.s("access_token").ifBlank { return false }; o.s("refresh_token").ifBlank { null }?.let { relance = it }; return true }
    /** null : pas de réponse, on garde ce qui est affiché. */
    private fun lire(chemin: String, vararg q: Pair<String, String>): List<JsonObject>? {
        for (essai in 0..1) { val j = jeton ?: return null
            val (c, t) = demander(Request.Builder().url("https://api.twitch.tv/helix/$chemin".toHttpUrl().newBuilder().apply { q.forEach { addQueryParameter(it.first, it.second) } }.build()).header("Client-Id", client).header("Authorization", "Bearer $j").build())
            if (c == 200) return (objet(t)?.get("data") as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty(); if (c != 401 || essai == 1 || !renouveler(j)) return null }
        return null }
    private fun direct(o: JsonObject, quart: Long) = Direct(o.s("user_login"), o.s("user_name").ifBlank { o.s("user_login") }, o.s("game_name"), o.s("title"), o.n("viewer_count"),
        // l'adresse change toutes les cinq minutes, sinon l'aperçu resterait figé
        o.s("thumbnail_url").replace("{width}", "440").replace("{height}", "248").takeIf { it.startsWith("https") }?.let { "$it?t=$quart" }, runCatching { java.time.Instant.parse(o.s("started_at")).epochSecond }.getOrDefault(0), o.s("language"))
    private val quart get() = System.currentTimeMillis() / 300_000

    fun suivis(): List<Direct>? { val u = quiEstCe() ?: return null; return lire("streams/followed", "first" to "100", "user_id" to u)?.map { direct(it, quart) }?.filter { it.login.isNotBlank() }?.distinctBy { it.login }?.sortedByDescending { it.spectateurs } }
    fun tendances(langue: String? = "fr", jeu: String? = null): List<Direct>? = lire("streams", *listOfNotNull("first" to "60", langue?.let { "language" to it }, jeu?.let { "game_id" to it }).toTypedArray())?.map { direct(it, quart) }?.filter { it.login.isNotBlank() }?.distinctBy { it.login }
    fun jeux(): List<Jeu>? = lire("games/top", "first" to "40")?.map { Jeu(it.s("id"), it.s("name"), it.s("box_art_url").replace("{width}", "285").replace("{height}", "380").takeIf { u -> u.startsWith("https") }) }
    fun chercher(t: String): List<Chaine>? = lire("search/channels", "query" to t, "first" to "30")?.map { Chaine(it.s("broadcaster_login"), it.s("display_name"), it.s("thumbnail_url").takeIf { u -> u.startsWith("https") }, (it["is_live"] as? JsonPrimitive)?.booleanOrNull == true, it.s("game_name")) }?.sortedByDescending { it.enDirect }

    companion object {
        private const val ID = "https://id.twitch.tv/oauth2"
        private const val DROITS = "user:read:follows"
        /** L'identifiant public de Lucarne chez Twitch. Vide : chacun saisit le sien. */
        val CLIENT: String get() = io.lucarne.tv.BuildConfig.TWITCH_CLIENT_ID
        @Volatile private var unique: Twitch? = null
        fun de(ctx: Context): Twitch = unique ?: synchronized(this) { unique ?: Twitch(ctx.applicationContext.getSharedPreferences("twitch", Context.MODE_PRIVATE)).also { unique = it } }
        private fun envoyer(r: Request): Pair<Int, String> = runCatching { Http.shared.newCall(r).execute().use { it.code to it.body?.string().orEmpty() } }.getOrDefault(0 to "")
        /** « monstercat », « @Monstercat » ou « https://www.twitch.tv/monstercat » : le nom de la chaîne. */
        fun nomDe(s: String): String? = s.trim().removePrefix("@").let { if ("twitch.tv/" in it) it.substringAfter("twitch.tv/").substringBefore('/').substringBefore('?') else it }.lowercase().takeIf { Regex("[a-z0-9_]{2,25}").matches(it) }
        fun compte(n: Int): String = when { n >= 10_000 -> "${n / 1000} k"; n >= 1000 -> "${n / 1000},${n % 1000 / 100} k".replace(",0 k", " k"); else -> "$n" }

        /** La page du lecteur officiel. Twitch exige de connaître le site qui l'affiche : ici l'appareil lui-même. */
        const val ORIGINE = "https://localhost"
        fun page(login: String, commandes: Boolean) = """<!doctype html><html><head><meta name="viewport" content="width=device-width,initial-scale=1"><style>html,body,#v{margin:0;height:100%;background:#000;overflow:hidden}iframe{border:0;width:100%;height:100%}</style></head><body><div id="v"></div><script src="https://player.twitch.tv/js/embed/v1.js"></script><script>
function dire(m){try{window.Lucarne&&Lucarne.dire(m)}catch(e){}try{webkit.messageHandlers.lucarne.postMessage(m)}catch(e){}}
var p;try{p=new Twitch.Player("v",{channel:"$login",width:"100%",height:"100%",parent:["localhost"],autoplay:true,muted:false,controls:$commandes});
p.addEventListener(Twitch.Player.READY,function(){dire("pret");p.setMuted(false)});p.addEventListener(Twitch.Player.PLAYING,function(){dire("lecture")});p.addEventListener(Twitch.Player.PAUSE,function(){dire("pause")});p.addEventListener(Twitch.Player.OFFLINE,function(){dire("fini")});p.addEventListener(Twitch.Player.ENDED,function(){dire("fini")});}catch(e){dire("erreur")}
function basculer(){p.isPaused()?p.play():p.pause()}
function qualites(){return JSON.stringify(p.getQualities().map(function(q){return[q.group,q.name]}).concat([["",p.getQuality()]]))}
</script></body></html>"""
        fun chat(login: String) = "https://www.twitch.tv/embed/$login/chat?parent=localhost&darkpopout"
    }
}
