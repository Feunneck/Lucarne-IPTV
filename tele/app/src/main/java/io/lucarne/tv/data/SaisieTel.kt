package io.lucarne.tv.data

import java.net.*

/**
 * Taper un long identifiant à la télécommande est pénible : la télé ouvre pour quelques minutes une petite page sur le Wi-Fi,
 * le téléphone la lit par un QR code et y colle le texte. Rien ne sort du réseau de la maison, et l'adresse change à chaque fois.
 */
class SaisieTel(private val titre: String, private val aide: String, private val champs: List<Champ>, private val jumeau: Jumeau? = null,
    private val recu: (Map<String, String>) -> String?) : AutoCloseable {
    /** Lucarne sur l'iPhone peut répondre à la place du formulaire : [recevoir] rend ce que l'iPhone affichera ; sans erreur, la page se ferme. */
    class Jumeau(val nom: String, val genre: String, val recevoir: (Jumelage.Recu) -> Reponse) { val cle = Jumelage.cle(); class Reponse(val erreur: String?, val id: String? = null) }
    class Champ(val cle: String, val nom: String, val secret: Boolean = false, val facultatif: Boolean = false)
    private val jeton = java.security.SecureRandom().let { r -> String(CharArray(8) { "abcdefghjkmnpqrstuvwxyz23456789"[r.nextInt(31)] }) }
    private val prise = ServerSocket(0, 8)
    val adresse: String? = ici()?.let { "http://$it:${prise.localPort}/$jeton" }
    /** Ce que dit le QR code : la clé est après le #, que les navigateurs n'envoient jamais. */
    val code: String? get() = adresse?.let { a -> a + (jumeau?.let { "#" + Jumelage.texte(it.cle) } ?: "") }
    @Volatile private var essais = 0
    /** Lucarne sur l'iPhone s'est présenté : le formulaire, qui circule en clair, n'a plus lieu d'être. */
    @Volatile private var appli = false

    init { Thread({ while (!prise.isClosed) { val s = runCatching { prise.accept() }.getOrNull() ?: break; Thread({ runCatching { s.use { it.soTimeout = 8_000; repondre(it) } } }, "lucarne-saisie").apply { isDaemon = true; start() } } }, "lucarne-saisie").apply { isDaemon = true; start() } }
    override fun close() { runCatching { prise.close() } }

    private fun repondre(s: Socket) {
        if (!(s.inetAddress.isSiteLocalAddress || s.inetAddress.isLinkLocalAddress || s.inetAddress.isLoopbackAddress)) return
        val e = s.getInputStream().buffered(); fun ligne(): String { val b = StringBuilder(); while (b.length < 4096) { val c = e.read(); if (c < 0 || c == 10) break; if (c != 13) b.append(c.toChar()) }; return b.toString() }
        val p = ligne().split(' '); if (p.size < 2) return; var n = 0; var total = 0; while (true) { val l = ligne(); if (l.isEmpty()) break; if (++total > 60) return; if (l.startsWith("content-length:", true)) n = l.substringAfter(':').trim().toIntOrNull() ?: 0 }
        if (jumeau != null && p[0] == "GET" && p[1] == "/$jeton/qui") { appli = true; envoyer(s, 200, org.json.JSONObject().put("lucarne", 1).put("nom", jumeau.nom).put("genre", jumeau.genre).toString(), "application/json"); return }
        if (jumeau != null && p[0] == "POST" && p[1] == "/$jeton/lucarne") { if (n !in 29..8_000_000) { envoyer(s, 400, "{}", "application/json"); return }
            val b = ByteArray(n); var g = 0; while (g < n) { val r = e.read(b, g, n - g); if (r < 0) return; g += r }
            val r = Jumelage.ouvrir(jumeau.cle, b)?.let(Jumelage::lire); if (r == null) { if (++essais > 20) close(); envoyer(s, 403, "{}", "application/json"); return }
            val x = synchronized(jumeau) { jumeau.recevoir(r) }; envoyer(s, 200, org.json.JSONObject().apply { x.erreur?.let { put("erreur", it) }; x.id?.let { put("id", it) } }.toString(), "application/json"); if (x.erreur == null) close(); return }
        if (p[1].trimEnd('/') != "/$jeton") { if (++essais > 20) close(); envoyer(s, 404, page("<p>Cette page n'est plus valable. Scanne à nouveau le code affiché sur la télé.</p>")); return }
        if (appli) { envoyer(s, 200, page("<h1>Continue dans Lucarne</h1><p>La connexion se termine dans l'appli, sur ton iPhone.</p>")); return }
        if (p[0] != "POST") { envoyer(s, 200, page(formulaire(null))); return }
        if (n !in 1..20_000) { envoyer(s, 400, page(formulaire("Envoi incomplet, recommence."))); return }
        val b = ByteArray(n); var g = 0; while (g < n) { val r = e.read(b, g, n - g); if (r < 0) return; g += r }
        val v = String(b).split('&').associate { it.substringBefore('=') to URLDecoder.decode(it.substringAfter('=', ""), "UTF-8").trim() }.filterKeys { k -> champs.any { it.cle == k } }
        val manque = champs.firstOrNull { !it.facultatif && v[it.cle].isNullOrBlank() }; val erreur = if (manque != null) "Il manque : ${manque.nom}." else recu(v)
        envoyer(s, 200, if (erreur != null) page(formulaire(erreur)) else page("<h1>C'est envoyé</h1><p>Regarde ta télé, la suite est à l'écran. Tu peux fermer cette page.</p>")); if (erreur == null) close()
    }
    private fun envoyer(s: Socket, code: Int, t: String, genre: String = "text/html") { val b = t.toByteArray(); s.getOutputStream().let { o -> o.write("HTTP/1.1 $code ${if (code == 200) "OK" else "Erreur"}\r\nContent-Type: $genre; charset=utf-8\r\nContent-Length: ${b.size}\r\nCache-Control: no-store\r\nReferrer-Policy: no-referrer\r\nConnection: close\r\n\r\n".toByteArray()); o.write(b); o.flush() } }
    private fun h(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace("\"", "&quot;")
    private fun formulaire(erreur: String?) = "<h1>${h(titre)}</h1>" + (if (jumeau == null) "" else OUVRIR) + "<p>${h(aide)}</p>" + (erreur?.let { "<p class=e>${h(it)}</p>" } ?: "") + "<form method=post>" + champs.joinToString("") { "<label>${h(it.nom)}<input name=${it.cle} type=${if (it.secret) "password" else "text"} autocomplete=off autocapitalize=none autocorrect=off spellcheck=false></label>" } + "<button>Envoyer à la télé</button></form>"
    private fun page(c: String) = "<!doctype html><html lang=fr><meta charset=utf-8><meta name=viewport content=\"width=device-width,initial-scale=1\"><title>Lucarne</title><style>body{margin:0;background:#0f1a17;color:#f3efe6;font:17px/1.45 system-ui,sans-serif}main{max-width:460px;margin:auto;padding:36px 22px}h1{font-size:27px;margin:0 0 10px}p{color:#9daaa3}.e{color:#eb9a5e}label{display:block;margin:18px 0 0;font-size:14px;color:#9daaa3}input{box-sizing:border-box;width:100%;margin-top:6px;padding:14px;font-size:17px;color:#f3efe6;background:#1a2824;border:1px solid #4a5c55;border-radius:12px}button{margin-top:26px;width:100%;padding:15px;font-size:17px;font-weight:600;border:0;border-radius:14px;background:#f8d987;color:#0f1a17}.b{margin:22px 0 26px;padding:16px;text-align:center;font-weight:600;border-radius:14px;background:#f8d987;color:#0f1a17;text-decoration:none}</style><main>$c</main></html>"

    companion object {
        /** Lu avec l'appareil photo de l'iPhone : la page propose d'ouvrir Lucarne, qui a déjà tout. */
        private const val OUVRIR = "<a class=b id=l style=display:none>Ouvrir dans Lucarne</a><p class=o id=o style=display:none>Ou remplis à la main :</p><script>if(location.hash.length>20&&/iPhone|iPad|Macintosh/.test(navigator.userAgent)){l.href='aura://copier?a='+encodeURIComponent(location.href.split('#')[0])+'&k='+location.hash.slice(1);l.style.display=o.style.display='block'}</script>"
        /** L'adresse par où cet appareil sort vraiment ; sinon la première du réseau local (un PC a souvent des cartes réseau virtuelles). */
        fun ici(): String? = runCatching { DatagramSocket().use { it.connect(InetAddress.getByName("192.0.2.1"), 9); it.localAddress } }.getOrNull()?.takeIf { it is Inet4Address && it.isSiteLocalAddress }?.hostAddress ?: parcourir()
        private fun parcourir(): String? = runCatching { NetworkInterface.getNetworkInterfaces().asSequence().filter { it.isUp && !it.isLoopback && !it.isVirtual && !it.name.startsWith("tun") && !it.name.startsWith("rmnet") }.flatMap { it.inetAddresses.asSequence() }.filterIsInstance<Inet4Address>().firstOrNull { it.isSiteLocalAddress }?.hostAddress }.getOrNull()
    }
}
