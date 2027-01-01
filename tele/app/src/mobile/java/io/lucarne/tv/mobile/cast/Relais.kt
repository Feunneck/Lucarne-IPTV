package io.lucarne.tv.mobile.cast

import io.lucarne.tv.data.PhoneProtocol
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.OutputStream
import java.net.Inet4Address
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.Future

/** Les listes HLS du fournisseur, dont chaque adresse est remplacée par un numéro du relais. */
object Manifeste {
    fun recrire(texte: String, base: String, vers: (String) -> String): String {
        val b = java.net.URI(base); fun abs(l: String) = runCatching { b.resolve(l.replace(" ", "%20")).toString() }.getOrNull()
        return texte.lines().joinToString("\n") { ligne ->
            val l = ligne.trim()
            if (l.isEmpty()) "" else if (!l.startsWith("#")) abs(l)?.let(vers) ?: l
            // #EXT-X-KEY, #EXT-X-MEDIA, #EXT-X-MAP… portent leur adresse dans URI="…".
            else { val d = l.indexOf("URI=\""); val f = if (d < 0) -1 else l.indexOf('"', d + 5); if (f < 0) l else { val u = l.substring(d + 5, f); if (u.startsWith("data:")) l else abs(u)?.let { l.substring(0, d + 5) + vers(it) + l.substring(f) } ?: l } }
        }
    }
    fun commence(t: ByteArray, n: Int): Boolean = String(t, 0, minOf(n, 64), Charsets.UTF_8).removePrefix("\uFEFF").trimStart().let { it.startsWith("#EXTM3U") || "#EXTM3U".startsWith(it) }
    fun estListe(type: String?, url: String) = type?.contains("mpegurl", true) == true || url.substringBefore('?').endsWith(".m3u8", true)
    fun extension(u: String) = u.substringBefore('?').substringAfterLast('/').substringAfterLast('.', "").lowercase().takeIf { it.length in 1..5 && it.all(Char::isLetterOrDigit) } ?: "bin"
}

/**
 * Petit serveur sur le téléphone, réservé au Chromecast : il va chercher la vidéo chez le fournisseur et la lui repasse avec les autorisations attendues.
 * La télé ne voit que des numéros tirés au hasard : les identifiants restent dans le téléphone. Seuls les appareils du réseau local sont servis.
 */
class Relais(private val dossier: File, client: OkHttpClient, private val agent: String, private val conversion: Conversion) {
    private val http = client.newBuilder().readTimeout(30, java.util.concurrent.TimeUnit.SECONDS).callTimeout(0, java.util.concurrent.TimeUnit.SECONDS).followRedirects(true).build()
    @Volatile private var serveur: ServerSocket? = null
    @Volatile private var jeton = ""
    private val adresses = ConcurrentHashMap<String, String>(); private val numeros = ConcurrentHashMap<String, String>()
    @Volatile private var decoupage: Decoupage? = null
    @Volatile private var bande: Bande? = null
    @Volatile private var vive: BandeVive? = null
    @Volatile private var fichier: File? = null
    @Volatile private var flot: Flot? = null
    @Volatile private var sousTitres: ByteArray? = null
    /** Une seule demande à la fois lit le film : quand la télé lit ailleurs, l'ancienne cède la place. */
    @Volatile private var lien: Socket? = null
    private val atelier = Any()
    private val appels = ConcurrentHashMap<Socket, okhttp3.Call>()
    @Volatile private var propres = 0L
    /** Octets servis ou reçus depuis le début : tant que ça avance, la télé remplit sa réserve. */
    val avance get() = propres + (flot?.recus ?: 0) + (decoupage?.flot?.recus ?: 0) + (vive?.recus ?: 0)

    @Synchronized private fun demarrer(): Int {
        serveur?.takeIf { !it.isClosed }?.let { return it.localPort }
        val s = ServerSocket(0); serveur = s; jeton = UUID.randomUUID().toString().replace("-", ""); adresses.clear(); numeros.clear()
        val pool = Executors.newCachedThreadPool { r -> Thread(r, "lucarne-relais").apply { isDaemon = true } }
        Thread({ while (!s.isClosed) { val c = runCatching { s.accept() }.getOrNull() ?: break; pool.execute { c.use { runCatching { traiter(it) } }; appels.remove(c)?.cancel() } }; pool.shutdown() }, "lucarne-relais-porte").apply { isDaemon = true; start() }
        return s.localPort
    }
    @Synchronized fun couper() { decoupage?.fermer(); decoupage = null; bande = null; vive?.fermer(); vive = null; fichier = null; flot?.fermer(); flot = null; appels.values.forEach { it.cancel() }; appels.clear(); runCatching { lien?.close() }; lien = null }
    @Synchronized fun arreter() { couper(); sousTitres = null; runCatching { serveur?.close() }; serveur = null; jeton = "" }
    private fun numero(u: String): String {
        if (adresses.size > 20_000) { adresses.clear(); numeros.clear() }   // un direct produit des morceaux sans fin ; la prochaine liste redonne les siens
        return numeros.getOrPut(u) { UUID.randomUUID().toString().replace("-", "").also { adresses[it] = u } }
    }
    private fun chemin(u: String) = "/$jeton/${numero(u)}/flux.${Manifeste.extension(u)}"

    // ---- préparer : appels bloquants, jamais sur le fil de l'écran ----
    /** Une liste HLS ou un fichier du fournisseur, repassé tel quel. */
    fun servir(url: String, hote: String): String { val p = demarrer(); return "http://$hote:$p${chemin(url)}" }
    fun servir(f: File, hote: String): String { val p = demarrer(); fichier = f; return "http://$hote:$p/$jeton/f/film.${f.extension.lowercase().ifBlank { "mp4" }}" }
    /** Un MP4 du fournisseur, avec plus d'avance que n'en tiendrait la mémoire ; null si le serveur ne sait pas reprendre au milieu. */
    fun devancer(url: String, hote: String, voulu: () -> Boolean): String? {
        val p = demarrer(); val limite = System.nanoTime() + 15_000_000_000L
        val f = Flot(url, File(dossier, "flot-${System.nanoTime()}"), http, agent) { voulu() && System.nanoTime() < limite }
        if (!f.ouvrir() || !voulu()) { f.fermer(); return null }
        f.debit(1_200_000.0); flot = f; return "http://$hote:$p/$jeton/m/film.${Manifeste.extension(url)}"
    }
    /** Un MKV, sur l'appareil ou chez le fournisseur, présenté en morceaux ; null si ce fichier ne s'y prête pas. */
    fun decouper(source: Source, francais: Boolean, ajout: String?, hote: String): String? {
        val p = demarrer(); val m = Matroska.ouvrir(source); val d = m?.let { Decoupage.creer(it, francais, conversion) }?.also { it.ajout = ajout }
        // Le premier morceau de chaque son est essayé tout de suite : mieux vaut changer de méthode ici que devant une télé muette.
        if (d == null || !d.pret || d.flot?.perdu == true || !(d.reprises || !d.sonsCourants)) { source.fermer(); return null }
        decoupage = d; return "http://$hote:$p/$jeton/d/film.m3u8"
    }
    fun distant(url: String, voulu: () -> Boolean): Flot? { val limite = System.nanoTime() + 30_000_000_000L; val f = Flot(url, File(dossier, "flot-${System.nanoTime()}"), http, agent) { voulu() && System.nanoTime() < limite }; return if (f.ouvrir()) f else { f.fermer(); null } }
    fun enregistrement(f: File, hote: String): String? { val p = demarrer(); bande = Bande.lire(f) ?: return null; return "http://$hote:$p/$jeton/b/film.m3u8" }
    /** Une chaîne ou un replay que le fournisseur ne donne qu'en flux continu. */
    fun couperAuVol(url: String, direct: Boolean, hote: String, voulu: () -> Boolean): String? { val p = demarrer(); val v = BandeVive(url, File(dossier, "bande-${System.nanoTime()}"), http, agent, direct); if (!v.prete(voulu)) { v.fermer(); return null }; vive = v; return "http://$hote:$p/$jeton/v/film.m3u8" }
    /** Des sous-titres ajoutés dans Lucarne, à côté d'un film. */
    fun poser(vtt: String, hote: String): String { val p = demarrer(); sousTitres = vtt.toByteArray(); return "http://$hote:$p/$jeton/s/sous.vtt" }

    // ---- répondre ----
    private fun traiter(c: Socket) {
        if (!PhoneProtocol.nearby(c.inetAddress, c.localAddress)) return
        c.soTimeout = 15_000
        val e = c.getInputStream(); val t = StringBuilder()
        while (!t.endsWith("\r\n\r\n")) { val o = e.read(); if (o < 0 || t.length > 32_768) return; t.append(o.toChar()) }
        val lignes = t.lines(); val mots = lignes[0].split(' '); if (mots.size < 2) return
        val o = c.getOutputStream(); val seule = mots[0] == "HEAD"
        if (mots[0] == "OPTIONS") { tete(o, 204, mapOf("Content-Length" to "0")); return }
        val p = mots[1].substringBefore('?').split('/').filter { it.isNotEmpty() }
        if (!seule && mots[0] != "GET" || p.size < 3 || jeton.isEmpty() || p[0] != jeton) { rien(o, 404); return }
        val plage = lignes.firstOrNull { it.startsWith("range:", true) }?.substringAfter(':')?.trim()
        when (p[1]) {
            "s" -> corps(o, "text/vtt", sousTitres, seule)
            "b" -> { val b = bande; if (p[2].endsWith(".m3u8")) corps(o, Decoupage.LISTE, b?.liste()?.toByteArray(), seule) else corps(o, "video/mp2t", p[2].removeSuffix(".ts").toIntOrNull()?.let { b?.morceau(it) }, seule) }
            "v" -> { val v = vive; if (p[2].endsWith(".m3u8")) corps(o, Decoupage.LISTE, v?.liste()?.toByteArray(), seule) else corps(o, "video/mp2t", p[2].removeSuffix(".ts").toIntOrNull()?.let { v?.morceau(it) }, seule) }
            "d" -> { val d = decoupage; val r = synchronized(atelier) { if (raccroche(c)) return; d?.reponse(p[2]) { !raccroche(c) } }; corps(o, r?.type ?: "", r?.corps, seule) }
            "f" -> fichier?.let { f -> SourceFichier(f).let { s -> try { film(c, o, s, type(null, f.name), plage, seule) } finally { s.fermer() } } } ?: rien(o, 404)
            "m" -> flot?.let { film(c, o, it, type(null, p[2]), plage, seule) } ?: rien(o, 404)
            else -> adresses[p[1]]?.let { repasser(c, o, it, plage, seule) } ?: rien(o, 404)
        }
    }
    /** La télé a-t-elle raccroché ? Elle n'envoie plus rien après sa demande : une fin de lecture le dit. */
    private fun raccroche(c: Socket): Boolean { if (c.isClosed) return true; return try { c.soTimeout = 1; c.getInputStream().read() < 0 } catch (e: java.net.SocketTimeoutException) { false } catch (e: java.io.IOException) { true } }
    private fun film(c: Socket, o: OutputStream, s: Source, type: String, plage: String?, seule: Boolean) {
        val total = s.taille; val z = plage?.let { bornes(it, total) }
        if (plage != null && z == null) { tete(o, 416, mapOf("Content-Length" to "0", "Content-Range" to "bytes */$total")); return }
        val a = z?.first ?: 0; val b = z?.last?.plus(1) ?: total
        val h = linkedMapOf("Content-Type" to type, "Content-Length" to "${b - a}", "Accept-Ranges" to "bytes"); if (z != null) h["Content-Range"] = "bytes $a-${b - 1}/$total"
        if (seule) { tete(o, if (z == null) 200 else 206, h); return }
        // un fichier du téléphone supporte plusieurs demandes à la fois ; celui du fournisseur, une seule
        if (s is Flot) synchronized(this) { runCatching { lien?.close() }; lien = c }
        tete(o, if (z == null) 200 else 206, h)
        val t = ByteArray(256 * 1024); var p = a
        while (p < b) {
            val k = minOf(t.size.toLong(), b - p).toInt()
            synchronized(s) { if (s is Flot && lien !== c) return; if (s is Flot) { s.recommencer(); s.voulu = { lien === c && !c.isClosed }; if (!s.continu && p > 0) s.continu = true }; if (!s.lire(p, t, 0, k)) return; if (s is Flot) s.continu = true }
            o.write(t, 0, k); p += k; if (s !is Flot) propres += k
        }
    }
    private fun repasser(c: Socket, o: OutputStream, url: String, plage: String?, seule: Boolean) {
        var essais = 0
        while (true) {
            val r = Request.Builder().url(url).header("User-Agent", agent).header("Accept-Encoding", "identity").apply { if (seule) head(); plage?.let { header("Range", it) } }.build()
            val appel = http.newCall(r); appels[c] = appel
            val rep = try { appel.execute() } catch (e: java.io.IOException) { rien(o, 502); return }
            // L'abonnement compte encore la connexion d'avant, ou le serveur est débordé : la télé, elle, abandonnerait au premier refus.
            if ((rep.code in setOf(401, 403, 429, 458) || rep.code >= 500) && essais < 3 && !raccroche(c)) { rep.close(); essais++; Thread.sleep(800L * essais); continue }
            rep.use {
                val fin = rep.request.url.toString(); val type = rep.header("Content-Type"); val e = rep.body?.byteStream()
                if (rep.isSuccessful && !seule && e != null && (Manifeste.estListe(type, fin) || Manifeste.extension(url) == "m3u8")) {
                    val t = java.io.ByteArrayOutputStream(); val b = ByteArray(16_384)
                    while (true) { val k = e.read(b); if (k < 0) break; t.write(b, 0, k); if (t.size() > 8_000_000 || !Manifeste.commence(t.toByteArray().let { x -> if (x.size > 64) x.copyOf(64) else x }, minOf(64, t.size()))) { rien(o, 502); return } }
                    corps(o, Decoupage.LISTE, Manifeste.recrire(t.toString("UTF-8"), fin) { u -> if (u.startsWith("http")) chemin(u) else "" }.toByteArray(), false); return
                }
                val h = linkedMapOf("Content-Type" to type(type, fin)); for (n in listOf("Content-Length", "Content-Range", "Accept-Ranges")) rep.header(n)?.let { h[n] = it }
                tete(o, rep.code, h); if (seule || e == null) return
                val b = ByteArray(64 * 1024); while (true) { val k = e.read(b); if (k < 0) break; o.write(b, 0, k); propres += k }
            }
            return
        }
    }
    private fun corps(o: OutputStream, type: String, d: ByteArray?, seule: Boolean) { if (d == null) { rien(o, 404); return }; tete(o, 200, mapOf("Content-Type" to type, "Cache-Control" to "no-store", "Content-Length" to "${d.size}")); if (!seule) { o.write(d); propres += d.size }; o.flush() }
    private fun rien(o: OutputStream, code: Int) = tete(o, code, mapOf("Content-Length" to "0"))
    private fun tete(o: OutputStream, code: Int, h: Map<String, String>) {
        o.write(("HTTP/1.1 $code ${MOTS[code] ?: "Status"}\r\nAccess-Control-Allow-Origin: *\r\nAccess-Control-Allow-Headers: *\r\nAccess-Control-Allow-Methods: GET, HEAD, OPTIONS\r\nAccess-Control-Expose-Headers: *\r\nConnection: close\r\n" + h.entries.joinToString("") { "${it.key}: ${it.value}\r\n" } + "\r\n").toByteArray()); o.flush()
    }
    companion object {
        private val MOTS = mapOf(200 to "OK", 204 to "No Content", 206 to "Partial Content", 404 to "Not Found", 416 to "Range Not Satisfiable", 502 to "Bad Gateway")
        fun bornes(p: String, total: Long): LongRange? {
            val m = Regex("bytes=(\\d*)-(\\d*)").find(p) ?: return null; val a = m.groupValues[1].toLongOrNull(); val b = m.groupValues[2].toLongOrNull()
            val r = if (a != null) a..minOf(b ?: (total - 1), total - 1) else if (b != null) maxOf(0, total - b) until total else return null
            return if (r.isEmpty() || r.first >= total) null else r
        }
        /** Beaucoup de serveurs annoncent « octet-stream », que le Chromecast refuse. */
        fun type(annonce: String?, url: String): String = annonce?.lowercase()?.takeIf { it.startsWith("video/") || it.startsWith("audio/") || it.startsWith("text/vtt") }
            ?: when (Manifeste.extension(url)) { "ts" -> "video/mp2t"; "mp4", "m4s", "m4v", "mov" -> "video/mp4"; "mkv" -> "video/x-matroska"; "webm" -> "video/webm"; "aac" -> "audio/aac"; "vtt" -> "text/vtt"; else -> annonce ?: "application/octet-stream" }
        /** Adresse du téléphone sur le Wi-Fi ou sur son propre partage de connexion, jamais celle de la 4G. */
        fun adresseWifi(): String? = runCatching {
            java.net.NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback && !it.name.startsWith("rmnet") && !it.name.startsWith("ccmni") && !it.name.startsWith("tun") && !it.name.startsWith("ppp") }
                .sortedBy { if (it.name.startsWith("wlan")) 0 else 1 }.flatMap { it.inetAddresses.toList() }.firstOrNull { it is Inet4Address && it.isSiteLocalAddress }?.hostAddress
        }.getOrNull()
    }
}
