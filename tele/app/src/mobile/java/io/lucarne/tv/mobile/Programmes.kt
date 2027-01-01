package io.lucarne.tv.mobile

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import io.lucarne.tv.LucarneApp
import io.lucarne.tv.data.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/**
 * Enregistrer plus tard, depuis le guide. À l'heure dite, l'appli se réveille seule, ouvre la chaîne sans l'afficher et l'écrit sur le
 * téléphone. L'abonnement n'a souvent qu'une connexion : si autre chose joue par internet, l'enregistrement demandé passe d'abord.
 */
object Programmes {
    data class Prevu(val chaine: Int, val cle: String, val nom: String, val icone: String?, val titre: String, val debut: Long, val fin: Long, val compte: String) { val id get() = "$chaine-$debut" }
    private const val MARGE = 60L; private const val APRES = 300L
    private val _liste = MutableStateFlow<List<Prevu>>(emptyList()); private var lu = false
    private fun sp(c: Context) = c.applicationContext.getSharedPreferences("programmes", Context.MODE_PRIVATE)
    fun liste(c: Context): StateFlow<List<Prevu>> { if (!lu) { lu = true; _liste.value = runCatching { lire(sp(c).getString("liste", "[]")!!) }.getOrDefault(emptyList()).filter { it.fin > System.currentTimeMillis() / 1000 } }; return _liste }
    fun lire(t: String): List<Prevu> = JSONArray(t).let { a -> (0 until a.length()).map { a.getJSONObject(it) }.map { o -> Prevu(o.getInt("c"), o.getString("k"), o.getString("n"), o.optString("i").ifEmpty { null }, o.getString("t"), o.getLong("d"), o.getLong("f"), o.optString("m")) } }
    fun ecrire(l: List<Prevu>) = JSONArray(l.map { JSONObject().put("c", it.chaine).put("k", it.cle).put("n", it.nom).put("i", it.icone ?: "").put("t", it.titre).put("d", it.debut).put("f", it.fin).put("m", it.compte) }).toString()
    private fun garder(c: Context, l: List<Prevu>) { _liste.value = l.sortedBy { it.debut }; sp(c).edit().putString("liste", ecrire(_liste.value)).apply() }

    /** Ce qui se chevauche ne peut pas être enregistré ensemble : rend l'autre programme, sinon null. */
    fun conflit(l: List<Prevu>, p: Prevu) = l.firstOrNull { it.id != p.id && it.debut - MARGE < p.fin + APRES && p.debut - MARGE < it.fin + APRES }
    fun ajouter(c: Context, p: Prevu) { garder(c, liste(c).value.filter { it.id != p.id } + p); poser(c, p) }
    fun retirer(c: Context, p: Prevu) { garder(c, liste(c).value.filter { it.id != p.id }); intention(c, p, PendingIntent.FLAG_NO_CREATE)?.let { c.getSystemService(AlarmManager::class.java)?.cancel(it); it.cancel() } }
    fun toutPoser(c: Context) = liste(c).value.forEach { poser(c, it) }

    private fun intention(c: Context, p: Prevu, f: Int): PendingIntent? = PendingIntent.getBroadcast(c, p.id.hashCode(), Intent(c, Reveil::class.java).setAction("io.lucarne.tv.ENREGISTRER").setData(Uri.parse("lucarne-enregistrer://" + p.id)), f or PendingIntent.FLAG_IMMUTABLE)
    /** L'alarme « réveil » est la seule qu'Android tient à la minute, téléphone en veille, et qui permet d'enregistrer en fond. */
    @SuppressLint("MissingPermission")
    private fun poser(c: Context, p: Prevu) { val am = c.getSystemService(AlarmManager::class.java) ?: return; val i = intention(c, p, PendingIntent.FLAG_UPDATE_CURRENT) ?: return; val t = maxOf((p.debut - MARGE) * 1000, System.currentTimeMillis() + 2_000)
        runCatching { if (exact(c)) am.setAlarmClock(AlarmManager.AlarmClockInfo(t, PendingIntent.getActivity(c, 43, Intent(c, io.lucarne.tv.MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)), i) else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t, i) } }
    fun exact(c: Context) = Build.VERSION.SDK_INT < 31 || c.getSystemService(AlarmManager::class.java)?.canScheduleExactAlarms() == true

    /** L'heure est venue. */
    suspend fun lancer(app: LucarneApp, id: String) {
        val p = liste(app).value.firstOrNull { it.id == id } ?: return; garder(app, liste(app).value.filter { it.id != id }); val jusque = (p.fin + APRES) * 1000
        fun echec(m: String) { Fond.annoncer(app, p.titre, "Pas enregistré : $m") }
        if (System.currentTimeMillis() > p.fin * 1000) { echec("le téléphone était éteint."); return }
        if (app.prefs.compteEnPlace().orEmpty() != p.compte) { echec("ce programme est sur un autre compte."); return }
        val compte = app.prefs.account.first() ?: return echec("aucun compte.")
        // la chaîne est déjà à l'écran : le lecteur enregistre lui-même, sans deuxième connexion
        if (Lectures.cle == "live:${p.cle}" && Playback.active > 0 && app.recordings.live.value == null) { val e = app.recordings.start(p.titre, p.nom, p.icone, p.cle, jusque); if (e != null) echec(e); return }
        if (app.recordings.live.value != null) return echec("un autre enregistrement est en cours.")
        val client = XtreamClient(compte); val o = StreamWatch.Owner("programme")
        if (!client.tamponnable(p.chaine)) return echec("cette chaîne n'a pas de flux enregistrable.")
        val s = LiveSession(java.io.File(app.cacheDir, "direct/p${System.nanoTime()}"), 64L shl 20, XtreamClient.USER_AGENT); s.owner = o
        StreamWatch.register(o); StreamWatch.takeOver(o); Telechargements.de(app)?.bloquer(true)
        app.recordings.start(p.titre, p.nom, p.icone, p.cle, jusque)?.let { StreamWatch.unregister(o); s.release(); Telechargements.rendre(app); return echec(it) }
        s.tap = { b, n -> app.recordings.write(b, n) }; s.start(client.liveUrlTs(p.chaine)); EnregistreFond.de(app).garder(s, o, p.chaine); Fond.ajuster(app)
        delay(45_000); if (s.buffer.writeOffset == 0L) { app.recordings.live.value?.let { app.recordings.finish(); app.recordings.delete(it.id) }; echec("la chaîne n'a pas répondu.") }
    }

    /** Les lignes de menu d'un programme à venir ; vide s'il est commencé ou si la chaîne n'est pas enregistrable. */
    fun actions(c: Context, repo: Repository, g: LiveGroup, e: EpgEntry, droit: () -> Unit, dire: (String) -> Unit): List<io.lucarne.tv.ui.MenuAction> {
        if (e.start <= System.currentTimeMillis() / 1000 || io.lucarne.tv.ui.UiMode.preview) return emptyList(); val cl = repo.client ?: return emptyList(); if (cl.demo || !cl.tamponnable(g.primary.id)) return emptyList()
        val p = Prevu(g.primary.id, g.key, g.title, g.icon, e.title, e.start, e.stop, repo.prefs.compteNow.value.orEmpty()); val l = liste(c).value
        if (l.any { it.id == p.id }) return listOf(io.lucarne.tv.ui.MenuAction("Ne plus enregistrer", "Prévu de ${io.lucarne.tv.ui.hhmm(p.debut)} à ${io.lucarne.tv.ui.hhmm(p.fin)}") { retirer(c, p) })
        val x = conflit(l, p)
        return listOf(io.lucarne.tv.ui.MenuAction("Enregistrer", if (x != null) "Remplace « ${x.titre} », à la même heure" else "Tout seul, même appli fermée. Le téléphone doit rester allumé") { droit(); if (x != null) retirer(c, x); ajouter(c, p); dire("Enregistrement prévu à ${io.lucarne.tv.ui.hhmm(p.debut)}")
            if (!exact(c)) { dire("Autorise les alarmes pour que l'enregistrement parte à l'heure"); if (Build.VERSION.SDK_INT >= 31) runCatching { c.startActivity(Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:" + c.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } } })
    }
}

/** L'alarme d'un enregistrement ; après un redémarrage ou un accord donné, toutes sont reposées. */
class Reveil : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) { val app = c.applicationContext as? LucarneApp ?: return
        if (i.action != "io.lucarne.tv.ENREGISTRER") { Programmes.toutPoser(app); return }
        val id = i.data?.toString()?.substringAfter("://") ?: return
        // le service démarre tout de suite, pendant que l'alarme l'autorise encore
        runCatching { app.startForegroundService(Intent(app, Fond::class.java).setAction("preparer")) }
        val r = goAsync(); app.scope.launch { val j = launch { runCatching { Programmes.lancer(app, id) } }; delay(8_000); r.finish(); j.join(); Fond.ajuster(app) } }
}
