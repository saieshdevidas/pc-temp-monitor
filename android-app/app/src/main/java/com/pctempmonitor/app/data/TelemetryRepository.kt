package com.pctempmonitor.app.data

import android.content.Context
import android.content.SharedPreferences
import com.pctempmonitor.app.BuildConfig
import com.pctempmonitor.app.model.AlertThresholds
import com.pctempmonitor.app.model.AppThemeMode
import com.pctempmonitor.app.model.ConnectionState
import com.pctempmonitor.app.model.NotificationPrefs
import com.pctempmonitor.app.model.PairingInfo
import com.pctempmonitor.app.model.TelemetryPoint
import com.pctempmonitor.app.model.TelemetrySnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

object TelemetryRepository {
    private const val PREFS_NAME = "pc_temp_monitor_prefs"
    private const val KEY_IP = "pair_ip"
    private const val KEY_PORT = "pair_port"
    private const val KEY_TOKEN = "pair_token"
    private const val KEY_NAME = "pair_name"
    private const val KEY_REMOTE_URL = "pair_remote_url"
    private const val KEY_ALERT_ENABLED = "alert_enabled"
    private const val KEY_MAX_GPU_TEMP = "alert_max_gpu_temp"
    private const val KEY_MAX_CPU_TEMP = "alert_max_cpu_temp"
    private const val KEY_MAX_GPU_LOAD = "alert_max_gpu_load"
    private const val KEY_THEME_MODE = "ui_theme_mode"
    private const val KEY_NOTIF_CPU_TEMP = "notif_cpu_temp"
    private const val KEY_NOTIF_CPU_USAGE = "notif_cpu_usage"
    private const val KEY_NOTIF_GPU_TEMP = "notif_gpu_temp"
    private const val KEY_NOTIF_GPU_USAGE = "notif_gpu_usage"
    private const val KEY_NOTIF_HOTSPOT = "notif_hotspot"
    private const val KEY_NOTIF_POWER = "notif_power"
    private const val KEY_NOTIF_VRAM = "notif_vram"
    private const val KEY_NOTIF_RAM = "notif_ram"
    private const val KEY_NOTIF_FANS = "notif_fans"
    private const val HISTORY_WINDOW_MS = 60_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val client = OkHttpClient.Builder()
        .pingInterval(30, TimeUnit.SECONDS)
        .connectTimeout(5, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()

    private var prefs: SharedPreferences? = null
    private var activeSocket: WebSocket? = null
    private var reconnectJob: Job? = null
    private var shouldReconnect = false
    private var reconnectAttempt = 0
    private val connectionGen = AtomicLong(0L)

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    private val _pairing = MutableStateFlow<PairingInfo?>(null)
    val pairing: StateFlow<PairingInfo?> = _pairing.asStateFlow()

    private val _connectionState = MutableStateFlow(ConnectionState.DISCONNECTED)
    val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    private val _snapshot = MutableStateFlow<TelemetrySnapshot?>(null)
    val snapshot: StateFlow<TelemetrySnapshot?> = _snapshot.asStateFlow()

    private val _history = MutableStateFlow<List<TelemetryPoint>>(emptyList())
    val history: StateFlow<List<TelemetryPoint>> = _history.asStateFlow()

    private val _thresholds = MutableStateFlow(AlertThresholds())
    val thresholds: StateFlow<AlertThresholds> = _thresholds.asStateFlow()

    private val _themeMode = MutableStateFlow(AppThemeMode.SYSTEM)
    val themeMode: StateFlow<AppThemeMode> = _themeMode.asStateFlow()

    private val _notifPrefs = MutableStateFlow(NotificationPrefs())
    val notifPrefs: StateFlow<NotificationPrefs> = _notifPrefs.asStateFlow()

    private val _monitoringActive = MutableStateFlow(false)
    val monitoringActive: StateFlow<Boolean> = _monitoringActive.asStateFlow()

    var onSnapshotCallback: ((TelemetrySnapshot) -> Unit)? = null

    fun init(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs = p

        val ip = p.getString(KEY_IP, "") ?: ""
        val token = p.getString(KEY_TOKEN, null)
        val remoteUrl = p.getString(KEY_REMOTE_URL, null)
        if ((ip.isNotBlank() || !remoteUrl.isNullOrBlank()) && !token.isNullOrBlank()) {
            _pairing.value = PairingInfo(
                ip = ip,
                port = p.getInt(KEY_PORT, 8765),
                token = token,
                name = p.getString(KEY_NAME, "PC") ?: "PC",
                remoteUrl = remoteUrl
            )
        }

        _thresholds.value = AlertThresholds(
            enabled = p.getBoolean(KEY_ALERT_ENABLED, true),
            maxGpuTempC = p.getInt(KEY_MAX_GPU_TEMP, 85),
            maxCpuTempC = p.getInt(KEY_MAX_CPU_TEMP, 90),
            maxGpuLoadPct = p.getInt(KEY_MAX_GPU_LOAD, 98)
        )

        val savedTheme = p.getString(KEY_THEME_MODE, AppThemeMode.SYSTEM.name)
        _themeMode.value = AppThemeMode.entries.firstOrNull { it.name == savedTheme } ?: AppThemeMode.SYSTEM

        _notifPrefs.value = NotificationPrefs(
            showCpuTemp = p.getBoolean(KEY_NOTIF_CPU_TEMP, true),
            showCpuUsage = p.getBoolean(KEY_NOTIF_CPU_USAGE, true),
            showGpuTemp = p.getBoolean(KEY_NOTIF_GPU_TEMP, true),
            showGpuUsage = p.getBoolean(KEY_NOTIF_GPU_USAGE, true),
            showHotspot = p.getBoolean(KEY_NOTIF_HOTSPOT, true),
            showPower = p.getBoolean(KEY_NOTIF_POWER, true),
            showVram = p.getBoolean(KEY_NOTIF_VRAM, true),
            showRam = p.getBoolean(KEY_NOTIF_RAM, true),
            showFans = p.getBoolean(KEY_NOTIF_FANS, false)
        )
    }

    private val _connectionMode = MutableStateFlow("DISCONNECTED")
    val connectionMode: StateFlow<String> = _connectionMode.asStateFlow()

    fun savePairing(info: PairingInfo) {
        _pairing.value = info
        prefs?.edit()
            ?.putString(KEY_IP, info.ip)
            ?.putInt(KEY_PORT, info.port)
            ?.putString(KEY_TOKEN, info.token)
            ?.putString(KEY_NAME, info.name)
            ?.putString(KEY_REMOTE_URL, info.remoteUrl)
            ?.apply()
    }

    fun saveThresholds(t: AlertThresholds) {
        _thresholds.value = t
        prefs?.edit()
            ?.putBoolean(KEY_ALERT_ENABLED, t.enabled)
            ?.putInt(KEY_MAX_GPU_TEMP, t.maxGpuTempC)
            ?.putInt(KEY_MAX_CPU_TEMP, t.maxCpuTempC)
            ?.putInt(KEY_MAX_GPU_LOAD, t.maxGpuLoadPct)
            ?.apply()
    }

    fun saveThemeMode(mode: AppThemeMode) {
        _themeMode.value = mode
        prefs?.edit()?.putString(KEY_THEME_MODE, mode.name)?.apply()
    }

    fun saveNotificationPrefs(np: NotificationPrefs) {
        _notifPrefs.value = np
        prefs?.edit()
            ?.putBoolean(KEY_NOTIF_CPU_TEMP, np.showCpuTemp)
            ?.putBoolean(KEY_NOTIF_CPU_USAGE, np.showCpuUsage)
            ?.putBoolean(KEY_NOTIF_GPU_TEMP, np.showGpuTemp)
            ?.putBoolean(KEY_NOTIF_GPU_USAGE, np.showGpuUsage)
            ?.putBoolean(KEY_NOTIF_HOTSPOT, np.showHotspot)
            ?.putBoolean(KEY_NOTIF_POWER, np.showPower)
            ?.putBoolean(KEY_NOTIF_VRAM, np.showVram)
            ?.putBoolean(KEY_NOTIF_RAM, np.showRam)
            ?.putBoolean(KEY_NOTIF_FANS, np.showFans)
            ?.apply()
    }

    fun connect() {
        val info = _pairing.value ?: return
        shouldReconnect = true
        _monitoringActive.value = true
        _lastError.value = null
        reconnectAttempt = 0
        reconnectJob?.cancel()
        openSocket(info)
    }

    fun disconnect() {
        shouldReconnect = false
        _monitoringActive.value = false
        _lastError.value = null
        connectionGen.incrementAndGet()
        reconnectJob?.cancel()
        reconnectAttempt = 0
        activeSocket?.close(1000, "user_disconnect")
        activeSocket = null
        _connectionState.value = ConnectionState.DISCONNECTED
    }

    private fun openSocket(info: PairingInfo) {
        val gen = connectionGen.incrementAndGet()
        activeSocket?.cancel()
        _connectionState.value = if (reconnectAttempt == 0) {
            ConnectionState.CONNECTING
        } else {
            ConnectionState.RECONNECTING
        }

        val candidateRemote = info.toRemoteWsUrl()
        val remoteWs = when {
            BuildConfig.SMART_HOME_ENABLED -> candidateRemote
            candidateRemote != null && isAllowedPublicTunnelUrl(candidateRemote) -> candidateRemote
            else -> null
        }
        if (remoteWs == null && info.ip.isBlank()) {
            shouldReconnect = false
            _lastError.value = "Local Wi-Fi IP required for this build"
            _connectionState.value = ConnectionState.DISCONNECTED
            return
        }
        val tryRemote = remoteWs != null && (info.ip.isBlank() || reconnectAttempt % 2 == 0)
        val targetUrl = if (tryRemote) remoteWs else info.toLanWsUrl()
        _connectionMode.value = if (tryRemote) "REMOTE (TLS)" else "LAN"

        val req = Request.Builder()
            .url(targetUrl)
            .addHeader("Authorization", "Bearer ${info.token}")
            .build()
        activeSocket = client.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (gen != connectionGen.get()) return
                reconnectAttempt = 0
                _lastError.value = null
                _connectionState.value = ConnectionState.CONNECTED
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (gen != connectionGen.get()) return
                try {
                    val snap = TelemetrySnapshot.fromJson(text)
                    _snapshot.value = snap
                    appendHistory(snap)
                    onSnapshotCallback?.invoke(snap)
                } catch (_: Exception) {
                    // Ignore malformed frame
                }
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(code, reason)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (gen != connectionGen.get()) return
                val code = response?.code
                if (code == 401) {
                    shouldReconnect = false
                    _lastError.value = "Token rejected (HTTP 401) — re-scan QR on PC"
                    _connectionState.value = ConnectionState.AUTH_ERROR
                    return
                }
                val modeLabel = if (tryRemote) "Remote" else "LAN"
                val detail = when {
                    code != null -> "HTTP $code"
                    t.message?.contains("Unable to resolve host", true) == true -> "Tunnel URL offline — re-scan QR if PC restarted"
                    else -> t.javaClass.simpleName + (t.message?.let { ": $it" } ?: "")
                }
                _lastError.value = "$modeLabel failed ($detail)"
                scheduleReconnect()
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (gen != connectionGen.get()) return
                if (shouldReconnect) {
                    scheduleReconnect()
                } else {
                    _connectionState.value = ConnectionState.DISCONNECTED
                }
            }
        })
    }

    private fun isAllowedPublicTunnelUrl(url: String): Boolean {
        return try {
            val host = java.net.URI(url).host?.lowercase() ?: return false
            host.endsWith(".trycloudflare.com")
        } catch (_: Exception) {
            false
        }
    }

    private fun appendHistory(snap: TelemetrySnapshot) {
        val now = snap.receivedAtMs
        val cutoff = now - HISTORY_WINDOW_MS
        val updated = (_history.value.filter { it.timeMs >= cutoff } + TelemetryPoint(
            timeMs = now,
            cpuTemp = snap.cpuTemp?.toFloat(),
            gpuTemp = snap.gpuTemp?.toFloat(),
            gpuUsage = snap.gpuUsage?.toFloat()
        ))
        _history.value = updated
    }

    private fun scheduleReconnect() {
        if (!shouldReconnect) return
        val info = _pairing.value ?: return
        reconnectJob?.cancel()
        reconnectAttempt++
        val delayMs = (1000L * (1 shl reconnectAttempt.coerceAtMost(4))).coerceAtMost(15_000L)
        _connectionState.value = ConnectionState.RECONNECTING
        reconnectJob = scope.launch {
            delay(delayMs)
            if (shouldReconnect) {
                openSocket(info)
            }
        }
    }
}
