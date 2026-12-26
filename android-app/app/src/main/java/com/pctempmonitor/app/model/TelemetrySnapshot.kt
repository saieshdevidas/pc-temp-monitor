package com.pctempmonitor.app.model

import org.json.JSONObject

enum class AppThemeMode(val label: String) {
    SYSTEM("System"),
    DARK("Dark"),
    LIGHT("Light")
}

data class NotificationPrefs(
    val showCpuTemp: Boolean = true,
    val showCpuUsage: Boolean = true,
    val showGpuTemp: Boolean = true,
    val showGpuUsage: Boolean = true,
    val showHotspot: Boolean = true,
    val showPower: Boolean = true,
    val showVram: Boolean = true,
    val showRam: Boolean = true,
    val showFans: Boolean = false
)

data class TelemetrySnapshot(
    val cpuTemp: Double? = null,
    val cpuUsage: Double? = null,
    val gpuTemp: Double? = null,
    val gpuHotspot: Double? = null,
    val gpuUsage: Double? = null,
    val vramUsedMb: Double? = null,
    val vramTotalMb: Double? = null,
    val gpuPowerW: Double? = null,
    val cpuFanRpm: Int? = null,
    val gpuFanRpm: Int? = null,
    val caseFanRpm: Int? = null,
    val ramUsagePercent: Double? = null,
    val ramUsedGb: Double? = null,
    val ramTotalGb: Double? = null,
    val cpuName: String? = null,
    val gpuName: String? = null,
    val hostname: String? = null,
    val timestamp: String? = null,
    val receivedAtMs: Long = System.currentTimeMillis()
) {
    fun compactNotificationLine(prefs: NotificationPrefs = NotificationPrefs()): String {
        val parts = mutableListOf<String>()
        if (prefs.showCpuTemp || prefs.showCpuUsage) {
            val temp = if (prefs.showCpuTemp) cpuTemp?.let { "${it.toInt()}°C" } ?: "--" else null
            val use = if (prefs.showCpuUsage) cpuUsage?.let { "${it.toInt()}%" } ?: "--" else null
            val body = listOfNotNull(temp, use?.let { if (temp != null) "($it)" else it }).joinToString(" ")
            parts.add("CPU $body")
        }
        if (prefs.showGpuTemp || prefs.showGpuUsage) {
            val temp = if (prefs.showGpuTemp) gpuTemp?.let { "${it.toInt()}°C" } ?: "--" else null
            val use = if (prefs.showGpuUsage) gpuUsage?.let { "${it.toInt()}%" } ?: "--" else null
            val body = listOfNotNull(temp, use?.let { if (temp != null) "($it)" else it }).joinToString(" ")
            parts.add("GPU $body")
        }
        if (parts.isEmpty()) {
            if (prefs.showRam) parts.add("RAM ${ramUsagePercent?.let { "${it.toInt()}%" } ?: "--"}")
            if (prefs.showPower) parts.add("GPU ${gpuPowerW?.let { "${it.toInt()}W" } ?: "--"}")
            if (prefs.showHotspot) parts.add("Hotspot ${gpuHotspot?.let { "${it.toInt()}°C" } ?: "--"}")
        }
        return if (parts.isNotEmpty()) parts.joinToString("  |  ") else "PC monitoring active"
    }

    fun compactNotificationSubtext(prefs: NotificationPrefs = NotificationPrefs()): String {
        val extras = mutableListOf<String>()
        if (prefs.showHotspot) gpuHotspot?.let { extras.add("Hot ${it.toInt()}°C") }
        if (prefs.showPower) gpuPowerW?.let { extras.add("${it.toInt()}W") }
        if (prefs.showRam) ramUsagePercent?.let { extras.add("RAM ${it.toInt()}%") }
        if (extras.isEmpty() && prefs.showVram && vramUsedMb != null) {
            extras.add("VRAM ${(vramUsedMb / 1024.0).let { String.format("%.1f", it) }}G")
        }
        return if (extras.isNotEmpty()) extras.joinToString("  |  ") else "Monitoring active"
    }

    fun expandedNotificationText(prefs: NotificationPrefs = NotificationPrefs()): String {
        val lines = mutableListOf<String>()

        val gpuExtras = mutableListOf<String>()
        if (prefs.showHotspot) gpuExtras.add("Hotspot ${gpuHotspot?.let { "${it.toInt()}°C" } ?: "--"}")
        if (prefs.showPower) gpuExtras.add("Power ${gpuPowerW?.let { "${it.toInt()}W" } ?: "--"}")
        if (gpuExtras.isNotEmpty()) lines.add(gpuExtras.joinToString("  |  "))

        val memExtras = mutableListOf<String>()
        if (prefs.showVram) {
            val vram = if (vramUsedMb != null && vramTotalMb != null) {
                "${vramUsedMb.toInt()}/${vramTotalMb.toInt()} MB"
            } else {
                vramUsedMb?.let { "${it.toInt()} MB" } ?: "--"
            }
            memExtras.add("VRAM $vram")
        }
        if (prefs.showRam) memExtras.add("RAM ${ramUsagePercent?.let { "${it.toInt()}%" } ?: "--"}")
        if (memExtras.isNotEmpty()) lines.add(memExtras.joinToString("  |  "))

        if (prefs.showFans) {
            val fanParts = listOfNotNull(
                cpuFanRpm?.let { "CPU $it" },
                gpuFanRpm?.let { "GPU $it" },
                caseFanRpm?.let { "Case $it" }
            )
            if (fanParts.isNotEmpty()) lines.add("Fans (RPM): ${fanParts.joinToString("  |  ")}")
        }

        return if (lines.isNotEmpty()) lines.joinToString("\n") else compactNotificationLine(prefs)
    }

    companion object {
        fun fromJson(raw: String): TelemetrySnapshot {
            val obj = JSONObject(raw)
            fun optDoubleNull(key: String): Double? =
                if (!obj.has(key) || obj.isNull(key)) null else obj.optDouble(key).takeIf { it.isFinite() }

            fun optStringNull(key: String): String? =
                if (!obj.has(key) || obj.isNull(key)) null else obj.optString(key).takeIf { it.isNotBlank() }

            return TelemetrySnapshot(
                cpuTemp = optDoubleNull("cpu_temp"),
                cpuUsage = optDoubleNull("cpu_usage"),
                gpuTemp = optDoubleNull("gpu_temp"),
                gpuHotspot = optDoubleNull("gpu_hotspot"),
                gpuUsage = optDoubleNull("gpu_usage"),
                vramUsedMb = optDoubleNull("vram_used_mb"),
                vramTotalMb = optDoubleNull("vram_total_mb"),
                gpuPowerW = optDoubleNull("gpu_power_w"),
                cpuFanRpm = optDoubleNull("cpu_fan_rpm")?.toInt(),
                gpuFanRpm = optDoubleNull("gpu_fan_rpm")?.toInt(),
                caseFanRpm = optDoubleNull("case_fan_rpm")?.toInt(),
                ramUsagePercent = optDoubleNull("ram_usage_percent"),
                ramUsedGb = optDoubleNull("ram_used_gb"),
                ramTotalGb = optDoubleNull("ram_total_gb"),
                cpuName = optStringNull("cpu_name"),
                gpuName = optStringNull("gpu_name"),
                hostname = optStringNull("hostname"),
                timestamp = optStringNull("timestamp")
            )
        }
    }
}

data class TelemetryPoint(
    val timeMs: Long,
    val cpuTemp: Float?,
    val gpuTemp: Float?,
    val gpuUsage: Float?
)

data class PairingInfo(
    val ip: String,
    val port: Int = 8765,
    val token: String,
    val name: String = "PC",
    val remoteUrl: String? = null
) {
    fun toRemoteWsUrl(): String? {
        val raw = remoteUrl?.trim()?.trimEnd('/') ?: return null
        if (raw.isEmpty()) return null
        val base = when {
            raw.startsWith("wss://", ignoreCase = true) || raw.startsWith("ws://", ignoreCase = true) -> raw
            raw.startsWith("https://", ignoreCase = true) -> "wss://" + raw.substring(8)
            raw.startsWith("http://", ignoreCase = true) -> "ws://" + raw.substring(7)
            else -> "wss://$raw"
        }
        return if (base.endsWith("/ws", ignoreCase = true)) base else "$base/ws"
    }

    fun toLanWsUrl(): String = "ws://$ip:$port/ws"

    companion object {
        fun parseQr(raw: String): PairingInfo? {
            return try {
                val obj = JSONObject(raw)
                val ip = obj.optString("ip", "").trim()
                val port = obj.optInt("port", 8765)
                val token = obj.getString("token").trim()
                val name = obj.optString("name", "PC")
                val remote = if (obj.has("remote_url") && !obj.isNull("remote_url")) {
                    obj.optString("remote_url").trim().takeIf { it.isNotEmpty() }
                } else null
                if ((ip.isEmpty() && remote == null) || token.isEmpty()) null
                else PairingInfo(ip = ip, port = port, token = token, name = name, remoteUrl = remote)
            } catch (_: Exception) {
                null
            }
        }
    }
}

data class AlertThresholds(
    val enabled: Boolean = true,
    val maxGpuTempC: Int = 85,
    val maxCpuTempC: Int = 90,
    val maxGpuLoadPct: Int = 98
)

enum class ConnectionState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    RECONNECTING,
    AUTH_ERROR
}
