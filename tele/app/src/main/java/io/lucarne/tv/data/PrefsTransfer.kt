package io.lucarne.tv.data

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.URL
import kotlin.concurrent.thread

object PrefsTransfer {
    const val PORT = 8765
    const val SERVICE_TYPE = "_auratvprefs._tcp."
    private const val TAG = "Lucarne"

    /** Adresse IPv4 de l'appareil sur le réseau local (affichée pour la saisie manuelle). */
    fun localIp(): String? = runCatching {
        NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }.filterIsInstance<Inet4Address>().map { it.hostAddress }
            .firstOrNull { it.startsWith("192.168.") || it.startsWith("10.") || it.startsWith("172.") }
    }.getOrNull()

    /** Réponse HTTP pour une requête « GET /prefs?code=1234 » ; code faux → null. Partie pure, testée. */
    fun answer(requestLine: String, code: String, body: () -> String): Pair<Int, String> {
        val m = Regex("""^GET /prefs\?code=(\d{4})\b""").find(requestLine) ?: return 404 to "introuvable"
        return if (m.groupValues[1] == code) 200 to body() else 403 to "code faux"
    }

    class Sender(private val ctx: Context, private val prefs: Prefs, private val onEvent: (String) -> Unit) {
        val code: String = (1000..9999).random().toString()
        var port = 0; private set
        private var server: ServerSocket? = null
        private var nsdListener: NsdManager.RegistrationListener? = null
        @Volatile private var wrong = 0
        private val stopAt = System.currentTimeMillis() + 5 * 60_000

        fun start(): Boolean {
            val s = runCatching { ServerSocket(PORT) }.getOrElse { runCatching { ServerSocket(0) }.getOrNull() } ?: return false
            server = s; port = s.localPort
            thread(name = "lucarne-envoi-prefs", isDaemon = true) {
                serve(s, code, stopAt, body = { kotlinx.coroutines.runBlocking { prefs.exporter() } }) { status ->
                    when (status) {
                        200 -> onEvent("Préférences envoyées")
                        403 -> if (++wrong >= 5) onEvent("Trop de codes faux : envoi arrêté")
                    }
                }
                unregister()
            }
            register()
            return true
        }

        private fun register() = runCatching {
            val nsd = ctx.getSystemService(Context.NSD_SERVICE) as NsdManager
            val info = NsdServiceInfo().apply {
                serviceName = "Lucarne · " + (Build.MODEL ?: "appareil"); serviceType = SERVICE_TYPE; port = this@Sender.port
            }
            val l = object : NsdManager.RegistrationListener {
                override fun onServiceRegistered(i: NsdServiceInfo) {}
                override fun onRegistrationFailed(i: NsdServiceInfo, e: Int) { Log.w(TAG, "annonce réseau : $e") }
                override fun onServiceUnregistered(i: NsdServiceInfo) {}
                override fun onUnregistrationFailed(i: NsdServiceInfo, e: Int) {}
            }
            nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, l); nsdListener = l
        }

        private fun unregister() { nsdListener?.let { l -> runCatching { (ctx.getSystemService(Context.NSD_SERVICE) as NsdManager).unregisterService(l) } }; nsdListener = null }

        fun stop() { runCatching { server?.close() }; unregister() }
    }

    data class Found(val name: String, val host: String, val port: Int)

    /** Recherche des appareils qui envoient (NSD). [onFound] est appelé pour chacun ; stop() pour arrêter. */
    class Finder(ctx: Context, private val onFound: (Found) -> Unit) {
        private val nsd = ctx.getSystemService(Context.NSD_SERVICE) as NsdManager
        private var listener: NsdManager.DiscoveryListener? = null

        fun start() = runCatching {
            val l = object : NsdManager.DiscoveryListener {
                override fun onServiceFound(s: NsdServiceInfo) {
                    nsd.resolveService(s, object : NsdManager.ResolveListener {
                        override fun onServiceResolved(r: NsdServiceInfo) { r.host?.hostAddress?.let { onFound(Found(r.serviceName, it, r.port)) } }
                        override fun onResolveFailed(r: NsdServiceInfo, e: Int) {}
                    })
                }
                override fun onDiscoveryStarted(t: String) {}
                override fun onDiscoveryStopped(t: String) {}
                override fun onServiceLost(s: NsdServiceInfo) {}
                override fun onStartDiscoveryFailed(t: String, e: Int) { Log.w(TAG, "recherche réseau : $e") }
                override fun onStopDiscoveryFailed(t: String, e: Int) {}
            }
            nsd.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, l); listener = l
        }

        fun stop() { listener?.let { runCatching { nsd.stopServiceDiscovery(it) } }; listener = null }
    }

    /** Téléchargement seul (sans Android, testé) : les valeurs, ou un message clair en cas d'échec. */
    fun fetch(host: String, port: Int, code: String): Result<Map<String, Any>> = fetchText(host, port, code).map { PrefsCodec.decode(it)!! }
    private fun fetchText(host: String, port: Int, code: String): Result<String> = try {
        val c = URL("http://$host:$port/prefs?code=$code").openConnection() as HttpURLConnection
        c.connectTimeout = 5_000; c.readTimeout = 10_000
        when (c.responseCode) {
            200 -> c.inputStream.use { it.readBytes().decodeToString() }.takeIf { PrefsCodec.decode(it) != null }?.let { Result.success(it) }
                ?: Result.failure(IllegalStateException("Réponse illisible"))
            403 -> Result.failure(IllegalStateException("Code faux"))
            else -> Result.failure(IllegalStateException("L'autre appareil ne répond pas comme prévu (${c.responseCode})"))
        }
    } catch (e: Exception) {
        Result.failure(IllegalStateException("Appareil injoignable : vérifie que l'envoi est bien ouvert sur l'autre appareil"))
    }

    /** Télécharge et importe. Renvoie null si tout va bien, sinon un message clair. */
    suspend fun receive(ctx: Context, prefs: Prefs, host: String, port: Int, code: String): String? = withContext(Dispatchers.IO) {
        fetchText(host, port, code).fold(
            onSuccess = { v ->
                PrefsBackup(ctx, prefs).saveNow()   // l'état actuel est gardé avant d'être remplacé
                prefs.importer(v)
                null
            },
            onFailure = { it.message ?: "Réception impossible" },
        )
    }

    /**
     * Serveur d'envoi sans Android (cœur de [Sender]) : répond aux requêtes jusqu'au 1er envoi réussi ou 5 codes faux.
     * [onServed] reçoit le statut de chaque réponse. Utilisé par les tests sur 127.0.0.1.
     */
    fun serve(server: ServerSocket, code: String, until: Long, body: () -> String, onServed: (Int) -> Unit = {}) {
        var wrong = 0
        server.soTimeout = 1_000
        while (!server.isClosed && System.currentTimeMillis() < until) {
            val sock = runCatching { server.accept() }.getOrNull() ?: continue
            runCatching {
                sock.soTimeout = 5_000
                val line = sock.getInputStream().bufferedReader().readLine().orEmpty()
                val (status, text) = answer(line, code, body)
                val bytes = text.toByteArray()
                val reason = when (status) { 200 -> "OK"; 403 -> "Forbidden"; else -> "Not Found" }
                sock.getOutputStream().apply {
                    write("HTTP/1.1 $status $reason\r\nContent-Type: application/json; charset=utf-8\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
                    write(bytes); flush()
                }
                onServed(status)
                if (status == 200 || (status == 403 && ++wrong >= 5)) server.close()
            }
            runCatching { sock.close() }
        }
        runCatching { server.close() }
    }
}
