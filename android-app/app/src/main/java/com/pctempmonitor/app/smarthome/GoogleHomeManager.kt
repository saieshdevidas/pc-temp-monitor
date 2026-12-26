package com.pctempmonitor.app.smarthome

import androidx.activity.ComponentActivity
import com.google.home.FactoryRegistry
import com.google.home.Home
import com.google.home.HomeClient
import com.google.home.HomeConfig
import com.google.home.HomeDevice
import com.google.home.PermissionsResultStatus
import com.google.home.PermissionsState
import com.google.home.matter.standard.FanControl
import com.google.home.matter.standard.FanDevice
import com.google.home.matter.standard.OnOff
import com.google.home.matter.standard.RoomAirConditionerDevice
import com.google.home.matter.standard.TemperatureMeasurement
import com.google.home.matter.standard.Thermostat
import com.google.home.matter.standard.ThermostatDevice
import com.google.home.matter.standard.ThermostatTrait
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch

/**
 * Real Google Home APIs Android SDK (play-services-home 17.12.0) integration:
 * connects Google account, reads AC room temperature, and controls AC power
 * and custom cooling setpoint (16–30°C) with fallbacks for cloud-bridged ACs.
 */
object GoogleHomeManager {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var homeClient: HomeClient? = null

    @Volatile
    private var acDevice: HomeDevice? = null

    private val _connected = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = _connected.asStateFlow()

    private val _status = MutableStateFlow("Tap Connect Google Home to link your AC")
    val status: StateFlow<String> = _status.asStateFlow()

    private val _roomTempC = MutableStateFlow<Double?>(null)
    val roomTempC: StateFlow<Double?> = _roomTempC.asStateFlow()

    private val _acName = MutableStateFlow<String?>(null)
    val acName: StateFlow<String?> = _acName.asStateFlow()

    private val _acIsOn = MutableStateFlow<Boolean?>(null)
    val acIsOn: StateFlow<Boolean?> = _acIsOn.asStateFlow()

    private val _acTargetTempC = MutableStateFlow<Int?>(null)
    val acTargetTempC: StateFlow<Int?> = _acTargetTempC.asStateFlow()

    private val _acMinTempC = MutableStateFlow(16)
    val acMinTempC: StateFlow<Int> = _acMinTempC.asStateFlow()

    private val _acMaxTempC = MutableStateFlow(30)
    val acMaxTempC: StateFlow<Int> = _acMaxTempC.asStateFlow()

    private val _deviceNames = MutableStateFlow<List<String>>(emptyList())
    val deviceNames: StateFlow<List<String>> = _deviceNames.asStateFlow()

    fun init(activity: ComponentActivity) {
        if (homeClient != null) return
        try {
            val registry = FactoryRegistry(
                traits = listOf(OnOff, Thermostat, TemperatureMeasurement, FanControl),
                types = listOf(RoomAirConditionerDevice, ThermostatDevice, FanDevice)
            )
            val config = HomeConfig(
                coroutineContext = Dispatchers.IO,
                factoryRegistryProvider = { registry }
            )
            val client = Home.getClient(context = activity.applicationContext, homeConfig = config)
            client.registerActivityResultCallerForPermissions(activity)
            homeClient = client
            _status.value = "Checking existing link..."
            checkExistingPermissions(client)
        } catch (t: Throwable) {
            _status.value = "Home SDK init failed: ${t.javaClass.simpleName}"
        }
    }

    private fun checkExistingPermissions(client: HomeClient) {
        scope.launch {
            try {
                val state = client.hasPermissions().firstOrNull()
                if (state == PermissionsState.GRANTED) {
                    _connected.value = true
                    _status.value = "Connected — syncing devices..."
                    refreshDevices()
                } else {
                    _connected.value = false
                    _status.value = "Ready"
                }
            } catch (_: Throwable) {
                _status.value = "Ready"
            }
        }
    }

    fun requestConnect() {
        val client = homeClient ?: run {
            _status.value = "Home SDK not initialized. Restart app."
            return
        }
        scope.launch {
            try {
                _status.value = "Opening Google account picker..."
                val result = client.requestPermissions(forceLaunch = true)
                when (result.status) {
                    PermissionsResultStatus.SUCCESS -> {
                        _connected.value = true
                        _status.value = "Scanning devices..."
                        refreshDevices()
                    }
                    PermissionsResultStatus.CANCELLED -> {
                        _status.value = "Permission cancelled"
                    }
                    PermissionsResultStatus.ERROR -> {
                        _status.value = "Permission error: ${result.errorMessage ?: "unknown"}"
                    }
                }
            } catch (t: Throwable) {
                _status.value = "Connect failed: ${t.message ?: t.javaClass.simpleName}"
            }
        }
    }

    fun refreshDevices() {
        val client = homeClient ?: return
        scope.launch {
            try {
                val allDevices = client.devices().list()
                _deviceNames.value = allDevices.map { it.name }.sorted()

                val foundAc = allDevices.firstOrNull {
                    it.name.contains("air conditioner", ignoreCase = true) ||
                        it.name.equals("Room air conditioner", ignoreCase = true) ||
                        it.name.contains(" AC", ignoreCase = true) ||
                        it.name.equals("AC", ignoreCase = true)
                } ?: allDevices.firstOrNull {
                    it.has(RoomAirConditionerDevice) || it.has(ThermostatDevice)
                }

                acDevice = foundAc
                if (foundAc == null) {
                    _acName.value = null
                    _status.value = "Connected (${allDevices.size} devices, no AC found)"
                    return@launch
                }

                _acName.value = foundAc.name
                readAcState(foundAc)
                _status.value = "Connected"
            } catch (t: Throwable) {
                _status.value = "Device sync failed: ${t.message ?: t.javaClass.simpleName}"
            }
        }
    }

    private suspend fun getAcType(device: HomeDevice) = when {
        device.has(RoomAirConditionerDevice) -> device.type(RoomAirConditionerDevice).firstOrNull()
        device.has(ThermostatDevice) -> device.type(ThermostatDevice).firstOrNull()
        else -> null
    }

    private suspend fun readAcState(device: HomeDevice) {
        try {
            val typeObj = getAcType(device) ?: return
            val therm = typeObj.trait(Thermostat)
            val onOff = typeObj.trait(OnOff)
            val tempMeas = typeObj.trait(TemperatureMeasurement)

            val localC = therm?.localTemperature?.let { it / 100.0 }
                ?: tempMeas?.measuredValue?.let { it / 100.0 }
            if (localC != null) _roomTempC.value = localC

            val minC = therm?.absMinCoolSetpointLimit?.let { (it / 100).coerceIn(10, 26) }
            val maxC = therm?.absMaxCoolSetpointLimit?.let { (it / 100).coerceIn(24, 35) }
            if (minC != null && maxC != null && minC < maxC) {
                _acMinTempC.value = minC
                _acMaxTempC.value = maxC
            }

            val coolTarget = therm?.occupiedCoolingSetpoint?.let { (it / 100).coerceIn(_acMinTempC.value, _acMaxTempC.value) }
            if (coolTarget != null) _acTargetTempC.value = coolTarget

            val mode = therm?.systemMode
            _acIsOn.value = when {
                onOff?.onOff != null -> onOff.onOff
                mode != null -> mode != ThermostatTrait.SystemModeEnum.Off
                else -> null
            }
        } catch (e: Exception) {
            _status.value = "AC state error: ${e.message}"
        }
    }

    fun setAcPower(on: Boolean) {
        val device = acDevice ?: run {
            _status.value = "No AC linked."
            return
        }
        scope.launch {
            try {
                // Always fetch a fresh type handle so stale state never forces a double tap
                val typeObj = getAcType(device) ?: run {
                    _status.value = "AC control unavailable on ${device.name}"
                    return@launch
                }

                val onOff = typeObj.trait(OnOff)
                val therm = typeObj.trait(Thermostat)

                val sent = sendPowerWithRetry(onOff, therm, on)
                if (sent) {
                    _acIsOn.value = on
                    _status.value = "AC ${if (on) "on" else "off"}"
                } else {
                    _status.value = "No power control trait on ${device.name}"
                }
            } catch (e: Exception) {
                _status.value = "AC power failed: ${e.message}"
            }
        }
    }

    private suspend fun sendPowerWithRetry(onOff: OnOff?, therm: Thermostat?, on: Boolean): Boolean {
        if (onOff != null) {
            try {
                if (on) onOff.on() else onOff.off()
                return true
            } catch (_: Exception) {
                // Cloud-bridged ACs sometimes drop the first wake command; retry once cleanly.
                delay(450L)
                if (on) onOff.on() else onOff.off()
                return true
            }
        }
        if (therm != null) {
            therm.update {
                setSystemMode(
                    if (on) ThermostatTrait.SystemModeEnum.Cool
                    else ThermostatTrait.SystemModeEnum.Off
                )
            }
            return true
        }
        return false
    }

    fun setAcCoolTemp(tempC: Int) {
        val device = acDevice ?: run {
            _status.value = "No AC linked."
            return
        }
        val clamped = tempC.coerceIn(_acMinTempC.value, _acMaxTempC.value)
        scope.launch {
            try {
                val typeObj = getAcType(device) ?: run {
                    _status.value = "Thermostat unavailable on ${device.name}"
                    return@launch
                }

                val onOff = typeObj.trait(OnOff)
                val therm = typeObj.trait(Thermostat)
                if (therm == null) {
                    _status.value = "Temperature control not supported on ${device.name}"
                    return@launch
                }

                // Ensure AC is ON first, and wait briefly so cloud bridge accepts the setpoint write
                if (onOff != null && _acIsOn.value != true) {
                    sendPowerWithRetry(onOff, therm, true)
                    _acIsOn.value = true
                    delay(600L)
                }

                // Strategy 1: Update cooling setpoint ONLY (avoid mixing setSystemMode which fails 0x0201)
                val targetRaw = (clamped * 100).toShort()
                var applied = false
                var lastErr: Exception? = null
                try {
                    therm.update {
                        setOccupiedCoolingSetpoint(targetRaw)
                    }
                    applied = true
                } catch (e: Exception) {
                    lastErr = e
                }

                // Strategy 2: Fallback to standard Matter setpointRaiseLower command (0.1°C steps -> tenths)
                if (!applied) {
                    val currentC = _acTargetTempC.value ?: (therm.occupiedCoolingSetpoint?.let { it / 100 })
                    if (currentC != null) {
                        val deltaTenths = ((clamped - currentC) * 10).coerceIn(-127, 127).toByte()
                        if (deltaTenths.toInt() != 0) {
                            try {
                                therm.setpointRaiseLower(
                                    mode = ThermostatTrait.SetpointRaiseLowerModeEnum.Cool,
                                    amount = deltaTenths
                                )
                                applied = true
                            } catch (e: Exception) {
                                lastErr = e
                            }
                        } else {
                            applied = true
                        }
                    }
                }

                // Strategy 3: Some ACs require Cool mode explicitly before accepting setpoint
                if (!applied) {
                    therm.update {
                        setSystemMode(ThermostatTrait.SystemModeEnum.Cool)
                    }
                    delay(400L)
                    therm.update {
                        setOccupiedCoolingSetpoint(targetRaw)
                    }
                    applied = true
                }

                if (applied) {
                    _acIsOn.value = true
                    _acTargetTempC.value = clamped
                    _status.value = "Set to ${clamped}°C"
                } else if (lastErr != null) {
                    throw lastErr
                }
            } catch (e: Exception) {
                val msg = e.message ?: e.javaClass.simpleName
                _status.value = if (msg.contains("0201")) {
                    "AC rejected ${clamped}°C (cloud bridge 0x0201). Try Sync, then retry."
                } else {
                    "AC temp failed: $msg"
                }
            }
        }
    }
}
