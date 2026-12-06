@file:OptIn(ExperimentalTvMaterial3Api::class)

package uk.terry.terrytv.ui

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.foundation.background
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Text
import kotlinx.coroutines.delay
import uk.terry.terrytv.data.Channel
import uk.terry.terrytv.data.key
import uk.terry.terrytv.data.nowNext
import uk.terry.terrytv.data.upcoming

@Composable
fun HomeScreen(vm: AppViewModel) {
    val categories by vm.categories.collectAsState()
    val selected by vm.selectedCategory.collectAsState()
    val channels by vm.channelsInCategory.collectAsState()
    val refreshing by vm.refreshing.collectAsState()
    val lastRefresh by vm.lastRefreshAt.collectAsState()
    val error by vm.lastError.collectAsState()
    val hasData by vm.hasData.collectAsState()
    val guide by vm.guide.collectAsState()
    val now by vm.now.collectAsState()
    val favourites by vm.favourites.collectAsState()

    var focused by remember { mutableStateOf<Channel?>(null) }
    var moving by remember { mutableStateOf<String?>(null) } // key of the favourite being moved
    val targetFocus = remember { FocusRequester() }
    val listState = rememberLazyListState()
    val inFavourites = selected == CAT_FAVOURITES

    // The row to focus when Home opens: the channel last watched, else the first.
    val targetIndex = channels.indexOfFirst { it.id == vm.lastFocusedId }.coerceAtLeast(0)

    Column(Modifier.fillMaxSize().background(TT.Bg)) {
        Row(
            Modifier.fillMaxWidth().height(56.dp).background(TT.Header).padding(horizontal = 28.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Logo()
            Spacer(Modifier.width(28.dp))
            Text("Channels", color = TT.Accent, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            Spacer(Modifier.width(12.dp))
            TvTile(onClick = { vm.openSettings() }) {
                Text("Settings", color = TT.Soft, fontSize = 15.sp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
            }
            Spacer(Modifier.weight(1f))
            RefreshStatus(refreshing, lastRefresh, error)
            Spacer(Modifier.width(24.dp))
            Clock()
        }

        if (!hasData) {
            val msg = when {
                refreshing -> "Loading channels from Dispatcharr…"
                error != null -> "Could not load channels: $error"
                else -> "No channels yet"
            }
            CenterMessage(msg, Modifier.weight(1f).fillMaxWidth())
        } else {
            Row(Modifier.weight(1f).fillMaxWidth()) {
                // Category rail: Favourites and Recent first (spec H1, F1, R4).
                LazyColumn(Modifier.width(230.dp).fillMaxHeight().background(TT.Rail).padding(vertical = 12.dp)) {
                    itemsIndexed(categories, key = { _, c -> c.id }) { _, cat ->
                        val isSel = cat.id == selected
                        TvTile(
                            onClick = { vm.selectCategory(cat.id); runCatching { targetFocus.requestFocus() } },
                            selected = isSel,
                            radius = 0.dp,
                            modifier = Modifier.fillMaxWidth().onFocusChanged {
                                if (it.isFocused) { vm.selectCategory(cat.id); moving = null }
                            },
                        ) {
                            Row(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                if (cat.id == CAT_FAVOURITES) {
                                    Text("★ ", color = TT.Star, fontSize = 15.sp)
                                }
                                Text(
                                    cat.name,
                                    fontSize = 15.sp,
                                    fontWeight = if (isSel) FontWeight.SemiBold else FontWeight.Normal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Text("${cat.count}", color = TT.Muted, fontSize = 13.sp)
                            }
                        }
                    }
                }

                // Channel table with logos and now/next (spec H2).
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    Row(Modifier.fillMaxWidth().height(36.dp).padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("CHANNEL", color = TT.Muted, fontSize = 12.sp, letterSpacing = 1.sp, modifier = Modifier.width(300.dp))
                        Text("NOW", color = TT.Muted, fontSize = 12.sp, letterSpacing = 1.sp, modifier = Modifier.weight(1f))
                        Text("NEXT", color = TT.Muted, fontSize = 12.sp, letterSpacing = 1.sp, modifier = Modifier.width(190.dp))
                    }
                    if (channels.isEmpty()) {
                        val msg = when (selected) {
                            CAT_FAVOURITES -> "No favourites yet. Hold OK on any channel to add it."
                            CAT_RECENT -> "Channels you watch will appear here."
                            else -> "No channels in this category"
                        }
                        CenterMessage(msg, Modifier.fillMaxSize())
                    }
                    LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                        itemsIndexed(channels, key = { _, c -> c.id }) { i, ch ->
                            val (nowP, nextP) = guide.nowNext(ch.id, now)
                            val isMoving = moving == ch.key
                            TvTile(
                                onClick = {
                                    if (moving != null) moving = null else vm.play(ch, fromCategory = selected)
                                },
                                onLongClick = { vm.toggleFavourite(ch) },
                                radius = 0.dp,
                                selected = isMoving,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(if (i == targetIndex) Modifier.focusRequester(targetFocus) else Modifier)
                                    .onFocusChanged { if (it.isFocused) focused = ch }
                                    .onPreviewKeyEvent { ev ->
                                        // Favourites: Right starts moving, Up/Down moves, OK drops (spec F2).
                                        if (!inFavourites || ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                        when (ev.nativeKeyEvent.keyCode) {
                                            AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> { moving = if (isMoving) null else ch.key; true }
                                            AndroidKeyEvent.KEYCODE_DPAD_UP -> if (isMoving) { vm.moveFavourite(ch, -1); true } else false
                                            AndroidKeyEvent.KEYCODE_DPAD_DOWN -> if (isMoving) { vm.moveFavourite(ch, +1); true } else false
                                            else -> false
                                        }
                                    },
                            ) {
                                Row(Modifier.fillMaxWidth().height(60.dp).padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Row(Modifier.width(300.dp), verticalAlignment = Alignment.CenterVertically) {
                                        ChannelLogo(vm.logoUrl(ch), ch.name, 36.dp)
                                        Spacer(Modifier.width(12.dp))
                                        Text("${ch.num}", color = TT.Soft, fontFamily = Mono, fontSize = 14.sp, modifier = Modifier.width(44.dp))
                                        Text(
                                            ch.name,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 15.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f).padding(end = 8.dp),
                                        )
                                        if (ch.key in favourites) Text("★", color = TT.Star, fontSize = 13.sp, modifier = Modifier.padding(end = 8.dp))
                                    }
                                    Column(Modifier.weight(1f).padding(end = 16.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                        if (isMoving) {
                                            Text("MOVING - Up / Down to place, OK to drop", color = TT.Accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                        } else if (nowP != null) {
                                            Text(nowP.title, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            ProgressTrack(progressOf(nowP.start, nowP.stop, now), if (ch.id == focused?.id) TT.Accent else TT.Dim, Modifier.fillMaxWidth())
                                        } else {
                                            Text("No guide data", color = TT.Dim, fontStyle = FontStyle.Italic, fontSize = 15.sp)
                                        }
                                    }
                                    Text(
                                        nextP?.let { "${hhmm(it.start)}  ${it.title}" } ?: "",
                                        color = TT.Muted,
                                        fontSize = 13.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.width(190.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                InfoPanel(vm, focused, Modifier.width(400.dp).fillMaxHeight())
            }
        }

        KeyHints(
            "OK" to "Watch",
            "Hold OK" to "Favourite",
            "0-9" to "Jump to channel",
            "Left" to "Categories",
            *(if (inFavourites) arrayOf("Right" to "Move favourite") else emptyArray<Pair<String, String>>()),
        )
    }

    // Focus the last watched channel when Home opens (spec polish: return to where you were).
    LaunchedEffect(hasData) {
        if (hasData) {
            delay(150)
            runCatching { listState.scrollToItem((targetIndex - 3).coerceAtLeast(0)) }
            delay(50)
            runCatching { targetFocus.requestFocus() }
        }
    }
}

/** Focused channel: muted live preview after 1 s, now, progress and the next three (spec H3). */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun InfoPanel(vm: AppViewModel, channel: Channel?, modifier: Modifier) {
    val guide by vm.guide.collectAsState()
    val now by vm.now.collectAsState()
    val context = LocalContext.current
    val preview = remember {
        ExoPlayer.Builder(context).build().apply {
            volume = 0f
            playWhenReady = true
        }
    }
    DisposableEffect(Unit) { onDispose { preview.release() } }

    LaunchedEffect(channel?.id) {
        preview.stop() // only one stream at a time
        val ch = channel ?: return@LaunchedEffect
        delay(1_000)
        val url = vm.streamUrl(ch) ?: return@LaunchedEffect
        preview.setMediaItem(MediaItem.fromUri(url))
        preview.prepare()
    }

    Column(modifier.padding(horizontal = 24.dp, vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(352.dp, 198.dp).background(TT.Preview), contentAlignment = Alignment.Center) {
            Text("PREVIEW", color = TT.Dim, fontSize = 12.sp, letterSpacing = 2.sp)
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
        if (channel != null) {
            val (nowP, _) = guide.nowNext(channel.id, now)
            Row(verticalAlignment = Alignment.CenterVertically) {
                ChannelLogo(vm.logoUrl(channel), channel.name, 28.dp)
                Spacer(Modifier.width(10.dp))
                Text(
                    "${channel.num}  ${channel.name.uppercase()}",
                    color = TT.Accent,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (nowP != null) {
                Text(nowP.title, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = TT.Text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val left = ((nowP.stop - now) / 60_000).coerceAtLeast(0)
                Text("${hhmm(nowP.start)} - ${hhmm(nowP.stop)}  -  ${left} min left", color = TT.Muted, fontSize = 14.sp)
                ProgressTrack(progressOf(nowP.start, nowP.stop, now), TT.Accent, Modifier.fillMaxWidth())
                nowP.desc?.let {
                    Text(it, color = TT.Soft, fontSize = 13.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
                Column {
                    guide.upcoming(channel.id, now, 3).forEach { p ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                            Text(hhmm(p.start), fontFamily = Mono, color = TT.Soft, fontSize = 13.sp, modifier = Modifier.width(56.dp))
                            Text(p.title, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            } else {
                Text(channel.name, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = TT.Text)
                Text("No guide data for this channel", color = TT.Dim, fontStyle = FontStyle.Italic, fontSize = 14.sp)
            }
        }
    }
}
