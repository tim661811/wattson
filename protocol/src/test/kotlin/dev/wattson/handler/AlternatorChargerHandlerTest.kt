package dev.wattson.handler

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AlternatorChargerHandlerTest {
    private fun loadFixture(name: String): ByteArray {
        val hex = AlternatorChargerHandlerTest::class.java
            .getResourceAsStream("/protocol/alternator/$name")!!
            .use { it.readBytes() }
            .toString(Charsets.US_ASCII)
            .filter { !it.isWhitespace() }
        return hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    }

    private val handler = AlternatorChargerHandler()

    @Test
    fun matchesAlternatorSerialPrefixes() {
        assertTrue(handler.matches("DC01ZEB4ZEAL0001")) // 500W
        assertTrue(handler.matches("F371ZEB4ZEAL0001")) // 800W
        assertTrue(handler.matches("F372ZEB4ZEAL0001")) // 800W
        assertTrue(!handler.matches("P351ZEB4ZEAL0001")) // Delta 3 Plus
    }

    @Test
    fun decodesAFullRealHeartbeat() {
        // Real Alternator Charger heartbeat captured in Phase 0. Unlike the Delta 3,
        // one heartbeat carries every field (battery, charger, and car-battery blocks).
        val readings = handler.parse(loadFixture("payload-0005.hex")).associateBy { it.key }

        assertEquals(99.0, readings.getValue("battery_soc").value, 0.01)
        assertEquals("%", readings.getValue("battery_soc").unit)
        assertEquals(0.0, readings.getValue("dc_power").value, 0.01)
        assertEquals("W", readings.getValue("dc_power").unit)
        assertEquals(12.57, readings.getValue("car_battery_voltage").value, 0.01)
        assertEquals("V", readings.getValue("car_battery_voltage").unit)
        assertEquals(1.0, readings.getValue("charger_enabled").value, 0.0)
        assertEquals(1.0, readings.getValue("charger_mode").value, 0.0) // 1 = charge
        assertEquals(143999.0, readings.getValue("charge_remaining_minutes").value, 0.0)
        assertEquals(3959.0, readings.getValue("discharge_remaining_minutes").value, 0.0)
        assertEquals(19.0, readings.getValue("battery_temperature").value, 0.0)
    }

    @Test
    fun ignoresNonHeartbeatFrames() {
        // payload-0001 is a real captured auth-status frame (src 0x35), not telemetry.
        assertTrue(handler.parse(loadFixture("payload-0001.hex")).isEmpty())
    }
}
