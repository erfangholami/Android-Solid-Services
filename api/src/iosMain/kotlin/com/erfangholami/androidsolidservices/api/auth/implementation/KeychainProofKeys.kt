package com.erfangholami.androidsolidservices.api.auth.implementation

import com.erfangholami.androidsolidservices.api.auth.implementation.Keychain.attributesOfKey
import com.erfangholami.androidsolidservices.shared.telemetry.Telemetry
import com.erfangholami.androidsolidservices.shared.telemetry.TelemetryAttribute
import kotlinx.cinterop.ExperimentalForeignApi
import platform.Security.SecAccessControlCreateWithFlags
import platform.Security.kSecAccessControlPrivateKeyUsage
import platform.Security.kSecAttrAccessControl
import platform.Security.kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
import platform.Security.kSecAttrTokenIDSecureEnclave

/**
 * The keys in the Keychain of iOS.
 *
 * A key for `ES256` is in the Secure Enclave when the device has one. The Secure Enclave has no other type of
 * key, thus the keys for the other algorithms are in the Keychain itself.
 *
 * @param group the name that all keys of this object share.
 */
@OptIn(ExperimentalForeignApi::class)
internal class KeychainProofKeys(private val group: String = GROUP) : ProofKeyStore {

    override fun key(keyId: String?, algorithm: JwsAlgorithm): ProofKey {
        val tag = tagOf(keyId, algorithm)
        val key = try {
            Keychain.key(tag)
        } catch (e: KeychainException) {
            Telemetry.recordException(
                e,
                TelemetryAttribute.OPERATION to "solid.auth.dpop_key",
                "auth_error" to "dpop_key_unrecoverable",
            )
            throw e
        }
        if (key != null) return SecKeyProofKey(algorithm, key)
        Telemetry.log("solid.auth dpop key generated (alias=$tag)")
        return keyInEnclave(tag, algorithm) ?: SecKeyProofKey.create(algorithm) { attributesOfKey(tag, group) }
    }

    override fun delete(keyId: String) {
        try {
            JwsAlgorithm.entries.forEach { Keychain.deleteKey(tagOf(keyId, it)) }
        } catch (e: KeychainException) {
            Telemetry.log("solid.auth dpop key not deleted (status ${e.status})")
        }
    }

    fun deleteAll(): Unit = Keychain.deleteKeys(group)

    private fun tagOf(keyId: String?, algorithm: JwsAlgorithm) = listOfNotNull(group, keyId, algorithm.name).joinToString("_")

    private fun keyInEnclave(tag: String, algorithm: JwsAlgorithm): ProofKey? {
        if (algorithm != JwsAlgorithm.ES256) return null
        return try {
            SecKeyProofKey.create(algorithm, place = kSecAttrTokenIDSecureEnclave) {
                val access = SecAccessControlCreateWithFlags(
                    allocator = null,
                    protection = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly,
                    flags = kSecAccessControlPrivateKeyUsage,
                    error = null,
                ).owned()
                attributesOfKey(tag, group, kSecAttrAccessControl to access)
            }
        } catch (e: IllegalStateException) {
            Telemetry.log("solid.auth dpop key is not in the secure enclave: ${e.message}")
            null
        }
    }

    private companion object {
        const val GROUP = "com.erfangholami.androidsolidservices.dpop"
    }
}
