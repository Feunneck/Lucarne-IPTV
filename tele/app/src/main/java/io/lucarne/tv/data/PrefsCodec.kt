package io.lucarne.tv.data

import kotlinx.serialization.json.*

object PrefsCodec {
    const val FORMAT = "aura-tv-prefs"
    /** Clés jamais sauvegardées ni restaurées : le compte actif et la liste des profils. */
    val EXCLUDED = setOf("host", "user", "pass", "name", "accounts", ParCompte.MARQUE, "personne")
    fun isUserData(key: String) = key == "continue" || key == ReminderCodec.KEY || key == "watched" || key == "hidden_cats" || key.startsWith("fav_") || key.startsWith("q:")

    fun hasUserData(values: Map<String, Any>) = values.any { (k, v) ->
        isUserData(k) && when (v) { is String -> v.isNotBlank() && v != "{}"; is Set<*> -> v.isNotEmpty(); else -> true }
    }

    fun encode(values: Map<String, Any>, date: Long = System.currentTimeMillis(), profil: String? = null, autres: Map<String, Map<String, Any>> = emptyMap()): String =
        JsonObject(mapOf("format" to JsonPrimitive(FORMAT), "version" to JsonPrimitive(1), "date" to JsonPrimitive(date), "values" to objet(values)) +
            (if (profil == null) emptyMap() else mapOf("profil" to JsonPrimitive(profil))) +
            (if (autres.isEmpty()) emptyMap() else mapOf("autres" to JsonObject(autres.mapValues { objet(it.value) })))).toString()
    private fun objet(values: Map<String, Any>): JsonObject {
        val out = values.filterKeys { it !in EXCLUDED }.mapNotNull { (k, v) ->
            val e: JsonObject? = when (v) {
                is String -> obj("s", JsonPrimitive(v))
                is Boolean -> obj("b", JsonPrimitive(v))
                is Int -> obj("i", JsonPrimitive(v))
                is Long -> obj("l", JsonPrimitive(v))
                is Float -> obj("f", JsonPrimitive(v))
                is Double -> obj("d", JsonPrimitive(v))
                is Set<*> -> obj("set", JsonArray(v.map { JsonPrimitive(it.toString()) }))
                else -> null
            }
            e?.let { k to it }
        }.toMap()
        return JsonObject(out)
    }

    private fun obj(t: String, v: JsonElement) = JsonObject(mapOf("t" to JsonPrimitive(t), "v" to v))

    /** Valeurs lues ; null si ce n'est pas une sauvegarde Lucarne. Les clés exclues sont ignorées même si présentes. */
    fun decode(text: String): Map<String, Any>? = runCatching {
        val root = Json.parseToJsonElement(text).jsonObject
        if (root["format"]?.jsonPrimitive?.content != FORMAT) return null
        lire(root["values"]!!.jsonObject)
    }.getOrNull()
    private fun lire(o: JsonObject): Map<String, Any> =
        o.mapNotNull { (k, e) ->
            if (k in EXCLUDED) return@mapNotNull null
            runCatching {
                val o = e.jsonObject; val v = o["v"]!!
                k to when (o["t"]!!.jsonPrimitive.content) {
                    "s" -> v.jsonPrimitive.content
                    "b" -> v.jsonPrimitive.boolean
                    "i" -> v.jsonPrimitive.int
                    "l" -> v.jsonPrimitive.long
                    "f" -> v.jsonPrimitive.float
                    "d" -> v.jsonPrimitive.double
                    "set" -> v.jsonArray.map { it.jsonPrimitive.content }.toSet()
                    else -> error("type")
                }
            }.getOrNull()
        }.toMap()
    /** À quel profil sont les données, et celles des autres (depuis la 2.3) ; un nom de fichier en dépend : que des empreintes. */
    private val EMPREINTE = Regex("[0-9a-f]{16}(~[a-z0-9]{1,8})?(\\.[0-9a-f]{16})?")
    fun profil(text: String): String? = runCatching { Json.parseToJsonElement(text).jsonObject["profil"]?.jsonPrimitive?.content }.getOrNull()?.takeIf(EMPREINTE::matches)
    fun autres(text: String): Map<String, Map<String, Any>> =
        runCatching { Json.parseToJsonElement(text).jsonObject["autres"]?.jsonObject?.filterKeys(EMPREINTE::matches)?.mapValues { lire(it.value.jsonObject) } }.getOrNull().orEmpty()

    fun date(text: String): Long = runCatching { Json.parseToJsonElement(text).jsonObject["date"]!!.jsonPrimitive.long }.getOrDefault(0L)
}
