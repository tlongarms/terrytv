@file:OptIn(ExperimentalTvMaterial3Api::class)

package uk.terry.terrytv.ui

import android.view.KeyEvent as AndroidKeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Text
import kotlinx.coroutines.launch
import uk.terry.terrytv.data.ServerConfig
import androidx.compose.material3.Text as M3Text

/** Settings: Server (S1, S2), Playback (S4), Categories (S3 hide and reorder, display only). */
@Composable
fun SettingsScreen(vm: AppViewModel) {
    val saved by vm.homeConfig.collectAsState()
    val refreshing by vm.refreshing.collectAsState()
    val vodRefreshing by vm.vodRefreshing.collectAsState()
    val lastRefresh by vm.lastRefreshAt.collectAsState()
    val error by vm.lastError.collectAsState()
    val startOnLast by vm.startOnLast.collectAsState()
    val allCategories by vm.allCategories.collectAsState()
    val hidden by vm.hiddenCategories.collectAsState()
    val scope = rememberCoroutineScope()

    var server by remember { mutableStateOf(saved?.server ?: "http://192.168.1.3:9191") }
    var user by remember { mutableStateOf(saved?.user ?: "") }
    var pass by remember { mutableStateOf(saved?.pass ?: "") }
    var status by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var movingCat by remember { mutableStateOf<String?>(null) }

    BackHandler(enabled = saved != null) {
        if (movingCat != null) movingCat = null else vm.goHome()
    }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = TT.Text,
        unfocusedTextColor = TT.Text,
        focusedBorderColor = TT.Accent,
        unfocusedBorderColor = TT.Track,
        focusedLabelColor = TT.Accent,
        unfocusedLabelColor = TT.Muted,
        cursorColor = TT.Accent,
        focusedContainerColor = TT.CardFocus,
        unfocusedContainerColor = TT.Card,
    )

    var confirmClear by remember { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxSize().background(TT.Bg)) {
        AppHeader(vm, Tab.Settings)

        LazyColumn(
            Modifier.fillMaxSize().padding(horizontal = 40.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item { SectionTitle(
                "Server",
                if (vm.dvrAvailable) "Your Dispatcharr server and a Dispatcharr user with an XC password. The provider is managed in Dispatcharr."
                else "The TV provider's address and login. These are normally filled in for you.",
            ) }
            item {
                TvTextField(
                    value = server,
                    onValueChange = { server = it },
                    label = "Server address",
                    keyboardType = KeyboardType.Uri,
                    modifier = Modifier.widthIn(max = 640.dp).fillMaxWidth(),
                )
            }
            item {
                Row(Modifier.widthIn(max = 640.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    TvTextField(
                        value = user,
                        onValueChange = { user = it },
                        label = "Username",
                        modifier = Modifier.weight(1f),
                    )
                    TvTextField(
                        value = pass,
                        onValueChange = { pass = it },
                        label = "XC password",
                        password = true,
                        keyboardType = KeyboardType.Password,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    TvTile(
                        onClick = {
                            if (!busy) {
                                busy = true
                                status = "Testing connection…"
                                scope.launch {
                                    status = vm.testAndSave(ServerConfig(server, user, pass)).message
                                    busy = false
                                }
                            }
                        },
                        selected = true,
                        selectedColor = Color.White,
                        radius = 8.dp,
                    ) {
                        Text("Test and save", color = TT.Bg, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 18.dp, vertical = 9.dp))
                    }
                    if (saved != null) {
                        TvTile(onClick = { vm.refreshNow() }, selected = true, selectedColor = TT.Card, radius = 8.dp) {
                            Text("Refresh channels, guide, films and series", fontWeight = FontWeight.SemiBold, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 18.dp, vertical = 9.dp))
                        }
                    }
                    val line = when {
                        status != null -> status!!
                        refreshing || vodRefreshing -> "Updating in the background…"
                        error != null -> "Last refresh failed: $error"
                        lastRefresh != null -> "Connected"
                        else -> null
                    }
                    if (line != null) Text(line, fontSize = 12.sp, color = TT.Soft, modifier = Modifier.padding(start = 6.dp))
                }
            }

            // v0.8: the provider's own login, for when home can't be reached.
            if (vm.awaySupported) item { AwaySettings(vm) }

            item { SectionTitle("Playback", null) }
            item {
                TvTile(onClick = { vm.setStartOnLast(!startOnLast) }, selected = true, selectedColor = TT.Card, radius = 8.dp, modifier = Modifier.widthIn(max = 640.dp).fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Start on last channel", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            Text("Open TerryTV straight into what you were watching", color = TT.Muted, fontSize = 11.sp)
                        }
                        Toggle(startOnLast)
                    }
                }
            }

            // v0.5.4: display choices.
            item {
                val c24 by vm.clock24.collectAsState()
                val accentName by vm.accentName.collectAsState()
                val cols by vm.posterCols.collectAsState()
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SettingRow("Clock", if (c24) "24 hour (21:30)" else "12 hour (9:30pm)") { vm.setClock24(!c24) }
                    SettingRow("Highlight colour", accentName, swatch = TT.Accent) { vm.cycleAccent() }
                    SettingRow("Posters per row in Films and Series", "$cols") { vm.cyclePosterCols() }
                }
            }

            // v0.5.4: what every button does, in one place.
            item { SectionTitle("Remote guide", "What each button on the Fire TV remote does in TerryTV.") }
            item {
                val rows = listOf(
                    "Home screen" to "OK watch  ·  Hold OK favourite  ·  ☰ guide  ·  Back leave TerryTV",
                    "Watching live TV" to "OK channel info (again for stream info)  ·  Up / Down channel list  ·  ☰ quality, smooth playback, volume boost, audio, subtitles  ·  Back last channel",
                    "Guide" to "OK watch now or set a reminder  ·  Up from the top row: categories  ·  Back to Home",
                    "Films and Series" to "OK open  ·  Hold OK more options  ·  ⏪ / ⏩ jump by letter  ·  Left categories",
                    "Watching a film or episode" to "OK pause / play  ·  Left / Right back 10 s / forward 30 s  ·  ⏪ back 10 s with subtitles  ·  ☰ audio and subtitles  ·  Back stop",
                    "Anywhere" to "Hold Back to go straight Home",
                )
                Column(Modifier.widthIn(max = 760.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    rows.forEach { (where, what) ->
                        Row {
                            Text(where, color = TT.Text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(170.dp))
                            Text(what, color = TT.Soft, fontSize = 12.sp, lineHeight = 17.sp)
                        }
                    }
                }
            }

            item { SectionTitle("Updates", "TerryTV checks for a new version once in a while and offers it on the Home screen. The first time, Fire TV asks to allow TerryTV to install apps.") }
            item {
                val updateStatus by vm.updateStatus.collectAsState()
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    TvTile(onClick = { vm.checkForUpdatesNow() }, selected = true, selectedColor = TT.Raised, radius = 8.dp) {
                        Text("Check for updates", color = TT.Text, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 18.dp, vertical = 9.dp))
                    }
                    TvTile(onClick = { vm.showWhatsNewNow() }, selected = true, selectedColor = TT.Raised, radius = 8.dp) {
                        Text("What's new", color = TT.Text, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 18.dp, vertical = 9.dp))
                    }
                    Text("Version ${vm.versionName}", fontSize = 12.sp, color = TT.Muted)
                    updateStatus?.let { Text(it, fontSize = 12.sp, color = TT.Soft) }
                }
            }
            // FB7: the name this TV uses in check-ins to Terry's sheet.
            item {
                val savedName by vm.deviceName.collectAsState()
                var name by remember(savedName) { mutableStateOf(savedName) }
                Row(Modifier.widthIn(max = 640.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    TvTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = "Name of this TV (for Terry's update list)",
                        modifier = Modifier.weight(1f),
                    )
                    TvTile(onClick = { vm.setDeviceName(name) }, selected = true, selectedColor = TT.Raised, radius = 8.dp) {
                        Text("Save", color = TT.Text, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 18.dp, vertical = 9.dp))
                    }
                }
            }

            // v0.7: recordings through Dispatcharr's DVR (Terry's build only).
            if (vm.dvrAvailable) item {
                val key by vm.dvrKey.collectAsState()
                var dvrUser by remember { mutableStateOf("") }
                var dvrPass by remember { mutableStateOf("") }
                var dvrStatus by remember { mutableStateOf<String?>(null) }
                var busy by remember { mutableStateOf(false) }
                Column(Modifier.widthIn(max = 640.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionTitle(
                        "Recordings",
                        if (key.isNotBlank()) "Connected to Dispatcharr. Record from the guide with ☰; recordings are under Recordings on Home."
                        else "Sign in once with your Dispatcharr web login (the one for the Dispatcharr page). TerryTV keeps only a key, never the password.",
                    )
                    if (key.isNotBlank()) {
                        TvTile(onClick = { vm.disconnectDvr() }, selected = true, selectedColor = TT.Raised, radius = 8.dp) {
                            Text("Disconnect recordings", color = TT.Text, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 18.dp, vertical = 9.dp))
                        }
                    } else {
                        TvTextField(
                            value = dvrUser, onValueChange = { dvrUser = it },
                            label = "Dispatcharr username",
                            modifier = Modifier.fillMaxWidth(),
                        )
                        TvTextField(
                            value = dvrPass, onValueChange = { dvrPass = it },
                            label = "Dispatcharr password", password = true,
                            keyboardType = KeyboardType.Password,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        TvTile(
                            onClick = {
                                if (!busy && dvrUser.isNotBlank() && dvrPass.isNotBlank()) {
                                    busy = true
                                    dvrStatus = "Connecting…"
                                    vm.connectDvr(dvrUser, dvrPass) { err ->
                                        busy = false
                                        dvrPass = ""
                                        dvrStatus = err ?: "Connected"
                                    }
                                }
                            },
                            selected = true, selectedColor = TT.Raised, radius = 8.dp,
                        ) {
                            Text("Connect recordings", color = TT.Text, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 18.dp, vertical = 9.dp))
                        }
                    }
                    dvrStatus?.let { Text(it, fontSize = 12.sp, color = TT.Soft) }
                }
            }

            item {
                SectionTitle(
                    "Categories",
                    "OK shows or hides a category on this TV only; other devices are not affected. " +
                        "Right starts moving a category, Up / Down places it, OK drops it. Channel numbers still work for hidden channels.",
                )
            }
            items(allCategories, key = { it.id }) { cat ->
                val isHidden = cat.id in hidden
                val isMoving = movingCat == cat.id
                TvTile(
                    onClick = { if (isMoving) movingCat = null else vm.toggleCategoryHidden(cat.id) },
                    selected = true,
                    selectedColor = if (isMoving) TT.CardFocus else TT.Card,
                    radius = 8.dp,
                    modifier = Modifier
                        .widthIn(max = 640.dp)
                        .fillMaxWidth()
                        .onPreviewKeyEvent { ev ->
                            if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            when (ev.nativeKeyEvent.keyCode) {
                                AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> { movingCat = if (isMoving) null else cat.id; true }
                                AndroidKeyEvent.KEYCODE_DPAD_UP -> if (isMoving) { vm.moveCategory(cat.id, -1); true } else false
                                AndroidKeyEvent.KEYCODE_DPAD_DOWN -> if (isMoving) { vm.moveCategory(cat.id, +1); true } else false
                                else -> false
                            }
                        },
                ) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            cat.name,
                            color = if (isHidden) TT.Dim else TT.Text,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp,
                            modifier = Modifier.weight(1f),
                        )
                        Text("${cat.count} channels", color = TT.Muted, fontSize = 11.sp)
                        Spacer(Modifier.width(14.dp))
                        when {
                            isMoving -> Text("MOVING", color = TT.Accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            else -> Toggle(!isHidden)
                        }
                    }
                }
            }
            // v0.5.4: Films and Series categories, hide and reorder like live TV.
            listOf(VodKind.Films, VodKind.Series).forEach { kind ->
                item {
                    SectionTitle(
                        "${kind.name} categories",
                        "OK shows or hides a category in ${kind.name}. Right starts moving it, Up / Down places it, OK drops it.",
                    )
                }
                item {
                    val hiddenSet by vm.vodHidden.collectAsState()
                    val order by vm.vodOrder.collectAsState()
                    val vodData by vm.vodData.collectAsState()
                    val list = remember(order, vodData) { vm.vodCategoriesForSettings(kind) }
                    var movingVod by remember { mutableStateOf<String?>(null) }
                    if (list.isEmpty()) Text("Nothing loaded yet", color = TT.Dim, fontSize = 12.sp)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        list.forEach { cat ->
                            val isHidden = "${kind.name}:${cat.id}" in hiddenSet
                            val isMoving = movingVod == cat.id
                            TvTile(
                                onClick = { if (isMoving) movingVod = null else vm.toggleVodHidden(kind, cat.id) },
                                selected = true,
                                selectedColor = if (isMoving) TT.CardFocus else TT.Card,
                                radius = 8.dp,
                                modifier = Modifier
                                    .widthIn(max = 640.dp)
                                    .fillMaxWidth()
                                    .onPreviewKeyEvent { ev ->
                                        if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                        when (ev.nativeKeyEvent.keyCode) {
                                            AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> { movingVod = if (isMoving) null else cat.id; true }
                                            AndroidKeyEvent.KEYCODE_DPAD_UP -> if (isMoving) { vm.moveVodCategory(kind, cat.id, -1); true } else false
                                            AndroidKeyEvent.KEYCODE_DPAD_DOWN -> if (isMoving) { vm.moveVodCategory(kind, cat.id, +1); true } else false
                                            else -> false
                                        }
                                    },
                            ) {
                                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(cat.name, color = if (isHidden) TT.Dim else TT.Text, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, modifier = Modifier.weight(1f))
                                    Text("${cat.count}", color = TT.Muted, fontSize = 11.sp)
                                    Spacer(Modifier.width(14.dp))
                                    if (isMoving) Text("MOVING", color = TT.Accent, fontSize = 11.sp, fontWeight = FontWeight.Bold) else Toggle(!isHidden)
                                }
                            }
                        }
                    }
                }
            }

            // v0.5.4: clear buttons, each asks first.
            item { SectionTitle("Clear", "Each asks before clearing. Films and series themselves are never removed.") }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    listOf("history" to "Clear watch history", "continue" to "Clear Continue watching", "watched" to "Clear watched marks").forEach { (what, label) ->
                        TvTile(onClick = { confirmClear = what }, selected = true, selectedColor = TT.Raised, radius = 8.dp) {
                            Text(label, color = TT.Text, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp))
                        }
                    }
                }
            }

            item { Spacer(Modifier.width(1.dp).padding(bottom = 24.dp)) }
        }
    }

    confirmClear?.let { what ->
        val (title, detail) = when (what) {
            "history" -> "Clear watch history?" to "The History lists in Films and Series will be emptied."
            "continue" -> "Clear Continue watching?" to "Your place in every part-watched film and episode will be forgotten."
            else -> "Clear watched marks?" to "All films and episodes will show as not watched."
        }
        ConfirmPanel(title, detail, "Clear", onConfirm = { vm.clearVod(what); confirmClear = null }, onCancel = { confirmClear = null })
    }
}

@Composable
private fun SettingRow(title: String, value: String, swatch: Color? = null, onClick: () -> Unit) {
    TvTile(onClick = onClick, selected = true, selectedColor = TT.Card, radius = 8.dp, modifier = Modifier.widthIn(max = 640.dp).fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, modifier = Modifier.weight(1f))
            if (swatch != null) {
                androidx.compose.foundation.layout.Box(Modifier.width(14.dp).height(14.dp).background(swatch, androidx.compose.foundation.shape.RoundedCornerShape(4.dp)))
                Spacer(Modifier.width(8.dp))
            }
            Text(value, color = TT.Accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.width(6.dp))
            Text("OK to change", color = TT.Dim, fontSize = 11.sp)
        }
    }
}

@Composable
private fun SectionTitle(title: String, help: String?) {
    Column(Modifier.padding(top = 14.dp, bottom = 2.dp).widthIn(max = 760.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(title, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White)
        if (help != null) Text(help, fontSize = 12.sp, color = TT.Muted, lineHeight = 17.sp)
    }
}

/** A small on/off pill. */
@Composable
private fun Toggle(on: Boolean) {
    Text(
        if (on) "ON" else "OFF",
        color = if (on) Color.White else TT.Dim,
        fontSize = 10.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier
            .background(if (on) TT.Accent else TT.Track, androidx.compose.foundation.shape.RoundedCornerShape(999.dp))
            .padding(horizontal = 10.dp, vertical = 3.dp),
    )
}

/** The TV provider's login, used by itself when the home server doesn't answer (v0.8). */
@Composable
private fun AwaySettings(vm: AppViewModel) {
    val away by vm.awayConfig.collectAsState()
    val using by vm.isAway.collectAsState()
    var server by remember(away) { mutableStateOf(away?.server ?: "") }
    var user by remember(away) { mutableStateOf(away?.user ?: "") }
    var pass by remember(away) { mutableStateOf(away?.pass ?: "") }
    var status by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Column(Modifier.widthIn(max = 640.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionTitle(
            "Away from home",
            "Your TV provider's address and login, the same ones Dispatcharr uses. When home can't be reached, TerryTV goes straight to the provider, " +
                "and back again when it can. You see the provider's own channels, films and series, without recordings.",
        )
        TvTextField(value = server, onValueChange = { server = it }, label = "Provider address", keyboardType = KeyboardType.Uri, modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            TvTextField(value = user, onValueChange = { user = it }, label = "Provider username", modifier = Modifier.weight(1f))
            TvTextField(value = pass, onValueChange = { pass = it }, label = "Provider password", password = true, keyboardType = KeyboardType.Password, modifier = Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            TvTile(
                onClick = {
                    val cfg = ServerConfig(server, user, pass)
                    if (!busy && cfg.isComplete) {
                        busy = true
                        status = "Testing connection…"
                        scope.launch {
                            status = vm.testAndSaveAway(cfg).message
                            busy = false
                        }
                    }
                },
                selected = true, selectedColor = TT.Raised, radius = 8.dp,
            ) {
                Text("Test and save", color = TT.Text, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 18.dp, vertical = 9.dp))
            }
            if (away != null) TvTile(onClick = { status = "Removed"; vm.removeAway() }, selected = true, selectedColor = TT.Card, radius = 8.dp) {
                Text("Remove", fontWeight = FontWeight.SemiBold, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 18.dp, vertical = 9.dp))
            }
            val line = status ?: when {
                using -> "In use now"
                away != null -> "Ready"
                else -> null
            }
            if (line != null) Text(line, fontSize = 12.sp, color = TT.Soft)
        }
    }
}
