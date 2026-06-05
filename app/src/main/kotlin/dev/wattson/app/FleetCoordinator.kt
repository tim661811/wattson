package dev.wattson.app

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.util.Log
import androidx.core.content.ContextCompat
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
 * Adapter lifecycle: a Bluetooth off/on cycle kills the scan AND every GATT
 * connection, but delivers no reliable per-connection callbacks (observed on
 * real hardware). The fleet therefore listens for adapter state changes itself:
 * adapter-off pauses every coordinator, adapter-on restarts the scan and kicks
 * every coordinator into an immediate reconnect.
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
    private var started = false
    private var adapterDown = false

    fun start() {
        if (started) return
        started = true
        ContextCompat.registerReceiver(
            context,
            adapterStateReceiver,
            IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        startScan()
    }

    fun stop() {
        stopped = true
        // Guarded so a stop without (or after) start cannot throw from unregister.
        if (started) {
            started = false
            context.unregisterReceiver(adapterStateReceiver)
        }
        bluetoothManager?.adapter?.bluetoothLeScanner?.stopScan(scanCallback)
        coordinatorsBySerial.values.forEach { it.stop() }
        coordinatorsBySerial.clear()
    }

    private fun startScan() {
        val scanner = bluetoothManager?.adapter?.bluetoothLeScanner
        if (scanner == null) {
            // Visible, not silent: with no scanner (adapter off, or ON broadcast ahead
            // of LE readiness) new devices stay undiscovered until the next adapter
            // cycle; known devices still reconnect directly.
            Log.w(TAG, "no LE scanner available; discovery scan not started")
            return
        }
        val filter = ScanFilter.Builder()
            .setManufacturerData(BleUuids.MANUFACTURER_ID, ByteArray(0))
            .build()
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_POWER)
            .build()
        scanner.startScan(listOf(filter), settings, scanCallback)
    }

    private val adapterStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(receiverContext: Context, intent: Intent) {
            val adapterState = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
            // Broadcasts arrive on the main thread already, but launch anyway so the
            // ordering with hopped scan/GATT callbacks stays one single queue.
            scope.launch {
                when (adapterState) {
                    BluetoothAdapter.STATE_TURNING_OFF, BluetoothAdapter.STATE_OFF -> onAdapterDown()
                    BluetoothAdapter.STATE_ON -> onAdapterUp()
                }
            }
        }
    }

    private fun onAdapterDown() {
        if (stopped || adapterDown) return
        adapterDown = true
        // The scan registration died with the adapter; the coordinators must not
        // keep burning reconnect attempts that cannot succeed.
        coordinatorsBySerial.values.forEach { it.onAdapterDown() }
    }

    private fun onAdapterUp() {
        if (stopped || !adapterDown) return
        adapterDown = false
        startScan()
        coordinatorsBySerial.values.forEach { it.onAdapterUp() }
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

    private companion object {
        const val TAG = "FleetCoordinator"
    }
}
