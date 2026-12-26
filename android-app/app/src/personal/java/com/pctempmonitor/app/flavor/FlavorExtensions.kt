package com.pctempmonitor.app.flavor

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pctempmonitor.app.BuildConfig
import com.pctempmonitor.app.model.TelemetrySnapshot
import com.pctempmonitor.app.smarthome.AtombergClient
import com.pctempmonitor.app.smarthome.GoogleHomeBridge
import com.pctempmonitor.app.smarthome.GoogleHomeManager
import com.pctempmonitor.app.ui.LocalInstrumentColors
import com.pctempmonitor.app.ui.Space
import kotlinx.coroutines.launch

private const val SMART_PREFS = "personal_smart_home_prefs"
const val SHOW_REMOTE_URL_FIELD = true

fun onFlavorActivityCreated(activity: ComponentActivity) {
    GoogleHomeManager.init(activity)
}

fun maybeShowStartAd(context: Context, onProceed: () -> Unit) = onProceed()

@Composable
fun FlavorTopBannerAd() {
    // Personal flavor is ad-free.
}

private fun speedLabel(spd: Int): String = when (spd) {
    0 -> "Off"
    6 -> "B"
    else -> "$spd"
}

@Composable
fun FlavorSmartHomeSection(snapshot: TelemetrySnapshot?) {
    val ctx = LocalContext.current
    val inst = LocalInstrumentColors.current
    val prefs = remember { ctx.getSharedPreferences(SMART_PREFS, Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()

    val ghConnected by GoogleHomeManager.connected.collectAsState()
    val ghStatus by GoogleHomeManager.status.collectAsState()
    val ghRoomTemp by GoogleHomeManager.roomTempC.collectAsState()
    val ghAcName by GoogleHomeManager.acName.collectAsState()
    val ghAcIsOn by GoogleHomeManager.acIsOn.collectAsState()
    val ghAcTarget by GoogleHomeManager.acTargetTempC.collectAsState()
    val ghDevices by GoogleHomeManager.deviceNames.collectAsState()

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
    var acEnabled by remember { mutableStateOf(GoogleHomeBridge.engine.config.acTriggerEnabled) }
    var showCredsDialog by remember { mutableStateOf(false) }
    var lastLog by remember {
        mutableStateOf(
            if (apiKey.isNotBlank() && refreshToken.isNotBlank()) ""
            else "Configure Atomberg keys to control the fan."
        )
    }
    var targetSpeed by remember { mutableStateOf<Int?>(null) }

    val credsReady = apiKey.isNotBlank() && refreshToken.isNotBlank() && fanDeviceId.isNotBlank()

    LaunchedEffect(snapshot, autoFan, acEnabled, ghRoomTemp) {
        snapshot ?: return@LaunchedEffect
        val nowSec = System.currentTimeMillis() / 1000L
        GoogleHomeBridge.engine.config = GoogleHomeBridge.engine.config.copy(
            dryRun = false,
            acTriggerEnabled = acEnabled
        )
        targetSpeed = GoogleHomeBridge.engine.targetFanSpeed(snapshot, ghRoomTemp)
        if (!autoFan && !acEnabled) return@LaunchedEffect

        val decision = GoogleHomeBridge.engine.evaluate(snapshot, nowSec)
        if (autoFan && decision.fanSpeed != null) {
            if (credsReady) {
                AtombergClient.setFanSpeed(apiKey, refreshToken, fanDeviceId, decision.fanSpeed)
                    .onSuccess { lastLog = "Auto set speed ${speedLabel(decision.fanSpeed)}" }
                    .onFailure { lastLog = "Fan error: ${it.message}" }
            } else {
                lastLog = "Configure Atomberg keys first."
            }
        } else if (autoFan) {
            lastLog = GoogleHomeBridge.engine.statusSummary(snapshot, nowSec)
        }
        if (decision.turnOnAc) {
            if (ghConnected && ghAcName != null) {
                GoogleHomeManager.setAcCoolTemp(decision.acTempC)
                lastLog = "Auto set AC to ${decision.acTempC}°C"
            } else {
                lastLog = "AC trigger reached. Connect Google Home."
            }
        }
    }

    // Fan RPMs strip
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, inst.hairline)
    ) {
        Column(
            modifier = Modifier.padding(Space.lg),
            verticalArrangement = Arrangement.spacedBy(Space.sm)
        ) {
            Text("Cooling fans", style = MaterialTheme.typography.titleSmall)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                RpmItem("CPU", snapshot?.cpuFanRpm)
                RpmItem("GPU", snapshot?.gpuFanRpm)
                RpmItem("Case", snapshot?.caseFanRpm)
            }
        }
    }

    // Climate & Google Home card
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, inst.hairline)
    ) {
        Column(
            modifier = Modifier.padding(Space.lg),
            verticalArrangement = Arrangement.spacedBy(Space.md)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Room climate", style = MaterialTheme.typography.titleSmall)
                    if (ghConnected) {
                        Text(
                            ghAcName ?: "Google Home linked",
                            style = MaterialTheme.typography.labelSmall,
                            color = inst.mutedInk,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (ghConnected) {
                    Text(
                        ghRoomTemp?.let { String.format("%.1f°C", it) } ?: "--",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            if (!ghConnected) {
                Button(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    shape = RoundedCornerShape(12.dp),
                    onClick = { GoogleHomeManager.requestConnect() }
                ) {
                    Text("Connect Google Home", maxLines = 1)
                }
            } else {
                if (ghAcName != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(Space.sm)
                    ) {
                        val isOn = ghAcIsOn == true
                        if (isOn) {
                            Button(
                                modifier = Modifier.weight(1f).height(44.dp),
                                shape = RoundedCornerShape(10.dp),
                                onClick = { GoogleHomeManager.setAcPower(true) }
                            ) { Text("AC on", maxLines = 1) }
                            OutlinedButton(
                                modifier = Modifier.weight(1f).height(44.dp),
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, inst.hairline),
                                onClick = { GoogleHomeManager.setAcPower(false) }
                            ) { Text("AC off", maxLines = 1, color = MaterialTheme.colorScheme.onSurface) }
                        } else {
                            OutlinedButton(
                                modifier = Modifier.weight(1f).height(44.dp),
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, inst.hairline),
                                onClick = { GoogleHomeManager.setAcPower(true) }
                            ) { Text("AC on", maxLines = 1, color = MaterialTheme.colorScheme.onSurface) }
                            Button(
                                modifier = Modifier.weight(1f).height(44.dp),
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                    contentColor = MaterialTheme.colorScheme.onSurface
                                ),
                                onClick = { GoogleHomeManager.setAcPower(false) }
                            ) { Text("AC off", maxLines = 1) }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(Space.sm)
                    ) {
                        listOf(22, 24, 26, 28).forEach { t ->
                            val selected = ghAcTarget == t
                            if (selected) {
                                Button(
                                    modifier = Modifier.weight(1f).height(42.dp),
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(0.dp),
                                    onClick = { GoogleHomeManager.setAcCoolTemp(t) }
                                ) { Text("${t}°", maxLines = 1, fontWeight = FontWeight.SemiBold) }
                            } else {
                                OutlinedButton(
                                    modifier = Modifier.weight(1f).height(42.dp),
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, inst.hairline),
                                    contentPadding = PaddingValues(0.dp),
                                    onClick = { GoogleHomeManager.setAcCoolTemp(t) }
                                ) { Text("${t}°", maxLines = 1, color = MaterialTheme.colorScheme.onSurface) }
                            }
                        }
                    }
                }

                HorizontalDivider(thickness = 1.dp, color = inst.hairline)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        if (ghDevices.isNotEmpty()) "${ghDevices.size} devices linked" else "No devices found",
                        style = MaterialTheme.typography.labelSmall,
                        color = inst.mutedInk
                    )
                    Row {
                        TextButton(onClick = { GoogleHomeManager.refreshDevices() }) {
                            Text("Sync", style = MaterialTheme.typography.labelMedium)
                        }
                        TextButton(onClick = { GoogleHomeManager.requestConnect() }) {
                            Text("Account", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }

            if (ghStatus.isNotBlank() && ghStatus != "Connected") {
                Text(ghStatus, style = MaterialTheme.typography.labelSmall, color = inst.mutedInk)
            }
        }
    }

    // Ceiling Fan (Atomberg) card
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, inst.hairline)
    ) {
        Column(
            modifier = Modifier.padding(Space.lg),
            verticalArrangement = Arrangement.spacedBy(Space.md)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Gaming room fan", style = MaterialTheme.typography.titleSmall)
                TextButton(onClick = { showCredsDialog = true }) {
                    Text(if (credsReady) "Keys" else "Set keys", style = MaterialTheme.typography.labelMedium)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Auto fan", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Target ${targetSpeed?.let { speedLabel(it) } ?: "--"}",
                        style = MaterialTheme.typography.labelSmall,
                        color = inst.mutedInk
                    )
                }
                Switch(
                    checked = autoFan,
                    onCheckedChange = {
                        autoFan = it
                        prefs.edit().putBoolean("auto_fan", it).apply()
                        lastLog = if (it) "Auto fan enabled" else "Manual control"
                    }
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("AC trigger", style = MaterialTheme.typography.bodyMedium)
                    Text("GPU > 80°C at 80% load for 5m", style = MaterialTheme.typography.labelSmall, color = inst.mutedInk)
                }
                Switch(checked = acEnabled, onCheckedChange = { acEnabled = it })
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val activeSpd = GoogleHomeBridge.engine.currentFanSpeed
                listOf(1, 2, 3, 4, 5, 6).forEach { spd ->
                    val isCurrent = activeSpd == spd
                    if (isCurrent) {
                        Button(
                            modifier = Modifier.weight(1f).height(44.dp),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(0.dp),
                            onClick = {
                                if (!credsReady) showCredsDialog = true
                                else {
                                    val lbl = speedLabel(spd)
                                    lastLog = "Setting speed $lbl"
                                    scope.launch {
                                        AtombergClient.setFanSpeed(apiKey, refreshToken, fanDeviceId, spd)
                                            .onSuccess { lastLog = "Speed $lbl set" }
                                            .onFailure { lastLog = "Fan error: ${it.message}" }
                                    }
                                }
                            }
                        ) { Text(speedLabel(spd), maxLines = 1, fontWeight = FontWeight.SemiBold) }
                    } else {
                        OutlinedButton(
                            modifier = Modifier.weight(1f).height(44.dp),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, inst.hairline),
                            contentPadding = PaddingValues(0.dp),
                            onClick = {
                                if (!credsReady) showCredsDialog = true
                                else {
                                    val lbl = speedLabel(spd)
                                    lastLog = "Setting speed $lbl"
                                    scope.launch {
                                        AtombergClient.setFanSpeed(apiKey, refreshToken, fanDeviceId, spd)
                                            .onSuccess { lastLog = "Speed $lbl set" }
                                            .onFailure { lastLog = "Fan error: ${it.message}" }
                                    }
                                }
                            }
                        ) {
                            Text(
                                speedLabel(spd),
                                maxLines = 1,
                                color = MaterialTheme.colorScheme.onSurface,
                                fontWeight = if (spd == 6) FontWeight.SemiBold else FontWeight.Normal
                            )
                        }
                    }
                }
            }

            if (lastLog.isNotBlank()) {
                Text(lastLog, style = MaterialTheme.typography.labelSmall, color = inst.mutedInk)
            }
        }
    }

    if (showCredsDialog) {
        var k by remember { mutableStateOf(apiKey) }
        var r by remember { mutableStateOf(refreshToken) }
        var d by remember { mutableStateOf(fanDeviceId) }
        AlertDialog(
            onDismissRequest = { showCredsDialog = false },
            title = { Text("Atomberg credentials") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                    OutlinedTextField(value = k, onValueChange = { k = it }, label = { Text("API key") }, singleLine = true)
                    OutlinedTextField(value = r, onValueChange = { r = it }, label = { Text("Refresh token") }, singleLine = true)
                    OutlinedTextField(value = d, onValueChange = { d = it }, label = { Text("Fan device ID") }, singleLine = true)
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
                    lastLog = "Credentials saved"
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showCredsDialog = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun RpmItem(label: String, rpm: Int?) {
    val inst = LocalInstrumentColors.current
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = inst.mutedInk)
        Text(
            rpm?.let { "$it RPM" } ?: "--",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
