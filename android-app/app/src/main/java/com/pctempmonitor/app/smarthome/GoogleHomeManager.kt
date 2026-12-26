package com.pctempmonitor.app.smarthome

import android.content.Context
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch

/**
 * Real Google Home APIs Android SDK (play-services-home 17.12.0) integration
 * for the personal flavor: connects Google account, reads AC room temperature
 * (Thermostat.localTemperature / TemperatureMeasurement.measuredValue), and
 * controls "Room air conditioner" (ON/OFF + cooling setpoint).
 */
object GoogleHomeManager {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var homeClient: HomeClient? = null

    @Volatile
    private var acDevice: HomeDevice? = null

    private val _connected = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = _connected.asStateFlow()

    private val _status = MutableStateFlow("Tap Connect Google Home to link your AC & sensors")
    val status: StateFlow<String> = _status.asStateFlow()

    private val _roomTempC = MutableStateFlow<Double?>(null)
    val roomTempC: StateFlow<Double?> = _roomTempC.asStateFlow()

    private val _acName = MutableStateFlow<String?>(null)
    val acName: StateFlow<String?> = _acName.asStateFlow()

    private val _acIsOn = MutableStateFlow<Boolean?>(null)
    val acIsOn: StateFlow<Boolean?> = _acIsOn.asStateFlow()

    private val _acTargetTempC = MutableStateFlow<Int?>(null)
    val acTargetTempC: StateFlow<Int?> = _acTargetTempC.asStateFlow()

    private val _deviceNames = MutableStateFlow<List<String>>(emptyList())
    val deviceNames: StateFlow<List<String>> = _deviceNames.asStateFlow()

    fun init(activity: ComponentActivity) {
        if (homeClient != null) return
        try {
            // Register permissions caller synchronously, but do NOT block or crash on missing Play Services Home module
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
            _status.value = "Ready — tap Connect Google Home"
        } catch (t: Throwable) {
            _status.value = "Home SDK init: ${t.javaClass.simpleName}: ${t.message}"
        }
    }

    fun requestConnect() {
        val client = homeClient
        if (client == null) {
            _status.value = "Home SDK not initialized — restart app"
            return
        }
        scope.launch {
            try {
                _status.value = "Opening Google Home account picker..."
                val result = client.requestPermissions(forceLaunch = true)
                when (result.status) {
                    PermissionsResultStatus.SUCCESS -> {
                        _connected.value = true
                        _status.value = "Connected — scanning devices..."
                        refreshDevices()
                    }
                    PermissionsResultStatus.CANCELLED -> {
                        _status.value = "Google Home permission cancelled"
                    }
                    PermissionsResultStatus.ERROR -> {
                        _status.value = "Permission error: ${result.errorMessage ?: "unknown"}"
                    }
                }
            } catch (t: Throwable) {
                _status.value = "Connect failed: ${t.javaClass.simpleName}: ${t.message}"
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
                    _status.value = "Connected (${allDevices.size} device(s), no AC found)"
                    return@launch
                }

                _acName.value = foundAc.name
                readAcState(foundAc)
                _status.value = "Linked: ${foundAc.name} (${allDevices.size} device(s))"
            } catch (t: Throwable) {
                _status.value = "Device read failed: ${t.javaClass.simpleName}: ${t.message}"
            }
        }
    }

    private suspend fun readAcState(device: HomeDevice) {
        try {
            val typeObj = when {
                device.has(RoomAirConditionerDevice) -> device.type(RoomAirConditionerDevice).firstOrNull()
                device.has(ThermostatDevice) -> device.type(ThermostatDevice).firstOrNull()
                else -> null
            } ?: return

            val therm = typeObj.trait(Thermostat)
            val onOff = typeObj.trait(OnOff)
            val tempMeas = typeObj.trait(TemperatureMeasurement)

            val localC = therm?.localTemperature?.let { it / 100.0 }
                ?: tempMeas?.measuredValue?.let { it / 100.0 }
            if (localC != null) _roomTempC.value = localC

            val coolTarget = therm?.occupiedCoolingSetpoint?.let { it / 100 }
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
        val device = acDevice
        if (device == null) {
            _status.value = "No AC linked — tap Connect Google Home"
            return
        }
        scope.launch {
            try {
                val typeObj = when {
                    device.has(RoomAirConditionerDevice) -> device.type(RoomAirConditionerDevice).firstOrNull()
                    device.has(ThermostatDevice) -> device.type(ThermostatDevice).firstOrNull()
                    else -> null
                } ?: run {
                    _status.value = "AC trait unavailable on ${device.name}"
                    return@launch
                }

                val onOff = typeObj.trait(OnOff)
                val therm = typeObj.trait(Thermostat)
                if (onOff != null) {
                    // Use OnOff directly — avoids Matter Thermostat (0x0201) write errors on cloud ACs
                    if (on) onOff.on() else onOff.off()
                } else if (therm != null) {
                    therm.update {
                        setSystemMode(
                            if (on) ThermostatTrait.SystemModeEnum.Cool
                            else ThermostatTrait.SystemModeEnum.Off
                        )
                    }
                }
                _acIsOn.value = on
                _status.value = "${device.name} -> ${if (on) "ON" else "OFF"}"
            } catch (e: Exception) {
                _status.value = "AC command failed: ${e.message}"
            }
        }
    }

    fun setAcCoolTemp(tempC: Int) {
        val device = acDevice
        if (device == null) {
            _status.value = "No AC linked — tap Connect Google Home"
            return
        }
        scope.launch {
            try {
                val typeObj = when {
                    device.has(RoomAirConditionerDevice) -> device.type(RoomAirConditionerDevice).firstOrNull()
                    device.has(ThermostatDevice) -> device.type(ThermostatDevice).firstOrNull()
                    else -> null
                } ?: run {
                    _status.value = "Thermostat trait unavailable on ${device.name}"
                    return@launch
                }

                val onOff = typeObj.trait(OnOff)
                val therm = typeObj.trait(Thermostat)
                if (onOff != null && _acIsOn.value != true) {
                    onOff.on()
                }
                if (therm != null) {
                    val alreadyCool = therm.systemMode == ThermostatTrait.SystemModeEnum.Cool
                    therm.update {
                        if (!alreadyCool) setSystemMode(ThermostatTrait.SystemModeEnum.Cool)
                        setOccupiedCoolingSetpoint((tempC * 100).toShort())
                    }
                    _acIsOn.value = true
                    _acTargetTempC.value = tempC
                    _status.value = "${device.name} -> ${tempC}°C"
                } else {
                    _status.value = "Thermostat not supported on ${device.name}"
                }
            } catch (e: Exception) {
                _status.value = "AC temp command failed: ${e.message}"
            }
        }
    }
}
