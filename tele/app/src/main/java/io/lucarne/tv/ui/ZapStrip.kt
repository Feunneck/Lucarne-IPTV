package io.lucarne.tv.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.*
import coil.compose.AsyncImage
import io.lucarne.tv.data.EpgEntry
import io.lucarne.tv.data.LiveChannel
import io.lucarne.tv.data.Repository
import kotlinx.coroutines.delay

/**
 * Zapping « à la myCanal » : en direct, Bas ouvre un bandeau horizontal de chaînes en bas
 * de l'image (logo, émission en cours, avancement). Gauche / Droite parcourent les chaînes SANS changer de flux (une
 * seule connexion vidéo à la fois) ; au-dessus, le détail de la chaîne sélectionnée (résumé, à suivre). OK bascule,
 * Haut ou Retour ferme ; il se ferme seul après 10 s sans touche.
 *
 * Le guide de chaque vignette n'est demandé qu'une fois la vignette à l'écran (et 250 ms plus tard : un défilement
 * rapide ne déclenche pas de requêtes), avec le cache de 5 min du dépôt.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun ZapStrip(
    repo: Repository,
    channels: List<LiveChannel>,
    currentId: Int,
    focus: FocusRequester,
    onPick: (Int) -> Unit,
    onClose: () -> Unit,
    onLongPick: (LiveChannel, List<EpgEntry>) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
) {
    val catalog = repo.catalog ?: return
    val epgs = remember { mutableStateMapOf<Int, List<EpgEntry>>() }
    var focusedId by remember { mutableIntStateOf(currentId) }
    var lastKey by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(lastKey) { delay(10_000); onClose() }
    // OK : le relâchement de l'appui qui a ouvert la liste (bouton « Chaînes ») ne choisit plus la chaîne en cours, ce qui refermait tout
    // de suite (comme un double clic) ; même garde que le panneau Options
    val okGuard = remember { OkGuard(android.os.SystemClock.uptimeMillis()) }
    val start = channels.indexOfFirst { it.id == currentId }.coerceAtLeast(0)
    val state = rememberLazyListState(initialFirstVisibleItemIndex = (start - 1).coerceAtLeast(0))
    fun epgId(ch: LiveChannel) = catalog.liveGroupById[ch.id]?.epgVariant?.id ?: ch.id
    fun title(ch: LiveChannel) = catalog.liveGroupById[ch.id]?.title ?: ch.name

    Column(
        modifier.fillMaxWidth()
            .drawBehind { drawBaked(BakedGradient.vertical(0f to Color.Transparent, 0.14f to Color.Black.copy(alpha = 0.78f), 1f to Color.Black.copy(alpha = 0.95f))) }
            .padding(top = 70.dp, bottom = 27.dp)
            .onPreviewKeyEvent { ev ->
                lastKey = System.currentTimeMillis()
                if (okGuard.swallow(ev.nativeKeyEvent)) return@onPreviewKeyEvent true
                when (ev.nativeKeyEvent.keyCode) {
                    android.view.KeyEvent.KEYCODE_DPAD_UP -> { if (ev.type == KeyEventType.KeyUp) onClose(); true }
                    android.view.KeyEvent.KEYCODE_DPAD_DOWN -> true
                    else -> false
                }
            }
    ) {
        // détail de la chaîne sélectionnée
        val sel = channels.firstOrNull { it.id == focusedId }
        val selEpg = sel?.let { epgs[epgId(it)] }.orEmpty()
        val now = selEpg.nowEntry(); val next = selEpg.nextEntry()
        Column(Modifier.padding(horizontal = 48.dp).height(96.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(sel?.let { title(it) }.orEmpty(), color = Color.White, fontSize = LucarneType.BodyLarge, fontWeight = FontWeight.Bold, maxLines = 1)
                if (now != null) Text("  ·  ${hhmm(now.start)} – ${hhmm(now.stop)}", color = LucarneColors.Muted, fontSize = LucarneType.Label, maxLines = 1, softWrap = false)
                if (sel?.id == currentId) Text("  ·  vous regardez cette chaîne", color = LucarneColors.Muted, fontSize = LucarneType.Label, maxLines = 1, softWrap = false)
            }
            Text(now?.title ?: "Programme non communiqué", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!now?.description.isNullOrBlank()) Text(now!!.description, color = Color.White.copy(alpha = 0.75f), fontSize = LucarneType.Label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (next != null) Text("À suivre  ${hhmm(next.start)}  ${next.title}", color = LucarneColors.Muted, fontSize = LucarneType.Caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.height(10.dp))
        LazyRow(state = state, horizontalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(horizontal = 48.dp, vertical = 12.dp)) {
            items(channels, key = { it.id }) { ch ->
                val eid = epgId(ch)
                LaunchedEffect(eid) { if (eid !in epgs) { delay(250); epgs[eid] = runCatching { repo.epg(eid) }.getOrDefault(emptyList()) } }
                val cur = epgs[eid]?.nowEntry()
                val isCurrent = ch.id == currentId
                // mêmes cartes que le Direct « À la une » (numéro, ×N, ↺, logo, barre, programme dessous)
                val g = catalog.liveGroupById[ch.id]
                ChannelCard(title(ch), g?.icon ?: ch.icon, if (isCurrent) "▶ Vous regardez · " + (cur?.title ?: "") else cur?.title, cur?.progress(),
                    Modifier.then(if (isCurrent) Modifier.focusRequester(focus) else Modifier).onFocusChanged { if (it.isFocused) focusedId = ch.id },
                    number = ch.num.takeIf { it > 0 }, variants = g?.variants?.size ?: 1, archive = g?.hasArchive == true || ch.hasArchive,
                    onLongClick = { onLongPick(ch, epgs[eid].orEmpty()) }) { onPick(ch.id) }
            }
        }
        Text("◀ ▶ parcourir · OK : regarder · appui long : favoris, me prévenir · Haut ou Retour : fermer", color = LucarneColors.Muted, fontSize = LucarneType.Caption, modifier = Modifier.padding(start = 48.dp, top = 4.dp))
    }
}
