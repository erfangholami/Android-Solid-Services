package com.erfangholami.androidsolidservices.api.auth.implementation

import com.erfangholami.androidsolidservices.api.auth.Profile
import com.erfangholami.androidsolidservices.shared.concurrent.SharedMap
import com.erfangholami.androidsolidservices.shared.telemetry.Telemetry
import com.erfangholami.androidsolidservices.shared.telemetry.TelemetryAttribute
import com.erfangholami.androidsolidservices.shared.telemetry.TelemetrySpan
import com.erfangholami.androidsolidservices.shared.util.PlatformLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Changes the refresh token of an account into new tokens. */
internal fun interface RefreshTokenEndpoint {

    /** @throws OidcException when there are no new tokens. */
    suspend fun refresh(profile: Profile): TokenResponse
}

/**
 * Renews the tokens of the accounts.
 *
 * A refresh runs in [sessionScope] and not in the coroutine of its caller. Thus the end of a screen does not
 * stop it. This is important, because a refresh token works only one time: when the answer gets lost, the
 * provider sees the old token a second time and ends the session.
 */
internal class TokenRefreshCoordinator(
    private val profiles: ProfileStore,
    now: () -> Long,
    private val sessionScope: CoroutineScope,
    private val endpoint: RefreshTokenEndpoint,
) {
    private val policy = RefreshPolicy(now)

    private val sessionLocks = SharedMap<String, Mutex>()

    private val inFlight = SharedMap<String, Deferred<Profile>>()

    /** Stops the refresh of an account, and forgets all about its last one. */
    fun forget(webId: String) {
        policy.forget(webId)
        inFlight.remove(webId)?.cancel()
    }

    fun forgetAll() {
        policy.forgetAll()
        inFlight.clear().forEach { it.cancel() }
    }

    fun isAccessTokenHardExpired(profile: Profile): Boolean = policy.isAccessTokenHardExpired(profile)

    /** Runs [block] while no refresh of the account is active. */
    suspend fun <T> withSessionLock(webId: String, block: suspend () -> T): T = lockOf(webId).withLock { block() }

    /** Runs [block], which stores a new session for the account. Nothing of the old session comes back after it. */
    suspend fun <T> replaceSession(webId: String, block: suspend () -> T): T = withSessionLock(webId) {
        block().also { policy.forget(webId) }
    }

    /**
     * Returns the account with tokens that work, when it can have them.
     *
     * All callers at the same time share one refresh. An account that is not there any more comes back
     * without tokens.
     */
    suspend fun checkTokenAndRefresh(webId: String, profile: Profile, forceRefresh: Boolean = false): Profile {
        if (policy.shouldSkip(webId, profile, forceRefresh)) return profile
        policy.coalescedResult(webId)?.let { return it }
        val flight = inFlight.getOrPut(webId) {
            sessionScope.async { withSessionLock(webId) { refreshLocked(webId, forceRefresh) } }
        }
        flight.invokeOnCompletion { inFlight.remove(webId, flight) }
        return try {
            flight.await()
        } catch (e: CancellationException) {
            currentCoroutineContext().ensureActive()
            Telemetry.log("solid.auth refresh stopped (${e::class.simpleName})")
            Profile()
        }
    }

    internal fun inFlightOrNull(webId: String): Deferred<Profile>? = inFlight[webId]

    private fun lockOf(webId: String): Mutex = sessionLocks.getOrPut(webId) { Mutex() }

    private suspend fun refreshLocked(webId: String, forceRefresh: Boolean): Profile {
        policy.coalescedResult(webId)?.let { return it }
        val current = profiles.getProfileOrNull(webId) ?: return Profile()
        if (policy.shouldSkip(webId, current, forceRefresh)) return current
        if (current.session.refreshToken == null) return expireOnlyIfAccessTokenSpent(webId, current)
        if (forceRefresh) policy.noteForced(webId)

        val span = Telemetry.startSpan("solid_auth_refresh")
        span.putAttribute("issuer", current.issuerHost)
        span.putAttribute("forced", forceRefresh.toString())
        return try {
            applyTokens(webId, current, endpoint.refresh(current), span)
        } catch (e: OidcException) {
            if (e.error == SessionErrors.RATE_LIMITED) policy.recordRateLimit(webId, e.retryAfterSeconds)
            if (policy.isTerminalRefreshError(e.error)) endSession(webId, current, e, span) else keepForRetry(current, e, span)
        } finally {
            span.stop()
        }
    }

    private suspend fun applyTokens(
        webId: String,
        current: Profile,
        tokens: TokenResponse,
        span: TelemetrySpan,
    ): Profile {
        val updated = current.copy(session = current.session.withTokens(tokens))
        policy.noteSuccess(webId, updated)
        profiles.updateProfile(webId, updated)
        span.putAttribute(TelemetryAttribute.OUTCOME, TelemetryAttribute.OUTCOME_SUCCESS)
        span.putAttribute(
            "rt_rotation",
            when (tokens.refreshToken) {
                null -> "unrotated"
                current.session.refreshToken -> "reissued_same"
                else -> "rotated"
            },
        )
        return updated
    }

    private suspend fun endSession(
        webId: String,
        current: Profile,
        cause: OidcException,
        span: TelemetrySpan,
    ): Profile {
        PlatformLog.warning(TAG, "Token refresh failed terminally for $webId: error=${cause.error}", cause)
        span.putAttribute(TelemetryAttribute.OUTCOME, "terminal")
        Telemetry.recordException(
            cause,
            TelemetryAttribute.OPERATION to "solid.auth.refresh",
            "auth_error" to cause.error.orEmpty(),
            "issuer" to current.issuerHost,
        )
        return ended(webId, current, OidcError.of(cause.error.orEmpty(), cause.message))
    }

    private fun keepForRetry(current: Profile, cause: OidcException, span: TelemetrySpan): Profile {
        PlatformLog.warning(TAG, "Token refresh failed transiently: error=${cause.error}", cause)
        span.putAttribute(TelemetryAttribute.OUTCOME, "transient")
        Telemetry.log("solid.auth.refresh transient failure: error=${cause.error}")
        return current
    }

    private suspend fun expireOnlyIfAccessTokenSpent(webId: String, current: Profile): Profile {
        if (!policy.isAccessTokenHardExpired(current) || !current.session.isAuthorized) return current
        PlatformLog.warning(
            TAG,
            "Session for $webId has an expired access token and no refresh token to renew it; " +
                "marking the session expired.",
        )
        val description = "The access token expired and the provider issued no refresh token."
        Telemetry.recordException(
            OidcException(SessionErrors.SESSION_EXPIRED, description),
            TelemetryAttribute.OPERATION to "solid.auth.expiry",
            "auth_error" to SessionErrors.SESSION_EXPIRED,
            "reason" to "no_refresh_token",
            "issuer" to current.issuerHost,
        )
        return ended(webId, current, OidcError.of(SessionErrors.SESSION_EXPIRED, description))
    }

    private suspend fun ended(webId: String, current: Profile, error: OidcError): Profile =
        current.copy(session = current.session.ended(error)).also { profiles.updateProfile(webId, it) }

    private val Profile.issuerHost: String get() = session.configuration?.issuerHost ?: "unknown"

    private companion object {
        const val TAG = "Authenticator"
    }
}
