package io.lucarne.tv.data

import java.io.File

/**
 * Favoris, reprises, « vus », rappels et catégories masquées vont avec le fournisseur : chez un autre, les mêmes numéros
 * désignent d'autres chaînes et d'autres films. En changeant de profil, ceux du profil quitté sont rangés, ceux de l'autre reviennent.
 */
object ParCompte {
    /** À qui sont les données en place : empreintes du serveur et du nom, jamais mêlées aux réglages ([PrefsCodec.EXCLUDED]). */
    const val MARQUE = "donnees_de"
    const val MASQUEES = "hidden_cats"
    private val AUTRES = setOf("recent_live", "last_live", "last_live_name", "last_live_icon")
    fun estLie(k: String) = k in AUTRES || PrefsCodec.isUserData(k) && !k.startsWith("q:")   // qualité retenue : par titre, donc valable partout

    /** [personne] : le profil de qui regarde ; vide pour le principal, dont les données gardent leur nom d'avant la 3.0. */
    fun marque(a: Account, personne: String = "") = PhoneProtocol.hash(a.base.lowercase()).take(16) + (if (personne.isEmpty()) "" else "~$personne") + "." + PhoneProtocol.hash(a.user).take(16)
    /** Le compte seul, sans la personne : les téléchargements sont à tout le foyer. */
    fun sansPersonne(marque: String) = marque.substringBefore('.').substringBefore('~') + "." + marque.substringAfter('.')
    fun personne(marque: String) = service(marque).substringAfter('~', "")
    /** La partie « serveur » : deux profils du même fournisseur ont les mêmes numéros, donc les mêmes données. */
    fun service(marque: String) = marque.substringBefore('.')
    fun memeService(a: String, b: String) = service(a) == service(b)
    fun memeNom(a: String, b: String) = a.substringAfter('.') == b.substringAfter('.')

    fun fichier(dossier: File, marque: String) = File(dossier, "compte-${service(marque)}.json")
    fun ranger(dossier: File, marque: String, v: Map<String, Any>) {
        val f = fichier(dossier, marque); val neuf = File(dossier, f.name + ".neuf")
        neuf.writeText(PrefsCodec.encode(v.filterKeys(::estLie)))
        if (!neuf.remplacer(f)) { f.writeText(neuf.readText()); neuf.delete() }
    }
    fun retrouver(dossier: File, marque: String): Map<String, Any> =
        runCatching { PrefsCodec.decode(fichier(dossier, marque).readText()) }.getOrNull().orEmpty().filterKeys(::estLie)

    /** Les autres profils rangés ici, par serveur (sauvegarde complète). */
    fun autres(dossier: File, sauf: String?): Map<String, Map<String, Any>> =
        dossier.listFiles { f -> f.name.startsWith("compte-") && f.name.endsWith(".json") }.orEmpty().map { it.name.removePrefix("compte-").removeSuffix(".json") }
            .filter { sauf == null || it != service(sauf) }.associateWith { retrouver(dossier, it) }.filterValues { it.isNotEmpty() }

    /**
     * Première fois : jusqu'ici tout était mélangé. Chaque profil garde une copie de l'ensemble (rien ne se perd), sauf ce qui ferait
     * du tort ailleurs : les catégories masquées restent au plus ancien, les rappels et la dernière chaîne à celui en service.
     * Renvoie faux si [actif] doit perdre les catégories masquées.
     */
    fun separer(dossier: File, actif: Account, tous: List<Account>, v: Map<String, Any>): Boolean {
        val ici = marque(actif); val ancien = tous.firstOrNull()?.let(::marque) ?: ici
        val commun = v - AUTRES - ReminderCodec.KEY
        for (m in tous.map(::marque).filter { !memeService(it, ici) }.distinctBy(::service))
            ranger(dossier, m, if (memeService(m, ancien)) commun else commun - MASQUEES)
        return memeService(ici, ancien)
    }
}
