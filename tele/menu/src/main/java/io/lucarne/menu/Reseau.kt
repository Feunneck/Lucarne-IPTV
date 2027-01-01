package io.lucarne.menu

import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.time.LocalDateTime
import java.util.Locale
import java.util.concurrent.TimeUnit

object Reseau {
    val http: OkHttpClient by lazy { OkHttpClient.Builder().connectTimeout(8, TimeUnit.SECONDS).readTimeout(12, TimeUnit.SECONDS).build() }
    /** Code (0 : pas de réseau) et corps. */
    fun demander(url: String, entetes: Map<String, String> = emptyMap(), envoi: Map<String, String>? = null): Pair<Int, String> = try {
        val r = Request.Builder().url(url); entetes.forEach { (k, v) -> r.header(k, v) }
        if (envoi != null) r.post(FormBody.Builder().also { f -> envoi.forEach { (k, v) -> f.add(k, v) } }.build())
        http.newCall(r.build()).execute().use { it.code to it.body?.string().orEmpty() }
    } catch (e: Exception) { 0 to "" }
}

class Ville(val nom: String, val region: String, val lat: Double, val lon: Double)
/** [lever] et [coucher] en minutes depuis minuit. */
class Meteo(val degres: Int, val code: Int, val jour: Boolean, val lever: Int, val coucher: Int, val a: Long)

/** Open-Meteo : gratuit, sans compte ni clé. Il ne reçoit que la position de la ville choisie, arrondie à une dizaine de kilomètres. */
object Previsions {
    fun villes(nom: String): List<Ville>? {
        val (c, t) = Reseau.demander("https://geocoding-api.open-meteo.com/v1/search?count=6&language=fr&name=" + URLEncoder.encode(nom.trim(), "UTF-8"))
        return if (c == 200) runCatching { lireVilles(t) }.getOrNull() else null
    }
    fun lireVilles(t: String): List<Ville> = JSONObject(t).optJSONArray("results")?.let { a -> (0 until a.length()).map { a.getJSONObject(it) } }.orEmpty().map { o ->
        Ville(o.getString("name"), listOf(o.optString("admin2"), o.optString("admin1"), o.optString("country")).filter { it.isNotBlank() }.distinct().take(2).joinToString(", "), o.getDouble("latitude"), o.getDouble("longitude")) }

    fun chercher(v: Ville): String? {
        fun r(d: Double) = String.format(Locale.US, "%.1f", d)
        val (c, t) = Reseau.demander("https://api.open-meteo.com/v1/forecast?latitude=${r(v.lat)}&longitude=${r(v.lon)}&current=temperature_2m,weather_code,is_day&daily=sunrise,sunset&timezone=auto&forecast_days=1")
        return if (c == 200 && lire(t, 0) != null) t else null
    }
    fun lire(t: String, a: Long): Meteo? = runCatching {
        val o = JSONObject(t); val c = o.getJSONObject("current"); val d = o.getJSONObject("daily")
        fun min(k: String) = LocalDateTime.parse(d.getJSONArray(k).getString(0)).let { it.hour * 60 + it.minute }
        Meteo(Math.round(c.getDouble("temperature_2m")).toInt(), c.getInt("weather_code"), c.optInt("is_day", 1) == 1, min("sunrise"), min("sunset"), a)
    }.getOrNull()
}

class Direct(val login: String, val nom: String, val jeu: String, val titre: String, val spectateurs: Int, val image: String?)

/** Chaînes suivies en direct, par l'API officielle de Twitch, en lecture seule. */
class Twitch(private val m: Memoire) {
    class Code(val appareil: String, val code: String, val adresse: String, val pause: Int, val expire: Int)
    val pret get() = m.twitchId.isNotBlank()
    val relie get() = m.jeton != null
    fun oublier() { m.jeton = null; m.relance = null; m.twitchUser = null; m.twitchNom = null }

    /** null : identifiant refusé ou pas de réseau. */
    fun demanderCode(): Code? {
        val (c, t) = Reseau.demander("https://id.twitch.tv/oauth2/device", envoi = mapOf("client_id" to m.twitchId, "scopes" to DROITS))
        if (c != 200) return null
        return runCatching { JSONObject(t).let { Code(it.getString("device_code"), it.getString("user_code"), it.optString("verification_uri", "https://www.twitch.tv/activate"), maxOf(3, it.optInt("interval", 5)), it.optInt("expires_in", 1800)) } }.getOrNull()
    }
    enum class Reponse { ATTENTE, RELIE, REFUS }
    /** Le code a-t-il été validé sur le téléphone ? À rappeler toutes les [Code.pause] secondes. */
    fun verifier(d: Code): Reponse {
        val (c, t) = Reseau.demander("https://id.twitch.tv/oauth2/token", envoi = mapOf("client_id" to m.twitchId, "scopes" to DROITS, "device_code" to d.appareil, "grant_type" to "urn:ietf:params:oauth:grant-type:device_code"))
        if (c != 200) return if (enAttente(c, t)) Reponse.ATTENTE else Reponse.REFUS
        val o = runCatching { JSONObject(t) }.getOrNull() ?: return Reponse.REFUS
        // Le code ne sert qu'une fois : on garde le jeton tout de suite, le nom du compte viendra après.
        m.jeton = o.optString("access_token").ifBlank { return Reponse.REFUS }; m.relance = o.optString("refresh_token"); m.twitchUser = null; m.twitchNom = null
        quiEstCe(); return Reponse.RELIE
    }
    private fun quiEstCe(): String? {
        m.twitchUser?.let { return it }
        val (c, t) = Reseau.demander("https://id.twitch.tv/oauth2/validate", mapOf("Authorization" to "OAuth ${m.jeton ?: return null}"))
        if (c == 401) return if (renouveler()) quiEstCe() else null
        val v = if (c == 200) runCatching { JSONObject(t) }.getOrNull() else null
        m.twitchUser = v?.optString("user_id"); m.twitchNom = v?.optString("login"); return m.twitchUser
    }
    /** null : pas de réponse, on garde ce qui est affiché. */
    @Synchronized   // un jeton de relance ne sert qu'une fois : jamais deux renouvellements à la fois
    fun directs(): List<Direct>? {
        val u = quiEstCe() ?: return null
        for (essai in 0..1) {
            val j = m.jeton ?: return null
            val (c, t) = Reseau.demander("https://api.twitch.tv/helix/streams/followed?first=30&user_id=$u", mapOf("Client-Id" to m.twitchId, "Authorization" to "Bearer $j"))
            if (c == 200) return runCatching { lire(t, System.currentTimeMillis()) }.getOrNull()
            if (c != 401 || essai == 1 || !renouveler()) return null
        }
        return null
    }
    private fun renouveler(): Boolean {
        val (c, t) = Reseau.demander("https://id.twitch.tv/oauth2/token", envoi = mapOf("grant_type" to "refresh_token", "client_id" to m.twitchId, "refresh_token" to m.relance.orEmpty()))
        if (refuse(c, t)) oublier()
        if (c != 200) return false
        val o = runCatching { JSONObject(t) }.getOrNull() ?: return false
        m.jeton = o.optString("access_token").ifBlank { return false }; o.optString("refresh_token").ifBlank { null }?.let { m.relance = it }
        return true
    }
    companion object {
        private const val DROITS = "user:read:follows"
        fun enAttente(c: Int, t: String) = c == 0 || c == 429 || c >= 500 || t.contains("authorization_pending") || t.contains("slow_down")
        /** Twitch a vraiment retiré l'accès ; une panne ne doit pas délier le compte. */
        fun refuse(c: Int, t: String) = (c == 400 || c == 401) && t.contains("refresh token", ignoreCase = true)
        fun lire(t: String, a: Long): List<Direct> = JSONObject(t).getJSONArray("data").let { l -> (0 until l.length()).map { l.getJSONObject(it) } }.distinctBy { it.optString("user_login") }.map { o ->
            Direct(o.getString("user_login"), o.optString("user_name").ifBlank { o.getString("user_login") }, o.optString("game_name"), o.optString("title"), o.optInt("viewer_count"),
                // l'adresse change toutes les cinq minutes, sinon l'aperçu resterait figé
                o.optString("thumbnail_url").replace("{width}", "440").replace("{height}", "248").takeIf { it.startsWith("https") }?.let { "$it?t=${a / 300_000}" })
        }.sortedByDescending { it.spectateurs }
        fun compte(n: Int): String = when { n >= 10_000 -> "${n / 1000} k"; n >= 1000 -> "${n / 1000},${n % 1000 / 100} k".replace(",0 k", " k"); else -> "$n" }
    }
}
