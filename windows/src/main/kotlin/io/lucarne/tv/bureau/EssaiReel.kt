package io.lucarne.tv.bureau

import io.lucarne.tv.LucarneApp

/** Rien en usage normal : les essais automatiques s'y branchent. */
object EssaiReel { var detail: () -> String = { "" }; var avant: (LucarneApp) -> Unit = {}; var scenario: (suspend (LucarneApp, java.awt.Window, EtatLecteur, () -> Unit) -> Unit)? = null
    suspend fun lancer(app: LucarneApp, w: java.awt.Window, l: EtatLecteur, quitter: () -> Unit) { scenario?.invoke(app, w, l, quitter) } }
