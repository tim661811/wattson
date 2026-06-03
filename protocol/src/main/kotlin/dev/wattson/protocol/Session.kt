package dev.wattson.protocol

/**
 * An authenticated BLE session: encrypts outgoing [Packet]s and decrypts the
 * device's steady-state traffic with the negotiated session key.
 *
 * The IV is the one fixed at the ECDH step (MD5 of the shared X coordinate) and
 * never rotates, matching `encryptSession`/`decryptSession` in
 * rabits/ef-ble-reverse (Apache-2.0; see NOTICE). The session owns its own
 * [FrameReader] so the caller can hand it raw BLE notifications via [receive].
 */
class Session(
    val sessionKey: ByteArray,
    val iv: ByteArray,
) {
    private val reader = FrameReader()

    /**
     * Reassemble and decrypt steady-state notifications into raw application-frame bytes,
     * left for L3 to parse. Whether a device XOR-masks its payload (`Packet.fromBytes`'s
     * `isXor`) is a per-device quirk the handler owns, so L2 stops at the decrypted bytes.
     */
    fun receiveRaw(incomingBytes: ByteArray): List<ByteArray> =
        reader.feed(incomingBytes).map { AesCbc.decrypt(it, sessionKey, iv) }

    /** Convenience: decrypt and parse into packets without device-specific XOR handling. */
    fun receive(incomingBytes: ByteArray): List<Packet> =
        receiveRaw(incomingBytes).mapNotNull { Packet.fromBytes(it) }

    /** Decrypt already-reassembled inner payloads into application packets. */
    fun decrypt(innerPayloads: List<ByteArray>): List<Packet> =
        innerPayloads.mapNotNull { Packet.fromBytes(AesCbc.decrypt(it, sessionKey, iv)) }

    /** Wrap a packet as a session-encrypted outer transport frame ready to write to the device. */
    fun encrypt(packet: Packet): ByteArray =
        EncPacket(
            EncPacket.FRAME_TYPE_PROTOCOL,
            EncPacket.PAYLOAD_TYPE_VX_PROTOCOL,
            packet.toBytes(),
            sessionKey,
            iv,
        ).toBytes()
}
