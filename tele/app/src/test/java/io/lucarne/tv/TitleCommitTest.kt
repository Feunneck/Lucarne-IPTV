package io.lucarne.tv

import io.lucarne.tv.v2.Item
import io.lucarne.tv.v2.TitleCommit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Règle du titre du grand fond : jamais « texte puis logo » ; le logo n'est montré que s'il est déjà chargé. */
class TitleCommitTest {
    private val base = Item("vod:1", "Titre")
    private val rich = base.copy(logo = "http://x/logo.png", overview = "Synopsis", backdrop = "http://x/b.jpg")

    @Test fun enrichissementEnRetardMontreLeTexteSansLogo() { assertNull(TitleCommit.commit(base, null, false).logo) }
    @Test fun logoPretEstGarde() { assertEquals("http://x/logo.png", TitleCommit.commit(base, rich, true).logo) }
    @Test fun logoPasPretDonneLeTexteMaisGardeLeReste() {
        val c = TitleCommit.commit(base, rich, false)
        assertNull(c.logo); assertEquals("Synopsis", c.overview); assertEquals("http://x/b.jpg", c.backdrop)
    }
    @Test fun resultatTardifNeRemplaceJamaisLeTexteParLeLogo() {
        val shown = TitleCommit.commit(base, null, false)
        val after = TitleCommit.late(rich)
        assertNull(after.logo); assertEquals("Synopsis", after.overview); assertEquals(shown.id, after.id)
    }
    @Test fun lIdentifiantNeChangeJamais() { assertEquals("vod:1", TitleCommit.commit(base, rich, true).id) }
    @Test fun plafondsRaisonnables() { assert(TitleCommit.ENRICH_CAP_MS + TitleCommit.LOGO_CAP_MS <= 700) }
}
