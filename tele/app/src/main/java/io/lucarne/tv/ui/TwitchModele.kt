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
