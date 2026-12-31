package io.lucarne.tv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text

data class PickOption(val id: Int, val label: String, val secondary: String? = null, /** Nom d'avant la 2.4, pour retrouver un choix déjà fait. */ val old: String? = null) {
    fun named(q: String) = label == q || old == q
}

/**
 * Fenêtre de choix quand un même titre (chaîne, film, série) existe dans plusieurs catégories / qualités.
 * La première option est la meilleure qualité détectée.
 */
@Composable
fun VariantPicker(
    title: String,
    subtitle: String = "Choisis la version",
    options: List<PickOption>,
    extraLabel: String? = null,
    onExtra: (() -> Unit)? = null,
    /** Qualité retenue : [memory] = (prefs, type de contenu, clé du titre). La qualité choisie la dernière fois passe en tête. */
    memory: Triple<io.lucarne.tv.data.Prefs, String, String>? = null,
    onPick: (Int) -> Unit,
    onClose: () -> Unit,
) {
    BackHandler { onClose() }
    val first = remember { androidx.compose.ui.focus.FocusRequester() }
    // sans mémoire : l'ordre reçu (FHD d'abord) ; avec : on attend la qualité retenue avant d'afficher (lecture locale, immédiate)
    var shown by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(if (memory == null) options else emptyList()) }
    LaunchedEffect(Unit) {
        if (memory != null) {
            val (prefs, kind, key) = memory
            shown = options.preferring(runCatching { prefs.quality(kind, key) }.getOrNull())
        }
        kotlinx.coroutines.delay(30); runCatching { first.requestFocus() }
    }
    val pick: (Int) -> Unit = { id ->
        // hors de la portée de la fenêtre : elle se ferme tout de suite, ce qui annulerait l'enregistrement
        memory?.let { (prefs, kind, key) -> options.firstOrNull { it.id == id }?.let { o ->
            kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch { prefs.setQuality(kind, key, o.label) } } }
        onPick(id)
    }
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.7f)), contentAlignment = Alignment.Center) {
        Column(Modifier.backCloses(onClose).trapFocus().width(520.dp).heightIn(max = 560.dp).background(LucarneColors.Panel.copy(alpha = 0.97f), RoundedCornerShape(20.dp))
            .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(20.dp)).padding(20.dp)) {
            Text(title, fontSize = LucarneType.Title, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(subtitle, fontSize = LucarneType.Caption, color = LucarneColors.Muted)
            Spacer(Modifier.height(12.dp))
            LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(2.dp), contentPadding = PaddingValues(vertical = 4.dp, horizontal = 4.dp)) {
                items(shown.size) { i ->
                    val o = shown[i]
                    ListRow((if (i == 0) "▶  " else "") + o.label, secondary = o.secondary,
                        modifier = if (i == 0) Modifier.focusRequester(first) else Modifier) { pick(o.id) }
                }
            }
            Spacer(Modifier.height(8.dp))
            if (extraLabel != null && onExtra != null) ListRow(extraLabel) { onExtra() }
            ListRow("Annuler") { onClose() }
        }
    }
}

/** La qualité [label] passe en tête (les autres gardent leur ordre). */
fun List<PickOption>.preferring(label: String?): List<PickOption> {
    val i = if (label == null) -1 else indexOfFirst { it.named(label) }
    return if (i <= 0) this else listOf(this[i]) + filterIndexed { j, _ -> j != i }
}

/** Le focus de la télécommande reste dans cette fenêtre (il ne passe plus aux éléments cachés derrière). */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
fun Modifier.trapFocus(): Modifier = this
    .focusProperties { exit = { androidx.compose.ui.focus.FocusRequester.Cancel } }
    .focusGroup()

/** Retour ferme la fenêtre au 1er appui (Compose utilise sinon ce 1er appui pour sortir le focus du groupe). */
fun Modifier.backCloses(onClose: () -> Unit): Modifier = this.onPreviewKeyEvent { ev ->
    if (ev.nativeKeyEvent.keyCode != android.view.KeyEvent.KEYCODE_BACK) false
    else { if (ev.type == androidx.compose.ui.input.key.KeyEventType.KeyUp) onClose(); true }
}
