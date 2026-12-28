package com.erfangholami.androidsolidservices.api.transport

import com.erfangholami.androidsolidservices.api.transport.SolidRawResponse
import com.erfangholami.androidsolidservices.shared.http.SolidHeaders
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class SolidResponseCacheCancellationTest {

    private val uri = "https://pod.example/r"

    private fun key() = SolidResponseCache.Key("alice", "GET", uri.toString(), "application/ld+json")

    private fun raw() = SolidRawResponse(200, SolidHeaders.EMPTY, ByteArray(0), uri)

    @Test
    fun `a cancelled follower throws CancellationException instead of busy-spinning`() = runTest {
        val cache = SolidResponseCache()
        val k = key()
        val leaderGate = CompletableDeferred<Unit>()

        val leader = launch {
            cache.cachedRead(k, ttlMillis = 0, uri = uri) {
                leaderGate.await()
                raw()
            }
        }
        runCurrent()

        var followerError: Throwable? = null
        val follower = launch {
            try {
                cache.cachedRead(k, ttlMillis = 0, uri = uri) { raw() }
            } catch (t: Throwable) {
                followerError = t
            }
        }
        runCurrent()

        follower.cancel()
        runCurrent()

        assertTrue(
            followerError is CancellationException,
            "follower should fail with CancellationException, got $followerError",
        )

        leaderGate.complete(Unit)
        leader.join()
    }
}
