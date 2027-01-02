package io.lucarne.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.lucarne.tv.data.Personne

/** Les six teintes des profils, à la télécommande, au doigt ou à la souris. */
@Composable
fun ChoixTeinte(couleur: Int, modifier: Modifier = Modifier, taille: Int = 34, choisir: (Int) -> Unit) = Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
    val noms = listOf("Jaune", "Vert", "Orange", "Bleu", "Mauve", "Sable")
    for ((i, c) in Personne.TEINTES.withIndex()) { var vise by remember { mutableStateOf(false) }
        Box(Modifier.size((taille + 14).dp).onFocusChanged { vise = it.isFocused }.semantics { contentDescription = noms[i] }.clip(CircleShape).background(if (vise) Color.White.copy(alpha = 0.28f) else Color.Transparent)
            .border(2.5.dp, if (i == couleur) LucarneColors.Text else Color.Transparent, CircleShape).clickable { choisir(i) }, Alignment.Center) { Box(Modifier.size(taille.dp).background(Color(c), CircleShape)) } }
}
