package io.lucarne.tv.data

object SportBoard {

    /** Une carte : un match (ou une séance, un tournoi) avec ses chaînes possibles. */
    data class Card(
        val key: String, val ev: SportEvent, val start: Long, val stop: Long,
        val home: String?, val away: String?, val homeCrest: String?, val awayCrest: String?, val title: String,
        /** Diffuseurs connus (vide : diffuseur inconnu en France, pas de « Regarder »). */
        val bcs: List<TvRights.Bc>,
        val channels: List<LiveGroup>,
        /** Chaîne sûre (seule possible, ou trouvée dans le guide) et son émission, si on la connaît. */
        val sure: LiveGroup?, val entry: EpgEntry?,
        val tvName: String? = null,
        val ready: Boolean = true,
    ) {
        val kind get() = ev.kind
        val comp get() = ev.comp
        fun liveAt(now: Long) = ev.live || (!ev.finished && ev.status != "POSTPONED" && now in start until stop)
        /** Libellé du diffuseur : « Ligue 1+ », « beIN SPORTS ou France Télévisions ». */
        val bcLabel get() = bcs.map { it.label }.distinct().joinToString(" ou ")
        val canWatch get() = sure != null || channels.isNotEmpty()
    }

    data class Row(val id: Int, val title: String, val cards: List<Card>)
    data class Board(val hero: Card?, val rows: List<Row>, val cards: List<Card>)

    /** Ordre d'importance (bandeau, tri) ; aussi l'ordre des rangées de compétition. */
    val COMP_ORDER = listOf("Ligue des champions", "Ligue 1", "Nations Championship", "Ligue des nations", "Top 14", "Premier League", "NBA",
        "Formule 1", "Rolex Paris Masters", "ATP Finals", "Tennis", "Europa League", "Champions Cup", "Liga", "Serie A", "Bundesliga",
        "Conference League", "Coupe de France", "Six Nations", "Challenge Cup", "Ligue 2", "Match amical", "MotoGP", "Euroleague", "Coupe Davis")
    private val ROW_ORDER = listOf("Ligue 1", "Ligue des champions", "Top 14", "Premier League", "NBA", "Formule 1", "Tennis",
        "Europa League", "Nations Championship", "Ligue des nations", "Champions Cup", "Liga", "Serie A", "Bundesliga", "Conference League",
        "Coupe de France", "Ligue 2", "Six Nations", "Challenge Cup", "Match amical")
    fun compRank(c: String?) = COMP_ORDER.indexOf(c).let { if (it < 0) 99 else it }
    /** Rangée d'une compétition (tous les tournois de tennis ensemble). */
    fun rowOf(c: Card): String = if (c.kind == Sport.Kind.TENNIS) "Tennis" else c.comp
    /** Identifiant stable d'une rangée (l'ordre des identifiants = l'ordre à l'écran ; une rangée qui apparaît ne décale pas les autres). */
    fun rowId(name: String): Int = 10 + ROW_ORDER.indexOf(name).let { if (it < 0) 100 + (name.hashCode() and 0xff) else it }
    /** Rangées par sport, dans cet ordre (l'indice sert d'identifiant stable de rangée). */
    val SPORT_ROWS = listOf(Sport.Kind.FOOT, Sport.Kind.RUGBY, Sport.Kind.BASKET, Sport.Kind.MOTOR, Sport.Kind.TENNIS)
    private val ROW_TITLES = mapOf(Sport.Kind.FOOT to "Football", Sport.Kind.RUGBY to "Rugby", Sport.Kind.BASKET to "Basket · NBA",
        Sport.Kind.MOTOR to "Formule 1", Sport.Kind.TENNIS to "Tennis")

    /** Durée prévue par discipline (s), pour savoir si c'est « en direct » quand le calendrier ne le dit pas encore. */
    private fun duration(e: SportEvent) = when (e.kind) {
        Sport.Kind.FOOT -> 115 * 60L; Sport.Kind.RUGBY -> 110 * 60L; Sport.Kind.BASKET -> 150 * 60L
        Sport.Kind.MOTOR -> if (e.title?.contains("Course") == true) 120 * 60L else 75 * 60L
        Sport.Kind.TENNIS -> 12 * 3600L
        else -> 120 * 60L
    }

    fun build(events: List<SportEvent>, byBc: Map<TvRights.Bc, List<LiveGroup>>?, guide: (LiveGroup) -> List<EpgEntry>?,
              nowSec: Long, tomorrowSec: Long, afterSec: Long, eveningLabel: String, filter: String?,
              tv: Xmltv.Index? = null, byName: (String) -> LiveGroup? = { null }): Board {
        val ranks = dayRanks(events)
        val cards = events.asSequence()
            .filter { e -> e.status != "POSTPONED" }
            .filter { e -> !e.finished || e.startSec >= tomorrowSec - 86400 }   // les matchs finis du jour restent (score final, calendrier du jour)
            .filter { e -> e.kind != Sport.Kind.TENNIS || (e.endSec ?: (e.startSec + 7 * 86400)) > nowSec && e.startSec < nowSec + 2 * 86400 }
            .filter { e -> filter == null || e.kind.name == filter }
            .map { e -> card(e, byBc ?: emptyMap(), guide, tv, byName, ranks[e.id] ?: 0).let { if (byBc == null) it.copy(ready = false) else it } }
            .sortedWith(compareBy<Card> { it.start }.thenBy { compRank(it.comp) }.thenBy { it.key })
            .toList()
        val live = cards.filter { it.liveAt(nowSec) }.sortedWith(compareBy<Card> { compRank(it.comp) }.thenBy { it.start }.thenBy { it.key })
        // une rangée par sport : en direct d'abord, puis les matchs à venir dans l'ordre de l'heure
        val rows = ArrayList<Row>()
        for ((i, k) in SPORT_ROWS.withIndex()) {
            val mine = cards.filter { it.kind == k }
            val l = mine.filter { it.liveAt(nowSec) }.sortedWith(compareBy<Card> { compRank(it.comp) }.thenBy { it.start }.thenBy { it.key })
            val next = mine.filter { !it.liveAt(nowSec) && it.start > nowSec && it.start < afterSec + 3 * 3600 }
            val all = (l + next).take(40)
            if (all.isNotEmpty()) rows += Row(i, ROW_TITLES[k] ?: k.label, all)
        }
        fun big(c: Card) = c.kind != Sport.Kind.TENNIS || c.comp != "Tennis"
        // bandeau : le match le plus important (compétition), en cours ou dans les 36 h ; à importance égale, celui en cours,
        // puis celui qu'on peut regarder, puis le plus proche
        val hero = (live.filter { big(it) } + cards.filter { !it.liveAt(nowSec) && it.start > nowSec && it.start < nowSec + 36 * 3600 && it.kind != Sport.Kind.TENNIS })
            .minWithOrNull(compareBy<Card> { compRank(it.comp) }.thenBy { if (it.liveAt(nowSec)) 0 else 1 }.thenBy { if (it.canWatch) 0 else 1 }.thenBy { it.start })
        return Board(hero, rows, cards)
    }

    /** Rang (1, 2, 3…) de chaque match dans sa compétition et sa journée (heure locale), par heure de coup d'envoi. */
    fun dayRanks(events: List<SportEvent>): Map<String, Int> {
        val out = HashMap<String, Int>()
        fun day(sec: Long) = java.util.Calendar.getInstance().apply { timeInMillis = sec * 1000 }.let { it.get(java.util.Calendar.YEAR) * 400 + it.get(java.util.Calendar.DAY_OF_YEAR) }
        events.filter { it.status != "POSTPONED" }.groupBy { it.comp to day(it.startSec) }.values.forEach { l ->
            l.sortedWith(compareBy<SportEvent> { it.startSec }.thenBy { it.id }).forEachIndexed { i, e -> out[e.id] = i + 1 }
        }
        return out
    }

    fun card(e: SportEvent, byBc: Map<TvRights.Bc, List<LiveGroup>>, guide: (LiveGroup) -> List<EpgEntry>?,
             tv: Xmltv.Index? = null, byName: (String) -> LiveGroup? = { null }, dayRank: Int = 0): Card {
        // compétitions de sélections : le diffuseur français n'a que les matchs des Bleus ; les autres, seulement par le guide
        val bleus = e.home == "France" || e.away == "France"
        val right = TvRights.forComp(e.comp)?.takeUnless { !bleus && (e.comp in SportPicks.NATIONS || e.comp == "Match amical" || e.comp.startsWith("Qualifications")) }
        val bcs = right?.bcs.orEmpty()
        val chans = bcs.flatMap { byBc[it].orEmpty() }.distinctBy { it.key }
            .filter { g -> right?.only?.containsMatchIn(TvRights.norm(g.title)) ?: true }
        val hasTeams = e.home.isNotBlank() && e.away.isNotBlank()
        val title = e.title ?: if (hasTeams) "${e.home} – ${e.away}" else e.comp
        // chaîne sûre : la seule possible, sinon celle dont le guide annonce ce match à cette heure
        var sure: LiveGroup? = null; var entry: EpgEntry? = null; var tvName: String? = null
        if (tv != null) {
            val hits = tv.around(e.startSec - 75 * 60, e.startSec + 20 * 60).filter { (_, en) -> matches(e, en, tv.norm[en], tv.versus[en]) }
            if (hits.isNotEmpty()) {
                val mine = hits.mapNotNull { (p, en) -> Xmltv.providerNames(p.ch).firstNotNullOfOrNull { byName(it) }?.let { Triple(it, en, p) } }
                val best = mine.minByOrNull { (g, _, _) -> chans.indexOf(g).let { if (it < 0) 1000 else it } }
                if (best != null) { sure = best.first; entry = best.second; tvName = best.third.ch }
                else tvName = hits.first().first.ch
            }
        }
        // 2) guide du fournisseur
        if (sure == null) for (g in chans) {
            val hit = guide(g)?.firstOrNull { p -> matches(e, p) } ?: continue
            sure = g; entry = hit; break
        }
        if (sure == null && chans.size == 1) sure = chans[0]
        if (sure == null && e.comp == "Liga" && dayRank in 1..5)
            sure = chans.firstOrNull { Regex("^dazn laliga $dayRank$").matches(TvRights.norm(it.title)) }
        if (sure == null && e.comp == "Serie A" && dayRank >= 1)
            sure = chans.firstOrNull { Regex("^dazn $dayRank serie a$").matches(TvRights.norm(it.title)) }
        if (sure == null && e.comp == "Ligue 1") {
            val c = java.util.Calendar.getInstance().apply { timeInMillis = e.startSec * 1000 }
            if (c.get(java.util.Calendar.DAY_OF_WEEK) == java.util.Calendar.SUNDAY && c.get(java.util.Calendar.HOUR_OF_DAY) >= 20)
                sure = chans.firstOrNull { "dimanche soir" in TvRights.norm(it.title) }
        }
        val stop = entry?.stop?.takeIf { it > e.startSec } ?: (e.endSec ?: (e.startSec + duration(e)))
        return Card("ev:${e.id}", e, e.startSec, stop, e.home.takeIf { hasTeams }, e.away.takeIf { hasTeams },
            e.homeCrest, e.awayCrest, title, bcs, chans, sure, entry, tvName)
    }

    /** Une émission du guide correspond-elle à cet événement ? Mêmes équipes (ou la compétition / le Grand Prix) et heure proche. */
    /** [pre] / [vs] : texte normalisé et affiche déjà calculés (guide XML TV), sinon calculés ici. */
    fun matches(e: SportEvent, p: EpgEntry, pre: String? = null, vs: Pair<String, String>? = null): Boolean {
        // l'émission doit couvrir le début du match (avant-match compris) : début au plus 75 min avant, au plus 20 min après
        if (p.start > e.startSec + 20 * 60 || p.start < e.startSec - 75 * 60 || p.stop <= e.startSec) return false
        val t = pre ?: Search.norm(p.title + " " + p.description.take(120))
        if (e.home.isNotBlank() && e.away.isNotBlank()) {
            (vs ?: if (pre == null) Sport.matchup(p.title.substringAfterLast(" | ")) else null)?.let { m -> return SportTeams.sameMatch(e.home, e.away, m) }
            // titre sans affiche « A - B » : les deux équipes citées
            return SportTeams.tokens(e.home).any { it.length >= 4 && it in t } && SportTeams.tokens(e.away).any { it.length >= 4 && it in t }
        }
        return when (e.kind) {
            Sport.Kind.MOTOR -> ("formule 1" in t || "f1" in t.split(' ') || "grand prix" in t)
            Sport.Kind.TENNIS -> "tennis" in t || e.comp.lowercase().let { c -> c.split(' ').any { w -> w.length >= 5 && w in t } }
            else -> false
        }
    }

    /**
     * Chaînes dont le guide est utile : celles des matchs en cours ou qui commencent dans les [hours] heures et dont la
     * chaîne n'est pas encore sûre. Au plus [max] (les plus probables d'abord : chaîne principale du diffuseur).
     */
    fun guideNeeded(cards: List<Card>, nowSec: Long, hours: Int = 3, max: Int = 24): List<LiveGroup> =
        cards.filter { (it.liveAt(nowSec) || it.start in nowSec..(nowSec + hours * 3600)) && it.entry == null && it.channels.size > 1 }
            .sortedBy { compRank(it.comp) }
            .flatMap { it.channels.take(12) }.distinctBy { it.key }.take(max)
}
