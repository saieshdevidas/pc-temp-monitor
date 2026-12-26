package com.pctempmonitor.app.smarthome

import com.pctempmonitor.app.model.TelemetrySnapshot

data class SmartHomeConfig(
    val dryRun: Boolean = true,
    val fanDeviceName: String = "Gaming Room Fan",
    val acDeviceName: String = "Room air conditioner",
    val sustainedSeconds: Long = 120L,
    val cooldownSeconds: Long = 300L,
    val acSustainedSeconds: Long = 300L,
    val acTriggerEnabled: Boolean = false,
    val idleMaxGpuTemp: Double = 55.0,
    val idleMaxCpuTemp: Double = 60.0,
    val moderateMaxGpuTemp: Double = 65.0,
    val warmMaxGpuTemp: Double = 72.0,
    val moderateMinLoadPercent: Double = 60.0,
    val heavyMaxGpuTemp: Double = 78.0,
    val acMinGpuTemp: Double = 80.0,
    val acMinGpuUsage: Double = 80.0,
    val acTargetTempC: Int = 24
)

data class SmartHomeDecision(
    val fanSpeed: Int? = null,
    val turnOnAc: Boolean = false,
    val acMode: String = "COOL",
    val acTempC: Int = 24,
    val reason: String = "",
    val dryRun: Boolean = true
)

class SmartHomeEngine(var config: SmartHomeConfig = SmartHomeConfig()) {
    var currentFanSpeed: Int? = null
        private set
    var acIsOn: Boolean = false
        private set

    private var pendingFanSpeed: Int? = null
    private var pendingFanSinceSec: Long? = null
    private var lastFanCommandAtSec: Long? = null
    private var acConditionSinceSec: Long? = null
    private var lastAcCommandAtSec: Long? = null
    private var lastSampleAtSec: Long? = null

    val actionLog = mutableListOf<String>()

    fun statusSummary(snap: TelemetrySnapshot, nowSec: Long): String {
        val desired = targetFanSpeed(snap)
        val lbl = when (desired) {
            0 -> "OFF"
            6 -> "B"
            else -> "$desired"
        }
        if (desired == currentFanSpeed) {
            return "Holding Speed $lbl"
        }
        val since = pendingFanSinceSec
        if (pendingFanSpeed == desired && since != null) {
            val elapsed = (nowSec - since).coerceAtLeast(0L)
            val coolingLeft = lastFanCommandAtSec?.let { (config.cooldownSeconds - (nowSec - it)).coerceAtLeast(0L) } ?: 0L
            return if (elapsed < config.sustainedSeconds) {
                "Waiting ${elapsed}s / ${config.sustainedSeconds}s -> Speed $lbl"
            } else if (coolingLeft > 0) {
                "Cooldown ${coolingLeft}s left -> Speed $lbl"
            } else {
                "Ready -> Speed $lbl"
            }
        }
        return "Target Speed $lbl"
    }

    fun targetFanSpeed(snap: TelemetrySnapshot, roomTempC: Double? = null): Int {
        val gTemp = snap.gpuTemp
        val cTemp = snap.cpuTemp
        val candidates = mutableListOf<Double>()
        if (gTemp != null) candidates.add(gTemp)
        if (cTemp != null) candidates.add(cTemp - 5.0)
        val rawEff = candidates.maxOrNull() ?: return 0

        // Room temp tuning from AC sensor: cool room lowers fan speed, warm room bumps slightly
        val roomAdjust = when {
            roomTempC == null -> 0.0
            roomTempC <= 25.0 -> -3.0
            roomTempC >= 30.0 -> 3.0
            else -> 0.0
        }
        val eff = rawEff + roomAdjust

        return when {
            eff >= 85.0 -> 6 // B (Boost)
            eff >= 80.0 -> 5
            eff >= 74.0 -> 4
            eff >= 68.0 -> 3
            eff >= 62.0 -> 2
            eff >= 55.0 -> 1
            else -> 0        // OFF
        }
    }

    fun evaluate(snap: TelemetrySnapshot, nowSec: Long): SmartHomeDecision {
        // Reset sustained timers if samples had a long gap (> 30s) or clock went backward
        lastSampleAtSec?.let { prev ->
            if (nowSec < prev || (nowSec - prev) > 30L) {
                pendingFanSpeed = null
                pendingFanSinceSec = null
                acConditionSinceSec = null
            }
        }
        lastSampleAtSec = nowSec

        var fanSpeedCmd: Int? = null
        var turnOnAc = false
        val reasons = mutableListOf<String>()

        val desired = targetFanSpeed(snap)
        if (desired == currentFanSpeed) {
            pendingFanSpeed = null
            pendingFanSinceSec = null
        } else {
            if (pendingFanSpeed != desired) {
                pendingFanSpeed = desired
                pendingFanSinceSec = nowSec
            } else {
                val elapsed = nowSec - (pendingFanSinceSec ?: nowSec)
                val coolingDown = lastFanCommandAtSec != null && (nowSec - lastFanCommandAtSec!!) < config.cooldownSeconds
                if (elapsed >= config.sustainedSeconds && !coolingDown) {
                    fanSpeedCmd = desired
                    currentFanSpeed = desired
                    lastFanCommandAtSec = nowSec
                    pendingFanSpeed = null
                    pendingFanSinceSec = null
                    val tag = if (config.dryRun) "[DRY-RUN]" else "[LIVE]"
                    val msg = "$tag ${config.fanDeviceName} -> Speed $desired (${elapsed}s)"
                    reasons.add(msg)
                    actionLog.add(0, msg)
                    if (actionLog.size > 20) actionLog.removeAt(actionLog.lastIndex)
                }
            }
        }

        if (config.acTriggerEnabled && !acIsOn) {
            val gTemp = snap.gpuTemp
            val gUse = snap.gpuUsage
            val hotLoad = gTemp != null && gUse != null &&
                gTemp > config.acMinGpuTemp && gUse > config.acMinGpuUsage
            if (hotLoad) {
                if (acConditionSinceSec == null) {
                    acConditionSinceSec = nowSec
                } else {
                    val elapsedAc = nowSec - acConditionSinceSec!!
                    val coolingAc = lastAcCommandAtSec != null && (nowSec - lastAcCommandAtSec!!) < config.cooldownSeconds
                    if (elapsedAc >= config.acSustainedSeconds && !coolingAc) {
                        turnOnAc = true
                        acIsOn = true
                        lastAcCommandAtSec = nowSec
                        acConditionSinceSec = null
                        val tag = if (config.dryRun) "[DRY-RUN]" else "[LIVE]"
                        val msg = "$tag ${config.acDeviceName} -> ON COOL ${config.acTargetTempC}°C (${elapsedAc}s)"
                        reasons.add(msg)
                        actionLog.add(0, msg)
                        if (actionLog.size > 20) actionLog.removeLast()
                    }
                }
            } else {
                acConditionSinceSec = null
            }
        } else {
            acConditionSinceSec = null
        }

        return SmartHomeDecision(
            fanSpeed = fanSpeedCmd,
            turnOnAc = turnOnAc,
            acMode = "COOL",
            acTempC = config.acTargetTempC,
            reason = reasons.joinToString(" | "),
            dryRun = config.dryRun
        )
    }
}
