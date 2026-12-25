package uk.terry.terrytv.pc

import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.StringArray
import java.util.concurrent.Executors

/** The few libmpv calls TerryTV uses (mpv/client.h). */
@Suppress("FunctionName")
private interface LibMpv : Library {
    fun mpv_create(): Pointer?
    fun mpv_initialize(h: Pointer): Int
    fun mpv_terminate_destroy(h: Pointer)
    fun mpv_set_option_string(h: Pointer, name: String, value: String): Int
    fun mpv_set_property_string(h: Pointer, name: String, value: String): Int
    fun mpv_get_property_string(h: Pointer, name: String): Pointer?
    fun mpv_command(h: Pointer, args: StringArray): Int
    fun mpv_request_log_messages(h: Pointer, level: String): Int
    fun mpv_wait_event(h: Pointer, timeout: Double): Pointer
    fun mpv_error_string(code: Int): String
    fun mpv_free(p: Pointer)
}

/** One mpv player drawing into a window. Calls are queued on its own thread and never block the screen. */
class Mpv(windowId: Long, private val listener: Listener) {
    interface Listener {
        fun onLoaded()
        /** [error] is null when the file simply ended. */
        fun onEnded(error: String?)
        fun onMessage(args: List<String>)
        /** Called about four times a second on mpv's thread. */
        fun onTick(mpv: Mpv)
    }

    private val lib: LibMpv = Native.load(
        if (System.getProperty("os.name").startsWith("Windows")) "libmpv-2" else "mpv",
        LibMpv::class.java, mapOf(Library.OPTION_STRING_ENCODING to "UTF-8"),
    )
    private val h: Pointer = lib.mpv_create() ?: error("The video player could not start")
    private val calls = Executors.newSingleThreadExecutor { r -> Thread(r, "mpv-calls").apply { isDaemon = true } }
    @Volatile private var closing = false
    private var lastLog = ""

    init {
        val windows = System.getProperty("os.name").startsWith("Windows")
        val options = mapOf(
            "wid" to windowId.toString(),
            "config" to "no",
            "terminal" to "no",
            "osc" to "no",
            "input-default-bindings" to "no",
            "input-vo-keyboard" to "no",
            "input-media-keys" to "no",
            "ytdl" to "no",
            "idle" to "yes",
            // Keeps one video surface between channels, so zapping is quicker and nothing is torn down.
            "force-window" to "yes",
            "keep-open" to "no",
            "user-agent" to "TerryTV",
            "network-timeout" to "20",
            "hwdec" to "auto-safe",
            "vo" to if (windows) "gpu-next,gpu,direct3d" else "gpu,x11",
            // The controls are windows laid over the video; the older present mode is clipped by them correctly.
            "d3d11-flip" to "no",
            "deinterlace" to "auto",
            "cache" to "yes",
            // Enough to pause live TV, or jump back, for several minutes.
            "demuxer-max-bytes" to "400MiB",
            "demuxer-max-back-bytes" to "200MiB",
            "cursor-autohide" to "2500",
            "volume-max" to "100",
            "osd-font-size" to "32",
            "osd-duration" to "2500",
            "sub-auto" to "no",
        )
        // Options differ a little between mpv versions; one it doesn't know is not worth stopping for.
        options.forEach { (k, v) -> lib.mpv_set_option_string(h, k, v) }
        System.getProperty("terrytv.mpv")?.split(";")?.map { it.split("=", limit = 2) }?.forEach { (k, v) -> lib.mpv_set_option_string(h, k, v) }
        check(lib.mpv_initialize(h) >= 0) { "The video player could not start" }
        lib.mpv_request_log_messages(h, "error")
        command("keybind", "MBTN_LEFT_DBL", "script-message video-double")
        command("keybind", "MBTN_LEFT", "script-message video-click")
        command("keybind", "MBTN_RIGHT", "script-message video-menu")
        command("keybind", "WHEEL_UP", "script-message volume-up")
        command("keybind", "WHEEL_DOWN", "script-message volume-down")
        Thread({ loop() }, "mpv-events").apply { isDaemon = true }.start()
    }

    fun command(vararg args: String) = queue { lib.mpv_command(h, StringArray(args, "UTF-8")) }

    fun set(name: String, value: String) = queue { lib.mpv_set_property_string(h, name, value) }

    /** Only from [Listener] calls, which run on mpv's thread. */
    fun get(name: String): String? {
        val p = lib.mpv_get_property_string(h, name) ?: return null
        return p.getString(0, "UTF-8").also { lib.mpv_free(p) }
    }

    fun close() {
        closing = true
        calls.shutdown()
    }

    private fun queue(block: () -> Unit) {
        if (!closing) calls.execute(block)
    }

    private fun loop() {
        var nextTick = 0L
        while (!closing) {
            val e = lib.mpv_wait_event(h, 0.25)
            when (e.getInt(0)) {
                2 -> e.getPointer(16)?.let { log -> // log message: prefix, level, text
                    lastLog = log.getPointer(0).getString(0) + ": " + log.getPointer(2L * Native.POINTER_SIZE).getString(0, "UTF-8").trim()
                    if (DEBUG) println("mpv $lastLog")
                }
                6 -> lastLog = "" // a file starts
                7 -> e.getPointer(16)?.let { end ->
                    when (end.getInt(0)) {
                        0 -> listener.onEnded(null)
                        4 -> listener.onEnded(listOf(lib.mpv_error_string(end.getInt(4)), lastLog).filter { it.isNotBlank() }.joinToString(" | "))
                    }
                }
                8 -> listener.onLoaded()
                16 -> e.getPointer(16)?.let { m ->
                    val n = m.getInt(0)
                    listener.onMessage(m.getPointer(8).getPointerArray(0, n).map { it.getString(0, "UTF-8") })
                }
            }
            val now = System.currentTimeMillis()
            if (now >= nextTick && !closing) {
                nextTick = now + 250
                listener.onTick(this)
            }
        }
        calls.awaitTermination(2, java.util.concurrent.TimeUnit.SECONDS)
        lib.mpv_terminate_destroy(h)
    }

    companion object {
        val DEBUG = System.getProperty("terrytv.debug") != null
    }
}
