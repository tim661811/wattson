package dev.wattson.protocol

/**
 * Loads the real captured Phase 0 fixtures from the test classpath
 * (tests/fixtures/protocol/<device>/payload-NNNN.hex, hex-encoded frames).
 */
object ProtocolFixtures {
    fun load(device: String, name: String): ByteArray {
        val hex = ProtocolFixtures::class.java
            .getResourceAsStream("/protocol/$device/$name")!!
            .use { it.readBytes() }
            .toString(Charsets.US_ASCII)
            .filter { !it.isWhitespace() }
        return hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    }
}
