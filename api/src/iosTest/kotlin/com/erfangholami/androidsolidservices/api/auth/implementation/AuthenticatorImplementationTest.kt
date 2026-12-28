package com.erfangholami.androidsolidservices.api.auth.implementation

import com.erfangholami.androidsolidservices.shared.result.SolidError
import com.erfangholami.androidsolidservices.shared.result.SolidErrorCode
import com.erfangholami.androidsolidservices.shared.result.SolidResult
import kotlinx.coroutines.runBlocking
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

class AuthenticatorImplementationTest {

    private val now = 1_790_000_000_000L
    private val provider = FakeProvider { now }
    private val opened = mutableListOf<Pair<String, String>>()

    /** What the user does with the page at an address. */
    private var user: (address: String) -> String? = { provider.agree(it) }

    private val authenticator = AuthenticatorImplementation(
        accounts = SolidAccountsImplementation(FakeSessionStore(), FakeKeyStore(), { now }),
        browser = { address, redirectUri ->
            opened += address to redirectUri
            user(address)
        },
    )

    @AfterTest
    fun close(): Unit = provider.close()

    private suspend fun signIn(oidcIssuer: String? = provider.issuer) =
        authenticator.signIn(oidcIssuer = oidcIssuer, appName = "Test app", redirectUri = REDIRECT)

    private fun SolidResult<*>.error(): SolidError = assertIs<SolidResult.Failure>(this).error

    @Test
    fun `a user signs in`() = runBlocking<Unit> {
        assertEquals(provider.webId, signIn().getOrThrow())

        assertEquals(provider.webId, authenticator.getActiveWebId())
        assertEquals(REDIRECT, opened.single().second)
    }

    @Test
    fun `a user who closes the page is not a failure`() = runBlocking<Unit> {
        user = { null }

        assertNull(signIn().getOrThrow())

        assertNull(authenticator.getActiveWebId())
    }

    @Test
    fun `a refusal says that the user is not signed in`() = runBlocking<Unit> {
        user = { REDIRECT.withQuery("state" to it.queryParameters()["state"], "error" to "access_denied") }
        assertEquals(SolidError.NotAuthenticated("access_denied"), signIn().error())

        user = { throw OidcException(description = "The app has no window.") }
        assertEquals(SolidError.NotAuthenticated("The app has no window."), signIn().error())
        assertEquals(SolidErrorCode.NOT_AUTHENTICATED, signIn(oidcIssuer = null).error().code)
    }

    @Test
    fun `a provider that is not there is a problem of the network`() = runBlocking<Unit> {
        provider.close()

        assertEquals(SolidErrorCode.NETWORK, signIn().error().code)
    }

    @Test
    fun `the provider ends its session`() = runBlocking<Unit> {
        signIn()
        user = { it.queryParameters()["post_logout_redirect_uri"] }

        assertEquals(true, authenticator.terminateSession(provider.webId, REDIRECT).getOrThrow())

        assertEquals("${provider.issuer}/logout", opened.last().first.substringBefore('?'))
        assertEquals(provider.webId, authenticator.getActiveWebId(), "the account stays until the app removes it")
        user = { null }
        assertEquals(false, authenticator.terminateSession(provider.webId, REDIRECT).getOrThrow())
        assertEquals(SolidErrorCode.NOT_AUTHENTICATED, authenticator.terminateSession(BOB, REDIRECT).error().code)
    }
}
