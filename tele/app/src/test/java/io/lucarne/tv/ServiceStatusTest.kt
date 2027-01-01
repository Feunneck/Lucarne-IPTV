package io.lucarne.tv

import io.lucarne.tv.data.ServiceStatus
import io.lucarne.tv.data.ServiceStatus.Level
import org.junit.Assert.assertEquals
import org.junit.Test

class ServiceStatusTest {
    @Test fun sansInternet() = assertEquals(Level.ERROR, ServiceStatus.verdict(null, null, null, null, 0).level)
    @Test fun fournisseurEnPanne() = assertEquals(Level.ERROR, ServiceStatus.verdict(80, null, null, null, 0).level)
    @Test fun abonnementExpire() = assertEquals(Level.ERROR, ServiceStatus.verdict(80, 200, 0, 2, 0, "Expired").level)
    @Test fun connexionsPrisesAilleurs() = assertEquals(Level.WARN, ServiceStatus.verdict(80, 200, 2, 2, 0, "Active").level)
    @Test fun maPropreConnexionNeComptePas() = assertEquals(Level.OK, ServiceStatus.verdict(80, 200, 1, 1, 1, "Active").level)
    @Test fun lent() = assertEquals(Level.WARN, ServiceStatus.verdict(80, 4_500, 0, 2, 0, "Active").level)
}
