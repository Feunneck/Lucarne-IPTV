package io.lucarne.tv.bureau

import com.sun.jna.Native
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef
import com.sun.jna.platform.win32.WinUser

/** Le plein écran de Windows : la même fenêtre, sans bord ni titre, étendue à tout l'écran où elle se trouve, barre des tâches comprise. */
class PleinEcran(w: java.awt.Window) {
    private val h = WinDef.HWND(Native.getWindowPointer(w)); private val u = User32.INSTANCE; private var style = 0; private val place = WinUser.WINDOWPLACEMENT()
    private val bord = WinUser.WS_CAPTION or WinUser.WS_THICKFRAME
    val actif get() = style != 0
    fun entrer() { if (actif) return; u.GetWindowPlacement(h, place); style = u.GetWindowLong(h, WinUser.GWL_STYLE); tenir() }
    /** Java remet parfois le bord en réagissant au changement de taille : on vérifie après coup. */
    fun tenir() { if (!actif) return; val s = u.GetWindowLong(h, WinUser.GWL_STYLE); val m = WinUser.MONITORINFO(); u.GetMonitorInfo(u.MonitorFromWindow(h, WinUser.MONITOR_DEFAULTTONEAREST), m); val r = WinDef.RECT(); u.GetWindowRect(h, r); val e = m.rcMonitor
        if (s and bord == 0 && r.left == e.left && r.top == e.top && r.right == e.right && r.bottom == e.bottom) return
        u.SetWindowLong(h, WinUser.GWL_STYLE, style and bord.inv() and WinUser.WS_MAXIMIZE.inv()); u.SetWindowPos(h, WinDef.HWND(com.sun.jna.Pointer(0)), e.left, e.top, e.right - e.left, e.bottom - e.top, 0x0020 or 0x0200 or 0x0040) }
    fun sortir() { if (!actif) return; u.SetWindowLong(h, WinUser.GWL_STYLE, style); style = 0; u.SetWindowPlacement(h, place); u.SetWindowPos(h, null, 0, 0, 0, 0, 0x0020 or 0x0001 or 0x0002 or 0x0004) }
    override fun toString() = "style=${Integer.toHexString(u.GetWindowLong(h, WinUser.GWL_STYLE))} " + WinDef.RECT().also { u.GetWindowRect(h, it) }.let { "${it.left},${it.top},${it.right},${it.bottom}" }
}
