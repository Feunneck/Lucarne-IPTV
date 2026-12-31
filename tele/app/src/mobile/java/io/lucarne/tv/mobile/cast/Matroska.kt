package io.lucarne.tv.mobile.cast

/** Une étendue d'octets du fichier, fin exclue. */
class Zone(@JvmField val a: Long, @JvmField val b: Long) { val n: Int get() = (b - a).toInt() }

/** Lit un MKV sans le charger en mémoire : ses pistes, son index et ses images. Portage de l'appli iPhone. */
class Matroska private constructor(private val s: Source) {
    class Piste {
        var numero = 0; var genre = 0; var codec = ""; var prive = ByteArray(0); var langue = "eng"; var nom = ""
        var defaut = true; var force = false; var lisible = true
        var largeur = 0; var hauteur = 0; var frequence = 8000.0; var canaux = 1
        /** Durée d'une image en nanosecondes, si le fichier la donne. */
        var duree = 0L
        /** Octets communs retirés de chaque image par certains outils, à remettre devant. */
        var entete = ByteArray(0)
    }
    class Bloc(val piste: Int, val temps: Long, val cle: Boolean, val images: List<Zone>, val duree: Long?)
    class Repere(val temps: Long, val groupe: Long)
    private class Element(val id: Long, val corps: Long, val fin: Long, val inconnue: Boolean)

    val taille = s.taille
    val distant: Flot? get() = s as? Flot
    /** Nanosecondes par unité de temps du fichier. */
    var echelle = 1_000_000L; private set
    var duree = 0.0; private set
    val pistes = ArrayList<Piste>()
    /** Images complètes de la vidéo : instant et position de leur groupe. */
    var reperes: List<Repere> = emptyList(); private set
    private val lus = ArrayList<Repere>(); private var debut = 0L; private var index = 0L; private var premierGroupe = 0L

    val video get() = pistes.firstOrNull { it.genre == 1 && it.lisible }
    val sons get() = pistes.filter { it.genre == 2 && it.lisible }
    val textes get() = pistes.filter { it.genre == 17 && it.lisible && it.codec.startsWith("S_TEXT/") }
    fun secondes(t: Long): Double = t.toDouble() * echelle / 1e9
    private fun plausible(t: Long) = kotlin.math.abs(secondes(t)) < MAXIMUM
    val perdu get() = s.perdu
    fun recommencer() = s.recommencer()
    fun viser(i: Long) { if (i in 0 until taille) s.viser(i) }
    fun fermer() = s.fermer()

    // ---- octets ----
    private val fenetre = ByteArray(64 * 1024); private var fa = 0L; private var fn = 0
    private fun octet(i: Long): Int {
        if (i < 0 || i >= taille) return 0
        if (i < fa || i >= fa + fn) { val n = minOf(fenetre.size.toLong(), taille - i).toInt(); val k = if (s is Flot) minOf(n, 8192) else n; if (!s.lire(i, fenetre, 0, k)) { fn = 0; return 0 }; fa = i; fn = k }
        return fenetre[(i - fa).toInt()].toInt() and 255
    }
    private fun entier(i: Long, n: Int): Long { var v = 0L; for (k in 0 until minOf(n, 8)) v = (v shl 8) or octet(i + k).toLong(); return v }
    private fun reel(i: Long, n: Int): Double = when (n) { 4 -> Float.fromBits(entier(i, 4).toInt()).toDouble(); 8 -> Double.fromBits(entier(i, 8)); else -> 0.0 }
    fun octets(z: Zone): ByteArray { if (z.a < 0 || z.b > taille || z.b < z.a || z.b - z.a > 64L shl 20) return ByteArray(0); val b = ByteArray(z.n); return if (s.lire(z.a, b, 0, b.size)) b else ByteArray(0) }
    /** Copie une image dans [b] à partir de [off]. */
    fun copier(z: Zone, b: ByteArray, off: Int): Boolean = s.lire(z.a, b, off, z.n)
    private fun texte(e: Element) = octets(Zone(e.corps, minOf(e.fin, e.corps + 4096))).let { b -> val n = b.indexOfFirst { it == 0.toByte() }; String(b, 0, if (n < 0) b.size else n, Charsets.UTF_8) }

    private var longueur = 0
    /** Nombre à longueur variable, dont la taille va dans [longueur] ; -1 : longueur inconnue ; -2 : illisible. */
    private fun nombre(i: Long, brut: Boolean = false): Long {
        val o = octet(i); if (i >= taille || o == 0) return -2
        val n = Integer.numberOfLeadingZeros(o) - 24 + 1; if (i + n > taille || brut && n > 4) return -2
        longueur = n; val v = entier(i, n); if (brut) return v
        val masque = if (n == 8) (1L shl 56) - 1 else (1L shl (7 * n)) - 1
        return if (v and masque == masque) -1 else v and masque
    }
    private fun element(i: Long, limite: Long): Element? {
        if (i >= limite) return null
        val id = nombre(i, true); if (id < 0) return null; val a = longueur
        val l = nombre(i + a); if (l == -2L) return null; val c = i + a + longueur
        if (c > limite) return null
        return Element(id, c, if (l < 0 || l > limite - c) limite else c + l, l < 0)
    }
    private inline fun enfants(a: Long, b: Long, f: (Element) -> Unit) { var i = a; while (true) { val e = element(i, b) ?: return; f(e); if (e.fin <= i) return; i = e.fin } }
    private fun valeur(e: Element) = entier(e.corps, (e.fin - e.corps).coerceIn(0, 8).toInt())

    // ---- en-tête ----
    private fun ouvrir(): Boolean {
        if (entier(0, 4) != 0x1A45DFA3L) return false
        val t = element(0, taille) ?: return false; val seg = element(t.fin, taille) ?: return false; if (seg.id != 0x18538067L) return false
        debut = seg.corps; var i = seg.corps
        while (true) { val e = element(i, taille) ?: return false; if (e.id == GROUPE) break; lire(e); if (e.fin <= i) return false; i = e.fin }
        premierGroupe = i
        if (lus.isEmpty() && index > 0) element(debut + index, taille)?.takeIf { it.id == 0x1C53BB6BL }?.let(::lireIndex)
        reperes = lus.sortedBy { it.temps }
        return pistes.isNotEmpty() && !s.perdu
    }
    private fun lire(e: Element) { when (e.id) {
        0x114D9B74L -> enfants(e.corps, e.fin) { x -> var id = 0L; var place = 0L; enfants(x.corps, x.fin) { y -> if (y.id == 0x53ABL) id = valeur(y) else if (y.id == 0x53ACL) place = valeur(y) }; if (id == 0x1C53BB6BL && place > 0 && place < taille - debut) index = place }
        0x1549A966L -> { var d = 0.0; enfants(e.corps, e.fin) { x -> if (x.id == 0x2AD7B1L) echelle = maxOf(1, valeur(x)) else if (x.id == 0x4489L) d = reel(x.corps, (x.fin - x.corps).toInt()) }; duree = d * echelle / 1e9; if (!duree.isFinite() || duree < 0 || duree > MAXIMUM) duree = 0.0 }
        0x1654AE6BL -> enfants(e.corps, e.fin) { x -> if (x.id == 0xAEL) pistes.add(piste(x)) }
        0x1C53BB6BL -> lireIndex(e)
    } }
    private fun piste(e: Element): Piste {
        val p = Piste()
        enfants(e.corps, e.fin) { x -> when (x.id) {
            0xD7L -> p.numero = valeur(x).toInt(); 0x83L -> p.genre = valeur(x).toInt(); 0x86L -> p.codec = texte(x); 0x63A2L -> p.prive = octets(Zone(x.corps, x.fin))
            0x22B59CL -> p.langue = texte(x); 0x536EL -> p.nom = texte(x); 0x88L -> p.defaut = valeur(x) != 0L; 0x55AAL -> p.force = valeur(x) != 0L; 0x23E383L -> p.duree = valeur(x)
            0xE0L -> enfants(x.corps, x.fin) { v -> if (v.id == 0xB0L) p.largeur = valeur(v).toInt() else if (v.id == 0xBAL) p.hauteur = valeur(v).toInt() }
            0xE1L -> enfants(x.corps, x.fin) { v -> if (v.id == 0xB5L) p.frequence = reel(v.corps, (v.fin - v.corps).toInt()) else if (v.id == 0x9FL) p.canaux = valeur(v).toInt() }
            0x6D80L -> enfants(x.corps, x.fin) { c -> enfants(c.corps, c.fin) { y ->
                // Chiffré ou compressé autrement : hors de portée ici.
                if (y.id == 0x5035L) p.lisible = false
                if (y.id == 0x5034L) { var m = 0L; var r = ByteArray(0); enfants(y.corps, y.fin) { z -> if (z.id == 0x4254L) m = valeur(z) else if (z.id == 0x4255L) r = octets(Zone(z.corps, z.fin)) }; if (m == 3L) p.entete = r else p.lisible = false }
            } }
        } }
        p.canaux = p.canaux.coerceIn(1, 8); p.largeur = p.largeur.coerceIn(0, 16_384); p.hauteur = p.hauteur.coerceIn(0, 16_384); p.duree = p.duree.coerceIn(0, 1_000_000_000)
        if (p.genre == 2 && p.frequence !in 8000.0..192_000.0) p.lisible = false
        return p
    }
    private fun lireIndex(e: Element) {
        val v = video?.numero
        enfants(e.corps, e.fin) { c ->
            var t = -1L; var place = -1L
            enfants(c.corps, c.fin) { x -> if (x.id == 0xB3L) t = valeur(x) else if (x.id == 0xB7L) { var n = 0; var g = -1L; enfants(x.corps, x.fin) { y -> if (y.id == 0xF7L) n = valeur(y).toInt() else if (y.id == 0xF1L) g = valeur(y) }; if (place < 0 && (v == null || n == v)) place = g } }
            if (t >= 0 && plausible(t) && place >= 0 && place < taille - debut) lus.add(Repere(t, debut + place))
        }
    }
    /** Un fichier sans index se parcourt une fois en entier ; à distance, ce serait le télécharger. */
    fun indexer() {
        val v = video?.numero ?: return; if (s is Flot || reperes.size >= 2) return
        val l = ArrayList<Repere>(); parcourir(premierGroupe) { b, g -> if (b.piste == v && b.cle) l.add(Repere(b.temps, g)); true }; reperes = l.sortedBy { it.temps }
    }

    // ---- images ----
    /** Rend les blocs dans l'ordre du fichier, à partir d'un groupe, jusqu'à ce que [f] rende faux. */
    fun parcourir(depuis: Long, f: (Bloc, Long) -> Boolean) {
        var i = depuis; var suite = true
        while (suite) {
            val g = element(i, taille) ?: return
            if (g.id != GROUPE) { if (g.fin <= i) return; i = g.fin; continue }
            var t = 0L; var j = g.corps
            while (suite) {
                val e = element(j, g.fin) ?: break
                if (g.inconnue && (e.id == GROUPE || e.id == 0x1C53BB6BL || e.id == 0x1254C367L)) break
                when (e.id) {
                    0xE7L -> t = valeur(e)
                    0xA3L -> bloc(e.corps, e.fin, t, null, null)?.let { suite = f(it, i) }
                    0xA0L -> { var c: Element? = null; var cle = true; var d: Long? = null; enfants(e.corps, e.fin) { x -> if (x.id == 0xA1L) c = x else if (x.id == 0xFBL) cle = false else if (x.id == 0x9BL) d = valeur(x) }; c?.let { x -> bloc(x.corps, x.fin, t, cle, d)?.let { suite = f(it, i) } } }
                }
                if (e.fin <= j) return; j = e.fin
            }
            i = if (g.inconnue) j else g.fin
            if (i <= depuis && !suite) return
        }
    }
    private fun bloc(a: Long, b: Long, t: Long, cle: Boolean?, d: Long?): Bloc? {
        val n = nombre(a); if (n < 0) return null; val l = longueur; if (a + l + 3 > b) return null
        val ecart = entier(a + l, 2).toShort().toLong(); val marques = octet(a + l + 2); var i = a + l + 3
        val images = ArrayList<Zone>(1); val groupage = marques shr 1 and 3
        if (groupage == 0) images.add(Zone(i, b)) else {
            // Plusieurs images dans un bloc : leurs tailles sont écrites devant, de trois façons possibles.
            val c = octet(i) + 1; i++; if (i > b) return null
            val tailles = ArrayList<Long>()
            when (groupage) {
                2 -> repeat(c) { tailles.add((b - i) / c) }
                1 -> repeat(c - 1) { var s = 0L; while (i < b && octet(i) == 255) { s += 255; i++ }; s += octet(i); i++; tailles.add(s) }
                else -> if (c > 1) { val s = nombre(i); if (s < 0) return null; i += longueur; tailles.add(s); repeat(c - 2) { val v = nombre(i); if (v < 0) return null; val k = longueur; i += k; tailles.add(tailles.last() + v - ((1L shl (7 * k - 1)) - 1)) } }
            }
            if (groupage != 2) tailles.add(b - i - tailles.sum())
            for (s in tailles) { if (s < 0 || s > b - i) return null; images.add(Zone(i, i + s)); i += s }
        }
        if (!plausible(t + ecart)) return null
        return Bloc(n.toInt(), t + ecart, cle ?: (marques and 0x80 != 0), images, d?.takeIf(::plausible))
    }
    companion object {
        private const val GROUPE = 0x1F43B675L; private const val MAXIMUM = 600_000.0
        fun ouvrir(s: Source): Matroska? { if (s.taille <= 64) return null; val m = Matroska(s); return if (runCatching { m.ouvrir() }.getOrDefault(false)) m else null }
    }
}
