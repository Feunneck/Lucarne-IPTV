package io.lucarne.tv

import io.lucarne.tv.data.HomeRows
import io.lucarne.tv.data.HomeRows.Row
import org.junit.Assert.assertEquals
import org.junit.Test

class HomeRowsTest {
    @Test fun lectureTolerante() {
        assertEquals(HomeRows.DEFAULT, HomeRows.encode(HomeRows.parse(null)))
        // codes inconnus et doublons ignorés, rangées manquantes ajoutées à la fin
        assertEquals("F,-T,R,N,V,S,C,P,L,B,D,G", HomeRows.encode(HomeRows.parse("F,-T,X,F")))
    }

    @Test fun deplacerMasquer() {
        val l = HomeRows.parse(HomeRows.DEFAULT)
        assertEquals("R,C,P,N,V,L,T,F,S,B,D,G", HomeRows.DEFAULT)   // l'ordre de l'iPhone
        assertEquals("F,R,C,P,N,V,L,T,S,B,D,G", HomeRows.encode(HomeRows.first(l, Row.FILMS)))
        assertEquals("R,C,P,N,V,L,F,T,S,B,D,G", HomeRows.encode(HomeRows.move(l, Row.FILMS, -1)))
        assertEquals("R,P,C,N,V,L,T,F,S,B,D,G", HomeRows.encode(HomeRows.move(l, Row.CHANNELS, 1)))
        assertEquals("R,C,P,-N,V,L,T,F,S,B,D,G", HomeRows.encode(HomeRows.toggle(l, Row.NEW_EPISODES)))
    }
}
