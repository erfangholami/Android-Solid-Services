package com.erfangholami.androidsolidservices.api.auth.implementation

import java.math.BigInteger
import java.security.AlgorithmParameters
import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.PublicKey
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPublicKeySpec
import java.security.spec.RSAPublicKeySpec

private val random = SecureRandom()

internal actual fun sha256(bytes: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(bytes)

internal actual fun secureRandomBytes(size: Int): ByteArray = ByteArray(size).also(random::nextBytes)

internal actual fun isSignatureOf(
    key: PublicJwk,
    algorithm: JwsAlgorithm,
    content: ByteArray,
    signature: ByteArray,
): Boolean = try {
    Signature.getInstance(algorithm.platformName).run {
        initVerify(key.toPublicKey())
        update(content)
        verify(signature)
    }
} catch (_: GeneralSecurityException) {
    false
}

/** The name of this algorithm for [Signature]. */
internal val JwsAlgorithm.platformName: String
    get() = when (kind) {
        JwsAlgorithm.Kind.EC -> "SHA${hashBits}withECDSA"
        JwsAlgorithm.Kind.RSA_PKCS1 -> "SHA${hashBits}withRSA"
        JwsAlgorithm.Kind.RSA_PSS -> "SHA${hashBits}withRSA/PSS"
    }

/** The name of this curve for the key classes of Java. */
internal val EcCurve.platformName: String
    get() = when (this) {
        EcCurve.P256 -> "secp256r1"
        EcCurve.P384 -> "secp384r1"
        EcCurve.P521 -> "secp521r1"
    }

private fun PublicJwk.toPublicKey(): PublicKey = when (this) {
    is PublicJwk.Rsa ->
        KeyFactory.getInstance("RSA").generatePublic(RSAPublicKeySpec(modulus.toNumber(), exponent.toNumber()))

    is PublicJwk.Ec -> {
        val parameters = AlgorithmParameters.getInstance("EC").apply { init(ECGenParameterSpec(curve.platformName)) }
        val point = ECPoint(x.toNumber(), y.toNumber())
        val specification = parameters.getParameterSpec(ECParameterSpec::class.java)
        KeyFactory.getInstance("EC").generatePublic(ECPublicKeySpec(point, specification))
    }
}

private fun ByteArray.toNumber() = BigInteger(1, this)
