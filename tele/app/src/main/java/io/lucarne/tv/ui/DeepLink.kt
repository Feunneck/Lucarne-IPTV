package io.lucarne.tv.ui

import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow

/** Liens lucarne:// reçus de l'extérieur (launcher), consommés une fois le catalogue chargé. */
object DeepLink {
    /** Texte à chercher, envoyé par le téléphone relié. */
    val recherche = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    val pending = MutableStateFlow<String?>(null)

    /** Vrai tant qu'on est dans un écran ouvert depuis le launcher : revenir à l'accueil de Lucarne ferme l'appli. */
    @Volatile var openedExternally = false

    /** Onglet d'accueil à afficher au prochain retour sur l'accueil (consommé une fois). */
    val homeTab = MutableStateFlow<Int?>(null)

    fun recevoir(uri: Uri?) {
        // lucarne://recherche : l'onglet Recherche, clavier prêt (loupe du menu)
        if (uri?.scheme == "lucarne" && uri.host == "recherche") homeTab.value = TAB_SEARCH else route(uri)?.let { pending.value = it }
    }

    /** Convertit un lien lucarne:// en route de navigation interne, ou null si inconnu. */
    fun route(uri: Uri?): String? {
        if (uri == null || uri.scheme != "lucarne") return null
        val segs = listOf(uri.host.orEmpty()) + uri.pathSegments
        return when {
            segs.size >= 3 && segs[0] == "play" && segs[1] == "vod" -> segs[2].toIntOrNull()?.let { Routes.playVod(it) }
            segs.size >= 3 && segs[0] == "play" && segs[1] == "live" -> segs[2].toIntOrNull()?.let { Routes.playLive(it, "all") }
            segs.size >= 4 && segs[0] == "play" && segs[1] == "ep" -> {
                val s = segs[2].toIntOrNull(); val e = segs[3].toIntOrNull()
                if (s != null && e != null) Routes.playEp(s, e) else null
            }
            // replay : lucarne://play/ts/<chaîne>/<début en s>/<durée en min>
            segs.size >= 5 && segs[0] == "play" && segs[1] == "ts" -> {
                val id = segs[2].toIntOrNull(); val st = segs[3].toLongOrNull(); val d = segs[4].toIntOrNull()
                if (id != null && st != null && d != null) Routes.playTs(id, st, d) else null
            }
            segs.size >= 2 && segs[0] == "vod" -> segs[1].toIntOrNull()?.let { Routes.vod(it) }
            segs.size >= 2 && segs[0] == "series" -> segs[1].toIntOrNull()?.let { Routes.series(it) }
            segs.size >= 2 && segs[0] == "live" -> segs[1].toIntOrNull()?.let { Routes.playLive(it, "all") }
            else -> null
        }
    }
}
