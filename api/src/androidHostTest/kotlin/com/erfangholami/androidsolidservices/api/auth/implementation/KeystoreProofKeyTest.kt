package com.erfangholami.androidsolidservices.api.auth.implementation

import com.erfangholami.androidsolidservices.api.testing.RecordingTelemetry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.KeyStoreException
import java.security.PrivateKey
import java.security.Provider
import java.security.PublicKey
import java.security.Security
import java.security.Signature
import java.security.SignatureException
import java.security.SignatureSpi
import java.security.spec.ECGenParameterSpec

/** The Android Keystore stops a signature when too many of them run at the same time. */
class KeystoreProofKeyTest {

    private val pair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
    private val key = KeystoreProofKey(JwsAlgorithm.ES256, pair)
    private val content = "header.claims".encodeToByteArray()

    @Before
    fun setUp() {
        failures.clear()
        attempts = 0
        Security.insertProviderAt(BusyKeystore(), 1)
    }

    @After
    fun tearDown() = Security.removeProvider(BusyKeystore.NAME)

    @Test
    fun `a signature that the Keystore stopped runs again`() = RecordingTelemetry().use { telemetry ->
        failures += SignatureException(KeyStoreException("Pruned"))
        failures += SignatureException("Invalid operation handle")

        val signature = key.sign(content)

        assertEquals(3, attempts)
        assertTrue(isSignatureOf(key.publicKey, JwsAlgorithm.ES256, content, signature))
        assertEquals(2, telemetry.logs.count { "dpop sign retry" in it })
    }

    @Test
    fun `the third failure is the last`() {
        repeat(4) { failures += SignatureException(KeyStoreException("INVALID_OPERATION_HANDLE")) }

        assertThrows(SignatureException::class.java) { key.sign(content) }

        assertEquals(3, attempts)
    }

    @Test
    fun `a different failure does not run again`() {
        val failure = SignatureException("The key is locked.")
        failures += failure

        assertSame(failure, assertThrows(SignatureException::class.java) { key.sign(content) })

        assertEquals(1, attempts)
    }

    class BusyKeystore : Provider(NAME, 1.0, "Signs, and stops the signatures in the list.") {
        init {
            put("Signature.SHA256withECDSA", BusySignature::class.java.name)
        }

        companion object {
            const val NAME = "BusyKeystore"
        }
    }

    class BusySignature : SignatureSpi() {

        private val platform = Signature.getInstance("SHA256withECDSA", "SunEC")

        override fun engineInitVerify(key: PublicKey): Unit = platform.initVerify(key)

        override fun engineInitSign(key: PrivateKey): Unit = platform.initSign(key)

        override fun engineUpdate(value: Byte): Unit = platform.update(value)

        override fun engineUpdate(bytes: ByteArray, offset: Int, length: Int): Unit = platform.update(bytes, offset, length)

        override fun engineSign(): ByteArray {
            attempts++
            failures.removeFirstOrNull()?.let { throw it }
            return platform.sign()
        }

        override fun engineVerify(signature: ByteArray): Boolean = platform.verify(signature)

        @Deprecated("The base class demands it.")
        override fun engineSetParameter(name: String, value: Any): Unit = throw UnsupportedOperationException()

        @Deprecated("The base class demands it.")
        override fun engineGetParameter(name: String): Any = throw UnsupportedOperationException()
    }

    private companion object {
        val failures = ArrayDeque<SignatureException>()
        var attempts = 0
    }
}
