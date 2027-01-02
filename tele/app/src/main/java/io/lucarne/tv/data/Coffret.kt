package io.lucarne.tv.data

import org.json.JSONObject
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Ce que Google garde est illisible sans le code Lucarne : douze caractères tirés au hasard (60 bits), que seuls les appareils de l'utilisateur
 * connaissent. La clé en est tirée par PBKDF2-SHA256, le contenu est chiffré et signé par AES-GCM.
 */
object Coffret {
    private const val ALPHABET = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ"; private const val TOURS = 300_000; private const val SCEAU = "lucarne-coffre-1"
    class Cle(val code: String, val sel: ByteArray, val tours: Int, val cle: ByteArray)

    fun code(): String { val r = SecureRandom(); return String(CharArray(12) { ALPHABET[r.nextInt(32)] }) }
    fun lisible(c: String) = c.chunked(4).joinToString("-")
    /** Tapé en minuscules, avec ou sans tirets ; null s'il n'a pas la bonne forme. */
    fun nettoyer(s: String): String? = s.uppercase().filter { it in ALPHABET }.takeIf { it.length == 12 && s.count(Char::isLetterOrDigit) == 12 }

    fun cle(code: String, sel: ByteArray = ByteArray(16).also { SecureRandom().nextBytes(it) }, tours: Int = TOURS) =
        Cle(code, sel, tours, SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(code.toCharArray(), sel, tours, 256)).encoded)
    private fun machine(mode: Int, k: Cle, n: ByteArray) = Cipher.getInstance("AES/GCM/NoPadding").apply { init(mode, SecretKeySpec(k.cle, "AES"), GCMParameterSpec(128, n)); updateAAD(SCEAU.toByteArray()) }
    private fun b(x: ByteArray) = Base64.getEncoder().encodeToString(x)
    fun fermer(t: String, k: Cle): String { val n = ByteArray(12).also { SecureRandom().nextBytes(it) }
        return JSONObject().put("format", "lucarne-coffre").put("version", 1).put("tours", k.tours).put("sel", b(k.sel)).put("boite", b(n + machine(Cipher.ENCRYPT_MODE, k, n).doFinal(t.toByteArray()))).toString() }

    /** Le fichier tel qu'il est chez Google ; null si ce n'en est pas un. */
    class Ferme(val sel: ByteArray, val tours: Int, private val boite: ByteArray) {
        fun pour(k: Cle) = k.sel.contentEquals(sel) && k.tours == tours
        /** null : mauvais code, ou fichier modifié. */
        fun ouvrir(k: Cle): String? = runCatching { machine(Cipher.DECRYPT_MODE, k, boite.copyOf(12)).doFinal(boite, 12, boite.size - 12).decodeToString() }.getOrNull()
    }
    fun lire(t: String): Ferme? = runCatching { val o = JSONObject(t); require(o.getString("format") == "lucarne-coffre" && o.getInt("version") == 1); val d = Base64.getDecoder()
        // un fichier trafiqué ne doit ni affaiblir la clé, ni occuper l'appareil pendant des heures
        val n = o.getInt("tours"); require(n in 200_000..2_000_000); Ferme(d.decode(o.getString("sel")).also { require(it.size == 16) }, n, d.decode(o.getString("boite")).also { require(it.size > 28) }) }.getOrNull()
}
