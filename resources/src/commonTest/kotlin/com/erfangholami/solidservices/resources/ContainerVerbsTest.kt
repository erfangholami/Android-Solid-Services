package com.erfangholami.solidservices.resources

import com.erfangholami.solidservices.core.io.asInputStream
import com.erfangholami.solidservices.core.rdf.N3Patch
import com.erfangholami.solidservices.core.resource.Resource
import com.erfangholami.solidservices.core.resource.ResourceClass
import com.erfangholami.solidservices.core.resource.SolidContainer
import com.erfangholami.solidservices.core.resource.SolidMetadata
import com.erfangholami.solidservices.core.resource.SolidNonRDFResource
import com.erfangholami.solidservices.core.resource.type
import com.erfangholami.solidservices.core.result.SolidError
import com.erfangholami.solidservices.core.result.SolidResult
import com.erfangholami.solidservices.core.vocab.LDP
import com.erfangholami.solidservices.rdf.RdfQuad
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ContainerVerbsTest {

    private val webId = "https://alice.pod/profile/card#me"

    private class FsPod : SolidResourceManager {
        val files = linkedMapOf<String, Pair<ByteArray, String>>()
        val containers = linkedSetOf<String>()
        val foreignMembers = mutableMapOf<String, List<String>>()
        var headCount = 0
            private set

        fun putFile(uri: String, body: String, contentType: String = "text/plain") {
            files[uri] = body.encodeToByteArray() to contentType
        }

        fun putContainer(uri: String) {
            containers += uri
        }

        fun bodyAt(uri: String): String? = files[uri]?.first?.let { it.decodeToString() }

        private fun directChildrenOf(container: String): List<String> =
            (files.keys + containers).filter { child ->
                if (!child.startsWith(container) || child == container) return@filter false
                val rest = child.removePrefix(container).trimEnd('/')
                rest.isNotEmpty() && !rest.contains('/')
            }

        @Suppress("UNCHECKED_CAST")
        override suspend fun <T : Resource> read(
            webId: String,
            resource: String,
            clazz: ResourceClass<T>,
        ): SolidResult<T> {
            val uri = resource.toString()
            return if (clazz.type == SolidContainer::class) {
                if (uri !in containers) SolidResult.Failure(SolidError.fromHttp(404, uri))
                else {
                    val members = directChildrenOf(uri) + foreignMembers[uri].orEmpty()
                    val quads = members.map { RdfQuad(uri, LDP.CONTAINS, it, null, null) }
                    SolidResult.Success(SolidContainer(uri, quads) as T)
                }
            } else {
                val f = files[uri] ?: return SolidResult.Failure(SolidError.fromHttp(404, uri))
                SolidResult.Success(
                    SolidNonRDFResource(uri, f.second, f.first.asInputStream()) as T,
                )
            }
        }

        override suspend fun head(webId: String, uri: String): SolidResult<SolidMetadata> {
            headCount++
            val s = uri.toString()
            return if (s in files || s in containers) SolidResult.Success(SolidMetadata.EMPTY)
            else SolidResult.Failure(SolidError.fromHttp(404, "not found: $s"))
        }

        override suspend fun <T : Resource> create(webId: String, resource: T): SolidResult<T> {
            if (resource is SolidContainer) containers += resource.getIdentifier()
            return SolidResult.Success(resource)
        }

        override suspend fun putRaw(
            webId: String,
            uri: String,
            contentType: String,
            body: ByteArray,
            ifMatch: String?,
            linkHeader: String?,
        ): SolidResult<Unit> {
            files[uri.toString()] = body to contentType
            return SolidResult.Success(Unit)
        }

        override suspend fun delete(webId: String, resourceUri: String, ifMatch: String?): SolidResult<Boolean> {
            val uri = resourceUri.toString()
            files.remove(uri)
            containers.remove(uri)
            if (uri.endsWith("/")) {
                files.keys.filter { it.startsWith(uri) }.toList().forEach { files.remove(it) }
                containers.filter { it.startsWith(uri) }.toList().forEach { containers.remove(it) }
            }
            return SolidResult.Success(true)
        }

        override suspend fun <T : Resource> delete(webId: String, resource: T): SolidResult<T> {
            delete(webId, resource.getIdentifier(), null)
            return SolidResult.Success(resource)
        }

        override suspend fun <T : Resource> readPublic(uri: String, clazz: ResourceClass<T>) = read("", uri, clazz)
        override suspend fun headPublic(uri: String) = head("", uri)
        override suspend fun <T : Resource> update(webId: String, newResource: T, ifMatch: String?, ifUnmodifiedSince: String?) = notImpl<T>()
        override suspend fun patch(webId: String, uri: String, patch: N3Patch, ifMatch: String?) = notImpl<Unit>()
        override suspend fun patchRaw(webId: String, uri: String, n3Body: String, ifMatch: String?) = notImpl<Unit>()
        override suspend fun post(webId: String, uri: String, contentType: String, body: ByteArray, additionalHeaders: Map<String, String>) = notImpl<String?>()
        override suspend fun <T : Resource> createInContainer(webId: String, containerUri: String, resource: T) = notImpl<String?>()

        private fun <T> notImpl(): SolidResult<T> =
            SolidResult.Failure(SolidError.fromThrowable(NotImplementedError("not exercised")))
    }

    @Test
    fun `listContainer returns the children in a single GET with no per-child HEAD`() {
        val pod = FsPod().apply {
            putContainer("https://alice.pod/c/")
            putFile("https://alice.pod/c/a.txt", "A")
            putContainer("https://alice.pod/c/sub/")
        }

        val children = runBlocking { pod.listContainer(webId, "https://alice.pod/c/").getOrThrow() }

        assertEquals(
            setOf("https://alice.pod/c/a.txt", "https://alice.pod/c/sub/"),
            children.map { it.identifier }.toSet(),
        )
        assertEquals(0, pod.headCount, "listing must not HEAD each child")
    }

    @Test
    fun `copy duplicates a single resource's bytes verbatim`() {
        val pod = FsPod().apply { putFile("https://alice.pod/a.txt", "hello", "text/plain") }

        val result = runBlocking {
            pod.copy(webId, "https://alice.pod/a.txt", "https://alice.pod/b.txt")
        }

        assertTrue(result is SolidResult.Success)
        assertEquals("hello", pod.bodyAt("https://alice.pod/b.txt"))
        assertEquals("hello", pod.bodyAt("https://alice.pod/a.txt"), "source is left in place")
    }

    @Test
    fun `copy recreates a whole container tree at the destination`() {
        val pod = FsPod().apply {
            putContainer("https://alice.pod/")
            putContainer("https://alice.pod/src/")
            putFile("https://alice.pod/src/a.txt", "AAA")
            putContainer("https://alice.pod/src/sub/")
            putFile("https://alice.pod/src/sub/b.txt", "BBB")
        }

        val result = runBlocking {
            pod.copy(webId, "https://alice.pod/src/", "https://alice.pod/dst/")
        }

        assertTrue(result is SolidResult.Success)
        assertEquals("AAA", pod.bodyAt("https://alice.pod/dst/a.txt"))
        assertEquals("BBB", pod.bodyAt("https://alice.pod/dst/sub/b.txt"))
        assertTrue("https://alice.pod/dst/" in pod.containers)
        assertTrue("https://alice.pod/dst/sub/" in pod.containers)
    }

    @Test
    fun `move copies then deletes the source`() {
        val pod = FsPod().apply { putFile("https://alice.pod/a.txt", "data") }

        val result = runBlocking {
            pod.move(webId, "https://alice.pod/a.txt", "https://alice.pod/moved.txt")
        }

        assertTrue(result is SolidResult.Success)
        assertEquals("data", pod.bodyAt("https://alice.pod/moved.txt"))
        assertNull(pod.bodyAt("https://alice.pod/a.txt"), "the source must be gone after a move")
    }

    @Test
    fun `rename moves a resource to a sibling name in the same container`() {
        val pod = FsPod().apply { putFile("https://alice.pod/notes/old.txt", "n") }

        val result = runBlocking {
            pod.rename(webId, "https://alice.pod/notes/old.txt", "new.txt")
        }

        assertEquals("https://alice.pod/notes/new.txt", (result as SolidResult.Success).value)
        assertEquals("n", pod.bodyAt("https://alice.pod/notes/new.txt"))
        assertFalse("https://alice.pod/notes/old.txt" in pod.files.keys)
    }

    @Test
    fun `rename keeps a container a container`() {
        val pod = FsPod().apply {
            putContainer("https://alice.pod/old/")
            putFile("https://alice.pod/old/a.txt", "n")
        }

        val result = runBlocking { pod.rename(webId, "https://alice.pod/old/", "new") }

        assertEquals("https://alice.pod/new/", (result as SolidResult.Success).value)
        assertEquals("n", pod.bodyAt("https://alice.pod/new/a.txt"))
    }

    @Test
    fun `rename refuses a name that is a path and changes nothing`() {
        val pod = FsPod().apply { putFile("https://alice.pod/notes/old.txt", "n") }

        listOf("../old.txt", "sub/new.txt", "..", "").forEach { name ->
            val result = runBlocking { pod.rename(webId, "https://alice.pod/notes/old.txt", name) }

            assertTrue((result as SolidResult.Failure).error is SolidError.Malformed, name)
        }
        assertEquals(setOf("https://alice.pod/notes/old.txt"), pod.files.keys)
    }

    @Test
    fun `a move to the same address changes nothing`() {
        val pod = FsPod().apply {
            putFile("https://alice.pod/notes/my%20note.txt", "n")
            putContainer("https://alice.pod/old/")
            putFile("https://alice.pod/old/a.txt", "a")
        }
        val sameFile = listOf(
            "https://alice.pod/notes/my%20note.txt",
            "https://alice.pod/notes/my note.txt",
            "https://ALICE.pod:443/x/../notes/my%20note.txt",
            "https://alice.pod/notes/my%20note.txt#it",
        )

        sameFile.forEach { runBlocking { pod.move(webId, "https://alice.pod/notes/my%20note.txt", it) }.getOrThrow() }
        runBlocking { pod.rename(webId, "https://alice.pod/notes/my%20note.txt", "my note.txt") }.getOrThrow()
        runBlocking { pod.move(webId, "https://alice.pod/old/", "https://alice.pod/old") }.getOrThrow()
        runBlocking { pod.copy(webId, "https://alice.pod/old/", "https://alice.pod/old/") }.getOrThrow()

        assertEquals("n", pod.bodyAt("https://alice.pod/notes/my%20note.txt"))
        assertEquals("a", pod.bodyAt("https://alice.pod/old/a.txt"))
        assertEquals(2, pod.files.size)
    }

    @Test
    fun `a container cannot go into itself`() {
        val pod = FsPod().apply {
            putContainer("https://alice.pod/old/")
            putFile("https://alice.pod/old/a.txt", "a")
        }

        listOf("https://alice.pod/old/new/", "https://alice.pod/old/new", "https://alice.pod/x/../old/a/b").forEach {
            val copy = runBlocking { pod.copy(webId, "https://alice.pod/old/", it) }
            val move = runBlocking { pod.move(webId, "https://alice.pod/old/", it) }

            assertTrue((copy as SolidResult.Failure).error is SolidError.Malformed, it)
            assertTrue((move as SolidResult.Failure).error is SolidError.Malformed, it)
        }
        assertEquals(setOf("https://alice.pod/old/a.txt"), pod.files.keys)
        assertEquals(setOf("https://alice.pod/old/"), pod.containers)
    }

    @Test
    fun `the copy of a container is a container also without a slash at the end`() {
        val pod = FsPod().apply {
            putContainer("https://alice.pod/")
            putContainer("https://alice.pod/old/")
            putFile("https://alice.pod/old/a%20b.txt", "a")
        }

        listOf("https://alice.pod/new copy", "https://alice.pod/new%20copy/", "https://alice.pod/new copy#it").forEach {
            pod.files -= "https://alice.pod/new%20copy/a%20b.txt"

            val result = runBlocking { pod.copy(webId, "https://alice.pod/old/", it) }

            assertEquals("https://alice.pod/new%20copy/", result.getOrThrow())
            assertEquals("a", pod.bodyAt("https://alice.pod/new%20copy/a%20b.txt"), it)
        }
    }

    @Test
    fun `a container that names a member outside itself is not copied and not deleted`() {
        val pod = FsPod().apply {
            putContainer("https://alice.pod/")
            putContainer("https://alice.pod/shared/")
            putFile("https://alice.pod/shared/a.txt", "a")
            putFile("https://alice.pod/private/diary.txt", "secret")
            foreignMembers["https://alice.pod/shared/"] =
                listOf("https://alice.pod/shared/", "https://alice.pod/private/diary.txt", "https://bob.pod/a.txt")
        }

        val result = runBlocking { pod.move(webId, "https://alice.pod/shared/", "https://alice.pod/public/") }

        assertTrue((result as SolidResult.Failure).error is SolidError.Malformed)
        assertEquals("a", pod.bodyAt("https://alice.pod/shared/a.txt"))
        assertEquals("secret", pod.bodyAt("https://alice.pod/private/diary.txt"))
        assertFalse(pod.files.keys.any { it.startsWith("https://alice.pod/public/") && "diary" in it })
    }

    @Test
    fun `the access rules in the list of a container are not copied`() {
        val pod = FsPod().apply {
            putContainer("https://alice.pod/c/")
            putFile("https://alice.pod/c/a.txt", "a")
            putFile("https://alice.pod/c/a.txt.acl", "rules of a.txt")
            putFile("https://alice.pod/c/.acl", "rules of c")
        }

        runBlocking { pod.copy(webId, "https://alice.pod/c/", "https://alice.pod/d/") }.getOrThrow()

        assertEquals(listOf("https://alice.pod/d/a.txt"), pod.files.keys.filter { it.startsWith("https://alice.pod/d/") })
    }

    @Test
    fun `listContainer sends no HEAD to a member outside the container`() {
        val container = "https://alice.pod/c/"
        val pod = FsPod().apply {
            putContainer(container)
            putFile("${container}a.txt", "a")
            foreignMembers[container] = listOf("https://bob.pod/a.txt", "https://alice.pod/private/diary.txt")
        }

        val members = runBlocking { pod.listContainer(webId, container, enrichWithHead = true) }.getOrThrow()

        assertEquals(3, members.size)
        assertEquals(1, pod.headCount)
    }

    @Test
    fun `a storage root cannot be renamed`() {
        val result = runBlocking { FsPod().rename(webId, "https://alice.pod/", "new") }

        assertEquals("https://alice.pod/", (result as SolidResult.Success).value)
    }
}
