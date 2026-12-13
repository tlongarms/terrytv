package uk.terry.terrytv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import kotlinx.coroutines.delay
import uk.terry.terrytv.data.DvrRecording

/**
 * Recordings tab (v0.7, Terry's build): everything Dispatcharr has recorded, is recording or will
 * record. OK plays (from the start, even while still recording); hold OK stops, cancels or deletes.
 */
@Composable
fun RecordingsScreen(vm: AppViewModel) {
    val key by vm.dvrKey.collectAsState()
    val recordings by vm.recordings.collectAsState()
    var action by remember { mutableStateOf<DvrRecording?>(null) }
    val firstFocus = remember { FocusRequester() }

    BackHandler { if (action != null) action = null else vm.goHome() }

    val now = recordings.filter { it.isRecording }
    val coming = recordings.filter { it.isScheduled }.sortedBy { it.start }
    val done = recordings.filter { it.isDone }
    val sections = listOf("Recording now" to now, "Recorded" to done, "Coming up" to coming).filter { it.second.isNotEmpty() }
    val first = sections.firstOrNull()?.second?.firstOrNull()

    Column(Modifier.fillMaxSize().background(TT.Bg)) {
        AppHeader(vm, Tab.Recordings)
        when {
            key.isBlank() -> Column(
                Modifier.fillMaxSize().padding(40.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text("Recordings aren't connected on this TV yet", color = TT.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text(
                    "Dispatcharr does the recording. Connect once in Settings with your Dispatcharr web login; TerryTV keeps only a key.",
                    color = TT.Soft, fontSize = 13.sp,
                )
                TvTile(
                    onClick = { vm.openSettings() },
                    selected = true, selectedColor = TT.Raised, radius = 8.dp,
                    modifier = Modifier.focusRequester(firstFocus),
                ) {
                    Text("Open Settings", color = TT.Text, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 18.dp, vertical = 9.dp))
                }
            }
            recordings.isEmpty() -> CenterMessage(
                "No recordings yet. In the guide, press ☰ on a programme and choose Record this, or Record every episode.",
                Modifier.fillMaxSize(),
            )
            else -> LazyColumn(
                Modifier.fillMaxSize().padding(horizontal = 40.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                sections.forEach { (title, list) ->
                    item(key = "h-$title") {
                        Text(
                            "$title  ·  ${list.size}",
                            color = TT.Soft, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(top = 12.dp, bottom = 2.dp),
                        )
                    }
                    items(list, key = { it.id }) { r ->
                        RecordingCard(
                            vm, r,
                            onClick = { vm.playRecording(r) },
                            onLongClick = { action = r },
                            modifier = Modifier.widthIn(max = 900.dp).then(if (r.id == first?.id) Modifier.focusRequester(firstFocus) else Modifier),
                        )
                    }
                }
                item(key = "hints") {
                    Text("OK  play     Hold OK  stop, cancel or delete", color = TT.Dim, fontSize = 11.sp, modifier = Modifier.padding(vertical = 12.dp))
                }
            }
        }
    }

    action?.let { r ->
        if (r.isRecording) {
            ConfirmPanel(
                title = "Stop recording ${r.title}?",
                detail = "What's been recorded so far is kept. To remove it, hold OK on it again afterwards.",
                confirmLabel = "Stop",
                onConfirm = { vm.stopRecording(r); action = null },
                onCancel = { action = null },
            )
        } else {
            ConfirmPanel(
                title = if (r.isScheduled) "Cancel the recording of ${r.title}?" else "Delete the recording of ${r.title}?",
                detail = if (r.isScheduled) null else "The recording is removed from Dispatcharr for good.",
                confirmLabel = if (r.isScheduled) "Cancel it" else "Delete",
                onConfirm = { vm.deleteRecording(r); action = null },
                onCancel = { action = null },
            )
        }
    }

    // Start on the first recording (or the Settings button), and keep the list fresh while open.
    LaunchedEffect(first?.id, key.isBlank()) {
        delay(150)
        runCatching { firstFocus.requestFocus() }
    }
    LaunchedEffect(Unit) {
        while (true) {
            vm.refreshRecordings()
            delay(20_000)
        }
    }
}
