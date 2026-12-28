package com.erfangholami.androidsolidservices.api.auth.implementation

import com.erfangholami.androidsolidservices.api.testing.RecordingTelemetry
import kotlinx.cinterop.ExperimentalForeignApi
import platform.CoreFoundation.CFRetain
import platform.Foundation.CFBridgingRelease
import platform.Security.SecKeyCopyAttributes
import platform.Security.kSecAttrTokenIDSecureEnclave
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class KeychainProofKeysTest {

    private val content = "a proof".encodeToByteArray()

    private fun ProofKey.assertSigns() = assertTrue(isSignatureOf(publicKey, algorithm, content, sign(content)), algorithm.name)

    @Test
    fun `a session finds its key again`() = withKeychain { group, keys ->
        JwsAlgorithm.entries.forEach { algorithm ->
            val key = keys.key("session-1", algorithm).also { it.assertSigns() }

            val again = KeychainProofKeys(group).key("session-1", algorithm).also { it.assertSigns() }

            assertEquals(key.publicKey.toJson(), again.publicKey.toJson(), algorithm.name)
            assertNotEquals(key.publicKey.toJson(), keys.key("session-2", algorithm).publicKey.toJson(), algorithm.name)
        }
    }

    @Test
    fun `the end of a session deletes only its own keys`() = withKeychain { _, keys ->
        val first = keys.key("session-1", JwsAlgorithm.ES256).publicKey.toJson()
        val second = keys.key("session-2", JwsAlgorithm.ES256).publicKey.toJson()

        keys.delete("session-1")
        keys.delete("session-3")

        assertNotEquals(first, keys.key("session-1", JwsAlgorithm.ES256).publicKey.toJson())
        assertEquals(second, keys.key("session-2", JwsAlgorithm.ES256).publicKey.toJson())
        keys.deleteAll()
        assertNotEquals(second, keys.key("session-2", JwsAlgorithm.ES256).publicKey.toJson())
    }

    @Test
    fun `the secure enclave holds the key that it can hold`() = withKeychain { group, keys ->
        JwsAlgorithm.entries.forEach { algorithm ->
            keys.key("session-1", algorithm)

            assertEquals(algorithm == JwsAlgorithm.ES256, isInEnclave("${group}_session-1_$algorithm"), algorithm.name)
        }
    }

    @OptIn(ExperimentalForeignApi::class)
    private fun isInEnclave(tag: String): Boolean = withCoreFoundation {
        val key = assertNotNull(Keychain.key(tag)).owned()
        val attributes = CFBridgingRelease(SecKeyCopyAttributes(key)) as Map<*, *>
        attributes.containsValue(CFBridgingRelease(CFRetain(kSecAttrTokenIDSecureEnclave)))
    }

    @Test
    fun `a new key leaves a trace`() = withKeychain { group, keys ->
        RecordingTelemetry().use { telemetry ->
            keys.key("session-1", JwsAlgorithm.ES256)
            keys.key("session-1", JwsAlgorithm.ES256)

            assertEquals(listOf("solid.auth dpop key generated (alias=${group}_session-1_ES256)"), telemetry.logs)
        }
    }
}
