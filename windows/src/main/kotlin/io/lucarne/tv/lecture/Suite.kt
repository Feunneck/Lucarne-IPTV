package io.lucarne.tv.lecture

import android.content.Context
import io.lucarne.tv.data.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File

/** Garde la position ; au bout de 94 %, le titre est vu et la suite se propose. */
fun garderPosition(repo: Repository, cle: String, sid: Int, ep: Episode?, suivant: Episode?, p: Long, d: Long, titre: String, sous: String, image: String?) {
    val vu = FinDeTitre.atteinte(p, d); val g = repo.catalog?.seriesGroupById?.get(sid)?.key
    CoroutineScope(Dispatchers.IO).launch {
        if (vu) { repo.prefs.markWatched(cle); repo.prefs.removeContinue(cle); if (ep != null && g != null) repo.prefs.markWatched(Prefs.sharedEpisodeKey(g, ep.season, ep.number)) }
        when { vu && suivant != null -> repo.prefs.saveNextEpisode("ep:$sid:${suivant.id}", titre, image, "S${suivant.season} E${suivant.number} · ${suivant.title}"); vu -> repo.prefs.removeContinueAll(cle); else -> repo.prefs.savePosition(cle, p, d, titre, image, sous) }
    }
}
/** Sous-titres ajoutés depuis OpenSubtitles : un fichier par titre. */
object SousTitres {
    private fun dossier(ctx: Context) = File(ctx.filesDir, "sous-titres").apply { mkdirs() }
    private fun fichier(ctx: Context, cle: String) = File(dossier(ctx), cle.replace(':', '-') + ".srt")
    fun pret(ctx: Context, cle: String): File? = fichier(ctx, cle).takeIf { it.exists() }
    fun poser(ctx: Context, cle: String, srt: String) { fichier(ctx, cle).writeText(srt); dossier(ctx).listFiles().orEmpty().sortedByDescending { it.lastModified() }.drop(200).forEach { it.delete() } }
    fun oter(ctx: Context, cle: String) { fichier(ctx, cle).delete() }
}
