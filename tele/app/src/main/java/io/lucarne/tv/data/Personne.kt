package io.lucarne.tv.data

import kotlinx.serialization.json.*

/** Une personne du foyer : ses favoris, ses reprises, ses vus et ses catégories masquées sont à elle. Le principal a un identifiant vide. */
data class Personne(val id: String, val nom: String, val couleur: Int = 0, val enfant: Boolean = false) {
    val initiale get() = nom.trim().take(1).uppercase().ifEmpty { "?" }
    companion object {
        val PRINCIPAL = Personne("", "Moi")
        const val MAX = 6
        /** Le profil principal, dès qu'on lui a donné un prénom. */
        fun moi(l: List<Personne>) = l.firstOrNull { it.id.isEmpty() && it.nom != PRINCIPAL.nom }
        fun moi(o: org.json.JSONObject?): Personne? { val n = o?.optString("nom").orEmpty().trim().take(24); return if (n.isEmpty()) null else Personne("", n, o!!.optInt("couleur").coerceIn(0, TEINTES.size - 1)) }
        /** Teintes des pastilles : paille, volet, brique, ciel, mauve, sable. */
        val TEINTES = listOf(0xFFF8D987, 0xFF8FC2AB, 0xFFEB9A5E, 0xFF8FB8DE, 0xFFC4A6E0, 0xFFD9C3A0)
        fun lire(s: String?): List<Personne> = runCatching { Json.parseToJsonElement(s!!).jsonArray.map { it.jsonObject }.map { o -> Personne(o["id"]!!.jsonPrimitive.content, o["nom"]!!.jsonPrimitive.content, o["couleur"]?.jsonPrimitive?.intOrNull ?: 0, o["enfant"]?.jsonPrimitive?.booleanOrNull == true) } }
            .getOrDefault(emptyList()).filter { it.id.isEmpty() || Regex("[a-z0-9]{1,8}").matches(it.id) }.distinctBy { it.id }.let { l -> if (l.any { it.id.isEmpty() }) l else listOf(PRINCIPAL) + l }
        fun ecrire(l: List<Personne>) = JsonArray(l.map { JsonObject(mapOf("id" to JsonPrimitive(it.id), "nom" to JsonPrimitive(it.nom), "couleur" to JsonPrimitive(it.couleur), "enfant" to JsonPrimitive(it.enfant))) }).toString()
        fun active(l: List<Personne>, id: String?) = l.firstOrNull { it.id == id.orEmpty() } ?: l.first { it.id.isEmpty() }
        fun neuve(l: List<Personne>, nom: String, enfant: Boolean) = Personne(java.util.UUID.randomUUID().toString().filter(Char::isLetterOrDigit).take(6), nom.trim().take(24), (TEINTES.indices.firstOrNull { c -> l.none { it.couleur == c } } ?: l.size % TEINTES.size), enfant)
        /** La même personne sur la télé et le téléphone se reconnaît à son prénom : les reprises ne se mélangent pas. */
        fun cle(p: Personne) = if (p.id.isEmpty()) "" else "~" + Search.norm(p.nom.lowercase().replace("ß", "ss"))   // comme l'iPhone
    }
}
