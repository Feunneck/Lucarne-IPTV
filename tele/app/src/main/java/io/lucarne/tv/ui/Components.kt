package io.lucarne.tv.ui

import io.lucarne.tv.data.nombre
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.*
import coil.compose.AsyncImage

// expressions préparées une fois
private val RX_PIPE = Regex("""\s*\|\s*""")
private val RX_OPEN_PAR = Regex("""\(\s+""")
private val RX_CLOSE_PAR = Regex("""\s+\)""")
private val RX_MULTI_SP = Regex("""\s{2,}""")

/** Ligne de liste (catégorie, chaîne, épisode) avec focus visible. Sur la ligne qui a le focus, un nom trop long
 * défile lentement après 1 s au lieu d'être coupé. */
@OptIn(ExperimentalTvMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun ListRow(
    text: String,
    modifier: Modifier = Modifier,
    secondary: String? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    selected: Boolean = false,
    progress: Float? = null,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    Surface(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused },
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(16.dp)),
        // style streaming : pastilles arrondies translucides, comme la référence ; sélection
        // claire, focus plus clair avec un fin liseré (plus de gros cadre blanc sur fond gris opaque)
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) Color.White.copy(alpha = 0.13f) else Color.Transparent,
            focusedContainerColor = Color.White.copy(alpha = 0.26f),
            contentColor = if (selected) Color.White else LucarneColors.Text.copy(alpha = 0.9f),
            focusedContentColor = Color.White,
        ),
        scale = focusScale(1f),
        border = ClickableSurfaceDefaults.border(
            focusedBorder = Border(BorderStroke(1.5.dp, Color.White.copy(alpha = 0.85f)), shape = RoundedCornerShape(16.dp))
        ),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (leading != null) { leading(); Spacer(Modifier.width(10.dp)) }
            Column(Modifier.weight(1f)) {
                Text(text, fontSize = LucarneType.Body, fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal, maxLines = 1,
                    overflow = if (focused) TextOverflow.Clip else TextOverflow.Ellipsis,
                    modifier = if (focused) Modifier.basicMarquee(iterations = if (Gpu.sobre) 3 else Int.MAX_VALUE,
                         initialDelayMillis = 1000, repeatDelayMillis = 1500,
                        velocity = 40.dp) else Modifier)
                if (!secondary.isNullOrBlank()) {
                    Text(secondary, fontSize = LucarneType.Caption, color = LucarneColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (progress != null) { Spacer(Modifier.height(4.dp)); ProgressBar(progress, Modifier.fillMaxWidth(0.6f)) }
            }
            if (trailing != null) { Spacer(Modifier.width(8.dp)); trailing() }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun PosterCard(
    title: String,
    image: String?,
    modifier: Modifier = Modifier,
    width: androidx.compose.ui.unit.Dp = androidx.compose.ui.unit.Dp.Unspecified,
    badge: String? = null,
    favorite: Boolean = false,
    /** 2e ligne sous le titre (année), en gris. */
    sub: String? = null,
    /** Pastille en bas à gauche de l'affiche (« NOUVEAU »). */
    corner: String? = null,
    progress: Float? = null,
    onLongClick: (() -> Unit)? = null,
    /** Style streaming : légende centrée en bas de l'affiche, sur un dégradé sombre (le genre, dans le Top 10). */
    caption: String? = null,
    /** Titre toujours sur une ligne, même au focus (Top 10 : une affiche en focus ne décale plus la rangée). */
    oneLine: Boolean = false,
    /** Lignes du titre au repos (1 par défaut ; 2 en Recherche, où les titres longs étaient coupés). */
    restLines: Int = 1,
    unfold: UnfoldTarget? = null,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val fixed = width != androidx.compose.ui.unit.Dp.Unspecified
    val density = androidx.compose.ui.platform.LocalDensity.current
    val cardWpx = if (fixed) with(density) { (width * UnfoldState.WIDE).roundToPx() } else 0
    val cardHpx = if (fixed) with(density) { (width * 1.5f).roundToPx() } else 0
    val unfolded = rememberUnfolded(unfold.takeIf { fixed }, focused, cardWpx, cardHpx)
    var lastUnfolded by remember { mutableStateOf<Unfolded?>(null) }
    if (unfolded != null) lastUnfolded = unfolded
    val openAnim = remember { androidx.compose.animation.core.Animatable(0f) }
    androidx.compose.runtime.LaunchedEffect(unfolded != null) {
        if (unfolded != null) openAnim.animateTo(1f, androidx.compose.animation.core.tween(UnfoldState.OPEN_MS, easing = androidx.compose.animation.core.FastOutSlowInEasing))
        else openAnim.snapTo(0f)
    }
    val open = if (unfolded == null) 0f else openAnim.value
    // plus de défilement après le dépliage : l'affiche focalisée garde sa place (rangées au pivot à 30 %, la carte entière tient à l'écran)
    val bring = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    val shownW = if (fixed) width + width * (UnfoldState.WIDE - 1f) * open else width
    Column(if (!fixed) Modifier.fillMaxWidth() else Modifier.width(shownW)) {
        Surface(
            onClick = onClick,
            onLongClick = onLongClick,
            // largeur qui grandit, hauteur fixe : la rangée ne change pas de hauteur
            modifier = modifier.fillMaxWidth().then(if (fixed) Modifier.height(width * 1.5f) else Modifier.aspectRatio(2f / 3f))
                .bringIntoViewRequester(bring).onFocusChanged { focused = it.isFocused }.ambientOnFocus(image),
            shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
            colors = ClickableSurfaceDefaults.colors(containerColor = Color.Transparent, focusedContainerColor = Color.Transparent,
                contentColor = Color.White, focusedContentColor = Color.White),
            scale = focusScale(if (unfold != null && fixed) 1.02f else cardScale()),   // même échelle replié / déplié : pas de saut de taille
            border = ClickableSurfaceDefaults.border(
                focusedBorder = focusRing(12.dp)
            ),
            glow = sobreGlow(),
        ) {
            var missing by remember(image) { mutableStateOf(image == null) }
            Box(Modifier.fillMaxSize().background(LucarneColors.Card)) {
                // sans affiche : une affiche dessinée à son nom ; en attendant l'image, sa couleur seule (le nom est déjà dessous)
                if (missing) {
                    Box(Modifier.fillMaxSize().background(posterBrush(title)))
                    Text(title, fontSize = LucarneType.Body, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold, color = Color.White.copy(alpha = 0.92f),
                        maxLines = 4, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        modifier = Modifier.align(Alignment.Center).padding(12.dp))
                }
                if (image != null) Img(image, null, Modifier.fillMaxSize(), ContentScale.Crop, onFailed = { missing = true })
                if (open > 0f) lastUnfolded?.let { UnfoldedCard(it, width * UnfoldState.WIDE, width * 1.9f) }
                if (caption != null) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(0.32f)
                    .background(androidx.compose.ui.graphics.Brush.verticalGradient(0f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.82f))),
                    contentAlignment = Alignment.BottomCenter) {
                    Text(caption, fontSize = LucarneType.Caption, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 6.dp, end = 6.dp, bottom = 8.dp))
                }
                if (badge != null && open < 0.5f) Box(Modifier.align(Alignment.TopEnd).padding(6.dp)) { Badge(badge) }   // dépliée : la note est déjà dans les puces
                if (favorite) {   // favori = cœur partout (l'étoile est réservée à la note)
                    Text(FAV_ON, fontSize = LucarneType.Body, color = FavColor, modifier = Modifier.align(Alignment.TopStart).padding(6.dp)
                        .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(6.dp)).padding(horizontal = 5.dp))
                }
                if (corner != null) Text(corner, fontSize = LucarneType.Caption, fontWeight = FontWeight.Bold, color = LucarneColors.Bg, maxLines = 1,
                    modifier = Modifier.align(Alignment.BottomStart).padding(start = 6.dp, bottom = if (progress != null) 16.dp else 7.dp)
                        .background(Color.White, RoundedCornerShape(5.dp)).padding(horizontal = 6.dp, vertical = 1.dp))
                if (progress != null) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 8.dp, vertical = 7.dp)) {
                    ProgressBar(progress, Modifier.fillMaxWidth(), Color.White, 3.dp) }
            }
        }
        // L'année n'est pas répétée : « Misty Green (2026) » au-dessus de « 2026 » devient « Misty Green ».
        val shown = remember(title, sub) {
            val y = RX_YEAR_SUFFIX.find(title)?.value?.filter { it.isDigit() }
            if (y != null && sub != null && y in sub) stripYear(title) else title
        }
        androidx.compose.ui.layout.Layout(
            content = {
                Text(
                    shown, fontSize = LucarneType.Label, lineHeight = 17.sp, maxLines = if (focused && !oneLine) 3 else restLines, overflow = TextOverflow.Ellipsis,
                    color = if (focused) Color.White else Color.White.copy(alpha = 0.85f), fontWeight = FontWeight.Medium,
                )
                Text(sub ?: "", fontSize = LucarneType.Caption, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = LucarneColors.Muted,
                    modifier = Modifier.height(17.dp))
            },
            modifier = Modifier.fillMaxWidth().padding(start = 2.dp, end = 2.dp, top = if (focused) 11.dp else 8.dp),
        ) { m, c ->
            val w = c.copy(minWidth = c.maxWidth, minHeight = 0, maxHeight = androidx.compose.ui.unit.Constraints.Infinity)
            val t = m[0].measure(w)
            val s = m[1].measure(w)
            val twoLines = t.height > 23.dp.roundToPx()   // plus d'une ligne : le titre prend la place de la ligne grise
            layout(c.maxWidth, maxOf(34.dp.roundToPx(), t.height + if (twoLines) 0 else s.height)) {
                t.place(0, 0)
                if (!twoLines) s.place(0, t.height)
            }
        }
    }
}

/** Badge d'affiche : la note (« ★ 7,2 ») en pastille jaune + chiffre, sinon un texte sur fond sombre (« ×2 », « Suivant »). */
@Composable
fun Badge(text: String) {
    if (text.startsWith("★")) {
        Row(Modifier.background(Color.Black.copy(alpha = 0.62f), RoundedCornerShape(6.dp)).padding(start = 3.dp, end = 6.dp, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text("★", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = LucarneColors.Bg,
                modifier = Modifier.background(LucarneColors.Gold, RoundedCornerShape(4.dp)).padding(horizontal = 4.dp))
            Spacer(Modifier.width(4.dp))
            Text(text.removePrefix("★").trim(), fontSize = LucarneType.Caption, fontWeight = FontWeight.SemiBold, color = Color.White)
        }
    } else Text(text, fontSize = LucarneType.Caption, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1,
        modifier = Modifier.background(Color.Black.copy(alpha = 0.62f), RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp))
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun sobreGlow() = ClickableSurfaceDefaults.glow()

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun LucarneButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, primary: Boolean = false, small: Boolean = false, onClick: () -> Unit) {
    Button(onClick = onClick, enabled = enabled, modifier = modifier,
        scale = ButtonDefaults.scale(focusedScale = 1.05f),
        colors = ButtonDefaults.colors(containerColor = LucarneColors.Button.copy(alpha = 0.92f), contentColor = LucarneColors.Text,
            focusedContainerColor = Color.White, focusedContentColor = LucarneColors.Bg,
            disabledContainerColor = LucarneColors.Button.copy(alpha = 0.4f), disabledContentColor = LucarneColors.Muted),
        border = ButtonDefaults.border(border = Border(BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)), shape = RoundedCornerShape(50)),
            focusedBorder = Border(BorderStroke(0.dp, Color.Transparent), shape = RoundedCornerShape(50))),
        glow = ButtonDefaults.glow(),
        contentPadding = PaddingValues(horizontal = if (small) 16.dp else if (primary) 26.dp else 22.dp, vertical = if (small) 7.dp else if (primary) 11.dp else 9.dp),
    ) { Text(text, fontSize = if (small) 14.sp else if (primary) 17.sp else 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false) }
}

/** Rangée de boutons : espacement garanti, passage à la ligne plutôt que chevauchement (titres ou libellés longs). */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun ButtonRow(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { content() }
}

/** Champ de saisie minimal compatible télécommande (OK ouvre le clavier Fire TV). */
@Composable
fun LucarneTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    password: Boolean = false,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
) {
    Column(modifier) {
        Text(label, fontSize = LucarneType.Caption, color = LucarneColors.Muted)
        Spacer(Modifier.height(4.dp))
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            keyboardOptions = keyboardOptions,
            visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
            textStyle = TextStyle(color = LucarneColors.Text, fontSize = LucarneType.BodyLarge),
            cursorBrush = SolidColor(LucarneColors.Accent2),
            decorationBox = { inner ->
                Box(
                    Modifier.fillMaxWidth().background(LucarneColors.SurfaceHi, RoundedCornerShape(8.dp))
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                ) { inner() }
            },
        )
    }
}

@Composable
fun CenterMessage(text: String, color: Color = LucarneColors.Muted) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(text, color = color, fontSize = LucarneType.BodyLarge)
    }
}

/** Puce de métadonnée (année, genre, durée, note…) : arrondi 8 dp, fond verre, 13 sp. */
@Composable
fun MetaChip(text: String, highlight: Boolean = false) {
    if (text.startsWith("★")) { Badge(text); return }
    Text(text, fontSize = LucarneType.Caption, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
        color = if (highlight) LucarneColors.Bg else LucarneColors.Text.copy(alpha = 0.92f),
        modifier = Modifier.background(if (highlight) Color.White else Color.White.copy(alpha = 0.12f), RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 2.dp))
}

/** Puces du bandeau : textes séparés par des points gris ; « ★ x » devient le badge de note. */
@Composable
fun MetaLine(items: List<String>, size: Int = 15) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        items.forEachIndexed { i, c ->
            if (i > 0) Box(Modifier.size(4.dp).background(Color.White.copy(alpha = 0.45f), androidx.compose.foundation.shape.CircleShape))
            if (c.startsWith("★")) Badge(c) else Text(c, fontSize = size.sp, color = Color.White.copy(alpha = 0.9f), maxLines = 1)
        }
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, fontSize = LucarneType.Title, fontWeight = FontWeight.Bold, color = Color.White, modifier = modifier)
}

/** Dégradé propre à chaque titre (toujours le même pour un titre donné), pour les affiches manquantes. */
fun posterBrush(title: String): androidx.compose.ui.graphics.Brush {
    val h = (title.hashCode() and 0x7fffffff) % 360
    val a = Color.hsv(h.toFloat(), 0.42f, 0.38f)
    val b = Color.hsv(((h + 40) % 360).toFloat(), 0.55f, 0.17f)
    return androidx.compose.ui.graphics.Brush.linearGradient(listOf(a, b))
}

private val SIGLES = setOf("FR", "TNT", "TV", "HD", "FHD", "4K", "HDR", "HDR10", "UHD", "IMAX", "NBA", "F1", "UFC", "DAZN", "HBO", "MLS", "UK", "USA", "US", "CA", "PPV", "LNB", "OSN", "3D", "BE", "DZ", "MA", "TN", "VOST", "PL", "CBS", "AF", "AD", "AR", "STC", "DSTV", "BBC")
private val LIAISONS = setOf("DE", "DU", "DES", "ET", "LA", "LE", "LES", "EN", "AU", "AUX", "À", "OU", "THE", "OF", "BY")
private val RX_ETUDES = Regex("""\([^)]*\|[^)]*\|[^)]*\)""")
private val RX_BARRE = Regex("""\s*\|\s*""")

/** Nom de catégorie lisible, le même que sur l'iPhone : « COMEDIE ( STUDIO A| STUDIO B | … ) » devient « Comedie »,
 *  « |FR| SPORT » devient « FR / Sport » ; un nom déjà en casse mixte reste tel quel. */
fun prettyCat(name: String): String {
    val t = name.replaceFirst(RX_ETUDES, "").replace(RX_BARRE, " / ").replace(RX_OPEN_PAR, "(").replace(RX_CLOSE_PAR, ")").trim(' ', '/', '!')
    if (t.count { it.isUpperCase() } <= t.count { it.isLowerCase() }) return t
    return t.split(' ').filter { it.isNotEmpty() }.mapIndexed { i, m ->
        val core = m.trim('(', ')')
        if (core.split('/').filter { it.isNotEmpty() }.all { it in SIGLES } || '+' in m && m.length < 4) return@mapIndexed m
        if (i > 0 && core in LIAISONS) return@mapIndexed m.lowercase()
        val low = m.lowercase(); val k = low.indexOfFirst { it.isLetter() }
        // « D'ANNÉE » : l'article reste petit, le nom prend la majuscule
        if (k < 0) low else if (i > 0 && low.length > k + 2 && low[k] in "dl" && low[k + 1] in "'’") low.substring(0, k + 2) + low[k + 2].uppercase() + low.substring(k + 3)
        else low.substring(0, k) + low[k].uppercase() + low.substring(k + 1)
    }.joinToString(" ")
}

/** « FR TV Cinema FHD ( Dolby Digital) » → « FR TV Cinema FHD (Dolby Digital) » ; « LIGUE 1+ | DAZN » → « LIGUE 1+ · DAZN ». */
fun tidyName(s: String): String = s
    .replace(RX_PIPE, " · ")
    .replace(RX_OPEN_PAR, "(").replace(RX_CLOSE_PAR, ")")
    .replace(RX_MULTI_SP, " ")
    .trim(' ', '·', '-', '|')

/** Frontière de recomposition : l'état lu dans [content] ne fait recomposer que ce bloc, pas l'écran qui le contient. */
@Composable
fun Isolated(content: @Composable () -> Unit) = content()
/** Favori : le cœur partout (bandeau, fiches, cartes, catégories) ; l'étoile ★ est réservée à la note. */
const val FAV_ON = "♥"
const val FAV_OFF = "♡"
val FavColor = Color(0xFFFF6B8B)
/** « ★ 7,2 » seulement si la note est crédible : entre 1 et 9,9 (un « 10,0 » du fournisseur veut souvent dire « pas de note »). */
fun ratingChip(r: String): String? = r.replace(',', '.').nombre()?.takeIf { it in 1.0..9.95 }?.let { "★ ${fmtRating(r)}" }
/** Squelette de texte en attente (barres discrètes), à la place d'un « Chargement… » ou d'un bloc vide. */
@Composable
fun SkeletonLines(n: Int, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        repeat(n) { i ->
            Box(Modifier.fillMaxWidth(if (i == n - 1) 0.6f else 0.95f).height(12.dp).background(Color.White.copy(alpha = 0.08f), RoundedCornerShape(6.dp)))
        }
    }
}
