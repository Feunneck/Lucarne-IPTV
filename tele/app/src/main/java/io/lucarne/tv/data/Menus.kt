package io.lucarne.tv.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Les menus que chacun affiche ou non. L'accueil et les réglages restent toujours là : sans eux, rien ne permettrait de revenir. */
enum class Menu(val nom: String, val detail: String) {
    DIRECT("Direct", "Chaînes en direct et replay"), GUIDE("Guide", "Programmes des prochains jours"), FILMS("Films", "Le catalogue de films"), SERIES("Séries", "Le catalogue de séries"),
    SPORT("Sport", "Calendrier des matchs, et sa rangée d'accueil"), TWITCH("Twitch", "Chaînes suivies et directs"), FAVORIS("Favoris", "Tes chaînes, films et séries gardés"), RECHERCHE("Recherche", "Dans tout le catalogue");

    companion object {
        private val _caches = MutableStateFlow<Set<Menu>>(emptySet()); @Volatile private var qui: String? = null
        private fun sp(ctx: Context) = ctx.applicationContext.getSharedPreferences("menus", Context.MODE_PRIVATE)
        private fun cle() = "caches" + qui.orEmpty().let { if (it.isEmpty()) "" else "~$it" }
        private val ENFANT = setOf(SPORT, TWITCH)
        /** Ceux que l'utilisateur a masqués sur cet appareil, profil par profil. */
        val caches: StateFlow<Set<Menu>> get() = _caches
        fun profil(ctx: Context, p: Personne) { if (qui == p.id) return; qui = p.id; val v = runCatching { sp(ctx).getString(cle(), null) }.getOrNull(); _caches.value = if (v == null && p.enfant) ENFANT else lire(v) }
        fun lire(s: String?): Set<Menu> = s.orEmpty().split(',').mapNotNull { n -> entries.firstOrNull { it.name == n } }.toSet()
        fun cacher(ctx: Context, m: Menu, oui: Boolean) { val v = if (oui) _caches.value + m else _caches.value - m; _caches.value = v; sp(ctx).edit().putString(cle(), v.joinToString(",") { it.name }).apply() }
        /** Essais et captures. */
        fun poser(v: Set<Menu>) { _caches.value = v }
    }
}

/** Le code à quatre chiffres qui protège les catégories adultes et les réglages sensibles. Gardé en empreinte salée, jamais en clair. */
object CodeParental {
    private fun sp(ctx: Context) = ctx.applicationContext.getSharedPreferences("parental", Context.MODE_PRIVATE)
    private fun empreinte(sel: String, c: String): String { val f = javax.crypto.SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1"); return f.generateSecret(javax.crypto.spec.PBEKeySpec(c.toCharArray(), sel.toByteArray(), 20_000, 160)).encoded.joinToString("") { "%02x".format(it) } }
    fun actif(ctx: Context) = sp(ctx).contains("code")
    fun poser(ctx: Context, c: String?) { if (c == null) sp(ctx).edit().clear().apply() else { val s = java.util.UUID.randomUUID().toString(); sp(ctx).edit().putString("code", "$s:${empreinte(s, c)}").remove("rates").remove("attendre").apply() } }
    /** Secondes à attendre après cinq erreurs ; 0 si l'on peut essayer. */
    fun attente(ctx: Context, now: Long = System.currentTimeMillis()) = ((sp(ctx).getLong("attendre", 0) - now + 999) / 1000).coerceIn(0, 300).toInt()
    fun bon(ctx: Context, c: String): Boolean {
        val (s, e) = sp(ctx).getString("code", null)?.split(':')?.takeIf { it.size == 2 } ?: return true; if (attente(ctx) > 0) return false
        val ok = empreinte(s, c) == e; val n = if (ok) 0 else sp(ctx).getInt("rates", 0) + 1
        sp(ctx).edit().putInt("rates", n % 5).apply { if (n >= 5) putLong("attendre", System.currentTimeMillis() + 60_000) }.apply(); return ok
    }
}
