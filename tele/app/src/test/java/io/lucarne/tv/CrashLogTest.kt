package io.lucarne.tv

import io.lucarne.tv.data.CrashLog
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CrashLogTest {
    /** Aucune adresse (elle contient le compte Xtream) ne doit rester dans un plantage gardé. */
    @Test fun adressesEffacees() {
        val t = CrashLog.format("main", IllegalStateException("échec http://serveur.exemple:8080/user/pass/1.ts depuis 192.168.1.20:5555"), "Test", "5.0")
        assertFalse(t.contains("serveur.exemple")); assertFalse(t.contains("192.168.1.20"))
        assertTrue(t.contains("<adresse>")); assertTrue(t.contains("IllegalStateException"))
    }
}
