package io.lucarne.tv.v2

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.lucarne.tv.ui.LucarneColors
import io.lucarne.tv.ui.Outfit

/** Onglets de l'application (même ordre qu'aujourd'hui). */
enum class Tab(val label: String) { ACCUEIL("Accueil"), DIRECT("Direct"), FILMS("Films"), SERIES("Séries"), SPORT("Sport"), FAVORIS("Favoris"), RECHERCHE("Recherche"), REGLAGES("Réglages") }

/** Capsule d'onglets : fond verre, onglet actif plein clair. Le focus d'un onglet ne recompose que cet onglet. */
@Composable
fun TopBar(current: Tab, modifier: Modifier = Modifier, clock: String = "", onSelect: (Tab) -> Unit = {}) {
    Row(modifier.fillMaxWidth().padding(horizontal = T.MarginH, vertical = 24.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(30.dp)).padding(6.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            Tab.entries.forEach { tab -> TabChip(tab, tab == current) { onSelect(tab) } }
        }
        Spacer(Modifier.weight(1f))
        BasicText(clock, style = TextStyle(color = Color.White, fontSize = 22.sp, fontFamily = Outfit, fontWeight = FontWeight.SemiBold))
    }
}

@Composable
private fun TabChip(tab: Tab, active: Boolean, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(24.dp)
    val bg = when { focused -> Color.White; active -> Color.White.copy(alpha = 0.18f); else -> Color.Transparent }
    Box(Modifier.background(bg, shape).then(if (focused) Modifier.border(2.dp, LucarneColors.GlassBorder, shape) else Modifier)
        .onFocusChanged { focused = it.isFocused }.clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp)) {
        BasicText(tab.label, style = TextStyle(color = if (focused) Color(0xFF111111) else Color.White.copy(alpha = if (active) 1f else 0.75f),
            fontSize = 17.sp, fontFamily = Outfit, fontWeight = if (active || focused) FontWeight.SemiBold else FontWeight.Normal))
    }
}

/** Boutons d'action de la vedette : Lire / Plus d'infos / Favori. */
@Composable
fun HeroActions(modifier: Modifier = Modifier, primary: String = "Lire", fav: Boolean = false, playReq: FocusRequester? = null, onPlay: () -> Unit = {}, onInfo: () -> Unit = {}, onFav: () -> Unit = {}) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        ActionButton("▶  $primary", true, onPlay, if (playReq != null) Modifier.focusRequester(playReq) else Modifier); ActionButton("Plus d'infos", false, onInfo); ActionButton(if (fav) "♥  Favori" else "♡  Favori", false, onFav)
    }
}

@Composable
private fun ActionButton(label: String, primary: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(26.dp)
    val bg = if (focused) Color.White else if (primary) Color.White.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.14f)
    val fg = if (focused) Color(0xFF111111) else Color.White
    Box(modifier.background(bg, shape).then(if (focused) Modifier.border(2.dp, LucarneColors.GlassBorder, shape) else Modifier)
        .onFocusChanged { focused = it.isFocused }.clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 11.dp)) {
        BasicText(label, style = TextStyle(color = fg, fontSize = 18.sp, fontFamily = Outfit, fontWeight = FontWeight.SemiBold))
    }
}
