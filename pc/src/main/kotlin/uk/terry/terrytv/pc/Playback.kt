package uk.terry.terrytv.pc

import androidx.media3.common.PlaybackException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import uk.terry.terrytv.data.Channel
import uk.terry.terrytv.data.TrackPref
import uk.terry.terrytv.ui.AppViewModel
import uk.terry.terrytv.ui.Screen
import uk.terry.terrytv.ui.VodPlay

data class Track(val id: String, val type: String, val label: String, val lang: String?, val selected: Boolean)

/** What the picture is doing, for the controls. Times in ms. */
data class PlayState(
    val loading: Boolean = false,
    val buffering: Boolean = false,
    val paused: Boolean = false,
    val error: String? = null,
    val position: Long = 0,
    val duration: Long = 0,
    /** How far live TV is behind, after a pause or a jump back. */
    val behindLive: Long = 0,
    val tracks: List<Track> = emptyList(),
    val info: String = "",
)

/**
 * Decides what the one video player shows, from what [AppViewModel] says is on. Live TV reconnects
 * by itself and drops to a lower quality if it keeps failing, as on the TVs.
 */
class Playback(private val vm: AppViewModel, private val scope: CoroutineScope, private val prefs: PcPrefs) : Mpv.Listener {
    val state = MutableStateFlow(PlayState())
    /** The live channel version playing, whether full size or in Home's preview. */
    val live = MutableStateFlow<Channel?>(null)
    val vod = MutableStateFlow<VodPlay?>(null)
    val volume = MutableStateFlow(prefs.int("volume", 100))
    val muted = MutableStateFlow(false)
    val clicks = MutableStateFlow(0 to "")

    private var mpv: Mpv? = null
    private var retries = 0
    private var retry: Job? = null
    /** Raised for every new title, so a late retry or answer for an older one is dropped. */
    private var generation = 0
    private var stuckTicks = 0
    private var saveTicks = 0
    @Volatile private var loaded = false
    private var ended = false

    fun attach(windowId: Long) {
        mpv = Mpv(windowId, this).also { it.set("volume", "${volume.value}") }
        scope.launch {
            combine(vm.screen, vm.playingVariant, vm.vodPlay) { s, v, p -> Triple(s, v, p) }.collect { (s, v, p) ->
                when {
                    s == Screen.VodPlayer && p != null -> if (vod.value !== p) openVod(p)
                    s == Screen.Player && v != null -> if (live.value?.id != v.id) openLive(v)
                    s == Screen.Home && live.value != null -> Unit // carries on in the preview
                    s == Screen.Loading -> Unit
                    else -> stop()
                }
            }
        }
        // Volume boost and smooth playback can be changed while watching.
        scope.launch { combine(vm.boostPrefs, live) { _, ch -> ch }.collect { applyBoost(it) } }
    }

    fun close() {
        savePosition()
        mpv?.close()
    }

    // ---- Opening -----------------------------------------------------------------------------

    /** A click on a channel in Home: plays in the preview without leaving the list. */
    fun preview(ch: Channel) {
        val v = vm.variantsOf(ch).first()
        if (live.value?.let { cur -> vm.variantsOf(ch).any { it.id == cur.id } } != true) openLive(v)
    }

    private fun openLive(ch: Channel, isRetry: Boolean = false) {
        val url = vm.streamUrl(ch) ?: return
        savePosition()
        if (!isRetry) retries = 0
        begin()
        vod.value = null
        live.value = ch
        val primary = vm.playing.value?.takeIf { p -> vm.variantsOf(p).any { it.id == ch.id } } ?: ch
        val pref = vm.trackPrefFor(primary)
        val smooth = vm.smoothFor(ch)
        mpv?.run {
            set("start", "none")
            set("http-header-fields", "")
            set("demuxer-lavf-o", "")
            set("alang", pref.audio.orEmpty())
            set("slang", pref.text.orEmpty())
            set("aid", "auto")
            set("sid", if (pref.text == null) "no" else "auto")
            // Smooth playback: fill a cushion before starting, and again after a gap.
            set("cache-pause-initial", if (smooth > 0) "yes" else "no")
            set("cache-pause-wait", if (smooth > 0) "$smooth" else "1")
            set("pause", "no")
            command("loadfile", url)
        }
    }

    private fun openVod(p: VodPlay) {
        savePosition()
        retries = 0
        begin()
        live.value = null
        vod.value = p
        val (audio, text) = vm.vodTracks.value
        mpv?.run {
            set("start", if (p.startAtMs > 0) "${p.startAtMs / 1000.0}" else "none")
            set("http-header-fields", p.headers.entries.joinToString(",") { "${it.key}: ${it.value}" })
            // A recording still in progress is a live playlist; start it from the beginning.
            set("demuxer-lavf-o", if (p.key.startsWith("r:") && ".m3u8" in p.url) "live_start_index=0" else "")
            set("alang", audio.orEmpty())
            set("slang", text?.takeIf { it != "off" }.orEmpty())
            set("aid", "auto")
            set("sid", if (text == null || text == "off") "no" else "auto")
            set("cache-pause-initial", "no")
            set("cache-pause-wait", "1")
            set("pause", "no")
            command("loadfile", p.url)
        }
    }

    private fun begin() {
        generation++
        retry?.cancel()
        loaded = false
        ended = false
        stuckTicks = 0
        state.value = PlayState(loading = true)
    }

    fun stop() {
        if (live.value == null && vod.value == null) return
        savePosition()
        generation++
        retry?.cancel()
        loaded = false
        live.value = null
        vod.value = null
        state.value = PlayState()
        mpv?.command("stop")
    }

    /** Start the same thing again, after an error or to get back to live. */
    fun reload() {
        live.value?.let { openLive(it) }
        vod.value?.let { p ->
            val at = state.value.position
            openVod(if (at > 0) p.copy(startAtMs = at).also { vod.value = it } else p)
        }
    }

    private fun savePosition() {
        val p = vod.value ?: return
        val s = state.value
        if (loaded && !ended && s.duration > 0) vm.saveVodPosition(p, s.position, s.duration)
    }

    // ---- Controls ----------------------------------------------------------------------------

    fun togglePause() {
        if (state.value.error != null) return reload()
        mpv?.command("cycle", "pause")
    }

    fun seekBy(seconds: Int) = mpv?.command("seek", "$seconds", "relative")

    fun seekTo(ms: Long) = mpv?.command("seek", "${ms / 1000.0}", "absolute")

    fun setVolume(v: Int) {
        val n = v.coerceIn(0, 100)
        volume.value = n
        prefs.set("volume", n)
        mpv?.set("volume", "$n")
        if (muted.value) toggleMute()
    }

    fun toggleMute() {
        muted.value = !muted.value
        mpv?.set("mute", if (muted.value) "yes" else "no")
    }

    private fun applyBoost(ch: Channel?) {
        val db = vm.boostFor(ch)
        mpv?.set("af", if (db > 0) "lavfi=[volume=${db}dB]" else "")
    }

    /** [track] null turns subtitles off. The choice is remembered, per channel or for all films. */
    fun pickTrack(type: String, track: Track?) {
        mpv?.set(if (type == "audio") "aid" else "sid", track?.id ?: "no")
        val ch = live.value
        if (ch != null) {
            val primary = vm.playing.value ?: ch
            val pref = vm.trackPrefFor(primary)
            vm.setTrackPref(primary, if (type == "audio") TrackPref(track?.lang, pref.text) else TrackPref(pref.audio, track?.let { it.lang ?: "und" }))
        } else {
            val (audio, text) = vm.vodTracks.value
            if (type == "audio") vm.saveVodTracks(track?.lang ?: audio, text)
            else vm.saveVodTracks(audio, if (track == null) "off" else track.lang ?: text)
        }
    }

    /** A short message over the picture, where the app's own cannot show. */
    fun say(text: String) = mpv?.command("show-text", text.replace("\${", "$ {"))

    // ---- From mpv (on its thread) ------------------------------------------------------------

    override fun onLoaded() {
        scope.launch(Dispatchers.Main) {
            loaded = true
            state.value = state.value.copy(loading = false, error = null)
        }
    }

    override fun onEnded(error: String?) {
        val gen = generation
        scope.launch(Dispatchers.Main) {
            if (gen != generation) return@launch
            val p = vod.value
            when {
                live.value != null -> reconnect(error ?: "The channel stopped")
                p == null -> Unit
                error == null -> {
                    // Some servers end a stream early instead of failing: only a real ending counts as watched.
                    val s = state.value
                    if (s.duration > 0 && s.position < s.duration * 0.9 && !p.key.startsWith("c:") && !p.key.startsWith("r:")) {
                        savePosition()
                        loaded = false
                        state.value = s.copy(error = "The server stopped sending this. Press play to carry on.", buffering = false)
                    } else {
                        ended = true
                        vm.onVodEnded()
                    }
                }
                else -> {
                    savePosition()
                    loaded = false
                    vm.reportPlayFailure(listOfNotNull(p.title, p.subtitle).joinToString(" - "), PlaybackException(error))
                    state.value = state.value.copy(loading = false, buffering = false, error = friendly(error, live = false))
                }
            }
        }
    }

    private fun reconnect(why: String) {
        val ch = live.value ?: return
        val gen = generation
        loaded = false
        stuckTicks = 0
        if (retries < MAX_RETRIES) {
            retries++
            state.value = state.value.copy(loading = true, buffering = false)
            retry?.cancel()
            retry = scope.launch {
                delay(if (retries == 1) 500 else 3_000)
                if (gen == generation) openLive(ch, isRetry = true)
            }
            return
        }
        // The best version keeps failing: the next quality down, when watching full size.
        if (vm.screen.value == Screen.Player && vm.fallbackVariant()) return
        mpv?.command("stop")
        state.value = state.value.copy(loading = false, buffering = false, error = friendly(why, live = true))
    }

    override fun onMessage(args: List<String>) {
        scope.launch(Dispatchers.Main) {
            when (args.firstOrNull()) {
                "volume-up" -> setVolume(volume.value + 5)
                "volume-down" -> setVolume(volume.value - 5)
                else -> args.firstOrNull()?.let { clicks.value = (clicks.value.first + 1) to it }
            }
        }
    }

    override fun onTick(mpv: Mpv) {
        if (!loaded) return
        fun ms(name: String) = ((mpv.get(name)?.toDoubleOrNull() ?: 0.0) * 1000).toLong()
        fun yes(name: String) = mpv.get(name) == "yes"
        val gen = generation
        val isLive = live.value != null
        val position = ms("time-pos")
        val duration = ms("duration")
        val paused = yes("pause")
        val buffering = yes("paused-for-cache") || yes("seeking")
        val moving = !yes("core-idle")
        val behind = if (isLive) ms("demuxer-cache-duration") else 0
        val tracks = (0 until (mpv.get("track-list/count")?.toIntOrNull() ?: 0)).mapNotNull { i ->
            val type = mpv.get("track-list/$i/type")?.takeIf { it == "audio" || it == "sub" } ?: return@mapNotNull null
            val lang = mpv.get("track-list/$i/lang")
            val name = lang?.let(::languageName)
            val label = listOfNotNull(name, mpv.get("track-list/$i/title"), mpv.get("track-list/$i/codec")?.uppercase()).distinct().joinToString("  ·  ")
            Track(mpv.get("track-list/$i/id") ?: return@mapNotNull null, type, label.ifBlank { "Track ${i + 1}" }, lang, yes("track-list/$i/selected"))
        }
        val info = listOfNotNull(
            mpv.get("video-params/w")?.let { w -> "${w}x${mpv.get("video-params/h")}" },
            mpv.get("container-fps")?.toDoubleOrNull()?.takeIf { it > 0 }?.let { "${Math.round(it)} fps" },
            mpv.get("video-format")?.uppercase(),
            mpv.get("video-bitrate")?.toDoubleOrNull()?.takeIf { it > 0 }?.let { "%.1f Mbps".format(it / 1e6) },
            mpv.get("hwdec-current")?.takeIf { it != "no" }?.let { "graphics card" },
        ).joinToString("  ·  ")
        scope.launch(Dispatchers.Main) {
            if (gen != generation || !loaded) return@launch
            state.value = state.value.copy(
                position = position, duration = duration, paused = paused, buffering = buffering && !paused,
                behindLive = behind, tracks = tracks, info = info,
            )
            if (moving) { if (isLive) retries = 0; stuckTicks = 0 }
            // A live stream that hangs without an error: start it again.
            else if (isLive && !paused && ++stuckTicks > STUCK_TICKS + vm.smoothFor(live.value) * 4) reconnect("The channel stopped sending")
            if (vod.value != null && !paused && ++saveTicks % 40 == 0) savePosition()
        }
    }

    private fun friendly(error: String, live: Boolean): String {
        val e = error.lowercase()
        return when {
            "tls" in e || "ssl" in e || "handshake" in e || "reset" in e ->
                "The secure connection was cut. Your broadband provider may be blocking this one; a VPN usually fixes it."
            "timed out" in e || "refused" in e || "resolve" in e || "unreachable" in e ->
                "Can't reach the server. Check this PC's network connection."
            live -> "This channel isn't available right now. Press play to try again, or pick another channel."
            "unrecognized" in e || "no audio or video" in e -> "This file is in a format that can't be played, or arrived damaged."
            else -> "The server can't play this right now. Press play to try again."
        }
    }

    private companion object {
        const val MAX_RETRIES = 4
        const val STUCK_TICKS = 48 // 12 seconds
    }
}

/** "English" from the two or three letter codes files use. */
internal fun languageName(code: String): String {
    if (code == "und") return "Unknown"
    val c = mapOf("fre" to "fra", "ger" to "deu", "dut" to "nld", "gre" to "ell", "chi" to "zho", "cze" to "ces", "rum" to "ron", "per" to "fas", "ice" to "isl", "alb" to "sqi", "wel" to "cym", "slo" to "slk")[code] ?: code
    val two = if (c.length == 3) java.util.Locale.getISOLanguages().find { java.util.Locale.of(it).isO3Language == c } ?: c else c
    return java.util.Locale.forLanguageTag(two).getDisplayLanguage(java.util.Locale.UK).ifBlank { code }
}
