package com.erfangholami.androidsolidservices.api.auth.implementation

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OidcMessagesTest {

    private val now = 1_790_000_000_000L

    @Test
    fun `the scopes of the request have the names of the specification`() {
        assertEquals("webid", OidcConstants.AUTHORIZATION_REQUEST_SCOPE_WEBID)
        assertEquals("openid", OidcConstants.AUTHORIZATION_REQUEST_SCOPE_OPENID)
        assertEquals("offline_access", OidcConstants.AUTHORIZATION_REQUEST_SCOPE_OFFLINE_ACCESS)
    }

    @Test
    fun `the WebID comes from its own claim or from the subject`() {
        fun webIdOf(vararg claims: Pair<String, String>) = assertNotNull(
            IdToken.parse(
                JsonWebToken.signed(
                    header = buildJsonObject { put("alg", "ES256") },
                    claims = buildJsonObject { claims.forEach { (name, value) -> put(name, value) } },
                    key = softwareKey(JwsAlgorithm.ES256),
                ),
            ),
        ).webId

        assertEquals(ALICE, webIdOf("webid" to ALICE, "sub" to "opaque-subject-123"))
        assertEquals(BOB, webIdOf("sub" to BOB))
        assertEquals(BOB, webIdOf("webId" to ALICE, "sub" to BOB), "the claim has only small letters")
        assertNull(webIdOf())
    }

    @Test
    fun `an address keeps the query that it has`() {
        assertEquals("https://op.example/a?b=c%26d&e=f%20g", "https://op.example/a?b=c%26d".withQuery("e" to "f g"))
        assertEquals("https://op.example/a?b=%26%3D%2B%23", "https://op.example/a".withQuery("b" to "&=+#", "c" to null))
    }

    @Test
    fun `the parameters of an address have their escapes decoded`() {
        assertEquals(
            mapOf("code" to "a b+c", "state" to "é=1", "empty" to "", "alone" to ""),
            "app://callback?code=a+b%2Bc&state=%C3%A9=1&empty=&alone#fragment?x=y".queryParameters(),
        )
        assertEquals(emptyMap(), "app://callback".queryParameters())
        assertEquals(mapOf("broken" to "%zz"), "app://callback?broken=%zz".queryParameters())
    }

    @Test
    fun `a request for tokens has only the parameters that it needs`() {
        val session = sessionWith(now, refreshToken = "refresh-1")

        assertEquals(
            listOf(
                "grant_type" to "authorization_code",
                "redirect_uri" to REDIRECT,
                "code" to "code-1",
                "code_verifier" to "verifier-1",
            ),
            assertNotNull(session.codeRequest()).parameters(),
        )
        assertEquals(
            listOf("grant_type" to "refresh_token", "refresh_token" to "refresh-1"),
            assertNotNull(session.refreshRequest()).parameters(),
        )
        assertNull(sessionWith(now).refreshRequest())
        assertNull(OidcSession().codeRequest())
    }

    @Test
    fun `the end of a token is a time of this device`() {
        val request = assertNotNull(sessionBeforeTokens().codeRequest())
        fun answer(change: Map<String, Any?>): TokenResponse? = TokenResponse.of(
            request,
            buildJsonObject {
                put("token_type", "DPoP")
                change.forEach { (name, value) ->
                    when (value) {
                        null -> put(name, JsonNull)
                        is Number -> put(name, value)
                        else -> put(name, value.toString())
                    }
                }
            },
            now,
        )

        assertEquals(now + 300_000, answer(mapOf("expires_in" to 300))?.accessTokenExpirationTime)
        assertEquals(now + 300_000, answer(mapOf("expires_in" to "300"))?.accessTokenExpirationTime)
        assertNull(answer(emptyMap())?.accessTokenExpirationTime)
        assertNull(answer(mapOf("refresh_token" to null))?.refreshToken)
        assertEquals(mapOf("more" to "1"), answer(mapOf("more" to 1, "access_token" to "a"))?.additionalParameters)
        assertNull(TokenResponse.of(request, buildJsonObject { put("access_token", "a") }, now))
    }

    @Test
    fun `an identity of the app fits as long as its secret works`() {
        val configuration = configurationOf()

        assertTrue(registrationAt(configuration).fits(REDIRECT, now))
        assertTrue(registrationAt(configuration, clientSecretExpiresAt = 0).fits(REDIRECT, now))
        assertTrue(registrationAt(configuration, clientSecretExpiresAt = now / 1000 + 1).fits(REDIRECT, now))
        assertFalse(registrationAt(configuration, clientSecretExpiresAt = now / 1000).fits(REDIRECT, now))
        assertFalse(registrationAt(configuration).fits("https://other.example/", now))
    }

    @Test
    fun `a provider document must have what a sign-in needs`() {
        listOf("issuer", "jwks_uri", "authorization_endpoint", "token_endpoint").forEach { name ->
            val problem = assertFailsWith<OidcException>(name) { OidcConfiguration.of(JsonObject(providerDocument() - name)) }
            assertEquals("The document of the provider has no '$name'.", problem.message)
        }
        assertNull(OidcConfiguration.of(JsonObject(providerDocument() - "registration_endpoint")).registrationEndpoint)
    }

    @Test
    fun `the app selects what the provider supports`() {
        fun configurationWith(field: String, vararg values: String) =
            configurationOf { putJsonArray(field) { values.forEach { add(it) } } }

        val tokens = "id_token_signing_alg_values_supported"
        assertEquals("RS256", configurationWith(tokens, "ES256", "RS256").idTokenAlgorithm)
        assertEquals("PS512", configurationWith(tokens, "none", "PS512").idTokenAlgorithm)
        assertEquals("EdDSA", configurationWith(tokens, "EdDSA").idTokenAlgorithm)
        assertEquals("RS256", configurationWith(tokens).idTokenAlgorithm)
        val methods = "token_endpoint_auth_methods_supported"
        assertEquals("client_secret_basic", configurationWith(methods, "none", "client_secret_basic").tokenEndpointAuthMethod)
        assertEquals("none", configurationWith(methods, "private_key_jwt", "none").tokenEndpointAuthMethod)
        assertEquals("client_secret_post", configurationWith(methods, "client_secret_post").tokenEndpointAuthMethod)
        assertEquals("client_secret_basic", configurationWith(methods).tokenEndpointAuthMethod)
    }

    @Test
    fun `an address of a provider that a person typed gets its scheme`() {
        mapOf(
            "solidcommunity.net" to "https://solidcommunity.net",
            "https://login.inrupt.com" to "https://login.inrupt.com",
            "example.org/oidc/" to "https://example.org/oidc/",
            "  https://example.org \n" to "https://example.org",
            "HTTPS://example.org" to "https://example.org",
            "http://localhost:3000" to "http://localhost:3000",
            "http://127.0.0.1:3000/" to "http://127.0.0.1:3000/",
        ).forEach { (typed, address) -> assertEquals(address, issuerAddressOf(typed)) }
    }

    @Test
    fun `an address without a secure connection is no provider`() {
        listOf(
            "http://example.org",
            "http://localhost.example.org",
            "http://127.0.0.1.example.org",
            "http://localhost@example.org",
            "ftp://example.org",
            "",
            "   ",
            "https://",
            "https://exa mple.org",
        ).forEach { assertNull(issuerAddressOf(it), it) }
    }

    @Test
    fun `a session does not show its tokens in a log`() {
        val session = sessionWith(now, refreshToken = "refresh-1", idToken = "id-1", registration = registrationAt(configurationOf()))
        val text = accountOf(ALICE, session).toString() + session + session.tokens + session.registration + session.authorization

        listOf("refresh-1", "id-1", "access-1", "secret-1", "code-1", "verifier-1").forEach { assertFalse(it in text, it) }
    }
}
