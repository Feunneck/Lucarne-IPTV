package io.lucarne.menu

import org.json.JSONArray

/** Une appli du fabricant qu'on sait pouvoir couper. [cocher] : proposée d'office ; sinon au choix. */
class Inutile(val paquet: String, val nom: String, val detail: String, val genre: Genre, val cocher: Boolean, val modeles: Int = 0)
enum class Genre(val code: String, val titre: String) { MESURE("T", "Mesures et télémétrie"), PUB("P", "Pubs et suggestions"), DEMO("D", "Démos de magasin"), SERVICE("S", "Services annexes"), CHOIX("C", "À toi de voir") }

/** Ce que la télé a répondu : ce qui est là, ce qui est déjà coupé, et la mémoire que chacun occupe. Tailles en Mo. */
data class Bilan(val la: List<Inutile>, val coupes: Set<String> = emptySet(), val proteges: Set<String> = emptySet(), val memoire: Map<String, Int> = emptyMap(), val libre: Int = 0, val total: Int = 0,
    val place: Int = 0, val rapide: Boolean = false, val dns: String? = null, val miennes: Set<String> = emptySet(), val retenues: Set<String> = emptySet())

/**
 * Couper, jamais supprimer : « pm disable-user » se défait avec « pm enable ». Rien hors du catalogue ne peut être coupé, et le catalogue ne contient
 * ni l'accueil de Google, ni l'assistant de démarrage : sans eux, des boîtiers ne redémarrent plus.
 */
object Menage {
    /** Le cœur d'Android : sans l'un d'eux, une télé peut ne plus démarrer. */
    private val COEUR = Regex("^(android|com\\.android\\.(shell|phone|systemui|settings|location\\.fused)|com\\.android\\.tv\\.settings|com\\.cltv\\.mal|(com\\.(google\\.)?)?android\\.(permissioncontroller|packageinstaller|ext\\.(services|shared)|modulemetadata|networkstack.*|sdksandbox|webview|overlay\\..*)|com\\.google\\.android\\.overlay\\..*|com\\.android\\.providers\\..*)$")
    private val JAMAIS = Regex("launcherx|tvlauncher$|leanbacklauncher$|haiermatrix|tvhome|setupwraith|tungsten|partnersetup|tvinput|tvcenter|dtv\\.tvx|\\.hdmi|systemui|settings$|inputmethod|packageinstaller|providers\\.(settings|media|contacts|downloads|telephony)|mediashell|android\\.gms|android\\.gsf|android\\.vending|tailscale|lucarne", RegexOption.IGNORE_CASE)
    private val PAQUET = Regex("[A-Za-z]\\w*(\\.\\w+)+")
    private const val FIN = "====="
    const val FILTRE = "dns.adguard-dns.com"

    fun catalogue(t: String): List<Inutile> = JSONArray(t).let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
        .map { o -> Inutile(o.getString("p"), o.getString("n"), o.getString("d"), Genre.entries.first { it.code == o.getString("c") }, o.getInt("o") == 1, o.optInt("v")) }.filter { PAQUET.matches(it.paquet) && !JAMAIS.containsMatchIn(it.paquet) && !COEUR.matches(it.paquet) }
    fun paquets(t: String) = t.lineSequence().mapNotNull { it.trim().removePrefix("package:").takeIf(PAQUET::matches) }.toSet()
    /** « ps » donne la mémoire de chaque processus ; une appli en a parfois plusieurs, « nom:service ». */
    fun memoires(t: String): Map<String, Int> {
        val m = HashMap<String, Int>()
        for (l in t.lineSequence()) { val p = l.trim().split(Regex("\\s+")); val k = p[0].toIntOrNull() ?: continue; val n = p.getOrNull(1)?.substringBefore(':') ?: continue; if ('.' in n) m[n] = (m[n] ?: 0) + k }
        return m.mapValues { it.value / 1024 }
    }
    /** « cname » : l'appli qui a enregistré le Wi-Fi. La couper ferait oublier le réseau ; elle est protégée, comme les « persistantes » qui reviennent toujours. */
    private const val ETAT = "pm list packages -s --user 0; echo $FIN; pm list packages -d --user 0; echo $FIN; ps -A -o RSS,NAME; echo $FIN; cat /proc/meminfo; echo $FIN; settings get global animator_duration_scale; echo $FIN; " +
        "dumpsys wifi | grep -o 'cname=[^ ]*' | sort -u; echo $FIN; df -k /data | tail -1; echo $FIN; settings get global private_dns_mode; settings get global private_dns_specifier; echo $FIN; pm list packages -3 --user 0; echo $FIN; cmd appops query-op --user 0 RUN_ANY_IN_BACKGROUND ignore"
    fun lire(r: List<String>, tous: List<Inutile>, tenaces: Set<String> = emptySet()): Bilan {
        fun bout(i: Int) = r.getOrElse(i) { "" }
        fun mem(k: String) = Regex("$k:\\s+(\\d+)").find(bout(3))?.groupValues?.get(1)?.toIntOrNull()?.div(1024) ?: 0
        val la = paquets(bout(0)); val dns = bout(7).trim().lines()
        return Bilan(tous.filter { it.paquet in la }, paquets(bout(1)), tenaces + Regex("cname=([\\w.]+)").findAll(bout(5)).map { it.groupValues[1] }, memoires(bout(2)), mem("MemAvailable"), mem("MemTotal"),
            bout(6).trim().split(Regex("\\s+")).getOrNull(3)?.toLongOrNull()?.div(1024)?.toInt() ?: 0, bout(4).trim() == "0.5", dns.getOrNull(1)?.trim()?.takeIf { dns[0].trim() == "hostname" && it != "null" }, paquets(bout(8)), paquets(bout(9)))
    }
    fun regarder(a: Adb, tous: List<Inutile>, tenaces: Set<String>? = null): Pair<Bilan, Set<String>> {
        val r = a.faire(ETAT, 40_000).split(FIN).map { it.trim('\n') }
        val fixes = tenaces ?: lire(r, tous).la.chunked(10).flatMap { l -> paquets(a.faire(l.joinToString("; ") { "dumpsys package ${it.paquet} | grep -m1 pkgFlags= | grep -q PERSISTENT && echo ${it.paquet}" }, 40_000)) }.toSet()
        return lire(r, tous, fixes) to fixes
    }

    /**
     * Une par une, avec un filet : avant chaque coupure, la télé se promet de rallumer l'appli dans une minute, sauf si on lui confirme que tout répond encore.
     * Au premier silence on s'arrête, et le filet fait le reste. Rend celles qui sont coupées.
     */
    fun couper(a: Adb, l: List<Inutile>, suivi: (Int, Inutile) -> Unit, fait: (String) -> Unit): List<String> {
        val faites = ArrayList<String>()
        val dort = a.faire("settings get secure screensaver_components")
        if (l.any { dort.startsWith(it.paquet + "/") }) veille(a)   // l'écran de veille actif fait partie du lot
        l.forEachIndexed { i, x ->
            suivi(i, x); val f = "/data/local/tmp/lucarne_${x.paquet}_${System.nanoTime()}"   // un témoin par coupure : recouper la même appli dans la minute ne mélange pas les filets
            a.faire("rm -f $f; setsid sh -c 'sleep 60; [ -f $f ] || pm enable --user 0 ${x.paquet}; rm -f $f' >/dev/null 2>&1 </dev/null &")
            val ok = "new state: disabled" in a.faire("pm disable-user --user 0 ${x.paquet}")
            // Réponse confirmée avant d'ôter le filet ; une coupure enregistrée tout de suite, pour pouvoir la défaire même si la suite échoue.
            if (a.faire("sleep 0.5; echo la") != "la") throw java.io.IOException("la télé ne répond plus")
            a.faire("touch $f"); if (ok) { faites += x.paquet; fait(x.paquet) }
        }
        return faites
    }
    fun remettre(a: Adb, l: Collection<String>, suivi: (Int, String) -> Unit = { _, _ -> }, fait: (String) -> Unit = {}) = l.filter(PAQUET::matches).forEachIndexed { i, p -> suivi(i, p); if ("new state" in a.faire("pm enable --user 0 $p")) fait(p) }

    /** Le bouton Accueil ouvre ce menu : même effet que l'interrupteur des réglages d'accessibilité, sans toucher aux services déjà actifs. */
    fun accueil(a: Adb) {
        val deja = a.faire("settings get secure enabled_accessibility_services").trim().takeIf { it != "null" }.orEmpty().split(":").filter { Regex("[\\w./$]+").matches(it) }
        if (deja.none { it.startsWith("$MOI/") }) a.faire("settings put secure enabled_accessibility_services '${(deja + "$MOI/$MOI.GardeAccueil").joinToString(":")}'; settings put secure accessibility_enabled 1")
    }
    fun veille(a: Adb) = a.faire("settings put secure screensaver_components $MOI/$MOI.Veille; settings put secure screensaver_enabled 1")
    fun animations(a: Adb, rapides: Boolean) = a.faire("for k in window_animation_scale transition_animation_scale animator_duration_scale; do settings put global \$k ${if (rapides) "0.5" else "1.0"}; done")
    fun filtre(a: Adb, actif: Boolean) = a.faire(if (actif) "settings put global private_dns_specifier $FILTRE; settings put global private_dns_mode hostname" else "settings put global private_dns_mode opportunistic; settings delete global private_dns_specifier")
    /** Une appli qu'on garde peut s'arrêter dès qu'elle quitte l'écran : elle s'ouvre toujours, mais ne travaille plus derrière. */
    fun retenir(a: Adb, p: String, oui: Boolean): Boolean { if (!PAQUET.matches(p)) return false; a.faire("cmd appops set --user 0 $p RUN_ANY_IN_BACKGROUND ${if (oui) "ignore" else "allow"}; cmd appops write-settings"); return p in paquets(a.faire("cmd appops query-op --user 0 RUN_ANY_IN_BACKGROUND ignore")) }
    fun coupees(a: Adb) = paquets(a.faire("pm list packages -d --user 0")) to paquets(a.faire("pm list packages -s --user 0"))
    /** Android écrit ses changements avec retard ; redémarrer trop tôt les perd. Une TCL a demandé près de 90 secondes. */
    fun patience(marque: String) = if ("tcl" in marque.lowercase()) 90 else 25
    /** Les fichiers temporaires de toutes les applis. Elles les refont au besoin ; comptes et réglages ne bougent pas. */
    fun caches(a: Adb) = a.faire("pm trim-caches 999G", 90_000)
    private const val MOI = "io.lucarne.menu"
}
