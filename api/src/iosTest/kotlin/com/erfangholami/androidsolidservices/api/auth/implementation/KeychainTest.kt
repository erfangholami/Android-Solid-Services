package com.erfangholami.androidsolidservices.api.auth.implementation

import kotlin.test.Test
import kotlin.test.assertEquals

class KeychainTest {

    @Test
    fun `a secret stays until somebody deletes it`() = withKeychain { service, _ ->
        assertEquals(emptyMap(), Keychain.secrets(service))
        Keychain.deleteSecrets(service)

        Keychain.writeSecret(service, "b", "first")
        Keychain.writeSecret(service, "a", "Grüße 😀")
        Keychain.writeSecret(service, "b", "second")

        assertEquals(mapOf("a" to "Grüße 😀", "b" to "second"), Keychain.secrets(service))
        assertEquals(emptyMap(), Keychain.secrets("$service.other"))
        Keychain.deleteSecrets(service, "b")
        assertEquals(mapOf("a" to "Grüße 😀"), Keychain.secrets(service))
        Keychain.deleteSecrets(service)
        assertEquals(emptyMap(), Keychain.secrets(service))
    }

    @Test
    fun `a secret can be large`() = withKeychain { service, _ ->
        val secret = "0123456789".repeat(100_000)

        Keychain.writeSecret(service, "a", secret)

        assertEquals(secret, Keychain.secrets(service)["a"])
    }
}
