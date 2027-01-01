package io.lucarne.tv.lecture

import androidx.compose.runtime.*
import io.lucarne.tv.Dire
import io.lucarne.tv.LucarneApp
import io.lucarne.tv.bureau.*
import io.lucarne.tv.data.*
import io.lucarne.tv.ui.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class Piste(val id: Int, val genre: String, val nom: String, val active: Boolean)
enum class Taille { GRAND, PETIT, CACHE }

/** Ce qui joue, pour toute l'appli. Une seule lecture à la fois : l'abonnement n'accepte souvent qu'une connexion. */
class Joueur(private val app: LucarneApp) {
    private val scope = app.scope; private val repo = app.repo; private val prefs = app.prefs
    private val proprio = StreamWatch.Owner("lecteur").also { it.stopper = { scope.launch { fermer() } } }

    // ---- ce que l'écran montre ----
    var cible by mutableStateOf<PlayerTarget?>(null); private set
    var enregistrement by mutableStateOf<String?>(null); private set
    var taille by mutableStateOf(Taille.GRAND)
    var id by mutableIntStateOf(-1); private set
    var sid by mutableIntStateOf(-1); private set
    var titre by mutableStateOf(""); private set; var sous by mutableStateOf(""); private set; var affiche by mutableStateOf<String?>(null); private set
    var episodes by mutableStateOf<List<Episode>>(emptyList()); private set; var epg by mutableStateOf<List<EpgEntry>>(emptyList()); private set
    var pause by mutableStateOf(false); private set; var attend by mutableStateOf(true); private set; var image by mutableStateOf(false); private set; var fini by mutableStateOf(false); private set
    var erreur by mutableStateOf<String?>(null); private set; var note by mutableStateOf<String?>(null)
    /** En millisecondes. Pour un direct : depuis le plus ancien moment gardé. */
    var pos by mutableLongStateOf(0); private set; var duree by mutableLongStateOf(0); private set
    var retard by mutableLongStateOf(0); private set
    var pistes by mutableStateOf<List<Piste>>(emptyList()); private set; var vitesse by mutableFloatStateOf(1f); private set; var remplir by mutableStateOf(false); private set
    var format by mutableFloatStateOf(16f / 9f); private set; var infos by mutableStateOf(""); private set
    var compte by mutableIntStateOf(0); private set
    var passages by mutableStateOf<List<Passage>>(emptyList()); private set
    private val sons = app.getSharedPreferences("bureau", 0)
    var volume by mutableIntStateOf(sons.getInt("volume", 100)); private set; var muet by mutableStateOf(false); private set
    val direct get() = cible is PlayerTarget.Live
    val ouvert get() = cible != null
    val rec get() = app.recordings.live
    val episode get() = episodes.firstOrNull { it.id == id }
    val suivant: Episode? get() = if (cible is PlayerTarget.Episode) episodes.getOrNull(episodes.indexOfFirst { it.id == id }.let { if (it < 0) Int.MAX_VALUE else it + 1 }) else null
    /** Le direct est en différé de plus de quinze secondes. */
    val differe by derivedStateOf { direct && retard > 15_000 }
    val passage: Passage? by derivedStateOf { if (duree <= 0 || direct) null else IntroSkip.at(pos, passages, duree) }
    val finProche: Boolean by derivedStateOf { suivant != null && !fini && (passage?.kind == Passage.Kind.CREDITS || passages.none { it.kind == Passage.Kind.CREDITS } && UpNextRule.show(duree, pos)) }

    // ---- mpv ----
    private var mpv: Mpv? = null; private var pret = CompletableDeferred<Mpv>(); private var tache: Job? = null; private var compteur: Job? = null; private var reconnexion: Job? = null
    private var reprise = false; private var depart = -1L; private var secours = false; private var essais = 0; private var cle: String? = null; private var debutCache = 0.0; private var voulu = false
    private var base = 0L; private var forme = -1; private var depuis = 0L; private val abr = AutoQuality(System.currentTimeMillis()); private val sautes = HashSet<Long>(); private var local = false; private var dernierDemarrage = 0L

    /** La fenêtre de la vidéo existe : mpv peut y dessiner. */
    fun fenetre(n: Long) { File(app.cacheDir, "direct").listFiles()?.forEach { it.delete() }; runCatching { Mpv(n, File(app.cacheDir, "direct"), options()) { e -> scope.launch { recevoir(e) } } }.onSuccess { mpv = it; it.poser("volume", "$volume"); pret.complete(it) }.onFailure { erreur = "Le lecteur vidéo n'a pas pu démarrer."; attend = false } }
    fun sansFenetre() { val m = mpv ?: return; mpv = null; pret = CompletableDeferred(); m.fermer(); File(app.cacheDir, "direct").listFiles()?.forEach { it.delete() } }
    private fun options(): Map<String, String> = buildMap { put("user-agent", XtreamClient.USER_AGENT); put("media-controls", "yes"); if (sons.getBoolean("passthrough", false)) put("audio-spdif", "ac3,eac3,dts,dts-hd,truehd") }

    init { scope.launch { while (true) { delay(250); suivre(); eveiller() } } }
    /** L'ordinateur ne s'endort pas pendant un enregistrement ; l'écran reste allumé quand on regarde. */
    private var eveil = 0
    private fun eveiller() { val n = if (!ouvert) 0 else (if (rec.value != null || !pause && !fini) 1 else 0) or (if (taille != Taille.CACHE && !pause && !fini && erreur == null) 2 else 0); if (n == eveil) return; eveil = n; if (com.sun.jna.Platform.isWindows()) runCatching { com.sun.jna.platform.win32.Kernel32.INSTANCE.SetThreadExecutionState(0x80000000.toInt() or n) } }

    fun memeQue(c: PlayerTarget, enr: String?): Boolean { val k = repo.catalog; return when { enr != null -> enr == enregistrement; c is PlayerTarget.Live -> direct && (c.id == id || k?.liveGroupById?.get(c.id)?.let { g -> g.key == k.liveGroupById[id]?.key } == true); c is PlayerTarget.Vod -> cible is PlayerTarget.Vod && c.id == id; c is PlayerTarget.Episode -> cible is PlayerTarget.Episode && c.epId == id; else -> c == cible } && ouvert }
    /** Ce qui joue déjà s'agrandit ; tout le reste le remplace. */
    fun ouvrir(c: PlayerTarget, enr: String? = null, t: Taille = Taille.GRAND) {
        if (memeQue(c, enr)) { taille = t; return }
        retenir(); arreterEnregistrement(); vider(); cible = c; enregistrement = enr; taille = t
        id = when (c) { is PlayerTarget.Live -> c.id; is PlayerTarget.Vod -> c.id; is PlayerTarget.Episode -> c.epId; is PlayerTarget.Timeshift -> c.channelId }; sid = (c as? PlayerTarget.Episode)?.seriesId ?: -1
        StreamWatch.register(proprio); Playback.active = 1; charger()
    }
    private fun vider() { compteur?.cancel(); reconnexion?.cancel(); titre = ""; sous = ""; affiche = null; episodes = emptyList(); epg = emptyList(); erreur = null; note = null; secours = false; essais = 0; base = 0; forme = -1; depuis = 0; depart = -1; cle = null; compte = 0; passages = emptyList(); pistes = emptyList(); vitesse = 1f; zero() }
    private fun zero() { pos = 0; duree = 0; retard = 0; fini = false; image = false; attend = true; pause = false; infos = "" }
    /** Arrête tout. Un enregistrement en cours continue sans image, sauf si [tout]. */
    fun fermer(tout: Boolean = false) {
        if (!tout && rec.value != null && erreur == null) { taille = Taille.CACHE; mpv?.poser("mute", "yes"); return }
        retenir(); arreterEnregistrement(); tache?.cancel(); compteur?.cancel(); reconnexion?.cancel(); voulu = false; mpv?.faire("stop"); StreamWatch.unregister(proprio); flux(false); cible = null; enregistrement = null; LectureEnCours.id = null; Playback.active = 0; vider(); Telechargements.rendre(app)
    }
    fun reduire() { if (sons.getBoolean("mini", true) && erreur == null && !fini) taille = Taille.PETIT else fermer() }
    fun agrandir() { taille = Taille.GRAND; mpv?.poser("mute", if (muet) "yes" else "no") }

    private var ouvertFlux = 0
    private fun flux(oui: Boolean) { if (ouvertFlux != 0) { StreamWatch.closed(ouvertFlux); ouvertFlux = 0 }; if (oui) ouvertFlux = StreamWatch.opened(proprio, StreamWatch.Kind.TS) }
    private fun cleDe(): String? = when (cible) { is PlayerTarget.Vod -> "vod:$id"; is PlayerTarget.Episode -> "ep:$sid:$id"; else -> null }
    /** Garde la position ; au bout de 94 %, le titre est vu et la suite se propose. */
    fun retenir() { val e = enregistrement; if (e != null) { if (pos > 0) app.recordings.savePosition(e, if (fini) 0 else pos); return }
        val k = cleDe() ?: return; if (k != cle || duree <= 0 || pos <= 0) return; val i = episodes.indexOfFirst { it.id == id }
        garderPosition(repo, k, sid, episodes.getOrNull(i), if (i < 0) null else episodes.getOrNull(i + 1), if (fini) duree else pos, duree, titre, sous, affiche) }

    private suspend fun jouer(u: String, a: Long = 0) { val m = pret.await(); rendre(m); erreur = null; zero(); abr.onSourceLoaded(); voulu = false; dernierDemarrage = System.currentTimeMillis(); flux(!local)
        m.poser("start", if (a > 0) "${a / 1000.0}" else "none"); m.poser("pause", "no"); m.poser("speed", "$vitesse"); m.poser("mute", if (muet || taille == Taille.CACHE) "yes" else "no"); m.poser("force-media-title", titre)
        val l = prefs.audioLang.first(); val s = prefs.subLang.first(); m.poser("alang", if (l == "fr") "fr,fra,fre" else if (l == "en") "en,eng" else ""); m.poser("slang", if (s == "fr") "fr,fra,fre" else if (s == "en") "en,eng" else ""); m.poser("sid", if (s == "off") "no" else "auto")
        // un direct ne se relance pas tout seul à l'intérieur de mpv : Lucarne choisit une autre adresse
        m.poser("demuxer-max-back-bytes", if (direct && prefs.livePause.first()) "3GiB" else "200MiB"); reserve(m, rec.value != null);         voulu = true; m.faire("loadfile", u, "replace") }

    /** L'abonnement n'accepte souvent qu'une connexion : l'ancienne est rendue avant toute nouvelle demande. */
    private suspend fun rendre(m: Mpv) { voulu = false; if (rec.value != null) reprise = true; m.poser("stream-record", "");   // sinon la prochaine ouverture écraserait ce qui est déjà écrit
        if (m.oui("idle-active")) return; m.faire("stop"); withContext(Dispatchers.IO) { var n = 0; while (!m.oui("idle-active") && n++ < 60) Thread.sleep(25); Thread.sleep(100) } }
    /** De la place pour une longue pause, et davantage pendant un enregistrement : il s'écrit au rythme où le direct arrive. */
    private fun reserve(m: Mpv, enregistre: Boolean) { val libre = app.cacheDir.usableSpace; val n = if (!direct) 400L shl 20 else if (enregistre) maxOf(1L shl 30, libre / 2) else (libre / 4).coerceIn(400L shl 20, 6L shl 30); m.poser("demuxer-max-bytes", "$n") }

    private fun charger() { tache?.cancel(); tache = scope.launch {
        val k = repo.catalog; val client = repo.client; val c = cible ?: return@launch; if (k == null || client == null) { erreur = "Catalogue pas encore chargé. Reviens dans un instant."; attend = false; return@launch }
        attend = true; erreur = null; val dl = Telechargements.de(app); val compteIci = prefs.compteEnPlace().orEmpty(); val fichier = cleDe()?.let { dl?.local(it, compteIci) }; local = fichier != null || enregistrement != null; LectureEnCours.id = cleDe()
        if (!local) { StreamWatch.takeOver(proprio); dl?.bloquer(true) } else dl?.bloquer(false)
        enregistrement?.let { e -> val x = app.recordings.list.value.firstOrNull { it.id == e } ?: run { erreur = "Cet enregistrement n'existe plus."; attend = false; return@launch }
            titre = x.title; affiche = x.icon; sous = "${x.channel} · ${dateFr(x.start / 1000)} à ${hhmm(x.start / 1000)}"; jouer(app.recordings.file(e).path, if (x.position in 15_000..(x.durationMs - 30_000)) x.position - 5_000 else 0); return@launch }
        when (c) {
            is PlayerTarget.Live -> { val g = k.liveGroupById[id]; val ch = k.liveById[id] ?: run { erreur = "Cette chaîne n'existe plus chez ton fournisseur."; attend = false; return@launch }
                titre = g?.title ?: ch.name; affiche = g?.icon ?: ch.icon; sous = liveOptions(k, g?.variants ?: listOf(ch)).firstOrNull { it.id == id }?.label.orEmpty(); jouer(if (secours != client.demo) client.liveUrl(id) else client.liveUrlTs(id))
                launch { delay(2_500); prefs.setLastLive(id, titre, affiche) }; epg = runCatching { repo.epg(g?.epgVariant?.id ?: id) }.getOrDefault(emptyList()) }
            is PlayerTarget.Timeshift -> { rendre(pret.await()); attend = true; titre = k.liveGroupById[id]?.title ?: "Replay"; affiche = k.liveGroupById[id]?.icon; if (epg.isEmpty()) epg = runCatching { repo.fullEpg(id).ifEmpty { repo.epg(id) } }.getOrDefault(emptyList()); sous = epg.firstOrNull { it.start == c.startSec }?.title ?: "Depuis ${hhmm(c.startSec)}"
                val debut = if (depuis > 0) depuis else c.startSec; val min = (c.durationMin + 30 - ((debut - c.startSec) / 60).toInt()).coerceAtLeast(30)
                if (forme >= 0) { base = debut; jouer(client.timeshiftForm(forme, id, debut, min), depart.coerceAtLeast(0)); depart = -1; return@launch }
                val p = prefs.replayKind().coerceIn(0, 2); val ordre = listOf(p) + (0..2).filter { it != p }; val l = (listOf(id) + k.liveGroupById[id]?.variants.orEmpty().filter { it.id != id && it.hasArchive }.map { it.id }).flatMap { x -> ordre.map { x to it } }
                val i = ReplayProbe.pick(l.map { (x, f) -> client.timeshiftForm(f, x, debut, min) }, parallel = 1, timeoutMs = 2_500) { client.probe(it) }
                if (i < 0) { erreur = "Ce replay ne répond pas pour le moment. Réessaie dans un instant."; attend = false } else { base = debut; forme = l[i].second; id = l[i].first; jouer(client.timeshiftForm(forme, id, debut, min)) } }
            is PlayerTarget.Vod -> { val v = k.vodById[id]; val garde = dl?.trouver("vod:$id", compteIci); val a = depart.takeIf { it >= 0 } ?: prefs.getPosition("vod:$id").let { if (it > 15_000) it - 5_000 else it }; depart = -1; cle = "vod:$id"
                if (v == null) { if (fichier != null && garde != null) { titre = garde.titre; affiche = garde.image; sous = garde.sous; jouer(fichier.path, a) } else { erreur = "Ce film n'existe plus chez ton fournisseur."; attend = false }; return@launch }
                val g = k.vodGroupById[id]; titre = stripYear(g?.title ?: v.name); affiche = g?.icon ?: v.icon; sous = k.vodLabel(v); jouer(fichier?.path ?: client.vodUrl(v.id, v.ext), a); sousTitresAjoutes() }
            is PlayerTarget.Episode -> { if (episodes.isEmpty()) episodes = episodesDe(app, repo, sid); val e = episodes.firstOrNull { it.id == id } ?: run { erreur = "Cet épisode est introuvable."; attend = false; return@launch }
                titre = stripYear(k.seriesGroupById[sid]?.title ?: dl?.trouver("ep:$sid:$id", compteIci)?.titre.orEmpty()); affiche = k.seriesGroupById[sid]?.cover; sous = "S${e.season} E${e.number} · ${cleanEpisodeTitle(e.title)}"; passages = emptyList()
                val a = depart.takeIf { it >= 0 } ?: prefs.getPosition("ep:$sid:$id").let { if (it > 15_000) it - 5_000 else it }; depart = -1; cle = "ep:$sid:$id"; jouer(fichier?.path ?: client.seriesUrl(e.id, e.ext), a); sousTitresAjoutes() }
        } } }

    private suspend fun recevoir(e: Mpv.Evenement) { when (e) {
        Mpv.Evenement.Charge -> { lirePistes() }
        Mpv.Evenement.Image -> { attend = false; if (!image && reprise && direct) { reprise = false; if (rec.value != null) app.recordings.suite()?.let { mpv?.poser("stream-record", it.path) } }; image = true; if (direct) abr.onReady(System.currentTimeMillis()); val m = mpv; val l = m?.nombre("video-params/w"); val h = m?.nombre("video-params/h"); val r = m?.nombre("video-params/aspect"); if (r != null && r > 0.3) format = r.toFloat()
            infos = listOfNotNull(if (l != null && h != null) "${l.toInt()} × ${h.toInt()}" else null, m?.lire("video-codec")?.substringBefore(' ')?.uppercase(), m?.lire("hwdec-current")?.takeIf { it.isNotBlank() && it != "no" }?.let { "décodé par la carte graphique" }, m?.lire("video-params/gamma")?.let { if (it == "pq") "HDR10" else if (it == "hlg") "HLG" else null }).joinToString(" · ") }
        is Mpv.Evenement.Fin -> if (voulu) { voulu = false; image = false
            if (e.erreur == null && !direct) { if (cible is PlayerTarget.Timeshift) { ouvrir(PlayerTarget.Live(id, CAT_ALL), t = taille); return }; pos = duree; fini = true; attend = false; retenir(); enchainer() } else panne(e.erreur) }
    } }
    private fun enchainer() { if (suivant == null) { if (taille == Taille.PETIT) compteur = scope.launch { delay(4_000); fermer() }; return }
        compteur?.cancel(); compteur = scope.launch { if (!prefs.autoNext.first()) return@launch; for (n in 8 downTo 1) { compte = n; delay(1000) }; compte = 0; suivant?.let(::aller) } }
    fun annulerSuite() { compteur?.cancel(); compte = 0 }

    /** Trois reconnexions, de plus en plus espacées, puis on dit ce qui se passe. */
    private fun panne(quoi: String?) { attend = true; if (local) { erreur = "Ce fichier ne se lit pas."; attend = false; return }; if (System.currentTimeMillis() - dernierDemarrage > 20_000) essais = 0; val client = repo.client ?: return
        reconnexion?.cancel(); reconnexion = scope.launch {
            if (direct && essais == 0) { client.autreLecture(client.liveUrl(id)); essais++; secours = !secours; charger(); return@launch }
            val u = withContext(Dispatchers.IO) { runCatching { client.authenticate() }.getOrNull() }; val max = u?.maxConnections?.toIntOrNull(); val n = u?.activeConnections?.toIntOrNull()
            if (max != null && n != null && max > 0 && n - 1 >= max) { erreur = "Ton compte est déjà utilisé sur un autre appareil. Arrête la lecture là-bas, puis réessaie."; attend = false }
            else if (essais < 4) { essais++; if (!direct && pos > 0) depart = pos; note = "Coupure : reconnexion…"; delay(1_000L shl essais); if (direct) secours = !secours; charger() }
            else { erreur = if (direct) "La chaîne ne répond pas. Réessaie, ou change de chaîne." else "Ce titre ne se lit pas pour le moment. Une autre version marche souvent."; attend = false; arreterEnregistrement() } } }
    fun reessayer() { essais = 0; if (!direct && pos > 0) depart = pos; erreur = null; charger() }

    /** L'état de mpv, quatre fois par seconde. */
    private var garde = 0
    private suspend fun suivre() { val m = mpv ?: return; if (!voulu || cible == null) return
        val p = withContext(Dispatchers.IO) { runCatching { Etat(m.nombre("time-pos"), m.nombre("duration"), m.oui("pause"), m.oui("paused-for-cache") || m.oui("seeking"), if (direct) m.lire("demuxer-cache-state") else null, if (direct) m.nombre("demuxer-cache-duration") else null) }.getOrNull() } ?: return
        if (!voulu || !image) return; pause = p.pause; val now = System.currentTimeMillis()
        if (p.attend != attend) { attend = p.attend; if (direct) if (p.attend) abr.onBuffering(now, !p.pause) else abr.onReady(now) }
        val t = p.pos ?: return
        if (direct) { val o = runCatching { JSONObject(p.cache!!) }.getOrNull(); val r = o?.optJSONArray("seekable-ranges")?.let { a -> (0 until a.length()).map { a.getJSONObject(it) }.firstOrNull { x -> t >= x.getDouble("start") - 1 && t <= x.getDouble("end") + 1 } }; if (r != null) { debutCache = r.getDouble("start"); val f = r.getDouble("end"); pos = ((t - debutCache) * 1000).toLong().coerceAtLeast(0); duree = ((f - debutCache) * 1000).toLong().coerceAtLeast(1); retard = (((f - t) * 1000).toLong() - 2_000).coerceAtLeast(0) }; qualiteAuto(now, ((p.avance ?: 0.0) * 1000).toLong()); surveillerEnregistrement(now) }
        else { pos = (t * 1000).toLong().coerceAtLeast(0); duree = ((p.duree ?: 0.0) * 1000).toLong().coerceAtLeast(0) }
        if (!p.pause && ++garde >= 240) { garde = 0; retenir() }
        val e = episode; if (e != null && duree > 0 && cle != vuPassages) { vuPassages = cle; val tm = repo.catalog?.seriesGroupById?.get(sid)?.variants?.firstOrNull { it.tmdb > 0 }?.tmdb ?: 0; if (tm > 0) scope.launch { runCatching { IntroSkip.load(tm, e.season, e.number, duree) }; if (episode?.id == e.id) passages = IntroSkip.all(tm, e.season, e.number) } }
        val x = passage; if (x != null && x.kind != Passage.Kind.CREDITS && x.start !in sautes && prefs.autoSkip.first()) { sautes += x.start; x.end?.let { allerA(it); note = if (x.kind == Passage.Kind.RECAP) "Résumé passé" else "Générique passé" } }
        val f = Minuterie.fin.value; if (f > 0 && Minuterie.reste(f) == null) { Minuterie.annuler(); if (rec.value == null) fermer(true) else fermer(); Dire.mot.value = "Minuterie : la lecture s'est arrêtée." }
    }
    private class Etat(val pos: Double?, val duree: Double?, val pause: Boolean, val attend: Boolean, val cache: String?, val avance: Double?)
    private var vuPassages: String? = null; private var dernierTic = 0L
    private suspend fun qualiteAuto(now: Long, avance: Long) { if (now - dernierTic < 1000) return; dernierTic = now; val k = repo.catalog ?: return; val g = k.liveGroupById[id] ?: return; if (g.variants.size < 2 || rec.value != null || !prefs.liveAutoQuality.first()) return
        val l = g.variants.sortedByDescending { Grouping.weight(it.name, k.liveMergedName[k.liveCat(it)]) }; val i = l.indexOfFirst { it.id == id }; if (i < 0) return; val q = runCatching { prefs.quality("live", g.key) }.getOrNull(); val haut = q?.let { n -> liveOptions(k, g.variants).firstOrNull { it.named(n) }?.id } ?: g.primary.id
        val vers = when (abr.tick(now, i, l.size, l.indexOfFirst { it.id == haut }.coerceAtLeast(0), !pause && !attend, avance, atEdge = retard < 15_000)) { AutoQuality.Decision.DOWN -> i + 1; AutoQuality.Decision.UP -> i - 1; else -> i }
        if (vers != i) l.getOrNull(vers)?.let { note = "Qualité ${k.liveLabel(it).substringBefore(" · ").ifBlank { "auto" }} · " + if (vers > i) "réseau lent" else "réseau rétabli"; id = it.id; charger() } }

    /** Un direct imaginaire, pour dessiner l'écran sans rien lire. */
    internal fun pourCapture(g: LiveGroup) { cible = PlayerTarget.Live(g.primary.id, CAT_ALL); id = g.primary.id; titre = g.title; affiche = g.icon; image = true; attend = false; pause = true; val t = System.currentTimeMillis() / 1000; epg = listOf(EpgEntry("Le grand plateau", "Débats et reportages, en direct.", t - 2400, t + 1800), EpgEntry("La soirée cinéma", "", t + 1800, t + 9000)); duree = 1_500_000; retard = 420_000; pos = duree - retard }

    // ---- commandes ----
    fun pausePour(oui: Boolean) { mpv?.poser("pause", if (oui) "yes" else "no"); pause = oui; if (oui) retenir() }
    fun basculer() { if (erreur != null) reessayer() else if (fini) { annulerSuite(); fini = false; depart = 0; charger() } else pausePour(!pause) }
    fun allerA(ms: Long) { if (direct) { mpv?.faire("seek", "${debutCache + ms / 1000.0}", "absolute+exact"); pos = ms; return }
        if (cible is PlayerTarget.Timeshift) { allerReplay(base + ms / 1000); return }
        val v = ms.coerceIn(0, maxOf(0, duree - 1_000)); mpv?.faire("seek", "${v / 1000.0}", "absolute+exact"); pos = v }
    val heureReplay get() = base + pos / 1000
    /** Dans un replay, à une heure précise : dans ce qui est déjà ouvert si possible, sinon on redemande au serveur. */
    fun allerReplay(h: Long) { val c = cible as? PlayerTarget.Timeshift ?: return; val dans = (h - base) * 1000; if (dans in 0 until duree - 2_000) { mpv?.faire("seek", "${dans / 1000.0}", "absolute"); pos = dans } else { retarderReplay(h.coerceIn(c.startSec, System.currentTimeMillis() / 1000 - 60)) } }
    private fun retarderReplay(h: Long) { depuis = h / 60 * 60; depart = (h - depuis) * 1000; charger() }
    fun sauter(ms: Long) { if (direct) { if (pos + ms >= duree - 2_000) auDirect() else allerA((pos + ms).coerceAtLeast(0)) } else allerA(pos + ms) }
    fun auDirect() { if (!direct) return; mpv?.faire("seek", "${debutCache + (duree - 2_500).coerceAtLeast(0) / 1000.0}", "absolute"); if (pause) pausePour(false) }
    fun depuisLeDebut() { val now = System.currentTimeMillis() / 1000; val p = epg.firstOrNull { now in it.start until it.stop } ?: return; val a = repo.catalog?.liveGroupById?.get(id)?.variants?.firstOrNull { it.hasArchive } ?: return; ouvrir(PlayerTarget.Timeshift(a.id, p.start, ((p.stop - p.start) / 60).toInt().coerceAtLeast(1))) }
    val replayPossible get() = direct && repo.catalog?.liveGroupById?.get(id)?.variants?.any { it.hasArchive } == true
    fun aller(e: Episode) { retenir(); annulerSuite(); id = e.id; depart = -1; fini = false; essais = 0; charger() }
    fun zapper(n: Int) { retenir(); arreterEnregistrement(); secours = false; essais = 0; epg = emptyList(); id = n; repo.catalog?.liveGroupById?.get(n)?.let { titre = it.title; affiche = it.icon; sous = "" }; zero(); charger() }
    var voisines: List<LiveGroup> = emptyList()
    fun zap(d: Int) { val l = voisines; val i = l.indexOfFirst { g -> g.variants.any { it.id == id } }; if (l.size > 1) zapper(l[if (i < 0) 0 else (i + d + l.size) % l.size].primary.id) }
    fun version(n: Int, nom: String) { val k = repo.catalog ?: return; val cleG = (if (direct) k.liveGroupById[id]?.key else k.vodGroupById[id]?.key) ?: return; scope.launch { prefs.setQuality(if (direct) "live" else "vod", cleG, nom) }; if (n == id) return; if (direct) { val r = rec.value; if (r != null) arreterEnregistrement(); id = n; secours = false; essais = 0; charger() } else { retenir(); depart = pos; id = n; charger() } }
    fun regler(v: Int) { volume = v.coerceIn(0, 100); muet = false; mpv?.poser("mute", "no"); mpv?.poser("volume", "$volume"); sons.edit().putInt("volume", volume).apply() }
    fun couperSon() { muet = !muet; mpv?.poser("mute", if (muet) "yes" else "no") }
    fun allure(v: Float) { vitesse = v; mpv?.poser("speed", "$v") }
    fun remplirEcran() { remplir = !remplir; mpv?.poser("panscan", if (remplir) "1.0" else "0.0") }
    fun marge(bas: Int, hauteur: Int) { mpv?.poser("sub-pos", "${(100 - bas * 100 / hauteur.coerceAtLeast(1)).coerceIn(60, 100)}") }
    fun piste(genre: String, n: Int?) { mpv?.poser(if (genre == "audio") "aid" else "sid", n?.toString() ?: "no"); scope.launch { delay(150); lirePistes() } }
    private fun lirePistes() { val m = mpv ?: return; val a = runCatching { JSONArray(m.lire("track-list")) }.getOrNull() ?: return; val n = HashMap<String, Int>()
        pistes = (0 until a.length()).map { a.getJSONObject(it) }.filter { it.optString("type") in setOf("audio", "sub") }.map { o -> val g = o.getString("type"); val i = (n[g] ?: 0) + 1; n[g] = i; val l = o.optString("lang").takeIf { it.isNotBlank() && it != "und" }?.let { java.util.Locale.forLanguageTag(it).getDisplayLanguage(java.util.Locale.FRENCH).replaceFirstChar { c -> c.uppercase() } }
            Piste(o.getInt("id"), g, listOfNotNull(l, o.optString("title").takeIf { it.isNotBlank() && !it.equals(l, true) }, if (g == "audio") o.optString("codec").uppercase().takeIf { it.isNotBlank() } else null).joinToString(" · ").ifEmpty { "Piste $i" }, o.optBoolean("selected")) } }
    private fun sousTitresAjoutes() { val k = cleDe() ?: return; val f = SousTitres.pret(app, k) ?: return; scope.launch { repeat(40) { if (image) { mpv?.faire("sub-add", f.path, "select", "Ajoutés dans Lucarne", "fr"); lirePistes(); return@launch }; delay(250) } } }
    fun poserSousTitres(t: String) { val k = cleDe() ?: return; SousTitres.poser(app, k, t); sousTitresAjoutes(); note = "Sous-titres ajoutés" }
    fun decaler(demi: Int) { val d = (mpv?.nombre("sub-delay") ?: 0.0) + demi * 0.5; mpv?.poser("sub-delay", "$d"); note = "Sous-titres : ${if (d > 0) "+" else ""}${String.format(java.util.Locale.FRANCE, "%.1f", d)} s" }
    fun photo(): File? = File(app.cacheDir, "image.png").takeIf { mpv?.faire("screenshot-to-file", it.path, "subtitles") == true }

    // ---- enregistrer ----
    /** [fin] en millisecondes ; 0 : jusqu'à ce qu'on arrête. */
    fun enregistrer(nom: String, fin: Long) { val g = repo.catalog?.liveGroupById?.get(id); val (f, e) = app.recordings.commencer(nom, titre, affiche, g?.key ?: "#$id", fin); if (f == null) { note = e; return }; tailleVue = 0; tailleDepuis = System.currentTimeMillis()
        mpv?.let { reserve(it, true) }; if (mpv?.poser("stream-record", f.path) == true) note = "Enregistrement en cours" else { app.recordings.terminer(); note = "Cette chaîne ne peut pas être enregistrée." } }
    fun arreterEnregistrement() { reprise = false; val r = rec.value ?: return; mpv?.poser("stream-record", ""); mpv?.let { reserve(it, false) }; app.recordings.terminer(); note = "Enregistrement gardé dans Vidéos › Lucarne"; if (taille == Taille.CACHE) Dire.mot.value = "« ${r.titre} » est enregistré dans Vidéos › Lucarne." }
    private var tailleVue = 0L; private var tailleDepuis = 0L
    private fun surveillerEnregistrement(now: Long) { val r = rec.value ?: return; if (r.fin in 1..now) { arreterEnregistrement(); if (taille == Taille.CACHE) fermer(true); return }
        if (app.recordings.dossier.usableSpace < 1L shl 30) { arreterEnregistrement(); Dire.mot.value = "Plus assez de place : l'enregistrement s'est arrêté."; return }
        val n = app.recordings.file(r.id).length(); if (n != tailleVue) { tailleVue = n; tailleDepuis = now } }
}
