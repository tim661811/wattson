package dev.wattson.protocol

import org.bouncycastle.asn1.sec.SECNamedCurves
import org.bouncycastle.crypto.agreement.ECDHBasicAgreement
import org.bouncycastle.crypto.generators.ECKeyPairGenerator
import org.bouncycastle.crypto.params.ECDomainParameters
import org.bouncycastle.crypto.params.ECKeyGenerationParameters
import org.bouncycastle.crypto.params.ECPrivateKeyParameters
import org.bouncycastle.crypto.params.ECPublicKeyParameters
import java.math.BigInteger
import java.security.MessageDigest
import java.security.SecureRandom

/** Shared symmetric material derived from the ECDH exchange. */
class SharedKeyMaterial(val key: ByteArray, val iv: ByteArray)

/**
 * Ephemeral ECDH on SECP160r1, as used by the EcoFlow BLE "V2" key exchange.
 *
 * Ported from rabits/ef-ble-reverse `initBleSessionKey` / `initBleSessionKeyHandler`
 * (Apache-2.0; see NOTICE): the shared key is the 16-byte truncation of the 20-byte
 * X coordinate of the shared point, and the IV is MD5 of the full 20-byte shared X.
 */
class EcdhSession private constructor(
    private val privateParameters: ECPrivateKeyParameters,
    /** Our public key as 40 bytes: 20-byte X || 20-byte Y, to send to the device. */
    val publicKey: ByteArray,
) {
    fun deriveShared(peerPublicKey: ByteArray): SharedKeyMaterial {
        val point = DOMAIN.curve.createPoint(
            BigInteger(1, peerPublicKey.copyOfRange(0, 20)),
            BigInteger(1, peerPublicKey.copyOfRange(20, 40)),
        )
        val agreement = ECDHBasicAgreement().apply { init(privateParameters) }
        val sharedX = toFixed(agreement.calculateAgreement(ECPublicKeyParameters(point, DOMAIN)), 20)
        val iv = MessageDigest.getInstance("MD5").digest(sharedX)
        return SharedKeyMaterial(key = sharedX.copyOfRange(0, 16), iv = iv)
    }

    companion object {
        private val DOMAIN: ECDomainParameters = SECNamedCurves.getByName("secp160r1").let {
            ECDomainParameters(it.curve, it.g, it.n, it.h)
        }

        fun generate(random: SecureRandom = SecureRandom()): EcdhSession {
            val generator = ECKeyPairGenerator().apply { init(ECKeyGenerationParameters(DOMAIN, random)) }
            val pair = generator.generateKeyPair()
            val publicPoint = (pair.public as ECPublicKeyParameters).q.normalize()
            val x = toFixed(publicPoint.affineXCoord.toBigInteger(), 20)
            val y = toFixed(publicPoint.affineYCoord.toBigInteger(), 20)
            return EcdhSession(pair.private as ECPrivateKeyParameters, x + y)
        }

        private fun toFixed(value: BigInteger, length: Int): ByteArray {
            val raw = value.toByteArray() // big-endian, possibly with a sign byte or shorter
            val result = ByteArray(length)
            when {
                raw.size == length -> raw.copyInto(result)
                raw.size < length -> raw.copyInto(result, destinationOffset = length - raw.size)
                else -> raw.copyInto(result, startIndex = raw.size - length) // drop leading sign byte
            }
            return result
        }
    }
}
