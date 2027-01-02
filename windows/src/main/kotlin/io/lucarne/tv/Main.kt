package io.lucarne.tv

import androidx.activity.compose.Retours
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.awt.ComposeDialog
import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.awt.SwingPanel
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.Configuration
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import com.sun.jna.Native
import com.sun.jna.Platform
import io.lucarne.tv.bureau.*
import io.lucarne.tv.data.*
import io.lucarne.tv.lecture.Joueur
import io.lucarne.tv.lecture.Taille
import io.lucarne.tv.ui.LucarneColors
import io.lucarne.tv.ui.PlayerTarget
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okio.Path.Companion.toOkioPath
import java.awt.Canvas
import java.awt.event.KeyEvent as V
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import javax.imageio.ImageIO
import kotlin.concurrent.thread

/** Une seule Lucarne à la fois : la deuxième réveille la première, puis s'en va. */
private object Unique { var reveil: () -> Unit = {}; @Volatile var finit = false
    private fun demander(moi: InetAddress, f: File) = runCatching { Socket(moi, f.readText().trim().toInt()).use { it.soTimeout = 1500; it.getOutputStream().write("lucarne\n".toByteArray()); it.getInputStream().bufferedReader().readLine() } }.getOrNull()
    fun prendre(d: File): Boolean { val f = File(d, "fenetre.txt"); d.mkdirs(); val moi = InetAddress.getLoopbackAddress()
        // celle d'avant finit d'écrire un enregistrement : on attend qu'elle ait terminé
        while (true) when (demander(moi, f)) { "oui" -> return false; "attends" -> Thread.sleep(500); else -> break }
        runCatching { val s = ServerSocket(0, 5, moi); f.writeText("${s.localPort}"); thread(isDaemon = true, name = "une-seule") { while (true) runCatching { s.accept().use { c -> c.soTimeout = 1500; if (c.getInputStream().bufferedReader().readLine() == "lucarne") { c.getOutputStream().write((if (finit) "attends\n" else "oui\n").toByteArray()); if (!finit) reveil() } } } } }; return true } }

private interface Dwm : com.sun.jna.Library { fun DwmSetWindowAttribute(h: com.sun.jna.Pointer, n: Int, v: com.sun.jna.ptr.IntByReference, t: Int): Int }
/** La barre de titre prend la couleur de l'appli (Windows 11), ou du moins le thème sombre (Windows 10). */
private fun sombre(w: java.awt.Window) { if (Platform.isWindows()) runCatching { val d = Native.load("dwmapi", Dwm::class.java); val h = Native.getWindowPointer(w); d.DwmSetWindowAttribute(h, 20, com.sun.jna.ptr.IntByReference(1), 4); d.DwmSetWindowAttribute(h, 35, com.sun.jna.ptr.IntByReference(0x171A0F), 4) } }

/** Là où la fenêtre était, si cet écran est encore branché ; sinon au centre. */
private fun place(sp: android.content.SharedPreferences): WindowPosition { val x = sp.getInt("x", Int.MIN_VALUE); val y = sp.getInt("y", 0); val vu = x != Int.MIN_VALUE && java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices.any { it.defaultConfiguration.bounds.contains(x + 200, y + 20) }; return if (vu) WindowPosition(x.dp, y.dp) else WindowPosition(Alignment.Center) }

fun dossiers(): Triple<File, File, File> { val m = File(System.getProperty("user.home")); val test = System.getProperty("lucarne.dossier")?.let(::File)
    if (test != null) return Triple(test, File(test, "cache"), File(test, "videos"))
    val l = System.getenv("LOCALAPPDATA")?.let(::File) ?: File(m, ".local/share"); val v = if (Platform.isWindows()) runCatching { File(com.sun.jna.platform.win32.Shell32Util.getKnownFolderPath(com.sun.jna.platform.win32.KnownFolders.FOLDERID_Videos)) }.getOrNull() else null; return Triple(File(l, "Lucarne/donnees"), File(l, "Lucarne/cache"), v ?: File(m, "Videos")) }

/** La fenêtre fermée, un enregistrement qui se recolle va au bout avant que tout s'arrête. */
fun main(args: Array<String>) { lancer(args); kotlin.system.exitProcess(0) }

@OptIn(ExperimentalComposeUiApi::class)
internal fun lancer(args: Array<String>) {
    val (d, c, v) = dossiers(); val reduit = "--reduit" in args; if (!Unique.prendre(d)) return
    Journal.poser(d); System.setProperty("sun.awt.noerasebackground", "true")
    val app = LucarneApp(d, c, v); Lectures.app = app; EssaiReel.avant(app)
    SingletonImageLoader.setSafe { x -> coil3.ImageLoader.Builder(x).components { add(OkHttpNetworkFetcherFactory(callFactory = { Http.shared })); add(coil3.map.Mapper<String, String> { u, _ -> PetiteAffiche.small(u).takeIf { it != u } }) }.memoryCache { MemoryCache.Builder().maxSizeBytes(Boitier.profil.images.toLong() shl 20).build() }.diskCache { DiskCache.Builder().directory(File(c, "img").toOkioPath()).maxSizeBytes(Boitier.profil.imagesDisque.toLong() shl 20).build() }.crossfade(150).build() }
    val image = ImageIO.read(app.javaClass.getResource("/icone.png")); val icone = BitmapPainter(image.toComposeImageBitmap())
    application(exitProcessOnExit = false) {
        val sp = remember { reglagesPc(app) }; val ecran = remember { java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds }; val e = rememberWindowState(if (sp.getBoolean("grand", false)) WindowPlacement.Maximized else WindowPlacement.Floating, size = DpSize(sp.getInt("l", 1320).coerceIn(820, 4000).coerceAtMost(ecran.width).dp, sp.getInt("h", 840).coerceIn(560, 3000).coerceAtMost(ecran.height).dp), position = place(sp), isMinimized = reduit)
        var montree by remember { mutableStateOf(true) }; var avant by remember { mutableStateOf(e.placement) }; val tray = rememberTrayState(); val j = app.joueur; val lecteur = remember { EtatLecteur() }
        var bord by remember { mutableStateOf<PleinEcran?>(null) }; var pleinWin by remember { mutableStateOf(false) }; val plein = pleinWin || e.placement == WindowPlacement.Fullscreen
        fun pleinEcran() { val b = bord; if (b != null) { if (b.actif) { b.sortir(); pleinWin = false } else { b.entrer(); pleinWin = true } } else if (plein) e.placement = avant else { avant = e.placement; e.placement = WindowPlacement.Fullscreen } }
        LaunchedEffect(pleinWin) { if (pleinWin) for (t in listOf(60L, 150L, 400L, 1000L)) { delay(t); bord?.tenir() } }
        // la fenêtre flottante : petite, en bas à droite, devant tout le reste ; on retrouve ensuite la même fenêtre qu'avant
        var garde by remember { mutableStateOf<Triple<WindowPlacement, DpSize, WindowPosition>?>(null) }
        fun flotter() { val g = garde; if (g != null) { garde = null; lecteur.flotte = false; e.size = g.second; e.position = g.third; e.placement = g.first }
            else { if (plein) pleinEcran(); garde = Triple(e.placement, e.size, e.position); lecteur.flotte = true; Presence.fenetre?.minimumSize = java.awt.Dimension(360, 230); e.placement = WindowPlacement.Floating; e.size = DpSize(520.dp, 325.dp); e.position = WindowPosition((ecran.x + ecran.width - 540).dp, (ecran.y + ecran.height - 345).dp) } }
        // la taille minimale revient une fois la fenêtre agrandie : avant, elle la bloquerait à cette taille
        LaunchedEffect(lecteur.flotte) { if (!lecteur.flotte) { delay(600); Presence.fenetre?.minimumSize = java.awt.Dimension(820, 560) } }
        SideEffect { lecteur.basculerFlottante = ::flotter }; LaunchedEffect(j.ouvert, j.taille) { if (garde != null && !(j.ouvert && j.taille == Taille.GRAND)) flotter() }
        fun quitter() { Unique.finit = true; if (garde != null) flotter(); if (!plein && e.position is WindowPosition.Absolute) sp.edit().putInt("x", e.position.x.value.toInt()).putInt("y", e.position.y.value.toInt()).apply(); if (!plein) sp.edit().putInt("l", e.size.width.value.toInt()).putInt("h", e.size.height.value.toInt()).putBoolean("grand", e.placement == WindowPlacement.Maximized).apply(); j.fermer(true); j.sansFenetre(); app.phone.stop(); exitApplication() }
        /** Un enregistrement ou un rappel est prévu : la fenêtre se range près de l'horloge au lieu de tout arrêter. */
        fun fermer() { val t = System.currentTimeMillis() / 1000; val attend = j.rec.value != null || Programmes.liste(app).value.isNotEmpty() || app.rappels.any { it.start > t }; if (!attend) { quitter(); return }; if (plein) pleinEcran(); j.fermer(); montree = false; tray.sendNotification(Notification("Lucarne reste ouvert", "Un enregistrement ou un rappel est prévu. Pour tout arrêter : clic droit sur l'icône près de l'horloge, Quitter.")) }
        LaunchedEffect(Unit) { Presence.quitter = { app.scope.launch { quitter() } }; Unique.reveil = { app.scope.launch { montree = true; e.isMinimized = false; Presence.fenetre?.toFront() } }; Avis.montrer = { a, b -> app.scope.launch { if (Presence.active) Dire.mot.value = "$a : $b" else tray.sendNotification(Notification(a, b)) } }
            ReminderAlarms.sonner = { r -> app.scope.launch { ReminderBus.current.value = r; if (!Presence.active) tray.sendNotification(Notification(r.title, "${r.channel}, à ${io.lucarne.tv.ui.hhmm(r.start)}")) } }
            launch { Programmes.veiller(app) }; if (app.phone.state.value.paired.isNotEmpty()) app.phone.start(); launch { while (true) { app.google.synchroniser(); delay(10 * 60_000L) } }; delay(8_000); while (true) { app.updates.check()?.let { Dire.mot.value = "Lucarne ${it.name} est disponible : Réglages, Aide" }; delay(6 * 3600_000L) } }
        if (isTraySupported) Tray(icone, tray, "Lucarne", { montree = true; e.isMinimized = false }) { Item("Ouvrir Lucarne") { montree = true; e.isMinimized = false }; j.rec.collectAsState().value?.let { Item("Arrêter l'enregistrement de « ${it.titre} »") { j.arreterEnregistrement() } }; Separator(); Item("Quitter") { quitter() } }
        Window(::fermer, e, montree, "Lucarne", icone, alwaysOnTop = lecteur.flotte, onKeyEvent = { touchesAppli(it, ::pleinEcran) { if (plein) pleinEcran() } }) {
            LaunchedEffect(Unit) { window.minimumSize = java.awt.Dimension(820, 560); Presence.fenetre = window; sombre(window); if (Platform.isWindows()) bord = runCatching { PleinEcran(window) }.getOrNull(); EssaiReel.detail = { "$bord" }; EssaiReel.lancer(app, window, lecteur, ::quitter) }
            val info = LocalWindowInfo.current; LaunchedEffect(info.isWindowFocused, montree, e.isMinimized) { Presence.active = montree && !e.isMinimized }
            BoxWithConstraints(Modifier.fillMaxSize().background(Nuit).onPointerEvent(PointerEventType.Move, PointerEventPass.Initial) { Clavier.actif = false }.onPointerEvent(PointerEventType.Press, PointerEventPass.Initial) { if (it.buttons.isBackPressed) { Navigation.revenir(); it.changes.forEach { c -> c.consume() } } }) {
                CompositionLocalProvider(LocalContext provides app, LocalConfiguration provides Configuration(maxWidth.value.toInt(), maxHeight.value.toInt())) {
                    Racine(app)
                    val petit = j.ouvert && j.taille == Taille.PETIT; val grand = j.ouvert && j.taille == Taille.GRAND; val l = if (maxWidth > 1100.dp) 384.dp else 300.dp; val cadre = if (petit) Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = 18.dp).width(l) else Modifier
                    if (petit) MiniVue(j, cadre.height(62.dp))
                    // la même vidéo, du plein cadre au coin : la fenêtre de mpv ne fait que changer de taille
                    val toile = remember { Canvas().apply { background = java.awt.Color.BLACK; isFocusable = false; addMouseListener(object : java.awt.event.MouseAdapter() { override fun mouseClicked(x: java.awt.event.MouseEvent) { if (j.taille == Taille.PETIT) j.agrandir() } }) } }
                    SwingPanel(Color.Black, { toile }, if (grand) Modifier.fillMaxSize() else if (petit) Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = 80.dp).size(l, l * 9 / 16) else Modifier.align(Alignment.BottomEnd).size(1.dp))
                    LaunchedEffect(Unit) { while (!toile.isDisplayable) delay(30); delay(50); j.fenetre(Native.getComponentID(toile)); if (reduit && e.isMinimized) montree = false };   // la fenêtre a existé un instant : sans elle, la vidéo ne pourrait pas s'enregistrer
                    SideEffect { toile.isVisible = grand || petit }
                }
            }
            if (j.ouvert && j.taille == Taille.GRAND && montree && !e.isMinimized) Commandes(app, window, lecteur, plein, ::pleinEcran)
        }
    }
    app.recordings.attendre(); app.updates.lancer()
}

/** Une vitre sans bord, posée exactement sur la vidéo : Windows n'accepte pas de dessiner sur l'image elle-même. */
@Composable
private fun Commandes(app: LucarneApp, w: ComposeWindow, lecteur: EtatLecteur, plein: Boolean, pleinEcran: () -> Unit) {
    fun cadre() = runCatching { val p = w.contentPane; java.awt.Rectangle(p.locationOnScreen, p.size) }.getOrNull()
    val pleinIci by rememberUpdatedState(plein)
    // quel que soit l'élément choisi, et même si c'est la fenêtre du dessous que Windows tient pour active
    val pleinEcranIci by rememberUpdatedState(pleinEcran)
    DisposableEffect(Unit) { val k = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager(); val d = java.awt.KeyEventDispatcher { x -> val f = k.focusedWindow; (f === w || f?.owner === w) && touchesLecteur(x, app, lecteur, pleinIci, pleinEcranIci) }; k.addKeyEventDispatcher(d); onDispose { k.removeKeyEventDispatcher(d) } }
    DialogWindow(true, create = { ComposeDialog(w, java.awt.Dialog.ModalityType.MODELESS).apply { isUndecorated = true; isTransparent = true; isResizable = false; title = "Lucarne"; cadre()?.let { bounds = it } } }, dispose = { w.requestFocus(); it.dispose() }) {
        DisposableEffect(Unit) { val f = { cadre()?.let { if (window.bounds != it) window.bounds = it }; Unit }; val o = object : java.awt.event.ComponentAdapter() { override fun componentMoved(x: java.awt.event.ComponentEvent) = f(); override fun componentResized(x: java.awt.event.ComponentEvent) = f() }; w.addComponentListener(o); w.contentPane.addComponentListener(o); window.toFront(); window.requestFocus(); onDispose { w.removeComponentListener(o); w.contentPane.removeComponentListener(o) } }
        LaunchedEffect(plein, lecteur.flotte) { delay(250); window.isAlwaysOnTop = lecteur.flotte; window.toFront(); window.requestFocus() }
        LaunchedEffect(Unit) { while (true) { delay(400); cadre()?.let { if (window.bounds != it) window.bounds = it } } }
        CompositionLocalProvider(LocalContext provides app) { HoteFeuille { LecteurVue(app, lecteur, plein, pleinEcran) { if (plein) pleinEcran(); if (lecteur.flotte) lecteur.basculerFlottante(); app.joueur.reduire() }; Rappel { app.joueur.ouvrir(PlayerTarget.Live(it, io.lucarne.tv.ui.CAT_ALL)) } } }
    }
}

/** Les raccourcis de la vidéo. Rien n'est pris quand un menu est ouvert : les flèches y choisissent une ligne. */
private fun touchesLecteur(k: java.awt.event.KeyEvent, app: LucarneApp, l: EtatLecteur, plein: Boolean, pleinEcran: () -> Unit): Boolean {
    if (k.id != V.KEY_PRESSED) return false; val j = app.joueur; val menu = Retours.pile.size > l.fond; l.montrer()
    if (k.keyCode == V.VK_ESCAPE || k.keyCode == V.VK_BACK_SPACE) { if (Retours.pile.size > l.fond) Retours.revenir() else if (l.liste) l.liste = false else if (plein) pleinEcran() else if (l.flotte) l.basculerFlottante() else j.reduire(); return true }
    if (k.keyCode == V.VK_F11 || k.keyCode == V.VK_F || k.isAltDown && k.keyCode == V.VK_ENTER) { pleinEcran(); return true }
    if (k.keyCode == V.VK_TAB) Clavier.actif = true; if (menu || k.isControlDown || k.isAltDown) return false
    fun son(d: Int) { j.regler(j.volume + d); l.dit = "Volume ${j.volume} %" }; fun saut(s: Int) { j.sauter(s * 1000L); l.dit = (if (s > 0) "+" else "−") + "${kotlin.math.abs(s)} s" }
    when (k.keyCode) { V.VK_SPACE, V.VK_K -> j.basculer(); V.VK_LEFT, V.VK_J -> saut(if (k.isShiftDown) -60 else -10); V.VK_RIGHT -> saut(if (k.isShiftDown) 60 else 10); V.VK_UP -> son(5); V.VK_DOWN -> son(-5); V.VK_M -> { j.couperSon(); l.dit = if (j.muet) "Son coupé" else "Volume ${j.volume} %" }
        V.VK_PAGE_UP -> j.zap(-1); V.VK_PAGE_DOWN -> j.zap(1); V.VK_N -> j.suivant?.let(j::aller); V.VK_L -> if (j.direct || j.episodes.size > 1) l.liste = !l.liste; V.VK_O -> l.menu++; V.VK_P -> l.basculerFlottante(); V.VK_HOME -> if (!j.direct) j.allerA(0); V.VK_END -> j.auDirect(); else -> return false }
    return true
}
/** Les touches hors de la vidéo : les flèches passent d'un élément à l'autre, Échap revient. */
private fun touchesAppli(k: KeyEvent, pleinEcran: () -> Unit, sortir: () -> Unit): Boolean { if (k.type != KeyEventType.KeyDown) return false
    when { k.key == Key.F11 -> pleinEcran(); k.key == Key.Escape -> if (!Navigation.revenir()) sortir(); k.isAltPressed && k.key == Key.DirectionLeft || k.key == Key.Back -> Navigation.revenir(); k.isCtrlPressed && k.key == Key.F -> Onglets.demande.value = 4 to 0
        k.key == Key.Tab -> { Clavier.actif = true; return false }
        k.key == Key.DirectionDown || k.key == Key.DirectionUp || k.key == Key.DirectionLeft || k.key == Key.DirectionRight -> { Clavier.actif = true; return Fleches.aller?.invoke(when (k.key) { Key.DirectionDown -> FocusDirection.Down; Key.DirectionUp -> FocusDirection.Up; Key.DirectionLeft -> FocusDirection.Left; else -> FocusDirection.Right }) ?: false }
        else -> return false }; return true }

object PetiteAffiche { fun small(u: String) = when { "image.tmdb.org" !in u -> u; "/t/p/w600_and_h900_bestv2/" in u -> u.replace("/t/p/w600_and_h900_bestv2/", "/t/p/w342/"); "/t/p/original/" in u -> u.replace("/t/p/original/", "/t/p/w1280/"); else -> u } }

/** Un plantage laisse sa trace dans le dossier de l'appli, sans adresse ni compte ; cinq au plus. */
object Journal { private val SECRET = Regex("""(https?://\S+|\b\d{1,3}(\.\d{1,3}){3}(:\d+)?\b|\b[\w-]+(\.[\w-]+)+[:/]\d{2,5}\b|(?i)[a-z]:\\Users\\[^\\]+)"""); fun poser(d: File) { val p = File(d, "plantages"); Thread.setDefaultUncaughtExceptionHandler { t, e -> runCatching { p.mkdirs(); File(p, "${System.currentTimeMillis()}.txt").writeText("Lucarne ${BuildConfig.VERSION_NAME}, ${System.getProperty("os.name")}, ${t.name}\n" + e.stackTraceToString().replace(SECRET, "[adresse]")); p.listFiles()?.sortedByDescending { it.name }?.drop(5)?.forEach { it.delete() } }; System.err.println(e.stackTraceToString().replace(SECRET, "[adresse]")) } } }
