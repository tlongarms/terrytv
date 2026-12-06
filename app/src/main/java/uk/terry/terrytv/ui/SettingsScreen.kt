@file:OptIn(ExperimentalTvMaterial3Api::class)

package uk.terry.terrytv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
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

/** Settings > Server (spec S1, S2). Only the Dispatcharr connection; the provider is never configured here. */
@Composable
fun SettingsScreen(vm: AppViewModel) {
    val saved by vm.config.collectAsState()
    val refreshing by vm.refreshing.collectAsState()
    val lastRefresh by vm.lastRefreshAt.collectAsState()
    val error by vm.lastError.collectAsState()
    val scope = rememberCoroutineScope()

    var server by remember { mutableStateOf(saved?.server ?: "http://192.168.1.3:9191") }
    var user by remember { mutableStateOf(saved?.user ?: "") }
    var pass by remember { mutableStateOf(saved?.pass ?: "") }
    var status by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    BackHandler(enabled = saved != null) { vm.goHome() }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = TT.Text,
        unfocusedTextColor = TT.Text,
        focusedBorderColor = TT.Accent,
        unfocusedBorderColor = TT.Track,
        focusedLabelColor = TT.Accent,
        unfocusedLabelColor = TT.Muted,
        cursorColor = TT.Accent,
        focusedContainerColor = TT.Raised,
        unfocusedContainerColor = TT.Header,
    )

    Column(Modifier.fillMaxSize().background(TT.Bg)) {
        Row(
            Modifier.fillMaxWidth().height(56.dp).background(TT.Header).padding(horizontal = 28.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Logo()
            Spacer(Modifier.width(28.dp))
            Text("Settings", color = TT.Accent, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            Spacer(Modifier.weight(1f))
            Clock()
        }

        Column(
            Modifier.padding(horizontal = 48.dp, vertical = 36.dp).widthIn(max = 760.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Text("Server", fontSize = 26.sp, fontWeight = FontWeight.SemiBold, color = TT.Text)
            Text(
                "Your Dispatcharr server and a Dispatcharr user with an XC password. " +
                    "The provider is managed in Dispatcharr, so this never changes when the provider moves.",
                fontSize = 15.sp,
                color = TT.Muted,
            )
            OutlinedTextField(
                value = server,
                onValueChange = { server = it },
                label = { M3Text("Server address") },
                singleLine = true,
                colors = fieldColors,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                OutlinedTextField(
                    value = user,
                    onValueChange = { user = it },
                    label = { M3Text("Username") },
                    singleLine = true,
                    colors = fieldColors,
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = pass,
                    onValueChange = { pass = it },
                    label = { M3Text("XC password") },
                    singleLine = true,
                    colors = fieldColors,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.weight(1f),
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TvTile(
                    onClick = {
                        if (!busy) {
                            busy = true
                            status = "Testing connection…"
                            scope.launch {
                                val result = vm.testAndSave(ServerConfig(server, user, pass))
                                status = result.message
                                busy = false
                            }
                        }
                    },
                    selected = true,
                    radius = 8.dp,
                ) {
                    Text("Test and save", fontWeight = FontWeight.SemiBold, fontSize = 15.sp, modifier = Modifier.padding(horizontal = 22.dp, vertical = 12.dp))
                }
                if (saved != null) {
                    TvTile(onClick = { vm.refreshNow() }, selected = true, radius = 8.dp) {
                        Text("Refresh channels and guide", fontWeight = FontWeight.SemiBold, fontSize = 15.sp, modifier = Modifier.padding(horizontal = 22.dp, vertical = 12.dp))
                    }
                }
            }

            val line = when {
                status != null -> status!!
                refreshing -> "Updating channels and guide in the background…"
                error != null -> "Last refresh failed: $error"
                lastRefresh != null -> "Connected"
                else -> null
            }
            if (line != null) Text(line, fontSize = 15.sp, color = TT.Soft)
        }
    }
}
