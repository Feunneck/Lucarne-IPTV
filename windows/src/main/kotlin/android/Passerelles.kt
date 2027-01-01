/** Le peu d'Android que la logique partagée utilise, rendu ici par Windows : dossiers, petits réglages, journal. */
package android.content

import kotlinx.serialization.json.*
import java.io.File

abstract class Context {
    abstract val filesDir: File
    val noBackupFilesDir: File get() = File(filesDir, "prive").apply { mkdirs() }
    abstract val cacheDir: File
    val applicationContext: Context get() = this
    private val reglages = HashMap<String, SharedPreferences>()
    fun getSharedPreferences(nom: String, mode: Int): SharedPreferences = synchronized(reglages) { reglages.getOrPut(nom) { Reglages(File(File(filesDir, "reglages").apply { mkdirs() }, "$nom.json")) } }
    @Suppress("UNCHECKED_CAST") open fun getSystemService(nom: String): Any? = if (nom == NSD_SERVICE) android.net.nsd.NsdManager else null
    companion object { const val MODE_PRIVATE = 0; const val NSD_SERVICE = "servicediscovery" }
}

interface SharedPreferences {
    fun getString(k: String, d: String?): String?; fun getInt(k: String, d: Int): Int; fun getLong(k: String, d: Long): Long; fun getBoolean(k: String, d: Boolean): Boolean
    fun getStringSet(k: String, d: Set<String>?): Set<String>?; fun contains(k: String): Boolean; val all: Map<String, *>; fun edit(): Editor
    interface Editor { fun putString(k: String, v: String?): Editor; fun putInt(k: String, v: Int): Editor; fun putLong(k: String, v: Long): Editor; fun putBoolean(k: String, v: Boolean): Editor; fun putStringSet(k: String, v: Set<String>?): Editor; fun remove(k: String): Editor; fun clear(): Editor; fun apply(); fun commit(): Boolean }
}

/** Un petit fichier JSON, récrit à côté puis remplacé : une coupure ne le laisse jamais à moitié écrit. */
private class Reglages(private val f: File) : SharedPreferences {
    private val v: HashMap<String, JsonElement> = HashMap(runCatching { Json.parseToJsonElement(f.readText()).jsonObject }.getOrNull().orEmpty())
    private fun p(k: String) = synchronized(v) { v[k] as? JsonPrimitive }
    override fun getString(k: String, d: String?) = p(k)?.contentOrNull ?: d
    override fun getInt(k: String, d: Int) = p(k)?.intOrNull ?: d
    override fun getLong(k: String, d: Long) = p(k)?.longOrNull ?: d
    override fun getBoolean(k: String, d: Boolean) = p(k)?.booleanOrNull ?: d
    override fun getStringSet(k: String, d: Set<String>?) = synchronized(v) { v[k] as? JsonArray }?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }?.toSet() ?: d
    override fun contains(k: String) = synchronized(v) { k in v }
    override val all: Map<String, *> get() = synchronized(v) { HashMap(v) }
    override fun edit() = object : SharedPreferences.Editor {
        private val a = ArrayList<(HashMap<String, JsonElement>) -> Unit>()
        private fun met(k: String, x: JsonElement?) = apply { a += { if (x == null) it.remove(k) else it[k] = x } }
        override fun putString(k: String, v: String?) = met(k, v?.let(::JsonPrimitive)); override fun putInt(k: String, v: Int) = met(k, JsonPrimitive(v)); override fun putLong(k: String, v: Long) = met(k, JsonPrimitive(v)); override fun putBoolean(k: String, v: Boolean) = met(k, JsonPrimitive(v))
        override fun putStringSet(k: String, v: Set<String>?) = met(k, v?.let { JsonArray(it.map(::JsonPrimitive)) }); override fun remove(k: String) = met(k, null); override fun clear() = apply { a += { it.clear() } }
        override fun apply() { commit() }
        override fun commit(): Boolean = synchronized(v) { a.forEach { it(v) }; runCatching { val t = File(f.path + ".tmp"); t.writeText(JsonObject(v).toString()); java.nio.file.Files.move(t.toPath(), f.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING); true }.getOrDefault(false) }
    }
}
