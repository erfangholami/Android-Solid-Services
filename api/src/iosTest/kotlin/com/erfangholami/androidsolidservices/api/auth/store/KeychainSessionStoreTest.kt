package com.erfangholami.androidsolidservices.api.auth.store

import com.erfangholami.androidsolidservices.api.auth.Profile
import com.erfangholami.androidsolidservices.api.auth.ProfileSerializer
import com.erfangholami.androidsolidservices.api.auth.implementation.ALICE
import com.erfangholami.androidsolidservices.api.auth.implementation.BOB
import com.erfangholami.androidsolidservices.api.auth.implementation.JwsAlgorithm
import com.erfangholami.androidsolidservices.api.auth.implementation.Keychain
import com.erfangholami.androidsolidservices.api.auth.implementation.KeychainProofKeys
import com.erfangholami.androidsolidservices.api.auth.implementation.sessionWith
import com.erfangholami.androidsolidservices.api.auth.implementation.withKeychain
import com.erfangholami.androidsolidservices.api.testing.RecordingTelemetry
import com.erfangholami.androidsolidservices.shared.model.profile.UserInfo
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import platform.Foundation.NSFileManager
import platform.Foundation.NSTemporaryDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

class KeychainSessionStoreTest {

    private val folder = "${NSTemporaryDirectory()}store-${Uuid.random()}"

    @OptIn(ExperimentalForeignApi::class)
    @AfterTest
    fun deleteFolder() {
        NSFileManager.defaultManager.removeItemAtPath(folder, error = null)
    }

    private fun withStore(test: suspend (service: String, keys: KeychainProofKeys, store: () -> KeychainSessionStore) -> Unit) =
        withKeychain { service, keys ->
            runBlocking { test(service, keys) { KeychainSessionStore(keys, InstallationMarker(folder), service) } }
        }

    private fun profileOf(webId: String, token: String = "refresh-1") =
        Profile(sessionWith(expiresAt = 5, refreshToken = token), UserInfo(webId), dpopKeyId = "key of $webId")

    private fun Map<String, Profile>.texts() = map { (webId, profile) -> webId to Json.encodeToString(ProfileSerializer, profile) }

    @Test
    fun `the next start of the app finds the accounts`() = withStore { _, _, store ->
        val accounts = mapOf(BOB to profileOf(BOB), ALICE to profileOf(ALICE, token = "refresh-2"))
        store().run {
            assertEquals(emptyMap(), profiles().profiles)
            assertNull(activeWebId())
            writeProfile(BOB, profileOf(BOB))
            writeProfile(ALICE, profileOf(ALICE))
            writeProfile(ALICE, profileOf(ALICE, token = "refresh-2"))
            setActiveWebId(ALICE)
        }

        store().run {
            assertEquals(accounts.texts(), profiles().profiles.texts())
            assertEquals(ALICE, activeWebId())
            removeProfile(ALICE)
            setActiveWebId(null)
        }

        store().run {
            assertEquals(setOf(BOB), profiles().profiles.keys)
            assertNull(activeWebId())
            removeAllProfiles()
            assertEquals(emptyMap(), profiles().profiles)
        }
    }

    @Test
    fun `an app that the user installs again knows nobody`() = withStore { _, keys, store ->
        store().run {
            profiles()
            writeProfile(ALICE, profileOf(ALICE))
            setActiveWebId(ALICE)
        }
        val key = keys.key("session-1", JwsAlgorithm.ES256).publicKey.toJson()
        assertEquals(setOf(ALICE), store().profiles().profiles.keys)

        deleteFolder()

        assertEquals(emptyMap(), store().profiles().profiles)
        assertNull(store().activeWebId())
        assertNotEquals(key, keys.key("session-1", JwsAlgorithm.ES256).publicKey.toJson())
    }

    @Test
    fun `an account that nobody can read does not stop the others`() = withStore { service, _, store ->
        store().run {
            profiles()
            writeProfile(ALICE, profileOf(ALICE))
        }
        Keychain.writeSecret(service, BOB, "{\"authState\":\"secret token")

        RecordingTelemetry().use { telemetry ->
            assertEquals(setOf(ALICE), store().profiles().profiles.keys)

            val (failure, attributes) = telemetry.failures.single()
            assertEquals("store_corrupt", attributes["auth_error"])
            assertTrue("secret" !in failure.toString() && failure.cause == null, "a report shows no text of a session")
        }
        assertEquals(setOf(ALICE, BOB), Keychain.secrets(service).keys)
    }
}
