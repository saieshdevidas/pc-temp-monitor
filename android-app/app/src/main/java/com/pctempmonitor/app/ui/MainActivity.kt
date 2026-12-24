package com.pctempmonitor.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import com.pctempmonitor.app.data.TelemetryRepository
import com.pctempmonitor.app.flavor.FlavorSmartHomeSection
import com.pctempmonitor.app.flavor.SHOW_REMOTE_URL_FIELD
import com.pctempmonitor.app.model.AlertThresholds
import com.pctempmonitor.app.model.ConnectionState
import com.pctempmonitor.app.model.PairingInfo
import com.pctempmonitor.app.service.TelemetryForegroundService
import com.pctempmonitor.app.ui.components.TempLineChart

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        TelemetryRepository.init(this)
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
            errorBanner = "Invalid QR code payload."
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

    // Auto-connect immediately on app launch if already paired
    LaunchedEffect(Unit) {
        if (pairing != null && !active) {
            startMonitoring()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("PC Temp Monitor", fontWeight = FontWeight.Bold)
                        Text(
                            text = when (state) {
                                ConnectionState.CONNECTED -> "Connected ($connMode) • ${pairing?.name ?: "PC"}"
                                ConnectionState.CONNECTING -> "Connecting ($connMode)..."
                                ConnectionState.RECONNECTING -> "Reconnecting..."
                                ConnectionState.AUTH_ERROR -> "Auth Error — Re-scan QR"
                                ConnectionState.DISCONNECTED -> "Disconnected"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { showSettingsDialog = true }) {
                        Icon(Icons.Default.Settings, contentDescription = "Alert Settings")
                    }
                }
            )
        }
    ) { pad ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(pad)
                .padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            errorBanner?.let { msg ->
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                    Text(msg, modifier = Modifier.padding(12.dp), color = MaterialTheme.colorScheme.onErrorContainer)
                }
            }
            lastError?.let { msg ->
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                    Text(msg, modifier = Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer)
                }
            }

            // Monitoring + Pairing controls
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    modifier = Modifier.weight(1f),
                    onClick = {
                        if (active) TelemetryForegroundService.stop(ctx) else startMonitoring()
                    }
                ) {
                    Icon(Icons.Default.Notifications, contentDescription = null)
                    Spacer(Modifier.padding(horizontal = 3.dp))
                    Text(if (active) "Stop Live" else "Start Live")
                }
                OutlinedButton(
                    modifier = Modifier.weight(1f),
                    onClick = {
                        val opts = ScanOptions().apply {
                            setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                            setPrompt("Scan PC Agent QR Code")
                            setBeepEnabled(false)
                        }
                        qrLauncher.launch(opts)
                    }
                ) {
                    Icon(Icons.Default.QrCodeScanner, contentDescription = null)
                    Spacer(Modifier.padding(horizontal = 3.dp))
                    Text("Scan QR")
                }
            }

            TextButton(onClick = { showManualDialog = true }) {
                Text(
                    if (pairing != null) "Paired: ${pairing!!.ip}:${pairing!!.port} (Edit)"
                    else "Enter PC IP & Token Manually"
                )
            }

            // Metric cards with thermal color coding + usage bars
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MetricCard(
                    modifier = Modifier.weight(1f),
                    title = "CPU",
                    primary = snap?.cpuTemp?.let { "${it.toInt()}°C" } ?: "--",
                    primaryColor = tempColor(snap?.cpuTemp),
                    progress = snap?.cpuUsage?.let { (it / 100.0).toFloat().coerceIn(0f, 1f) },
                    secondary = "Usage: ${snap?.cpuUsage?.let { "${it.toInt()}%" } ?: "N/A"}"
                )
                MetricCard(
                    modifier = Modifier.weight(1f),
                    title = "GPU",
                    primary = snap?.gpuTemp?.let { "${it.toInt()}°C" } ?: "--",
                    primaryColor = tempColor(snap?.gpuTemp),
                    progress = snap?.gpuUsage?.let { (it / 100.0).toFloat().coerceIn(0f, 1f) },
                    secondary = "Usage: ${snap?.gpuUsage?.let { "${it.toInt()}%" } ?: "N/A"}"
                )
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MetricCard(
                    modifier = Modifier.weight(1f),
                    title = "GPU DETAIL",
                    primary = snap?.gpuPowerW?.let { "${it.toInt()} W" } ?: "--",
                    primaryColor = MaterialTheme.colorScheme.secondary,
                    progress = null,
                    secondary = "Hotspot: ${snap?.gpuHotspot?.let { "${it.toInt()}°C" } ?: "N/A"}\nVRAM: ${
                        if (snap?.vramUsedMb != null && snap?.vramTotalMb != null)
                            "${snap!!.vramUsedMb!!.toInt()}/${snap!!.vramTotalMb!!.toInt()} MB"
                        else snap?.vramUsedMb?.let { "${it.toInt()} MB" } ?: "N/A"
                    }"
                )
                MetricCard(
                    modifier = Modifier.weight(1f),
                    title = "RAM",
                    primary = snap?.ramUsagePercent?.let { "${it.toInt()}%" } ?: "--",
                    primaryColor = MaterialTheme.colorScheme.primary,
                    progress = snap?.ramUsagePercent?.let { (it / 100.0).toFloat().coerceIn(0f, 1f) },
                    secondary = if (snap?.ramUsedGb != null && snap?.ramTotalGb != null)
                        "${snap!!.ramUsedGb} / ${snap!!.ramTotalGb} GB"
                    else "N/A"
                )
            }

            TempLineChart(points = history)

            // Flavor-specific extension: no-op in commercial, Smart Home panel in personal
            FlavorSmartHomeSection(snapshot = snap)

            Spacer(Modifier.height(16.dp))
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
private fun tempColor(tempC: Double?): Color = when {
    tempC == null -> MaterialTheme.colorScheme.onSurface
    tempC >= 80.0 -> Color(0xFFEF4444)
    tempC >= 65.0 -> Color(0xFFF59E0B)
    else -> Color(0xFF48DBB2)
}

@Composable
private fun MetricCard(
    title: String,
    primary: String,
    secondary: String,
    modifier: Modifier = Modifier,
    primaryColor: Color = MaterialTheme.colorScheme.onSurface,
    progress: Float? = null
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(primaryColor)
                )
                Text(title, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(primary, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = primaryColor)
            if (progress != null) {
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(4.dp)),
                    color = primaryColor,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant
                )
            }
            Text(secondary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
        title = { Text("Pair PC Agent") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (SHOW_REMOTE_URL_FIELD) {
                    OutlinedTextField(
                        value = remoteUrl,
                        onValueChange = { remoteUrl = it },
                        label = { Text("Remote URL (wss://... optional)") }
                    )
                }
                OutlinedTextField(value = ip, onValueChange = { ip = it }, label = { Text("PC Local Wi-Fi IP") })
                OutlinedTextField(
                    value = port,
                    onValueChange = { port = it },
                    isError = port.isNotBlank() && !validPort,
                    label = { Text("Port (1–65535)") }
                )
                OutlinedTextField(value = token, onValueChange = { token = it }, label = { Text("Pairing Token") })
            }
        },
        confirmButton = {
            Button(
                enabled = (ip.isNotBlank() || remoteUrl.isNotBlank()) && token.isNotBlank() && (ip.isBlank() || validPort),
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
            ) {
                Text("Connect")
            }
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
        title = { Text("Alert Thresholds") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Enable thermal alerts")
                    Switch(checked = enabled, onCheckedChange = { enabled = it })
                }
                Text("GPU Temp alert: ${gpuTemp.toInt()}°C")
                Slider(value = gpuTemp, onValueChange = { gpuTemp = it }, valueRange = 60f..100f)
                Text("CPU Temp alert: ${cpuTemp.toInt()}°C")
                Slider(value = cpuTemp, onValueChange = { cpuTemp = it }, valueRange = 60f..105f)
                Text("GPU Load alert: ${gpuLoad.toInt()}%")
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
