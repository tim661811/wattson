package dev.wattson.app

import android.bluetooth.BluetoothDevice
import android.content.Context
import android.util.Log
import dev.wattson.handler.DeviceHandler
import dev.wattson.protocol.Handshake
import dev.wattson.protocol.HandshakeResult
import dev.wattson.protocol.Packet
import dev.wattson.protocol.Session
import dev.wattson.protocol.TimeSync
import dev.wattson.state.ConnectionPhase
import dev.wattson.state.DeviceFleetStateStore
import dev.wattson.state.ReconnectBackoff
import java.security.GeneralSecurityException
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Owns one EcoFlow device for the service's lifetime: connect, run the
 * [Handshake], stream heartbeats through this device's [DeviceHandler], answer
 * time requests, and reconnect with backoff when the link drops. All state goes
 * through the [DeviceFleetStateStore]; this class holds no UI-visible state.
 *
 * All mutable state is confined to the main thread: every BLE callback hops onto
 * [scope] (a main-thread scope) before touching coordinator state, so
 * connect/teardown/reconnect transitions are serialized and cannot race each
 * other. The hop preserves per-device callback order (one queue).
 */
class DeviceCoordinator(
    private val context: Context,
    private val device: BluetoothDevice,
    private val serial: String,
    private val handler: DeviceHandler,
    private val userId: String,
    private val stateStore: DeviceFleetStateStore,
    private val scope: CoroutineScope,
) {
    private var handshake: Handshake? = null
    private var session: Session? = null
    private var connection: BleConnection? = null
    private var stopped = false
    private var adapterDown = false
    private val backoff = ReconnectBackoff()
    private var reconnectJob: Job? = null

    fun start() {
        connect(ConnectionPhase.CONNECTING)
    }

    fun stop() {
        stopped = true
        reconnectJob?.cancel()
        connection?.close()
        connection = null
        session = null
        handshake = null
        stateStore.onPhase(serial, ConnectionPhase.DISCONNECTED, "stopped")
    }

    /**
     * The Bluetooth adapter died. Adapter death does NOT reliably deliver a
     * per-connection onConnectionStateChange (observed on real hardware: one
     * device's coordinator kept claiming a live session), so treat it as a
     * disconnect explicitly and stop retrying until the adapter returns;
     * connectGatt while the adapter is off cannot succeed.
     */
    fun onAdapterDown() {
        adapterDown = true
        reconnectJob?.cancel()
        reconnectJob = null
        connection?.close()
        connection = null
        session = null
        handshake = null
        if (!stopped) stateStore.onPhase(serial, ConnectionPhase.RECONNECTING, "bluetooth is off")
    }

    /** The adapter is back: reconnect immediately with a fresh backoff. */
    fun onAdapterUp() {
        adapterDown = false
        if (stopped) return
        backoff.reset()
        connect(ConnectionPhase.RECONNECTING)
    }

    private fun connect(reportedPhase: ConnectionPhase) {
        if (stopped || adapterDown) return
        stateStore.onPhase(serial, reportedPhase)
        session = null
        handshake = Handshake(userId, serial)
        val newConnection = BleConnection(
            context = context,
            device = device,
            // GATT callbacks arrive on binder threads; hop to the main-thread scope so
            // every coordinator state transition is serialized on one thread. Each
            // callback carries the connection that fired it, because late callbacks
            // from an already-replaced connection (adapter cycles deliver them
            // unreliably and out of order) must not touch the current one's state.
            onReady = { source -> scope.launch { onTransportReady(source) } },
            onNotify = { source, notificationBytes -> scope.launch { onNotify(source, notificationBytes) } },
            onClosed = { source, reason -> scope.launch { onClosed(source, reason) } },
        )
        connection = newConnection
        if (!newConnection.connect()) {
            // No GATT client means no callbacks will ever fire; without this retry
            // path the coordinator would strand in RECONNECTING forever.
            connection = null
            stateStore.onPhase(serial, ConnectionPhase.RECONNECTING, "could not open a GATT client")
            scheduleReconnect()
        }
    }

    private fun onTransportReady(source: BleConnection) {
        if (source !== connection) return // late callback from a replaced connection
        val activeHandshake = handshake ?: return
        stateStore.onPhase(serial, ConnectionPhase.HANDSHAKING)
        writeOrReconnect(activeHandshake.start())
    }

    private fun onNotify(source: BleConnection, bytes: ByteArray) {
        if (stopped || source !== connection) return
        val activeSession = session
        if (activeSession != null) {
            // A corrupted frame must not kill the link: drop it and keep streaming.
            val frames = try {
                activeSession.receiveRaw(bytes)
            } catch (decryptError: GeneralSecurityException) {
                Log.w(TAG, "$serial: dropping undecryptable frame: ${decryptError.message}")
                return
            }
            processFrames(frames)
            return
        }

        when (val result = handshake?.onReceive(bytes)) {
            is HandshakeResult.Send -> writeOrReconnect(result.frame)
            is HandshakeResult.Authenticated -> {
                session = result.session
                backoff.reset()
                stateStore.onPhase(serial, ConnectionPhase.AUTHENTICATED)
                // Heartbeats can arrive bundled with the auth reply; don't drop them.
                processFrames(result.pendingFrames)
            }
            is HandshakeResult.Failed -> {
                stateStore.onPhase(serial, ConnectionPhase.RECONNECTING, "handshake failed: ${result.reason}")
                connection?.close()
                scheduleReconnect()
            }
            HandshakeResult.NeedMoreData, null -> Unit
        }
    }

    private fun processFrames(frames: List<ByteArray>) {
        if (frames.isEmpty()) return
        stateStore.onReadings(serial, frames.flatMap(handler::parse))
        // The device may ask the host for the time after auth (the Alternator does);
        // ha-ef-ble answers with three time packets, so we do too. The plain fromBytes
        // here is safe despite per-device XOR quirks: a genuine time request has an
        // EMPTY payload (nothing to unmask), and isTimeRequest checks exactly that.
        if (frames.mapNotNull { Packet.fromBytes(it) }.any(TimeSync::isTimeRequest)) {
            replyWithTime()
        }
    }

    private fun replyWithTime() {
        val activeSession = session ?: return
        val now = Instant.now()
        val timezoneOffsetHours = ZoneId.systemDefault().rules.getOffset(now).totalSeconds / 3600.0
        TimeSync.replyPackets(now.epochSecond, timezoneOffsetHours).forEach { packet ->
            if (connection?.write(activeSession.encrypt(packet)) != true) {
                Log.w(TAG, "$serial: time-sync write failed")
            }
        }
    }

    private fun writeOrReconnect(frame: ByteArray) {
        if (connection?.write(frame) != true) {
            stateStore.onPhase(serial, ConnectionPhase.RECONNECTING, "BLE write failed")
            connection?.close()
            scheduleReconnect()
        }
    }

    private fun onClosed(source: BleConnection, reason: String) {
        // A late disconnect from an already-replaced connection must not tear down
        // the CURRENT one (the flap this guard prevents was found in review of the
        // adapter-cycle fix); just make sure the old client is released.
        if (source !== connection) {
            source.close()
            return
        }
        // Release the GATT client even on device-initiated disconnects, or it leaks across
        // retries. BluetoothGatt.close() does not deliver onConnectionStateChange, so the
        // explicit close() calls in the failure paths cannot re-enter this method; only
        // real disconnects land here. Do not "simplify" close() to disconnect(): that
        // would re-enter and double-schedule the reconnect.
        connection?.close()
        connection = null
        session = null
        // Also drop the handshake: a notification queued just before this disconnect
        // would otherwise feed the dead handshake's state machine. With it nulled,
        // that stale onNotify is a clean no-op.
        handshake = null
        if (stopped) return
        stateStore.onPhase(serial, ConnectionPhase.RECONNECTING, reason)
        scheduleReconnect()
    }

    private fun scheduleReconnect() {
        // main-confined, so this check-then-act cannot race; adapterDown pauses
        // retries entirely until onAdapterUp kicks a fresh connect.
        if (stopped || adapterDown || reconnectJob?.isActive == true) return
        reconnectJob = scope.launch {
            delay(backoff.nextDelayMillis())
            if (!stopped) connect(ConnectionPhase.RECONNECTING)
        }
    }

    private companion object {
        const val TAG = "DeviceCoordinator"
    }
}
