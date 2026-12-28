package io.lucarne.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import com.android.resources.ScreenOrientation
import io.lucarne.tv.data.*
import io.lucarne.tv.ui.LucarneColors
import io.lucarne.tv.ui.LucarneTheme
import org.junit.Rule
import org.junit.Test

/** Écran Sport (Affiche) avec des matchs d'exemple : le haut montre le 1er match (sans focus en test). Écussons = initiales. */
class SportAfficheTest {
    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.NEXUS_5.copy(screenWidth = 1920, screenHeight = 1080, xdpi = 320, ydpi = 320,
            density = Density.XHIGH, orientation = ScreenOrientation.LANDSCAPE, softButtons = false),
        theme = "android:Theme.Material.NoActionBar", maxPercentDifference = 1.0,
    )

    private val now = 1_762_369_200L
    private fun ch(id: Int, name: String) = LiveGroup(name.lowercase(), name, listOf(LiveChannel(id, id, name, null, null, "1", true)), setOf("1"))
    private fun ev(id: String, t: Long, h: String, a: String, comp: String, st: String = "SCHEDULED", sh: Int? = null, sa: Int? = null,
                   kind: Sport.Kind = Sport.Kind.FOOT, clock: String? = null) = SportEvent(id, t, h, a, null, null, null, null, comp, st, sh, sa, 0, kind, clock = clock)

    private fun cards(events: List<SportEvent>): List<SportBoard.Card> {
        val byBc = mapOf(TvRights.Bc.LIGUE1PLUS to listOf(ch(1, "MATCH 1 · LIGUE 1+"), ch(2, "MATCH 2 · LIGUE 1+")), TvRights.Bc.CANAL to listOf(ch(4, "CANAL+ FOOT")),
            TvRights.Bc.TF1_TMC to listOf(ch(6, "TF1")))
        return SportBoard.build(events, byBc, { null }, now, now + 86400, now + 2 * 86400, "Ce soir", null).cards
    }
    private val busy = listOf(
        ev("1", now - 3000, "Paris SG", "Troyes", "Ligue 1", "IN_PLAY", 2, 0, clock = "67'"),
        ev("2", now - 1500, "Toulouse", "Clermont", "Top 14", "IN_PLAY", 13, 9, Sport.Kind.RUGBY),
        ev("3", now + 5400, "France", "Fidji", "Nations Championship", kind = Sport.Kind.RUGBY),
        ev("4", now + 7200, "Lens", "Marseille", "Ligue 1"), ev("5", now + 9000, "Arsenal", "Chelsea", "Premier League"),
        ev("6", now + 10800, "Inter", "Milan AC", "Serie A"), ev("9", now + 90000, "Rennes", "Lille", "Ligue 1"),
    )

    @androidx.compose.runtime.Composable private fun affiche(ev: List<SportEvent>) =
        io.lucarne.tv.v2.AccueilAffiche(io.lucarne.tv.v2.sportRails(cards(ev), now, null).first, io.lucarne.tv.v2.AccueilActions())

    init { io.lucarne.tv.ui.UiMode.preview = true }

    @Test fun chargee() = paparazzi.snapshot { LucarneTheme { Box(Modifier.fillMaxSize().background(LucarneColors.Bg)) {
        affiche(busy) } } }
    @Test fun creuse() = paparazzi.snapshot { LucarneTheme { Box(Modifier.fillMaxSize().background(LucarneColors.Bg)) {
        affiche(busy.filter { it.id in setOf("3", "4") }) } } }
}
