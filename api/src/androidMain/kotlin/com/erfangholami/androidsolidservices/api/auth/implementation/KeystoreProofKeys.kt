package com.erfangholami.androidsolidservices.api.auth.implementation

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.erfangholami.androidsolidservices.shared.telemetry.Telemetry
import com.erfangholami.androidsolidservices.shared.telemetry.TelemetryAttribute
import java.math.BigInteger
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PublicKey
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.interfaces.RSAPublicKey
import java.security.spec.ECGenParameterSpec
import java.util.concurrent.Semaphore
import javax.security.auth.x500.X500Principal

/**
 * The keys in the Android Keystore.
 *
 * The names of the keys are a contract with the versions before this class: with a different name, an update
 * of the app would lose the key of each session.
 */
internal class KeystoreProofKeys : ProofKeyStore {

    override fun key(keyId: String?, algorithm: JwsAlgorithm): ProofKey {
        val alias = listOfNotNull(ALIAS_PREFIX, keyId, algorithm.name).joinToString("_")
        return KeystoreProofKey(algorithm, loadOrCreate(alias, algorithm))
    }

    override fun delete(keyId: String) {
        try {
            val keyStore = keyStore()
            keyStore.aliases().toList().filter { it.startsWith("${ALIAS_PREFIX}_${keyId}_") }.forEach(keyStore::deleteEntry)
        } catch (e: Exception) {
            Telemetry.log("solid.auth dpop key not deleted (${e.javaClass.simpleName})")
        }
    }

    private fun loadOrCreate(alias: String, algorithm: JwsAlgorithm): KeyPair {
        val keyStore = keyStore()
        if (!keyStore.containsAlias(alias)) {
            Telemetry.log("solid.auth dpop key generated (alias=$alias)")
            return create(alias, algorithm)
        }
        val entry = runCatching { keyStore.getEntry(alias, null) as? KeyStore.PrivateKeyEntry }
        entry.getOrNull()?.let { return KeyPair(it.certificate.publicKey, it.privateKey) }
        val failure = IllegalStateException(
            "DPoP key '$alias' exists in the Android Keystore but could not be loaded; " +
                "refusing to replace it because the provider's tokens are bound to it.",
            entry.exceptionOrNull(),
        )
        Telemetry.recordException(
            failure,
            TelemetryAttribute.OPERATION to "solid.auth.dpop_key",
            "auth_error" to "dpop_key_unrecoverable",
        )
        throw failure
    }

    private fun create(alias: String, algorithm: JwsAlgorithm): KeyPair {
        val curve = algorithm.curve
        val type = if (curve != null) KeyProperties.KEY_ALGORITHM_EC else KeyProperties.KEY_ALGORITHM_RSA
        val specification = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY)
            .setDigests("SHA-${algorithm.hashBits}")
        if (curve != null) {
            specification.setAlgorithmParameterSpec(ECGenParameterSpec(curve.platformName))
        } else {
            val isPss = algorithm.kind == JwsAlgorithm.Kind.RSA_PSS
            specification.setKeySize(RSA_KEY_BITS)
                .setCertificateSerialNumber(BigInteger.valueOf(CERTIFICATE_NUMBER))
                .setCertificateSubject(X500Principal("CN=$alias"))
                .setSignaturePaddings(
                    if (isPss) KeyProperties.SIGNATURE_PADDING_RSA_PSS else KeyProperties.SIGNATURE_PADDING_RSA_PKCS1,
                )
        }
        return KeyPairGenerator.getInstance(type, PROVIDER).run {
            initialize(specification.build())
            generateKeyPair()
        }
    }

    private fun keyStore() = KeyStore.getInstance(PROVIDER).apply { load(null) }

    private companion object {
        const val PROVIDER = "AndroidKeyStore"
        const val ALIAS_PREFIX = "AndroidSolidServicesApiKeyGenAlias"
        const val RSA_KEY_BITS = 2048
        const val CERTIFICATE_NUMBER = 777L
    }
}

/**
 * A key in the Android Keystore.
 *
 * The Keystore can do only some signatures at the same time, and stops an old one when there are too many.
 * Thus the class limits their number, and does a stopped signature again.
 */
internal class KeystoreProofKey(override val algorithm: JwsAlgorithm, private val pair: KeyPair) : ProofKey {

    override val publicKey: PublicJwk = pair.public.toJwk(algorithm)

    override fun sign(content: ByteArray): ByteArray {
        repeat(ATTEMPTS - 1) { attempt ->
            try {
                return signOnce(content)
            } catch (e: Exception) {
                if (!isStopped(e)) throw e
                Telemetry.log("solid.auth dpop sign retry ${attempt + 1} after keystore operation prune")
            }
            Thread.sleep(PAUSE_MS)
        }
        return signOnce(content)
    }

    private fun signOnce(content: ByteArray): ByteArray {
        permits.acquire()
        try {
            return Signature.getInstance(algorithm.platformName).run {
                initSign(pair.private)
                update(content)
                sign()
            }
        } finally {
            permits.release()
        }
    }

    private fun isStopped(failure: Throwable): Boolean =
        generateSequence(failure) { it.cause }.any { cause -> STOPPED.any { it in cause.message.orEmpty() } }

    private fun PublicKey.toJwk(algorithm: JwsAlgorithm): PublicJwk = when (this) {
        is ECPublicKey -> PublicJwk.Ec(requireNotNull(algorithm.curve), w.affineX.toByteArray(), w.affineY.toByteArray())
        is RSAPublicKey -> PublicJwk.Rsa(modulus.toByteArray(), publicExponent.toByteArray())
        else -> error("The Android Keystore gave a key of an unknown type.")
    }

    private companion object {
        const val ATTEMPTS = 3
        const val PAUSE_MS = 25L
        val STOPPED = listOf("Pruned", "INVALID_OPERATION_HANDLE", "Invalid operation handle")
        val permits = Semaphore(4)
    }
}
