package com.erfangholami.androidsolidservices.api.auth.implementation

import com.erfangholami.androidsolidservices.shared.model.profile.SolidAccount
import com.erfangholami.androidsolidservices.shared.vocab.FOAF
import com.erfangholami.androidsolidservices.shared.vocab.Solid
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlin.io.encoding.Base64
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SolidAccountsTest {

    private var now = 1_790_000_000_000L
    private val provider = FakeProvider { now }
    private val keys = FakeKeyStore()
    private val store = FakeSessionStore()
    private val accounts = SolidAccountsImplementation(store, keys, { now })

    @AfterTest
    fun close() = provider.close()

    private suspend fun signIn(): String {
        val request = accounts.signIn.begin(null, provider.issuer, "Test app", REDIRECT, null)
        return accounts.signIn.finish(provider.agree(request.address()))
    }

    private suspend fun tokenOf(webId: String): String? =
        accounts.authHeaders(webId, "GET", provider.document)["Authorization"]

    private suspend fun <T> eventually(flow: kotlinx.coroutines.flow.Flow<T>, condition: (T) -> Boolean): T =
        withTimeout(5_000) { flow.first(condition) }

    @Test
    fun `an old token becomes a new one`() = runBlocking<Unit> {
        val webId = signIn()
        val firstToken = tokenOf(webId)
        val firstRefreshToken = provider.refreshToken

        now += 600_000
        assertTrue(accounts.hasValidToken(webId))

        assertNotEquals(firstToken, tokenOf(webId))
        assertNotEquals(firstRefreshToken, provider.refreshToken)
        assertEquals(provider.refreshToken, store.written.getValue(webId).session.refreshToken)
        val (exchange, refresh) = provider.requestsTo("/token")
        assertEquals(
            mapOf("grant_type" to "refresh_token", "refresh_token" to firstRefreshToken, "client_id" to "registered-client"),
            "?${refresh.text}".queryParameters(),
        )
        assertEquals(
            "registered-client:registered%20secret",
            Base64.decode(refresh.header("Authorization").orEmpty().removePrefix("Basic ")).decodeToString().replace("+", "%20"),
        )
        val (firstKey, secondKey) = listOf(exchange, refresh).map {
            assertNotNull(JsonWebToken.parse(it.header("DPoP").orEmpty())).header["jwk"]
        }
        assertEquals(firstKey, secondKey, "the tokens belong to the key of the sign-in")
    }

    @Test
    fun `a fresh token stays until somebody forces a new one`() = runBlocking<Unit> {
        val webId = signIn()
        val token = tokenOf(webId)

        assertTrue(accounts.hasValidToken(webId))
        assertEquals(token, tokenOf(webId))

        assertTrue(accounts.hasValidToken(webId, forceRefresh = true))
        assertNotEquals(token, tokenOf(webId))
    }

    @Test
    fun `the refusal of the refresh token ends the session but not the account`() = runBlocking<Unit> {
        val webId = signIn()
        now += 600_000
        provider.refusal = "invalid_grant"

        assertFalse(accounts.hasValidToken(webId))

        assertFalse(accounts.isUserAuthorized())
        val expired = eventually(accounts.expiredProfilesFlow) { it.isNotEmpty() }.single()
        assertEquals("invalid_grant", expired.sessionError?.substringBefore(':'))
        assertEquals(webId, expired.userInfo?.webId)
        assertEquals(emptyList(), eventually(accounts.loggedInProfilesFlow) { it.isEmpty() })
        assertFalse(accounts.hasValidToken(webId))
        assertEquals(2, provider.requestsTo("/token").size, "nobody sends a dead refresh token again")
    }

    @Test
    fun `a provider without an answer costs no session`() = runBlocking<Unit> {
        val webId = signIn()
        now += 600_000
        provider.refusal = "temporarily_unavailable"
        assertFalse(accounts.hasValidToken(webId), "the token is too old")

        provider.refusal = null

        assertTrue(accounts.hasValidToken(webId))
    }

    @Test
    fun `a refreshed ID token must name the same user`() = runBlocking<Unit> {
        val webId = signIn()
        provider.claims = { put("webid", BOB) }

        assertTrue(accounts.hasValidToken(webId, forceRefresh = true), "the old token still works")

        assertNotEquals(provider.refreshToken, store.written.getValue(webId).session.refreshToken)
        assertEquals(webId, accounts.getProfile(webId).userInfo?.webId)
    }

    @Test
    fun `an account that goes takes its key with it`() = runBlocking<Unit> {
        val webId = signIn()

        accounts.removeProfile(webId)

        assertEquals(emptyMap(), store.written)
        assertEquals(emptySet(), keys.keys.keys)
        assertNull(accounts.getActiveWebId())
        assertFalse(accounts.hasValidToken(webId))
        assertFailsWith<NoSuchElementException> { accounts.getProfile(webId) }
    }

    @Test
    fun `all accounts go with all keys`() = runBlocking<Unit> {
        signIn()

        accounts.removeAllProfiles()

        assertEquals(emptyMap(), store.written)
        assertEquals(emptySet(), keys.keys.keys)
        assertFalse(accounts.isUserAuthorized())
        assertEquals(emptyList<SolidAccount>(), accounts.getAllLoggedInProfiles())
    }

    @Test
    fun `the accounts are there after a new start of the app`() = runBlocking<Unit> {
        val webId = signIn()

        val restarted = SolidAccountsImplementation(store, keys, { now })

        assertEquals(webId, restarted.getActiveWebId())
        assertTrue(restarted.isUserAuthorized())
        assertTrue(restarted.hasValidToken(webId, forceRefresh = true))
    }

    @Test
    fun `the profile of a user can change`() = runBlocking<Unit> {
        val webId = signIn()
        assertNull(accounts.getProfile(webId).webId?.getName())
        provider.profile = "<#me> <${Solid.OIDC_ISSUER}> <${provider.issuer}> ; <${FOAF.NAME}> \"Alice\" ."

        val reloaded = accounts.reloadProfile(webId)

        assertEquals("Alice", reloaded.webId?.getName())
        assertEquals("Alice", accounts.getActiveProfile().webId?.getName())
        assertTrue(accounts.getProfile(webId).isAuthorized)
    }

    @Test
    fun `the end of a session is a page of the provider`() = runBlocking<Unit> {
        val webId = signIn()

        val address = accounts.signOutRequest(webId, "$REDIRECT/bye").address()

        assertTrue(address.startsWith("${provider.issuer}/logout?"))
        assertEquals("$REDIRECT/bye", address.queryParameters()["post_logout_redirect_uri"])
        assertEquals(store.written.getValue(webId).session.idToken, address.queryParameters()["id_token_hint"])
        assertEquals(22, address.queryParameters()["state"]?.length)
    }

    @Test
    fun `the reason why a session has no page for its end`() = runBlocking<Unit> {
        suspend fun reason(webId: String) =
            assertFailsWith<OidcException> { accounts.signOutRequest(webId, REDIRECT) }.message

        assertEquals("No profile found for $BOB", reason(BOB))
        val webId = signIn()
        now += 600_000
        provider.refusal = "invalid_grant"
        assertEquals("The session for this account has already expired; sign in again instead.", reason(webId))
        provider.refusal = null
        provider.published = { put("end_session_endpoint", "") }
        assertEquals("The provider cannot end a session. It has no 'end_session_endpoint'.", reason(signIn()))
    }

    @Test
    fun `a provider without DPoP gives a token for each owner`() = runBlocking<Unit> {
        val configuration = configurationOf(provider.issuer) {
            putJsonArray("token_endpoint_auth_methods_supported") {}
        }.let { it.copy(discoveryDoc = kotlinx.serialization.json.JsonObject(it.discoveryDoc.orEmpty() - "dpop_signing_alg_values_supported")) }
        val session = sessionWith(now + 600_000, configuration = configuration, tokenType = "Bearer")
        val bearer = SolidAccountsImplementation(FakeSessionStore(mapOf(ALICE to accountOf(ALICE, session)), ALICE), keys, { now })

        assertTrue(bearer.hasValidToken(ALICE))
        assertEquals(mapOf("Authorization" to "Bearer access-1"), bearer.authHeaders(ALICE, "GET", provider.document))
        bearer.updateDPoPNonce(ALICE, provider.document, "nonce")
        assertEquals(emptySet(), keys.keys.keys)
    }

    @Test
    fun `nobody gets headers without a token`() = runBlocking<Unit> {
        val before = SolidAccountsImplementation(FakeSessionStore(mapOf(ALICE to accountOf(ALICE, sessionBeforeTokens()))), keys, { now })

        assertFailsWith<IllegalStateException> { before.authHeaders(ALICE, "GET", provider.document) }
        assertFailsWith<NoSuchElementException> { before.authHeaders(BOB, "GET", provider.document) }
    }
}
