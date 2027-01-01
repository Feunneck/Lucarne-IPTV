package io.lucarne.tv.ui

import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter

/** Images tirées d'une fonction, pour les captures et la démo. */
val LocalImages = staticCompositionLocalOf<((String) -> ImageBitmap?)?> { null }

@Composable
fun Img(url: String?, contentDescription: String?, modifier: Modifier = Modifier, contentScale: ContentScale = ContentScale.Crop, alignment: Alignment = Alignment.Center, alpha: Float = 1f, colorFilter: ColorFilter? = null, onLoaded: ((Boolean) -> Unit)? = null, onFailed: (() -> Unit)? = null) {
    if (url == null) return; val b = LocalImages.current?.let { f -> remember(url) { f(url) } }
    if (b != null) { LaunchedEffect(b) { onLoaded?.invoke(true) }; androidx.compose.foundation.Image(b, contentDescription, modifier, alignment, contentScale, alpha, colorFilter); return }
    AsyncImage(url, contentDescription, modifier, alignment = alignment, contentScale = contentScale, alpha = alpha, colorFilter = colorFilter, onState = if (onLoaded == null && onFailed == null) null else { s -> onLoaded?.invoke(s is AsyncImagePainter.State.Success); if (s is AsyncImagePainter.State.Error) onFailed?.invoke() })
}
