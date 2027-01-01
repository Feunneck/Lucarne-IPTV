package io.lucarne.tv.data

import android.content.Context
import java.io.File
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Mots de passe et clés : AES-GCM avec une clé que Windows protège pour cette session (DPAPI). Copié ailleurs, le fichier ne s'ouvre pas. */
object Secret {
    private const val PREFIX = "enc1:"
    lateinit var dossier: File
    private val windows = System.getProperty("os.name").startsWith("Windows")
    private val cle: SecretKeySpec by lazy { synchronized(this) {
        val f = File(dossier, "cle.bin"); val k = runCatching { f.readBytes().let { if (windows) com.sun.jna.platform.win32.Crypt32Util.cryptUnprotectData(it) else it } }.getOrNull()?.takeIf { it.size == 32 }
        SecretKeySpec(k ?: ByteArray(32).also { SecureRandom().nextBytes(it); dossier.mkdirs(); f.writeBytes(if (windows) com.sun.jna.platform.win32.Crypt32Util.cryptProtectData(it) else it) }, "AES") } }
    fun isSealed(v: String?) = v?.startsWith(PREFIX) == true
    fun seal(plain: String): String { if (plain.isEmpty() || isSealed(plain)) return plain
        val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.ENCRYPT_MODE, cle); return PREFIX + java.util.Base64.getEncoder().encodeToString(c.iv + c.doFinal(plain.toByteArray())) }
    fun open(stored: String?): String? { if (stored == null || !isSealed(stored)) return stored
        return runCatching { val r = java.util.Base64.getDecoder().decode(stored.removePrefix(PREFIX)); val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.DECRYPT_MODE, cle, GCMParameterSpec(128, r, 0, 12)); String(c.doFinal(r, 12, r.size - 12)) }.getOrNull() }
}

/** Un ordinateur a de la mémoire : les réserves sont larges. */
class Profil(val images: Int, val imagesDisque: Int, val sobre: Boolean = false)
object Boitier { val profil = Profil(images = 320, imagesDisque = 1000); val av1 = true; val conseillee = "windows" }

object QualityOrder {
    const val AUTO = 0; const val FHD = 1; const val UHD = 2; const val ECO = 3
    private fun sp(ctx: Context) = ctx.getSharedPreferences("lecture", Context.MODE_PRIVATE)
    fun mode(ctx: Context): Int = sp(ctx).getInt("ordre_qualite", AUTO)
    fun setMode(ctx: Context, m: Int) { sp(ctx).edit().putInt("ordre_qualite", m).apply(); apply(ctx) }
    fun display4k(ctx: Context): Boolean = runCatching { java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices.any { maxOf(it.displayMode.width, it.displayMode.height) >= 3840 } }.getOrDefault(false)
    fun prefer4k(mode: Int, screen4k: Boolean): Boolean = when (mode) { UHD -> true; FHD, ECO -> false; else -> screen4k }
    fun apply(ctx: Context) { Grouping.prefer4k = prefer4k(mode(ctx), display4k(ctx)); Grouping.eco = mode(ctx) == ECO; Grouping.av1 = true }
}

/** « Continuer à regarder » et les widgets n'existent que sur Google TV. */
object WatchNext { fun sync(ctx: Context, l: List<ContinueEntry>) {} }
object HomeProvider { fun invalidate() {} }

/** Les rappels sonnent tant que Lucarne est ouvert, même réduit près de l'horloge. */
object ReminderAlarms {
    const val LEAD_SEC = 120L
    private val fil = java.util.concurrent.Executors.newSingleThreadScheduledExecutor { Thread(it, "rappels").apply { isDaemon = true } }
    private val poses = HashMap<String, java.util.concurrent.ScheduledFuture<*>>()
    var sonner: (Reminder) -> Unit = {}
    fun schedule(ctx: Context, r: Reminder, fresh: Boolean = false) { val now = System.currentTimeMillis(); if (r.start * 1000 <= now) return; val due = (r.start - LEAD_SEC) * 1000; if (due <= now && !fresh) return
        synchronized(poses) { poses.remove(r.key)?.cancel(false); poses[r.key] = fil.schedule({ sonner(r) }, maxOf(due - now, 1_000), java.util.concurrent.TimeUnit.MILLISECONDS) } }
    fun cancel(ctx: Context, r: Reminder) { synchronized(poses) { poses.remove(r.key) }?.cancel(false) }
    fun rescheduleAll(ctx: Context, l: List<Reminder>) = l.forEach { schedule(ctx, it) }
}

/** Une copie des préférences par jour, sept au plus : un fichier abîmé se répare tout seul au démarrage. */
class PrefsBackup(private val ctx: Context, private val prefs: Prefs) {
    private val d = File(ctx.filesDir, "sauvegardes").apply { mkdirs() }
    fun list(): List<File> = d.listFiles { f -> f.name.startsWith("prefs-") }.orEmpty().sortedByDescending { it.name }
    suspend fun saveNow(): Boolean { if (prefs.inDemo() || !PrefsCodec.hasUserData(prefs.exportValues())) return false; return runCatching { val t = File(d, "ecrit.tmp"); t.writeText(prefs.exporter()); java.nio.file.Files.move(t.toPath(), File(d, "prefs-${java.time.LocalDate.now()}.json").toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING); list().drop(7).forEach { it.delete() }; true }.getOrDefault(false) }
    suspend fun exporter(f: File): Boolean = runCatching { f.writeText(prefs.exporter()); true }.getOrDefault(false)
    suspend fun importer(f: File): Boolean = f.length() in 2..20_000_000 && runCatching { prefs.importer(f.readText()) }.getOrDefault(false)
    suspend fun restoreLatest(): Boolean { for (f in list()) if (importer(f)) return true; return false }
    suspend fun atStartup(): String? { if (prefs.inDemo()) return null; prefs.separerComptes()
        if (Prefs.wasCorrupted) for (f in list()) if (runCatching { prefs.importer(f.readText()) }.getOrDefault(false)) return "Préférences restaurées de la copie du ${f.name.removePrefix("prefs-").removeSuffix(".json")}"
        saveNow(); return null }
}
