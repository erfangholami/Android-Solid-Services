package com.erfangholami.androidsolidservices.api.auth.implementation

import com.erfangholami.androidsolidservices.api.auth.Profile
import com.erfangholami.androidsolidservices.shared.concurrent.Lock
import com.erfangholami.androidsolidservices.shared.concurrent.withLock
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class TokenRefreshCoordinatorTest {

    private val now = 1_000_000_000_000L
    private val hour = 3_600_000L

    private class FakeProfileStore(initial: Profile?) : ProfileStore {
        private val lock = Lock()
        private var stored = initial
        private val updates = mutableListOf<Profile>()

        val written: List<Profile> get() = lock.withLock { updates.toList() }

        fun remove(): Unit = lock.withLock { stored = null }

        override fun getProfileOrNull(webId: String): Profile? = lock.withLock { stored }

        override suspend fun updateProfile(webId: String, profile: Profile): Unit = lock.withLock {
            if (stored != null) {
                stored = profile
                updates += profile
            }
        }
    }

    private class GatedEndpoint(private val answer: () -> TokenResponse) : RefreshTokenEndpoint {
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var calls = 0

        override suspend fun refresh(profile: Profile): TokenResponse {
            calls++
            entered.complete(Unit)
            release.await()
            return answer()
        }
    }

    private fun coordinator(
        store: ProfileStore,
        scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
        endpoint: RefreshTokenEndpoint = RefreshTokenEndpoint { error("Nobody must ask for tokens.") },
    ) = TokenRefreshCoordinator(store, { now }, scope, endpoint)

    private fun refusing(error: String?, calls: MutableList<String> = mutableListOf()) = RefreshTokenEndpoint {
        calls += error.orEmpty()
        throw OidcException(error, "The provider refuses.")
    }

    @Test
    fun `a refresh that completes without suspending still clears its in-flight entry`() = runBlocking<Unit> {
        val profile = Profile(sessionWith(now + 600_000))
        val coordinator = coordinator(FakeProfileStore(profile), CoroutineScope(Dispatchers.Unconfined))

        val result = coordinator.checkTokenAndRefresh(ALICE, profile, forceRefresh = true)

        assertSame(profile, result)
        assertNull(coordinator.inFlightOrNull(ALICE), "a finished refresh must not stay in the in-flight map")
    }

    @Test
    fun `forced refresh without a refresh token keeps a live session untouched`() = runBlocking<Unit> {
        val profile = Profile(sessionWith(now + 600_000))

        val result = coordinator(FakeProfileStore(profile)).checkTokenAndRefresh(ALICE, profile, forceRefresh = true)

        assertSame(profile, result, "a live refresh-less session must come back unchanged")
        assertTrue(result.session.isAuthorized)
        assertNull(result.toAccount().sessionError)
    }

    @Test
    fun `refresh-less session is marked expired once the access token is spent`() = runBlocking<Unit> {
        val profile = Profile(sessionWith(now - 1))
        val store = FakeProfileStore(profile)

        val result = coordinator(store).checkTokenAndRefresh(ALICE, profile, forceRefresh = true)

        assertFalse(result.session.isAuthorized)
        assertEquals("session_expired", result.session.error?.error, "a missing refresh token is not a revoked grant")
        assertEquals(listOf(result), store.written)
    }

    @Test
    fun `an already-expired session passes through untouched instead of being re-marked`() = runBlocking<Unit> {
        val profile = Profile(sessionWith(now - 1).ended(OidcError.of(SessionErrors.INVALID_GRANT)))
        val store = FakeProfileStore(profile)

        val result = coordinator(store).checkTokenAndRefresh(ALICE, profile, forceRefresh = true)

        assertSame(profile, result, "a dead session must not be re-recorded on every probe")
        assertEquals(emptyList(), store.written)
    }

    @Test
    fun `repeated forced refreshes on a healthy token are suppressed after the first`() = runBlocking<Unit> {
        val profile = Profile(sessionWith(now + hour, refreshToken = "rt-1"))
        val calls = mutableListOf<String>()
        val coordinator = coordinator(FakeProfileStore(profile), endpoint = refusing("temporarily_unavailable", calls))

        repeat(3) { assertSame(profile, coordinator.checkTokenAndRefresh(ALICE, profile, forceRefresh = true)) }

        assertEquals(1, calls.size, "a 401 on a foreign resource must not force refresh after refresh")
    }

    @Test
    fun `a revoked session keeping its refresh token is never re-sent to the token endpoint`() = runBlocking<Unit> {
        val session = sessionWith(now - 1, refreshToken = "rt-1").ended(OidcError.of(SessionErrors.INVALID_GRANT))
        val profile = Profile(session)
        assertEquals("rt-1", profile.session.refreshToken)

        val result = coordinator(FakeProfileStore(profile)).checkTokenAndRefresh(ALICE, profile, forceRefresh = true)

        assertSame(profile, result)
    }

    @Test
    fun `a terminal refusal ends the session and keeps it in the store`() = runBlocking<Unit> {
        val profile = Profile(sessionWith(now - 1, refreshToken = "rt-1"))
        val store = FakeProfileStore(profile)
        val coordinator = coordinator(store, endpoint = refusing("invalid_grant"))

        val result = coordinator.checkTokenAndRefresh(ALICE, profile)

        assertEquals(SessionState.Revoked, SessionState.of(result))
        assertEquals(listOf(result), store.written)
        assertEquals("invalid_grant: The provider refuses.", result.toAccount().sessionError)
    }

    @Test
    fun `a problem that can pass leaves the session as it is`() = runBlocking<Unit> {
        val profile = Profile(sessionWith(now - 1, refreshToken = "rt-1"))
        listOf(null, "server_error", "rate_limited", "invalid_id_token").forEach { error ->
            val store = FakeProfileStore(profile)

            val result = coordinator(store, endpoint = refusing(error)).checkTokenAndRefresh(ALICE, profile)

            assertSame(profile, result, "$error")
            assertEquals(emptyList(), store.written, "$error")
        }
    }

    @Test
    fun `cancelling the caller does not cancel the rotation and the rotated token is kept`() = runBlocking<Unit> {
        val profile = Profile(sessionWith(now - 1, refreshToken = "rt-old"))
        val store = FakeProfileStore(profile)
        val endpoint = GatedEndpoint { tokensOf("rt-new", now + hour) }
        val coordinator = coordinator(store, endpoint = endpoint)

        val caller = launch(Dispatchers.IO) { coordinator.checkTokenAndRefresh(ALICE, profile) }
        withTimeout(5_000) { endpoint.entered.await() }
        val flight = assertNotNull(coordinator.inFlightOrNull(ALICE))
        caller.cancel()
        caller.join()
        assertTrue(caller.isCancelled, "the awaiting caller must be gone")
        endpoint.release.complete(Unit)
        val refreshed = withTimeout(5_000) { flight.await() }

        assertEquals("rt-new", refreshed.session.refreshToken)
        assertEquals(listOf<String?>("rt-new"), store.written.map { it.session.refreshToken })
    }

    @Test
    fun `concurrent callers share one refresh and the spent token is sent once`() = runBlocking<Unit> {
        val profile = Profile(sessionWith(now - 1, refreshToken = "rt-old"))
        val store = FakeProfileStore(profile)
        val endpoint = GatedEndpoint { tokensOf("rt-new", now + hour) }
        val coordinator = coordinator(store, endpoint = endpoint)

        val first = launch(Dispatchers.IO) { coordinator.checkTokenAndRefresh(ALICE, profile) }
        withTimeout(5_000) { endpoint.entered.await() }
        val second = launch(Dispatchers.IO) { coordinator.checkTokenAndRefresh(ALICE, profile) }
        endpoint.release.complete(Unit)
        first.join()
        second.join()

        assertEquals(1, endpoint.calls, "one refresh across all callers")
        assertEquals(listOf<String?>("rt-new"), store.written.map { it.session.refreshToken })
    }

    @Test
    fun `a caller arriving just after completion is served the rotated result without a second spend`() =
        runBlocking<Unit> {
            val profile = Profile(sessionWith(now - 1, refreshToken = "rt-old"))
            val endpoint = GatedEndpoint { tokensOf("rt-new", now + hour) }.apply { release.complete(Unit) }
            val coordinator = coordinator(FakeProfileStore(profile), endpoint = endpoint)

            val refreshed = coordinator.checkTokenAndRefresh(ALICE, profile)
            val again = coordinator.checkTokenAndRefresh(ALICE, profile)

            assertEquals("rt-new", refreshed.session.refreshToken)
            assertEquals("rt-new", again.session.refreshToken)
            assertEquals(1, endpoint.calls, "the coalesced result is reused, not re-fetched")
        }

    @Test
    fun `new tokens keep what the provider does not name again`() = runBlocking<Unit> {
        val profile = Profile(sessionWith(now - 1, refreshToken = "rt-1", idToken = "id-1"), dpopKeyId = "key-1")
        val coordinator = coordinator(FakeProfileStore(profile), endpoint = { tokensOf(refreshToken = null, now + hour) })

        val refreshed = coordinator.checkTokenAndRefresh(ALICE, profile)

        assertEquals("access-new", refreshed.session.accessToken)
        assertEquals("rt-1", refreshed.session.refreshToken)
        assertEquals("key-1", refreshed.dpopKeyId)
        assertEquals(profile.session.configuration, refreshed.session.configuration)
    }

    @Test
    fun `a caller that waits while the account is removed gets no tokens and no cancellation`() = runBlocking<Unit> {
        val profile = Profile(sessionWith(now - 1, refreshToken = "rt-old"))
        val store = FakeProfileStore(profile)
        val endpoint = GatedEndpoint { tokensOf("rt-new", now + hour) }
        val coordinator = coordinator(store, endpoint = endpoint)

        val caller = async(Dispatchers.IO) { coordinator.checkTokenAndRefresh(ALICE, profile) }
        withTimeout(5_000) { endpoint.entered.await() }
        store.remove()
        coordinator.forget(ALICE)

        val result = withTimeout(5_000) { caller.await() }
        assertNull(result.session.accessToken)
        assertEquals(emptyList(), store.written)
    }

    @Test
    fun `a new session waits for a refresh and wins over its result`() = runBlocking<Unit> {
        val old = Profile(sessionWith(now - 1, refreshToken = "rt-old"))
        val new = Profile(sessionWith(now + hour, refreshToken = "rt-sign-in", accessToken = "access-sign-in"))
        val store = FakeProfileStore(old)
        val endpoint = GatedEndpoint { tokensOf("rt-new", now + hour) }
        val coordinator = coordinator(store, endpoint = endpoint)

        val caller = launch(Dispatchers.IO) { coordinator.checkTokenAndRefresh(ALICE, old) }
        withTimeout(5_000) { endpoint.entered.await() }
        val signIn = launch(Dispatchers.IO) { coordinator.replaceSession(ALICE) { store.updateProfile(ALICE, new) } }
        endpoint.release.complete(Unit)
        caller.join()
        signIn.join()

        assertSame(new, store.getProfileOrNull(ALICE))
        assertSame(new, coordinator.checkTokenAndRefresh(ALICE, new, forceRefresh = false))
        assertEquals("access-sign-in", coordinator.checkTokenAndRefresh(ALICE, new).session.accessToken)
    }
}
