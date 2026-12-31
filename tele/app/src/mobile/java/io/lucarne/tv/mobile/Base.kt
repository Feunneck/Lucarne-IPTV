package io.lucarne.tv.mobile

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import io.lucarne.tv.ui.EntryIcon
import io.lucarne.tv.ui.Img
import io.lucarne.tv.ui.LucarneColors
import io.lucarne.tv.ui.LucarneIcon
import io.lucarne.tv.ui.LucarneMark
import io.lucarne.tv.ui.MenuSpec
import io.lucarne.tv.ui.Outfit
import io.lucarne.tv.ui.TitleFont
import io.lucarne.tv.ui.posterBrush
import io.lucarne.tv.v2.Item
import io.lucarne.tv.v2.Rail
import io.lucarne.tv.v2.Shape as Forme

/** Assez de largeur pour deux colonnes : le pliant ouvert, une tablette, un téléphone couché. */
@Composable
fun large(): Boolean = LocalConfiguration.current.screenWidthDp >= 600

/** La marge des côtés, un peu plus large quand l'écran l'est. */
@Composable
fun marge(): Dp = if (large()) 28.dp else 18.dp

val Craie = LucarneColors.Text
val Brume = Craie.copy(alpha = 0.62f)
val Paille = LucarneColors.Accent
val Nuit = LucarneColors.Bg

/** Appui : l'élément s'enfonce un peu, comme une vraie touche ; appui long avec une petite vibration. */
@OptIn(ExperimentalFoundationApi::class)
fun Modifier.touche(nom: String? = null, onLong: (() -> Unit)? = null, onClick: () -> Unit): Modifier = composed {
    val source = remember { MutableInteractionSource() }
    val appui by source.collectIsPressedAsState()
    val k by animateFloatAsState(if (appui) 0.96f else 1f, spring(stiffness = 900f), label = "appui")
    val vibre = LocalHapticFeedback.current
    graphicsLayer { scaleX = k; scaleY = k }
        .then(if (nom != null) Modifier.semantics { contentDescription = nom } else Modifier)
        .combinedClickable(source, indication = null, role = Role.Button, onLongClick = onLong?.let { f -> { vibre.performHapticFeedback(HapticFeedbackType.LongPress); f() } }, onClick = onClick)
}

@Composable
fun Texte(t: String, modifier: Modifier = Modifier, taille: Int = 15, gras: FontWeight = FontWeight.Medium, couleur: Color = Craie, lignes: Int = 1, titre: Boolean = false, centre: Boolean = false) =
    Text(t, modifier, color = couleur, fontSize = taille.sp, lineHeight = (taille * 1.3f).sp, fontFamily = if (titre) TitleFont else Outfit, fontWeight = if (titre) FontWeight.Normal else gras,
        maxLines = lignes, overflow = TextOverflow.Ellipsis, textAlign = if (centre) TextAlign.Center else null)

@Composable
fun TitreRangee(t: String, modifier: Modifier = Modifier, direct: Boolean = false, tout: (() -> Unit)? = null) {
    Row(modifier.fillMaxWidth().padding(horizontal = marge()).heightIn(min = 34.dp), verticalAlignment = Alignment.CenterVertically) {
        if (direct) { Box(Modifier.size(8.dp).background(LucarneColors.Live, CircleShape)); Spacer(Modifier.width(8.dp)) }
        Texte(t, Modifier.weight(1f), taille = 21, titre = true)
        if (tout != null) Texte("Tout voir", Modifier.touche(onClick = tout).padding(vertical = 10.dp), taille = 14, gras = FontWeight.SemiBold, couleur = Brume)
    }
}

@Composable
fun Pastille(t: String, active: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(modifier.heightIn(min = 44.dp).touche(onClick = onClick), contentAlignment = Alignment.Center) {
        Box(Modifier.height(38.dp).background(if (active) Paille else Color.White.copy(alpha = 0.08f), CircleShape).border(1.dp, Color.White.copy(alpha = if (active) 0f else 0.10f), CircleShape).padding(horizontal = 15.dp), contentAlignment = Alignment.Center) {
            Texte(t, taille = 14, gras = FontWeight.SemiBold, couleur = if (active) Nuit else Craie.copy(alpha = 0.85f))
        }
    }
}

/** Le bouton du haut d'une fiche ou de la une : paille pour l'action principale, verre pour les autres. */
@Composable
fun Bouton(t: String, modifier: Modifier = Modifier, principal: Boolean = false, icone: Signe? = null, actif: Boolean = true, onClick: () -> Unit) {
    val fg = if (principal) Nuit else Craie
    Row(modifier.heightIn(min = 50.dp).graphicsLayer { alpha = if (actif) 1f else 0.45f }.touche { if (actif) onClick() }
        .background(if (principal) Paille else Color.White.copy(alpha = 0.14f), RoundedCornerShape(15.dp)).padding(horizontal = 18.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        if (icone != null) { Dessin(icone, fg, 16.dp); Spacer(Modifier.width(10.dp)) }
        Texte(t, taille = 16, gras = FontWeight.SemiBold, couleur = fg)
    }
}

@Composable
fun Rond(nom: String, modifier: Modifier = Modifier, taille: Dp = 42.dp, fond: Color = Color.White.copy(alpha = 0.10f), onClick: () -> Unit, contenu: @Composable () -> Unit) {
    Box(modifier.size(maxOf(taille, 44.dp)).touche(nom, onClick = onClick), contentAlignment = Alignment.Center) {
        Box(Modifier.size(taille).background(fond, CircleShape).border(1.dp, Color.White.copy(alpha = 0.12f), CircleShape), contentAlignment = Alignment.Center) { contenu() }
    }
}

@Composable
fun Barre(valeur: Float, modifier: Modifier = Modifier, hauteur: Dp = 5.dp) {
    Box(modifier.height(hauteur).background(Color.White.copy(alpha = 0.24f), CircleShape)) { Box(Modifier.fillMaxHeight().fillMaxWidth(valeur.coerceIn(0.02f, 1f)).background(Paille, CircleShape)) }
}

/** Affiche avec un repli dessiné quand l'image manque. */
@Composable
fun Affiche(url: String?, titre: String, modifier: Modifier = Modifier, rayon: Dp = 13.dp, nom: Boolean = true, ajuste: ContentScale = ContentScale.Crop) {
    var rate by remember(url) { mutableStateOf(url == null) }
    Box(modifier.clip(RoundedCornerShape(rayon)).background(LucarneColors.Card)) {
        if (rate) {
            Box(Modifier.fillMaxSize().background(posterBrush(titre)))
            if (nom) Texte(titre, Modifier.align(Alignment.Center).padding(10.dp), taille = 15, titre = true, lignes = 4, centre = true)
        } else Img(url, null, Modifier.fillMaxSize(), contentScale = ajuste, onFailed = { rate = true })
    }
}

/** Une carte d'une rangée, selon sa forme : affiche, carte couchée ou match. */
@Composable
fun Carte(x: Item, forme: Forme, largeur: Dp? = null, onLong: (() -> Unit)? = null, onClick: () -> Unit) {
    when (forme) {
        Forme.MATCH -> CarteMatch(x, onClick)
        Forme.WIDE -> Column(Modifier.width(largeur ?: 214.dp).touche(x.title, onLong, onClick)) {
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
                val chaine = x.id.startsWith("live:")
                Affiche(x.image, x.title, Modifier.fillMaxSize().then(if (chaine) Modifier.background(posterBrush(x.title), RoundedCornerShape(13.dp)) else Modifier), ajuste = if (chaine) ContentScale.Fit else ContentScale.Crop)
                if (x.progress != null && !chaine) Box(Modifier.align(Alignment.Center).size(44.dp).background(Color.Black.copy(alpha = 0.45f), CircleShape).border(1.5.dp, Color.White.copy(alpha = 0.8f), CircleShape), contentAlignment = Alignment.Center) { Dessin(Signe.LECTURE, Craie, 16.dp) }
                x.progress?.let { Barre(it, Modifier.align(Alignment.BottomCenter).padding(9.dp).fillMaxWidth()) }
            }
            Texte(x.title, Modifier.padding(top = 8.dp), taille = 14, gras = FontWeight.SemiBold)
            (x.caption ?: x.sub)?.let { Texte(it, taille = 12, couleur = Brume) }
        }
        else -> Column(Modifier.then(if (largeur != null) Modifier.width(largeur) else Modifier).touche(x.title, onLong, onClick)) {
            Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f)) {
                Affiche(x.image, x.title, Modifier.fillMaxSize())
                x.badge?.takeIf { x.rank == null }?.let { Box(Modifier.align(Alignment.TopEnd).padding(6.dp).background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp)) { Texte(it, taille = 11, gras = FontWeight.SemiBold, couleur = Paille) } }
            }
            Row(Modifier.padding(top = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                x.rank?.let { Texte("$it", taille = 24, titre = true, couleur = Paille); Spacer(Modifier.width(7.dp)) }
                Column { Texte(x.title, taille = 13, gras = FontWeight.SemiBold, couleur = Craie.copy(alpha = 0.85f)); x.caption?.let { Texte(it, taille = 12, gras = FontWeight.SemiBold, couleur = LucarneColors.Accent2) } }
            }
        }
    }
}

@Composable
private fun CarteMatch(x: Item, onClick: () -> Unit) {
    Column(Modifier.width(236.dp).touche(x.title, onClick = onClick).background(LucarneColors.Card.copy(alpha = 0.72f), RoundedCornerShape(18.dp)).border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(18.dp)).padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Row { Texte(x.comp.orEmpty(), Modifier.weight(1f), taille = 12, couleur = Brume); Texte(if (x.live) "En direct" else x.badge.orEmpty(), taille = 12, gras = FontWeight.Bold, couleur = if (x.live) LucarneColors.Live else Brume) }
        for ((n, u) in listOf(x.nameA to x.crestA, x.nameB to x.crestB)) if (n != null) Row(verticalAlignment = Alignment.CenterVertically) { Blason(u, n, 26.dp); Spacer(Modifier.width(10.dp)); Texte(n, taille = 16, gras = FontWeight.SemiBold) }
        if (x.nameA == null) Texte(x.title, taille = 16, gras = FontWeight.SemiBold, lignes = 2)
        Texte(listOfNotNull(x.score, x.chan).joinToString(" · "), taille = 12, couleur = Brume)
    }
}

@Composable
fun Blason(url: String?, nom: String, taille: Dp) {
    Box(Modifier.size(taille).clip(CircleShape).background(if (url != null) Color.White.copy(alpha = 0.94f) else LucarneColors.Shutter), contentAlignment = Alignment.Center) {
        Texte(nom.split(' ', '-').filter { it.isNotBlank() }.take(3).joinToString("") { it.take(1).uppercase() }, taille = 9, gras = FontWeight.Bold, couleur = if (url != null) Nuit else Craie)
        if (url != null) Img(url, null, Modifier.fillMaxSize().background(Color.White).padding(3.dp), contentScale = ContentScale.Fit)
    }
}

/** Logo d'une chaîne sur sa tuile, avec son nom si l'image manque. */
@Composable
fun Logo(url: String?, nom: String, modifier: Modifier) {
    var rate by remember(url) { mutableStateOf(url == null) }
    Box(modifier.background(Color.White.copy(alpha = 0.07f), RoundedCornerShape(12.dp)).padding(7.dp), contentAlignment = Alignment.Center) {
        if (rate) Texte(nom.take(14), taille = if (nom.split(' ').maxOf { it.length } > 8) 9 else 11, gras = FontWeight.Bold, lignes = 2, centre = true) else Img(url, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit, onFailed = { rate = true })
    }
}

@Composable
fun Rangee(r: Rail, onLong: (Item) -> Unit = {}, tout: (() -> Unit)? = null, onClick: (Item) -> Unit) {
    Column {
        TitreRangee(r.title, direct = r.id == "channels", tout = tout)
        Spacer(Modifier.height(8.dp))
        val l = remember(r) { r.items.distinctBy { it.id } }
        LazyRow(contentPadding = PaddingValues(horizontal = marge()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(l, key = { it.id }, contentType = { r.shape }) { x -> Carte(x, r.shape, if (r.shape == Forme.POSTER) (if (large()) 138.dp else 122.dp) else null, { onLong(x) }) { onClick(x) } }
        }
    }
}

// ---- Feuille du bas : les choix d'un appui long, les qualités, les options du lecteur ----

class Feuille { var spec by mutableStateOf<MenuSpec?>(null) }
val LocalFeuille = staticCompositionLocalOf { Feuille() }

@Composable
fun HoteFeuille(contenu: @Composable () -> Unit) {
    val f = remember { Feuille() }
    CompositionLocalProvider(LocalFeuille provides f) {
        Box(Modifier.fillMaxSize()) {
            contenu()
            val s = f.spec
            var garde by remember { mutableStateOf<MenuSpec?>(null) }
            if (s != null) garde = s
            if (s != null) BackHandler { f.spec = null }
            AnimatedVisibility(s != null, enter = fadeIn(), exit = fadeOut()) { Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)).clickable(remember { MutableInteractionSource() }, null) { f.spec = null }) }
            AnimatedVisibility(s != null, Modifier.align(Alignment.BottomCenter), enter = slideInVertically { it }, exit = slideOutVertically { it }) {
                garde?.let { m ->
                    Column(Modifier.padding(horizontal = 10.dp).widthIn(max = 520.dp).fillMaxWidth().navigationBarsPadding().padding(bottom = 10.dp).background(LucarneColors.Panel, RoundedCornerShape(26.dp)).border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(26.dp)).padding(vertical = 12.dp)) {
                        Box(Modifier.align(Alignment.CenterHorizontally).size(36.dp, 4.dp).background(Color.White.copy(alpha = 0.25f), CircleShape))
                        Texte(m.title, Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp), taille = 20, titre = true, lignes = 2)
                        m.subtitle?.let { Texte(it, Modifier.padding(horizontal = 20.dp), taille = 13, couleur = Brume, lignes = 2) }
                        Spacer(Modifier.height(8.dp))
                        LazyColumn(Modifier.heightIn(max = 420.dp)) {
                            items(m.actions) { a ->
                                Column(Modifier.fillMaxWidth().touche { f.spec = null; a.run() }.heightIn(min = 52.dp).padding(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.Center) {
                                    Texte(a.label, taille = 16, gras = FontWeight.SemiBold, lignes = 2)
                                    a.secondary?.let { Texte(it, taille = 13, couleur = Brume, lignes = 2) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun Vide(titre: String, texte: String, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(36.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        LucarneMark(size = 84.dp, light = 0f)
        Texte(titre, taille = 20, titre = true, centre = true, lignes = 2); Texte(texte, taille = 14, couleur = Brume, centre = true, lignes = 4)
    }
}

@Composable
fun Attente(modifier: Modifier = Modifier) {
    val t = androidx.compose.animation.core.rememberInfiniteTransition(label = "attente")
    val a = t.animateFloat(0.12f, 1f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(750), androidx.compose.animation.core.RepeatMode.Reverse), label = "lumiere")
    Box(modifier, contentAlignment = Alignment.Center) { LucarneMark(size = 56.dp, light = a.value) }
}

@Composable
fun Champ(valeur: String, onChange: (String) -> Unit, indice: String, modifier: Modifier = Modifier, secret: Boolean = false, clavier: KeyboardOptions = KeyboardOptions.Default, actions: KeyboardActions = KeyboardActions.Default, loupe: Boolean = false) {
    Row(modifier.fillMaxWidth().heightIn(min = 52.dp).background(Color.White.copy(alpha = 0.08f), RoundedCornerShape(15.dp)).border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(15.dp)).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        if (loupe) { LucarneIcon(EntryIcon.Search, Brume, size = 20.dp); Spacer(Modifier.width(10.dp)) }
        BasicTextField(valeur, onChange, Modifier.weight(1f).semantics { contentDescription = indice }, singleLine = true, cursorBrush = SolidColor(Paille), textStyle = TextStyle(color = Craie, fontSize = 16.sp, fontFamily = Outfit),
            visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None, keyboardOptions = clavier, keyboardActions = actions,
            decorationBox = { champ -> Box(contentAlignment = Alignment.CenterStart) { if (valeur.isEmpty()) Texte(indice, taille = 16, couleur = Brume); champ() } })
        if (valeur.isNotEmpty() && loupe) Box(Modifier.size(44.dp).touche("Effacer") { onChange("") }, contentAlignment = Alignment.Center) { Dessin(Signe.CROIX, Brume, 14.dp) }
    }
}

/** Voile qui fond une image dans la nuit. */
fun voile(vararg p: Pair<Float, Float>): Brush = Brush.verticalGradient(*p.map { it.first to Nuit.copy(alpha = it.second) }.toTypedArray())
