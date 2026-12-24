package com.pctempmonitor.app.smarthome

import android.util.Log

/**
 * Bridge for Google Home APIs targeting:
 * - "Gaming Room Fan" (Atomberg smart fan)
 * - "Room air conditioner"
 *
 * Dry-Run Mode is enabled by default until Google Home SDK OAuth & device IDs are linked.
 */
object GoogleHomeBridge {
    private const val TAG = "GoogleHomeBridge"
    val engine = SmartHomeEngine(SmartHomeConfig(dryRun = true))

    fun setFanSpeed(speed: Int, dryRun: Boolean = engine.config.dryRun): String {
        val msg = if (dryRun) {
            "[DRY-RUN] Would set '${engine.config.fanDeviceName}' -> speed $speed"
        } else {
            "[PENDING OAUTH] Link Google Home Developer project to control '${engine.config.fanDeviceName}'"
        }
        Log.i(TAG, msg)
        return msg
    }

    fun turnOnAcCool(tempC: Int = 24, dryRun: Boolean = engine.config.dryRun): String {
        val msg = if (dryRun) {
            "[DRY-RUN] Would turn ON '${engine.config.acDeviceName}' (COOL $tempC°C)"
        } else {
            "[PENDING OAUTH] Link Google Home Developer project to control '${engine.config.acDeviceName}'"
        }
        Log.i(TAG, msg)
        return msg
    }
}
