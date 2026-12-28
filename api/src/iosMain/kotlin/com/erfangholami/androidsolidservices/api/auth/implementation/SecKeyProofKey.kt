package com.erfangholami.androidsolidservices.api.auth.implementation

import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.value
import platform.CoreFoundation.CFDictionaryRef
import platform.CoreFoundation.CFErrorGetCode
import platform.CoreFoundation.CFErrorRefVar
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFStringRef
import platform.Foundation.CFBridgingRelease
import platform.Foundation.CFBridgingRetain
import platform.Security.SecKeyCopyExternalRepresentation
import platform.Security.SecKeyCopyPublicKey
import platform.Security.SecKeyCreateRandomKey
import platform.Security.SecKeyCreateSignature
import platform.Security.SecKeyRef
import platform.Security.kSecAttrKeySizeInBits
import platform.Security.kSecAttrKeyType
import platform.Security.kSecAttrKeyTypeECSECPrimeRandom
import platform.Security.kSecAttrKeyTypeRSA
import platform.Security.kSecAttrTokenID
import platform.Security.kSecPrivateKeyAttrs

/**
 * A pair of keys of the Security framework.
 *
 * @param key the private key. This object takes it over from the caller.
 */
@OptIn(ExperimentalForeignApi::class)
internal class SecKeyProofKey(override val algorithm: JwsAlgorithm, key: SecKeyRef) : ProofKey {

    private val key: Any? = CFBridgingRelease(key)

    override val publicKey: PublicJwk = withCoreFoundation {
        val public = SecKeyCopyPublicKey(nativeKey()).owned()
        val bytes = orThrow("show a public key") { SecKeyCopyExternalRepresentation(public, it) }.owned()
        jwkOf(checkNotNull(bytes).toByteArray(), algorithm.curve)
    }

    override fun sign(content: ByteArray): ByteArray = withCoreFoundation {
        val signature = orThrow("sign") { SecKeyCreateSignature(nativeKey(), algorithm.native, dataOf(content), it) }.owned()
        checkNotNull(signature).toByteArray()
    }

    private fun CoreFoundationScope.nativeKey(): SecKeyRef? = CFBridgingRetain(key).owned()?.reinterpret()

    private fun jwkOf(bytes: ByteArray, curve: EcCurve?): PublicJwk {
        if (curve == null) {
            val (modulus, exponent) = Der.decode(bytes)
            return PublicJwk.Rsa(modulus, exponent)
        }
        val size = curve.coordinateSize
        return PublicJwk.Ec(curve, bytes.copyOfRange(1, 1 + size), bytes.copyOfRange(1 + size, 1 + 2 * size))
    }

    companion object {
        private const val RSA_KEY_BITS = 2048

        /**
         * Makes a new pair of keys.
         *
         * @param place the place of the private key, or `null` for the usual one.
         * @param attributes what the Keychain needs to know about the private key. Without them, the pair
         *   lives only in the memory.
         */
        fun create(
            algorithm: JwsAlgorithm,
            place: CFStringRef? = null,
            attributes: CoreFoundationScope.() -> CFDictionaryRef? = { null },
        ): SecKeyProofKey = withCoreFoundation {
            val parameters = dictionaryOf(
                kSecAttrKeyType to if (algorithm.curve != null) kSecAttrKeyTypeECSECPrimeRandom else kSecAttrKeyTypeRSA,
                kSecAttrKeySizeInBits to bridged(bitsOf(algorithm.curve)),
                kSecAttrTokenID to place,
                kSecPrivateKeyAttrs to attributes(),
            )
            SecKeyProofKey(algorithm, orThrow("make a key") { SecKeyCreateRandomKey(parameters, it) })
        }

        private fun bitsOf(curve: EcCurve?): Int = when (curve) {
            EcCurve.P256 -> 256
            EcCurve.P384 -> 384
            EcCurve.P521 -> 521
            null -> RSA_KEY_BITS
        }

        private inline fun <T : Any> orThrow(step: String, call: (CPointer<CFErrorRefVar>) -> T?): T = memScoped {
            val error = alloc<CFErrorRefVar>()
            call(error.ptr) ?: run {
                val code = error.value?.let { problem -> CFErrorGetCode(problem).also { CFRelease(problem) } }
                error("The system cannot $step (error $code).")
            }
        }
    }
}
