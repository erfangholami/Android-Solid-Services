package com.erfangholami.androidsolidservices.api.auth.implementation

import com.erfangholami.androidsolidservices.api.auth.Profile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RefreshPolicyTest {

    private var clock = 1_000_000_000_000L
    private val policy = RefreshPolicy { clock }

    private fun profileExpiringAt(expiresAt: Long) = Profile(sessionWith(expiresAt))

    @Test
    fun `a token is refreshed one minute before it expires and not after`() {
        assertTrue(policy.needsTokenRefresh(profileExpiringAt(clock + 59_000)))
        assertFalse(policy.needsTokenRefresh(profileExpiringAt(clock + 61_000)))
    }

    @Test
    fun `a fresh token skips refresh unless forced`() {
        val fresh = profileExpiringAt(clock + 600_000)

        assertTrue(policy.shouldSkip(ALICE, fresh, forceRefresh = false))
        assertFalse(policy.shouldSkip(ALICE, fresh, forceRefresh = true))
    }

    @Test
    fun `a dead session is never refreshed whether forced or not`() {
        val dead = Profile(sessionWith(clock - 1).ended(OidcError.of(SessionErrors.INVALID_GRANT)))

        assertTrue(policy.shouldSkip(ALICE, dead, forceRefresh = false))
        assertTrue(policy.shouldSkip(ALICE, dead, forceRefresh = true))
    }

    @Test
    fun `a second forced refresh within the cooldown is suppressed while the token is valid`() {
        val fresh = profileExpiringAt(clock + 600_000)
        policy.noteForced(ALICE)

        clock += 59_000
        assertTrue(policy.shouldSkip(ALICE, fresh, forceRefresh = true))

        clock += 2_000
        assertFalse(policy.shouldSkip(ALICE, fresh, forceRefresh = true))
    }

    @Test
    fun `the forced cooldown never blocks a genuinely expiring token`() {
        policy.noteForced(ALICE)

        assertFalse(policy.shouldSkip(ALICE, profileExpiringAt(clock + 30_000), forceRefresh = true))
    }

    @Test
    fun `a 429 pauses refreshes for the advertised window within sane bounds`() {
        val expiring = profileExpiringAt(clock + 30_000)

        policy.recordRateLimit(ALICE, retryAfterSeconds = 5)
        assertTrue(policy.shouldSkip(ALICE, expiring, forceRefresh = false))
        clock += 10_000
        assertFalse(policy.shouldSkip(ALICE, expiring, forceRefresh = false), "the 5s ask is clamped up to the 10s floor")

        val later = profileExpiringAt(clock + 330_000)
        policy.recordRateLimit(ALICE, retryAfterSeconds = 100_000)
        clock += 300_000
        assertFalse(policy.shouldSkip(ALICE, later, forceRefresh = false), "a huge ask is clamped down to the 300s ceiling")
    }

    @Test
    fun `rate limiting yields once the access token is hard-expired`() {
        policy.recordRateLimit(ALICE, retryAfterSeconds = null)

        assertFalse(
            policy.shouldSkip(ALICE, profileExpiringAt(clock - 1), forceRefresh = false),
            "with no usable token left, waiting out the window is worse than trying",
        )
    }

    @Test
    fun `a refresh result is coalesced briefly and then expires`() {
        val refreshed = profileExpiringAt(clock + 600_000)
        policy.noteSuccess(ALICE, refreshed)

        assertEquals(refreshed, policy.coalescedResult(ALICE))
        clock += 5_001
        assertNull(policy.coalescedResult(ALICE))
    }

    @Test
    fun `forgetting a webid clears its windows`() {
        val fresh = profileExpiringAt(clock + 600_000)
        policy.noteForced(ALICE)
        policy.recordRateLimit(ALICE, retryAfterSeconds = null)
        policy.noteSuccess(ALICE, fresh)

        policy.forget(ALICE)

        assertNull(policy.coalescedResult(ALICE))
        assertFalse(policy.shouldSkip(ALICE, fresh, forceRefresh = true))
    }

    @Test
    fun `only a refusal that no later try can change ends the session`() {
        assertTrue(policy.isTerminalRefreshError("invalid_grant"))
        assertTrue(policy.isTerminalRefreshError("invalid_client"))
        listOf(null, "temporarily_unavailable", "rate_limited", "no_refresh_token", "invalid_id_token").forEach {
            assertFalse(policy.isTerminalRefreshError(it), "$it")
        }
    }
}
