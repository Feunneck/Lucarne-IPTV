package io.lucarne.tv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import kotlinx.coroutines.delay

/** Une ligne du menu d'options. */
data class MenuAction(val label: String, val secondary: String? = null, val run: () -> Unit)

/** Menu d'options (appui long sur OK) : [back] reçoit le focus à la fermeture (l'élément d'où il a été ouvert). */
class MenuSpec(val title: String, val subtitle: String? = null, val actions: List<MenuAction>, val back: FocusRequester? = null)

/** Menu d'un film (grille Films, rangées de l'accueil). */
fun vodMenu(g: io.lucarne.tv.data.VodGroup, fav: Boolean, back: FocusRequester?, onOpen: (Int) -> Unit, onPlay: () -> Unit, toggleFav: () -> Unit,
            extra: List<MenuAction> = emptyList()) = MenuSpec(
    g.title, if (g.variants.size > 1) "${g.variants.size} versions" else null,
    listOf(MenuAction("Voir la fiche") { onOpen(g.primary.id) }, MenuAction("Lecture") { onPlay() }) + extra +
        MenuAction(if (fav) "Retirer de ma liste" else "Ajouter à ma liste") { toggleFav() },
    back)

/** Menu d'une série. */
fun seriesMenu(g: io.lucarne.tv.data.SeriesGroup, fav: Boolean, back: FocusRequester?, onOpen: (Int) -> Unit, toggleFav: () -> Unit,
               extra: List<MenuAction> = emptyList()) = MenuSpec(
    g.title, if (g.variants.size > 1) "${g.variants.size} versions" else null,
    listOf(MenuAction("Voir la fiche et les épisodes") { onOpen(g.primary.id) }) + extra +
        MenuAction(if (fav) "Retirer de ma liste" else "Ajouter à ma liste") { toggleFav() },
    back)

/** Ouvre un menu d'options ; fourni par [ActionMenuHost]. */
val LocalActionMenu = staticCompositionLocalOf<(MenuSpec) -> Unit> { {} }

/**
 * Hôte des menus d'options : affiche le menu par-dessus tout l'écran (une fenêtre doit avoir toute la place, sinon elle
 * est invisible) et rend le focus à l'élément d'origine en se fermant.
 */
@Composable
fun ActionMenuHost(content: @Composable () -> Unit) {
    var spec by remember { mutableStateOf<MenuSpec?>(null) }
    var restore by remember { mutableStateOf<FocusRequester?>(null) }
    LaunchedEffect(restore) { restore?.let { delay(40); runCatching { it.requestFocus() }; restore = null } }
    CompositionLocalProvider(LocalActionMenu provides { spec = it }) {
        Box(Modifier.fillMaxSize()) {
            content()
            spec?.let { s ->
                ActionMenu(s,
                    onDone = { a -> spec = null; restore = s.back; a.run() },
                    onClose = { spec = null; restore = s.back })
            }
        }
    }
}

@Composable
private fun ActionMenu(spec: MenuSpec, onDone: (MenuAction) -> Unit, onClose: () -> Unit) {
    BackHandler { onClose() }
    val first = remember { FocusRequester() }
    LaunchedEffect(spec) { delay(30); runCatching { first.requestFocus() } }
    // Ouvert par un appui LONG sur OK : la touche est encore enfoncée à l'ouverture. Son relâchement (et ses répétitions)
    // arrivaient sur la 1re ligne, qui vient d'avoir le focus, et la « cliquaient » (« Regarder » se lançait tout seul).
    // On n'accepte qu'un OK commencé après l'ouverture, et rien dans les 400 premières ms.
    val guard = remember(spec) { OkGuard(android.os.SystemClock.uptimeMillis()) }
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)), contentAlignment = Alignment.Center) {
        Column(Modifier.onPreviewKeyEvent { guard.swallow(it.nativeKeyEvent) }.backCloses(onClose).trapFocus().width(460.dp).background(LucarneColors.Panel.copy(alpha = 0.97f), RoundedCornerShape(20.dp))
            .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(20.dp)).padding(20.dp)) {
            Text(spec.title, fontSize = LucarneType.Title, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            spec.subtitle?.let { Text(it, fontSize = LucarneType.Caption, color = LucarneColors.Muted, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            Spacer(Modifier.height(12.dp))
            // beaucoup de lignes (chaînes d'un diffuseur, écran Sport) : la liste défile, le titre et « Annuler » restent
            Column(Modifier.heightIn(max = 380.dp).verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                spec.actions.forEachIndexed { i, a ->
                    ListRow(a.label, secondary = a.secondary, modifier = if (i == 0) Modifier.focusRequester(first) else Modifier) { onDone(a) }
                }
            }
            Spacer(Modifier.height(6.dp))
            ListRow("Annuler", modifier = if (spec.actions.isEmpty()) Modifier.focusRequester(first) else Modifier) { onClose() }
        }
    }
}

/**
 * Garde-fou des fenêtres ouvertes par un appui long : renvoie vrai pour les touches OK à ignorer
 * (répétitions, relâchement de l'appui qui a ouvert la fenêtre, et tout OK dans les [minMs] premières ms).
 */
class OkGuard(private val openedAt: Long, private val minMs: Long = 400) {
    private var freshDown = false
    fun swallow(e: android.view.KeyEvent, now: Long = e.eventTime): Boolean {
        val ok = e.keyCode == android.view.KeyEvent.KEYCODE_DPAD_CENTER || e.keyCode == android.view.KeyEvent.KEYCODE_ENTER ||
            e.keyCode == android.view.KeyEvent.KEYCODE_NUMPAD_ENTER || e.keyCode == android.view.KeyEvent.KEYCODE_BUTTON_A
        if (!ok) return false
        if (now - openedAt < minMs) { freshDown = false; return true }
        return when (e.action) {
            android.view.KeyEvent.ACTION_DOWN -> {
                if (e.repeatCount > 0 && !freshDown) true          // répétition de l'appui long d'origine
                else { if (e.downTime >= openedAt) freshDown = true; !freshDown }   // seul un appui commencé après l'ouverture compte
            }
            android.view.KeyEvent.ACTION_UP -> !freshDown         // relâchement de l'appui d'origine : ignoré
            else -> false
        }
    }
}