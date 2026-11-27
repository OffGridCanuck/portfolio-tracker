package com.brightwick.portfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.brightwick.portfolio.data.AppViewModel

@Composable
fun SettingsScreen(vm: AppViewModel) {
    val s = vm.store
    var clientId by remember { mutableStateOf(s.snapClientId) }
    var consumerKey by remember { mutableStateOf(s.snapConsumerKey) }
    var userId by remember { mutableStateOf(s.snapUserId) }
    var userSecret by remember { mutableStateOf(s.snapUserSecret) }
    var provider by remember { mutableStateOf(s.provider) }
    var twelveKey by remember { mutableStateOf(s.twelveKey) }
    var showKeys by remember { mutableStateOf(false) }
    var advanced by remember { mutableStateOf(s.snapUserId.isNotBlank()) }
    var showDebug by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf(false) }
    val syncing by vm.syncing.collectAsState()
    val msg by vm.message.collectAsState()
    val lastSync by vm.lastSync.collectAsState()
    val debug by vm.debug.collectAsState()
    val uri = LocalUriHandler.current
    val mask = if (showKeys) VisualTransformation.None else PasswordVisualTransformation()

    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        T("Settings", 22.sp, weight = FontWeight.Bold)

        Card {
            T("Wealthsimple (via SnapTrade)", 15.sp, weight = FontWeight.SemiBold)
            T("Read-only. Create a free SnapTrade Personal account, connect Wealthsimple in its dashboard, then create a Personal API key and paste it here. Keys are stored only on this phone.", 13.sp, C.muted)
            TextButton(onClick = { uri.openUri("https://snaptrade.com/personal") }) { Text("Open snaptrade.com/personal") }
            OutlinedTextField(clientId, { clientId = it; saved = false }, Modifier.fillMaxWidth(), label = { Text("Client ID") }, singleLine = true, visualTransformation = mask)
            OutlinedTextField(consumerKey, { consumerKey = it; saved = false }, Modifier.fillMaxWidth(), label = { Text("Consumer key") }, singleLine = true,
                visualTransformation = mask, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { showKeys = !showKeys }) { Text(if (showKeys) "Hide keys" else "Show keys") }
                TextButton(onClick = { advanced = !advanced }) { Text(if (advanced) "Hide advanced" else "Advanced") }
            }
            if (advanced) {
                T("Only if SnapTrade gave you a user ID and user secret. Personal keys normally don't need them.", 12.sp, C.muted)
                OutlinedTextField(userId, { userId = it; saved = false }, Modifier.fillMaxWidth(), label = { Text("User ID (optional)") }, singleLine = true)
                OutlinedTextField(userSecret, { userSecret = it; saved = false }, Modifier.fillMaxWidth(), label = { Text("User secret (optional)") }, singleLine = true, visualTransformation = mask)
            }
        }

        Card {
            T("Live quotes", 15.sp, weight = FontWeight.SemiBold)
            Row(Modifier.fillMaxWidth().clickable { provider = "twelve"; saved = false }, verticalAlignment = Alignment.Top) {
                RadioButton(provider == "twelve", { provider = "twelve"; saved = false })
                Column(Modifier.padding(top = 12.dp)) {
                    T("Twelve Data", 14.sp, weight = FontWeight.SemiBold)
                    T("Official API. Free key: live U.S. stocks, currencies and crypto, 8 symbols a minute. TSX stocks need a paid plan.", 12.sp, C.muted)
                }
            }
            if (provider == "twelve") {
                OutlinedTextField(twelveKey, { twelveKey = it; saved = false }, Modifier.fillMaxWidth(), label = { Text("Twelve Data API key") },
                    singleLine = true, visualTransformation = mask)
                TextButton(onClick = { uri.openUri("https://twelvedata.com/register") }) { Text("Get a free key at twelvedata.com") }
                if (twelveKey.isBlank()) T("No key yet, so the app uses Yahoo Finance until you add one.", 12.sp, C.warn)
            }
            Row(Modifier.fillMaxWidth().clickable { provider = "yahoo"; saved = false }, verticalAlignment = Alignment.Top) {
                RadioButton(provider == "yahoo", { provider = "yahoo"; saved = false })
                Column(Modifier.padding(top = 12.dp)) {
                    T("Yahoo Finance (unofficial)", 14.sp, weight = FontWeight.SemiBold)
                    T("No key. Covers TSX and U.S., refreshes every 15 seconds. Not an official API: it can stop working without notice and its use is against Yahoo's terms.", 12.sp, C.muted)
                }
            }
            T("Now using: ${vm.provider.name}", 12.sp, C.textSoft)
        }

        Button(
            onClick = { vm.saveSettings(clientId, consumerKey, userId, userSecret, provider, twelveKey); saved = true },
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            colors = ButtonDefaults.buttonColors(containerColor = C.accentBg, contentColor = C.accentText),
        ) { Text(if (saved) "Saved ✓" else "Save") }

        OutlinedButton(onClick = { vm.syncBroker() }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = !syncing) {
            Text(if (syncing) "Syncing…" else "Sync Wealthsimple now", color = C.text)
        }
        T("Last sync: ${syncedLabel(lastSync)}", 12.sp, C.muted)
        msg?.let { Banner(it) }

        Card {
            Row(Modifier.fillMaxWidth().clickable { showDebug = !showDebug }, verticalAlignment = Alignment.CenterVertically) {
                T("Diagnostics", 15.sp, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                T(if (showDebug) "Hide" else "Show", 13.sp, C.accent)
            }
            T("Raw replies from SnapTrade's last sync. They contain your holdings, so only share them with someone you trust. No keys are shown.", 12.sp, C.muted)
            if (showDebug) {
                if (debug.isEmpty()) T("Nothing yet. Run a sync first.", 12.sp, C.muted)
                debug.forEach { (k, v) ->
                    T(k, 12.sp, C.accent, FontWeight.SemiBold)
                    Text(v.take(2500), fontSize = 10.sp, fontFamily = FontFamily.Monospace, color = C.textSoft)
                }
            }
        }
        T("Portfolio Tracker · cost basis and dividends from Wealthsimple via SnapTrade. USD amounts are converted to CAD at today's exchange rate.", 11.sp, C.muted)
    }
}
