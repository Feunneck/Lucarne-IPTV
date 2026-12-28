package io.lucarne.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private val SkeletonTint = LucarneColors.Card.copy(alpha = 0.55f)

@Composable
private fun SkeletonBar(w: Dp, h: Dp) = Box(Modifier.width(w).height(h).background(SkeletonTint, RoundedCornerShape(h / 2)))

@Composable
internal fun TabSkeleton() = Column(Modifier.fillMaxSize()) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { repeat(6) { SkeletonBar(90.dp, 34.dp) } }
    Spacer(Modifier.height(14.dp))
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { repeat(4) { Box(Modifier.fillMaxWidth().height(88.dp).background(SkeletonTint, RoundedCornerShape(12.dp))) } }
}
