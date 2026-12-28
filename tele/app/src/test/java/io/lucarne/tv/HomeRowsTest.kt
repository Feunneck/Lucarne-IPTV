package io.lucarne.tv

import io.lucarne.tv.data.HomeRows
import io.lucarne.tv.data.HomeRows.Row
import org.junit.Assert.assertEquals
import org.junit.Test

class HomeRowsTest {
    @Test fun lectureTolerante() {
        assertEquals(HomeRows.DEFAULT, HomeRows.encode(HomeRows.parse(null)))
        // codes inconnus et doublons ignorés, rangées manquantes ajoutées à la fin
        assertEquals("F,-T,R,N,V,S,C", HomeRows.encode(HomeRows.parse("F,-T,X,F")))
    }

    @Test fun deplacerMasquer() {
        val l = HomeRows.parse(HomeRows.OLD_DEFAULT)
        assertEquals("R,F,N,V,T,S,C", HomeRows.DEFAULT)   // : Reprendre, puis les films récents
        assertEquals("F,R,N,V,T,S,C", HomeRows.encode(HomeRows.first(l, Row.FILMS)))
        assertEquals("R,N,V,F,T,S,C", HomeRows.encode(HomeRows.move(l, Row.FILMS, -1)))
        assertEquals("R,N,V,T,F,S,C", HomeRows.encode(HomeRows.move(l, Row.CHANNELS, 1)))
        assertEquals("R,-N,V,T,F,S,C", HomeRows.encode(HomeRows.toggle(l, Row.NEW_EPISODES)))
    }
}
