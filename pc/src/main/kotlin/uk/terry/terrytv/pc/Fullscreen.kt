package uk.terry.terrytv.pc

import com.sun.jna.Native
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef.HWND
import com.sun.jna.platform.win32.WinUser
import java.awt.Rectangle
import javax.swing.JFrame

/**
 * Borderless full screen without rebuilding the window, because rebuilding it would take the
 * video's drawing area away from the player.
 */
class Fullscreen(private val frame: JFrame) {
    private var style = 0
    private var wasMaximised = false
    private var bounds = Rectangle()

    fun set(on: Boolean) {
        if (!System.getProperty("os.name").startsWith("Windows")) {
            frame.graphicsConfiguration.device.fullScreenWindow = if (on) frame else null
            return
        }
        val hwnd = HWND(Native.getComponentPointer(frame))
        val u = User32.INSTANCE
        if (on) {
            wasMaximised = frame.extendedState and JFrame.MAXIMIZED_BOTH == JFrame.MAXIMIZED_BOTH
            if (wasMaximised) u.ShowWindow(hwnd, WinUser.SW_RESTORE)
            val r = com.sun.jna.platform.win32.WinDef.RECT()
            u.GetWindowRect(hwnd, r)
            bounds = Rectangle(r.left, r.top, r.right - r.left, r.bottom - r.top)
            style = u.GetWindowLong(hwnd, WinUser.GWL_STYLE)
            u.SetWindowLong(hwnd, WinUser.GWL_STYLE, style and (WinUser.WS_CAPTION or WinUser.WS_THICKFRAME).inv())
            val monitor = WinUser.MONITORINFO()
            u.GetMonitorInfo(u.MonitorFromWindow(hwnd, WinUser.MONITOR_DEFAULTTONEAREST), monitor)
            val m = monitor.rcMonitor
            u.SetWindowPos(hwnd, null, m.left, m.top, m.right - m.left, m.bottom - m.top, FLAGS)
        } else {
            u.SetWindowLong(hwnd, WinUser.GWL_STYLE, style)
            u.SetWindowPos(hwnd, null, bounds.x, bounds.y, bounds.width, bounds.height, FLAGS)
            if (wasMaximised) u.ShowWindow(hwnd, WinUser.SW_MAXIMIZE)
        }
    }

    companion object {
        private interface MoreUser32 : com.sun.jna.win32.StdCallLibrary {
            fun EnableWindow(h: HWND, on: Boolean): Boolean
            fun IsWindowEnabled(h: HWND): Boolean
        }

        private val more by lazy { Native.load("user32", MoreUser32::class.java) }

        /**
         * mpv puts a window of its own inside [area]. Switching that off for input lets clicks and
         * the wheel through to [area], and stops it taking the keyboard from the shortcuts.
         */
        fun passInputThrough(area: java.awt.Component) {
            if (!System.getProperty("os.name").startsWith("Windows") || !area.isShowing) return
            val child = User32.INSTANCE.GetWindow(HWND(Native.getComponentPointer(area)), com.sun.jna.platform.win32.WinDef.DWORD(5)) ?: return // GW_CHILD
            if (more.IsWindowEnabled(child)) more.EnableWindow(child, false)
        }

        private const val FLAGS = WinUser.SWP_NOZORDER or WinUser.SWP_FRAMECHANGED or WinUser.SWP_NOOWNERZORDER
    }
}
