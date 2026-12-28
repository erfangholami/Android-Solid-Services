package com.erfangholami.androidsolidservices.api.auth.implementation

import com.erfangholami.androidsolidservices.api.testing.RecordingTelemetry
import com.erfangholami.androidsolidservices.shared.result.SolidResultException
import com.erfangholami.androidsolidservices.shared.vocab.FOAF
import com.erfangholami.androidsolidservices.shared.vocab.PIM
import com.erfangholami.androidsolidservices.shared.vocab.RDFS
import com.erfangholami.androidsolidservices.shared.vocab.Solid
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SignInTest {

    private var now = 1_790_000_000_000L
    private val provider = FakeProvider { now }
    private val keys = FakeKeyStore()
    private val store = FakeSessionStore()
    private val telemetry = RecordingTelemetry()
    private val accounts = SolidAccountsImplementation(store, keys, { now })

    @AfterTest
    fun close() {
        telemetry.close()
        provider.close()
    }

    private suspend fun begin(
        webId: String? = null,
        oidcIssuer: String? = provider.issuer,
        clientId: String? = null,
    ): AuthorizationRequest = accounts.signIn.begin(webId, oidcIssuer, "Test app", REDIRECT, clientId)

    private suspend fun signIn(webId: String? = null, clientId: String? = null): String =
        accounts.signIn.finish(provider.agree(begin(webId, clientId = clientId).address()))

    private suspend fun refused(change: suspend () -> Unit = {}): OidcException {
        val redirect = provider.agree(begin().address())
        change()
        return assertFailsWith<OidcException> { accounts.signIn.finish(redirect) }.also { assertNothingStays() }
    }

    private suspend fun assertNothingStays() {
        assertEquals(emptyMap(), store.written)
        assertEquals(emptySet(), keys.keys.keys)
        assertNull(accounts.getActiveWebId())
        assertTrue(telemetry.spans.all { it.isStopped })
    }

    private fun stages() = telemetry.spans.map { it.attributes["stage"] }

    @Test
    fun `a user signs in at a provider that does not know the app`() = runBlocking<Unit> {
        val webId = signIn()

        assertEquals(provider.webId, webId)
        assertEquals(webId, accounts.getActiveWebId())
        assertTrue(accounts.isUserAuthorized())
        assertTrue(accounts.getProfile(webId).hasRefreshToken)
        assertEquals(listOf(provider.issuer), accounts.getProfile(webId).webId?.getOidcIssuers())
        val stored = store.written.getValue(webId)
        assertEquals(provider.refreshToken, stored.session.refreshToken)
        assertEquals("registered-client", stored.session.registration?.clientId)
        assertEquals(setOf(stored.dpopKeyId), keys.keys.keys)
        assertEquals(webId, store.active)
        val span = telemetry.spans.single()
        assertEquals("solid_auth_login", span.name)
        assertEquals(mapOf("outcome" to "success", "issuer" to "127.0.0.1", "refresh_token" to "present"), span.attributes)
        assertTrue(span.isStopped)
    }

    @Test
    fun `the app names itself and what it needs`() = runBlocking<Unit> {
        signIn()

        val registration = Json.parseToJsonElement(provider.requestsTo("/register").single().text).jsonObject
        assertEquals("Test app", registration.text("client_name"))
        assertEquals("native", registration.text("application_type"))
        assertEquals(listOf(REDIRECT), registration.texts("redirect_uris"))
        assertEquals(listOf(REDIRECT), registration.texts("post_logout_redirect_uris"))
        assertEquals(listOf("authorization_code", "refresh_token"), registration.texts("grant_types"))
        assertEquals("client_secret_basic", registration.text("token_endpoint_auth_method"))
        assertEquals("ES256", registration.text("id_token_signed_response_alg"))
        assertEquals("public", registration.text("subject_type"))
    }

    @Test
    fun `the page of the provider gets the scopes and a challenge`() = runBlocking<Unit> {
        val request = begin(clientId = "https://app.example/clientid.jsonld")
        val parameters = request.address().queryParameters()

        assertEquals("webid openid offline_access", parameters["scope"])
        assertEquals("consent", parameters["prompt"])
        assertEquals("query", parameters["response_mode"])
        assertEquals("https://app.example/clientid.jsonld", parameters["client_id"])
        assertEquals("S256", parameters["code_challenge_method"])
        assertEquals(request.codeChallenge, parameters["code_challenge"])
        assertEquals(86, request.codeVerifier?.length)
        assertNull(parameters["code_verifier"])
        assertEquals(emptyList(), provider.requestsTo("/register"))
        val next = begin(clientId = "https://app.example/clientid.jsonld")
        assertNotEquals(request.state, next.state)
        assertNotEquals(request.nonce, next.nonce)
        assertNotEquals(request.codeVerifier, next.codeVerifier)
    }

    @Test
    fun `a WebID names its provider`() = runBlocking<Unit> {
        val request = begin(webId = provider.webId, oidcIssuer = null)

        assertEquals(provider.webId, accounts.signIn.finish(provider.agree(request.address())))
    }

    @Test
    fun `the statement about another person does not select the provider`() = runBlocking<Unit> {
        provider.profile = """
            <#friend> <${Solid.OIDC_ISSUER}> <https://wrong.example> .
            <#me> <${Solid.OIDC_ISSUER}> <${provider.issuer}> .
        """

        assertTrue(begin(webId = provider.webId, oidcIssuer = null).address().startsWith(provider.issuer))
    }

    @Test
    fun `a provider can ask for a nonce`() = runBlocking<Unit> {
        provider.nonce = "nonce-of-provider"

        assertEquals(provider.webId, signIn())
        assertEquals(2, provider.requestsTo("/token").size)
    }

    @Test
    fun `an answer works one time`() = runBlocking<Unit> {
        val redirect = provider.agree(begin().address())
        accounts.signIn.finish(redirect)

        assertFailsWith<OidcException> { accounts.signIn.finish(redirect) }
        assertEquals(1, provider.requestsTo("/token").size)
        assertTrue(accounts.isUserAuthorized())
    }

    @Test
    fun `an answer to a different question changes nothing`() = runBlocking<Unit> {
        val redirect = provider.agree(begin().address())
        val foreign = REDIRECT.withQuery("code" to "code-of-attacker", "state" to "guess")

        assertFailsWith<OidcException> { accounts.signIn.finish(foreign) }
        assertFailsWith<OidcException> { accounts.signIn.finish(REDIRECT) }

        assertEquals(emptyList(), provider.requestsTo("/token"))
        assertEquals(provider.webId, accounts.signIn.finish(redirect))
    }

    @Test
    fun `a new attempt ends the one before it`() = runBlocking<Unit> {
        val old = provider.agree(begin().address())
        val new = provider.agree(begin().address())

        assertFailsWith<OidcException> { accounts.signIn.finish(old) }
        assertEquals(provider.webId, accounts.signIn.finish(new))
    }

    @Test
    fun `a user can say no`() = runBlocking<Unit> {
        val state = begin().state
        val redirect = REDIRECT.withQuery("error" to "access_denied", "error_description" to "No, thanks.", "state" to state)

        val refusal = assertFailsWith<OidcException> { accounts.signIn.finish(redirect) }

        assertEquals("access_denied", refusal.error)
        assertEquals("No, thanks.", refusal.message)
        assertEquals(listOf("solid.auth login authorization response error=access_denied"), telemetry.logs)
        assertEquals(emptyList(), telemetry.spans)
        assertNothingStays()
    }

    @Test
    fun `an answer without a code is a refusal`() = runBlocking<Unit> {
        val refusal = assertFailsWith<OidcException> {
            accounts.signIn.finish(REDIRECT.withQuery("state" to begin().state))
        }

        assertEquals("missing_response", refusal.error)
    }

    @Test
    fun `a code of another provider goes nowhere`() = runBlocking<Unit> {
        val redirect = REDIRECT.withQuery("code" to "1", "state" to begin().state, "iss" to "https://other.example")

        assertFailsWith<OidcException> { accounts.signIn.finish(redirect) }
        assertEquals(emptyList(), provider.requestsTo("/token"))
        assertNothingStays()
    }

    @Test
    fun `a WebID that does not name the provider proves nothing`() = runBlocking<Unit> {
        refused { provider.profile = "<#me> <${Solid.OIDC_ISSUER}> <https://other.example> ." }

        assertEquals(listOf<String?>("issuer_mismatch"), stages())
    }

    @Test
    fun `an extended profile cannot name a provider`() = runBlocking<Unit> {
        refused {
            provider.profile = """
                <#me> <${Solid.OIDC_ISSUER}> <https://other.example> ; <${RDFS.SEE_ALSO}> </more> .
            """
        }

        assertEquals(listOf<String?>("issuer_mismatch"), stages())
    }

    @Test
    fun `an ID token must answer this request with the key of the provider`() = runBlocking<Unit> {
        refused { provider.claims = { put("nonce", "of another sign-in") } }
        refused { provider.claims = { put("iss", "https://other.example") } }
        refused { provider.claims = { put("exp", now / 1000 - 1) } }
        refused { provider.claims = { put("iat", now / 1000 - 700) } }
        refused {
            provider.claims = {
                putJsonArray("aud") {}
                put("azp", "other-client")
            }
        }
        refused {
            provider.claims = {}
            provider.signingKey = softwareKey(JwsAlgorithm.ES256)
        }

        assertEquals(List<String?>(6) { "id_token_validation" }, stages())
    }

    @Test
    fun `the refusal of the token endpoint has its name`() = runBlocking<Unit> {
        val refusal = refused { provider.refusal = "invalid_client" }

        assertEquals("invalid_client", refusal.error)
        assertEquals(
            mapOf("outcome" to "error", "stage" to "token_exchange", "auth_error" to "invalid_client"),
            telemetry.spans.single().attributes,
        )
    }

    @Test
    fun `a WebID that nobody can read stops the sign-in`() = runBlocking<Unit> {
        provider.claims = { put("webid", "${provider.issuer}/nobody#me") }
        val redirect = provider.agree(begin().address())

        assertFailsWith<SolidResultException> { accounts.signIn.finish(redirect) }

        assertEquals(listOf<String?>("webid_profile"), stages())
        assertNothingStays()
    }

    @Test
    fun `a store that refuses the account leaves no key`() = runBlocking<Unit> {
        val redirect = provider.agree(begin().address())
        store.writeFailures = 1

        assertFailsWith<IllegalStateException> { accounts.signIn.finish(redirect) }

        assertEquals(listOf<String?>("storage"), stages())
        assertNothingStays()
    }

    @Test
    fun `a second sign-in takes the place of the first`() = runBlocking<Unit> {
        val webId = signIn()
        val first = store.written.getValue(webId)

        val request = begin(webId)
        accounts.signIn.finish(provider.agree(request.address()))

        val second = store.written.getValue(webId)
        assertEquals("login", request.prompt)
        assertEquals(1, provider.requestsTo("/register").size, "the app keeps its identity at the provider")
        assertNotEquals(first.dpopKeyId, second.dpopKeyId)
        assertNotEquals(first.session.refreshToken, second.session.refreshToken)
        assertEquals(setOf(second.dpopKeyId), keys.keys.keys)
        assertTrue(accounts.isUserAuthorized())
    }

    @Test
    fun `the profile of the user has its extended documents`() = runBlocking<Unit> {
        provider.profile = """
            <#me> <${Solid.OIDC_ISSUER}> <${provider.issuer}> ;
                <${PIM.STORAGE}> <https://storage.example/> ;
                <${FOAF.NAME}> "Alice" .
        """

        val profile = assertNotNull(accounts.getProfile(signIn()).webId)

        assertEquals("Alice", profile.getName())
        assertEquals(listOf("https://storage.example/"), profile.getStorages())
        val request = provider.requestsTo("/alice/card").single()
        val token = store.written.getValue(provider.webId).session.accessToken
        assertEquals("DPoP $token", request.header("Authorization"))
        val proof = assertNotNull(JsonWebToken.parse(assertNotNull(request.header("DPoP"))))
        assertEquals(sha256(token.orEmpty().encodeToByteArray()).toBase64Url(), proof.claims.text("ath"))
        assertEquals(provider.document, proof.claims.text("htu"))
        assertEquals("GET", proof.claims.text("htm"))
    }

    @Test
    fun `the reason of a refusal before the browser is in the message`() = runBlocking<Unit> {
        suspend fun reasonFor(webId: String?, issuer: String?) =
            assertFailsWith<OidcException> { begin(webId, issuer) }.message.orEmpty()

        assertEquals("Either webId or oidcIssuer must be provided.", reasonFor(null, null))
        assertEquals(
            "'http://example.org' is not a valid provider address. It must be an https URL.",
            reasonFor(null, "http://example.org"),
        )
        assertTrue(reasonFor(null, "${provider.issuer}/no").startsWith("Cannot get access to web-id issuer configurations: "))
        provider.profile = "<#me> <${FOAF.NAME}> \"Alice\" ."
        assertEquals("No OIDC issuers found in WebID profile.", reasonFor(provider.webId, null))
        provider.published = { put("registration_endpoint", "") }
        assertEquals("Cannot register to OpenId: The provider does not register apps.", reasonFor(null, provider.issuer))
        assertFailsWith<SolidResultException> { begin("${provider.issuer}/nobody#me", null) }
    }
}
