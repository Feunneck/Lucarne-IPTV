package io.lucarne.menu

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.math.BigInteger
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.Signature
import java.security.interfaces.RSAPublicKey
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec

/** La clé que la télé reconnaît. Elle reste dans le coffre d'Android, et ne quitte jamais la télé. */
interface Cle { fun publique(): RSAPublicKey; fun signer(jeton: ByteArray): ByteArray }
/** Le coffre d'Android d'abord ; certains boîtiers en ont un en panne, la clé va alors dans l'espace privé de l'appli. */
class CleTele(private val dossier: File) : Cle {
    private class Paire(val pub: RSAPublicKey, val priv: PrivateKey)
    private val paire by lazy { if (!fichier.exists()) runCatching { coffre() }.getOrNull()?.takeIf { p -> runCatching { signe(p, ByteArray(20)) }.isSuccess } ?: logiciel() else logiciel() }
    private val fichier get() = File(dossier, "cle")
    private fun coffre(): Paire { val c = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (!c.containsAlias(NOM)) KeyPairGenerator.getInstance("RSA", "AndroidKeyStore").apply { initialize(KeyGenParameterSpec.Builder(NOM, KeyProperties.PURPOSE_SIGN).setKeySize(2048).setDigests(KeyProperties.DIGEST_NONE).setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1).build()) }.generateKeyPair()
        return Paire(c.getCertificate(NOM).publicKey as RSAPublicKey, c.getKey(NOM, null) as PrivateKey) }
    private fun logiciel(): Paire { val f = KeyFactory.getInstance("RSA")
        val l = if (fichier.exists()) fichier.readLines() else KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair().let { k -> listOf(k.public.encoded, k.private.encoded).map { java.util.Base64.getEncoder().encodeToString(it) } }.also { fichier.writeText(it.joinToString("\n")) }
        val (a, b) = l.map { java.util.Base64.getDecoder().decode(it) }; return Paire(f.generatePublic(X509EncodedKeySpec(a)) as RSAPublicKey, f.generatePrivate(PKCS8EncodedKeySpec(b))) }
    private fun signe(p: Paire, jeton: ByteArray) = Signature.getInstance("NONEwithRSA").run { initSign(p.priv); update(Adb.SHA1 + jeton); sign() }
    override fun publique() = paire.pub
    override fun signer(jeton: ByteArray) = signe(paire, jeton)
    private companion object { const val NOM = "lucarne-adb" }
}

/**
 * Le débogage réseau de la télé, parlé depuis la télé elle-même (127.0.0.1). C'est le seul moyen, sans root, de désactiver une appli du fabricant.
 * Uniquement ce qu'il faut du protocole : se présenter, prouver sa clé, lancer une commande.
 */
class Adb private constructor(private val s: Socket, private val e: DataInputStream, private val o: OutputStream, private val maxi: Int) : AutoCloseable {
    private var suivant = 1
    override fun close() { runCatching { s.close() } }

    /** Lance une commande et rend ce qu'elle a écrit. */
    @Synchronized fun faire(commande: String, delai: Int = 20_000): String {
        s.soTimeout = delai; val moi = suivant++; envoyer(OPEN, moi, 0, ("shell:$commande\u0000").toByteArray()); val r = java.io.ByteArrayOutputStream(); var lui = 0
        while (true) { val m = recevoir(e, maxi); if (m.b != moi && m.cmd != CLSE) continue
            when (m.cmd) { OKAY -> lui = m.a; WRTE -> { lui = m.a; r.write(m.corps); envoyer(OKAY, moi, lui, VIDE) }; CLSE -> { if (m.b != moi) continue; if (lui != 0) envoyer(CLSE, moi, lui, VIDE); return r.toString("UTF-8").replace("\r", "").trimEnd() } } }
    }
    private fun envoyer(cmd: Int, a: Int, b: Int, c: ByteArray) = ecrire(o, cmd, a, b, c)

    enum class Refus { FERME, CHIFFRE, ATTEND, AUTRE }
    class Echec(val refus: Refus, m: String) : IOException(m)
    class Message(val cmd: Int, val a: Int, val b: Int, val corps: ByteArray)

    companion object {
        private fun nom(s: String) = s[0].code or (s[1].code shl 8) or (s[2].code shl 16) or (s[3].code shl 24)
        private val CNXN = nom("CNXN"); private val AUTH = nom("AUTH"); private val OPEN = nom("OPEN"); private val OKAY = nom("OKAY"); private val WRTE = nom("WRTE"); private val CLSE = nom("CLSE"); private val STLS = nom("STLS"); private val VIDE = ByteArray(0)
        /** L'en-tête d'une empreinte SHA-1 en PKCS#1 : la télé attend une signature faite ainsi. */
        internal val SHA1 = intArrayOf(0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14).map { it.toByte() }.toByteArray()

        fun ecrire(o: OutputStream, cmd: Int, a: Int, b: Int, c: ByteArray) { val t = ByteBuffer.allocate(24 + c.size).order(ByteOrder.LITTLE_ENDIAN); t.putInt(cmd).putInt(a).putInt(b).putInt(c.size).putInt(c.sumOf { it.toInt() and 255 }).putInt(cmd.inv()).put(c); o.write(t.array()); o.flush() }
        fun recevoir(e: DataInputStream, maxi: Int): Message { val t = ByteArray(24); e.readFully(t); val b = ByteBuffer.wrap(t).order(ByteOrder.LITTLE_ENDIAN); val cmd = b.int; val x = b.int; val y = b.int; val n = b.int; b.int; if (b.int != cmd.inv() || n < 0 || n > maxi + 4096) throw IOException("réponse inattendue"); return Message(cmd, x, y, ByteArray(n).also { e.readFully(it) }) }

        /** La clé publique dans la forme propre à Android : modulo et constantes de Montgomery, en petits morceaux inversés. */
        fun carte(k: RSAPublicKey, qui: String): ByteArray { val n = k.modulus; val mots = 64; val r32 = BigInteger.ONE.shiftLeft(32); val b = ByteBuffer.allocate(12 + 512).order(ByteOrder.LITTLE_ENDIAN)
            fun gros(v: BigInteger) { var x = v; repeat(mots) { b.putInt(x.toInt()); x = x.shiftRight(32) } }
            b.putInt(mots).putInt(r32.subtract(n.mod(r32).modInverse(r32)).toInt()); gros(n); gros(BigInteger.ONE.shiftLeft(2048).modPow(BigInteger.valueOf(2), n)); b.putInt(k.publicExponent.toInt())
            return (java.util.Base64.getEncoder().encodeToString(b.array()) + " $qui\u0000").toByteArray() }

        /** [demander] : vrai quand l'utilisateur est devant l'écran et peut accepter le message de la télé ; on l'attend alors une minute. */
        fun ouvrir(cle: Cle, demander: Boolean, hote: String = "127.0.0.1", port: Int = 5555): Adb {
            val s = Socket(); try { s.connect(InetSocketAddress(hote, port), 1500) } catch (x: IOException) { s.close(); throw Echec(Refus.FERME, "débogage réseau fermé") }
            try { s.tcpNoDelay = true; s.soTimeout = 5000; val e = DataInputStream(s.getInputStream().buffered(1 shl 16)); val o = s.getOutputStream(); ecrire(o, CNXN, 0x01000000, 256 * 1024, "host::lucarne\u0000".toByteArray()); var signe = false
                while (true) { val m = recevoir(e, 1 shl 20)
                    when (m.cmd) { CNXN -> return Adb(s, e, o, minOf(m.b, 1 shl 20).coerceAtLeast(4096)); STLS -> throw Echec(Refus.CHIFFRE, "débogage sans fil chiffré")
                        AUTH -> if (!signe) { signe = true; ecrire(o, AUTH, 2, 0, cle.signer(m.corps)) } else if (demander) { s.soTimeout = 60_000; ecrire(o, AUTH, 3, 0, carte(cle.publique(), "lucarne@tele")) } else throw Echec(Refus.ATTEND, "accord à donner") } }
            } catch (x: java.net.SocketTimeoutException) { s.close(); throw Echec(Refus.ATTEND, "pas de réponse") } catch (x: Echec) { s.close(); throw x } catch (x: IOException) { s.close(); throw Echec(Refus.AUTRE, x.message ?: "connexion coupée") }
        }
    }
}
