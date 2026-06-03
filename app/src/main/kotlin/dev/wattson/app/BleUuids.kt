package dev.wattson.app

import java.util.UUID

/**
 * The EcoFlow BLE characteristics and advertising marker (from rabits/ef-ble-reverse).
 * The device exposes a notify characteristic it streams frames on, and a write
 * characteristic we send frames to; both are matched by UUID across whatever
 * service contains them.
 */
object BleUuids {
    val NOTIFY_CHARACTERISTIC: UUID = UUID.fromString("00000003-0000-1000-8000-00805f9b34fb")
    val WRITE_CHARACTERISTIC: UUID = UUID.fromString("00000002-0000-1000-8000-00805f9b34fb")

    /** Standard Client Characteristic Configuration Descriptor, used to enable notifications. */
    val CLIENT_CONFIG_DESCRIPTOR: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    /** EcoFlow's manufacturer-data company id in BLE advertisements. */
    const val MANUFACTURER_ID = 0xB5B5
}
