package dev.wattson.protocol

import java.io.ByteArrayOutputStream

/**
 * The device-initiated time synchronization exchange (ported from rabits/ha-ef-ble
 * `TimeCommands`, Apache-2.0; see NOTICE).
 *
 * After auth, a device may ask the host for the time with an empty-payload
 * src 0x35 / cmdSet 0x01 / cmdId 0x52 packet (the Alternator does; see the real
 * captured fixture in `TimeSyncTest`). The reference replies with all three
 * packets below; callers should do the same via [replyPackets].
 */
object TimeSync {
    private const val CMD_SET_TIME = 0x52 // NET_BLE_COMMAND_CMD_SET_RET_TIME
    private const val CMD_CHECK_TIME = 0x53 // NET_BLE_COMMAND_CMD_CHECK_RET_TIME

    fun isTimeRequest(packet: Packet): Boolean =
        packet.src == 0x35 && packet.cmdSet == 0x01 && packet.cmdId == CMD_SET_TIME &&
            packet.payload.isEmpty()

    fun replyPackets(epochSeconds: Long, timezoneOffsetHours: Double): List<Packet> = listOf(
        utcTimePacket(epochSeconds),
        rtcRespondPacket(epochSeconds, timezoneOffsetHours),
        rtcCheckPacket(epochSeconds, timezoneOffsetHours),
    )

    /**
     * UTC time as a one-field protobuf (utc_sys SysUTCSync { sys_utc_time = 1 }).
     * Version 0x13 on purpose: this is the one time packet the reference sends at
     * version 19; the two RTC packets below are version 3.
     */
    fun utcTimePacket(epochSeconds: Long): Packet = Packet(
        src = 0x21,
        dst = 0x0B,
        cmdSet = 0x01,
        cmdId = 0x55,
        payload = ProtobufWriter().varint(1, epochSeconds).toBytes(),
        version = 0x13,
    )

    /** RTC respond: uint32-LE epoch seconds + signed timezone major/minor bytes. */
    fun rtcRespondPacket(epochSeconds: Long, timezoneOffsetHours: Double): Packet = Packet(
        src = 0x21,
        dst = 0x35,
        cmdSet = 0x01,
        cmdId = CMD_SET_TIME,
        payload = rtcPayload(epochSeconds, timezoneOffsetHours),
        version = 0x03,
    )

    /** RTC check: same payload as the respond, different command id. */
    fun rtcCheckPacket(epochSeconds: Long, timezoneOffsetHours: Double): Packet = Packet(
        src = 0x21,
        dst = 0x35,
        cmdSet = 0x01,
        cmdId = CMD_CHECK_TIME,
        payload = rtcPayload(epochSeconds, timezoneOffsetHours),
        version = 0x03,
    )

    private fun rtcPayload(epochSeconds: Long, timezoneOffsetHours: Double): ByteArray {
        // Matches the Python reference: tz_maj = int(offset), tz_min = int((offset - tz_maj) * 100).
        // The epoch is deliberately truncated to its low 32 bits: the wire field is a uint32
        // (good until 2106), so do not "fix" this into a 64-bit field the device would reject.
        val timezoneMajor = timezoneOffsetHours.toInt()
        val timezoneMinor = ((timezoneOffsetHours - timezoneMajor) * 100).toInt()
        val output = ByteArrayOutputStream()
        writeUInt16LE(output, (epochSeconds and 0xFFFF).toInt())
        writeUInt16LE(output, ((epochSeconds ushr 16) and 0xFFFF).toInt())
        output.write(timezoneMajor and 0xFF)
        output.write(timezoneMinor and 0xFF)
        return output.toByteArray()
    }
}
