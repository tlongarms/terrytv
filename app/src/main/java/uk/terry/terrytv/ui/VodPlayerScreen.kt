@file:OptIn(ExperimentalTvMaterial3Api::class)

package uk.terry.terrytv.ui

import android.view.KeyEvent as AndroidKeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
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
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Text
import kotlinx.coroutines.delay

/**
 * Player for films and episodes (v0.4). Separate from the live player so live TV keeps
 * exactly the behaviour it has. OK pauses, Left / Right skip, Menu picks audio and subtitles.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
fun VodPlayerScreen(vm: AppViewModel) {
    val play by vm.vodPlay.collectAsState()
    val nextUp by vm.nextUp.collectAsState()
    var countdown by remember { mutableIntStateOf(10) }
    // v0.5.3: Rewind jumps back 10 s and shows subtitles for a moment ("what did they say?").
    var subsBoost by remember { mutableIntStateOf(0) }
    val context = LocalContext.current
    // Providers send films and episodes through several redirects, and some hops switch between
    // http and https. The default player refuses that switch (ERROR_CODE_IO_BAD_HTTP_STATUS), so allow it.
    val player = remember {
        // v0.6.2: secure name lookups, so broadband DNS blocks (EE and others) don't stop a title.
        val http = uk.terry.terrytv.data.Net.media(15_000, 20_000)
            .setDefaultRequestProperties(vm.vodPlay.value?.headers.orEmpty()) // recordings need the Dispatcharr key (v0.7)
        ExoPlayer.Builder(context, uk.terry.terrytv.data.Sound.renderers(context))
            .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(context, http)))
            .build()
            .apply { playWhenReady = true }
    }

    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var playing by remember { mutableStateOf(true) }
    var buffering by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var overlayToken by remember { mutableIntStateOf(0) }
    var overlayVisible by remember { mutableStateOf(true) }
    var menuOpen by remember { mutableStateOf(false) }
    var tracks by remember { mutableStateOf(Tracks.EMPTY) }
    val rootFocus = remember { FocusRequester() }

    fun save() {
        val p = play ?: return
        val dur = player.duration.takeIf { it > 0 && it != C.TIME_UNSET } ?: return
        vm.saveVodPosition(p, player.currentPosition, dur)
    }

    DisposableEffect(Unit) {
        onDispose {
            save()
            player.release()
        }
    }

    StopWhenInBackground(player, live = false)

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                buffering = state == Player.STATE_BUFFERING
                if (state == Player.STATE_READY) error = null
                if (state == Player.STATE_ENDED) vm.onVodEnded()
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
            }

            override fun onPlayerError(e: PlaybackException) {
                vm.reportPlayFailure(listOfNotNull(play?.title, play?.subtitle).joinToString(" - ").ifBlank { "?" }, e)
                error = friendlyError(e, live = false)
                overlayToken++
            }

            override fun onTracksChanged(t: Tracks) {
                tracks = t
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }

    // A new title (or the next episode): load it, starting at the saved point.
    LaunchedEffect(play?.key) {
        val p = play ?: return@LaunchedEffect
        error = null
        // v0.5.3: use the audio and subtitle language chosen last time.
        val (aud, txt) = vm.vodTracks.value
        val tb = player.trackSelectionParameters.buildUpon().clearOverrides()
        aud?.let { tb.setPreferredAudioLanguage(it) }
        when (txt) {
            null -> Unit
            "off" -> tb.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            else -> tb.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).setPreferredTextLanguage(txt)
        }
        player.trackSelectionParameters = tb.build()
        uk.terry.terrytv.data.Net.clearTrail()
        player.setMediaItem(MediaItem.fromUri(p.url), p.startAtMs)
        player.prepare()
        player.playWhenReady = true
        overlayToken++
    }

    // Progress for the bar, and a resume save every 10 seconds.
    LaunchedEffect(Unit) {
        var ticks = 0
        while (true) {
            delay(500)
            position = player.currentPosition
            duration = player.duration.takeIf { it > 0 && it != C.TIME_UNSET } ?: 0L
            if (++ticks % 20 == 0 && player.isPlaying) save()
        }
    }

    LaunchedEffect(overlayToken, playing) {
        overlayVisible = true
        if (playing) {
            delay(4_000)
            overlayVisible = false
        }
    }

    LaunchedEffect(subsBoost) {
        if (subsBoost == 0) return@LaunchedEffect
        delay(15_000)
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            .build()
        subsBoost = 0
    }

    // v0.5.3: "Next episode in 10" countdown, then it plays; OK plays now, Back cancels.
    LaunchedEffect(nextUp) {
        if (nextUp == null) return@LaunchedEffect
        countdown = 10
        while (countdown > 0) {
            delay(1_000)
            countdown--
        }
        vm.playNextUpNow()
    }

    LaunchedEffect(menuOpen) {
        if (!menuOpen) runCatching { rootFocus.requestFocus() }
    }

    BackHandler {
        when {
            nextUp != null -> vm.cancelNextUp()
            menuOpen -> menuOpen = false
            else -> {
                save()
                vm.closeVodPlayer()
            }
        }
    }

    fun seekBy(ms: Long) {
        val dur = player.duration.takeIf { it > 0 && it != C.TIME_UNSET } ?: return
        player.seekTo((player.currentPosition + ms).coerceIn(0L, maxOf(0L, dur - 1_000)))
        position = player.currentPosition
        overlayToken++
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(rootFocus)
            .focusable()
            .onPreviewKeyEvent { ev ->
                if (vm.stillAsking.value) return@onPreviewKeyEvent false // v0.5.4: the question has the remote
                if (menuOpen) return@onPreviewKeyEvent false
                if (nextUp != null) {
                    val code = ev.nativeKeyEvent.keyCode
                    if (ev.type == KeyEventType.KeyDown && (code == AndroidKeyEvent.KEYCODE_DPAD_CENTER || code == AndroidKeyEvent.KEYCODE_ENTER)) vm.playNextUpNow()
                    return@onPreviewKeyEvent code != AndroidKeyEvent.KEYCODE_BACK
                }
                if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                // Held Left / Right skip further the longer they are held.
                val repeat = ev.nativeKeyEvent.repeatCount
                val step = if (repeat > 10) 6 else if (repeat > 3) 3 else 1
                when (ev.nativeKeyEvent.keyCode) {
                    AndroidKeyEvent.KEYCODE_DPAD_CENTER, AndroidKeyEvent.KEYCODE_ENTER,
                    AndroidKeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, AndroidKeyEvent.KEYCODE_SPACE -> {
                        if (repeat == 0) {
                            if (player.isPlaying) player.pause() else player.play()
                            overlayToken++
                        }
                        true
                    }
                    AndroidKeyEvent.KEYCODE_MEDIA_PLAY -> { player.play(); overlayToken++; true }
                    AndroidKeyEvent.KEYCODE_MEDIA_PAUSE -> { player.pause(); overlayToken++; true }
                    AndroidKeyEvent.KEYCODE_DPAD_LEFT -> { seekBy(-10_000L * step); true }
                    AndroidKeyEvent.KEYCODE_MEDIA_REWIND -> {
                        seekBy(-10_000L * step)
                        val showingSubs = player.currentTracks.groups.any { it.type == C.TRACK_TYPE_TEXT && it.isSelected }
                        val hasSubs = player.currentTracks.groups.any { it.type == C.TRACK_TYPE_TEXT }
                        if (repeat == 0 && hasSubs && !showingSubs) {
                            val saved = vm.vodTracks.value.second?.takeIf { it != "off" } ?: "en"
                            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                                .setPreferredTextLanguage(saved)
                                .build()
                            subsBoost++
                        } else if (subsBoost > 0) {
                            subsBoost++ // already showing because of a rewind: keep them a little longer
                        }
                        true
                    }
                    AndroidKeyEvent.KEYCODE_DPAD_RIGHT, AndroidKeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { seekBy(30_000L * step); true }
                    AndroidKeyEvent.KEYCODE_DPAD_UP, AndroidKeyEvent.KEYCODE_DPAD_DOWN, AndroidKeyEvent.KEYCODE_INFO -> { overlayToken++; true }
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
                    this.player = player
                }
            },
            modifier = Modifier.fillMaxSize(),
        )

        val p = play
        if (p != null && (overlayVisible || error != null || buffering)) {
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(32.dp)
                    .fillMaxWidth()
                    .background(TT.Overlay, RoundedCornerShape(12.dp))
                    .padding(horizontal = 28.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(p.title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                p.subtitle?.let { Text(it, color = TT.Soft, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (playing) "▶" else "❚❚", color = TT.Accent, fontSize = 14.sp, modifier = Modifier.width(26.dp))
                    Text(clock(position), fontFamily = Mono, color = TT.Soft, fontSize = 13.sp)
                    Spacer(Modifier.width(12.dp))
                    ProgressTrack(if (duration > 0) position.toFloat() / duration else 0f, TT.Accent, Modifier.weight(1f))
                    Spacer(Modifier.width(12.dp))
                    Text(if (duration > 0) "-" + clock(duration - position) else "--:--", fontFamily = Mono, color = TT.Soft, fontSize = 13.sp)
                }
                val note = when {
                    error != null -> error
                    buffering -> "Loading…"
                    else -> null
                }
                if (note != null) Text(note, color = if (error != null) TT.Error else TT.Accent, fontSize = 14.sp)
                Text("OK  Pause / play     Left / Right  Back 10 s / forward 30 s     ⏪  Back 10 s with subtitles     Menu  Audio and subtitles     Back  Stop", color = TT.Muted, fontSize = 12.sp)
            }
        }

        // v0.5.4: pause after 4 hours with no button pressed.
        StillWatching(vm, onPause = { player.pause() }, onResume = { player.play() })

        nextUp?.let { n ->
            Column(
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(32.dp)
                    .background(TT.Overlay, RoundedCornerShape(12.dp))
                    .padding(horizontal = 24.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text("Next episode in $countdown", color = TT.Accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text("S${n.episode.season} E${n.episode.num}  ${n.episode.title}", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("OK  Play now     Back  Stop", color = TT.Muted, fontSize = 12.sp)
            }
        }

        if (menuOpen) {
            TrackMenu(
                tracks = tracks,
                qualities = emptyList(),
                currentVariantId = null,
                onPick = { choice ->
                    val b = player.trackSelectionParameters.buildUpon()
                    // v0.5.3: remember the language for the next film or episode.
                    val (aud, txt) = vm.vodTracks.value
                    val lang = choice.language
                    when {
                        choice.group == null -> vm.saveVodTracks(aud, "off")
                        choice.type == C.TRACK_TYPE_AUDIO -> vm.saveVodTracks(lang ?: aud, txt)
                        choice.type == C.TRACK_TYPE_TEXT -> vm.saveVodTracks(aud, lang ?: txt)
                    }
                    if (choice.group == null) {
                        b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                    } else {
                        b.setTrackTypeDisabled(choice.type, false)
                        b.setOverrideForType(TrackSelectionOverride(choice.group.mediaTrackGroup, choice.index))
                    }
                    player.trackSelectionParameters = b.build()
                    menuOpen = false
                },
            )
        }
    }
}

private fun clock(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, (s % 3600) / 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}
