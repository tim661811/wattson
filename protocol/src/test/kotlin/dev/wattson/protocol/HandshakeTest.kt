package dev.wattson.protocol

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HandshakeTest {
    private fun hexOf(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }

    private val userId = "1234567890123456789"
    private val serial = "R331ZEB4ZEAL0001"

    @Test
    fun startProducesAKeyExchangeCommandFrameCarryingOurPublicKey() {
        val ourEcdh = EcdhSession.generate()
        val handshake = Handshake(userId, serial, ourEcdh)

        val frame = handshake.start()
        val innerPayload = FrameReader().feed(frame).single()

        // Frame type COMMAND keeps the high nibble at 0x00.
        assertEquals(0x00, frame[2].toInt() and 0xFF)
        // Inner payload is the 0x01 0x00 prefix followed by our 40-byte public key.
        assertEquals(0x01, innerPayload[0].toInt() and 0xFF)
        assertEquals(0x00, innerPayload[1].toInt() and 0xFF)
        assertEquals(hexOf(ourEcdh.publicKey), hexOf(innerPayload.copyOfRange(2, innerPayload.size)))
    }

    @Test
    fun fullHandshakeReachesAuthenticatedAndYieldsAWorkingSession() {
        val handshake = Handshake(userId, serial)
        val device = SimulatedDevice(LoginKey.bytes)

        val afterKeyExchange = handshake.onReceive(device.keyExchangeResponse(handshake.start()))
        assertTrue(afterKeyExchange is HandshakeResult.Send, "expected getKeyInfo to be sent")

        val afterKeyInfo = handshake.onReceive(device.keyInfoResponse())
        assertTrue(afterKeyInfo is HandshakeResult.Send, "expected getAuthStatus to be sent")

        val afterAuthStatus = handshake.onReceive(device.authStatusResponse())
        assertTrue(afterAuthStatus is HandshakeResult.Send, "expected the auth frame to be sent")

        // The auth frame must carry MD5(userId+serial) as uppercase-hex ASCII to cmd 0x35/0x86.
        val authPacket = device.decryptSessionFrame((afterAuthStatus as HandshakeResult.Send).frame)
        assertEquals(0x35, authPacket.cmdSet)
        assertEquals(0x86, authPacket.cmdId)
        assertEquals(hexOf(Auth.payload(userId, serial)), hexOf(authPacket.payload))

        val authResult = handshake.onReceive(device.authSuccessResponse())
        assertTrue(authResult is HandshakeResult.Authenticated, "expected authentication to succeed")

        // The session handed back must decrypt a subsequent heartbeat from the same device.
        val session = (authResult as HandshakeResult.Authenticated).session
        val heartbeatPayload = byteArrayOf(0x0A, 0x0B, 0x0C, 0x0D)
        val packets = session.receive(device.heartbeat(heartbeatPayload))
        assertEquals(1, packets.size)
        assertEquals(hexOf(heartbeatPayload), hexOf(packets[0].payload))
    }

    @Test
    fun recoversHeartbeatsBundledWithTheAuthSuccessNotification() {
        // The device starts streaming immediately after auth, so a single BLE notification can
        // carry the auth reply AND the first heartbeat frames. Those must not be dropped.
        val handshake = Handshake(userId, serial)
        val device = SimulatedDevice(LoginKey.bytes)
        handshake.onReceive(device.keyExchangeResponse(handshake.start()))
        handshake.onReceive(device.keyInfoResponse())
        handshake.onReceive(device.authStatusResponse())

        val heartbeatPayload = byteArrayOf(0x01, 0x02, 0x03)
        val result = handshake.onReceive(device.authSuccessResponse() + device.heartbeat(heartbeatPayload))

        assertTrue(result is HandshakeResult.Authenticated)
        val pendingFrames = (result as HandshakeResult.Authenticated).pendingFrames
        assertEquals(1, pendingFrames.size)
        assertEquals(hexOf(heartbeatPayload), hexOf(Packet.fromBytes(pendingFrames[0])!!.payload))
    }

    @Test
    fun continuesAPartialFrameAcrossTheAuthToSessionBoundary() {
        // A heartbeat split across the MTU boundary can start in the auth-success notification
        // and finish in the next one, which the app feeds to the Session. The frame buffer must
        // carry over from the handshake to the session, not be stranded.
        val handshake = Handshake(userId, serial)
        val device = SimulatedDevice(LoginKey.bytes)
        handshake.onReceive(device.keyExchangeResponse(handshake.start()))
        handshake.onReceive(device.keyInfoResponse())
        handshake.onReceive(device.authStatusResponse())

        val heartbeatFrame = device.heartbeat(byteArrayOf(0x0A, 0x0B))
        val splitAt = heartbeatFrame.size / 2
        val result = handshake.onReceive(
            device.authSuccessResponse() + heartbeatFrame.copyOfRange(0, splitAt),
        )
        assertTrue(result is HandshakeResult.Authenticated)

        val session = (result as HandshakeResult.Authenticated).session
        val packets = session.receive(heartbeatFrame.copyOfRange(splitAt, heartbeatFrame.size))

        assertEquals(1, packets.size)
        assertEquals("0a0b", hexOf(packets[0].payload))
    }

    @Test
    fun reportsFailureWhenTheDeviceRejectsAuth() {
        val handshake = Handshake(userId, serial)
        val device = SimulatedDevice(LoginKey.bytes)

        handshake.onReceive(device.keyExchangeResponse(handshake.start()))
        handshake.onReceive(device.keyInfoResponse())
        handshake.onReceive(device.authStatusResponse())
        val result = handshake.onReceive(device.authRejectResponse())

        assertTrue(result is HandshakeResult.Failed, "expected auth rejection to surface as Failed")
    }

    /**
     * Plays the device half of the handshake using the same protocol primitives, so the
     * full sequence can be driven deterministically without hardware. By ECDH symmetry the
     * shared key it derives equals the one the machine derives, which is the property under test.
     */
    private class SimulatedDevice(private val loginKey: ByteArray) {
        private val ecdh = EcdhSession.generate()
        private lateinit var shared: SharedKeyMaterial
        private lateinit var sessionKey: ByteArray
        private val srand = ByteArray(16) { (it + 1).toByte() }
        private val seed = byteArrayOf(0x01, 0x01) // keeps the login-key offset comfortably in range

        fun keyExchangeResponse(ourKeyExchangeFrame: ByteArray): ByteArray {
            val payload = FrameReader().feed(ourKeyExchangeFrame).single()
            shared = ecdh.deriveShared(payload.copyOfRange(2, payload.size))
            // [unknown, status, ecdhType=0 (=> 40-byte key), our 40-byte public key]
            val responsePayload = byteArrayOf(0x00, 0x00, 0x00) + ecdh.publicKey
            return EncPacket(EncPacket.FRAME_TYPE_COMMAND, EncPacket.PAYLOAD_TYPE_VX_PROTOCOL, responsePayload).toBytes()
        }

        fun keyInfoResponse(): ByteArray {
            sessionKey = SessionKey.derive(seed, srand, loginKey)
            val encrypted = AesCbc.encrypt(srand + seed, shared.key, shared.iv)
            return EncPacket(EncPacket.FRAME_TYPE_COMMAND, EncPacket.PAYLOAD_TYPE_VX_PROTOCOL, byteArrayOf(0x02) + encrypted).toBytes()
        }

        fun authStatusResponse(): ByteArray = sessionFrame(Packet(0x35, 0x21, 0x35, 0x89, ByteArray(0)))

        fun authSuccessResponse(): ByteArray = sessionFrame(Packet(0x35, 0x21, 0x35, 0x86, byteArrayOf(0x00)))

        fun authRejectResponse(): ByteArray = sessionFrame(Packet(0x35, 0x21, 0x35, 0x86, byteArrayOf(0x01)))

        fun heartbeat(payload: ByteArray): ByteArray = sessionFrame(Packet(0x0B, 0x21, 0x0C, 0x20, payload))

        fun decryptSessionFrame(frame: ByteArray): Packet {
            val inner = FrameReader().feed(frame).single()
            return Packet.fromBytes(AesCbc.decrypt(inner, sessionKey, shared.iv))!!
        }

        private fun sessionFrame(packet: Packet): ByteArray =
            EncPacket(
                EncPacket.FRAME_TYPE_PROTOCOL,
                EncPacket.PAYLOAD_TYPE_VX_PROTOCOL,
                packet.toBytes(),
                sessionKey,
                shared.iv,
            ).toBytes()
    }
}
