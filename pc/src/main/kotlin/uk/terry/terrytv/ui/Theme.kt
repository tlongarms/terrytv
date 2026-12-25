package uk.terry.terrytv.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The TV app's colours. */
object TT {
    val Bg = Color(0xFF070B16)
    val Card = Color(0xFF0E1628)
    val CardFocus = Color(0xFF13284A)
    val Navy = Color(0xFF0A2156)
    val Live = Color(0xFFFF5A5A)
    val Raised = Color(0xFF18243C)
    val Line = Color(0xFF1C2840)
    val Track = Color(0xFF2A3754)
    var Accent by mutableStateOf(Color(0xFF1E9BFF))
    var Clock24 by mutableStateOf(true)
    val AccentChoices = listOf(
        "Blue" to Color(0xFF1E9BFF),
        "Green" to Color(0xFF2EC27E),
        "Orange" to Color(0xFFFF8A3D),
        "Purple" to Color(0xFFA67CFF),
    )
    val Star = Color(0xFFF5C451)
    val Text = Color(0xFFE6E6E9)
    val Soft = Color(0xFFB3BCCF)
    val Muted = Color(0xFF9AA4BA)
    val Dim = Color(0xFF7A86A0)
    val Error = Color(0xFFFF8A80)
}

val PlexSans = FontFamily(
    Font("plex_sans_regular.ttf", FontWeight.Normal),
    Font("plex_sans_medium.ttf", FontWeight.Medium),
    Font("plex_sans_semibold.ttf", FontWeight.SemiBold),
    Font("plex_sans_bold.ttf", FontWeight.Bold),
)
/** The stars, arrows and dots Plex doesn't have (from DejaVu Sans), so they never depend on the PC's fonts. */
val Symbols = FontFamily(Font("symbols.ttf"))
val Mono = FontFamily(
    Font("plex_mono_regular.ttf", FontWeight.Normal),
    Font("plex_mono_semibold.ttf", FontWeight.SemiBold),
)

fun hhmm(ms: Long): String = SimpleDateFormat(if (TT.Clock24) "HH:mm" else "h:mma", Locale.UK).format(Date(ms)).lowercase()

@Composable
fun TerryTheme(content: @Composable () -> Unit) {
    val base = TextStyle(fontFamily = PlexSans, fontSize = 13.sp, color = TT.Text)
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = TT.Accent, background = TT.Bg, surface = TT.Card, surfaceContainer = TT.Raised,
            onSurface = TT.Text, onBackground = TT.Text,
        ),
        typography = Typography(bodyLarge = base, bodyMedium = base, bodySmall = base, labelLarge = base, titleMedium = base),
        content = content,
    )
}
