package dev.wattson.app

import android.annotation.SuppressLint
import android.app.Application
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import androidx.lifecycle.AndroidViewModel
import dev.wattson.handler.Delta3PlusHandler
import dev.wattson.handler.Reading
import dev.wattson.protocol.Handshake
import dev.wattson.protocol.HandshakeResult
import dev.wattson.protocol.Packet
import dev.wattson.protocol.Session
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class Phase { IDLE, SCANNING, CONNECTING, HANDSHAKING, AUTHENTICATED, ERROR }

data class WattsonUiState(
    val phase: Phase = Phase.IDLE,
    val serial: String? = null,
    val message: String? = null,
    val readings: List<Reading> = emptyList(),
    val packetLog: List<String> = emptyList(),
)

/**
 * Drives one end-to-end attempt for the Phase 1 spike: scan for an EcoFlow device,
 * connect, run the [Handshake] over a [BleConnection], and once authenticated stream
 * the decrypted [Packet]s into the UI. The whole point is to prove the protocol port
 * reaches "auth success" against real firmware, so this surfaces every step as state.
 *
 * No persistence: the User ID lives only in memory for the duration of the attempt.
 */
@SuppressLint("MissingPermission")
class WattsonViewModel(application: Application) : AndroidViewModel(application) {
    private val state = MutableStateFlow(WattsonUiState())
    val uiState: StateFlow<WattsonUiState> = state.asStateFlow()

    private val bluetoothManager = application.getSystemService(BluetoothManager::class.java)

    // Written from the main thread (start/stop) and from BLE binder threads (scan + GATT callbacks).
    @Volatile private var userId: String? = null
    @Volatile private var handshake: Handshake? = null
    @Volatile private var session: Session? = null
    @Volatile private var connection: BleConnection? = null
    @Volatile private var handshakeStep = 0
    private val delta3Handler = Delta3PlusHandler()

    /** Scan results arrive in bursts before stopScan takes effect; connect to only one. */
    private val connectInitiated = java.util.concurrent.atomic.AtomicBoolean(false)

    fun start(enteredUserId: String) {
        stop()
        userId = enteredUserId
        val scanner = bluetoothManager?.adapter?.bluetoothLeScanner
        if (scanner == null) {
            state.update { WattsonUiState(phase = Phase.ERROR, message = "Bluetooth is off or unavailable") }
            return
        }
        state.update { WattsonUiState(phase = Phase.SCANNING) }
        val filter = ScanFilter.Builder()
            .setManufacturerData(BleUuids.MANUFACTURER_ID, ByteArray(0))
            .build()
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()
        scanner.startScan(listOf(filter), settings, scanCallback)
    }

    fun stop() {
        bluetoothManager?.adapter?.bluetoothLeScanner?.stopScan(scanCallback)
        connection?.close()
        connection = null
        session = null
        handshake = null
        handshakeStep = 0
        connectInitiated.set(false)
    }

    override fun onCleared() {
        stop()
    }

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val manufacturerData = result.scanRecord?.getManufacturerSpecificData(BleUuids.MANUFACTURER_ID) ?: return
            val serial = parseSerial(manufacturerData) ?: return
            if (!connectInitiated.compareAndSet(false, true)) return
            bluetoothManager?.adapter?.bluetoothLeScanner?.stopScan(this)
            connectTo(result.device, serial)
        }

        override fun onScanFailed(errorCode: Int) {
            state.update { it.copy(phase = Phase.ERROR, message = "Scan failed (code $errorCode)") }
        }
    }

    private fun connectTo(device: android.bluetooth.BluetoothDevice, serial: String) {
        val currentUserId = userId ?: return
        state.update { it.copy(phase = Phase.CONNECTING, serial = serial, message = device.address) }
        handshake = Handshake(currentUserId, serial)
        connection = BleConnection(
            context = getApplication(),
            device = device,
            onReady = ::onTransportReady,
            onNotify = ::onNotify,
            onClosed = ::onClosed,
        ).also { it.connect() }
    }

    private fun onTransportReady() {
        val activeHandshake = handshake ?: return
        val activeConnection = connection ?: return
        handshakeStep = 1
        state.update { it.copy(phase = Phase.HANDSHAKING, message = "step 1: key exchange") }
        writeOrFail(activeConnection, activeHandshake.start())
    }

    private fun onNotify(bytes: ByteArray) {
        val activeSession = session
        if (activeSession != null) {
            displayDecryptedFrames(activeSession.receiveRaw(bytes))
            return
        }

        when (val result = handshake?.onReceive(bytes)) {
            is HandshakeResult.Send -> {
                handshakeStep += 1
                state.update { it.copy(message = "step $handshakeStep: negotiating") }
                connection?.let { writeOrFail(it, result.frame) }
            }
            is HandshakeResult.Authenticated -> {
                session = result.session
                state.update { it.copy(phase = Phase.AUTHENTICATED, message = "auth success") }
                // Heartbeats can arrive bundled with the auth reply; don't drop them.
                displayDecryptedFrames(result.pendingFrames)
            }
            is HandshakeResult.Failed -> {
                state.update { it.copy(phase = Phase.ERROR, message = result.reason) }
                connection?.close()
                connection = null
            }
            HandshakeResult.NeedMoreData, null -> Unit
        }
    }

    private fun writeOrFail(activeConnection: BleConnection, frame: ByteArray) {
        if (!activeConnection.write(frame)) {
            // The attempt is dead; release the link so the official app isn't blocked either.
            activeConnection.close()
            connection = null
            state.update { it.copy(phase = Phase.ERROR, message = "BLE write failed (step $handshakeStep)") }
        }
    }

    private fun displayDecryptedFrames(decryptedFrames: List<ByteArray>) {
        val newReadings = decryptedFrames.flatMap(delta3Handler::parse)
        // For the raw-frame log only; the handler owns the XOR quirk for decoding.
        val packets = decryptedFrames.mapNotNull { Packet.fromBytes(it, isXor = true) }
        if (packets.isEmpty() && newReadings.isEmpty()) return
        val rendered = packets.map(::renderPacket)
        state.update { current ->
            current.copy(
                readings = mergeReadings(current.readings, newReadings),
                packetLog = (rendered + current.packetLog).take(MAX_LOG_LINES),
            )
        }
    }

    private fun onClosed(reason: String) {
        // Release the GATT client even on device-initiated disconnects, or it leaks across retries.
        connection?.close()
        connection = null
        state.update {
            if (it.phase == Phase.AUTHENTICATED) it.copy(message = reason)
            else it.copy(phase = Phase.ERROR, message = reason)
        }
    }

    private fun parseSerial(manufacturerData: ByteArray): String? {
        // Layout (rabits/ef-ble-reverse): one leading byte, then the 16-byte ASCII serial.
        if (manufacturerData.size < 17) return null
        return manufacturerData.copyOfRange(1, 17).toString(Charsets.US_ASCII).trim(' ')
    }

    /** Latest value per reading key (heartbeats carry different subsets), in a stable display order. */
    private fun mergeReadings(existing: List<Reading>, incoming: List<Reading>): List<Reading> {
        if (incoming.isEmpty()) return existing
        val byKey = LinkedHashMap<String, Reading>()
        existing.forEach { byKey[it.key] = it }
        incoming.forEach { byKey[it.key] = it }
        return byKey.values.sortedBy { READING_ORDER.indexOf(it.key).let { index -> if (index < 0) Int.MAX_VALUE else index } }
    }

    private fun renderPacket(packet: Packet): String {
        val payloadHex = packet.payload.take(32).joinToString("") { "%02x".format(it) }
        val suffix = if (packet.payload.size > 32) "..." else ""
        return "src=0x%02x cmd=%02x/%02x len=%d %s%s".format(
            packet.src, packet.cmdSet, packet.cmdId, packet.payload.size, payloadHex, suffix,
        )
    }

    companion object {
        private const val MAX_LOG_LINES = 50
        private val READING_ORDER = listOf(
            "battery_soc",
            "input_power",
            "output_power",
            "charge_remaining_minutes",
            "discharge_remaining_minutes",
        )
    }
}
