package com.pctempmonitor.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import com.pctempmonitor.app.data.TelemetryRepository
import com.pctempmonitor.app.flavor.FlavorSmartHomeSection
import com.pctempmonitor.app.flavor.FlavorTopBannerAd
import com.pctempmonitor.app.flavor.SHOW_REMOTE_URL_FIELD
import com.pctempmonitor.app.flavor.maybeShowStartAd
import com.pctempmonitor.app.flavor.onFlavorActivityCreated
import com.pctempmonitor.app.model.AlertThresholds
import com.pctempmonitor.app.model.ConnectionState
import com.pctempmonitor.app.model.PairingInfo
import com.pctempmonitor.app.model.TelemetrySnapshot
import com.pctempmonitor.app.service.TelemetryForegroundService
import com.pctempmonitor.app.ui.components.TempLineChart

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        TelemetryRepository.init(this)
        try {
            onFlavorActivityCreated(this)
        } catch (t: Throwable) {
            android.util.Log.e("PcTempMonitor", "Flavor init failed", t)
        }
        setContent {
            PcTempTheme {
                DashboardScreen()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DashboardScreen() {
    val ctx = LocalContext.current
    val inst = LocalInstrumentColors.current
    val pairing by TelemetryRepository.pairing.collectAsState()
    val state by TelemetryRepository.connectionState.collectAsState()
    val connMode by TelemetryRepository.connectionMode.collectAsState()
    val lastError by TelemetryRepository.lastError.collectAsState()
    val snap by TelemetryRepository.snapshot.collectAsState()
    val history by TelemetryRepository.history.collectAsState()
    val active by TelemetryRepository.monitoringActive.collectAsState()
    val thresholds by TelemetryRepository.thresholds.collectAsState()

    var showManualDialog by remember { mutableStateOf(false) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var errorBanner by remember { mutableStateOf<String?>(null) }

    val notifPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        TelemetryForegroundService.start(ctx)
    }

    val qrLauncher = rememberLauncherForActivityResult(ScanContract()) { result ->
        val raw = result.contents ?: return@rememberLauncherForActivityResult
        val parsed = PairingInfo.parseQr(raw)
        if (parsed != null) {
            errorBanner = null
            TelemetryRepository.savePairing(parsed)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                TelemetryForegroundService.start(ctx)
            }
        } else {
            errorBanner = "Invalid QR payload. Re-scan from the PC agent window."
        }
    }

    fun startMonitoring() {
        if (pairing == null) {
            showManualDialog = true
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            TelemetryForegroundService.start(ctx)
        }
    }

    LaunchedEffect(Unit) {
        if (pairing != null && !active) {
            startMonitoring()
        }
    }

    val statusDotColor by animateColorAsState(
        targetValue = when (state) {
            ConnectionState.CONNECTED -> inst.cool
            ConnectionState.CONNECTING, ConnectionState.RECONNECTING -> inst.warm
            ConnectionState.AUTH_ERROR -> inst.hot
            ConnectionState.DISCONNECTED -> inst.mutedInk
        },
        animationSpec = tween(250),
        label = "connDot"
    )

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onBackground
                ),
                title = {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            pairing?.name ?: "PC Temp Monitor",
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(statusDotColor)
                            )
                            Text(
                                text = when (state) {
                                    ConnectionState.CONNECTED -> "Live ($connMode)"
                                    ConnectionState.CONNECTING -> "Connecting"
                                    ConnectionState.RECONNECTING -> "Reconnecting"
                                    ConnectionState.AUTH_ERROR -> "Auth failed, re-scan QR"
                                    ConnectionState.DISCONNECTED -> "Offline"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = inst.mutedInk
                            )
                        }
                    }
                },
                actions = {
                    IconButton(onClick = { showManualDialog = true }) {
                        Icon(Icons.Rounded.QrCodeScanner, contentDescription = "Pair PC")
                    }
                    IconButton(onClick = { showSettingsDialog = true }) {
                        Icon(Icons.Rounded.Tune, contentDescription = "Alert thresholds")
                    }
                }
            )
        }
    ) { pad ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(pad)
                .padding(horizontal = Space.lg)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(Space.md)
        ) {
            errorBanner?.let { ErrorNotice(it) }
            lastError?.let { ErrorNotice(it) }

            // Primary controls — >=48dp touch targets
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Space.sm)
            ) {
                Button(
                    modifier = Modifier
                        .weight(1.3f)
                        .height(48.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (active) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.primary,
                        contentColor = if (active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onPrimary
                    ),
                    onClick = {
                        if (active) TelemetryForegroundService.stop(ctx)
                        else maybeShowStartAd(ctx) { startMonitoring() }
                    }
                ) {
                    Icon(
                        imageVector = if (active) Icons.Rounded.NotificationsOff else Icons.Rounded.NotificationsActive,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(Space.sm))
                    Text(if (active) "Stop live" else "Start live", maxLines = 1)
                }

                OutlinedButton(
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, inst.hairline),
                    onClick = {
                        val opts = ScanOptions().apply {
                            setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                            setPrompt("Scan PC Agent QR code")
                            setBeepEnabled(false)
                        }
                        qrLauncher.launch(opts)
                    }
                ) {
                    Text("Scan QR", maxLines = 1, color = MaterialTheme.colorScheme.onSurface)
                }
            }

            FlavorTopBannerAd()

            // Hero Thermal Instrument (replaces equal 2x2 stat cards)
            ThermalClusterCard(snap = snap)

            // Secondary compact strip: RAM + VRAM/Hotspot summary
            SystemStripCard(snap = snap)

            TempLineChart(points = history)

            // Flavor-specific extension (Smart Home in personal, Pro/Guide/Google Home in commercial)
            FlavorSmartHomeSection(snapshot = snap)

            if (pairing != null) {
                TextButton(
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                    onClick = { showManualDialog = true }
                ) {
                    Text(
                        "Edit connection (${pairing!!.ip.ifBlank { "remote" }}:${pairing!!.port})",
                        style = MaterialTheme.typography.labelSmall,
                        color = inst.mutedInk
                    )
                }
            }

            Spacer(Modifier.height(Space.lg))
        }
    }

    if (showManualDialog) {
        ManualPairDialog(
            initial = pairing,
            onDismiss = { showManualDialog = false },
            onSave = { info ->
                TelemetryRepository.savePairing(info)
                showManualDialog = false
                startMonitoring()
            }
        )
    }

    if (showSettingsDialog) {
        AlertSettingsDialog(
            current = thresholds,
            onDismiss = { showSettingsDialog = false },
            onSave = {
                TelemetryRepository.saveThresholds(it)
                showSettingsDialog = false
            }
        )
    }
}

@Composable
private fun ErrorNotice(message: String) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.errorContainer
    ) {
        Text(
            message,
            modifier = Modifier.padding(Space.md),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onErrorContainer
        )
    }
}

@Composable
private fun ThermalClusterCard(snap: TelemetrySnapshot?) {
    val inst = LocalInstrumentColors.current
    val cpuTint by animateColorAsState(thermalColorFor(snap?.cpuTemp), tween(300), label = "cpuTempTint")
    val gpuTint by animateColorAsState(thermalColorFor(snap?.gpuTemp), tween(300), label = "gpuTempTint")
    val cpuLoad by animateFloatAsState(((snap?.cpuUsage ?: 0.0) / 100.0).toFloat().coerceIn(0f, 1f), tween(450), label = "cpuLoad")
    val gpuLoad by animateFloatAsState(((snap?.gpuUsage ?: 0.0) / 100.0).toFloat().coerceIn(0f, 1f), tween(450), label = "gpuLoad")

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, inst.hairline)
    ) {
        Column(modifier = Modifier.padding(Space.lg), verticalArrangement = Arrangement.spacedBy(Space.md)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.lg)) {
                ThermalReadout(
                    modifier = Modifier.weight(1f),
                    label = "GPU",
                    tempText = snap?.gpuTemp?.let { "${it.toInt()}°C" } ?: "--",
                    tempColor = gpuTint,
                    usagePct = snap?.gpuUsage?.toInt(),
                    loadFraction = gpuLoad
                )
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .height(84.dp)
                        .background(inst.hairline)
                )
                ThermalReadout(
                    modifier = Modifier.weight(1f),
                    label = "CPU",
                    tempText = snap?.cpuTemp?.let { "${it.toInt()}°C" } ?: "--",
                    tempColor = cpuTint,
                    usagePct = snap?.cpuUsage?.toInt(),
                    loadFraction = cpuLoad
                )
            }

            HorizontalDivider(thickness = 1.dp, color = inst.hairline)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                InlineMetric("Hotspot", snap?.gpuHotspot?.let { "${it.toInt()}°C" } ?: "--")
                InlineMetric("Power", snap?.gpuPowerW?.let { "${it.toInt()} W" } ?: "--")
                InlineMetric(
                    "VRAM",
                    if (snap?.vramUsedMb != null && snap.vramTotalMb != null)
                        "${(snap.vramUsedMb / 1024.0).let { String.format("%.1f", it) }}/${(snap.vramTotalMb / 1024.0).let { String.format("%.0f", it) }}G"
                    else snap?.vramUsedMb?.let { "${it.toInt()}M" } ?: "--"
                )
            }
        }
    }
}

@Composable
private fun ThermalReadout(
    label: String,
    tempText: String,
    tempColor: Color,
    usagePct: Int?,
    loadFraction: Float,
    modifier: Modifier = Modifier
) {
    val inst = LocalInstrumentColors.current
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = inst.mutedInk)
            Text(
                usagePct?.let { "$it%" } ?: "--",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
        Text(
            tempText,
            style = MaterialTheme.typography.displaySmall,
            color = tempColor,
            maxLines = 1
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(inst.well)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(loadFraction)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(2.dp))
                    .background(tempColor)
            )
        }
    }
}

@Composable
private fun InlineMetric(label: String, value: String) {
    val inst = LocalInstrumentColors.current
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = inst.mutedInk)
        Text(value, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
private fun SystemStripCard(snap: TelemetrySnapshot?) {
    val inst = LocalInstrumentColors.current
    val ramFraction by animateFloatAsState(
        targetValue = ((snap?.ramUsagePercent ?: 0.0) / 100.0).toFloat().coerceIn(0f, 1f),
        animationSpec = tween(450),
        label = "ramLoad"
    )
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Memory", style = MaterialTheme.typography.titleSmall)
                Text(
                    if (snap?.ramUsedGb != null && snap.ramTotalGb != null)
                        "${snap.ramUsedGb} / ${snap.ramTotalGb} GB (${snap.ramUsagePercent?.toInt() ?: 0}%)"
                    else snap?.ramUsagePercent?.let { "${it.toInt()}%" } ?: "--",
                    style = MaterialTheme.typography.labelMedium,
                    color = inst.mutedInk
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(inst.well)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(ramFraction)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(3.dp))
                        .background(MaterialTheme.colorScheme.primary)
                )
            }
        }
    }
}

@Composable
private fun ManualPairDialog(
    initial: PairingInfo?,
    onDismiss: () -> Unit,
    onSave: (PairingInfo) -> Unit
) {
    var remoteUrl by remember { mutableStateOf(initial?.remoteUrl ?: "") }
    var ip by remember { mutableStateOf(initial?.ip ?: "") }
    var port by remember { mutableStateOf((initial?.port ?: 8765).toString()) }
    var token by remember { mutableStateOf(initial?.token ?: "") }
    val portNum = port.toIntOrNull()
    val validPort = portNum != null && portNum in 1..65535

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Pair PC agent") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                if (SHOW_REMOTE_URL_FIELD) {
                    OutlinedTextField(
                        value = remoteUrl,
                        onValueChange = { remoteUrl = it },
                        label = { Text("Remote URL (optional)") },
                        placeholder = { Text("wss://example.com") },
                        singleLine = true
                    )
                }
                OutlinedTextField(
                    value = ip,
                    onValueChange = { ip = it },
                    label = { Text("Local Wi-Fi IP") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = port,
                    onValueChange = { port = it },
                    isError = port.isNotBlank() && !validPort,
                    label = { Text("Port") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = token,
                    onValueChange = { token = it },
                    label = { Text("Pairing token") },
                    singleLine = true
                )
            }
        },
        confirmButton = {
            Button(
                enabled = (ip.isNotBlank() || remoteUrl.isNotBlank()) && token.isNotBlank() && (ip.isBlank() || validPort),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                onClick = {
                    onSave(
                        PairingInfo(
                            ip = ip.trim(),
                            port = portNum ?: 8765,
                            token = token.trim(),
                            remoteUrl = remoteUrl.trim().takeIf { it.isNotEmpty() }
                        )
                    )
                }
            ) { Text("Connect") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun AlertSettingsDialog(
    current: AlertThresholds,
    onDismiss: () -> Unit,
    onSave: (AlertThresholds) -> Unit
) {
    var enabled by remember { mutableStateOf(current.enabled) }
    var gpuTemp by remember { mutableStateOf(current.maxGpuTempC.toFloat()) }
    var cpuTemp by remember { mutableStateOf(current.maxCpuTempC.toFloat()) }
    var gpuLoad by remember { mutableStateOf(current.maxGpuLoadPct.toFloat()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Alert thresholds") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Thermal alerts", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = enabled, onCheckedChange = { enabled = it })
                }
                Text("GPU temperature: ${gpuTemp.toInt()}°C", style = MaterialTheme.typography.labelMedium)
                Slider(value = gpuTemp, onValueChange = { gpuTemp = it }, valueRange = 60f..100f)
                Text("CPU temperature: ${cpuTemp.toInt()}°C", style = MaterialTheme.typography.labelMedium)
                Slider(value = cpuTemp, onValueChange = { cpuTemp = it }, valueRange = 60f..105f)
                Text("GPU load: ${gpuLoad.toInt()}%", style = MaterialTheme.typography.labelMedium)
                Slider(value = gpuLoad, onValueChange = { gpuLoad = it }, valueRange = 50f..100f)
            }
        },
        confirmButton = {
            Button(onClick = {
                onSave(AlertThresholds(enabled, gpuTemp.toInt(), cpuTemp.toInt(), gpuLoad.toInt()))
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
