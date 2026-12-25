@file:OptIn(ExperimentalTvMaterial3Api::class)

package uk.terry.terrytv.ui

import android.view.KeyEvent as AndroidKeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.border
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableLongStateOf
import uk.terry.terrytv.data.Programme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Text
import kotlinx.coroutines.delay
import uk.terry.terrytv.data.Channel
import uk.terry.terrytv.data.TrackPref
import uk.terry.terrytv.data.SmoothPlayback
import uk.terry.terrytv.data.Sound
import uk.terry.terrytv.data.source
import uk.terry.terrytv.data.nowNext
import java.util.Locale

private const val MAX_RETRIES = 3

/** One choice in the audio / subtitle menu (spec R3). */
internal data class TrackChoice(
    val label: String,
    val type: Int,
    val group: Tracks.Group?,
    val index: Int,
    val language: String?,
    val selected: Boolean,
    /** Set for a quality choice: the version of the channel to switch to (v0.3). */
    val variant: Channel? = null,
    /** Set for a smooth playback choice: cushion in seconds, 0 for off (v0.4.1). */
    val smooth: Int? = null,
    /** Set for a volume boost choice in dB, 0 for off (v0.5.3). */
    val boost: Int? = null,
    /** Set for an action such as starting side by side (v0.6). */
    val action: String? = null,
)

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
fun PlayerScreen(vm: AppViewModel) {
    val channel by vm.playing.collectAsState()
    val variant by vm.playingVariant.collectAsState()
    val guide by vm.guide.collectAsState()
    val now by vm.now.collectAsState()
    val context = LocalContext.current

    // Smooth playback (v0.4.1): off builds the normal player; on builds one with a cushion.
    val smoothMap by vm.smoothPrefs.collectAsState()
    val smoothSecs = remember(channel?.id, smoothMap) { vm.smoothFor(channel) }
    val player = remember(smoothSecs) { SmoothPlayback.buildPlayer(context, smoothSecs) }
    DisposableEffect(player) { onDispose { player.release() } }
    StopWhenInBackground(player, live = true)
    var bufferingNow by remember { mutableStateOf(false) }
    // v0.5.3: logo watermark after a channel change, "Reconnected" note, volume boost.
    var watermark by remember { mutableStateOf(false) }
    var reconnectedToken by remember { mutableIntStateOf(0) }
    var showReconnected by remember { mutableStateOf(false) }
    val boostMap by vm.boostPrefs.collectAsState()
    val boostDb = remember(channel?.id, boostMap) { vm.boostFor(channel) }

    // ---- v0.6: two channels, pause, catch-up ----
    val second by vm.second.collectAsState()
    val layout by vm.dualLayout.collectAsState()
    val sound by vm.dualSound.collectAsState()
    val focusSecond by vm.focusSecond.collectAsState()
    val cornerPos by vm.cornerPos.collectAsState()
    val dual = second != null
    var pickSecond by remember { mutableStateOf<DualLayout?>(null) }
    var catchupOpen by remember { mutableStateOf(false) }
    var pausedAt by remember { mutableStateOf<Long?>(null) }
    val archiveDays = remember(channel?.id) { vm.archiveDaysOf(channel) }

    // A small cushion and quiet reconnects, capped at 720p: the second picture never needs more.
    val secondPlayer = remember(second?.id) {
        second?.let {
            SmoothPlayback.buildPlayer(context, 10).apply {
                trackSelectionParameters = trackSelectionParameters.buildUpon().setMaxVideoSize(1280, 720).build()
            }
        }
    }
    DisposableEffect(secondPlayer) { onDispose { secondPlayer?.release() } }
    LaunchedEffect(secondPlayer) {
        val sp = secondPlayer ?: return@LaunchedEffect
        val url = vm.secondStreamUrl() ?: return@LaunchedEffect
        sp.setMediaItem(MediaItem.fromUri(url))
        sp.prepare()
    }
    DisposableEffect(secondPlayer) {
        val sp = secondPlayer
        var tries = 0
        val l = object : Player.Listener {
            override fun onPlayerError(e: PlaybackException) {
                if (tries++ < 3) { sp?.prepare(); sp?.playWhenReady = true } // quiet reconnect for the second picture
            }
            override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_READY) tries = 0 }
        }
        sp?.addListener(l)
        onDispose { sp?.removeListener(l) }
    }
    // Which picture has the sound.
    val (mainVol, secVol) = if (!dual) 1f to 0f else when (layout) {
            DualLayout.Side -> when (sound) {
                DualSound.Focus -> if (focusSecond) 0f to 1f else 1f to 0f
                DualSound.Left -> 1f to 0f
                DualSound.Right -> 0f to 1f
                DualSound.Both -> if (focusSecond) 0.45f to 1f else 1f to 0.45f
            }
            DualLayout.Corner -> when (sound) {
                DualSound.Right -> 0f to 1f
                DualSound.Both -> 1f to 0.45f
                else -> 1f to 0f
            }
        }
    SideEffect {
        player.volume = mainVol
        secondPlayer?.volume = secVol
    }
    // Freeze watchdog for the second picture: stuck loading for 10 s, or not moving, means start it again.
    LaunchedEffect(secondPlayer) {
        val sp = secondPlayer ?: return@LaunchedEffect
        var stuck = 0
        var lastPos = -1L
        while (true) {
            delay(5_000)
            val pos = sp.currentPosition
            val frozen = sp.playbackState == Player.STATE_BUFFERING || (sp.playbackState == Player.STATE_READY && sp.isPlaying && pos == lastPos)
            lastPos = pos
            stuck = if (frozen) stuck + 1 else 0
            if (stuck >= 2) {
                stuck = 0
                sp.seekToDefaultPosition()
                sp.prepare()
                sp.playWhenReady = true
            }
        }
    }
    var pausedFor by remember { mutableLongStateOf(0L) }
    LaunchedEffect(pausedAt) {
        while (pausedAt != null) {
            pausedFor = System.currentTimeMillis() - (pausedAt ?: break)
            delay(1_000)
        }
    }

    var error by remember { mutableStateOf<String?>(null) }
    var retries by remember { mutableIntStateOf(0) }
    var retryToken by remember { mutableIntStateOf(0) }
    var bannerToken by remember { mutableIntStateOf(0) }
    var bannerVisible by remember { mutableStateOf(true) }
    var showDetails by remember { mutableStateOf(false) }
    var listOpen by remember { mutableStateOf(false) }
    var listToken by remember { mutableIntStateOf(0) }
    var menuOpen by remember { mutableStateOf(false) }
    var backArmed by remember { mutableStateOf(false) }
    var longPressHandled by remember { mutableStateOf(false) }
    var tracks by remember { mutableStateOf(Tracks.EMPTY) }
    var videoInfo by remember { mutableStateOf<String?>(null) }
    val rootFocus = remember { FocusRequester() }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlayerError(e: PlaybackException) {
                // Auto-reconnect quietly before showing an error (spec R1).
                if (retries < MAX_RETRIES) {
                    retries++
                    error = null
                    retryToken++
                } else if (vm.fallbackVariant()) {
                    // Best version keeps failing: drop to the next quality down (v0.3).
                    retries = 0
                    error = null
                } else {
                    error = friendlyError(e, live = true)
                }
            }

            override fun onPlaybackStateChanged(state: Int) {
                bufferingNow = state == Player.STATE_BUFFERING
                if (state == Player.STATE_READY) {
                    if (retries > 0) reconnectedToken++
                    error = null
                    retries = 0
                }
            }

            override fun onTracksChanged(t: Tracks) {
                tracks = t
                val f = player.videoFormat
                videoInfo = if (f == null) null else buildList {
                    if (f.width > 0) add("${f.width}x${f.height}")
                    if (f.frameRate > 0) add("${f.frameRate.toInt()} fps")
                    (f.codecs ?: f.sampleMimeType)?.let { add(it.substringBefore('.')) }
                    if (f.bitrate > 0) add(String.format(Locale.UK, "%.1f Mbps", f.bitrate / 1_000_000f))
                }.joinToString("  -  ")
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }

    fun start(v: Channel) {
        val url = vm.streamUrl(v) ?: return
        val pref = vm.trackPrefFor(channel ?: v)
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .clearOverrides()
            .setPreferredAudioLanguage(pref.audio)
            .setPreferredTextLanguage(pref.text)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, pref.text == null)
            .build()
        player.setMediaItem(MediaItem.fromUri(url))
        player.prepare()
    }

    LaunchedEffect(variant?.id, player) {
        pausedAt = null
        SmoothPlayback.recovered.set(0)
        val v = variant ?: return@LaunchedEffect
        error = null
        retries = 0
        showDetails = false
        start(v)
        bannerToken++
    }

    // Freeze watchdog (Smooth playback only, v0.4.1). Catches the freezes that never raise an
    // error: picture stuck while "playing", or loading that never finishes. Restarts the stream
    // through the normal reconnect path, which also drops to a lower quality if it keeps failing.
    LaunchedEffect(player, smoothSecs) {
        if (smoothSecs <= 0) return@LaunchedEffect
        var lastPos = -1L
        var stuckSince = 0L
        while (true) {
            delay(1_000)
            val now = android.os.SystemClock.elapsedRealtime()
            val pos = player.currentPosition
            val ready = player.playbackState == Player.STATE_READY && player.playWhenReady
            val loading = player.playbackState == Player.STATE_BUFFERING
            val stuck = (ready && pos == lastPos) || loading
            lastPos = pos
            if (!stuck) { stuckSince = 0L; continue }
            if (stuckSince == 0L) stuckSince = now
            // Allow the first cushion to fill; after that, 6 s frozen or 10 s loading is a freeze.
            val limit = if (loading) smoothSecs * 1000L + 10_000L else 6_000L
            if (now - stuckSince > limit && error == null) {
                stuckSince = 0L
                lastPos = -1L
                player.playerError ?: run {
                    if (retries < MAX_RETRIES) { retries++; retryToken++ }
                    else if (vm.fallbackVariant()) retries = 0
                }
            }
        }
    }

    LaunchedEffect(retryToken) {
        if (retryToken == 0) return@LaunchedEffect
        delay(3_000)
        variant?.let { start(it) }
    }

    LaunchedEffect(bannerToken) {
        bannerVisible = true
        delay(5_000)
        bannerVisible = false
        showDetails = false
    }

    LaunchedEffect(listOpen, listToken) {
        if (listOpen) {
            delay(8_000)
            listOpen = false
        }
    }

    LaunchedEffect(channel?.id) {
        if (channel == null) return@LaunchedEffect
        watermark = true
        delay(5_000)
        watermark = false
    }

    LaunchedEffect(reconnectedToken) {
        if (reconnectedToken == 0) return@LaunchedEffect
        showReconnected = true
        delay(4_000)
        showReconnected = false
    }

    // Volume boost through Android's loudness enhancer on this player's audio session.
    DisposableEffect(player, boostDb) {
        var enhancer: android.media.audiofx.LoudnessEnhancer? = null
        fun attach(sessionId: Int) {
            runCatching { enhancer?.release() }
            enhancer = null
            if (boostDb > 0 && sessionId != C.AUDIO_SESSION_ID_UNSET) {
                enhancer = runCatching {
                    android.media.audiofx.LoudnessEnhancer(sessionId).apply {
                        setTargetGain(boostDb * 100)
                        setEnabled(true)
                    }
                }.getOrNull()
            }
        }
        attach(player.audioSessionId)
        val l = object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) = attach(audioSessionId)
        }
        player.addListener(l)
        onDispose {
            player.removeListener(l)
            runCatching { enhancer?.release() }
        }
    }

    LaunchedEffect(backArmed) {
        if (backArmed) {
            delay(3_000)
            backArmed = false
        }
    }

    LaunchedEffect(listOpen, menuOpen, catchupOpen) {
        if (!listOpen && !menuOpen && !catchupOpen) runCatching { rootFocus.requestFocus() }
    }

    fun resumeLive() {
        val at = pausedAt ?: return
        pausedAt = null
        val ch = channel ?: return
        when {
            System.currentTimeMillis() - at < 45_000 -> player.play() // still in the player's own buffer
            vm.resumeFromPause(ch, at) -> Unit // catch-up carries on from the pause
            else -> {
                variant?.let { start(it) } // no catch-up here: back to live
                player.playWhenReady = true
                vm.showToast("Back to live - this channel can only pause for about a minute")
            }
        }
    }

    BackHandler {
        when {
            menuOpen -> menuOpen = false
            listOpen -> { listOpen = false; pickSecond = null }
            dual -> vm.showToast("☰ → Close second channel to go back to one")
            backArmed -> vm.goHome()
            vm.previousChannel() -> backArmed = true
            else -> vm.goHome()
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(rootFocus)
            .focusable()
            .onPreviewKeyEvent { ev ->
                if (vm.stillAsking.value) return@onPreviewKeyEvent false // v0.5.4: the question has the remote
                if (listOpen || menuOpen || catchupOpen) {
                    if (ev.type == KeyEventType.KeyDown) listToken++
                    return@onPreviewKeyEvent false
                }
                val code = ev.nativeKeyEvent.keyCode
                val isOk = code == AndroidKeyEvent.KEYCODE_DPAD_CENTER || code == AndroidKeyEvent.KEYCODE_ENTER
                if (isOk) {
                    // Short press: banner, then stream info. Hold: favourite (spec P1, R2, F1).
                    if (ev.type == KeyEventType.KeyDown && ev.nativeKeyEvent.repeatCount > 0 && !longPressHandled) {
                        longPressHandled = true
                        channel?.let { vm.toggleFavourite(it) }
                    } else if (ev.type == KeyEventType.KeyUp) {
                        if (longPressHandled) longPressHandled = false
                        else if (pausedAt != null) resumeLive()
                        else if (bannerVisible && !showDetails) { showDetails = true; bannerToken++ }
                        else bannerToken++
                    }
                    return@onPreviewKeyEvent true
                }
                if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val isPlayPause = code == AndroidKeyEvent.KEYCODE_MEDIA_PLAY_PAUSE || code == AndroidKeyEvent.KEYCODE_MEDIA_PLAY || code == AndroidKeyEvent.KEYCODE_MEDIA_PAUSE
                if (dual) {
                    // v0.6: two channels showing.
                    when {
                        isPlayPause -> { vm.toggleDualLayout(); return@onPreviewKeyEvent true }
                        layout == DualLayout.Side && code == AndroidKeyEvent.KEYCODE_DPAD_LEFT -> { vm.focusSecond.value = false; return@onPreviewKeyEvent true }
                        layout == DualLayout.Side && code == AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> { vm.focusSecond.value = true; return@onPreviewKeyEvent true }
                    }
                } else {
                    // v0.6: pause and rewind live TV.
                    if (isPlayPause) {
                        if (pausedAt == null) { player.pause(); pausedAt = System.currentTimeMillis() } else resumeLive()
                        return@onPreviewKeyEvent true
                    }
                    if (code == AndroidKeyEvent.KEYCODE_MEDIA_REWIND) {
                        val ch = channel
                        if (ch == null || !vm.restartProgramme(ch)) vm.showToast("Rewind needs catch-up, which this channel doesn't have")
                        return@onPreviewKeyEvent true
                    }
                }
                when (code) {
                    AndroidKeyEvent.KEYCODE_CHANNEL_UP, AndroidKeyEvent.KEYCODE_PAGE_UP -> { vm.zap(+1); true }
                    AndroidKeyEvent.KEYCODE_CHANNEL_DOWN, AndroidKeyEvent.KEYCODE_PAGE_DOWN -> { vm.zap(-1); true }
                    AndroidKeyEvent.KEYCODE_DPAD_UP, AndroidKeyEvent.KEYCODE_DPAD_DOWN -> { listOpen = true; true }
                    AndroidKeyEvent.KEYCODE_INFO -> { showDetails = true; bannerToken++; true }
                    AndroidKeyEvent.KEYCODE_MENU, AndroidKeyEvent.KEYCODE_CAPTIONS -> { menuOpen = true; true }
                    else -> false
                }
            },
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    isFocusable = false
                    isFocusableInTouchMode = false
                    keepScreenOn = true
                    setKeepContentOnPlayerReset(true)
                    this.player = player
                }
            },
            update = { view ->
                if (view.player !== player) view.player = player
            },
            modifier = if (dual && layout == DualLayout.Side) Modifier.align(Alignment.CenterStart).fillMaxWidth(0.5f).aspectRatio(16f / 9f)
            else Modifier.fillMaxSize(),
        )

        // v0.6: the second picture, side by side or in a corner.
        val sp = secondPlayer
        if (dual && sp != null) {
            val secondMod = if (layout == DualLayout.Side) Modifier.align(Alignment.CenterEnd).fillMaxWidth(0.5f).aspectRatio(16f / 9f)
            else Modifier.align(
                when (cornerPos) { 1 -> Alignment.BottomEnd; 2 -> Alignment.BottomStart; 3 -> Alignment.TopStart; else -> Alignment.TopEnd },
            ).padding(24.dp).fillMaxWidth(0.3f).aspectRatio(16f / 9f)
            // Attached once per player. Re-attaching on every redraw made the picture stutter.
            androidx.compose.runtime.key(sp) {
                AndroidView(
                    // v0.6.2: a TextureView is drawn like any other part of the screen, so it doesn't compete
                    // with the main picture for the TV's video overlay (a SurfaceView on top did, and froze).
                    factory = { ctx -> android.view.TextureView(ctx).also { sp.setVideoTextureView(it) } },
                    modifier = secondMod,
                )
            }
            // Blue outline on the focused picture, and a speaker on whichever has sound.
            if (layout == DualLayout.Side) {
                Box(
                    Modifier.align(if (focusSecond) Alignment.CenterEnd else Alignment.CenterStart).fillMaxWidth(0.5f).aspectRatio(16f / 9f)
                        .border(3.dp, TT.Accent),
                )
            }
            val mainHasSound = mainVol > 0f
            val secondHasSound = secVol > 0f
            if (mainHasSound) {
                Text(
                    "🔊", fontSize = 16.sp,
                    modifier = Modifier.align(if (layout == DualLayout.Side) Alignment.TopStart else Alignment.BottomStart).padding(if (layout == DualLayout.Side) 70.dp else 24.dp)
                        .background(TT.Overlay, RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
            if (secondHasSound) {
                Text(
                    "🔊", fontSize = 16.sp,
                    modifier = Modifier.align(if (layout == DualLayout.Side) Alignment.TopEnd else when (cornerPos) { 1 -> Alignment.BottomEnd; 2 -> Alignment.BottomStart; 3 -> Alignment.TopStart; else -> Alignment.TopEnd })
                        .padding(if (layout == DualLayout.Side) 70.dp else 32.dp)
                        .background(TT.Overlay, RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }

        // v0.6: paused live TV.
        pausedAt?.let {
            Column(
                Modifier.align(Alignment.Center).background(TT.Overlay, RoundedCornerShape(14.dp)).padding(horizontal = 30.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val secs = pausedFor / 1000
                Text("❚❚  Paused  ${secs / 60}:${"%02d".format(secs % 60)}", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    if (archiveDays > 0) "Pause as long as you like. ⏯ or OK carries on from here."
                    else "⏯ or OK carries on. After about a minute this channel jumps back to live.",
                    color = TT.Soft, fontSize = 13.sp,
                )
            }
        }

        val ch = channel
        // With two channels side by side, the banner describes the focused one.
        val bch = if (dual && focusSecond && layout == DualLayout.Side) second ?: ch else ch
        if (ch != null && watermark && !bannerVisible && !dual) {
            Box(Modifier.align(Alignment.TopEnd).padding(28.dp).graphicsLayer { alpha = 0.55f }) {
                ChannelLogo(vm.logoUrl(ch), ch.name, 44.dp)
            }
        }

        if (bch != null && (bannerVisible || error != null || backArmed || retries > 0 || showReconnected || (smoothSecs > 0 && bufferingNow))) {
            val (nowP, nextP) = remember(bch.id, now, guide) { vm.nowNextOf(bch, now) }
            val note = when {
                error != null -> error!!
                retries > 0 -> "Reconnecting… ($retries of $MAX_RETRIES)"
                smoothSecs > 0 && bufferingNow -> "Smooth playback: building a $smoothSecs s cushion…"
                backArmed -> "Press Back again for Home"
                showReconnected -> "Reconnected ✓"
                else -> vm.previousChannelHint()?.takeIf { it.id != bch.id }?.let { "Back  ${it.num}  ${it.name}" }
            }
            InfoBanner(
                vm = vm,
                channel = bch,
                title = nowP?.title ?: bch.name,
                episodeLine = nowP?.let { listOfNotNull(it.episode, it.subtitle).joinToString("  ·  ").ifEmpty { null } },
                desc = nowP?.desc,
                times = nowP?.let { "${hhmm(it.start)} - ${hhmm(it.stop)}" },
                progress = nowP?.let { progressOf(it.start, it.stop, now) },
                next = nextP?.let { "Next  ${hhmm(it.start)}  ${it.title}" },
                note = note,
                isError = error != null,
                details = if (showDetails) {
                    (videoInfo ?: "Stream info not available yet") +
                        (Sound.describe(tracks)?.let { "  -  $it" } ?: "") +
                        if (smoothSecs > 0) "  -  Smooth $smoothSecs s, ${SmoothPlayback.recovered.get()} drops recovered" else ""
                } else null,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }

        // v0.5.4: pause after 4 hours with no button pressed.
        StillWatching(vm, onPause = { player.stop() }, onResume = { player.prepare(); player.playWhenReady = true })

        if (listOpen && ch != null) {
            // v0.6: the list can pick the second channel (favourites first), or change the focused one.
            val forSecond = pickSecond != null || (dual && focusSecond && layout == DualLayout.Side)
            val cat = if (forSecond && vm.favourites.value.isNotEmpty()) CAT_FAVOURITES else vm.playingCategoryId()
            ZapList(vm, cat, if (forSecond) (second?.id ?: ch.id) else ch.id) { picked ->
                val starting = pickSecond
                when {
                    starting != null -> vm.startDual(starting, picked)
                    forSecond -> vm.setSecond(picked)
                    else -> vm.play(picked)
                }
                pickSecond = null
                listOpen = false
            }
        }

        if (catchupOpen && ch != null) {
            CatchupPanel(vm, ch, onPick = { p -> catchupOpen = false; vm.playCatchup(ch, p) }, onClose = { catchupOpen = false })
        }

        if (menuOpen && ch != null) {
            TrackMenu(
                tracks = tracks,
                qualities = vm.variantsOf(ch).let { list -> if (list.size > 1) list else emptyList() },
                smoothSecs = smoothSecs,
                boostDb = boostDb,
                extra = if (dual) buildList {
                    add(TrackChoice(if (layout == DualLayout.Side) "Layout: move the second channel to the corner (⏯)" else "Layout: side by side (⏯)", -4, null, 0, null, false, action = "layout"))
                    if (layout == DualLayout.Corner) {
                        add(TrackChoice("Swap main and corner", -4, null, 0, null, false, action = "swap"))
                        add(TrackChoice("Move the corner", -4, null, 0, null, false, action = "move"))
                        listOf(DualSound.Left to "Sound: main picture", DualSound.Right to "Sound: corner", DualSound.Both to "Sound: both")
                    } else {
                        listOf(DualSound.Focus to "Sound: follows the highlighted side", DualSound.Left to "Sound: left only", DualSound.Right to "Sound: right only", DualSound.Both to "Sound: both")
                    }.forEach { (s, label) -> add(TrackChoice(label, -4, null, 0, null, sound == s, action = "sound:${s.name}")) }
                    add(TrackChoice(if (layout == DualLayout.Side && focusSecond) "Change the right-hand channel" else "Change the main channel", -4, null, 0, null, false, action = "change"))
                    add(TrackChoice("Close second channel", -4, null, 0, null, false, action = "close"))
                } else buildList {
                    if (uk.terry.terrytv.BuildConfig.DUAL_VIEW) {
                        add(TrackChoice("Watch two channels side by side", -4, null, 0, null, false, action = "side"))
                        add(TrackChoice("Picture in picture (second channel in a corner)", -4, null, 0, null, false, action = "pip"))
                    }
                    if (vm.dvrOn) {
                        val nowP = vm.nowNextOf(ch, System.currentTimeMillis()).first
                        val rec = nowP?.let { vm.recordingFor(ch, it) }
                        if (rec != null && rec.isRecording) add(TrackChoice("● Stop recording ${rec.title}", -4, null, 0, null, false, action = "recstop"))
                        else if (rec == null) add(TrackChoice("● Record what's on now" + (nowP?.let { " (${it.title})" } ?: ""), -4, null, 0, null, false, action = "recnow"))
                    }
                    if (archiveDays > 0) {
                        add(TrackChoice("Restart this programme (⏪)", -4, null, 0, null, false, action = "restart"))
                        add(TrackChoice("Catch up on this channel ($archiveDays day${if (archiveDays == 1) "" else "s"})", -4, null, 0, null, false, action = "catchup"))
                    }
                },
                currentVariantId = variant?.id,
                onPick = { choice ->
                    choice.action?.let { a ->
                        menuOpen = false
                        when {
                            a == "side" -> { pickSecond = DualLayout.Side; listOpen = true }
                            a == "pip" -> { pickSecond = DualLayout.Corner; listOpen = true }
                            a == "restart" -> vm.restartProgramme(ch)
                            a == "recnow" -> vm.recordNow(ch)
                            a == "recstop" -> vm.nowNextOf(ch, System.currentTimeMillis()).first?.let { p -> vm.recordingFor(ch, p) }?.let { vm.stopRecording(it) }
                            a == "catchup" -> catchupOpen = true
                            a == "layout" -> vm.toggleDualLayout()
                            a == "swap" -> vm.swapDual()
                            a == "move" -> vm.cornerPos.value = (vm.cornerPos.value + 1) % 4
                            a == "change" -> listOpen = true
                            a == "close" -> vm.closeSecond()
                            a.startsWith("sound:") -> vm.dualSound.value = DualSound.valueOf(a.removePrefix("sound:"))
                        }
                        return@TrackMenu
                    }
                    if (choice.boost != null) {
                        vm.setBoost(ch, choice.boost)
                        menuOpen = false
                        return@TrackMenu
                    }
                    if (choice.smooth != null) {
                        vm.setSmooth(ch, choice.smooth)
                        menuOpen = false
                        return@TrackMenu
                    }
                    if (choice.variant != null) {
                        vm.chooseVariant(choice.variant)
                        menuOpen = false
                        return@TrackMenu
                    }
                    val b = player.trackSelectionParameters.buildUpon()
                    if (choice.group == null) {
                        b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                    } else {
                        b.setTrackTypeDisabled(choice.type, false)
                        b.setOverrideForType(TrackSelectionOverride(choice.group.mediaTrackGroup, choice.index))
                    }
                    player.trackSelectionParameters = b.build()
                    val old = vm.trackPrefFor(ch)
                    vm.setTrackPref(
                        ch,
                        when {
                            choice.type == C.TRACK_TYPE_AUDIO -> old.copy(audio = choice.language)
                            choice.group == null -> old.copy(text = null)
                            else -> old.copy(text = choice.language ?: "und")
                        },
                    )
                    menuOpen = false
                },
            )
        }
    }
}

@Composable
private fun InfoBanner(
    vm: AppViewModel,
    channel: Channel,
    title: String,
    episodeLine: String?,
    desc: String?,
    times: String?,
    progress: Float?,
    next: String?,
    note: String?,
    isError: Boolean,
    details: String?,
    modifier: Modifier,
) {
    Row(
        modifier
            .padding(32.dp)
            .fillMaxWidth()
            .background(TT.Overlay, RoundedCornerShape(12.dp))
            .padding(horizontal = 28.dp, vertical = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            ChannelLogo(vm.logoUrl(channel), channel.name, 56.dp)
            Text("${channel.num}", fontFamily = Mono, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    channel.name.uppercase() + if (vm.isFavourite(channel)) "  ★" else "",
                    color = TT.Accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.5.sp,
                )
                Spacer(Modifier.width(8.dp))
                QualityBadge(vm.playingVariant.value?.quality ?: channel.quality)
            }
            Text(title, fontSize = 26.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            // v0.5.4: episode and a short description, when the guide has them.
            if (episodeLine != null) Text(episodeLine, fontSize = 14.sp, color = TT.Soft, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (desc != null) Text(desc, fontSize = 13.sp, color = TT.Muted, lineHeight = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (times != null && progress != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(times, fontFamily = Mono, fontSize = 14.sp, color = TT.Soft)
                    Spacer(Modifier.width(14.dp))
                    ProgressTrack(progress, TT.Accent, Modifier.weight(1f))
                }
            }
            if (next != null) Text(next, fontSize = 14.sp, color = TT.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (details != null) Text(details, fontFamily = Mono, fontSize = 13.sp, color = TT.Soft)
            if (note != null) Text(note, fontSize = 15.sp, color = if (isError) TT.Error else TT.Accent)
        }
        Column(Modifier.width(210.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text("Up / Down  Channel list", fontSize = 13.sp, color = TT.Muted)
            Text("OK again  Stream info", fontSize = 13.sp, color = TT.Muted)
            Text("Menu  Quality, smooth, audio, subs", fontSize = 13.sp, color = TT.Muted)
            Text("Back  Last channel", fontSize = 13.sp, color = TT.Muted)
        }
    }
}

@Composable
private fun ZapList(vm: AppViewModel, categoryId: String?, currentId: Int, onPick: (Channel) -> Unit) {
    val guide by vm.guide.collectAsState()
    val now by vm.now.collectAsState()
    val list = remember(categoryId) { vm.channelsFor(categoryId) }
    val startIndex = list.indexOfFirst { it.id == currentId }.coerceAtLeast(0)
    val state = rememberLazyListState(initialFirstVisibleItemIndex = (startIndex - 2).coerceAtLeast(0))
    val currentFocus = remember { FocusRequester() }

    LazyColumn(
        state = state,
        modifier = Modifier
            .padding(32.dp)
            .width(420.dp)
            .fillMaxHeight()
            .background(TT.Overlay, RoundedCornerShape(10.dp))
            .padding(vertical = 12.dp),
    ) {
        itemsIndexed(list, key = { _, c -> c.id }) { i, c ->
            val (nowP, _) = remember(c.id, now, guide) { vm.nowNextOf(c, now) }
            TvTile(
                onClick = { onPick(c) },
                radius = 0.dp,
                selected = c.id == currentId,
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (i == startIndex) Modifier.focusRequester(currentFocus) else Modifier),
            ) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    ChannelLogo(vm.logoUrl(c), c.name, 28.dp)
                    Spacer(Modifier.width(10.dp))
                    Text("${c.num}", fontFamily = Mono, color = TT.Soft, fontSize = 14.sp, modifier = Modifier.width(44.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(c.name, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                            Spacer(Modifier.width(6.dp))
                            QualityBadge(c.quality)
                        }
                        Text(nowP?.title ?: "No guide data", color = TT.Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        delay(100)
        runCatching { currentFocus.requestFocus() }
    }
}

/** Audio and subtitle choices from the stream (spec R3). */
@Composable
internal fun TrackMenu(
    tracks: Tracks,
    qualities: List<Channel>,
    currentVariantId: Int?,
    smoothSecs: Int? = null,
    boostDb: Int? = null,
    extra: List<TrackChoice> = emptyList(),
    /** Only the [extra] actions, no sound or subtitle choices (v0.7, the guide's menu). */
    actionsOnly: Boolean = false,
    onPick: (TrackChoice) -> Unit,
) {
    val choices = remember(tracks, qualities, currentVariantId, smoothSecs, boostDb, extra) {
        val out = mutableListOf<TrackChoice>()
        out.addAll(extra) // v0.6: two channels, catch-up and restart come first
        qualities.forEachIndexed { i, v ->
            val label = "Quality: " + (v.quality ?: "Version ${i + 1}") + (v.source?.let { " - $it" } ?: "") + (if (i == 0) " (best)" else "")
            out += TrackChoice(label, -1, null, 0, null, v.id == currentVariantId, variant = v)
        }
        // Live TV only: the VOD player leaves smoothSecs null (v0.4.1).
        if (smoothSecs != null) {
            SmoothPlayback.CHOICES.forEach { secs ->
                val label = if (secs == 0) "Smooth playback: off (normal)" else "Smooth playback: $secs s cushion"
                out += TrackChoice(label, -2, null, 0, null, secs == smoothSecs, smooth = secs)
            }
        }
        // Live TV only: louder for quiet channels, remembered per channel (v0.5.3).
        if (boostDb != null) {
            listOf(0, 3, 6, 9).forEach { db ->
                out += TrackChoice(if (db == 0) "Volume boost: off" else "Volume boost: +$db dB", -3, null, 0, null, db == boostDb, boost = db)
            }
        }
        for (type in if (actionsOnly) emptyList() else listOf(C.TRACK_TYPE_AUDIO, C.TRACK_TYPE_TEXT)) {
            if (type == C.TRACK_TYPE_TEXT) {
                out += TrackChoice("Subtitles off", type, null, 0, null, false)
            }
            tracks.groups.filter { it.type == type }.forEach { g ->
                for (i in 0 until g.length) {
                    if (!g.isTrackSupported(i)) continue
                    val f = g.getTrackFormat(i)
                    val lang = f.language
                    val name = f.label ?: lang?.let { Locale(it).displayLanguage.ifBlank { it } } ?: "Track ${i + 1}"
                    val prefix = if (type == C.TRACK_TYPE_AUDIO) "Audio" else "Subtitles"
                    out += TrackChoice("$prefix: $name", type, g, i, lang, g.isTrackSelected(i))
                }
            }
        }
        out
    }
    val firstFocus = remember { FocusRequester() }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterEnd) {
        LazyColumn(
            Modifier
                .padding(32.dp)
                .width(380.dp)
                .background(TT.Overlay, RoundedCornerShape(10.dp))
                .padding(vertical = 12.dp),
        ) {
            itemsIndexed(choices) { i, c ->
                TvTile(
                    onClick = { onPick(c) },
                    radius = 0.dp,
                    selected = c.selected,
                    modifier = Modifier.fillMaxWidth().then(if (i == 0) Modifier.focusRequester(firstFocus) else Modifier),
                ) {
                    Text(
                        (if (c.selected) "✓  " else "    ") + c.label,
                        fontSize = 15.sp,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                    )
                }
            }
        }
    }
    LaunchedEffect(Unit) {
        delay(100)
        runCatching { firstFocus.requestFocus() }
    }
}

/** Past programmes on a channel with catch-up, newest first; OK plays one (v0.6). */
@Composable
internal fun CatchupPanel(vm: AppViewModel, channel: Channel, onPick: (Programme) -> Unit, onClose: () -> Unit) {
    var list by remember { mutableStateOf<List<Programme>?>(null) }
    LaunchedEffect(channel.id) { list = vm.catchupFor(channel) }
    BackHandler { onClose() }
    val first = remember { FocusRequester() }
    val dayFmt = remember { java.text.SimpleDateFormat("EEE d MMM", Locale.UK) }
    Column(
        Modifier.fillMaxHeight().width(460.dp).background(TT.Overlay).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text("Catch up  ·  ${channel.name}", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        val l = list
        when {
            l == null -> Text("Loading…", color = TT.Soft, fontSize = 13.sp)
            l.isEmpty() -> Text("Nothing to catch up on yet for this channel.", color = TT.Soft, fontSize = 13.sp)
            else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                itemsIndexed(l, key = { _, p -> p.start }) { i, p ->
                    TvTile(
                        onClick = { onPick(p) },
                        radius = 8.dp,
                        restColor = TT.Card,
                        focusedColor = TT.CardFocus,
                        modifier = Modifier.fillMaxWidth().then(if (i == 0) Modifier.focusRequester(first) else Modifier),
                    ) {
                        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                            Text(p.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${dayFmt.format(java.util.Date(p.start))}  ${hhmm(p.start)} - ${hhmm(p.stop)}", color = TT.Dim, fontSize = 11.sp)
                        }
                    }
                }
            }
        }
    }
    LaunchedEffect(list) {
        if (!list.isNullOrEmpty()) {
            delay(80)
            runCatching { first.requestFocus() }
        }
    }
}
