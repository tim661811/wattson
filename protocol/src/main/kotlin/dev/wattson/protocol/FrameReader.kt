package dev.wattson.protocol

/**
 * Reassembles the EcoFlow BLE "V2" outer transport stream (prefix 0x5A5A) into
 * complete frames and returns each frame's inner payload (the bytes between the
 * 6-byte header and the trailing CRC16).
 *
 * BLE notifications arrive in MTU-sized chunks that do not align to frame
 * boundaries: a single notification can carry several frames, or only part of
 * one. This reader holds the leftover bytes of an incomplete frame across calls,
 * mirroring `parseEncPackets`/`parseSimple` in rabits/ef-ble-reverse (Apache-2.0;
 * see NOTICE). Frames whose CRC16 does not validate are dropped.
 *
 * The returned payloads are still raw: for the unencrypted handshake responses
 * they are plaintext, and for steady-state traffic they are AES-CBC ciphertext the
 * caller decrypts with the session key.
 */
class FrameReader {
    private var buffer = ByteArray(0)

    fun feed(incomingBytes: ByteArray): List<ByteArray> {
        buffer += incomingBytes
        val payloads = mutableListOf<ByteArray>()

        while (buffer.size >= HEADER_SIZE) {
            if (buffer[0].toInt() and 0xFF != PREFIX_BYTE || buffer[1].toInt() and 0xFF != PREFIX_BYTE) {
                // Not at a frame boundary; we cannot resynchronise safely, so discard.
                buffer = ByteArray(0)
                break
            }

            val frameEnd = HEADER_SIZE + readUInt16LE(buffer, 4)
            if (frameEnd > buffer.size) break // incomplete frame, wait for more bytes

            val frame = buffer.copyOfRange(0, frameEnd)
            buffer = buffer.copyOfRange(frameEnd, buffer.size)

            val expectedCrc = readUInt16LE(frame, frameEnd - 2)
            if (Crc.crc16Arc(frame.copyOfRange(0, frameEnd - 2)) == expectedCrc) {
                payloads += frame.copyOfRange(HEADER_SIZE, frameEnd - 2)
            }
        }

        return payloads
    }

    companion object {
        private const val PREFIX_BYTE = 0x5A
        private const val HEADER_SIZE = 6
    }
}
