package io.lucarne.tv.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import io.lucarne.tv.data.SportBoard
import io.lucarne.tv.data.SportPicks

/**
 * Blason sans pastille blanche (comme la référence), ou les initiales sur un rond de couleur. Blason sombre (Utah Jazz) :
 * un contour clair, sa propre silhouette en blanc un peu agrandie derrière lui.
 */
@Composable
internal fun SportCrest(url: String?, name: String?, size: Dp, modifier: Modifier = Modifier) {
    var failed by remember(url) { mutableStateOf(url == null) }
    val small = url?.let(::sportCrestSmall)
    val dark = rememberDarkImage(small)
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        if (dark && !failed) Img(small, null, Modifier.fillMaxSize().graphicsLayer { scaleX = 1.08f; scaleY = 1.08f }, contentScale = ContentScale.Fit,
            alpha = 0.85f, colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(Color.White, androidx.compose.ui.graphics.BlendMode.SrcIn))
        if (failed) {
            val initials = name.orEmpty().split(' ', '-').filter { it.isNotBlank() && it[0].isLetter() }.take(3).joinToString("") { it.take(1).uppercase() }.ifBlank { "?" }
            Box(Modifier.fillMaxSize().clip(CircleShape).background(posterBrush(name ?: "?")), contentAlignment = Alignment.Center) {
                Text(initials, color = Color.White, fontSize = (size.value * 0.32f).sp, fontWeight = FontWeight.Bold, maxLines = 1)
            }
        }
        if (url != null) Img(sportCrestSmall(url), name, Modifier.fillMaxSize(), contentScale = ContentScale.Fit, onFailed = { failed = true })
    }
}

/** Écusson ESPN réduit à 96 px (l'original fait 500 px). */
fun sportCrestSmall(url: String): String =
    if (url.startsWith("https://a.espncdn.com/i/")) "https://a.espncdn.com/combiner/i?img=" + url.removePrefix("https://a.espncdn.com") + "&w=96&h=96" else url
