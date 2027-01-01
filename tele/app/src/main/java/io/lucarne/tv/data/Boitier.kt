package io.lucarne.tv.data

import android.app.ActivityManager
import android.content.Context
import android.media.MediaCodecList
import android.os.Build
import io.lucarne.tv.BuildConfig

/**
 * Ce que l'appli s'autorise sur chaque boîtier. Les images décodées et la réserve de vidéo prennent de la vraie mémoire :
 * sur 2 Go, trop en garder fait fermer l'appli par Android dès qu'on en sort.
 */
class Profil(
    val images: Int,            // affiches gardées en mémoire, en Mo
    val imagesDisque: Int,      // et sur le stockage
    val tampon: Int,            // vidéo d'avance, en Mo
    val tamponMs: Int,          // et en durée
    val recul: Int,             // film déjà vu gardé pour « 10 s en arrière », en ms
    val differe: Int,           // pause du direct, en Mo au plus
    val onglets: Int,           // onglets gardés prêts en coulisse
    val halo: Boolean,          // le halo change de couleur en fondu (demande une bonne puce graphique)
    val sobre: Boolean = false, // petit processeur : pas de fondu entre écrans, affiches posées d'un coup, travaux de fond retardés
)

object Boitier {
    /** SHIELD tube : 2 Go de mémoire, 8 Go de stockage, mais la puce graphique la plus solide. */
    private val SHIELD = Profil(images = 72, imagesDisque = 200, tampon = 80, tamponMs = 40_000, recul = 8_000, differe = 1200, onglets = 2, halo = true)
    /** Google TV Streamer 4K : 4 Go et 32 Go, puce graphique modeste. La réserve tient environ 13 s d'avance d'un film 4K à 60 Mb/s. */
    private val GOOGLE_TV = Profil(images = 150, imagesDisque = 500, tampon = 128, tamponMs = 60_000, recul = 12_000, differe = 4000, onglets = 4, halo = false)
    /** Google TV de 2 Go (Chromecast 4K, Freebox Pop…) : la mémoire d'une SHIELD, sans sa puce. */
    private val GOOGLE_TV_2GO = Profil(images = 72, imagesDisque = 200, tampon = 56, tamponMs = 40_000, recul = 10_000, differe = 1200, onglets = 3, halo = false, sobre = true)
    /** Freebox Pop : quatre petits cœurs et 2 Go. Moins d'onglets gardés qu'ailleurs : la mémoire va aux affiches et à la vidéo. */
    private val FREEBOX_POP = Profil(images = 64, imagesDisque = 300, tampon = 56, tamponMs = 45_000, recul = 8_000, differe = 1800, onglets = 2, halo = false, sobre = true)
    /** Téléphone ou pliant récent : beaucoup de mémoire, écran très fin. */
    private val TELEPHONE = Profil(images = 220, imagesDisque = 600, tampon = 128, tamponMs = 60_000, recul = 12_000, differe = 2000, onglets = 4, halo = true)
    /** SHIELD Pro : 3 Go et 16 Go. */
    private val SHIELD_PRO = Profil(images = 110, imagesDisque = 400, tampon = 96, tamponMs = 50_000, recul = 12_000, differe = 2500, onglets = 4, halo = true)

    /** [memoire] : mémoire totale en Mo, comme Android l'annonce (toujours un peu moins que sur la boîte). [tas] : ce que l'appli peut occuper. */
    fun choisir(version: String, memoire: Long, tas: Long, nvidia: Boolean = version == "shield"): Profil {
        // une version SHIELD posée sur un autre boîtier garde les réglages de ce boîtier
        val p = if (version == "mobile") TELEPHONE else if (version == "freebox" && memoire <= 2900) FREEBOX_POP else if (version == "shield" && nvidia) (if (memoire > 2300) SHIELD_PRO else SHIELD) else if (memoire > 2900) GOOGLE_TV else GOOGLE_TV_2GO
        // La réserve de vidéo vit dans le tas de l'appli : jamais plus d'un quart.
        val t = minOf(p.tampon.toLong(), maxOf(24L, tas / 4)).toInt()
        return if (t == p.tampon) p else Profil(p.images, p.imagesDisque, t, p.tamponMs, p.recul, p.differe, p.onglets, p.halo, p.sobre)
    }

    /** Le recul est pris sur la réserve : en 4K, 4 s suffisent, sinon il ne resterait presque plus d'avance. */
    fun recul(film: String?): Int = if (film != null && Grouping.weight(film, null) == 4) minOf(4_000, profil.recul) else profil.recul

    @Volatile var profil: Profil = choisir(BuildConfig.DEVICE, 2000, 512); private set

    fun init(ctx: Context) {
        val m = runCatching { ActivityManager.MemoryInfo().also { ctx.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }.totalMem shr 20 }.getOrDefault(2000L)
        profil = choisir(BuildConfig.DEVICE, m, Runtime.getRuntime().maxMemory() shr 20, version(Build.MANUFACTURER) == "shield")
    }

    /** La version faite pour cet appareil, quelle que soit celle installée. */
    fun version(fabricant: String?, reste: String = ""): String = if (fabricant.orEmpty().equals("NVIDIA", ignoreCase = true)) "shield"
        else if (listOf(fabricant.orEmpty(), reste).any { "freebox" in it.lowercase() || "nicepool" in it.lowercase() || "fbx8" in it.lowercase() }) "freebox" else "googletv"
    /** Le téléphone garde la sienne ; la version Freebox aussi, posée à la main sur un boîtier que l'on n'a pas su reconnaître. */
    val conseillee: String get() = if (BuildConfig.DEVICE == "mobile") "mobile"
        else version(Build.MANUFACTURER, "${Build.BRAND} ${Build.MODEL} ${Build.DEVICE}").let { if (it == "googletv" && BuildConfig.DEVICE == "freebox") "freebox" else it }
    fun nom(version: String): String = when (version) { "shield" -> "SHIELD"; "freebox" -> "Freebox Pop"; "mobile" -> "Fold"; else -> "Google TV" }

    /** L'appareil lit-il l'AV1 avec sa puce ? Pas les SHIELD : au processeur, un film en 4K saccade. */
    val av1: Boolean by lazy {
        BuildConfig.DEVICE != "shield" && runCatching {
            MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { c ->
                !c.isEncoder && c.supportedTypes.any { it.equals("video/av01", true) } && (if (Build.VERSION.SDK_INT >= 29) c.isHardwareAccelerated else !c.name.startsWith("c2.android") && !c.name.startsWith("OMX.google"))
            }
        }.getOrDefault(true)
    }

    // ---- Son : décodé par l'appli (marche partout) ou envoyé tel quel à la barre de son ou à l'ampli ----
    private fun sp(ctx: Context) = ctx.getSharedPreferences("lecture", Context.MODE_PRIVATE)
    fun sonDirect(ctx: Context): Boolean = sp(ctx).getBoolean("son_direct", false)
    fun setSonDirect(ctx: Context, on: Boolean) = sp(ctx).edit().putBoolean("son_direct", on).apply()
}
