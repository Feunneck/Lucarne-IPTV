package io.lucarne.tv.data

import java.io.File
import java.io.InputStream
import java.util.zip.GZIPInputStream

/**
 * Copie compressée des réponses du serveur (catégories et listes), par compte. Le téléchargement est écrit
 * directement ici (jamais gardé en entier en mémoire), puis lu en flux par [CatalogParser].
 * Au démarrage, le catalogue est relu d'ici en 1 à 2 s, puis rafraîchi en arrière-plan quand il a plus de [MAX_AGE_MS].
 */
class CatalogCache(root: File, account: Account) {
    private val dir = File(root, "catalog/" + Integer.toHexString(account.key.hashCode())).also { it.mkdirs() }

    fun file(part: String) = File(dir, "$part.json.gz")
    /** Fichier de téléchargement en cours ; remplace [file] seulement une fois lu sans erreur ([commit]). */
    fun pending(part: String) = File(dir, "$part.new.gz")

    fun complete(): Boolean = PARTS.all { file(it).exists() }
    /** Regroupements déjà calculés pour cette version du catalogue (voir [GroupCache]). */
    fun groupsFile() = File(dir, "groups.bin")
    /** Le catalogue en binaire compact, plus rapide à relire que le JSON (voir [ItemCache]). */
    fun itemsFile() = File(dir, "items.bin")
    /** Date de la dernière vérification « inchangé » : un fichier à part, pour ne pas toucher aux dates des 6 parties (elles servent d'empreinte à items.bin / groups.bin). */
    private fun verifiedFile() = File(dir, "verified")
    fun ageMs(): Long = System.currentTimeMillis() - maxOf(verifiedFile().lastModified(), PARTS.minOfOrNull { file(it).lastModified() } ?: 0L)

    fun open(f: File): InputStream = GZIPInputStream(f.inputStream().buffered(64 * 1024), 64 * 1024)

    fun commit(sizes: Map<String, Long>) {
        for (p in PARTS) { val n = pending(p); if (n.exists()) n.remplacer(file(p)) }
        File(dir, "sizes").writeText(sizes.entries.joinToString("\n") { "${it.key}=${it.value}" })
    }

    fun discardPending() { PARTS.forEach { pending(it).delete() } }
    /** Le téléchargement reçu est-il identique au catalogue déjà enregistré ? */
    fun pendingSameAsCurrent(): Boolean = PARTS.all { p ->
        val n = pending(p); val f = file(p)
        !n.exists() || (f.exists() && runCatching { digest(open(n)) .contentEquals(digest(open(f))) }.getOrDefault(false))
    }
    /** Empreinte de la dernière vérification légère ; la date du fichier = heure de cette vérification. */
    fun signatureFile() = File(dir, "signature.txt")
    /** Âge de la dernière vérification (légère ou complète). */
    fun checkAgeMs(): Long = System.currentTimeMillis() - maxOf(signatureFile().lastModified(), verifiedFile().lastModified(), PARTS.minOfOrNull { file(it).lastModified() } ?: 0L)
    /** Catalogue vérifié à l'instant (inchangé) : son âge repart de zéro. */
    fun touch() { runCatching { verifiedFile().apply { if (!exists()) createNewFile(); setLastModified(System.currentTimeMillis()) } } }
    private fun digest(i: InputStream): ByteArray = i.use { s ->
        val md = java.security.MessageDigest.getInstance("MD5"); val b = ByteArray(64 * 1024)
        while (true) { val n = s.read(b); if (n < 0) break; md.update(b, 0, n) }
        md.digest()
    }

    /** Taille décompressée de la dernière version (pour estimer la progression du prochain téléchargement). */
    fun size(part: String): Long = runCatching {
        File(dir, "sizes").readLines().firstOrNull { it.startsWith("$part=") }?.substringAfter('=')?.toLong()
    }.getOrNull() ?: 0L

    companion object {
        const val MAX_AGE_MS = 6 * 3600_000L
        /** Vérification légère à chaque ouverture de l'appli, au plus une fois par [REFRESH_MS]. */
        const val REFRESH_MS = 10 * 60_000L
        val PARTS = listOf("live_cat", "live", "vod_cat", "vod", "series_cat", "series")
        val ACTIONS = mapOf(
            "live_cat" to "get_live_categories", "live" to "get_live_streams",
            "vod_cat" to "get_vod_categories", "vod" to "get_vod_streams",
            "series_cat" to "get_series_categories", "series" to "get_series",
        )
        /** Estimation par défaut quand aucune version n'a encore été téléchargée. */
        val DEFAULT_SIZES = mapOf("live_cat" to 5_000L, "live" to 1_800_000L, "vod_cat" to 4_000L, "vod" to 5_300_000L, "series_cat" to 5_000L, "series" to 4_400_000L)
    }
}
