package io.lucarne.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Surface
import androidx.tv.material3.Text

/**
 * Carte « Reprendre » en 16:9 : l'image du titre en paysage, la barre de progression,
 * le temps restant en pastille en haut à droite ; dessous, l'épisode (« S1 É3 ») puis le titre.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun ResumeCard(
    title: String, image: String?, width: Dp, modifier: Modifier = Modifier,
    /** Ligne au-dessus du titre (« S2 É1 », « Film », « Épisode suivant »). */
    label: String? = null,
    /** Pastille en haut à droite (« 22 min restantes », « Suivant »). */
    pill: String? = null,
    progress: Float? = null,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val low = remember { BakedGradient.vertical(0.55f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.7f)) }
    Column(Modifier.width(width)) {
        Surface(
            onClick = onClick, onLongClick = onLongClick,
            modifier = modifier.fillMaxWidth().aspectRatio(16f / 9f).onFocusChanged { focused = it.isFocused }.ambientOnFocus(image),
            shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
            colors = ClickableSurfaceDefaults.colors(containerColor = LucarneColors.Panel, focusedContainerColor = LucarneColors.Panel,
                contentColor = Color.White, focusedContentColor = Color.White),
            scale = focusScale(cardScale()),
            border = ClickableSurfaceDefaults.border(focusedBorder = focusRing(12.dp)),
            glow = sobreGlow(),
        ) {
            Box(Modifier.fillMaxSize()) {
                if (image != null) Img(image, null, Modifier.fillMaxSize(), ContentScale.Crop, alignment = Alignment.TopCenter)
                Box(Modifier.fillMaxSize().drawBehind { drawBaked(low) })
                if (pill != null) Text(pill, fontSize = LucarneType.Caption, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1,
                    modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).background(Color.Black.copy(alpha = 0.62f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 7.dp, vertical = 2.dp))
                if (progress != null) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 10.dp, vertical = 9.dp)) {
                    ProgressBar(progress, Modifier.fillMaxWidth(), Color.White, 3.dp) }
            }
        }
        Column(Modifier.padding(start = 2.dp, end = 2.dp, top = if (focused) 11.dp else 8.dp)) {
            if (label != null) Text(label, fontSize = LucarneType.Caption, lineHeight = 16.sp, color = LucarneColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.height(17.dp))
            Text(title, fontSize = LucarneType.Label, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (focused) Color.White else Color.White.copy(alpha = 0.85f), fontWeight = FontWeight.Medium)
        }
    }
}

/** « 22 min restantes » (ou « 1 h 05 restantes »), null si la durée est inconnue. */
fun remainingLabel(positionMs: Long, durationMs: Long): String? {
    if (durationMs <= 0 || positionMs >= durationMs) return null
    val m = ((durationMs - positionMs) / 60_000).coerceAtLeast(1)
    return if (m >= 60) "${m / 60} h ${"%02d".format(m % 60)} restantes" else "$m min restantes"
}
