package io.lucarne.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import io.lucarne.tv.ui.AppNav

/** L'interface de salon, à la télécommande. */
@Composable
fun Racine(app: LucarneApp) {
    // marge d'écran (réglage) : la télé qui rogne les bords ne coupe plus l'interface ; 0 = plein écran, sans calque en plus
    val margin by app.prefs.screenMargin.collectAsState(initial = 0)
    if (margin <= 0) AppNav(prefs = app.prefs, repo = app.repo)
    else BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        val f = (margin + 1) / 100f
        Box(Modifier.fillMaxSize().padding(horizontal = maxWidth * f, vertical = maxHeight * f)) { AppNav(prefs = app.prefs, repo = app.repo) }
    }
}
