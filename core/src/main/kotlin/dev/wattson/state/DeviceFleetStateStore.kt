package dev.wattson.state

import dev.wattson.dashboard.DerivedReadingRegistry
import dev.wattson.handler.Reading
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class ConnectionPhase {
    DISCOVERED,
    CONNECTING,
    HANDSHAKING,
    AUTHENTICATED,
    RECONNECTING,
    DISCONNECTED,
}

data class DeviceState(
    val serial: String,
    val deviceId: String,
    val displayName: String,
    val phase: ConnectionPhase,
    val statusMessage: String? = null,
    /** Latest value per reading key; heartbeats carry different subsets, so merge. */
    val readings: Map<String, Reading> = emptyMap(),
    /** Epoch millis of the most recent [onReadings]; null until the first reading. */
    val lastReadingAt: Long? = null,
)

/**
 * L4: the single source of truth for every connected device's state. The
 * foreground service's coordinators write to it (currently from their
 * main-confined scope, but all mutation goes through StateFlow.update, which
 * is an atomic CAS loop, so the store stays correct under any writer
 * threading); the phone, tablet, and (Phase 3) Android Auto surfaces all
 * collect from it, so they can never disagree.
 */
class DeviceFleetStateStore(private val now: () -> Long = System::currentTimeMillis) {
    private val devicesFlow = MutableStateFlow<Map<String, DeviceState>>(emptyMap())

    val devices: StateFlow<Map<String, DeviceState>> = devicesFlow.asStateFlow()

    fun onDiscovered(serial: String, deviceId: String, displayName: String) {
        devicesFlow.update { current ->
            if (serial in current) {
                current
            } else {
                current + (serial to DeviceState(serial, deviceId, displayName, ConnectionPhase.DISCOVERED))
            }
        }
    }

    fun onPhase(serial: String, phase: ConnectionPhase, statusMessage: String? = null) {
        devicesFlow.update { current ->
            val device = current[serial] ?: return@update current
            current + (serial to device.copy(phase = phase, statusMessage = statusMessage))
        }
    }

    fun onReadings(serial: String, incoming: List<Reading>) {
        if (incoming.isEmpty()) return
        val stampedAt = now()
        devicesFlow.update { current ->
            val device = current[serial] ?: return@update current
            current + (serial to device.copy(
                readings = device.readings + incoming.associateBy { it.key },
                lastReadingAt = stampedAt,
            ))
        }
    }

    companion object {
        /**
         * The flattened `"deviceId:readingKey"` map the dashboard binds tiles
         * against, with derived readings applied. Pure so UIs can map the
         * [devices] flow through it without a coroutine scope here.
         */
        fun flattenReadings(devices: Map<String, DeviceState>): Map<String, Reading> {
            val namespaced = devices.values
                .flatMap { device -> device.readings.map { (key, reading) -> "${device.deviceId}:$key" to reading } }
                .toMap()
            return DerivedReadingRegistry.applyAll(namespaced)
        }
    }
}
