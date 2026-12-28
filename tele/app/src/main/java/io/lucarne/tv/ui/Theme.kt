package io.lucarne.tv.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Typography
import androidx.tv.material3.darkColorScheme
import io.lucarne.tv.R

/**
 * Mêmes couleurs que Lucarne sur iPhone : la nuit verte, la lumière paille de la fenêtre et le vert des volets.
 * La paille guide (progression, onglet actif, focus) ; le rouge est réservé au direct.
 */
object LucarneColors {
    val Bg = Color(0xFF0F1A17)             // nuit
    val Surface = Color(0x14FFFFFF)
    val SurfaceHi = Color(0x26FFFFFF)
    val Glass = Color(0xFF4A5C55)          // fond d'une carte ou d'une ligne au focus
    val GlassBorder = Color(0xFFFFF0C4)    // liseré de focus : paille claire, visible sur toutes les images
    val Accent = Color(0xFFF8D987)         // paille
    val Accent2 = Color(0xFF8FC2AB)        // menthe : intertitres, étiquettes
    val Panel = Color(0xFF16241F)
    val Card = Color(0xFF1A2824)
    val Button = Color(0xFF2C3D37)         // mousse
    val Gold = Color(0xFFF8D987)
    val Text = Color(0xFFF3EFE6)           // craie
    val Muted = Color(0xFF9DAAA3)          // brume, plus de 7:1 sur le fond
    val Danger = Color(0xFFEB9A5E)
    val Live = Color(0xFFF0503C)           // « EN DIRECT » uniquement
    val Shutter = Color(0xFF4B8570)        // volet
}

/** Titres : Young Serif (licence OFL), comme sur l'iPhone. */
val TitleFont = FontFamily(Font(R.font.young_serif))

/** Police de l'appli : Inter (licence OFL), . */
val LucarneFont = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal), Font(R.font.inter_regular, FontWeight.Light),
    Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_semibold, FontWeight.SemiBold),
    Font(R.font.inter_bold, FontWeight.Bold),
)
/** Ancien nom (Outfit) conservé pour les 36 fichiers qui l'utilisent : c'est maintenant Inter. */
val Outfit = LucarneFont

@Composable
fun LucarneTheme(content: @Composable () -> Unit) {
    val base = Typography()
    fun TextStyle.outfit() = copy(fontFamily = Outfit)
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = LucarneColors.Accent,
            secondary = LucarneColors.Accent2,
            background = LucarneColors.Bg,
            surface = LucarneColors.Bg,
            onBackground = LucarneColors.Text,
            onSurface = LucarneColors.Text,
            onPrimary = LucarneColors.Bg,
            error = LucarneColors.Danger,
        ),
        typography = Typography(
            displayLarge = base.displayLarge.copy(fontFamily = TitleFont), displayMedium = base.displayMedium.copy(fontFamily = TitleFont), displaySmall = base.displaySmall.copy(fontFamily = TitleFont),
            headlineLarge = base.headlineLarge.outfit(), headlineMedium = base.headlineMedium.outfit(), headlineSmall = base.headlineSmall.outfit(),
            titleLarge = base.titleLarge.outfit(), titleMedium = base.titleMedium.outfit(), titleSmall = base.titleSmall.outfit(),
            bodyLarge = base.bodyLarge.outfit(), bodyMedium = base.bodyMedium.outfit(), bodySmall = base.bodySmall.outfit(),
            labelLarge = base.labelLarge.outfit(), labelMedium = base.labelMedium.outfit(), labelSmall = base.labelSmall.outfit(),
        ),
        content = { androidx.compose.runtime.CompositionLocalProvider(androidx.tv.material3.LocalContentColor provides LucarneColors.Text, content = content) },
    )
}
