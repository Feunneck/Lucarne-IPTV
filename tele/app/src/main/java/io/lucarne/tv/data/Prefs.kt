package io.lucarne.tv.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.serialization.json.*

// fichier illisible : on repart d'un fichier vide (au lieu de planter) et la sauvegarde du jour est restaurée au démarrage
private val Context.store: DataStore<Preferences> by preferencesDataStore("lucarne",
    corruptionHandler = androidx.datastore.core.handlers.ReplaceFileCorruptionHandler { Prefs.wasCorrupted = true; emptyPreferences() })

class Prefs(private val ctx: Context, private val ds: DataStore<Preferences> = ctx.store, rangement: java.io.File? = null) {
    /** Données des profils en sommeil (voir [ParCompte]). */
    private val rangement by lazy { rangement ?: ctx.noBackupFilesDir }
    /** Un réglage : ses lecteurs ne sont prévenus que s'il change, pas à chaque écriture d'un autre. */
    private fun <T> lu(f: suspend (Preferences) -> T): Flow<T> = ds.data.map(f).distinctUntilChanged()
    private object K {
        val HOST = stringPreferencesKey("host")
        val USER = stringPreferencesKey("user")
        val PASS = stringPreferencesKey("pass")
        val NAME = stringPreferencesKey("name")
        val ACCOUNTS = stringPreferencesKey("accounts")      // JSON [{host,user,pass,name}]
        val FAV_LIVE = stringSetPreferencesKey("fav_live")
        val FAV_VOD = stringSetPreferencesKey("fav_vod")
        val FAV_SERIES = stringSetPreferencesKey("fav_series")
        val HIDDEN_CATS = stringSetPreferencesKey("hidden_cats")  // "live:ID", "vod:ID", "series:ID"
        val SPORT_TEAMS = stringSetPreferencesKey("sport_teams") // Sport, « Mes équipes » : noms des équipes suivies
        val WATCHED = stringSetPreferencesKey("watched")          // "ep:SID:EID", "vod:ID" vus jusqu'au bout
        val SHOW_HIDDEN = booleanPreferencesKey("show_hidden")
        val LAST_LIVE = intPreferencesKey("last_live")
        val RECENT_LIVE = stringPreferencesKey("recent_live")   // dernières chaînes regardées, la plus récente d'abord
        val LIVE_VIEW = intPreferencesKey("live_view")         // Direct : 0 = « À la une », 1 = « Liste »
        val AUDIO_LANG = stringPreferencesKey("audio_lang")   // langue audio préférée : « fr », « en », « orig » (version originale)
        val SUB_LANG = stringPreferencesKey("sub_lang")       // sous-titres préférés : « off », « fr », « en », « auto »
        val CATALOG_VIEW = intPreferencesKey("catalog_view")   // Films et Séries : 0 = « À la une » (style streaming), 1 = « Catégories »
        val LAST_LIVE_NAME = stringPreferencesKey("last_live_name")
        val LAST_LIVE_ICON = stringPreferencesKey("last_live_icon")
        val USE_TS = booleanPreferencesKey("use_ts")
        val PREVIEW = booleanPreferencesKey("preview")
        val LIVE_PAUSE = booleanPreferencesKey("live_pause")
        val LIVE_AUTO = booleanPreferencesKey("live_auto_quality")
        val ASPECT = intPreferencesKey("aspect")
        val SCREEN_MARGIN = intPreferencesKey("screen_margin")
        val HOME_LAYOUT = intPreferencesKey("home_layout")
        val VOD_SORT = stringPreferencesKey("vod_sort")
        val HOME_ROWS = stringPreferencesKey("home_rows")
        val HOME_ROWS_V2 = booleanPreferencesKey("home_rows_v5")
        val LIVE_VIEW_V3 = booleanPreferencesKey("vues_affiche")
        val LIVE_VIEW_GUIDE = booleanPreferencesKey("live_view_guide_retabli")
        val AUTO_SKIP = booleanPreferencesKey("sauter_generiques")
        val AUTO_NEXT = booleanPreferencesKey("auto_next")
        val CONTINUE = stringPreferencesKey("continue")       // JSON {key:{p,d,t}}
    }

    private val json = Json { ignoreUnknownKeys = true }

    // ---------- recherches récentes (8 dernières, la plus récente en tête) ----------
    private val RECENT = stringPreferencesKey("recent_searches")
    private fun decodeRecent(t: String?): List<String> = runCatching { json.parseToJsonElement(t ?: "[]").jsonArray.map { it.jsonPrimitive.content } }.getOrDefault(emptyList())
    val recentSearches: Flow<List<String>> = lu { decodeRecent(it[RECENT]) }
    suspend fun addRecentSearch(q: String) {
        val t = q.trim(); if (t.length < 2) return
        ds.edit { p -> p[RECENT] = JsonArray((listOf(t) + decodeRecent(p[RECENT]).filter { !it.equals(t, ignoreCase = true) }).take(8).map(::JsonPrimitive)).toString() }
    }
    suspend fun removeRecentSearch(q: String) {
        ds.edit { p -> p[RECENT] = JsonArray(decodeRecent(p[RECENT]).filter { it != q }.map(::JsonPrimitive)).toString() }
    }

    // ---------- rappels de programmes (voir Reminders.kt) ----------
    private val REMINDERS = stringPreferencesKey(ReminderCodec.KEY)
    private fun nowSec() = System.currentTimeMillis() / 1000
    val reminders: Flow<List<Reminder>> = lu { ReminderCodec.clean(ReminderCodec.decode(it[REMINDERS]), nowSec()) }
    suspend fun remindersNow(): List<Reminder> = ReminderCodec.decode(ds.data.first()[REMINDERS])
    suspend fun addReminder(r: Reminder) {
        ds.edit { it[REMINDERS] = ReminderCodec.encode(ReminderCodec.add(ReminderCodec.decode(it[REMINDERS]), r, nowSec())) }
        ReminderAlarms.schedule(ctx, r, fresh = true)
    }
    suspend fun removeReminder(r: Reminder) {
        ds.edit { it[REMINDERS] = ReminderCodec.encode(ReminderCodec.remove(ReminderCodec.decode(it[REMINDERS]), r.key)) }
        ReminderAlarms.cancel(ctx, r)
    }
    /** Rappel mis à jour (récurrent : heure réelle ou prochaine diffusion) et son alarme reposée. */
    suspend fun replaceReminder(r: Reminder) {
        ds.edit { it[REMINDERS] = ReminderCodec.encode(ReminderCodec.add(ReminderCodec.decode(it[REMINDERS]), r, nowSec())) }
        ReminderAlarms.schedule(ctx, r, fresh = true)
    }
    /** Au démarrage : rappels passés retirés, alarmes des autres reprogrammées. */
    suspend fun tidyReminders() {
        var kept = emptyList<Reminder>()
        ds.edit { p -> kept = ReminderCodec.clean(ReminderCodec.decode(p[REMINDERS]), nowSec()); if (p[REMINDERS] != null) p[REMINDERS] = ReminderCodec.encode(kept) }
        ReminderAlarms.rescheduleAll(ctx, kept)
    }

    // ---------- sauvegarde (voir PrefsBackup) ----------
    /** Toutes les valeurs, sauf les comptes. */
    suspend fun exportValues(): Map<String, Any> =
        ds.data.first().asMap().mapKeys { it.key.name }.filterKeys { it !in PrefsCodec.EXCLUDED }
    private fun poser(p: MutablePreferences, v: Map<String, Any>) {
        for ((k, x) in v) {
            if (k in PrefsCodec.EXCLUDED) continue
            @Suppress("UNCHECKED_CAST")
            when (x) {
                is String -> p[stringPreferencesKey(k)] = x
                is Boolean -> p[booleanPreferencesKey(k)] = x
                is Int -> p[intPreferencesKey(k)] = x
                is Long -> p[longPreferencesKey(k)] = x
                is Float -> p[floatPreferencesKey(k)] = x
                is Double -> p[doublePreferencesKey(k)] = x
                is Set<*> -> p[stringSetPreferencesKey(k)] = x as Set<String>
            }
        }
    }
    /** Remplace toutes les préférences d'usage par [v] (les comptes ne sont pas touchés). */
    suspend fun importValues(v: Map<String, Any>) {
        ds.edit { p ->
            p.asMap().keys.filter { it.name !in PrefsCodec.EXCLUDED }.forEach { p.remove(it) }
            poser(p, v)
        }
        wasCorrupted = false
        pushWatchNext()
        tidyReminders()   // rappels reçus d'un autre appareil ou d'une sauvegarde : leurs alarmes sont posées
    }

    /** Favoris, reprises et vus fusionnés par l'iPhone, écrits d'un coup ; false si la TV en a noté d'autres depuis [tag]. Le reste n'est pas touché. */
    suspend fun mergeShared(v: Map<String, Any>, tag: String): Boolean {
        var done = false
        ds.edit { p ->
            done = PhoneProtocol.tag(p.asMap().mapKeys { it.key.name }) == tag
            if (done) for (k in PhoneProtocol.SHARED) when (val x = v[k]) {   // absente : inchangée
                is String -> p[stringPreferencesKey(k)] = x
                is Set<*> -> p[stringSetPreferencesKey(k)] = x.map { it.toString() }.toSet()
            }
        }
        if (done) pushWatchNext()
        return done
    }

    companion object {
        /** Mis à vrai si le fichier des préférences était illisible au démarrage (remplacé par un fichier vide). */
        @Volatile var wasCorrupted = false
        /** Épisode vu, commun à toutes les versions d'une série (VF, VOSTFR, MULTI…) : clé du regroupement + saison + numéro. */
        fun sharedEpisodeKey(groupKey: String, season: Int, number: Int) = "epn:$groupKey:$season:$number"
    }

    // ---------- Comptes ----------
    // le déchiffrement (Keystore) n'a lieu que si l'une des valeurs a changé, et hors du fil principal
    val account: Flow<Account?> = lu { p -> listOf<String?>(p[K.HOST], p[K.USER], p[K.PASS], p[K.NAME]) }.distinctUntilChanged().map { (h, u, raw, name) ->
        val pw = Secret.open(raw)   // chiffré (Secret), ou en clair (ancienne version)
        if (h.isNullOrBlank() || u.isNullOrBlank() || pw.isNullOrBlank()) null else Account(h, u, pw, name ?: "")
    }.flowOn(kotlinx.coroutines.Dispatchers.Default)

    val accounts: Flow<List<Account>> = lu { p -> parseAccounts(p[K.ACCOUNTS]) }

    private fun parseAccounts(raw: String?): List<Account> = runCatching {
        json.parseToJsonElement(raw ?: "[]").jsonArray.map { e ->
            val o = e.jsonObject
            Account(o["host"]!!.jsonPrimitive.content, o["user"]!!.jsonPrimitive.content, Secret.open(o["pass"]!!.jsonPrimitive.content) ?: "", o["name"]?.jsonPrimitive?.content ?: "")
        }.filter { it.pass.isNotEmpty() }   // mot de passe illisible (clé perdue) : le profil disparaît, on le redemandera
    }.getOrDefault(emptyList())

    private fun encodeAccounts(list: List<Account>) = JsonArray(list.map {
        JsonObject(mapOf("host" to JsonPrimitive(it.host), "user" to JsonPrimitive(it.user), "pass" to JsonPrimitive(Secret.seal(it.pass)), "name" to JsonPrimitive(it.name)))
    }).toString()

    /** Enregistre le compte, l'ajoute à la liste des profils et le rend actif. */
    // ---------- Mode démo ----------
    private val beforeDemo get() = java.io.File(ctx.noBackupFilesDir, "avant-demo.json")
    suspend fun inDemo() = Demo.isDemo(account.first())
    /** La démo part d'une page blanche ; ce que l'utilisateur avait est mis de côté et lui revient ensuite. */
    suspend fun enterDemo() {
        separerComptes()
        if (!inDemo()) { beforeDemo.writeText(PrefsCodec.encode(exportValues())); importValues(exportValues().filterKeys { !PrefsCodec.isUserData(it) }) }
        switchAccount(Demo.account)
    }
    private suspend fun leaveDemo() {
        if (!inDemo()) return
        PrefsCodec.decode(runCatching { beforeDemo.readText() }.getOrDefault(""))?.let { importValues(it) } ?: importValues(exportValues().filterKeys { !PrefsCodec.isUserData(it) })
        beforeDemo.delete()
    }

    private val MARQUE = stringPreferencesKey(ParCompte.MARQUE)
    private fun actif(p: Preferences) = p[K.HOST]?.takeIf { it.isNotBlank() }?.let { Account(it, p[K.USER].orEmpty(), "") }
    /** Données encore communes à tous les profils (avant la 2.3) : une copie pour chacun. */
    private fun separer(p: MutablePreferences) {
        if (p[MARQUE] != null) return
        val tous = parseAccounts(p[K.ACCOUNTS])
        // déconnecté, ou au sortir de la démo : tout était au plus ancien, faute de mieux
        val a = actif(p)?.takeIf { !Demo.isDemo(it) } ?: tous.firstOrNull() ?: return
        // les copies automatiques d'avant la séparation vont avec lui aussi
        val copies = java.io.File(ctx.filesDir, "sauvegardes"); val chez = java.io.File(copies, ParCompte.service(ParCompte.marque(tous.firstOrNull() ?: a)))
        copies.listFiles { f -> f.name.startsWith("prefs-") }?.takeIf { it.isNotEmpty() }?.let { l -> chez.mkdirs(); l.forEach { it.remplacer(java.io.File(chez, it.name)) } }
        if (!ParCompte.separer(rangement, a, tous, p.asMap().mapKeys { it.key.name })) p.remove(K.HIDDEN_CATS)
        p[MARQUE] = ParCompte.marque(a)
    }
    /** [a] devient le profil actif : ses favoris, reprises, vus et catégories masquées prennent la place de ceux du profil quitté. */
    private fun activer(p: MutablePreferences, a: Account) {
        if (!Demo.isDemo(a)) {
            separer(p)
            val avant = p[MARQUE]; val ici = ParCompte.marque(a, p[PERSONNE].orEmpty())
            if (avant != null && !ParCompte.memeService(avant, ici)) {
                ParCompte.ranger(rangement, avant, p.asMap().mapKeys { it.key.name })
                // jamais vu, mais même nom d'utilisateur : le même abonnement à une nouvelle adresse, il garde tout
                if (ParCompte.fichier(rangement, ici).exists() || !ParCompte.memeNom(avant, ici) || ParCompte.personne(avant) != ParCompte.personne(ici)) {
                    p.asMap().keys.filter { ParCompte.estLie(it.name) }.forEach { p.remove(it) }
                    poser(p, ParCompte.retrouver(rangement, ici))
                }
            }
            p[MARQUE] = ici
        }
        p[K.HOST] = a.host; p[K.USER] = a.user; p[K.PASS] = Secret.seal(a.pass); p[K.NAME] = a.name
    }
    /** Le profil dont les données sont en place, lisible tout de suite. */
    val marqueNow: kotlinx.coroutines.flow.StateFlow<String?> = ds.data.map { it[MARQUE] }
        .stateIn(kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default), kotlinx.coroutines.flow.SharingStarted.Eagerly, null)
    val compteNow: kotlinx.coroutines.flow.StateFlow<String?> = ds.data.map { it[MARQUE]?.let(ParCompte::sansPersonne) }
        .stateIn(kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default), kotlinx.coroutines.flow.SharingStarted.Eagerly, null)
    suspend fun compteEnPlace(): String? = marqueEnPlace()?.let(ParCompte::sansPersonne)

    // ---------- Profils : qui regarde ----------
    private val PERSONNES get() = stringPreferencesKey("personnes"); private val PERSONNE get() = stringPreferencesKey("personne")
    val personnes: Flow<List<Personne>> = lu { Personne.lire(it[PERSONNES]) }
    val personne: Flow<Personne> = lu { p -> Personne.active(Personne.lire(p[PERSONNES]), p[PERSONNE]) }
    /** Ajoute ou modifie ; le principal (identifiant vide) existe toujours. */
    suspend fun moi(): Personne? = Personne.moi(personnes.first())
    suspend fun nommer(nom: String, couleur: Int) { val n = nom.trim().take(24); if (n.isNotEmpty()) garderPersonne(personnes.first().first { it.id.isEmpty() }.copy(nom = n, couleur = couleur.coerceIn(0, Personne.TEINTES.size - 1))) }
    suspend fun garderPersonne(x: Personne) = ds.edit { p -> val l = Personne.lire(p[PERSONNES]); p[PERSONNES] = Personne.ecrire(if (l.any { it.id == x.id }) l.map { if (it.id == x.id) x else it } else l + x) }.let { }
    suspend fun choisirPersonne(id: String) = changer { p ->
        if (Personne.lire(p[PERSONNES]).any { it.id == id } && p[PERSONNE].orEmpty() != id) { separer(p); p[PERSONNE] = id; actif(p)?.takeIf { !Demo.isDemo(it) }?.let { a -> activer(p, a.copy(pass = Secret.open(p[K.PASS]).orEmpty(), name = p[K.NAME].orEmpty())) } }
    }
    /** Captures. */
    internal suspend fun choisirSansRanger(id: String) { ds.edit { it[PERSONNE] = id } }
    /** Ses favoris et ses reprises partent avec lui, chez tous les comptes. */
    suspend fun retirerPersonne(id: String) { if (id.isEmpty()) return; if (personne.first().id == id) choisirPersonne("")
        changer { p -> p[PERSONNES] = Personne.ecrire(Personne.lire(p[PERSONNES]).filter { it.id != id }); for (a in parseAccounts(p[K.ACCOUNTS])) ParCompte.fichier(rangement, ParCompte.marque(a, id)).delete() } }

    suspend fun marqueEnPlace(): String? = ds.data.first()[MARQUE]
    /** Sauvegarde complète : les réglages, les données du profil en place et celles des autres. */
    suspend fun exporter(): String = marqueEnPlace().let { m -> PrefsCodec.encode(exportValues(), profil = m, autres = if (m == null) emptyMap() else ParCompte.autres(rangement, m)) }
    /** [exporter] relu ici : chaque profil retrouve les siennes, celles d'un autre fournisseur ne prennent jamais la place de celui en service. */
    suspend fun importer(t: String): Boolean {
        val v = PrefsCodec.decode(t) ?: return false
        val de = PrefsCodec.profil(t); val ici = marqueEnPlace()
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { PrefsCodec.autres(t).forEach { (m, x) -> if (ici == null || !ParCompte.memeService(m, ici)) ParCompte.ranger(rangement, m, x) } }
        if (de == null || ici == null || ParCompte.memeService(de, ici)) { importValues(v); if (ici == null && de != null) ds.edit { it[MARQUE] = de }; return true }
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { ParCompte.ranger(rangement, de, v) }
        val mien = PrefsCodec.autres(t).entries.firstOrNull { ParCompte.memeService(it.key, ici) }?.value ?: exportValues().filterKeys(ParCompte::estLie)
        importValues(v.filterKeys { !ParCompte.estLie(it) } + mien)
        return true
    }
    private suspend fun changer(edit: (MutablePreferences) -> Unit) {
        val avant = remindersNow()
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            // stockage plein : le profil ne change pas, rien n'est perdu
            runCatching { ds.edit { edit(it) } }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; android.util.Log.w("Lucarne", "changement de profil impossible : $it") }
        }
        val restent = remindersNow().map { it.key }.toSet()
        avant.filter { it.key !in restent }.forEach { ReminderAlarms.cancel(ctx, it) }   // sinon l'alarme ouvrirait une autre chaîne
        pushWatchNext(); tidyReminders()
    }
    /** Au démarrage : une seule fois, voir [ParCompte.separer]. */
    suspend fun separerComptes() { if (ds.data.first()[MARQUE] == null && !inDemo()) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { ds.edit { separer(it) } } }

    suspend fun saveAccount(a: Account) { leaveDemo(); storeAccount(a) }
    private suspend fun storeAccount(a: Account) = changer { p ->
        separer(p)   // avant d'ajouter le nouveau : lui part d'une page blanche
        val list = parseAccounts(p[K.ACCOUNTS]).filter { it.key != a.key } + a
        p[K.ACCOUNTS] = encodeAccounts(list)
        activer(p, a)
    }

    /** Arrivé d'un autre appareil : dans la liste, sans quitter le compte en service. */
    suspend fun poserCompte(a: Account) { ds.edit { p -> val l = parseAccounts(p[K.ACCOUNTS]); p[K.ACCOUNTS] = encodeAccounts(if (l.any { it.key == a.key }) l.map { if (it.key == a.key) it.copy(pass = a.pass) else it } else l + a)
        if (actif(p)?.key == a.key) p[K.PASS] = Secret.seal(a.pass) } }
    suspend fun retirerCompte(a: Account) { ds.edit { p -> if (actif(p)?.key != a.key) p[K.ACCOUNTS] = encodeAccounts(parseAccounts(p[K.ACCOUNTS]).filter { it.key != a.key }) } }

    suspend fun switchAccount(a: Account) { if (!Demo.isDemo(a)) leaveDemo(); useAccount(a) }
    private suspend fun useAccount(a: Account) = changer { p -> activer(p, a) }

    suspend fun removeAccount(a: Account) = changer { p ->
        if (actif(p)?.let(Demo::isDemo) != true) separer(p)
        val list = parseAccounts(p[K.ACCOUNTS]).filter { it.key != a.key }
        p[K.ACCOUNTS] = encodeAccounts(list)
        if (p[K.HOST] == a.host && p[K.USER] == a.user) {
            val next = list.firstOrNull()
            if (next == null) { p.remove(K.HOST); p.remove(K.USER); p.remove(K.PASS); p.remove(K.NAME)
                // Plus aucun compte : ses favoris et ses reprises ne doivent pas attendre le suivant.
                p.asMap().keys.filter { ParCompte.estLie(it.name) }.forEach { p.remove(it) }; p.remove(MARQUE) }
            else activer(p, next)
        }
        val m = ParCompte.marque(a)
        if (list.none { ParCompte.memeService(ParCompte.marque(it), m) }) (listOf("") + Personne.lire(p[PERSONNES]).map { it.id }).distinct().forEach { ParCompte.fichier(rangement, ParCompte.marque(a, it)).delete() }
    }

    suspend fun migrateSecrets(): Int {
        var n = 0
        ds.edit { p ->
            p[K.PASS]?.takeIf { it.isNotEmpty() && !Secret.isSealed(it) }?.let { v -> Secret.seal(v).takeIf { Secret.isSealed(it) }?.let { p[K.PASS] = it; n++ } }
            val raw = p[K.ACCOUNTS]
            if (raw != null && raw.contains("\"pass\"")) {
                val list = parseAccounts(raw)
                val plain = runCatching { json.parseToJsonElement(raw).jsonArray.count { e -> !Secret.isSealed(e.jsonObject["pass"]?.jsonPrimitive?.content) } }.getOrDefault(0)
                if (plain > 0 && list.isNotEmpty()) { val enc = encodeAccounts(list); if (enc.contains("enc1:")) { p[K.ACCOUNTS] = enc; n += plain } }
            }
        }
        return n
    }

    suspend fun clearActiveAccount() { leaveDemo(); dropAccount() }
    private suspend fun dropAccount() = ds.edit { p -> p.remove(K.HOST); p.remove(K.USER); p.remove(K.PASS); p.remove(K.NAME) }

    // ---------- Favoris ----------
    val favLive: Flow<Set<Int>> = lu { p -> p[K.FAV_LIVE].orEmpty().mapNotNull { it.toIntOrNull() }.toSet() }
    val favVod: Flow<Set<Int>> = lu { p -> p[K.FAV_VOD].orEmpty().mapNotNull { it.toIntOrNull() }.toSet() }
    val favSeries: Flow<Set<Int>> = lu { p -> p[K.FAV_SERIES].orEmpty().mapNotNull { it.toIntOrNull() }.toSet() }

    suspend fun toggleFavLive(id: Int) = toggle(K.FAV_LIVE, id.toString())
    suspend fun toggleFavVod(id: Int) = toggle(K.FAV_VOD, id.toString())
    suspend fun toggleFavSeries(id: Int) = toggle(K.FAV_SERIES, id.toString())

    private suspend fun toggle(key: Preferences.Key<Set<String>>, v: String) = ds.edit { p ->
        val cur = p[key].orEmpty()
        p[key] = if (v in cur) cur - v else cur + v
    }

    // ---------- Catégories masquées ----------
    val hiddenCats: Flow<Set<String>> = lu { it[K.HIDDEN_CATS].orEmpty() }
    suspend fun toggleHiddenCat(kind: String, id: String) = toggle(K.HIDDEN_CATS, "$kind:$id")
    /** Catégories réservées aux adultes : cachées partout tant que ce réglage n'est pas activé. */
    private val ADULT = booleanPreferencesKey("montrer_adulte")
    val showAdult: Flow<Boolean> = lu { it[ADULT] ?: false }.distinctUntilChanged()
    suspend fun setShowAdult(v: Boolean) = ds.edit { it[ADULT] = v }
    /** Une seule fois par profil : les clés des titres ont changé en 2.4, les épisodes vus et les qualités choisies suivent. */
    suspend fun renameKeysOnce(table: () -> Map<String, String>) {
        val flag = stringSetPreferencesKey("cles_2_4"); val me = marqueEnPlace() ?: return
        if (ParCompte.service(me) in ds.data.first()[flag].orEmpty()) return
        val m = table()
        ds.edit { p ->
            p[K.WATCHED]?.let { w -> p[K.WATCHED] = w.map { k -> if (!k.startsWith("epn:")) k else { val q = k.split(':'); val g = q.drop(1).dropLast(2).joinToString(":")
                m["series:$g"]?.let { sharedEpisodeKey(it, q[q.size - 2].toIntOrNull() ?: return@let k, q.last().toIntOrNull() ?: return@let k) } ?: k } }.toSet() }
            for ((k, v) in p.asMap().toMap()) if (k.name.startsWith("q:") && v is String) m[k.name.removePrefix("q:")]?.let { n -> val to = stringPreferencesKey("q:" + k.name.split(':')[1] + ":" + n); if (p[to] == null) p[to] = v }
            p[flag] = p[flag].orEmpty() + ParCompte.service(me)
        }
    }
    /** Déplace une chaîne favorite ([ids] : ses qualités) d'un cran parmi les favoris affichés ([order] : une qualité par chaîne). */
    suspend fun moveFavLive(ids: Set<Int>, delta: Int, order: List<Set<Int>>) = ds.edit { p ->
        val i = order.indexOfFirst { it.any(ids::contains) }; val j = i + delta
        if (i < 0 || j !in order.indices) return@edit
        val l = order.toMutableList().apply { add(j, removeAt(i)) }
        val cur = p[K.FAV_LIVE].orEmpty(); val sorted = l.flatMap { g -> cur.filter { it.toIntOrNull() in g } }
        p[K.FAV_LIVE] = LinkedHashSet(sorted + cur)
    }
    val favLiveNow: kotlinx.coroutines.flow.StateFlow<Set<Int>?> by lazy { favLive.stateIn(memScope, kotlinx.coroutines.flow.SharingStarted.Eagerly, null) }
    /** Sport (style streaming) : équipes suivies, leurs matchs en tête et une rangée « Mes équipes ». */
    val sportTeams: Flow<Set<String>> = lu { it[K.SPORT_TEAMS].orEmpty() }
    suspend fun toggleSportTeam(name: String) = toggle(K.SPORT_TEAMS, name)

    // ---------- qualité retenue ----------
    /** Qualité choisie pour ce titre ([kind] = live / vod / series, [key] = clé du regroupement), ou null. */
    suspend fun quality(kind: String, key: String): String? = ds.data.first()[stringPreferencesKey("q:$kind:$key")]
    suspend fun setQuality(kind: String, key: String, label: String) = ds.edit {
        it[stringPreferencesKey("q:$kind:$key")] = label
    }
    /** Titres vus jusqu'au bout (✓ dans la fiche d'une série). Un épisode vu l'est dans toutes les versions de la série :
     *  clé commune [sharedEpisodeKey] en plus de « ep:SID:EID ». */
    val watched: Flow<Set<String>> = lu { it[K.WATCHED].orEmpty() }
    /** Trakt écoute ici : (clé, position, durée, vu). */
    @Volatile var suivi: ((String, Long, Long, Boolean) -> Unit)? = null
    suspend fun markWatched(key: String, on: Boolean = true) = ds.edit { p ->
        if (on && !key.startsWith("epn:") && key !in p[K.WATCHED].orEmpty()) suivi?.invoke(key, 0, 0, true)
        val s = p[K.WATCHED].orEmpty()
        p[K.WATCHED] = if (on) (s + key).let { if (it.size > 20_000) it.toList().takeLast(20_000).toSet() else it } else s - key
    }

    /** Plusieurs « vu » d'un coup (une saison entière), en une seule écriture. */
    suspend fun markWatchedAll(keys: Collection<String>, on: Boolean) = ds.edit { p ->
        val s = p[K.WATCHED].orEmpty()
        p[K.WATCHED] = if (on) (s + keys).let { if (it.size > 20_000) it.toList().takeLast(20_000).toSet() else it } else s - keys.toSet()
    }

    /**
     * Retire une seule fois les « vu » en trop des anciennes versions (voir [WatchedCleanup]). Avant tout retrait, l'état entier
     * est copié dans `sauvegardes/avant-nettoyage-vu.json` (nom hors de la rotation des copies quotidiennes). Renvoie le nombre
     * de clés retirées. Le drapeau n'est posé que si toutes les séries en attente ont été examinées.
     */
    suspend fun cleanSharedWatchedOnce(catalogReady: Boolean = true, resolve: (Int) -> Pair<String, Boolean>?): Int {
        val flag = booleanPreferencesKey("clean_vu_1115")
        val d = ds.data.first()
        if (d[flag] == true) return 0
        val pending = parseContinue(d[K.CONTINUE]).filter { it.next }
        val bad = WatchedCleanup.suspects(d[K.WATCHED].orEmpty(), pending, resolve)
        if (bad.isNotEmpty()) {
            val dir = java.io.File(ctx.filesDir, "sauvegardes").apply { mkdirs() }
            // la copie d'origine n'est jamais réécrite (un 2e passage ne doit pas la remplacer par un état déjà nettoyé)
            // écrite à côté puis renommée : une copie coupée (disque plein) ne passe jamais pour la copie d'origine
            java.io.File(dir, "avant-nettoyage-vu.json").takeIf { !it.exists() }?.let { f ->
                val tmp = java.io.File(dir, "avant-nettoyage-vu.json.tmp")
                tmp.writeText(PrefsCodec.encode(exportValues()))
                check(tmp.remplacer(f)) { "copie avant nettoyage non enregistrée" }
            }
            ds.edit { p -> p[K.WATCHED] = p[K.WATCHED].orEmpty() - bad.toSet() }
        }
        // bilan lisible dans Réglages › État du service (cumul des passages, date du dernier retrait ou de la fin)
        // une série en attente disparue du catalogue ne doit pas faire repasser le nettoyage à chaque lancement : 5 passages au plus
        // (un passage ne compte que si le catalogue est chargé : au tout premier lancement, aucune série n'est encore connue)
        val tries = (d[CLEAN_TRIES] ?: 0) + (if (catalogReady) 1 else 0)
        val done = WatchedCleanup.complete(pending, resolve) || tries >= 5
        if (bad.isNotEmpty() || done) ds.edit { p ->
            val before = p[CLEAN_RESULT]?.substringBefore('|')?.toIntOrNull() ?: 0
            p[CLEAN_RESULT] = "${before + bad.size}|${System.currentTimeMillis()}"
            if (done) p[flag] = true
        }
        if (!done) ds.edit { it[CLEAN_TRIES] = tries }
        return bad.size
    }

    private val CLEAN_RESULT = stringPreferencesKey("clean_vu_result")
    private val CLEAN_TRIES = intPreferencesKey("clean_vu_tries")

    suspend fun cleanupStatus(): String {
        val d = ds.data.first()
        fun day(t: Long) = java.text.SimpleDateFormat("dd/MM", java.util.Locale.FRANCE).format(java.util.Date(t))
        d[CLEAN_RESULT]?.let { r ->
            val n = r.substringBefore('|').toIntOrNull() ?: 0; val t = r.substringAfter('|').toLongOrNull() ?: 0L
            return if (n == 0) "rien à retirer" else "$n retiré${if (n > 1) "s" else ""} le ${day(t)}"
        }
        if (d[booleanPreferencesKey("clean_vu_1115")] != true) return "pas encore fait"
        val copy = java.io.File(java.io.File(ctx.filesDir, "sauvegardes"), "avant-nettoyage-vu.json")
        if (!copy.exists()) return "rien à retirer"
        val old = runCatching { (PrefsCodec.decode(copy.readText())?.get("watched") as? Collection<*>)?.map { it.toString() }?.toSet() }.getOrNull()
            ?: return "fait le ${day(copy.lastModified())}"
        val n = (old - d[K.WATCHED].orEmpty()).size
        return "$n retiré${if (n > 1) "s" else ""} le ${day(copy.lastModified())}"
    }

    /** Réaffiche toutes les catégories masquées (Réglages). */
    suspend fun clearHiddenCats() = ds.edit { it.remove(K.HIDDEN_CATS) }
    val showHidden: Flow<Boolean> = lu { it[K.SHOW_HIDDEN] ?: false }
    val autoSkip: Flow<Boolean> = lu { it[K.AUTO_SKIP] ?: false }
    suspend fun setAutoSkip(v: Boolean) = ds.edit { it[K.AUTO_SKIP] = v }
    suspend fun setShowHidden(v: Boolean) = ds.edit { it[K.SHOW_HIDDEN] = v }

    // ---------- Lecture ----------
    val lastLive: Flow<Int> = lu { it[K.LAST_LIVE] ?: -1 }
    suspend fun setLastLive(id: Int, name: String = "", icon: String? = null) = ds.edit {
        it[K.LAST_LIVE] = id
        val old = it[K.RECENT_LIVE].orEmpty().split(',').mapNotNull { s -> s.toIntOrNull() }
        it[K.RECENT_LIVE] = (listOf(id) + old.filter { o -> o != id }).take(12).joinToString(",")
        if (name.isNotBlank()) it[K.LAST_LIVE_NAME] = name
        it[K.LAST_LIVE_ICON] = icon ?: ""
    }

    /** Dernières chaînes regardées (12 au plus), la plus récente d'abord. */
    val recentLive: Flow<List<Int>> = lu { p -> p[K.RECENT_LIVE].orEmpty().split(',').mapNotNull { it.toIntOrNull() } }
    /** Vue du Direct retenue : 0 = « À la une », 1 = « Liste ». */
    val liveView: Flow<Int> = lu { it[K.LIVE_VIEW] ?: 2 }   // Guide par défaut
    suspend fun setLiveView(v: Int) = ds.edit { it[K.LIVE_VIEW] = v }
    /** Vue de Films et Séries retenue (une seule pour les deux onglets) : 0 = « À la une », 1 = « Catégories ». */
    /** Langue audio préférée : choisit la version d'un film et la piste d'un flux MULTI. */
    val audioLang: Flow<String> = lu { it[K.AUDIO_LANG] ?: "fr" }
    suspend fun setAudioLang(v: String) = ds.edit { it[K.AUDIO_LANG] = v }
    /** Sous-titres préférés : « off » (aucun), « fr », « en », « auto » (ceux du flux s'il en impose). */
    val subLang: Flow<String> = lu { it[K.SUB_LANG] ?: "off" }
    suspend fun setSubLang(v: String) = ds.edit { it[K.SUB_LANG] = v }
    val catalogView: Flow<Int> = lu { it[K.CATALOG_VIEW] ?: 0 }
    private val memScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default)
    val catalogViewNow: kotlinx.coroutines.flow.StateFlow<Int?> = catalogView.stateIn(memScope, kotlinx.coroutines.flow.SharingStarted.Eagerly, null)
    val liveViewNow: kotlinx.coroutines.flow.StateFlow<Int> = liveView.stateIn(memScope, kotlinx.coroutines.flow.SharingStarted.Eagerly, -1)
    suspend fun setCatalogView(v: Int) = ds.edit { it[K.CATALOG_VIEW] = v }

    /** Republie « Reprendre » dans la liste « À suivre » d'Android TV. */
    private suspend fun pushWatchNext() {
        val list = parseContinue(ds.data.first()[K.CONTINUE]).sortedByDescending { it.updated }
        WatchNext.sync(ctx, list)
    }

    /** Lecture synchrone pour le ContentProvider (processus Lucarne réveillé par le launcher). */
    fun snapshotForProvider(): Pair<Triple<Int, String, String>, List<ContinueEntry>> = kotlinx.coroutines.runBlocking {
        val p = ds.data.first()
        Triple(p[K.LAST_LIVE] ?: -1, p[K.LAST_LIVE_NAME] ?: "", p[K.LAST_LIVE_ICON] ?: "") to parseContinue(p[K.CONTINUE]).sortedByDescending { it.updated }
    }

    val useTs: Flow<Boolean> = lu { it[K.USE_TS] ?: false }
    suspend fun setUseTs(v: Boolean) = ds.edit { it[K.USE_TS] = v }

    val lightDevice: Boolean = Boitier.profil.sobre

    // Aperçu vidéo du Direct : coupé par défaut sur appareil léger (un 2e décodeur vidéo et de la mémoire en moins)
    val preview: Flow<Boolean> = lu { it[K.PREVIEW] ?: !lightDevice }
    suspend fun setPreview(v: Boolean) = ds.edit { it[K.PREVIEW] = v }

    /** Pause et différé du direct (mémoire tampon sur l'appareil). */
    val livePause: Flow<Boolean> = lu { it[K.LIVE_PAUSE] ?: true }
    suspend fun setLivePause(v: Boolean) = ds.edit { it[K.LIVE_PAUSE] = v }
    /** Qualité automatique du direct : descend quand l'image risque de s'arrêter, remonte quand le réseau suit. */
    val liveAutoQuality: Flow<Boolean> = lu { it[K.LIVE_AUTO] ?: true }
    suspend fun setLiveAutoQuality(v: Boolean) = ds.edit { it[K.LIVE_AUTO] = v }

    val aspect: Flow<Int> = lu { it[K.ASPECT] ?: 0 }   // 0 = ajusté, 1 = zoom, 2 = étiré
    suspend fun setAspect(v: Int) = ds.edit { it[K.ASPECT] = v }
    /** Marge d'écran (télé qui rogne les bords, surbalayage) : 0 = aucune, 1 à 4 = 2, 3, 4, 5 % de chaque côté. */
    val screenMargin: Flow<Int> = lu { it[K.SCREEN_MARGIN] ?: 0 }
    suspend fun setScreenMargin(v: Int) = ds.edit { it[K.SCREEN_MARGIN] = v }
    /** Replay : forme d'adresse qui a marché la dernière fois sur ce serveur (0 HLS, 1 TS, 2 timeshift.php), essayée en premier. */
    suspend fun replayKind(): Int = ds.data.first()[intPreferencesKey("replay_kind")] ?: 1
    suspend fun setReplayKind(k: Int) = ds.edit { it[intPreferencesKey("replay_kind")] = k }
    /** Accueil : 0 = bandeau réduit (200 dp), 1 = affiches réduites, 2 = comme avant. */
    val homeLayout: Flow<Int> = lu { it[K.HOME_LAYOUT] ?: 0 }
    suspend fun setHomeLayout(v: Int) = ds.edit { it[K.HOME_LAYOUT] = v }

    val vodSort: Flow<String> = lu { it[K.VOD_SORT] ?: "recent" }
    suspend fun setVodSort(v: String) = ds.edit { it[K.VOD_SORT] = v }
    /** Rangées de l'accueil : ordre et visibilité (voir [HomeRows]). */
    val homeRows: Flow<String> = lu { it[K.HOME_ROWS] ?: HomeRows.DEFAULT }
    suspend fun migrateHomeRowsOnce() = ds.edit {
        if (it[K.HOME_ROWS_V2] == true) return@edit
        it[K.HOME_ROWS_V2] = true
        if (it[K.HOME_ROWS] in HomeRows.OLD_DEFAULTS) it[K.HOME_ROWS] = HomeRows.DEFAULT
    }

    /** Une seule fois : Direct revient au Guide par défaut. */
    suspend fun restoreGuideOnce() = ds.edit {
        if (it[K.LIVE_VIEW_GUIDE] == true) return@edit
        it[K.LIVE_VIEW_GUIDE] = true
        if (it[K.LIVE_VIEW] == 0) it.remove(K.LIVE_VIEW)
    }

    suspend fun migrateLiveViewOnce() = ds.edit {
        if (it[K.LIVE_VIEW_V3] == true) return@edit
        it[K.LIVE_VIEW_V3] = true
        it.remove(K.CATALOG_VIEW)   // Films et Séries : l'Affiche aussi (la grille par catégories reste à une touche Menu)
    }
    suspend fun setHomeRows(v: String) = ds.edit { it[K.HOME_ROWS] = v }

    val autoNext: Flow<Boolean> = lu { it[K.AUTO_NEXT] ?: true }
    suspend fun setAutoNext(v: Boolean) = ds.edit { it[K.AUTO_NEXT] = v }

    /** Flèches et bandeau des chaînes du direct : seulement les chaînes favorites (s'il y en a). */
    val zapFavs: Flow<Boolean> = lu { it[booleanPreferencesKey("zap_favs")] ?: false }
    suspend fun setZapFavs(v: Boolean) = ds.edit { it[booleanPreferencesKey("zap_favs")] = v }

    // ---------- Reprise de lecture ----------
    val continueWatching: Flow<List<ContinueEntry>> = lu { it[K.CONTINUE] }.map { parseContinue(it).sortedByDescending { e -> e.updated } }

    /** Chaque entrée est lue à part : une entrée abîmée est ignorée seule (avant, elle vidait toute la liste à la sauvegarde suivante). */
    private fun parseContinue(raw: String?): List<ContinueEntry> = runCatching {
        json.parseToJsonElement(raw ?: "{}").jsonObject.mapNotNull { (k, v) ->
            runCatching {
                val o = v.jsonObject
                ContinueEntry(k, o["p"]!!.jsonPrimitive.long, o["d"]?.jsonPrimitive?.long ?: 0L, o["t"]?.jsonPrimitive?.long ?: 0L,
                    o["n"]?.jsonPrimitive?.content ?: "", o["i"]?.jsonPrimitive?.contentOrNull?.ifBlank { null }, o["s"]?.jsonPrimitive?.content ?: "",
                    o["x"]?.jsonPrimitive?.booleanOrNull ?: false)
            }.getOrNull()
        }.filter { it.next || !FinDeTitre.atteinte(it.positionMs, it.durationMs) }   // arrêté au générique : vu
    }.getOrDefault(emptyList())

    private fun encodeContinue(list: List<ContinueEntry>) = JsonObject(list.associate {
        it.key to JsonObject(mapOf("p" to JsonPrimitive(it.positionMs), "d" to JsonPrimitive(it.durationMs), "t" to JsonPrimitive(it.updated),
            "n" to JsonPrimitive(it.title), "i" to JsonPrimitive(it.image ?: ""), "s" to JsonPrimitive(it.subtitle), "x" to JsonPrimitive(it.next)))
    }).toString()

    /** pos = 0 ou fin atteinte → l'entrée est retirée de « Reprendre ». 40 entrées max. */
    /** "ep:SID:EID" → "ep:SID:" : une seule entrée par série dans « Reprendre ». */
    private fun seriesPrefix(key: String): String? = if (key.startsWith("ep:")) key.substringBeforeLast(':') + ":" else null

    suspend fun savePosition(key: String, ms: Long, durationMs: Long = 0L, title: String = "", image: String? = null, subtitle: String = "") = ds.edit { p ->
        suivi?.invoke(key, ms, durationMs, false)
        val old = parseContinue(p[K.CONTINUE]).firstOrNull { it.key == key }
        // épisode suivant juste ouvert puis quitté avant 30 s : on garde la carte « Épisode suivant »
        if (ms <= FinDeTitre.COUP_D_OEIL && old?.next == true) return@edit
        // titre relancé (depuis le début ou par erreur) puis quitté avant 30 s : la reprise existante n'est pas effacée.
        // Une reprise ne disparaît que sur demande (Retirer de « Reprendre », Revoir depuis le début) ou en fin de titre.
        if (ms <= FinDeTitre.COUP_D_OEIL && old != null && old.positionMs > ms) return@edit
        val sp = seriesPrefix(key)
        val keepOthers = ms <= FinDeTitre.COUP_D_OEIL && old == null   // simple ouverture d'un épisode : ne pas effacer la reprise de la série
        val list = parseContinue(p[K.CONTINUE]).filter { it.key != key && (sp == null || keepOthers || !it.key.startsWith(sp)) }
        val keep = ms > FinDeTitre.COUP_D_OEIL && !FinDeTitre.atteinte(ms, durationMs)
        val entry = ContinueEntry(key, ms, durationMs, System.currentTimeMillis(),
            title.ifBlank { old?.title ?: "" }, image ?: old?.image, subtitle.ifBlank { old?.subtitle ?: "" })
        val updated = if (keep) list + entry else list
        p[K.CONTINUE] = encodeContinue(updated.sortedByDescending { it.updated }.take(40))
    }.also { pushWatchNext() }

    /** Fin d'un épisode : la série reste dans « Reprendre » avec l'épisode suivant (non commencé). */
    suspend fun saveNextEpisode(key: String, title: String, image: String?, subtitle: String) = ds.edit { p ->
        val sp = seriesPrefix(key)
        val list = parseContinue(p[K.CONTINUE]).filter { it.key != key && (sp == null || !it.key.startsWith(sp)) }
        val entry = ContinueEntry(key, 0L, 0L, System.currentTimeMillis(), title, image, subtitle, next = true)
        p[K.CONTINUE] = encodeContinue((list + entry).sortedByDescending { it.updated }.take(40))
    }.also { pushWatchNext() }

    /** Retire une série entière (toutes ses entrées) ou un film de « Reprendre ». */
    suspend fun removeContinueAll(key: String) = ds.edit { p ->
        val sp = seriesPrefix(key)
        p[K.CONTINUE] = encodeContinue(parseContinue(p[K.CONTINUE]).filter { it.key != key && (sp == null || !it.key.startsWith(sp)) })
    }.also { pushWatchNext() }

    fun removeContinueBlocking(key: String) = kotlinx.coroutines.runBlocking { removeContinueAll(key) }

    suspend fun getPositions(keys: Collection<String>): Map<String, Long> {
        val byKey = parseContinue(ds.data.first()[K.CONTINUE]).associate { it.key to it.positionMs }
        return keys.associateWith { byKey[it] ?: 0L }
    }
    suspend fun getPosition(key: String): Long = parseContinue(ds.data.first()[K.CONTINUE]).firstOrNull { it.key == key }?.positionMs ?: 0L
    /** Retire une entrée précise (demande explicite : « Revoir depuis le début »…). */
    suspend fun removeContinue(key: String) = ds.edit { p ->
        p[K.CONTINUE] = encodeContinue(parseContinue(p[K.CONTINUE]).filter { it.key != key })
    }.also { pushWatchNext() }
}
