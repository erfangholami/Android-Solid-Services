package com.erfangholami.androidsolidservices.api.transport

import com.erfangholami.androidsolidservices.api.transport.SolidRawResponse
import com.erfangholami.androidsolidservices.shared.http.SolidHeaders
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SolidResponseCacheTest {

    private val uri = "https://pod.example/r"

    private fun raw(
        status: Int,
        body: String = "",
        etag: String? = null,
        extraHeaders: Map<String, String> = emptyMap(),
    ): SolidRawResponse {
        val headers = extraHeaders + if (etag == null) emptyMap() else mapOf("ETag" to etag)
        return SolidRawResponse(status, SolidHeaders(headers.mapValues { listOf(it.value) }), body.encodeToByteArray(), uri)
    }

    private fun key(
        principal: String = "alice",
        method: String = "GET",
        url: String = uri.toString(),
        accept: String = "application/ld+json",
    ) = SolidResponseCache.Key(principal, method, url, accept)

    @Test
    fun freshReadServesFromMemoryWithoutNetwork() = runBlocking<Unit> {
        val cache = SolidResponseCache(clock = { 0L })
        var fetches = 0
        val k = key()

        val first = cache.cachedRead(k, ttlMillis = 5_000, uri = uri) {
            fetches++; raw(200, "v1", etag = "e1")
        }
        val second = cache.cachedRead(k, ttlMillis = 5_000, uri = uri) {
            fetches++; raw(200, "SHOULD-NOT-RUN", etag = "e2")
        }

        assertEquals(1, fetches)
        assertEquals("v1", first.body)
        assertEquals("v1", second.body)
    }

    @Test
    fun expiredReadRevalidatesAndServesCachedBodyOn304() = runBlocking<Unit> {
        var now = 0L
        val cache = SolidResponseCache(clock = { now })
        val k = key()
        var sentConditional: Map<String, String> = emptyMap()

        cache.cachedRead(k, 5_000, uri) { raw(200, "v1", etag = "e1") }

        now = 5_000L * 1_000_000L + 1
        val revalidated = cache.cachedRead(k, 5_000, uri) { cond ->
            sentConditional = cond
            raw(304)
        }

        assertEquals("e1", sentConditional["If-None-Match"])
        assertEquals("v1", revalidated.body)
        assertEquals(200, revalidated.statusCode)
    }

    @Test
    fun changedResourceReplacesCachedBody() = runBlocking<Unit> {
        var now = 0L
        val cache = SolidResponseCache(clock = { now })
        val k = key()

        cache.cachedRead(k, 5_000, uri) { raw(200, "v1", etag = "e1") }
        now = 5_000L * 1_000_000L + 1
        val updated = cache.cachedRead(k, 5_000, uri) { raw(200, "v2", etag = "e2") }

        assertEquals("v2", updated.body)
        now += 1
        val cached = cache.cachedRead(k, 5_000, uri) { raw(200, "SHOULD-NOT-RUN") }
        assertEquals("v2", cached.body)
    }

    @Test
    fun invalidateForcesRefetch() = runBlocking<Unit> {
        val cache = SolidResponseCache(clock = { 0L })
        var fetches = 0
        val k = key()

        cache.cachedRead(k, 5_000, uri) { fetches++; raw(200, "v1", etag = "e1") }
        cache.invalidate(k.url)
        cache.cachedRead(k, 5_000, uri) { fetches++; raw(200, "v1", etag = "e1") }

        assertEquals(2, fetches)
    }

    @Test
    fun invalidateWithParentDropsContainerListing() = runBlocking<Unit> {
        val cache = SolidResponseCache(clock = { 0L })
        val container = "https://pod.example/a/"
        val child = "https://pod.example/a/b.ttl"
        val containerKey = key(url = container)
        val childKey = key(url = child)

        cache.cachedRead(containerKey, 5_000, container) { raw(200, "listing", etag = "c1") }
        cache.cachedRead(childKey, 5_000, child) { raw(200, "child", etag = "k1") }
        assertEquals(2, cache.size())

        cache.invalidateWithParent(child)
        assertEquals(0, cache.size())
    }

    @Test
    fun differentPrincipalsDoNotShareEntries() = runBlocking<Unit> {
        val cache = SolidResponseCache(clock = { 0L })
        var fetches = 0

        cache.cachedRead(key(principal = "alice"), 5_000, uri) { fetches++; raw(200, "a", etag = "e1") }
        cache.cachedRead(key(principal = "bob"), 5_000, uri) { fetches++; raw(200, "b", etag = "e1") }

        assertEquals(2, fetches)
    }

    @Test
    fun lruEvictsEldestWhenOverCount() = runBlocking<Unit> {
        val cache = SolidResponseCache(maxEntries = 2, clock = { 0L })
        cache.cachedRead(key(url = "https://pod.example/1"), 5_000, uri) { raw(200, "1", etag = "1") }
        cache.cachedRead(key(url = "https://pod.example/2"), 5_000, uri) { raw(200, "2", etag = "2") }
        cache.cachedRead(key(url = "https://pod.example/3"), 5_000, uri) { raw(200, "3", etag = "3") }

        assertEquals(2, cache.size())
        var fetchedAgain = 0
        cache.cachedRead(key(url = "https://pod.example/1"), 5_000, uri) {
            fetchedAgain++; raw(200, "1", etag = "1")
        }
        assertEquals(1, fetchedAgain)
    }

    @Test
    fun noStoreResponsesAreNotCached() = runBlocking<Unit> {
        val cache = SolidResponseCache(clock = { 0L })
        var fetches = 0
        val k = key()

        cache.cachedRead(k, 5_000, uri) {
            fetches++
            raw(200, "v1", etag = "e1", extraHeaders = mapOf("Cache-Control" to "no-store"))
        }
        cache.cachedRead(k, 5_000, uri) {
            fetches++; raw(200, "v1", etag = "e1")
        }

        assertEquals(2, fetches)
    }

    @Test
    fun oversizeBodiesAreNotCached() = runBlocking<Unit> {
        val cache = SolidResponseCache(maxEntryBytes = 8, clock = { 0L })
        var fetches = 0
        val k = key()

        cache.cachedRead(k, 5_000, uri) { fetches++; raw(200, "0123456789", etag = "e1") }
        cache.cachedRead(k, 5_000, uri) { fetches++; raw(200, "0123456789", etag = "e1") }

        assertEquals(2, fetches)
        assertEquals(0, cache.size())
    }

    @Test
    fun errorResponsesAreNotCached() = runBlocking<Unit> {
        val cache = SolidResponseCache(clock = { 0L })
        val k = key()
        val first = cache.cachedRead(k, 5_000, uri) { raw(403, "forbidden") }
        assertEquals(403, first.statusCode)
        assertEquals(0, cache.size())
    }

    @Test
    fun concurrentIdenticalReadsAreCoalescedIntoOneFetch() = runBlocking<Unit> {
        val cache = SolidResponseCache(clock = { 0L })
        var fetches = 0
        val k = key()
        val leaderEntered = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()

        val leader: Deferred<SolidRawResponse> = async {
            cache.cachedRead(k, 5_000, uri) {
                fetches++
                leaderEntered.complete(Unit)
                gate.await()
                raw(200, "v1", etag = "e1")
            }
        }

        leaderEntered.await()
        val followers = (1..9).map {
            async {
                cache.cachedRead(k, 5_000, uri) {
                    fetches++; raw(200, "FOLLOWER", etag = "e9")
                }
            }
        }
        gate.complete(Unit)

        val results = (followers + leader).awaitAll()
        assertEquals(1, fetches)
        assertTrue(results.all { it.body == "v1" })
    }

    @Test
    fun disabledTtlNeverServesStale() = runBlocking<Unit> {
        val cache = SolidResponseCache(clock = { 0L })
        var fetches = 0
        val k = key()

        cache.cachedRead(k, ttlMillis = 0, uri = uri) { fetches++; raw(200, "v1", etag = "e1") }
        cache.cachedRead(k, ttlMillis = 0, uri = uri) { cond ->
            fetches++
            assertEquals("e1", cond["If-None-Match"])
            raw(304)
        }

        assertEquals(2, fetches)
    }

    @Test
    fun headAndGetUseSeparateEntries() = runBlocking<Unit> {
        val cache = SolidResponseCache(clock = { 0L })
        var fetches = 0

        cache.cachedRead(key(method = "GET"), 5_000, uri) { fetches++; raw(200, "body", etag = "e1") }
        cache.cachedRead(key(method = "HEAD", accept = ""), 5_000, uri) { fetches++; raw(200, "", etag = "e1") }

        assertEquals(2, fetches)
        assertFalse(cache.size() == 1)
    }

    @Test
    fun clearEmptiesCache() = runBlocking<Unit> {
        val cache = SolidResponseCache(clock = { 0L })
        cache.cachedRead(key(), 5_000, uri) { raw(200, "v1", etag = "e1") }
        assertEquals(1, cache.size())
        cache.clear()
        assertEquals(0, cache.size())
        assertNull(null)
    }
}
