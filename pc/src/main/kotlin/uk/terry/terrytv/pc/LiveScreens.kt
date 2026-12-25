package uk.terry.terrytv.pc

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import uk.terry.terrytv.data.Channel
import uk.terry.terrytv.data.DvrRecording
import uk.terry.terrytv.data.Programme
import uk.terry.terrytv.data.key
import uk.terry.terrytv.ui.AppViewModel
import uk.terry.terrytv.ui.CAT_FAVOURITES
import uk.terry.terrytv.ui.CAT_RECENT
import uk.terry.terrytv.ui.Screen
import uk.terry.terrytv.ui.TT
import uk.terry.terrytv.ui.hhmm
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val MIN = 60_000L
private const val CONTINUE = "__continue_home"

fun part(p: Programme, now: Long) = (now - p.start).toFloat() / (p.stop - p.start).coerceAtLeast(1)

/** Channels: groups, the list, and a preview of the one clicked. Double click watches full size. */
@Composable
fun HomeScreen(app: PcApp) {
    val vm = app.vm
    val categories by vm.categories.collectAsState()
    val selected by vm.selectedCategory.collectAsState()
    val channels by vm.channelsInCategory.collectAsState()
    val refreshing by vm.refreshing.collectAsState()
    val error by vm.lastError.collectAsState()
    val hasData by vm.hasData.collectAsState()
    val now by vm.now.collectAsState()
    val vod by vm.vodData.collectAsState()
    val resume by vm.resumePoints.collectAsState()
    val live by app.playback.live.collectAsState()
    val continueItems = remember(vod, resume) { vm.continueItems(vod, resume) }
    var showContinue by remember { mutableStateOf(false) }
    var search by remember { mutableStateOf("") }
    var picked by remember { mutableStateOf<Channel?>(null) }
    val current = picked ?: live ?: vm.lastFocusedId?.let { vm.channelById(it) } ?: channels.firstOrNull()

    if (!hasData) {
        Message(if (refreshing) "Loading channels…" else if (error != null) "Could not load channels: $error" else "No channels yet")
        return
    }
    val list = if (search.isBlank()) channels else remember(search, channels) { vm.searchChannels(search) }
    Row(Modifier.fillMaxSize().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        val railState = rememberLazyListState()
        LazyColumn(Modifier.width(210.dp).fillMaxHeight(), railState, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            val top = categories.filter { it.id == CAT_FAVOURITES || it.id == CAT_RECENT }
            items(top, key = { it.id }) { c ->
                RailItem((if (c.id == CAT_FAVOURITES) "★ " else "") + c.name, c.count, !showContinue && c.id == selected) { showContinue = false; search = ""; vm.selectCategory(c.id) }
            }
            if (continueItems.isNotEmpty()) item(key = CONTINUE) {
                RailItem("Continue watching", continueItems.size, showContinue) { showContinue = true; search = "" }
            }
            items(categories - top.toSet(), key = { it.id }) { c ->
                RailItem(c.name, c.count, !showContinue && c.id == selected) { showContinue = false; search = ""; vm.selectCategory(c.id) }
            }
        }
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            TextBox(search, { search = it; showContinue = false }, "Search channels by name or number", Modifier.fillMaxWidth())
            if (showContinue) ContinueList(vm, continueItems) else Box(Modifier.fillMaxSize()) {
                val state = rememberLazyListState()
                LaunchedEffect(selected, search) { state.scrollToItem((list.indexOfFirst { it.id == current?.id } - 2).coerceAtLeast(0)) }
                if (list.isEmpty()) Message(
                    when {
                        search.isNotBlank() -> "No channels match \"${search.trim()}\""
                        selected == CAT_FAVOURITES -> "No favourites yet. Right-click any channel to add it."
                        else -> "No channels here"
                    },
                )
                LazyColumn(Modifier.fillMaxSize().padding(end = 12.dp), state, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(list, key = { it.id }) { ch ->
                        ChannelRow(app, ch, now, ch.id == current?.id, selected == CAT_FAVOURITES && search.isBlank(),
                            onClick = { picked = ch; app.playback.preview(ch) },
                            onWatch = { vm.play(ch, fromCategory = if (search.isBlank()) selected else null) })
                    }
                }
                Bar(state)
            }
        }
        Column(Modifier.width(420.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (current != null) PreviewPanel(app, current, now)
        }
    }
}

@Composable
fun ChannelRow(app: PcApp, ch: Channel, now: Long, selected: Boolean, movable: Boolean, onClick: () -> Unit, onWatch: () -> Unit, compact: Boolean = false) {
    val vm = app.vm
    val guide by vm.guide.collectAsState()
    val favourites by vm.favourites.collectAsState()
    val (nowP, nextP) = remember(ch, now, guide) { vm.nowNextOf(ch, now) }
    var menu by remember { mutableStateOf(false) }
    Tile(onClick, Modifier.fillMaxWidth(), selected, TT.Card, onDoubleClick = if (compact) null else onWatch, onMenu = { menu = true }) {
        Row(Modifier.fillMaxWidth().height(58.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            ChannelLogo(vm.logoUrl(ch), ch.name, 32.dp)
            Label("${ch.num}", TT.Soft, 12.sp, modifier = Modifier.width(if (compact) 44.dp else 52.dp).padding(start = 10.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Label(ch.name, Color.White, 14.sp, FontWeight.SemiBold, Modifier.weight(1f, false))
                    if (!compact) Badge(ch.quality)
                    if (!compact) vm.otherQualities(ch)?.let { Label(it, TT.Dim, 10.sp) }
                    if (ch.key in favourites) Label("★", TT.Star, 12.sp)
                }
                if (nowP == null) Label("No guide data", TT.Dim, 12.sp) else {
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Label(nowP.title, TT.Soft, 12.sp, modifier = Modifier.weight(1f, false))
                        if (!compact) nextP?.let { Label("Next ${hhmm(it.start)}  ${it.title}", TT.Dim, 12.sp, modifier = Modifier.weight(1f, false)) }
                    }
                    Progress(part(nowP, now), Modifier.fillMaxWidth(), if (selected) TT.Accent else TT.Dim)
                }
            }
        }
        ActionMenu(menu, { menu = false }, buildList {
            add("Watch" to onWatch)
            add((if (ch.key in favourites) "Remove from favourites" else "Add to favourites") to { vm.toggleFavourite(ch) })
            if (movable) {
                add("Move up" to { vm.moveFavourite(ch, -1) })
                add("Move down" to { vm.moveFavourite(ch, 1) })
            }
            if (vm.dvrOn) add("Record what's on now" to { vm.recordNow(ch) })
        })
    }
}

@Composable
private fun PreviewPanel(app: PcApp, ch: Channel, now: Long) {
    val vm = app.vm
    val live by app.playback.live.collectAsState()
    val state by app.playback.state.collectAsState()
    vm.guide.collectAsState().value
    val playing = live != null
    Box(
        Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color(0xFF0F1A30), RoundedCornerShape(10.dp)).border(1.dp, TT.Line, RoundedCornerShape(10.dp))
            .onGloballyPositioned { app.previewBounds = it.boundsInWindow() },
        contentAlignment = Alignment.Center,
    ) { Label(if (playing) state.error ?: "Loading…" else "Click a channel to preview it here", TT.Dim, 13.sp, lines = 3, modifier = Modifier.padding(20.dp)) }
    DisposableEffect(Unit) { onDispose { app.previewBounds = null } }

    // The panel follows the picture when something is playing.
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Label("${ch.num}  ${ch.name}", TT.Accent, 13.sp, FontWeight.SemiBold, Modifier.weight(1f, false))
        Badge(ch.quality)
        if (playing) Label(state.info, TT.Dim, 11.sp)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Btn("►  Watch full size", { vm.play(ch) }, primary = true)
        if (playing) Btn("Stop", { app.playback.stop() })
        if (vm.archiveDaysOf(ch) > 0) Btn("From the start", { vm.restartProgramme(ch) })
    }
    val (nowP, _) = vm.nowNextOf(ch, now)
    if (nowP != null) {
        Label(listOfNotNull(nowP.title, nowP.episode).joinToString("  ·  "), Color.White, 20.sp, FontWeight.Bold, lines = 2)
        Label("${hhmm(nowP.start)} - ${hhmm(nowP.stop)}   ·   ${((nowP.stop - now) / MIN).coerceAtLeast(0)} min left", TT.Soft, 12.sp)
        Progress(part(nowP, now), Modifier.fillMaxWidth())
        nowP.desc?.let { Label(it, TT.Soft, 13.sp, lines = 5) }
    } else Label("No guide data for this channel", TT.Dim)
    val later = vm.upcomingOf(ch, now, 6)
    if (later.isNotEmpty()) {
        Label("Coming up", TT.Muted, 12.sp, FontWeight.SemiBold)
        later.forEach { p ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Label(hhmm(p.start), TT.Dim, 12.sp, modifier = Modifier.width(48.dp))
                Label(p.title, TT.Soft, 12.sp)
            }
        }
    }
}

@Composable
private fun ContinueList(vm: AppViewModel, items: List<AppViewModel.ContinueItem>) {
    LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        items(items, key = { it.key }) { item ->
            var menu by remember { mutableStateOf(false) }
            Tile({ vm.openContinue(item) }, Modifier.fillMaxWidth(), color = TT.Card, onMenu = { menu = true }) {
                Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Picture(item.image, Modifier.width(40.dp).height(58.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Label(item.title, Color.White, 14.sp, FontWeight.SemiBold)
                        Label(item.subtitle, TT.Dim, 12.sp)
                        Progress(item.fraction, Modifier.fillMaxWidth(0.6f))
                    }
                }
                ActionMenu(menu, { menu = false }, listOf("Remove from Continue watching" to { vm.removeFromContinue(item) }))
            }
        }
    }
}

/** The guide: click a programme for what it is and what you can do with it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GuideScreen(app: PcApp) {
    val vm = app.vm
    val categories by vm.categories.collectAsState()
    val selected by vm.selectedCategory.collectAsState()
    val channels by vm.channelsInCategory.collectAsState()
    val now by vm.now.collectAsState()
    val reminders by vm.reminders.collectAsState()
    val recordings by vm.recordings.collectAsState()
    val guide by vm.guide.collectAsState()
    var from by remember { mutableStateOf(now - now % (30 * MIN)) }
    var pick by remember { mutableStateOf<Pair<Channel, Programme>?>(null) }
    var catchup by remember { mutableStateOf<Channel?>(null) }
    val first = now - now % (30 * MIN)
    fun move(hours: Double) { from = (from + (hours * 60 * MIN).toLong()).coerceIn(first - 30 * MIN, first + 22 * 60 * MIN) }

    val shown = pick ?: channels.firstOrNull { it.id == vm.lastFocusedId }?.let { ch -> vm.nowNextOf(ch, now).first?.let { ch to it } }
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth().height(132.dp).background(TT.Card, RoundedCornerShape(12.dp)).padding(14.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            if (shown == null) Message("Click a programme to see what it is, record it or set a reminder. Double-click one that's on now to watch it.") else {
                val (ch, p) = shown
                if (p.icon != null) Picture(vm.imageUrl(p.icon), Modifier.width(180.dp).fillMaxHeight())
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Label("${ch.num}  ${ch.name}   ·   ${hhmm(p.start)} - ${hhmm(p.stop)}", TT.Accent, 12.sp, FontWeight.SemiBold)
                    Label(listOfNotNull(p.title, p.subtitle, p.episode).joinToString("  ·  "), Color.White, 18.sp, FontWeight.Bold)
                    Label(p.desc ?: "No description", TT.Soft, 12.sp, lines = 3)
                }
                FlowRow(Modifier.width(380.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (p.start <= now) Btn("►  Watch", { vm.play(ch, selected) }, primary = true)
                    if (p.start > now) Btn(if (vm.hasReminder(ch, p) && reminders.isNotEmpty()) "Cancel reminder" else "Remind me", { vm.toggleReminder(ch, p) }, primary = true)
                    if (vm.dvrOn && p.stop > now) {
                        val rec = vm.recordingFor(ch, p, recordings)
                        when {
                            rec == null -> Btn("● Record", { vm.recordProgramme(ch, p) })
                            rec.isRecording -> Btn("Stop recording", { vm.stopRecording(rec) })
                            rec.isScheduled -> Btn("Cancel recording", { vm.deleteRecording(rec) })
                        }
                        Btn("● Every episode", { vm.recordSeries(ch, p, newOnly = false) })
                        Btn("● New episodes", { vm.recordSeries(ch, p, newOnly = true) })
                    }
                    if (vm.archiveDaysOf(ch) > 0) {
                        if (p.start <= now) Btn("From the start", { vm.playCatchup(ch, p, returnTo = Screen.Guide) })
                        Btn("Catch up", { catchup = ch })
                    }
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            var menu by remember { mutableStateOf(false) }
            Box {
                Btn((categories.firstOrNull { it.id == selected }?.name ?: "Channels") + "  ▾", { menu = true })
                ActionMenu(menu, { menu = false }, categories.map { c -> "${c.name}  (${c.count})" to { vm.selectCategory(c.id) } })
            }
            Spacer(Modifier.weight(1f))
            Btn("◄  Earlier", { move(-1.5) })
            Btn("Now", { from = first }, active = from == first)
            Btn("Later  ►", { move(1.5) })
            Btn("Tonight 8pm", {
                val eight = java.time.LocalDate.now().atTime(20, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
                from = eight.coerceAtLeast(first)
            })
        }
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val label = 210.dp
            val span = 180 * MIN
            val perMin = (maxWidth - label - 12.dp) / 180f
            val to = from + span
            Column {
                Row(Modifier.height(24.dp)) {
                    Label(SimpleDateFormat("EEE d MMM", Locale.UK).format(Date(from)), TT.Muted, 12.sp, FontWeight.SemiBold, Modifier.width(label))
                    Box { for (i in 0 until 6) Label(hhmm(from + i * 30 * MIN), TT.Muted, 12.sp, modifier = Modifier.offset(x = perMin * (i * 30f))) }
                }
                val state = rememberLazyListState()
                LaunchedEffect(selected) { state.scrollToItem((channels.indexOfFirst { it.id == vm.lastFocusedId } - 2).coerceAtLeast(0)) }
                Box(Modifier.fillMaxSize()) {
                    LazyColumn(Modifier.fillMaxSize(), state, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(channels, key = { it.id }) { ch ->
                            Row(Modifier.height(50.dp)) {
                                Tile({ vm.play(ch, selected) }, Modifier.width(label - 6.dp).fillMaxHeight(), color = TT.Card) {
                                    Row(Modifier.fillMaxSize().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        ChannelLogo(vm.logoUrl(ch), ch.name, 26.dp)
                                        Label("${ch.num}", TT.Dim, 11.sp)
                                        Label(ch.name, Color.White, 12.sp, FontWeight.SemiBold)
                                    }
                                }
                                Spacer(Modifier.width(6.dp))
                                Box(Modifier.fillMaxHeight().width(perMin * 180f)) {
                                    val list = remember(ch, guide, from) { vm.programmesOf(ch).filter { it.stop > from && it.start < to } }
                                    if (list.isEmpty()) Label("No guide data", TT.Dim, 12.sp, modifier = Modifier.align(Alignment.CenterStart).padding(start = 10.dp))
                                    list.forEach { p ->
                                        val a = maxOf(p.start, from)
                                        val b = minOf(p.stop, to)
                                        val on = p.start <= now && p.stop > now
                                        val rec = vm.recordingFor(ch, p, recordings)
                                        val reminded = reminders.any { it.streamId == ch.id && it.start == p.start }
                                        Tile(
                                            { pick = ch to p },
                                            Modifier.offset(x = perMin * ((a - from) / MIN.toFloat())).width((perMin * ((b - a) / MIN.toFloat()) - 3.dp).coerceAtLeast(2.dp)).fillMaxHeight(),
                                            selected = shown?.first?.id == ch.id && shown.second.start == p.start,
                                            color = if (on) Color(0xFF122240) else TT.Card,
                                            onDoubleClick = { if (on) vm.play(ch, selected) },
                                        ) {
                                            Column(Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
                                                val mark = if (rec?.isRecording == true) "◉ " else if (rec != null) "● " else if (reminded) "◔ " else ""
                                                Label(mark + p.title, if (rec != null) TT.Live else if (on) Color.White else TT.Soft, 12.sp, FontWeight.SemiBold)
                                                Label(hhmm(p.start), TT.Dim, 11.sp)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (now in from until to) Box(Modifier.offset(x = label + perMin * ((now - from) / MIN.toFloat())).width(2.dp).fillMaxHeight().background(TT.Live))
                    Bar(state)
                }
            }
        }
    }
    catchup?.let { ch -> CatchupDialog(vm, ch, Screen.Guide) { catchup = null } }
}

@Composable
fun CatchupDialog(vm: AppViewModel, ch: Channel, returnTo: Screen, onClose: () -> Unit) {
    CoversVideo()
    Box(Modifier.fillMaxSize().background(Color(0xB3070B16)), contentAlignment = Alignment.Center) {
        Column(Modifier.width(560.dp).fillMaxHeight(0.8f).background(TT.Card, RoundedCornerShape(14.dp)).padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Label("Catch up on ${ch.name}", Color.White, 18.sp, FontWeight.Bold, Modifier.weight(1f))
                Btn("Close", onClose)
            }
            CatchupList(vm, ch) { onClose(); vm.playCatchup(ch, it, returnTo) }
        }
    }
}

@Composable
fun CatchupList(vm: AppViewModel, ch: Channel, onPick: (Programme) -> Unit) {
    var list by remember(ch.id) { mutableStateOf<List<Programme>?>(null) }
    LaunchedEffect(ch.id) { list = vm.catchupFor(ch) }
    val l = list
    when {
        l == null -> Message("Loading…")
        l.isEmpty() -> Message("Nothing to catch up on for this channel")
        else -> Box {
            val state = rememberLazyListState()
            LazyColumn(Modifier.fillMaxSize().padding(end = 12.dp), state, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                items(l) { p ->
                    Tile({ onPick(p) }, Modifier.fillMaxWidth(), color = TT.Raised) {
                        Row(Modifier.padding(10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Label(SimpleDateFormat("EEE", Locale.UK).format(Date(p.start)) + " " + hhmm(p.start), TT.Dim, 12.sp, modifier = Modifier.width(80.dp))
                            Label(p.title, Color.White, 13.sp)
                        }
                    }
                }
            }
            Bar(state)
        }
    }
}

@Composable
fun RecordingsScreen(app: PcApp) {
    val vm = app.vm
    val key by vm.dvrKey.collectAsState()
    val recordings by vm.recordings.collectAsState()
    var ask by remember { mutableStateOf<DvrRecording?>(null) }
    LaunchedEffect(Unit) { while (true) { vm.refreshRecordings(); kotlinx.coroutines.delay(20_000) } }
    if (key.isBlank()) {
        Column(Modifier.fillMaxSize().padding(40.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Label("Recordings aren't connected on this PC yet", Color.White, 20.sp, FontWeight.Bold)
            Label("Dispatcharr does the recording. Connect once in Settings with your Dispatcharr web login; TerryTV keeps only a key.", TT.Soft, lines = 2)
            Btn("Open Settings", { vm.openSettings() }, primary = true)
        }
        return
    }
    if (recordings.isEmpty()) return Message("No recordings yet. In the guide, click a programme and choose Record.")
    val sections = listOf(
        "Recording now" to recordings.filter { it.isRecording },
        "Recorded" to recordings.filter { it.isDone },
        "Coming up" to recordings.filter { it.isScheduled }.sortedBy { it.start },
    ).filter { it.second.isNotEmpty() }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        sections.forEach { (title, list) ->
            item(key = title) { Label("$title  ·  ${list.size}", TT.Soft, 15.sp, FontWeight.SemiBold, Modifier.padding(top = 10.dp)) }
            items(list, key = { it.id }) { r ->
                Tile({ if (r.isScheduled) ask = r else vm.playRecording(r) }, Modifier.fillMaxWidth(), color = TT.Card) {
                    Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Picture(vm.imageUrl(r.poster), Modifier.width(40.dp).height(56.dp), "●")
                        Column(Modifier.weight(1f)) {
                            Label(listOfNotNull(r.title, r.subtitle).joinToString(" - "), Color.White, 14.sp, FontWeight.SemiBold)
                            Label(listOfNotNull(vm.channelNameForDvr(r.channelId), SimpleDateFormat("EEE d MMM", Locale.UK).format(Date(r.start)) + "  ${hhmm(r.start)} - ${hhmm(r.end)}").joinToString("  ·  "), TT.Dim, 12.sp)
                        }
                        if (r.failed) Label("Incomplete", TT.Dim, 12.sp)
                        if (!r.isScheduled) Btn(if (r.isRecording) "►  Watch from the start" else "►  Play", { vm.playRecording(r) }, primary = true)
                        Btn(if (r.isRecording) "Stop" else if (r.isScheduled) "Cancel" else "Delete", { ask = r })
                    }
                }
            }
        }
    }
    ask?.let { r ->
        when {
            r.isRecording -> Ask("Stop recording ${r.title}?", "What's been recorded so far is kept.", { ask = null }, listOf("Stop recording" to { vm.stopRecording(r); Unit }))
            r.isScheduled -> Ask("Cancel the recording of ${r.title}?", null, { ask = null }, listOf("Cancel recording" to { vm.deleteRecording(r); Unit }))
            else -> Ask("Delete the recording of ${r.title}?", "It is removed from Dispatcharr for good.", { ask = null }, listOf("Delete" to { vm.deleteRecording(r); Unit }))
        }
    }
}
