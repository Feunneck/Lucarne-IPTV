package io.lucarne.tv

import io.lucarne.tv.data.Secret
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Sur PC, pas de magasin de clés Android : les replis qui garantissent « sans perte » doivent jouer. */
class SecretTest {
    @Test fun sansMagasinDeClesLaValeurResteEnClair() = assertEquals("abc", Secret.seal("abc"))
    @Test fun valeurEnClairRendueTelleQuelle() = assertEquals("abc", Secret.open("abc"))
    @Test fun valeurChiffreeIllisibleDonneNull() = assertNull(Secret.open("enc1:pas-du-base64"))
    @Test fun videResteVide() = assertEquals("", Secret.seal(""))
}
