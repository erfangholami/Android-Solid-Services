package com.erfangholami.solidservices.http.implementation

import com.erfangholami.solidservices.core.io.asInputStream
import com.erfangholami.solidservices.core.io.readBytes
import com.erfangholami.solidservices.core.rdf.N3Patch
import com.erfangholami.solidservices.core.resource.NonRDFResource
import com.erfangholami.solidservices.core.resource.SolidNonRDFResource
import com.erfangholami.solidservices.core.resource.resourceClass
import com.erfangholami.solidservices.core.result.SolidError
import com.erfangholami.solidservices.core.result.SolidResult
import com.erfangholami.solidservices.testing.FakeSession
import com.erfangholami.solidservices.testing.LocalServer
import com.erfangholami.solidservices.testing.LocalServer.Reply
import com.erfangholami.solidservices.testing.LocalServer.Request
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SolidHttpClientTest {

    private val webId = "https://alice.pod/profile/card#me"
    private val server = LocalServer()
    private val other = LocalServer()
    private val session = FakeSession()
    private val client = SolidHttpClient(session)

    private val nonceChallenge = "WWW-Authenticate" to "DPoP error=\"use_dpop_nonce\""
    private val expiredChallenge = "WWW-Authenticate" to "DPoP error=\"expired_token\""

    @BeforeTest
    fun setUp() {
        SolidHttpClient.cacheEnabled = false
    }

    @AfterTest
    fun tearDown() {
        server.close()
        other.close()
        SolidHttpClient.cacheEnabled = true
    }

    private fun <T> SolidResult<T>.assertFailsWith(status: Int) {
        assertEquals(status, assertIs<SolidResult.Failure>(this).error.httpStatus)
    }

    private fun Request.assertCredentials() {
        assertEquals("DPoP token-123", header("Authorization"))
        assertEquals("proof-initial", header("DPoP"))
    }

    private fun Request.assertNoCredentials() {
        assertNull(header("Authorization"))
        assertNull(header("DPoP"))
    }

    @Test
    fun `a use_dpop_nonce 401 is retried with the nonce and no token refresh`() = runBlocking<Unit> {
        server.enqueue(401, nonceChallenge, "DPoP-Nonce" to "nonce-abc")
        server.enqueue(200)

        assertIs<SolidResult.Success<Boolean>>(client.delete(webId, server.url("/r")))

        assertEquals(2, server.requestCount)
        assertTrue("nonce-abc" in session.nonces, "the nonce should have been recorded")
        assertEquals(0, session.forcedRefreshes, "a nonce challenge must not force a token refresh")
        server.takeRequest()
        assertEquals("proof-with-nonce-nonce-abc", server.takeRequest().header("DPoP"))
    }

    @Test
    fun `an expired_token 401 triggers one force-refresh then succeeds`() = runBlocking<Unit> {
        server.enqueue(401, expiredChallenge)
        server.enqueue(200)

        assertIs<SolidResult.Success<Boolean>>(client.delete(webId, server.url("/r")))

        assertEquals(2, server.requestCount)
        assertEquals(1, session.forcedRefreshes)
    }

    @Test
    fun `each challenge of a 401 counts`() = runBlocking<Unit> {
        server.enqueue(401, "WWW-Authenticate" to "Bearer error=\"insufficient_scope\"", nonceChallenge, "DPoP-Nonce" to "n1")
        server.enqueue(401, nonceChallenge, "DPoP-Nonce" to "n2", "WWW-Authenticate" to "Bearer realm=\"pod\"")
        server.enqueue(200)

        assertIs<SolidResult.Success<Boolean>>(client.delete(webId, server.url("/r")))

        assertEquals(0, session.forcedRefreshes)
        assertEquals(3, server.requestCount)
    }

    @Test
    fun `a persistent auth failure is returned after a single refresh`() = runBlocking<Unit> {
        repeat(2) { server.enqueue(401, expiredChallenge) }

        client.delete(webId, server.url("/r")).assertFailsWith(401)

        assertEquals(2, server.requestCount, "must not retry endlessly on a real auth failure")
        assertEquals(1, session.forcedRefreshes)
    }

    @Test
    fun `a request with no valid session fails as NotAuthenticated and never reaches the wire`() = runBlocking<Unit> {
        session.hasSession = false

        val result = client.delete(webId, server.url("/r"))

        assertIs<SolidError.NotAuthenticated>(assertIs<SolidResult.Failure>(result).error)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `a 401 whose forced refresh fails is returned as that 401`() = runBlocking<Unit> {
        session.refreshSucceeds = false
        server.enqueue(401, expiredChallenge)

        client.delete(webId, server.url("/r")).assertFailsWith(401)

        assertEquals(1, server.requestCount, "the failed refresh must not be retried into the auth precondition")
        assertEquals(1, session.forcedRefreshes)
    }

    @Test
    fun `a server can want a proof with an escape for each reserved character`() = runBlocking<Unit> {
        val address = server.url("/a,b")
        val escaped = server.url("/a%2Cb")
        server.enqueue(401, "WWW-Authenticate" to "Bearer scope=\"openid webid\"")
        repeat(2) { server.enqueue(200) }

        repeat(2) { assertIs<SolidResult.Success<Boolean>>(client.delete(webId, address)) }

        assertEquals(listOf(address, escaped, escaped), session.signedAddresses)
        assertEquals(List(3) { "/a,b" }, List(3) { server.takeRequest().path }, "the request does not change")
        assertEquals(0, session.forcedRefreshes)
    }

    @Test
    fun `the name of the server says which proof it wants`() = runBlocking<Unit> {
        server.enqueue(200, "X-Powered-By" to "Community Solid Server")
        server.enqueue(200)

        client.delete(webId, server.url("/a,b"))
        client.delete(webId, server.url("/c,d?e=,f"))
        other.enqueue(200)
        client.delete(webId, other.url("/a,b"))

        assertEquals(listOf(server.url("/a,b"), server.url("/c%2Cd"), other.url("/a,b")), session.signedAddresses)
    }

    @Test
    fun `an old token is refreshed after both forms of the proof`() = runBlocking<Unit> {
        val address = server.url("/a,b")
        repeat(3) { server.enqueue(401, expiredChallenge) }
        repeat(2) { server.enqueue(200) }

        repeat(2) { assertIs<SolidResult.Success<Boolean>>(client.delete(webId, address)) }

        val escaped = server.url("/a%2Cb")
        assertEquals(listOf(address, escaped, address, escaped, escaped), session.signedAddresses)
        assertEquals(1, session.forcedRefreshes)
    }

    @Test
    fun `a nonce is not a reason for the second form of the proof`() = runBlocking<Unit> {
        val address = server.url("/a,b")
        server.enqueue(401, nonceChallenge, "DPoP-Nonce" to "nonce-abc")
        server.enqueue(200)

        assertIs<SolidResult.Success<Boolean>>(client.delete(webId, address))

        assertEquals(listOf(address, address), session.signedAddresses)
    }

    @Test
    fun `a 412 on putRaw surfaces as Error 412 and sends a quoted If-Match`() = runBlocking<Unit> {
        server.enqueue(412)

        client.putRaw(webId, server.url("/r"), "text/turtle", ByteArray(0), ifMatch = "etag1").assertFailsWith(412)

        assertEquals(1, server.requestCount)
        assertEquals("\"etag1\"", server.takeRequest().header("If-Match"))
    }

    @Test
    fun `auth headers assembled by the session reach the wire`() = runBlocking<Unit> {
        server.enqueue(200)

        client.delete(webId, server.url("/r"))

        val request = server.takeRequest()
        request.assertCredentials()
        assertEquals("DELETE", request.method)
    }

    @Test
    fun `an address without escapes is sent with escapes`() = runBlocking<Unit> {
        server.enqueue(200)

        client.delete(webId, server.url("/my notes/../café 100%.ttl#it"))

        assertEquals("/caf%C3%A9%20100%25.ttl", server.takeRequest().path)
    }

    @Test
    fun `an address that is not on the web is Malformed`() = runBlocking<Unit> {
        listOf("", "not an address", "/notes/a.ttl", "file:///etc/hosts").forEach { uri ->
            val results = listOf(
                client.head(webId, uri),
                client.headPublic(uri),
                client.get(webId, uri, resourceClass<NonRDFResource>()),
                client.getPublic(uri, resourceClass<NonRDFResource>()),
                client.putRaw(webId, uri, "text/plain", ByteArray(0)),
                client.post(webId, uri, "text/plain", ByteArray(0)),
                client.patchRaw(webId, uri, n3PatchBody),
                client.delete(webId, uri),
                client.getStream(webId, uri),
                client.putStream(webId, uri, "text/plain", null, null, null) { ByteArray(0).asInputStream() },
            )
            results.forEach { assertIs<SolidError.Malformed>(assertIs<SolidResult.Failure>(it, uri).error, uri) }
        }

        val put = client.put(webId, SolidNonRDFResource("urn:uuid:1", "text/plain", ByteArray(0).asInputStream()))
        assertIs<SolidError.Malformed>(assertIs<SolidResult.Failure>(put).error)
    }

    @Test
    fun `a same-origin redirect is followed and re-attaches credentials for the new location`() = runBlocking<Unit> {
        server.enqueue(307, "Location" to server.url("/moved"))
        server.enqueue(200)

        assertIs<SolidResult.Success<Boolean>>(client.delete(webId, server.url("/r")))

        assertEquals(2, server.requestCount)
        server.takeRequest()
        val followed = server.takeRequest()
        assertEquals("/moved", followed.path)
        assertEquals("DELETE", followed.method)
        followed.assertCredentials()
    }

    @Test
    fun `a cross-origin redirect is followed without forwarding credentials`() = runBlocking<Unit> {
        server.enqueue(308, "Location" to other.url("/r"))
        other.enqueue(200)

        assertIs<SolidResult.Success<Boolean>>(client.delete(webId, server.url("/r")))

        server.takeRequest().assertCredentials()
        other.takeRequest().assertNoCredentials()
    }

    @Test
    fun `a stream that is redirected does not give the credentials to another origin`() = runBlocking<Unit> {
        server.enqueue(302, "Location" to "/moved")
        server.enqueue(302, "Location" to other.url("/r"))
        other.enqueue(200, "Content-Type" to "image/png", body = "picture")

        val stream = client.getStream(webId, server.url("/r")).getOrThrow()

        assertEquals("picture", stream.use { it.stream().readBytes().decodeToString() })
        assertEquals(other.url("/r"), stream.uri)
        repeat(2) { server.takeRequest().assertCredentials() }
        other.takeRequest().assertNoCredentials()
    }

    @Test
    fun `an upload that is redirected does not give the credentials to another origin`() = runBlocking<Unit> {
        server.enqueue(307, "Location" to other.url("/r"))
        other.enqueue(201)

        val result = client.putStream(webId, server.url("/r"), "text/plain", 5L, "e1", null) { "hello".encodeToByteArray().asInputStream() }

        assertIs<SolidResult.Success<Unit>>(result)
        val request = other.takeRequest()
        request.assertNoCredentials()
        assertEquals("PUT", request.method)
        assertEquals("hello", request.text)
        assertEquals("text/plain", request.header("Content-Type"))
        assertEquals("\"e1\"", request.header("If-Match"))
    }

    @Test
    fun `a redirect to an address that is not on the web is not followed`() = runBlocking<Unit> {
        listOf("file:///etc/hosts", "ftp://pod.example/a", "").forEach {
            server.enqueue(302, "Location" to it)

            assertIs<SolidResult.Failure>(client.getPublic(server.url("/r"), resourceClass<NonRDFResource>()), it)
        }
        assertEquals(3, server.requestCount)
    }

    @Test
    fun `redirects without an end come to an end`() = runBlocking<Unit> {
        LocalServer { Reply(302, listOf("Location" to "/again")) }.use { loop ->
            client.delete(webId, loop.url("/r")).assertFailsWith(302)

            assertEquals(HttpExchange.MAX_REDIRECTS + 1, loop.requestCount)
        }
    }

    @Test
    fun `getPublic follows a 303 to the document it names`() = runBlocking<Unit> {
        server.enqueue(303, "Location" to server.url("/card?lookup"))
        server.enqueue(200, "Content-Type" to "text/plain", body = "hello")

        val result = client.getPublic(server.url("/card"), resourceClass<NonRDFResource>())

        assertEquals("hello", result.getOrThrow().getEntity().readBytes().decodeToString())
        assertEquals(2, server.requestCount)
        server.takeRequest()
        val followed = server.takeRequest()
        assertEquals("/card?lookup", followed.path)
        followed.assertNoCredentials()
    }

    @Test
    fun `a 303 after a write is read with GET and without the content`() = runBlocking<Unit> {
        server.enqueue(303, "Location" to "/result")
        server.enqueue(200)

        assertIs<SolidResult.Success<String?>>(client.post(webId, server.url("/r"), "text/turtle", "data".encodeToByteArray()))

        assertEquals("data", server.takeRequest().text)
        val followed = server.takeRequest()
        assertEquals("GET", followed.method)
        assertEquals("", followed.text)
    }

    @Test
    fun `headPublic follows a redirect and keeps the HEAD method`() = runBlocking<Unit> {
        server.enqueue(301, "Location" to server.url("/moved"))
        server.enqueue(200)

        client.headPublic(server.url("/r")).getOrThrow()

        assertEquals(2, server.requestCount)
        server.takeRequest()
        assertEquals("HEAD", server.takeRequest().method)
    }

    @Test
    fun `a 415 on a sparql-update PATCH falls back to a text-n3 PATCH`() = runBlocking<Unit> {
        server.enqueue(415)
        server.enqueue(205)
        val patch = N3Patch.build {
            insert("https://alice.pod/r#it", "https://example.org/p", "https://example.org/o")
        }

        assertIs<SolidResult.Success<Unit>>(client.patch(webId, server.url("/r"), patch))

        assertEquals(2, server.requestCount)
        assertEquals("application/sparql-update", server.takeRequest().header("Content-Type"))
        assertEquals("text/n3", server.takeRequest().header("Content-Type"))
    }

    @Test
    fun `getStream returns the response body as a live stream`() = runBlocking<Unit> {
        server.enqueue(200, "Content-Type" to "text/plain", body = "streamed body")

        val stream = client.getStream(webId, server.url("/r")).getOrThrow()

        assertEquals("text/plain", stream.contentType)
        assertEquals(13L, stream.contentLength)
        assertEquals("streamed body", stream.use { it.stream().readBytes().decodeToString() })
    }

    @Test
    fun `getStream of a resource that is not there is a failure with the text of the server`() = runBlocking<Unit> {
        server.enqueue(404, body = "No such file")

        val error = assertIs<SolidResult.Failure>(client.getStream(webId, server.url("/r"))).error

        assertIs<SolidError.NotFound>(error)
        assertEquals("No such file", error.message)
    }

    @Test
    fun `putStream streams the body and reports progress and re-opens the source on a nonce retry`() = runBlocking<Unit> {
        server.enqueue(401, nonceChallenge, "DPoP-Nonce" to "n1")
        server.enqueue(201)

        var opens = 0
        val progress = mutableListOf<Long>()
        val result = client.putStream(
            webId, server.url("/r"), "text/plain",
            contentLength = 5L, ifMatch = null, onProgress = { written, _ -> progress += written },
        ) {
            opens++
            "hello".encodeToByteArray().asInputStream()
        }

        assertIs<SolidResult.Success<Unit>>(result)
        assertEquals(2, server.requestCount)
        assertEquals(2, opens, "the source is re-opened for the retried request")
        assertEquals(5L, progress.last())
        repeat(2) { assertEquals("hello", server.takeRequest().text) }
    }

    @Test
    fun `post returns the server-allocated Location URI`() = runBlocking<Unit> {
        server.enqueue(201, "Location" to "https://alice.pod/shared/new-item")
        server.enqueue(201, "Location" to "/shared/new item")
        server.enqueue(201)

        val locations = List(3) { client.post(webId, server.url("/shared/"), "text/turtle", "data".encodeToByteArray()).getOrThrow() }

        assertEquals(listOf("https://alice.pod/shared/new-item", server.url("/shared/new%20item"), null), locations)
    }

    @Test
    fun `a new member of a container names itself in a Slug header`() = runBlocking<Unit> {
        val names = listOf("trip.jpg", "my trip.jpg", "Reise nach Zürich.jpg", "旅行.jpg", "100%.jpg")

        val slugs = names.map { name ->
            server.enqueue(201)
            val resource = SolidNonRDFResource("https://bob.pod/photos/$name", "image/jpeg", ByteArray(3).asInputStream())
            client.postResource(webId, server.url("/shared/"), resource).getOrThrow()
            server.takeRequest().header("Slug")
        }

        assertEquals(
            listOf("trip.jpg", "my trip.jpg", "Reise%20nach%20Z%C3%BCrich.jpg", "%E6%97%85%E8%A1%8C.jpg", "100%.jpg"),
            slugs,
        )
    }

    private val n3PatchBody = """
        @prefix solid: <http://www.w3.org/ns/solid/terms#> .
        _:p a solid:InsertDeletePatch ;
          solid:inserts { <https://a.example/x> <http://schema.org/name> "hello" . } .
    """.trimIndent()

    @Test
    fun `patchRaw retries as SPARQL Update when the server refuses N3`() = runBlocking<Unit> {
        server.enqueue(415)
        server.enqueue(205)

        assertIs<SolidResult.Success<Unit>>(client.patchRaw(webId, server.url("/r"), n3PatchBody))

        assertEquals(2, server.requestCount)
        assertEquals("text/n3", server.takeRequest().header("Content-Type"))
        val second = server.takeRequest()
        assertEquals("application/sparql-update", second.header("Content-Type"))
        assertTrue(second.text.contains("INSERT DATA {"))
        assertTrue(second.text.contains("\"hello\""))
    }

    @Test
    fun `patchRaw keeps the 415 when the body cannot be translated`() = runBlocking<Unit> {
        server.enqueue(415)

        client.patchRaw(webId, server.url("/r"), "not an N3 patch document").assertFailsWith(415)

        assertEquals(1, server.requestCount, "nothing to retry with — one request only")
    }

    @Test
    fun `patchRaw does not reinterpret other failures as format problems`() = runBlocking<Unit> {
        server.enqueue(403)

        client.patchRaw(webId, server.url("/r"), n3PatchBody).assertFailsWith(403)

        assertEquals(1, server.requestCount, "a denial is not a media-type negotiation")
    }

    @Test
    fun `a fresh read asks the server although the cache has an answer`() = runBlocking<Unit> {
        SolidHttpClient.cacheEnabled = true
        val rules = server.url("/note.acl")
        server.enqueue(200, "ETag" to "\"v1\"", body = "old")
        server.enqueue(304)
        server.enqueue(200, "ETag" to "\"v2\"", body = "new")
        suspend fun read() = client.get(webId, rules, resourceClass<SolidNonRDFResource>()).getOrThrow().getEntity().readBytes().decodeToString()

        assertEquals(listOf("old", "old"), listOf(read(), read()))
        assertEquals(1, server.requestCount)

        assertEquals("old", withContext(FreshReads) { read() })
        assertEquals("new", withContext(FreshReads) { read() })
        assertEquals("new", read())
        assertEquals(3, server.requestCount)
        server.takeRequest()
        assertEquals("\"v1\"", server.takeRequest().header("If-None-Match"))
    }
}
