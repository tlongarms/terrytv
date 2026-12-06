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
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Text
import kotlinx.coroutines.delay

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
fun PlayerScreen(vm: AppViewModel) {
    val channel by vm.playing.collectAsState()
    val context = LocalContext.current

    val player = remember {
        ExoPlayer.Builder(context).build().apply { playWhenReady = true }
    }
    DisposableEffect(Unit) { onDispose { player.release() } }

    var error by remember { mutableStateOf<String?>(null) }
    var bannerToken by remember { mutableIntStateOf(0) }
    var bannerVisible by remember { mutableStateOf(true) }
    var listOpen by remember { mutableStateOf(false) }
    var listToken by remember { mutableIntStateOf(0) }
    var backArmed by remember { mutableStateOf(false) }
    val rootFocus = remember { FocusRequester() }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlayerError(e: PlaybackException) {
                error = "Channel unavailable (${e.errorCodeName})"
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY) error = null
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }

    // Start the channel whenever it changes, and show the banner (spec P1).
    LaunchedEffect(channel?.id) {
        val ch = channel ?: return@LaunchedEffect
        val url = vm.streamUrl(ch) ?: return@LaunchedEffect
        error = null
        player.setMediaItem(MediaItem.fromUri(url))
        player.prepare()
        bannerToken++
    }

    // Banner hides after 5 seconds.
    LaunchedEffect(bannerToken) {
        bannerVisible = true
        delay(5_000)
        bannerVisible = false
    }

    // Side list closes after 8 seconds without input (spec P2).
    LaunchedEffect(listOpen, listToken) {
        if (listOpen) {
            delay(8_000)
            listOpen = false
        }
    }

    // "Back again for Home" window.
    LaunchedEffect(backArmed) {
        if (backArmed) {
            delay(3_000)
            backArmed = false
        }
    }

    LaunchedEffect(listOpen) {
        if (!listOpen) runCatching { rootFocus.requestFocus() }
    }

    BackHandler {
        when {
            listOpen -> listOpen = false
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
                if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                if (listOpen) {
                    listToken++
                    return@onPreviewKeyEvent false
                }
                when (ev.nativeKeyEvent.keyCode) {
                    AndroidKeyEvent.KEYCODE_CHANNEL_UP, AndroidKeyEvent.KEYCODE_PAGE_UP -> { vm.zap(+1); true }
                    AndroidKeyEvent.KEYCODE_CHANNEL_DOWN, AndroidKeyEvent.KEYCODE_PAGE_DOWN -> { vm.zap(-1); true }
                    AndroidKeyEvent.KEYCODE_DPAD_UP, AndroidKeyEvent.KEYCODE_DPAD_DOWN -> { listOpen = true; true }
                    AndroidKeyEvent.KEYCODE_DPAD_CENTER, AndroidKeyEvent.KEYCODE_ENTER, AndroidKeyEvent.KEYCODE_INFO -> {
                        bannerToken++; true
                    }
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
            modifier = Modifier.fillMaxSize(),
        )

        val ch = channel
        if (ch != null && (bannerVisible || error != null || backArmed)) {
            InfoBanner(
                num = ch.num,
                name = ch.name,
                note = when {
                    error != null -> error!!
                    backArmed -> "Press Back again for Home"
                    else -> "Guide information arrives in M2"
                },
                isError = error != null,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }

        if (listOpen && ch != null) {
            ZapList(
                vm = vm,
                categoryId = ch.categoryId,
                currentId = ch.id,
                onPick = { vm.play(it); listOpen = false },
            )
        }
    }
}

@Composable
private fun InfoBanner(num: Int, name: String, note: String, isError: Boolean, modifier: Modifier) {
    Row(
        modifier
            .padding(32.dp)
            .fillMaxWidth()
            .height(140.dp)
            .background(TT.Overlay, RoundedCornerShape(12.dp))
            .padding(horizontal = 28.dp, vertical = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(28.dp),
    ) {
        Box(
            Modifier.size(96.dp).background(TT.Raised, RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Text("$num", fontFamily = Mono, fontSize = 28.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(name, fontSize = 28.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(note, fontSize = 15.sp, color = if (isError) Color(0xFFFF8A80) else TT.Muted)
        }
        Column(Modifier.width(220.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Up / Down  Channel list", fontSize = 13.sp, color = TT.Muted)
            Text("Ch + / -  Zap", fontSize = 13.sp, color = TT.Muted)
            Text("Back  Last channel", fontSize = 13.sp, color = TT.Muted)
        }
    }
}

@Composable
private fun ZapList(vm: AppViewModel, categoryId: String, currentId: Int, onPick: (uk.terry.terrytv.data.Channel) -> Unit) {
    val list = remember(categoryId) { vm.channelsFor(categoryId) }
    val startIndex = list.indexOfFirst { it.id == currentId }.coerceAtLeast(0)
    val state = rememberLazyListState(initialFirstVisibleItemIndex = (startIndex - 2).coerceAtLeast(0))
    val currentFocus = remember { FocusRequester() }

    LazyColumn(
        state = state,
        modifier = Modifier
            .padding(32.dp)
            .width(380.dp)
            .fillMaxSize()
            .background(TT.Overlay, RoundedCornerShape(10.dp))
            .padding(vertical = 12.dp),
    ) {
        itemsIndexed(list, key = { _, c -> c.id }) { i, c ->
            TvTile(
                onClick = { onPick(c) },
                radius = 0.dp,
                selected = c.id == currentId,
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (i == startIndex) Modifier.focusRequester(currentFocus) else Modifier),
            ) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${c.num}", fontFamily = Mono, color = TT.Soft, fontSize = 15.sp, modifier = Modifier.width(56.dp))
                    Text(c.name, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        delay(100)
        runCatching { currentFocus.requestFocus() }
    }
}
