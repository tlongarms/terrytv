package uk.terry.terrytv.pc

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import uk.terry.terrytv.data.versionLabel
import uk.terry.terrytv.ui.Screen
import uk.terry.terrytv.ui.TT
import uk.terry.terrytv.ui.hhmm

/** What the panel beside the picture shows. */
enum class Side { Channels, Options, Catchup }

/** A bar to drag or click; [onSet] gets 0..1 while dragging and once more when let go. */
@Composable
private fun Slider(fraction: Float, modifier: Modifier, onSet: (Float, Boolean) -> Unit) {
    val set by rememberUpdatedState(onSet)
    Box(
        modifier.height(22.dp).pointerInput(Unit) {
            awaitEachGesture {
                fun at(x: Float) = (x / size.width).coerceIn(0f, 1f)
                var x = awaitFirstDown().position.x
                set(at(x), false)
                while (true) {
                    val c = awaitPointerEvent().changes.first()
                    x = c.position.x
                    c.consume()
                    if (!c.pressed) break
                    set(at(x), false)
                }
                set(at(x), true)
            }
        },
        contentAlignment = Alignment.Center,
    ) { Progress(fraction, Modifier.fillMaxWidth()) }
}

/** The strip under (or, in full screen, over) the picture. */
@Composable
fun ControlStrip(app: PcApp) {
    val vm = app.vm
    val pb = app.playback
    val s by pb.state.collectAsState()
    val live by pb.live.collectAsState()
    val vod by pb.vod.collectAsState()
    val volume by pb.volume.collectAsState()
    val muted by pb.muted.collectAsState()
    val channel by vm.playing.collectAsState()
    val now by vm.now.collectAsState()
    val nextUp by vm.nextUp.collectAsState()
    val reminder by vm.dueReminder.collectAsState()
    vm.guide.collectAsState().value
    var dragging by remember { mutableStateOf<Float?>(null) }

    Column(Modifier.fillMaxSize().background(TT.Bg).padding(horizontal = 16.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        val nowP = channel?.takeIf { live != null }?.let { vm.nowNextOf(it, now).first }
        Row(Modifier.height(22.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (live != null) {
                Label(nowP?.let { hhmm(it.start) } ?: "", TT.Dim, 12.sp)
                Progress(nowP?.let { part(it, now) } ?: 0f, Modifier.weight(1f))
                Label(nowP?.let { hhmm(it.stop) } ?: "", TT.Dim, 12.sp)
            } else {
                Label(clockTime(dragging?.let { (it * s.duration).toLong() } ?: s.position), TT.Soft, 12.sp)
                Slider(dragging ?: if (s.duration > 0) s.position.toFloat() / s.duration else 0f, Modifier.weight(1f)) { f, done ->
                    if (s.duration > 0) {
                        dragging = if (done) null else f
                        if (done) pb.seekTo((f * s.duration).toLong())
                    }
                }
                Label(if (s.duration > 0) "-" + clockTime(s.duration - s.position) else "--:--", TT.Soft, 12.sp)
            }
        }
        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Btn("◄  Back", { app.leavePlayer() })
            Btn(if (s.paused || s.error != null) "►" else "❚❚", { pb.togglePause() }, primary = true)
            if (live != null) {
                Btn("CH −", { vm.zap(-1) })
                Btn("CH +", { vm.zap(1) })
                if (s.behindLive > 20_000) Btn("Go to live", { pb.reload() })
            } else {
                Btn("−10s", { pb.seekBy(-10) })
                Btn("+30s", { pb.seekBy(30) })
            }
            Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                val note = s.error ?: if (s.loading) "Loading…" else if (s.buffering) "Buffering…" else null
                val due = reminder
                val next = nextUp
                when {
                    next != null -> NextUp(app, next.episode.let { "S${it.season} E${it.num}  ${it.title}" })
                    due != null -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Label("Starting now: ${due.title} on ${due.channelName}", Color.White, 13.sp, FontWeight.SemiBold, Modifier.weight(1f, false))
                        Btn("Watch", { vm.watchReminder() }, primary = true)
                        Btn("Dismiss", { vm.dismissReminder() })
                    }
                    else -> {
                        Label(if (live != null) "${channel?.num ?: ""}  ${channel?.name ?: ""}" + (nowP?.let { "   ·   ${it.title}" } ?: "") else vod?.title ?: "", Color.White, 15.sp, FontWeight.SemiBold)
                        Label(note ?: if (live != null) s.info else vod?.subtitle ?: s.info, if (s.error != null) TT.Error else TT.Dim, 12.sp, lines = 2)
                    }
                }
            }
            Btn(if (muted) "Muted" else "Vol", { pb.toggleMute() }, active = muted)
            Slider(volume / 100f, Modifier.width(90.dp)) { f, _ -> pb.setVolume((f * 100).toInt()) }
            if (live != null) Btn("Channels", { app.toggleSide(Side.Channels) }, active = app.side == Side.Channels)
            Btn("Options", { app.toggleSide(Side.Options) }, active = app.side == Side.Options)
            Btn(if (app.fullscreen) "Exit full screen" else "Full screen", { app.toggleFullscreen() })
        }
    }
}

@Composable
private fun NextUp(app: PcApp, title: String) {
    var left by remember(title) { mutableStateOf(10) }
    LaunchedEffect(title) {
        while (left > 0) { kotlinx.coroutines.delay(1_000); left-- }
        app.vm.playNextUpNow()
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Label("Next in $left:  $title", Color.White, 14.sp, FontWeight.SemiBold, Modifier.weight(1f, false))
        Btn("Play now", { app.vm.playNextUpNow() }, primary = true)
        Btn("Stop", { app.vm.cancelNextUp() })
    }
}

@Composable
fun SidePanel(app: PcApp) {
    val vm = app.vm
    val channel by vm.playing.collectAsState()
    Column(Modifier.fillMaxSize().background(TT.Bg).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val title = when (app.side) { Side.Channels -> "Channels"; Side.Catchup -> "Catch up"; else -> "Options" }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Label(title, Color.White, 17.sp, FontWeight.Bold, Modifier.weight(1f))
            Btn("Close", { app.side = null })
        }
        when (app.side) {
            Side.Channels -> ChannelPicker(app)
            Side.Options -> Options(app)
            Side.Catchup -> channel?.let { ch -> CatchupList(vm, ch) { app.side = null; vm.playCatchup(ch, it) } }
            null -> Unit
        }
    }
}

@Composable
private fun ChannelPicker(app: PcApp) {
    val vm = app.vm
    val channel by vm.playing.collectAsState()
    val now by vm.now.collectAsState()
    var search by remember { mutableStateOf("") }
    val group = remember(channel) { vm.channelsFor(vm.playingCategoryId()) }
    val list = if (search.isBlank()) group else vm.searchChannels(search)
    TextBox(search, { search = it }, "Search all channels", Modifier.fillMaxWidth())
    Box(Modifier.fillMaxSize()) {
        val state = rememberLazyListState()
        LaunchedEffect(group) { state.scrollToItem((group.indexOfFirst { it.id == channel?.id } - 3).coerceAtLeast(0)) }
        LazyColumn(Modifier.fillMaxSize().padding(end = 12.dp), state, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items(list, key = { it.id }) { ch ->
                ChannelRow(app, ch, now, ch.id == channel?.id, false, { vm.play(ch) }, { vm.play(ch) }, compact = true)
            }
        }
        Bar(state)
    }
}

@Composable
private fun Options(app: PcApp) {
    val vm = app.vm
    val pb = app.playback
    val s by pb.state.collectAsState()
    val live by pb.live.collectAsState()
    val primary by vm.playing.collectAsState()
    val favourites by vm.favourites.collectAsState()
    vm.smoothPrefs.collectAsState().value
    vm.boostPrefs.collectAsState().value
    @Composable
    fun Head(t: String) = Label(t, TT.Muted, 12.sp, FontWeight.SemiBold, Modifier.padding(top = 8.dp))
    @Composable
    fun Choice(t: String, on: Boolean, act: () -> Unit) = Tile(act, Modifier.fillMaxWidth(), selected = on, color = TT.Card, selectedColor = TT.Accent) {
        Label(t, if (on) Color.White else TT.Soft, 13.sp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
    }
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val ch = primary?.takeIf { live != null && vm.screen.value == Screen.Player }
        if (ch != null) {
            Choice(if (vm.isFavourite(ch) && favourites.isNotEmpty()) "★  Remove from favourites" else "☆  Add to favourites", false) { vm.toggleFavourite(ch) }
            if (vm.dvrOn) Choice("●  Record what's on now", false) { vm.recordNow(ch) }
            if (vm.archiveDaysOf(ch) > 0) {
                Choice("Watch from the start", false) { app.side = null; vm.restartProgramme(ch) }
                Choice("Catch up on this channel", false) { app.side = Side.Catchup }
            }
            val versions = vm.variantsOf(ch)
            if (versions.size > 1) {
                Head("Version")
                versions.forEach { v -> Choice(v.versionLabel, v.id == live?.id) { vm.chooseVariant(v) } }
            }
        }
        val audio = s.tracks.filter { it.type == "audio" }
        if (audio.size > 1) {
            Head("Audio")
            audio.forEach { t -> Choice(t.label, t.selected) { pb.pickTrack("audio", t) } }
        }
        Head("Subtitles")
        val subs = s.tracks.filter { it.type == "sub" }
        Choice(if (subs.isEmpty()) "None available" else "Off", subs.none { it.selected }) { pb.pickTrack("sub", null) }
        subs.forEach { t -> Choice(t.label, t.selected) { pb.pickTrack("sub", t) } }
        if (ch != null) {
            Head("Smooth playback: waits before starting, to ride out gaps")
            val smooth = vm.smoothFor(ch)
            listOf(0 to "Off", 5 to "5 seconds", 10 to "10 seconds", 20 to "20 seconds").forEach { (n, t) -> Choice(t, smooth == n) { vm.setSmooth(ch, n); pb.reload() } }
            Head("Volume boost for this channel")
            val boost = vm.boostFor(ch)
            listOf(0 to "Off", 3 to "+3 dB", 6 to "+6 dB", 9 to "+9 dB").forEach { (n, t) -> Choice(t, boost == n) { vm.setBoost(ch, n) } }
        }
    }
}
