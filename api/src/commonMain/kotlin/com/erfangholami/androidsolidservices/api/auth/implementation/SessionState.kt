package com.erfangholami.androidsolidservices.api.auth.implementation

import com.erfangholami.androidsolidservices.api.auth.Profile

/** The names of the problems of a session. The first two come only from the library itself. */
internal object SessionErrors {
    const val NO_REFRESH_TOKEN = "no_refresh_token"
    const val SESSION_EXPIRED = "session_expired"
    const val RATE_LIMITED = "rate_limited"
    const val INVALID_GRANT = "invalid_grant"
    const val INVALID_CLIENT = "invalid_client"
    const val UNAUTHORIZED = "unauthorized"
}

/**
 * What a stored session can still do.
 *
 * It is the one place that decides this. The lists of accounts, the refresh of tokens and the selection of
 * the active account use it, thus they always agree. It does not look at [Profile.isComplete], because an
 * incomplete account can also have a session that the provider ended.
 */
internal sealed interface SessionState {

    /** The session has tokens that work. */
    data object Active : SessionState

    /** The session has no tokens that work. The same user can sign in again. */
    data class NeedsReauth(val reason: String) : SessionState

    /** The provider ended the session. */
    data object Revoked : SessionState

    companion object {
        fun of(profile: Profile): SessionState {
            if (profile.session.isAuthorized) return Active
            return when (val error = profile.session.error?.error) {
                SessionErrors.INVALID_GRANT, SessionErrors.INVALID_CLIENT -> Revoked
                null -> NeedsReauth(SessionErrors.UNAUTHORIZED)
                else -> NeedsReauth(error)
            }
        }
    }
}

/** Says that only a new sign-in helps, thus the library must not use the tokens again. */
internal val SessionState.isDead: Boolean
    get() = this is SessionState.Revoked ||
        (this as? SessionState.NeedsReauth)?.reason == SessionErrors.SESSION_EXPIRED

internal val SessionState.isSignedIn: Boolean
    get() = this is SessionState.Active

internal val SessionState.isExpired: Boolean
    get() = this is SessionState.Revoked || this is SessionState.NeedsReauth

/** Says that the sign-in of this account came to its end. */
internal val Profile.isComplete: Boolean
    get() = userInfo != null && webId != null

/** Says that the user can work with this account. */
internal val Profile.isUsable: Boolean
    get() = SessionState.of(this).isSignedIn && isComplete
