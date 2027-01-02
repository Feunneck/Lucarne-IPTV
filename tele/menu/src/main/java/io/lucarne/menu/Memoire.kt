package io.lucarne.menu

import android.content.Context

/** Réglages du menu. Le jeton Twitch reste ici, dans l'espace privé de l'appli. */
class Memoire(ctx: Context) {
    private val sp = ctx.getSharedPreferences("menu", Context.MODE_PRIVATE)
    private fun lire(k: String) = sp.getString(k, null)?.takeIf { it.isNotBlank() }
    private fun noter(k: String, v: String?) = sp.edit().apply { if (v.isNullOrBlank()) remove(k) else putString(k, v) }.apply()

    /** « nom|latitude|longitude » */
    var ville: Ville? get() = lire("ville")?.split("|")?.let { p -> Ville(p[0], "", p.getOrNull(1)?.toDoubleOrNull() ?: return@let null, p.getOrNull(2)?.toDoubleOrNull() ?: return@let null) }
        set(v) = noter("ville", v?.let { "${it.nom.replace("|", " ")}|${it.lat}|${it.lon}" })
    var meteo: String? get() = lire("meteo"); set(v) = noter("meteo", v)
    /** Applis de l'accueil, dans l'ordre ; null tant qu'on n'a rien choisi. */
    var applis: List<String>? get() = sp.getString("applis", null)?.split(" ")?.filter { it.isNotBlank() }
        set(v) = sp.edit().putString("applis", v?.joinToString(" ")).apply()
    var twitchId: String get() = lire("twitch_id") ?: BuildConfig.TWITCH_CLIENT_ID; set(v) = noter("twitch_id", v.trim())
    var jeton: String? get() = lire("jeton"); set(v) = noter("jeton", v)
    var relance: String? get() = lire("relance"); set(v) = noter("relance", v)
    var twitchUser: String? get() = lire("twitch_user"); set(v) = noter("twitch_user", v)
    var twitchNom: String? get() = lire("twitch_nom"); set(v) = noter("twitch_nom", v)
    /** null : selon l'heure et la météo ; sinon toujours la même lumière. */
    var ciel: Ciel? get() = lire("ciel")?.let { n -> Ciel.entries.firstOrNull { it.name == n } }; set(v) = noter("ciel", v?.name)
    /** Dernière fenêtre de Google vue par la garde : affichée dans les réglages, pour savoir quoi corriger si Google change ses noms. */
    var fenetre: String? get() = lire("fenetre"); set(v) { if (v != lire("fenetre")) noter("fenetre", v) }
    var montrerTwitch: Boolean get() = sp.getBoolean("rangee_twitch", true); set(v) = sp.edit().putBoolean("rangee_twitch", v).apply()
    /** Les applis coupées par le ménage : « Tout remettre » ne rallume que celles-là. */
    var coupees: Set<String> get() = lire("coupees")?.split(" ")?.toSet().orEmpty(); set(v) = noter("coupees", v.joinToString(" "))
    /** Dernière recherche d'une nouvelle version du menu. */
    var vu: Long get() = sp.getLong("maj_vue", 0); set(v) = sp.edit().putLong("maj_vue", v).apply()
    var montrerFilms: Boolean get() = sp.getBoolean("rangee_films", true); set(v) = sp.edit().putBoolean("rangee_films", v).apply()
    /** Sans la scène : un fond uni, plus léger pour une vieille télé. */
    var sobre: Boolean get() = sp.getBoolean("sobre", false); set(v) = sp.edit().putBoolean("sobre", v).apply()
    /** Le système vu au dernier contrôle du ménage : une mise à jour de la télé rallume souvent ce qui était coupé. */
    var systeme: String? get() = lire("systeme"); set(v) = noter("systeme", v)
    var controle: Long get() = sp.getLong("controle", 0); set(v) = sp.edit().putLong("controle", v).apply()
    /** L'instant du dernier changement du ménage, valable jusqu'au prochain démarrage : « numéro du démarrage|millisecondes ». */
    fun change(demarrage: Int): Long = lire("change")?.split("|")?.takeIf { it.size == 2 && it[0] == "$demarrage" }?.get(1)?.toLongOrNull() ?: 0L
    fun noterChange(demarrage: Int, t: Long) = noter("change", "$demarrage|$t")
    var revenues: Int get() = sp.getInt("revenues", 0); set(v) = sp.edit().putInt("revenues", v).apply()
}
