package io.lucarne.tv

import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import com.android.resources.ScreenOrientation
import io.lucarne.tv.ui.LucarneTheme
import io.lucarne.tv.v2.*
import org.junit.Rule
import org.junit.Test

/** Rendu hors TV de l'Accueil v2 (données factices, sans image). */
class AccueilV2Test {
    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.NEXUS_5.copy(screenWidth = 1920, screenHeight = 1080, xdpi = 320, ydpi = 320,
            density = Density.XHIGH, orientation = ScreenOrientation.LANDSCAPE, softButtons = false),
        theme = "android:Theme.Material.NoActionBar", maxPercentDifference = 0.05,
    )
    private fun items(p: String, n: Int, wide: Boolean) = (1..n).map {
        Item("$p$it", if (wide) "Épisode $it · Série exemple" else "Titre $it", sub = if (wide) "S1 E$it · ${40 - it} min restantes" else "2026 · Drame",
            progress = if (wide) it / 8f else null, badge = if (it == 1) "Nouveau" else null,
            overview = "Synopsis d'exemple sur deux ou trois lignes pour juger la lisibilité du texte à trois mètres de l'écran.")
    }
    private val rails get() = listOf(
        Rail("resume", "Reprendre", Shape.WIDE, items("r", 6, true), play = true),
        Rail("trending", "Tendances cette semaine", Shape.POSTER, items("t", 10, false)),
        Rail("films", "Films récemment ajoutés", Shape.POSTER, items("f", 12, false)),
        Rail("series", "Séries mises à jour", Shape.POSTER, items("s", 12, false)),
    )
    @Test fun focusCarte() = paparazzi.snapshot {
        LucarneTheme { AccueilV2(rails, AccueilActions(), bar = Tab.ACCUEIL, clock = "17:01", previewFocusId = "resume|r2") }
    }
    @Test fun focusAffiche() = paparazzi.snapshot {
        LucarneTheme { AccueilV2(rails, AccueilActions(), bar = Tab.ACCUEIL, clock = "17:01", previewFocusId = "trending|t3") }
    }
    private val railsAffiches get() = listOf(
        Rail("trending", "Tendances cette semaine", Shape.POSTER, (1..10).map { Item("t$it", "Affiche $it", rank = it) }),
        Rail("films", "Films récemment ajoutés", Shape.POSTER, items("f", 12, false)),
    )
    @Test fun affichesTop10() = paparazzi.snapshot {
        LucarneTheme { AccueilV2(railsAffiches, AccueilActions(), bar = Tab.ACCUEIL, clock = "17:01", previewFocusId = "trending|t3") }
    }
    @Test fun titreLong() = paparazzi.snapshot {
        val long = Rail("resume", "Reprendre", Shape.WIDE, listOf(Item("r1", "La Légende de Derry : le retour des ombres (2026)", sub = "S1 E1", badge = "Nouveau",
            overview = "Un synopsis assez long pour tenir sur deux lignes lorsque le titre n'en prend qu'une seule, et se réduire à une ligne sinon.")))
        LucarneTheme { AccueilV2(listOf(long) + rails.drop(1), AccueilActions(), bar = Tab.ACCUEIL, clock = "17:01") }
    }
    @Test fun accueil() = paparazzi.snapshot {
        LucarneTheme { AccueilV2(listOf(
            Rail("resume", "Reprendre", Shape.WIDE, items("r", 6, true)),
            Rail("films", "Films récemment ajoutés", Shape.POSTER, items("f", 12, false)),
            Rail("series", "Séries mises à jour", Shape.POSTER, items("s", 12, false)),
        ), AccueilActions(), bar = Tab.ACCUEIL, clock = "17:01") }
    }
}
