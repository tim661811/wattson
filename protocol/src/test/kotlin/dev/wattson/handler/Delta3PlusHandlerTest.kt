package dev.wattson.handler

import dev.wattson.protocol.Packet
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class Delta3PlusHandlerTest {
    private fun loadFixture(name: String): ByteArray {
        val hex = Delta3PlusHandlerTest::class.java
            .getResourceAsStream("/protocol/delta3plus/$name")!!
            .use { it.readBytes() }
            .toString(Charsets.US_ASCII)
            .filter { !it.isWhitespace() }
        return hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    }

    private val handler = Delta3PlusHandler()

    @Test
    fun matchesDelta3PlusSerialPrefix() {
        assertTrue(handler.matches("P351ZEB4ZEAL0001"))
        assertTrue(!handler.matches("R331ZEB4ZEAL0001"))
    }

    // The Delta 3 splits telemetry across heartbeats: the battery/SOC block and the
    // throughput-power block arrive in different DisplayPropertyUpload messages, so each
    // assertion bites on the real fixture that actually carries those fields.

    @Test
    fun decodesBatteryAndRemainingTimeFromARealHeartbeat() {
        // Real Delta 3 Plus heartbeat captured in Phase 0 (battery was ~98.8% at capture).
        // The version-19 payload is XOR-masked with seq[0], which Packet.fromBytes undoes.
        val packet = Packet.fromBytes(loadFixture("payload-0010.hex"), isXor = true)!!

        val readings = handler.parse(packet).associateBy { it.key }

        assertEquals(98.77, readings.getValue("battery_soc").value, 0.01)
        assertEquals("%", readings.getValue("battery_soc").unit)
        assertEquals(12927.0, readings.getValue("charge_remaining_minutes").value, 0.0)
        assertEquals(3959.0, readings.getValue("discharge_remaining_minutes").value, 0.0)
    }

    @Test
    fun decodesThroughputPowerFromARealHeartbeat() {
        val packet = Packet.fromBytes(loadFixture("payload-0007.hex"), isXor = true)!!

        val readings = handler.parse(packet).associateBy { it.key }

        assertEquals(0.0, readings.getValue("input_power").value, 0.01)
        assertEquals(0.0, readings.getValue("output_power").value, 0.01)
    }

    @Test
    fun ignoresNonHeartbeatPackets() {
        val unrelated = Packet(src = 0x35, dst = 0x21, cmdSet = 0x01, cmdId = 0x52)

        assertTrue(handler.parse(unrelated).isEmpty())
    }
}
