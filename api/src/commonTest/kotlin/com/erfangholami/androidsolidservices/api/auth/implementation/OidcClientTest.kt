package com.erfangholami.androidsolidservices.api.auth.implementation

import com.erfangholami.androidsolidservices.api.testing.LocalServer
import com.erfangholami.androidsolidservices.shared.http.HTTPAcceptType
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.putJsonArray
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OidcClientTest {

    private val now = 1_790_000_000_000L
    private val server = LocalServer()
    private val issuer = server.address
    private val keys = FakeKeyStore()
    private val client = OidcClient(ProofSigners(keys) { now }, { now })
    private val configuration = configurationOf(issuer)
    private val session = sessionWith(now, "refresh-1", configuration, registrationAt(configuration))
    private val refresh = assertNotNull(session.refreshRequest())

    @AfterTest
    fun close() = server.close()

    private fun enqueueJson(status: Int, body: String, vararg headers: Pair<String, String>) =
        server.enqueue(status, "Content-Type" to "application/json", *headers, body = body)

    private suspend fun refusal(status: Int, body: String, vararg headers: Pair<String, String>): OidcException {
        enqueueJson(status, body, *headers)
        return assertFailsWith { client.tokens(session, refresh, "key-1") }
    }

    @Test
    fun `the document of a provider can be at a different address`() = runBlocking<Unit> {
        server.enqueue(302, "Location" to "/moved")
        enqueueJson(200, providerDocument(issuer).toString())

        val configuration = client.discover("$issuer/")

        assertEquals("$issuer/token", configuration.tokenEndpoint)
        assertEquals("/.well-known/openid-configuration", server.takeRequest().path)
        assertEquals("/moved", server.takeRequest().path)
    }

    @Test
    fun `a redirect to an address that is not secure is refused`() = runBlocking<Unit> {
        server.enqueue(302, "Location" to "http://op.example/document")

        assertFailsWith<OidcException> { client.discover(issuer) }
        assertFailsWith<OidcException> { client.discover("http://op.example") }
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `a provider without a document is an error`() = runBlocking<Unit> {
        enqueueJson(404, "{}")
        enqueueJson(200, "[]")
        enqueueJson(200, "<html>")

        repeat(3) { assertFailsWith<OidcException> { client.discover(issuer) } }
    }

    @Test
    fun `the app gets an identity`() = runBlocking<Unit> {
        enqueueJson(201, """{"client_id":"c","client_secret":"s","client_secret_expires_at":0,"client_name":"App"}""")

        val identity = client.register(configuration, "App", REDIRECT)

        assertEquals("c", identity.clientId)
        assertEquals("s", identity.clientSecret)
        assertEquals(mapOf("client_name" to "App"), identity.additionalParameters)
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/register", request.path)
        assertEquals(HTTPAcceptType.JSON, request.header("Content-Type"))
    }

    @Test
    fun `an answer without a client id does not leave the user waiting`() = runBlocking<Unit> {
        enqueueJson(201, "{}")
        enqueueJson(400, """{"error":"invalid_redirect_uri","error_description":"Not this one."}""")
        server.enqueue(500, body = "Oops")

        assertFailsWith<OidcException> { client.register(configuration, "App", REDIRECT) }
        val refusal = assertFailsWith<OidcException> { client.register(configuration, "App", REDIRECT) }
        assertEquals("invalid_redirect_uri", refusal.error)
        assertEquals("Not this one.", refusal.message)
        val failure = assertFailsWith<OidcException> { client.register(configuration, "App", REDIRECT) }
        assertNull(failure.error)
    }

    @Test
    fun `a secret for a provider with DPoP is in the header and the id is in the form`() = runBlocking<Unit> {
        enqueueJson(200, """{"token_type":"DPoP","access_token":"a","expires_in":300,"refresh_token":"r"}""")

        val tokens = client.tokens(session, refresh, "key-1")

        assertEquals("a", tokens.accessToken)
        assertEquals("r", tokens.refreshToken)
        assertEquals(now + 300_000, tokens.accessTokenExpirationTime)
        val request = server.takeRequest()
        assertEquals("Basic Y2xpZW50LTE6c2VjcmV0LTE=", request.header("Authorization"))
        assertEquals(HTTPAcceptType.FORM_URL_ENCODED, request.header("Content-Type"))
        assertEquals("grant_type=refresh_token&refresh_token=refresh-1&client_id=client-1", request.text)
        val proof = assertNotNull(JsonWebToken.parse(request.header("DPoP").orEmpty()))
        assertEquals("$issuer/token", proof.claims.text("htu"))
        assertEquals("POST", proof.claims.text("htm"))
        assertNull(proof.claims.text("ath"))
    }

    @Test
    fun `a provider without DPoP gets the id one time`() = runBlocking<Unit> {
        val plain = OidcConfiguration.of(JsonObject(providerDocument(issuer) - "dpop_signing_alg_values_supported"))
        val withSecret = sessionWith(now, "refresh-1", plain, registrationAt(plain))
        val public = sessionWith(now, "refresh-1", plain)
        repeat(2) { enqueueJson(200, """{"token_type":"Bearer","access_token":"a"}""") }

        client.tokens(withSecret, assertNotNull(withSecret.refreshRequest()), "key-1")
        client.tokens(public, assertNotNull(public.refreshRequest()), "key-1")

        val first = server.takeRequest()
        assertEquals("Basic Y2xpZW50LTE6c2VjcmV0LTE=", first.header("Authorization"))
        assertEquals("grant_type=refresh_token&refresh_token=refresh-1", first.text)
        assertNull(first.header("DPoP"))
        val second = server.takeRequest()
        assertNull(second.header("Authorization"))
        assertEquals("grant_type=refresh_token&refresh_token=refresh-1&client_id=client-1", second.text)
        assertTrue(keys.keys.isEmpty())
    }

    @Test
    fun `an app without a secret names only its id`() = runBlocking<Unit> {
        val public = configurationOf(issuer) { putJsonArray("token_endpoint_auth_methods_supported") { add("none") } }
        val session = sessionWith(now, "refresh-1", public, registrationAt(public))
        enqueueJson(200, """{"token_type":"DPoP","access_token":"a"}""")

        client.tokens(session, assertNotNull(session.refreshRequest()), "key-1")

        assertNull(server.takeRequest().header("Authorization"))
    }

    @Test
    fun `the client tries one more time with the nonce of the provider`() = runBlocking<Unit> {
        enqueueJson(400, """{"error":"use_dpop_nonce"}""", "DPoP-Nonce" to "nonce-1")
        enqueueJson(200, """{"token_type":"DPoP","access_token":"a"}""", "DPoP-Nonce" to "nonce-2")
        enqueueJson(200, """{"token_type":"DPoP","access_token":"b"}""")

        client.tokens(session, refresh, "key-1")
        client.tokens(session, refresh, "key-1")

        val nonces = List(3) { JsonWebToken.parse(server.takeRequest().header("DPoP").orEmpty())?.claims?.text("nonce") }
        assertEquals(listOf(null, "nonce-1", "nonce-2"), nonces)
    }

    @Test
    fun `the client does not try a third time`() = runBlocking<Unit> {
        repeat(2) { enqueueJson(400, """{"error":"use_dpop_nonce"}""", "DPoP-Nonce" to "nonce-$it") }

        assertEquals("use_dpop_nonce", assertFailsWith<OidcException> { client.tokens(session, refresh, "key-1") }.error)

        assertEquals(2, server.requestCount)
    }

    @Test
    fun `each refusal has its reason and comes one time`() = runBlocking<Unit> {
        assertEquals("invalid_grant", refusal(400, """{"error":"invalid_grant"}""").error)
        assertEquals("invalid_client", refusal(401, """{"error":"invalid_client"}""").error)
        assertEquals("use_dpop_nonce", refusal(400, """{"error":"use_dpop_nonce"}""").error, "there is no nonce")
        assertEquals("server_error", refusal(200, """{"error":"server_error"}""").error)
        assertNull(refusal(503, "<html>").error)
        assertNull(refusal(200, "<html>").error)
        assertNull(refusal(307, "", "Location" to "/other").error, "a refresh token follows no redirect")
        assertEquals("invalid_token_response", refusal(200, """{"access_token":"a"}""").error)

        assertEquals(8, server.requestCount)
    }

    @Test
    fun `a provider can ask for a pause`() = runBlocking<Unit> {
        val refusal = refusal(429, "", "Retry-After" to "42")

        assertEquals("rate_limited", refusal.error)
        assertEquals(42L, refusal.retryAfterSeconds)
        assertNull(refusal(429, "", "Retry-After" to "Fri, 31 Dec 1999 23:59:59 GMT").retryAfterSeconds)
    }

    @Test
    fun `a refresh token goes out one time also when the connection breaks`() = runBlocking<Unit> {
        server.enqueue(LocalServer.Reply(headers = listOf("Content-Length" to "100"), content = {}))

        val failure = assertFailsWith<OidcException> { client.tokens(session, refresh, "key-1") }

        assertNull(failure.error, "the provider did not refuse")
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `a key that does not work is not a problem of the provider`() = runBlocking<Unit> {
        val broken = object : ProofKeyStore {
            override fun key(keyId: String?, algorithm: JwsAlgorithm): ProofKey = error("The key is locked.")
            override fun delete(keyId: String): Unit = Unit
        }

        assertFailsWith<IllegalStateException> {
            OidcClient(ProofSigners(broken) { now }, { now }).tokens(session, refresh, "key-1")
        }
        assertEquals(0, server.requestCount)
    }
}
