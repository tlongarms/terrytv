@file:OptIn(ExperimentalTvMaterial3Api::class)

package uk.terry.terrytv.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Glow
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage

/** The TerryTV wordmark: bracket with a play mark, "Terry" in white, "TV" in blue. */
@Composable
fun Logo(modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Canvas(Modifier.size(30.dp, 22.dp)) {
            val u = size.width / 30f
            val stroke = Stroke(width = 2.4f * u, cap = StrokeCap.Round)
            val bracket = Path().apply {
                moveTo(14 * u, 2 * u); lineTo(6 * u, 2 * u)
                quadraticTo(2 * u, 2 * u, 2 * u, 6 * u)
                lineTo(2 * u, 16 * u)
                quadraticTo(2 * u, 20 * u, 6 * u, 20 * u)
                lineTo(14 * u, 20 * u)
            }
            drawPath(bracket, Color.White, style = stroke)
            drawLine(Color.White, Offset(14 * u, 2 * u), Offset(28 * u, 3.5f * u), 2.4f * u, StrokeCap.Round)
            drawLine(Color.White, Offset(14 * u, 20 * u), Offset(28 * u, 18.5f * u), 2.4f * u, StrokeCap.Round)
            val play = Path().apply {
                moveTo(9 * u, 7.5f * u); lineTo(15 * u, 11 * u); lineTo(9 * u, 14.5f * u); close()
            }
            drawPath(play, TT.Accent)
        }
        Text(
            buildAnnotatedString {
                withStyle(SpanStyle(color = Color.White)) { append("Terry") }
                withStyle(SpanStyle(color = TT.Accent)) { append("TV") }
            },
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
fun Clock() {
    var now by remember { mutableStateOf(Date()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = Date()
            delay(20_000)
        }
    }
    val fmt = remember(TT.Clock24) { SimpleDateFormat(if (TT.Clock24) "EEE d MMM  HH:mm" else "EEE d MMM  h:mm a", Locale.UK) }
    Text(fmt.format(now), color = TT.Soft, fontFamily = Mono, fontSize = 15.sp)
}

/** Header refresh state: never blocks input (spec A1). */
@Composable
fun RefreshStatus(refreshing: Boolean, lastRefreshAt: Long?, error: String?) {
    val fmt = remember(TT.Clock24) { SimpleDateFormat(if (TT.Clock24) "HH:mm" else "h:mm a", Locale.UK) }
    val text = when {
        refreshing -> "Updating…"
        error != null && lastRefreshAt != null -> "Offline - last updated ${fmt.format(Date(lastRefreshAt))}"
        error != null -> "Server unreachable"
        lastRefreshAt != null -> "Updated ${fmt.format(Date(lastRefreshAt))}" // v0.5.4
        else -> null
    }
    if (text != null) {
        Text(text, color = if (refreshing) TT.Accent else if (error == null) TT.Dim else TT.Muted, fontSize = if (refreshing || error != null) 14.sp else 12.sp)
    }
}

/** A focusable, clickable TV surface with the TerryTV focus style. */
@Composable
fun TvTile(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    radius: Dp = 6.dp,
    onLongClick: (() -> Unit)? = null,
    selectedColor: Color = TT.Raised,
    restColor: Color = Color.Transparent,
    focusedColor: Color = TT.Focus,
    glow: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    val shape = RoundedCornerShape(radius)
    Surface(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier,
        shape = ClickableSurfaceDefaults.shape(shape = shape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) selectedColor else restColor,
            contentColor = TT.Text,
            focusedContainerColor = focusedColor,
            focusedContentColor = Color.White,
            pressedContainerColor = TT.Focus,
            pressedContentColor = Color.White,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        border = ClickableSurfaceDefaults.border(
            focusedBorder = Border(BorderStroke(2.dp, TT.Accent), shape = shape),
        ),
        glow = if (glow) ClickableSurfaceDefaults.glow(focusedGlow = Glow(TT.Accent.copy(alpha = 0.45f), 14.dp)) else ClickableSurfaceDefaults.glow(),
        content = content,
    )
}

@Composable
fun KeyHints(vararg hints: Pair<String, String>) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(40.dp)
            .background(TT.Rail)
            .padding(horizontal = 28.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(28.dp),
    ) {
        hints.forEach { (key, label) ->
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(color = TT.Text, fontWeight = FontWeight.Bold)) { append(key) }
                    append("  $label")
                },
                color = TT.Muted,
                fontSize = 13.sp,
            )
        }
    }
}

/** A thin progress track, used for now-playing progress. */
@Composable
fun ProgressTrack(fraction: Float, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.height(3.dp)) {
        drawRoundRect(TT.Track, cornerRadius = CornerRadius(2f, 2f))
        drawRoundRect(
            color,
            size = size.copy(width = size.width * fraction.coerceIn(0f, 1f)),
            cornerRadius = CornerRadius(2f, 2f),
        )
    }
}

@Composable
fun CenterMessage(text: String, modifier: Modifier = Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Text(text, color = TT.Muted, fontSize = 18.sp)
    }
}

/**
 * Channel logo from Dispatcharr, cached by Coil. A lettered tile sits behind it,
 * so channels without a logo (or while it loads) still look tidy.
 */
@Composable
fun ChannelLogo(url: String?, name: String, size: Dp, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(6.dp)
    Box(
        modifier
            .size(size * 1.6f, size)
            .clip(shape)
            .background(Color.White),
        contentAlignment = Alignment.Center,
    ) {
        // Logos are designed for light backgrounds, so they sit on white tiles (v0.3).
        val initials = name.split(" ").filter { it.isNotBlank() }.take(3)
            .joinToString("") { it.take(1).uppercase() }
        Text(initials, color = TT.Navy, fontWeight = FontWeight.Bold, fontSize = (size.value * 0.32f).sp)
        if (url != null) {
            AsyncImage(
                model = url,
                contentDescription = name,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().padding(3.dp),
            )
        }
    }
}

/** Formats a time as HH:mm in UK style. */
fun hhmm(ms: Long): String = SimpleDateFormat(if (TT.Clock24) "HH:mm" else "h:mma", Locale.UK).format(Date(ms)).lowercase()

/** Fraction of a programme that has elapsed. */
fun progressOf(start: Long, stop: Long, now: Long): Float =
    if (stop <= start) 0f else ((now - start).toFloat() / (stop - start)).coerceIn(0f, 1f)

/** Small outlined badge for the stream quality: 4K, FHD, HD or SD. */
@Composable
fun QualityBadge(quality: String?, modifier: Modifier = Modifier) {
    if (quality == null) return
    val color = when (quality) {
        "4K", "FHD" -> TT.Accent
        "HD" -> TT.Soft
        else -> TT.Dim
    }
    Box(
        modifier
            .border(1.dp, color, RoundedCornerShape(4.dp))
            .padding(horizontal = 5.dp, vertical = 1.dp),
    ) {
        Text(quality, color = color, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.5.sp)
    }
}

enum class Tab { Channels, Guide, Films, Series, Recordings, Favourites, Settings }

/** Shared top bar: logo, pill tabs, refresh status and clock (v0.3). */
@Composable
fun AppHeader(vm: AppViewModel, active: Tab, modifier: Modifier = Modifier) {
    val refreshing by vm.refreshing.collectAsState()
    val lastRefresh by vm.lastRefreshAt.collectAsState()
    val error by vm.lastError.collectAsState()
    val hasFilms by vm.hasFilms.collectAsState()
    val hasSeries by vm.hasSeries.collectAsState()
    val away by vm.isAway.collectAsState()
    Row(
        modifier.fillMaxWidth().height(44.dp).padding(horizontal = 28.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Logo()
        androidx.compose.foundation.layout.Spacer(Modifier.size(20.dp))
        // Films and Series only appear when the server has them (v0.4), so Dispatcharr setups look as before.
        Tab.entries.filter { (it != Tab.Films || hasFilms) && (it != Tab.Series || hasSeries) && (it != Tab.Recordings || (vm.dvrAvailable && !away)) }.forEach { tab ->
            val isActive = tab == active
            TvTile(
                onClick = {
                    when (tab) {
                        Tab.Channels -> vm.goHome()
                        Tab.Guide -> vm.openGuide()
                        Tab.Films -> vm.openVod(VodKind.Films)
                        Tab.Series -> vm.openVod(VodKind.Series)
                        Tab.Recordings -> vm.openRecordings()
                        Tab.Favourites -> vm.openFavourites()
                        Tab.Settings -> vm.openSettings()
                    }
                },
                selected = isActive,
                selectedColor = Color.White,
                radius = 999.dp,
            ) {
                Text(
                    tab.name,
                    color = if (isActive) TT.Bg else TT.Soft,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                )
            }
        }
        androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
        if (away) Text("Away from home", color = TT.Accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(end = 14.dp))
        RefreshStatus(refreshing, lastRefresh, error)
        androidx.compose.foundation.layout.Spacer(Modifier.size(18.dp))
        Clock()
    }
}

/**
 * Stops a player when TerryTV goes into the background (Home button, another app) and starts it
 * again on return. Live streams restart at the live edge; films carry on from where they were.
 */
@Composable
fun StopWhenInBackground(player: androidx.media3.common.Player, live: Boolean) {
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(owner, player) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_STOP -> if (live) player.stop() else player.pause()
                androidx.lifecycle.Lifecycle.Event.ON_START -> {
                    if (live && player.currentMediaItem != null) player.prepare()
                    player.playWhenReady = true
                }
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
}

/** Plain words for a playback problem instead of an error code (v0.5.3). */
fun friendlyError(e: androidx.media3.common.PlaybackException, live: Boolean): String {
    // v0.6.4: a secure connection cut part-way is almost always the broadband provider blocking the
    // site (EE, Sky, BT, Virgin do this). Tell them what fixes it.
    val causes = generateSequence(e.cause) { it.cause }.toList()
    val blocked = causes.any {
        it is javax.net.ssl.SSLException ||
            (it is java.net.SocketException && (it.message ?: "").contains("reset", ignoreCase = true))
    }
    if (blocked) return "Your broadband provider seems to be blocking this one. A VPN app on this Fire TV usually fixes it."
    return when (e.errorCode) {
        androidx.media3.common.PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
        androidx.media3.common.PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
        androidx.media3.common.PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE ->
            if (live) "This channel isn't available right now. Try again later or pick another channel."
            else "The server can't play this right now. Try again in a little while."
        androidx.media3.common.PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        androidx.media3.common.PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ->
            "Can't reach the server. Check the TV's internet connection."
        androidx.media3.common.PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
        androidx.media3.common.PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
        androidx.media3.common.PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED ->
            "The stream arrived damaged. Try again, or another quality with ☰."
        in 4000..4999 ->
            if (causes.any { (it.message ?: "").contains("hevc", ignoreCase = true) })
                "This Fire TV can't play this video: it's a 4K / HEVC format it doesn't support. A 4K Fire TV would play it."
            else "This Fire TV can't play this video format. A newer or 4K Fire TV may play it."
        in 5000..5999 -> "This TV can't play this sound format. Try another audio track with ☰."
        else -> if (live) "The channel stopped. Press OK to try again or pick another channel." else "Playback stopped unexpectedly. Press Back and try again."
    }
}

/**
 * A yes/no question over the screen (v0.5.3). Cancel has focus first, so a stray OK changes nothing;
 * Back also cancels.
 */
@Composable
fun ConfirmPanel(title: String, detail: String?, confirmLabel: String, onConfirm: () -> Unit, onCancel: () -> Unit) {
    val cancelFocus = androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() }
    androidx.activity.compose.BackHandler { onCancel() }
    Box(Modifier.fillMaxSize().background(Color(0xB3070B16)), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 560.dp).background(TT.Card, RoundedCornerShape(14.dp)).padding(26.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            detail?.let { Text(it, color = TT.Soft, fontSize = 13.sp) }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TvTile(onClick = onCancel, radius = 8.dp, restColor = TT.Raised, modifier = Modifier.focusRequester(cancelFocus)) {
                    Text("Cancel", color = TT.Text, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 18.dp, vertical = 9.dp))
                }
                TvTile(onClick = onConfirm, radius = 8.dp, restColor = TT.Live.copy(alpha = 0.85f)) {
                    Text(confirmLabel, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 18.dp, vertical = 9.dp))
                }
            }
        }
    }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(50)
        runCatching { cancelFocus.requestFocus() }
    }
}

/**
 * "Are you still watching?" (v0.5.4). After [idleMs] with no button pressed, [onPause] runs and a
 * question shows; OK carries on ([onResume]), Back goes Home. Saves data and frees the connection.
 */
@Composable
fun StillWatching(vm: AppViewModel, onPause: () -> Unit, onResume: () -> Unit, idleMs: Long = 4L * 60 * 60 * 1000) {
    var asking by remember { mutableStateOf(false) }
    LaunchedEffect(asking) { vm.stillAsking.value = asking }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { vm.stillAsking.value = false } }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000)
            if (!asking && System.currentTimeMillis() - vm.lastInputAt > idleMs) {
                asking = true
                onPause()
            }
        }
    }
    if (asking) {
        val okFocus = remember { androidx.compose.ui.focus.FocusRequester() }
        androidx.activity.compose.BackHandler { asking = false; vm.goHome() }
        Box(Modifier.fillMaxSize().background(Color(0xE6070B16)), contentAlignment = Alignment.Center) {
            Column(
                Modifier.widthIn(max = 560.dp).background(TT.Card, RoundedCornerShape(14.dp)).padding(26.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("Are you still watching?", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                Text("Paused after 4 hours without a button press, to save data.", color = TT.Soft, fontSize = 13.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TvTile(onClick = { asking = false; vm.touch(); onResume() }, radius = 8.dp, selected = true, selectedColor = Color.White, modifier = Modifier.focusRequester(okFocus)) {
                        Text("Keep watching", color = TT.Bg, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 18.dp, vertical = 9.dp))
                    }
                    TvTile(onClick = { asking = false; vm.goHome() }, radius = 8.dp, restColor = TT.Raised) {
                        Text("Go to Home", color = TT.Text, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 18.dp, vertical = 9.dp))
                    }
                }
            }
        }
        LaunchedEffect(Unit) {
            delay(50)
            runCatching { okFocus.requestFocus() }
        }
    }
}

/**
 * A text field that behaves on a TV remote (v0.7.1). On the screen it is a single tile like any
 * other, so Up / Down / Left / Right move between settings normally and never get caught inside
 * the text. OK opens it for typing, with the keyboard; Done or Back closes it again.
 */
@Composable
fun TvTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    password: Boolean = false,
    keyboardType: androidx.compose.ui.text.input.KeyboardType = androidx.compose.ui.text.input.KeyboardType.Text,
    placeholder: String? = null,
) {
    var editing by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    var refocus by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    val tileFocus = androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() }
    val shown = when {
        value.isEmpty() -> placeholder ?: "Press OK to type"
        password -> "•".repeat(value.length.coerceAtMost(16))
        else -> value
    }
    TvTile(
        onClick = { editing = true },
        radius = 8.dp,
        restColor = TT.Card,
        focusedColor = TT.CardFocus,
        modifier = modifier.focusRequester(tileFocus),
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, color = TT.Muted, fontSize = 11.sp)
            Text(
                shown,
                color = if (value.isEmpty()) TT.Dim else TT.Text,
                fontSize = 15.sp,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
        }
    }
    if (editing) {
        val fieldFocus = androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() }
        val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
        // Keep the caret at the end of what is already there.
        var tf by androidx.compose.runtime.remember {
            androidx.compose.runtime.mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(value, androidx.compose.ui.text.TextRange(value.length)))
        }
        fun close() {
            editing = false
            refocus = true
            keyboard?.hide()
        }
        androidx.compose.ui.window.Dialog(onDismissRequest = { close() }) {
            Column(
                Modifier.width(560.dp).background(TT.Overlay, RoundedCornerShape(12.dp)).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(label, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                androidx.compose.material3.OutlinedTextField(
                    value = tf,
                    onValueChange = { tf = it; onValueChange(it.text) },
                    singleLine = true,
                    visualTransformation = if (password) androidx.compose.ui.text.input.PasswordVisualTransformation()
                    else androidx.compose.ui.text.input.VisualTransformation.None,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = keyboardType, imeAction = androidx.compose.ui.text.input.ImeAction.Done),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { close() }),
                    colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                        focusedTextColor = TT.Text, unfocusedTextColor = TT.Text,
                        focusedBorderColor = TT.Accent, unfocusedBorderColor = TT.Track,
                        cursorColor = TT.Accent, focusedContainerColor = TT.CardFocus, unfocusedContainerColor = TT.Card,
                    ),
                    modifier = Modifier.fillMaxWidth().focusRequester(fieldFocus),
                )
                Text("Type with the keyboard, then press Done (or Back) to finish.", color = TT.Dim, fontSize = 11.sp)
            }
            androidx.compose.runtime.LaunchedEffect(Unit) {
                kotlinx.coroutines.delay(150)
                runCatching { fieldFocus.requestFocus() }
                keyboard?.show()
            }
        }
    }
    // Back on the tile after typing, so the next press of Down goes to the next setting.
    androidx.compose.runtime.LaunchedEffect(refocus) {
        if (refocus) {
            kotlinx.coroutines.delay(100)
            runCatching { tileFocus.requestFocus() }
            refocus = false
        }
    }
}
