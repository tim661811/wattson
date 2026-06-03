package dev.wattson.protocol

/** The outcome of feeding a notification to [Handshake.onReceive]. */
sealed interface HandshakeResult {
    /** Write [frame] to the device, then keep feeding notifications. */
    data class Send(val frame: ByteArray) : HandshakeResult

    /**
     * The handshake completed; use [session] for all steady-state traffic.
     *
     * [pendingFrames] are decrypted application-frame bytes that arrived bundled with
     * the auth reply (the device starts streaming immediately after auth). They are
     * deliberately unparsed: the caller applies the device-appropriate
     * `Packet.fromBytes(.., isXor)` just like for [Session.receiveRaw] output.
     */
    data class Authenticated(
        val session: Session,
        val pendingFrames: List<ByteArray> = emptyList(),
    ) : HandshakeResult

    /** The notification did not complete the current step; wait for more bytes. */
    data object NeedMoreData : HandshakeResult

    /** The handshake cannot continue (e.g. the device rejected the credentials). */
    data class Failed(val reason: String) : HandshakeResult
}

/**
 * Drives the EcoFlow BLE "V2" authentication handshake as a pure state machine,
 * independent of any BLE transport so it can be unit-tested without hardware.
 *
 * The caller pumps it: send [start]'s frame to the device, then hand every
 * notification to [onReceive] and act on the returned [HandshakeResult]. The
 * sequence (ported from rabits/ef-ble-reverse `initBleSessionKey` onward,
 * Apache-2.0; see NOTICE) is:
 *
 *   1. send our public key  -> device replies with its public key
 *   2. derive the ECDH shared key, send getKeyInfo (0x02) -> device replies with srand+seed
 *   3. derive the session key, send getAuthStatus (0x89)  -> device replies
 *   4. send auth (0x86, MD5(userId+serial))               -> device replies 0x00 on success
 */
class Handshake(
    private val userId: String,
    private val serial: String,
    private val ecdh: EcdhSession = EcdhSession.generate(),
    private val loginKey: ByteArray = LoginKey.bytes,
) {
    private enum class Step { KEY_EXCHANGE, KEY_INFO, AUTH_STATUS, AUTH_RESULT, DONE }

    private var step = Step.KEY_EXCHANGE
    private val reader = FrameReader()
    private val pendingFrames = mutableListOf<ByteArray>()
    private lateinit var shared: SharedKeyMaterial
    private lateinit var session: Session

    fun start(): ByteArray =
        EncPacket(
            EncPacket.FRAME_TYPE_COMMAND,
            EncPacket.PAYLOAD_TYPE_VX_PROTOCOL,
            byteArrayOf(0x01, 0x00) + ecdh.publicKey,
        ).toBytes()

    fun onReceive(incomingBytes: ByteArray): HandshakeResult {
        val payloads = reader.feed(incomingBytes)
        if (payloads.isEmpty()) return HandshakeResult.NeedMoreData

        return when (step) {
            Step.KEY_EXCHANGE -> handleKeyExchange(payloads.first())
            Step.KEY_INFO -> handleKeyInfo(payloads.first())
            Step.AUTH_STATUS -> handleAuthStatus()
            Step.AUTH_RESULT -> handleAuthResult(payloads)
            Step.DONE -> HandshakeResult.Failed("handshake already completed")
        }
    }

    private fun handleKeyExchange(payload: ByteArray): HandshakeResult {
        val deviceKeySize = ecdhTypeSize(payload[2].toInt() and 0xFF)
        val devicePublicKey = payload.copyOfRange(3, 3 + deviceKeySize)
        shared = ecdh.deriveShared(devicePublicKey)
        step = Step.KEY_INFO
        return HandshakeResult.Send(getKeyInfoFrame())
    }

    private fun handleKeyInfo(payload: ByteArray): HandshakeResult {
        if ((payload[0].toInt() and 0xFF) != KEY_INFO_TYPE) {
            return HandshakeResult.Failed("unexpected key-info type 0x%02x".format(payload[0]))
        }
        val decrypted = AesCbc.decrypt(payload.copyOfRange(1, payload.size), shared.key, shared.iv)
        val srand = decrypted.copyOfRange(0, 16)
        val seed = decrypted.copyOfRange(16, 18)
        // Hand the session our reader so a frame split across the auth boundary reassembles.
        session = Session(SessionKey.derive(seed, srand, loginKey), shared.iv, reader)
        step = Step.AUTH_STATUS
        return HandshakeResult.Send(session.encrypt(Packet(0x21, 0x35, 0x35, 0x89)))
    }

    private fun handleAuthStatus(): HandshakeResult {
        // The status reply's contents are not needed; sending auth is what matters.
        step = Step.AUTH_RESULT
        return HandshakeResult.Send(session.encrypt(Packet(0x21, 0x35, 0x35, 0x86, Auth.payload(userId, serial))))
    }

    private fun handleAuthResult(payloads: List<ByteArray>): HandshakeResult {
        var authReplyPayload: ByteArray? = null
        for (frame in session.decryptPayloads(payloads)) {
            val packet = Packet.fromBytes(frame)
            if (authReplyPayload == null && packet != null &&
                packet.src == 0x35 && packet.cmdSet == 0x35 && packet.cmdId == 0x86
            ) {
                authReplyPayload = packet.payload
            } else {
                // Frames bundled with (or arriving before) the auth reply are kept for the caller.
                pendingFrames += frame
            }
        }
        val replyPayload = authReplyPayload ?: return HandshakeResult.NeedMoreData
        if (!replyPayload.contentEquals(byteArrayOf(0x00))) {
            return HandshakeResult.Failed(
                "auth rejected: " + replyPayload.joinToString("") { "%02x".format(it) },
            )
        }
        step = Step.DONE
        return HandshakeResult.Authenticated(session, pendingFrames.toList())
    }

    private fun getKeyInfoFrame(): ByteArray =
        EncPacket(
            EncPacket.FRAME_TYPE_COMMAND,
            EncPacket.PAYLOAD_TYPE_VX_PROTOCOL,
            byteArrayOf(KEY_INFO_TYPE.toByte()),
        ).toBytes()

    companion object {
        private const val KEY_INFO_TYPE = 0x02

        /** Public-key length for an ECDH curve type byte (rabits/ef-ble-reverse `getEcdhTypeSize`). */
        private fun ecdhTypeSize(curveType: Int): Int = when (curveType) {
            1 -> 52
            2 -> 56
            3, 4 -> 64
            else -> 40
        }
    }
}
