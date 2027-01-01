package io.lucarne.tv.ui

import android.annotation.SuppressLint
import android.webkit.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.viewinterop.AndroidView
import io.lucarne.tv.data.Twitch
import kotlinx.coroutines.*

/** Ce que montre l'onglet Twitch, le même sur la télé et sur le téléphone. */
class TwitchModele(val twitch: Twitch?, debut: Etape? = null) {
    enum class Etape { CLIENT, RELIER, CODE, PRET }
    var etape by mutableStateOf(debut ?: depart()); private set
    var suivis by mutableStateOf<List<Twitch.Direct>?>(null); var tendances by mutableStateOf<List<Twitch.Direct>?>(null); var jeux by mutableStateOf<List<Twitch.Jeu>>(emptyList())
    var code by mutableStateOf<Twitch.Code?>(null); var erreur by mutableStateOf<String?>(null); var occupe by mutableStateOf(false); var nom by mutableStateOf(twitch?.nom)
    private var lu = 0L
    private fun depart() = when { twitch == null || twitch.relie -> Etape.PRET; twitch.pret -> Etape.RELIER; else -> Etape.CLIENT }

    fun poserClient(v: String): Boolean { if (!Regex("[a-z0-9]{20,40}").matches(v.trim())) { erreur = "Un Client ID compte environ 30 lettres et chiffres, sans espace."; return false }; twitch?.client = v; erreur = null; etape = Etape.RELIER; return true }
    fun changerClient() { erreur = null; etape = Etape.CLIENT }
    /** Demande un code, puis attend que l'utilisateur l'ait validé chez Twitch. À lancer dans la vie de l'écran : le quitter arrête l'attente. */
    suspend fun relier() { val t = twitch ?: return; occupe = true; erreur = null
        try { val c = withContext(Dispatchers.IO) { t.demanderCode() }; if (c == null) { erreur = "Twitch n'a pas accepté ce Client ID, ou Internet ne répond pas. Vérifie-le, et que l'application créée est bien de type « Public »."; return }
            code = c; etape = Etape.CODE; occupe = false; val fin = System.currentTimeMillis() + c.expire * 1000L
            while (System.currentTimeMillis() < fin) { delay(c.pause * 1000L); when (withContext(Dispatchers.IO) { t.verifier(c) }) { Twitch.Reponse.RELIE -> { nom = t.nom; code = null; etape = Etape.PRET; charger(true); return }; Twitch.Reponse.REFUS -> break; else -> {} } }
            erreur = "Le code n'est plus valable. Demande-en un nouveau."; etape = Etape.RELIER
        } finally { occupe = false; if (etape == Etape.CODE) { code = null; etape = Etape.RELIER } }
    }
    suspend fun charger(force: Boolean = false) { val t = twitch ?: return; if (etape != Etape.PRET || !force && System.currentTimeMillis() - lu < 60_000) return
        coroutineScope { val a = async(Dispatchers.IO) { t.suivis() }; val b = async(Dispatchers.IO) { t.tendances() }; val c = async(Dispatchers.IO) { if (jeux.isEmpty()) t.jeux() else null }; a.await()?.let { suivis = it; lu = System.currentTimeMillis() }; b.await()?.let { tendances = it }; c.await()?.let { jeux = it } }
        if (!t.relie) { etape = depart(); erreur = "Ton compte Twitch n'est plus relié." } else if (suivis == null && tendances == null) erreur = "Twitch ne répond pas pour le moment." else erreur = null; nom = t.nom }
    suspend fun jeu(j: Twitch.Jeu) = withContext(Dispatchers.IO) { twitch?.tendances(null, j.id) }
    suspend fun chercher(q: String) = withContext(Dispatchers.IO) { twitch?.chercher(q) }
    suspend fun oublier() { withContext(Dispatchers.IO) { twitch?.oublier() }; suivis = null; tendances = null; lu = 0; nom = null; etape = depart() }

    companion object {
        const val CREER = "https://dev.twitch.tv/console/apps/create"
        /** Ce qu'il faut remplir chez Twitch, mot pour mot. */
        val ETAPES = listOf("Ouvre la page de Twitch et connecte-toi (Twitch demande d'avoir activé la validation en deux étapes)." to null,
            "Nom" to "Lucarne de (ton pseudo)", "URL de redirection OAuth" to "http://localhost", "Catégorie" to "Application Integration", "Type de client" to "Public", "Clique sur Créer, puis Gérer, et copie l'« ID client ». Ne crée pas de « secret », Lucarne n'en a pas besoin." to null)
        @Volatile private var unique: TwitchModele? = null
        fun de(ctx: android.content.Context) = if (UiMode.preview) essai ?: TwitchModele(null) else unique ?: TwitchModele(Twitch.de(ctx)).also { unique = it }
        /** Captures : un contenu inventé. */
        var essai: TwitchModele? = null
        /** La liste d'où l'on vient : gauche et droite y passent d'une chaîne à l'autre. */
        var file: List<String> = emptyList()
    }
}

/** Le lecteur officiel de Twitch, ou son tchat, dans une page servie par l'appareil. */
class PageTwitch { internal var vue: WebView? = null; var etat by mutableStateOf("")
    fun js(s: String, suite: ((String) -> Unit)? = null) { vue?.evaluateJavascript(s) { suite?.invoke(it.orEmpty()) } }
    fun basculer() = js("basculer()")
    fun muet(oui: Boolean) = js("p.setMuted($oui)")
    fun qualite(q: String) = js("p.setQuality(${kotlinx.serialization.json.JsonPrimitive(q)})")
    /** [groupe, nom] de chaque qualité, et celle en cours. */
    fun qualites(f: (List<Pair<String, String>>, String) -> Unit) = js("qualites()") { s -> runCatching { val l = org.json.JSONArray(org.json.JSONTokener(s).nextValue() as String); val x = (0 until l.length()).map { l.getJSONArray(it).let { a -> a.optString(0) to a.optString(1) } }; f(x.dropLast(1), x.last().second) } }
    /** Rend la main aux commandes de Twitch (avertissement de contenu à valider, par exemple). */
    fun donnerLaMain(oui: Boolean) { vue?.apply { isFocusable = oui; isFocusableInTouchMode = oui; if (oui) requestFocus() else clearFocus() } }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun VueTwitch(login: String, page: PageTwitch, modifier: Modifier = Modifier, commandes: Boolean = false, chat: Boolean = false, focalisable: Boolean = true) {
    if (UiMode.preview) { Box(modifier.background(Color(0xFF0B0D12))); return }
    val vie = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(vie) { val o = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_STOP) page.vue?.onPause() else if (e == androidx.lifecycle.Lifecycle.Event.ON_START) page.vue?.onResume() }; vie.addObserver(o); onDispose { vie.removeObserver(o) } }
    key(login) {
        // Sans le composant WebView du système (absent, ou en pleine mise à jour), l'écran le dit au lieu de s'arrêter.
        AndroidView({ c -> runCatching { WebView(c) }.getOrElse { page.vue = null; page.etat = "erreur"; android.view.View(c) }.also { w -> (w as? WebView)?.apply {
            setBackgroundColor(android.graphics.Color.BLACK); isFocusable = focalisable; isFocusableInTouchMode = focalisable
            settings.apply { javaScriptEnabled = true; domStorageEnabled = true; mediaPlaybackRequiresUserGesture = false; allowFileAccess = false; allowContentAccess = false }
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            webChromeClient = object : WebChromeClient() {}
            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse? = if (r.url.host == "localhost" && r.isForMainFrame) WebResourceResponse("text/html", "utf-8", Twitch.page(login, commandes).byteInputStream()) else null
                // un lien du tchat ou du lecteur ne remplace pas la page
                override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest) = r.isForMainFrame && r.url.host != "localhost" && !(chat && r.url.host.orEmpty().endsWith("twitch.tv"))
                override fun onReceivedError(v: WebView, r: WebResourceRequest, e: WebResourceError) { if (r.isForMainFrame) v.post { page.etat = "erreur" } }
                override fun onRenderProcessGone(v: WebView, d: RenderProcessGoneDetail): Boolean { page.vue = null; page.etat = "erreur"; (v.parent as? android.view.ViewGroup)?.removeView(v); v.destroy(); return true }
            }
            addJavascriptInterface(object { @JavascriptInterface fun dire(m: String) { post { page.etat = m.take(20) } } }, "Lucarne")
            page.vue = this; page.etat = ""; loadUrl(if (chat) Twitch.chat(login) else Twitch.ORIGINE + "/")
        } } }, modifier, onRelease = { v -> if (v is WebView) { if (page.vue === v) page.vue = null; v.loadUrl("about:blank"); v.destroy() } })
    }
}
