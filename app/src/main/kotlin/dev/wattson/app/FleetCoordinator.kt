// app/src/main/kotlin/dev/wattson/app/FleetCoordinator.kt
package dev.wattson.app

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import dev.wattson.handler.DeviceHandler
import dev.wattson.handler.DeviceHandlerRegistry
import dev.wattson.state.DeviceFleetStateStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Scans for EcoFlow advertisements and spins up one [DeviceCoordinator] per
 * recognized device. The scan stays on (low power) for the service's lifetime:
 * recognized serials are deduped, and per-device reconnects go straight to the
 * retained BluetoothDevice rather than back through the scanner. Scan callbacks
 * hop onto the main-thread [scope] before touching the coordinator map, so fleet
 * state is single-threaded.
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
    private val coordinatorsBySerial = LinkedHashMap<String, DeviceCoordinator>()
    private var stopped = false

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
        stopped = true
        bluetoothManager?.adapter?.bluetoothLeScanner?.stopScan(scanCallback)
        coordinatorsBySerial.values.forEach { it.stop() }
        coordinatorsBySerial.clear()
    }

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val manufacturerData = result.scanRecord?.getManufacturerSpecificData(BleUuids.MANUFACTURER_ID) ?: return
            val serial = parseSerial(manufacturerData) ?: return
            val handler = DeviceHandlerRegistry.handlerFor(serial) ?: return
            // Scan results arrive on a binder thread; hop to the main-thread scope so the
            // coordinator map and all coordinator state stay single-threaded.
            scope.launch { onDeviceFound(serial, handler, result.device) }
        }
    }

    private fun onDeviceFound(serial: String, handler: DeviceHandler, device: BluetoothDevice) {
        if (stopped || serial in coordinatorsBySerial) return
        stateStore.onDiscovered(serial, handler.deviceId, handler.displayName)
        coordinatorsBySerial[serial] = DeviceCoordinator(context, device, serial, handler, userId, stateStore, scope)
            .also { it.start() }
    }

    private fun parseSerial(manufacturerData: ByteArray): String? {
        // Layout (rabits/ef-ble-reverse): one leading byte, then the 16-byte ASCII serial.
        if (manufacturerData.size < 17) return null
        return manufacturerData.copyOfRange(1, 17).toString(Charsets.US_ASCII).trim(' ')
    }
}
