package io.lucarne.tv.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import io.lucarne.tv.R
import io.lucarne.tv.data.EpgEntry
import io.lucarne.tv.data.Reminder
import io.lucarne.tv.data.ReminderBus
import io.lucarne.tv.data.Repository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch





/** Touche Menu (≡) pendant un rappel : le focus va sur le bandeau ; à sa fermeture, l'écran reprend le focus. */
object ReminderFocus {
    val request = MutableStateFlow(0)
    val restore = MutableStateFlow(0)
    /** Vrai quand le focus est sur le bandeau (sinon MainActivity avale les touches et l'y ramène). */
    @Volatile var inBanner = false
}

/**
 * Bandeau de rappel, en bas à droite, par-dessus tous les écrans de Lucarne (y compris le lecteur). Modal : il prend le
 * focus et seuls Regarder / Ignorer sont accessibles (Retour = Ignorer). Disparaît seul après 20 s.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun ReminderBanner(onWatch: (Reminder) -> Unit) {
    val r by ReminderBus.current.collectAsState()
    val rem = r ?: return
    val watch = remember { FocusRequester() }
    val ignore = remember { FocusRequester() }
    DisposableEffect(Unit) { onDispose { ReminderFocus.inBanner = false } }
    var focused by remember(rem.key) { mutableStateOf(false) }
    fun close(why: String) {
        runCatching { android.util.Log.i("Lucarne", "rappel : bandeau fermé ($why)") }
        ReminderBus.current.value = null; if (focused) ReminderFocus.restore.value++
    }
    // : le bandeau prend la main dès qu'il apparaît ; seuls « Regarder » et « Ignorer » sont
    // accessibles (Retour = Ignorer), on ne se déplace plus ailleurs tant qu'il est affiché ; il se ferme seul après 20 s
    LaunchedEffect(rem.key) {
        for (i in 0 until 10) { if (runCatching { watch.requestFocus() }.isSuccess) { focused = true; break }; delay(50) }
        delay(20_000); if (ReminderBus.current.value?.key == rem.key) close("20 s écoulées")
    }
    val req by ReminderFocus.request.collectAsState()
    LaunchedEffect(req) { if (req > 0) { runCatching { watch.requestFocus() }; focused = true } }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomEnd) {
        Column(Modifier.padding(end = 40.dp, bottom = 32.dp).width(440.dp)
            // le focus ne sort pas du bandeau (Haut / Bas / Gauche au bout… ne mènent nulle part)
            .onFocusChanged { ReminderFocus.inBanner = it.hasFocus }
            .focusProperties { exit = { androidx.compose.ui.focus.FocusRequester.Cancel } }
            .focusGroup()
            // les flèches sont traitées ici (Gauche = Regarder, Droite = Ignorer, Haut / Bas : rien), pour qu'aucune
            // n'atteigne l'écran dessous (le lecteur avançait de 10 s ou ouvrait ses réglages) ; Retour = Ignorer
            .onPreviewKeyEvent { ev ->
                val down = ev.type == androidx.compose.ui.input.key.KeyEventType.KeyDown
                when (ev.nativeKeyEvent.keyCode) {
                    android.view.KeyEvent.KEYCODE_BACK -> { if (ev.type == androidx.compose.ui.input.key.KeyEventType.KeyUp) close("Retour"); true }
                    android.view.KeyEvent.KEYCODE_DPAD_LEFT -> { if (down) runCatching { watch.requestFocus() }; true }
                    android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> { if (down) runCatching { ignore.requestFocus() }; true }
                    android.view.KeyEvent.KEYCODE_DPAD_UP, android.view.KeyEvent.KEYCODE_DPAD_DOWN -> true
                    else -> false
                }
            }
            .background(LucarneColors.Panel.copy(alpha = 0.96f), RoundedCornerShape(20.dp)).border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(20.dp))
            .padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(64.dp, 44.dp).background(Color(0xFF1A2824), RoundedCornerShape(8.dp)), contentAlignment = Alignment.Center) {
                    if (rem.icon != null) AsyncImage(rem.icon, null, Modifier.fillMaxSize().padding(4.dp), contentScale = ContentScale.Fit)
                    else Image(painterResource(R.drawable.ic_bell), null, Modifier.size(22.dp), colorFilter = ColorFilter.tint(LucarneColors.Accent2))
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Image(painterResource(R.drawable.ic_bell), null, Modifier.size(15.dp), colorFilter = ColorFilter.tint(LucarneColors.Accent2))
                        Spacer(Modifier.width(6.dp))
                        Text("Commence ${remember(rem) { io.lucarne.tv.data.ReminderAlarms.soon(rem) }} · ${rem.channel}", fontSize = LucarneType.Caption, color = LucarneColors.Accent2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text(rem.title, fontSize = LucarneType.TitleSmall, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LucarneButton("▶  Regarder", modifier = Modifier.focusRequester(watch), primary = true) { val x = rem; close("Regarder"); onWatch(x) }
                LucarneButton("Ignorer", modifier = Modifier.focusRequester(ignore)) { close("Ignorer") }
                Spacer(Modifier.weight(1f))
                Text("Retour : ignorer", fontSize = LucarneType.Caption, color = LucarneColors.Muted)
            }
        }
    }
}
