package dev.wattson.protocol

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TimeSyncTest {
    private fun loadFixture(name: String): ByteArray {
        val hex = TimeSyncTest::class.java
            .getResourceAsStream("/protocol/alternator/$name")!!
            .use { it.readBytes() }
            .toString(Charsets.US_ASCII)
            .filter { !it.isWhitespace() }
        return hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    }

    @Test
    fun recognizesTheRealCapturedTimeRequest() {
        // payload-0003 is the Alternator's actual time request from the Phase 0 capture.
        val packet = Packet.fromBytes(loadFixture("payload-0003.hex"))!!

        assertTrue(TimeSync.isTimeRequest(packet))
    }

    @Test
    fun doesNotMistakeAHeartbeatForATimeRequest() {
        val heartbeat = Packet.fromBytes(loadFixture("payload-0005.hex"))!!

        assertTrue(!TimeSync.isTimeRequest(heartbeat))
    }

    @Test
    fun buildsTheUtcTimePacket() {
        val packet = TimeSync.utcTimePacket(epochSeconds = 1_700_000_000L)

        assertEquals(0x21, packet.src)
        assertEquals(0x0B, packet.dst)
        assertEquals(0x01, packet.cmdSet)
        assertEquals(0x55, packet.cmdId)
        assertEquals(0x13, packet.version)
        // SysUTCSync { sys_utc_time = 1: varint } (utc_sys proto, field number is a fact).
        assertEquals(1_700_000_000, ProtobufReader(packet.payload).uint32(1))
    }

    @Test
    fun buildsTheRtcRespondPacketWithLittleEndianTimeAndSignedTimezone() {
        val packet = TimeSync.rtcRespondPacket(epochSeconds = 1_700_000_000L, timezoneOffsetHours = 2.0)

        assertEquals(0x21, packet.src)
        assertEquals(0x35, packet.dst)
        assertEquals(0x01, packet.cmdSet)
        assertEquals(0x52, packet.cmdId)
        assertEquals(0x03, packet.version)
        // 1_700_000_000 = 0x6553F100 little-endian, then tzMajor=+2, tzMinor=0.
        assertContentEquals(
            byteArrayOf(0x00, 0xF1.toByte(), 0x53, 0x65, 0x02, 0x00),
            packet.payload,
        )
    }

    @Test
    fun encodesNegativeHalfHourTimezonesLikeThePythonReference() {
        val packet = TimeSync.rtcRespondPacket(epochSeconds = 1_700_000_000L, timezoneOffsetHours = -3.5)

        // struct.pack("<b", -3) + struct.pack("<b", -50) in the ha-ef-ble reference.
        assertContentEquals(
            byteArrayOf(0x00, 0xF1.toByte(), 0x53, 0x65, 0xFD.toByte(), 0xCE.toByte()),
            packet.payload,
        )
    }

    @Test
    fun buildsTheRtcCheckPacket() {
        val packet = TimeSync.rtcCheckPacket(epochSeconds = 1_700_000_000L, timezoneOffsetHours = 2.0)

        assertEquals(0x53, packet.cmdId)
        assertEquals(0x35, packet.dst)
    }
}
