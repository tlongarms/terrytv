package uk.terry.terrytv.pc

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import uk.terry.terrytv.data.ServerConfig
import uk.terry.terrytv.ui.TT
import uk.terry.terrytv.ui.VodKind

val SHORTCUTS = listOf(
    "Double-click, F or F11" to "Full screen on or off",
    "Space" to "Pause and play",
    "Left / Right" to "Back 10 seconds / forward 30 seconds",
    "Up / Down" to "Next or previous channel (volume in a film)",
    "Mouse wheel, + and -" to "Volume over the picture",
    "M" to "Mute",
    "L" to "Channel list while watching",
    "Backspace" to "Back to the last channel",
    "0 to 9" to "Go to a channel number",
    "Esc" to "Leave full screen, then stop watching",
)

@Composable
private fun Section(title: String, help: String? = null, content: @Composable () -> Unit) =
    Column(Modifier.widthIn(max = 760.dp).padding(bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Label(title, Color.White, 17.sp, FontWeight.Bold)
        if (help != null) Label(help, TT.Muted, 12.sp, lines = 3)
        content()
    }

@Composable
private fun Setting(name: String, value: String, onClick: () -> Unit) = Tile(onClick, Modifier.fillMaxWidth(), color = TT.Card) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)) {
        Label(name, modifier = Modifier.weight(1f))
        Label(value, TT.Accent, weight = FontWeight.SemiBold)
    }
}

@Composable
private fun CategoryRow(name: String, count: Int, shown: Boolean, onToggle: () -> Unit, onMove: (Int) -> Unit) =
    Tile(onToggle, Modifier.widthIn(max = 760.dp).fillMaxWidth(), color = TT.Card) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Label(if (shown) "✓" else "–", if (shown) TT.Accent else TT.Dim, 16.sp, modifier = Modifier.width(24.dp))
            Label(name, if (shown) TT.Text else TT.Dim, modifier = Modifier.weight(1f))
            Label("$count", TT.Dim, 11.sp)
            Btn("▲", { onMove(-1) })
            Btn("▼", { onMove(1) })
        }
    }

@Composable
fun SettingsScreen(app: PcApp) {
    val vm = app.vm
    val saved by vm.homeConfig.collectAsState()
    val awayLogin by vm.awayConfig.collectAsState()
    val isAway by vm.isAway.collectAsState()
    val refreshing by vm.refreshing.collectAsState()
    val vodRefreshing by vm.vodRefreshing.collectAsState()
    val error by vm.lastError.collectAsState()
    val key by vm.dvrKey.collectAsState()
    val startOnLast by vm.startOnLast.collectAsState()
    val c24 by vm.clock24.collectAsState()
    val accent by vm.accentName.collectAsState()
    val cols by vm.posterCols.collectAsState()
    val categories by vm.allCategories.collectAsState()
    val hidden by vm.hiddenCategories.collectAsState()
    val vodHidden by vm.vodHidden.collectAsState()
    val vodOrder by vm.vodOrder.collectAsState()
    val vodData by vm.vodData.collectAsState()
    val scope = rememberCoroutineScope()
    var server by remember(saved) { mutableStateOf(saved?.server ?: "http://192.168.1.3:9191") }
    var user by remember(saved) { mutableStateOf(saved?.user ?: "") }
    var pass by remember(saved) { mutableStateOf(saved?.pass ?: "") }
    var status by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var awayStatus by remember { mutableStateOf<String?>(null) }
    var awayBusy by remember { mutableStateOf(false) }
    var clear by remember { mutableStateOf<Pair<String, String>?>(null) }
    fun save() {
        if (busy) return
        busy = true
        status = "Testing connection…"
        scope.launch { status = vm.testAndSave(ServerConfig(server, user, pass)).message; busy = false }
    }

    val state = rememberLazyListState()
    Box(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        LazyColumn(Modifier.fillMaxSize(), state, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            item {
                Section("Server", "Your Dispatcharr address, and the same username and XC password as your TVs.") {
                    TextBox(server, { server = it }, "Server address", Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        TextBox(user, { user = it }, "Username", Modifier.weight(1f))
                        TextBox(pass, { pass = it }, "XC password", Modifier.weight(1f), password = true, onEnter = ::save)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Btn("Test and save", ::save, primary = true)
                        if (saved != null) Btn("Refresh channels, guide, films and series", { vm.refreshNow() })
                        val line = status ?: if (refreshing || vodRefreshing) "Updating…" else error?.let { "Last refresh failed: $it" }
                        if (line != null) Label(line, TT.Soft, 12.sp, lines = 2)
                    }
                }
            }
            item {
                Section(
                    "Away from home",
                    "Your TV provider's address and login, the same ones Dispatcharr uses. When home can't be reached, TerryTV goes straight to the provider, " +
                        "and back again when it can. You see the provider's own channels, films and series, without recordings.",
                ) {
                    var awayServer by remember(awayLogin) { mutableStateOf(awayLogin?.server ?: "") }
                    var awayUser by remember(awayLogin) { mutableStateOf(awayLogin?.user ?: "") }
                    var awayPass by remember(awayLogin) { mutableStateOf(awayLogin?.pass ?: "") }
                    fun saveAway() {
                        val cfg = ServerConfig(awayServer, awayUser, awayPass)
                        if (awayBusy || !cfg.isComplete) return
                        awayBusy = true
                        awayStatus = "Testing connection…"
                        scope.launch { awayStatus = vm.testAndSaveAway(cfg).message; awayBusy = false }
                    }
                    TextBox(awayServer, { awayServer = it }, "Provider address", Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        TextBox(awayUser, { awayUser = it }, "Provider username", Modifier.weight(1f))
                        TextBox(awayPass, { awayPass = it }, "Provider password", Modifier.weight(1f), password = true, onEnter = ::saveAway)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Btn("Test and save", ::saveAway)
                        if (awayLogin != null) Btn("Remove", { awayStatus = "Removed"; vm.removeAway() })
                        val line = awayStatus ?: if (isAway) "In use now" else if (awayLogin != null) "Ready" else null
                        if (line != null) Label(line, TT.Soft, 12.sp, lines = 2)
                    }
                }
            }
            if (saved != null) item {
                Section("Recordings", if (key.isNotBlank()) "Connected to Dispatcharr." else "Sign in once with your Dispatcharr web login (the one for the Dispatcharr page). TerryTV keeps only a key, never the password.") {
                    var dvrUser by remember { mutableStateOf("") }
                    var dvrPass by remember { mutableStateOf("") }
                    var dvrStatus by remember { mutableStateOf<String?>(null) }
                    fun connect() {
                        if (dvrUser.isBlank() || dvrPass.isBlank()) return
                        dvrStatus = "Connecting…"
                        vm.connectDvr(dvrUser, dvrPass) { dvrPass = ""; dvrStatus = it ?: "Connected" }
                    }
                    if (key.isNotBlank()) Btn("Disconnect recordings", { vm.disconnectDvr() }) else {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            TextBox(dvrUser, { dvrUser = it }, "Dispatcharr username", Modifier.weight(1f))
                            TextBox(dvrPass, { dvrPass = it }, "Dispatcharr password", Modifier.weight(1f), password = true, onEnter = ::connect)
                            Btn("Connect", ::connect)
                        }
                    }
                    dvrStatus?.let { Label(it, TT.Soft, 12.sp, lines = 2) }
                }
            }
            item {
                Section("Display") {
                    Setting("Start on the last channel", if (startOnLast) "On" else "Off") { vm.setStartOnLast(!startOnLast) }
                    Setting("Clock", if (c24) "24 hour" else "12 hour") { vm.setClock24(!c24) }
                    Setting("Highlight colour", accent) { vm.cycleAccent() }
                    Setting("Posters per row", "$cols") { vm.cyclePosterCols() }
                }
            }
            item {
                Section("Mouse and keyboard") {
                    SHORTCUTS.forEach { (k, what) ->
                        Row { Label(k, TT.Text, weight = FontWeight.SemiBold, modifier = Modifier.width(220.dp)); Label(what, TT.Soft) }
                    }
                }
            }
            if (categories.isNotEmpty()) item { Section("Channel groups", "Click to show or hide on this PC only.") {} }
            items(categories, key = { "live:${it.id}" }) { c ->
                CategoryRow(c.name, c.count, c.id !in hidden, { vm.toggleCategoryHidden(c.id) }) { vm.moveCategory(c.id, it) }
            }
            VodKind.entries.forEach { kind ->
                val list = if (vodData == null) emptyList() else vodOrder.let { vm.vodCategoriesForSettings(kind) }
                if (list.isNotEmpty()) item { Section("${kind.name} categories", "Click to show or hide.") {} }
                items(list, key = { "${kind.name}:${it.id}" }) { c ->
                    CategoryRow(c.name, c.count, "${kind.name}:${c.id}" !in vodHidden, { vm.toggleVodHidden(kind, c.id) }) { vm.moveVodCategory(kind, c.id, it) }
                }
            }
            item {
                Section("Clear", "Each asks first.") {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        listOf("history" to "watch history", "continue" to "Continue watching", "watched" to "watched marks").forEach { c ->
                            Btn("Clear ${c.second}", { clear = c })
                        }
                    }
                    Label("TerryTV for PC ${vm.versionName}", TT.Dim, 12.sp)
                }
            }
        }
        Bar(state)
    }
    clear?.let { (what, name) -> Ask("Clear $name on this PC?", null, { clear = null }, listOf("Clear" to { vm.clearVod(what) })) }
}
