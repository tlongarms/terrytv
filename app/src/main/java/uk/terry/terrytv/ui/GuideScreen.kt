@file:OptIn(ExperimentalTvMaterial3Api::class)

package uk.terry.terrytv.ui

import android.view.KeyEvent as AndroidKeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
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
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay
import uk.terry.terrytv.data.Channel
import uk.terry.terrytv.data.Programme

private const val MIN = 60_000L
private const val WINDOW_MIN = 150L
private const val VISIBLE_ROWS = 6

private fun floor30(t: Long) = t - t % (30 * MIN)

/**
 * v0.3 grid guide (GuideV3 design, spec G1 to G4).
 * The whole grid is one focus target that moves a cursor (row and time) itself:
 * predictable on a TV remote, and cheap to draw.
 */
@Composable
fun GuideScreen(vm: AppViewModel) {
    val categories by vm.categories.collectAsState()
    val selected by vm.selectedCategory.collectAsState()
    val channels by vm.channelsInCategory.collectAsState()
    val now by vm.now.collectAsState()
    val reminders by vm.reminders.collectAsState()
    vm.guide.collectAsState()

    val home = floor30(now)
    var row by remember { mutableIntStateOf(0) }
    var topRow by remember { mutableIntStateOf(0) }
    // v0.5.3: reopen at the same time as last time, if that is still in the guide's future.
    val savedCursor = vm.guideCursor.takeIf { it >= now - 30 * MIN }
    var cursor by remember { mutableLongStateOf(savedCursor ?: now) }
    var windowStart by remember { mutableLongStateOf(savedCursor?.let { floor30(it) } ?: home) }
    var chipMode by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    // v0.7: ☰ on a programme: record it, record the series, reminders.
    var actionsOpen by remember { mutableStateOf(false) }
    var catchupOpen by remember { mutableStateOf(false) }
    val recordings by vm.recordings.collectAsState()

    // Start on the channel last watched when it is in this category.
    LaunchedEffect(selected) {
        // v0.5.3: the channel the guide was last on, else the one last watched.
        val idx = (channels.indexOfFirst { it.id == vm.guideChannelId }.takeIf { it >= 0 }
            ?: channels.indexOfFirst { it.id == vm.lastFocusedId }).coerceAtLeast(0)
        row = idx
        topRow = (idx - 2).coerceAtLeast(0)
    }
    LaunchedEffect(actionsOpen, catchupOpen) {
        delay(100)
        if (!actionsOpen && !catchupOpen) runCatching { focus.requestFocus() }
    }

    val rowSafe = row.coerceIn(0, (channels.size - 1).coerceAtLeast(0))
    val channel = channels.getOrNull(rowSafe)
    SideEffect {
        vm.guideChannelId = channel?.id
        vm.guideCursor = cursor
    }
    val programmes = remember(channel?.id, now) { channel?.let { vm.programmesOf(it) }.orEmpty() }
    val focusedProg: Programme? = programmes.firstOrNull { it.start <= cursor && it.stop > cursor }

    fun keepInWindow(t: Long) {
        if (t < windowStart) windowStart = floor30(t)
        if (t >= windowStart + (WINDOW_MIN - 30) * MIN) windowStart = floor30(t) - 60 * MIN
        if (windowStart < home - 30 * MIN) windowStart = home - 30 * MIN
    }

    fun moveRow(delta: Int) {
        if (channels.isEmpty()) return
        row = (rowSafe + delta).coerceIn(0, channels.size - 1)
        if (row < topRow) topRow = row
        if (row >= topRow + VISIBLE_ROWS) topRow = row - VISIBLE_ROWS + 1
    }

    BackHandler {
        when {
            actionsOpen -> actionsOpen = false
            chipMode -> chipMode = false
            windowStart != home || cursor < now - MIN || cursor > now + 30 * MIN -> {
                windowStart = home
                cursor = now
            }
            else -> vm.goHome()
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(TT.Bg)
            .focusRequester(focus)
            .focusable()
            .onPreviewKeyEvent { ev ->
                if (actionsOpen || catchupOpen) return@onPreviewKeyEvent false
                if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val visibleCats = categories
                val catIdx = visibleCats.indexOfFirst { it.id == selected }.coerceAtLeast(0)
                when (ev.nativeKeyEvent.keyCode) {
                    AndroidKeyEvent.KEYCODE_DPAD_UP -> {
                        if (!chipMode && rowSafe == 0) chipMode = true else if (!chipMode) moveRow(-1)
                        true
                    }
                    AndroidKeyEvent.KEYCODE_DPAD_DOWN -> {
                        if (chipMode) chipMode = false else moveRow(+1)
                        true
                    }
                    AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> {
                        if (chipMode) {
                            visibleCats.getOrNull(catIdx + 1)?.let { vm.selectCategory(it.id); row = 0; topRow = 0 }
                        } else {
                            val next = focusedProg?.stop ?: (cursor + 30 * MIN)
                            cursor = next.coerceAtMost(now + 24 * 60 * MIN)
                            keepInWindow(cursor)
                        }
                        true
                    }
                    AndroidKeyEvent.KEYCODE_DPAD_LEFT -> {
                        if (chipMode) {
                            visibleCats.getOrNull(catIdx - 1)?.let { vm.selectCategory(it.id); row = 0; topRow = 0 }
                        } else {
                            val prev = focusedProg?.let { it.start - 1 } ?: (cursor - 30 * MIN)
                            cursor = prev.coerceAtLeast(home - 30 * MIN)
                            keepInWindow(cursor)
                        }
                        true
                    }
                    AndroidKeyEvent.KEYCODE_CHANNEL_UP, AndroidKeyEvent.KEYCODE_PAGE_UP -> { moveRow(-VISIBLE_ROWS); true }
                    AndroidKeyEvent.KEYCODE_CHANNEL_DOWN, AndroidKeyEvent.KEYCODE_PAGE_DOWN -> { moveRow(VISIBLE_ROWS); true }
                    AndroidKeyEvent.KEYCODE_MENU -> { if (channel != null && !chipMode) actionsOpen = true else vm.goHome(); true }
                    AndroidKeyEvent.KEYCODE_DPAD_CENTER, AndroidKeyEvent.KEYCODE_ENTER -> {
                        when {
                            chipMode -> chipMode = false
                            channel == null -> Unit
                            focusedProg == null || (focusedProg.start <= now && focusedProg.stop > now) ->
                                vm.play(channel, fromCategory = selected)
                            focusedProg.start > now -> vm.toggleReminder(channel, focusedProg)
                            // v0.7: a programme that has finished plays from catch-up, where the channel has it.
                            vm.archiveDaysOf(channel) > 0 -> vm.playCatchup(channel, focusedProg, returnTo = Screen.Guide)
                            else -> vm.showToast("This channel doesn't keep catch-up")
                        }
                        true
                    }
                    else -> false
                }
            },
    ) {
        AppHeader(vm, Tab.Guide)
        DetailStrip(vm, channel, focusedProg, now, focusedProg != null && reminders.any { channel != null && it.streamId == channel.id && it.start == focusedProg.start })

        // Category chips
        Row(
            Modifier.fillMaxWidth().height(36.dp).padding(horizontal = 28.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val catIdx = categories.indexOfFirst { it.id == selected }.coerceAtLeast(0)
            categories.drop((catIdx - 2).coerceAtLeast(0)).take(6).forEach { c ->
                val isSel = c.id == selected
                Text(
                    (if (c.id == CAT_FAVOURITES) "★ " else "") + c.name,
                    color = if (isSel) Color.White else TT.Soft,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (isSel) TT.Accent else TT.Card)
                        .then(if (isSel && chipMode) Modifier.border(2.dp, Color.White, RoundedCornerShape(999.dp)) else Modifier)
                        .padding(horizontal = 12.dp, vertical = 5.dp),
                )
            }
            Spacer(Modifier.weight(1f))
            Text(if (chipMode) "Left / Right: category   Down: grid" else "Up from the top row: categories", color = TT.Dim, fontSize = 10.sp)
        }

        BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 28.dp)) {
            val labelW = 172.dp
            val gridW = maxWidth - labelW
            val dpPerMin = gridW / WINDOW_MIN.toFloat()
            val windowEnd = windowStart + WINDOW_MIN * MIN

            Column(Modifier.fillMaxSize()) {
                // Time ruler
                Row(Modifier.fillMaxWidth().height(26.dp)) {
                    Text(
                        dayLabel(windowStart, now),
                        color = TT.Muted,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 1.sp,
                        modifier = Modifier.width(labelW).align(Alignment.CenterVertically),
                    )
                    Box(Modifier.fillMaxHeight().width(gridW)) {
                        for (i in 0 until 5) {
                            val t = windowStart + i * 30 * MIN
                            Box(Modifier.offset(x = dpPerMin * (i * 30f)).fillMaxHeight().width(1.dp).background(TT.Line))
                            Text(
                                hhmm(t),
                                fontFamily = Mono,
                                color = TT.Muted,
                                fontSize = 10.sp,
                                modifier = Modifier.offset(x = dpPerMin * (i * 30f) + 6.dp).align(Alignment.CenterStart),
                            )
                        }
                    }
                }

                Box(Modifier.fillMaxSize()) {
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        channels.drop(topRow).take(VISIBLE_ROWS).forEachIndexed { i, ch ->
                            val r = topRow + i
                            GuideRow(
                                vm = vm,
                                ch = ch,
                                labelW = labelW,
                                gridW = gridW,
                                windowStart = windowStart,
                                windowEnd = windowEnd,
                                dpPerMin = dpPerMin,
                                now = now,
                                cursor = if (r == rowSafe && !chipMode) cursor else null,
                                remindedStarts = reminders.filter { it.streamId == ch.id }.map { it.start }.toSet(),
                                recordings = recordings,
                            )
                        }
                    }
                    // Now line
                    if (now in windowStart until windowEnd) {
                        Box(
                            Modifier
                                .offset(x = labelW + dpPerMin * ((now - windowStart) / MIN.toFloat()))
                                .width(2.dp)
                                .fillMaxHeight()
                                .shadow(6.dp, ambientColor = TT.Live, spotColor = TT.Live)
                                .background(TT.Live),
                        )
                    }
                }
            }
        }
    }

    if (actionsOpen && channel != null) {
        val p = focusedProg
        val rec = p?.let { vm.recordingFor(channel, it, recordings) }
        val reminded = p != null && reminders.any { it.streamId == channel.id && it.start == p.start }
        val acts = buildList {
            if (p != null && p.stop > now && vm.dvrOn) {
                when {
                    rec == null -> add(TrackChoice("● Record this" + if (p.start <= now) " (from now)" else "", -4, null, 0, null, false, action = "rec"))
                    rec.isRecording -> add(TrackChoice("Stop recording (keep what's recorded)", -4, null, 0, null, false, action = "stop"))
                    else -> add(TrackChoice("Cancel this recording", -4, null, 0, null, false, action = "cancel"))
                }
                add(TrackChoice("● Record every episode of ${p.title}", -4, null, 0, null, false, action = "series"))
                add(TrackChoice("● Record new episodes only", -4, null, 0, null, false, action = "seriesnew"))
            } else if (p != null && p.stop > now && vm.dvrAvailable && !vm.isAway.value) {
                add(TrackChoice("Recording: connect it in Settings first", -4, null, 0, null, false, action = "settings"))
            }
            if (p != null && p.start > now) add(TrackChoice(if (reminded) "Cancel reminder" else "Remind me", -4, null, 0, null, false, action = "remind"))
            if (p == null || p.start <= now) add(TrackChoice("Watch ${channel.name}", -4, null, 0, null, false, action = "watch"))
            val days = vm.archiveDaysOf(channel)
            if (days > 0) {
                if (p != null && p.stop <= now) add(TrackChoice("Watch this from catch-up", -4, null, 0, null, false, action = "cuthis"))
                if (p != null && p.start <= now && p.stop > now) add(TrackChoice("Watch from the start", -4, null, 0, null, false, action = "restart"))
                add(TrackChoice("Catch up on ${channel.name} ($days day${if (days == 1) "" else "s"})", -4, null, 0, null, false, action = "catchup"))
            }
            add(TrackChoice("Back to Home", -4, null, 0, null, false, action = "home"))
        }
        TrackMenu(
            tracks = androidx.media3.common.Tracks.EMPTY,
            qualities = emptyList(),
            currentVariantId = null,
            extra = acts,
            actionsOnly = true,
            onPick = { c ->
                actionsOpen = false
                when (c.action) {
                    "rec" -> p?.let { vm.recordProgramme(channel, it) }
                    "stop" -> rec?.let { vm.stopRecording(it) }
                    "cancel" -> rec?.let { vm.deleteRecording(it) }
                    "series" -> p?.let { vm.recordSeries(channel, it, newOnly = false) }
                    "seriesnew" -> p?.let { vm.recordSeries(channel, it, newOnly = true) }
                    "remind" -> p?.let { vm.toggleReminder(channel, it) }
                    "watch" -> vm.play(channel, fromCategory = selected)
                    "cuthis" -> p?.let { vm.playCatchup(channel, it, returnTo = Screen.Guide) }
                    "restart" -> p?.let { vm.playCatchup(channel, it, returnTo = Screen.Guide) }
                    "catchup" -> catchupOpen = true
                    "settings" -> vm.openSettings()
                    "home" -> vm.goHome()
                }
            },
        )
    }

    if (catchupOpen && channel != null) {
        CatchupPanel(vm, channel, onPick = { p -> catchupOpen = false; vm.playCatchup(channel, p, returnTo = Screen.Guide) }, onClose = { catchupOpen = false })
    }
}

private fun dayLabel(t: Long, now: Long): String {
    val day = 24 * 60 * MIN
    val d = java.util.Calendar.getInstance().apply { timeInMillis = t }
    val n = java.util.Calendar.getInstance().apply { timeInMillis = now }
    val same = d.get(java.util.Calendar.DAY_OF_YEAR) == n.get(java.util.Calendar.DAY_OF_YEAR)
    return when {
        same -> "TODAY"
        t - now < 2 * day -> "TOMORROW"
        else -> java.text.SimpleDateFormat("EEE d MMM", java.util.Locale.UK).format(java.util.Date(t)).uppercase()
    }
}

@Composable
private fun GuideRow(
    vm: AppViewModel,
    ch: Channel,
    labelW: androidx.compose.ui.unit.Dp,
    gridW: androidx.compose.ui.unit.Dp,
    windowStart: Long,
    windowEnd: Long,
    dpPerMin: androidx.compose.ui.unit.Dp,
    now: Long,
    cursor: Long?,
    remindedStarts: Set<Long>,
    recordings: List<uk.terry.terrytv.data.DvrRecording> = emptyList(),
) {
    val progs = vm.programmesOf(ch).filter { it.stop > windowStart && it.start < windowEnd }
    Row(Modifier.fillMaxWidth().height(42.dp)) {
        Row(Modifier.width(labelW).fillMaxHeight(), verticalAlignment = Alignment.CenterVertically) {
            ChannelLogo(vm.logoUrl(ch), ch.name, 28.dp)
            Text("${ch.num}", fontFamily = Mono, color = TT.Soft, fontSize = 11.sp, modifier = Modifier.padding(start = 8.dp).width(30.dp))
            Text(
                ch.name,
                color = if (cursor != null) Color.White else TT.Text,
                fontWeight = FontWeight.SemiBold,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(end = 6.dp),
            )
        }
        Box(Modifier.width(gridW).fillMaxHeight()) {
            if (progs.isEmpty()) {
                Box(
                    Modifier
                        .padding(horizontal = 2.dp)
                        .fillMaxSize()
                        .border(1.dp, if (cursor != null) TT.Accent else TT.Track, RoundedCornerShape(7.dp)),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Text("No guide data", color = TT.Dim, fontStyle = FontStyle.Italic, fontSize = 11.sp, modifier = Modifier.padding(start = 10.dp))
                }
            }
            progs.forEach { p ->
                val a = maxOf(p.start, windowStart)
                val b = minOf(p.stop, windowEnd)
                val x = dpPerMin * ((a - windowStart) / MIN.toFloat())
                val w = dpPerMin * ((b - a) / MIN.toFloat())
                val isFocus = cursor != null && p.start <= cursor && p.stop > cursor
                val isLive = p.start <= now && p.stop > now
                val isPast = p.stop <= now
                val bg = when {
                    isFocus -> TT.Accent
                    isLive -> Color(0xFF162443)
                    else -> TT.Card
                }
                Row(
                    Modifier
                        .offset(x = x + 2.dp)
                        .width((w - 4.dp).coerceAtLeast(2.dp))
                        .fillMaxHeight()
                        .then(if (isFocus) Modifier.shadow(10.dp, RoundedCornerShape(7.dp), ambientColor = TT.Accent, spotColor = TT.Accent) else Modifier)
                        .clip(RoundedCornerShape(7.dp))
                        .background(bg)
                        // v0.5.3: thin progress line along the bottom of the programme on now.
                        .then(
                            if (isLive) Modifier.drawBehind {
                                val f = ((now - p.start).toFloat() / (p.stop - p.start).coerceAtLeast(1)).coerceIn(0f, 1f)
                                val visibleStart = (a - p.start).toFloat() / (p.stop - p.start).coerceAtLeast(1)
                                val visibleEnd = (b - p.start).toFloat() / (p.stop - p.start).coerceAtLeast(1)
                                val local = ((f - visibleStart) / (visibleEnd - visibleStart).coerceAtLeast(0.0001f)).coerceIn(0f, 1f)
                                drawRect(
                                    color = if (isFocus) Color.White else TT.Accent,
                                    topLeft = androidx.compose.ui.geometry.Offset(0f, size.height - 3.dp.toPx()),
                                    size = androidx.compose.ui.geometry.Size(size.width * local, 3.dp.toPx()),
                                )
                            } else Modifier,
                        )
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        p.title,
                        color = when {
                            isFocus -> Color.White
                            isPast -> TT.Dim
                            isLive -> TT.Text
                            else -> TT.Soft
                        },
                        fontWeight = if (isFocus || isLive) FontWeight.SemiBold else FontWeight.Normal,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (p.start in remindedStarts) {
                        Spacer(Modifier.width(6.dp))
                        Text("⏰", fontSize = 10.sp)
                    }
                    // v0.7: red dot for a recording set, ring while it records.
                    if (recordings.isNotEmpty() && p.stop > now - 6 * 60 * MIN) vm.recordingFor(ch, p, recordings)?.let { r ->
                        Spacer(Modifier.width(6.dp))
                        Text(if (r.isRecording) "◉" else "●", color = if (isFocus) Color.White else TT.Live, fontSize = 11.sp)
                    }
                }
            }
        }
    }
}

/** Focused programme details with Watch / Remind actions; Record is reserved for v0.4. */
@Composable
private fun DetailStrip(vm: AppViewModel, channel: Channel?, p: Programme?, now: Long, reminded: Boolean) {
    Row(
        Modifier
            .padding(horizontal = 28.dp)
            .fillMaxWidth()
            .height(96.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(TT.Card)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            Modifier.size(128.dp, 72.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFF13213D)),
            contentAlignment = Alignment.Center,
        ) {
            val img = vm.imageUrl(p?.icon)
            if (img != null) {
                AsyncImage(model = img, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else if (channel != null) {
                ChannelLogo(vm.logoUrl(channel), channel.name, 34.dp)
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            if (channel != null) {
                val time = p?.let { "  -  ${hhmm(it.start)} - ${hhmm(it.stop)}" } ?: ""
                Text(
                    "${channel.num}  ${channel.name.uppercase()}$time",
                    color = Color(0xFF6CC0FF),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(p?.title ?: channel.name, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val status = when {
                    p == null -> "No guide data"
                    p.start <= now && p.stop > now -> "On now  -  ${(p.stop - now) / MIN} min left"
                    p.start > now -> "Starts in ${formatIn(p.start - now)}"
                    else -> "Already shown"
                }
                Text(
                    listOfNotNull(status, p?.desc).joinToString(".  "),
                    color = TT.Soft,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (p != null && channel != null) {
            val live = p.start <= now && p.stop > now
            val future = p.start > now
            val label = when {
                live -> "OK  Watch"
                future && reminded -> "OK  Cancel reminder"
                future -> "OK  Remind me"
                else -> "Catch-up later"
            }
            Text(
                label,
                color = TT.Bg,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(Color.White).padding(horizontal = 14.dp, vertical = 8.dp),
            )
            if (future) {
                Row(
                    Modifier.clip(RoundedCornerShape(8.dp)).border(1.dp, TT.Track, RoundedCornerShape(8.dp)).padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(TT.Live.copy(alpha = 0.5f)))
                    Spacer(Modifier.width(6.dp))
                    Text("Record in v0.4", color = TT.Dim, fontSize = 11.sp)
                }
            }
        }
    }
}

private fun formatIn(ms: Long): String {
    val m = ms / MIN
    return if (m < 60) "$m min" else "${m / 60} h ${m % 60} min"
}
