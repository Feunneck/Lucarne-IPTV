package io.lucarne.tv.lecture

import com.sun.jna.*
import com.sun.jna.ptr.LongByReference
import java.io.File
import kotlin.concurrent.thread

/** Les quelques fonctions de libmpv dont Lucarne se sert. */
private interface Lib : Library {
    fun mpv_create(): Pointer?; fun mpv_initialize(h: Pointer): Int; fun mpv_terminate_destroy(h: Pointer); fun mpv_set_option(h: Pointer, n: String, f: Int, d: LongByReference): Int; fun mpv_set_option_string(h: Pointer, n: String, v: String): Int
    fun mpv_set_property_string(h: Pointer, n: String, v: String): Int; fun mpv_get_property_string(h: Pointer, n: String): Pointer?; fun mpv_free(p: Pointer)
    fun mpv_command(h: Pointer, a: Array<String?>): Int; fun mpv_wait_event(h: Pointer, t: Double): Pointer; fun mpv_error_string(e: Int): String
}

/** Une image mpv dans la fenêtre de numéro [fenetre] ; 0 : sans image (essais). */
class Mpv(fenetre: Long, cache: File, reglages: Map<String, String> = emptyMap(), private val evenement: (Evenement) -> Unit) {
    sealed class Evenement { object Charge : Evenement(); object Image : Evenement(); class Fin(val erreur: String?) : Evenement() }
    private val h: Pointer = lib.mpv_create() ?: error("mpv ne démarre pas")
    @Volatile private var ferme = false
    private val fil: Thread

    init {
        // mpv lit les nombres avec un point, quelle que soit la langue de Windows
        if (!Platform.isWindows()) runCatching { NativeLibrary.getInstance("c").getFunction("setlocale").invokePointer(arrayOf(1, "C")) }
        if (fenetre != 0L) lib.mpv_set_option(h, "wid", 4, LongByReference(fenetre))
        val base = linkedMapOf("vo" to if (fenetre == 0L) "null" else if (Platform.isWindows()) "gpu-next,gpu" else "x11", "hwdec" to "auto-safe", "idle" to "yes", "keep-open" to "no", "force-window" to if (fenetre == 0L) "no" else "yes",
            "osc" to "no", "osd-level" to "0", "input-default-bindings" to "no", "input-vo-keyboard" to "no", "input-cursor" to "no", "cursor-autohide" to "no", "config" to "no", "load-scripts" to "no", "ytdl" to "no", "terminal" to "no",
            "sid" to "no", "sub-auto" to "no", "sub-font" to "Segoe UI", "sub-font-size" to "42", "audio-display" to "no", "volume-max" to "100", "audio-client-name" to "Lucarne", "audio-fallback-to-null" to "yes", "network-timeout" to "15", "target-colorspace-hint" to "auto",
            // la mémoire du direct : sur le disque, pour mettre en pause et revenir en arrière
            "cache" to "yes", "cache-on-disk" to "yes", "demuxer-cache-dir" to cache.apply { mkdirs() }.path, "demuxer-max-bytes" to "400MiB", "demuxer-max-back-bytes" to "3GiB", "demuxer-readahead-secs" to "60", "cache-pause-initial" to "no")
        if (Platform.isWindows()) { base["gpu-context"] = "d3d11"; base["gpu-api"] = "d3d11" }
        for ((k, v) in base + reglages) lib.mpv_set_option_string(h, k, v)
        check(lib.mpv_initialize(h) >= 0) { "mpv ne démarre pas" }
        fil = thread(name = "mpv", isDaemon = true) { while (!ferme) { val e = lib.mpv_wait_event(h, 0.5); when (e.getInt(0)) { 1 -> return@thread
            7 -> e.getPointer(16)?.let { d -> val r = d.getInt(0); if (r == 0 || r == 4) evenement(Evenement.Fin(if (r == 4) lib.mpv_error_string(d.getInt(4)) else null)) }
            8 -> evenement(Evenement.Charge); 21 -> evenement(Evenement.Image) } } }
    }
    // personne ne parle à mpv pendant qu'il se ferme
    private val porte = java.util.concurrent.locks.ReentrantReadWriteLock()
    private inline fun <T> dedans(sinon: T, f: () -> T): T { val r = porte.readLock(); r.lock(); try { return if (ferme) sinon else f() } finally { r.unlock() } }
    fun lire(n: String): String? = dedans(null) { lib.mpv_get_property_string(h, n)?.let { p -> val s = p.getString(0, "UTF-8"); lib.mpv_free(p); s } }
    fun nombre(n: String): Double? = lire(n)?.toDoubleOrNull()
    fun oui(n: String) = lire(n) == "yes"
    fun poser(n: String, v: String): Boolean = dedans(false) { lib.mpv_set_property_string(h, n, v) >= 0 }
    fun faire(vararg a: String): Boolean = dedans(false) { lib.mpv_command(h, arrayOf(*a, null)) >= 0 }
    fun fermer() { if (ferme) return; ferme = true; if (Thread.currentThread() !== fil) fil.join(1500); porte.writeLock().lock(); try { lib.mpv_terminate_destroy(h) } finally { porte.writeLock().unlock() } }

    companion object {
        private val lib: Lib by lazy {
            System.getProperty("compose.application.resources.dir")?.let { NativeLibrary.addSearchPath("libmpv-2", it) }; System.getenv("MPV")?.let { NativeLibrary.addSearchPath("libmpv-2", it) }
            Native.load(if (Platform.isWindows()) "libmpv-2" else "mpv", Lib::class.java, mapOf(Library.OPTION_STRING_ENCODING to "UTF-8"))
        }
        val present: Boolean by lazy { runCatching { lib }.isSuccess }
    }
}
