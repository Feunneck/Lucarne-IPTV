package io.lucarne.tv

import android.os.Bundle
import androidx.activity.ComponentActivity
import android.content.Intent
import androidx.activity.compose.setContent
import io.lucarne.tv.ui.DeepLink
import io.lucarne.tv.ui.LucarneTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        if (createdAt == 0L) createdAt = android.os.SystemClock.elapsedRealtime()
        super.onCreate(savedInstanceState)
        val app = application as LucarneApp
        // rouverte depuis les applis récentes ou recréée : le lien d'un ancien rappel ne rejoue pas
        if (savedInstanceState == null && (intent?.flags ?: 0) and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) DeepLink.recevoir(intent?.data)
        setContent {
            LucarneTheme {
                Racine(app)
            }
        }
        window.setBackgroundDrawable(null)
        runCatching { io.lucarne.tv.ui.Mesures.suivre(this) }
        // le service Accueil du launcher (accessibilité) ne doit pas faire recalculer l'accessibilité de Compose à chaque image
        io.lucarne.tv.ui.A11yTrim.install(this)
    }

    private var catalogLoop: kotlinx.coroutines.Job? = null
    override fun onResume() {
        super.onResume()
        io.lucarne.tv.ui.A11yTrim.refresh(this)
        io.lucarne.tv.data.ReminderBus.appInFront = true
        val app = application as LucarneApp
        app.phone.start()
        app.scope.launch { app.updates.check()?.let { v -> android.widget.Toast.makeText(app, "Lucarne ${v.name} est disponible : Réglages, Aide.", android.widget.Toast.LENGTH_LONG).show() } }
        // films, séries, chaînes : mise à jour silencieuse à chaque retour, puis toutes les 5 min tant que l'appli reste affichée
        // (une TV reste des heures au premier plan) ; la vérification légère ne télécharge rien si rien n'a changé
        catalogLoop?.cancel()
        catalogLoop = app.scope.launch { launch { while (true) { app.google.synchroniser(); kotlinx.coroutines.delay(10 * 60_000L) } }; while (true) { app.repo.refreshIfStale(); kotlinx.coroutines.delay(5 * 60_000L) } }
    }
    override fun onPause() {
        io.lucarne.tv.data.ReminderBus.appInFront = false
        catalogLoop?.cancel(); catalogLoop = null
        val app = application as LucarneApp
        app.phone.stop()
        app.scope.launch { app.google.synchroniser() }   // ce qui vient d'être regardé part tout de suite
        super.onPause()
    }

    /** Rappel affiché : la touche Menu (≡) amène le focus sur son bandeau (sinon les touches restent à l'écran dessous). */
    @android.annotation.SuppressLint("RestrictedApi")   // appel normal de super.dispatchKeyEvent (alerte du lint à tort)
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        io.lucarne.tv.data.Compilation.touche = android.os.SystemClock.uptimeMillis()
        if (io.lucarne.tv.data.ReminderBus.current.value != null &&
            (event.keyCode == android.view.KeyEvent.KEYCODE_MENU || !io.lucarne.tv.ui.ReminderFocus.inBanner)) {
            if (event.action == android.view.KeyEvent.ACTION_DOWN && event.repeatCount == 0) io.lucarne.tv.ui.ReminderFocus.request.value++
            return true
        }
        return try {
            super.dispatchKeyEvent(event)
        } catch (e: IllegalStateException) {
            if (e.message?.contains("FocusRequester") != true) throw e
            android.util.Log.w("Lucarne", "focus pas encore prêt, appui ignoré")
            true
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        DeepLink.recevoir(intent.data)
    }
}

@Volatile var createdAt = 0L
