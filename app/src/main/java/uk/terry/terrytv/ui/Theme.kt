package uk.terry.terrytv.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import uk.terry.terrytv.R
import androidx.compose.material3.MaterialTheme as M3Theme
import androidx.compose.material3.Typography as M3Typography
import androidx.compose.material3.darkColorScheme as m3Dark
import androidx.tv.material3.MaterialTheme as TvTheme
import androidx.tv.material3.Typography as TvTypography
import androidx.tv.material3.darkColorScheme as tvDark

/** TerryTV colours, taken from the logo: navy ground, bright blue accent. */
object TT {
    val Bg = Color(0xFF070B16)
    val Card = Color(0xFF0E1628)
    val CardFocus = Color(0xFF13284A)
    val Navy = Color(0xFF0A2156)
    val Live = Color(0xFFFF5A5A)
    val Header = Color(0xFF101A2E)
    val Rail = Color(0xFF0D1424)
    val Raised = Color(0xFF18243C)
    val Focus = Color(0xFF12355C)
    val Line = Color(0xFF1C2840)
    val Track = Color(0xFF24324D)
    val Preview = Color(0xFF131D33)
    /** Highlight colour; changeable in Settings (v0.5.4). Reading it in a composable follows changes. */
    var Accent by androidx.compose.runtime.mutableStateOf(Color(0xFF1E9BFF))

    /** 24-hour times (true) or 12-hour (false), from Settings (v0.5.4). */
    var Clock24 by androidx.compose.runtime.mutableStateOf(true)

    /** Accent choices offered in Settings. */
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
    val Overlay = Color(0xF00A0F1C)
    val Error = Color(0xFFFF8A80)
}

val PlexSans = FontFamily(
    Font(R.font.plex_sans_regular, FontWeight.Normal),
    Font(R.font.plex_sans_medium, FontWeight.Medium),
    Font(R.font.plex_sans_semibold, FontWeight.SemiBold),
    Font(R.font.plex_sans_bold, FontWeight.Bold),
)

val Mono = FontFamily(
    Font(R.font.plex_mono_regular, FontWeight.Normal),
    Font(R.font.plex_mono_semibold, FontWeight.SemiBold),
)

private fun TextStyle.plex() = copy(fontFamily = PlexSans)

private fun tvTypography(): TvTypography {
    val t = TvTypography()
    return t.copy(
        displayLarge = t.displayLarge.plex(), displayMedium = t.displayMedium.plex(), displaySmall = t.displaySmall.plex(),
        headlineLarge = t.headlineLarge.plex(), headlineMedium = t.headlineMedium.plex(), headlineSmall = t.headlineSmall.plex(),
        titleLarge = t.titleLarge.plex(), titleMedium = t.titleMedium.plex(), titleSmall = t.titleSmall.plex(),
        bodyLarge = t.bodyLarge.plex(), bodyMedium = t.bodyMedium.plex(), bodySmall = t.bodySmall.plex(),
        labelLarge = t.labelLarge.plex(), labelMedium = t.labelMedium.plex(), labelSmall = t.labelSmall.plex(),
    )
}

private fun m3Typography(): M3Typography {
    val t = M3Typography()
    return t.copy(
        displayLarge = t.displayLarge.plex(), displayMedium = t.displayMedium.plex(), displaySmall = t.displaySmall.plex(),
        headlineLarge = t.headlineLarge.plex(), headlineMedium = t.headlineMedium.plex(), headlineSmall = t.headlineSmall.plex(),
        titleLarge = t.titleLarge.plex(), titleMedium = t.titleMedium.plex(), titleSmall = t.titleSmall.plex(),
        bodyLarge = t.bodyLarge.plex(), bodyMedium = t.bodyMedium.plex(), bodySmall = t.bodySmall.plex(),
        labelLarge = t.labelLarge.plex(), labelMedium = t.labelMedium.plex(), labelSmall = t.labelSmall.plex(),
    )
}

@Composable
fun TerryTvTheme(content: @Composable () -> Unit) {
    M3Theme(
        colorScheme = m3Dark(
            primary = TT.Accent,
            background = TT.Bg,
            surface = TT.Header,
            onSurface = TT.Text,
            onBackground = TT.Text,
        ),
        typography = m3Typography(),
    ) {
        TvTheme(
            colorScheme = tvDark(
                primary = TT.Accent,
                background = TT.Bg,
                surface = TT.Header,
                onSurface = TT.Text,
                onBackground = TT.Text,
            ),
            typography = tvTypography(),
            content = content,
        )
    }
}
