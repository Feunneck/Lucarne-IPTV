package io.lucarne.tv

import com.sun.net.httpserver.HttpServer
import io.lucarne.tv.data.Account
import io.lucarne.tv.data.Demo
import java.io.File
import java.net.InetSocketAddress
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/** Un faux fournisseur : le catalogue inventé de la démo, une mire en direct et une mire en film. */
class Serveur {
    private fun res(n: String) = javaClass.getResourceAsStream("/$n")!!.readBytes(); private val direct = res("direct.ts"); private val film = res("film.mkv")
    val ouverts = AtomicInteger(); val maxOuverts = AtomicInteger(); val vus = java.util.Collections.synchronizedList(ArrayList<String>()); @Volatile var coupe = false
    private val s = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply { executor = Executors.newCachedThreadPool { Thread(it).apply { isDaemon = true } }
        createContext("/") { x -> val p = x.requestURI.path; val q = x.requestURI.query.orEmpty().split("&").associate { it.substringBefore('=') to it.substringAfter('=', "") }; if (!p.contains("player_api")) vus += p
            try { when {
                p == "/player_api.php" -> { val b = if (q["action"] == null) """{"user_info":{"auth":1,"status":"Active","max_connections":"1","active_cons":"0"},"server_info":{}}""" else Demo.answer(q["action"]!!) { q[it]?.toIntOrNull() ?: 0 }.replace("\"tv_archive\":0", "\"tv_archive\":1").replace("m3u8", "mkv"); x.responseHeaders.add("Content-Type", "application/json"); val o = b.toByteArray(); x.sendResponseHeaders(200, o.size.toLong()); x.responseBody.write(o) }
                p.startsWith("/live/") && p.endsWith(".ts") || p.startsWith("/timeshift/") || p.startsWith("/streaming/") -> { x.responseHeaders.add("Content-Type", "video/mp2t"); x.sendResponseHeaders(200, 0); ouverts.incrementAndGet(); Thread { Thread.sleep(250); maxOuverts.accumulateAndGet(ouverts.get(), ::maxOf) }.start()   // le temps qu'une fermeture arrive jusqu'ici
                    // cinq secondes d'avance, puis au rythme d'une vraie chaîne
                    try { val debit = direct.size / 300; var i = 0; val t0 = System.nanoTime(); while (!coupe && i < direct.size) { val droit = ((System.nanoTime() - t0) / 1e9 * debit).toInt() + 5 * debit; if (i < droit) { val k = minOf(188 * 20, direct.size - i); x.responseBody.write(direct, i, k); x.responseBody.flush(); i += k } else Thread.sleep(20) } } finally { ouverts.decrementAndGet() } }
                p.startsWith("/movie/") || p.startsWith("/series/") -> { val r = x.requestHeaders.getFirst("Range")?.let { Regex("bytes=(\\d+)-(\\d*)").find(it) }; val a = r?.groupValues?.get(1)?.toInt() ?: 0; val z = r?.groupValues?.get(2)?.toIntOrNull() ?: (film.size - 1); x.responseHeaders.add("Content-Type", "video/x-matroska"); x.responseHeaders.add("Accept-Ranges", "bytes")
                    if (r != null) x.responseHeaders.add("Content-Range", "bytes $a-$z/${film.size}"); x.sendResponseHeaders(if (r != null) 206 else 200, (z - a + 1).toLong()); x.responseBody.write(film, a, z - a + 1) }
                else -> x.sendResponseHeaders(404, -1)
            } } catch (_: java.io.IOException) {} finally { runCatching { x.close() } } }; start() }
    val compte = Account("http://127.0.0.1:${s.address.port}", "essai", "essai", "Essai")
    fun arreter() = s.stop(0)
}
fun dossierEssai(): File = java.nio.file.Files.createTempDirectory("lucarne").toFile()
