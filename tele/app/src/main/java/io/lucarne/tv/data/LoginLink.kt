package io.lucarne.tv.data

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Ce que l'on tape ou colle à la connexion : une adresse avec ou sans « http:// », ou le lien M3U complet du fournisseur. */
object LoginLink {
    private fun url(s: String) = s.trim().let { if (it.isEmpty() || it.any(Char::isWhitespace)) null else if (it.startsWith("http://", true) || it.startsWith("https://", true)) it else "http://$it" }?.toHttpUrlOrNull()

    /** « serveur.tld:8080/player_api.php » → « http://serveur.tld:8080 ». */
    fun host(s: String): String? = url(s)?.let { u ->
        val path = u.encodedPath.trimEnd('/').let { if (it.endsWith(".php")) it.substringBeforeLast('/') else it }
        u.scheme + "://" + u.host.let { if (':' in it) "[$it]" else it } + (if (u.port == okhttp3.HttpUrl.defaultPort(u.scheme)) "" else ":${u.port}") + path }

    /** Lien contenant les identifiants : (adresse, utilisateur, mot de passe). */
    fun read(s: String): Triple<String, String, String>? {
        val u = url(s) ?: return null
        val a = u.queryParameter("username"); val b = u.queryParameter("password")
        return if (a.isNullOrBlank() || b.isNullOrBlank()) null else host(s)?.let { Triple(it, a, b) }
    }
}
