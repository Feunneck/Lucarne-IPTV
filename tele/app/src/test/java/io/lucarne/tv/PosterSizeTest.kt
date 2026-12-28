package io.lucarne.tv

import org.junit.Assert.assertEquals
import org.junit.Test

class PosterSizeTest {
    @Test fun afficheTmdbReduite() = assertEquals("https://image.tmdb.org/t/p/w342/abc.jpg",
        PosterSize.small("https://image.tmdb.org/t/p/w600_and_h900_bestv2/abc.jpg"))
    @Test fun fondsEtAutresInchanges() {
        assertEquals("https://image.tmdb.org/t/p/w1280/abc.jpg", PosterSize.small("https://image.tmdb.org/t/p/w1280/abc.jpg"))
        assertEquals("http://exemple.test/logo.png", PosterSize.small("http://exemple.test/logo.png"))
    }
}
