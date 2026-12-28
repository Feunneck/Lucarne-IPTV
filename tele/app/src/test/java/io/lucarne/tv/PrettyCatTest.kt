package io.lucarne.tv

import io.lucarne.tv.ui.prettyCat
import org.junit.Assert.assertEquals
import org.junit.Test

class PrettyCatTest {
    @Test fun casseNormale() {
        assertEquals("Films en 4K (HDR) !", prettyCat("FILMS EN 4K (HDR) !"))
        assertEquals("Films Récemment Ajoutés", prettyCat("FILMS RÉCEMMENT AJOUTÉS"))
        assertEquals("FR TV (France)", prettyCat("FR TV (France)"))          // déjà en casse mixte
        assertEquals("100% Dolby Vision", prettyCat("100% DOLBY VISION"))
        assertEquals("UHD IMAX", prettyCat("UHD IMAX"))
        assertEquals("Animation · Famille", prettyCat("ANIMATION | FAMILLE"))
        assertEquals("Pluto TV (France)", prettyCat("PLUTO TV (FRANCE)"))
        assertEquals("Films de fin d'Année", prettyCat("FILMS DE FIN D'ANNÉE"))
        assertEquals("FR TV Cinema FHD (Dolby Digital)", prettyCat("FR TV Cinema FHD ( Dolby Digital)"))
        assertEquals("Ligue 1+ France · DAZN", prettyCat("LIGUE 1+ FRANCE | DAZN"))
        assertEquals("Belges (FR-Sports-Flamand)", prettyCat("BELGES (FR-SPORTS-FLAMAND)"))
        assertEquals("3D (MULTI)", prettyCat("3D (MULTI)"))
    }
}