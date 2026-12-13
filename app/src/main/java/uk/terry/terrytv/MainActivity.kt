package uk.terry.terrytv

import android.os.Bundle
import android.view.KeyEvent as AndroidKeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import kotlinx.coroutines.delay
import uk.terry.terrytv.ui.AppViewModel
import uk.terry.terrytv.ui.GuideScreen
import uk.terry.terrytv.ui.HomeScreen
import uk.terry.terrytv.ui.RecordingsScreen
import uk.terry.terrytv.ui.hhmm
import uk.terry.terrytv.ui.Mono
import uk.terry.terrytv.ui.PlayerScreen
import uk.terry.terrytv.ui.Screen
import uk.terry.terrytv.ui.SettingsScreen
import uk.terry.terrytv.ui.TT
import uk.terry.terrytv.ui.TerryTvTheme
import uk.terry.terrytv.ui.VodDetailScreen
import uk.terry.terrytv.ui.VodKind
import uk.terry.terrytv.ui.VodPlayerScreen
import uk.terry.terrytv.ui.VodScreen

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            TerryTvTheme { TerryTvApp(vm) }
        }
    }
}

@Composable
fun TerryTvApp(vm: AppViewModel) {
    val screen by vm.screen.collectAsState()
    val toast by vm.toast.collectAsState()
    val reminder by vm.dueReminder.collectAsState()
    val update by vm.updateOffer.collectAsState()
    val updateStatus by vm.updateStatus.collectAsState()
    // The update offer shows on Home and Settings only, never over something being watched (v0.5).
    val showUpdate = update != null && (screen == Screen.Home || screen == Screen.Settings)
    // What's new after an update (v0.5.1): once, on Home, until OK or Back.
    val whatsNew by vm.whatsNew.collectAsState()
    val showWhatsNew = whatsNew != null && (screen == Screen.Home || screen == Screen.Settings) && !showUpdate
    // v0.5.3: hold Back anywhere to go straight Home.
    var backHeld by remember { mutableStateOf(false) }

    // FB6: each time TerryTV comes back to the screen, check for updates (at most hourly) and check in.
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_START) vm.onAppResumed()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Number entry (spec P3): digits anywhere except Settings, commit after 2 s or on OK.
    var digits by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf<String?>(null) }

    fun commit() {
        val n = digits.toIntOrNull()
        digits = ""
        if (n == null) return
        val ch = vm.channelByNumber(n)
        if (ch != null) vm.play(ch) else notice = "No channel $n"
    }

    LaunchedEffect(digits) {
        if (digits.isNotEmpty()) {
            delay(2_000)
            commit()
        }
    }
    LaunchedEffect(notice) {
        if (notice != null) {
            delay(2_000)
            notice = null
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(TT.Bg)
            .onPreviewKeyEvent { ev ->
                vm.touch() // v0.5.4: for "Are you still watching?"
                if (ev.nativeKeyEvent.keyCode == AndroidKeyEvent.KEYCODE_BACK) {
                    if (ev.type == KeyEventType.KeyDown && ev.nativeKeyEvent.repeatCount > 0) {
                        if (!backHeld && screen != Screen.Home) {
                            backHeld = true
                            vm.goHome()
                        }
                        return@onPreviewKeyEvent backHeld
                    }
                    if (ev.type == KeyEventType.KeyUp && backHeld) {
                        backHeld = false
                        return@onPreviewKeyEvent true // the long press already acted; do not also go back
                    }
                }
                if (showWhatsNew) {
                    if (ev.type == KeyEventType.KeyDown) {
                        when (ev.nativeKeyEvent.keyCode) {
                            AndroidKeyEvent.KEYCODE_DPAD_CENTER, AndroidKeyEvent.KEYCODE_ENTER, AndroidKeyEvent.KEYCODE_BACK -> vm.dismissWhatsNew()
                        }
                    }
                    return@onPreviewKeyEvent true // the panel holds the remote until it is closed
                }
                if (showUpdate && ev.type == KeyEventType.KeyDown) {
                    when (ev.nativeKeyEvent.keyCode) {
                        AndroidKeyEvent.KEYCODE_DPAD_CENTER, AndroidKeyEvent.KEYCODE_ENTER -> { vm.installUpdate(); return@onPreviewKeyEvent true }
                        AndroidKeyEvent.KEYCODE_BACK -> { vm.dismissUpdate(); return@onPreviewKeyEvent true }
                    }
                }
                if (screen == Screen.Settings || ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val code = ev.nativeKeyEvent.keyCode
                // Channel numbers only on the live TV screens; Films and Series keep digits for search (v0.4).
                val numbersOn = screen == Screen.Home || screen == Screen.Guide || screen == Screen.Player
                val digit = if (!numbersOn) null else when (code) {
                    in AndroidKeyEvent.KEYCODE_0..AndroidKeyEvent.KEYCODE_9 -> code - AndroidKeyEvent.KEYCODE_0
                    in AndroidKeyEvent.KEYCODE_NUMPAD_0..AndroidKeyEvent.KEYCODE_NUMPAD_9 -> code - AndroidKeyEvent.KEYCODE_NUMPAD_0
                    else -> null
                }
                when {
                    // A reminder banner is showing: OK watches it, Back dismisses (spec G3).
                    reminder != null && (code == AndroidKeyEvent.KEYCODE_DPAD_CENTER || code == AndroidKeyEvent.KEYCODE_ENTER) -> {
                        vm.watchReminder()
                        true
                    }
                    reminder != null && code == AndroidKeyEvent.KEYCODE_BACK -> {
                        vm.dismissReminder()
                        true
                    }
                    screen == Screen.Home && code == AndroidKeyEvent.KEYCODE_MENU -> {
                        vm.openGuide()
                        true
                    }
                    digit != null -> {
                        if (digits.length < 4) digits += digit
                        true
                    }
                    digits.isNotEmpty() && (code == AndroidKeyEvent.KEYCODE_DPAD_CENTER || code == AndroidKeyEvent.KEYCODE_ENTER) -> {
                        commit()
                        true
                    }
                    else -> false
                }
            },
    ) {
        when (screen) {
            Screen.Loading -> Unit
            Screen.Settings -> SettingsScreen(vm)
            Screen.Home -> HomeScreen(vm)
            Screen.Guide -> GuideScreen(vm)
            Screen.Player -> PlayerScreen(vm)
            Screen.Films -> VodScreen(vm, VodKind.Films)
            Screen.Series -> VodScreen(vm, VodKind.Series)
            Screen.VodDetail -> VodDetailScreen(vm)
            Screen.VodPlayer -> VodPlayerScreen(vm)
            Screen.Recordings -> RecordingsScreen(vm)
        }

        toast?.let { msg ->
            Text(
                msg,
                fontSize = 18.sp,
                color = TT.Text,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 72.dp)
                    .background(TT.Overlay, RoundedCornerShape(10.dp))
                    .padding(horizontal = 24.dp, vertical = 12.dp),
            )
        }

        if (showWhatsNew) {
            Box(Modifier.fillMaxSize().background(Color(0xB3070B16)), contentAlignment = Alignment.Center) {
                Column(
                    Modifier
                        .widthIn(max = 620.dp)
                        .background(TT.Card, RoundedCornerShape(16.dp))
                        .padding(horizontal = 32.dp, vertical = 26.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    whatsNew.orEmpty().forEachIndexed { i, (version, lines) ->
                        Text(
                            if (i == 0) "TerryTV has been updated to $version" else "Also in $version",
                            fontSize = if (i == 0) 22.sp else 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (i == 0) TT.Text else TT.Soft,
                        )
                        if (i == 0) Text("What's new", fontSize = 13.sp, color = TT.Accent, fontWeight = FontWeight.SemiBold)
                        lines.forEach { line ->
                            Row {
                                Text("•  ", fontSize = 14.sp, color = TT.Accent)
                                Text(line, fontSize = 14.sp, color = TT.Text, lineHeight = 20.sp)
                            }
                        }
                    }
                    Text("OK  Got it", fontSize = 13.sp, color = TT.Muted, modifier = Modifier.padding(top = 6.dp))
                }
            }
        }

        if (showUpdate) {
            update?.let { u ->
                Text(
                    "TerryTV ${u.versionName} is available" + (u.notes?.let { ": $it" } ?: "") + "     OK  Install     Back  Later",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TT.Text,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 36.dp)
                        .background(TT.CardFocus, RoundedCornerShape(12.dp))
                        .padding(horizontal = 24.dp, vertical = 14.dp),
                )
            }
        }
        updateStatus?.takeIf { it.startsWith("Downloading") || it.startsWith("Installing") }?.let { st ->
            Text(
                st,
                fontSize = 13.sp,
                color = TT.Text,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 28.dp, bottom = 20.dp)
                    .background(TT.Overlay, RoundedCornerShape(8.dp))
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            )
        }

        reminder?.let { r ->
            Text(
                "Starting now: ${r.title} on ${r.channelName} (${hhmm(r.start)})   OK to watch   Back to dismiss",
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = TT.Text,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 36.dp)
                    .background(TT.CardFocus, RoundedCornerShape(12.dp))
                    .padding(horizontal = 24.dp, vertical = 14.dp),
            )
        }

        val shown = when {
            digits.isNotEmpty() -> digits + "_"
            notice != null -> notice
            else -> null
        }
        if (shown != null) {
            Text(
                shown,
                fontFamily = Mono,
                fontSize = if (digits.isNotEmpty()) 40.sp else 22.sp,
                fontWeight = FontWeight.SemiBold,
                color = TT.Text,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(32.dp)
                    .background(TT.Overlay, RoundedCornerShape(10.dp))
                    .padding(horizontal = 20.dp, vertical = 10.dp),
            )
        }
    }
}
