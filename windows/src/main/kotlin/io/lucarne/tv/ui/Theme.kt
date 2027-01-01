package io.lucarne.tv.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font

/** Les couleurs de Lucarne, les mêmes que sur l'iPhone et la télé. */
object LucarneColors {
    val Bg = Color(0xFF0F1A17); val Accent = Color(0xFFF8D987); val Accent2 = Color(0xFF8FC2AB); val Panel = Color(0xFF16241F); val Card = Color(0xFF1A2824)
    val Text = Color(0xFFF3EFE6); val Muted = Color(0xFF9DAAA3); val Danger = Color(0xFFEB9A5E); val Live = Color(0xFFF0503C); val GlassBorder = Color(0xFFFFF0C4); val Shutter = Color(0xFF4B8570)
}
val TitleFont = FontFamily(Font("fonts/young_serif.ttf"))
val Outfit = FontFamily(Font("fonts/inter_regular.ttf", FontWeight.Normal), Font("fonts/inter_medium.ttf", FontWeight.Medium), Font("fonts/inter_semibold.ttf", FontWeight.SemiBold), Font("fonts/inter_bold.ttf", FontWeight.Bold))
