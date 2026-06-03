package dev.wattson.handler

/**
 * L3 extension point: one self-contained handler per supported EcoFlow device model.
 *
 * A handler owns everything model-specific: which serial prefixes are "its" devices,
 * which routed commands carry telemetry, the protobuf field map, and per-device quirks
 * such as XOR-masked payloads (which is why [parse] takes the raw decrypted frame
 * bytes from `Session.receiveRaw`, not a pre-parsed `Packet`).
 *
 * Adding a new device = one implementation of this interface registered in
 * [DeviceHandlerRegistry]. L1/L2/L4/L5 do not change.
 *
 * Phase 4 (control) extends this contract with `commands()`: the controllable
 * actions a device exposes, with packet builders. Deliberately absent until the
 * command/ack machinery exists.
 */
interface DeviceHandler {
    /** Stable identifier that namespaces this device's readings, e.g. "delta-3-plus". */
    val deviceId: String

    /** Human-readable model name for the UI, e.g. "Delta 3 Plus". */
    val displayName: String

    /** Does this handler own the device advertising this serial number? */
    fun matches(serial: String): Boolean

    /**
     * Decode one decrypted application frame into typed readings.
     * Frames this handler does not recognize decode to an empty list.
     */
    fun parse(frame: ByteArray): List<Reading>
}
