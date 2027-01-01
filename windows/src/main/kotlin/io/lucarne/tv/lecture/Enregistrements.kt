package io.lucarne.tv.lecture

import io.lucarne.tv.data.Recording
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Les émissions enregistrées : de vrais fichiers dans Vidéos › Lucarne, lisibles avec n'importe quel lecteur. */
class Enregistrements(val dossier: File, private val index: File) {
    data class Direct(val id: String, val cle: String, val titre: String, val debut: Long, val fin: Long)
    private val _liste = MutableStateFlow(emptyList<Recording>()); val list: StateFlow<List<Recording>> = _liste
    private val _direct = MutableStateFlow<Direct?>(null); val live: StateFlow<Direct?> = _direct
    private val noms = HashMap<String, String>(); private var enCours: Recording? = null

    fun file(id: String): File = File(dossier, synchronized(noms) { noms[id] } ?: "$id.ts")
    fun charger() { runCatching { val a = JSONArray(index.readText()); _liste.value = (0 until a.length()).mapNotNull { i -> val o = a.getJSONObject(i); val id = o.getString("id"); synchronized(noms) { noms[id] = o.getString("fichier") }; val f = file(id); orphelines(f)
        if (!f.exists() || f.length() < 200_000) null else Recording(id, o.getString("titre"), o.getString("chaine"), o.optString("logo").ifBlank { null }, o.getLong("debut"), o.optLong("duree").takeIf { it > 0 } ?: maxOf(1000L, f.lastModified() - o.getLong("debut")), f.length(), o.optLong("position")) }.sortedByDescending { it.start } } }
    private fun garder(enCours: Recording? = null) { runCatching { index.parentFile.mkdirs(); val t = File(index.path + ".tmp"); t.writeText(JSONArray((listOfNotNull(enCours) + _liste.value).map { r -> JSONObject().put("id", r.id).put("fichier", noms[r.id] ?: "${r.id}.ts").put("titre", r.title).put("chaine", r.channel).put("logo", r.icon ?: "").put("debut", r.start).put("duree", r.durationMs).put("position", r.position) }).toString()); java.nio.file.Files.move(t.toPath(), index.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING) } }
    /** Le fichier où écrire, ou la raison pour laquelle c'est impossible. */
    fun commencer(titre: String, chaine: String, logo: String?, cle: String, fin: Long): Pair<File?, String?> {
        dossier.mkdirs(); if (dossier.usableSpace < 2L shl 30) return null to "Il faut au moins 2 Go libres pour enregistrer."
        val t = System.currentTimeMillis(); val id = "$t"; val jour = java.text.SimpleDateFormat("yyyy-MM-dd HH'h'mm", java.util.Locale.FRANCE).format(t)
        val nom = "$titre - $chaine - $jour".map { if (it in "\\/:*?\"<>|" || it.code < 32) ' ' else it }.joinToString("").replace(Regex(" +"), " ").trim().trimEnd('.').take(150).let { b -> generateSequence(1) { it + 1 }.map { if (it == 1) "$b.ts" else "$b ($it).ts" }.first { !File(dossier, it).exists() } }
        synchronized(noms) { noms[id] = nom }; val r = Recording(id, titre, chaine, logo, t, 0, 0); enCours = r; garder(r);   // noté tout de suite : un plantage ne le fait pas perdre
        _direct.value = Direct(id, cle, titre, t, fin); return file(id) to null
    }
    private val suites = ArrayList<File>()
    /** Après une coupure, mpv repart d'un fichier vide : la suite s'écrit à part, et se recolle à la fin. */
    fun suite(): File? { val d = _direct.value ?: return null; return File(dossier, file(d.id).name.removeSuffix(".ts") + " - suite ${suites.size + 1}.ts").also { suites += it } }
    fun terminer() { val d = _direct.value ?: return; _direct.value = null; val f = file(d.id); val r = enCours; enCours = null; val l = suites.toList(); suites.clear(); val fin = System.currentTimeMillis()
        fun noter() { synchronized(this) { if (f.length() < 200_000) f.delete() else if (r != null) _liste.value = listOf(r.copy(durationMs = fin - d.debut, bytes = f.length())) + _liste.value; garder(enCours) } }
        // mpv écrit par blocs et vide le dernier en fermant le fichier ; puis les morceaux se recollent. À part, car une longue émission pèse des gigaoctets ;
        // l'appli attend la fin avant de se fermer
        travaux += kotlin.concurrent.thread(name = "recoller") { var n = -1L; var i = 0; do { n = taille(f, l); Thread.sleep(400) } while (taille(f, l) != n && i++ < 20)
            runCatching { if (l.any { it.exists() }) java.io.FileOutputStream(f, true).use { o -> for (s in l) if (s.exists()) { s.inputStream().use { it.copyTo(o, 1 shl 20) }; s.delete() } } }; noter() } }
    private val travaux = java.util.concurrent.CopyOnWriteArrayList<Thread>()
    fun attendre() { travaux.forEach { it.join() } }
    /** Après un plantage ou une coupure de courant, les suites restées à part se recollent à l'ouverture. */
    private fun orphelines(f: File) { val b = f.name.removeSuffix(".ts") + " - suite "; val l = dossier.listFiles { x -> x.name.startsWith(b) && x.name.endsWith(".ts") }.orEmpty().sortedBy { it.name.removePrefix(b).removeSuffix(".ts").toIntOrNull() ?: 0 }
        if (l.isNotEmpty()) runCatching { java.io.FileOutputStream(f, true).use { o -> for (s in l) { s.inputStream().use { it.copyTo(o, 1 shl 20) }; s.delete() } } } }
    private fun taille(f: File, l: List<File>) = f.length() + l.sumOf { it.length() }
    fun savePosition(id: String, ms: Long) { _liste.value = _liste.value.map { if (it.id == id) it.copy(position = ms) else it }; garder(enCours) }
    fun delete(id: String) { if (_direct.value?.id == id) return; if (!file(id).delete() && file(id).exists()) return; _liste.value = _liste.value.filter { it.id != id }; garder(enCours) }
}
