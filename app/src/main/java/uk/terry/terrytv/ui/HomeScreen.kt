@file:OptIn(ExperimentalTvMaterial3Api::class)

package uk.terry.terrytv.ui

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
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Text
import kotlinx.coroutines.delay
import uk.terry.terrytv.data.Channel

@Composable
fun HomeScreen(vm: AppViewModel) {
    val categories by vm.categories.collectAsState()
    val selected by vm.selectedCategory.collectAsState()
    val channels by vm.channelsInCategory.collectAsState()
    val refreshing by vm.refreshing.collectAsState()
    val lastRefresh by vm.lastRefreshAt.collectAsState()
    val error by vm.lastError.collectAsState()
    val hasData by vm.hasData.collectAsState()
    val playing by vm.playing.collectAsState()

    var focused by remember { mutableStateOf<Channel?>(null) }
    val listFocus = remember { FocusRequester() }

    Column(Modifier.fillMaxSize().background(TT.Bg)) {
        // Header
        Row(
            Modifier.fillMaxWidth().height(56.dp).background(TT.Header).padding(horizontal = 28.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Logo()
            Spacer(Modifier.width(28.dp))
            Text("Channels", color = TT.Accent, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            Spacer(Modifier.width(20.dp))
            TvTile(onClick = { vm.openSettings() }) {
                Text("Settings", color = TT.Soft, fontSize = 15.sp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
            }
            Spacer(Modifier.weight(1f))
            RefreshStatus(refreshing, lastRefresh, error)
            Spacer(Modifier.width(24.dp))
            Clock()
        }

        if (!hasData) {
            // Only the very first launch waits for a download (spec A1).
            val msg = when {
                refreshing -> "Loading channels from Dispatcharr…"
                error != null -> "Could not load channels: $error"
                else -> "No channels yet"
            }
            CenterMessage(msg, Modifier.weight(1f).fillMaxWidth())
        } else {
            Row(Modifier.weight(1f).fillMaxWidth()) {
                // Category rail (spec H1): focusing a category shows its channels.
                LazyColumn(
                    Modifier.width(220.dp).fillMaxHeight().background(TT.Rail).padding(vertical = 12.dp),
                ) {
                    items(categories, key = { it.id }) { cat ->
                        val isSel = cat.id == selected
                        TvTile(
                            onClick = { vm.selectCategory(cat.id); runCatching { listFocus.requestFocus() } },
                            selected = isSel,
                            radius = 0.dp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .onFocusChanged { if (it.isFocused) vm.selectCategory(cat.id) },
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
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

                // Channel table
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    Row(
                        Modifier.fillMaxWidth().height(36.dp).padding(horizontal = 20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("CH", color = TT.Muted, fontSize = 12.sp, modifier = Modifier.width(70.dp))
                        Text("CHANNEL", color = TT.Muted, fontSize = 12.sp, modifier = Modifier.width(260.dp))
                        Text("NOW", color = TT.Muted, fontSize = 12.sp)
                    }
                    LazyColumn(Modifier.fillMaxSize()) {
                        items(channels, key = { it.id }) { ch ->
                            val first = ch.id == channels.firstOrNull()?.id
                            TvTile(
                                onClick = { vm.play(ch) },
                                radius = 0.dp,
                                selected = ch.id == playing?.id,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(if (first) Modifier.focusRequester(listFocus) else Modifier)
                                    .onFocusChanged { if (it.isFocused) focused = ch },
                            ) {
                                Row(
                                    Modifier.fillMaxWidth().height(54.dp).padding(horizontal = 20.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text("${ch.num}", color = TT.Soft, fontFamily = Mono, fontSize = 15.sp, modifier = Modifier.width(70.dp))
                                    Text(
                                        ch.name,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 15.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.width(260.dp).padding(end = 12.dp),
                                    )
                                    // Guide data arrives in M2; until then rows show the empty state from the design.
                                    Text("No guide data", color = TT.Dim, fontStyle = FontStyle.Italic, fontSize = 15.sp)
                                }
                            }
                        }
                    }
                }

                // Info panel for the focused channel
                Column(
                    Modifier.width(404.dp).fillMaxHeight().padding(horizontal = 24.dp, vertical = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Box(
                        Modifier.size(356.dp, 200.dp).background(TT.Preview),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("PREVIEW COMES IN M2", color = TT.Dim, fontSize = 13.sp, letterSpacing = 2.sp)
                    }
                    val f = focused
                    if (f != null) {
                        Text(
                            "${f.num}  ${f.name.uppercase()}",
                            color = TT.Accent,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(f.name, fontSize = 24.sp, fontWeight = FontWeight.SemiBold, color = TT.Text)
                        Text("OK to watch", color = TT.Muted, fontSize = 14.sp)
                    }
                }
            }
        }

        KeyHints("OK" to "Watch", "0-9" to "Jump to channel", "Left" to "Categories")
    }

    // Put focus on the channel list when Home opens or the list first appears.
    // Keyed on hasData only: re-focusing when the category changes would pull focus out of the rail.
    LaunchedEffect(hasData) {
        if (hasData) {
            delay(150) // let the lazy list compose its first row
            runCatching { listFocus.requestFocus() }
        }
    }
}
