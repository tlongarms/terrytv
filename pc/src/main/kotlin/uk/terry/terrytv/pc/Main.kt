package uk.terry.terrytv.pc

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.ComposePanel
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import com.sun.jna.Native
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import okio.Path.Companion.toOkioPath
import uk.terry.terrytv.BuildConfig
import uk.terry.terrytv.data.Net
import uk.terry.terrytv.ui.AppViewModel
import uk.terry.terrytv.ui.Screen
import uk.terry.terrytv.ui.TT
import uk.terry.terrytv.ui.TerryTheme
import uk.terry.terrytv.ui.VodKind
import uk.terry.terrytv.ui.hhmm
import java.awt.Canvas
import java.awt.Dimension
import java.awt.KeyboardFocusManager
import java.awt.MouseInfo
import java.awt.Rectangle
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent
import java.awt.event.KeyEvent
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.awt.event.MouseWheelEvent
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.imageio.ImageIO
import javax.swing.JFrame
import javax.swing.JLayeredPane
import javax.swing.JOptionPane
import javax.swing.SwingUtilities
import javax.swing.Timer

/**
 * The window. The picture is drawn by the graphics card into its own area ([video]); the screens
 * and controls are separate panes placed around it, or over it in full screen.
 */
class PcApp(dir: File) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val prefs = PcPrefs(dir)
    val vm = AppViewModel(Application(dir, BuildConfig.APPLICATION_ID, BuildConfig.VERSION_NAME))
    val playback = Playback(vm, scope, prefs)

    /** Where Home wants the preview, in its own pixels; null when it is not showing. */
    var previewBounds by mutableStateOf<Rect?>(null)
    var side by mutableStateOf<Side?>(null)
    var fullscreen by mutableStateOf(false)
        private set
    private var density by mutableStateOf(1f)
    private var stripShown by mutableStateOf(true)
    private var digits by mutableStateOf("")
    private var digitsJob: Job? = null
    private var lastPointer = java.awt.Point()
    private var lastMove = 0L

    private val frame = JFrame("TerryTV")
    private val fullscreenMode = Fullscreen(frame)
    private val video = Canvas().apply { background = java.awt.Color.BLACK; setSize(640, 360) } // never empty, or mpv can't set up its drawing
    private val noCursor = java.awt.Toolkit.getDefaultToolkit().createCustomCursor(
        java.awt.image.BufferedImage(16, 16, java.awt.image.BufferedImage.TYPE_INT_ARGB), java.awt.Point(), "none",
    )
    private val main = ComposePanel()
    private val strip = ComposePanel()
    private val sidePane = ComposePanel()
    private val panes = JLayeredPane().apply { background = java.awt.Color(7, 11, 22); isOpaque = true }
    private val watching get() = vm.screen.value == Screen.Player || vm.screen.value == Screen.VodPlayer

    fun open() {
        frame.iconImage = ImageIO.read(PcApp::class.java.getResource("/icon.png"))
        frame.contentPane = panes
        frame.contentPane.preferredSize = Dimension(prefs.int("width", 1360), prefs.int("height", 800))
        frame.minimumSize = Dimension(1040, 620)
        frame.defaultCloseOperation = JFrame.DO_NOTHING_ON_CLOSE
        panes.add(main, 0 as Integer)
        panes.add(video, 10 as Integer)
        panes.add(strip, 20 as Integer)
        panes.add(sidePane, 20 as Integer)
        main.setContent { TerryTheme { density = LocalDensity.current.density; MainPane() } }
        strip.setContent { TerryTheme { ControlStrip(this) } }
        sidePane.setContent { TerryTheme { SidePanel(this) } }
        panes.addComponentListener(object : ComponentAdapter() {
            override fun componentResized(e: ComponentEvent) = arrange()
        })
        frame.pack()
        val at = Rectangle(prefs.int("x", -1), prefs.int("y", -1), frame.width, 40)
        val onScreen = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices.any { it.defaultConfiguration.bounds.contains(at.x + at.width / 2, at.y + 20) }
        if (at.x >= 0 && onScreen) frame.setLocation(at.x, at.y) else frame.setLocationRelativeTo(null)
        frame.isVisible = true
        if (prefs.int("maximised", 0) == 1) frame.extendedState = JFrame.MAXIMIZED_BOTH
        arrange()

        try {
            playback.attach(Native.getComponentID(video))
        } catch (e: Throwable) {
            JOptionPane.showMessageDialog(frame, "The video player could not start, so TerryTV can't play anything.\n${e.message}", "TerryTV", JOptionPane.ERROR_MESSAGE)
        }
        wire()
        vm.onAppResumed()
    }

    private fun wire() {
        // Anything that changes what goes where.
        scope.launch {
            combine(vm.screen, playback.live, playback.vod, snapshotFlow { listOf(previewBounds, side, fullscreen, stripShown, Covers.count, density) }) { s, _, _, _ -> s }
                .collect { s ->
                    if (s != Screen.Player && s != Screen.VodPlayer) side = null
                    arrange()
                    // Whatever had the keyboard may just have gone; the shortcuts need it to be somewhere.
                    if (watching && side == null && !strip.isAncestorOf(frame.mostRecentFocusOwner)) video.requestFocusInWindow()
                }
        }
        // The app's own messages can't show over the picture; the player draws them there.
        scope.launch { vm.toast.collect { if (it != null && watching) playback.say(it) } }
        scope.launch {
            playback.clicks.collect { (_, what) -> onVideoClick(what) }
        }
        val mouse = object : MouseAdapter() {
            override fun mousePressed(e: MouseEvent) = onVideoClick(
                if (SwingUtilities.isRightMouseButton(e)) "video-menu" else if (e.clickCount == 2) "video-double" else "video-click",
            )
            override fun mouseWheelMoved(e: MouseWheelEvent) = playback.setVolume(playback.volume.value - e.wheelRotation * 5)
        }
        video.addMouseListener(mouse)
        video.addMouseWheelListener(mouse)
        KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(::onKey)
        Timer(150) { watchPointer() }.start()
        frame.addWindowListener(object : WindowAdapter() {
            override fun windowClosing(e: WindowEvent) = quit()
            override fun windowActivated(e: WindowEvent) = vm.onAppResumed()
        })
    }

    private fun arrange() {
        val w = panes.width
        val h = panes.height
        if (w <= 0 || h <= 0) return
        main.setBounds(0, 0, w, h)
        val bounds = previewBounds
        if (watching) {
            val sideW = if (side != null) SIDE else 0
            if (fullscreen) {
                show(video, Rectangle(0, 0, w, h))
                show(strip, Rectangle(0, h - STRIP, w, STRIP).takeIf { stripShown })
                show(sidePane, Rectangle(w - sideW, 0, sideW, h - STRIP).takeIf { side != null })
            } else {
                show(video, Rectangle(0, 0, w - sideW, h - STRIP))
                show(strip, Rectangle(0, h - STRIP, w, STRIP))
                show(sidePane, Rectangle(w - sideW, 0, sideW, h - STRIP).takeIf { side != null })
            }
        } else {
            show(strip, null)
            show(sidePane, null)
            val preview = vm.screen.value == Screen.Home && playback.live.value != null && Covers.count == 0 && bounds != null
            show(video, if (!preview) null else Rectangle((bounds!!.left / density).toInt(), (bounds.top / density).toInt(), (bounds.width / density).toInt(), (bounds.height / density).toInt()))
        }
        panes.validate()
    }

    private fun show(c: java.awt.Component, at: Rectangle?) {
        if (at != null && c.bounds != at) c.bounds = at
        if (c.isVisible != (at != null)) c.isVisible = at != null
    }

    private fun onVideoClick(what: String) {
        when (what) {
            "video-double" -> when {
                vm.screen.value == Screen.Home -> playback.live.value?.let { vm.play(it) }
                watching -> toggleFullscreen()
            }
            "video-menu" -> if (watching) toggleSide(Side.Options)
        }
    }

    /** In full screen the controls come up when the mouse moves and go away after a moment. */
    private fun watchPointer() {
        val p = MouseInfo.getPointerInfo()?.location ?: return
        val now = System.currentTimeMillis()
        if (p != lastPointer) { lastPointer = p; lastMove = now; vm.touch() }
        val s = playback.state.value
        val overStrip = strip.isShowing && Rectangle(strip.locationOnScreen, strip.size).contains(p)
        stripShown = now - lastMove < 2_500 || overStrip || side != null || s.paused || s.error != null || s.loading ||
            vm.nextUp.value != null || vm.dueReminder.value != null
        video.cursor = if (watching && fullscreen && !stripShown) noCursor else null
        Fullscreen.passInputThrough(video)
    }

    fun toggleSide(s: Side) { side = if (side == s) null else s }

    fun toggleFullscreen() {
        fullscreen = !fullscreen
        lastMove = 0
        fullscreenMode.set(fullscreen)
        SwingUtilities.invokeLater(::arrange)
    }

    fun leavePlayer() {
        if (fullscreen) toggleFullscreen()
        if (vm.screen.value == Screen.VodPlayer) {
            if (vm.nextUp.value != null) vm.cancelNextUp() else vm.closeVodPlayer()
        } else vm.goHome()
    }

    private fun onKey(e: KeyEvent): Boolean {
        if (e.id != KeyEvent.KEY_PRESSED) return false
        vm.touch()
        if (e.keyCode == KeyEvent.VK_F11) { toggleFullscreen(); return true }
        val screen = vm.screen.value
        if (e.keyCode == KeyEvent.VK_ESCAPE) {
            when {
                watching && side != null -> side = null
                fullscreen -> toggleFullscreen()
                watching -> leavePlayer()
                Covers.count > 0 -> return false
                screen == Screen.VodDetail -> vm.closeVodDetail()
                else -> return false
            }
            return true
        }
        if (Typing.active || e.isControlDown || e.isAltDown || e.isMetaDown) return false
        val live = screen == Screen.Player
        val digit = e.keyChar.takeIf { it in '0'..'9' }
        if (digit != null && (live || screen == Screen.Home || screen == Screen.Guide)) {
            typeDigit(digit)
            return true
        }
        if (!watching) return false
        when (e.keyCode) {
            KeyEvent.VK_SPACE, KeyEvent.VK_K -> playback.togglePause()
            KeyEvent.VK_F -> toggleFullscreen()
            KeyEvent.VK_LEFT -> playback.seekBy(-10)
            KeyEvent.VK_RIGHT -> playback.seekBy(30)
            KeyEvent.VK_UP -> if (live) vm.zap(1) else playback.setVolume(playback.volume.value + 5)
            KeyEvent.VK_DOWN -> if (live) vm.zap(-1) else playback.setVolume(playback.volume.value - 5)
            KeyEvent.VK_PAGE_UP -> if (live) vm.zap(1)
            KeyEvent.VK_PAGE_DOWN -> if (live) vm.zap(-1)
            KeyEvent.VK_PLUS, KeyEvent.VK_EQUALS, KeyEvent.VK_ADD -> playback.setVolume(playback.volume.value + 5)
            KeyEvent.VK_MINUS, KeyEvent.VK_SUBTRACT -> playback.setVolume(playback.volume.value - 5)
            KeyEvent.VK_M -> playback.toggleMute()
            KeyEvent.VK_L -> if (live) toggleSide(Side.Channels)
            KeyEvent.VK_BACK_SPACE -> if (live) vm.previousChannel()
            else -> return false
        }
        return true
    }

    private fun typeDigit(d: Char) {
        if (digits.length < 4) digits += d
        if (watching) playback.say(digits)
        digitsJob?.cancel()
        digitsJob = scope.launch {
            delay(1_500)
            val n = digits.toInt()
            digits = ""
            vm.channelByNumber(n)?.let { vm.play(it) } ?: vm.showToast("No channel $n")
        }
    }

    private fun quit() {
        val max = frame.extendedState and JFrame.MAXIMIZED_BOTH == JFrame.MAXIMIZED_BOTH
        if (!fullscreen) {
            prefs.set("maximised", if (max) 1 else 0)
            if (!max) {
                prefs.set("x", frame.x); prefs.set("y", frame.y)
                prefs.set("width", panes.width); prefs.set("height", panes.height)
            }
        }
        playback.close()
        frame.isVisible = false
        // A moment for the resume point to reach the disk and the player to let go of the stream.
        Timer(700) { kotlin.system.exitProcess(0) }.start()
    }

    // ---- The main pane -----------------------------------------------------------------------

    @Composable
    private fun MainPane() {
        val screen by vm.screen.collectAsState()
        val toast by vm.toast.collectAsState()
        val reminder by vm.dueReminder.collectAsState()
        Box(Modifier.fillMaxSize().background(TT.Bg)) {
            if (screen != Screen.Player && screen != Screen.VodPlayer) Column(Modifier.fillMaxSize().padding(bottom = 14.dp)) {
                Header(screen)
                when (screen) {
                    Screen.Home -> HomeScreen(this@PcApp)
                    Screen.Guide -> GuideScreen(this@PcApp)
                    Screen.Films -> VodScreen(this@PcApp, VodKind.Films)
                    Screen.Series -> VodScreen(this@PcApp, VodKind.Series)
                    Screen.VodDetail -> VodDetailScreen(this@PcApp)
                    Screen.Recordings -> RecordingsScreen(this@PcApp)
                    Screen.Settings -> SettingsScreen(this@PcApp)
                    else -> Unit
                }
            }
            val bubble = Modifier.background(TT.CardFocus, RoundedCornerShape(10.dp)).padding(horizontal = 18.dp, vertical = 10.dp)
            Column(Modifier.align(Alignment.BottomStart).padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                reminder?.let { r ->
                    Row(bubble, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Label("Starting now: ${r.title} on ${r.channelName} (${hhmm(r.start)})", Color.White, 14.sp, FontWeight.SemiBold)
                        Btn("Watch", { vm.watchReminder() }, primary = true)
                        Btn("Dismiss", { vm.dismissReminder() })
                    }
                }
                (digits.ifEmpty { null } ?: toast)?.let { Label(it, Color.White, 15.sp, FontWeight.SemiBold, bubble, lines = 2) }
            }
        }
    }

    @Composable
    private fun Header(screen: Screen) {
        val films by vm.hasFilms.collectAsState()
        val series by vm.hasSeries.collectAsState()
        val refreshing by vm.refreshing.collectAsState()
        val error by vm.lastError.collectAsState()
        val updated by vm.lastRefreshAt.collectAsState()
        val config by vm.config.collectAsState()
        val away by vm.isAway.collectAsState()
        val target by vm.vodTarget.collectAsState()
        val seconds = rememberSeconds()
        val tabs = listOfNotNull(
            Triple("Channels", Screen.Home) { vm.goHome() },
            Triple("Guide", Screen.Guide) { vm.openGuide() },
            Triple("Films", Screen.Films) { vm.openVod(VodKind.Films) }.takeIf { films },
            Triple("Series", Screen.Series) { vm.openVod(VodKind.Series) }.takeIf { series },
            Triple("Recordings", Screen.Recordings) { vm.openRecordings() }.takeIf { !away },
            Triple("Settings", Screen.Settings) { vm.openSettings() },
        ).filter { config != null || it.second == Screen.Settings }
        val active = if (screen == Screen.VodDetail) (if (target is uk.terry.terrytv.ui.VodTarget.Show) Screen.Series else Screen.Films) else screen
        Row(Modifier.fillMaxWidth().height(60.dp).padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Logo()
            Spacer(Modifier.width(20.dp))
            tabs.forEach { (name, s, go) ->
                Tile(go, selected = s == active, selectedColor = Color.White, radius = 99.dp) {
                    Label(name, if (s == active) TT.Bg else TT.Soft, 14.sp, FontWeight.SemiBold, Modifier.padding(horizontal = 15.dp, vertical = 7.dp))
                }
            }
            Spacer(Modifier.weight(1f))
            val status = when {
                refreshing -> "Updating…"
                error != null -> "Offline" + (updated?.let { " - last updated ${hhmm(it)}" } ?: "")
                else -> updated?.let { "Updated ${hhmm(it)}" }
            }
            if (away) Label("Away from home", TT.Accent, 12.sp, FontWeight.SemiBold, Modifier.padding(end = 14.dp))
            if (status != null) Label(status, if (refreshing) TT.Accent else TT.Dim, 12.sp)
            Spacer(Modifier.width(14.dp))
            Label(SimpleDateFormat("EEE d MMM  ", Locale.UK).format(Date(seconds)) + hhmm(seconds), TT.Soft, 14.sp)
        }
    }

    private companion object {
        const val STRIP = 88
        const val SIDE = 380
    }
}

private fun dataDir(): File {
    val root = System.getProperty("terrytv.data") ?: System.getenv("APPDATA")?.let { "$it\\TerryTV" } ?: (System.getProperty("user.home") + "/.terrytv")
    return File(root).apply { mkdirs() }
}

fun main() {
    val dir = dataDir()
    Thread.setDefaultUncaughtExceptionHandler { _, e ->
        e.printStackTrace()
        runCatching { File(dir, "error.log").appendText("${Date()}\n${e.stackTraceToString()}\n") }
    }
    SingletonImageLoader.setSafe { context ->
        ImageLoader.Builder(context)
            .components { add(OkHttpNetworkFetcherFactory(callFactory = { Net.client(10, 20) })) }
            .diskCache { DiskCache.Builder().directory(File(dir, "images").toOkioPath()).maxSizeBytes(300L * 1024 * 1024).build() }
            .build()
    }
    SwingUtilities.invokeLater { PcApp(dir).open() }
}
