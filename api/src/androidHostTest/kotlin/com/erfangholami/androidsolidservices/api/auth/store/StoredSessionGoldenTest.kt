package com.erfangholami.androidsolidservices.api.auth.store

import com.erfangholami.androidsolidservices.api.auth.ProfileList
import com.erfangholami.androidsolidservices.api.auth.implementation.SessionState
import com.erfangholami.androidsolidservices.shared.model.profile.WebId
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.File

/**
 * The storage contract with every phone that has a signed-in account: a session file written by
 * version 0.8.1 still loads, and what this version writes has the same structure.
 *
 * A failure here means that an app update signs its users out, or that a return to the previous
 * version does. The file came from the version 0.8.1 with AppAuth: nobody can record it again. All
 * tokens in it are invented.
 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34])
class StoredSessionGoldenTest {

    @Test
    fun `a full session written by 0_8_1 loads with everything a refresh needs`() {
        val profile = load().profiles.getValue(ALICE)

        assertTrue(profile.session.isAuthorized)
        assertEquals("alice-access", profile.session.accessToken)
        assertEquals("alice-refresh", profile.session.refreshToken)
        assertEquals("header.alice.signature", profile.session.idToken)
        assertEquals(EXPIRES_AT, profile.session.tokens?.accessTokenExpirationTime)
        assertEquals("registered-client", profile.session.registration?.clientId)
        assertEquals("registered-secret", profile.session.registration?.clientSecret)
        assertEquals("$ISSUER/token", profile.session.configuration?.tokenEndpoint)
        assertEquals(ALICE, profile.userInfo?.webId)
        assertEquals("alice-key", profile.dpopKeyId)
        assertEquals("Alice Örn", profile.webId?.getName())
        assertEquals(listOf("https://alice.pod.example/"), profile.webId?.getStorages())
        assertEquals(listOf(ISSUER), profile.webId?.getOidcIssuers())
        assertEquals(
            listOf("grant_type" to "refresh_token", "refresh_token" to "alice-refresh"),
            profile.session.refreshRequest()?.parameters(),
        )
    }

    @Test
    fun `a session from before per-account keys loads without a key id`() {
        val profile = load().profiles.getValue(BOB)

        assertTrue(profile.session.isAuthorized)
        assertNull(profile.session.refreshToken)
        assertNull(profile.dpopKeyId)
        assertNull(profile.webId)
        assertNull(profile.userInfo)
    }

    @Test
    fun `a session that the provider ended loads as ended`() {
        val profile = load().profiles.getValue(CAROL)

        assertFalse(profile.session.isAuthorized)
        assertEquals("invalid_grant", profile.session.error?.error)
        assertEquals(SessionState.Revoked, SessionState.of(profile))
    }

    @Test
    fun `a session that is written again keeps the structure of the file`() {
        val written = Json.encodeToString(ProfileList.serializer(), load())

        assertEquals(structure(GOLDEN.readText()), structure(written))
    }

    private fun load(): ProfileList =
        runBlocking { ProfileListSerializer(File("no-failures")).readFrom(ByteArrayInputStream(GOLDEN.readBytes())) }

    private fun structure(file: String): Map<String, Map<String, Any?>> =
        Json.parseToJsonElement(file).jsonObject.getValue("profiles").jsonObject.mapValues { (_, profile) ->
            profile.jsonObject.mapValues { (field, value) ->
                val text = value.jsonPrimitive.content
                when {
                    text.isEmpty() || field == "dpopKeyId" -> text
                    field == "webId" -> webIdStructure(Json.parseToJsonElement(text).jsonObject)
                    else -> Json.parseToJsonElement(text)
                }
            }
        }

    private fun webIdStructure(webId: JsonObject): Map<String, Any?> = webId.mapValues { (field, value: JsonElement) ->
        if (field == "dataset") WebId.readFromString(webId.toString()).getAllQuads().toSet() else value
    }

    private companion object {
        const val ALICE = "https://alice.pod.example/profile/card#me"
        const val BOB = "https://bob.pod.example/profile/card#me"
        const val CAROL = "https://carol.pod.example/profile/card#me"
        const val ISSUER = "https://login.pod.example"
        const val EXPIRES_AT = 1_800_000_000_000L
        val GOLDEN = File("src/androidHostTest/resources/auth/profiles-0.8.1.json")
    }
}
