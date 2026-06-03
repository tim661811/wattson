package dev.wattson.protocol

/**
 * An authenticated BLE session: encrypts outgoing [Packet]s and decrypts the
 * device's steady-state traffic with the negotiated session key.
 *
 * The IV is the one fixed at the ECDH step (MD5 of the shared X coordinate) and
 * never rotates, matching `encryptSession`/`decryptSession` in
 * rabits/ef-ble-reverse (Apache-2.0; see NOTICE). The [Handshake] passes its own
 * [FrameReader] in, so a frame split across the auth-success notification and the
 * first steady-state notification reassembles seamlessly across the boundary.
 */
class Session(
    val sessionKey: ByteArray,
    val iv: ByteArray,
    private val reader: FrameReader = FrameReader(),
) {
    /**
     * Reassemble and decrypt steady-state notifications into raw application-frame bytes,
     * left for L3 to parse. Whether a device XOR-masks its payload (`Packet.fromBytes`'s
     * `isXor`) is a per-device quirk the handler owns, so L2 stops at the decrypted bytes.
     */
    fun receiveRaw(incomingBytes: ByteArray): List<ByteArray> =
        decryptPayloads(reader.feed(incomingBytes))

    /** Convenience: decrypt and parse into packets without device-specific XOR handling. */
    fun receive(incomingBytes: ByteArray): List<Packet> =
        receiveRaw(incomingBytes).mapNotNull { Packet.fromBytes(it) }

    /** Decrypt already-reassembled inner payloads into raw application-frame bytes. */
    fun decryptPayloads(innerPayloads: List<ByteArray>): List<ByteArray> =
        innerPayloads.map { AesCbc.decrypt(it, sessionKey, iv) }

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
