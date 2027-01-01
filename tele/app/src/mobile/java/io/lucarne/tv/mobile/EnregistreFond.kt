package io.lucarne.tv.mobile

import io.lucarne.tv.data.LiveSession
import io.lucarne.tv.data.Recordings
import io.lucarne.tv.data.StreamWatch
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * Le lecteur est fermé, l'enregistrement continue : la même connexion passe ici, sans coupure dans le fichier.
 * Rouvrir la chaîne la rend au lecteur ; toute autre lecture par internet arrête l'enregistrement et garde ce qui est écrit.
 */
class EnregistreFond(private val scope: CoroutineScope, private val enr: Recordings, private val libere: () -> Unit, private val coupe: () -> Unit) {
    private class Tenu(val session: LiveSession, val proprio: StreamWatch.Owner, val cle: String)
    @Volatile private var tenu: Tenu? = null; private var veille: Job? = null
    private val _chaine = MutableStateFlow<Int?>(null)
    /** La chaîne enregistrée sans lecteur ouvert. */
    val chaine: StateFlow<Int?> = _chaine
    val actif get() = tenu != null

    @Synchronized fun garder(s: LiveSession, o: StreamWatch.Owner, id: Int): Boolean {
        val l = enr.live.value ?: return false; relacher(); val t = Tenu(s, o, l.key); tenu = t; _chaine.value = id
        o.stopper = { val f = enr.finish(); fermer(t); if (f) coupe() }
        veille = scope.launch {
            while (enr.live.value != null) { if (s.failed != null) { enr.finish(); enr.note = "Enregistrement arrêté : la chaîne ne répond plus." }; delay(500) }
            fermer(t)
        }
        return true
    }
    /** Le lecteur rouvert sur la même chaîne reprend la connexion en cours. */
    @Synchronized fun reprendre(cle: String?): Pair<LiveSession, StreamWatch.Owner>? {
        val t = tenu ?: return null; if (t.cle != cle || enr.live.value?.key != cle || t.session.failed != null) return null
        veille?.cancel(); tenu = null; _chaine.value = null; StreamWatch.unregister(t.proprio); return t.session to t.proprio
    }
    private fun relacher() { tenu?.let(::fermer) }
    @Synchronized private fun fermer(t: Tenu) { if (tenu !== t) return; tenu = null; _chaine.value = null; veille?.cancel(); StreamWatch.unregister(t.proprio); t.session.release(); libere() }

    companion object {
        @Volatile private var unique: EnregistreFond? = null
        fun de(app: io.lucarne.tv.LucarneApp): EnregistreFond = unique ?: synchronized(this) { unique ?: EnregistreFond(app.scope, app.recordings,
            { Telechargements.rendre(app) },
            { android.os.Handler(android.os.Looper.getMainLooper()).post { android.widget.Toast.makeText(app, "Enregistrement arrêté et gardé : une autre lecture a pris la connexion.", android.widget.Toast.LENGTH_LONG).show() } }).also { unique = it; suivre(app) } }
        /** La notification suit l'enregistrement, et l'heure d'arrêt est tenue même si plus rien n'arrive du serveur. */
        private fun suivre(app: io.lucarne.tv.LucarneApp) { app.scope.launch {
            var avant: Recordings.Live? = null
            app.recordings.live.collect { l -> Fond.ajuster(app); val fini = avant; avant = l
                if (l == null) { delay(100); if (fini != null && !io.lucarne.tv.data.ReminderBus.appInFront) Fond.annoncer(app, fini.title, app.recordings.note) }
                else if (l.until > 0) launch { delay((l.until - System.currentTimeMillis()).coerceAtLeast(0) + 2_000); if (app.recordings.live.value?.id == l.id) { app.recordings.finish(); app.recordings.note = "Enregistrement terminé : ${l.title}" } } }
        } }
    }
}
