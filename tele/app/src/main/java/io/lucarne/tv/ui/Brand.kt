package io.lucarne.tv.ui

import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.lucarne.tv.R

/** Ce que fait le chat : il dort la nuit, porte un bonnet en décembre. */
enum class CatMood { AWAKE, ASLEEP, XMAS;
    companion object {
        fun now(c: java.util.Calendar = java.util.Calendar.getInstance()): CatMood {
            val m = c.get(java.util.Calendar.HOUR_OF_DAY) * 60 + c.get(java.util.Calendar.MINUTE)
            return if (m in 30 until 390) ASLEEP else if (c.get(java.util.Calendar.MONTH) == 11 && c.get(java.util.Calendar.DAY_OF_MONTH) >= 8) XMAS else AWAKE
        }
    }
}

/** La lucarne, dans un carré de 1000 unités : les mêmes tracés que l'icône et que l'appli iPhone. */
private object Dormer {
    private fun path(d: String) = androidx.compose.ui.graphics.vector.PathParser().parsePathString(d).toPath()
    private val stem = path("M484 104H516L526 140H474Z")
    private val wall = path("M205 700V250C300 130 700 130 795 250V700Z")
    private val shade = path("M210.5 325V250C300 130 700 130 789.5 250V325C692 186 308 186 210.5 325Z")
    private val glass = path("M272 664V340C322 232 678 232 728 340V664Z")
    private val glint = path("M262 640L740 372V232L262 500Z")
    private val cross = path("M500 252V664M272 478H728")
    private val hood = path("M172 270C288 74 712 74 828 270L786 304C690 146 310 146 214 304Z")
    private val ridge = path("M181 263C294 84 706 84 819 263L806 273C698 108 302 108 194 273Z")
    private val bracket = path("M206 714H794L778 752H222Z")
    private val sill = path("M176 684L196 666H804L824 684V718H176Z")
    private val glow = path("M250 671.5H750L766 688H234Z")
    private val cat = path("M1081 1049C1084 1045 1089 1048 1105 1065C1113 1063 1126 1063 1134 1065C1150 1048 1155 1045 1158 1049C1162 1062 1161 1076 1158 1088C1165 1100 1163 1113 1156 1123C1160 1134 1168 1141 1182 1147C1214 1160 1232 1200 1232 1250L1231 1283C1229 1297 1218 1301 1204 1301L1131 1301C1123 1301 1119 1297 1117 1292C1113 1299 1106 1300 1096 1300C1083 1300 1083 1282 1096 1276C1099 1240 1095 1222 1088 1205C1078 1180 1083 1155 1089 1133C1074 1118 1073 1100 1082 1086C1078 1074 1077 1060 1081 1049Z")
    private val tail = path("M695 668C700 702 664 710 650 732C639 750 638 776 653 783C663 787 670 779 665 771")
    private val asleep = path("M516 690C500 690 495 676 500 660C506 640 520 628 535 622L531 594C531 588 537 586 542 590L562 608C569 607 577 607 584 609L604 592C609 588 615 590 615 596L611 624C616 628 620 633 622 638C636 612 664 598 694 602C730 607 750 636 749 668C748 683 742 690 730 690Z")
    private val curl = path("M722 662C712 640 684 634 662 646C644 656 634 668 612 670C598 671 588 668 580 663")
    private val zed = path("M612 548H638L612 574H638M648 500H684L648 536H684")
    private val hat = path("M555 460C562 432 592 412 622 420C640 425 650 440 652 456C644 450 636 448 630 450C632 456 632 460 631 466Z")
    private val brim = path("M550 458C574 448 606 450 636 462L633 482C606 470 576 469 553 477Z")

    private val Ink = Color(0xFF0C1613)
    fun androidx.compose.ui.graphics.drawscope.DrawScope.draw(light: Float, mood: CatMood) {
        val line = androidx.compose.ui.graphics.drawscope.Stroke(13f, join = androidx.compose.ui.graphics.StrokeJoin.Round)
        fun full(p: Path, c: Color) { drawPath(p, c); drawPath(p, Ink, style = line) }
        fun stroke(p: Path, w: Float, c: Color = Ink) = drawPath(p, c, style = androidx.compose.ui.graphics.drawscope.Stroke(w, cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
        full(stem, Color(0xFFA9562C)); drawCircle(Color(0xFFD9773F), 27f, Offset(500f, 88f)); drawCircle(Ink, 27f, Offset(500f, 88f), style = line)
        full(wall, LucarneColors.Shutter); drawPath(shade, Color(0xFF2C5A4A))
        drawPath(glass, Color(0xFF3A554C)); drawPath(glass, LucarneColors.Accent, alpha = light)
        clipPath(glass) { drawPath(glint, LucarneColors.GlassBorder, alpha = light) }
        stroke(glass, 20f); stroke(cross, 20f)
        full(hood, Color(0xFF6AA58D)); drawPath(ridge, Color(0xFFC4E0CF)); full(bracket, Color(0xFF2C5A4A)); full(sill, Color(0xFF6AA58D)); drawPath(glow, LucarneColors.GlassBorder, alpha = light)
        if (mood == CatMood.ASLEEP) { drawPath(asleep, Ink); stroke(curl, 5f, LucarneColors.Accent.copy(alpha = 0.5f)); stroke(zed, 8f); return }
        translate(left = -528f, top = -611f) { drawPath(cat, Ink) }
        if (mood == CatMood.XMAS) { full(hat, Color(0xFFC8402F)); drawCircle(LucarneColors.Text, 12f, Offset(654f, 462f)); drawCircle(Ink, 12f, Offset(654f, 462f), style = androidx.compose.ui.graphics.drawscope.Stroke(6f)); full(brim, LucarneColors.Text) }
        stroke(tail, 18f)
    }
}

/** La lucarne seule. [light] : lumière de la fenêtre, de 0 à 1. */
@Composable
fun LucarneMark(modifier: Modifier = Modifier, size: Dp = 28.dp, light: Float = 1f, mood: CatMood = CatMood.now()) {
    Canvas(modifier.size(size)) {
        val k = minOf(this.size.width / 720f, this.size.height / 750f)
        withTransform({ translate((this@Canvas.size.width - 720f * k) / 2 - 140f * k, (this@Canvas.size.height - 750f * k) / 2 - 40f * k); scale(k, k, Offset.Zero) }) { with(Dormer) { draw(light, mood) } }
    }
}

/** La fenêtre s'allume et s'éteint doucement pendant une attente. */
@Composable
fun BreathingMark(size: Dp) {
    val t = androidx.compose.animation.core.rememberInfiniteTransition(label = "lucarne")
    val l = t.animateFloat(0.15f, 1f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(900), androidx.compose.animation.core.RepeatMode.Reverse), label = "lumière")
    LucarneMark(size = size, light = l.value)
}

/** Icônes de l'appli : une seule famille (Material Symbols Rounded, contour, épaisseur 400), importées en vector drawables. */
enum class EntryIcon(val res: Int) {
    Live(R.drawable.ic_rail_live), Film(R.drawable.ic_rail_film), Series(R.drawable.ic_rail_series), Search(R.drawable.ic_rail_search),
    Home(R.drawable.ic_rail_home), Guide(R.drawable.ic_rail_guide), Heart(R.drawable.ic_rail_heart), Gear(R.drawable.ic_rail_gear),
    Sport(R.drawable.ic_rail_sport), Twitch(R.drawable.ic_rail_twitch), Discover(R.drawable.ic_rail_discover), Folder(R.drawable.ic_folder), History(R.drawable.ic_history), Added(R.drawable.ic_added),
}

@Composable
fun LucarneIcon(icon: EntryIcon, tint: Color, modifier: Modifier = Modifier, size: Dp = 24.dp) {
    Image(painterResource(icon.res), contentDescription = null, modifier = modifier.size(size), colorFilter = ColorFilter.tint(tint))
}
