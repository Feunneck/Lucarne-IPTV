package io.lucarne.tv.ui

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import io.lucarne.tv.data.*
import io.lucarne.tv.data.Account
import io.lucarne.tv.data.EpgEntry
import io.lucarne.tv.data.Episode
import io.lucarne.tv.data.LiveChannel
import io.lucarne.tv.data.LiveGroup
import io.lucarne.tv.data.Reminder
import io.lucarne.tv.data.Repository
import io.lucarne.tv.data.nombre
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

const val CAT_ALL = "all"

const val CAT_FAV = "fav"

/** Style streaming : chaînes regardées dernièrement (historique des Préférences), la plus récente d'abord. */
const val CAT_RECENT = "recent"

/** Style streaming : chaînes ajoutées dernièrement chez le fournisseur (date « added »). */
const val CAT_NEW = "new"

/** Catégories virtuelles (pas des catégories du fournisseur) : toutes les qualités d'une chaîne y sont proposées. */
fun isVirtualCat(cat: String) = cat == CAT_ALL || cat == CAT_FAV || cat == CAT_RECENT || cat == CAT_NEW

/** Les 60 chaînes les plus récemment ajoutées (date d'ajout de leur version la plus récente) ; vide si le fournisseur n'en donne pas. */
fun newestGroups(catalog: Repository.Catalog): List<LiveGroup> =
    catalog.liveGroups.filter { g -> g.variants.any { it.added > 0 } }.sortedByDescending { g -> g.variants.maxOf { it.added } }.take(60)

fun channelsFor(catalog: Repository.Catalog, cat: String, favs: Set<Int>): List<LiveChannel> = when (cat) {
    CAT_ALL, CAT_RECENT -> catalog.liveGroups.map { it.primary }
    CAT_FAV -> catalog.favLive(favs).map { g -> g.variants.firstOrNull { it.id in favs } ?: g.primary }
    CAT_NEW -> newestGroups(catalog).map { it.primary }
    else -> catalog.liveGroupsIn(cat).map { it.primary }
}

fun groupsFor(catalog: Repository.Catalog, cat: String, favs: Set<Int>, recent: List<Int> = emptyList()): List<LiveGroup> = when (cat) {
    CAT_ALL -> catalog.liveGroups
    CAT_FAV -> catalog.favLive(favs)
    CAT_RECENT -> recent.mapNotNull { catalog.liveGroupById[it] }.distinctBy { it.key }
    CAT_NEW -> newestGroups(catalog)
    else -> catalog.liveGroupsIn(cat)
}

/** Lignes de la fenêtre de choix d'une chaîne : la qualité en titre, la catégorie seulement si elle diffère d'une version à l'autre. */
fun liveOptions(catalog: Repository.Catalog, variants: List<LiveChannel>): List<PickOption> {
    val multiCat = variants.map { catalog.liveCat(it) }.distinct().size > 1
    return variants.map { ch ->
        val from = catalog.liveCategoryName[ch.categoryId]
        val q = io.lucarne.tv.data.Grouping.clearLabel(ch.name, from)
        val cat = catalog.liveMergedName[catalog.liveCat(ch)]?.let(::prettyCat)
        PickOption(ch.id, q, listOfNotNull(if (multiCat) cat else null, if (ch.hasArchive) "↺ replay" else null).joinToString("  ·  ").ifBlank { null },
            old = io.lucarne.tv.data.Grouping.label(ch.name, null, io.lucarne.tv.data.Grouping.channel(ch.name).first.substringBefore(" · ")))
    }
}

/** « Monter » et « Descendre » d'une chaîne parmi les favoris. */
fun favMoves(catalog: Repository.Catalog, favs: Set<Int>, g: LiveGroup): List<Pair<String, Int>> {
    val l = catalog.favLive(favs); val i = l.indexOfFirst { it.key == g.key }
    return if (i < 0) emptyList() else listOfNotNull(if (i > 0) "Monter dans mes favoris" to -1 else null, if (i < l.lastIndex) "Descendre dans mes favoris" to 1 else null)
}

/** Ce qu'on garde d'une grille avant de la trier. */
enum class GridFilter(val label: String) { UNSEEN("Non vus"), UHD("En 4K"), RECENT("Sortis depuis ${java.time.LocalDate.now().year - 5}"), RATED("Notés 7 et plus") }

val FilterSaver = androidx.compose.runtime.saveable.listSaver<Set<GridFilter>, String>({ s -> s.map { it.name } }, { l -> l.mapNotNull { n -> GridFilter.entries.firstOrNull { it.name == n } }.toSet() })

/** Une note de 10 isolée est presque toujours une note fantaisiste : elle passe en dernier. */
fun sortRating(r: String?): Double = (r?.nombre() ?: 0.0).let { if (it > 9.6) 0.0 else it }

fun <G> gridItems(base: List<G>, sort: String, filter: Set<GridFilter>, title: (G) -> String, rating: (G) -> String?, uhd: (G) -> Boolean, seen: (G) -> Boolean, az: (G) -> Int): List<G> {
    fun year(g: G) = yearOf(title(g))?.toIntOrNull() ?: 0
    val from = java.time.LocalDate.now().year - 5
    val l = if (filter.isEmpty()) base else base.filter { g ->
        (GridFilter.UNSEEN !in filter || !seen(g)) && (GridFilter.UHD !in filter || uhd(g)) && (GridFilter.RECENT !in filter || year(g) >= from) && (GridFilter.RATED !in filter || sortRating(rating(g)) >= 7.0) }
    return when (sort) {
        "az" -> l.sortedBy(az)
        "rating" -> l.map { it to sortRating(rating(it)) }.sortedByDescending { it.second }.map { it.first }
        "year" -> l.map { it to year(it) }.sortedByDescending { it.second }.map { it.first }
        else -> l
    }
}

/** Dégradé propre à chaque titre (toujours le même pour un titre donné), pour les affiches manquantes. */
fun posterBrush(title: String): androidx.compose.ui.graphics.Brush {
    val h = (title.hashCode() and 0x7fffffff) % 360
    val a = Color.hsv(h.toFloat(), 0.42f, 0.38f)
    val b = Color.hsv(((h + 40) % 360).toFloat(), 0.55f, 0.17f)
    return androidx.compose.ui.graphics.Brush.linearGradient(listOf(a, b))
}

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

/** « ★ 7,2 » seulement si la note est crédible : entre 1 et 9,9 (un « 10,0 » du fournisseur veut souvent dire « pas de note »). */
fun ratingChip(r: String): String? = r.replace(',', '.').nombre()?.takeIf { it in 1.0..9.95 }?.let { "★ ${fmtRating(r)}" }

/** Année entre parenthèses dans le nom du fournisseur (« Titre (2024) »), pour la 2e ligne sous l'affiche. */
internal val RX_YEAR = Regex("""\((19|20)\d{2}\)""")

fun yearOf(name: String): String? = if ('(' !in name) null else RX_YEAR.find(name)?.value?.trim('(', ')')

/** Note mise en avant seulement si elle sert le titre : à partir de 5,0 sur 10 (un « ★ 4,0 » en vedette le dessert). */
fun usefulRating(r: String): String? = r.replace(',', '.').nombre()?.takeIf { it >= 5.0 }?.let { ratingChip(r) }

/** Formate un nombre (« 12 573 »). */
fun fmtCount(n: Int): String = if (n >= 1000) "%,d".format(n).replace(',', ' ') else n.toString()

fun shortGenre(g: String): String = when (g) {
    "Science-Fiction", "Science-Fiction & Fantastique", "Sci-Fi & Fantasy" -> "SF"
    "Action & Adventure" -> "Action"; "War & Politics" -> "Guerre"; "Documentaire" -> "Docu"
    "Kids" -> "Jeunesse"; "Reality" -> "Téléréalité"; "Talk" -> "Talk-show"; "Soap" -> "Feuilleton"; "News" -> "Infos"
    else -> g.substringBefore(" & ")
}

data class PickOption(val id: Int, val label: String, val secondary: String? = null, /** Nom d'avant la 2.4, pour retrouver un choix déjà fait. */ val old: String? = null) {
    fun named(q: String) = label == q || old == q
}

/** La qualité [label] passe en tête (les autres gardent leur ordre). */
fun List<PickOption>.preferring(label: String?): List<PickOption> {
    val i = if (label == null) -1 else indexOfFirst { it.named(label) }
    return if (i <= 0) this else listOf(this[i]) + filterIndexed { j, _ -> j != i }
}

/** Les saisons dans l'ordre, les bonus (saison 0) à la fin, comme sur l'iPhone. */
internal fun saisonsEnOrdre(s: Collection<Int>): List<Int> = s.sortedBy { if (it == 0) Int.MAX_VALUE else it }

/** Version d'une série : « VOSTFR · FHD », « MULTI · 4K »… (repli : l'étiquette du fournisseur). */
fun seriesVersionLabel(catalog: io.lucarne.tv.data.Repository.Catalog, s: io.lucarne.tv.data.SeriesItem): String {
    val cat = catalog.seriesCategoryName[s.categoryId]
    return listOfNotNull(io.lucarne.tv.data.Grouping.language(s.name, cat), io.lucarne.tv.data.Grouping.qualityLabel(s.name, cat)).joinToString(" · ").ifBlank { catalog.seriesLabel(s) }
}

fun seriesOptions(catalog: io.lucarne.tv.data.Repository.Catalog, l: List<io.lucarne.tv.data.SeriesItem>): List<PickOption> = l.map { v ->
    val main = seriesVersionLabel(catalog, v)
    PickOption(v.id, main, catalog.seriesLabel(v).takeIf { it != main }, old = catalog.seriesCategoryName[v.categoryId] ?: v.name)
}.apart { id -> l.firstOrNull { it.id == id }?.let { catalog.seriesCategoryName[it.categoryId] } }

/** « fin à 23:41 » : maintenant + la durée (moins la position de reprise) ; rien si la durée est inconnue. */
fun endAt(minutes: Int?, resumeMs: Long?, now: Long): String? {
    val m = minutes?.takeIf { it > 0 } ?: return null
    val left = (m * 60_000L - (resumeMs ?: 0L)).takeIf { it > 60_000L } ?: return null
    return "fin à " + java.text.SimpleDateFormat("HH:mm", java.util.Locale.FRANCE).format(java.util.Date(now + left))
}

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

/** Rappels posés (une fois ou récurrents), pour la cloche du Guide et le libellé du menu. */
@Composable
fun rememberReminders(repo: Repository): List<Reminder> {
    val list by repo.prefs.reminders.collectAsState(initial = emptyList())
    return list
}

/** Le rappel (une fois ou récurrent) qui couvre cette émission, s'il y en a un. */
fun List<Reminder>.covering(r: Reminder): Reminder? = firstOrNull { it.matches(r.channelId, r.title, r.start) }

fun jourDe(sec: Long): String = java.util.Calendar.getInstance().apply { timeInMillis = sec * 1000 }
    .get(java.util.Calendar.DAY_OF_WEEK).let { d -> JOURS[(d + 5) % 7] }

/** « tous les jours » / « chaque lundi » / vide pour un rappel unique. */
fun repeatLabel(r: Reminder) = when (r.repeat) { 1 -> "tous les jours"; 7 -> "chaque ${jourDe(r.start)}"; else -> "" }

/** Le rappel d'une émission à venir, pour la chaîne [channelId] (identifiant du groupe de la chaîne). */
fun reminderFor(repo: Repository, channelId: Int, e: EpgEntry): Reminder {
    val g = repo.catalog?.liveGroupById?.get(channelId)
    val id = g?.primary?.id ?: channelId
    return Reminder(id, g?.title ?: repo.catalog?.liveById?.get(channelId)?.name ?: "", g?.icon, e.title, e.start, e.stop)
}

/**
 * Actions de rappel d'un menu d'appui long : une fois, tous les jours, chaque semaine (l'émission est suivie par son
 * titre, à cette heure) ; ou « Retirer le rappel » s'il y en a déjà un.
 */
fun reminderActions(repo: Repository, scope: CoroutineScope, r: Reminder, existing: Reminder?): List<MenuAction> =
    if (existing != null) {
        val lbl = repeatLabel(existing)
        listOf(MenuAction("Retirer le rappel" + (if (lbl.isEmpty()) "" else " ($lbl)"), existing.title) { scope.launch { repo.prefs.removeReminder(existing) } })
    } else listOf(
        MenuAction("🔔  Me prévenir", "2 min avant le début, même pendant un film") { scope.launch { repo.prefs.addReminder(r) } },
        MenuAction("🔁  Tous les jours", "${r.title}, vers ${hhmm(r.start)}") { scope.launch { repo.prefs.addReminder(r.copy(repeat = 1)) } },
        MenuAction("🔁  Chaque ${jourDe(r.start)}", "${r.title}, vers ${hhmm(r.start)}") { scope.launch { repo.prefs.addReminder(r.copy(repeat = 7)) } },
    )

sealed class PlayerTarget {
    data class Live(val id: Int, val cat: String) : PlayerTarget()
    data class Vod(val id: Int) : PlayerTarget()
    data class Episode(val seriesId: Int, val epId: Int) : PlayerTarget()
    data class Timeshift(val channelId: Int, val startSec: Long, val durationMin: Int) : PlayerTarget()
}

/** Erreur du lecteur → phrase claire (le code technique reste en petit, utile pour un signalement). */
internal fun friendlyPlaybackError(code: String): String {
    val c = code.removePrefix("ERROR_CODE_")
    val msg = when {
        "TIMEOUT" in c || "CONNECTION_FAILED" in c || "NETWORK" in c -> "Le serveur ne répond pas. Vérifie la connexion Internet, puis réessaie."
        "BAD_HTTP_STATUS" in c -> "Le serveur refuse ce flux pour l'instant (indisponible, ou trop de connexions en même temps)."
        "FILE_NOT_FOUND" in c -> "Ce titre n'est plus disponible sur le serveur."
        "PARSING" in c -> "Le flux reçu est illisible. Une autre qualité marche souvent."
        "DECOD" in c || "AUDIO_TRACK" in c -> "Ce format n'est pas lu par cet appareil. Essaie une autre qualité."
        else -> "Lecture impossible pour le moment."
    }
    return "$msg\n($c)"
}

/** « Titre (2024) » : l'année passe sous l'affiche, le titre reste court. */
val RX_YEAR_SUFFIX = Regex("""\s*\((19|20)\d{2}\)\s*$""")

/** Titre sans « (2024) » final ; sans parenthèse fermante au bout, pas d'expression régulière (une par carte à l'ouverture d'un onglet). */
fun stripYear(title: String): String = if (title.trimEnd().endsWith(')')) title.replace(RX_YEAR_SUFFIX, "") else title

/** « VisionQuest (MULTI) FHD - S01E02 - Épisode 2 » → « Épisode 2 » : le nom de la série et la qualité sont déjà affichés. */
fun cleanEpisodeTitle(t: String): String =
    t.replace(RX_EP_PREFIX, "").replace(RX_LANG_TAG, " ").replace(Regex("\\s{2,}"), " ").trim().ifBlank { t }

object UiMode {
    @Volatile var preview = false
    @Volatile var focus: String? = null
    @Volatile var videoStill: ((Int) -> String?)? = null
    @Volatile var scrollY: Int = 0
}

suspend fun pause(ms: Long) { if (!UiMode.preview) kotlinx.coroutines.delay(ms) }

@Composable
fun LoadEffect(vararg keys: Any?, block: suspend kotlinx.coroutines.CoroutineScope.() -> Unit) {
    if (UiMode.preview) remember(*keys) { runCatching { kotlinx.coroutines.runBlocking { block() } }; 0 }
    else LaunchedEffect(*keys, block = block)
}

internal val RX_ETUDES = Regex("""\([^)]*\|[^)]*\|[^)]*\)""")

internal val RX_BARRE = Regex("""\s*\|\s*""")

internal val RX_OPEN_PAR = Regex("""\(\s+""")

internal val RX_CLOSE_PAR = Regex("""\s+\)""")

internal val SIGLES = setOf("FR", "TNT", "TV", "HD", "FHD", "4K", "HDR", "HDR10", "UHD", "IMAX", "NBA", "F1", "UFC", "DAZN", "HBO", "MLS", "UK", "USA", "US", "CA", "PPV", "LNB", "OSN", "3D", "BE", "DZ", "MA", "TN", "VOST", "PL", "CBS", "AF", "AD", "AR", "STC", "DSTV", "BBC")

internal val LIAISONS = setOf("DE", "DU", "DES", "ET", "LA", "LE", "LES", "EN", "AU", "AUX", "À", "OU", "THE", "OF", "BY")

internal val JOURS = listOf("lundi", "mardi", "mercredi", "jeudi", "vendredi", "samedi", "dimanche")

/** Onglet Séries : en-tête de la série survolée, une affiche par titre, fenêtre de choix de la version au clic. */
// expressions préparées une fois
internal val RX_EP_PREFIX = Regex("""^.*?\bS\d{1,2}\s*E\d{1,3}\b\s*[-–:·]*\s*""", RegexOption.IGNORE_CASE)

/** Étiquettes de langue du fournisseur (« |FR| », « [FR] », « (VF) ») à ne pas afficher dans un titre. */
internal val RX_LANG_TAG = Regex("""[|\[(]\s*(?:FR|VF|VOSTFR|MULTI|VO)\s*[|\])]""", RegexOption.IGNORE_CASE)

/** « Romance, Téléfilm, Comédie » → « Romance » : une puce, pas une liste. */
fun mainGenre(g: String?): String? = g?.split(",", "/", "|", "&")?.map { it.trim() }?.firstOrNull { it.isNotEmpty() }

/** « 22 min restantes » (ou « 1 h 05 restantes »), null si la durée est inconnue. */
fun remainingLabel(positionMs: Long, durationMs: Long): String? {
    if (durationMs <= 0 || positionMs >= durationMs) return null
    val m = ((durationMs - positionMs) / 60_000).coerceAtLeast(1)
    return if (m >= 60) "${m / 60} h ${"%02d".format(m % 60)} restantes" else "$m min restantes"
}

/** Versions d'un film : « Français · FHD », « VOSTFR · 4K »… (langue et qualité lisibles), le nom du fournisseur en dessous. */
fun vodOptions(catalog: Repository.Catalog, variants: List<io.lucarne.tv.data.VodItem>) = variants.map {
    val cat = catalog.vodCategoryName[it.categoryId]
    val lang = io.lucarne.tv.data.Grouping.language(it.name, cat)
    val q = io.lucarne.tv.data.Grouping.qualityLabel(it.name, cat)
    val main = listOfNotNull(lang, q).joinToString(" · ").ifBlank { catalog.vodLabel(it) }
    PickOption(it.id, main, listOfNotNull(catalog.vodLabel(it).takeIf { l -> l != main }, it.ext.uppercase()).distinct().joinToString("  ·  "), old = cat ?: it.name)
}.apart { id -> variants.firstOrNull { it.id == id }?.let { catalog.vodCategoryName[it.categoryId] } }

/** Deux versions au même libellé : leur catégorie les départage. */
fun List<PickOption>.apart(category: (Int) -> String?): List<PickOption> {
    val twice = groupingBy { it.label }.eachCount()
    return map { o -> if (twice[o.label] == 1) o else o.copy(label = listOfNotNull(o.label, category(o.id)?.let { prettyCat(it) }).joinToString(" · ")) }
}

fun prettyDuration(d: String?): String? {
    val p = d?.split(":")?.mapNotNull { it.trim().toIntOrNull() } ?: return d
    val (h, m) = when (p.size) { 3 -> p[0] to p[1]; 2 -> 0 to p[0]; else -> return d?.takeIf { it.isNotBlank() } }
    return if (h > 0) "$h h %02d".format(m) else "$m min"
}

suspend fun <T> bg(block: () -> T): T = if (UiMode.preview) block() else withContext(Dispatchers.Default) { block() }

/** Le compte tel qu'il a été saisi, ou ce qui ne va pas. Un lien Xtream collé côté M3U est reconnu, et l'inverse aussi. */
fun compteDepuis(m3u: Boolean, lien: String, guide: String, user: String, pass: String, nom: String): Pair<Account?, String?> {
    io.lucarne.tv.data.LoginLink.read(lien)?.let { return Account(it.first, it.second, it.third, nom.trim()) to null }
    if (m3u || io.lucarne.tv.data.M3u.fichier(lien) && user.isBlank()) { val l = io.lucarne.tv.data.M3u.lien(lien) ?: return null to "Colle le lien en entier, avec http:// ou https://"
        if (guide.isNotBlank() && !io.lucarne.tv.data.M3u.web(guide)) return null to "L'adresse du guide doit commencer par http:// ou https://"; return io.lucarne.tv.data.M3u.compte(l, guide.trim(), nom.trim()) to null }
    val h = io.lucarne.tv.data.LoginLink.host(lien) ?: return null to "Vérifie l'adresse du serveur, par exemple serveur.tld:8080"
    return if (user.isBlank() || pass.isBlank()) null to "Utilisateur et mot de passe obligatoires" else Account(h, user.trim(), pass.trim(), nom.trim()) to null
}

/** « http://iptv.exemple.fr:8080 » → « http://ipt••• » : assez pour reconnaître son serveur, pas pour le recopier. */
fun maskHost(s: String): String {
    val scheme = s.substringBefore("://", "").let { if (it.isEmpty()) "" else "$it://" }
    val rest = s.removePrefix(scheme)
    return scheme + rest.take(3) + "•••"
}

/** Passer d'un profil enfant, ou d'un foyer qui en a un, à un profil d'adulte demande le code s'il existe. */
fun demandeCode(ctx: android.content.Context, tous: List<Personne>, vers: Personne) = !vers.enfant && tous.any { it.enfant } && CodeParental.actif(ctx)

/** Identifiant de la chaîne dans la qualité retenue pour ce groupe (sinon la meilleure). */
suspend fun rememberedLiveId(repo: Repository, catalog: Repository.Catalog, g: LiveGroup): Int {
    val q = runCatching { repo.prefs.quality("live", g.key) }.getOrNull()
    return q?.let { liveOptions(catalog, g.variants).firstOrNull { o -> o.named(q) }?.id } ?: g.primary.id
}

/** La page de secours du QR code : un seul formulaire pour un compte Xtream comme pour une liste M3U. */
fun champsConnexion() = listOf(io.lucarne.tv.data.SaisieTel.Champ("lien", "Adresse du serveur, ou lien M3U"), io.lucarne.tv.data.SaisieTel.Champ("user", "Nom d'utilisateur", facultatif = true),
    io.lucarne.tv.data.SaisieTel.Champ("pass", "Mot de passe", secret = true, facultatif = true), io.lucarne.tv.data.SaisieTel.Champ("guide", "Adresse du guide XMLTV (M3U, facultatif)", facultatif = true))
fun compteSaisi(v: Map<String, String>, nom: String): Pair<Account?, String?> = compteDepuis(v["user"].isNullOrBlank() && v["pass"].isNullOrBlank(), v["lien"].orEmpty(), v["guide"].orEmpty(), v["user"].orEmpty(), v["pass"].orEmpty(), nom)
