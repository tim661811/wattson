// app/src/main/kotlin/dev/wattson/app/FleetCoordinator.kt
package dev.wattson.app

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import dev.wattson.handler.DeviceHandlerRegistry
import dev.wattson.state.DeviceFleetStateStore
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope

/**
 * Scans for EcoFlow advertisements and spins up one [DeviceCoordinator] per
 * recognized device. The scan stays on (low power) for the service's lifetime:
 * recognized serials are deduped, and per-device reconnects go straight to the
 * retained BluetoothDevice rather than back through the scanner.
 *
 * Permission note: BLUETOOTH_SCAN/CONNECT are granted during onboarding, before
 * the service (and therefore this class) ever starts.
 */
@SuppressLint("MissingPermission")
class FleetCoordinator(
    private val context: Context,
    private val userId: String,
    private val stateStore: DeviceFleetStateStore,
    private val scope: CoroutineScope,
) {
    private val bluetoothManager = context.getSystemService(BluetoothManager::class.java)
    private val coordinatorsBySerial = ConcurrentHashMap<String, DeviceCoordinator>()

    fun start() {
        val scanner = bluetoothManager?.adapter?.bluetoothLeScanner ?: return
        val filter = ScanFilter.Builder()
            .setManufacturerData(BleUuids.MANUFACTURER_ID, ByteArray(0))
            .build()
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_POWER)
            .build()
        scanner.startScan(listOf(filter), settings, scanCallback)
    }

    fun stop() {
        bluetoothManager?.adapter?.bluetoothLeScanner?.stopScan(scanCallback)
        coordinatorsBySerial.values.forEach { it.stop() }
        coordinatorsBySerial.clear()
    }

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val manufacturerData = result.scanRecord?.getManufacturerSpecificData(BleUuids.MANUFACTURER_ID) ?: return
            val serial = parseSerial(manufacturerData) ?: return
            val handler = DeviceHandlerRegistry.handlerFor(serial) ?: return
            coordinatorsBySerial.computeIfAbsent(serial) {
                stateStore.onDiscovered(serial, handler.deviceId, handler.displayName)
                DeviceCoordinator(context, result.device, serial, handler, userId, stateStore, scope)
                    .also { it.start() }
            }
        }
    }

    private fun parseSerial(manufacturerData: ByteArray): String? {
        // Layout (rabits/ef-ble-reverse): one leading byte, then the 16-byte ASCII serial.
        if (manufacturerData.size < 17) return null
        return manufacturerData.copyOfRange(1, 17).toString(Charsets.US_ASCII).trim(' ')
    }
}
