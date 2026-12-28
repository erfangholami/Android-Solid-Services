package com.erfangholami.androidsolidservices.api.auth.implementation

import com.erfangholami.androidsolidservices.api.auth.Profile
import com.erfangholami.androidsolidservices.api.testing.RecordingTelemetry
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ProfileManagerTest {

    private val alice = accountOf(ALICE, sessionWith(1_800_000_000_000L, refreshToken = "alice-1"))
    private val bob = accountOf(BOB, sessionWith(1_800_000_000_000L, refreshToken = "bob-1"))
    private val revoked = OidcError.of(SessionErrors.INVALID_GRANT)

    private fun Profile.ended() = copy(session = session.ended(revoked))

    /** The first read of the store and the selection of the account run in the time of the test. */
    private suspend fun TestScope.managerFor(store: SessionStore, scope: CoroutineScope = backgroundScope): ProfileManager =
        ProfileManager(store, scope).also {
            it.awaitInit()
            settle()
        }

    private fun TestScope.settle() {
        testScheduler.runCurrent()
        advanceUntilIdle()
    }

    @Test
    fun `the accounts come from the store`() = runTest {
        val manager = managerFor(FakeSessionStore(mapOf(ALICE to alice, BOB to bob.ended()), active = ALICE))

        assertEquals(ALICE, manager.getActiveWebId())
        assertEquals(listOf(alice), manager.getAllLoggedInProfiles())
        assertEquals(listOf(BOB), manager.expiredAccountsFlow.value.map { it.userInfo?.webId })
        assertEquals(listOf(ALICE), manager.loggedInAccountsFlow.value.map { it.userInfo?.webId })
        assertEquals(ALICE, manager.activeAccountFlow.value?.userInfo?.webId)
        assertTrue(manager.isUserAuthorized())
        assertTrue(manager.isAuthorizedFlow.value)
    }

    @Test
    fun `a store that is locked for some time loses nothing`() = runTest {
        val store = FakeSessionStore(mapOf(ALICE to alice), active = ALICE).apply { readFailures = 3 }

        val manager = managerFor(store)

        assertEquals(4, store.reads)
        assertEquals(500L + 1_000 + 2_000, currentTime)
        assertEquals(ALICE, manager.getActiveWebId())
    }

    @Test
    fun `a store that stays locked keeps its file`() = runTest {
        RecordingTelemetry().use { telemetry ->
            val store = FakeSessionStore(mapOf(ALICE to alice), active = ALICE).apply { readFailures = 100 }

            val manager = managerFor(store)

            assertFalse(manager.isUserAuthorized())
            assertEquals(mapOf(ALICE to alice), store.written)
            assertEquals("store_init_failed", telemetry.failures.single().second["auth_error"])
        }
    }

    @Test
    fun `a new account shows at once`() = runTest {
        val store = FakeSessionStore()
        val manager = managerFor(store)
        assertNull(manager.getActiveWebId())

        manager.writeProfile(ALICE, alice)
        manager.setActiveWebId(ALICE)

        assertTrue(manager.isUserAuthorized())
        assertSame(alice, manager.getActiveProfile())
        assertEquals(ALICE, store.active)
        settle()
        assertEquals(ALICE, manager.activeAccountFlow.value?.userInfo?.webId)
    }

    @Test
    fun `an account that the store refuses does not show`() = runTest {
        val store = FakeSessionStore().apply { writeFailures = 1 }
        val manager = managerFor(store)

        assertFailsWith<IllegalStateException> { manager.writeProfile(ALICE, alice) }

        assertFalse(manager.isUserAuthorized())
    }

    @Test
    fun `new tokens work also when the store refuses them`() = runTest {
        val store = FakeSessionStore(mapOf(ALICE to alice), active = ALICE)
        val manager = managerFor(store)
        val renewed = alice.copy(session = alice.session.withTokens(tokensOf("alice-2", 1_800_000_000_000L)))
        store.writeFailures = 1

        assertFailsWith<IllegalStateException> { manager.updateProfile(ALICE, renewed) }

        assertEquals("alice-2", manager.getProfile(ALICE).session.refreshToken)
        manager.updateProfile(ALICE, manager.getProfile(ALICE))
        assertEquals("alice-2", store.written.getValue(ALICE).session.refreshToken)
    }

    @Test
    fun `an account that is gone does not come back`() = runTest {
        val store = FakeSessionStore(mapOf(ALICE to alice), active = ALICE)
        val manager = managerFor(store)

        manager.removeProfile(ALICE)
        manager.updateProfile(ALICE, alice)

        assertNull(manager.getProfileOrNull(ALICE))
        assertEquals(emptyMap(), store.written)
        assertNull(store.active)
    }

    @Test
    fun `an account that goes while the selection waits does not become active again`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val selections = mutableListOf<String?>()
        val stored = FakeSessionStore()
        val store = object : SessionStore by stored {
            override suspend fun removeProfile(webId: String) {
                gate.await()
                stored.removeProfile(webId)
            }

            override suspend fun setActiveWebId(webId: String?) {
                selections += webId
                stored.setActiveWebId(webId)
            }
        }
        val manager = managerFor(store)

        manager.writeProfile(ALICE, alice)
        launch(start = CoroutineStart.UNDISPATCHED) { manager.removeProfile(ALICE) }
        settle()
        gate.complete(Unit)
        settle()

        assertEquals(emptyList(), selections)
        assertNull(manager.getActiveWebId())
    }

    @Test
    fun `the next account takes over when the active one goes`() = runTest {
        val store = FakeSessionStore(mapOf(ALICE to alice, BOB to bob), active = ALICE)
        val manager = managerFor(store)

        manager.removeProfile(ALICE)

        assertEquals(BOB, manager.getActiveWebId())
        assertEquals(BOB, store.active)
    }

    @Test
    fun `the next account takes over when the session of the active one ends`() = runTest {
        val manager = managerFor(FakeSessionStore(mapOf(ALICE to alice, BOB to bob), active = ALICE))

        manager.updateProfile(ALICE, alice.ended())
        settle()

        assertEquals(BOB, manager.getActiveWebId())
    }

    @Test
    fun `the last account stays active after its session ends`() = runTest {
        val manager = managerFor(FakeSessionStore(mapOf(ALICE to alice), active = ALICE))

        manager.updateProfile(ALICE, alice.ended())
        settle()

        assertEquals(ALICE, manager.getActiveWebId(), "the app can ask this user to sign in again")
        assertFalse(manager.isUserAuthorized())
        assertFailsWith<NoSuchElementException> { manager.getActiveProfile() }
    }

    @Test
    fun `an account without a selection becomes active`() = runTest {
        val store = FakeSessionStore(mapOf(ALICE to alice), active = null)

        val manager = managerFor(store)

        assertEquals(ALICE, manager.getActiveWebId())
        assertEquals(ALICE, store.active)
    }

    @Test
    fun `a selection of an account that does not exist goes away`() = runTest {
        val store = FakeSessionStore(active = ALICE)

        val manager = managerFor(store)

        assertNull(manager.getActiveWebId())
        assertNull(store.active)
    }

    @Test
    fun `only an account that works can be active`() = runTest {
        val manager = managerFor(FakeSessionStore(mapOf(ALICE to alice, BOB to bob.ended()), active = ALICE))

        assertFailsWith<IllegalArgumentException> { manager.setActiveWebId(BOB) }
        assertFailsWith<IllegalArgumentException> { manager.setActiveWebId("https://carol.example/#me") }
        assertEquals(ALICE, manager.getActiveWebId())
    }

    @Test
    fun `all accounts can go together`() = runTest {
        val store = FakeSessionStore(mapOf(ALICE to alice, BOB to bob), active = BOB)
        val manager = managerFor(store)

        manager.removeAllProfiles()
        settle()

        assertEquals(emptyList(), manager.getAllProfiles().toList())
        assertNull(manager.getActiveWebId())
        assertNull(store.active)
        assertEquals(emptyMap(), store.written)
        assertEquals(emptyList(), manager.loggedInAccountsFlow.value)
    }
}
