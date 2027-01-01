package io.lucarne.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import io.lucarne.tv.data.Repository
import io.lucarne.tv.data.ServiceStatus
import io.lucarne.tv.data.StreamWatch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@Composable
fun StatusScreen(repo: Repository, catalog: Repository.Catalog, onBack: () -> Unit) {
    androidx.activity.compose.BackHandler { onBack() }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(60); runCatching { first.requestFocus() } }
    var run by remember { mutableIntStateOf(0) }
    var testing by remember { mutableStateOf(true) }
    var internetMs by remember { mutableStateOf<Long?>(null) }
    var serverMs by remember { mutableStateOf<Long?>(null) }
    var info by remember { mutableStateOf<io.lucarne.tv.data.UserInfo?>(null) }
    var serverError by remember { mutableStateOf<String?>(null) }
    var mine by remember { mutableIntStateOf(0) }
    var cleanup by remember { mutableStateOf("…") }
    LaunchedEffect(Unit) { cleanup = runCatching { withContext(Dispatchers.IO) { repo.prefs.cleanupStatus() } }.getOrDefault("—") }
    LaunchedEffect(run) {
        testing = true
        mine = StreamWatch.videoOpen()
        internetMs = withContext(Dispatchers.IO) { timed { probeInternet() } }
        val t0 = System.currentTimeMillis()
        val r = runCatching { withContext(Dispatchers.IO) { repo.client?.authenticate() } }
        serverMs = r.getOrNull()?.let { System.currentTimeMillis() - t0 }
        info = r.getOrNull()
        // cause générique seulement : le message brut peut contenir l'adresse du serveur (jamais à l'écran)
        serverError = when (val e = r.exceptionOrNull()) {
            null -> null
            is java.net.SocketTimeoutException -> "délai dépassé"
            is java.net.UnknownHostException -> "adresse introuvable"
            is io.lucarne.tv.data.XtreamException -> "accès refusé par le serveur"
            else -> "erreur de connexion"
        }
        testing = false
    }
    val v = ServiceStatus.verdict(internetMs, serverMs, info?.activeConnections?.toIntOrNull(), info?.maxConnections?.toIntOrNull(), mine, info?.status)

    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LucarneButton("← Réglages", modifier = Modifier.focusRequester(first)) { onBack() }
            Spacer(Modifier.width(12.dp))
            LucarneButton(if (testing) "Test en cours…" else "↻  Tester à nouveau") { if (!testing) run++ }
            Spacer(Modifier.width(16.dp))
            Text("État du service", fontSize = LucarneType.Body, color = LucarneColors.Muted)
        }
        Spacer(Modifier.height(18.dp))
        val color = when (v.level) { ServiceStatus.Level.OK -> Color(0xFF34D399); ServiceStatus.Level.WARN -> Color(0xFFFBBF24); ServiceStatus.Level.ERROR -> Color(0xFFF87171) }
        Row(Modifier.width(820.dp).background(color.copy(alpha = 0.12f), RoundedCornerShape(14.dp)).padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(14.dp).background(if (testing) LucarneColors.Muted else color, RoundedCornerShape(50)))
            Spacer(Modifier.width(14.dp))
            Text(if (testing) "Test en cours…" else v.text, fontSize = 19.sp, fontWeight = FontWeight.Medium)
        }
        Spacer(Modifier.height(20.dp))
        fun ms(x: Long?) = if (x == null) "ne répond pas" else "répond en $x ms"
        Line("Internet (box, Wi-Fi)", if (testing) "…" else ms(internetMs))
        Line("Serveur du fournisseur", if (testing) "…" else ms(serverMs) + (serverError?.let { " · $it" } ?: ""))
        Line("Abonnement", info?.let { i -> (if (i.status.equals("Active", true)) "actif" else i.status) + (i.expDate?.takeIf { it > 0 }?.let { " · expire le ${dateFr(it)}" } ?: "") } ?: "—")
        Line("Connexions du compte", info?.let { "${it.activeConnections ?: "?"} en cours sur ${it.maxConnections ?: "?"} autorisée(s)" } ?: "—")
        Line("Sur ce boîtier", "$mine flux vidéo ouvert(s) par Lucarne" + if (StreamWatch.maxVideo > 1) " · plus haut : ${StreamWatch.maxVideo}" else "")
        Line("Nettoyage des vus", cleanup)
        Line("Catalogue", repo.catalogUpdatedAt.takeIf { it > 0 }?.let { "mis à jour le ${dateFr(it / 1000)} à ${hhmm(it / 1000)}" } ?: "—")
        Line("Contenu", "${fmtCount(catalog.liveGroups.size)} chaînes · ${fmtCount(catalog.vodGroups.size)} films · ${fmtCount(catalog.seriesGroups.size)} séries")
    }
}

@Composable private fun Line(label: String, value: String) {
    Row(Modifier.padding(vertical = 5.dp)) {
        Text(label, fontSize = LucarneType.BodyLarge, color = LucarneColors.Muted, modifier = Modifier.width(260.dp))
        Text(value, fontSize = LucarneType.BodyLarge)
    }
}

private inline fun timed(block: () -> Boolean): Long? { val t = System.currentTimeMillis(); return if (block()) System.currentTimeMillis() - t else null }

/** Petite page de test d'Android (réponse vide « 204 »), indépendante du fournisseur. */
private fun probeInternet(): Boolean = runCatching {
    val c = java.net.URL("http://connectivitycheck.gstatic.com/generate_204").openConnection() as java.net.HttpURLConnection
    c.connectTimeout = 4_000; c.readTimeout = 4_000; c.instanceFollowRedirects = false
    val code = c.responseCode; c.disconnect(); code == 204
}.getOrDefault(false)
