package dev.wattson.handler

import dev.wattson.protocol.Packet
import dev.wattson.protocol.ProtobufReader

/**
 * L3 device handler for the EcoFlow Delta 3 Plus.
 *
 * Decodes the `DisplayPropertyUpload` heartbeat (routed src 0x02 / cmdSet 0xFE /
 * cmdId 0x15) into named readings. The protobuf field numbers come from
 * rabits/ha-ef-ble's `pd335_sys` definitions and its `_delta3_base` field map
 * (Apache-2.0; see NOTICE) and are validated against real Phase 0 captures in
 * `Delta3PlusHandlerTest`.
 *
 * The handler receives raw decrypted frame bytes from `Session.receiveRaw` and owns
 * the XOR unmasking: `Packet.fromBytes(frame, isXor = true)` runs inside [parse],
 * not at the call site.
 */
class Delta3PlusHandler : DeviceHandler {
    override val deviceId = "delta-3-plus"
    override val displayName = "Delta 3 Plus"

    override fun matches(serial: String): Boolean = SERIAL_PREFIXES.any { serial.startsWith(it) }

    override fun parse(frame: ByteArray): List<Reading> {
        // The version-19 heartbeat payload is XOR-masked with seq[0]; fromBytes undoes it.
        val packet = Packet.fromBytes(frame, isXor = true) ?: return emptyList()
        if (packet.src != HEARTBEAT_SRC || packet.cmdSet != HEARTBEAT_CMD_SET || packet.cmdId != HEARTBEAT_CMD_ID) {
            return emptyList()
        }
        val fields = ProtobufReader(packet.payload)
        val readings = mutableListOf<Reading>()
        fields.float(FIELD_BATTERY_SOC)?.let {
            readings += Reading("battery_soc", "Battery", "%", it.toDouble())
        }
        fields.float(FIELD_INPUT_POWER)?.let {
            readings += Reading("input_power", "Input", "W", it.toDouble())
        }
        fields.float(FIELD_OUTPUT_POWER)?.let {
            readings += Reading("output_power", "Output", "W", it.toDouble())
        }
        fields.uint32(FIELD_CHARGE_REMAINING_MINUTES)?.let {
            readings += Reading("charge_remaining_minutes", "Time to full", "min", it.toDouble())
        }
        fields.uint32(FIELD_DISCHARGE_REMAINING_MINUTES)?.let {
            readings += Reading("discharge_remaining_minutes", "Time to empty", "min", it.toDouble())
        }
        return readings
    }

    private companion object {
        val SERIAL_PREFIXES = listOf("P351") // Delta 3 Plus (ha-ef-ble SN_PREFIX)

        const val HEARTBEAT_SRC = 0x02
        const val HEARTBEAT_CMD_SET = 0xFE
        const val HEARTBEAT_CMD_ID = 0x15

        // pd335_sys.DisplayPropertyUpload field numbers (rabits/ha-ef-ble).
        const val FIELD_INPUT_POWER = 3 // pow_in_sum_w
        const val FIELD_OUTPUT_POWER = 4 // pow_out_sum_w
        const val FIELD_BATTERY_SOC = 262 // cms_batt_soc
        const val FIELD_DISCHARGE_REMAINING_MINUTES = 268 // cms_dsg_rem_time
        const val FIELD_CHARGE_REMAINING_MINUTES = 269 // cms_chg_rem_time
    }
}
