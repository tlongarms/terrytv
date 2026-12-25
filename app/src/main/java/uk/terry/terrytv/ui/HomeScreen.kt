@file:OptIn(ExperimentalTvMaterial3Api::class)

package uk.terry.terrytv.ui

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay
import uk.terry.terrytv.data.CategoryRow
import uk.terry.terrytv.data.Channel
import uk.terry.terrytv.data.key

/** v0.3 Home: hero header for the focused channel, category pills, channel cards (HomeV3 design). */
@Composable
fun HomeScreen(vm: AppViewModel) {
    val categories by vm.categories.collectAsState()
    val selected by vm.selectedCategory.collectAsState()
    val channels by vm.channelsInCategory.collectAsState()
    val refreshing by vm.refreshing.collectAsState()
    val error by vm.lastError.collectAsState()
    val hasData by vm.hasData.collectAsState()
    val now by vm.now.collectAsState()
    val favourites by vm.favourites.collectAsState()
    val guide by vm.guide.collectAsState() // recompose when the guide arrives
    // v0.5.3: Continue watching (films and series) as an extra entry in the Home list.
    val vodData by vm.vodData.collectAsState()
    val resume by vm.resumePoints.collectAsState()
    val continueItems = remember(vodData, resume) { vm.continueItems(vodData, resume) }
    var showContinue by remember { mutableStateOf(false) }
    // v0.7: Recordings (Dispatcharr's DVR) as another entry, in Terry's build once connected.
    val dvrKey by vm.dvrKey.collectAsState()
    val recordings by vm.recordings.collectAsState()
    // Recordings moved to their own tab in the top bar (v0.7); the Home entry stays off.
    val showRecRail = false && dvrKey.isNotBlank()
    var showRecordings by remember { mutableStateOf(false) }
    var recAction by remember { mutableStateOf<uk.terry.terrytv.data.DvrRecording?>(null) }
    // v0.7: find a live channel by name.
    var showSearch by remember { mutableStateOf(false) }
    var searchText by remember { mutableStateOf("") }
    val searchResults = remember(searchText, channels.size) { vm.searchChannels(searchText) }
    val railCats = remember(categories, continueItems.size, showRecRail, recordings.size) {
        val at = categories.indexOfLast { it.id == CAT_FAVOURITES || it.id == CAT_RECENT } + 1
        val extra = listOfNotNull(
            CategoryRow(CAT_CONTINUE_HOME, "Continue watching", continueItems.size).takeIf { continueItems.isNotEmpty() },
            CategoryRow(CAT_RECORDINGS_HOME, "Recordings", recordings.size).takeIf { showRecRail },
        )
        listOf(CategoryRow(CAT_SEARCH_HOME, "Search", 0)) + categories.take(at) + extra + categories.drop(at)
    }
    val contVisible = showContinue && continueItems.isNotEmpty()
    val recVisible = showRecordings && showRecRail
    val searchVisible = showSearch
    // v0.5.3: hold OK on a Continue watching item to remove it, after a confirmation.
    var confirmRemove by remember { mutableStateOf<AppViewModel.ContinueItem?>(null) }
    // v0.5.4: Back on Home asks before leaving TerryTV.
    var confirmExit by remember { mutableStateOf(false) }
    val activity = LocalContext.current as? android.app.Activity

    var focused by remember { mutableStateOf<Channel?>(null) }
    var moving by remember { mutableStateOf<String?>(null) }
    androidx.activity.compose.BackHandler {
        if (moving != null) moving = null else confirmExit = true
    }
    val targetFocus = remember { FocusRequester() }
    val listState = rememberLazyListState()
    val inFavourites = selected == CAT_FAVOURITES
    val targetIndex = channels.indexOfFirst { it.id == vm.lastFocusedId }.coerceAtLeast(0)

    Column(Modifier.fillMaxSize().background(TT.Bg)) {
        Hero(vm, focused, now, guide?.savedAt ?: 0L, inFavourites)

        if (!hasData) {
            val msg = when {
                refreshing -> "Loading channels…"
                error != null -> "Could not load channels: $error"
                else -> "No channels yet"
            }
            CenterMessage(msg, Modifier.weight(1f).fillMaxWidth())
        } else {
            Row(
                Modifier.weight(1f).fillMaxWidth().padding(start = 28.dp, end = 28.dp, top = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // Category pills
                LazyColumn(Modifier.width(156.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    itemsIndexed(railCats, key = { _, c -> c.id }) { _, cat ->
                        val isCont = cat.id == CAT_CONTINUE_HOME
                        val isRec = cat.id == CAT_RECORDINGS_HOME
                        val isSearch = cat.id == CAT_SEARCH_HOME
                        val isSel = when {
                            searchVisible -> isSearch
                            contVisible -> isCont
                            recVisible -> isRec
                            else -> cat.id == selected
                        }
                        TvTile(
                            onClick = { if (!isCont && !isRec && !isSearch) { vm.selectCategory(cat.id); runCatching { targetFocus.requestFocus() } } },
                            selected = isSel,
                            selectedColor = TT.Accent,
                            radius = 8.dp,
                            modifier = Modifier.fillMaxWidth().onFocusChanged {
                                if (it.isFocused) {
                                    showContinue = isCont
                                    showRecordings = isRec
                                    showSearch = isSearch
                                    if (isRec) vm.refreshRecordings()
                                    if (!isCont && !isRec && !isSearch) vm.selectCategory(cat.id)
                                    moving = null
                                }
                            },
                        ) {
                            Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    (if (cat.id == CAT_FAVOURITES) "★ " else if (isCont) "▶ " else if (isRec) "● " else if (isSearch) "🔍 " else "") + cat.name,
                                    color = if (isSel) Color.White else TT.Soft,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                if (!isSearch) Text("${cat.count}", color = if (isSel) Color.White else TT.Dim, fontSize = 10.sp)
                            }
                        }
                    }
                }

                // Channel cards (or Continue watching, v0.5.3, or Recordings, v0.7)
                if (searchVisible) {
                    Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        TvTextField(
                            value = searchText,
                            onValueChange = { searchText = it },
                            label = "Search channels",
                            placeholder = "Press OK and type part of a name, or a number",
                            modifier = Modifier.fillMaxWidth(),
                        )
                        when {
                            searchText.isBlank() -> CenterMessage("Type a few letters, such as \"sky sp\" or \"news\".", Modifier.fillMaxWidth().weight(1f))
                            searchResults.isEmpty() -> CenterMessage("No channels match \"${searchText.trim()}\".", Modifier.fillMaxWidth().weight(1f))
                            else -> LazyColumn(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                itemsIndexed(searchResults, key = { _, c -> c.id }) { _, ch ->
                                    ChannelCard(
                                        vm = vm,
                                        ch = ch,
                                        now = now,
                                        isFocused = ch.id == focused?.id,
                                        isFavourite = ch.key in favourites,
                                        isMoving = false,
                                        onClick = { vm.play(ch) },
                                        modifier = Modifier.fillMaxWidth().onFocusChanged { if (it.isFocused) focused = ch },
                                    )
                                }
                            }
                        }
                    }
                } else if (recVisible) {
                    if (recordings.isEmpty()) {
                        CenterMessage("No recordings yet. In the guide, press ☰ on a programme to record it.", Modifier.weight(1f).fillMaxHeight())
                    } else LazyColumn(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        itemsIndexed(recordings, key = { _, r -> r.id }) { _, r ->
                            RecordingCard(vm, r, onClick = { vm.playRecording(r) }, onLongClick = { recAction = r })
                        }
                    }
                } else if (contVisible) {
                    LazyColumn(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        itemsIndexed(continueItems, key = { _, c -> c.key }) { _, item ->
                            ContinueCard(item, onClick = { vm.openContinue(item) }, onLongClick = { confirmRemove = item })
                        }
                    }
                } else Box(Modifier.weight(1f).fillMaxHeight()) {
                    if (channels.isEmpty()) {
                        val msg = when (selected) {
                            CAT_FAVOURITES -> "No favourites yet. Hold OK on any channel to add it."
                            CAT_RECENT -> "Channels you watch will appear here."
                            else -> "No channels in this category"
                        }
                        CenterMessage(msg, Modifier.fillMaxSize())
                    }
                    LazyColumn(state = listState, modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        itemsIndexed(channels, key = { _, c -> c.id }) { i, ch ->
                            ChannelCard(
                                vm = vm,
                                ch = ch,
                                now = now,
                                isFocused = ch.id == focused?.id,
                                isFavourite = ch.key in favourites,
                                isMoving = moving == ch.key,
                                onClick = { if (moving != null) moving = null else vm.play(ch, fromCategory = selected) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(if (i == targetIndex) Modifier.focusRequester(targetFocus) else Modifier)
                                    .onFocusChanged { if (it.isFocused) focused = ch }
                                    .onPreviewKeyEvent { ev ->
                                        if (!inFavourites || ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                        val isMoving = moving == ch.key
                                        when (ev.nativeKeyEvent.keyCode) {
                                            AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> { moving = if (isMoving) null else ch.key; true }
                                            AndroidKeyEvent.KEYCODE_DPAD_UP -> if (isMoving) { vm.moveFavourite(ch, -1); true } else false
                                            AndroidKeyEvent.KEYCODE_DPAD_DOWN -> if (isMoving) { vm.moveFavourite(ch, +1); true } else false
                                            else -> false
                                        }
                                    },
                            )
                        }
                    }
                }
            }
        }

        KeyHints(
            "OK" to "Watch",
            "Hold OK" to "Favourite",
            "Menu" to "Guide",
            "0-9" to "Jump",
            *(if (inFavourites) arrayOf("Right" to "Move favourite") else emptyArray<Pair<String, String>>()),
        )
    }

    if (confirmExit) {
        ConfirmPanel(
            title = "Leave TerryTV?",
            detail = null,
            confirmLabel = "Leave",
            onConfirm = { confirmExit = false; activity?.finish() },
            onCancel = { confirmExit = false },
        )
    }

    recAction?.let { r ->
        if (r.isRecording) {
            ConfirmPanel(
                title = "Stop recording ${r.title}?",
                detail = "What's been recorded so far is kept. To remove it, hold OK on it again afterwards.",
                confirmLabel = "Stop",
                onConfirm = { vm.stopRecording(r); recAction = null },
                onCancel = { recAction = null },
            )
        } else {
            ConfirmPanel(
                title = if (r.isScheduled) "Cancel the recording of ${r.title}?" else "Delete the recording of ${r.title}?",
                detail = if (r.isScheduled) null else "The recording is removed from Dispatcharr for good.",
                confirmLabel = if (r.isScheduled) "Cancel it" else "Delete",
                onConfirm = { vm.deleteRecording(r); recAction = null },
                onCancel = { recAction = null },
            )
        }
    }

    confirmRemove?.let { item ->
        ConfirmPanel(
            title = "Remove ${item.title} from Continue watching?",
            detail = "Your place will be forgotten. You can still find it in Films or Series.",
            confirmLabel = "Remove",
            onConfirm = { vm.removeFromContinue(item); confirmRemove = null },
            onCancel = { confirmRemove = null },
        )
    }

    LaunchedEffect(hasData) {
        if (hasData) {
            delay(150)
            runCatching { listState.scrollToItem((targetIndex - 2).coerceAtLeast(0)) }
            delay(50)
            runCatching { targetFocus.requestFocus() }
        }
    }
}

@Composable
private fun ChannelCard(
    vm: AppViewModel,
    ch: Channel,
    now: Long,
    isFocused: Boolean,
    isFavourite: Boolean,
    isMoving: Boolean,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    val (nowP, nextP) = vm.nowNextOf(ch, now)
    TvTile(
        onClick = onClick,
        onLongClick = { vm.toggleFavourite(ch) },
        radius = 10.dp,
        selected = isMoving,
        selectedColor = TT.CardFocus,
        restColor = TT.Card,
        focusedColor = TT.CardFocus,
        glow = true,
        modifier = modifier,
    ) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            ChannelLogo(vm.logoUrl(ch), ch.name, 34.dp)
            Text(
                "${ch.num}",
                color = TT.Soft,
                fontFamily = Mono,
                fontSize = 12.sp,
                textAlign = TextAlign.End,
                modifier = Modifier.width(46.dp).padding(end = 12.dp),
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        ch.name,
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Spacer(Modifier.width(6.dp))
                    QualityBadge(ch.quality)
                    vm.otherQualities(ch)?.let { Text("  $it", color = TT.Dim, fontSize = 9.sp) }
                    if (isFavourite) Text("  ★", color = TT.Star, fontSize = 12.sp)
                }
                when {
                    isMoving -> Text("MOVING - Up / Down, OK to drop", color = TT.Accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    nowP != null -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(nowP.title, color = TT.Soft, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                            // FB1: say what is next, not just when.
                            nextP?.let {
                                Text(
                                    "   Next ${hhmm(it.start)}  ${it.title}",
                                    color = TT.Dim,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                            }
                        }
                        ProgressTrack(progressOf(nowP.start, nowP.stop, now), if (isFocused) TT.Accent else TT.Dim, Modifier.fillMaxWidth())
                    }
                    else -> Text("No guide data", color = TT.Dim, fontStyle = FontStyle.Italic, fontSize = 11.sp)
                }
            }
        }
    }
}

/** Hero: programme image full bleed behind a fade, title and details left, live preview right. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun Hero(vm: AppViewModel, channel: Channel?, now: Long, guideVersion: Long, inFavourites: Boolean) {
    val context = LocalContext.current
    val preview = remember {
        ExoPlayer.Builder(context, uk.terry.terrytv.data.Sound.renderers(context))
            .setMediaSourceFactory(androidx.media3.exoplayer.source.DefaultMediaSourceFactory(uk.terry.terrytv.data.Net.media(8_000, 8_000)))
            .build().apply {
            playWhenReady = true // with sound (v0.4.1); it starts after 1 s on a channel, so scrolling stays quiet
        }
    }
    DisposableEffect(Unit) { onDispose { preview.release() } }
    StopWhenInBackground(preview, live = true)

    LaunchedEffect(channel?.id) {
        preview.stop() // only one stream at a time
        val ch = channel ?: return@LaunchedEffect
        delay(1_000)
        val url = vm.streamUrl(vm.variantsOf(ch).first()) ?: return@LaunchedEffect
        preview.setMediaItem(MediaItem.fromUri(url))
        preview.prepare()
    }

    val (nowP, nextP) = remember(channel?.id, now, guideVersion) {
        channel?.let { vm.nowNextOf(it, now) } ?: (null to null)
    }
    val image = vm.imageUrl(nowP?.icon)

    Box(Modifier.fillMaxWidth().height(246.dp)) {
        if (image != null) {
            AsyncImage(model = image, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Box(Modifier.fillMaxSize().background(Color(0xFF13213D)))
        }
        Box(
            Modifier.fillMaxSize().background(
                Brush.horizontalGradient(
                    0f to TT.Bg,
                    0.42f to TT.Bg.copy(alpha = 0.92f),
                    0.7f to TT.Bg.copy(alpha = 0.45f),
                    1f to TT.Bg.copy(alpha = 0.2f),
                ),
            ),
        )
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.55f to Color.Transparent, 1f to TT.Bg)))

        Column(Modifier.fillMaxSize()) {
            AppHeader(vm, if (inFavourites) Tab.Favourites else Tab.Channels)
            Row(Modifier.fillMaxSize().padding(start = 28.dp, end = 28.dp, top = 8.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                Column(Modifier.weight(1f).padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    if (channel != null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            ChannelLogo(vm.logoUrl(channel), channel.name, 24.dp)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "${channel.num}  ${channel.name.uppercase()}",
                                color = Color(0xFF6CC0FF),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 1.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            Spacer(Modifier.width(8.dp))
                            QualityBadge(channel.quality)
                            if (nowP != null) {
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    "LIVE",
                                    color = TT.Live,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier
                                        .background(TT.Live.copy(alpha = 0.14f), RoundedCornerShape(4.dp))
                                        .padding(horizontal = 6.dp, vertical = 1.dp),
                                )
                            }
                        }
                        Text(nowP?.title ?: channel.name, color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (nowP != null) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("${hhmm(nowP.start)} - ${hhmm(nowP.stop)}", fontFamily = Mono, color = TT.Soft, fontSize = 12.sp)
                                Spacer(Modifier.width(12.dp))
                                ProgressTrack(progressOf(nowP.start, nowP.stop, now), TT.Accent, Modifier.width(150.dp))
                                Spacer(Modifier.width(12.dp))
                                Text("${((nowP.stop - now) / 60_000).coerceAtLeast(0)} min left", color = TT.Soft, fontSize = 12.sp)
                            }
                            nowP.desc?.let {
                                Text(it, color = Color(0xFFC6CEDD), fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 18.sp)
                            }
                            nextP?.let {
                                Text("Next  ${hhmm(it.start)}  ${it.title}", color = TT.Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        } else {
                            Text("No guide data for this channel", color = TT.Dim, fontStyle = FontStyle.Italic, fontSize = 12.sp)
                        }
                    }
                }
                Box(
                    Modifier
                        .padding(top = 4.dp)
                        .size(300.dp, 169.dp)
                        .shadow(18.dp, RoundedCornerShape(12.dp), ambientColor = TT.Accent, spotColor = TT.Accent)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF0F1A30))
                        .border(2.dp, TT.Accent, RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("LIVE PREVIEW", color = TT.Dim, fontSize = 10.sp, letterSpacing = 2.sp)
                    AndroidView(
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                useController = false
                                isFocusable = false
                                isFocusableInTouchMode = false
                                setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
                                player = preview
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }
}

/** Home's Continue watching entry id; lives only on the Home screen (v0.5.3). */
private const val CAT_CONTINUE_HOME = "__continue_home"
private const val CAT_RECORDINGS_HOME = "__recordings_home"
private const val CAT_SEARCH_HOME = "__search_home"

/** A recording in Dispatcharr's DVR (v0.7): status, channel and time; OK plays, hold OK stops or deletes. */
@Composable
internal fun RecordingCard(vm: AppViewModel, r: uk.terry.terrytv.data.DvrRecording, onClick: () -> Unit, onLongClick: () -> Unit, modifier: Modifier = Modifier) {
    val day = remember(r.start) { java.text.SimpleDateFormat("EEE d MMM", java.util.Locale.UK).format(java.util.Date(r.start)) }
    val (badge, badgeColor) = when {
        r.isRecording -> "● Recording" to TT.Live
        r.isScheduled -> "Scheduled" to TT.Soft
        r.failed -> "Incomplete" to TT.Dim
        else -> "Recorded" to TT.Accent
    }
    TvTile(onClick = onClick, onLongClick = onLongClick, radius = 10.dp, restColor = TT.Card, focusedColor = TT.CardFocus, glow = true, modifier = modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(36.dp, 54.dp).clip(RoundedCornerShape(4.dp)).background(TT.Raised), contentAlignment = Alignment.Center) {
                if (r.poster != null) AsyncImage(model = r.poster, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                else Text("●", color = badgeColor, fontSize = 16.sp)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(listOfNotNull(r.title, r.subtitle).joinToString(" - "), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(vm.channelNameForDvr(r.channelId), "$day  ${hhmm(r.start)} - ${hhmm(r.end)}").joinToString("  ·  "),
                    color = TT.Dim, fontSize = 11.sp, maxLines = 1,
                )
            }
            Text(badge, color = badgeColor, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun ContinueCard(item: AppViewModel.ContinueItem, onClick: () -> Unit, onLongClick: () -> Unit) {
    TvTile(onClick = onClick, onLongClick = onLongClick, radius = 10.dp, restColor = TT.Card, focusedColor = TT.CardFocus, glow = true, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(36.dp, 54.dp).clip(RoundedCornerShape(4.dp)).background(TT.Raised)) {
                if (item.image != null) AsyncImage(model = item.image, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(item.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(item.subtitle, color = TT.Dim, fontSize = 11.sp, maxLines = 1)
                if (item.fraction > 0f) ProgressTrack(item.fraction, TT.Accent, Modifier.fillMaxWidth(0.6f))
            }
        }
    }
}
