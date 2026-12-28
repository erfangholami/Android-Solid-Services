package com.erfangholami.solidservices.resources.implementation

import com.erfangholami.solidservices.core.concurrent.Lock
import com.erfangholami.solidservices.core.concurrent.withLock
import com.erfangholami.solidservices.core.io.asInputStream
import com.erfangholami.solidservices.core.resource.SolidContainer
import com.erfangholami.solidservices.core.resource.SolidNonRDFResource
import com.erfangholami.solidservices.core.result.SolidError
import com.erfangholami.solidservices.core.result.SolidResult
import com.erfangholami.solidservices.core.vocab.LDP
import com.erfangholami.solidservices.http.implementation.SolidHttpClient
import com.erfangholami.solidservices.resources.read
import com.erfangholami.solidservices.testing.FakeSession
import com.erfangholami.solidservices.testing.LocalServer
import com.erfangholami.solidservices.testing.LocalServer.Reply
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.seconds

class SolidResourceManagerImplementationTest {

    private val webId = "https://alice.pod/profile/card#me"
    private val lock = Lock()
    private val members = mutableMapOf<String, List<String>>()
    private val files = mutableSetOf<String>()
    private val log = mutableListOf<String>()
    private val pod = LocalServer { request -> lock.withLock { answer(request) } }
    private val other = LocalServer { Reply(200) }
    private val manager = SolidResourceManagerImplementation(FakeSession())

    @BeforeTest
    fun setUp() {
        SolidHttpClient.cacheEnabled = false
    }

    @AfterTest
    fun tearDown() {
        pod.close()
        other.close()
        SolidHttpClient.cacheEnabled = true
    }

    private fun answer(request: LocalServer.Request): Reply {
        log += "${request.method} ${request.path}"
        val isThere = request.path in members || request.path in files
        return when {
            request.method == "PUT" -> if (isThere) Reply(412) else Reply(201)
            !isThere -> Reply(404)
            request.method == "DELETE" -> Reply(204).also { remove(request.path) }
            request.path in files -> Reply(200, listOf("Content-Type" to "text/plain"))
            else -> Reply(200, listOf("Content-Type" to "text/turtle"), listOf(request.path))
        }
    }

    private fun Reply(status: Int, headers: List<Pair<String, String>>, container: List<String>) = Reply(
        status,
        headers,
        container.single().let { path ->
            "<> a <${LDP.BASIC_CONTAINER}> ." + members.getValue(path).joinToString("") { "<> <${LDP.CONTAINS}> <$it> ." }
        }.encodeToByteArray(),
    )

    private fun remove(path: String) {
        files -= path
        members -= path
        members.keys.toList().forEach { container ->
            members[container] = members.getValue(container).filter { container + it != path }
        }
    }

    private fun requests(method: String): Set<String> =
        lock.withLock { log.filter { it.startsWith("$method ") }.map { it.removePrefix("$method ") }.toSet() }

    private fun delete(path: String): SolidResult<Boolean> =
        runBlocking { withTimeout(10.seconds) { manager.delete(webId, pod.url(path)) } }

    @Test
    fun `the delete of a container starts with its members`() {
        members["/a/"] = listOf("1.txt", "b/")
        members["/a/b/"] = listOf("2.txt")
        files += listOf("/a/1.txt", "/a/b/2.txt")

        assertIs<SolidResult.Success<Boolean>>(delete("/a/"))

        assertEquals(setOf("/a/1.txt", "/a/b/2.txt", "/a/b/", "/a/"), requests("DELETE"))
        assertEquals("DELETE /a/", log.last())
        assertEquals(emptySet(), files)
    }

    @Test
    fun `the delete of a container stays inside the container`() {
        members["/shared/"] = listOf("1.txt", "/private/", "/private/diary.txt", "../private/", other.url("/a.txt"))
        members["/private/"] = listOf("diary.txt")
        files += listOf("/shared/1.txt", "/private/diary.txt")

        val error = assertIs<SolidResult.Failure>(delete("/shared/")).error

        assertEquals(409, error.httpStatus)
        assertEquals(setOf("/shared/1.txt"), requests("DELETE"))
        assertEquals(setOf("/private/diary.txt"), files)
        assertEquals(0, other.requestCount)
    }

    @Test
    fun `the delete of a container that contains itself comes to an end`() {
        members["/a/"] = listOf("/a/", "", "b/")
        members["/a/b/"] = listOf("../", "/a/", ".")

        assertEquals(409, assertIs<SolidResult.Failure>(delete("/a/")).error.httpStatus)

        assertEquals(emptySet(), requests("DELETE"))
        assertEquals(setOf("/a/", "/a/b/"), members.keys)
    }

    @Test
    fun `a delete with dot segments deletes the place that the server sees`() {
        members["/a/"] = listOf("1.txt")
        members["/b/"] = listOf("1.txt")
        files += listOf("/a/1.txt", "/b/1.txt")

        assertIs<SolidResult.Success<Boolean>>(delete("/a/../b/"))

        assertEquals(setOf("/a/1.txt"), files)
    }

    @Test
    fun `a container that is read gets metadata only from its own members`() = runBlocking {
        members["/a/"] = listOf("1.txt", other.url("/a.txt"), "/private/diary.txt")
        files += listOf("/a/1.txt", "/private/diary.txt")

        val container = manager.read<SolidContainer>(webId, pod.url("/a/")).getOrThrow()

        val metadata = container.getContained().associate { it.identifier to it.headMetadata }
        assertEquals(3, metadata.size)
        assertNotNull(metadata[pod.url("/a/1.txt")])
        assertNull(metadata[other.url("/a.txt")])
        assertEquals(setOf("/a/1.txt"), requests("HEAD"))
        assertEquals(0, other.requestCount)
    }

    @Test
    fun `the list of a container is one request`() = runBlocking {
        members["/a/"] = listOf("1.txt", "2.txt")
        files += listOf("/a/1.txt", "/a/2.txt")

        val listed = manager.listContainer(webId, pod.url("/a/")).getOrThrow()

        assertEquals(setOf(pod.url("/a/1.txt"), pod.url("/a/2.txt")), listed.map { it.identifier }.toSet())
        assertEquals(listOf("GET /a/"), log)
    }

    @Test
    fun `the list of a container has the headers of its members only on request`() = runBlocking {
        members["/a/"] = listOf("1.txt", other.url("/a.txt"))
        files += "/a/1.txt"

        val listed = manager.listContainer(webId, pod.url("/a/"), enrichWithHead = true).getOrThrow()

        val metadata = listed.associate { it.identifier to it.headMetadata }
        assertNotNull(metadata[pod.url("/a/1.txt")])
        assertNull(metadata[other.url("/a.txt")])
        assertEquals(setOf("/a/1.txt"), requests("HEAD"))
        assertEquals(0, other.requestCount)
    }

    @Test
    fun `create does not replace a resource`() = runBlocking {
        files += "/a.txt"
        fun file(path: String) = SolidNonRDFResource(pod.url(path), "text/plain", ByteArray(1).asInputStream())

        assertIs<SolidError.Conflict>(assertIs<SolidResult.Failure>(manager.create(webId, file("/a.txt"))).error)
        manager.create(webId, file("/b.txt")).getOrThrow()

        assertEquals("*", pod.takeRequest().header("If-None-Match"))
    }
}
