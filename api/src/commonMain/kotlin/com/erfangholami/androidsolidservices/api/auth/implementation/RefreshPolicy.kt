package com.erfangholami.androidsolidservices.api.auth.implementation

import com.erfangholami.androidsolidservices.api.auth.Profile
import com.erfangholami.androidsolidservices.shared.concurrent.SharedMap
import com.erfangholami.androidsolidservices.shared.telemetry.Telemetry

private const val REFRESH_COALESCE_MS = 5_000L

private const val REFRESH_LEAD_MS = 60_000L

private const val FORCED_REFRESH_COOLDOWN_MS = 60_000L

private const val RATE_LIMIT_BACKOFF_MS = 60_000L

private const val RATE_LIMIT_BACKOFF_MIN_MS = 10_000L

private const val RATE_LIMIT_BACKOFF_MAX_MS = 300_000L

/**
 * Decides whether a session needs new tokens at this moment. [TokenRefreshCoordinator] gets them.
 *
 * It knows the time before the end of a token at which the library renews it, the short time in which all
 * callers share one result, the pause between two refreshes that a `401` caused, and the pause that a
 * provider asks for.
 */
internal class RefreshPolicy(
    private val now: () -> Long,
) {
    private val recentRefresh = SharedMap<String, Pair<Long, Profile>>()

    private val lastForcedRefresh = SharedMap<String, Long>()

    private val rateLimitedUntil = SharedMap<String, Long>()

    fun forget(webId: String) {
        recentRefresh.remove(webId)
        lastForcedRefresh.remove(webId)
        rateLimitedUntil.remove(webId)
    }

    fun forgetAll() {
        recentRefresh.clear()
        lastForcedRefresh.clear()
        rateLimitedUntil.clear()
    }

    fun shouldSkip(webId: String, profile: Profile, forceRefresh: Boolean): Boolean = when {
        SessionState.of(profile).isDead -> true
        !forceRefresh && !needsTokenRefresh(profile) -> true
        isRateLimited(webId, profile) -> true
        forceRefresh && !needsTokenRefresh(profile) && isForcedRefreshOnCooldown(webId) -> true
        else -> false
    }

    fun coalescedResult(webId: String): Profile? {
        val (at, refreshed) = recentRefresh[webId] ?: return null
        return refreshed.takeIf { now() - at < REFRESH_COALESCE_MS }
    }

    fun noteSuccess(webId: String, refreshed: Profile) {
        recentRefresh[webId] = now() to refreshed
    }

    fun noteForced(webId: String) {
        lastForcedRefresh[webId] = now()
    }

    fun recordRateLimit(webId: String, retryAfterSeconds: Long?) {
        val backoff = retryAfterSeconds?.times(MILLIS)
            ?.coerceIn(RATE_LIMIT_BACKOFF_MIN_MS, RATE_LIMIT_BACKOFF_MAX_MS)
            ?: RATE_LIMIT_BACKOFF_MS
        rateLimitedUntil[webId] = now() + backoff
        Telemetry.log("solid.auth token endpoint returned 429; backing off ${backoff / MILLIS}s")
    }

    fun needsTokenRefresh(profile: Profile): Boolean {
        val end = profile.session.tokens?.accessTokenExpirationTime ?: return true
        return now() + REFRESH_LEAD_MS > end
    }

    fun isAccessTokenHardExpired(profile: Profile): Boolean {
        val end = profile.session.tokens?.accessTokenExpirationTime ?: return true
        return now() >= end
    }

    fun isTerminalRefreshError(error: String?): Boolean =
        error == SessionErrors.INVALID_GRANT || error == SessionErrors.INVALID_CLIENT

    private fun isRateLimited(webId: String, profile: Profile): Boolean {
        val until = rateLimitedUntil[webId] ?: return false
        if (now() >= until) {
            rateLimitedUntil.remove(webId)
            return false
        }
        return !isAccessTokenHardExpired(profile)
    }

    private fun isForcedRefreshOnCooldown(webId: String): Boolean {
        val lastForced = lastForcedRefresh[webId] ?: return false
        if (now() - lastForced >= FORCED_REFRESH_COOLDOWN_MS) return false
        Telemetry.log("solid.auth forced refresh suppressed (token still valid, cooldown active)")
        return true
    }

    private companion object {
        const val MILLIS = 1000L
    }
}
