package io.lucarne.tv.data

import io.lucarne.tv.ui.DeepLink
import org.json.JSONObject

/** Le téléphone relié sert de télécommande : une touche, une recherche, ou un titre à ouvrir. Seulement quand Lucarne est à l'écran. */
object Commande {
    private val TOUCHES = mapOf("haut" to 19, "bas" to 20, "gauche" to 21, "droite" to 22, "ok" to 23, "retour" to 4, "menu" to 82, "lecture" to 85, "chaine+" to 166, "chaine-" to 167)
    private val ROUTE = Regex("""(vod|series|play/live|play/vod)/\d{1,10}|play/ep/\d{1,10}/\d{1,10}""")
    /** L'action à faire, ou null si la demande est incorrecte. */
    fun lire(t: String): Pair<String, String>? { val o = runCatching { JSONObject(t) }.getOrNull() ?: return null
        o.optString("touche").takeIf { it in TOUCHES }?.let { return "touche" to it }; o.optString("ouvrir").takeIf(ROUTE::matches)?.let { return "ouvrir" to it }
        return if (o.has("chercher")) "chercher" to o.optString("chercher").take(80) else null }
    private val fil = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "lucarne-commande").apply { isDaemon = true } }
    private val robot by lazy { android.app.Instrumentation() }
    fun faire(a: Pair<String, String>) { when (a.first) {
        "touche" -> fil.execute { runCatching { robot.sendKeyDownUpSync(TOUCHES.getValue(a.second)) } }   // touche envoyée à notre propre fenêtre, jamais à une autre appli
        "ouvrir" -> DeepLink.pending.value = a.second
        "chercher" -> { DeepLink.recherche.value = a.second; DeepLink.homeTab.value = io.lucarne.tv.ui.TAB_SEARCH } } }
}
