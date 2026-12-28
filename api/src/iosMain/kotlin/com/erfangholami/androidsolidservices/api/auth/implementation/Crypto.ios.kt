package com.erfangholami.androidsolidservices.api.auth.implementation

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.usePinned
import platform.CoreCrypto.CC_SHA256
import platform.CoreCrypto.CC_SHA256_DIGEST_LENGTH
import platform.Security.SecKeyAlgorithm
import platform.Security.SecKeyCreateWithData
import platform.Security.SecKeyVerifySignature
import platform.Security.SecRandomCopyBytes
import platform.Security.errSecSuccess
import platform.Security.kSecAttrKeyClass
import platform.Security.kSecAttrKeyClassPublic
import platform.Security.kSecAttrKeyType
import platform.Security.kSecAttrKeyTypeECSECPrimeRandom
import platform.Security.kSecAttrKeyTypeRSA
import platform.Security.kSecKeyAlgorithmECDSASignatureMessageX962SHA256
import platform.Security.kSecKeyAlgorithmECDSASignatureMessageX962SHA384
import platform.Security.kSecKeyAlgorithmECDSASignatureMessageX962SHA512
import platform.Security.kSecKeyAlgorithmRSASignatureMessagePKCS1v15SHA256
import platform.Security.kSecKeyAlgorithmRSASignatureMessagePKCS1v15SHA384
import platform.Security.kSecKeyAlgorithmRSASignatureMessagePKCS1v15SHA512
import platform.Security.kSecKeyAlgorithmRSASignatureMessagePSSSHA256
import platform.Security.kSecKeyAlgorithmRSASignatureMessagePSSSHA384
import platform.Security.kSecKeyAlgorithmRSASignatureMessagePSSSHA512
import platform.Security.kSecRandomDefault

/** The first byte of a point that names both coordinates (SEC 1, section 2.3.3). */
internal const val UNCOMPRESSED_POINT: Byte = 4

@OptIn(ExperimentalForeignApi::class)
internal actual fun sha256(bytes: ByteArray): ByteArray {
    val digest = UByteArray(CC_SHA256_DIGEST_LENGTH)
    val input = if (bytes.isEmpty()) ByteArray(1) else bytes
    input.usePinned { source ->
        digest.usePinned { target -> CC_SHA256(source.addressOf(0), bytes.size.convert(), target.addressOf(0)) }
    }
    return digest.toByteArray()
}

@OptIn(ExperimentalForeignApi::class)
internal actual fun secureRandomBytes(size: Int): ByteArray = ByteArray(size).also { bytes ->
    val status = bytes.usePinned { SecRandomCopyBytes(kSecRandomDefault, size.convert(), it.addressOf(0)) }
    check(status == errSecSuccess) { "The system gives no random bytes ($status)." }
}

@OptIn(ExperimentalForeignApi::class)
internal actual fun isSignatureOf(
    key: PublicJwk,
    algorithm: JwsAlgorithm,
    content: ByteArray,
    signature: ByteArray,
): Boolean = withCoreFoundation {
    val (type, bytes) = when (key) {
        is PublicJwk.Ec -> kSecAttrKeyTypeECSECPrimeRandom to byteArrayOf(UNCOMPRESSED_POINT) + key.x + key.y
        is PublicJwk.Rsa -> kSecAttrKeyTypeRSA to Der.encode(listOf(key.modulus, key.exponent))
    }
    val attributes = dictionaryOf(kSecAttrKeyType to type, kSecAttrKeyClass to kSecAttrKeyClassPublic)
    val native = SecKeyCreateWithData(dataOf(bytes), attributes, null).owned()
    native != null && SecKeyVerifySignature(native, algorithm.native, dataOf(content), dataOf(signature), null)
}

/** This algorithm, as the Security framework names it. */
@OptIn(ExperimentalForeignApi::class)
internal val JwsAlgorithm.native: SecKeyAlgorithm?
    get() = when (this) {
        JwsAlgorithm.ES256 -> kSecKeyAlgorithmECDSASignatureMessageX962SHA256
        JwsAlgorithm.ES384 -> kSecKeyAlgorithmECDSASignatureMessageX962SHA384
        JwsAlgorithm.ES512 -> kSecKeyAlgorithmECDSASignatureMessageX962SHA512
        JwsAlgorithm.PS256 -> kSecKeyAlgorithmRSASignatureMessagePSSSHA256
        JwsAlgorithm.PS384 -> kSecKeyAlgorithmRSASignatureMessagePSSSHA384
        JwsAlgorithm.PS512 -> kSecKeyAlgorithmRSASignatureMessagePSSSHA512
        JwsAlgorithm.RS256 -> kSecKeyAlgorithmRSASignatureMessagePKCS1v15SHA256
        JwsAlgorithm.RS384 -> kSecKeyAlgorithmRSASignatureMessagePKCS1v15SHA384
        JwsAlgorithm.RS512 -> kSecKeyAlgorithmRSASignatureMessagePKCS1v15SHA512
    }
