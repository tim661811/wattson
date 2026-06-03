package dev.wattson.handler

import dev.wattson.protocol.Packet
import dev.wattson.protocol.ProtobufReader

/**
 * L3 device handler for the EcoFlow Alternator Charger (500W and 800W).
 *
 * Decodes the `DisplayPropertyUpload` heartbeat (routed src 0x14 / cmdSet 0xFE /
 * cmdId 0x15, XOR-masked payload like the Delta 3's). The protobuf field numbers
 * come from rabits/ha-ef-ble's `dc009_apl_comm` definitions and its
 * `alternator_charger` field map (Apache-2.0; see NOTICE) and are validated
 * against real Phase 0 captures in `AlternatorChargerHandlerTest`.
 *
 * Unlike the Delta 3 (which splits telemetry across heartbeats), one Alternator
 * heartbeat carries the full field set.
 */
class AlternatorChargerHandler : DeviceHandler {
    override val deviceId = "alternator-charger"
    override val displayName = "Alternator Charger"

    override fun matches(serial: String): Boolean = SERIAL_PREFIXES.any { serial.startsWith(it) }

    override fun parse(frame: ByteArray): List<Reading> {
        val packet = Packet.fromBytes(frame, isXor = true) ?: return emptyList()
        if (packet.src != HEARTBEAT_SRC || packet.cmdSet != HEARTBEAT_CMD_SET || packet.cmdId != HEARTBEAT_CMD_ID) {
            return emptyList()
        }
        val fields = ProtobufReader(packet.payload)
        val readings = mutableListOf<Reading>()
        fields.float(FIELD_BATTERY_SOC)?.let {
            readings += Reading("battery_soc", "Battery", "%", it.toDouble())
        }
        fields.float(FIELD_DC_POWER)?.let {
            readings += Reading("dc_power", "DC power", "W", it.toDouble())
        }
        fields.float(FIELD_CAR_BATTERY_VOLTAGE)?.let {
            readings += Reading("car_battery_voltage", "Car battery", "V", it.toDouble())
        }
        fields.uint32(FIELD_CHARGER_ENABLED)?.let {
            readings += Reading("charger_enabled", "Charging enabled", "", it.toDouble())
        }
        fields.uint32(FIELD_CHARGER_MODE)?.let {
            // 0 idle, 1 charge, 2 battery maintenance, 3 reverse charge (dc009 enum).
            readings += Reading("charger_mode", "Charger mode", "", it.toDouble())
        }
        fields.uint32(FIELD_CHARGE_REMAINING_MINUTES)?.let {
            readings += Reading("charge_remaining_minutes", "Time to full", "min", it.toDouble())
        }
        fields.uint32(FIELD_DISCHARGE_REMAINING_MINUTES)?.let {
            readings += Reading("discharge_remaining_minutes", "Time to empty", "min", it.toDouble())
        }
        fields.uint32(FIELD_BATTERY_TEMPERATURE)?.let {
            readings += Reading("battery_temperature", "Battery temp", "°C", it.toDouble())
        }
        return readings
    }

    private companion object {
        // ha-ef-ble alternator_charger SN_PREFIX: F371/F372 (800W), DC01 (500W).
        val SERIAL_PREFIXES = listOf("F371", "F372", "DC01")

        const val HEARTBEAT_SRC = 0x14
        const val HEARTBEAT_CMD_SET = 0xFE
        const val HEARTBEAT_CMD_ID = 0x15

        // dc009_apl_comm.DisplayPropertyUpload field numbers (rabits/ha-ef-ble).
        const val FIELD_BATTERY_TEMPERATURE = 102 // cms_batt_temp
        const val FIELD_DC_POWER = 105 // pow_get_dc_bidi
        const val FIELD_CAR_BATTERY_VOLTAGE = 139 // sp_charger_car_batt_vol
        const val FIELD_BATTERY_SOC = 262 // cms_batt_soc
        const val FIELD_DISCHARGE_REMAINING_MINUTES = 268 // cms_dsg_rem_time
        const val FIELD_CHARGE_REMAINING_MINUTES = 269 // cms_chg_rem_time
        const val FIELD_CHARGER_MODE = 581 // sp_charger_chg_mode
        const val FIELD_CHARGER_ENABLED = 597 // sp_charger_chg_open
    }
}
