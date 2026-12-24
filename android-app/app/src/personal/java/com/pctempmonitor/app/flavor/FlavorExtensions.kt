package com.pctempmonitor.app.flavor

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.pctempmonitor.app.BuildConfig
import com.pctempmonitor.app.model.TelemetrySnapshot
import com.pctempmonitor.app.smarthome.AtombergClient
import com.pctempmonitor.app.smarthome.GoogleHomeBridge
import kotlinx.coroutines.launch

private const val SMART_PREFS = "personal_smart_home_prefs"
const val SHOW_REMOTE_URL_FIELD = true

private fun speedLabel(spd: Int): String = if (spd == 6) "B" else "$spd"

@Composable
fun FlavorSmartHomeSection(snapshot: TelemetrySnapshot?) {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences(SMART_PREFS, Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()

    var apiKey by remember {
        mutableStateOf(
            prefs.getString("atomberg_api_key", null)?.takeIf { it.isNotBlank() }
                ?: BuildConfig.ATOMBERG_API_KEY
        )
    }
    var refreshToken by remember {
        mutableStateOf(
            prefs.getString("atomberg_refresh_token", null)?.takeIf { it.isNotBlank() }
                ?: BuildConfig.ATOMBERG_REFRESH_TOKEN
        )
    }
    var fanDeviceId by remember {
        mutableStateOf(
            prefs.getString("atomberg_fan_id", null)?.takeIf { it.isNotBlank() }
                ?: BuildConfig.ATOMBERG_FAN_DEVICE_ID.ifBlank { AtombergClient.DEFAULT_FAN_DEVICE_ID }
        )
    }

    var autoFan by remember { mutableStateOf(prefs.getBoolean("auto_fan", false)) }
    var dryRun by remember { mutableStateOf(prefs.getBoolean("dry_run", false)) }
    var acEnabled by remember { mutableStateOf(GoogleHomeBridge.engine.config.acTriggerEnabled) }
    var showCredsDialog by remember { mutableStateOf(false) }
    var lastLog by remember {
        mutableStateOf(
            if (apiKey.isNotBlank() && refreshToken.isNotBlank()) "Ready — tap 1–5, B (Boost), or enable Auto Fan"
            else "Tap Set Keys to configure Atomberg"
        )
    }
    var targetSpeed by remember { mutableStateOf<Int?>(null) }

    val credsReady = apiKey.isNotBlank() && refreshToken.isNotBlank() && fanDeviceId.isNotBlank()

    LaunchedEffect(snapshot, autoFan, dryRun, acEnabled) {
        snapshot ?: return@LaunchedEffect
        val nowSec = System.currentTimeMillis() / 1000L
        GoogleHomeBridge.engine.config = GoogleHomeBridge.engine.config.copy(
            dryRun = dryRun,
            acTriggerEnabled = acEnabled
        )
        targetSpeed = GoogleHomeBridge.engine.targetFanSpeed(snapshot)
        if (!autoFan && !acEnabled) return@LaunchedEffect

        val decision = GoogleHomeBridge.engine.evaluate(snapshot, nowSec)
        if (autoFan && decision.fanSpeed != null) {
            if (!decision.dryRun && credsReady) {
                AtombergClient.setFanSpeed(apiKey, refreshToken, fanDeviceId, decision.fanSpeed)
                    .onSuccess { lastLog = "[AUTO] $it (${speedLabel(decision.fanSpeed)})" }
                    .onFailure { lastLog = "[ERR] ${it.message}" }
            } else {
                lastLog = GoogleHomeBridge.setFanSpeed(decision.fanSpeed, true)
            }
        } else if (autoFan) {
            lastLog = GoogleHomeBridge.engine.statusSummary(snapshot, nowSec)
        }
        if (decision.turnOnAc) {
            lastLog = GoogleHomeBridge.turnOnAcCool(decision.acTempC, decision.dryRun)
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Gaming Room Fan Control",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                TextButton(onClick = { showCredsDialog = true }) {
                    Text(if (credsReady) "Keys Set" else "Set Keys")
                }
            }
            Text(
                "Fan ID: $fanDeviceId  •  AC: Room air conditioner",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Auto Fan (by PC temp)")
                    Text(
                        "Curve: 2 (<55°C) • 3 • 4 • 5 • B (>78°C)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = autoFan, onCheckedChange = {
                    autoFan = it
                    prefs.edit().putBoolean("auto_fan", it).apply()
                    lastLog = if (it) "Auto Fan ON (2m sustain, 5m cooldown)" else "Auto Fan OFF (manual)"
                })
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Dry-Run Mode (test without sending)")
                Switch(checked = dryRun, onCheckedChange = {
                    dryRun = it
                    prefs.edit().putBoolean("dry_run", it).apply()
                })
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("AC trigger (GPU > 80°C & 80% 5m)")
                Switch(checked = acEnabled, onCheckedChange = { acEnabled = it })
            }
            Text("Manual Fan Speed (instant):", style = MaterialTheme.typography.labelSmall)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                listOf(1, 2, 3, 4, 5, 6).forEach { spd ->
                    OutlinedButton(
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 2.dp, vertical = 6.dp),
                        onClick = {
                            if (!credsReady) {
                                showCredsDialog = true
                            } else if (dryRun) {
                                val lbl = speedLabel(spd)
                                lastLog = "[DRY-RUN] Gaming Room Fan -> Speed $lbl"
                            } else {
                                val lbl = speedLabel(spd)
                                lastLog = "Sending Speed $lbl..."
                                scope.launch {
                                    AtombergClient.setFanSpeed(apiKey, refreshToken, fanDeviceId, spd)
                                        .onSuccess { lastLog = "[LIVE] Gaming Room Fan -> Speed $lbl (OK)" }
                                        .onFailure { lastLog = "[ERR] ${it.message}" }
                                }
                            }
                        }
                    ) {
                        Text(speedLabel(spd), fontWeight = if (spd == 6) FontWeight.Bold else FontWeight.Normal)
                    }
                }
            }
            Text(
                "Curve target: ${targetSpeed?.let { "Speed ${speedLabel(it)}" } ?: "--"}  •  Current: ${
                    GoogleHomeBridge.engine.currentFanSpeed?.let { "Speed ${speedLabel(it)}" } ?: "manual"
                }",
                style = MaterialTheme.typography.bodySmall
            )
            Text(
                lastLog,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }

    if (showCredsDialog) {
        var k by remember { mutableStateOf(apiKey) }
        var r by remember { mutableStateOf(refreshToken) }
        var d by remember { mutableStateOf(fanDeviceId) }
        AlertDialog(
            onDismissRequest = { showCredsDialog = false },
            title = { Text("Atomberg API Settings") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = k, onValueChange = { k = it }, label = { Text("API Key") })
                    OutlinedTextField(value = r, onValueChange = { r = it }, label = { Text("Refresh Token") })
                    OutlinedTextField(value = d, onValueChange = { d = it }, label = { Text("Fan Device ID") })
                }
            },
            confirmButton = {
                Button(onClick = {
                    apiKey = k.trim()
                    refreshToken = r.trim()
                    fanDeviceId = d.trim()
                    prefs.edit()
                        .putString("atomberg_api_key", apiKey)
                        .putString("atomberg_refresh_token", refreshToken)
                        .putString("atomberg_fan_id", fanDeviceId)
                        .apply()
                    showCredsDialog = false
                    lastLog = "Atomberg keys saved on device"
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showCredsDialog = false }) { Text("Cancel") } }
        )
    }
}
