package io.lucarne.tv

import io.lucarne.tv.data.Updates
import io.lucarne.tv.lecture.Enregistrements
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class EnregistrementsTest {
    private fun neuf(d: File) = Enregistrements(File(d, "v"), File(d, "index.json"))
    @Test fun apresUnPlantage() { val d = dossierEssai(); val a = neuf(d); val (f, _) = a.commencer("Film : le « soir » ?", "Une/Deux", null, "k", 0); f!!.writeBytes(ByteArray(250_000) { 1 }); a.suite()!!; a.suite()!!.writeBytes(ByteArray(9) { 2 })
        // rien n'est terminé proprement : la session suivante retrouve tout
        val b = neuf(d); b.charger(); val r = b.list.value.single(); assertEquals(250_009L, r.bytes); assertEquals(1, File(d, "v").listFiles()!!.size); assertEquals("Film : le « soir » ?", r.title) }
    @Test fun nomsDistincts() { val d = dossierEssai(); val a = neuf(d); val f = a.commencer("A", "B", null, "k", 0).first!!; f.writeBytes(ByteArray(250_000)); a.terminer(); a.attendre(); val g = a.commencer("A", "B", null, "k", 0).first!!; assertNotEquals(f.name, g.name); assertEquals(1, a.list.value.size) }
    @Test fun miseAJour() { val h = "a".repeat(64); assertEquals(14, Updates.parse("""{"code":14,"nom":"3.1","notes":"","sha256":"$h","fichier":"Lucarne-Windows.exe"}""")!!.code); assertNull(Updates.parse("""{"code":14,"nom":"3.1","sha256":"$h","fichier":"../x.exe"}""")); assertNull(Updates.parse("""{"code":14,"nom":"3.1","sha256":"court","fichier":"x.exe"}""")) }
}
