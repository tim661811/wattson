package dev.wattson.app

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.util.Log

/**
 * L1 BLE transport for one EcoFlow device: opens a GATT connection, raises the MTU
 * so a whole handshake frame fits in a single write, enables notifications on the
 * notify characteristic, and exposes a [write] that the protocol layer drives.
 *
 * Device-agnostic by design: it deals in bytes and the two EcoFlow characteristic
 * UUIDs, not in Delta 3s. Permission checks (BLUETOOTH_CONNECT) are the caller's
 * responsibility; the activity requests them before constructing this.
 *
 * GATT callbacks arrive on a binder thread. This class only forwards bytes; the
 * caller is responsible for any thread-safety of the state it mutates in response.
 */
@SuppressLint("MissingPermission")
class BleConnection(
    private val context: Context,
    private val device: BluetoothDevice,
    private val onReady: (source: BleConnection) -> Unit,
    private val onNotify: (source: BleConnection, frame: ByteArray) -> Unit,
    private val onClosed: (source: BleConnection, reason: String) -> Unit,
) {
    private var gatt: BluetoothGatt? = null
    private var writeCharacteristic: BluetoothGattCharacteristic? = null

    /**
     * Open the GATT client. Returns false when the platform refused to create one
     * (connectGatt returns null with the adapter off or dying); in that case no
     * callback will ever fire, so the caller must schedule its own retry instead
     * of waiting forever.
     */
    fun connect(): Boolean {
        gatt = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
        return gatt != null
    }

    fun close() {
        gatt?.close()
        gatt = null
    }

    /**
     * Write one complete transport frame to the device. Requires [onReady] to have fired.
     * Returns false when the write could not even be issued, so the caller can surface
     * the failure instead of silently stalling mid-handshake.
     */
    fun write(frame: ByteArray): Boolean {
        val activeGatt = gatt ?: return false
        val characteristic = writeCharacteristic ?: return false
        val writeType =
            if (characteristic.properties and BluetoothGattCharacteristic.PROPERTY_WRITE != 0) {
                BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            } else {
                BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
            }
        val status = activeGatt.writeCharacteristic(characteristic, frame, writeType)
        if (status != BluetoothGatt.GATT_SUCCESS) {
            Log.w(TAG, "writeCharacteristic returned status $status")
            return false
        }
        return true
    }

    private val callback = object : android.bluetooth.BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            when (newState) {
                BluetoothProfile.STATE_CONNECTED -> {
                    // Raise the MTU first: handshake frames exceed the default 23-byte ATT MTU.
                    gatt.requestMtu(MAX_MTU)
                }
                BluetoothProfile.STATE_DISCONNECTED -> onClosed(this@BleConnection, "disconnected (status $status)")
            }
        }

        override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
            gatt.discoverServices()
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                onClosed(this@BleConnection, "service discovery failed (status $status)")
                return
            }
            val notifyCharacteristic = findCharacteristic(gatt, BleUuids.NOTIFY_CHARACTERISTIC)
            writeCharacteristic = findCharacteristic(gatt, BleUuids.WRITE_CHARACTERISTIC)
            if (notifyCharacteristic == null || writeCharacteristic == null) {
                onClosed(this@BleConnection, "EcoFlow characteristics not found")
                return
            }
            gatt.setCharacteristicNotification(notifyCharacteristic, true)
            val descriptor = notifyCharacteristic.getDescriptor(BleUuids.CLIENT_CONFIG_DESCRIPTOR)
            if (descriptor == null) {
                onClosed(this@BleConnection, "notify descriptor missing")
                return
            }
            gatt.writeDescriptor(descriptor, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
        }

        override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            if (descriptor.uuid == BleUuids.CLIENT_CONFIG_DESCRIPTOR) {
                if (status == BluetoothGatt.GATT_SUCCESS) onReady(this@BleConnection) else onClosed(this@BleConnection, "enabling notifications failed (status $status)")
            }
        }

        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
        ) {
            if (characteristic.uuid == BleUuids.NOTIFY_CHARACTERISTIC) onNotify(this@BleConnection, value)
        }
    }

    private fun findCharacteristic(gatt: BluetoothGatt, uuid: java.util.UUID): BluetoothGattCharacteristic? {
        for (service in gatt.services) {
            service.getCharacteristic(uuid)?.let { return it }
        }
        return null
    }

    companion object {
        private const val TAG = "BleConnection"
        private const val MAX_MTU = 517
    }
}
