import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.awt.SwingPanel
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*
import com.sun.jna.*
import com.sun.jna.ptr.LongByReference
import java.awt.Canvas
import java.awt.Rectangle
import java.awt.Robot
import java.awt.Toolkit
import java.io.File
import javax.imageio.ImageIO
import kotlin.concurrent.thread

interface Mpv : Library { fun mpv_create(): Pointer; fun mpv_set_option_string(h: Pointer, n: String, v: String): Int; fun mpv_set_option(h: Pointer, n: String, f: Int, d: LongByReference): Int; fun mpv_initialize(h: Pointer): Int; fun mpv_command(h: Pointer, a: Array<String?>): Int; fun mpv_get_property_string(h: Pointer, n: String): Pointer? }
val win = System.getProperty("os.name").startsWith("Win")
val mpv: Mpv by lazy { Native.load(if (win) "libmpv-2" else "mpv", Mpv::class.java, mapOf(Library.OPTION_STRING_ENCODING to "UTF-8")) }
fun lire(c: Canvas): Pointer { val h = mpv.mpv_create(); println("wid " + mpv.mpv_set_option(h, "wid", 4, LongByReference(Native.getComponentID(c))))
    for ((k, v) in mapOf("vo" to if (win) "gpu-next,gpu" else "x11", "gpu-context" to if (win) "d3d11" else "auto", "d3d11-warp" to "auto", "hwdec" to "auto-safe", "log-file" to "mpv.log", "ao" to "null", "msg-level" to "all=v")) println("$k " + mpv.mpv_set_option_string(h, k, v))
    println("init " + mpv.mpv_initialize(h)); println("load " + mpv.mpv_command(h, arrayOf("loadfile", "av://lavfi:testsrc2=size=1280x720:rate=30", null))); return h }

@Composable fun Commandes() = Box(Modifier.fillMaxSize()) {
    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(160.dp).background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xE6101A17)))))
    Box(Modifier.align(Alignment.BottomCenter).padding(30.dp).background(Color(0xFFF8D987), RoundedCornerShape(50)).padding(24.dp, 12.dp)) { BasicText("Commandes par-dessus", style = TextStyle(Color.Black, 22.sp)) }
}
fun photo(n: String) { val s = Toolkit.getDefaultToolkit().screenSize; ImageIO.write(Robot().createScreenCapture(Rectangle(s)), "png", File(n)); println("photo $n $s") }
fun main(a: Array<String>) {
    val mode = a.firstOrNull() ?: "fenetre"; if (mode == "melange") System.setProperty("compose.interop.blending", "true")
    var h: Pointer? = null
    thread { Thread.sleep(9000); runCatching { println("vo " + mpv.mpv_get_property_string(h!!, "current-vo")?.getString(0) + " " + mpv.mpv_get_property_string(h!!, "time-pos")?.getString(0)) }; runCatching { photo("$mode.png") }.onFailure { println(it) }; println("api " + System.getProperty("skiko.renderApi")); Runtime.getRuntime().halt(0) }
    val c = Canvas().apply { background = java.awt.Color.BLACK }
    application {
        val e = rememberWindowState(size = DpSize(900.dp, 560.dp), position = WindowPosition(40.dp, 40.dp))
        Window(::exitApplication, e, title = "Essai") {
            LaunchedEffect(Unit) { kotlinx.coroutines.delay(800); h = lire(c) }
            Box(Modifier.fillMaxSize().background(Color(0xFF0F1A17))) { SwingPanel(factory = { c }, modifier = Modifier.padding(40.dp).fillMaxSize()); if (mode == "melange") Box(Modifier.padding(40.dp)) { Commandes() } }
        }
        if (mode == "fenetre") Window({}, rememberWindowState(size = DpSize(820.dp, 440.dp), position = WindowPosition(80.dp, 110.dp)), undecorated = true, transparent = true, resizable = false, alwaysOnTop = true) { Commandes() }
    }
}
