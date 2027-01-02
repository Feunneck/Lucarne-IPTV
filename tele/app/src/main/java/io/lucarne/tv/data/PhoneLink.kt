package io.lucarne.tv.data

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream
import java.net.Inet6Address
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.Executors
import kotlin.concurrent.thread

/**
 * Lien avec Lucarne sur iPhone. Tant que l'appli est à l'écran, la TV s'annonce sur le Wi-Fi et l'iPhone relié vient chercher,
 * fusionner et rendre les reprises, les favoris et les épisodes vus. Le compte IPTV ne passe jamais ([PrefsCodec.EXCLUDED]).
 *
 *  - GET  /lier?code=1234&nom=…  → {"cle":…} : une seule fois, pendant que le code est affiché ;
 *  - GET  /etat                  → les préférences, avec leur empreinte (ETag) ;
 *  - POST /commande            → télécommande : une touche, une recherche, un titre à ouvrir ([Commande]) ;
 *  - PUT  /etat (If-Match)       → les préférences fusionnées ; 412 si elles ont changé entre-temps, l'iPhone recommence.
 */
class PhoneLink(private val ctx: Context, private val prefs: Prefs) {
    data class Phone(val id: String, val name: String, val lastSync: Long)
    data class State(val paired: List<Phone> = emptyList(), val justPaired: String? = null)
    private class Entry(val key: String, val name: String, val lastSync: Long)

    private val sp = ctx.getSharedPreferences("iphone", Context.MODE_PRIVATE)
    private val lock = Any()
    private var entries: List<Entry> = read()
    private val _state = MutableStateFlow(State(entries.map(::public)))
    val state: StateFlow<State> = _state
    private var server: ServerSocket? = null
    private var listener: NsdManager.RegistrationListener? = null
    /** Une série par passage au premier plan : un fil lancé pour l'ancienne ne laisse rien derrière lui. */
    private var turn = 0
    private val nsd get() = ctx.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val write = Mutex()
    @Volatile private var pairing: PhoneProtocol.Pairing? = null

    private fun public(e: Entry) = Phone(PhoneProtocol.hash(e.key).take(12), e.name, e.lastSync)
    private fun read(): List<Entry> = runCatching {
        val a = JSONArray(sp.getString("relies", "[]"))
        (0 until a.length()).map { a.getJSONObject(it).let { o -> Entry(o.getString("c"), o.getString("n"), o.optLong("t")) } }
    }.getOrDefault(emptyList())
    private fun save(l: List<Entry>, just: String? = null) {
        entries = l
        sp.edit().putString("relies", JSONArray(l.map { JSONObject().put("c", it.key).put("n", it.name).put("t", it.lastSync) }).toString()).apply()
        _state.value = State(l.map(::public), just)
    }
    fun forget(id: String) = synchronized(lock) { save(entries.filter { public(it).id != id }) }

    /** Affiche un code pendant cinq minutes ; cinq erreurs l'annulent. */
    fun openPairing(): String { val p = PhoneProtocol.Pairing((1000 + SecureRandom().nextInt(9000)).toString(), System.currentTimeMillis() + 5 * 60_000); pairing = p; start(); _state.value = _state.value.copy(justPaired = null); return p.code }
    fun closePairing() { pairing = null }
    /** Relié d'office après « Se connecter avec mon iPhone » : l'iPhone apporte la clé. Rend le nom de cet appareil pour lui. */
    fun adopter(cle: String, nom: String): String { val n = nom.filter { it.isLetterOrDigit() || it in " -'’()." }.take(40).ifBlank { "iPhone" }; synchronized(lock) { save((entries.filter { it.key != cle } + Entry(cle, n, 0)).takeLast(8), just = n) }; start(); return me() }

    fun start() {
        // un téléphone sort de la maison : il ne s'annonce sur le réseau que s'il a un iPhone relié, ou un code à l'écran
        if (io.lucarne.tv.BuildConfig.DEVICE == "mobile" && entries.isEmpty() && pairing == null) return
        val mine = synchronized(lock) { if (turn % 2 == 1) return; ++turn }
        thread(name = "lucarne-iphone", isDaemon = true) {
            val s = runCatching { ServerSocket(PORT) }.getOrElse { runCatching { ServerSocket(0) }.getOrNull() } ?: return@thread
            synchronized(lock) { if (turn != mine) { runCatching { s.close() }; return@thread }; server = s; register(s.localPort) }
            val pool = Executors.newFixedThreadPool(3) { r -> Thread(r, "lucarne-iphone-lien").apply { isDaemon = true } }
            while (!s.isClosed) { val c = runCatching { s.accept() }.getOrNull() ?: break; runCatching { pool.execute { serve(c) } } }
            pool.shutdown()
        }
    }
    fun stop() {
        val (s, l) = synchronized(lock) { if (turn % 2 == 1) turn++; (server to listener).also { server = null; listener = null } }
        runCatching { s?.close() }
        l?.let { runCatching { nsd.unregisterService(it) } }
    }
    private fun register(port: Int) = runCatching {
        val l = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(i: NsdServiceInfo) {}
            override fun onRegistrationFailed(i: NsdServiceInfo, e: Int) { Log.w(TAG, "annonce réseau : $e") }
            override fun onServiceUnregistered(i: NsdServiceInfo) {}
            override fun onUnregistrationFailed(i: NsdServiceInfo, e: Int) {}
        }
        nsd.registerService(
            NsdServiceInfo().apply { serviceName = Build.MODEL ?: "Télé"; serviceType = SERVICE; this.port = port }, NsdManager.PROTOCOL_DNS_SD, l)
        listener = l
    }

    private fun serve(c: Socket) = c.use { sock ->
        runCatching {
            // Le réseau local seulement : ni internet, ni un tunnel.
            if (!PhoneProtocol.nearby(sock.inetAddress, sock.localAddress)) return@runCatching
            sock.soTimeout = 8_000
            val q = PhoneProtocol.read(sock.getInputStream()) ?: return@runCatching
            val r = answer(q)
            val body = r.body.toByteArray()
            sock.getOutputStream().apply {
                write(("HTTP/1.1 ${r.code} ${PhoneProtocol.reason(r.code)}\r\nContent-Type: application/json; charset=utf-8\r\nContent-Length: ${body.size}\r\n" +
                    (r.tag?.let { "ETag: $it\r\n" } ?: "") + (r.account?.let { "X-Compte: $it\r\n" } ?: "") + "Connection: close\r\n\r\n").toByteArray())
                write(body); flush()
            }
        }.onFailure { Log.w(TAG, "échange : ${it.javaClass.simpleName}") }
    }
    /** Pour que l'iPhone reconnaisse cette télé s'il la relie une deuxième fois. */
    private fun me(): String = sp.getString("moi", null) ?: java.util.UUID.randomUUID().toString().also { sp.edit().putString("moi", it).apply() }
    internal fun answer(q: PhoneProtocol.Request): PhoneProtocol.Reply {
        if (q.method == "GET" && q.path == "/lier") {
            val p = pairing ?: return PhoneProtocol.Reply(409)
            if (!p.accepts(q.query["code"].orEmpty())) { if (p.dead) pairing = null; return PhoneProtocol.Reply(403) }
            pairing = null
            val key = ByteArray(24).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
            val name = q.query["nom"].orEmpty().filter { it.isLetterOrDigit() || it in " -'’()." }.take(40).ifBlank { "iPhone" }
            synchronized(lock) { save((entries + Entry(key, name, 0)).takeLast(8), just = name) }
            return PhoneProtocol.Reply(200, JSONObject().put("cle", key).put("tv", Build.MODEL ?: "Télé").put("id", me()).toString())
        }
        val me = synchronized(lock) { entries.firstOrNull { PhoneProtocol.same(it.key, q.headers["x-cle"].orEmpty()) } } ?: return PhoneProtocol.Reply(401)
        if (q.path == "/commande") { if (q.method != "POST") return PhoneProtocol.Reply(404); val a = Commande.lire(q.body) ?: return PhoneProtocol.Reply(400)
            // un numéro de film n'a de sens que chez le même fournisseur
            if (a.first == "ouvrir" && runBlocking { prefs.account.first() }?.let { PhoneProtocol.accountMark(it, me.key) } != JSONObject(q.body).optString("compte")) return PhoneProtocol.Reply(412)
            if (!ReminderBus.appInFront) return PhoneProtocol.Reply(409); Commande.faire(a); return PhoneProtocol.Reply(200) }
        if (q.path != "/etat") return PhoneProtocol.Reply(404)
        return runBlocking { write.withLock {
            val now = prefs.exportValues(); val tag = PhoneProtocol.tag(now)
            when (q.method) {
                "GET" -> PhoneProtocol.Reply(200, PrefsCodec.encode(now), tag, prefs.account.first()?.let { PhoneProtocol.accountMark(it, me.key, Personne.cle(prefs.personne.first())) })
                "PUT" -> {
                    if (q.headers["if-match"] != tag) return@withLock PhoneProtocol.Reply(412)
                    // Un film en cours écrit sa position toutes les quelques secondes : on ne remplace rien sous ses pieds.
                    if (Playback.active > 0) return@withLock PhoneProtocol.Reply(423)
                    val v = PrefsCodec.decode(q.body) ?: return@withLock PhoneProtocol.Reply(400)
                    // Une réponse vide ou tronquée ne doit jamais effacer ce que la TV connaît.
                    if (PrefsCodec.hasUserData(now) && !PrefsCodec.hasUserData(v)) return@withLock PhoneProtocol.Reply(400)
                    // Seuls les favoris, les reprises et les vus viennent de l'iPhone ; les réglages restent ceux de la TV.
                    if (PhoneProtocol.apply(now, v) != now) { PrefsBackup(ctx, prefs).saveNow(); if (!prefs.mergeShared(v, tag)) return@withLock PhoneProtocol.Reply(412) }
                    synchronized(lock) { save(entries.map { if (it.key == me.key) Entry(it.key, it.name, System.currentTimeMillis()) else it }) }
                    PhoneProtocol.Reply(200, "{}", PhoneProtocol.tag(prefs.exportValues()))
                }
                else -> PhoneProtocol.Reply(404)
            }
        } }
    }

    companion object {
        const val PORT = 8766
        const val SERVICE = "_lucarne._tcp."
        private const val TAG = "Lucarne"
    }
}

/** La partie sans Android du lien : lecture d'une demande, code, empreinte. Testée. */
object PhoneProtocol {
    class Request(val method: String, val path: String, val query: Map<String, String>, val headers: Map<String, String>, val body: String)
    class Reply(val code: Int, val body: String = "{}", val tag: String? = null, val account: String? = null)
    class Pairing(val code: String, private val until: Long) {
        private var wrong = 0
        val dead get() = wrong >= 5
        @Synchronized fun accepts(c: String, now: Long = System.currentTimeMillis()): Boolean {
            if (dead || now > until) return false
            return same(c, code).also { if (!it) wrong++ }
        }
    }
    /** Ce que l'iPhone peut changer sur la TV. */
    val SHARED = setOf("fav_live", "fav_vod", "fav_series", "continue", "watched")
    fun apply(now: Map<String, Any>, v: Map<String, Any>): Map<String, Any> = now + v.filterKeys { it in SHARED }

    /** Même réseau : adresse privée, ou IPv6 publique avec le même préfixe que la TV (les box en donnent une à chaque appareil). */
    fun nearby(a: InetAddress, me: InetAddress): Boolean = a.isSiteLocalAddress || a.isLinkLocalAddress || a.isLoopbackAddress ||
        a is Inet6Address && ((a.address[0].toInt() and 0xFE) == 0xFC || me is Inet6Address && a.address.take(8) == me.address.take(8))

    /** L'abonnement résumé avec la clé partagée : l'iPhone vérifie que c'est le même, sans que rien de lisible ne circule. */
    fun accountMark(a: Account, key: String, personne: String = ""): String {
        // Deux listes M3U du même site sont deux comptes différents.
        val host = if (M3u.est(a)) a.user else runCatching { java.net.URI(a.host.trim().let { if ("://" in it) it else "http://$it" }).host }.getOrNull() ?: a.host
        return (listOf(host, a.user) + listOfNotNull(personne.takeIf { it.isNotEmpty() })).joinToString(".") { hash(key + it.lowercase()).take(16) }
    }

    fun hash(s: String): String = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
    /** Empreinte de ce qui est partagé, indépendante de l'ordre. */
    fun tag(v: Map<String, Any>): String = "\"" + hash(v.filterKeys { it in SHARED }.toSortedMap().entries.joinToString("|") { (k, x) -> "$k=" + if (x is Set<*>) x.map { it.toString() }.sorted().joinToString(",") else x.toString() }).take(32) + "\""
    fun same(a: String, b: String) = MessageDigest.isEqual(a.toByteArray(), b.toByteArray())
    fun reason(c: Int) = when (c) { 200 -> "OK"; 400 -> "Bad Request"; 401 -> "Unauthorized"; 403 -> "Forbidden"; 404 -> "Not Found"; 409 -> "Conflict"; 412 -> "Precondition Failed"; 423 -> "Locked"; else -> "Error" }

    /** Une demande HTTP entière ; null si elle est malformée ou trop grosse. */
    fun read(s: InputStream, maxBody: Int = 8_000_000): Request? {
        val head = java.io.ByteArrayOutputStream(); var last4 = 0
        while (true) {
            val b = s.read(); if (b < 0 || head.size() > 16_384) return null
            head.write(b); last4 = (last4 shl 8) or b
            if (last4 == 0x0D0A0D0A) break
        }
        val lines = head.toString("UTF-8").split("\r\n")
        val first = lines[0].split(" "); if (first.size < 2) return null
        val headers = lines.drop(1).mapNotNull { l -> l.indexOf(':').takeIf { it > 0 }?.let { l.take(it).trim().lowercase() to l.drop(it + 1).trim() } }.toMap()
        val n = headers["content-length"]?.toIntOrNull() ?: 0
        if (n < 0 || n > maxBody) return null
        val body = ByteArray(n); var got = 0
        while (got < n) { val r = s.read(body, got, n - got); if (r < 0) return null; got += r }
        val query = first[1].substringAfter('?', "").split('&').filter { '=' in it }.associate {
            it.substringBefore('=') to runCatching { java.net.URLDecoder.decode(it.substringAfter('='), "UTF-8") }.getOrDefault("") }
        return Request(first[0], first[1].substringBefore('?'), query, headers, body.decodeToString())
    }
}
