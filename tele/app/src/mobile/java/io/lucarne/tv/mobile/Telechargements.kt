package io.lucarne.tv.mobile

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import io.lucarne.tv.data.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

enum class EtatTelechargement { ATTENTE, ENCOURS, PAUSE, FINI, ERREUR }

/** Un film ou un épisode gardé sur le téléphone. L'adresse n'y figure pas : elle contient les identifiants. */
data class Telecharge(
    /** « vod:12 » ou « ep:34:56 », comme les reprises. */
    val id: String, val compte: String, val titre: String, val sous: String, val image: String?, val ext: String, val ajout: Long,
    val octets: Long = 0, val total: Long = 0, val etat: EtatTelechargement = EtatTelechargement.ATTENTE, val motif: String? = null,
    /** Épisode préparé par Lucarne : en Wi-Fi seulement, après le reste, et effacé une fois vu. */
    val auto: Boolean = false, val saison: Int = 0, val numero: Int = 0, val nom: String = "",
) {
    /** Deux fournisseurs peuvent donner le même numéro à deux films. */
    val ref get() = "$compte|$id"
    val fichier get() = (compte.take(12) + "-" + id).map { if (it.isLetterOrDigit() || it == '-') it else '-' }.joinToString("") + "." + ext.ifBlank { "mp4" }
    val avancement get() = if (etat == EtatTelechargement.FINI) 1f else if (total > 0) (octets.toFloat() / total).coerceIn(0f, 1f) else 0f
    val serie get() = id.split(":").takeIf { it[0] == "ep" }?.get(1)?.toIntOrNull()
    val numeroMedia get() = id.substringAfterLast(":").toIntOrNull() ?: -1
    fun json(): JSONObject = JSONObject().put("id", id).put("compte", compte).put("titre", titre).put("sous", sous).put("image", image ?: "").put("ext", ext).put("ajout", ajout).put("octets", octets).put("total", total)
        .put("etat", etat.name).put("motif", motif ?: "").put("auto", auto).put("saison", saison).put("numero", numero).put("nom", nom)
    companion object {
        fun lire(o: JSONObject): Telecharge? = runCatching { Telecharge(o.getString("id"), o.getString("compte"), o.getString("titre"), o.optString("sous"), o.optString("image").ifBlank { null }, o.getString("ext"), o.optLong("ajout"), o.optLong("octets"), o.optLong("total"),
            EtatTelechargement.valueOf(o.getString("etat")), o.optString("motif").ifBlank { null }, o.optBoolean("auto"), o.optInt("saison"), o.optInt("numero"), o.optString("nom")) }.getOrNull()
    }
}

/**
 * La file de téléchargements : un seul à la fois, et jamais pendant une lecture par internet, car l'abonnement n'accepte souvent qu'une connexion.
 * Ce qui est sur le disque n'est jamais redemandé : on reprend au milieu.
 */
class Telechargements(
    private val dossier: File, client: OkHttpClient, private val scope: CoroutineScope, private val adresse: (Telecharge) -> String?, private val libre: () -> Long = { dossier.usableSpace },
    /** Vrai sur une connexion illimitée (Wi-Fi) ; null hors ligne. */ private val illimite: () -> Boolean? = { true }, private val attente: Long = 2_000,
) {
    private val http = client.newBuilder().readTimeout(40, java.util.concurrent.TimeUnit.SECONDS).callTimeout(0, java.util.concurrent.TimeUnit.SECONDS).build()
    private val index = File(dossier, "liste.json"); private val verrou = Any()
    private val _liste = MutableStateFlow(emptyList<Telecharge>())
    val liste: StateFlow<List<Telecharge>> = _liste
    private val _vitesse = MutableStateFlow(0L)
    /** Octets par seconde du téléchargement en cours. */
    val vitesse: StateFlow<Long> = _vitesse
    @Volatile var wifiSeul = true
    /** Une lecture par internet tient la connexion de l'abonnement. */
    @Volatile var bloque = false; private set
    private val refus = HashSet<String>()
    private var tache: Job? = null; @Volatile private var appel: Call? = null; @Volatile private var courant: String? = null
    var surChangement: () -> Unit = {}
    /** Pour le registre des connexions : un lecteur qui démarre nous fait raccrocher, puis attend que ce soit fait. */
    val proprio = StreamWatch.Owner("téléchargement").also { it.stopper = { bloquer(true) } }

    fun charger() {
        dossier.mkdirs()
        val l = runCatching { JSONObject(index.readText()) }.getOrNull()
        l?.optJSONArray("refus")?.let { a -> for (i in 0 until a.length()) refus += a.getString(i) }
        _liste.value = l?.optJSONArray("liste")?.let { a -> (0 until a.length()).mapNotNull { Telecharge.lire(a.getJSONObject(it)) } }.orEmpty().map { t ->
            if (t.etat == EtatTelechargement.FINI) { if (fini(t).exists()) t else t.copy(etat = EtatTelechargement.ERREUR, motif = "Fichier disparu", octets = 0) }
            else t.copy(octets = partie(t).length(), etat = if (t.etat == EtatTelechargement.ENCOURS) EtatTelechargement.ATTENTE else t.etat)
        }
        StreamWatch.register(proprio); avancer()
    }
    private fun enregistrer() { val t = JSONObject().put("liste", JSONArray(_liste.value.map { it.json() })).put("refus", JSONArray(refus.toList())).toString(); runCatching { val n = File(dossier, "liste.tmp"); n.writeText(t); n.renameTo(index) } }
    private fun fini(t: Telecharge) = File(dossier, t.fichier)
    private fun partie(t: Telecharge) = File(dossier, t.fichier + ".part")
    private fun changer(ref: String, garder: Boolean = true, f: (Telecharge) -> Telecharge) { synchronized(verrou) { _liste.value = _liste.value.map { if (it.ref == ref) f(it) else it }; if (garder) enregistrer() }; surChangement() }

    fun trouver(id: String, compte: String?) = _liste.value.firstOrNull { it.id == id && it.compte == compte }
    /** Le fichier complet, s'il est là : lisible sans réseau. */
    fun local(id: String, compte: String?): File? = trouver(id, compte)?.takeIf { it.etat == EtatTelechargement.FINI }?.let(::fini)?.takeIf { it.exists() }
    val place get() = _liste.value.sumOf { it.octets }
    val actif get() = courant != null

    fun ajouter(t: Telecharge) {
        synchronized(verrou) {
            val deja = _liste.value.firstOrNull { it.id == t.id && it.compte == t.compte }
            if (t.auto) { if (deja != null || t.ref in refus) return } else refus -= t.ref
            if (deja == null) _liste.value += t
            // ce qu'on demande soi-même n'est plus « préparé » : il ne s'effacera pas tout seul
            else if (deja.auto && !t.auto) _liste.value = _liste.value.map { if (it === deja) it.copy(auto = false, etat = if (it.etat == EtatTelechargement.ERREUR) EtatTelechargement.ATTENTE else it.etat) else it }
            enregistrer()
        }
        if (!t.auto) courant?.let { c -> if (_liste.value.firstOrNull { it.ref == c }?.auto == true) interrompre() }
        surChangement(); avancer()
    }
    fun retirer(voulu: Telecharge, menage: Boolean = false) {
        val t = _liste.value.firstOrNull { it.ref == voulu.ref } ?: return
        if (courant == t.ref) interrompre()
        synchronized(verrou) { if (t.auto && !menage) refus += t.ref; _liste.value = _liste.value.filter { it.ref != t.ref }; enregistrer() }
        scope.launch(Dispatchers.IO) { partie(t).delete(); fini(t).delete() }
        surChangement(); avancer()
    }
    fun basculer(voulu: Telecharge) {
        val t = _liste.value.firstOrNull { it.ref == voulu.ref } ?: return
        when (t.etat) {
            EtatTelechargement.ENCOURS, EtatTelechargement.ATTENTE -> { changer(t.ref) { it.copy(etat = EtatTelechargement.PAUSE) }; if (courant == t.ref) interrompre() }
            EtatTelechargement.PAUSE, EtatTelechargement.ERREUR -> changer(t.ref) { it.copy(etat = EtatTelechargement.ATTENTE, motif = null) }
            EtatTelechargement.FINI -> return
        }
        avancer()
    }
    fun toutArreter() { for (t in _liste.value) if (t.etat == EtatTelechargement.ENCOURS || t.etat == EtatTelechargement.ATTENTE) changer(t.ref) { it.copy(etat = EtatTelechargement.PAUSE) }; interrompre() }
    fun bloquer(oui: Boolean) { bloque = oui; if (oui) interrompre() else avancer() }
    private fun interrompre() { appel?.cancel() }
    fun reseauChange() { if (courant != null && autorise(_liste.value.firstOrNull { it.ref == courant }) != true) interrompre(); avancer() }
    private fun autorise(t: Telecharge?): Boolean? { val i = illimite() ?: return null; return i || !(wifiSeul || t?.auto == true) }
    val attendWifi get() = _liste.value.any { it.etat == EtatTelechargement.ATTENTE && autorise(it) != true }

    fun avancer() {
        synchronized(verrou) { if (tache?.isActive == true) return
            tache = scope.launch(Dispatchers.IO) { while (isActive) { val t = suivant() ?: break; telecharger(t) }; synchronized(verrou) { tache = null }; if (suivant() != null) avancer() } }
    }
    private fun suivant(): Telecharge? {
        if (bloque) return null
        val l = _liste.value.filter { it.etat == EtatTelechargement.ATTENTE && autorise(it) == true && adresse(it) != null }
        return l.firstOrNull { !it.auto } ?: l.firstOrNull()?.takeIf { libre() > RESERVE }
    }
    private suspend fun telecharger(t: Telecharge) {
        val u = adresse(t) ?: return; val p = partie(t); var essais = 0; var aZero = 0
        fun echec(m: String) = changer(t.ref) { it.copy(etat = EtatTelechargement.ERREUR, motif = m, octets = p.length()) }
        fun voulu() = !bloque && _liste.value.firstOrNull { it.ref == t.ref }?.etat == EtatTelechargement.ENCOURS && autorise(t) == true
        if (libre() < maxOf(500L shl 20, t.total - p.length() + (300L shl 20))) { echec("Plus assez de place"); return }
        courant = t.ref; changer(t.ref) { it.copy(etat = EtatTelechargement.ENCOURS, motif = null) }
        try {
            while (voulu()) {
                val depart = p.length(); var recu = false; var code = 0; val fid = StreamWatch.opened(proprio, StreamWatch.Kind.TS)
                try {
                    val c = http.newCall(Request.Builder().url(u).header("User-Agent", XtreamClient.USER_AGENT).header("Accept-Encoding", "identity").apply { if (depart > 0) header("Range", "bytes=$depart-") }.build()); appel = c
                    if (!voulu()) return
                    c.execute().use { r ->
                        code = r.code; val e = r.body?.byteStream()
                        if (code == 416 && depart > 0 && t.total in 1..depart) { terminer(t, p); return }
                        if (!r.isSuccessful || e == null) throw IOException("HTTP $code")
                        if (r.header("Content-Type")?.startsWith("text/") == true) { echec("Le serveur n'a pas envoyé la vidéo"); return }
                        // le serveur ne sait pas reprendre : on recommence du début
                        val debut = if (code == 206) depart else 0L; val total = r.header("Content-Length")?.toLongOrNull()?.let { it + debut } ?: r.header("Content-Range")?.substringAfterLast('/')?.toLongOrNull() ?: 0L
                        if (total > 0 && libre() < total - debut + (300L shl 20)) { echec("Plus assez de place"); return }
                        if (depart > 1_000_000 && debut == 0L && ++aZero >= 3) { echec("Le serveur coupe avant la fin"); return }
                        changer(t.ref) { it.copy(total = total, octets = debut) }
                        RandomAccessFile(p, "rw").use { f ->
                            f.setLength(debut); f.seek(debut); val b = ByteArray(128 * 1024); var n = debut; var vu = System.nanoTime(); var vuN = n; var ecrit = vu
                            while (true) {
                                val k = e.read(b); if (k < 0) break
                                f.write(b, 0, k); n += k; recu = true; if (n - debut > 1_000_000) essais = 0
                                val x = System.nanoTime()
                                if (x - vu > 1_000_000_000L) { _vitesse.value = (n - vuN) * 1_000_000_000L / (x - vu); vu = x; vuN = n; val g = x - ecrit > 15_000_000_000L; if (g) ecrit = x; changer(t.ref, g) { it.copy(octets = n) } }
                            }
                            if (total in 1 until 200_000 || n < 200_000) { f.setLength(0); echec("Le serveur n'a pas envoyé la vidéo"); return }
                            if (total > 0 && n < total) throw IOException("coupé")
                        }
                        terminer(t, p); return
                    }
                } catch (e: IOException) {
                    if (!voulu()) return
                    if (libre() < 50L shl 20) { echec("Plus assez de place"); return }
                    if (!recu) essais++
                    if (essais >= 5) { echec(if (code == 401 || code == 403) "Accès refusé par le serveur" else if (code == 404) "Le serveur n'a plus ce fichier" else "Téléchargement interrompu"); return }
                } finally { StreamWatch.closed(fid); appel = null; _vitesse.value = 0 }
                delay(attente * (essais + 1))
            }
        } finally {
            courant = null
            // arrêté par une lecture ou la perte du Wi-Fi : il reprendra à sa place dans la file
            changer(t.ref) { if (it.etat == EtatTelechargement.ENCOURS) it.copy(etat = EtatTelechargement.ATTENTE, octets = p.length()) else if (it.etat == EtatTelechargement.PAUSE) it.copy(octets = p.length()) else it }
        }
    }
    private fun terminer(t: Telecharge, p: File) { val n = p.length(); if (p.renameTo(fini(t))) changer(t.ref) { it.copy(etat = EtatTelechargement.FINI, octets = n, total = n) } else changer(t.ref) { it.copy(etat = EtatTelechargement.ERREUR, motif = "Impossible d'écrire sur l'appareil") } }

    /** Efface les épisodes préparés déjà vus, ou qui ne serviront plus. */
    fun menage(compte: String?, voulus: Set<String>, vu: (Telecharge) -> Boolean, maintenant: Long = System.currentTimeMillis()) {
        for (t in _liste.value) if (t.auto && t.compte == compte && (vu(t) || t.etat == EtatTelechargement.ERREUR || t.etat != EtatTelechargement.FINI && t.id !in voulus || t.id !in voulus && maintenant - t.ajout > 21 * 86_400_000L)) retirer(t, menage = true)
    }

    companion object {
        /** Lucarne ne prépare rien si le téléphone n'a pas au moins cette place. */
        const val RESERVE = 6L shl 30
        @Volatile private var unique: Telechargements? = null
        fun de(ctx: Context): Telechargements? = unique ?: (ctx.applicationContext as? io.lucarne.tv.LucarneApp)?.let { app -> synchronized(this) { unique ?: creer(app).also { unique = it } } }
        private fun creer(app: io.lucarne.tv.LucarneApp): Telechargements {
            val cm = app.getSystemService(ConnectivityManager::class.java)
            val t = Telechargements(File(app.noBackupFilesDir, "telechargements"), Http.shared, app.scope, { x -> app.repo.client?.takeIf { x.compte == app.prefs.compteNow.value.orEmpty() }?.let { c -> if (x.serie == null) c.vodUrl(x.numeroMedia, x.ext) else c.seriesUrl(x.numeroMedia, x.ext) } },
                illimite = { cm.getNetworkCapabilities(cm.activeNetwork)?.takeIf { it.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) }?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) })
            val sp = reglages(app); t.wifiSeul = sp.getBoolean("wifi", true)
            t.surChangement = { Fond.ajuster(app) }
            t.charger()   // petit fichier : lu tout de suite, pour qu'une lecture lancée d'un widget trouve le film déjà là
            runCatching { cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onCapabilitiesChanged(n: android.net.Network, c: NetworkCapabilities) { t.reseauChange() }
                override fun onLost(n: android.net.Network) { t.reseauChange() }
            }) }
            return t
        }
        /** La connexion de l'abonnement est libre : la file repart. Sans effet tant qu'un lecteur, une télé ou un enregistrement s'en sert. */
        fun rendre(ctx: Context) { val app = ctx.applicationContext as? io.lucarne.tv.LucarneApp ?: return; if (io.lucarne.tv.data.Playback.active == 0 && !io.lucarne.tv.mobile.cast.Tele.enCours && !EnregistreFond.de(app).actif) de(app)?.bloquer(false) }
        fun reglages(ctx: Context) = ctx.getSharedPreferences("telechargements", Context.MODE_PRIVATE)
        /** Épisodes d'avance gardés pour chaque série en cours ; 0 : aucun. */
        fun avance(ctx: Context) = reglages(ctx).getInt("avance", 1)
    }
}

suspend fun marque(repo: Repository): String = repo.prefs.compteEnPlace().orEmpty()

/** Les séries en cours se préparent toutes seules : le prochain épisode arrive en Wi-Fi, et s'efface une fois vu. */
suspend fun preparerSeries(ctx: Context, repo: Repository, catalog: Repository.Catalog) {
    val d = Telechargements.de(ctx) ?: return; val n = Telechargements.avance(ctx); val m = repo.prefs.compteNow.value.orEmpty(); val vus = repo.prefs.watched.first()
    fun vu(sid: Int, id: Int, s: Int, num: Int) = "ep:$sid:$id" in vus || catalog.seriesGroupById[sid]?.key?.let { Prefs.sharedEpisodeKey(it, s, num) in vus } == true
    val voulus = LinkedHashSet<String>(); val nouveaux = ArrayList<Telecharge>()
    if (n > 0) for (c in repo.prefs.continueWatching.first().filter { it.key.startsWith("ep:") && System.currentTimeMillis() - it.updated < 21 * 86_400_000L }.distinctBy { it.key.split(":")[1] }.take(4)) {
        val sid = c.key.split(":")[1].toIntOrNull() ?: continue; val eps = episodesDe(ctx, repo, sid); val i = eps.indexOfFirst { "ep:$sid:${it.id}" == c.key }; if (i < 0) continue
        for (e in eps.drop(if (c.next) i else i + 1).filter { it.season > 0 && !vu(sid, it.id, it.season, it.number) }.take(n)) {
            voulus += "ep:$sid:${e.id}"; nouveaux += telecharge(m, catalog, sid, e, auto = true)
        }
    }
    d.menage(m, voulus, { t -> t.serie?.let { vu(it, t.numeroMedia, t.saison, t.numero) } == true && !Playback.enCours(t.id) })
    if (dispo(d)) nouveaux.forEach(d::ajouter)
}
private fun dispo(d: Telechargements) = d.liste.value.none { it.etat == EtatTelechargement.ERREUR && it.motif == "Plus assez de place" }
private fun Playback.enCours(id: String) = LectureEnCours.id == id
/** Ce que le lecteur joue : jamais effacé sous ses yeux. */
object LectureEnCours { @Volatile var id: String? = null }

fun telecharge(compte: String, catalog: Repository.Catalog, sid: Int, e: Episode, auto: Boolean = false) = Telecharge("ep:$sid:${e.id}", compte, io.lucarne.tv.ui.stripYear(catalog.seriesGroupById[sid]?.title.orEmpty()), "S${e.season} E${e.number} · ${io.lucarne.tv.ui.cleanEpisodeTitle(e.title)}",
    catalog.seriesGroupById[sid]?.cover, e.ext, System.currentTimeMillis(), auto = auto, saison = e.season, numero = e.number, nom = e.title)
fun telecharge(compte: String, catalog: Repository.Catalog, v: VodItem) = Telecharge("vod:${v.id}", compte, io.lucarne.tv.ui.stripYear(catalog.vodGroupById[v.id]?.title ?: v.name), catalog.vodLabel(v), catalog.vodGroupById[v.id]?.icon ?: v.icon, v.ext, System.currentTimeMillis())

/** Les épisodes d'une série, dans l'ordre ; sans réseau, ceux qui sont sur le téléphone. */
suspend fun episodesDe(ctx: Context, repo: Repository, sid: Int): List<Episode> =
    runCatching { repo.seriesInfo(sid) }.getOrNull()?.seasons?.let { s -> io.lucarne.tv.ui.saisonsEnOrdre(s.keys).flatMap { s[it].orEmpty() } }?.takeIf { it.isNotEmpty() }
        ?: Telechargements.de(ctx)?.liste?.value.orEmpty().filter { it.serie == sid && it.compte == repo.prefs.compteNow.value.orEmpty() && it.etat == EtatTelechargement.FINI }.sortedWith(compareBy({ it.saison }, { it.numero })).map { Episode(it.numeroMedia, it.nom.ifBlank { it.sous }, it.saison, it.numero, it.ext, null, null, null) }
