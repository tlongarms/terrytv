package uk.terry.terrytv.pc

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalScrollbarStyle
import androidx.compose.foundation.PointerMatcher
import androidx.compose.foundation.ScrollbarStyle
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.onClick
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay
import uk.terry.terrytv.ui.PlexSans
import uk.terry.terrytv.ui.TT

/** Things over the main screen (menus, questions) that the video window would otherwise cover. */
object Covers {
    var count by mutableStateOf(0)
}

@Composable
fun CoversVideo() = DisposableEffect(Unit) {
    Covers.count++
    onDispose { Covers.count-- }
}

/** Whether a typing box has the keyboard, so letters and digits are not taken as shortcuts. */
object Typing {
    private val boxes = java.util.concurrent.ConcurrentHashMap.newKeySet<Any>()
    val active get() = boxes.isNotEmpty()
    fun set(box: Any, on: Boolean) { if (on) boxes.add(box) else boxes.remove(box) }
}

private const val SYMBOLS = "◄►❚★☆●▾▲▼◉◔"

private fun withSymbols(text: String) = buildAnnotatedString {
    append(text)
    text.forEachIndexed { i, c -> if (c in SYMBOLS) addStyle(SpanStyle(fontFamily = uk.terry.terrytv.ui.Symbols, fontWeight = FontWeight.Normal), i, i + 1) }
}

@Composable
fun Label(
    text: String, color: Color = TT.Text, size: TextUnit = 13.sp, weight: FontWeight = FontWeight.Normal,
    modifier: Modifier = Modifier, lines: Int = 1,
) = Text(withSymbols(text), color = color, fontSize = size, fontWeight = weight, maxLines = lines, overflow = TextOverflow.Ellipsis, modifier = modifier, lineHeight = size * 1.45f)

/** Any clickable tile: lifts on hover, optional double click and right click. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Tile(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    color: Color = Color.Transparent,
    selectedColor: Color = TT.CardFocus,
    radius: Dp = 8.dp,
    onDoubleClick: (() -> Unit)? = null,
    onMenu: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val bg = if (selected) selectedColor else if (hovered) TT.Raised else color
    Box(
        modifier
            .clip(RoundedCornerShape(radius))
            .background(bg)
            .hoverable(source)
            .then(if (onMenu != null) Modifier.onClick(matcher = PointerMatcher.mouse(PointerButton.Secondary), onClick = onMenu) else Modifier)
            .combinedClickable(interactionSource = null, indication = null, onDoubleClick = onDoubleClick, onClick = onClick),
        content = content,
    )
}

@Composable
fun Btn(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, primary: Boolean = false, active: Boolean = false) = Tile(
    onClick, modifier, selected = primary || active, color = TT.Raised, selectedColor = if (primary) Color.White else TT.Accent,
) {
    Label(text, if (primary) TT.Bg else Color.White, 13.sp, FontWeight.SemiBold, Modifier.padding(horizontal = 14.dp, vertical = 8.dp))
}

@Composable
fun RailItem(name: String, count: Int?, selected: Boolean, onClick: () -> Unit) = Tile(
    onClick, Modifier.fillMaxWidth(), selected = selected, selectedColor = TT.Accent,
) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Label(name, if (selected) Color.White else TT.Soft, 13.sp, FontWeight.SemiBold, Modifier.weight(1f))
        if (count != null) Label("$count", if (selected) Color.White else TT.Dim, 11.sp)
    }
}

@Composable
fun Progress(fraction: Float, modifier: Modifier = Modifier, color: Color = TT.Accent) = Canvas(modifier.height(3.dp)) {
    drawRoundRect(TT.Track, cornerRadius = CornerRadius(3f, 3f))
    drawRoundRect(color, size = size.copy(width = size.width * fraction.coerceIn(0f, 1f)), cornerRadius = CornerRadius(3f, 3f))
}

@Composable
fun Message(text: String, modifier: Modifier = Modifier.fillMaxSize()) = Box(modifier.padding(24.dp), contentAlignment = Alignment.Center) {
    Label(text, TT.Muted, 15.sp, lines = 4)
}

@Composable
fun Badge(text: String?, color: Color = TT.Soft) {
    if (text != null) Box(Modifier.border(1.dp, color, RoundedCornerShape(4.dp)).padding(horizontal = 5.dp)) { Label(text, color, 10.sp, FontWeight.SemiBold) }
}

@Composable
fun ChannelLogo(url: String?, name: String, height: Dp) = Box(
    Modifier.size(height * 1.6f, height).clip(RoundedCornerShape(6.dp)).background(Color.White), contentAlignment = Alignment.Center,
) {
    var shown by remember(url) { mutableStateOf(false) }
    if (!shown) Label(name.split(" ").filter { it.isNotBlank() }.take(3).joinToString("") { it.take(1).uppercase() }, TT.Navy, (height.value * 0.34f).sp, FontWeight.Bold)
    if (url != null) AsyncImage(url, name, Modifier.fillMaxSize().padding(3.dp), contentScale = ContentScale.Fit, onSuccess = { shown = true })
}

@Composable
fun Picture(url: String?, modifier: Modifier, fallback: String = "") = Box(modifier.clip(RoundedCornerShape(8.dp)).background(TT.Raised), contentAlignment = Alignment.Center) {
    Label(fallback, TT.Muted, 13.sp, FontWeight.SemiBold, Modifier.padding(8.dp), lines = 4)
    if (url != null) AsyncImage(url, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
}

@Composable
fun TextBox(
    value: String, onChange: (String) -> Unit, hint: String, modifier: Modifier = Modifier, password: Boolean = false, onEnter: () -> Unit = {},
) {
    var focused by remember { mutableStateOf(false) }
    val box = remember { Any() }
    DisposableEffect(box) { onDispose { Typing.set(box, false) } }
    BasicTextField(
        value, onChange,
        modifier.onFocusChanged {
            focused = it.isFocused
            Typing.set(box, focused)
        },
        singleLine = true,
        textStyle = TextStyle(color = TT.Text, fontSize = 14.sp, fontFamily = PlexSans),
        cursorBrush = SolidColor(TT.Accent),
        visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardActions = androidx.compose.foundation.text.KeyboardActions { onEnter() },
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Done),
        decorationBox = { inner ->
            Box(
                Modifier.background(TT.Card, RoundedCornerShape(8.dp)).border(1.dp, if (focused) TT.Accent else TT.Track, RoundedCornerShape(8.dp))
                    .padding(horizontal = 12.dp, vertical = 9.dp),
            ) {
                if (value.isEmpty()) Label(hint, TT.Dim, 14.sp)
                inner()
            }
        },
    )
}

/** Right-click or "…" menu. */
@Composable
fun ActionMenu(open: Boolean, onClose: () -> Unit, actions: List<Pair<String, () -> Unit>>) {
    if (!open) return
    CoversVideo()
    DropdownMenu(true, onClose, containerColor = TT.Raised) {
        actions.forEach { (text, act) ->
            DropdownMenuItem(text = { Label(text, size = 13.sp) }, onClick = { onClose(); act() }, modifier = Modifier.height(36.dp))
        }
    }
}

/** A question over the whole screen. */
@Composable
fun Ask(title: String, detail: String?, onClose: () -> Unit, buttons: List<Pair<String, () -> Unit>>) {
    CoversVideo()
    Box(Modifier.fillMaxSize().background(Color(0xB3070B16)).clickable(null, null, onClick = onClose), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 520.dp).background(TT.Card, RoundedCornerShape(14.dp)).clickable(null, null) {}.padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Label(title, Color.White, 18.sp, FontWeight.Bold, lines = 3)
            if (detail != null) Label(detail, TT.Soft, 13.sp, lines = 6)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                buttons.forEachIndexed { i, (text, act) -> Btn(text, { onClose(); act() }, primary = i == 0) }
                Btn("Cancel", onClose)
            }
        }
    }
}

private val bars = ScrollbarStyle(48.dp, 8.dp, RoundedCornerShape(4.dp), 200, Color(0x33FFFFFF), Color(0x88FFFFFF))

@Composable
fun BoxScope.Bar(state: LazyListState) =
    VerticalScrollbar(rememberScrollbarAdapter(state), Modifier.align(Alignment.CenterEnd).fillMaxHeight(), style = bars)

@Composable
fun BoxScope.Bar(state: LazyGridState) =
    VerticalScrollbar(rememberScrollbarAdapter(state), Modifier.align(Alignment.CenterEnd).fillMaxHeight(), style = bars)

@Composable
fun Logo() = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    Canvas(Modifier.size(30.dp, 22.dp)) {
        val u = size.width / 30f
        val bracket = Path().apply {
            moveTo(14 * u, 2 * u); lineTo(6 * u, 2 * u)
            quadraticTo(2 * u, 2 * u, 2 * u, 6 * u)
            lineTo(2 * u, 16 * u)
            quadraticTo(2 * u, 20 * u, 6 * u, 20 * u)
            lineTo(14 * u, 20 * u)
        }
        drawPath(bracket, Color.White, style = Stroke(2.4f * u, cap = StrokeCap.Round))
        drawLine(Color.White, Offset(14 * u, 2 * u), Offset(28 * u, 3.5f * u), 2.4f * u, StrokeCap.Round)
        drawLine(Color.White, Offset(14 * u, 20 * u), Offset(28 * u, 18.5f * u), 2.4f * u, StrokeCap.Round)
        drawPath(Path().apply { moveTo(9 * u, 7.5f * u); lineTo(15 * u, 11 * u); lineTo(9 * u, 14.5f * u); close() }, TT.Accent)
    }
    Text(
        buildAnnotatedString { append("Terry"); withStyle(SpanStyle(TT.Accent)) { append("TV") } },
        color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold,
    )
}

/** A time that moves on by itself. */
@Composable
fun rememberSeconds(every: Long = 10_000): Long {
    var t by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(every); t = System.currentTimeMillis() } }
    return t
}

fun clockTime(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s % 3600 / 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}
