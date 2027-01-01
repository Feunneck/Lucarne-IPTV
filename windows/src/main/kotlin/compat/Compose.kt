package androidx.compose.ui.platform

import android.content.Context
import androidx.compose.runtime.staticCompositionLocalOf

/** Le dossier de l'appli et ses petits réglages, pour les écrans repris de la version tactile. */
val LocalContext = staticCompositionLocalOf<Context> { error("LocalContext absent") }
/** La taille de la fenêtre, en points. */
class Configuration(val screenWidthDp: Int, val screenHeightDp: Int)
val LocalConfiguration = staticCompositionLocalOf { Configuration(1280, 800) }
