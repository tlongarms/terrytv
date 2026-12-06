package uk.terry.terrytv.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.MaterialTheme as M3Theme
import androidx.compose.material3.darkColorScheme as m3Dark
import androidx.tv.material3.MaterialTheme as TvTheme
import androidx.tv.material3.darkColorScheme as tvDark

/** TerryTV colours, taken from the logo: navy ground, bright blue accent. */
object TT {
    val Bg = Color(0xFF0A0F1C)
    val Header = Color(0xFF101A2E)
    val Rail = Color(0xFF0D1424)
    val Raised = Color(0xFF18243C)
    val Focus = Color(0xFF12355C)
    val Line = Color(0xFF1C2840)
    val Track = Color(0xFF24324D)
    val Preview = Color(0xFF131D33)
    val Accent = Color(0xFF1E9BFF)
    val Text = Color(0xFFE6E6E9)
    val Soft = Color(0xFFB3BCCF)
    val Muted = Color(0xFF9AA4BA)
    val Dim = Color(0xFF7A86A0)
    val Overlay = Color(0xF00A0F1C)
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
    ) {
        TvTheme(
            colorScheme = tvDark(
                primary = TT.Accent,
                background = TT.Bg,
                surface = TT.Header,
                onSurface = TT.Text,
                onBackground = TT.Text,
            ),
            content = content,
        )
    }
}
