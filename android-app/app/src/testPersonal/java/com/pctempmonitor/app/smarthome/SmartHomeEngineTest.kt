package com.pctempmonitor.app.smarthome

import com.pctempmonitor.app.model.TelemetrySnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartHomeEngineTest {

    @Test
    fun fanSpeedRespectsSustainedDurationAndCooldown() {
        val engine = SmartHomeEngine(SmartHomeConfig(dryRun = true, acTriggerEnabled = false))
        val idle = TelemetrySnapshot(cpuTemp = 45.0, gpuTemp = 42.0, cpuUsage = 15.0, gpuUsage = 10.0)
        // Feed every 20s (< 30s gap limit) up to 119s -> still no command
        for (t in 0L..100L step 20L) {
            assertNull(engine.evaluate(idle, t).fanSpeed)
        }
        assertNull(engine.evaluate(idle, 119).fanSpeed)
        assertEquals(2, engine.evaluate(idle, 120).fanSpeed)

        val mod = TelemetrySnapshot(cpuTemp = 50.0, gpuTemp = 58.0, cpuUsage = 40.0, gpuUsage = 50.0)
        for (t in 130L..410L step 20L) {
            assertNull(engine.evaluate(mod, t).fanSpeed)
        }
        assertNull(engine.evaluate(mod, 419).fanSpeed) // cooldown until 420
        assertEquals(3, engine.evaluate(mod, 420).fanSpeed)
    }

    @Test
    fun acTriggerRequiresBothThresholdsForFiveMinutes() {
        val engine = SmartHomeEngine(SmartHomeConfig(dryRun = true, acTriggerEnabled = true))
        val hotIdle = TelemetrySnapshot(gpuTemp = 83.0, gpuUsage = 40.0)
        for (t in 0L..400L step 20L) {
            assertFalse(engine.evaluate(hotIdle, t).turnOnAc)
        }

        val hotLoad = TelemetrySnapshot(gpuTemp = 84.0, gpuUsage = 95.0)
        for (t in 500L..780L step 20L) {
            assertFalse(engine.evaluate(hotLoad, t).turnOnAc)
        }
        assertFalse(engine.evaluate(hotLoad, 799).turnOnAc)
        val dec = engine.evaluate(hotLoad, 800)
        assertTrue(dec.turnOnAc)
        assertTrue(dec.dryRun)
        assertEquals(24, dec.acTempC)
    }
}
