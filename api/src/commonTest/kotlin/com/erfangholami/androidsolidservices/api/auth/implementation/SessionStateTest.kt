package com.erfangholami.androidsolidservices.api.auth.implementation

import com.erfangholami.androidsolidservices.api.auth.Profile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SessionStateTest {

    private val authorized = sessionWith(expiresAt = 1_800_000_000_000L)

    @Test
    fun `authorized tokens classify as active`() {
        val state = SessionState.of(Profile(authorized))

        assertEquals(SessionState.Active, state)
        assertTrue(state.isSignedIn)
        assertFalse(state.isDead)
        assertFalse(state.isExpired)
    }

    @Test
    fun `an invalid_grant is revoked and dead no matter how partial the profile is`() {
        val state = SessionState.of(Profile(authorized.ended(OidcError.of(SessionErrors.INVALID_GRANT))))

        assertEquals(SessionState.Revoked, state)
        assertTrue(state.isDead)
        assertTrue(state.isExpired)
    }

    @Test
    fun `a recorded session expiry is dead but re-authenticable`() {
        val state = SessionState.of(Profile(authorized.ended(OidcError.of(SessionErrors.SESSION_EXPIRED))))

        assertEquals(SessionState.NeedsReauth(SessionErrors.SESSION_EXPIRED), state)
        assertTrue(state.isDead)
        assertTrue(state.isExpired)
    }

    @Test
    fun `an unauthorized session without a recorded error needs reauth but is not dead`() {
        val state = SessionState.of(Profile(sessionBeforeTokens()))

        assertEquals(SessionState.NeedsReauth(SessionErrors.UNAUTHORIZED), state)
        assertFalse(state.isDead, "a session that merely lacks tokens may still be refreshed")
        assertTrue(state.isExpired)
    }

    @Test
    fun `completeness is orthogonal to the auth state`() {
        val profile = Profile(authorized)

        assertFalse(profile.isComplete, "no identity and no profile document yet")
        assertTrue(SessionState.of(profile).isSignedIn)
        assertFalse(profile.isUsable)
        assertTrue(accountOf(ALICE, authorized).isUsable)
    }

    @Test
    fun `an account shows the error that ended its session`() {
        val fresh = Profile().toAccount()
        val ended = Profile(authorized.ended(OidcError.of(SessionErrors.INVALID_GRANT, "The grant is revoked."))).toAccount()

        assertFalse(fresh.isAuthorized)
        assertEquals(null, fresh.sessionError)
        assertFalse(ended.isAuthorized)
        assertEquals("invalid_grant: The grant is revoked.", ended.sessionError)
    }
}
