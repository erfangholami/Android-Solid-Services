package com.erfangholami.androidsolidservices.api.auth.implementation

import com.erfangholami.androidsolidservices.api.testing.LocalServer
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class IdTokenVerifierTest {

    private var now = 1_790_000_000_000L
    private val seconds get() = now / 1000
    private val key = softwareKey(JwsAlgorithm.ES256)
    private var published: List<JsonObject>? = listOf(named(key, "k1"))
    private val server = LocalServer {
        val keys = published
        if (keys == null) {
            LocalServer.Reply(503)
        } else {
            LocalServer.Reply(200, body = buildJsonObject { put("keys", JsonArray(keys)) }.toString().encodeToByteArray())
        }
    }
    private val configuration = configurationOf(server.address)
    private val request = assertNotNull(sessionBeforeTokens(configuration).codeRequest())
    private val account = accountOf(ALICE, sessionWith(now, "refresh-1", configuration))
    private val verifier = IdTokenVerifier(OidcClient(ProofSigners(FakeKeyStore()) { now }, { now }), { now })

    @AfterTest
    fun close() = server.close()

    private fun named(key: ProofKey, id: String, use: String? = null) = JsonObject(
        key.publicKey.toJson() + buildJsonObject {
            put("kid", id)
            use?.let { put("use", it) }
        },
    )

    private fun token(
        vararg changes: Pair<String, JsonElement?>,
        signer: ProofKey = key,
        keyId: String? = "k1",
    ): IdToken {
        val claims = mapOf(
            "iss" to JsonPrimitive(server.address),
            "webid" to JsonPrimitive(ALICE),
            "aud" to JsonPrimitive("client-1"),
            "nonce" to JsonPrimitive("nonce-1"),
            "iat" to JsonPrimitive(seconds),
            "exp" to JsonPrimitive(seconds + 300),
        ) + changes
        val header = buildJsonObject {
            put("alg", signer.algorithm.name)
            keyId?.let { put("kid", it) }
        }
        val present = claims.mapNotNull { (name, value) -> value?.let { name to it } }.toMap()
        return assertNotNull(IdToken.parse(JsonWebToken.signed(header, JsonObject(present), signer)))
    }

    private suspend fun isSignIn(token: IdToken) = verifier.isValidSignIn(token, request)

    private suspend fun isRefresh(token: IdToken) = verifier.isValidRefresh(token, account)

    @Test
    fun `a good token proves the identity of the user`() = runBlocking<Unit> {
        assertTrue(isSignIn(token()))
        assertTrue(isRefresh(token()))
        assertTrue(isSignIn(token("iss" to JsonPrimitive("${server.address}/"))), "a slash at the end makes no difference")
        assertTrue(isSignIn(token(keyId = null)))
        assertTrue(isSignIn(token("aud" to JsonArray(listOf(JsonPrimitive("solid"), JsonPrimitive("client-1"))))))
        assertTrue(isSignIn(token("aud" to JsonPrimitive("solid"), "azp" to JsonPrimitive("client-1"))))
        assertEquals(1, server.requestCount, "the keys of the provider stay for some hours")
    }

    @Test
    fun `each claim must fit`() = runBlocking<Unit> {
        listOf<Pair<String, JsonElement?>>(
            "iss" to JsonPrimitive("https://other.example"),
            "iss" to null,
            "aud" to JsonPrimitive("other-client"),
            "aud" to null,
            "nonce" to JsonPrimitive("nonce-2"),
            "nonce" to null,
            "exp" to JsonPrimitive(seconds - 1),
            "exp" to null,
            "iat" to JsonPrimitive(seconds - 601),
            "iat" to JsonPrimitive(seconds + 601),
            "iat" to null,
            "nbf" to JsonPrimitive(seconds + 601),
        ).forEach { assertFalse(isSignIn(token(it)), "$it") }
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `a clock that is slow does not refuse a new token`() = runBlocking<Unit> {
        val token = token("nbf" to JsonPrimitive(seconds + 30), "iat" to JsonPrimitive(seconds + 30))

        assertTrue(isSignIn(token))
        assertTrue(isRefresh(token))
    }

    @Test
    fun `a refreshed token must name the same user at the same provider`() = runBlocking<Unit> {
        assertFalse(isRefresh(token("webid" to JsonPrimitive(BOB))))
        assertFalse(isRefresh(token("iss" to JsonPrimitive("https://other.example"))))
        assertFalse(isRefresh(token("exp" to JsonPrimitive(seconds - 1))))
        assertTrue(isRefresh(token("nonce" to null, "aud" to JsonPrimitive("solid"))))
    }

    @Test
    fun `a new key of the provider works at once`() = runBlocking<Unit> {
        assertTrue(isSignIn(token()))
        val next = softwareKey(JwsAlgorithm.ES256)
        published = listOf(named(key, "k1"), named(next, "k2"))

        assertTrue(isSignIn(token(signer = next, keyId = "k2")))
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `a key that the provider does not publish proves nothing`() = runBlocking<Unit> {
        val other = softwareKey(JwsAlgorithm.ES256)

        assertFalse(isSignIn(token(signer = other)))
        assertFalse(isRefresh(token(signer = other)))
        assertFalse(isSignIn(token(signer = other, keyId = "k9")))
        assertFalse(isSignIn(token(signer = other, keyId = null)))
        published = listOf(named(other, "k9", use = "enc"))
        assertFalse(isSignIn(token(signer = other, keyId = "k9")), "this key is for a different purpose")
    }

    @Test
    fun `without the keys of the provider only a refresh goes on`() = runBlocking<Unit> {
        published = null

        assertFalse(isSignIn(token()))
        assertTrue(isRefresh(token()))
    }

    @Test
    fun `known keys work on when the provider does not answer`() = runBlocking<Unit> {
        assertTrue(isSignIn(token()))
        published = null
        now += 7 * 60 * 60 * 1000L

        assertTrue(isSignIn(token()))
        assertEquals(2, server.requestCount, "the client asks again after some hours")
    }
}
